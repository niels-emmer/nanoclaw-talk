package com.macjuu.nanoclawtalk.diagnostics

import com.macjuu.nanoclawtalk.voice.VoiceMetrics

/** A snapshot of the facts the Diagnostics screen reports. */
data class DiagnosticsSnapshot(
    val appVersionName: String,
    val appVersionCode: Int,
    val manufacturer: String,
    val model: String,
    val androidRelease: String,
    val sdkInt: Int,
    val supportedAbis: List<String>,
    val memoryUsedMb: Int,
    val memoryMaxMb: Int,
    val heapClassMb: Int,
)

/** Plain-text rendering of a snapshot: what the share sheet sends and the screen shows. */
object DiagnosticsFormatter {
    fun format(
        snapshot: DiagnosticsSnapshot,
        voice: VoiceMetrics = VoiceMetrics(),
    ): String =
        buildString {
            appendLine("NanoClaw Talk ${snapshot.appVersionName} (${snapshot.appVersionCode})")
            appendLine("Device: ${snapshot.manufacturer} ${snapshot.model}")
            appendLine("Android ${snapshot.androidRelease} (API ${snapshot.sdkInt})")
            appendLine("ABIs: ${snapshot.supportedAbis.joinToString(", ")}")
            appendLine(
                "Memory: ${snapshot.memoryUsedMb} MB used of ${snapshot.memoryMaxMb} MB max " +
                    "(heap class ${snapshot.heapClassMb} MB)",
            )
            val availability =
                when (voice.onDeviceSttAvailable) {
                    true -> "on-device STT available"
                    false -> "on-device STT unavailable"
                    null -> "on-device STT not checked"
                }
            appendLine("Speech: $availability")
            appendLine("Last STT: ${voice.lastSttMs?.let { "$it ms" } ?: "not measured"}")
            appendLine("Last TTS start: ${voice.lastTtsStartMs?.let { "$it ms" } ?: "not measured"}")
            val foregroundService =
                when {
                    voice.foregroundStartRefused -> "start refused"
                    voice.microphoneActive && voice.playbackActive -> "microphone + mediaPlayback"
                    voice.microphoneActive -> "microphone"
                    voice.playbackActive -> "mediaPlayback"
                    else -> "none"
                }
            appendLine("Foreground service: $foregroundService")
        }.trimEnd()
}
