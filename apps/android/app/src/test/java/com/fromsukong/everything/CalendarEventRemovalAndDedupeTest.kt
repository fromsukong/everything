package com.fromsukong.everything

import android.provider.CalendarContract
import com.fromsukong.everything.calendar.CalendarAttendeeInfo
import com.fromsukong.everything.calendar.CalendarEventMetadata
import com.fromsukong.everything.calendar.CalendarRemoveOp
import com.fromsukong.everything.calendar.DeviceCalendarEvent
import com.fromsukong.everything.calendar.DeviceCalendarInfo
import com.fromsukong.everything.calendar.EventRemoveKind
import com.fromsukong.everything.calendar.EventRemoveScope
import com.fromsukong.everything.calendar.buildAllWeekDays
import com.fromsukong.everything.calendar.buildEventRemovalDetails
import com.fromsukong.everything.calendar.buildEventRemoveConfirmationCopy
import com.fromsukong.everything.calendar.buildKeyAgendaDays
import com.fromsukong.everything.calendar.canRemoveCalendarEvent
import com.fromsukong.everything.calendar.countOtherAttendees
import com.fromsukong.everything.calendar.dedupeCalendarEvents
import com.fromsukong.everything.calendar.eventCopyKey
import com.fromsukong.everything.calendar.hideRemovedCopies
import com.fromsukong.everything.calendar.formatEventDateTimeRange
import com.fromsukong.everything.calendar.planCalendarEventRemoval
import com.fromsukong.everything.calendar.scopeEventsForSpace
import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.data.ParaItemDto
import com.fromsukong.everything.domain.AgendaRow
import com.fromsukong.everything.domain.DayTimelineItem
import com.fromsukong.everything.domain.SpaceSelection
import com.fromsukong.everything.domain.buildAgendaDays
import com.fromsukong.everything.domain.buildDaySchedule
import java.time.Instant
import java.time.LocalDate
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CalendarEventRemovalAndDedupeTest {
    private val today = LocalDate.of(2027, 1, 1)

    private fun ms(day: Int, hour: Int, min: Int): Long =
        ZonedDateTime.of(2027, 1, day, hour, min, 0, 0, BangkokZone).toInstant().toEpochMilli()

    private fun allDayMs(day: Int): Long =
        Instant.parse(String.format("2027-01-%02dT00:00:00Z", day)).toEpochMilli()

    private fun cal(
        id: Long,
        accessLevel: Int = CalendarContract.Calendars.CAL_ACCESS_OWNER,
        ownerAccount: String = "owner@example.com",
        accountType: String = "com.google",
    ) = DeviceCalendarInfo(
        id = id,
        displayName = "Cal $id",
        accountName = "acct-$id",
        color = 0xFF3B6FE0.toInt(),
        visible = true,
        accessLevel = accessLevel,
        ownerAccount = ownerAccount,
        accountType = accountType,
    )

    private fun ev(
        id: Long,
        calId: Long,
        title: String = "Sync",
        startMs: Long = ms(1, 9, 0),
        endMs: Long = ms(1, 10, 0),
        allDay: Boolean = false,
    ) = DeviceCalendarEvent(
        id = id,
        calendarId = calId,
        calendarName = "Cal $calId",
        color = 0xFF3B6FE0.toInt(),
        title = title,
        startEpochMs = startMs,
        endEpochMs = endMs,
        allDay = allDay,
    )

    @Test
    fun plansOneOffRepeatingAndModifiedOccurrenceRemoval() {
        val ownerCal = cal(1L)
        val instanceStart = ms(5, 10, 0)
        val instance = ev(id = 42L, calId = 1L, startMs = instanceStart, endMs = ms(5, 11, 0))

        val oneOff = buildEventRemovalDetails(
            CalendarEventMetadata(42L, rrule = null, originalId = null, isOrganizer = true, attendees = emptyList()),
            ownerCal,
        )
        assertEquals(EventRemoveKind.ONE_OFF, oneOff.kind)
        assertEquals(CalendarRemoveOp.DeleteEvent(42L), planCalendarEventRemoval(instance, oneOff, EventRemoveScope.THIS_DAY))
        assertEquals(CalendarRemoveOp.DeleteEvent(42L), planCalendarEventRemoval(instance, oneOff, EventRemoveScope.EVERY_TIME))

        val repeating = buildEventRemovalDetails(
            CalendarEventMetadata(42L, rrule = "FREQ=WEEKLY", originalId = null, isOrganizer = true, attendees = emptyList()),
            ownerCal,
        )
        assertEquals(EventRemoveKind.REPEATING, repeating.kind)
        assertEquals(
            CalendarRemoveOp.InsertCanceledException(seriesEventId = 42L, originalInstanceTimeMs = instanceStart),
            planCalendarEventRemoval(instance, repeating, EventRemoveScope.THIS_DAY),
        )
        assertEquals(
            CalendarRemoveOp.DeleteEvent(42L),
            planCalendarEventRemoval(instance, repeating, EventRemoveScope.EVERY_TIME),
        )

        val modified = buildEventRemovalDetails(
            CalendarEventMetadata(99L, rrule = null, originalId = 7L, isOrganizer = true, attendees = emptyList()),
            ownerCal,
        )
        assertEquals(EventRemoveKind.MODIFIED_OCCURRENCE, modified.kind)
        assertEquals(
            CalendarRemoveOp.CancelModifiedOccurrence(eventId = 99L),
            planCalendarEventRemoval(instance.copy(id = 99L), modified, EventRemoveScope.THIS_DAY),
        )
        assertEquals(
            CalendarRemoveOp.DeleteEvent(eventId = 7L),
            planCalendarEventRemoval(instance.copy(id = 99L), modified, EventRemoveScope.EVERY_TIME),
        )
    }

    @Test
    fun confirmationCopyHandlesCalendarWarningGuestsAndOutlookHint() {
        val attendees = listOf(
            CalendarAttendeeInfo("owner@example.com", CalendarContract.Attendees.RELATIONSHIP_ORGANIZER),
            CalendarAttendeeInfo("OWNER@example.com", CalendarContract.Attendees.RELATIONSHIP_ATTENDEE),
            CalendarAttendeeInfo("guest1@example.com", CalendarContract.Attendees.RELATIONSHIP_ATTENDEE),
            CalendarAttendeeInfo("Guest1@example.com", CalendarContract.Attendees.RELATIONSHIP_ATTENDEE),
            CalendarAttendeeInfo("guest2@example.com", CalendarContract.Attendees.RELATIONSHIP_ATTENDEE),
            CalendarAttendeeInfo(null, CalendarContract.Attendees.RELATIONSHIP_ATTENDEE),
        )
        assertEquals(3, countOtherAttendees(attendees, "owner@example.com"))

        val outlookCal = cal(1L, accountType = "com.microsoft.office.outlook.USER_ACCOUNT")
        val organizerDetails = buildEventRemovalDetails(
            CalendarEventMetadata(1L, rrule = "FREQ=DAILY", originalId = null, isOrganizer = true, attendees = attendees),
            outlookCal,
        )
        val copyThisDay = buildEventRemoveConfirmationCopy(organizerDetails, EventRemoveScope.THIS_DAY)
        assertTrue(copyThisDay.message.contains("removed") || copyThisDay.message.contains("removes"))
        assertTrue(copyThisDay.message.contains("calendar itself"))
        assertEquals("It also cancels for 3 guests.", copyThisDay.guestWarning)
        assertEquals("If it comes back, remove it in Outlook.", copyThisDay.outlookHint)

        val copyEveryTime = buildEventRemoveConfirmationCopy(organizerDetails, EventRemoveScope.EVERY_TIME)
        assertTrue(copyEveryTime.message.contains("calendar itself"))
        assertTrue(copyEveryTime.message.contains("every occurrence"))

        val singleGuestDetails = organizerDetails.copy(otherAttendeeCount = 1)
        assertEquals("It also cancels for 1 guest.", buildEventRemoveConfirmationCopy(singleGuestDetails, EventRemoveScope.THIS_DAY).guestWarning)

        val nonOrganizerDetails = buildEventRemovalDetails(
            CalendarEventMetadata(1L, rrule = null, originalId = null, isOrganizer = false, attendees = attendees),
            cal(2L, accountType = "com.google"),
        )
        val nonOrgCopy = buildEventRemoveConfirmationCopy(nonOrganizerDetails, EventRemoveScope.THIS_DAY)
        assertNull(nonOrgCopy.guestWarning)
        assertNull(nonOrgCopy.outlookHint)

        val noOtherGuestsDetails = organizerDetails.copy(otherAttendeeCount = 0)
        assertNull(buildEventRemoveConfirmationCopy(noOtherGuestsDetails, EventRemoveScope.THIS_DAY).guestWarning)
    }

    @Test
    fun readOnlyGatingChecksContributorLevel() {
        assertFalse(canRemoveCalendarEvent(null))
        assertFalse(canRemoveCalendarEvent(cal(1L, accessLevel = CalendarContract.Calendars.CAL_ACCESS_NONE)))
        assertFalse(canRemoveCalendarEvent(cal(1L, accessLevel = CalendarContract.Calendars.CAL_ACCESS_FREEBUSY)))
        assertFalse(canRemoveCalendarEvent(cal(1L, accessLevel = CalendarContract.Calendars.CAL_ACCESS_READ)))
        assertTrue(canRemoveCalendarEvent(cal(1L, accessLevel = CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR)))
        assertTrue(canRemoveCalendarEvent(cal(1L, accessLevel = CalendarContract.Calendars.CAL_ACCESS_EDITOR)))
        assertTrue(canRemoveCalendarEvent(cal(1L, accessLevel = CalendarContract.Calendars.CAL_ACCESS_OWNER)))
    }

    @Test
    fun dedupePrefersHigherAccessAndRespectsDistinctFieldsAndBlankOwner() {
        val calendars = listOf(
            cal(1L, accessLevel = CalendarContract.Calendars.CAL_ACCESS_READ, ownerAccount = "Team@Example.com"),
            cal(2L, accessLevel = CalendarContract.Calendars.CAL_ACCESS_OWNER, ownerAccount = "team@example.com"),
            cal(3L, accessLevel = CalendarContract.Calendars.CAL_ACCESS_OWNER, ownerAccount = "other@example.com"),
            cal(4L, accessLevel = CalendarContract.Calendars.CAL_ACCESS_OWNER, ownerAccount = ""),
            cal(5L, accessLevel = CalendarContract.Calendars.CAL_ACCESS_OWNER, ownerAccount = ""),
        )
        val events = listOf(
            ev(10L, 1L, "Standup", ms(1, 9, 0), ms(1, 9, 30)),
            ev(20L, 2L, "Standup", ms(1, 9, 0), ms(1, 9, 30)), // same owner/title/time, higher access -> replaces 10L
            ev(30L, 3L, "Standup", ms(1, 9, 0), ms(1, 9, 30)), // different owner -> kept
            ev(40L, 2L, "Standup", ms(1, 9, 0), ms(1, 9, 30), allDay = true), // different allDay -> kept
            ev(50L, 4L, "Blank Owner", ms(1, 11, 0), ms(1, 12, 0)),
            ev(51L, 5L, "Blank Owner", ms(1, 11, 0), ms(1, 12, 0)), // blank owner -> both kept
        )
        val deduped = dedupeCalendarEvents(events, calendars)
        assertEquals(listOf(20L, 30L, 40L, 50L, 51L), deduped.map { it.id })
    }

    @Test
    fun dedupeRunsAfterSpaceAndKeyFilteringAcrossDayAgendaTodayAndStrips() {
        val calendars = listOf(
            cal(1L, accessLevel = CalendarContract.Calendars.CAL_ACCESS_OWNER, ownerAccount = "shared@example.com"),
            cal(2L, accessLevel = CalendarContract.Calendars.CAL_ACCESS_READ, ownerAccount = "shared@example.com"),
            cal(3L, accessLevel = CalendarContract.Calendars.CAL_ACCESS_READ, ownerAccount = "proj@example.com"),
            cal(4L, accessLevel = CalendarContract.Calendars.CAL_ACCESS_OWNER, ownerAccount = "proj@example.com"),
        )
        val paraItems = listOf(
            ParaItemDto(id = "proj-a", title = "Project A", type = "project", status = "active", updatedAt = "2027-01-01T00:00:00Z"),
        )
        val calSpaces = mapOf(3L to "proj-a", 4L to "proj-a")
        val events = listOf(
            ev(101L, 1L, "Shared meeting", ms(1, 10, 0), ms(1, 11, 0)), // OWNER, NOT key
            ev(102L, 2L, "Shared meeting", ms(1, 10, 0), ms(1, 11, 0)), // READ, IS key
            ev(201L, 3L, "Project A sync", ms(1, 14, 0), ms(1, 15, 0)), // proj-a READ
            ev(202L, 4L, "Project A sync", ms(1, 14, 0), ms(1, 15, 0)), // proj-a OWNER
            ev(301L, 1L, "Shared holiday", allDayMs(1), allDayMs(2), allDay = true), // OWNER, NOT key
            ev(302L, 2L, "Shared holiday", allDayMs(1), allDayMs(2), allDay = true), // READ, IS key
        )
        val keyIds = setOf(2L)

        // Personal + Key: filtered copy (1L, OWNER) must NOT suppress key copy (2L, READ)
        val scoped = scopeEventsForSpace(events, SpaceSelection.Personal, true, keyIds, calSpaces, setOf("proj-a"), true, calendars)
        assertEquals(listOf(102L, 302L), scoped.map { it.id })

        val dayPersonalKey = buildDaySchedule(
            date = today, events = events, blocks = emptyList(),
            space = SpaceSelection.Personal, useKeyMode = true,
            keyCalendarIds = keyIds, calendarSpaceMap = calSpaces,
            paraItems = paraItems, calendarPermissionGranted = true,
            zone = BangkokZone, calendars = calendars,
        )
        assertEquals(listOf(302L), dayPersonalKey.allDayEvents.map { it.id })
        assertEquals(listOf(102L), dayPersonalKey.timedItems.map { (it as DayTimelineItem.EventItem).event.id })
        assertEquals(1, dayPersonalKey.projectStrips.size)
        assertEquals("Project A time", dayPersonalKey.projectStrips.single().rowLabel())

        // All + All: both copies pass filtering, so OWNER copy (101L, 202L, 301L) wins
        val dayAll = buildDaySchedule(
            date = today, events = events, blocks = emptyList(),
            space = SpaceSelection.All, useKeyMode = false,
            keyCalendarIds = keyIds, calendarSpaceMap = calSpaces,
            paraItems = paraItems, calendarPermissionGranted = true,
            zone = BangkokZone, calendars = calendars,
        )
        assertEquals(listOf(301L), dayAll.allDayEvents.map { it.id })
        assertEquals(listOf(101L, 202L), dayAll.timedItems.map { (it as DayTimelineItem.EventItem).event.id })

        val agenda = buildAgendaDays(
            events = events, blocks = emptyList(), today = today, days = 3,
            space = SpaceSelection.Personal, useKeyMode = true,
            keyCalendarIds = keyIds, calendarSpaceMap = calSpaces,
            paraItems = paraItems, calendarPermissionGranted = true,
            zone = BangkokZone, calendars = calendars,
        )
        val agendaEventIds = agenda.single().rows.filterIsInstance<AgendaRow.EventRow>().map { it.event.id }
        assertEquals(listOf(302L, 102L), agendaEventIds)

        val keyAgenda = buildKeyAgendaDays(events, setOf(1L, 2L), today, 3, BangkokZone, calendars)
        assertEquals(listOf(301L, 101L), keyAgenda.single().events.map { it.id })

        val allWeek = buildAllWeekDays(events, today, 3, BangkokZone, calendars)
        assertEquals(listOf(301L, 101L, 202L), allWeek.first().events.map { it.id })
    }

    @Test
    fun formatsEventDateTimeRanges() {
        assertEquals(
            "Fri 1 Jan \u00B7 09:00\u201310:30",
            formatEventDateTimeRange(ev(1L, 1L, "Meeting", ms(1, 9, 0), ms(1, 10, 30)), BangkokZone),
        )
        assertEquals(
            "Fri 1 Jan 23:00 \u2013 Sat 2 Jan 01:00",
            formatEventDateTimeRange(ev(2L, 1L, "Late", ms(1, 23, 0), ms(2, 1, 0)), BangkokZone),
        )
        assertEquals(
            "Fri 1 Jan \u00B7 All day",
            formatEventDateTimeRange(ev(3L, 1L, "Holiday", allDayMs(1), allDayMs(2), allDay = true), BangkokZone),
        )
        assertEquals(
            "Fri 1 Jan \u2013 Sun 3 Jan \u00B7 All day",
            formatEventDateTimeRange(ev(4L, 1L, "Trip", allDayMs(1), allDayMs(4), allDay = true), BangkokZone),
        )
    }

    @Test
    fun removingAnEventAlsoHidesItsCopyUnderASecondAccount() {
        val calendars = listOf(cal(1L), cal(2L), cal(3L, ownerAccount = "other@example.com"))
        val removed = ev(id = 10L, calId = 1L)
        val copy = removed.copy(id = 20L, calendarId = 2L)
        val unrelated = removed.copy(id = 30L, calendarId = 3L)
        val later = removed.copy(startEpochMs = ms(2, 9, 0), endEpochMs = ms(2, 10, 0))

        val key = eventCopyKey(removed, calendars)!!
        assertEquals(listOf(unrelated, later), hideRemovedCopies(listOf(copy, unrelated, later), calendars, setOf(key)))
    }
}
