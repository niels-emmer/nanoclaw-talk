package com.macjuu.nanoclawtalk.voice

import android.content.Context
import android.media.AudioAttributes
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.macjuu.nanoclawtalk.settings.SettingsRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Speaks replies with the system TextToSpeech engine: Markdown stripped to prose, routed with
 * `USAGE_ASSISTANT`, and preceded by a short silence so a Bluetooth route switch does not clip
 * the first syllable. The `mediaPlayback` foreground service runs only while an utterance is
 * speaking and is stopped when the last chunk finishes, errors or is cancelled.
 */
@Singleton
class VoiceSpeaker
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val settingsRepository: SettingsRepository,
    ) {
        private val mainHandler = Handler(Looper.getMainLooper())
        private var engine: TextToSpeech? = null
        private var ready = false
        private var pendingChunks: List<String>? = null
        private var pendingGeneration = 0
        private var generation = 0
        private var requestedAt = 0L
        private var outstandingUtterances = 0
        private var lastUtteranceId = ""
        private var pendingStarted: (() -> Unit)? = null
        private var pendingFailed: (() -> Unit)? = null
        private var startedFired = false
        private var pendingRate: Float = SettingsRepository.DEFAULT_SPEECH_RATE
        private var pendingEnginePackage: String? = null
        private var engineRequestedPackage: String? = null
        private var engineFallbackAttempted = false

        /**
         * Speak a reply. Returns false (and is a no-op) when the message has no speakable
         * prose (e.g. only code), true when the utterance is queued or initialising.
         *
         * [onStarted] fires once, on the main thread, when the first chunk actually starts
         * speaking; [onFailed] fires instead when TTS cannot start or speech is stopped before
         * it started. Callers use these to commit or release their claim on a reply.
         */
        suspend fun speak(
            markdown: String,
            onStarted: (() -> Unit)? = null,
            onFailed: (() -> Unit)? = null,
        ): Boolean {
            val chunks = SpeechSanitizer.splitForSpeech(SpeechSanitizer.toSpoken(markdown))
            if (chunks.isEmpty()) return false
            val rate = settingsRepository.speechRateOnce()
            val enginePackage = settingsRepository.ttsEngineOnce()
            mainHandler.post {
                // A previous utterance that never started is being replaced: release its
                // claim through onFailed instead of dropping the callback on the floor.
                if (!startedFired) pendingFailed?.invoke()
                pendingStarted = onStarted
                pendingFailed = onFailed
                startedFired = false
                pendingRate = rate
                pendingEnginePackage = enginePackage
                // The user changed the engine in Settings: rebind on the next utterance.
                val current = engine
                if (current != null && engineRequestedPackage != enginePackage) {
                    try {
                        current.shutdown()
                    } catch (_: RuntimeException) {
                        // Already gone.
                    }
                    engine = null
                    ready = false
                    engineFallbackAttempted = false
                }
                if (ready) {
                    startSpeaking(chunks)
                } else {
                    pendingChunks = chunks
                    pendingGeneration = generation
                    ensureEngine()
                }
            }
            return true
        }

        fun stop() {
            mainHandler.post {
                // Speech stopped before the first chunk started: release the caller's claim.
                if (!startedFired) pendingFailed?.invoke()
                pendingStarted = null
                pendingFailed = null
                // Invalidates anything queued or initialising: late speak() runnables and the
                // TTS onInit callback compare generations and become no-ops.
                generation += 1
                pendingChunks = null
                outstandingUtterances = 0
                engine?.stop()
                VoiceService.stopPlayback(context)
            }
        }

        private fun ensureEngine() {
            if (engine != null) return
            val listener =
                TextToSpeech.OnInitListener { status ->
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
                        if (queued != null && pendingGeneration == generation) startSpeaking(queued)
                    } else if (engineRequestedPackage != null && !engineFallbackAttempted) {
                        // The chosen engine could not be bound (uninstalled / broken): retry once
                        // with the default constructor so speech still works.
                        engineFallbackAttempted = true
                        try {
                            tts?.shutdown()
                        } catch (_: RuntimeException) {
                            // Already gone.
                        }
                        engine = null
                        ready = false
                        pendingEnginePackage = null
                        ensureEngine()
                    } else {
                        pendingChunks = null
                        pendingStarted = null
                        pendingFailed?.invoke()
                        pendingFailed = null
                        VoiceService.stopPlayback(context)
                    }
                }
            val requested = pendingEnginePackage
            val created =
                try {
                    if (requested != null) {
                        TextToSpeech(context, listener, requested)
                    } else {
                        TextToSpeech(context, listener)
                    }
                } catch (_: RuntimeException) {
                    null
                }
            if (created == null) {
                if (requested != null && !engineFallbackAttempted) {
                    engineFallbackAttempted = true
                    pendingEnginePackage = null
                    ensureEngine()
                } else {
                    pendingChunks = null
                    pendingStarted = null
                    pendingFailed?.invoke()
                    pendingFailed = null
                    VoiceService.stopPlayback(context)
                }
                return
            }
            engineRequestedPackage = requested
            engine = created
        }

        private fun startSpeaking(chunks: List<String>) {
            val tts = engine ?: return
            tts.setSpeechRate(pendingRate)
            val token = generation
            requestedAt = SystemClock.elapsedRealtime()
            lastUtteranceId = utteranceId(token, chunks.lastIndex)
            // A short silence first: gives the audio route (e.g. Bluetooth) time to settle so the
            // first word is not clipped.
            tts.playSilentUtterance(LEAD_IN_SILENCE_MS, TextToSpeech.QUEUE_FLUSH, LEAD_IN_ID)
            var queued = 0
            chunks.forEachIndexed { index, chunk ->
                if (tts.speak(chunk, TextToSpeech.QUEUE_ADD, null, utteranceId(token, index)) == TextToSpeech.SUCCESS) {
                    queued += 1
                }
            }
            outstandingUtterances = queued
            if (queued == 0) {
                pendingStarted = null
                pendingFailed?.invoke()
                pendingFailed = null
                VoiceService.stopPlayback(context)
            } else {
                VoiceService.startPlayback(context)
            }
        }

        private fun utteranceId(
            token: Int,
            index: Int,
        ): String = "$UTTERANCE_PREFIX$token-$index"

        /** Ignore callbacks from an utterance belonging to a generation that was stopped. */
        private fun isCurrent(utteranceId: String?): Boolean =
            utteranceId != null && utteranceId.startsWith("$UTTERANCE_PREFIX$generation-")

        private fun utteranceFinished(utteranceId: String?) {
            if (!isCurrent(utteranceId)) return
            if (utteranceId == utteranceId(generation, 0) && !startedFired) {
                // Engine error before the first chunk ever started.
                pendingStarted = null
                pendingFailed?.invoke()
                pendingFailed = null
            }
            outstandingUtterances = (outstandingUtterances - 1).coerceAtLeast(0)
            if (outstandingUtterances == 0) VoiceService.stopPlayback(context)
        }

        private val progressListener =
            object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    if (utteranceId == utteranceId(generation, 0)) {
                        VoiceDiagnostics.update {
                            it.copy(
                                lastTtsStartMs = SystemClock.elapsedRealtime() - requestedAt,
                            )
                        }
                        if (!startedFired) {
                            startedFired = true
                            pendingFailed = null
                            pendingStarted?.invoke()
                            pendingStarted = null
                        }
                    }
                }

                override fun onDone(utteranceId: String?) {
                    utteranceFinished(utteranceId)
                }

                override fun onError(utteranceId: String?) {
                    utteranceFinished(utteranceId)
                }
            }

        private companion object {
            const val LEAD_IN_SILENCE_MS = 250L
            const val LEAD_IN_ID = "lead-in"
            const val UTTERANCE_PREFIX = "reply-"
        }
    }
