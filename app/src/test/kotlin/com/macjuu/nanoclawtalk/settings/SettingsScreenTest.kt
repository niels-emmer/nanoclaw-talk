package com.macjuu.nanoclawtalk.settings

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import com.macjuu.nanoclawtalk.ui.theme.NanoClawTalkTheme
import com.macjuu.nanoclawtalk.voice.TtsEngineOption
import com.macjuu.nanoclawtalk.voice.TtsStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w392dp-h1200dp-xhdpi")
class SettingsScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val defaultEngines =
        listOf(
            TtsEngineOption("com.samsung.SMT", "Samsung text-to-speech engine", isSystemDefault = true),
            TtsEngineOption(
                "com.google.android.tts",
                "Speech Recognition and Synthesis from Google",
                isSystemDefault = false,
            ),
        )

    private fun show(
        state: SettingsUiState =
            SettingsUiState(
                serverUrl = "https://host.test",
                hasToken = true,
                ntfy =
                    NtfyUiState(
                        serverUrl = "https://ntfy.example.com",
                        topic = "nanoclaw-topic",
                        username = "user",
                        hasPassword = true,
                    ),
                ttsStatus = TtsStatus(available = true, engine = "Test TTS", englishVoice = true),
                ttsEngines = defaultEngines,
            ),
        onServerUrlChange: (String) -> Unit = {},
        onPublicUrlChange: (String) -> Unit = {},
        onConnectionModeChange: (ConnectionMode) -> Unit = {},
        onTokenChange: (String) -> Unit = {},
        onToggleTokenVisibility: () -> Unit = {},
        onSave: () -> Unit = {},
        onTestConnection: () -> Unit = {},
        onBack: () -> Unit = {},
        onOpenDiagnostics: () -> Unit = {},
        onNtfyServerUrlChange: (String) -> Unit = {},
        onNtfyTopicChange: (String) -> Unit = {},
        onNtfyUsernameChange: (String) -> Unit = {},
        onNtfyPasswordChange: (String) -> Unit = {},
        onNtfyTokenChange: (String) -> Unit = {},
        onNtfyTest: () -> Unit = {},
        onNtfySave: () -> Unit = {},
        onNtfyClearPassword: () -> Unit = {},
        onNtfyClearToken: () -> Unit = {},
        onThemeModeChange: (ThemeMode) -> Unit = {},
        onSpeechRateChange: (Float) -> Unit = {},
        onSpeakPolicyChange: (SpeakPolicy) -> Unit = {},
        onTtsEngineChange: (String?) -> Unit = {},
        onOpenSystemTts: () -> Unit = {},
    ) {
        compose.setContent {
            NanoClawTalkTheme(darkTheme = false) {
                SettingsScreenContent(
                    state = state,
                    onBack = onBack,
                    onServerUrlChange = onServerUrlChange,
                    onPublicUrlChange = onPublicUrlChange,
                    onConnectionModeChange = onConnectionModeChange,
                    onTokenChange = onTokenChange,
                    onToggleTokenVisibility = onToggleTokenVisibility,
                    onSave = onSave,
                    onTestConnection = onTestConnection,
                    onOpenDiagnostics = onOpenDiagnostics,
                    onNtfyServerUrlChange = onNtfyServerUrlChange,
                    onNtfyTopicChange = onNtfyTopicChange,
                    onNtfyUsernameChange = onNtfyUsernameChange,
                    onNtfyPasswordChange = onNtfyPasswordChange,
                    onNtfyTokenChange = onNtfyTokenChange,
                    onNtfyTest = onNtfyTest,
                    onNtfySave = onNtfySave,
                    onNtfyClearPassword = onNtfyClearPassword,
                    onNtfyClearToken = onNtfyClearToken,
                    onThemeModeChange = onThemeModeChange,
                    onSpeechRateChange = onSpeechRateChange,
                    onSpeakPolicyChange = onSpeakPolicyChange,
                    onTtsEngineChange = onTtsEngineChange,
                    onOpenSystemTts = onOpenSystemTts,
                    versionLabel = "0.6.4 (10)",
                )
            }
        }
    }

    @Test
    fun `shows connection notifications voice appearance and about cards`() {
        var diagnostics = false
        show(onOpenDiagnostics = { diagnostics = true })

        compose.onNodeWithText("CONNECTION").assertIsDisplayed()
        compose.onNodeWithText("NOTIFICATIONS").assertIsDisplayed()
        compose.onNodeWithText("VOICE").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("APPEARANCE").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("ABOUT").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("0.6.4 (10)").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Open diagnostics").performScrollTo().performClick()
        compose.waitForIdle()
        assertTrue(diagnostics)
    }

    @Test
    fun `connection method defaults to tailscale and the public chip invokes the callback`() {
        var mode: ConnectionMode? = null
        show(onConnectionModeChange = { mode = it })

        compose.onNodeWithTag("connection_mode_tailscale").assertIsSelected()
        compose.onNodeWithTag("connection_mode_public").performClick()
        compose.waitForIdle()
        assertEquals(ConnectionMode.PUBLIC, mode)
    }

    @Test
    fun `public mode shows the public url field, its note and edits that field`() {
        var url = ""
        show(
            state =
                SettingsUiState(
                    serverUrl = "https://host.test",
                    publicUrl = "https://public.test",
                    connectionMode = ConnectionMode.PUBLIC,
                ),
            onPublicUrlChange = { url = it },
        )

        compose.onNodeWithTag("connection_mode_public").assertIsSelected()
        compose.onNodeWithText("Public URL").assertIsDisplayed()
        compose
            .onNodeWithText(
                "Reachable from the internet without Tailscale — secured by HTTPS and your access " +
                    "token. Use it when Tailscale has to be off (for example with Android Auto). " +
                    "Both methods use the same access token.",
            ).assertIsDisplayed()
        compose.onNodeWithText("https://public.test").performTextReplacement("https://other.test")
        compose.waitForIdle()
        assertEquals("https://other.test", url)
    }

    @Test
    fun `the connection buttons are labelled Test and Save and invoke their callbacks`() {
        var saved = 0
        var tested = 0
        show(onSave = { saved++ }, onTestConnection = { tested++ })

        compose.onNodeWithTag("connection_test").assertTextContains("Test").performClick()
        compose.onNodeWithTag("connection_save").assertTextContains("Save").performClick()
        compose.waitForIdle()

        assertEquals(1, tested)
        assertEquals(1, saved)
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
        show(
            state =
                SettingsUiState(
                    serverUrl = "https://host.test",
                    hasToken = true,
                    tokenVisible = true,
                ),
        )
        compose.onNodeWithContentDescription("Hide token").assertIsDisplayed()
    }

    @Test
    fun `a successful connection test result is rendered inline`() {
        show(
            state =
                SettingsUiState(
                    serverUrl = "https://host.test",
                    testResult = ConnectionTestResult.OK,
                ),
        )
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
    fun `notification test and save buttons invoke their callbacks and show results`() {
        var tested = 0
        var saved = 0
        show(
            state =
                SettingsUiState(
                    ntfy =
                        NtfyUiState(
                            serverUrl = "https://ntfy.example.com",
                            topic = "nanoclaw-topic",
                            testResult = NtfyTestResult.SENT,
                            saved = true,
                        ),
                ),
            onNtfyTest = { tested++ },
            onNtfySave = { saved++ },
        )

        compose.onNodeWithTag("ntfy_test").performScrollTo().performClick()
        compose.onNodeWithTag("ntfy_save").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(1, tested)
        assertEquals(1, saved)
        compose.onNodeWithText("Test notification sent — check the ntfy app on this topic.").assertIsDisplayed()
        compose.onNodeWithText("Notification settings saved").assertIsDisplayed()
    }

    @Test
    fun `a token loaded from the host shows the from-host hint`() {
        show(
            state =
                SettingsUiState(
                    ntfy =
                        NtfyUiState(
                            serverUrl = "https://ntfy.example.com",
                            topic = "nanoclaw-topic",
                            tokenInput = "tk_host",
                            tokenFromHost = true,
                        ),
                ),
        )
        compose
            .onNodeWithText("Loaded from your host — Save to store it on this device")
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun `stored notification secrets offer a clear action`() {
        var cleared = 0
        show(
            state =
                SettingsUiState(
                    ntfy = NtfyUiState(serverUrl = "https://ntfy.example.com", topic = "t", hasToken = true),
                ),
            onNtfyClearToken = { cleared++ },
        )
        compose.onNodeWithText("Clear stored access token").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(1, cleared)
    }

    @Test
    fun `voice card shows the tts engine status and policy selection`() {
        var policy: SpeakPolicy? = null
        show(onSpeakPolicyChange = { policy = it })

        compose.onNodeWithText("Available — Test TTS").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("English voice available").assertIsDisplayed()
        compose.onNodeWithText("Never").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(SpeakPolicy.NEVER, policy)
    }

    @Test
    fun `the engine picker lists installed engines and invokes the callback`() {
        var chosen: String? = "unset"
        show(onTtsEngineChange = { chosen = it })

        compose.onNodeWithText("ENGINE").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("System default — Samsung text-to-speech engine").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Speech Recognition and Synthesis from Google").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals("com.google.android.tts", chosen)
    }

    @Test
    fun `an unavailable tts engine is reported`() {
        show(
            state =
                SettingsUiState(
                    ttsStatus = TtsStatus(available = false),
                ),
        )
        compose
            .onNodeWithText("Not available — enable or install a TTS engine")
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun `theme chips invoke the mode callback`() {
        var mode: ThemeMode? = null
        show(onThemeModeChange = { mode = it })

        compose.onNodeWithText("Dark").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(ThemeMode.DARK, mode)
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
