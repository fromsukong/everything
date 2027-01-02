package com.fromsukong.everything.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

@Immutable
data class QuickActionPalette(
    val icon: Color,
    val soft: Color,
)

@Immutable
data class EverythingColors(
    val bg: Color,
    val ink: Color,
    val sheet: Color,
    val primary: Color,
    val onPrimary: Color,
    val softFill: Color,
    val muted: Color,
    val accent: Color,
    val onAccent: Color,
    val accentGraphic: Color,
    val accentSoft: Color,
    val line: Color,
    val danger: Color,
    val dangerSoft: Color,
    val success: Color,
    val successSoft: Color,
    val warn: Color,
    val warnSoft: Color,
    val info: Color,
    val chartColors: List<Color>,
    val quickHabits: QuickActionPalette,
    val quickGoals: QuickActionPalette,
    val quickProjects: QuickActionPalette,
    val quickContacts: QuickActionPalette,
    val isDark: Boolean,
)

val LightEverythingColors = EverythingColors(
    bg = Color(0xFFFAFAFA),
    ink = Color(0xFF090909),
    sheet = Color(0xFFFFFFFF),
    primary = Color(0xFF1E44E8),
    onPrimary = Color(0xFFFFFFFF),
    softFill = Color(0xFFF0F0F0),
    muted = Color(0xFF6E6E6E),
    accent = Color(0xFF1E44E8),
    onAccent = Color(0xFFFFFFFF),
    accentGraphic = Color(0xFF2E5BFF),
    accentSoft = Color(0xFFEEF2FF),
    line = Color(0xFFE5E5E5),
    danger = Color(0xFFB91C1C),
    dangerSoft = Color(0xFFFEF2F2),
    success = Color(0xFF15803D),
    successSoft = Color(0xFFF0FDF4),
    warn = Color(0xFFB45309),
    warnSoft = Color(0xFFFFFBEB),
    info = Color(0xFF1E44E8),
    chartColors = listOf(
        Color(0xFF404040),
        Color(0xFF6E6E6E),
        Color(0xFF939393),
        Color(0xFFB8B8B8),
        Color(0xFFD4D4D4),
    ),
    quickHabits = QuickActionPalette(icon = Color(0xFF0F766E), soft = Color(0xFFDDF3EE)),
    quickGoals = QuickActionPalette(icon = Color(0xFF1E44E8), soft = Color(0xFFE6ECFF)),
    quickProjects = QuickActionPalette(icon = Color(0xFF6D28D9), soft = Color(0xFFF1EAFE)),
    quickContacts = QuickActionPalette(icon = Color(0xFFB45309), soft = Color(0xFFFEF3C7)),
    isDark = false,
)

val DarkEverythingColors = EverythingColors(
    bg = Color(0xFF090909),
    ink = Color(0xFFFAFAFA),
    sheet = Color(0xFF141414),
    primary = Color(0xFF5C80FF),
    onPrimary = Color(0xFF090909),
    softFill = Color(0xFF222222),
    muted = Color(0xFF939393),
    accent = Color(0xFF5C80FF),
    onAccent = Color(0xFF090909),
    accentGraphic = Color(0xFF2E5BFF),
    accentSoft = Color(0xFF131A33),
    line = Color(0xFF262626),
    danger = Color(0xFFFF6467),
    dangerSoft = Color(0xFF2B0B0E),
    success = Color(0xFF4ADE80),
    successSoft = Color(0xFF052E16),
    warn = Color(0xFFFBBF24),
    warnSoft = Color(0xFF451A03),
    info = Color(0xFF5C80FF),
    chartColors = listOf(
        Color(0xFFE5E5E5),
        Color(0xFFB8B8B8),
        Color(0xFF939393),
        Color(0xFF6E6E6E),
        Color(0xFF454545),
    ),
    quickHabits = QuickActionPalette(icon = Color(0xFF2DD4BF), soft = Color(0xFF0E2A26)),
    quickGoals = QuickActionPalette(icon = Color(0xFF5C80FF), soft = Color(0xFF141C3D)),
    quickProjects = QuickActionPalette(icon = Color(0xFFA78BFA), soft = Color(0xFF231A38)),
    quickContacts = QuickActionPalette(icon = Color(0xFFFBBF24), soft = Color(0xFF33240A)),
    isDark = true,
)

val EverythingShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(16.dp),
)

val LocalEverythingColors = staticCompositionLocalOf { LightEverythingColors }

private val LightMaterialColors = lightColorScheme(
    primary = LightEverythingColors.primary,
    onPrimary = LightEverythingColors.onPrimary,
    primaryContainer = LightEverythingColors.accentSoft,
    onPrimaryContainer = LightEverythingColors.accent,
    inversePrimary = LightEverythingColors.accent,
    secondary = LightEverythingColors.softFill,
    onSecondary = LightEverythingColors.ink,
    secondaryContainer = LightEverythingColors.softFill,
    onSecondaryContainer = LightEverythingColors.ink,
    tertiary = LightEverythingColors.accent,
    onTertiary = LightEverythingColors.onAccent,
    tertiaryContainer = LightEverythingColors.accentSoft,
    onTertiaryContainer = LightEverythingColors.accent,
    background = LightEverythingColors.bg,
    onBackground = LightEverythingColors.ink,
    surface = LightEverythingColors.sheet,
    onSurface = LightEverythingColors.ink,
    surfaceVariant = LightEverythingColors.softFill,
    onSurfaceVariant = LightEverythingColors.muted,
    surfaceTint = Color.Transparent,
    inverseSurface = LightEverythingColors.ink,
    inverseOnSurface = LightEverythingColors.bg,
    outline = LightEverythingColors.line,
    outlineVariant = LightEverythingColors.line,
    scrim = Color.Black,
    error = LightEverythingColors.danger,
    onError = LightEverythingColors.sheet,
    errorContainer = LightEverythingColors.dangerSoft,
    onErrorContainer = LightEverythingColors.danger,
    surfaceBright = LightEverythingColors.sheet,
    surfaceContainer = LightEverythingColors.sheet,
    surfaceContainerHigh = LightEverythingColors.sheet,
    surfaceContainerHighest = LightEverythingColors.softFill,
    surfaceContainerLow = LightEverythingColors.sheet,
    surfaceContainerLowest = LightEverythingColors.sheet,
    surfaceDim = LightEverythingColors.bg,
)

private val DarkMaterialColors = darkColorScheme(
    primary = DarkEverythingColors.primary,
    onPrimary = DarkEverythingColors.onPrimary,
    primaryContainer = DarkEverythingColors.accentSoft,
    onPrimaryContainer = DarkEverythingColors.accent,
    inversePrimary = DarkEverythingColors.accent,
    secondary = DarkEverythingColors.softFill,
    onSecondary = DarkEverythingColors.ink,
    secondaryContainer = DarkEverythingColors.softFill,
    onSecondaryContainer = DarkEverythingColors.ink,
    tertiary = DarkEverythingColors.accent,
    onTertiary = DarkEverythingColors.onAccent,
    tertiaryContainer = DarkEverythingColors.accentSoft,
    onTertiaryContainer = DarkEverythingColors.accent,
    background = DarkEverythingColors.bg,
    onBackground = DarkEverythingColors.ink,
    surface = DarkEverythingColors.sheet,
    onSurface = DarkEverythingColors.ink,
    surfaceVariant = DarkEverythingColors.softFill,
    onSurfaceVariant = DarkEverythingColors.muted,
    surfaceTint = Color.Transparent,
    inverseSurface = DarkEverythingColors.ink,
    inverseOnSurface = DarkEverythingColors.bg,
    outline = DarkEverythingColors.line,
    outlineVariant = DarkEverythingColors.line,
    scrim = Color.Black,
    error = DarkEverythingColors.danger,
    onError = DarkEverythingColors.bg,
    errorContainer = DarkEverythingColors.dangerSoft,
    onErrorContainer = DarkEverythingColors.danger,
    surfaceBright = DarkEverythingColors.sheet,
    surfaceContainer = DarkEverythingColors.sheet,
    surfaceContainerHigh = DarkEverythingColors.sheet,
    surfaceContainerHighest = DarkEverythingColors.softFill,
    surfaceContainerLow = DarkEverythingColors.sheet,
    surfaceContainerLowest = DarkEverythingColors.sheet,
    surfaceDim = DarkEverythingColors.bg,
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
            shapes = EverythingShapes,
            content = content,
        )
    }
}
