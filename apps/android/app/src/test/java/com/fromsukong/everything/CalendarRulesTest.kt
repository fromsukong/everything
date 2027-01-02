package com.fromsukong.everything

import com.fromsukong.everything.calendar.DeviceCalendarEvent
import com.fromsukong.everything.calendar.DeviceCalendarInfo
import com.fromsukong.everything.calendar.buildAllWeekDays
import com.fromsukong.everything.calendar.filterCalendarsForSpace
import com.fromsukong.everything.calendar.resolveCalendarSpace
import com.fromsukong.everything.calendar.scopeEventsForSpace
import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.domain.SpaceSelection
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

    @Test
    fun resolvesUnassignedAndStaleCalendarAssignmentsToPersonal() {
        val activeProjectIds = setOf("proj-a")
        val map = mapOf(
            2L to "proj-a",
            3L to "proj-deleted",
            4L to "   ",
        )
        assertEquals(SpaceSelection.Personal, resolveCalendarSpace(1L, map, activeProjectIds))
        assertEquals(SpaceSelection.Project("proj-a"), resolveCalendarSpace(2L, map, activeProjectIds))
        assertEquals(SpaceSelection.Personal, resolveCalendarSpace(3L, map, activeProjectIds))
        assertEquals(SpaceSelection.Personal, resolveCalendarSpace(4L, map, activeProjectIds))
    }

    @Test
    fun scopesEventsPerSpaceWithoutKeyFiltering() {
        val activeProjectIds = setOf("proj-a")
        val calendarSpaces = mapOf(
            2L to "proj-a",
            3L to "proj-stale",
        )
        val calendars = listOf(
            DeviceCalendarInfo(1L, "Personal One", "acct", 0xFF3B6FE0.toInt(), true),
            DeviceCalendarInfo(2L, "Project A Cal", "acct", 0xFFE0762B.toInt(), true),
            DeviceCalendarInfo(3L, "Stale Cal", "acct", 0xFF2F9E6A.toInt(), true),
            DeviceCalendarInfo(4L, "Personal Two", "acct", 0xFF8B5CD6.toInt(), true),
        )
        val events = listOf(
            ev(1, 1, "Personal event one", "2027-01-01T02:00:00Z", "2027-01-01T03:00:00Z"),
            ev(2, 2, "Project event", "2027-01-01T04:00:00Z", "2027-01-01T05:00:00Z"),
            ev(3, 3, "Stale fallback event", "2027-01-01T06:00:00Z", "2027-01-01T07:00:00Z"),
            ev(4, 4, "Personal event two", "2027-01-01T08:00:00Z", "2027-01-01T09:00:00Z"),
        )

        // Personal shows every Personal calendar plus stale assignment falling back to Personal
        assertEquals(
            listOf("Personal event one", "Stale fallback event", "Personal event two"),
            scopeEventsForSpace(events, SpaceSelection.Personal, calendarSpaces, activeProjectIds, true)
                .map { it.title },
        )
        // Project shows all events from its assigned calendars
        assertEquals(
            listOf("Project event"),
            scopeEventsForSpace(events, SpaceSelection.Project("proj-a"), calendarSpaces, activeProjectIds, true)
                .map { it.title },
        )
        // All shows every event from every calendar
        assertEquals(
            listOf("Personal event one", "Project event", "Stale fallback event", "Personal event two"),
            scopeEventsForSpace(events, SpaceSelection.All, calendarSpaces, activeProjectIds, true)
                .map { it.title },
        )
        // Permission off returns empty
        assertEquals(
            emptyList<DeviceCalendarEvent>(),
            scopeEventsForSpace(events, SpaceSelection.All, calendarSpaces, activeProjectIds, false),
        )
        assertEquals(listOf(1L, 3L, 4L), filterCalendarsForSpace(calendars, SpaceSelection.Personal, calendarSpaces, activeProjectIds).map { it.id })
        assertEquals(listOf(2L), filterCalendarsForSpace(calendars, SpaceSelection.Project("proj-a"), calendarSpaces, activeProjectIds).map { it.id })
    }
}
