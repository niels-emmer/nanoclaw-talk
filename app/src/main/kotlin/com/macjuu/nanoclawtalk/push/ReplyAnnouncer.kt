package com.macjuu.nanoclawtalk.push

import android.app.NotificationManager
import android.content.Context
import android.media.AudioManager
import com.macjuu.nanoclawtalk.data.ReplyRow
import com.macjuu.nanoclawtalk.settings.SettingsRepository
import com.macjuu.nanoclawtalk.settings.SpeakPolicy
import com.macjuu.nanoclawtalk.voice.VoiceSpeaker
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The single owner of "which reply has been spoken aloud". Both the foreground conversation
 * and the push wake path call [speakNewReplies]; anything at or below the persisted
 * last_spoken_seq is never spoken twice — across process death and across both paths.
 *
 * The persisted seq is committed only when the utterance actually starts speaking, so a reply
 * that failed to speak (TTS unavailable, stopped before the first word) is not lost to
 * tap-to-play; an in-memory claim prevents a second call from speaking it while it is queued.
 */
@Singleton
class ReplyAnnouncer
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val state: PushStateStore,
        private val speaker: VoiceSpeaker,
        private val settingsRepository: SettingsRepository,
    ) {
        private val mutex = Mutex()
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val claimedSeq = AtomicLong(0L)

        enum class Outcome(
            val label: String,
        ) {
            SPOKE("spoke"),
            NOTHING_NEW("nothing new"),
            SILENT_MODE("silent mode"),
        }

        /** Baseline: replies up to [seq] are history and must never be spoken. */
        suspend fun markSpokenThrough(seq: Long) {
            mutex.withLock {
                if (seq > state.lastSpokenSeqOnce()) state.setLastSpokenSeq(seq)
            }
        }

        /**
         * Speak every reply newer than the persisted last_spoken_seq.
         *
         * In silent/vibrate/Do Not Disturb nothing is spoken and the seq is left unclaimed, so
         * tapping the notification later can still speak it.
         */
        suspend fun speakNewReplies(replies: List<ReplyRow>): Outcome =
            mutex.withLock {
                val last = maxOf(state.lastSpokenSeqOnce(), claimedSeq.get())
                val fresh = replies.filter { it.seq > last }.sortedBy { it.seq }
                if (fresh.isEmpty()) return@withLock Outcome.NOTHING_NEW
                if (!shouldSpeakNow()) return@withLock Outcome.SILENT_MODE
                val maxSeq = fresh.maxOf { it.seq }
                val text = fresh.joinToString("\n\n") { it.text }
                claimedSeq.set(maxSeq)
                val queued =
                    speaker.speak(
                        markdown = text,
                        onStarted = {
                            // Commit the seq before releasing the claim: another caller in
                            // between would otherwise read the old persisted value with no
                            // claim set and speak the same reply twice.
                            scope.launch {
                                try {
                                    commit(maxSeq)
                                } finally {
                                    claimedSeq.set(0L)
                                }
                            }
                        },
                        onFailed = {
                            // Never started: release the claim so tap-to-play can still speak it.
                            claimedSeq.set(0L)
                        },
                    )
                if (!queued) {
                    claimedSeq.set(0L)
                    return@withLock Outcome.NOTHING_NEW
                }
                Outcome.SPOKE
            }

        private suspend fun commit(seq: Long) {
            mutex.withLock {
                if (seq > state.lastSpokenSeqOnce()) state.setLastSpokenSeq(seq)
            }
        }

        /**
         * The Speak policy decides whether replies are spoken at all; the default "not in silent
         * mode" requires a normal ringer AND no active Do Not Disturb / interruption filter
         * other than "all" (on One UI DND does not change the ringer mode).
         */
        suspend fun shouldSpeakNow(): Boolean =
            when (settingsRepository.speakPolicyOnce()) {
                SpeakPolicy.ALWAYS -> true
                SpeakPolicy.NEVER -> false
                SpeakPolicy.NOT_SILENT -> ringerIsNormal() && noInterruptionFilter()
            }

        private fun ringerIsNormal(): Boolean {
            val audio = context.getSystemService(AudioManager::class.java) ?: return true
            return audio.ringerMode == AudioManager.RINGER_MODE_NORMAL
        }

        private fun noInterruptionFilter(): Boolean {
            val notifications = context.getSystemService(NotificationManager::class.java) ?: return true
            val filter =
                try {
                    notifications.currentInterruptionFilter
                } catch (_: SecurityException) {
                    return true
                }
            return filter == NotificationManager.INTERRUPTION_FILTER_ALL
        }
    }
