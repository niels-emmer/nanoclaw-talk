package com.macjuu.nanoclawtalk.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.AssistChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.macjuu.nanoclawtalk.R
import com.macjuu.nanoclawtalk.data.ChatImage
import com.macjuu.nanoclawtalk.data.ChatItem
import com.macjuu.nanoclawtalk.data.HostSession
import com.macjuu.nanoclawtalk.data.Sender
import com.macjuu.nanoclawtalk.data.SyncStatus
import com.macjuu.nanoclawtalk.data.ThreadRepository
import com.macjuu.nanoclawtalk.ui.components.AppTopBar
import com.macjuu.nanoclawtalk.ui.components.Composer
import com.macjuu.nanoclawtalk.ui.components.EmptyState
import com.macjuu.nanoclawtalk.ui.components.MessageBubble
import com.macjuu.nanoclawtalk.ui.components.MicOrb
import com.macjuu.nanoclawtalk.ui.components.OrbState
import com.macjuu.nanoclawtalk.ui.components.QuestionCard
import com.macjuu.nanoclawtalk.ui.components.StateChip
import com.macjuu.nanoclawtalk.ui.components.StatusCard
import com.macjuu.nanoclawtalk.ui.components.StatusCardTone
import com.macjuu.nanoclawtalk.ui.components.StatusTone
import com.macjuu.nanoclawtalk.ui.components.TypingDots
import com.macjuu.nanoclawtalk.ui.theme.AppTheme
import com.macjuu.nanoclawtalk.ui.theme.BubbleShapeAgent
import com.macjuu.nanoclawtalk.ui.theme.FieldShape
import com.macjuu.nanoclawtalk.ui.theme.MonoLabel
import com.macjuu.nanoclawtalk.ui.theme.MonoWordmark
import com.macjuu.nanoclawtalk.ui.theme.PillShape
import com.macjuu.nanoclawtalk.ui.theme.Spacing
import com.macjuu.nanoclawtalk.voice.VoiceRecorder
import kotlinx.coroutines.launch
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import java.util.UUID

/** Top-bar status derived from the state: set up / offline / working / connected. */
internal fun statusFor(state: ConversationUiState): Pair<Int, StatusTone> =
    when {
        state.syncStatus is SyncStatus.NeedsSetup || state.hostLabel.isNullOrBlank() -> {
            R.string.status_setup to StatusTone.WARN
        }

        state.syncStatus is SyncStatus.AuthError || state.syncStatus is SyncStatus.Unreachable -> {
            R.string.status_offline to StatusTone.OFF
        }

        state.working -> {
            R.string.status_working to StatusTone.BUSY
        }

        else -> {
            R.string.status_connected to StatusTone.OK
        }
    }

