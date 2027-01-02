package com.fromsukong.everything.ui

import androidx.compose.material3.Typography
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.fromsukong.everything.R

val IbmPlexSansThaiFamily: FontFamily = FontFamily(
    Font(resId = R.font.ibm_plex_sans_thai_regular, weight = FontWeight.Normal),
    Font(resId = R.font.ibm_plex_sans_thai_medium, weight = FontWeight.Medium),
    Font(resId = R.font.ibm_plex_sans_thai_semibold, weight = FontWeight.SemiBold),
    Font(resId = R.font.ibm_plex_sans_thai_semibold, weight = FontWeight.Bold),
)

@OptIn(ExperimentalTextApi::class)
val AleoFamily: FontFamily = FontFamily(
    Font(
        resId = R.font.aleo,
        weight = FontWeight.Normal,
        variationSettings = FontVariation.Settings(FontVariation.weight(400)),
    ),
    Font(
        resId = R.font.aleo,
        weight = FontWeight.Medium,
        variationSettings = FontVariation.Settings(FontVariation.weight(500)),
    ),
    Font(
        resId = R.font.aleo,
        weight = FontWeight.SemiBold,
        variationSettings = FontVariation.Settings(FontVariation.weight(600)),
    ),
    Font(
        resId = R.font.aleo,
        weight = FontWeight.Bold,
        variationSettings = FontVariation.Settings(FontVariation.weight(600)),
    ),
)

private const val TabularFigures = "tnum"

/** Returns true when [text] contains any Thai Unicode code point (U+0E00..U+0E7F). */
fun containsThai(text: String): Boolean = text.any { it in '\u0E00'..'\u0E7F' }

/**
 * Applies [AleoFamily] only for large Latin/numeric headline figures.
 * Always falls back to [IbmPlexSansThaiFamily] when [text] contains Thai glyphs.
 */
fun figureTextStyle(text: String, base: TextStyle): TextStyle =
    base.copy(
        fontFamily = if (containsThai(text)) IbmPlexSansThaiFamily else AleoFamily,
        fontFeatureSettings = TabularFigures,
    )

val EverythingTypography: Typography = Typography(
    headlineLarge = TextStyle(
        fontFamily = IbmPlexSansThaiFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 32.sp,
        lineHeight = 38.sp,
        letterSpacing = (-0.5).sp,
        fontFeatureSettings = TabularFigures,
    ),
    headlineSmall = TextStyle(
        fontFamily = IbmPlexSansThaiFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 24.sp,
        lineHeight = 29.sp,
        letterSpacing = (-0.3).sp,
        fontFeatureSettings = TabularFigures,
    ),
    titleLarge = TextStyle(
        fontFamily = IbmPlexSansThaiFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 21.sp,
        lineHeight = 27.sp,
        fontFeatureSettings = TabularFigures,
    ),
    titleMedium = TextStyle(
        fontFamily = IbmPlexSansThaiFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 17.sp,
        lineHeight = 23.sp,
        fontFeatureSettings = TabularFigures,
    ),
    titleSmall = TextStyle(
        fontFamily = IbmPlexSansThaiFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 15.sp,
        lineHeight = 20.sp,
        fontFeatureSettings = TabularFigures,
    ),
    bodyLarge = TextStyle(
        fontFamily = IbmPlexSansThaiFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 22.sp,
        fontFeatureSettings = TabularFigures,
    ),
    bodyMedium = TextStyle(
        fontFamily = IbmPlexSansThaiFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 20.sp,
        fontFeatureSettings = TabularFigures,
    ),
    bodySmall = TextStyle(
        fontFamily = IbmPlexSansThaiFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        fontFeatureSettings = TabularFigures,
    ),
    labelLarge = TextStyle(
        fontFamily = IbmPlexSansThaiFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 18.sp,
        fontFeatureSettings = TabularFigures,
    ),
    labelMedium = TextStyle(
        fontFamily = IbmPlexSansThaiFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        lineHeight = 17.sp,
        fontFeatureSettings = TabularFigures,
    ),
    labelSmall = TextStyle(
        fontFamily = IbmPlexSansThaiFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 12.sp,
        lineHeight = 15.sp,
        letterSpacing = 0.8.sp,
        fontFeatureSettings = TabularFigures,
    ),
)
