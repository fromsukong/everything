package com.fromsukong.everything

import com.fromsukong.everything.calendar.DeviceCalendarEvent
import com.fromsukong.everything.calendar.DeviceCalendarInfo
import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.data.ParaItemDto
import com.fromsukong.everything.data.PlanBlockDto
import com.fromsukong.everything.domain.DaySchedule
import com.fromsukong.everything.domain.DayTimelineItem
import com.fromsukong.everything.domain.HeadlineTarget
import com.fromsukong.everything.domain.ProjectTimeStrip
import com.fromsukong.everything.domain.SpaceAccentArgbPalette
import com.fromsukong.everything.domain.computeTodayHeadline
import com.fromsukong.everything.domain.computeTodayHeadlineFromIntervals
import com.fromsukong.everything.domain.contrastRatio
import com.fromsukong.everything.domain.ensureContrast
import com.fromsukong.everything.domain.remainingTodayEvents
import com.fromsukong.everything.domain.spaceColorArgbFor
import com.fromsukong.everything.domain.todayIntervalsFromSchedule
import java.time.Instant
import java.time.LocalDate
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    private fun block(id: String, title: String, paraItemId: String?, start: String, end: String) = PlanBlockDto(
        id = id,
        title = title,
        paraItemId = paraItemId,
        startIso = start,
        endIso = end,
        date = start.substring(0, 10),
    )

    private val paraItems = listOf(
        ParaItemDto(id = "proj-a", title = "Project A", type = "project", status = "active"),
        ParaItemDto(id = "area-h", title = "Health", type = "area", status = "active"),
        ParaItemDto(id = "res-1", title = "Docs", type = "resource", status = "active"),
    )

    @Test
    fun headlineColorForBlockWithProjectAreaOrNone() {
        val now = ZonedDateTime.of(2027, 1, 1, 10, 30, 0, 0, BangkokZone).toInstant()
        val startMs = ZonedDateTime.of(2027, 1, 1, 10, 0, 0, 0, BangkokZone).toInstant().toEpochMilli()
        val endMs = ZonedDateTime.of(2027, 1, 1, 12, 0, 0, 0, BangkokZone).toInstant().toEpochMilli()

        val projectBlock = block("b-p", "Ship v1", "proj-a", "2027-01-01T10:00:00+07:00", "2027-01-01T12:00:00+07:00")
        val projSchedule = DaySchedule(
            date = LocalDate.of(2027, 1, 1),
            allDayEvents = emptyList(),
            timedItems = listOf(DayTimelineItem.BlockItem(projectBlock, startMs, endMs, "Project A")),
            projectStrips = emptyList(),
        )
        val projHeadline = computeTodayHeadlineFromIntervals(
            todayIntervalsFromSchedule(projSchedule, paraItems),
            now,
            BangkokZone,
        )
        assertEquals("In ", projHeadline.titlePrefix)
        assertEquals("Ship v1", projHeadline.titleLink)
        assertEquals(" until 12:00", projHeadline.titleSuffix)
        assertEquals(spaceColorArgbFor("proj-a"), projHeadline.linkColorArgb)
        assertEquals(HeadlineTarget.Block(projectBlock), projHeadline.target)

        val areaBlock = block("b-a", "Morning run", "area-h", "2027-01-01T10:00:00+07:00", "2027-01-01T12:00:00+07:00")
        val areaSchedule = projSchedule.copy(
            timedItems = listOf(DayTimelineItem.BlockItem(areaBlock, startMs, endMs, "Health")),
        )
        val areaHeadline = computeTodayHeadlineFromIntervals(
            todayIntervalsFromSchedule(areaSchedule, paraItems),
            now,
            BangkokZone,
        )
        assertEquals(spaceColorArgbFor("area-h"), areaHeadline.linkColorArgb)
        assertEquals(HeadlineTarget.Block(areaBlock), areaHeadline.target)

        val plainBlock = block("b-0", "Deep writing", null, "2027-01-01T10:00:00+07:00", "2027-01-01T12:00:00+07:00")
        val plainSchedule = projSchedule.copy(
            timedItems = listOf(DayTimelineItem.BlockItem(plainBlock, startMs, endMs, null)),
        )
        val plainHeadline = computeTodayHeadlineFromIntervals(
            todayIntervalsFromSchedule(plainSchedule, paraItems),
            now,
            BangkokZone,
        )
        assertNull(plainHeadline.linkColorArgb)
        assertEquals(HeadlineTarget.Block(plainBlock), plainHeadline.target)

        val resourceBlock = block("b-r", "Reading", "res-1", "2027-01-01T10:00:00+07:00", "2027-01-01T12:00:00+07:00")
        val resourceSchedule = projSchedule.copy(
            timedItems = listOf(DayTimelineItem.BlockItem(resourceBlock, startMs, endMs, "Docs")),
        )
        val resourceHeadline = computeTodayHeadlineFromIntervals(
            todayIntervalsFromSchedule(resourceSchedule, paraItems),
            now,
            BangkokZone,
        )
        assertNull(resourceHeadline.linkColorArgb)
        assertEquals(HeadlineTarget.Block(resourceBlock), resourceHeadline.target)
    }

    @Test
    fun headlineColorForEventPrefersCalendarColorAndStripHasNoTarget() {
        val now = ZonedDateTime.of(2027, 1, 1, 14, 15, 0, 0, BangkokZone).toInstant()
        val ev = event(1, "Team sync", "2027-01-01T07:00:00Z", "2027-01-01T08:00:00Z").copy(
            color = 0xFF112233.toInt(),
        )
        val calColor = 0xFF2F9E6A.toInt()
        val calendars = listOf(
            DeviceCalendarInfo(id = 1L, displayName = "Work", accountName = "a", color = calColor, visible = true),
        )
        val evSchedule = DaySchedule(
            date = LocalDate.of(2027, 1, 1),
            allDayEvents = emptyList(),
            timedItems = listOf(DayTimelineItem.EventItem(ev)),
            projectStrips = emptyList(),
        )
        val headline = computeTodayHeadlineFromIntervals(
            todayIntervalsFromSchedule(evSchedule, paraItems, calendars),
            now,
            BangkokZone,
        )
        assertEquals("In ", headline.titlePrefix)
        assertEquals("Team sync", headline.titleLink)
        assertEquals(" until 15:00", headline.titleSuffix)
        assertEquals(calColor, headline.linkColorArgb)
        assertEquals(HeadlineTarget.Event(ev), headline.target)

        // Transparent event color without calendar falls back to null (normal ink)
        val transparentEv = ev.copy(color = 0)
        val transparentHeadline = computeTodayHeadline(listOf(transparentEv), now, BangkokZone)
        assertNull(transparentHeadline.linkColorArgb)
        assertEquals(HeadlineTarget.Event(transparentEv), transparentHeadline.target)

        // Project strip keeps project color but has no single-item target
        val stripStart = ZonedDateTime.of(2027, 1, 1, 14, 0, 0, 0, BangkokZone).toInstant().toEpochMilli()
        val stripEnd = ZonedDateTime.of(2027, 1, 1, 15, 0, 0, 0, BangkokZone).toInstant().toEpochMilli()
        val stripSchedule = evSchedule.copy(
            timedItems = emptyList(),
            projectStrips = listOf(ProjectTimeStrip("proj-a", "Project A", stripStart, stripEnd)),
        )
        val stripHeadline = computeTodayHeadlineFromIntervals(
            todayIntervalsFromSchedule(stripSchedule, paraItems, calendars),
            now,
            BangkokZone,
        )
        assertEquals(spaceColorArgbFor("proj-a"), stripHeadline.linkColorArgb)
        assertEquals(HeadlineTarget.None, stripHeadline.target)
    }

    @Test
    fun ensureContrastAdjustsLowContrastColorsInLightAndDark() {
        val lightBg = 0xFFFBFAF8.toInt()
        val darkBg = 0xFF101215.toInt()

        // Already high-contrast colors are left unchanged
        val darkBlue = 0xFF1E3A8A.toInt()
        assertEquals(darkBlue, ensureContrast(darkBlue, lightBg, minRatio = 3.0))
        val lightYellow = 0xFFFDE047.toInt()
        assertEquals(lightYellow, ensureContrast(lightYellow, darkBg, minRatio = 3.0))

        // Low-contrast colors are adjusted to meet thresholds
        val yellowOnLight = ensureContrast(0xFFF6E05E.toInt(), lightBg, minRatio = 3.0)
        assertTrue(contrastRatio(yellowOnLight, lightBg) >= 3.0)
        val yellowOnLightBody = ensureContrast(0xFFF6E05E.toInt(), lightBg, minRatio = 4.5)
        assertTrue(contrastRatio(yellowOnLightBody, lightBg) >= 4.5)

        val navyOnDark = ensureContrast(0xFF141B38.toInt(), darkBg, minRatio = 3.0)
        assertTrue(contrastRatio(navyOnDark, darkBg) >= 3.0)
        val navyOnDarkBody = ensureContrast(0xFF141B38.toInt(), darkBg, minRatio = 4.5)
        assertTrue(contrastRatio(navyOnDarkBody, darkBg) >= 4.5)

        // Every palette color meets 3:1 and 4.5:1 on both app backgrounds after adjustment
        for (color in SpaceAccentArgbPalette) {
            assertTrue(contrastRatio(ensureContrast(color, lightBg, minRatio = 3.0), lightBg) >= 3.0)
            assertTrue(contrastRatio(ensureContrast(color, lightBg, minRatio = 4.5), lightBg) >= 4.5)
            assertTrue(contrastRatio(ensureContrast(color, darkBg, minRatio = 3.0), darkBg) >= 3.0)
            assertTrue(contrastRatio(ensureContrast(color, darkBg, minRatio = 4.5), darkBg) >= 4.5)
        }
    }
}
