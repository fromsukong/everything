package com.fromsukong.everything

import com.fromsukong.everything.calendar.DeviceCalendarEvent
import com.fromsukong.everything.calendar.DeviceCalendarInfo
import com.fromsukong.everything.calendar.buildAllWeekDays
import com.fromsukong.everything.calendar.buildKeyAgendaDays
import com.fromsukong.everything.calendar.filterCalendarsForSpace
import com.fromsukong.everything.calendar.keyCalendarIdsInSpace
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
    fun scopesEventsPerSpaceWithKeyAllAndProjectRules() {
        val activeProjectIds = setOf("proj-a")
        val calendarSpaces = mapOf(
            2L to "proj-a",
            3L to "proj-stale",
        )
        val calendars = listOf(
            DeviceCalendarInfo(1L, "Personal Key", "acct", 0xFF3B6FE0.toInt(), true),
            DeviceCalendarInfo(2L, "Project A Cal", "acct", 0xFFE0762B.toInt(), true),
            DeviceCalendarInfo(3L, "Stale Cal", "acct", 0xFF2F9E6A.toInt(), true),
            DeviceCalendarInfo(4L, "Personal Other", "acct", 0xFF8B5CD6.toInt(), true),
        )
        val events = listOf(
            ev(1, 1, "Personal key event", "2027-01-01T02:00:00Z", "2027-01-01T03:00:00Z"),
            ev(2, 2, "Project event (not key)", "2027-01-01T04:00:00Z", "2027-01-01T05:00:00Z"),
            ev(3, 3, "Stale fallback event", "2027-01-01T06:00:00Z", "2027-01-01T07:00:00Z"),
            ev(4, 4, "Personal non-key event", "2027-01-01T08:00:00Z", "2027-01-01T09:00:00Z"),
        )
        val keyIds = setOf(1L)

        // Personal + Key shows only key calendars belonging to Personal
        assertEquals(
            listOf("Personal key event"),
            scopeEventsForSpace(events, SpaceSelection.Personal, true, keyIds, calendarSpaces, activeProjectIds, true)
                .map { it.title },
        )
        // Personal + All shows Personal calendars + stale assignment falling back to Personal
        assertEquals(
            listOf("Personal key event", "Stale fallback event", "Personal non-key event"),
            scopeEventsForSpace(events, SpaceSelection.Personal, false, keyIds, calendarSpaces, activeProjectIds, true)
                .map { it.title },
        )
        // Project shows ALL events from its calendars even when useKeyMode = true and calendar is not key
        assertEquals(
            listOf("Project event (not key)"),
            scopeEventsForSpace(events, SpaceSelection.Project("proj-a"), true, keyIds, calendarSpaces, activeProjectIds, true)
                .map { it.title },
        )
        // All + Key obeys key toggle across every calendar
        assertEquals(
            listOf("Personal key event"),
            scopeEventsForSpace(events, SpaceSelection.All, true, keyIds, calendarSpaces, activeProjectIds, true)
                .map { it.title },
        )
        // All + All shows every event from every calendar
        assertEquals(
            listOf("Personal key event", "Project event (not key)", "Stale fallback event", "Personal non-key event"),
            scopeEventsForSpace(events, SpaceSelection.All, false, keyIds, calendarSpaces, activeProjectIds, true)
                .map { it.title },
        )
        // Permission off returns empty
        assertEquals(
            emptyList<DeviceCalendarEvent>(),
            scopeEventsForSpace(events, SpaceSelection.All, false, keyIds, calendarSpaces, activeProjectIds, false),
        )
        // Calendar filtering & key calendar ids per space
        assertEquals(listOf(1L, 3L, 4L), filterCalendarsForSpace(calendars, SpaceSelection.Personal, calendarSpaces, activeProjectIds).map { it.id })
        assertEquals(listOf(2L), filterCalendarsForSpace(calendars, SpaceSelection.Project("proj-a"), calendarSpaces, activeProjectIds).map { it.id })
        assertEquals(emptySet<Long>(), keyCalendarIdsInSpace(calendars, SpaceSelection.Project("proj-a"), keyIds, calendarSpaces, activeProjectIds))
        assertEquals(setOf(1L), keyCalendarIdsInSpace(calendars, SpaceSelection.Personal, keyIds, calendarSpaces, activeProjectIds))
        // If only a project calendar is marked key, Personal has no key calendars
        assertEquals(emptySet<Long>(), keyCalendarIdsInSpace(calendars, SpaceSelection.Personal, setOf(2L), calendarSpaces, activeProjectIds))
    }
}
