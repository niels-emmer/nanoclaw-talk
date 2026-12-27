package com.macjuu.nanoclawtalk.voice

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * On-device speech recognition (no cloud audio): `SpeechRecognizer.createOnDeviceSpeechRecognizer`,
 * available from API 31. The recognizer's own endpointing (voice-activity auto-stop) ends the
 * utterance on silence; tapping the mic again finishes early with the best result so far.
 *
 * The microphone foreground service runs only between [start] and the moment the recognizer
 * finishes, fails or is cancelled.
 */
@Singleton
class VoiceRecorder
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) {
        enum class VoiceError { UNAVAILABLE, NO_MATCH, FAILED }

        sealed interface VoiceUiState {
            data object Idle : VoiceUiState

            data class Listening(
                val partial: String = "",
            ) : VoiceUiState

            data class Error(
                val reason: VoiceError,
            ) : VoiceUiState
        }

        private val mainHandler = Handler(Looper.getMainLooper())
        private val _state = MutableStateFlow<VoiceUiState>(VoiceUiState.Idle)
        val state: StateFlow<VoiceUiState> = _state.asStateFlow()

        private var recognizer: SpeechRecognizer? = null
        private var startedAt = 0L
        private var onFinal: ((String) -> Unit)? = null

        fun isOnDeviceAvailable(): Boolean =
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
                } else {
                    // API 31-32 have no pre-flight check; an absent service surfaces on creation.
                    true
                }
            } catch (_: RuntimeException) {
                false
            }

        /**
         * Start listening with the on-device recognizer. [onFinal] receives the recognized text
         * once, on completion. Endpointing (VAD) ends the session automatically after silence.
         */
        fun start(onFinal: (String) -> Unit) {
            if (_state.value is VoiceUiState.Listening) return
            this.onFinal = onFinal
            startedAt = SystemClock.elapsedRealtime()
            mainHandler.post {
                val available = isOnDeviceAvailable()
                VoiceDiagnostics.update { it.copy(onDeviceSttAvailable = available) }
                if (!available) {
                    fail(VoiceError.UNAVAILABLE)
                    return@post
                }
                val created =
                    try {
                        SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
                    } catch (_: RuntimeException) {
                        null
                    }
                if (created == null) {
                    fail(VoiceError.UNAVAILABLE)
                    return@post
                }
                recognizer = created
                created.setRecognitionListener(listener)
                _state.value = VoiceUiState.Listening()
                VoiceService.startMic(context)
                val intent =
                    Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    }
                try {
                    created.startListening(intent)
                } catch (_: RuntimeException) {
                    cleanup()
                    fail(VoiceError.FAILED)
                }
            }
        }

        /** Tap again to finish early; the recognizer still delivers its best result. */
        fun stopEarly() {
            mainHandler.post { recognizer?.stopListening() }
        }

        /** Discard the session without a result (e.g. the screen is left). */
        fun cancel() {
            mainHandler.post {
                onFinal = null
                recognizer?.cancel()
                cleanup()
                _state.value = VoiceUiState.Idle
            }
        }

        fun clearError() {
            if (_state.value is VoiceUiState.Error) _state.value = VoiceUiState.Idle
        }

        private val listener =
            object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) = Unit

                override fun onBeginningOfSpeech() = Unit

                override fun onRmsChanged(rmsdB: Float) = Unit

                override fun onBufferReceived(buffer: ByteArray?) = Unit

                override fun onEndOfSpeech() = Unit

                override fun onEvent(
                    eventType: Int,
                    params: Bundle?,
                ) = Unit

                override fun onPartialResults(partialResults: Bundle?) {
                    val partial =
                        partialResults
                            ?.getStringArrayList(
                                SpeechRecognizer.RESULTS_RECOGNITION,
                            )?.firstOrNull()
                    if (!partial.isNullOrBlank() && _state.value is VoiceUiState.Listening) {
                        _state.value = VoiceUiState.Listening(partial)
                    }
                }

                override fun onResults(results: Bundle?) {
                    val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim()
                    val callback = onFinal
                    onFinal = null
                    cleanup()
                    if (!text.isNullOrBlank()) {
                        VoiceDiagnostics.update { it.copy(lastSttMs = SystemClock.elapsedRealtime() - startedAt) }
                        _state.value = VoiceUiState.Idle
                        callback?.invoke(text)
                    } else {
                        _state.value = VoiceUiState.Error(VoiceError.NO_MATCH)
                    }
                }

                override fun onError(error: Int) {
                    onFinal = null
                    cleanup()
                    val benign =
                        error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                    _state.value = VoiceUiState.Error(if (benign) VoiceError.NO_MATCH else VoiceError.FAILED)
                }
            }

        private fun fail(reason: VoiceError) {
            cleanup()
            _state.value = VoiceUiState.Error(reason)
        }

        private fun cleanup() {
            recognizer?.destroy()
            recognizer = null
            VoiceService.stopMic(context)
        }
    }
