package com.macjuu.nanoclawtalk.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Test

class DiagnosticsFormatterTest {
    @Test
    fun `formats the snapshot as stable plain text`() {
        val snapshot =
            DiagnosticsSnapshot(
                appVersionName = "0.1.0",
                appVersionCode = 1,
                manufacturer = "Google",
                model = "Pixel 9",
                androidRelease = "16",
                sdkInt = 36,
                supportedAbis = listOf("arm64-v8a", "armeabi-v7a"),
            )

        assertEquals(
            """
            NanoClaw Talk 0.1.0 (1)
            Device: Google Pixel 9
            Android 16 (API 36)
            ABIs: arm64-v8a, armeabi-v7a
            """.trimIndent(),
            DiagnosticsFormatter.format(snapshot),
        )
    }
}
