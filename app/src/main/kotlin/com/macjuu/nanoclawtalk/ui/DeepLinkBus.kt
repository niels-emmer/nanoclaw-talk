package com.macjuu.nanoclawtalk.ui

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Carries `nanoclawtalk://open` deep-link taps from MainActivity into the root composable.
 * The intent switches to the conversation; the screen's resume hook replays the event cursor.
 * `?act=compose` / `?act=camera` also request a focused composer or the camera (D34) — user
 * actions only, so a spoofed deep link can do no more than sync and show a request.
 */
@Singleton
class DeepLinkBus
    @Inject
    constructor() {
        private val _opens = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
        val opens: SharedFlow<Unit> = _opens.asSharedFlow()

        fun openConversation() {
            _opens.tryEmit(Unit)
        }

        /**
         * `nanoclawtalk://open?act=compose` (the PTT overlay's keyboard button): open the app
         * and focus the composer. A `StateFlow` so the request survives the cold-start gap
         * between the intent and the first composition.
         */
        private val _composerFocus = MutableStateFlow(false)
        val composerFocus: StateFlow<Boolean> = _composerFocus.asStateFlow()

        fun requestComposerFocus() {
            _composerFocus.value = true
        }

        fun consumeComposerFocus() {
            _composerFocus.value = false
        }

        /** `nanoclawtalk://open?act=camera` (the PTT overlay's camera button): open the camera. */
        private val _cameraRequest = MutableStateFlow(false)
        val cameraRequest: StateFlow<Boolean> = _cameraRequest.asStateFlow()

        fun requestCamera() {
            _cameraRequest.value = true
        }

        fun consumeCamera() {
            _cameraRequest.value = false
        }
    }
