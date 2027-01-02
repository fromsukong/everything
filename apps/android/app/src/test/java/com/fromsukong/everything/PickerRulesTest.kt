package com.fromsukong.everything

import com.fromsukong.everything.domain.buildMinuteWheelItems
import com.fromsukong.everything.domain.buildSleepHourWheelItems
import com.fromsukong.everything.domain.buildWorkoutMinuteWheelItems
import com.fromsukong.everything.domain.clampDurationWheelSelection
import com.fromsukong.everything.domain.formatDisplayDate
import com.fromsukong.everything.domain.formatDisplayDateOrNull
import com.fromsukong.everything.domain.formatSleepHourWheelValue
import com.fromsukong.everything.domain.indexOfDoubleWheelItem
import com.fromsukong.everything.domain.localDateToUtcMidnightMillis
import com.fromsukong.everything.domain.utcMidnightMillisToLocalDate
import java.time.LocalDate
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PickerRulesTest {
    @Test
    fun displayDateFormattingMatchesRequestedStyle() {
        assertEquals("31 Mar 2027", formatDisplayDate(LocalDate.of(2027, 3, 31)))
        assertEquals("2 Jan 2027", formatDisplayDate(LocalDate.of(2027, 1, 2)))
        assertEquals("31 Mar 2027", formatDisplayDateOrNull("2027-03-31"))
        assertEquals("31 Mar 2027", formatDisplayDateOrNull("2027-03-31T23:45:00+07:00"))
        assertNull(formatDisplayDateOrNull(""))
        assertNull(formatDisplayDateOrNull(null))
        assertNull(formatDisplayDateOrNull("not-a-date"))
    }

    @Test
    fun utcMidnightDateRoundtripHasZeroOffByOneInAnyTimezone() {
        val original = TimeZone.getDefault()
        val zones = listOf("UTC", "Asia/Bangkok", "America/Los_Angeles", "Pacific/Kiritimati", "Pacific/Honolulu")
        val dates = listOf(
            LocalDate.of(2027, 1, 1),
            LocalDate.of(2027, 3, 31),
            LocalDate.of(2026, 12, 31),
            LocalDate.of(2028, 2, 29),
        )
        try {
            for (zoneId in zones) {
                TimeZone.setDefault(TimeZone.getTimeZone(zoneId))
                for (date in dates) {
                    val millis = localDateToUtcMidnightMillis(date)
                    val roundtrip = utcMidnightMillisToLocalDate(millis)
                    assertEquals("Failed for zone=$zoneId date=$date", date, roundtrip)
                }
            }
        } finally {
            TimeZone.setDefault(original)
        }
    }

    @Test
    fun minuteWheelUsesFiveMinuteStepsAndPreservesOffStep() {
        val standard = buildMinuteWheelItems(15)
        assertEquals(listOf(0, 5, 10, 15, 20, 25, 30, 35, 40, 45, 50, 55), standard)

        val offStep = buildMinuteWheelItems(17)
        assertEquals(listOf(0, 5, 10, 15, 17, 20, 25, 30, 35, 40, 45, 50, 55), offStep)
    }

    @Test
    fun workoutMinuteWheelPreservesOffStepValues() {
        val standard = buildWorkoutMinuteWheelItems(45)
        assertTrue(standard.contains(5))
        assertTrue(standard.contains(45))
        assertTrue(standard.contains(180))

        val offStep = buildWorkoutMinuteWheelItems(37)
        assertTrue(offStep.contains(37))
        assertEquals(offStep, offStep.sorted())
        assertTrue(offStep.indexOf(37) > offStep.indexOf(35))
        assertTrue(offStep.indexOf(37) < offStep.indexOf(40))
    }

    @Test
    fun sleepHourWheelUsesHalfStepsAndPreservesOffStepValues() {
        val standard = buildSleepHourWheelItems(7.5)
        assertEquals(48, standard.size)
        assertEquals(0.5, standard.first(), 1e-6)
        assertEquals(24.0, standard.last(), 1e-6)
        assertEquals(14, indexOfDoubleWheelItem(standard, 7.5))

        val offStep = buildSleepHourWheelItems(7.25)
        assertEquals(49, offStep.size)
        val idx = indexOfDoubleWheelItem(offStep, 7.25)
        assertEquals(7.25, offStep[idx], 1e-6)
        assertEquals(7.0, offStep[idx - 1], 1e-6)
        assertEquals(7.5, offStep[idx + 1], 1e-6)

        assertEquals("7 h", formatSleepHourWheelValue(7.0))
        assertEquals("7.5 h", formatSleepHourWheelValue(7.5))
        assertEquals("7.25 h", formatSleepHourWheelValue(7.25))
    }

    @Test
    fun durationWheelClampsBetweenFifteenMinutesAndTwentyFourHours() {
        assertEquals(0 to 15, clampDurationWheelSelection(0, 5))
        assertEquals(0 to 15, clampDurationWheelSelection(0, 0))
        assertEquals(24 to 0, clampDurationWheelSelection(24, 30))
        assertEquals(1 to 17, clampDurationWheelSelection(1, 17))
        assertEquals(0 to 10, clampDurationWheelSelection(0, 10, existingMinutes = 10))
    }
}
