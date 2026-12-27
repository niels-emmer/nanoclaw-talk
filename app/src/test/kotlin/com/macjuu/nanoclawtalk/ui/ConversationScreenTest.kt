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
import org.junit.Assert.assertEquals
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
        onSend: (String) -> Unit = {},
        onOpenSettings: () -> Unit = {},
        onRetry: () -> Unit = {},
    ) {
        compose.setContent {
            MaterialTheme {
                ConversationScreenContent(
                    state = state,
                    onOpenSettings = onOpenSettings,
                    onOpenDiagnostics = {},
                    onSend = onSend,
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
                        ChatItem("m-2", Sender.USER, "hello"),
                        ChatItem("m-3", Sender.REPLY, "hi there"),
                        ChatItem("m-4", Sender.USER, "next question"),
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
    fun `typing and tapping send emits the draft`() {
        var sent: String? = null
        show(ConversationUiState(), onSend = { sent = it })

        compose.onNodeWithText("Send").assertIsNotEnabled()
        compose.onNode(hasSetTextAction()).performTextInput("hello host")
        compose.onNodeWithText("Send").performClick()
        compose.waitForIdle()

        assertEquals("hello host", sent)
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
        assertEquals(true, retried)
    }
}
