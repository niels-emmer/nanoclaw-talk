package com.macjuu.nanoclawtalk.ui.concepts

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Phase 0 visual-direction concepts for Slice 4: three answerable looks for the same
 * Conversation screen, rendered via Roborazzi (light + dark). Throwaway previews — the
 * chosen one becomes the real `ui/theme` + `ui/components` design system.
 */

internal enum class BrandStyle { TILE, BRACKETS, AVATAR }

internal data class ConceptStyle(
    val background: Color,
    val text: Color,
    val textMuted: Color,
    val accent: Color,
    val bubbleAgent: Color,
    val bubbleAgentBorder: Color?,
    val bubbleUser: Color,
    val bubbleUserText: Color,
    val bubbleRadius: Dp,
    val tailRadius: Dp,
    val codeBg: Color,
    val codeText: Color,
    val codeRadius: Dp,
    val statusBg: Color,
    val statusFg: Color,
    val statusText: String,
    val composerBg: Color,
    val composerBorder: Color?,
    val composerHeight: Dp,
    val composerRadius: Dp,
    val orbSize: Dp,
    val orbShape: Shape,
    val orbBrush: Brush,
    val orbGlyph: Color,
    val sendGlyphColor: Color,
    val title: String,
    val titleSize: Int,
    val titleWeight: FontWeight,
    val subtitle: String?,
    val mono: Boolean,
    val bodySize: Int,
    val bodyLineHeight: Int,
    val brand: BrandStyle,
    val avatarBrush: Brush? = null,
)

internal object ConceptStyles {
    private val indigo = Color(0xFF4F46E5)
    private val indigoSoft = Color(0xFF8B87FF)

    /** A. Quiet & tactile — warm paper surfaces, one saturated accent, generous radii. */
    val quietLight =
        ConceptStyle(
            background = Color(0xFFF7F3EC),
            text = Color(0xFF1F1D1A),
            textMuted = Color(0xFF8A8478),
            accent = indigo,
            bubbleAgent = Color(0xFFFFFFFF),
            bubbleAgentBorder = Color(0xFFEAE2D5),
            bubbleUser = indigo,
            bubbleUserText = Color(0xFFFFFFFF),
            bubbleRadius = 26.dp,
            tailRadius = 8.dp,
            codeBg = Color(0xFFF3EEE5),
            codeText = Color(0xFF4B463D),
            codeRadius = 14.dp,
            statusBg = Color(0xFFE4F1E8),
            statusFg = Color(0xFF1D6B41),
            statusText = "Connected",
            composerBg = Color(0xFFFFFFFF),
            composerBorder = Color(0xFFE2D9CB),
            composerHeight = 54.dp,
            composerRadius = 27.dp,
            orbSize = 54.dp,
            orbShape = CircleShape,
            orbBrush = SolidColor(indigo),
            orbGlyph = Color(0xFFFFFFFF),
            sendGlyphColor = Color(0xFFB7AF9F),
            title = "Marvin",
            titleSize = 18,
            titleWeight = FontWeight.SemiBold,
            subtitle = "NanoClaw Talk",
            mono = false,
            bodySize = 15,
            bodyLineHeight = 21,
            brand = BrandStyle.TILE,
        )

    val quietDark =
        ConceptStyle(
            background = Color(0xFF101216),
            text = Color(0xFFEDEAE4),
            textMuted = Color(0xFF8C9099),
            accent = indigoSoft,
            bubbleAgent = Color(0xFF1C1F26),
            bubbleAgentBorder = Color(0xFF2A2E37),
            bubbleUser = Color(0xFF5B55E8),
            bubbleUserText = Color(0xFFFFFFFF),
            bubbleRadius = 26.dp,
            tailRadius = 8.dp,
            codeBg = Color(0xFF23262E),
            codeText = Color(0xFFD7DCE5),
            codeRadius = 14.dp,
            statusBg = Color(0xFF173226),
            statusFg = Color(0xFF6EE7A8),
            statusText = "Connected",
            composerBg = Color(0xFF1C1F26),
            composerBorder = Color(0xFF2C313B),
            composerHeight = 54.dp,
            composerRadius = 27.dp,
            orbSize = 54.dp,
            orbShape = CircleShape,
            orbBrush = SolidColor(indigoSoft),
            orbGlyph = Color(0xFF101216),
            sendGlyphColor = Color(0xFF5E6572),
            title = "Marvin",
            titleSize = 18,
            titleWeight = FontWeight.SemiBold,
            subtitle = "NanoClaw Talk",
            mono = false,
            bodySize = 15,
            bodyLineHeight = 21,
            brand = BrandStyle.TILE,
        )

