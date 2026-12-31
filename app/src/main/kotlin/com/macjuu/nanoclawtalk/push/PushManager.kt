package com.macjuu.nanoclawtalk.push

import android.app.Activity
import android.content.Context
import android.os.PowerManager
import com.macjuu.nanoclawtalk.data.ApiOutcome
import com.macjuu.nanoclawtalk.data.MobileApi
import com.macjuu.nanoclawtalk.data.ThreadRepository
import com.macjuu.nanoclawtalk.settings.SettingsRepository
import com.macjuu.nanoclawtalk.voice.VoiceDiagnostics
import com.macjuu.nanoclawtalk.voice.VoiceService
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.unifiedpush.android.connector.FailedReason
import org.unifiedpush.android.connector.UnifiedPush
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Owns the UnifiedPush registration and the wake-and-speak path.
 *
 * On a push message the mediaPlayback foreground service is started synchronously — from
 * inside the distributor's raise-to-foreground window, which is what makes a background FGS
 * start legal on Android 12+. The slow work (cursor sync over Tailscale, TTS, notification)
 * runs on an application-scoped coroutine so it outlives the connector's ~5 s binding to
 * [PushServiceImpl].
 */
@Singleton
class PushManager
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val api: MobileApi,
        private val settingsRepository: SettingsRepository,
        private val stateStore: PushStateStore,
        private val repository: ThreadRepository,
        private val announcer: ReplyAnnouncer,
        private val notifier: ReplyNotifier,
    ) {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

        /**
         * Called from the activity: keep the ntfy distributor selected (or the saved one) and
         * (re)register — the connector recommends registering on every app start.
         */
        fun ensureRegistered(activity: Activity) {
            UnifiedPush.getSavedDistributor(context)?.takeIf { it.isNotEmpty() }?.let { saved ->
                UnifiedPush.register(context, INSTANCE, MESSAGE_FOR_DISTRIBUTOR)
                PushDiagnostics.update { it.copy(distributor = saved) }
            } ?: run {
                val ntfy = UnifiedPush.getDistributors(context).firstOrNull { it == NTFY_PACKAGE }
                if (ntfy != null) {
                    UnifiedPush.saveDistributor(context, ntfy)
                    UnifiedPush.register(context, INSTANCE, MESSAGE_FOR_DISTRIBUTOR)
                    PushDiagnostics.update { it.copy(distributor = ntfy) }
                } else {
                    // No ntfy and nothing saved: let the OS picker choose a distributor.
                    UnifiedPush.tryUseCurrentOrDefaultDistributor(activity) { ok ->
                        if (ok) {
                            UnifiedPush.register(context, INSTANCE, MESSAGE_FOR_DISTRIBUTOR)
                            PushDiagnostics.update {
                                it.copy(distributor = UnifiedPush.getSavedDistributor(context))
                            }
                        }
                    }
                }
            }
            scope.launch {
                if (stateStore.endpointOnce() != null) {
                    PushDiagnostics.update {
                        it.copy(registered = true, distributor = UnifiedPush.getSavedDistributor(context))
                    }
                }
                uploadStoredEndpoint()
            }
        }

        /** Re-send a stored endpoint (e.g. after the user saved new settings). */
        fun retryUpload() {
            scope.launch { uploadStoredEndpoint() }
        }

        fun onNewEndpoint(endpoint: String) {
            if (!isAcceptablePushEndpoint(endpoint)) {
                PushDiagnostics.update { it.copy(registered = false, registrationError = "bad endpoint") }
                return
            }
            PushDiagnostics.update {
                it.copy(
                    distributor = UnifiedPush.getSavedDistributor(context),
                    registered = true,
                    registrationError = null,
                )
            }
            scope.launch {
                stateStore.setEndpoint(endpoint)
                uploadStoredEndpoint()
            }
        }

        fun onRegistrationFailed(reason: FailedReason) {
            PushDiagnostics.update {
                it.copy(registered = false, registrationError = reason.name)
            }
        }

        fun onUnregistered() {
            PushDiagnostics.update { it.copy(registered = false) }
            scope.launch {
                stateStore.setEndpoint(null)
                // Clear the host-side registration so it falls back to the plain ntfy topic ping.
                val settings = settingsRepository.settings.first()
                val token = settingsRepository.token()
                if (settings.activeBaseUrl.isNotBlank() && !token.isNullOrBlank()) {
                    api.clearPush(settings.activeBaseUrl, token)
                }
            }
        }

        /**
         * Called on the main thread straight from the push event. Start the mediaPlayback FGS
         * now (inside the raise-to-foreground window), then sync and speak off the main thread.
         */
        fun onPushMessage() {
            PushDiagnostics.update {
                it.copy(
                    registered = true,
                    registrationError = null,
                    lastMessageAtMs = System.currentTimeMillis(),
                    lastSyncOk = null,
                    lastOutcome = null,
                )
            }
            try {
                VoiceService.startPlayback(context)
            } catch (_: RuntimeException) {
                // Some OEMs throw beyond IllegalStateException; record it and still sync/notify.
                VoiceDiagnostics.noteForegroundRefused()
            }
            val wakeLock = acquireWakeLock()
            scope.launch {
                try {
                    handlePush()
                } finally {
                    try {
                        wakeLock?.release()
                    } catch (_: RuntimeException) {
                        // The timeout already released it.
                    }
                }
            }
        }

        private suspend fun handlePush() {
            // The wake speaks the active session's replies (D33): sync that one even when the
            // app is showing an older session.
            val synced = repository.syncActive()
            PushDiagnostics.update { it.copy(lastSyncOk = synced) }
            if (!synced) {
                VoiceService.stopPlayback(context)
                notifier.notifyReply(syncFailed = true)
                PushDiagnostics.update { it.copy(lastOutcome = "sync failed") }
                return
            }
            val replies = repository.replies()
            val outcome = announcer.speakNewReplies(replies)
            if (outcome != ReplyAnnouncer.Outcome.SPOKE) {
                VoiceService.stopPlayback(context)
            }
            // A pending question replaces the opaque "new reply" notification with the question
            // and its answer buttons; otherwise the notification carries how many replies have
            // arrived since the user last looked at the thread.
            notifier.notifyReply(
                syncFailed = false,
                question = repository.openQuestion(),
                unread = unreadReplyCount(replies, stateStore.lastSeenSeqOnce()),
            )
            PushDiagnostics.update { it.copy(lastOutcome = outcome.label) }
        }

        private suspend fun uploadStoredEndpoint() {
            val endpoint = stateStore.endpointOnce() ?: return
            if (!isAcceptablePushEndpoint(endpoint)) {
                PushDiagnostics.update { it.copy(endpointUploaded = false, endpointUploadError = "invalid endpoint") }
                return
            }
            val settings = settingsRepository.settings.first()
            val token = settingsRepository.token()
            if (settings.activeBaseUrl.isBlank() || token.isNullOrBlank()) {
                PushDiagnostics.update { it.copy(endpointUploaded = false, endpointUploadError = "setup") }
                return
            }
            val (uploaded, error) =
                when (val outcome = api.registerPush(settings.activeBaseUrl, token, endpoint)) {
                    is ApiOutcome.Success -> true to null
                    ApiOutcome.Unauthorized -> false to "unauthorized"
                    is ApiOutcome.HttpError -> false to "HTTP ${outcome.status}"
                    is ApiOutcome.Unreachable -> false to "unreachable"
                    is ApiOutcome.Malformed -> false to "malformed response"
                }
            PushDiagnostics.update { it.copy(endpointUploaded = uploaded, endpointUploadError = error) }
        }

        private fun acquireWakeLock(): PowerManager.WakeLock? =
            try {
                context
                    .getSystemService(PowerManager::class.java)
                    ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "nanoclawtalk:push")
                    ?.apply { acquire(WAKE_LOCK_TIMEOUT_MS) }
            } catch (_: RuntimeException) {
                null
            }

        companion object {
            const val INSTANCE = "nanoclawtalk"
            private const val MESSAGE_FOR_DISTRIBUTOR = "NanoClaw Talk"
            private const val NTFY_PACKAGE = "io.heckel.ntfy"
            private const val WAKE_LOCK_TIMEOUT_MS = 30_000L
        }
    }
