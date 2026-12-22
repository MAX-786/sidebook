package io.github.max786.sidebook.ui.theme

import android.provider.Settings
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import io.github.max786.sidebook.data.Cover
import io.github.max786.sidebook.data.ThemeChoice

/**
 * The app is a desk with paper on it. Everything around the notes is neutral grey, the notebooks
 * bring the only colour, and [signal] red means one thing: this captures the screen.
 */
@Immutable
data class SidebookColors(
    /** Behind everything. */
    val desk: Color,
    /** Raised surfaces: the open notebook, toolbars, sheets. */
    val sheet: Color,
    /** Notes are written on this in both themes, so pages always look like their printout. */
    val paper: Color,
    val ink: Color,
    val inkSoft: Color,
    val inkFaint: Color,
    val line: Color,
    val selected: Color,
    val signal: Color,
    val onSignal: Color = Color.White,
    val isDark: Boolean,
)

val LightColors = SidebookColors(
    desk = Color(0xFFEBECEC),
    sheet = Color(0xFFF7F7F7),
    paper = Color(0xFFFFFFFF),
    ink = Color(0xFF17191C),
    inkSoft = Color(0xFF565C63),
    inkFaint = Color(0xFF8B9197),
    line = Color(0xFFD6D8DB),
    selected = Color(0xFFE1E3E4),
    signal = Color(0xFFDE3426),
    isDark = false,
)

val DarkColors = SidebookColors(
    desk = Color(0xFF121416),
    sheet = Color(0xFF1C1F22),
    paper = Color(0xFFF4F4F2),
    ink = Color(0xFFECEDEE),
    inkSoft = Color(0xFFA9AFB5),
    inkFaint = Color(0xFF747B82),
    line = Color(0xFF33383D),
    selected = Color(0xFF2C3034),
    signal = Color(0xFFDC3B2D),
    isDark = true,
)

/** Used on top of other apps, where the video decides what is behind it. Always dark. */
val OverlayColors = SidebookColors(
    desk = Color(0xFF111315),
    sheet = Color(0xFF1B1D20),
    paper = Color(0xFFFFFFFF),
    ink = Color(0xFFF1F2F3),
    inkSoft = Color(0xFFA9AFB5),
    inkFaint = Color(0xFF747B82),
    line = Color(0xFF3A3E43),
    selected = Color(0xFF2C2F33),
    signal = Color(0xFFDE3426),
    isDark = true,
)

val Cover.color: Color
    get() = when (this) {
        Cover.Green -> Color(0xFF1F4D3A)
        Cover.Brick -> Color(0xFF9E4036)
        Cover.Navy -> Color(0xFF22345C)
        Cover.Mustard -> Color(0xFF94680F)
        Cover.Slate -> Color(0xFF4A5560)
        Cover.Teal -> Color(0xFF1D5C66)
        Cover.Plum -> Color(0xFF6A2C46)
        Cover.Brown -> Color(0xFF66472F)
    }

val LocalColors = staticCompositionLocalOf { LightColors }

/** True when the user switched animations off in the system settings. */
val LocalReducedMotion = staticCompositionLocalOf { false }

object Theme {
    val colors: SidebookColors
        @Composable get() = LocalColors.current
}

@Composable
fun ThemeChoice.isDark(): Boolean = when (this) {
    ThemeChoice.System -> isSystemInDarkTheme()
    ThemeChoice.Light -> false
    ThemeChoice.Dark -> true
}

/** The colours of the app itself. What lies over a video has [OverlayColors]. */
@Composable
fun ThemeChoice.colors(): SidebookColors = if (isDark()) DarkColors else LightColors

@Composable
fun SidebookTheme(colors: SidebookColors, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val reducedMotion = remember {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
    MaterialTheme(colorScheme = colors.toMaterial(), typography = MaterialType) {
        CompositionLocalProvider(
            LocalColors provides colors,
            LocalReducedMotion provides reducedMotion,
            // Everything is in English, and pages lie where the pen wrote on them. Nothing may be turned around in a
            // language that is written from the right.
            LocalLayoutDirection provides LayoutDirection.Ltr,
            LocalContentColor provides colors.ink,
            LocalTextSelectionColors provides TextSelectionColors(
                handleColor = colors.ink,
                backgroundColor = colors.ink.copy(alpha = 0.18f),
            ),
            content = content,
        )
    }
}

/** Every role is set. Any that is left out would show up somewhere in Material's own violet. */
private fun SidebookColors.toMaterial(): ColorScheme {
    val base = if (isDark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = ink, onPrimary = sheet, primaryContainer = selected, onPrimaryContainer = ink, inversePrimary = selected,
        secondary = inkSoft, onSecondary = sheet, secondaryContainer = selected, onSecondaryContainer = ink,
        tertiary = ink, onTertiary = sheet, tertiaryContainer = selected, onTertiaryContainer = ink,
        background = desk, onBackground = ink,
        surface = sheet, onSurface = ink, surfaceVariant = selected, onSurfaceVariant = inkSoft, surfaceTint = sheet,
        surfaceDim = desk, surfaceBright = sheet,
        surfaceContainerLowest = sheet, surfaceContainerLow = sheet, surfaceContainer = sheet,
        surfaceContainerHigh = sheet, surfaceContainerHighest = selected,
        inverseSurface = ink, inverseOnSurface = sheet,
        outline = inkFaint, outlineVariant = line,
        error = signal, onError = onSignal, errorContainer = selected, onErrorContainer = ink,
        primaryFixed = selected, primaryFixedDim = selected, onPrimaryFixed = ink, onPrimaryFixedVariant = ink,
        secondaryFixed = selected, secondaryFixedDim = selected, onSecondaryFixed = ink, onSecondaryFixedVariant = ink,
        tertiaryFixed = selected, tertiaryFixedDim = selected, onTertiaryFixed = ink, onTertiaryFixedVariant = ink,
    )
}
