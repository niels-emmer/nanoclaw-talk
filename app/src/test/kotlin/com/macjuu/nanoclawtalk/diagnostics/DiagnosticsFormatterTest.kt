package com.macjuu.nanoclawtalk.diagnostics

import com.macjuu.nanoclawtalk.push.PushMetrics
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
            Push distributor: none
            Push registration: not registered
            Push endpoint: not sent
            Push last wake: never; sync not checked; speech none
            """.trimIndent(),
            DiagnosticsFormatter.format(snapshot, voice),
        )
    }

    @Test
    fun `formats push wake measurements without the endpoint or any content`() {
        val push =
            PushMetrics(
                distributor = "io.heckel.ntfy",
                registered = true,
                endpointUploaded = true,
                lastSyncOk = true,
                lastOutcome = "spoke",
            )
        val report = DiagnosticsFormatter.format(snapshot, push = push)
        val text = report.lines()
        assertEquals("Push distributor: io.heckel.ntfy", text[9])
        assertEquals("Push registration: registered", text[10])
        assertEquals("Push endpoint: sent", text[11])
        assertEquals("Push last wake: never; sync ok; speech spoke", text[12])
        assertEquals(false, report.contains("https://"))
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
        val push = PushMetrics(distributor = "io.heckel.ntfy", registered = true, endpointUploaded = true)
        val sections = DiagnosticsFormatter.sections(snapshot, voice, push)
        assertEquals(
            listOf(DiagnosticsSectionKind.APP, DiagnosticsSectionKind.VOICE, DiagnosticsSectionKind.PUSH),
            sections.map { it.kind },
        )
        val flat = sections.flatMap { section -> section.rows.map { "${it.label}: ${it.value}" } }
        val report = DiagnosticsFormatter.format(snapshot, voice, push).lines()
        assertEquals(DiagnosticsFormatter.header(snapshot), report.first())
        assertEquals(flat, report.drop(1))
        assertEquals(12, flat.size)
    }
}
