package com.macjuu.nanoclawtalk.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.macjuu.nanoclawtalk.R
import com.macjuu.nanoclawtalk.data.ChatItem
import com.macjuu.nanoclawtalk.data.PendingVisual
import com.macjuu.nanoclawtalk.data.Sender
import com.macjuu.nanoclawtalk.data.SyncStatus
import com.macjuu.nanoclawtalk.data.ThreadRepository

@Composable
fun ConversationScreen(
    onOpenSettings: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    viewModel: ConversationViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    // Every return to the foreground (including a notification tap) replays the cursor.
    LifecycleResumeEffect(Unit) {
        viewModel.refresh()
        onPauseOrDispose { }
    }
    ConversationScreenContent(
        state = state,
        onOpenSettings = onOpenSettings,
        onOpenDiagnostics = onOpenDiagnostics,
        onSend = viewModel::send,
        onRetry = viewModel::retryFailed,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ConversationScreenContent(
    state: ConversationUiState,
    onOpenSettings: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onSend: (String) -> Unit,
    onRetry: () -> Unit,
) {
    var draft by rememberSaveable { mutableStateOf("") }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.app_name)) },
                actions = {
                    TextButton(onClick = onOpenSettings) { Text(stringResource(R.string.action_settings)) }
                    TextButton(onClick = onOpenDiagnostics) { Text(stringResource(R.string.action_diagnostics)) }
                },
            )
        },
    ) { padding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(padding),
        ) {
            Box(
                modifier =
                    Modifier
                        .weight(1f)
                        .fillMaxWidth(),
            ) {
                if (state.items.isEmpty()) {
                    Column(
                        modifier =
                            Modifier
                                .fillMaxSize()
                                .padding(24.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = stringResource(R.string.conversation_empty_title),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Spacer(Modifier.padding(4.dp))
                        Text(
                            text = stringResource(R.string.conversation_empty_body),
                            style = MaterialTheme.typography.bodyMedium,
                            textAlign = TextAlign.Center,
                        )
                    }
                } else {
                    val listState = rememberLazyListState()
                    LaunchedEffect(state.items.size) {
                        listState.animateScrollToItem(state.items.lastIndex)
                    }
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(state.items, key = { it.key }) { item ->
                            ChatBubble(item = item, onRetry = onRetry)
                        }
                    }
                }
            }

            StatusStrip(state = state, onOpenSettings = onOpenSettings)

            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { if (it.length <= ThreadRepository.MAX_MESSAGE_LENGTH) draft = it },
                    placeholder = { Text(stringResource(R.string.conversation_input_hint)) },
                    maxLines = 4,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = {
                        onSend(draft)
                        draft = ""
                    },
                    enabled = draft.isNotBlank(),
                ) {
                    Text(stringResource(R.string.conversation_send))
                }
            }
        }
    }
}

@Composable
private fun ChatBubble(
    item: ChatItem,
    onRetry: () -> Unit,
) {
    val isUser = item.sender == Sender.USER
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start,
    ) {
        Column(horizontalAlignment = if (isUser) Alignment.End else Alignment.Start) {
            Surface(
                color =
                    if (isUser) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    },
                contentColor =
                    if (isUser) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.widthIn(max = 300.dp),
            ) {
                Text(
                    text = item.text,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }
            when (item.pending) {
                PendingVisual.SENDING -> {
                    Text(
                        text = stringResource(R.string.conversation_pending),
                        style = MaterialTheme.typography.labelSmall,
                    )
                }

                PendingVisual.FAILED -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = stringResource(R.string.conversation_send_failed),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                        TextButton(onClick = onRetry) {
                            Text(stringResource(R.string.conversation_retry))
                        }
                    }
                }

                null -> {
                    Unit
                }
            }
        }
    }
}

@Composable
private fun StatusStrip(
    state: ConversationUiState,
    onOpenSettings: () -> Unit,
) {
    val modifier =
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
    when (val status = state.syncStatus) {
        SyncStatus.NeedsSetup -> {
            Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.conversation_needs_setup),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onOpenSettings) {
                    Text(stringResource(R.string.conversation_open_settings))
                }
            }
        }

        SyncStatus.AuthError -> {
            Text(
                text = stringResource(R.string.conversation_auth_error),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = modifier,
            )
        }

        is SyncStatus.Unreachable -> {
            Text(
                text = stringResource(R.string.conversation_unreachable),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = modifier,
            )
        }

        else -> {
            if (state.working) {
                Text(
                    text = stringResource(R.string.conversation_working),
                    style = MaterialTheme.typography.labelMedium,
                    modifier = modifier,
                )
            }
        }
    }
}
