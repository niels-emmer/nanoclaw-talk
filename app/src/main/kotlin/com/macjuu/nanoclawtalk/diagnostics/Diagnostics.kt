package com.macjuu.nanoclawtalk.diagnostics

import com.macjuu.nanoclawtalk.push.PushMetrics
import com.macjuu.nanoclawtalk.voice.VoiceMetrics
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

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
        push: PushMetrics = PushMetrics(),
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
            appendLine("Push distributor: ${push.distributor ?: "none"}")
            val registration =
                if (push.registered) "registered" else "not registered"
            appendLine(
                "Push registration: $registration" +
                    (push.registrationError?.let { " ($it)" } ?: ""),
            )
            val endpoint =
                when {
                    push.endpointUploaded -> "sent"
                    push.endpointUploadError != null -> "failed (${push.endpointUploadError})"
                    else -> "not sent"
                }
            appendLine("Push endpoint: $endpoint")
            val lastWake =
                push.lastMessageAtMs?.let { WALL_CLOCK.format(Instant.ofEpochMilli(it)) } ?: "never"
            val sync =
                when (push.lastSyncOk) {
                    true -> "ok"
                    false -> "failed"
                    null -> "not checked"
                }
            appendLine("Push last wake: $lastWake; sync $sync; speech ${push.lastOutcome ?: "none"}")
        }.trimEnd()

    private val WALL_CLOCK: DateTimeFormatter =
        DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault())
}
