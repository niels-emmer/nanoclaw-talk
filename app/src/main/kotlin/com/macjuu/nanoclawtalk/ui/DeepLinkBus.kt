package com.macjuu.nanoclawtalk.ui

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Carries `nanoclawtalk://open` deep-link taps from MainActivity into the root
 * composable. The intent only switches to the conversation; the screen's resume
 * hook replays the event cursor, so a spoofed deep link can do no more than sync.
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
    }
