package com.macjuu.nanoclawtalk.settings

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
class SettingsScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private fun show(
        state: SettingsUiState = SettingsUiState(serverUrl = "https://host.test", hasToken = true),
        onServerUrlChange: (String) -> Unit = {},
        onTokenChange: (String) -> Unit = {},
        onToggleTokenVisibility: () -> Unit = {},
        onSave: () -> Unit = {},
        onTestConnection: () -> Unit = {},
        onBack: () -> Unit = {},
        onOpenDiagnostics: () -> Unit = {},
    ) {
        compose.setContent {
            NanoClawTalkTheme(darkTheme = false) {
                SettingsScreenContent(
                    state = state,
                    onBack = onBack,
                    onServerUrlChange = onServerUrlChange,
                    onTokenChange = onTokenChange,
                    onToggleTokenVisibility = onToggleTokenVisibility,
                    onSave = onSave,
                    onTestConnection = onTestConnection,
                    onOpenDiagnostics = onOpenDiagnostics,
                    versionLabel = "0.4.0 (4)",
                )
            }
        }
    }

    @Test
    fun `shows connection voice and about cards with version and diagnostics link`() {
        var diagnostics = false
        show(onOpenDiagnostics = { diagnostics = true })

        compose.onNodeWithText("CONNECTION").assertIsDisplayed()
        compose.onNodeWithText("VOICE").assertIsDisplayed()
        compose.onNodeWithText("ABOUT").assertIsDisplayed()
        compose.onNodeWithText("0.4.0 (4)").assertIsDisplayed()
        compose.onNodeWithText("Open diagnostics").performClick()
        compose.waitForIdle()
        assertTrue(diagnostics)
    }

    @Test
    fun `token visibility toggle shows the token control and invokes the callback`() {
        var toggles = 0
        show(onToggleTokenVisibility = { toggles++ })

        compose.onNodeWithContentDescription("Show token").performClick()
        compose.waitForIdle()
        assertEquals(1, toggles)
    }

    @Test
    fun `a visible token offers the hide control`() {
        show(state = SettingsUiState(serverUrl = "https://host.test", hasToken = true, tokenVisible = true))
        compose.onNodeWithContentDescription("Hide token").assertIsDisplayed()
    }

    @Test
    fun `save and test connection buttons invoke their callbacks`() {
        var saved = 0
        var tested = 0
        show(onSave = { saved++ }, onTestConnection = { tested++ })

        compose.onNodeWithText("Test connection").performClick()
        compose.onNodeWithText("Save").performClick()
        compose.waitForIdle()

        assertEquals(1, tested)
        assertEquals(1, saved)
    }

    @Test
    fun `a successful connection test result is rendered inline`() {
        show(state = SettingsUiState(serverUrl = "https://host.test", testResult = ConnectionTestResult.OK))
        compose.onNodeWithText("Connection OK").assertIsDisplayed()
    }

    @Test
    fun `a validation error is rendered inline`() {
        show(
            state =
                SettingsUiState(
                    serverUrl = "http://host.test",
                    error = SettingsError.CLEARTEXT_URL,
                ),
        )
        compose.onNodeWithText("Use HTTPS. Plain HTTP is only allowed for localhost.").assertIsDisplayed()
    }

    @Test
    fun `back button invokes the callback`() {
        var back = 0
        show(onBack = { back++ })
        compose.onNodeWithContentDescription("Back").performClick()
        compose.waitForIdle()
        assertEquals(1, back)
    }
}
