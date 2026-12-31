package com.macjuu.nanoclawtalk.data

import com.macjuu.nanoclawtalk.settings.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.util.Base64
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

enum class Sender { USER, REPLY }

/**
 * What a queued turn looks like in the thread: in flight, waiting for a retry after the host
 * could not be reached (the outbox keeps trying with the same idempotency key), failed for
 * good (a permanent rejection — the user retries), or refused because its session was closed
 * meanwhile (D33) — no retry can succeed, so the bubble says so without offering one.
 */
enum class PendingVisual { SENDING, QUEUED, FAILED, ENDED }

/** An image on a chat item: the optimistic local copy, or a host-stored attachment (D19). */
sealed interface ChatImage {
    data class Local(
        val path: String,
    ) : ChatImage

    data class Remote(
        val messageSeq: Long,
        val name: String,
        val mimeType: String,
    ) : ChatImage
}

/** One row in the conversation as the screen renders it. */
data class ChatItem(
    val key: String,
    val sender: Sender,
    val text: String,
    val pending: PendingVisual? = null,
    /** The server seq for synced messages; null for a local pending turn. */
    val seq: Long? = null,
    /** Server timestamp (ISO-8601) for synced messages; null for a local pending turn. */
    val timestamp: String? = null,
    /** Emoji shown as a badge on this bubble; null = no reaction. Reactions are never bubbles. */
    val reaction: String? = null,
    /** SENDING while the reaction turn is still queued/in flight; FAILED when it could not be sent. */
    val reactionPending: PendingVisual? = null,
    /** True on the last reply when the newest server event is a reaction: Marvin's reply is still due. */
    val awaitingReply: Boolean = false,
    /** The photo on this bubble (optimistic local file or the host attachment); null = text only. */
    val image: ChatImage? = null,
    /** Set on an agent question: the card with its options and this device's answer; never a bubble. */
    val question: ChatQuestion? = null,
    /**
     * Set on a `status` event (the turn was stopped): the state token (`cancelled`), rendered
     * as a quiet centred notice rather than a bubble.
     */
    val notice: String? = null,
)

sealed interface SyncStatus {
    data object Idle : SyncStatus

    data object Syncing : SyncStatus

    data object NeedsSetup : SyncStatus

    data object AuthError : SyncStatus

    data class Unreachable(
        val message: String?,
    ) : SyncStatus
}

/** Schedules a retry-capable send for one pending turn (WorkManager in production). */
interface SendScheduler {
    /**
     * @param replace true when the user explicitly retries: replace a still-running worker
     *   for the same key instead of keeping it (KEEP would silently drop the retry).
     */
    fun enqueue(
        idempotencyKey: String,
        replace: Boolean = false,
    )

    /** Cancel a still-pending job for a turn that was removed or superseded. */
    fun cancel(idempotencyKey: String)
}

