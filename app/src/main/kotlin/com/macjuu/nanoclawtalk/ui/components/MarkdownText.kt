package com.macjuu.nanoclawtalk.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.macjuu.nanoclawtalk.R
import com.macjuu.nanoclawtalk.ui.theme.AppTheme
import com.macjuu.nanoclawtalk.ui.theme.CodeShape
import com.macjuu.nanoclawtalk.ui.theme.MonoCode
import com.macjuu.nanoclawtalk.ui.theme.MonoLabel
import com.mikepenz.markdown.compose.components.markdownComponents
import com.mikepenz.markdown.compose.elements.MarkdownCodeBlock
import com.mikepenz.markdown.compose.elements.MarkdownCodeFence
import com.mikepenz.markdown.m3.Markdown
import com.mikepenz.markdown.m3.markdownColor
import com.mikepenz.markdown.m3.markdownTypography
import com.mikepenz.markdown.model.rememberMarkdownState

/**
 * Reply Markdown rendered by multiplatform-markdown-renderer (GFM: headings, lists, tables,
 * quotes, links, alerts), themed to the brand palette. Fenced code blocks get a terminal-style
 * header with the language and a 48 dp copy button.
 */
@Composable
fun MarkdownText(
    markdown: String,
    modifier: Modifier = Modifier,
    textColor: Color = MaterialTheme.colorScheme.onSurface,
) {
    val colors = AppTheme.colors
    val base =
        MaterialTheme.typography.bodyLarge.copy(
            color = textColor,
            fontSize = 14.sp,
            lineHeight = 20.sp,
        )
    // Parse synchronously: replies are short, and deterministic tests/screenshots are worth it.
    val state = rememberMarkdownState(markdown, retainState = true, immediate = true)
    val markdownColors =
        markdownColor(
            text = textColor,
            codeBackground = colors.codeBackground,
            inlineCodeBackground = colors.inlineCodeBackground,
            dividerColor = colors.divider,
            tableBackground = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
            darkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f,
        )
    val markdownStyles =
        markdownTypography(
            h1 = base.copy(fontSize = 19.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold),
            h2 = base.copy(fontSize = 17.sp, lineHeight = 23.sp, fontWeight = FontWeight.Bold),
            h3 = base.copy(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold),
            h4 = base.copy(fontSize = 15.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold),
            h5 = base.copy(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
            h6 = base.copy(fontSize = 13.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold),
            text = base,
            paragraph = base,
            ordered = base,
            bullet = base,
            list = base,
            quote = base.copy(fontStyle = FontStyle.Italic, color = MaterialTheme.colorScheme.onSurfaceVariant),
            code = MonoCode.copy(color = colors.codeForeground),
            inlineCode =
                MonoCode.copy(
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    color = colors.inlineCodeForeground,
                ),
            textLink =
                TextLinkStyles(
                    style =
                        SpanStyle(
                            color = colors.link,
                            fontWeight = FontWeight.SemiBold,
                            textDecoration = TextDecoration.Underline,
                        ),
                ),
            table = base.copy(fontSize = 13.sp, lineHeight = 18.sp),
            alertTitle = base.copy(fontWeight = FontWeight.SemiBold),
        )
    Markdown(
        markdownState = state,
        colors = markdownColors,
        typography = markdownStyles,
        modifier = modifier,
        components =
            markdownComponents(
                codeFence = { model ->
                    MarkdownCodeFence(
                        model.content,
                        model.node,
                        style = model.typography.code,
                    ) { code, language, style ->
                        StyledCodeBlock(code, language, style)
                    }
                },
                codeBlock = { model ->
                    MarkdownCodeBlock(
                        model.content,
                        model.node,
                        style = model.typography.code,
                    ) { code, language, style ->
                        StyledCodeBlock(code, language, style)
                    }
                },
            ),
    )
}

@Composable
private fun StyledCodeBlock(
    code: String,
    language: String?,
    style: TextStyle,
) {
    val colors = AppTheme.colors
    val context = LocalContext.current
    val copyLabel = stringResource(R.string.conversation_copy)
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(vertical = 6.dp)
                .clip(CodeShape)
                .background(colors.codeBackground)
                .border(1.dp, colors.codeBorder, CodeShape),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = (language?.takeIf { it.isNotBlank() } ?: "code").uppercase(),
                style = MonoLabel.copy(fontSize = 10.sp, letterSpacing = 1.sp),
                color = colors.codeForeground.copy(alpha = 0.7f),
            )
            IconButton(
                onClick = {
                    context
                        .getSystemService(ClipboardManager::class.java)
                        ?.setPrimaryClip(ClipData.newPlainText("code", code))
                },
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_copy),
                    contentDescription = copyLabel,
                    tint = colors.codeForeground.copy(alpha = 0.8f),
                    modifier = Modifier.size(16.dp),
                )
            }
        }
        HorizontalDivider(color = colors.codeBorder, thickness = 1.dp)
        Text(
            text = code.trimEnd(),
            style = style.copy(color = colors.codeForeground),
            modifier =
                Modifier
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 10.dp),
        )
    }
}
