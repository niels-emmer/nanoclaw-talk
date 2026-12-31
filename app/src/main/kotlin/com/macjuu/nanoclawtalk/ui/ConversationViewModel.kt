package com.macjuu.nanoclawtalk.ui

import android.graphics.ImageDecoder
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.macjuu.nanoclawtalk.data.ChatImage
import com.macjuu.nanoclawtalk.data.ChatItem
import com.macjuu.nanoclawtalk.data.HostSession
import com.macjuu.nanoclawtalk.data.HostState
import com.macjuu.nanoclawtalk.data.PendingVisual
import com.macjuu.nanoclawtalk.data.ReplyRow
import com.macjuu.nanoclawtalk.data.Sender
import com.macjuu.nanoclawtalk.data.SyncStatus
import com.macjuu.nanoclawtalk.data.ThreadRepository
import com.macjuu.nanoclawtalk.push.PushManager
import com.macjuu.nanoclawtalk.push.PushStateStore
import com.macjuu.nanoclawtalk.push.ReplyAnnouncer
import com.macjuu.nanoclawtalk.push.TapToPlaySignal
import com.macjuu.nanoclawtalk.settings.SettingsRepository
import com.macjuu.nanoclawtalk.voice.VoiceDiagnostics
import com.macjuu.nanoclawtalk.voice.VoiceRecorder
import com.macjuu.nanoclawtalk.voice.VoiceSpeaker
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

/**
 * "Working…" is true while any turn is still being sent (including queued follow-ups and
 * reactions), when the newest message is a user message without a reply yet, or when the
 * newest server event is a reaction to the last reply (no bubble, but a reply is due).
 */
internal fun isWorking(items: List<ChatItem>): Boolean {
    // A turn waiting for a retry (QUEUED) is still a turn in flight — the outbox keeps trying.
    val sending =
        items.any {
            it.pending == PendingVisual.SENDING ||
                it.pending == PendingVisual.QUEUED ||
                it.reactionPending == PendingVisual.SENDING ||
                it.reactionPending == PendingVisual.QUEUED
        }
    val last = items.lastOrNull()
    val awaitingReply =
        last != null &&
            (
                (last.sender == Sender.USER && last.pending == null) ||
                    (last.sender == Sender.REPLY && last.awaitingReply)
            )
    return sending || awaitingReply
}

/** Appends dictated text after whatever the composer already held, separated by a space. */
internal fun mergeDictation(
    prefix: String,
    dictated: String,
): String {
    if (dictated.isBlank()) return prefix
    if (prefix.isBlank()) return dictated
    return if (prefix.last().isWhitespace()) prefix + dictated else "$prefix $dictated"
}

/**
 * Only replies that arrive while the conversation is resumed are spoken, and never the initial
 * history load: a reply is live when this session has sent a turn ([sentSinceLaunch]) or when a
 * reply baseline already existed before it (baseline > 0).
 */
internal fun shouldSpeakReplies(
    resumed: Boolean,
    baseline: Long?,
    maxReplySeq: Long,
    sentSinceLaunch: Boolean,
): Boolean = resumed && baseline != null && maxReplySeq > baseline && (sentSinceLaunch || baseline > 0L)

/** The host label shown under the wordmark: the configured server's host, or null. */
internal fun hostLabelFor(serverBaseUrl: String): String? {
    if (serverBaseUrl.isBlank()) return null
    return try {
        java.net
            .URI(serverBaseUrl.trim())
            .host
            ?.takeIf { it.isNotBlank() }
    } catch (_: Exception) {
        null
    }
}

