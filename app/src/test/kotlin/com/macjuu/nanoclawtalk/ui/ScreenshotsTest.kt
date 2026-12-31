package com.macjuu.nanoclawtalk.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import com.github.takahirom.roborazzi.captureRoboImage
import com.macjuu.nanoclawtalk.data.ChatImage
import com.macjuu.nanoclawtalk.data.ChatItem
import com.macjuu.nanoclawtalk.data.ChatQuestion
import com.macjuu.nanoclawtalk.data.HostSession
import com.macjuu.nanoclawtalk.data.HostState
import com.macjuu.nanoclawtalk.data.PendingVisual
import com.macjuu.nanoclawtalk.data.QuestionOption
import com.macjuu.nanoclawtalk.data.Sender
import com.macjuu.nanoclawtalk.data.SyncStatus
import com.macjuu.nanoclawtalk.diagnostics.DiagnosticsFormatter
import com.macjuu.nanoclawtalk.diagnostics.DiagnosticsScreenContent
import com.macjuu.nanoclawtalk.diagnostics.DiagnosticsSnapshot
import com.macjuu.nanoclawtalk.ptt.PttError
import com.macjuu.nanoclawtalk.ptt.PttPhase
import com.macjuu.nanoclawtalk.ptt.PttScreenContent
import com.macjuu.nanoclawtalk.ptt.PttUiState
import com.macjuu.nanoclawtalk.push.PushMetrics
import com.macjuu.nanoclawtalk.settings.SettingsScreenContent
import com.macjuu.nanoclawtalk.settings.SettingsUiState
import com.macjuu.nanoclawtalk.ui.theme.NanoClawTalkTheme
import com.macjuu.nanoclawtalk.voice.VoiceMetrics
import com.macjuu.nanoclawtalk.voice.VoiceRecorder
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale

