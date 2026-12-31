package com.macjuu.nanoclawtalk.ui

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/** What another app handed over through the Android share sheet. */
sealed interface SharedContent {
    /** Shared text or a link: lands in the composer for the user to add to and send. */
    data class Text(
        val text: String,
    ) : SharedContent

    /** A shared image: a local copy of the shared bytes (deleted after it is queued). */
    data class Image(
        val path: String,
        val caption: String,
    ) : SharedContent
}

/**
 * Carries a share-sheet intent from MainActivity to the conversation: the activity resolves
 * the intent (text, or an image stream copied into the cache), the view model consumes it once.
 * A `StateFlow` rather than a bus so a share that arrives before the screen is composed is not
 * lost.
 */
@Singleton
class ShareTarget
    @Inject
    constructor() {
        private val _pending = MutableStateFlow<SharedContent?>(null)
        val pending: StateFlow<SharedContent?> = _pending.asStateFlow()

        fun share(content: SharedContent) {
            _pending.value = content
        }

        /** Clear the pending share once the conversation has taken it. */
        fun consume() {
            _pending.value = null
        }
    }
