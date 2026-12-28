package com.macjuu.nanoclawtalk.ptt

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.macjuu.nanoclawtalk.data.ThreadRepository
import com.macjuu.nanoclawtalk.voice.VoiceRecorder
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Sends the final transcript through the normal outbound queue (same idempotency key/retry). */
fun interface PttSendSink {
    suspend fun send(text: String): String?
}

enum class PttPhase { NEED_PERMISSION, READY, LISTENING, ERROR }

enum class PttError { NO_SPEECH, TOO_LONG, UNAVAILABLE, FAILED }

data class PttUiState(
    val phase: PttPhase = PttPhase.LISTENING,
    val partial: String = "",
    val error: PttError? = null,
    val sending: Boolean = false,
)

/** What to do with a final transcript from the on-device recognizer. */
internal sealed interface PttAction {
    data class Send(
        val text: String,
    ) : PttAction

    data object NoSpeech : PttAction

    data object TooLong : PttAction
}

internal fun pttTranscriptAction(
    text: String,
    maxLength: Int,
): PttAction {
    val trimmed = text.trim()
    return when {
        trimmed.isEmpty() -> PttAction.NoSpeech
        trimmed.length > maxLength -> PttAction.TooLong
        else -> PttAction.Send(trimmed)
    }
}

/**
 * PTT state machine: enter -> (permission) -> listen -> VAD auto-stop -> auto-send -> finish.
 * There is no editing step and no draft written to the conversation composer.
 */
@HiltViewModel
class PttViewModel
    @Inject
    constructor(
        private val recorder: VoiceRecorder,
        private val sink: PttSendSink,
    ) : ViewModel() {
        private val _state = MutableStateFlow(PttUiState())
        val state: StateFlow<PttUiState> = _state.asStateFlow()

        // Buffered channel, not a replay-less SharedFlow: a finish signal emitted before the
        // activity's collector starts (or across a config change) must never be dropped.
        private val _finished = Channel<Unit>(Channel.BUFFERED)
        val finished: Flow<Unit> = _finished.receiveAsFlow()

        private var started = false
        private var sent = false
        private var cancelled = false

        init {
            viewModelScope.launch {
                recorder.state.collect { voice ->
                    when (voice) {
                        is VoiceRecorder.VoiceUiState.Listening -> {
                            if (_state.value.phase == PttPhase.LISTENING && !sent) {
                                _state.value = _state.value.copy(partial = voice.partial)
                            }
                        }

                        is VoiceRecorder.VoiceUiState.Error -> {
                            fail(voice.reason.toPttError())
                        }

                        VoiceRecorder.VoiceUiState.Idle -> {
                            Unit
                        }
                    }
                }
            }
        }

        /**
         * Enter the overlay. [autoStart] is true only for the trusted launcher entry
         * (hardware-key trigger / the Talk launcher alias); any other entry point waits
         * in [PttPhase.READY] until the user taps to talk, so a third-party intent can
         * never start a silent recording on its own.
         */
        fun onEntered(
            hasPermission: Boolean,
            autoStart: Boolean = true,
        ) {
            if (!hasPermission) {
                _state.value = PttUiState(phase = PttPhase.NEED_PERMISSION)
                return
            }
            if (autoStart) {
                start()
            } else {
                _state.value = PttUiState(phase = PttPhase.READY)
            }
        }

        /** Tap-to-talk from [PttPhase.READY]: begin listening. */
        fun startListening() {
            start()
        }

        fun onPermissionGranted() {
            start()
        }

        fun onPermissionDenied() {
            fail(PttError.UNAVAILABLE)
        }

        private fun start() {
            if (started) return
            started = true
            _state.value = PttUiState(phase = PttPhase.LISTENING)
            recorder.clearError()
            recorder.start { final -> onFinalTranscript(final) }
        }

        /** Stop button: finish the recognizer early and send its best result. */
        fun finishEarly() {
            recorder.stopEarly()
        }

        /** ✕ or back or tap outside: discard and leave without sending. */
        fun cancel() {
            if (!cancelled) {
                cancelled = true
                recorder.cancel()
                _finished.trySend(Unit)
            }
        }

        internal fun onFinalTranscript(text: String) {
            if (sent || cancelled) return
            when (val action = pttTranscriptAction(text, ThreadRepository.MAX_MESSAGE_LENGTH)) {
                PttAction.NoSpeech -> {
                    fail(PttError.NO_SPEECH)
                }

                PttAction.TooLong -> {
                    fail(PttError.TOO_LONG)
                }

                is PttAction.Send -> {
                    sent = true
                    _state.value = _state.value.copy(partial = action.text, sending = true)
                    viewModelScope.launch {
                        val key = sink.send(action.text)
                        if (key == null) {
                            // The queue write failed: report it instead of claiming success.
                            _state.value =
                                _state.value.copy(
                                    phase = PttPhase.ERROR,
                                    error = PttError.FAILED,
                                    sending = false,
                                )
                            delay(ERROR_LINGER_MS)
                        }
                        _finished.trySend(Unit)
                    }
                }
            }
        }

        private fun fail(error: PttError) {
            if (sent || cancelled) return
            _state.value = _state.value.copy(phase = PttPhase.ERROR, error = error, sending = false)
            viewModelScope.launch {
                delay(ERROR_LINGER_MS)
                _finished.trySend(Unit)
            }
        }

        private fun VoiceRecorder.VoiceError.toPttError(): PttError =
            when (this) {
                VoiceRecorder.VoiceError.NO_MATCH -> PttError.NO_SPEECH
                VoiceRecorder.VoiceError.UNAVAILABLE -> PttError.UNAVAILABLE
                VoiceRecorder.VoiceError.FAILED -> PttError.FAILED
            }

        private companion object {
            const val ERROR_LINGER_MS = 1500L
        }
    }
