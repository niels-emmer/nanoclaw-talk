package com.macjuu.nanoclawtalk.push

import android.content.Context
import android.media.AudioManager
import com.macjuu.nanoclawtalk.data.ReplyRow
import com.macjuu.nanoclawtalk.voice.VoiceSpeaker
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The single owner of "which reply has been spoken aloud". Both the foreground conversation
 * and the push wake path call [speakNewReplies]; anything at or below the persisted
 * last_spoken_seq is never spoken twice — across process death and across both paths.
 */
@Singleton
class ReplyAnnouncer
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val state: PushStateStore,
        private val speaker: VoiceSpeaker,
    ) {
        private val mutex = Mutex()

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
         * In silent/vibrate/DND ringer mode nothing is spoken and the seq is left unclaimed, so
         * tapping the notification later can still speak it.
         */
        suspend fun speakNewReplies(replies: List<ReplyRow>): Outcome =
            mutex.withLock {
                val last = state.lastSpokenSeqOnce()
                val fresh = replies.filter { it.seq > last }.sortedBy { it.seq }
                if (fresh.isEmpty()) return@withLock Outcome.NOTHING_NEW
                if (!shouldSpeakNow()) return@withLock Outcome.SILENT_MODE
                if (!speaker.speak(fresh.joinToString("\n\n") { it.text })) return@withLock Outcome.NOTHING_NEW
                state.setLastSpokenSeq(fresh.maxOf { it.seq })
                Outcome.SPOKE
            }

        /** Normal ringer mode only: silent, vibrate and Do Not Disturb still notify, never speak. */
        fun shouldSpeakNow(): Boolean {
            val audio = context.getSystemService(AudioManager::class.java) ?: return true
            return audio.ringerMode == AudioManager.RINGER_MODE_NORMAL
        }
    }