    private val teal = Color(0xFF0F766E)
    private val tealBright = Color(0xFF2DD4BF)

    /** B. Technical — tight radii, monospace labels and code, dark-first slate + cyan. */
    val technicalLight =
        ConceptStyle(
            background = Color(0xFFEEF1F4),
            text = Color(0xFF16202B),
            textMuted = Color(0xFF5B6B7C),
            accent = teal,
            bubbleAgent = Color(0xFFFFFFFF),
            bubbleAgentBorder = Color(0xFFC7D2DD),
            bubbleUser = teal,
            bubbleUserText = Color(0xFFFFFFFF),
            bubbleRadius = 12.dp,
            tailRadius = 4.dp,
            codeBg = Color(0xFF0F1A20),
            codeText = Color(0xFFBFE9E2),
            codeRadius = 8.dp,
            statusBg = Color(0xFFE2F3F0),
            statusFg = Color(0xFF0B5C56),
            statusText = "CONNECTED",
            composerBg = Color(0xFFFFFFFF),
            composerBorder = Color(0xFFC7D2DD),
            composerHeight = 48.dp,
            composerRadius = 12.dp,
            orbSize = 48.dp,
            orbShape = RoundedCornerShape(14.dp),
            orbBrush = SolidColor(Color(0xFFFFFFFF)),
            orbGlyph = teal,
            sendGlyphColor = Color(0xFF8A9AAA),
            title = "MARVIN",
            titleSize = 16,
            titleWeight = FontWeight.Bold,
            subtitle = "nanoclaw · mobile",
            mono = true,
            bodySize = 14,
            bodyLineHeight = 20,
            brand = BrandStyle.BRACKETS,
        )

    val technicalDark =
        ConceptStyle(
            background = Color(0xFF0D1117),
            text = Color(0xFFE6EDF3),
            textMuted = Color(0xFF7D8590),
            accent = tealBright,
            bubbleAgent = Color(0xFF161B22),
            bubbleAgentBorder = Color(0xFF30363D),
            bubbleUser = Color(0xFF2DD4BF),
            bubbleUserText = Color(0xFF04201D),
            bubbleRadius = 12.dp,
            tailRadius = 4.dp,
            codeBg = Color(0xFF0A0F14),
            codeText = Color(0xFF7EE7D5),
            codeRadius = 8.dp,
            statusBg = Color(0xFF102B28),
            statusFg = tealBright,
            statusText = "CONNECTED",
            composerBg = Color(0xFF161B22),
            composerBorder = Color(0xFF30363D),
            composerHeight = 48.dp,
            composerRadius = 12.dp,
            orbSize = 48.dp,
            orbShape = RoundedCornerShape(14.dp),
            orbBrush = SolidColor(Color(0xFF161B22)),
            orbGlyph = tealBright,
            sendGlyphColor = Color(0xFF4D5866),
            title = "MARVIN",
            titleSize = 16,
            titleWeight = FontWeight.Bold,
            subtitle = "nanoclaw · mobile",
            mono = true,
            bodySize = 14,
            bodyLineHeight = 20,
            brand = BrandStyle.BRACKETS,
        )

    private val violet = Color(0xFF7D3CE8)
    private val lilac = Color(0xFFCFA2FF)
    private val coral = Color(0xFFFF7BA8)