@Composable
fun ConversationScreen(
    onOpenSettings: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    viewModel: ConversationViewModel = hiltViewModel(),
    focusComposer: Boolean = false,
    onFocusComposerConsumed: () -> Unit = {},
    openCamera: Boolean = false,
    onOpenCameraConsumed: () -> Unit = {},
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    // Every return to the foreground (including a notification tap) replays the cursor;
    // leaving the foreground cancels listening and stops any speech.
    LifecycleResumeEffect(Unit) {
        viewModel.onResumed()
        onPauseOrDispose { viewModel.onPaused() }
    }
    val context = LocalContext.current
    val permissionLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) viewModel.startListening()
        }
    val onOrbClick: () -> Unit = {
        val hasPermission =
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        when {
            state.voice is VoiceRecorder.VoiceUiState.Listening -> viewModel.stopListening()
            state.speaking -> viewModel.stopSpeaking()
            hasPermission -> viewModel.startListening()
            else -> permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
    // System camera capture into a cache file through the app FileProvider — no CAMERA
    // permission is declared, so the camera app handles the capture and we only get the JPEG.
    // The path (not the File) survives a configuration change while the camera is in front.
    var cameraTargetPath by rememberSaveable { mutableStateOf<String?>(null) }
    val cameraLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { captured ->
            val file = cameraTargetPath?.let(::File)
            cameraTargetPath = null
            if (captured && file != null && file.length() > 0) {
                viewModel.sendPhoto(file)
            } else {
                file?.delete()
            }
        }
    val onCameraClick: () -> Unit = {
        val file = File(context.cacheDir, "camera/photo-${UUID.randomUUID()}.jpg")
        file.parentFile?.mkdirs()
        cameraTargetPath = file.absolutePath
        try {
            cameraLauncher.launch(FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file))
        } catch (_: ActivityNotFoundException) {
            cameraTargetPath = null
            file.delete()
            Toast.makeText(context, R.string.conversation_camera_unavailable, Toast.LENGTH_SHORT).show()
        }
    }
    // Hand-off from the PTT overlay: keyboard → the composer focused and the keyboard up;
    // camera → the system camera, whose capture becomes a photo turn (D34).
    val composerFocusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(focusComposer) {
        if (focusComposer) {
            if (!state.archived) {
                withFrameNanos { }
                try {
                    composerFocusRequester.requestFocus()
                    keyboard?.show()
                } catch (_: IllegalStateException) {
                    // The field is not attached (e.g. the screen switched away): nothing to focus.
                }
            }
            onFocusComposerConsumed()
        }
    }
    LaunchedEffect(openCamera) {
        if (openCamera) {
            onCameraClick()
            onOpenCameraConsumed()
        }
    }
    ConversationScreenContent(
        state = state,
        onOpenSettings = onOpenSettings,
        onOpenDiagnostics = onOpenDiagnostics,
        onDraftChange = viewModel::onDraftChange,
        onSend = viewModel::send,
        onOrbClick = onOrbClick,
        onRetry = viewModel::retryFailed,
        onReact = viewModel::react,
        onAnswer = viewModel::answer,
        onCancelTurn = viewModel::cancelTurn,
        onNudge = viewModel::sendNudge,
        onCameraClick = onCameraClick,
        onSelectSession = viewModel::selectSession,
        onNewSession = viewModel::newSession,
        onCompact = viewModel::compactContext,
        imageLoader = viewModel::loadImage,
        composerFocusRequester = composerFocusRequester,
    )
}

