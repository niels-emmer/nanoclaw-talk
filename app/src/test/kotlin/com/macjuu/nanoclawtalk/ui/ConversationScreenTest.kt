package com.macjuu.nanoclawtalk.ui

import android.graphics.Bitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import com.macjuu.nanoclawtalk.data.AnswerState
import com.macjuu.nanoclawtalk.data.ChatImage
import com.macjuu.nanoclawtalk.data.ChatItem
import com.macjuu.nanoclawtalk.data.ChatQuestion
import com.macjuu.nanoclawtalk.data.HostSession
import com.macjuu.nanoclawtalk.data.HostState
import com.macjuu.nanoclawtalk.data.PendingVisual
import com.macjuu.nanoclawtalk.data.QuestionOption
import com.macjuu.nanoclawtalk.data.Sender
import com.macjuu.nanoclawtalk.data.SyncStatus
import com.macjuu.nanoclawtalk.ui.theme.NanoClawTalkTheme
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
 *
 * Behavioural assertions from the original slices are kept: draft editing, send enable/click, mic
 * start/stop, retry, status cards, setup prompt. Labels moved from text buttons to
 * content descriptions (overflow menu, send icon, voice orb).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w392dp-h850dp-xhdpi")
class ConversationScreenTest {
    @get:Rule
    val compose = createComposeRule()

