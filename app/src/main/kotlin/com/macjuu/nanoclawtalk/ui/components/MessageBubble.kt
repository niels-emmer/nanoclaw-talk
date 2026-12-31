package com.macjuu.nanoclawtalk.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.macjuu.nanoclawtalk.R
import com.macjuu.nanoclawtalk.data.ChatImage
import com.macjuu.nanoclawtalk.data.ChatItem
import com.macjuu.nanoclawtalk.data.PendingVisual
import com.macjuu.nanoclawtalk.data.Reactions
import com.macjuu.nanoclawtalk.data.Sender
import com.macjuu.nanoclawtalk.ui.theme.AppTheme
import com.macjuu.nanoclawtalk.ui.theme.BubbleShapeAgent
import com.macjuu.nanoclawtalk.ui.theme.BubbleShapeUser
import com.macjuu.nanoclawtalk.ui.theme.CodeShape
import com.macjuu.nanoclawtalk.ui.theme.MonoLabel
import com.macjuu.nanoclawtalk.ui.theme.PillShape
import com.macjuu.nanoclawtalk.ui.theme.Spacing

/**
 * One conversation bubble: user bubbles are accent-filled plain text on the right; agent
 * bubbles are bordered surfaces on the left with Markdown rendering. Max 80 % width. Long-press
 * copies the raw text on user bubbles; on agent bubbles it opens the reaction bar (the four
 * fixed reactions + Copy, also exposed as TalkBack custom actions). A settled reaction is a
 * small pill under the bubble; a failed one is tinted and taps to retry. A photo bubble (D19)
 * shows its image above the caption (or caption-less text) through [imageLoader], with a
 * placeholder block while it loads or when it cannot be fetched. Pending/failed states live
 * under the bubble; Retry stays for failed turns.
 */
