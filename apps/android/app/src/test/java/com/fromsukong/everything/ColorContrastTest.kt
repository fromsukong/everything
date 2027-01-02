package com.fromsukong.everything

import com.fromsukong.everything.domain.SpaceAccentArgbPalette
import com.fromsukong.everything.domain.contrastRatio
import com.fromsukong.everything.domain.ensureContrast
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ColorContrastTest {
    @Test
    fun ensureContrastAdjustsLowContrastColorsInLightAndDark() {
        val lightBg = 0xFFFBFAF8.toInt()
        val darkBg = 0xFF101215.toInt()

        // Already high-contrast colors are left unchanged
        val darkBlue = 0xFF1E3A8A.toInt()
        assertEquals(darkBlue, ensureContrast(darkBlue, lightBg, minRatio = 3.0))
        val lightYellow = 0xFFFDE047.toInt()
        assertEquals(lightYellow, ensureContrast(lightYellow, darkBg, minRatio = 3.0))

        // Low-contrast colors are adjusted to meet thresholds
        val yellowOnLight = ensureContrast(0xFFF6E05E.toInt(), lightBg, minRatio = 3.0)
        assertTrue(contrastRatio(yellowOnLight, lightBg) >= 3.0)
        val yellowOnLightBody = ensureContrast(0xFFF6E05E.toInt(), lightBg, minRatio = 4.5)
        assertTrue(contrastRatio(yellowOnLightBody, lightBg) >= 4.5)

        val navyOnDark = ensureContrast(0xFF141B38.toInt(), darkBg, minRatio = 3.0)
        assertTrue(contrastRatio(navyOnDark, darkBg) >= 3.0)
        val navyOnDarkBody = ensureContrast(0xFF141B38.toInt(), darkBg, minRatio = 4.5)
        assertTrue(contrastRatio(navyOnDarkBody, darkBg) >= 4.5)

        // Every palette color meets 3:1 and 4.5:1 on both app backgrounds after adjustment
        for (color in SpaceAccentArgbPalette) {
            assertTrue(contrastRatio(ensureContrast(color, lightBg, minRatio = 3.0), lightBg) >= 3.0)
            assertTrue(contrastRatio(ensureContrast(color, lightBg, minRatio = 4.5), lightBg) >= 4.5)
            assertTrue(contrastRatio(ensureContrast(color, darkBg, minRatio = 3.0), darkBg) >= 3.0)
            assertTrue(contrastRatio(ensureContrast(color, darkBg, minRatio = 4.5), darkBg) >= 4.5)
        }
    }
}