    /** C. Material You Expressive — large pills, bold type, playful violet/lime palette. */
    val expressiveLight =
        ConceptStyle(
            background = Color(0xFFFDF7FF),
            text = Color(0xFF211A2B),
            textMuted = Color(0xFF6F6479),
            accent = violet,
            bubbleAgent = Color(0xFFFFFFFF),
            bubbleAgentBorder = null,
            bubbleUser = Color(0xFFE9D5FF),
            bubbleUserText = Color(0xFF2B0A4C),
            bubbleRadius = 28.dp,
            tailRadius = 8.dp,
            codeBg = Color(0xFFF1E6FB),
            codeText = Color(0xFF4A2D6B),
            codeRadius = 16.dp,
            statusBg = Color(0xFFD9F7E2),
            statusFg = Color(0xFF1B6B3A),
            statusText = "Connected",
            composerBg = Color(0xFFF1E4FA),
            composerBorder = null,
            composerHeight = 58.dp,
            composerRadius = 29.dp,
            orbSize = 58.dp,
            orbShape = CircleShape,
            orbBrush = Brush.linearGradient(listOf(violet, coral)),
            orbGlyph = Color(0xFFFFFFFF),
            sendGlyphColor = Color(0xFF9B84B8),
            title = "Marvin",
            titleSize = 22,
            titleWeight = FontWeight.Bold,
            subtitle = null,
            mono = false,
            bodySize = 16,
            bodyLineHeight = 23,
            brand = BrandStyle.AVATAR,
            avatarBrush = Brush.linearGradient(listOf(violet, coral)),
        )

    val expressiveDark =
        ConceptStyle(
            background = Color(0xFF130E1A),
            text = Color(0xFFF2E9FA),
            textMuted = Color(0xFFA99AB8),
            accent = lilac,
            bubbleAgent = Color(0xFF241B30),
            bubbleAgentBorder = null,
            bubbleUser = Color(0xFF4B2E6E),
            bubbleUserText = Color(0xFFF3E4FF),
            bubbleRadius = 28.dp,
            tailRadius = 8.dp,
            codeBg = Color(0xFF2E2140),
            codeText = Color(0xFFE1C9FF),
            codeRadius = 16.dp,
            statusBg = Color(0xFF1F3D2A),
            statusFg = Color(0xFF9BE7B4),
            statusText = "Connected",
            composerBg = Color(0xFF241B30),
            composerBorder = null,
            composerHeight = 58.dp,
            composerRadius = 29.dp,
            orbSize = 58.dp,
            orbShape = CircleShape,
            orbBrush = Brush.linearGradient(listOf(lilac, coral)),
            orbGlyph = Color(0xFF1B0E2B),
            sendGlyphColor = Color(0xFF6E5B87),
            title = "Marvin",
            titleSize = 22,
            titleWeight = FontWeight.Bold,
            subtitle = null,
            mono = false,
            bodySize = 16,
            bodyLineHeight = 23,
            brand = BrandStyle.AVATAR,
            avatarBrush = Brush.linearGradient(listOf(lilac, coral)),
        )
}

@Composable
internal fun ConceptConversation(style: ConceptStyle) {
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(style.background),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Spacer(Modifier.height(40.dp))
            TopBar(style)
            Spacer(Modifier.height(10.dp))
            Column(
                modifier =
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = if (style.mono) "TODAY · 09:41" else "Today",
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center,
                    style = labelStyle(style, 11, FontWeight.Medium),
                )
                UserBubble(style, "What's on my plate today?")
                AgentBubble(style) { AgentReply(style) }
                Timestamp(style, if (style.mono) "09:41" else "9:41")
                UserBubble(style, "Yes — and remind me to call the dentist at 4.")
                AgentTyping(style)
                Spacer(Modifier.weight(1f))
            }
            Composer(style)
            Spacer(Modifier.height(12.dp))
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Box(
                    modifier =
                        Modifier
                            .width(120.dp)
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(style.textMuted.copy(alpha = 0.35f)),
                )
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

private fun labelStyle(
    style: ConceptStyle,
    size: Int,
    weight: FontWeight,
): TextStyle =
    TextStyle(
        color = style.textMuted,
        fontSize = size.sp,
        fontWeight = weight,
        fontFamily = if (style.mono) FontFamily.Monospace else FontFamily.Default,
        letterSpacing = if (style.mono) 1.sp else 0.sp,
    )

@Composable
private fun TopBar(style: ConceptStyle) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        BrandMark(style)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = style.title,
                style =
                    TextStyle(
                        color = style.text,
                        fontSize = style.titleSize.sp,
                        fontWeight = style.titleWeight,
                        fontFamily = if (style.mono) FontFamily.Monospace else FontFamily.Default,
                        letterSpacing = if (style.mono) 2.sp else (-0.2).sp,
                    ),
            )
            style.subtitle?.let { subtitle ->
                Text(
                    text = subtitle,
                    style =
                        TextStyle(
                            color = style.textMuted,
                            fontSize = 11.sp,
                            fontFamily = if (style.mono) FontFamily.Monospace else FontFamily.Default,
                        ),
                )
            }
        }
        StatusPill(style)
        OverflowGlyph(style.textMuted, Modifier.size(20.dp))
    }
}

