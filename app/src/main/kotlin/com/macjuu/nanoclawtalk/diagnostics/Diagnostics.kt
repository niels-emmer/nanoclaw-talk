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

enum class DiagnosticsSectionKind { APP, VOICE }

data class DiagnosticsRow(
    val label: String,
    val value: String,
)

data class DiagnosticsSection(
    val kind: DiagnosticsSectionKind,
    val rows: List<DiagnosticsRow>,
)

/**
 * The single source for the diagnostics facts: [sections] drives the screen's cards and
 * [format] renders the same rows as the plain-text report the share sheet sends.
 */
object DiagnosticsFormatter {
    fun header(snapshot: DiagnosticsSnapshot): String =
        "NanoClaw Talk ${snapshot.appVersionName} (${snapshot.appVersionCode})"

    fun sections(
        snapshot: DiagnosticsSnapshot,
        voice: VoiceMetrics = VoiceMetrics(),
    ): List<DiagnosticsSection> =
        listOf(
            DiagnosticsSection(
                kind = DiagnosticsSectionKind.APP,
                rows =
                    listOf(
                        DiagnosticsRow("Device", "${snapshot.manufacturer} ${snapshot.model}"),
                        DiagnosticsRow("Android", "${snapshot.androidRelease} (API ${snapshot.sdkInt})"),
                        DiagnosticsRow("ABIs", snapshot.supportedAbis.joinToString(", ")),
                        DiagnosticsRow(
                            "Memory",
                            "${snapshot.memoryUsedMb} MB used of ${snapshot.memoryMaxMb} MB max " +
                                "(heap class ${snapshot.heapClassMb} MB)",
                        ),
                    ),
            ),
            DiagnosticsSection(
                kind = DiagnosticsSectionKind.VOICE,
                rows = voiceRows(voice),
            ),
        )

    fun format(
        snapshot: DiagnosticsSnapshot,
        voice: VoiceMetrics = VoiceMetrics(),
    ): String =
        (
            listOf(header(snapshot)) +
                sections(snapshot, voice).flatMap { section ->
                    section.rows.map { "${it.label}: ${it.value}" }
                }
        ).joinToString("\n")

    private fun voiceRows(voice: VoiceMetrics): List<DiagnosticsRow> {
        val availability =
            when (voice.onDeviceSttAvailable) {
                true -> "on-device STT available"
                false -> "on-device STT unavailable"
                null -> "on-device STT not checked"
            }
        val foregroundService =
            when {
                voice.foregroundStartRefused -> "start refused"
                voice.microphoneActive && voice.playbackActive -> "microphone + mediaPlayback"
                voice.microphoneActive -> "microphone"
                voice.playbackActive -> "mediaPlayback"
                else -> "none"
            }
        return listOf(
            DiagnosticsRow("Speech", availability),
            DiagnosticsRow("Last STT", voice.lastSttMs?.let { "$it ms" } ?: "not measured"),
            DiagnosticsRow("Last TTS start", voice.lastTtsStartMs?.let { "$it ms" } ?: "not measured"),
            DiagnosticsRow("Foreground service", foregroundService),
        )
    }
}
