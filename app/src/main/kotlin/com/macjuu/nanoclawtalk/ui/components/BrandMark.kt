package com.macjuu.nanoclawtalk.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.macjuu.nanoclawtalk.ui.theme.AppTheme

/**
 * The brand mark: two slanted strokes ("//") in a bordered tile — the Technical direction's
 * take on the old speech-bubble icon. Drawn on a Canvas so it adds no text semantics.
 */
@Composable
fun BrandMark(
    modifier: Modifier = Modifier,
    size: Dp = 36.dp,
) {
    val colors = AppTheme.colors
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier =
            modifier
                .size(size)
                .clip(shape)
                .background(colors.brandMarkBackground)
                .border(1.5.dp, colors.brandMarkBorder, shape),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(size * 0.5f)) {
            val w = this.size.width
            val h = this.size.height
            val stroke = w * 0.16f
            drawLine(
                color = colors.brandMarkForeground,
                start = Offset(w * 0.42f, h * 0.1f),
                end = Offset(w * 0.18f, h * 0.9f),
                strokeWidth = stroke,
                cap = StrokeCap.Round,
            )
            drawLine(
                color = colors.brandMarkForeground,
                start = Offset(w * 0.82f, h * 0.1f),
                end = Offset(w * 0.58f, h * 0.9f),
                strokeWidth = stroke,
                cap = StrokeCap.Round,
            )
        }
    }
}
