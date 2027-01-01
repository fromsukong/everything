package com.fromsukong.everything

import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.domain.parseQuickCaptureDate
import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DateParserTest {
    // 2027-01-01 is Friday
    private val friday = LocalDate.of(2027, 1, 1)

    @Test
    fun parsesEnglishRelativeDays() {
        val today = parseQuickCaptureDate("Buy milk today", friday)
        assertEquals(friday, today.dueDate)
        assertEquals("Buy milk", today.cleanTitle)
        assertEquals("today", today.match?.matchedText)

        val tomorrow = parseQuickCaptureDate("Call supplier Tomorrow", friday)
        assertEquals(friday.plusDays(1), tomorrow.dueDate)
        assertEquals("Call supplier", tomorrow.cleanTitle)
        assertEquals("Tomorrow", tomorrow.match?.matchedText)
    }

    @Test
    fun parsesWeekdaysAndRollsSameDayToNextWeek() {
        assertEquals(LocalDate.of(2027, 1, 2), parseQuickCaptureDate("Ship sat", friday).dueDate)
        assertEquals(LocalDate.of(2027, 1, 3), parseQuickCaptureDate("Plan sun", friday).dueDate)
        assertEquals(LocalDate.of(2027, 1, 4), parseQuickCaptureDate("Sync mon", friday).dueDate)
        assertEquals(LocalDate.of(2027, 1, 5), parseQuickCaptureDate("Review tue", friday).dueDate)
        assertEquals(LocalDate.of(2027, 1, 6), parseQuickCaptureDate("Write wed", friday).dueDate)
        assertEquals(LocalDate.of(2027, 1, 7), parseQuickCaptureDate("Prep thu", friday).dueDate)
        assertEquals(LocalDate.of(2027, 1, 8), parseQuickCaptureDate("Retro fri", friday).dueDate)
    }

    @Test
    fun parsesThaiTodayAndTomorrow() {
        val thaiToday = parseQuickCaptureDate("ซื้อกาแฟ วันนี้", friday)
        assertEquals(friday, thaiToday.dueDate)
        assertEquals("ซื้อกาแฟ", thaiToday.cleanTitle)
        assertEquals("วันนี้", thaiToday.match?.matchedText)

        val thaiTomorrow = parseQuickCaptureDate("โทรหาทีมพรุ่งนี้", friday)
        assertEquals(friday.plusDays(1), thaiTomorrow.dueDate)
        assertEquals("โทรหาทีม", thaiTomorrow.cleanTitle)
        assertEquals("พรุ่งนี้", thaiTomorrow.match?.matchedText)
    }

    @Test
    fun doesNotMatchSubstringsInsideEnglishWords() {
        val result = parseQuickCaptureDate("Monitor monthly summit", friday)
        assertNull(result.dueDate)
        assertNull(result.match)
        assertEquals("Monitor monthly summit", result.cleanTitle)
    }

    @Test
    fun usesBangkokDayAtUtcMidnightBoundary() {
        // 2026-12-31T17:15:00Z is already Friday 2027-01-01 in Asia/Bangkok
        val bkkToday = Instant.parse("2026-12-31T17:15:00Z").atZone(BangkokZone).toLocalDate()
        val parsed = parseQuickCaptureDate("Send draft พรุ่งนี้", bkkToday)
        assertEquals(LocalDate.of(2027, 1, 2), parsed.dueDate)
    }
}
