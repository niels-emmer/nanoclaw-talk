package com.macjuu.nanoclawtalk.diagnostics

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.macjuu.nanoclawtalk.ui.theme.NanoClawTalkTheme
import com.macjuu.nanoclawtalk.voice.VoiceMetrics
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w392dp-h900dp-xhdpi")
class DiagnosticsScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val snapshot =
        DiagnosticsSnapshot(
            appVersionName = "0.4.0",
            appVersionCode = 4,
            manufacturer = "samsung",
            model = "SM-S928B",
            androidRelease = "16",
            sdkInt = 36,
            supportedAbis = listOf("arm64-v8a"),
            memoryUsedMb = 42,
            memoryMaxMb = 256,
            heapClassMb = 192,
        )
    private val voice = VoiceMetrics(onDeviceSttAvailable = true, lastSttMs = 1234, lastTtsStartMs = 250)

    private fun show(
        onCopy: () -> Unit = {},
        onShare: () -> Unit = {},
    ) {
        val sections = DiagnosticsFormatter.sections(snapshot, voice)
        val report = DiagnosticsFormatter.format(snapshot, voice)
        compose.setContent {
            NanoClawTalkTheme(darkTheme = false) {
                DiagnosticsScreenContent(
                    snapshot = snapshot,
                    sections = sections,
                    report = report,
                    onBack = {},
                    onCopy = onCopy,
                    onShare = onShare,
                )
            }
        }
    }

    @Test
    fun `renders sectioned cards with the unchanged voice numbers`() {
        show()

        compose.onNodeWithText("APP").assertIsDisplayed()
        compose.onNodeWithText("VOICE").assertIsDisplayed()
        compose.onNodeWithText("REPORT").assertIsDisplayed()
        compose.onNodeWithText("samsung SM-S928B").assertIsDisplayed()
        compose.onNodeWithText("on-device STT available").assertIsDisplayed()
        compose.onNodeWithText("1234 ms").assertIsDisplayed()
        compose.onNodeWithText("250 ms").assertIsDisplayed()
    }

    @Test
    fun `the copy button invokes its callback`() {
        var copied = 0
        show(onCopy = { copied++ })

        compose.onNodeWithText("Copy").performScrollTo().performClick()
        compose.waitForIdle()

        assertEquals(1, copied)
    }

    @Test
    fun `the share button invokes its callback`() {
        var shared = 0
        show(onShare = { shared++ })

        compose.onNodeWithText("Share").performScrollTo().performClick()
        compose.waitForIdle()

        assertEquals(1, shared)
    }
}
