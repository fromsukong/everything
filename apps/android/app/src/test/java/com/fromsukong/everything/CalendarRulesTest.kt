package com.fromsukong.everything

import com.fromsukong.everything.calendar.DeviceCalendarEvent
import com.fromsukong.everything.calendar.formatEventTimeLabel
import com.fromsukong.everything.calendar.formatMonthHeading
import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

class CalendarRulesTest {
    @Test
    fun formatsMonthHeadingAndEventTimeLabels() {
        assertEquals("January", formatMonthHeading(LocalDate.of(2027, 1, 1)))
        val timed = DeviceCalendarEvent(
            id = 1,
            calendarId = 1,
            calendarName = "Main",
            color = 0xFF3B6FE0.toInt(),
            title = "Standup",
            startEpochMs = Instant.parse("2027-01-01T02:30:00Z").toEpochMilli(),
            endEpochMs = Instant.parse("2027-01-01T03:00:00Z").toEpochMilli(),
            allDay = false,
        )
        assertEquals("09:30", formatEventTimeLabel(timed))
        assertEquals("all", formatEventTimeLabel(timed.copy(allDay = true)))
    }
}