/**
 * Reference screenshots for the three screens (light + dark, plus fontScale 1.5), recorded
 * and verified in the Linux build container via Roborazzi native graphics.
 *
 * Goldens live in `app/src/test/screenshots/`; the default test run verifies them. Record with
 * `-Proborazzi.test.record=true`, which writes to `build/outputs/roborazzi/goldens/` (copied
 * back by scripts/android-build.sh) so the files can be copied into the source tree.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], qualifiers = "w392dp-h850dp-xhdpi")
class ScreenshotsTest {
    @get:Rule
    val compose = createComposeRule()

    private val today = LocalDate.of(2026, 12, 27)
    private val utc = ZoneOffset.UTC
    private val now: Instant = Instant.parse("2026-12-27T09:45:00Z")
    private lateinit var previousLocale: Locale

    @org.junit.Before
    fun pinLocale() {
        previousLocale = Locale.getDefault()
        Locale.setDefault(Locale.US)
    }

    @org.junit.After
    fun restoreLocale() {
        Locale.setDefault(previousLocale)
    }

    private fun golden(name: String): String =
        if (System.getProperty("roborazzi.test.record") == "true") {
            "build/outputs/roborazzi/goldens/$name.png"
        } else {
            "src/test/screenshots/$name.png"
        }

    private fun shoot(
        name: String,
        dark: Boolean,
        fontScale: Float = 1f,
        beforeCapture: () -> Unit = {},
        content: @Composable () -> Unit,
    ) {
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                NanoClawTalkTheme(darkTheme = dark) { content() }
            }
        }
        compose.waitForIdle()
        beforeCapture()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage(golden(name))
    }

    private fun conversation(
        state: ConversationUiState,
        imageLoader: suspend (ChatImage) -> ImageBitmap? = { null },
    ): @Composable () -> Unit =
        {
            ConversationScreenContent(
                state = state,
                onOpenSettings = {},
                onOpenDiagnostics = {},
                onDraftChange = {},
                onSend = {},
                onOrbClick = {},
                onRetry = {},
                imageLoader = imageLoader,
                today = today,
                zone = utc,
                now = now,
            )
        }

    private fun samplePhoto(): ImageBitmap {
        val bitmap = Bitmap.createBitmap(96, 72, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(0xFF2DD4BF.toInt())
        canvas.drawRect(0f, 44f, 96f, 72f, Paint().apply { color = 0xFF161B22.toInt() })
        return bitmap.asImageBitmap()
    }

    @Test
    fun conversationPhotoDark() =
        shoot(
            "conversation-photo-dark",
            dark = true,
            content =
                conversation(
                    state =
                        populatedState().copy(
                            items =
                                listOf(
                                    ChatItem(
                                        "p-photo",
                                        Sender.USER,
                                        "What is this?",
                                        timestamp = "2026-12-27 09:42:00",
                                        image = ChatImage.Local("/photos/sample.jpg"),
                                    ),
                                    ChatItem(
                                        "m-5",
                                        Sender.REPLY,
                                        "A teal block on a dark floor.",
                                        seq = 5,
                                        timestamp = "2026-12-27 09:42:08",
                                    ),
                                ),
                        ),
                    imageLoader = { samplePhoto() },
                ),
        )

    private val populatedItems =
        listOf(
            ChatItem("m-1", Sender.USER, "What's on my plate today?", seq = 1, timestamp = "2026-12-27 09:40:00"),
            ChatItem(
                "m-2",
                Sender.REPLY,
                "**Two things:** the build is green and the release notes are drafted. Want me to tag `v0.4.0`?",
                seq = 2,
                timestamp = "2026-12-27 09:40:12",
            ),
            ChatItem(
                "m-3",
                Sender.USER,
                "Yes — and remind me to call the dentist at 4.",
                seq = 3,
                timestamp = "2026-12-27 09:41:05",
            ),
            ChatItem(
                "m-4",
                Sender.REPLY,
                "Tagged. Here is the release command I ran:\n\n```sh\ngit tag -a v0.4.0 -m \"Slice 4\"\n```\n\nI'll remind you at 16:00.",
                seq = 4,
                timestamp = "2026-12-27 09:41:20",
            ),
        )

    private fun populatedState(draft: String = ""): ConversationUiState =
        ConversationUiState(
            hostLabel = "your-host.tailnet.ts.net",
            items = populatedItems,
            draft = draft,
        )

    @Test
    fun conversationEmptyLight() =
        shoot(
            "conversation-empty-light",
            dark = false,
            content = conversation(populatedState().copy(items = emptyList())),
        )

    @Test
    fun conversationEmptyDark() =
        shoot(
            "conversation-empty-dark",
            dark = true,
            content = conversation(populatedState().copy(items = emptyList())),
        )

    @Test
    fun conversationPopulatedLight() =
        shoot("conversation-populated-light", dark = false, content = conversation(populatedState()))

    @Test
    fun conversationPopulatedDark() =
        shoot("conversation-populated-dark", dark = true, content = conversation(populatedState()))

    private val sessions =
        listOf(
            HostSession("sess-2", "2026-12-27T09:30:00Z", active = true),
            HostSession("sess-1", "2026-12-26T14:05:00Z", active = false),
        )

    @Test
    fun conversationSessionsLight() =
        shoot(
            "conversation-sessions-light",
            dark = false,
            beforeCapture = {
                compose.onNodeWithContentDescription("More options").performClick()
                compose.waitForIdle()
                compose.onNodeWithText("Sessions").performClick()
                compose.waitForIdle()
            },
            content = conversation(populatedState().copy(sessions = sessions)),
        )

    @Test
    fun conversationArchivedLight() =
        shoot(
            "conversation-archived-light",
            dark = false,
            content =
                conversation(
                    populatedState().copy(
                        sessions = sessions,
                        selectedSessionId = "sess-1",
                        archived = true,
                    ),
                ),
        )

    @Test
    fun conversationStateLight() =
        shoot(
            "conversation-state-light",
            dark = false,
            content =
                conversation(
                    populatedState().copy(
                        hostState =
                            HostState(
                                agent = "Marvin",
                                model = "claude-sonnet-4-5-20250929",
                                contextPercent = 12,
                                container = "idle",
                                lastActive = "2026-12-27T09:41:00Z",
                            ),
                    ),
                ),
        )

    @Test
    fun conversationSearchLight() =
        shoot(
            "conversation-search-light",
            dark = false,
            beforeCapture = {
                compose.onNodeWithContentDescription("More options").performClick()
                compose.waitForIdle()
                compose.onNodeWithText("Search").performClick()
                compose.waitForIdle()
                compose.onNodeWithContentDescription("Search this thread").performTextInput("release")
                compose.waitForIdle()
            },
            content = conversation(populatedState()),
        )

    private val questionItem =
        ChatItem(
            "m-3",
            Sender.REPLY,
            "Which repo should I look at?",
            seq = 3,
            timestamp = "2026-12-27 09:41:30",
            question =
                ChatQuestion(
                    questionId = "msg-1",
                    title = "Pick a repo",
                    text = "Which repo should I look at?",
                    options =
                        listOf(
                            QuestionOption("Talk", "talk-1"),
                            QuestionOption("Other", "other-2"),
                        ),
                ),
        )

    @Test
    fun conversationQuestionLight() =
        shoot(
            "conversation-question-light",
            dark = false,
            content = conversation(populatedState().copy(items = listOf(populatedItems[0], questionItem))),
        )

    @Test
    fun conversationQuestionDark() =
        shoot(
            "conversation-question-dark",
            dark = true,
            content = conversation(populatedState().copy(items = listOf(populatedItems[0], questionItem))),
        )

    @Test
    fun conversationListeningLight() =
        shoot(
            "conversation-listening-light",
            dark = false,
            content =
                conversation(
                    populatedState(draft = "remind me to call the").copy(
                        voice = VoiceRecorder.VoiceUiState.Listening(partial = "dentist at four"),
                    ),
                ),
        )

    @Test
    fun conversationFailedLight() =
        shoot(
            "conversation-failed-light",
            dark = false,
            content =
                conversation(
                    populatedState().copy(
                        items =
                            populatedItems +
                                ChatItem(
                                    "p-1",
                                    Sender.USER,
                                    "also book the train",
                                    pending = PendingVisual.FAILED,
                                ),
                        hasFailed = true,
                    ),
                ),
        )

    @Test
    fun conversationSetupLight() =
        shoot(
            "conversation-setup-light",
            dark = false,
            content =
                conversation(
                    ConversationUiState(syncStatus = SyncStatus.NeedsSetup),
                ),
        )

    @Test
    fun conversationWorkingDark() =
        shoot(
            "conversation-working-dark",
            dark = true,
            content = conversation(populatedState().copy(working = true)),
        )

    @Test
    fun conversationQueuedLight() =
        shoot(
            "conversation-queued-light",
            dark = false,
            content =
                conversation(
                    populatedState().copy(
                        items =
                            listOf(
                                populatedItems[0],
                                ChatItem("p-2", Sender.USER, "Are you there?", pending = PendingVisual.QUEUED),
                            ),
                    ),
                ),
        )

    @Test
    fun conversationStoppedLight() =
        shoot(
            "conversation-stopped-light",
            dark = false,
            content =
                conversation(
                    populatedState().copy(
                        items =
                            listOf(
                                populatedItems[0],
                                ChatItem(
                                    "m-2",
                                    Sender.REPLY,
                                    "",
                                    seq = 2,
                                    timestamp = "2026-12-27 09:40:20",
                                    notice = "cancelled",
                                ),
                            ),
                    ),
                ),
        )

    @Test
    fun conversationFontScale15Light() =
        shoot(
            "conversation-fontscale15-light",
            dark = false,
            fontScale = 1.5f,
            content = conversation(populatedState()),
        )

    @Test
    fun conversationFontScale20Dark() =
        shoot(
            "conversation-fontscale20-dark",
            dark = true,
            fontScale = 2f,
            content = conversation(populatedState()),
        )

    private val reactionItems =
        listOf(
            ChatItem(
                "m-2",
                Sender.REPLY,
                "**Two things:** the build is green and the release notes are drafted.",
                seq = 2,
                timestamp = "2026-12-27 09:40:12",
                reaction = "✅",
            ),
            ChatItem(
                "m-4",
                Sender.REPLY,
                "Tagged v0.4.0. I'll remind you at 16:00.",
                seq = 4,
                timestamp = "2026-12-27 09:41:20",
            ),
        )

    @Test
    fun conversationReactionsDark() =
        shoot(
            "conversation-reactions-dark",
            dark = true,
            beforeCapture = {
                compose.onNodeWithText("Tagged v0.4.0. I'll remind you at 16:00.").performTouchInput { longClick() }
            },
            content = conversation(populatedState().copy(items = reactionItems)),
        )

    @Test
    fun conversationReactionsLight() =
        shoot(
            "conversation-reactions-light",
            dark = false,
            beforeCapture = {
                compose.onNodeWithText("Tagged v0.4.0. I'll remind you at 16:00.").performTouchInput { longClick() }
            },
            content = conversation(populatedState().copy(items = reactionItems)),
        )

    private val settingsState =
        SettingsUiState(
            serverUrl = "https://your-host.tailnet.ts.net/nanoclaw",
            tokenInput = "",
            hasToken = true,
            testResult = null,
            ntfy =
                com.macjuu.nanoclawtalk.settings.NtfyUiState(
                    serverUrl = "https://ntfy.macjuu.com",
                    topic = "nanoclaw-example-topic",
                    username = "ntfy-user",
                    hasPassword = true,
                ),
            themeMode = com.macjuu.nanoclawtalk.settings.ThemeMode.SYSTEM,
            ttsStatus =
                com.macjuu.nanoclawtalk.voice.TtsStatus(
                    available = true,
                    engine = "Samsung text-to-speech engine",
                    enginePackage = "com.samsung.SMT",
                    englishVoice = true,
                ),
            ttsEngines =
                listOf(
                    com.macjuu.nanoclawtalk.voice.TtsEngineOption(
                        "com.samsung.SMT",
                        "Samsung text-to-speech engine",
                        isSystemDefault = true,
                    ),
                    com.macjuu.nanoclawtalk.voice.TtsEngineOption(
                        "com.google.android.tts",
                        "Speech Recognition and Synthesis from Google",
                        isSystemDefault = false,
                    ),
                ),
        )

    private fun settings(state: SettingsUiState): @Composable () -> Unit =
        {
            SettingsScreenContent(
                state = state,
                onBack = {},
                onServerUrlChange = {},
                onPublicUrlChange = {},
                onConnectionModeChange = {},
                onTokenChange = {},
                onToggleTokenVisibility = {},
                onSave = {},
                onTestConnection = {},
                onOpenDiagnostics = {},
                onNtfyServerUrlChange = {},
                onNtfyTopicChange = {},
                onNtfyUsernameChange = {},
                onNtfyPasswordChange = {},
                onNtfyTokenChange = {},
                onNtfyTest = {},
                onNtfySave = {},
                onNtfyClearPassword = {},
                onNtfyClearToken = {},
                onThemeModeChange = {},
                onSpeechRateChange = {},
                onSpeakPolicyChange = {},
                onTtsEngineChange = {},
                onOpenSystemTts = {},
                versionLabel = "1.3.0 (19)",
            )
        }

    @Test
    fun settingsLight() = shoot("settings-light", dark = false, content = settings(settingsState))

    @Test
    fun settingsDark() = shoot("settings-dark", dark = true, content = settings(settingsState))

    @Test
    @Config(qualifiers = "w392dp-h2100dp-xhdpi")
    fun settingsFullDark() = shoot("settings-full-dark", dark = true, content = settings(settingsState))

    @Test
    @Config(qualifiers = "w392dp-h2100dp-xhdpi")
    fun settingsPublicModeDark() =
        shoot(
            "settings-public-dark",
            dark = true,
            content =
                settings(
                    settingsState.copy(
                        connectionMode = com.macjuu.nanoclawtalk.settings.ConnectionMode.PUBLIC,
                        publicUrl = "https://marv1n.example.com",
                        themeMode = com.macjuu.nanoclawtalk.settings.ThemeMode.DARK,
                    ),
                ),
        )

    @Test
    fun settingsTokenShownWithResultDark() =
        shoot(
            "settings-token-test-dark",
            dark = true,
            content =
                settings(
                    settingsState.copy(
                        tokenInput = "example-token-value",
                        tokenVisible = true,
                        testResult = com.macjuu.nanoclawtalk.settings.ConnectionTestResult.OK,
                        themeMode = com.macjuu.nanoclawtalk.settings.ThemeMode.DARK,
                    ),
                ),
        )

    private val diagnosticsSnapshot =
        DiagnosticsSnapshot(
            appVersionName = "1.3.0",
            appVersionCode = 19,
            manufacturer = "samsung",
            model = "SM-S928B",
            androidRelease = "16",
            sdkInt = 36,
            supportedAbis = listOf("arm64-v8a"),
            memoryUsedMb = 42,
            memoryMaxMb = 256,
            heapClassMb = 192,
        )

    private val diagnosticsVoice =
        VoiceMetrics(
            onDeviceSttAvailable = true,
            lastSttMs = 1234,
            lastTtsStartMs = 250,
            playbackActive = false,
        )

    private val diagnosticsPush =
        PushMetrics(
            distributor = "io.heckel.ntfy",
            registered = true,
            endpointUploaded = true,
            lastSyncOk = true,
            lastOutcome = "spoke",
        )

    private fun diagnostics(): @Composable () -> Unit =
        {
            val sections = DiagnosticsFormatter.sections(diagnosticsSnapshot, diagnosticsVoice, diagnosticsPush)
            DiagnosticsScreenContent(
                snapshot = diagnosticsSnapshot,
                sections = sections,
                report = DiagnosticsFormatter.format(diagnosticsSnapshot, diagnosticsVoice, diagnosticsPush),
                onBack = {},
                onCopy = {},
                onShare = {},
            )
        }

    @Test
    fun diagnosticsLight() = shoot("diagnostics-light", dark = false, content = diagnostics())

    @Test
    fun diagnosticsDark() = shoot("diagnostics-dark", dark = true, content = diagnostics())

    @Test
    fun typographyScaleReferenceLight() =
        shoot("type-scale-light", dark = false) {
            androidx.compose.foundation.layout.Column {
                Text("Heading Small 22", style = androidx.compose.material3.MaterialTheme.typography.headlineSmall)
                Text("Title Large 20", style = androidx.compose.material3.MaterialTheme.typography.titleLarge)
                Text("Title Medium 16", style = androidx.compose.material3.MaterialTheme.typography.titleMedium)
                Text(
                    "Body Large 15 — the quick brown fox",
                    style = androidx.compose.material3.MaterialTheme.typography.bodyLarge,
                )
                Text(
                    "Body Medium 14 — the quick brown fox",
                    style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                )
                Text(
                    "Body Small 12 — the quick brown fox",
                    style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                )
                Text("Label Large 14", style = androidx.compose.material3.MaterialTheme.typography.labelLarge)
                Text("Label Medium 12", style = androidx.compose.material3.MaterialTheme.typography.labelMedium)
                Text("Label Small 11", style = androidx.compose.material3.MaterialTheme.typography.labelSmall)
            }
        }

    private fun ptt(state: PttUiState): @Composable () -> Unit =
        {
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background),
            ) {
                PttScreenContent(state = state, onAllowMicrophone = {}, onStop = {}, onCancel = {})
            }
        }

    @Test
    fun pttListeningLight() =
        shoot(
            "ptt-listening-light",
            dark = false,
            content = ptt(PttUiState(phase = PttPhase.LISTENING, partial = "remind me to call the dentist at four")),
        )

    @Test
    fun pttListeningDark() =
        shoot(
            "ptt-listening-dark",
            dark = true,
            content = ptt(PttUiState(phase = PttPhase.LISTENING, partial = "remind me to call the dentist at four")),
        )

    @Test
    fun pttPermissionLight() =
        shoot("ptt-permission-light", dark = false, content = ptt(PttUiState(phase = PttPhase.NEED_PERMISSION)))

    @Test
    fun pttErrorDark() =
        shoot(
            "ptt-error-dark",
            dark = true,
            content = ptt(PttUiState(phase = PttPhase.ERROR, error = PttError.TOO_LONG)),
        )

    @Test
    fun conversationPttLight() =
        shoot(
            "conversation-ptt-light",
            dark = false,
            content = {
                Box(modifier = Modifier.fillMaxSize()) {
                    val chat = conversation(populatedState())
                    chat()
                    PttScreenContent(
                        state =
                            PttUiState(
                                phase = PttPhase.LISTENING,
                                partial = "remind me to call the dentist at four",
                            ),
                        onAllowMicrophone = {},
                        onStop = {},
                        onCancel = {},
                    )
                }
            },
        )
}
