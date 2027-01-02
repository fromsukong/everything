package com.fromsukong.everything

import android.provider.CalendarContract
import com.fromsukong.everything.calendar.DeviceCalendarInfo
import com.fromsukong.everything.calendar.EventRepeat
import com.fromsukong.everything.calendar.NewCalendarEventDraft
import com.fromsukong.everything.calendar.buildCalendarEventValues
import com.fromsukong.everything.calendar.defaultEventCalendarId
import com.fromsukong.everything.calendar.writableCalendarsOf
import com.fromsukong.everything.data.BangkokZone
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class CalendarEventRulesTest {
    private val date = LocalDate.of(2027, 1, 5)
    private val start = LocalTime.of(14, 30)
    private val expectedStartMs = ZonedDateTime.of(date, start, BangkokZone).toInstant().toEpochMilli()

    @Test
    fun buildsOneOffEventWithDtEndAndBangkokTimezone() {
        val values = buildCalendarEventValues(
            NewCalendarEventDraft(
                title = "  Planning sync  ",
                date = date,
                startTime = start,
                durationMinutes = 90,
                repeat = EventRepeat.ONCE,
                calendarId = 7L,
            ),
        )
        assertNotNull(values)
        assertEquals(7L, values!!.calendarId)
        assertEquals("Planning sync", values.title)
        assertEquals(expectedStartMs, values.dtStartMs)
        assertEquals(expectedStartMs + 90L * 60_000L, values.dtEndMs)
        assertNull(values.duration)
        assertNull(values.rrule)
        assertEquals("Asia/Bangkok", values.eventTimezone)
    }

    @Test
    fun buildsRepeatingEventsWithDurationAndRruleAndNoDtEnd() {
        val cases = listOf(
            EventRepeat.DAILY to "FREQ=DAILY",
            EventRepeat.WEEKDAYS to "FREQ=WEEKLY;BYDAY=MO,TU,WE,TH,FR",
            EventRepeat.WEEKLY to "FREQ=WEEKLY",
        )
        for ((repeat, expectedRrule) in cases) {
            val values = buildCalendarEventValues(
                NewCalendarEventDraft(
                    title = "Recurring block",
                    date = date,
                    startTime = start,
                    durationMinutes = 45,
                    repeat = repeat,
                    calendarId = 3L,
                ),
            )!!
            assertEquals(expectedStartMs, values.dtStartMs)
            assertNull("Expected null DTEND for $repeat", values.dtEndMs)
            assertEquals("PT45M", values.duration)
            assertEquals(expectedRrule, values.rrule)
            assertEquals("Asia/Bangkok", values.eventTimezone)
        }
    }

    @Test
    fun blankTitleReturnsNullAndDurationClampsToMinimum() {
        assertNull(
            buildCalendarEventValues(
                NewCalendarEventDraft(title = "   ", date = date, startTime = start, calendarId = 1L),
            ),
        )
        val clamped = buildCalendarEventValues(
            NewCalendarEventDraft(
                title = "Quick check",
                date = date,
                startTime = start,
                durationMinutes = 5,
                repeat = EventRepeat.DAILY,
                calendarId = 1L,
            ),
        )!!
        assertEquals("PT15M", clamped.duration)
    }

    @Test
    fun filtersWritableVisibleCalendarsAndRemembersLast() {
        val calendars = listOf(
            DeviceCalendarInfo(1L, "Main RW", "acct", 0xFF3B6FE0.toInt(), true, CalendarContract.Calendars.CAL_ACCESS_OWNER),
            DeviceCalendarInfo(2L, "Main RO", "acct", 0xFF2F9E6A.toInt(), true, CalendarContract.Calendars.CAL_ACCESS_READ),
            DeviceCalendarInfo(3L, "Hidden RW", "acct", 0xFF8B5CD6.toInt(), false, CalendarContract.Calendars.CAL_ACCESS_OWNER),
            DeviceCalendarInfo(4L, "Work RW", "acct", 0xFFE0762B.toInt(), true, CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR),
            DeviceCalendarInfo(5L, "Work RO", "acct", 0xFFC4432B.toInt(), true, CalendarContract.Calendars.CAL_ACCESS_READ),
            DeviceCalendarInfo(6L, "Extra RW", "acct", 0xFF1F8A9C.toInt(), true, CalendarContract.Calendars.CAL_ACCESS_EDITOR),
        )

        val writable = writableCalendarsOf(calendars)
        assertEquals(listOf(1L, 4L, 6L), writable.map { it.id })
        assertEquals(6L, defaultEventCalendarId(writable, rememberedCalendarId = 6L))
        assertEquals(1L, defaultEventCalendarId(writable, rememberedCalendarId = 2L)) // read-only
        assertNull(defaultEventCalendarId(emptyList(), rememberedCalendarId = 1L))
    }
}
