package com.macjuu.nanoclawtalk.data

import com.macjuu.nanoclawtalk.settings.SettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import java.time.Instant
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

enum class Sender { USER, REPLY }

enum class PendingVisual { SENDING, FAILED }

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
@Singleton
class ThreadRepository
    @Inject
    constructor(
        private val api: MobileApi,
        private val settingsRepository: SettingsRepository,
        private val dao: ThreadDao,
        private val scheduler: SendScheduler,
    ) {
        private val _syncStatus = MutableStateFlow<SyncStatus>(SyncStatus.Idle)
        val syncStatus: StateFlow<SyncStatus> = _syncStatus.asStateFlow()

        val items: Flow<List<ChatItem>> =
            combine(dao.messages(), dao.pendingTurns()) { messages, pending ->
                val serverKeys = messages.mapNotNull { it.clientKey }.toSet()
                val fromServer =
                    messages.map { message ->
                        ChatItem(
                            key = "m-${message.seq}",
                            sender = if (message.type == "user") Sender.USER else Sender.REPLY,
                            text = message.text,
                            seq = message.seq,
                            timestamp = message.timestamp,
                        )
                    }
                val fromPending =
                    pending
                        .filter { it.idempotencyKey !in serverKeys }
                        .map { turn ->
                            ChatItem(
                                key = "p-${turn.idempotencyKey}",
                                sender = Sender.USER,
                                text = turn.text,
                                pending =
                                    if (turn.status == PendingStatus.FAILED) {
                                        PendingVisual.FAILED
                                    } else {
                                        PendingVisual.SENDING
                                    },
                            )
                        }
                fromServer + fromPending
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
                ),
            )
            scheduler.enqueue(key)
            return key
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
            if (settings.serverBaseUrl.isBlank() || token.isNullOrBlank()) {
                dao.updatePendingTurn(key, PendingStatus.FAILED, null, ERROR_SETUP)
                _syncStatus.value = SyncStatus.NeedsSetup
                return ProcessResult.PERMANENT
            }
            val outcome =
                api.submit(
                    settings.serverBaseUrl,
                    token,
                    SubmitRequest(turn.idempotencyKey, turn.text, turn.createdAt),
                )
            return when (outcome) {
                is ApiOutcome.Success -> {
                    dao.updatePendingTurn(key, PendingStatus.SUBMITTED, outcome.value.jobId, null)
                    sync()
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
                    if (outcome.status == 408 || outcome.status == 429 || outcome.status >= 500) {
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

        /** Replay events after the cursor until caught up (bounded per call). */
        suspend fun sync(): Boolean {
            val settings = settingsRepository.settings.first()
            val token = settingsRepository.token()
            if (settings.serverBaseUrl.isBlank() || token.isNullOrBlank()) {
                _syncStatus.value = SyncStatus.NeedsSetup
                return false
            }
            _syncStatus.value = SyncStatus.Syncing
            var cursor = dao.cursor() ?: 0L
            repeat(MAX_PAGES_PER_SYNC) {
                when (val outcome = api.events(settings.serverBaseUrl, token, cursor)) {
                    is ApiOutcome.Success -> {
                        val page = outcome.value
                        applyEvents(page.events)
                        // Advance by the last event actually applied — never by next_cursor
                        // alone, which could sit past a row this client skipped.
                        val appliedMax = page.events.maxOfOrNull { it.seq } ?: cursor
                        if (appliedMax <= cursor || page.events.isEmpty()) {
                            _syncStatus.value = SyncStatus.Idle
                            return true
                        }
                        cursor = appliedMax
                        dao.setCursor(SyncStateEntity(cursor = cursor))
                    }

                    ApiOutcome.Unauthorized -> {
                        _syncStatus.value = SyncStatus.AuthError
                        return false
                    }

                    is ApiOutcome.HttpError -> {
                        _syncStatus.value = SyncStatus.Unreachable("HTTP ${outcome.status}")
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

        /** All cached replies (ascending seq), for the wake-and-speak path. */
        suspend fun replies(): List<ReplyRow> = dao.replies()

        /** Re-queue failed pending turns; called after the user fixes settings or connectivity. */
        suspend fun retryFailed() {
            dao.pendingTurnsOnce().filter { it.status == PendingStatus.FAILED }.forEach { turn ->
                dao.updatePendingTurn(turn.idempotencyKey, PendingStatus.QUEUED, null, null)
                scheduler.enqueue(turn.idempotencyKey, replace = true)
            }
        }

        private suspend fun applyEvents(events: List<EventDto>) {
            val messages =
                events
                    .filter { it.type == "user" || it.type == "reply" }
                    .map { event ->
                        MessageEntity(
                            seq = event.seq,
                            type = event.type,
                            text = event.text,
                            timestamp = event.timestamp,
                            clientKey = event.clientKey,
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

        enum class ProcessResult { DONE, RETRY, PERMANENT }

        companion object {
            /** Mirrors the host's MAX_TEXT_LENGTH; longer text is rejected before queueing. */
            const val MAX_MESSAGE_LENGTH = 16000

            private const val MAX_PAGES_PER_SYNC = 20
            private const val ERROR_SETUP = "setup"
            private const val ERROR_AUTH = "unauthorized"
        }
    }