@Composable
internal fun ConversationScreenContent(
    state: ConversationUiState,
    onOpenSettings: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onDraftChange: (String) -> Unit,
    onSend: () -> Unit,
    onOrbClick: () -> Unit,
    onRetry: () -> Unit,
    onReact: (Long, String) -> Unit = { _, _ -> },
    onAnswer: (String, String) -> Unit = { _, _ -> },
    onCancelTurn: () -> Unit = {},
    onNudge: (String) -> Unit = {},
    onCameraClick: () -> Unit = {},
    onSelectSession: (String?) -> Unit = {},
    onNewSession: () -> Unit = {},
    onCompact: () -> Unit = {},
    imageLoader: suspend (ChatImage) -> ImageBitmap? = { null },
    composerFocusRequester: FocusRequester? = null,
    today: LocalDate = LocalDate.now(),
    zone: ZoneId = ZoneId.systemDefault(),
    now: Instant = Instant.now(),
) {
    val rows = remember(state.items, today, zone) { buildChatRows(state.items, today, zone) }
    val orbState =
        when {
            state.voice is VoiceRecorder.VoiceUiState.Listening -> OrbState.LISTENING
            state.speaking -> OrbState.SPEAKING
            else -> OrbState.IDLE
        }
    val (statusRes, statusTone) = statusFor(state)
    // Thread search (D30): the top bar becomes a search field, the list shows the matches.
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    // The session list (D33): the top bar shows the panel title, the list shows the sessions.
    var sessionsOpen by rememberSaveable { mutableStateOf(false) }
    // The message a result points at; the list scrolls to it once and reports back.
    var jumpToSeq by remember { mutableStateOf<Long?>(null) }
    val results = remember(state.items, searchQuery) { searchMessages(state.items, searchQuery) }
    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            when {
                searchOpen -> {
                    SearchTopBar(
                        query = searchQuery,
                        onQueryChange = { searchQuery = it },
                        onClose = {
                            searchOpen = false
                            searchQuery = ""
                        },
                        modifier = Modifier.statusBarsPadding(),
                    )
                }

                sessionsOpen -> {
                    SessionsTopBar(
                        onClose = { sessionsOpen = false },
                        modifier = Modifier.statusBarsPadding(),
                    )
                }

                else -> {
                    AppTopBar(
                        subtitle = state.hostLabel ?: stringResource(R.string.top_bar_no_host),
                        statusText = stringResource(statusRes),
                        statusTone = statusTone,
                        onOpenSettings = onOpenSettings,
                        onOpenDiagnostics = onOpenDiagnostics,
                        onSearch = {
                            searchQuery = ""
                            searchOpen = true
                            sessionsOpen = false
                        },
                        onSessions = {
                            searchOpen = false
                            searchQuery = ""
                            sessionsOpen = true
                        },
                        onNewSession = onNewSession,
                        onCompact = onCompact,
                        compactEnabled = !state.archived,
                        modifier = Modifier.statusBarsPadding(),
                    )
                }
            }
        },
    ) { padding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .navigationBarsPadding()
                    .imePadding(),
        ) {
            if (!searchOpen && !sessionsOpen) {
                StateChip(state = state.hostState, now = now)
            }
            Box(
                modifier =
                    Modifier
                        .weight(1f)
                        .fillMaxWidth(),
            ) {
                when {
                    sessionsOpen -> {
                        SessionList(
                            sessions = state.sessions,
                            activeId = state.activeSessionId,
                            selectedId = state.selectedSessionId,
                            zone = zone,
                            onPick = { id ->
                                sessionsOpen = false
                                onSelectSession(id)
                            },
                        )
                    }

                    searchOpen -> {
                        SearchResults(
                            query = searchQuery,
                            results = results,
                            onOpen = { item ->
                                val seq = item.seq
                                searchOpen = false
                                searchQuery = ""
                                jumpToSeq = seq
                            },
                        )
                    }

                    state.items.isEmpty() -> {
                        EmptyState(modifier = Modifier.align(Alignment.Center))
                    }

                    else -> {
                        MessageList(
                            rows = rows,
                            working = state.working,
                            cancelling = state.cancelling,
                            jumpToSeq = jumpToSeq,
                            onJumpDone = { jumpToSeq = null },
                            onRetry = onRetry,
                            onReact = onReact,
                            onAnswer = onAnswer,
                            onCancelTurn = onCancelTurn,
                            imageLoader = imageLoader,
                        )
                    }
                }
            }
            ConversationCards(
                state = state,
                onOpenSettings = onOpenSettings,
                onStopListening = onOrbClick,
            )
            if (state.archived) {
                // An older session is history only (D33): no composer, one way back.
                StatusCard(
                    text = stringResource(R.string.session_archived),
                    tone = StatusCardTone.INFO,
                    actionLabel = stringResource(R.string.session_back_to_current),
                    onAction = { onSelectSession(null) },
                    modifier = Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.xs),
                )
            } else {
                // Quick nudges: two canned one-word turns, offered only while the composer is
                // empty (a draft means the user is writing their own message).
                if (state.draft.isBlank()) {
                    QuickNudges(onNudge = onNudge)
                }
                Composer(
                    value = state.draft,
                    onValueChange = {
                        if (it.length <= ThreadRepository.MAX_MESSAGE_LENGTH) onDraftChange(it)
                    },
                    onSend = onSend,
                    onOrbClick = onOrbClick,
                    orbState = orbState,
                    onCameraClick = onCameraClick,
                    focusRequester = composerFocusRequester,
                )
            }
        }
    }
}

/** The two canned nudges (`status?`, `continue`) shown above an empty composer (D29). */
@Composable
private fun QuickNudges(onNudge: (String) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.lg),
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        listOf(R.string.nudge_status, R.string.nudge_continue).forEach { labelRes ->
            val text = stringResource(labelRes)
            AssistChip(
                onClick = { onNudge(text) },
                label = { Text(text, style = MaterialTheme.typography.labelLarge) },
                shape = PillShape,
            )
        }
    }
}

