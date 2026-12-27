package com.macjuu.nanoclawtalk.voice

import android.content.Context
import android.media.AudioAttributes
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Speaks replies with the system TextToSpeech engine: Markdown stripped to prose, routed with
 * `USAGE_ASSISTANT`, and preceded by a short silence so a Bluetooth route switch does not clip
 * the first syllable. The `mediaPlayback` foreground service runs only while an utterance is
 * speaking and is stopped when the last chunk finishes or fails.
 */
@Singleton
class VoiceSpeaker
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) {
        private val mainHandler = Handler(Looper.getMainLooper())
        private var engine: TextToSpeech? = null
        private var ready = false
        private var pendingChunks: List<String>? = null
        private var requestedAt = 0L
        private var lastUtteranceId = ""

        /** Speak a reply. No-op when the message has no speakable prose (e.g. only code). */
        fun speak(markdown: String) {
            val chunks = SpeechSanitizer.splitForSpeech(SpeechSanitizer.toSpoken(markdown))
            if (chunks.isEmpty()) return
            mainHandler.post {
                if (ready) {
                    startSpeaking(chunks)
                } else {
                    pendingChunks = chunks
                    ensureEngine()
                }
            }
        }

        fun stop() {
            mainHandler.post {
                engine?.stop()
                VoiceService.stopPlayback(context)
            }
        }

        private fun ensureEngine() {
            if (engine != null) return
            val created =
                TextToSpeech(context) { status ->
                    val tts = engine
                    if (status == TextToSpeech.SUCCESS && tts != null) {
                        tts.setAudioAttributes(
                            AudioAttributes
                                .Builder()
                                .setUsage(AudioAttributes.USAGE_ASSISTANT)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                                .build(),
                        )
                        tts.language = Locale.US
                        tts.setOnUtteranceProgressListener(progressListener)
                        ready = true
                        val queued = pendingChunks
                        pendingChunks = null
                        if (queued != null) startSpeaking(queued)
                    } else {
                        pendingChunks = null
                        VoiceService.stopPlayback(context)
                    }
                }
            engine = created
        }

        private fun startSpeaking(chunks: List<String>) {
            val tts = engine ?: return
            requestedAt = SystemClock.elapsedRealtime()
            lastUtteranceId = UTTERANCE_PREFIX + (chunks.lastIndex)
            VoiceService.startPlayback(context)
            // A short silence first: gives the audio route (e.g. Bluetooth) time to settle so the
            // first word is not clipped.
            tts.playSilentUtterance(LEAD_IN_SILENCE_MS, TextToSpeech.QUEUE_FLUSH, LEAD_IN_ID)
            chunks.forEachIndexed { index, chunk ->
                tts.speak(chunk, TextToSpeech.QUEUE_ADD, null, UTTERANCE_PREFIX + index)
            }
        }

        private val progressListener =
            object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    if (utteranceId == UTTERANCE_PREFIX + "0") {
                        VoiceDiagnostics.update {
                            it.copy(
                                lastTtsStartMs = SystemClock.elapsedRealtime() - requestedAt,
                            )
                        }
                    }
                }

                override fun onDone(utteranceId: String?) {
                    if (utteranceId == lastUtteranceId) VoiceService.stopPlayback(context)
                }

                override fun onError(utteranceId: String?) {
                    VoiceService.stopPlayback(context)
                }
            }

        private companion object {
            const val LEAD_IN_SILENCE_MS = 250L
            const val LEAD_IN_ID = "lead-in"
            const val UTTERANCE_PREFIX = "reply-"
        }
    }
