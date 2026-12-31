package com.macjuu.nanoclawtalk.ptt

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.macjuu.nanoclawtalk.R
import com.macjuu.nanoclawtalk.ui.components.MicOrb
import com.macjuu.nanoclawtalk.ui.components.OrbState
import com.macjuu.nanoclawtalk.ui.theme.AppTheme
import com.macjuu.nanoclawtalk.ui.theme.CardShape
import com.macjuu.nanoclawtalk.ui.theme.FieldShape
import com.macjuu.nanoclawtalk.ui.theme.MonoLabel
import com.macjuu.nanoclawtalk.ui.theme.Spacing

/**
 * The PTT overlay card: tap-to-talk (non-launcher entry), permission ask, live transcript,
 * Stop / cancel, or an error that dismisses itself. Rendered over a dimmed, translucent
 * background; tap outside or Back cancels.
 */
@Composable
internal fun PttScreenContent(
    state: PttUiState,
    onAllowMicrophone: () -> Unit,
    onStop: () -> Unit,
    onCancel: () -> Unit,
    onStart: () -> Unit = {},
    onOpenComposer: () -> Unit = {},
    onTakePhoto: () -> Unit = {},
) {
    val colors = AppTheme.colors
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.55f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onCancel,
                ).padding(Spacing.lg),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier =
                Modifier
                    .widthIn(max = 360.dp)
                    .fillMaxWidth()
                    .clip(CardShape)
                    .background(MaterialTheme.colorScheme.surface)
                    .border(1.dp, MaterialTheme.colorScheme.outline, CardShape)
                    // Swallow taps on the card so only the scrim dismisses.
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    ).padding(Spacing.xl),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.ptt_alias_label).uppercase(),
                    style = MonoLabel.copy(letterSpacing = 1.4.sp, fontSize = 12.sp),
                    color = colors.statusOkForeground,
                )
                IconButton(onClick = onCancel, modifier = Modifier.size(48.dp)) {
                    Icon(
                        painter = painterResource(R.drawable.ic_close),
                        contentDescription = stringResource(R.string.ptt_cancel),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            when (state.phase) {
                PttPhase.NEED_PERMISSION -> {
                    Text(
                        text = stringResource(R.string.ptt_permission_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = stringResource(R.string.ptt_permission_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    Button(
                        onClick = onAllowMicrophone,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.ptt_permission_allow))
                    }
                }

                PttPhase.READY -> {
                    MicOrb(state = OrbState.IDLE, onClick = onStart)
                    Text(
                        text = stringResource(R.string.ptt_ready_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = stringResource(R.string.ptt_ready_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }

                PttPhase.LISTENING -> {
                    MicOrb(state = OrbState.LISTENING, onClick = onStop)
                    Text(
                        text = stringResource(R.string.conversation_listening),
                        style = MonoLabel.copy(letterSpacing = 1.2.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Box(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .clip(FieldShape)
                                .background(colors.fieldBackground)
                                .border(1.dp, colors.fieldBorder, FieldShape)
                                .padding(horizontal = Spacing.md, vertical = Spacing.md),
                    ) {
                        Text(
                            text = state.partial.ifBlank { stringResource(R.string.ptt_listening_hint) },
                            style = MaterialTheme.typography.bodyLarge,
                            color =
                                if (state.partial.isBlank()) {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Button(
                            onClick = onStop,
                            enabled = !state.sending,
                            modifier = Modifier.weight(1f),
                        ) {
                            val label =
                                if (state.sending) {
                                    R.string.conversation_pending
                                } else {
                                    R.string.conversation_stop_voice
                                }
                            Text(stringResource(label))
                        }
                        // Hand off from voice to the other two ways to talk to the agent: the
                        // full app with the composer focused, or the camera straight to a photo
                        // turn. Small so both fit beside Stop in the 320 dp card.
                        FilledTonalIconButton(
                            onClick = onOpenComposer,
                            enabled = !state.sending,
                            modifier = Modifier.size(44.dp),
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_keyboard),
                                contentDescription = stringResource(R.string.ptt_open_composer),
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        FilledTonalIconButton(
                            onClick = onTakePhoto,
                            enabled = !state.sending,
                            modifier = Modifier.size(44.dp),
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_camera),
                                contentDescription = stringResource(R.string.conversation_take_photo),
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }

                PttPhase.ERROR -> {
                    Text(
                        text = stringResource(errorRes(state.error)),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.error,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

private fun errorRes(error: PttError?): Int =
    when (error) {
        PttError.NO_SPEECH -> R.string.conversation_voice_no_match
        PttError.TOO_LONG -> R.string.ptt_error_too_long
        PttError.UNAVAILABLE -> R.string.conversation_voice_unavailable
        PttError.FAILED, null -> R.string.conversation_voice_failed
    }
