package com.fromsukong.everything

import com.fromsukong.everything.calendar.DeviceCalendarEvent
import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.data.ParaItemDto
import com.fromsukong.everything.data.PlanBlockDto
import com.fromsukong.everything.domain.buildDaySchedule
import java.time.LocalDate
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TimeScheduleRulesTest {
    private val today = LocalDate.of(2027, 1, 1)

    private val paraItems = listOf(
        ParaItemDto(id = "proj-a", title = "Project A", type = "project", status = "active", updatedAt = "2027-01-01T00:00:00Z"),
        ParaItemDto(id = "proj-b", title = "Project B", type = "project", status = "active", updatedAt = "2027-01-01T00:00:00Z"),
    )

    private fun ms(day: Int, hour: Int, min: Int): Long =
        ZonedDateTime.of(2027, 1, day, hour, min, 0, 0, BangkokZone).toInstant().toEpochMilli()

    private fun ev(id: Long, calId: Long, title: String, day: Int, sh: Int, sm: Int, eh: Int, em: Int) =
        DeviceCalendarEvent(id, calId, "Cal $calId", 0xFF3B6FE0.toInt(), title, ms(day, sh, sm), ms(day, eh, em))

    private fun blk(id: String, title: String, paraId: String?, day: Int, sh: Int, sm: Int, eh: Int, em: Int) =
        PlanBlockDto(
            id = id,
            title = title,
            paraItemId = paraId,
            startIso = String.format("2027-01-%02dT%02d:%02d:00+07:00", day, sh, sm),
            endIso = String.format("2027-01-%02dT%02d:%02d:00+07:00", day, eh, em),
            date = String.format("2027-01-%02d", day),
        )

    @Test
    fun dayScheduleShowsAllEventsAndAllBlocksWithNoSpaceFiltering() {
        val events = listOf(
            ev(1, 1, "Personal", 1, 8, 0, 9, 0),
            ev(2, 2, "Project A meeting", 1, 9, 0, 10, 0),
            ev(3, 3, "Project B meeting", 1, 10, 0, 11, 0),
        )
        val blocks = listOf(
            blk("b-a", "Project A build", "proj-a", 1, 11, 0, 12, 0),
            blk("b-b", "Project B build", "proj-b", 1, 12, 0, 13, 0),
        )

        val all = buildDaySchedule(
            date = today,
            events = events,
            blocks = blocks,
            paraItems = paraItems,
            calendarPermissionGranted = true,
            zone = BangkokZone,
        )
        assertEquals(5, all.timedItems.size)
        assertTrue(all.projectStrips.isEmpty())

        val withoutPermission = buildDaySchedule(
            date = today,
            events = events,
            blocks = blocks,
            paraItems = paraItems,
            calendarPermissionGranted = false,
            zone = BangkokZone,
        )
        assertEquals(2, withoutPermission.timedItems.size)
    }
}
