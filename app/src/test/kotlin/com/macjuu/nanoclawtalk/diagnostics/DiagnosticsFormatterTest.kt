package com.macjuu.nanoclawtalk.diagnostics

import com.macjuu.nanoclawtalk.voice.VoiceMetrics
import org.junit.Assert.assertEquals
import org.junit.Test

class DiagnosticsFormatterTest {
    private val snapshot =
        DiagnosticsSnapshot(
            appVersionName = "0.3.0",
            appVersionCode = 3,
            manufacturer = "Google",
            model = "Pixel 9",
            androidRelease = "16",
            sdkInt = 36,
            supportedAbis = listOf("arm64-v8a", "armeabi-v7a"),
            memoryUsedMb = 42,
            memoryMaxMb = 256,
            heapClassMb = 192,
        )

    @Test
    fun `formats the snapshot with voice measurements as stable plain text`() {
        val voice =
            VoiceMetrics(
                onDeviceSttAvailable = true,
                lastSttMs = 1234,
                lastTtsStartMs = 250,
                microphoneActive = false,
                playbackActive = true,
            )

        assertEquals(
            """
            NanoClaw Talk 0.3.0 (3)
            Device: Google Pixel 9
            Android: 16 (API 36)
            ABIs: arm64-v8a, armeabi-v7a
            Memory: 42 MB used of 256 MB max (heap class 192 MB)
            Speech: on-device STT available
            Last STT: 1234 ms
            Last TTS start: 250 ms
            Foreground service: mediaPlayback
            """.trimIndent(),
            DiagnosticsFormatter.format(snapshot, voice),
        )
    }

    @Test
    fun `formats unmeasured voice facts honestly`() {
        val lines = DiagnosticsFormatter.format(snapshot).lines()
        assertEquals("Speech: on-device STT not checked", lines[5])
        assertEquals("Last STT: not measured", lines[6])
        assertEquals("Last TTS start: not measured", lines[7])
        assertEquals("Foreground service: none", lines[8])
    }

    @Test
    fun `sections are the single source and their rows flatten to the report`() {
        val voice = VoiceMetrics(onDeviceSttAvailable = true, lastTtsStartMs = 250)
        val sections = DiagnosticsFormatter.sections(snapshot, voice)
        assertEquals(
            listOf(DiagnosticsSectionKind.APP, DiagnosticsSectionKind.VOICE),
            sections.map { it.kind },
        )
        val flat = sections.flatMap { section -> section.rows.map { "${it.label}: ${it.value}" } }
        val report = DiagnosticsFormatter.format(snapshot, voice).lines()
        assertEquals(DiagnosticsFormatter.header(snapshot), report.first())
        assertEquals(flat, report.drop(1))
        assertEquals(8, flat.size)
    }
}
