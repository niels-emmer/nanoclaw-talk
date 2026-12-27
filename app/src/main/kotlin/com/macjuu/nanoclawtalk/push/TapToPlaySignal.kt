package com.macjuu.nanoclawtalk.push

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * One-shot flag set when the user taps a reply notification or the `nanoclawtalk://open` deep
 * link: on the next resume the conversation speaks the latest unspoken reply once, so
 * tap-to-play still works when the push was missed or suppressed (silent mode).
 */
@Singleton
class TapToPlaySignal
    @Inject
    constructor() {
        private val _pending = MutableStateFlow(false)
        val pending: StateFlow<Boolean> = _pending.asStateFlow()

        fun request() {
            _pending.value = true
        }

        /** True exactly once after a request. */
        fun consume(): Boolean {
            if (!_pending.value) return false
            _pending.value = false
            return true
        }
    }
