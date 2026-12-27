package com.macjuu.nanoclawtalk.voice

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Facts the voice path reports to the Diagnostics screen (and the share-sheet report). */
data class VoiceMetrics(
    val onDeviceSttAvailable: Boolean? = null,
    val lastSttMs: Long? = null,
    val lastTtsStartMs: Long? = null,
    val microphoneActive: Boolean = false,
    val playbackActive: Boolean = false,
    val foregroundStartRefused: Boolean = false,
)

/**
 * In-process holder for the last voice measurements. Telephone-game free: nothing here
 * leaves the device except through the user-initiated Diagnostics share sheet.
 */
object VoiceDiagnostics {
    private val _metrics = MutableStateFlow(VoiceMetrics())
    val metrics: StateFlow<VoiceMetrics> = _metrics.asStateFlow()

    fun update(transform: (VoiceMetrics) -> VoiceMetrics) {
        _metrics.update(transform)
    }

    /** Source of truth for the foreground-service flags is VoiceService. */
    fun noteForeground(
        microphoneActive: Boolean,
        playbackActive: Boolean,
    ) {
        update {
            it.copy(
                microphoneActive = microphoneActive,
                playbackActive = playbackActive,
                foregroundStartRefused = false,
            )
        }
    }

    /** A foreground-service start was refused by the OS (recorded, content-free). */
    fun noteForegroundRefused() {
        update { it.copy(foregroundStartRefused = true) }
    }
}
