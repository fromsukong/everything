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
    val accentSoft: Color,
    val line: Color,
    val danger: Color,
    val success: Color,
    val warn: Color,
    val info: Color,
    val chartColors: List<Color>,
    val isDark: Boolean,
)

val LightEverythingColors = EverythingColors(
    bg = Color(0xFFFAF7F0),
    ink = Color(0xFF1C1917),
    sheet = Color(0xFFFFFFFF),
    primary = Color(0xFF1C1917),
    onPrimary = Color(0xFFFAFAFA),
    softFill = Color(0xFFF3EEE3),
    muted = Color(0xFF57534E),
    accent = Color(0xFFC2410C),
    onAccent = Color(0xFFFFFFFF),
    accentSoft = Color(0xFFFFF7ED),
    line = Color(0xFFE4DCCB),
    danger = Color(0xFFB91C1C),
    success = Color(0xFF166534),
    warn = Color(0xFF92400E),
    info = Color(0xFF0369A1),
    chartColors = listOf(
        Color(0xFF2563EB),
        Color(0xFF0F766E),
        Color(0xFF7C3AED),
        Color(0xFFBE185D),
        Color(0xFFC2410C),
    ),
    isDark = false,
)

val DarkEverythingColors = EverythingColors(
    bg = Color(0xFF0A0A0A),
    ink = Color(0xFFFAFAFA),
    sheet = Color(0xFF171717),
    primary = Color(0xFFE5E5E5),
    onPrimary = Color(0xFF171717),
    softFill = Color(0xFF262626),
    muted = Color(0xFFA1A1A1),
    accent = Color(0xFFEA580C),
    onAccent = Color(0xFF0A0A0A),
    accentSoft = Color(0xFF341409),
    line = Color(0xFF262626),
    danger = Color(0xFFFF6467),
    success = Color(0xFF4ADE80),
    warn = Color(0xFFFBBF24),
    info = Color(0xFF38BDF8),
    chartColors = listOf(
        Color(0xFF60A5FA),
        Color(0xFF2DD4BF),
        Color(0xFFA78BFA),
        Color(0xFFF472B6),
        Color(0xFFEA580C),
    ),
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
    secondary = LightEverythingColors.softFill,
    onSecondary = LightEverythingColors.ink,
    tertiary = LightEverythingColors.accent,
    onTertiary = LightEverythingColors.onAccent,
    background = LightEverythingColors.bg,
    onBackground = LightEverythingColors.ink,
    surface = LightEverythingColors.sheet,
    onSurface = LightEverythingColors.ink,
    surfaceVariant = LightEverythingColors.softFill,
    onSurfaceVariant = LightEverythingColors.muted,
    surfaceTint = Color.Transparent,
    outline = LightEverythingColors.line,
    outlineVariant = LightEverythingColors.line,
    error = LightEverythingColors.danger,
    onError = LightEverythingColors.sheet,
)

private val DarkMaterialColors = darkColorScheme(
    primary = DarkEverythingColors.primary,
    onPrimary = DarkEverythingColors.onPrimary,
    primaryContainer = DarkEverythingColors.accentSoft,
    onPrimaryContainer = DarkEverythingColors.accent,
    secondary = DarkEverythingColors.softFill,
    onSecondary = DarkEverythingColors.ink,
    tertiary = DarkEverythingColors.accent,
    onTertiary = DarkEverythingColors.onAccent,
    background = DarkEverythingColors.bg,
    onBackground = DarkEverythingColors.ink,
    surface = DarkEverythingColors.sheet,
    onSurface = DarkEverythingColors.ink,
    surfaceVariant = DarkEverythingColors.softFill,
    onSurfaceVariant = DarkEverythingColors.muted,
    surfaceTint = Color.Transparent,
    outline = DarkEverythingColors.line,
    outlineVariant = DarkEverythingColors.line,
    error = DarkEverythingColors.danger,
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
            shapes = EverythingShapes,
            content = content,
        )
    }
}