@Composable
private fun BrandMark(style: ConceptStyle) {
    when (style.brand) {
        BrandStyle.TILE -> {
            Box(
                modifier =
                    Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(style.accent.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                BubbleGlyph(style.accent, Modifier.size(22.dp))
            }
        }

        BrandStyle.BRACKETS -> {
            Box(
                modifier =
                    Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(style.background)
                        .border(1.5.dp, style.accent, RoundedCornerShape(8.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "//",
                    style =
                        TextStyle(
                            color = style.accent,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                        ),
                )
            }
        }

        BrandStyle.AVATAR -> {
            Box(
                modifier =
                    Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(style.avatarBrush ?: SolidColor(style.accent)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "M",
                    style =
                        TextStyle(
                            color = Color.White,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                )
            }
        }
    }
}

@Composable
private fun StatusPill(style: ConceptStyle) {
    Row(
        modifier =
            Modifier
                .clip(RoundedCornerShape(50))
                .background(style.statusBg)
                .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier =
                Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(style.statusFg),
        )
        Text(
            text = style.statusText,
            style =
                TextStyle(
                    color = style.statusFg,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = if (style.mono) FontFamily.Monospace else FontFamily.Default,
                    letterSpacing = if (style.mono) 1.sp else 0.sp,
                ),
        )
    }
}

@Composable
private fun UserBubble(
    style: ConceptStyle,
    text: String,
) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        Box(
            modifier =
                Modifier
                    .widthIn(max = 296.dp)
                    .clip(
                        RoundedCornerShape(
                            topStart = style.bubbleRadius,
                            topEnd = style.bubbleRadius,
                            bottomEnd = style.tailRadius,
                            bottomStart = style.bubbleRadius,
                        ),
                    )
                    .background(style.bubbleUser)
                    .padding(horizontal = 16.dp, vertical = 11.dp),
        ) {
            Text(
                text = text,
                style =
                    TextStyle(
                        color = style.bubbleUserText,
                        fontSize = style.bodySize.sp,
                        lineHeight = style.bodyLineHeight.sp,
                    ),
            )
        }
    }
}

@Composable
private fun AgentBubble(
    style: ConceptStyle,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape =
        RoundedCornerShape(
            topStart = style.bubbleRadius,
            topEnd = style.bubbleRadius,
            bottomEnd = style.bubbleRadius,
            bottomStart = style.tailRadius,
        )
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
        Column(
            modifier =
                Modifier
                    .widthIn(min = 272.dp, max = 304.dp)
                    .clip(shape)
                    .background(style.bubbleAgent)
                    .then(
                        if (style.bubbleAgentBorder != null) {
                            Modifier.border(1.dp, style.bubbleAgentBorder, shape)
                        } else {
                            Modifier
                        },
                    )
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            content = content,
        )
    }
}

@Composable
private fun AgentReply(style: ConceptStyle) {
    val reply =
        buildAnnotatedString {
            withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = style.text)) { append("Two things: ") }
            append("the build is green and the release notes are drafted. Want me to tag ")
            withStyle(
                SpanStyle(
                    fontFamily = FontFamily.Monospace,
                    fontSize = (style.bodySize - 2).sp,
                    color = style.accent,
                ),
            ) { append("v0.4.0") }
            append(" now?")
        }
    Text(
        text = reply,
        style =
            TextStyle(
                color = style.text,
                fontSize = style.bodySize.sp,
                lineHeight = style.bodyLineHeight.sp,
            ),
    )
    Box(
        modifier =
            Modifier
                .padding(top = 10.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(style.codeRadius))
                .background(style.codeBg)
                .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        Text(
            text = "git tag -a v0.4.0 -m \"Slice 4\"",
            style =
                TextStyle(
                    color = style.codeText,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    fontFamily = FontFamily.Monospace,
                ),
        )
    }
}

@Composable
private fun Timestamp(
    style: ConceptStyle,
    text: String,
) {
    Text(
        text = text,
        modifier = Modifier.padding(start = 6.dp),
        style = labelStyle(style, 10, FontWeight.Medium),
    )
}

