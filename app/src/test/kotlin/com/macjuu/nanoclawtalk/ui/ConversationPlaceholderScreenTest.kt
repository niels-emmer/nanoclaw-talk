package com.macjuu.nanoclawtalk.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The placeholder screen's wiring, asserted through a real composition under
 * Robolectric. The SDK is pinned below the target: Espresso's event injector
 * reflects into `InputManager.getInstance()`, removed in API 34, so a Compose
 * test on the default Robolectric SDK dies in the rule's setup.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ConversationPlaceholderScreenTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `shows the not connected title and the settings action`() {
        compose.setContent {
            MaterialTheme {
                ConversationPlaceholderScreen(onOpenSettings = {}, onOpenDiagnostics = {})
            }
        }

        compose.onNodeWithText("Not connected yet").assertIsDisplayed()
        compose.onNodeWithText("Settings").assertIsDisplayed()
        compose.onNodeWithText("Diagnostics").assertIsDisplayed()
    }

    @Test
    fun `the settings action invokes the callback`() {
        var opened = false
        compose.setContent {
            MaterialTheme {
                ConversationPlaceholderScreen(
                    onOpenSettings = { opened = true },
                    onOpenDiagnostics = {},
                )
            }
        }

        compose.onNodeWithText("Settings").performClick()
        compose.waitForIdle()
        assertTrue(opened)
    }
}
