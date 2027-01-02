package com.fromsukong.everything

import com.fromsukong.everything.domain.clampLengthMinutes
import com.fromsukong.everything.domain.formatEndTimeHint
import com.fromsukong.everything.domain.isQuickLengthPreset
import com.fromsukong.everything.domain.parseClampedLengthMinutes
import com.fromsukong.everything.domain.parseRawLengthMinutes
import com.fromsukong.everything.domain.sanitizeLengthDigits
import com.fromsukong.everything.domain.stepLengthMinutes
import com.fromsukong.everything.reminders.formatHhMm
import java.time.LocalDate
import java.time.LocalTime
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BlockLengthTest {
    @Test
    fun quickLengthPresetsMatchSpec() {
        assertTrue(isQuickLengthPreset(15))
        assertTrue(isQuickLengthPreset(30))
        assertTrue(isQuickLengthPreset(60))
        assertTrue(isQuickLengthPreset(120))

        assertFalse(isQuickLengthPreset(45))
        assertFalse(isQuickLengthPreset(90))
        assertFalse(isQuickLengthPreset(105))
        assertFalse(isQuickLengthPreset(1440))
    }

    @Test
    fun clampsLengthBetween15MinutesAnd24Hours() {
        assertEquals(15, clampLengthMinutes(-30))
        assertEquals(15, clampLengthMinutes(0))
        assertEquals(15, clampLengthMinutes(14))
        assertEquals(15, clampLengthMinutes(15))
        assertEquals(105, clampLengthMinutes(105))
        assertEquals(1440, clampLengthMinutes(1440))
        assertEquals(1440, clampLengthMinutes(1441))
        assertEquals(1440, clampLengthMinutes(5000))
    }

    @Test
    fun parsesRawAndClampedHoursAndMinutesWithoutOverflow() {
        assertEquals(105, parseRawLengthMinutes("1", "45"))
        assertEquals(105, parseClampedLengthMinutes("1", "45"))

        assertEquals(5, parseRawLengthMinutes("0", "5"))
        assertEquals(15, parseClampedLengthMinutes("0", "5"))

        assertEquals(0, parseRawLengthMinutes("0", "0"))
        assertEquals(15, parseClampedLengthMinutes("0", "0"))

        assertEquals(1500, parseRawLengthMinutes("25", "0"))
        assertEquals(1440, parseClampedLengthMinutes("25", "0"))

        assertEquals(1455, parseRawLengthMinutes("24", "15"))
        assertEquals(1440, parseClampedLengthMinutes("24", "15"))

        assertEquals(90, parseRawLengthMinutes("0", "90"))
        assertEquals(45, parseRawLengthMinutes("", "45"))
        assertEquals(120, parseRawLengthMinutes("2", ""))

        assertNull(parseRawLengthMinutes("", ""))
        assertNull(parseRawLengthMinutes(" ", " "))
        assertNull(parseRawLengthMinutes("1a", "0"))
        assertNull(parseRawLengthMinutes("-1", "30"))
    }

    @Test
    fun stepsBy15MinutesAndRespectsLimits() {
        assertEquals(75, stepLengthMinutes(60, 15))
        assertEquals(45, stepLengthMinutes(60, -15))
        assertEquals(15, stepLengthMinutes(15, -15))
        assertEquals(15, stepLengthMinutes(20, -15))
        assertEquals(1440, stepLengthMinutes(1440, 15))
        assertEquals(1440, stepLengthMinutes(1435, 15))
        assertEquals(115, stepLengthMinutes(100, 15))
    }

    @Test
    fun sanitizesDigitsOnlyUpToFourChars() {
        assertEquals("145", sanitizeLengthDigits("1a4b5"))
        assertEquals("1440", sanitizeLengthDigits("14409"))
        assertEquals("", sanitizeLengthDigits("abc"))
    }

    @Test
    fun formatsEndTimeHintSameDayAndAcrossMidnight() {
        val friday = LocalDate.of(2027, 1, 1)

        assertEquals("Ends 15:30", formatEndTimeHint(friday, LocalTime.of(14, 0), 90))
        assertEquals("Ends 00:00 \u00B7 Sat 2 Jan", formatEndTimeHint(friday, LocalTime.of(23, 0), 60))
        assertEquals("Ends 01:00 \u00B7 Sat 2 Jan", formatEndTimeHint(friday, LocalTime.of(23, 30), 90))
        assertEquals("Ends 09:00 \u00B7 Sat 2 Jan", formatEndTimeHint(friday, LocalTime.of(9, 0), 1440))
        assertEquals("Ends 14:15", formatEndTimeHint(friday, LocalTime.of(14, 0), 5))
        assertEquals("Ends 14:00 \u00B7 Sat 2 Jan", formatEndTimeHint(friday, LocalTime.of(14, 0), 2000))
    }

    @Test
    fun timeFormattingStays24HourAsciiUnderNonUsLocale() {
        val previous = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("ar-EG"))
            assertEquals("09:05", formatHhMm(LocalTime.of(9, 5)))
            assertEquals("23:45", formatHhMm(LocalTime.of(23, 45)))
            assertEquals(
                "Ends 01:30 \u00B7 Sat 2 Jan",
                formatEndTimeHint(LocalDate.of(2027, 1, 1), LocalTime.of(23, 0), 150),
            )
        } finally {
            Locale.setDefault(previous)
        }
    }
}