/** The top bar while searching: a plain field and a close button, same height as AppTopBar. */
@Composable
private fun SearchTopBar(
    query: String,
    onQueryChange: (String) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = AppTheme.colors
    val hint = stringResource(R.string.search_hint)
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .background(colors.topBarBackground)
                .padding(start = Spacing.lg, end = Spacing.xs, top = Spacing.xs, bottom = Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        BasicTextField(
            value = query,
            onValueChange = onQueryChange,
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            modifier =
                Modifier
                    .weight(1f)
                    .semantics { contentDescription = hint },
            decorationBox = { innerTextField ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) {
                        Text(
                            text = hint,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            modifier = Modifier.clearAndSetSemantics {},
                        )
                    }
                    innerTextField()
                }
            },
        )
        IconButton(onClick = onClose, modifier = Modifier.size(48.dp)) {
            Icon(
                painter = painterResource(R.drawable.ic_close),
                contentDescription = stringResource(R.string.search_close),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** The matches for a search query: newest first, one row per message, tapping live-opens it. */
@Composable
private fun SearchResults(
    query: String,
    results: List<ChatItem>,
    onOpen: (ChatItem) -> Unit,
) {
    if (query.isBlank()) return
    if (results.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                text = stringResource(R.string.search_no_results),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = Spacing.lg, vertical = Spacing.md),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        items(results, key = { it.key }) { item ->
            SearchResultRow(item = item, onClick = { onOpen(item) })
        }
    }
}

@Composable
private fun SearchResultRow(
    item: ChatItem,
    onClick: () -> Unit,
) {
    val colors = AppTheme.colors
    val shape = FieldShape
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(colors.fieldBackground)
                .border(1.dp, colors.fieldBorder, shape)
                .clickable(onClick = onClick)
                .padding(horizontal = Spacing.md, vertical = Spacing.sm),
    ) {
        Text(
            text =
                stringResource(
                    if (item.sender == Sender.USER) R.string.search_sender_you else R.string.search_sender_agent,
                ).uppercase(),
            style = MonoLabel,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = item.text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** The top bar while the session list is open: panel title + close, same height as AppTopBar. */
@Composable
private fun SessionsTopBar(
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .background(AppTheme.colors.topBarBackground)
                .padding(start = Spacing.lg, end = Spacing.xs, top = Spacing.xs, bottom = Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Text(
            text = stringResource(R.string.sessions_title).uppercase(),
            style = MonoWordmark,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = onClose, modifier = Modifier.size(48.dp)) {
            Icon(
                painter = painterResource(R.drawable.ic_close),
                contentDescription = stringResource(R.string.sessions_close),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * The host's sessions of this thread (D33), newest first: one row per context, the active one
 * tagged CURRENT. Tapping a row shows that session; an older one opens read-only.
 */
@Composable
private fun SessionList(
    sessions: List<HostSession>,
    activeId: String?,
    selectedId: String?,
    zone: ZoneId,
    onPick: (String?) -> Unit,
) {
    if (sessions.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                text = stringResource(R.string.sessions_empty),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }
    val locale = LocalLocale.current.platformLocale
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = Spacing.lg, vertical = Spacing.md),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        items(sessions, key = { it.id }) { session ->
            SessionRow(
                label = sessionLabel(session.createdAt, zone, locale),
                current = session.id == activeId,
                selected = session.id == (selectedId ?: activeId),
                onClick = { onPick(session.id) },
            )
        }
    }
}

/**
 * The session's created time as a short local date + time, uppercase for the mono style —
 * e.g. `27 DEC 2026 · 09:00`. A fixed pattern (not the localized AM/PM form) keeps the label
 * stable across JDK/CLDR updates and screenshots.
 */
internal fun sessionLabel(
    createdAt: String,
    zone: ZoneId,
    locale: Locale,
): String {
    val instant = parseTimestamp(createdAt) ?: return createdAt
    return DateTimeFormatter
        .ofPattern("d MMM yyyy · HH:mm", locale)
        .withZone(zone)
        .format(instant)
        .uppercase(Locale.ROOT)
}

@Composable
private fun SessionRow(
    label: String,
    current: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = AppTheme.colors
    val shape = FieldShape
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(colors.fieldBackground)
                .border(1.dp, if (selected) MaterialTheme.colorScheme.primary else colors.fieldBorder, shape)
                .clickable(onClick = onClick)
                .padding(horizontal = Spacing.md, vertical = Spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Text(
            text = label,
            style = MonoLabel,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        if (current) {
            Text(
                text = stringResource(R.string.sessions_current).uppercase(Locale.ROOT),
                style = MonoLabel,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
private fun MessageList(
    rows: List<ChatRow>,
    working: Boolean,
    cancelling: Boolean,
    jumpToSeq: Long? = null,
    onJumpDone: () -> Unit = {},
    onRetry: () -> Unit,
    onReact: (Long, String) -> Unit,
    onAnswer: (String, String) -> Unit,
    onCancelTurn: () -> Unit,
    imageLoader: suspend (ChatImage) -> ImageBitmap?,
) {
    val listState = rememberLazyListState()
    val total = rows.size + if (working) 1 else 0
    val scope = rememberCoroutineScope()
    LaunchedEffect(total, rows.lastOrNull()?.key, working) {
        // A search jump owns the scroll position for the first frame; a new message later
        // still brings the list back to the end.
        if (jumpToSeq == null && total > 0) listState.animateScrollToItem(total - 1)
    }
    LaunchedEffect(jumpToSeq) {
        val target = jumpToSeq ?: return@LaunchedEffect
        val index = rows.indexOfFirst { it is ChatRow.Message && it.item.seq == target }
        if (index >= 0) listState.scrollToItem(index)
        onJumpDone()
    }
    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = Spacing.lg, vertical = Spacing.md),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            items(rows, key = { it.key }) { row ->
                when (row) {
                    is ChatRow.Day -> {
                        DaySeparator(label = row.label)
                    }

                    is ChatRow.Message -> {
                        val item = row.item
                        val question = item.question
                        val notice = item.notice
                        if (notice != null) {
                            TurnNotice(state = notice, modifier = Modifier.animateItem())
                        } else if (question != null) {
                            QuestionCard(
                                question = question,
                                onAnswer = { value -> onAnswer(question.questionId, value) },
                                timestampLabel = row.timeLabel,
                                modifier = Modifier.animateItem(),
                            )
                        } else {
                            MessageBubble(
                                item = item,
                                onRetry = onRetry,
                                timestampLabel = row.timeLabel,
                                modifier = Modifier.animateItem(),
                                onReact = { emoji ->
                                    val seq = item.seq
                                    if (seq != null && item.sender == Sender.REPLY) onReact(seq, emoji)
                                },
                                imageLoader = imageLoader,
                            )
                        }
                    }
                }
            }
            if (working) {
                item(key = "typing") { TypingBubble(cancelling = cancelling, onCancel = onCancelTurn) }
            }
        }
        val atEnd by remember {
            derivedStateOf {
                val info = listState.layoutInfo
                val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: 0
                info.totalItemsCount == 0 || lastVisible >= info.totalItemsCount - 1
            }
        }
        if (!atEnd) {
            SmallFloatingActionButton(
                onClick = {
                    scope.launch {
                        listState.animateScrollToItem((total - 1).coerceAtLeast(0))
                    }
                },
                containerColor = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.primary,
                modifier = Modifier.align(Alignment.BottomEnd).padding(Spacing.md),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_arrow_down),
                    contentDescription = stringResource(R.string.conversation_scroll_to_bottom),
                )
            }
        }
    }
}

@Composable
private fun DaySeparator(label: DayLabel) {
    val text =
        when (label) {
            DayLabel.Today -> {
                stringResource(R.string.day_today)
            }

            DayLabel.Yesterday -> {
                stringResource(R.string.day_yesterday)
            }

            is DayLabel.Date -> {
                DateTimeFormatter
                    .ofLocalizedDate(FormatStyle.MEDIUM)
                    .withLocale(LocalLocale.current.platformLocale)
                    .format(label.date)
            }
        }
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        HorizontalDivider(
            modifier = Modifier.weight(1f),
            color = MaterialTheme.colorScheme.outlineVariant,
        )
        Text(
            text = text.uppercase(),
            style = MonoLabel.copy(letterSpacing = 1.2.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        HorizontalDivider(
            modifier = Modifier.weight(1f),
            color = MaterialTheme.colorScheme.outlineVariant,
        )
    }
}

@Composable
private fun TypingBubble(
    cancelling: Boolean,
    onCancel: () -> Unit,
) {
    val colors = AppTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Start,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier =
                Modifier
                    .clip(BubbleShapeAgent)
                    .background(colors.bubbleAgent)
                    .border(1.dp, colors.bubbleAgentBorder, BubbleShapeAgent)
                    .padding(horizontal = 18.dp, vertical = 15.dp),
        ) {
            TypingDots()
        }
        // Stop: the one control over a turn in flight. Same 48 dp target as the other
        // text actions; it is the only way to end a long turn without waiting.
        TextButton(
            onClick = onCancel,
            enabled = !cancelling,
            modifier = Modifier.padding(start = Spacing.xs).heightIn(min = 48.dp),
        ) {
            Text(
                text =
                    stringResource(
                        if (cancelling) R.string.conversation_stopping_turn else R.string.conversation_stop_turn,
                    ),
            )
        }
    }
}

/** A quiet centred notice for a turn that ended without a reply, e.g. the user stopped it. */
@Composable
private fun TurnNotice(
    state: String,
    modifier: Modifier = Modifier,
) {
    val label =
        stringResource(
            if (state == "cancelled") R.string.conversation_turn_cancelled else R.string.conversation_turn_ended,
        )
    Row(
        modifier = modifier.fillMaxWidth().padding(vertical = Spacing.xs),
        horizontalArrangement = Arrangement.Center,
    ) {
        Text(
            text = label.uppercase(),
            style = MonoLabel.copy(fontSize = 10.sp, letterSpacing = 1.2.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier =
                Modifier
                    .clip(PillShape)
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .padding(horizontal = Spacing.md, vertical = Spacing.xs),
        )
    }
}

@Composable
private fun ConversationCards(
    state: ConversationUiState,
    onOpenSettings: () -> Unit,
    onStopListening: () -> Unit,
) {
    val cardModifier = Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.xxs)
    Column(modifier = Modifier.fillMaxWidth().padding(top = Spacing.xs)) {
        when (val status = state.syncStatus) {
            SyncStatus.NeedsSetup -> {
                StatusCard(
                    text = stringResource(R.string.conversation_needs_setup),
                    tone = StatusCardTone.WARN,
                    actionLabel = stringResource(R.string.conversation_open_settings),
                    onAction = onOpenSettings,
                    modifier = cardModifier,
                )
            }

            SyncStatus.AuthError -> {
                StatusCard(
                    text = stringResource(R.string.conversation_auth_error),
                    tone = StatusCardTone.ERROR,
                    modifier = cardModifier,
                )
            }

            is SyncStatus.Unreachable -> {
                StatusCard(
                    text = stringResource(R.string.conversation_unreachable),
                    tone = StatusCardTone.ERROR,
                    modifier = cardModifier,
                )
            }

            else -> {
                Unit
            }
        }
        when (val voice = state.voice) {
            is VoiceRecorder.VoiceUiState.Listening -> {
                StatusCard(
                    text = stringResource(R.string.conversation_listening),
                    tone = StatusCardTone.INFO,
                    actionLabel = stringResource(R.string.conversation_stop_voice),
                    onAction = onStopListening,
                    modifier = cardModifier,
                )
            }

            is VoiceRecorder.VoiceUiState.Error -> {
                StatusCard(
                    text = stringResource(voiceErrorRes(voice.reason)),
                    tone = StatusCardTone.ERROR,
                    modifier = cardModifier,
                )
            }

            VoiceRecorder.VoiceUiState.Idle -> {
                Unit
            }
        }
    }
}

private fun voiceErrorRes(reason: VoiceRecorder.VoiceError): Int =
    when (reason) {
        VoiceRecorder.VoiceError.UNAVAILABLE -> R.string.conversation_voice_unavailable
        VoiceRecorder.VoiceError.NO_MATCH -> R.string.conversation_voice_no_match
        VoiceRecorder.VoiceError.FAILED -> R.string.conversation_voice_failed
    }
