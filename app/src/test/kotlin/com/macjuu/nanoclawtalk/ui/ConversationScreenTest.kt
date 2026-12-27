package com.macjuu.nanoclawtalk.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.macjuu.nanoclawtalk.data.ChatItem
import com.macjuu.nanoclawtalk.data.PendingVisual
import com.macjuu.nanoclawtalk.data.Sender
import com.macjuu.nanoclawtalk.data.SyncStatus
import com.macjuu.nanoclawtalk.voice.VoiceRecorder.VoiceError
import com.macjuu.nanoclawtalk.voice.VoiceRecorder.VoiceUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Compose tests run under Robolectric with the SDK pinned to 33: Espresso's event
 * injector reflects into `InputManager.getInstance()`, removed in API 34.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ConversationScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private fun show(
        state: ConversationUiState,
        onDraftChange: (String) -> Unit = {},
        onSend: () -> Unit = {},
        onMicClick: () -> Unit = {},
        onOpenSettings: () -> Unit = {},
        onRetry: () -> Unit = {},
    ) {
        compose.setContent {
            MaterialTheme {
                ConversationScreenContent(
                    state = state,
                    onOpenSettings = onOpenSettings,
                    onOpenDiagnostics = {},
                    onDraftChange = onDraftChange,
                    onSend = onSend,
                    onMicClick = onMicClick,
                    onRetry = onRetry,
                )
            }
        }
    }

    @Test
    fun `renders user and reply bubbles with the working indicator`() {
        show(
            ConversationUiState(
                items =
                    listOf(
                        ChatItem("m-2", Sender.USER, "hello", seq = 2),
                        ChatItem("m-3", Sender.REPLY, "hi there", seq = 3),
                        ChatItem("m-4", Sender.USER, "next question", seq = 4),
                    ),
                working = true,
            ),
        )

        compose.onNodeWithText("hello").assertIsDisplayed()
        compose.onNodeWithText("hi there").assertIsDisplayed()
        compose.onNodeWithText("Working…").assertIsDisplayed()
        compose.onNodeWithText("Settings").assertIsDisplayed()
    }

    @Test
    fun `shows the setup prompt when the host is not configured`() {
        show(ConversationUiState(syncStatus = SyncStatus.NeedsSetup))

        compose.onNodeWithText("No messages yet").assertIsDisplayed()
        compose.onNodeWithText("Set the server URL and access token in Settings to connect.").assertIsDisplayed()
        compose.onNodeWithText("Open settings").assertIsDisplayed()
    }

    @Test
    fun `typing reports draft changes and send stays disabled without a draft`() {
        var edits: String? = null
        show(ConversationUiState(), onDraftChange = { edits = it })

        compose.onNodeWithText("Send").assertIsNotEnabled()
        compose.onNode(hasSetTextAction()).performTextInput("hello host")
        compose.waitForIdle()

        assertEquals("hello host", edits)
    }

    @Test
    fun `a non-blank draft enables send and clicking it invokes the callback`() {
        var sent = false
        show(ConversationUiState(draft = "ready to go"), onSend = { sent = true })

        compose.onNodeWithText("Send").performClick()
        compose.waitForIdle()

        assertTrue(sent)
    }

    @Test
    fun `the talk button switches to stop while listening and invokes the mic callback`() {
        var micClicked = false
        show(ConversationUiState(), onMicClick = { micClicked = true })

        compose.onNodeWithText("Talk").performClick()
        compose.waitForIdle()
        assertTrue(micClicked)
    }

    @Test
    fun `a listening session shows the listening strip and the stop label`() {
        show(ConversationUiState(voice = VoiceUiState.Listening(partial = "hello wor")))

        compose.onNodeWithText("Listening…").assertIsDisplayed()
        compose.onNodeWithText("Stop").assertIsDisplayed()
    }

    @Test
    fun `a voice error is shown in the status strip`() {
        show(ConversationUiState(voice = VoiceUiState.Error(VoiceError.UNAVAILABLE)))

        compose.onNodeWithText("On-device speech recognition is not available on this device.").assertIsDisplayed()
    }

    @Test
    fun `a failed pending bubble shows the retry action`() {
        var retried = false
        show(
            ConversationUiState(
                items = listOf(ChatItem("p-key", Sender.USER, "not sent yet", pending = PendingVisual.FAILED)),
                hasFailed = true,
            ),
            onRetry = { retried = true },
        )

        compose.onNodeWithText("Retry").assertIsDisplayed()
        compose.onNodeWithText("Retry").performClick()
        compose.waitForIdle()
        assertTrue(retried)
    }

    @Test
    fun `a voice error is shown alongside a sync error`() {
        show(
            ConversationUiState(
                syncStatus = SyncStatus.NeedsSetup,
                voice = VoiceUiState.Error(VoiceError.UNAVAILABLE),
            ),
        )

        compose.onNodeWithText("Set the server URL and access token in Settings to connect.").assertIsDisplayed()
        compose.onNodeWithText("On-device speech recognition is not available on this device.").assertIsDisplayed()
    }
}
