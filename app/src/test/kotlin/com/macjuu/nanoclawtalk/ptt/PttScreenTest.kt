package com.macjuu.nanoclawtalk.ptt

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.macjuu.nanoclawtalk.ui.theme.NanoClawTalkTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w392dp-h850dp-xhdpi")
class PttScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private fun show(
        state: PttUiState,
        onAllowMicrophone: () -> Unit = {},
        onStop: () -> Unit = {},
        onCancel: () -> Unit = {},
        onStart: () -> Unit = {},
        onOpenComposer: () -> Unit = {},
        onTakePhoto: () -> Unit = {},
    ) {
        compose.setContent {
            NanoClawTalkTheme(darkTheme = false) {
                PttScreenContent(
                    state = state,
                    onAllowMicrophone = onAllowMicrophone,
                    onStop = onStop,
                    onCancel = onCancel,
                    onStart = onStart,
                    onOpenComposer = onOpenComposer,
                    onTakePhoto = onTakePhoto,
                )
            }
        }
    }

    @Test
    fun `the permission ask offers one button`() {
        var allowed = false
        show(PttUiState(phase = PttPhase.NEED_PERMISSION), onAllowMicrophone = { allowed = true })

        compose.onNodeWithText("Microphone access needed").assertIsDisplayed()
        compose.onNodeWithText("Allow microphone").performClick()
        compose.waitForIdle()
        assertTrue(allowed)
    }

    @Test
    fun `listening shows the partial transcript and stop and cancel controls`() {
        var stopped = 0
        var cancelled = 0
        show(
            PttUiState(phase = PttPhase.LISTENING, partial = "call the dentist"),
            onStop = { stopped++ },
            onCancel = { cancelled++ },
        )

        compose.onNodeWithText("Listening…").assertIsDisplayed()
        compose.onNodeWithText("call the dentist").assertIsDisplayed()
        compose.onNodeWithText("Stop").performClick()
        compose.onNodeWithContentDescription("Cancel").performClick()
        compose.waitForIdle()
        assertEquals(1, stopped)
        assertEquals(1, cancelled)
    }

    @Test
    fun `listening offers the keyboard and camera hand-off beside stop`() {
        var typed = 0
        var photo = 0
        show(
            PttUiState(phase = PttPhase.LISTENING, partial = "call the dentist"),
            onOpenComposer = { typed++ },
            onTakePhoto = { photo++ },
        )

        compose.onNodeWithContentDescription("Type instead").assertIsDisplayed().performClick()
        compose.onNodeWithContentDescription("Take a photo").assertIsDisplayed().performClick()
        compose.waitForIdle()
        assertEquals(1, typed)
        assertEquals(1, photo)
    }

    @Test
    fun `the ready phase waits for a tap before listening`() {
        var started = 0
        show(PttUiState(phase = PttPhase.READY), onStart = { started++ })

        compose.onNodeWithText("Tap to talk").assertIsDisplayed()
        compose.onNodeWithText("Only the hardware-key entry starts listening on its own.").assertIsDisplayed()
        compose.onNodeWithContentDescription("Talk").performClick()
        compose.waitForIdle()
        assertEquals(1, started)
    }

    @Test
    fun `an error phase explains what went wrong`() {
        show(PttUiState(phase = PttPhase.ERROR, error = PttError.TOO_LONG))
        compose.onNodeWithText("That message is too long.").assertIsDisplayed()
    }
}
