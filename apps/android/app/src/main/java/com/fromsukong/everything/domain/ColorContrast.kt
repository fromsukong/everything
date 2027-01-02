package com.fromsukong.everything.domain

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** Shared deterministic accent palette (ARGB) for PARA projects and areas. */
val SpaceAccentArgbPalette: List<Int> = listOf(
    0xFF3B6FE0.toInt(),
    0xFFE0762B.toInt(),
    0xFF8B5CD6.toInt(),
    0xFF2F9E6A.toInt(),
    0xFFC4432B.toInt(),
    0xFF1F8A9C.toInt(),
)

/** Returns the deterministic ARGB color for a project or area id. */
fun spaceColorArgbFor(key: String): Int {
    val hash = key.hashCode()
    val index = (if (hash == Int.MIN_VALUE) 0 else abs(hash)) % SpaceAccentArgbPalette.size
    return SpaceAccentArgbPalette[index]
}

/** Returns true when the ARGB color has a non-zero alpha channel. */
fun hasVisibleColor(argb: Int): Boolean = (argb ushr 24) != 0

/** WCAG 2.1 relative luminance in `[0.0, 1.0]` for an sRGB ARGB color (ignoring alpha). */
fun relativeLuminance(argb: Int): Double {
    val r = channelToLinear((argb shr 16) and 0xFF)
    val g = channelToLinear((argb shr 8) and 0xFF)
    val b = channelToLinear(argb and 0xFF)
    return 0.2126 * r + 0.7152 * g + 0.0722 * b
}

private fun channelToLinear(channel: Int): Double {
    val c = channel / 255.0
    return if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
}

/** WCAG 2.1 contrast ratio between two opaque ARGB colors in `[1.0, 21.0]`. */
fun contrastRatio(fgArgb: Int, bgArgb: Int): Double {
    val l1 = relativeLuminance(fgArgb)
    val l2 = relativeLuminance(bgArgb)
    return (max(l1, l2) + 0.05) / (min(l1, l2) + 0.05)
}

/**
 * Returns [fgArgb] (forced opaque) if it already achieves [minRatio] against [bgArgb].
 * Otherwise adjusts HSL lightness with minimal change until [minRatio] is reached
 * (or picks the highest-contrast extreme if the target ratio is unreachable).
 */
fun ensureContrast(
    fgArgb: Int,
    bgArgb: Int,
    minRatio: Double = 3.0,
): Int {
    val opaque = 0xFF000000.toInt() or (fgArgb and 0x00FFFFFF)
    if (contrastRatio(opaque, bgArgb) >= minRatio) return opaque

    val (hue, sat, lightness) = rgbToHsl(opaque)
    val bgLum = relativeLuminance(bgArgb)
    val darkenCandidate = findLightnessForContrast(hue, sat, lightness, targetLightness = 0f, bgArgb, minRatio)
    val lightenCandidate = findLightnessForContrast(hue, sat, lightness, targetLightness = 1f, bgArgb, minRatio)

    val preferDarken = bgLum >= 0.5
    val primary = if (preferDarken) darkenCandidate else lightenCandidate
    val secondary = if (preferDarken) lightenCandidate else darkenCandidate

    return when {
        primary != null && contrastRatio(primary, bgArgb) >= minRatio -> primary
        secondary != null && contrastRatio(secondary, bgArgb) >= minRatio -> secondary
        else -> {
            val dRatio = contrastRatio(hslToRgb(hue, sat, 0f), bgArgb)
            val lRatio = contrastRatio(hslToRgb(hue, sat, 1f), bgArgb)
            if (dRatio >= lRatio) hslToRgb(hue, sat, 0f) else hslToRgb(hue, sat, 1f)
        }
    }
}

private fun findLightnessForContrast(
    hue: Float,
    sat: Float,
    startLightness: Float,
    targetLightness: Float,
    bgArgb: Int,
    minRatio: Double,
): Int? {
    val extreme = hslToRgb(hue, sat, targetLightness)
    if (contrastRatio(extreme, bgArgb) < minRatio) return null

    // Binary search between startLightness (failing) and targetLightness (passing)
    // to find the smallest lightness shift that meets minRatio.
    var lo = startLightness
    var hi = targetLightness
    var best = extreme
    repeat(16) {
        val mid = (lo + hi) / 2f
        val candidate = hslToRgb(hue, sat, mid)
        if (contrastRatio(candidate, bgArgb) >= minRatio) {
            best = candidate
            hi = mid
        } else {
            lo = mid
        }
    }
    return best
}

internal fun rgbToHsl(argb: Int): Triple<Float, Float, Float> {
    val r = ((argb shr 16) and 0xFF) / 255f
    val g = ((argb shr 8) and 0xFF) / 255f
    val b = (argb and 0xFF) / 255f
    val maxC = max(r, max(g, b))
    val minC = min(r, min(g, b))
    val delta = maxC - minC
    val l = (maxC + minC) / 2f

    if (delta == 0f) return Triple(0f, 0f, l)

    val s = if (l > 0.5f) delta / (2f - maxC - minC) else delta / (maxC + minC)
    val rawH = when (maxC) {
        r -> ((g - b) / delta) + (if (g < b) 6f else 0f)
        g -> ((b - r) / delta) + 2f
        else -> ((r - g) / delta) + 4f
    }
    return Triple(rawH * 60f, s.coerceIn(0f, 1f), l.coerceIn(0f, 1f))
}

internal fun hslToRgb(hue: Float, sat: Float, lightness: Float): Int {
    val h = ((hue % 360f) + 360f) % 360f
    val s = sat.coerceIn(0f, 1f)
    val l = lightness.coerceIn(0f, 1f)
    val c = (1f - abs(2f * l - 1f)) * s
    val x = c * (1f - abs(((h / 60f) % 2f) - 1f))
    val m = l - c / 2f

    val (r1, g1, b1) = when {
        h < 60f -> Triple(c, x, 0f)
        h < 120f -> Triple(x, c, 0f)
        h < 180f -> Triple(0f, c, x)
        h < 240f -> Triple(0f, x, c)
        h < 300f -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }

    val r = ((r1 + m) * 255f).roundToInt().coerceIn(0, 255)
    val g = ((g1 + m) * 255f).roundToInt().coerceIn(0, 255)
    val b = ((b1 + m) * 255f).roundToInt().coerceIn(0, 255)
    return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
}
