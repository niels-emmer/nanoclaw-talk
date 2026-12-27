package com.macjuu.nanoclawtalk.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * Fixed brand palette — Slice 4 "Technical" direction (D13): slate dark-first with a cyan
 * accent, and a paper/ink light variant. Deliberately not wallpaper-driven.
 */
private val Slate0 = Color(0xFF0D1117)
private val Slate1 = Color(0xFF161B22)
private val Slate2 = Color(0xFF1B2530)
private val Slate3 = Color(0xFF212A34)
private val Slate4 = Color(0xFF30363D)
private val SlateText = Color(0xFFE6EDF3)
private val SlateMuted = Color(0xFF9BA7B4)
private val Cyan = Color(0xFF2DD4BF)
private val CyanInk = Color(0xFF04201D)
private val CyanContainer = Color(0xFF103B36)
private val CyanOnContainer = Color(0xFFA7F3EA)

private val Paper0 = Color(0xFFEEF1F4)
private val Paper1 = Color(0xFFFFFFFF)
private val Paper2 = Color(0xFFF7F9FB)
private val Paper3 = Color(0xFFE3E9EF)
private val Ink = Color(0xFF16202B)
private val InkMuted = Color(0xFF4B5B6C)
private val OutlineLight = Color(0xFFC7D2DD)
private val OutlineLightVariant = Color(0xFFDCE4EB)
private val Teal = Color(0xFF0F766E)
private val TealContainer = Color(0xFFD9F2EF)
private val TealOnContainer = Color(0xFF06403C)

internal val LightColorScheme: ColorScheme =
    lightColorScheme(
        primary = Teal,
        onPrimary = Color.White,
        primaryContainer = TealContainer,
        onPrimaryContainer = TealOnContainer,
        secondary = Color(0xFF1D5B7A),
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFDDEEF6),
        onSecondaryContainer = Color(0xFF0A3446),
        tertiary = Color(0xFF6B4E00),
        onTertiary = Color.White,
        background = Paper0,
        onBackground = Ink,
        surface = Paper1,
        onSurface = Ink,
        surfaceVariant = Paper3,
        onSurfaceVariant = InkMuted,
        surfaceContainer = Paper2,
        surfaceContainerLow = Paper1,
        surfaceContainerHigh = Paper3,
        surfaceContainerHighest = Paper3,
        surfaceContainerLowest = Paper1,
        outline = OutlineLight,
        outlineVariant = OutlineLightVariant,
        error = Color(0xFFB3261E),
        onError = Color.White,
        errorContainer = Color(0xFFF9DEDC),
        onErrorContainer = Color(0xFF410E0B),
        inverseSurface = Slate1,
        inverseOnSurface = SlateText,
        scrim = Color.Black,
        surfaceTint = Teal,
    )

internal val DarkColorScheme: ColorScheme =
    darkColorScheme(
        primary = Cyan,
        onPrimary = CyanInk,
        primaryContainer = CyanContainer,
        onPrimaryContainer = CyanOnContainer,
        secondary = Color(0xFF58C4DC),
        onSecondary = Color(0xFF00363F),
        secondaryContainer = Color(0xFF1B3A44),
        onSecondaryContainer = Color(0xFFBDEEF8),
        tertiary = Color(0xFFE8C468),
        onTertiary = Color(0xFF3B2F00),
        background = Slate0,
        onBackground = SlateText,
        surface = Slate1,
        onSurface = SlateText,
        surfaceVariant = Slate2,
        onSurfaceVariant = SlateMuted,
        surfaceContainer = Slate1,
        surfaceContainerLow = Slate1,
        surfaceContainerHigh = Slate2,
        surfaceContainerHighest = Slate3,
        surfaceContainerLowest = Slate0,
        outline = Slate4,
        outlineVariant = Slate3,
        error = Color(0xFFFF7B72),
        onError = Color(0xFF3A0A08),
        errorContainer = Color(0xFF4E1512),
        onErrorContainer = Color(0xFFFFDAD6),
        inverseSurface = SlateText,
        inverseOnSurface = Slate1,
        scrim = Color.Black,
        surfaceTint = Cyan,
    )

