package com.macjuu.nanoclawtalk.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.macjuu.nanoclawtalk.ui.theme.AppTheme
import com.macjuu.nanoclawtalk.ui.theme.MonoLabel
import com.macjuu.nanoclawtalk.ui.theme.PillShape

enum class StatusTone { OK, BUSY, WARN, OFF }

/** Monospace uppercased status chip with a coloured dot (no touch target — not interactive). */
@Composable
fun StatusPill(
    text: String,
    tone: StatusTone,
    modifier: Modifier = Modifier,
) {
    val colors = AppTheme.colors
    val (background, foreground) =
        when (tone) {
            StatusTone.OK -> colors.statusOkBackground to colors.statusOkForeground
            StatusTone.BUSY -> colors.statusBusyBackground to colors.statusBusyForeground
            StatusTone.WARN -> colors.statusWarnBackground to colors.statusWarnForeground
            StatusTone.OFF -> colors.statusOffBackground to colors.statusOffForeground
        }
    Row(
        modifier =
            modifier
                .clip(PillShape)
                .background(background)
                .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier =
                Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(foreground),
        )
        Text(
            text = text.uppercase(),
            style = MonoLabel.copy(fontSize = 10.sp, letterSpacing = 1.sp),
            color = foreground,
            maxLines = 1,
        )
    }
}
