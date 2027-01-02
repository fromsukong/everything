package com.fromsukong.everything

import com.fromsukong.everything.calendar.DeviceCalendarEvent
import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.data.ParaItemDto
import com.fromsukong.everything.data.PlanBlockDto
import com.fromsukong.everything.domain.AgendaRow
import com.fromsukong.everything.domain.RawProjectInterval
import com.fromsukong.everything.domain.SpaceSelection
import com.fromsukong.everything.domain.buildAgendaDays
import com.fromsukong.everything.domain.buildDaySchedule
import com.fromsukong.everything.domain.computeTodayHeadlineFromIntervals
import com.fromsukong.everything.domain.mergeProjectStripsForDay
import com.fromsukong.everything.domain.remainingTodayRows
import com.fromsukong.everything.domain.todayIntervalsFromSchedule
import java.time.Instant
import java.time.LocalDate
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TimeScheduleRulesTest {
    private val today = LocalDate.of(2027, 1, 1)

    private val paraItems = listOf(
        ParaItemDto(id = "proj-a", title = "Project A", type = "project", status = "active", updatedAt = "2027-01-01T00:00:00Z"),
        ParaItemDto(id = "proj-b", title = "Project B", type = "project", status = "active", updatedAt = "2027-01-01T00:00:00Z"),
        ParaItemDto(id = "proj-old", title = "Old Project", type = "project", status = "archived", updatedAt = "2027-01-01T00:00:00Z"),
        ParaItemDto(id = "area-health", title = "Health", type = "area", status = "active", updatedAt = "2027-01-01T00:00:00Z"),
    )

    private fun ms(day: Int, hour: Int, min: Int): Long =
        ZonedDateTime.of(2027, 1, day, hour, min, 0, 0, BangkokZone).toInstant().toEpochMilli()

    private fun ev(id: Long, calId: Long, title: String, day: Int, sh: Int, sm: Int, eh: Int, em: Int, allDay: Boolean = false) =
        DeviceCalendarEvent(id, calId, "Cal $calId", 0xFF3B6FE0.toInt(), title, ms(day, sh, sm), ms(day, eh, em), allDay = allDay)

    private fun blk(id: String, title: String, paraId: String?, day: Int, sh: Int, sm: Int, eh: Int, em: Int, repeat: String? = null) =
        PlanBlockDto(
            id = id,
            title = title,
            paraItemId = paraId,
            startIso = String.format("2027-01-%02dT%02d:%02d:00+07:00", day, sh, sm),
            endIso = String.format("2027-01-%02dT%02d:%02d:00+07:00", day, eh, em),
            repeat = repeat,
            date = String.format("2027-01-%02d", day),
        )

    @Test
    fun mergeProjectStripsCombinesOverlappingAndTouchingPerProjectAndClampsToDay() {
        val raw = listOf(
            RawProjectInterval("proj-a", "Project A", ms(1, 9, 0), ms(1, 10, 0)),
            RawProjectInterval("proj-a", "Project A", ms(1, 10, 0), ms(1, 11, 30)), // touches
            RawProjectInterval("proj-a", "Project A", ms(1, 10, 45), ms(1, 12, 0)), // overlaps
            RawProjectInterval("proj-b", "Project B", ms(1, 9, 30), ms(1, 10, 15)),
            RawProjectInterval("proj-a", "Project A", ms(1, 23, 0), ms(2, 2, 0)), // clamps at midnight
        )
        val strips = mergeProjectStripsForDay(raw, today, BangkokZone)
        assertEquals(3, strips.size)
        assertEquals("Project A \u00B7 09:00\u201312:00", strips[0].gridLabel(BangkokZone))
        assertEquals("Project A time", strips[0].rowLabel())
        assertEquals("Project B \u00B7 09:30\u201310:15", strips[1].gridLabel(BangkokZone))
        assertEquals("Project A \u00B7 23:00\u201300:00", strips[2].gridLabel(BangkokZone))
    }

    @Test
    fun personalSpaceHidesAllProjectTitlesInDayAgendaAndToday() {
        val calSpaces = mapOf(2L to "proj-a", 3L to "proj-b")
        val events = listOf(
            ev(1, 1, "Dentist", 1, 13, 0, 14, 0),
            ev(2, 2, "SECRET_PROJ_A_EVENT", 1, 9, 0, 10, 0),
            ev(3, 2, "SECRET_PROJ_A_ALLDAY", 1, 0, 0, 23, 59, allDay = true),
            ev(4, 3, "SECRET_PROJ_B_EVENT", 1, 16, 0, 17, 0),
        )
        val blocks = listOf(
            blk("b-personal", "Stretch", "area-health", 1, 7, 30, 8, 0),
            blk("b-proj-a", "SECRET_PROJ_A_BLOCK", "proj-a", 1, 9, 30, 11, 0),
            blk("b-archived", "Archived note", "proj-old", 1, 18, 0, 18, 30),
        )

        val day = buildDaySchedule(
            date = today, events = events, blocks = blocks,
            space = SpaceSelection.Personal, useKeyMode = false,
            keyCalendarIds = emptySet(), calendarSpaceMap = calSpaces,
            paraItems = paraItems, calendarPermissionGranted = true, zone = BangkokZone,
        )
        val rendered = day.toString()
        assertFalse(rendered.contains("SECRET_PROJ_A_EVENT"))
        assertFalse(rendered.contains("SECRET_PROJ_A_ALLDAY"))
        assertFalse(rendered.contains("SECRET_PROJ_A_BLOCK"))
        assertFalse(rendered.contains("SECRET_PROJ_B_EVENT"))
        assertEquals(2, day.projectStrips.size)
        assertEquals("Project A \u00B7 09:00\u201311:00", day.projectStrips[0].gridLabel(BangkokZone))
        assertEquals("Project B \u00B7 16:00\u201317:00", day.projectStrips[1].gridLabel(BangkokZone))
        assertEquals(
            listOf("Stretch", "Dentist", "Archived note"),
            day.timedItems.map {
                when (it) {
                    is com.fromsukong.everything.domain.DayTimelineItem.EventItem -> it.event.title
                    is com.fromsukong.everything.domain.DayTimelineItem.BlockItem -> it.block.title
                }
            },
        )

        val agenda = buildAgendaDays(
            events = events, blocks = blocks, today = today, days = 7,
            space = SpaceSelection.Personal, useKeyMode = false,
            keyCalendarIds = emptySet(), calendarSpaceMap = calSpaces,
            paraItems = paraItems, calendarPermissionGranted = true, zone = BangkokZone,
        )
        val agendaDump = agenda.toString()
        assertFalse(agendaDump.contains("SECRET_PROJ"))
        assertTrue(agenda[0].rows.any { it is AgendaRow.StripRow && it.timeLabel == "09:00" && it.strip.rowLabel() == "Project A time" })

        val now = ZonedDateTime.of(2027, 1, 1, 8, 30, 0, 0, BangkokZone).toInstant()
        val headline = computeTodayHeadlineFromIntervals(todayIntervalsFromSchedule(day), now, BangkokZone)
        assertEquals("Free until 09:00", headline.title)
        assertEquals("30m \u00B7 then Project A time", headline.subtitle)

        val duringStrip = ZonedDateTime.of(2027, 1, 1, 9, 45, 0, 0, BangkokZone).toInstant()
        val activeHeadline = computeTodayHeadlineFromIntervals(todayIntervalsFromSchedule(day), duringStrip, BangkokZone)
        assertEquals("In Project A time until 11:00", activeHeadline.title)
        assertFalse(remainingTodayRows(day, now, BangkokZone).toString().contains("SECRET_PROJ"))
    }

    @Test
    fun agendaShowsAllBlocksTodayAndOnlyNonRepeatingOnLaterDays() {
        val blocks = listOf(
            blk("rep-today", "Daily walk", null, 1, 7, 0, 7, 30, repeat = "daily"),
            blk("rep-tom", "Daily walk", null, 2, 7, 0, 7, 30, repeat = "daily"),
            blk("once-tom", "Errand", null, 2, 14, 0, 15, 0, repeat = null),
        )
        val agenda = buildAgendaDays(
            events = emptyList(), blocks = blocks, today = today, days = 7,
            space = SpaceSelection.All, useKeyMode = true,
            keyCalendarIds = emptySet(), calendarSpaceMap = emptyMap(),
            paraItems = paraItems, calendarPermissionGranted = false, zone = BangkokZone,
        )
        assertEquals(listOf("TODAY", "SAT 2"), agenda.map { it.label })
        assertEquals(listOf("Daily walk"), agenda[0].rows.map { (it as AgendaRow.BlockRow).block.title })
        assertEquals(listOf("Errand"), agenda[1].rows.map { (it as AgendaRow.BlockRow).block.title })
    }

    @Test
    fun projectSpaceShowsOnlyThatProjectAndAllShowsEverything() {
        val calSpaces = mapOf(2L to "proj-a", 3L to "proj-b")
        val events = listOf(
            ev(1, 1, "Personal", 1, 8, 0, 9, 0),
            ev(2, 2, "Project A meeting", 1, 9, 0, 10, 0),
            ev(3, 3, "Project B meeting", 1, 10, 0, 11, 0),
        )
        val blocks = listOf(
            blk("b-a", "Project A build", "proj-a", 1, 11, 0, 12, 0),
            blk("b-b", "Project B build", "proj-b", 1, 12, 0, 13, 0),
        )

        val projA = buildDaySchedule(
            date = today, events = events, blocks = blocks,
            space = SpaceSelection.Project("proj-a"), useKeyMode = true,
            keyCalendarIds = setOf(1L), calendarSpaceMap = calSpaces,
            paraItems = paraItems, calendarPermissionGranted = true, zone = BangkokZone,
        )
        assertEquals(2, projA.timedItems.size)
        assertTrue(projA.projectStrips.isEmpty())

        val allKey = buildDaySchedule(
            date = today, events = events, blocks = blocks,
            space = SpaceSelection.All, useKeyMode = true,
            keyCalendarIds = setOf(1L), calendarSpaceMap = calSpaces,
            paraItems = paraItems, calendarPermissionGranted = true, zone = BangkokZone,
        )
        assertEquals(3, allKey.timedItems.size) // 1 key event + 2 blocks
        assertTrue(allKey.projectStrips.isEmpty())
    }
}