/** Semantic tokens Material 3 does not carry (bubbles, code, status, brand, orb). */
@Immutable
data class AppColors(
    val bubbleAgent: Color,
    val bubbleAgentBorder: Color,
    val bubbleUser: Color,
    val bubbleUserText: Color,
    val bubbleTimestamp: Color,
    val codeBackground: Color,
    val codeForeground: Color,
    val codeBorder: Color,
    val inlineCodeBackground: Color,
    val inlineCodeForeground: Color,
    val link: Color,
    val statusOkBackground: Color,
    val statusOkForeground: Color,
    val statusBusyBackground: Color,
    val statusBusyForeground: Color,
    val statusWarnBackground: Color,
    val statusWarnForeground: Color,
    val statusOffBackground: Color,
    val statusOffForeground: Color,
    val brandMarkBackground: Color,
    val brandMarkBorder: Color,
    val brandMarkForeground: Color,
    val orbIdleBackground: Color,
    val orbIdleForeground: Color,
    val orbActiveBackground: Color,
    val orbActiveForeground: Color,
    val orbListeningRing: Color,
    val divider: Color,
    val fieldBackground: Color,
    val fieldBorder: Color,
    val topBarBackground: Color,
    val savedSnackbar: Color,
)

internal val LightAppColors: AppColors =
    AppColors(
        bubbleAgent = Paper1,
        bubbleAgentBorder = OutlineLight,
        bubbleUser = Teal,
        bubbleUserText = Color.White,
        bubbleTimestamp = InkMuted,
        codeBackground = Slate0,
        codeForeground = Color(0xFFBFE9E2),
        codeBorder = Slate4,
        inlineCodeBackground = Color(0xFFDCEDEA),
        inlineCodeForeground = Color(0xFF0B5C56),
        link = Teal,
        statusOkBackground = Color(0xFFE2F3F0),
        statusOkForeground = Color(0xFF0B5C56),
        statusBusyBackground = Color(0xFFE3EEF7),
        statusBusyForeground = Color(0xFF1D5B7A),
        statusWarnBackground = Color(0xFFFDF0D5),
        statusWarnForeground = Color(0xFF6B4E00),
        statusOffBackground = Color(0xFFF9E0DF),
        statusOffForeground = Color(0xFF8C2F28),
        brandMarkBackground = Paper0,
        brandMarkBorder = Teal,
        brandMarkForeground = Teal,
        orbIdleBackground = Paper1,
        orbIdleForeground = Teal,
        orbActiveBackground = TealContainer,
        orbActiveForeground = TealOnContainer,
        orbListeningRing = Teal,
        divider = OutlineLightVariant,
        fieldBackground = Paper1,
        fieldBorder = OutlineLight,
        topBarBackground = Paper0,
        savedSnackbar = Color(0xFF1B3A44),
    )

internal val DarkAppColors: AppColors =
    AppColors(
        bubbleAgent = Slate1,
        bubbleAgentBorder = Slate4,
        bubbleUser = Cyan,
        bubbleUserText = CyanInk,
        bubbleTimestamp = SlateMuted,
        codeBackground = Color(0xFF0A0F14),
        codeForeground = Color(0xFF7EE7D5),
        codeBorder = Slate4,
        inlineCodeBackground = Color(0xFF14332F),
        inlineCodeForeground = Color(0xFF9BF0E4),
        link = Cyan,
        statusOkBackground = Color(0xFF102B28),
        statusOkForeground = Cyan,
        statusBusyBackground = Color(0xFF132C36),
        statusBusyForeground = Color(0xFF58C4DC),
        statusWarnBackground = Color(0xFF33290B),
        statusWarnForeground = Color(0xFFE8C468),
        statusOffBackground = Color(0xFF3A1512),
        statusOffForeground = Color(0xFFFF938C),
        brandMarkBackground = Slate0,
        brandMarkBorder = Cyan,
        brandMarkForeground = Cyan,
        orbIdleBackground = Slate1,
        orbIdleForeground = Cyan,
        orbActiveBackground = CyanContainer,
        orbActiveForeground = CyanOnContainer,
        orbListeningRing = Cyan,
        divider = Slate4,
        fieldBackground = Slate1,
        fieldBorder = Slate4,
        topBarBackground = Slate0,
        savedSnackbar = Color(0xFFBDEEF8),
    )

internal val LocalAppColors = staticCompositionLocalOf { LightAppColors }
