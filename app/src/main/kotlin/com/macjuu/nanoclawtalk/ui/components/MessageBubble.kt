package com.macjuu.nanoclawtalk.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.macjuu.nanoclawtalk.R
import com.macjuu.nanoclawtalk.data.ChatItem
import com.macjuu.nanoclawtalk.data.PendingVisual
import com.macjuu.nanoclawtalk.data.Sender
import com.macjuu.nanoclawtalk.ui.theme.AppTheme
import com.macjuu.nanoclawtalk.ui.theme.BubbleShapeAgent
import com.macjuu.nanoclawtalk.ui.theme.BubbleShapeUser
import com.macjuu.nanoclawtalk.ui.theme.MonoLabel

/**
 * One conversation bubble: user bubbles are accent-filled plain text on the right; agent
 * bubbles are bordered surfaces on the left with Markdown rendering. Max 80 % width. Long-press
 * (or the TalkBack "Copy" action) copies the raw text. Pending/failed states live under the
 * bubble; Retry stays for failed turns.
 */
@Composable
fun MessageBubble(
    item: ChatItem,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    timestampLabel: String? = null,
) {
    val isUser = item.sender == Sender.USER
    val colors = AppTheme.colors
    val shape = if (isUser) BubbleShapeUser else BubbleShapeAgent
    val context = LocalContext.current
    val copyLabel = stringResource(R.string.conversation_copy)
    val appLabel = stringResource(R.string.app_name)
    val copy = {
        context
            .getSystemService(ClipboardManager::class.java)
            ?.setPrimaryClip(ClipData.newPlainText(appLabel, item.text))
        true
    }
    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = if (isUser) Alignment.End else Alignment.Start,
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val maxBubbleWidth = maxWidth * 0.8f
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start,
            ) {
                Column(horizontalAlignment = if (isUser) Alignment.End else Alignment.Start) {
                    Box(
                        modifier =
                            Modifier
                                .widthIn(max = maxBubbleWidth)
                                .clip(shape)
                                .background(if (isUser) colors.bubbleUser else colors.bubbleAgent)
                                .then(
                                    if (isUser) {
                                        Modifier
                                    } else {
                                        Modifier.border(1.dp, colors.bubbleAgentBorder, shape)
                                    },
                                ).pointerInput(item.key) {
                                    detectTapGestures(onLongPress = { copy() })
                                }.semantics {
                                    customActions =
                                        listOf(
                                            CustomAccessibilityAction(copyLabel) { copy() },
                                        )
                                }.padding(horizontal = 14.dp, vertical = 10.dp),
                    ) {
                        if (isUser) {
                            Text(
                                text = item.text,
                                style = MaterialTheme.typography.bodyLarge,
                                color = colors.bubbleUserText,
                            )
                        } else {
                            MarkdownText(
                                markdown = item.text,
                                textColor = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                    when (item.pending) {
                        PendingVisual.SENDING -> {
                            Text(
                                text = stringResource(R.string.conversation_pending).uppercase(),
                                style = MonoLabel.copy(fontSize = 10.sp),
                                color = colors.bubbleTimestamp,
                                modifier = Modifier.padding(start = 6.dp, end = 6.dp, top = 4.dp),
                            )
                        }

                        PendingVisual.FAILED -> {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(start = 6.dp, end = 6.dp, top = 2.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.conversation_send_failed),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                                TextButton(
                                    onClick = onRetry,
                                    contentPadding = PaddingValues(horizontal = 8.dp),
                                ) {
                                    Text(stringResource(R.string.conversation_retry))
                                }
                            }
                        }

                        null -> {
                            if (timestampLabel != null) {
                                Text(
                                    text = timestampLabel,
                                    style = MonoLabel.copy(fontSize = 10.sp),
                                    color = colors.bubbleTimestamp,
                                    modifier = Modifier.padding(start = 6.dp, end = 6.dp, top = 4.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