@Composable
fun MessageBubble(
    item: ChatItem,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    timestampLabel: String? = null,
    onReact: (String) -> Unit = {},
    imageLoader: suspend (ChatImage) -> ImageBitmap? = { null },
) {
    val isUser = item.sender == Sender.USER
    val colors = AppTheme.colors
    val shape = if (isUser) BubbleShapeUser else BubbleShapeAgent
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val copyLabel = stringResource(R.string.conversation_copy)
    val appLabel = stringResource(R.string.app_name)
    var pickerOpen by remember(item.key) { mutableStateOf(false) }
    val reactionLabels =
        Reactions.allowed.associateWith { emoji ->
            stringResource(
                when (emoji) {
                    Reactions.GOOD_BOT -> {
                        R.string.reaction_good_bot
                    }

                    Reactions.BAD_BOT -> {
                        R.string.reaction_bad_bot
                    }

                    Reactions.CONFIRMED -> {
                        R.string.reaction_confirmed
                    }

                    else -> {
                        R.string.reaction_confused
                    }
                },
            )
        }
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
                                ).pointerInput(item.key, isUser) {
                                    detectTapGestures(
                                        onTap = { if (pickerOpen) pickerOpen = false },
                                        onLongPress = {
                                            if (isUser) {
                                                copy()
                                            } else {
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                pickerOpen = !pickerOpen
                                            }
                                        },
                                    )
                                }.semantics {
                                    val actions = mutableListOf(CustomAccessibilityAction(copyLabel) { copy() })
                                    if (!isUser) {
                                        Reactions.allowed.forEach { emoji ->
                                            val label = reactionLabels.getValue(emoji)
                                            actions +=
                                                CustomAccessibilityAction(label) {
                                                    onReact(emoji)
                                                    true
                                                }
                                        }
                                    }
                                    customActions = actions
                                }.padding(horizontal = 14.dp, vertical = 10.dp),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                            item.image?.let { image ->
                                BubbleImage(image = image, loader = imageLoader)
                            }
                            if (isUser) {
                                if (item.text.isNotEmpty()) {
                                    Text(
                                        text = item.text,
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = colors.bubbleUserText,
                                    )
                                }
                            } else {
                                MarkdownText(
                                    markdown = item.text,
                                    textColor = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                    if (!isUser && item.reaction != null) {
                        ReactionBadge(
                            emoji = item.reaction,
                            pending = item.reactionPending,
                            onRetry = onRetry,
                        )
                    }
                    if (!isUser && pickerOpen) {
                        ReactionPicker(
                            current = item.reaction,
                            labels = reactionLabels,
                            onPick = { emoji ->
                                pickerOpen = false
                                onReact(emoji)
                            },
                            onCopy = {
                                pickerOpen = false
                                copy()
                            },
                        )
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

                        // Tried and could not reach the host: the outbox retries on its own.
                        PendingVisual.QUEUED -> {
                            Text(
                                text = stringResource(R.string.conversation_queued).uppercase(),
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

                        // The session was closed before the turn reached the host (D33): no
                        // retry can succeed, so the bubble says so without offering one.
                        PendingVisual.ENDED -> {
                            Text(
                                text = stringResource(R.string.conversation_session_ended),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(start = 6.dp, end = 6.dp, top = 2.dp),
                            )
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

private sealed interface BubbleImageState {
    data object Loading : BubbleImageState

    data class Loaded(
        val bitmap: ImageBitmap,
    ) : BubbleImageState

    data object Failed : BubbleImageState
}

/**
 * A photo inside a bubble: the decoded bitmap, a placeholder block while it loads, or a
 * tappable placeholder when the image could not be fetched (tap retries the load).
 */
@Composable
private fun BubbleImage(
    image: ChatImage,
    loader: suspend (ChatImage) -> ImageBitmap?,
) {
    val colors = AppTheme.colors
    val photoLabel = stringResource(R.string.conversation_photo)
    val failedLabel = stringResource(R.string.conversation_photo_retry)
    var attempt by remember(image) { mutableIntStateOf(0) }
    val state by
        produceState<BubbleImageState>(initialValue = BubbleImageState.Loading, image, attempt) {
            value = loader(image)?.let { BubbleImageState.Loaded(it) } ?: BubbleImageState.Failed
        }
    when (val current = state) {
        is BubbleImageState.Loaded -> {
            Image(
                bitmap = current.bitmap,
                contentDescription = photoLabel,
                contentScale = ContentScale.Fit,
                modifier = Modifier.sizeIn(maxWidth = 240.dp, maxHeight = 280.dp).clip(CodeShape),
            )
        }

        BubbleImageState.Loading -> {
            PhotoPlaceholder(label = photoLabel, description = photoLabel)
        }

        BubbleImageState.Failed -> {
            PhotoPlaceholder(
                label = photoLabel,
                description = failedLabel,
                onClick = { attempt += 1 },
            )
        }
    }
}

@Composable
private fun PhotoPlaceholder(
    label: String,
    description: String,
    onClick: (() -> Unit)? = null,
) {
    val colors = AppTheme.colors
    Box(
        contentAlignment = Alignment.Center,
        modifier =
            Modifier
                .size(width = 180.dp, height = 130.dp)
                .clip(CodeShape)
                .background(colors.codeBackground)
                .then(
                    if (onClick != null) {
                        Modifier.clickable(role = Role.Button, onClick = onClick)
                    } else {
                        Modifier
                    },
                ).semantics { contentDescription = description },
    ) {
        Text(
            text = label.uppercase(),
            style = MonoLabel.copy(fontSize = 10.sp),
            color = colors.codeForeground,
            modifier = Modifier.clearAndSetSemantics {},
        )
    }
}

/** The emoji shown on a reacted bubble: a pill under it; failed reactions tint and tap to retry. */
@Composable
private fun ReactionBadge(
    emoji: String,
    pending: PendingVisual?,
    onRetry: () -> Unit,
) {
    val colors = AppTheme.colors
    val failed = pending == PendingVisual.FAILED
    val description =
        if (failed) {
            stringResource(R.string.reaction_not_sent)
        } else {
            stringResource(R.string.reaction_badge, emoji)
        }
    val borderColor = if (failed) MaterialTheme.colorScheme.error else colors.bubbleAgentBorder
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier
                .padding(start = 6.dp, top = 4.dp)
                .then(if (failed) Modifier.minimumInteractiveComponentSize() else Modifier)
                .clip(PillShape)
                .background(colors.bubbleAgent)
                .border(1.dp, borderColor, PillShape)
                .then(
                    if (failed) {
                        Modifier.clickable(role = Role.Button) { onRetry() }
                    } else {
                        Modifier
                    },
                ).padding(horizontal = 8.dp, vertical = 2.dp)
                .semantics { contentDescription = description },
    ) {
        Text(
            text = emoji,
            fontSize = 13.sp,
            modifier = Modifier.alpha(if (pending == PendingVisual.FAILED || pending == null) 1f else 0.55f),
        )
    }
}

/** The long-press bar on an agent bubble: the four fixed reactions, then Copy. */
@Composable
private fun ReactionPicker(
    current: String?,
    labels: Map<String, String>,
    onPick: (String) -> Unit,
    onCopy: () -> Unit,
) {
    val colors = AppTheme.colors
    val highlight = MaterialTheme.colorScheme.surfaceVariant
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier
                .padding(top = 4.dp)
                .clip(PillShape)
                .background(colors.bubbleAgent)
                .border(1.dp, colors.bubbleAgentBorder, PillShape)
                .padding(horizontal = 4.dp, vertical = 2.dp),
    ) {
        Reactions.allowed.forEach { emoji ->
            val label = labels.getValue(emoji)
            Box(
                contentAlignment = Alignment.Center,
                modifier =
                    Modifier
                        .size(48.dp)
                        .clip(PillShape)
                        .then(
                            if (emoji == current) {
                                Modifier.background(highlight)
                            } else {
                                Modifier
                            },
                        ).clickable(role = Role.Button) { onPick(emoji) }
                        .semantics { contentDescription = label },
            ) {
                Text(text = emoji, fontSize = 20.sp)
            }
        }
        VerticalDivider(
            modifier = Modifier.height(24.dp).padding(horizontal = 2.dp),
            color = colors.divider,
        )
        TextButton(
            onClick = onCopy,
            contentPadding = PaddingValues(horizontal = 10.dp),
        ) {
            Text(stringResource(R.string.conversation_copy))
        }
    }
}