    /** Robolectric's legacy graphics returns a shadow Bitmap; wrap it for Compose. */
    private fun tinyImage(): ImageBitmap = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888).asImageBitmap()

    private fun show(
        state: ConversationUiState,
        onDraftChange: (String) -> Unit = {},
        onSend: () -> Unit = {},
        onOrbClick: () -> Unit = {},
        onOpenSettings: () -> Unit = {},
        onOpenDiagnostics: () -> Unit = {},
        onRetry: () -> Unit = {},
        onReact: (Long, String) -> Unit = { _, _ -> },
        onAnswer: (String, String) -> Unit = { _, _ -> },
        onCancelTurn: () -> Unit = {},
        onNudge: (String) -> Unit = {},
        onCameraClick: () -> Unit = {},
        onSelectSession: (String?) -> Unit = {},
        onNewSession: () -> Unit = {},
        onCompact: () -> Unit = {},
        imageLoader: suspend (ChatImage) -> ImageBitmap? = { null },
    ) {
        compose.setContent {
            NanoClawTalkTheme(darkTheme = false) {
                ConversationScreenContent(
                    state = state,
                    onOpenSettings = onOpenSettings,
                    onOpenDiagnostics = onOpenDiagnostics,
                    onDraftChange = onDraftChange,
                    onSend = onSend,
                    onOrbClick = onOrbClick,
                    onRetry = onRetry,
                    onReact = onReact,
                    onAnswer = onAnswer,
                    onCancelTurn = onCancelTurn,
                    onNudge = onNudge,
                    onCameraClick = onCameraClick,
                    onSelectSession = onSelectSession,
                    onNewSession = onNewSession,
                    onCompact = onCompact,
                    imageLoader = imageLoader,
                )
            }
        }
    }

    @Test
    fun `renders user and reply bubbles with the typing indicator`() {
        show(
            ConversationUiState(
                hostLabel = "office-pc.tailnet.ts.net",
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
        compose.onNodeWithContentDescription("Working…").assertIsDisplayed()
        compose.onNodeWithText("WORKING").assertIsDisplayed()
        compose.onNodeWithText("office-pc.tailnet.ts.net").assertIsDisplayed()
    }

    @Test
    fun `the overflow menu reaches settings and diagnostics`() {
        var settings = false
        var diagnostics = false
        show(
            ConversationUiState(hostLabel = "host.test"),
            onOpenSettings = { settings = true },
            onOpenDiagnostics = { diagnostics = true },
        )

        compose.onNodeWithContentDescription("More options").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Settings").performClick()
        compose.waitForIdle()
        assertTrue(settings)

        compose.onNodeWithContentDescription("More options").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Diagnostics").performClick()
        compose.waitForIdle()
        assertTrue(diagnostics)
    }

    @Test
    fun `the state chip shows the agent, model and context once loaded`() {
        show(
            ConversationUiState(
                hostLabel = "host.test",
                hostState = HostState(agent = "Marvin", model = "claude-sonnet-4-5-20250929", contextPercent = 12),
            ),
        )

        compose.onNodeWithText("MARVIN · CLAUDE-SONNET-4-5 · CTX 12%").assertIsDisplayed()
    }

    @Test
    fun `the sessions panel lists the host sessions and picking one selects it`() {
        val picked = mutableListOf<String?>()
        show(
            ConversationUiState(
                hostLabel = "host.test",
                sessions =
                    listOf(
                        HostSession("sess-2", "2026-12-31T10:00:00Z", active = true),
                        HostSession("sess-1", "2026-12-27T09:00:00Z", active = false),
                    ),
                items = listOf(ChatItem("m-2", Sender.REPLY, "live thread", seq = 2)),
            ),
            onSelectSession = { picked.add(it) },
        )

        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Sessions").performClick()

        // The active session is tagged CURRENT, and the panel replaced the thread.
        compose.onNodeWithText("CURRENT").assertIsDisplayed()
        compose.onNodeWithText("27 DEC 2026 · 09:00").assertIsDisplayed()

        compose.onNodeWithText("27 DEC 2026 · 09:00").performClick()
        assertEquals(listOf<String?>("sess-1"), picked)
    }

    @Test
    fun `an archived session hides the composer and offers the current one`() {
        val picked = mutableListOf<String?>()
        var newSessions = 0
        var compacts = 0
        show(
            ConversationUiState(
                hostLabel = "host.test",
                sessions =
                    listOf(
                        HostSession("sess-2", "2026-12-31T10:00:00Z", active = true),
                        HostSession("sess-1", "2026-12-27T09:00:00Z", active = false),
                    ),
                selectedSessionId = "sess-1",
                archived = true,
                items = listOf(ChatItem("m-2", Sender.REPLY, "old thread", seq = 2)),
            ),
            onSelectSession = { picked.add(it) },
            onNewSession = { newSessions += 1 },
            onCompact = { compacts += 1 },
        )

        compose.onNodeWithText("old thread").assertIsDisplayed()
        compose.onNodeWithText("Older session — history only").assertIsDisplayed()
        compose.onNodeWithContentDescription("Send").assertDoesNotExist()
        compose.onNodeWithText("status?").assertDoesNotExist()

        compose.onNodeWithText("Current session").performClick()
        assertEquals(listOf<String?>(null), picked)

        // New session stays available from an archived view; compact does not (it is a turn).
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Compact context").assertIsNotEnabled()
        compose.onNodeWithText("New session").performClick()
        assertEquals(1, newSessions)
        assertEquals(0, compacts)
    }

    @Test
    fun `the overflow offers a new session and compact context`() {
        var newSessions = 0
        var compacts = 0
        show(
            ConversationUiState(hostLabel = "host.test"),
            onNewSession = { newSessions += 1 },
            onCompact = { compacts += 1 },
        )

        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("New session").performClick()
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Compact context").performClick()

        assertEquals(1, newSessions)
        assertEquals(1, compacts)
    }

    @Test
    fun `search narrows the thread and tapping a result returns to the thread`() {
        show(
            ConversationUiState(
                hostLabel = "host.test",
                items =
                    listOf(
                        ChatItem("m-2", Sender.USER, "hello host", seq = 2),
                        ChatItem("m-3", Sender.REPLY, "hi there", seq = 3),
                        ChatItem("m-4", Sender.USER, "a third thing", seq = 4),
                    ),
            ),
        )

        compose.onNodeWithContentDescription("More options").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Search").performClick()
        compose.waitForIdle()

        compose.onNodeWithContentDescription("Search this thread").performTextInput("host")
        compose.waitForIdle()

        // Only the match is listed while searching; the rest of the thread is hidden.
        compose.onNodeWithText("hello host").assertIsDisplayed()
        compose.onNodeWithText("hi there").assertDoesNotExist()

        compose.onNodeWithText("hello host").performClick()
        compose.waitForIdle()

        // Back in the thread: the search field is gone and the thread is on screen again.
        compose.onNodeWithContentDescription("Search this thread").assertDoesNotExist()
        compose.onNodeWithText("hi there").assertIsDisplayed()
    }

    @Test
    fun `a search with no matches says so and closing it returns to the thread`() {
        show(
            ConversationUiState(
                hostLabel = "host.test",
                items = listOf(ChatItem("m-2", Sender.USER, "hello host", seq = 2)),
            ),
        )
        compose.onNodeWithContentDescription("More options").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Search").performClick()
        compose.waitForIdle()

        compose.onNodeWithContentDescription("Search this thread").performTextInput("zzz")
        compose.waitForIdle()
        compose.onNodeWithText("No matches").assertIsDisplayed()

        compose.onNodeWithContentDescription("Close search").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Search this thread").assertDoesNotExist()
        compose.onNodeWithText("hello host").assertIsDisplayed()
    }

    @Test
    fun `shows the setup prompt and empty-state hints when the host is not configured`() {
        var openedSettings = false
        show(
            ConversationUiState(syncStatus = SyncStatus.NeedsSetup),
            onOpenSettings = { openedSettings = true },
        )

        compose.onNodeWithText("No messages yet").assertIsDisplayed()
        compose.onNodeWithText("Send a message to start the conversation with your NanoClaw agent.").assertIsDisplayed()
        compose.onNodeWithText("Type a message below").assertIsDisplayed()
        compose.onNodeWithText("Or tap the mic to talk").assertIsDisplayed()
        compose.onNodeWithText("Set the server URL and access token in Settings to connect.").assertIsDisplayed()
        compose.onNodeWithText("Open settings").performClick()
        compose.waitForIdle()
        assertTrue(openedSettings)
        compose.onNodeWithText("SET UP").assertIsDisplayed()
    }

    @Test
    fun `typing reports draft changes and send stays disabled without a draft`() {
        var edits: String? = null
        show(ConversationUiState(), onDraftChange = { edits = it })

        compose.onNodeWithContentDescription("Send").assertIsNotEnabled()
        compose.onNode(hasSetTextAction()).performTextInput("hello host")
        compose.waitForIdle()

        assertEquals("hello host", edits)
    }

    @Test
    fun `a non-blank draft enables send and clicking it invokes the callback`() {
        var sent = false
        show(ConversationUiState(draft = "ready to go"), onSend = { sent = true })

        compose.onNodeWithContentDescription("Send").assertIsEnabled().performClick()
        compose.waitForIdle()

        assertTrue(sent)
    }

    @Test
    fun `the voice orb invokes the mic callback`() {
        var orbClicked = false
        show(ConversationUiState(), onOrbClick = { orbClicked = true })

        compose.onNodeWithContentDescription("Talk").performClick()
        compose.waitForIdle()
        assertTrue(orbClicked)
    }

    @Test
    fun `the orb offers a stop speaking affordance while a reply is spoken`() {
        var orbClicked = false
        show(ConversationUiState(hostLabel = "host.test", speaking = true), onOrbClick = { orbClicked = true })

        compose.onNodeWithContentDescription("Stop speaking").performClick()
        compose.waitForIdle()
        assertTrue(orbClicked)
    }

    @Test
    fun `a listening session shows the listening card and the stop affordance`() {
        show(ConversationUiState(voice = VoiceUiState.Listening(partial = "hello wor")))

        compose.onNodeWithContentDescription("Stop listening").assertIsDisplayed()
        compose.onNodeWithText("Listening…").assertIsDisplayed()
        compose.onNodeWithText("Stop").assertIsDisplayed()
    }

    @Test
    fun `a voice error is shown in a status card`() {
        show(ConversationUiState(voice = VoiceUiState.Error(VoiceError.UNAVAILABLE)))

        compose.onNodeWithText("On-device speech recognition is not available on this device.").assertIsDisplayed()
    }

    @Test
    fun `auth and connectivity errors render a status card and an offline pill`() {
        show(ConversationUiState(syncStatus = SyncStatus.AuthError, hostLabel = "host.test"))

        compose.onNodeWithText("The host rejected the access token. Check it in Settings.").assertIsDisplayed()
        compose.onNodeWithText("OFFLINE").assertIsDisplayed()
    }

    @Test
    fun `a failed pending bubble shows the retry action`() {
        var retried = false
        show(
            ConversationUiState(
                hostLabel = "host.test",
                items = listOf(ChatItem("p-key", Sender.USER, "not sent yet", pending = PendingVisual.FAILED)),
                hasFailed = true,
            ),
            onRetry = { retried = true },
        )

        compose.onNodeWithText("Not sent.").assertIsDisplayed()
        compose.onNodeWithText("Retry").performClick()
        compose.waitForIdle()
        assertTrue(retried)
    }

    @Test
    fun `long-pressing a reply opens the reaction bar and picking an emoji reports it`() {
        var reacted: Pair<Long, String>? = null
        show(
            ConversationUiState(
                hostLabel = "host.test",
                items = listOf(ChatItem("m-3", Sender.REPLY, "hi there", seq = 3)),
            ),
            onReact = { seq, emoji -> reacted = seq to emoji },
        )

        compose.onNodeWithContentDescription("👍 Good bot").assertDoesNotExist()
        compose.onNodeWithText("hi there").performTouchInput { longClick() }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("👍 Good bot").assertIsDisplayed().performClick()
        compose.waitForIdle()

        assertEquals(3L to "👍", reacted)
        compose.onNodeWithContentDescription("👍 Good bot").assertDoesNotExist()
    }

    @Test
    fun `long-pressing a user bubble does not open the reaction bar`() {
        show(
            ConversationUiState(
                hostLabel = "host.test",
                items =
                    listOf(
                        ChatItem("m-2", Sender.USER, "hello", seq = 2),
                        ChatItem("m-3", Sender.REPLY, "hi there", seq = 3),
                    ),
            ),
        )

        compose.onNodeWithText("hello").performTouchInput { longClick() }
        compose.waitForIdle()

        compose.onNodeWithContentDescription("👍 Good bot").assertDoesNotExist()
    }

    @Test
    fun `a settled reaction renders a badge and a failed reaction retries on tap`() {
        var retried = false
        show(
            ConversationUiState(
                hostLabel = "host.test",
                items =
                    listOf(
                        ChatItem("m-2", Sender.REPLY, "first reply", seq = 2, reaction = "✅"),
                        ChatItem(
                            "m-3",
                            Sender.REPLY,
                            "second reply",
                            seq = 3,
                            reaction = "👍",
                            reactionPending = PendingVisual.FAILED,
                        ),
                    ),
                hasFailed = true,
            ),
            onRetry = { retried = true },
        )

        compose.onNodeWithContentDescription("Reacted ✅").assertIsDisplayed()
        compose.onNodeWithContentDescription("Reaction not sent — tap to retry").performClick()
        compose.waitForIdle()
        assertTrue(retried)
    }

    @Test
    fun `the camera button invokes the capture callback`() {
        var camera = false
        show(ConversationUiState(hostLabel = "host.test"), onCameraClick = { camera = true })

        compose.onNodeWithContentDescription("Take a photo").performClick()
        compose.waitForIdle()

        assertTrue(camera)
    }

    @Test
    fun `a photo bubble renders the loaded image with its caption`() {
        show(
            ConversationUiState(
                hostLabel = "host.test",
                items =
                    listOf(
                        ChatItem(
                            "m-2",
                            Sender.USER,
                            "what is this?",
                            seq = 2,
                            image = ChatImage.Local("/photos/sample.jpg"),
                        ),
                        ChatItem("m-3", Sender.REPLY, "A teal square.", seq = 3),
                    ),
            ),
            imageLoader = { tinyImage() },
        )

        compose.onNodeWithContentDescription("Photo").assertIsDisplayed()
        compose.onNodeWithText("what is this?").assertIsDisplayed()
        compose.onNodeWithText("A teal square.").assertIsDisplayed()
    }

    @Test
    fun `a photo that is still loading shows the placeholder`() {
        show(
            ConversationUiState(
                hostLabel = "host.test",
                items =
                    listOf(
                        ChatItem(
                            "m-2",
                            Sender.USER,
                            "",
                            seq = 2,
                            image = ChatImage.Local("/photos/sample.jpg"),
                        ),
                    ),
            ),
            imageLoader = { kotlinx.coroutines.awaitCancellation() },
        )

        compose.onNodeWithContentDescription("Photo").assertIsDisplayed()
    }

    @Test
    fun `a failed photo shows a tappable retry that loads on the next attempt`() {
        var calls = 0
        show(
            ConversationUiState(
                hostLabel = "host.test",
                items =
                    listOf(
                        ChatItem(
                            "m-2",
                            Sender.USER,
                            "",
                            seq = 2,
                            image = ChatImage.Local("/photos/sample.jpg"),
                        ),
                    ),
            ),
            imageLoader = { if (calls++ == 0) null else tinyImage() },
        )

        compose.onNodeWithContentDescription("Photo not loaded — tap to retry").assertIsDisplayed().performClick()
        compose.waitForIdle()

        compose.onNodeWithContentDescription("Photo").assertIsDisplayed()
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

    private fun questionItem(
        answerState: AnswerState? = null,
        answeredValue: String? = null,
    ): ChatItem =
        ChatItem(
            key = "m-3",
            sender = Sender.REPLY,
            text = "Which repo should I look at?",
            seq = 3,
            timestamp = "2026-12-31T09:00:00Z",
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
                    answeredValue = answeredValue,
                    answerState = answerState,
                ),
        )

    @Test
    fun `a question renders as a card and tapping an option reports the choice`() {
        val answers = mutableListOf<Pair<String, String>>()
        show(
            ConversationUiState(items = listOf(ChatItem("m-2", Sender.USER, "hello", seq = 2), questionItem())),
            onAnswer = { questionId, value -> answers.add(questionId to value) },
        )

        compose.onNodeWithText("PICK A REPO").assertIsDisplayed()
        compose.onNodeWithText("Talk").assertIsEnabled().performClick()

        assertEquals(listOf("msg-1" to "talk-1"), answers)
        compose.onNodeWithText("Other").assertIsEnabled()
    }

    @Test
    fun `an answered question locks the card on the chosen option`() {
        show(
            ConversationUiState(items = listOf(questionItem(answerState = AnswerState.SENT, answeredValue = "talk-1"))),
        )

        compose.onNodeWithText("Sent").assertIsDisplayed()
        compose.onNodeWithText("Talk").assertIsNotEnabled()
        compose.onNodeWithText("Other").assertIsNotEnabled()
    }

    @Test
    fun `a failed answer is reported and the options are tappable again`() {
        val answers = mutableListOf<Pair<String, String>>()
        show(
            ConversationUiState(
                items = listOf(questionItem(answerState = AnswerState.FAILED, answeredValue = "talk-1")),
            ),
            onAnswer = { questionId, value -> answers.add(questionId to value) },
        )

        compose.onNodeWithText("Not sent — tap to try again").assertIsDisplayed()
        compose.onNodeWithText("Talk").assertIsEnabled().performClick()
        assertEquals(listOf("msg-1" to "talk-1"), answers)
    }

    @Test
    fun `a queued turn waiting for a retry reads as queued, not as a failure`() {
        show(
            ConversationUiState(
                items = listOf(ChatItem("p-2", Sender.USER, "hello", pending = PendingVisual.QUEUED)),
            ),
        )

        compose.onNodeWithText("QUEUED — WILL RETRY").assertIsDisplayed()
    }

    @Test
    fun `an empty composer offers the two nudges and tapping one sends it`() {
        val nudges = mutableListOf<String>()
        show(
            ConversationUiState(items = listOf(ChatItem("m-2", Sender.USER, "hello", seq = 2))),
            onNudge = { nudges.add(it) },
        )

        compose.onNodeWithText("status?").assertIsDisplayed().performClick()
        assertEquals(listOf("status?"), nudges)
        compose.onNodeWithText("continue").assertIsDisplayed()
    }

    @Test
    fun `a draft hides the nudge chips`() {
        show(
            ConversationUiState(
                draft = "typing something",
                items = listOf(ChatItem("m-2", Sender.USER, "hello", seq = 2)),
            ),
        )

        compose.onNodeWithText("status?").assertDoesNotExist()
        compose.onNodeWithText("continue").assertDoesNotExist()
    }

    @Test
    fun `a working turn offers a Stop button that cancels it`() {
        var cancels = 0
        show(
            ConversationUiState(
                items = listOf(ChatItem("m-2", Sender.USER, "hello", seq = 2)),
                working = true,
            ),
            onCancelTurn = { cancels += 1 },
        )

        compose
            .onNodeWithText("Stop")
            .assertIsDisplayed()
            .assertIsEnabled()
            .performClick()

        assertEquals(1, cancels)
    }

    @Test
    fun `a cancel in flight shows a busy Stop the user cannot tap again`() {
        var cancels = 0
        show(
            ConversationUiState(
                items = listOf(ChatItem("m-2", Sender.USER, "hello", seq = 2)),
                working = true,
                cancelling = true,
            ),
            onCancelTurn = { cancels += 1 },
        )

        compose.onNodeWithText("Stopping…").assertIsDisplayed().assertIsNotEnabled()
        assertEquals(0, cancels)
    }

    @Test
    fun `a stopped turn renders a quiet notice instead of a bubble`() {
        show(
            ConversationUiState(
                items =
                    listOf(
                        ChatItem("m-2", Sender.USER, "hello", seq = 2),
                        ChatItem("m-3", Sender.REPLY, "", seq = 3, notice = "cancelled"),
                    ),
            ),
        )

        compose.onNodeWithText("STOPPED BY YOU").assertIsDisplayed()
    }
}
