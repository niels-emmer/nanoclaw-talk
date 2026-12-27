package com.macjuu.nanoclawtalk.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.macjuu.nanoclawtalk.ui.theme.AppTheme
import com.macjuu.nanoclawtalk.ui.theme.CardShape
import com.macjuu.nanoclawtalk.ui.theme.Spacing

enum class StatusCardTone { INFO, WARN, ERROR }

/** Inline status card for setup / auth / unreachable / voice errors. */
@Composable
fun StatusCard(
    text: String,
    modifier: Modifier = Modifier,
    tone: StatusCardTone = StatusCardTone.INFO,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val colors = AppTheme.colors
    val (background, border, foreground) =
        when (tone) {
            StatusCardTone.INFO -> {
                Triple(
                    MaterialTheme.colorScheme.surface,
                    MaterialTheme.colorScheme.outline,
                    MaterialTheme.colorScheme.onSurface,
                )
            }

            StatusCardTone.WARN -> {
                Triple(
                    colors.statusWarnBackground,
                    colors.statusWarnForeground.copy(alpha = 0.35f),
                    colors.statusWarnForeground,
                )
            }

            StatusCardTone.ERROR -> {
                Triple(
                    MaterialTheme.colorScheme.errorContainer,
                    MaterialTheme.colorScheme.error.copy(alpha = 0.35f),
                    MaterialTheme.colorScheme.onErrorContainer,
                )
            }
        }
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .clip(CardShape)
                .background(background)
                .border(1.dp, border, CardShape)
                .padding(start = Spacing.md, end = Spacing.xs, top = Spacing.xs, bottom = Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = foreground,
            modifier = Modifier.weight(1f).padding(vertical = Spacing.sm),
        )
        if (actionLabel != null && onAction != null) {
            TextButton(onClick = onAction) {
                Text(actionLabel, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}
