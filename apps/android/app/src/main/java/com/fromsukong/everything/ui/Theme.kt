package com.fromsukong.everything.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

@Immutable
data class EverythingColors(
    val bg: Color,
    val ink: Color,
    val muted: Color,
    val line: Color,
    val accent: Color,
    val accentSoft: Color,
    val warn: Color,
    val sheet: Color,
    val isDark: Boolean,
)

val LightEverythingColors = EverythingColors(
    bg = Color(0xFFFBFAF8),
    ink = Color(0xFF1C1D20),
    muted = Color(0xFF72767C),
    line = Color(0xFFE8E5DF),
    accent = Color(0xFF2554C7),
    accentSoft = Color(0xFFE3EAFC),
    warn = Color(0xFFA65F00),
    sheet = Color(0xFFFFFFFF),
    isDark = false,
)

val DarkEverythingColors = EverythingColors(
    bg = Color(0xFF101215),
    ink = Color(0xFFE7E9EC),
    muted = Color(0xFF868C94),
    line = Color(0xFF23262B),
    accent = Color(0xFF8AB4F8),
    accentSoft = Color(0xFF1D2A44),
    warn = Color(0xFFF0B35A),
    sheet = Color(0xFF1A1D21),
    isDark = true,
)

val LocalEverythingColors = staticCompositionLocalOf { LightEverythingColors }

private val LightMaterialColors = lightColorScheme(
    primary = LightEverythingColors.accent,
    onPrimary = LightEverythingColors.bg,
    primaryContainer = LightEverythingColors.accentSoft,
    onPrimaryContainer = LightEverythingColors.accent,
    secondary = LightEverythingColors.accent,
    onSecondary = LightEverythingColors.bg,
    tertiary = LightEverythingColors.warn,
    onTertiary = LightEverythingColors.sheet,
    background = LightEverythingColors.bg,
    onBackground = LightEverythingColors.ink,
    surface = LightEverythingColors.sheet,
    onSurface = LightEverythingColors.ink,
    surfaceVariant = LightEverythingColors.accentSoft,
    onSurfaceVariant = LightEverythingColors.muted,
    outline = LightEverythingColors.line,
    outlineVariant = LightEverythingColors.line,
    error = LightEverythingColors.warn,
    onError = LightEverythingColors.sheet,
)

private val DarkMaterialColors = darkColorScheme(
    primary = DarkEverythingColors.accent,
    onPrimary = DarkEverythingColors.bg,
    primaryContainer = DarkEverythingColors.accentSoft,
    onPrimaryContainer = DarkEverythingColors.accent,
    secondary = DarkEverythingColors.accent,
    onSecondary = DarkEverythingColors.bg,
    tertiary = DarkEverythingColors.warn,
    onTertiary = DarkEverythingColors.bg,
    background = DarkEverythingColors.bg,
    onBackground = DarkEverythingColors.ink,
    surface = DarkEverythingColors.sheet,
    onSurface = DarkEverythingColors.ink,
    surfaceVariant = DarkEverythingColors.accentSoft,
    onSurfaceVariant = DarkEverythingColors.muted,
    outline = DarkEverythingColors.line,
    outlineVariant = DarkEverythingColors.line,
    error = DarkEverythingColors.warn,
    onError = DarkEverythingColors.bg,
)

object EverythingThemeTokens {
    val colors: EverythingColors
        @Composable
        @ReadOnlyComposable
        get() = LocalEverythingColors.current
}

@Composable
fun EverythingTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val palette = if (darkTheme) DarkEverythingColors else LightEverythingColors
    val materialScheme = if (darkTheme) DarkMaterialColors else LightMaterialColors

    CompositionLocalProvider(LocalEverythingColors provides palette) {
        MaterialTheme(
            colorScheme = materialScheme,
            typography = EverythingTypography,
            content = content,
        )
    }
}