/**
 * The thread's single source of truth on the device: an optimistic outbound queue
 * plus a disposable cache of the server's seq-ordered events.
 *
 * - [send] inserts a pending turn with a fresh idempotency key and hands it to the
 *   scheduler; the same key is reused on every retry, so the host never duplicates a turn.
 * - [sync] replays events after the stored cursor until the server has nothing newer,
 *   replacing pending turns with the server's user event (matched by client key).
 * - The server owns history; the cache can be dropped at any time and rebuilt from cursor 0.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@Singleton
class ThreadRepository
    @Inject
    constructor(
        private val api: MobileApi,
        private val settingsRepository: SettingsRepository,
        private val dao: ThreadDao,
        private val scheduler: SendScheduler,
        private val compressor: PhotoCompressor,
        private val attachments: AttachmentFiles,
    ) {
        private val _syncStatus = MutableStateFlow<SyncStatus>(SyncStatus.Idle)
        val syncStatus: StateFlow<SyncStatus> = _syncStatus.asStateFlow()

        private val _hostState = MutableStateFlow<HostState?>(null)
        val hostState: StateFlow<HostState?> = _hostState.asStateFlow()

        /** The mobile thread's sessions as the host last listed them (D33); empty until loaded. */
        private val _sessions = MutableStateFlow<List<HostSession>>(emptyList())
        val sessions: StateFlow<List<HostSession>> = _sessions.asStateFlow()

        /** Serialises question answers: a second tap sees the first one's result, not a race. */
        private val answerMutex = Mutex()

        /**
         * The session key the thread view reads: the selected session when it is one the host
         * still lists (or the list is not loaded yet), else the host's active session, else the
         * unscoped key — the rows cached before any session id was known.
         */
        private fun resolveViewSession(
            selected: String?,
            sessions: List<HostSession>,
        ): String =
            selected?.takeIf { id -> sessions.isEmpty() || sessions.any { it.id == id } }
                ?: sessions.firstOrNull { it.active }?.id
                ?: UNSCOPED_SESSION

        private suspend fun viewSessionId(): String =
            resolveViewSession(settingsRepository.selectedSessionId.first(), _sessions.value)

        /** Where new turns go: the active session, whichever session the app is showing. */
        private fun targetSession(): String = _sessions.value.firstOrNull { it.active }?.id ?: UNSCOPED_SESSION

        /** True when the app shows a closed session (read-only history, D33). */
        private fun isViewingArchived(
            selected: String?,
            sessions: List<HostSession>,
        ): Boolean = selected != null && sessions.any { it.active && it.id != selected }

        /**
         * The session the thread view is reading (D33): the selected one, or the active one
         * when following it, or the unscoped key before any session id is known.
         */
        val viewingSessionId: Flow<String> =
            combine(settingsRepository.selectedSessionId, _sessions) { selected, sessions ->
                resolveViewSession(selected, sessions)
            }.distinctUntilChanged()

        val items: Flow<List<ChatItem>> =
            viewingSessionId.flatMapLatest { sessionId -> threadItems(sessionId) }

        private fun threadItems(sessionId: String): Flow<List<ChatItem>> =
            combine(dao.messages(sessionId), dao.pendingTurns(sessionId)) { messages, pending ->
                val serverKeys = messages.mapNotNull { it.clientKey }.toSet()
                // Latest confirmed reaction per target reply, from the echoed user events.
                val confirmed =
                    messages
                        .filter { it.reactionEmoji != null && it.reactionTargetSeq != null }
                        .groupBy { it.reactionTargetSeq!! }
                        .mapValues { (_, rows) -> rows.maxBy { it.seq }.reactionEmoji!! }
                // An un-submitted or in-flight reaction turn overlays its target until the echo lands.
                val pendingReactions =
                    pending
                        .filter { it.reactionEmoji != null && it.reactionTargetSeq != null }
                        .groupBy { it.reactionTargetSeq!! }
                        .mapValues { (_, turns) -> turns.maxBy { it.createdAt } }
                val newest = messages.maxByOrNull { it.seq }
                val newestReplySeq = messages.filter { it.type == "reply" }.maxOfOrNull { it.seq }
                // Thread-level "a reply is due": the newest event is a reaction to the newest
                // reply. A reaction to an older reply (or an unanswered reaction) has no bubble
                // to anchor the indicator to, so it does not set awaitingReply on another one.
                val waitingOnReaction =
                    newest != null &&
                        newest.type == "user" &&
                        newest.reactionEmoji != null &&
                        newestReplySeq != null &&
                        newest.reactionTargetSeq == newestReplySeq &&
                        newest.seq > newestReplySeq
                val fromServer =
                    messages
                        .filter { it.reactionEmoji == null }
                        .map { message ->
                            val overlay = pendingReactions[message.seq]
                            val notice = message.text.takeIf { message.type == "status" }
                            ChatItem(
                                key = "m-${message.seq}",
                                sender = if (message.type == "user") Sender.USER else Sender.REPLY,
                                text = if (notice != null) "" else message.text,
                                seq = message.seq,
                                timestamp = message.timestamp,
                                reaction = overlay?.reactionEmoji ?: confirmed[message.seq],
                                reactionPending = overlay?.let { visualFor(it.status, it.error) },
                                image =
                                    message.attachmentName?.let {
                                        ChatImage.Remote(message.seq, it, message.attachmentMime ?: IMAGE_JPEG)
                                    },
                                question = questionOf(message),
                                notice = notice,
                            )
                        }
                val fromPending =
                    pending
                        .filter { it.idempotencyKey !in serverKeys && it.reactionTargetSeq == null }
                        .map { turn ->
                            ChatItem(
                                key = "p-${turn.idempotencyKey}",
                                sender = Sender.USER,
                                text = turn.text,
                                pending = visualFor(turn.status, turn.error),
                                image = turn.imagePath?.let { ChatImage.Local(it) },
                            )
                        }
                val all = fromServer + fromPending
                if (waitingOnReaction && all.lastOrNull()?.sender == Sender.REPLY) {
                    all.dropLast(1) + all.last().copy(awaitingReply = true)
                } else {
                    all
                }
            }

        /**
         * Queue a turn for sending. The scheduler retries it with the same idempotency key.
         * Returns null for blank or over-long text, which the host would reject with a 400.
         */
        suspend fun send(text: String): String? {
            val trimmed = text.trim()
            if (trimmed.isEmpty() || trimmed.length > MAX_MESSAGE_LENGTH) return null
            val key = UUID.randomUUID().toString()
            dao.upsertPendingTurn(
                PendingTurnEntity(
                    idempotencyKey = key,
                    text = trimmed,
                    createdAt = Instant.now().toString(),
                    status = PendingStatus.QUEUED,
                    sessionId = targetSession(),
                ),
            )
            scheduler.enqueue(key)
            return key
        }

        /**
         * Compress a camera capture and queue it as a photo turn (D19). The caption is
         * optional; the compressed JPEG is kept in app-private [AttachmentFiles.sentDir] so
         * the optimistic bubble and the echo render from the same copy (a reinstall
         * re-downloads it from the host). Returns null when the caption is over-long or the
         * photo cannot be compressed to a bounded JPEG.
         */
        suspend fun sendImage(
            sourcePath: String,
            caption: String,
        ): String? {
            val trimmed = caption.trim()
            if (trimmed.length > MAX_MESSAGE_LENGTH) return null
            val key = UUID.randomUUID().toString()
            val name = "photo-$key.jpg"
            val dest = attachments.sentFile(name)
            if (!compressor.compress(File(sourcePath), dest)) {
                dest.delete()
                return null
            }
            if (dest.length() == 0L || dest.length() > MAX_IMAGE_BYTES) {
                dest.delete()
                return null
            }
            dao.upsertPendingTurn(
                PendingTurnEntity(
                    idempotencyKey = key,
                    text = trimmed,
                    createdAt = Instant.now().toString(),
                    status = PendingStatus.QUEUED,
                    imagePath = dest.absolutePath,
                    imageName = name,
                    imageMime = IMAGE_JPEG,
                    sessionId = targetSession(),
                ),
            )
            scheduler.enqueue(key)
            return key
        }

        /**
         * React to a reply with one of the fixed emoji. Queues a turn like [send]: the agent
         * gets a readable text (with the reply it points at), the structured reaction rides on
         * the wire for the host to echo back onto the bubble. Returns null when the emoji is
         * not allowed, the target is not a cached reply, or the target already carries it.
         */
        suspend fun react(
            targetSeq: Long,
            emoji: String,
        ): String? {
            if (!Reactions.isValid(emoji)) return null
            // A reaction belongs to the session it targets: an archived session is read-only
            // (D33), and the marker could not reach a closed session anyway.
            val selected = settingsRepository.selectedSessionId.first()
            val sessions = _sessions.value
            if (isViewingArchived(selected, sessions)) return null
            val view = resolveViewSession(selected, sessions)
            val target = dao.message(targetSeq, view) ?: return null
            if (target.type != "reply" || target.seq <= 0) return null
            // The newest reaction turn for this target (or the confirmed echo) decides:
            //  - same emoji, not failed: nothing to send;
            //  - same emoji, failed: retry it under its own key;
            //  - different emoji: a failed turn's key is reused (it never reached the host);
            //    a queued or submitted turn gets a fresh key, because WorkManager KEEP would
            //    not restart a running worker for the same key and the idempotent host would
            //    answer the old key with the old turn — the new pick would be lost.
            val pending =
                dao
                    .pendingTurnsOnce(view)
                    .filter { it.reactionTargetSeq == targetSeq }
                    .maxByOrNull { parsedInstant(it.createdAt) }
            val current = pending?.reactionEmoji ?: dao.latestReactionEvent(targetSeq, view)?.reactionEmoji
            if (current == emoji) {
                if (pending?.status != PendingStatus.FAILED) return null
                dao.updatePendingTurn(pending.idempotencyKey, PendingStatus.QUEUED, null, null)
                scheduler.enqueue(pending.idempotencyKey, replace = true)
                return pending.idempotencyKey
            }
            val reuse = pending?.takeIf { it.status == PendingStatus.FAILED }
            if (pending != null && reuse == null && pending.status == PendingStatus.QUEUED) {
                // Cancel the old job as well: a worker that already read the row must not
                // submit the superseded emoji after the row is gone.
                scheduler.cancel(pending.idempotencyKey)
                dao.deletePendingTurn(pending.idempotencyKey)
            }
            val key = reuse?.idempotencyKey ?: UUID.randomUUID().toString()
            dao.upsertPendingTurn(
                PendingTurnEntity(
                    idempotencyKey = key,
                    text = Reactions.messageText(emoji, targetSeq, target.text),
                    createdAt = reuse?.createdAt ?: Instant.now().toString(),
                    status = PendingStatus.QUEUED,
                    reactionEmoji = emoji,
                    reactionTargetSeq = targetSeq,
                    sessionId = targetSession(),
                ),
            )
            scheduler.enqueue(key, replace = reuse != null)
            return key
        }

        /**
         * Answer an agent question: posts the chosen option value to the host, which resolves
         * the agent's pending ask_user_question and wakes the container. The card shows the
         * choice as sending, then sent — or failed (tap again). Returns whether the host took
         * it (a 404 means the question is gone: already answered or expired). Serialised per
         * repository: a second tap while the first is in flight waits and then finds the
         * question already sent instead of posting again.
         */
        suspend fun answer(
            questionId: String,
            value: String,
        ): Boolean =
            answerMutex.withLock {
                // Already accepted by the host: nothing left to send.
                if (dao.question(questionId)?.answerState == AnswerState.SENT.name) return@withLock true
                val settings = settingsRepository.settings.first()
                val token = settingsRepository.token()
                if (settings.activeBaseUrl.isBlank() || token.isNullOrBlank()) {
                    dao.setQuestionAnswer(questionId, value, AnswerState.FAILED.name)
                    _syncStatus.value = SyncStatus.NeedsSetup
                    return@withLock false
                }
                dao.setQuestionAnswer(questionId, value, AnswerState.SENDING.name)
                when (api.answer(settings.activeBaseUrl, token, questionId, value)) {
                    is ApiOutcome.Success -> {
                        dao.setQuestionAnswer(questionId, value, AnswerState.SENT.name)
                        true
                    }

                    ApiOutcome.Unauthorized -> {
                        dao.setQuestionAnswer(questionId, value, AnswerState.FAILED.name)
                        _syncStatus.value = SyncStatus.AuthError
                        false
                    }

                    else -> {
                        dao.setQuestionAnswer(questionId, value, AnswerState.FAILED.name)
                        false
                    }
                }
            }

        /**
         * Stop the turn that is running: the host drops the claimed inputs, kills the container
         * and records a `status` event, which the sync that follows applies (so the thread ends
         * on a "stopped" notice instead of waiting for a reply that will never come). Returns
         * whether the host said a turn was running.
         */
        suspend fun cancel(): Boolean {
            val settings = settingsRepository.settings.first()
            val token = settingsRepository.token()
            if (settings.activeBaseUrl.isBlank() || token.isNullOrBlank()) {
                _syncStatus.value = SyncStatus.NeedsSetup
                return false
            }
            return when (val outcome = api.cancel(settings.activeBaseUrl, token, targetSession().ifEmpty { null })) {
                is ApiOutcome.Success -> {
                    sync()
                    outcome.value.cancelled
                }

                ApiOutcome.Unauthorized -> {
                    _syncStatus.value = SyncStatus.AuthError
                    false
                }

                else -> {
                    false
                }
            }
        }

        /**
         * Refresh the read-only host state behind the state chip (model, context window, last
         * activity) for the session the app is showing (D32/D33). Best-effort: an unreachable
         * host or a bad token keeps the last known state — the chip is informational and never
         * an error surface.
         */
        suspend fun refreshHostState() {
            val settings = settingsRepository.settings.first()
            val token = settingsRepository.token()
            if (settings.activeBaseUrl.isBlank() || token.isNullOrBlank()) {
                _hostState.value = null
                return
            }
            val session = viewSessionId().ifEmpty { null }
            when (val outcome = api.state(settings.activeBaseUrl, token, session)) {
                is ApiOutcome.Success -> _hostState.value = outcome.value.toHostState()
                else -> Unit
            }
        }

        /**
         * Read the host's session list (D33). The active session's id adopts every unscoped
         * row (migrated v4 cache, turns queued while offline); a stored selection the host no
         * longer lists is dropped so the app falls back to the active session.
         */
        suspend fun refreshSessions(): Boolean {
            val settings = settingsRepository.settings.first()
            val token = settingsRepository.token()
            if (settings.activeBaseUrl.isBlank() || token.isNullOrBlank()) return false
            return when (val outcome = api.sessions(settings.activeBaseUrl, token)) {
                is ApiOutcome.Success -> {
                    val sessions = outcome.value.sessions.map { it.toHostSession() }
                    val active = sessions.firstOrNull { it.active }?.id
                    if (active != null) adoptUnscoped(active)
                    _sessions.value = sessions
                    val selected = settingsRepository.selectedSessionId.first()
                    if (selected != null && sessions.none { it.id == selected }) {
                        settingsRepository.setSelectedSession(null)
                    }
                    true
                }

                ApiOutcome.Unauthorized -> {
                    _syncStatus.value = SyncStatus.AuthError
                    false
                }

                else -> {
                    false
                }
            }
        }

        private suspend fun adoptUnscoped(sessionId: String) {
            dao.adoptMessages(sessionId)
            dao.adoptPendingTurns(sessionId)
            dao.adoptCursor(sessionId)
        }

        /**
         * Show one of the host's sessions (D33): an older one is read-only history. Selecting
         * null returns to following the active session. The newly shown session is synced and
         * the state chip follows it.
         */
        suspend fun selectSession(sessionId: String?) {
            settingsRepository.setSelectedSession(sessionId)
            _hostState.value = null
            if (sessionId == null) {
                sync()
                refreshHostState()
                return
            }
            val settings = settingsRepository.settings.first()
            val token = settingsRepository.token()
            if (settings.activeBaseUrl.isBlank() || token.isNullOrBlank()) return
            syncSession(settings.activeBaseUrl, token, sessionId)
            refreshHostState()
        }

        /**
         * Start a fresh session on the host (the app's New session, D33): the old active
         * session is closed to history and the new one becomes the thread. Failures leave the
         * current view alone.
         */
        suspend fun newSession(): Boolean {
            val settings = settingsRepository.settings.first()
            val token = settingsRepository.token()
            if (settings.activeBaseUrl.isBlank() || token.isNullOrBlank()) {
                _syncStatus.value = SyncStatus.NeedsSetup
                return false
            }
            return when (val outcome = api.newSession(settings.activeBaseUrl, token)) {
                is ApiOutcome.Success -> {
                    val created =
                        outcome.value.session
                            .toHostSession()
                            .copy(active = true)
                    settingsRepository.setSelectedSession(null)
                    _sessions.value = listOf(created) + _sessions.value.map { it.copy(active = false) }
                    _hostState.value = null
                    refreshSessions()
                    sync()
                    refreshHostState()
                    true
                }

                ApiOutcome.Unauthorized -> {
                    _syncStatus.value = SyncStatus.AuthError
                    false
                }

                else -> {
                    false
                }
            }
        }

        /**
         * Answer from the notification: only when this is still the open question (the agent
         * has not moved past it) and the value is one of its options. A stale tap is dropped
         * without a request.
         */
        suspend fun answerIfOpen(
            questionId: String,
            value: String,
        ): Boolean {
            val open = openQuestion() ?: return false
            if (open.questionId != questionId) return false
            if (open.options.none { it.value == value }) return false
            return answer(questionId, value)
        }

        /**
         * The newest question the agent is still waiting on — not answered here and not yet
         * passed by a later reply — for the push notification's answer buttons. Null when
         * nothing is pending, the newest question was answered (SENT), or the agent has moved
         * on (a newer event, i.e. a reply arrived without an answer from this device).
         */
        suspend fun openQuestion(): ChatQuestion? {
            val active = targetSession()
            val row = dao.latestQuestion(active) ?: return null
            if (row.answerState == AnswerState.SENT.name) return null
            val question = questionOf(row) ?: return null
            // An answer still being posted is ours to finish; anything else after the question
            // means the agent moved on (a timeout, or an answer from another channel).
            val inFlight = row.answerState == AnswerState.SENDING.name
            if (!inFlight && (dao.newestSeq(active) ?: 0L) > row.seq) return null
            return question
        }

        /** Attempt one pending turn. Called by the worker; returns whether WorkManager should retry. */
        suspend fun processPendingTurn(key: String): ProcessResult {
            val turn = dao.pendingTurn(key) ?: return ProcessResult.DONE
            if (turn.status == PendingStatus.SUBMITTED) {
                sync()
                return ProcessResult.DONE
            }
            val settings = settingsRepository.settings.first()
            val token = settingsRepository.token()
            if (settings.activeBaseUrl.isBlank() || token.isNullOrBlank()) {
                dao.updatePendingTurn(key, PendingStatus.FAILED, null, ERROR_SETUP)
                _syncStatus.value = SyncStatus.NeedsSetup
                return ProcessResult.PERMANENT
            }
            val reaction =
                turn.reactionEmoji?.let { emoji ->
                    turn.reactionTargetSeq?.let { targetSeq -> ReactionDto(emoji, targetSeq) }
                }
            val uploads = mutableListOf<AttachmentDto>()
            val imagePath = turn.imagePath
            if (imagePath != null) {
                val file = File(imagePath)
                val bytes =
                    withContext(Dispatchers.IO) {
                        if (file.isFile) runCatching { file.readBytes() }.getOrNull() else null
                    }
                if (bytes == null || bytes.isEmpty() || bytes.size > MAX_IMAGE_BYTES) {
                    dao.updatePendingTurn(key, PendingStatus.FAILED, null, ERROR_IMAGE)
                    return ProcessResult.PERMANENT
                }
                uploads +=
                    AttachmentDto(
                        name = turn.imageName ?: file.name,
                        mimeType = turn.imageMime ?: IMAGE_JPEG,
                        size = bytes.size.toLong(),
                        data = Base64.getEncoder().encodeToString(bytes),
                    )
            }
            val outcome =
                api.submit(
                    settings.activeBaseUrl,
                    token,
                    SubmitRequest(
                        turn.idempotencyKey,
                        turn.text,
                        turn.createdAt,
                        sessionId = turn.sessionId.ifEmpty { null },
                        reaction = reaction,
                        attachments = uploads,
                    ),
                )
            return when (outcome) {
                is ApiOutcome.Success -> {
                    dao.updatePendingTurn(key, PendingStatus.SUBMITTED, outcome.value.jobId, null)
                    // The echo lives in the session this turn was queued for; sync that one so
                    // the optimistic bubble clears even when the app is showing another session.
                    syncSessionFor(settings.activeBaseUrl, token, turn.sessionId)
                    ProcessResult.DONE
                }

                ApiOutcome.Unauthorized -> {
                    dao.updatePendingTurn(key, PendingStatus.FAILED, null, ERROR_AUTH)
                    _syncStatus.value = SyncStatus.AuthError
                    ProcessResult.PERMANENT
                }

                is ApiOutcome.HttpError -> {
                    // 408/429/5xx are worth retrying with the same key; any other 4xx is a
                    // permanent rejection (bad body, wrong path) and retrying it would loop.
                    // A 409 is the host refusing a turn whose session was closed meanwhile (D33):
                    // no retry can succeed, and the bubble says the session ended.
                    if (outcome.status == 409) {
                        dao.updatePendingTurn(key, PendingStatus.FAILED, null, ERROR_SESSION_CLOSED)
                        ProcessResult.PERMANENT
                    } else if (outcome.status == 408 || outcome.status == 429 || outcome.status >= 500) {
                        dao.updatePendingTurn(key, PendingStatus.QUEUED, null, "http ${outcome.status}")
                        if (outcome.status >= 500) _syncStatus.value = SyncStatus.Unreachable("HTTP ${outcome.status}")
                        ProcessResult.RETRY
                    } else {
                        dao.updatePendingTurn(key, PendingStatus.FAILED, null, "http ${outcome.status}")
                        ProcessResult.PERMANENT
                    }
                }

                is ApiOutcome.Unreachable -> {
                    dao.updatePendingTurn(key, PendingStatus.QUEUED, null, outcome.message)
                    _syncStatus.value = SyncStatus.Unreachable(outcome.message)
                    ProcessResult.RETRY
                }

                is ApiOutcome.Malformed -> {
                    dao.updatePendingTurn(key, PendingStatus.FAILED, null, "malformed response")
                    ProcessResult.PERMANENT
                }
            }
        }

        /**
         * Replay events after the cursor for the session the app is showing, until caught up
         * (bounded per call). The first sync learns the host's session ids — which also adopts
         * rows cached before one was known (D33) — because every event and cursor belongs to a
         * session.
         */
        suspend fun sync(): Boolean {
            val settings = settingsRepository.settings.first()
            val token = settingsRepository.token()
            if (settings.activeBaseUrl.isBlank() || token.isNullOrBlank()) {
                _syncStatus.value = SyncStatus.NeedsSetup
                return false
            }
            if (_sessions.value.isEmpty()) refreshSessions()
            return syncSession(settings.activeBaseUrl, token, viewSessionId())
        }

        /**
         * Replay the active session: the live thread, whichever session the app is showing.
         * This is what the push wake and the notification reply sync.
         */
        suspend fun syncActive(): Boolean {
            val settings = settingsRepository.settings.first()
            val token = settingsRepository.token()
            if (settings.activeBaseUrl.isBlank() || token.isNullOrBlank()) {
                _syncStatus.value = SyncStatus.NeedsSetup
                return false
            }
            refreshSessions()
            return syncSession(settings.activeBaseUrl, token, targetSession())
        }

        /** Sync the session a submitted turn was queued for (its echo lives there). */
        private suspend fun syncSessionFor(
            baseUrl: String,
            token: String,
            sessionId: String,
        ) {
            if (sessionId.isNotEmpty()) {
                syncSession(baseUrl, token, sessionId)
            } else {
                sync()
            }
        }

        /**
         * One sync of one session: events after that session's cursor, applied to that
         * session's cache. `sessionId` empty reads the host's active session without a session
         * parameter (the cursor and rows stay under the unscoped key until a session id is known).
         */
        private suspend fun syncSession(
            baseUrl: String,
            token: String,
            sessionId: String,
        ): Boolean {
            _syncStatus.value = SyncStatus.Syncing
            // An answer that was still sending when the process died can never complete: free
            // the card so its options are tappable again.
            dao.resetSendingAnswers()
            val target = sessionId.ifEmpty { null }
            var cursor = dao.cursor(sessionId) ?: 0L
            repeat(MAX_PAGES_PER_SYNC) {
                when (val outcome = api.events(baseUrl, token, cursor, session = target)) {
                    is ApiOutcome.Success -> {
                        val page = outcome.value
                        applyEvents(sessionId, page.events)
                        // Advance by the last event actually applied — never by next_cursor
                        // alone, which could sit past a row this client skipped.
                        val appliedMax = page.events.maxOfOrNull { it.seq } ?: cursor
                        if (appliedMax <= cursor || page.events.isEmpty()) {
                            reconcileSubmittedTurns(baseUrl, token, sessionId, cursor)
                            _syncStatus.value = SyncStatus.Idle
                            return true
                        }
                        cursor = appliedMax
                        dao.setCursor(SyncStateEntity(sessionId = sessionId, cursor = cursor))
                    }

                    ApiOutcome.Unauthorized -> {
                        _syncStatus.value = SyncStatus.AuthError
                        return false
                    }

                    is ApiOutcome.HttpError -> {
                        // A permanent 4xx (other than auth/timeout/rate-limit) is a
                        // configuration problem — a wrong base URL or path — not an outage.
                        _syncStatus.value =
                            if (outcome.status in 400..499 && outcome.status != 408 && outcome.status != 429) {
                                SyncStatus.NeedsSetup
                            } else {
                                SyncStatus.Unreachable("HTTP ${outcome.status}")
                            }
                        return false
                    }

                    is ApiOutcome.Unreachable -> {
                        _syncStatus.value = SyncStatus.Unreachable(outcome.message)
                        return false
                    }

                    is ApiOutcome.Malformed -> {
                        _syncStatus.value = SyncStatus.Unreachable("unexpected response from host")
                        return false
                    }
                }
            }
            // Hit the per-call page cap with more history to replay; the next sync continues
            // from the stored cursor.
            _syncStatus.value = SyncStatus.Idle
            return false
        }

        /**
         * A submitted turn is normally cleared by its echoed `user` event (`client_key`)
         * arriving through the incremental read. If the host allocated that echo's seq below
         * the stored cursor, `events?after=<cursor>` never returns it and the row would stay
         * "sending" forever. Replay from 0 once to find the echo: upserts are idempotent and
         * the stored cursor never moves backwards. Best-effort — a failure here leaves the
         * incremental status untouched.
         */
        private suspend fun reconcileSubmittedTurns(
            baseUrl: String,
            token: String,
            sessionId: String,
            cursor: Long,
        ) {
            try {
                replayPendingEchoes(baseUrl, token, sessionId, cursor)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Best-effort: the incremental sync already succeeded and its status stands.
            }
        }

        private suspend fun replayPendingEchoes(
            baseUrl: String,
            token: String,
            sessionId: String,
            cursor: Long,
        ) {
            if (dao.pendingTurnsOnce(sessionId).none { it.status == PendingStatus.SUBMITTED }) return
            val target = sessionId.ifEmpty { null }
            var replayCursor = 0L
            repeat(MAX_RECONCILE_PAGES) {
                val page =
                    (api.events(baseUrl, token, replayCursor, session = target) as? ApiOutcome.Success)?.value
                        ?: return
                applyEvents(sessionId, page.events)
                val appliedMax = page.events.maxOfOrNull { it.seq } ?: replayCursor
                if (appliedMax <= replayCursor || page.events.isEmpty()) {
                    if (replayCursor > cursor) {
                        dao.setCursor(SyncStateEntity(sessionId = sessionId, cursor = replayCursor))
                    }
                    return
                }
                replayCursor = appliedMax
                // Everything up to the incremental cursor has been replayed; stop early.
                if (replayCursor >= cursor) {
                    if (replayCursor > cursor) {
                        dao.setCursor(SyncStateEntity(sessionId = sessionId, cursor = replayCursor))
                    }
                    return
                }
            }
            if (replayCursor > cursor) {
                dao.setCursor(SyncStateEntity(sessionId = sessionId, cursor = replayCursor))
            }
        }

        /** All cached replies of the active session (ascending seq), for the wake-and-speak path. */
        suspend fun replies(): List<ReplyRow> = dao.replies(targetSession())

        /**
         * Re-queue failed pending turns; called after the user fixes settings or connectivity.
         * A turn that failed because its image file is gone or because its session was closed
         * can never succeed and stays failed.
         */
        suspend fun retryFailed() {
            dao
                .pendingTurnsOnce()
                .filter {
                    it.status == PendingStatus.FAILED &&
                        it.error != ERROR_IMAGE &&
                        it.error != ERROR_SESSION_CLOSED
                }.forEach { turn ->
                    dao.updatePendingTurn(turn.idempotencyKey, PendingStatus.QUEUED, null, null)
                    scheduler.enqueue(turn.idempotencyKey, replace = true)
                }
        }

        private suspend fun applyEvents(
            sessionId: String,
            events: List<EventDto>,
        ) {
            val messages =
                events
                    .filter { it.type == "user" || it.type == "reply" || it.type == "question" || it.type == "status" }
                    .mapNotNull { event ->
                        if (event.type == "question") return@mapNotNull questionRow(event, sessionId)
                        // A status event (the turn was stopped): the state token is kept in
                        // `text` and rendered as a quiet notice. An unknown state still ends the
                        // turn for the app's "working" derivation.
                        if (event.type == "status") {
                            return@mapNotNull MessageEntity(
                                seq = event.seq,
                                type = "status",
                                text = event.state.orEmpty(),
                                timestamp = event.timestamp,
                                sessionId = sessionId,
                            )
                        }
                        // A reaction event is cached too (as a `user` row with the reaction
                        // columns) so replay reconstructs the badge; the items flow keeps it
                        // out of the bubble list. Re-validate the echoed emoji against the
                        // fixed set so a misbehaving host cannot put arbitrary text on a
                        // bubble; an invalid reaction degrades to a plain message.
                        val reaction =
                            event.reaction?.takeIf { Reactions.isValid(it.emoji) && it.targetSeq > 0 }
                        // An image attachment is only ever a single user event; the bytes are
                        // fetched by the event seq on demand (ChatImage.Remote).
                        val attachment =
                            if (reaction == null && event.type == "user") {
                                event.attachments.firstOrNull()?.takeIf { AttachmentFiles.isValidName(it.name) }
                            } else {
                                null
                            }
                        MessageEntity(
                            seq = event.seq,
                            type = event.type,
                            text = event.text,
                            timestamp = event.timestamp,
                            clientKey = event.clientKey,
                            reactionEmoji = reaction?.emoji,
                            reactionTargetSeq = reaction?.targetSeq,
                            attachmentName = attachment?.name,
                            attachmentMime = attachment?.let { it.mimeType.ifBlank { IMAGE_JPEG } },
                            questionId = null,
                            sessionId = sessionId,
                        )
                    }
            if (messages.isNotEmpty()) dao.upsertMessages(messages)
            // The server echoes the client's idempotency key on user events: that event is
            // this device's optimistic bubble, so the pending row can go. Keys are UUIDs, so
            // another device's pending turn can never match.
            events
                .filter { it.type == "user" }
                .mapNotNull { it.clientKey }
                .forEach { dao.deletePendingTurn(it) }
        }

        /**
         * Resolve a bubble image to a local file: the sent copy for this device's own photos,
         * the host-download cache, or a fresh authenticated download by event seq.
         */
        suspend fun resolveImage(image: ChatImage): File? {
            when (image) {
                is ChatImage.Local -> {
                    return File(image.path).takeIf { it.isFile }
                }

                is ChatImage.Remote -> {
                    attachments.findSent(image.name)?.let { return it }
                    val cached = attachments.cacheFile(image.messageSeq, image.name) ?: return null
                    if (cached.isFile && cached.length() > 0) return cached
                    val settings = settingsRepository.settings.first()
                    val token = settingsRepository.token()
                    if (settings.activeBaseUrl.isBlank() || token.isNullOrBlank()) return null
                    // The attachment lives in the session the image is shown in (D33).
                    val session = viewSessionId().ifEmpty { null }
                    val outcome = api.attachment(settings.activeBaseUrl, token, image.messageSeq, image.name, session)
                    if (outcome !is ApiOutcome.Success) return null
                    val bytes = outcome.value
                    // Do not trust the host's bytes blindly: cap the size and require a
                    // JPEG/PNG signature before anything is written or decoded.
                    if (bytes.isEmpty() || bytes.size > MAX_IMAGE_BYTES || !isImageBytes(bytes)) return null
                    return withContext(Dispatchers.IO) {
                        runCatching {
                            cached.parentFile?.mkdirs()
                            // A unique temp file + rename: concurrent writers never race on it
                            // and readers never see a half-written file.
                            val tmp = File.createTempFile("img-${image.messageSeq}-", ".part", cached.parentFile)
                            tmp.writeBytes(bytes)
                            if (tmp.renameTo(cached)) {
                                cached
                            } else {
                                tmp.delete()
                                null
                            }
                        }.getOrNull()
                    }
                }
            }
        }

        /** Drop a cached download that could not be decoded, so the next view fetches it again. */
        suspend fun invalidateImage(image: ChatImage) {
            if (image !is ChatImage.Remote) return
            withContext(Dispatchers.IO) {
                attachments.cacheFile(image.messageSeq, image.name)?.delete()
            }
        }

        /** A turn waiting for a retry (queued with an error) is the outbox, not a failure. */
        private fun visualFor(
            status: String,
            error: String? = null,
        ): PendingVisual =
            when {
                status == PendingStatus.FAILED && error == ERROR_SESSION_CLOSED -> PendingVisual.ENDED
                status == PendingStatus.FAILED -> PendingVisual.FAILED
                status == PendingStatus.QUEUED && error != null -> PendingVisual.QUEUED
                else -> PendingVisual.SENDING
            }

        /**
         * Cache a `question` event: only a card with an id and at least one usable option is
         * worth showing (the host caps the options at four; the app re-checks). A question row
         * carries no text of its own beyond the question body.
         */
        private fun questionRow(
            event: EventDto,
            sessionId: String,
        ): MessageEntity? {
            val id = event.questionId?.takeIf { it.isNotBlank() } ?: return null
            val options =
                Questions.sanitize(
                    event.options.map { QuestionOption(label = it.label, value = it.value) },
                )
            if (options.isEmpty()) return null
            return MessageEntity(
                seq = event.seq,
                sessionId = sessionId,
                type = "question",
                text = event.text,
                timestamp = event.timestamp,
                questionId = id,
                questionTitle = event.title.orEmpty(),
                questionOptions = Questions.encode(options),
            )
        }

        /** The card view of a cached question row; null for any other message type. */
        private fun questionOf(message: MessageEntity): ChatQuestion? {
            val id = message.questionId ?: return null
            val options = Questions.decode(message.questionOptions)
            if (options.isEmpty()) return null
            return ChatQuestion(
                questionId = id,
                title = message.questionTitle.orEmpty(),
                text = message.text,
                options = options,
                answeredValue = message.answeredValue,
                answerState = message.answerState?.let { raw -> AnswerState.entries.firstOrNull { it.name == raw } },
            )
        }

        /** ISO-8601 with or without fractional seconds: compare as instants, not as text. */
        private fun parsedInstant(raw: String): Instant = runCatching { Instant.parse(raw) }.getOrDefault(Instant.EPOCH)

        private fun isImageBytes(bytes: ByteArray): Boolean {
            val jpeg =
                bytes.size >= 3 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() && bytes[2] == 0xFF.toByte()
            val png =
                bytes.size >= PNG_MAGIC.size &&
                    PNG_MAGIC.indices.all { bytes[it] == PNG_MAGIC[it] }
            return jpeg || png
        }

        enum class ProcessResult { DONE, RETRY, PERMANENT }

        companion object {
            /** Mirrors the host's MAX_TEXT_LENGTH; longer text is rejected before queueing. */
            const val MAX_MESSAGE_LENGTH = 16000

            /** Mirrors the host's decoded attachment cap (2 MiB). */
            const val MAX_IMAGE_BYTES = 2 * 1024 * 1024

            private val PNG_MAGIC = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
            private const val MAX_PAGES_PER_SYNC = 20

            /** Upper bound for the echo reconciliation replay from cursor 0 (200 × 50 events). */
            private const val MAX_RECONCILE_PAGES = 200
            private const val ERROR_SETUP = "setup"
            private const val ERROR_AUTH = "unauthorized"
            private const val ERROR_IMAGE = "image missing"
            private const val ERROR_SESSION_CLOSED = "session closed"
            private const val IMAGE_JPEG = "image/jpeg"
        }
    }
