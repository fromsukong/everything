package com.fromsukong.everything.ui

import android.content.Context
import android.content.res.Resources
import android.graphics.Typeface
import android.graphics.fonts.Font as PlatformFont
import android.graphics.fonts.FontFamily as PlatformFontFamily
import android.graphics.fonts.FontStyle as PlatformFontStyle
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.material3.Typography
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.AndroidFont
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontLoadingStrategy
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.content.res.ResourcesCompat
import com.fromsukong.everything.R

@OptIn(ExperimentalTextApi::class)
private fun resourceFont(resId: Int, weight: FontWeight): Font = Font(
    resId = resId,
    weight = weight,
    variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)),
)

@OptIn(ExperimentalTextApi::class)
val DmSansFamily: FontFamily = FontFamily(
    resourceFont(R.font.dm_sans, FontWeight.Normal),
    resourceFont(R.font.dm_sans, FontWeight.Medium),
    resourceFont(R.font.dm_sans, FontWeight.SemiBold),
)

@OptIn(ExperimentalTextApi::class)
val AnuphanFamily: FontFamily = FontFamily(
    resourceFont(R.font.anuphan, FontWeight.Normal),
    resourceFont(R.font.anuphan, FontWeight.Medium),
    resourceFont(R.font.anuphan, FontWeight.SemiBold),
)

@OptIn(ExperimentalTextApi::class)
val GeistMonoFamily: FontFamily = FontFamily(
    resourceFont(R.font.geist_mono, FontWeight.Normal),
    resourceFont(R.font.geist_mono, FontWeight.Medium),
    resourceFont(R.font.geist_mono, FontWeight.SemiBold),
)

/**
 * DM Sans for Latin UI and headings. On API 29+ every weight builds a
 * [Typeface.CustomFallbackBuilder] typeface with Anuphan as the Thai fallback.
 * Below API 29 there is no custom fallback chain, so Anuphan is used directly
 * to guarantee Thai glyphs render (Anuphan also covers Latin).
 */
private class UiFont(override val weight: FontWeight) : AndroidFont(
    loadingStrategy = FontLoadingStrategy.Blocking,
    typefaceLoader = UiFontLoader,
    variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)),
) {
    override val style: FontStyle = FontStyle.Normal
}

private object UiFontLoader : AndroidFont.TypefaceLoader {
    override fun loadBlocking(context: Context, font: AndroidFont): Typeface? {
        val weight = (font as? UiFont)?.weight ?: return null
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            loadUiTypefaceApi29(context.resources, weight.weight)
        } else {
            ResourcesCompat.getFont(context, R.font.anuphan)
        }
    }

    override suspend fun awaitLoad(context: Context, font: AndroidFont): Typeface? =
        loadBlocking(context, font)
}

@RequiresApi(Build.VERSION_CODES.Q)
private fun loadUiTypefaceApi29(resources: Resources, weight: Int): Typeface {
    val latin = platformFamily(resources, R.font.dm_sans, weight)
    val thai = platformFamily(resources, R.font.anuphan, weight)
    return Typeface.CustomFallbackBuilder(latin)
        .addCustomFallback(thai)
        .setStyle(PlatformFontStyle(weight, PlatformFontStyle.FONT_SLANT_UPRIGHT))
        .setSystemFallback("sans-serif")
        .build()
}

@RequiresApi(Build.VERSION_CODES.Q)
private fun platformFamily(resources: Resources, resId: Int, weight: Int): PlatformFontFamily {
    val font = PlatformFont.Builder(resources, resId)
        .setWeight(weight)
        .setFontVariationSettings("'wght' $weight")
        .build()
    return PlatformFontFamily.Builder(font).build()
}

val UiFontFamily: FontFamily = FontFamily(
    UiFont(FontWeight.Normal),
    UiFont(FontWeight.Medium),
    UiFont(FontWeight.SemiBold),
)

private const val TabularFigures = "tnum"

/**
 * Returns true when [text] contains Thai letters (U+0E00..U+0E7F).
 * The baht sign U+0E3F is excluded because Geist Mono includes it directly.
 */
fun containsThai(text: String): Boolean =
    text.any { it in '\u0E00'..'\u0E7F' && it != '\u0E3F' }

/**
 * Uses Geist Mono for Latin/numeric figures, including money amounts with the
 * baht sign (U+0E3F), and Anuphan when [text] contains Thai letters because
 * Geist Mono has no Thai letter glyphs.
 */
fun figureTextStyle(text: String, base: TextStyle): TextStyle =
    base.copy(
        fontFamily = if (containsThai(text)) AnuphanFamily else GeistMonoFamily,
        fontFeatureSettings = TabularFigures,
    )

val EverythingTypography: Typography = Typography(
    headlineLarge = TextStyle(
        fontFamily = UiFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 32.sp,
        lineHeight = 38.sp,
        letterSpacing = (-0.5).sp,
        fontFeatureSettings = TabularFigures,
    ),
    headlineSmall = TextStyle(
        fontFamily = UiFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 24.sp,
        lineHeight = 29.sp,
        letterSpacing = (-0.3).sp,
        fontFeatureSettings = TabularFigures,
    ),
    titleLarge = TextStyle(
        fontFamily = UiFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 21.sp,
        lineHeight = 27.sp,
        fontFeatureSettings = TabularFigures,
    ),
    titleMedium = TextStyle(
        fontFamily = UiFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 17.sp,
        lineHeight = 23.sp,
        fontFeatureSettings = TabularFigures,
    ),
    titleSmall = TextStyle(
        fontFamily = UiFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 15.sp,
        lineHeight = 20.sp,
        fontFeatureSettings = TabularFigures,
    ),
    bodyLarge = TextStyle(
        fontFamily = UiFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 22.sp,
        fontFeatureSettings = TabularFigures,
    ),
    bodyMedium = TextStyle(
        fontFamily = UiFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 20.sp,
        fontFeatureSettings = TabularFigures,
    ),
    bodySmall = TextStyle(
        fontFamily = UiFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        fontFeatureSettings = TabularFigures,
    ),
    labelLarge = TextStyle(
        fontFamily = UiFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 18.sp,
        fontFeatureSettings = TabularFigures,
    ),
    labelMedium = TextStyle(
        fontFamily = UiFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        lineHeight = 17.sp,
        fontFeatureSettings = TabularFigures,
    ),
    labelSmall = TextStyle(
        fontFamily = UiFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 12.sp,
        lineHeight = 15.sp,
        letterSpacing = 0.8.sp,
        fontFeatureSettings = TabularFigures,
    ),
)
