package com.fromsukong.everything

import com.fromsukong.everything.calendar.DeviceCalendarEvent
import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.domain.computeTodayHeadline
import com.fromsukong.everything.domain.remainingTodayEvents
import java.time.Instant
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Test

class TodayHeadlineTest {
    private fun event(
        id: Long,
        title: String,
        startIso: String,
        endIso: String,
        allDay: Boolean = false,
        declined: Boolean = false,
    ): DeviceCalendarEvent = DeviceCalendarEvent(
        id = id,
        calendarId = 1L,
        calendarName = "Main",
        color = 0xFF3B6FE0.toInt(),
        title = title,
        startEpochMs = Instant.parse(startIso).toEpochMilli(),
        endEpochMs = Instant.parse(endIso).toEpochMilli(),
        allDay = allDay,
        isDeclined = declined,
    )

    @Test
    fun reportsInEventUntilEndTimeInBangkok() {
        val now = ZonedDateTime.of(2027, 1, 1, 14, 15, 0, 0, BangkokZone).toInstant()
        val ev = event(1, "Team sync", "2027-01-01T07:00:00Z", "2027-01-01T08:00:00Z")
        val headline = computeTodayHeadline(listOf(ev), now, BangkokZone)
        assertEquals("In Team sync until 15:00", headline.title)
        assertEquals(null, headline.subtitle)
    }

    @Test
    fun reportsFreeUntilNextTimedEventWithGap() {
        val now = ZonedDateTime.of(2027, 1, 1, 11, 20, 0, 0, BangkokZone).toInstant()
        val ev = event(1, "Client call", "2027-01-01T07:00:00Z", "2027-01-01T07:45:00Z")
        val later = event(2, "Wind down", "2027-01-01T14:30:00Z", "2027-01-01T15:00:00Z")
        val headline = computeTodayHeadline(listOf(later, ev), now, BangkokZone)
        assertEquals("Free until 14:00", headline.title)
        assertEquals("2h 40m · then Client call", headline.subtitle)
    }

    @Test
    fun ignoresAllDayAndDeclinedEvents() {
        val now = ZonedDateTime.of(2027, 1, 1, 10, 0, 0, 0, BangkokZone).toInstant()
        val allDay = event(1, "Holiday", "2027-01-01T00:00:00Z", "2027-01-02T00:00:00Z", allDay = true)
        val declined = event(2, "Skipped meeting", "2027-01-01T03:00:00Z", "2027-01-01T05:00:00Z", declined = true)
        val headline = computeTodayHeadline(listOf(allDay, declined), now, BangkokZone)
        assertEquals("Free for the rest of today", headline.title)
        assertEquals(null, headline.subtitle)
    }

    @Test
    fun handlesBangkokMidnightEdgeCorrectly() {
        // 2026-12-31T17:30:00Z is 2027-01-01 00:30 +07:00
        val now = Instant.parse("2026-12-31T17:30:00Z")
        val earlyTodayBkk = event(1, "Late deploy", "2026-12-31T18:00:00Z", "2026-12-31T18:30:00Z")
        // 2027-01-01T17:00:00Z is 2027-01-02 00:00 +07:00 (tomorrow in Bangkok!)
        val tomorrowBkk = event(2, "Tomorrow event", "2027-01-01T17:00:00Z", "2027-01-01T18:00:00Z")

        val withToday = computeTodayHeadline(listOf(tomorrowBkk, earlyTodayBkk), now, BangkokZone)
        assertEquals("Free until 01:00", withToday.title)
        assertEquals("30m · then Late deploy", withToday.subtitle)

        val onlyTomorrow = computeTodayHeadline(listOf(tomorrowBkk), now, BangkokZone)
        assertEquals("Free for the rest of today", onlyTomorrow.title)
    }

    @Test
    fun remainingEventsExcludesFinishedAndDeclined() {
        val now = ZonedDateTime.of(2027, 1, 1, 11, 20, 0, 0, BangkokZone).toInstant()
        val done = event(1, "Breakfast", "2027-01-01T01:00:00Z", "2027-01-01T01:30:00Z")
        val declined = event(2, "Declined", "2027-01-01T05:00:00Z", "2027-01-01T06:00:00Z", declined = true)
        val upcoming = event(3, "Client call", "2027-01-01T07:00:00Z", "2027-01-01T08:00:00Z")
        val remaining = remainingTodayEvents(listOf(done, declined, upcoming), now, BangkokZone)
        assertEquals(listOf("Client call"), remaining.map { it.title })
    }
}