data class ConversationUiState(
    val items: List<ChatItem> = emptyList(),
    val syncStatus: SyncStatus = SyncStatus.Idle,
    val working: Boolean = false,
    val hasFailed: Boolean = false,
    val draft: String = "",
    val voice: VoiceRecorder.VoiceUiState = VoiceRecorder.VoiceUiState.Idle,
    val hostLabel: String? = null,
    val speaking: Boolean = false,
    /** A cancel request is in flight: the Stop button is busy and cannot be tapped again. */
    val cancelling: Boolean = false,
    /** The read-only host state behind the state chip (D31); null until first loaded. */
    val hostState: HostState? = null,
    /** The mobile thread's sessions as the host last listed them (D33); empty until loaded. */
    val sessions: List<HostSession> = emptyList(),
    /** The session the app is showing, or null when it follows the active session. */
    val selectedSessionId: String? = null,
    /** The session on screen is a closed one: read-only history, the composer is replaced (D33). */
    val archived: Boolean = false,
) {
    /** The host's active session id, or null before the session list has loaded. */
    val activeSessionId: String? get() = sessions.firstOrNull { it.active }?.id
}

private data class ConversationSlice(
    val items: List<ChatItem>,
    val syncStatus: SyncStatus,
    val draft: String,
    val voice: VoiceRecorder.VoiceUiState,
)

private data class SessionSlice(
    val hostState: HostState?,
    val sessions: List<HostSession>,
    val selectedSessionId: String?,
)