@Composable
private fun AgentTyping(style: ConceptStyle) {
    val shape =
        RoundedCornerShape(
            topStart = style.bubbleRadius,
            topEnd = style.bubbleRadius,
            bottomEnd = style.bubbleRadius,
            bottomStart = style.tailRadius,
        )
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
        Row(
            modifier =
                Modifier
                    .clip(shape)
                    .background(style.bubbleAgent)
                    .then(
                        if (style.bubbleAgentBorder != null) {
                            Modifier.border(1.dp, style.bubbleAgentBorder, shape)
                        } else {
                            Modifier
                        },
                    )
                    .padding(horizontal = 18.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            listOf(0.35f, 0.65f, 1f).forEach { alpha ->
                Box(
                    modifier =
                        Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(style.textMuted.copy(alpha = alpha)),
                )
            }
        }
    }
}

@Composable
private fun Composer(style: ConceptStyle) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val fieldShape = RoundedCornerShape(style.composerRadius)
        Row(
            modifier =
                Modifier
                    .weight(1f)
                    .height(style.composerHeight)
                    .clip(fieldShape)
                    .background(style.composerBg)
                    .then(
                        if (style.composerBorder != null) {
                            Modifier.border(1.dp, style.composerBorder, fieldShape)
                        } else {
                            Modifier
                        },
                    )
                    .padding(start = 20.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Message",
                modifier = Modifier.weight(1f),
                style =
                    TextStyle(
                        color = style.textMuted,
                        fontSize = style.bodySize.sp,
                    ),
            )
            Box(modifier = Modifier.size(36.dp), contentAlignment = Alignment.Center) {
                SendGlyph(style.sendGlyphColor, Modifier.size(19.dp))
            }
        }
        Box(
            modifier =
                Modifier
                    .size(style.orbSize)
                    .clip(style.orbShape)
                    .background(style.orbBrush),
            contentAlignment = Alignment.Center,
        ) {
            MicGlyph(style.orbGlyph, Modifier.size(style.orbSize * 0.52f))
        }
    }
}

@Composable
private fun BubbleGlyph(
    color: Color,
    modifier: Modifier,
) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        drawRoundRect(
            color = color,
            topLeft = Offset(w * 0.08f, h * 0.16f),
            size = Size(w * 0.84f, h * 0.58f),
            cornerRadius = CornerRadius(w * 0.22f, w * 0.22f),
        )
        val tail =
            Path().apply {
                moveTo(w * 0.3f, h * 0.7f)
                lineTo(w * 0.26f, h * 0.92f)
                lineTo(w * 0.52f, h * 0.73f)
                close()
            }
        drawPath(tail, color)
    }
}

@Composable
private fun MicGlyph(
    color: Color,
    modifier: Modifier,
) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = w * 0.1f, cap = StrokeCap.Round)
        drawRoundRect(
            color = color,
            topLeft = Offset(w * 0.37f, h * 0.1f),
            size = Size(w * 0.26f, h * 0.46f),
            cornerRadius = CornerRadius(w * 0.13f, w * 0.13f),
        )
        drawArc(
            color = color,
            startAngle = 0f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = Offset(w * 0.24f, h * 0.3f),
            size = Size(w * 0.52f, h * 0.44f),
            style = stroke,
        )
        drawLine(
            color = color,
            start = Offset(w * 0.5f, h * 0.74f),
            end = Offset(w * 0.5f, h * 0.9f),
            strokeWidth = w * 0.1f,
            cap = StrokeCap.Round,
        )
    }
}

@Composable
private fun SendGlyph(
    color: Color,
    modifier: Modifier,
) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val path =
            Path().apply {
                moveTo(w * 0.5f, h * 0.1f)
                lineTo(w * 0.9f, h * 0.9f)
                lineTo(w * 0.5f, h * 0.7f)
                lineTo(w * 0.1f, h * 0.9f)
                close()
            }
        drawPath(path, color)
    }
}

@Composable
private fun OverflowGlyph(
    color: Color,
    modifier: Modifier,
) {
    Canvas(modifier) {
        val r = size.width * 0.1f
        for (i in 0..2) {
            drawCircle(
                color = color,
                radius = r,
                center = Offset(size.width / 2f, size.height * (0.22f + 0.28f * i)),
            )
        }
    }
}
