package com.fromsukong.everything

import com.fromsukong.everything.calendar.DeviceCalendarEvent
import com.fromsukong.everything.calendar.buildAllWeekDays
import com.fromsukong.everything.calendar.buildKeyAgendaDays
import com.fromsukong.everything.data.BangkokZone
import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

class CalendarRulesTest {
    private val today = LocalDate.of(2027, 1, 1)

    private fun ev(id: Long, calId: Long, title: String, startIso: String, endIso: String, allDay: Boolean = false, declined: Boolean = false) =
        DeviceCalendarEvent(
            id = id,
            calendarId = calId,
            calendarName = "Cal $calId",
            color = 0xFF3B6FE0.toInt(),
            title = title,
            startEpochMs = Instant.parse(startIso).toEpochMilli(),
            endEpochMs = Instant.parse(endIso).toEpochMilli(),
            allDay = allDay,
            isDeclined = declined,
        )

    @Test
    fun keyAgendaFiltersCalendarsSkipsEmptyDaysAndCovers28Days() {
        val events = listOf(
            ev(1, 1, "Key today", "2027-01-01T07:00:00Z", "2027-01-01T08:00:00Z"),
            ev(2, 2, "Non-key", "2027-01-02T03:00:00Z", "2027-01-02T04:00:00Z"),
            ev(3, 1, "Key all day", "2027-01-05T00:00:00Z", "2027-01-06T00:00:00Z", allDay = true),
            ev(4, 1, "Declined", "2027-01-06T03:00:00Z", "2027-01-06T04:00:00Z", declined = true),
            ev(5, 1, "Day 29 out", "2027-01-29T03:00:00Z", "2027-01-29T04:00:00Z"),
        )
        val agenda = buildKeyAgendaDays(events, setOf(1L), today, 28, BangkokZone)
        assertEquals(listOf("TODAY", "TUE 5"), agenda.map { it.label })
    }

    @Test
    fun allWeekCoversSevenDaysIncludingEmptyDays() {
        val events = listOf(
            ev(1, 1, "Standup", "2027-01-01T02:00:00Z", "2027-01-01T02:30:00Z"),
            ev(2, 2, "Declined", "2027-01-01T03:00:00Z", "2027-01-01T03:30:00Z", declined = true),
        )
        val days = buildAllWeekDays(events, today, 7, BangkokZone)
        assertEquals(7, days.size)
        assertEquals("FRI 1", days[0].label)
        assertEquals(listOf("Standup"), days[0].events.map { it.title })
        assertEquals(emptyList<DeviceCalendarEvent>(), days[1].events)
    }
}