@HiltViewModel
class ConversationViewModel
    @Inject
    constructor(
        private val repository: ThreadRepository,
        private val recorder: VoiceRecorder,
        private val speaker: VoiceSpeaker,
        private val settingsRepository: SettingsRepository,
        private val announcer: ReplyAnnouncer,
        private val tapToPlay: TapToPlaySignal,
        private val pushManager: PushManager,
        private val pushState: PushStateStore,
        private val shareTarget: ShareTarget,
    ) : ViewModel() {
        private val draft = MutableStateFlow("")
        private val resumed = MutableStateFlow(false)
        private val cancelling = MutableStateFlow(false)
        private var listeningPrefix: String? = null
        private var sentSinceLaunch = false
        private var lastSeenReplySeq: Long? = null
        private var lastSessionKey: String? = null

        private val _state: StateFlow<ConversationUiState> =
            combine(
                combine(
                    repository.items,
                    repository.syncStatus,
                    draft,
                    recorder.state,
                ) { items, status, draftText, voice ->
                    ConversationSlice(items, status, draftText, voice)
                },
                combine(
                    repository.hostState,
                    repository.sessions,
                    settingsRepository.selectedSessionId,
                ) { hostState, sessions, selected ->
                    SessionSlice(hostState, sessions, selected)
                },
                settingsRepository.settings,
                VoiceDiagnostics.metrics,
                cancelling,
            ) { slice, sessionSlice, settings, voiceMetrics, cancelBusy ->
                val active = sessionSlice.sessions.firstOrNull { it.active }?.id
                ConversationUiState(
                    items = slice.items,
                    syncStatus = slice.syncStatus,
                    working = isWorking(slice.items),
                    hasFailed =
                        slice.items.any {
                            it.pending == PendingVisual.FAILED || it.reactionPending == PendingVisual.FAILED
                        },
                    draft = slice.draft,
                    voice = slice.voice,
                    hostLabel = hostLabelFor(settings.activeBaseUrl),
                    speaking = voiceMetrics.playbackActive,
                    cancelling = cancelBusy,
                    hostState = sessionSlice.hostState,
                    sessions = sessionSlice.sessions,
                    selectedSessionId = sessionSlice.selectedSessionId,
                    archived =
                        sessionSlice.selectedSessionId != null &&
                            active != null &&
                            sessionSlice.selectedSessionId != active,
                )
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ConversationUiState())
        val state: StateFlow<ConversationUiState> = _state

        init {
            // Share sheet: shared text lands in the composer for the user to add to; a shared
            // image is queued as a photo turn with the shared text as its caption.
            viewModelScope.launch {
                shareTarget.pending.collect { content ->
                    if (content == null) return@collect
                    shareTarget.consume()
                    when (content) {
                        is SharedContent.Text -> {
                            draft.value = mergeDictation(draft.value, content.text)
                        }

                        is SharedContent.Image -> {
                            try {
                                if (repository.sendImage(content.path, content.caption) != null) {
                                    sentSinceLaunch = true
                                }
                            } finally {
                                withContext(Dispatchers.IO) { File(content.path).delete() }
                            }
                        }
                    }
                }
            }
            // Live transcript: partials are appended to the text that was in the composer when
            // Talk was tapped; the final result stays there for editing before Send.
            viewModelScope.launch {
                recorder.state.collect { voice ->
                    when (voice) {
                        is VoiceRecorder.VoiceUiState.Listening -> {
                            val prefix = listeningPrefix
                            if (prefix != null && voice.partial.isNotEmpty()) {
                                draft.value = mergeDictation(prefix, voice.partial)
                            }
                        }

                        else -> {
                            listeningPrefix = null
                        }
                    }
                }
            }
            viewModelScope.launch {
                val thread =
                    combine(repository.viewingSessionId, repository.items) { sessionId, items ->
                        sessionId to items
                    }
                thread.collect { (sessionId, items) ->
                    if (sessionId != lastSessionKey) {
                        // Another session's thread is a fresh view: its replies are history,
                        // never spoken on arrival (D33).
                        lastSessionKey = sessionId
                        lastSeenReplySeq = null
                        sentSinceLaunch = false
                    }
                    val maxReply = items.filter { it.sender == Sender.REPLY }.mapNotNull { it.seq }.maxOrNull() ?: 0L
                    // The thread is on screen: every reply in it has been seen (the notification's
                    // unread count starts from here).
                    if (resumed.value) pushState.markSeenThrough(maxReply)
                    val baseline = lastSeenReplySeq
                    if (baseline == null) {
                        // First emission: whatever replies exist are history, never spoken.
                        lastSeenReplySeq = maxReply
                        announcer.markSpokenThrough(maxReply)
                        return@collect
                    }
                    if (shouldSpeakReplies(resumed.value, baseline, maxReply, sentSinceLaunch)) {
                        val fresh =
                            items
                                .filter { it.sender == Sender.REPLY && (it.seq ?: 0L) > baseline }
                                .mapNotNull { item -> item.seq?.let { seq -> ReplyRow(seq, item.text) } }
                        // The announcer double-checks the persisted last_spoken_seq, so a reply
                        // already spoken by the push path is never spoken again here.
                        announcer.speakNewReplies(fresh)
                    }
                    if (maxReply > baseline) lastSeenReplySeq = maxReply
                }
            }
        }

        fun onDraftChange(text: String) {
            // Editing while listening ends dictation so the user's edit is not overwritten by the
            // next partial result.
            if (recorder.state.value is VoiceRecorder.VoiceUiState.Listening) {
                listeningPrefix = null
                recorder.cancel()
            }
            draft.value = text
            recorder.clearError()
        }

        fun send() {
            val text = draft.value
            if (text.isBlank() || text.trim().length > ThreadRepository.MAX_MESSAGE_LENGTH) return
            if (state.value.archived) return
            draft.value = ""
            sentSinceLaunch = true
            viewModelScope.launch { repository.send(text) }
        }

        /** Compress a camera capture and queue it as a photo turn, with the draft as caption. */
        fun sendPhoto(file: File) {
            if (state.value.archived) {
                viewModelScope.launch { withContext(Dispatchers.IO) { file.delete() } }
                return
            }
            viewModelScope.launch {
                val caption = draft.value
                try {
                    if (repository.sendImage(file.absolutePath, caption) != null) {
                        draft.value = ""
                        sentSinceLaunch = true
                    }
                } finally {
                    // The compressed copy lives in AttachmentFiles.sentDir; the capture is done.
                    withContext(Dispatchers.IO) { file.delete() }
                }
            }
        }

        /** Resolve and decode a bubble image off the main thread (null = unavailable so far). */
        suspend fun loadImage(image: ChatImage): ImageBitmap? {
            val file = repository.resolveImage(image) ?: return null
            return withContext(Dispatchers.IO) {
                try {
                    ImageDecoder
                        .decodeBitmap(ImageDecoder.createSource(file)) { decoder, _, _ ->
                            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                        }.asImageBitmap()
                } catch (_: Exception) {
                    // A corrupt/partial cache file must not stick: drop it so the next view refetches.
                    repository.invalidateImage(image)
                    null
                }
            }
        }

        /** React to a reply; the queued turn counts as a sent turn so its reply may be spoken. */
        fun react(
            targetSeq: Long,
            emoji: String,
        ) {
            viewModelScope.launch {
                if (repository.react(targetSeq, emoji) != null) sentSinceLaunch = true
            }
        }

        /**
         * Stop the turn that is running. The host cancels it and records a status event, which
         * the repository's follow-up sync applies (ending the working state on a notice).
         */
        fun cancelTurn() {
            if (cancelling.value) return
            cancelling.value = true
            viewModelScope.launch {
                try {
                    repository.cancel()
                } finally {
                    cancelling.value = false
                }
            }
        }

        /** A quick nudge chip: sends a canned one-word turn through the normal outbox. */
        fun sendNudge(text: String) {
            if (text.isBlank() || text.trim().length > ThreadRepository.MAX_MESSAGE_LENGTH) return
            if (state.value.archived) return
            sentSinceLaunch = true
            viewModelScope.launch { repository.send(text) }
        }

        /** Show one session's thread (D33); null returns to following the active session. */
        fun selectSession(sessionId: String?) {
            viewModelScope.launch { repository.selectSession(sessionId) }
        }

        /** Start a fresh session on the host; the new one becomes the thread. */
        fun newSession() {
            viewModelScope.launch {
                if (repository.newSession()) sentSinceLaunch = false
            }
        }

        /** Ask the agent to compact its context: the admin-gated `/compact` turn (D33). */
        fun compactContext() {
            if (state.value.archived) return
            sentSinceLaunch = true
            viewModelScope.launch { repository.send(COMPACT_COMMAND) }
        }

        /** Answer an agent question: the host resolves its pending ask and wakes the agent. */
        fun answer(
            questionId: String,
            value: String,
        ) {
            viewModelScope.launch { repository.answer(questionId, value) }
        }

        fun startListening() {
            val prefix = draft.value
            listeningPrefix = prefix
            recorder.clearError()
            recorder.start { final ->
                listeningPrefix = null
                draft.value = mergeDictation(prefix, final)
            }
        }

        fun stopListening() {
            recorder.stopEarly()
        }

        /** Tapping the orb while a reply is being spoken stops the speech. */
        fun stopSpeaking() {
            speaker.stop()
        }

        fun retryFailed() {
            viewModelScope.launch {
                repository.retryFailed()
                repository.sync()
            }
        }

        /**
         * Called on every resume (including a notification tap): replay the cursor, retry a
         * pending push-endpoint upload, and honour a one-shot tap-to-play request by speaking
         * the latest unspoken reply (the persisted last_spoken_seq prevents any double-speak).
         */
        fun onResumed() {
            resumed.value = true
            pushManager.retryUpload()
            viewModelScope.launch {
                // Learn the session list first: the sync and the chip are per session (D33).
                repository.refreshSessions()
                val synced = repository.sync()
                // Whatever the thread holds now is on screen and therefore seen.
                pushState.markSeenThrough(repository.replies().maxOfOrNull { it.seq } ?: 0L)
                // The state chip is informational: refresh it on every resume (best-effort).
                if (synced) repository.refreshHostState()
                // Consume only on a successful sync: a failed sync leaves the request pending
                // so the next resume can still play the reply.
                if (synced && tapToPlay.consume()) {
                    announcer.speakNewReplies(repository.replies())
                }
            }
        }

        /** Leaving the foreground cancels listening and stops any speech immediately. */
        fun onPaused() {
            resumed.value = false
            listeningPrefix = null
            recorder.cancel()
            speaker.stop()
        }

        companion object {
            /** The host's admin-gated slash command that compacts the session's context (D33). */
            const val COMPACT_COMMAND = "/compact"
        }
    }
