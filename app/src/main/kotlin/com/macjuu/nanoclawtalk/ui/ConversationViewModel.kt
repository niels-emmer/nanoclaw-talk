package com.macjuu.nanoclawtalk.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.macjuu.nanoclawtalk.data.ChatItem
import com.macjuu.nanoclawtalk.data.PendingVisual
import com.macjuu.nanoclawtalk.data.Sender
import com.macjuu.nanoclawtalk.data.SyncStatus
import com.macjuu.nanoclawtalk.data.ThreadRepository
import com.macjuu.nanoclawtalk.voice.VoiceRecorder
import com.macjuu.nanoclawtalk.voice.VoiceSpeaker
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * "Working…" is true while any turn is still being sent (including queued follow-ups)
 * or the newest message is a user message without a reply yet.
 */
internal fun isWorking(items: List<ChatItem>): Boolean {
    val sending = items.any { it.pending == PendingVisual.SENDING }
    val last = items.lastOrNull()
    val awaitingReply = last != null && last.sender == Sender.USER && last.pending == null
    return sending || awaitingReply
}

data class ConversationUiState(
    val items: List<ChatItem> = emptyList(),
    val syncStatus: SyncStatus = SyncStatus.Idle,
    val working: Boolean = false,
    val hasFailed: Boolean = false,
    val draft: String = "",
    val voice: VoiceRecorder.VoiceUiState = VoiceRecorder.VoiceUiState.Idle,
)

@HiltViewModel
class ConversationViewModel
    @Inject
    constructor(
        private val repository: ThreadRepository,
        private val recorder: VoiceRecorder,
        private val speaker: VoiceSpeaker,
    ) : ViewModel() {
        private val draft = MutableStateFlow("")
        private val resumed = MutableStateFlow(false)

        private val _state: StateFlow<ConversationUiState> =
            combine(repository.items, repository.syncStatus, draft, recorder.state) { items, status, draftText, voice ->
                ConversationUiState(
                    items = items,
                    syncStatus = status,
                    working = isWorking(items),
                    hasFailed = items.any { it.pending == PendingVisual.FAILED },
                    draft = draftText,
                    voice = voice,
                )
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ConversationUiState())
        val state: StateFlow<ConversationUiState> = _state

        init {
            // Live transcript: partial results update the composer while listening; the final
            // result stays there for editing before Send.
            viewModelScope.launch {
                recorder.state.collect { voice ->
                    if (voice is VoiceRecorder.VoiceUiState.Listening && voice.partial.isNotEmpty()) {
                        draft.value = voice.partial
                    }
                }
            }
            // Auto-speak: only replies that arrive while the conversation is resumed are spoken;
            // the first emission is the baseline, so opening the app never reads history aloud.
            viewModelScope.launch {
                var baseline: Long? = null
                repository.items.collect { items ->
                    val maxReply = items.filter { it.sender == Sender.REPLY }.mapNotNull { it.seq }.maxOrNull() ?: 0L
                    val seen = baseline
                    if (seen == null) {
                        baseline = maxReply
                    } else if (maxReply > seen) {
                        val fresh = items.filter { it.sender == Sender.REPLY && (it.seq ?: 0L) > seen }
                        baseline = maxReply
                        if (resumed.value && fresh.isNotEmpty()) {
                            speaker.speak(fresh.joinToString("\n\n") { it.text })
                        }
                    }
                }
            }
        }

        fun onDraftChange(text: String) {
            draft.value = text
            recorder.clearError()
        }

        fun send() {
            val text = draft.value
            if (text.isBlank() || text.trim().length > ThreadRepository.MAX_MESSAGE_LENGTH) return
            draft.value = ""
            viewModelScope.launch { repository.send(text) }
        }

        fun startListening() {
            recorder.start { final -> draft.value = final }
        }

        fun stopListening() {
            recorder.stopEarly()
        }

        fun retryFailed() {
            viewModelScope.launch {
                repository.retryFailed()
                repository.sync()
            }
        }

        /** Called on every resume (including a notification tap): replay the cursor. */
        fun onResumed() {
            resumed.value = true
            viewModelScope.launch { repository.sync() }
        }

        /** Leaving the foreground cancels listening and stops any speech immediately. */
        fun onPaused() {
            resumed.value = false
            recorder.cancel()
            speaker.stop()
        }
    }
