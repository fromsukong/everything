package com.fromsukong.everything

import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.data.SleepNightDto
import com.fromsukong.everything.data.WeightEntryDto
import com.fromsukong.everything.domain.buildSevenNightPills
import com.fromsukong.everything.domain.formatNapBadge
import com.fromsukong.everything.domain.sleepPillHeightFraction
import com.fromsukong.everything.domain.weightSevenDayDelta
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HealthVisualsTest {
    private val today = LocalDate.of(2027, 1, 1)

    @Test
    fun computesPillHeightsWith480MinutesFullAndMissingEmpty() {
        assertEquals(0f, sleepPillHeightFraction(null, 480), 0.0001f)
        assertEquals(0f, sleepPillHeightFraction(0, 480), 0.0001f)
        assertEquals(0.5f, sleepPillHeightFraction(240, 480), 0.0001f)
        assertEquals(1.0f, sleepPillHeightFraction(480, 480), 0.0001f)
        assertEquals(1.0f, sleepPillHeightFraction(540, 480), 0.0001f)
    }

    @Test
    fun buildsSevenNightPillsEndingOnBangkokTodayWithMissingGaps() {
        val nights = listOf(
            SleepNightDto(sleepDate = "2026-12-26", durationMinutes = 480),
            SleepNightDto(sleepDate = "2026-12-28", durationMinutes = 360),
            // Wake at 2026-12-31T23:30:00Z -> 2027-01-01 06:30 +07:00
            SleepNightDto(sleepDate = "", endIso = "2026-12-31T23:30:00Z", durationMinutes = 465, napMinutes = 30),
        )
        val pills = buildSevenNightPills(nights, today, 480)
        assertEquals(7, pills.size)
        assertEquals(LocalDate.of(2026, 12, 26), pills[0].date)
        assertTrue(pills[0].isFull)
        assertTrue(pills[1].isMissing)
        assertEquals(0f, pills[1].heightFraction, 0.0001f)
        assertEquals(0.75f, pills[2].heightFraction, 0.0001f)
        assertFalse(pills[2].isFull)
        assertEquals(LocalDate.of(2027, 1, 1), pills[6].date)
        assertEquals(465, pills[6].durationMinutes)
        assertEquals(30, pills[6].napMinutes)
    }

    @Test
    fun formatsNapBadgeOnlyWhenPositive() {
        assertNull(formatNapBadge(0))
        assertNull(formatNapBadge(-5))
        assertEquals("+30m nap", formatNapBadge(30))
        assertEquals("+1h 15m nap", formatNapBadge(75))
    }

    @Test
    fun computesSevenDayWeightDeltaUsingBangkokDays() {
        val latest = WeightEntryDto(id = "w-now", valueNum = 71.8, measuredAt = "2026-12-31T17:30:00Z") // 2027-01-01 BKK
        val weekAgo = WeightEntryDto(id = "w-7d", valueNum = 72.2, measuredAt = "2026-12-25T01:00:00Z") // 2026-12-25 BKK
        val yesterday = WeightEntryDto(id = "w-1d", valueNum = 72.0, measuredAt = "2026-12-31T01:00:00Z")
        val delta = weightSevenDayDelta(latest, listOf(latest, yesterday, weekAgo), BangkokZone)
        assertEquals(-0.4, delta ?: 0.0, 0.0001)
    }
}
