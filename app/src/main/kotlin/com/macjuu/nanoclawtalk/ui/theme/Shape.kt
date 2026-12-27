package com.macjuu.nanoclawtalk.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

/** Tight radii — the Technical direction. */
val AppShapes: Shapes =
    Shapes(
        extraSmall = RoundedCornerShape(4.dp),
        small = RoundedCornerShape(8.dp),
        medium = RoundedCornerShape(12.dp),
        large = RoundedCornerShape(16.dp),
        extraLarge = RoundedCornerShape(20.dp),
    )

/** Asymmetric bubble shapes: the tail corner (8 dp) points back toward the speaker. */
val BubbleShapeUser: RoundedCornerShape =
    RoundedCornerShape(
        topStart = 12.dp,
        topEnd = 12.dp,
        bottomEnd = 4.dp,
        bottomStart = 12.dp,
    )

val BubbleShapeAgent: RoundedCornerShape =
    RoundedCornerShape(
        topStart = 12.dp,
        topEnd = 12.dp,
        bottomEnd = 12.dp,
        bottomStart = 4.dp,
    )

val CodeShape: RoundedCornerShape = RoundedCornerShape(8.dp)
val FieldShape: RoundedCornerShape = RoundedCornerShape(12.dp)
val OrbShape: RoundedCornerShape = RoundedCornerShape(14.dp)
val CardShape: RoundedCornerShape = RoundedCornerShape(12.dp)
val PillShape: RoundedCornerShape = RoundedCornerShape(50)
