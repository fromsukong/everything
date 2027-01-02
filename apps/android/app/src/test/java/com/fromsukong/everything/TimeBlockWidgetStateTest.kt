package com.fromsukong.everything

import com.fromsukong.everything.calendar.DeviceCalendarEvent
import com.fromsukong.everything.calendar.DeviceCalendarInfo
import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.data.PlanBlockDto
import com.fromsukong.everything.widget.TimeBlockWidgetItem
import com.fromsukong.everything.widget.WIDGET_MAX_NEXT_ITEMS
import com.fromsukong.everything.widget.WidgetHeadline
import com.fromsukong.everything.widget.buildWidgetItems
import com.fromsukong.everything.widget.computeTimeBlockWidgetState
import com.fromsukong.everything.widget.defaultNewBlockStart
import com.fromsukong.everything.widget.maxVisibleNextRows
import com.fromsukong.everything.widget.widgetBoundaryDelayMs
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TimeBlockWidgetStateTest {
    private val day = LocalDate.of(2027, 1, 2)

    private fun ms(dayOfMonth: Int, hour: Int, minute: Int): Long =
        ZonedDateTime.of(2027, 1, dayOfMonth, hour, minute, 0, 0, BangkokZone).toInstant().toEpochMilli()

    private fun allDayMs(dayOfMonth: Int): Long =
        Instant.parse(String.format("2027-01-%02dT00:00:00Z", dayOfMonth)).toEpochMilli()

    private fun iso(dayOfMonth: Int, hour: Int, minute: Int): String =
        String.format("2027-01-%02dT%02d:%02d:00+07:00", dayOfMonth, hour, minute)

    @Test
    fun activeHeadlineAndNextRows() {
        val items = listOf(
            TimeBlockWidgetItem("a", "Deep writing", ms(2, 10, 0), ms(2, 12, 0), colorArgb = 0xFF3B6FE0.toInt()),
            TimeBlockWidgetItem("b", "Lunch", ms(2, 12, 30), ms(2, 13, 30), colorArgb = 0xFF2F9E6A.toInt()),
            TimeBlockWidgetItem("c", "Design review", ms(2, 14, 0), ms(2, 15, 0), colorArgb = 0xFFE0762B.toInt()),
        )
        val state = computeTimeBlockWidgetState(items, nowMs = ms(2, 11, 0), zone = BangkokZone)

        val headline = state.headline as WidgetHeadline.Active
        assertEquals("Deep writing \u00B7 until 12:00", headline.text)
        assertEquals(0xFF3B6FE0.toInt(), headline.colorArgb)
        assertEquals(listOf("12:30" to "Lunch", "14:00" to "Design review"), state.nextItems.map { it.timeLabel to it.title })
        assertEquals(ms(2, 12, 0), state.nextBoundaryEpochMs)
    }

    @Test
    fun freeUntilNextItemAndEmptyDayAndNothingLeft() {
        val items = listOf(
            TimeBlockWidgetItem("a", "Morning walk", ms(2, 7, 0), ms(2, 8, 0)),
            TimeBlockWidgetItem("b", "Planning", ms(2, 13, 30), ms(2, 14, 0)),
        )

        val free = computeTimeBlockWidgetState(items, nowMs = ms(2, 10, 0), zone = BangkokZone)
        assertEquals("Free until 13:30", free.headline.text)
        assertEquals(listOf("13:30" to "Planning"), free.nextItems.map { it.timeLabel to it.title })
        assertEquals(ms(2, 13, 30), free.nextBoundaryEpochMs)

        val done = computeTimeBlockWidgetState(items, nowMs = ms(2, 18, 0), zone = BangkokZone)
        assertEquals(WidgetHeadline.NothingLeftToday, done.headline)
        assertTrue(done.nextItems.isEmpty())
        assertEquals(ms(3, 0, 0), done.nextBoundaryEpochMs)

        val empty = computeTimeBlockWidgetState(emptyList(), nowMs = ms(2, 10, 0), zone = BangkokZone)
        assertEquals(WidgetHeadline.EmptyDay, empty.headline)
        assertTrue(empty.nextItems.isEmpty())
        assertEquals(ms(3, 0, 0), empty.nextBoundaryEpochMs)
    }

    @Test
    fun overlappingItemsPickLatestStartAsNow() {
        val outer = TimeBlockWidgetItem("outer", "Focus block", ms(2, 9, 0), ms(2, 12, 0), colorArgb = 0xFF3B6FE0.toInt())
        val inner = TimeBlockWidgetItem("inner", "Standup", ms(2, 10, 0), ms(2, 10, 30), colorArgb = 0xFFE0762B.toInt())
        val after = TimeBlockWidgetItem("after", "Reading", ms(2, 13, 0), ms(2, 14, 0))

        val duringOverlap = computeTimeBlockWidgetState(listOf(outer, inner, after), nowMs = ms(2, 10, 15), zone = BangkokZone)
        assertEquals("Standup \u00B7 until 10:30", duringOverlap.headline.text)
        assertEquals(0xFFE0762B.toInt(), duringOverlap.headline.colorArgb)
        assertEquals(listOf("Reading"), duringOverlap.nextItems.map { it.title })
        assertEquals(ms(2, 10, 30), duringOverlap.nextBoundaryEpochMs)

        // When the later-started item ends, the still-active outer block becomes "now".
        val afterInnerEnds = computeTimeBlockWidgetState(listOf(outer, inner, after), nowMs = ms(2, 10, 30), zone = BangkokZone)
        assertEquals("Focus block \u00B7 until 12:00", afterInnerEnds.headline.text)
        assertEquals(ms(2, 12, 0), afterInnerEnds.nextBoundaryEpochMs)
    }

    @Test
    fun overlappingSameStartBreaksTieByEarlierEnd() {
        val longer = TimeBlockWidgetItem("a", "Long block", ms(2, 10, 0), ms(2, 12, 0))
        val shorter = TimeBlockWidgetItem("b", "Short check", ms(2, 10, 0), ms(2, 10, 30))

        val state = computeTimeBlockWidgetState(listOf(longer, shorter), nowMs = ms(2, 10, 10), zone = BangkokZone)
        assertEquals("Short check \u00B7 until 10:30", state.headline.text)
    }

    @Test
    fun exactStartAndEndBoundariesAndBackToBack() {
        val first = TimeBlockWidgetItem("a", "Block one", ms(2, 9, 0), ms(2, 10, 0))
        val second = TimeBlockWidgetItem("b", "Block two", ms(2, 10, 0), ms(2, 11, 0))

        val atFirstStart = computeTimeBlockWidgetState(listOf(first, second), nowMs = ms(2, 9, 0), zone = BangkokZone)
        assertEquals("Block one \u00B7 until 10:00", atFirstStart.headline.text)
        assertEquals(listOf("Block two"), atFirstStart.nextItems.map { it.title })
        assertEquals(ms(2, 10, 0), atFirstStart.nextBoundaryEpochMs)

        val atHandover = computeTimeBlockWidgetState(listOf(first, second), nowMs = ms(2, 10, 0), zone = BangkokZone)
        assertEquals("Block two \u00B7 until 11:00", atHandover.headline.text)
        assertTrue(atHandover.nextItems.isEmpty())
        assertEquals(ms(2, 11, 0), atHandover.nextBoundaryEpochMs)
    }

    @Test
    fun blocksCrossingMidnightStayActiveAcrossDayBoundary() {
        val overnight = TimeBlockWidgetItem("night", "Night study", ms(2, 23, 0), ms(3, 2, 0))

        // Before start on day 2: shown as next item, free until 23:00.
        val evening = computeTimeBlockWidgetState(listOf(overnight), nowMs = ms(2, 20, 0), zone = BangkokZone)
        assertEquals("Free until 23:00", evening.headline.text)
        assertEquals(listOf("23:00" to "Night study"), evening.nextItems.map { it.timeLabel to it.title })
        assertEquals(ms(2, 23, 0), evening.nextBoundaryEpochMs)

        // Active on day 2 before midnight: next boundary is midnight so the day rollover refreshes.
        val lateNight = computeTimeBlockWidgetState(listOf(overnight), nowMs = ms(2, 23, 30), zone = BangkokZone)
        assertEquals("Night study \u00B7 until 02:00", lateNight.headline.text)
        assertTrue(lateNight.nextItems.isEmpty())
        assertEquals(ms(3, 0, 0), lateNight.nextBoundaryEpochMs)

        // Still active on day 3 after midnight: next boundary is 02:00 end time.
        val afterMidnight = computeTimeBlockWidgetState(listOf(overnight), nowMs = ms(3, 0, 30), zone = BangkokZone)
        assertEquals("Night study \u00B7 until 02:00", afterMidnight.headline.text)
        assertTrue(afterMidnight.nextItems.isEmpty())
        assertEquals(ms(3, 2, 0), afterMidnight.nextBoundaryEpochMs)

        // Finished at 02:00 on day 3.
        val ended = computeTimeBlockWidgetState(listOf(overnight), nowMs = ms(3, 2, 0), zone = BangkokZone)
        assertEquals(WidgetHeadline.NothingLeftToday, ended.headline)
        assertEquals(ms(4, 0, 0), ended.nextBoundaryEpochMs)
    }

    @Test
    fun nextItemsCappedAtFourAndSizedByHeight() {
        val items = (1..6).map { idx ->
            TimeBlockWidgetItem("i$idx", "Item $idx", ms(2, 9 + idx, 0), ms(2, 9 + idx, 30))
        }
        val state = computeTimeBlockWidgetState(items, nowMs = ms(2, 8, 0), zone = BangkokZone)
        assertEquals(WIDGET_MAX_NEXT_ITEMS, state.nextItems.size)
        assertEquals(listOf("Item 1", "Item 2", "Item 3", "Item 4"), state.nextItems.map { it.title })

        assertEquals(0, maxVisibleNextRows(80f))
        assertEquals(1, maxVisibleNextRows(100f))
        assertEquals(2, maxVisibleNextRows(128f))
        assertEquals(3, maxVisibleNextRows(150f))
        assertEquals(4, maxVisibleNextRows(180f))
    }

    @Test
    fun buildWidgetItemsFiltersAllDayDeclinedKeyCalendarsAndColorsBlocks() {
        val calendars = listOf(
            DeviceCalendarInfo(1L, "Work", "acct-a", 0xFFE0762B.toInt(), true, 700, ownerAccount = "acct-a"),
            DeviceCalendarInfo(2L, "Other", "acct-a", 0xFF8B5CD6.toInt(), true, 500, ownerAccount = "acct-a"),
        )
        val events = listOf(
            // Key calendar timed event (alpha omitted -> normalized to opaque).
            DeviceCalendarEvent(10L, 1L, "Work", 0x00E0762B, "Team sync", ms(2, 10, 0), ms(2, 10, 30)),
            // Duplicate on non-key calendar with same owner/title/time.
            DeviceCalendarEvent(11L, 2L, "Other", 0xFF8B5CD6.toInt(), "Team sync", ms(2, 10, 0), ms(2, 10, 30)),
            // Non-key calendar event -> dropped when keyCalendarIds is set.
            DeviceCalendarEvent(12L, 2L, "Other", 0xFF8B5CD6.toInt(), "Ignored event", ms(2, 11, 0), ms(2, 12, 0)),
            // All-day event -> always excluded.
            DeviceCalendarEvent(13L, 1L, "Work", 0xFFE0762B.toInt(), "Holiday", allDayMs(2), allDayMs(3), allDay = true),
            // Declined event -> excluded.
            DeviceCalendarEvent(14L, 1L, "Work", 0xFFE0762B.toInt(), "Skipped call", ms(2, 14, 0), ms(2, 14, 30), isDeclined = true),
            // Yesterday event that ends before today -> excluded.
            DeviceCalendarEvent(15L, 1L, "Work", 0xFFE0762B.toInt(), "Yesterday", ms(1, 9, 0), ms(1, 10, 0)),
            // Overnight event from yesterday into today -> included.
            DeviceCalendarEvent(16L, 1L, "Work", 0xFFE0762B.toInt(), "Late deploy", ms(1, 23, 0), ms(2, 1, 0)),
        )
        val blocks = listOf(
            PlanBlockDto(id = "b1", title = "Deep writing", paraItemId = "proj-1", startIso = iso(2, 13, 0), endIso = iso(2, 15, 0), date = "2027-01-02"),
            PlanBlockDto(id = "b2", title = "General admin", paraItemId = null, startIso = iso(2, 16, 0), endIso = iso(2, 17, 0), date = "2027-01-02"),
            PlanBlockDto(id = "b3", title = "Tomorrow block", paraItemId = null, startIso = iso(3, 9, 0), endIso = iso(3, 10, 0), date = "2027-01-03"),
        )

        val keyOnly = buildWidgetItems(
            blocks = blocks,
            events = events,
            calendars = calendars,
            keyCalendarIds = setOf(1L),
            day = day,
            zone = BangkokZone,
            colorForParaId = { 0xFF2F9E6A.toInt() },
        )
        assertEquals(
            setOf("Team sync", "Late deploy", "Deep writing", "General admin"),
            keyOnly.map { it.title }.toSet(),
        )
        assertEquals(0xFFE0762B.toInt(), keyOnly.first { it.title == "Team sync" }.colorArgb)
        assertEquals(0xFF2F9E6A.toInt(), keyOnly.first { it.title == "Deep writing" }.colorArgb)
        assertNull(keyOnly.first { it.title == "General admin" }.colorArgb)

        // When no key calendars are marked, non-key timed events are included and deduped.
        val allShown = buildWidgetItems(
            blocks = blocks,
            events = events,
            calendars = calendars,
            keyCalendarIds = emptySet(),
            day = day,
            zone = BangkokZone,
            colorForParaId = { 0xFF2F9E6A.toInt() },
        )
        assertEquals(
            setOf("Team sync", "Ignored event", "Late deploy", "Deep writing", "General admin"),
            allShown.map { it.title }.toSet(),
        )
        assertEquals(1, allShown.count { it.title == "Team sync" })
    }

    @Test
    fun boundaryDelayAndDefaultNewBlockStart() {
        assertNull(widgetBoundaryDelayMs(null, nowMs = 1_000L))
        assertEquals(61_000L, widgetBoundaryDelayMs(61_000L, nowMs = 1_000L))
        assertEquals(1_000L, widgetBoundaryDelayMs(500L, nowMs = 1_000L))

        val midDay = ZonedDateTime.of(2027, 1, 2, 10, 12, 0, 0, BangkokZone).toInstant()
        assertEquals(LocalDate.of(2027, 1, 2) to LocalTime.of(10, 30), defaultNewBlockStart(midDay, BangkokZone))

        val lateNight = ZonedDateTime.of(2027, 1, 2, 23, 45, 0, 0, BangkokZone).toInstant()
        assertEquals(LocalDate.of(2027, 1, 3) to LocalTime.of(0, 0), defaultNewBlockStart(lateNight, BangkokZone))
    }
}
