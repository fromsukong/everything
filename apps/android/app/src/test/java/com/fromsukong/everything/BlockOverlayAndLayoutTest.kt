package com.fromsukong.everything

import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.data.CreateBlockRequest
import com.fromsukong.everything.data.EverythingJson
import com.fromsukong.everything.data.OutboxEntity
import com.fromsukong.everything.data.OutboxKind
import com.fromsukong.everything.data.PatchBlockOutboxPayload
import com.fromsukong.everything.data.PlanBlockDto
import com.fromsukong.everything.data.RemoveBlockOutboxPayload
import com.fromsukong.everything.data.SkipBlockOutboxPayload
import com.fromsukong.everything.domain.BlockDraft
import com.fromsukong.everything.domain.BlockEditScope
import com.fromsukong.everything.domain.BlockMutation
import com.fromsukong.everything.domain.applyPendingOutboxToBlocks
import com.fromsukong.everything.domain.buildBlockRemoveMutations
import com.fromsukong.everything.domain.buildBlockSaveMutations
import com.fromsukong.everything.domain.defaultDayScrollHour
import com.fromsukong.everything.domain.expandBlockSeriesLocal
import com.fromsukong.everything.domain.layoutOverlappingItems
import com.fromsukong.everything.domain.snapMinutesToHalfHour
import com.fromsukong.everything.domain.snapToHalfHourFloor
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BlockOverlayAndLayoutTest {
    private fun d(s: String): LocalDate = LocalDate.parse(s)

    @Test
    fun expandWeekdaysWeeklyOvernightAndMidnightEdgeMatchRustRules() {
        // 2027-01-08 is Friday; 09 Sat, 10 Sun, 11 Mon, 12 Tue
        val wd = expandBlockSeriesLocal(
            id = "wd", title = "Focus", taskId = null, paraItemId = null,
            startIso = "2027-01-08T09:00:00+07:00", endIso = "2027-01-08T10:00:00+07:00",
            repeat = "weekdays", rev = 1, skippedDates = emptySet(),
            from = d("2027-01-07"), to = d("2027-01-12"),
        )
        assertEquals(listOf("2027-01-08", "2027-01-11", "2027-01-12"), wd.map { it.date })
        assertEquals("2027-01-08T09:00:00+07:00", wd[2].seriesStartIso)

        val satStart = expandBlockSeriesLocal(
            id = "sat", title = "Sat", taskId = null, paraItemId = null,
            startIso = "2027-01-09T09:00:00+07:00", endIso = "2027-01-09T10:00:00+07:00",
            repeat = "weekdays", rev = 0, skippedDates = emptySet(),
            from = d("2027-01-08"), to = d("2027-01-12"),
        )
        assertEquals(listOf("2027-01-11", "2027-01-12"), satStart.map { it.date })

        val wk = expandBlockSeriesLocal(
            id = "wk", title = "Weekly", taskId = null, paraItemId = null,
            startIso = "2027-01-04T07:00:00Z", endIso = "2027-01-04T08:30:00Z",
            repeat = "weekly", rev = 2, skippedDates = setOf("2027-01-11"),
            from = d("2027-01-01"), to = d("2027-01-25"),
        )
        assertEquals(listOf("2027-01-04", "2027-01-18", "2027-01-25"), wk.map { it.date })
        assertEquals("2027-01-25T14:00:00+07:00", wk[2].startIso)
        assertEquals("2027-01-25T15:30:00+07:00", wk[2].endIso)
        assertEquals("2027-01-04T14:00:00+07:00", wk[2].seriesStartIso)

        val ovRep = expandBlockSeriesLocal(
            id = "ov", title = "Night", taskId = null, paraItemId = null,
            startIso = "2027-01-10T22:00:00+07:00", endIso = "2027-01-11T02:00:00+07:00",
            repeat = "daily", rev = 0, skippedDates = setOf("2027-01-10"),
            from = d("2027-01-11"), to = d("2027-01-12"),
        )
        assertEquals(listOf("2027-01-11", "2027-01-12"), ovRep.map { it.date })
        assertEquals(listOf("2027-01-11", "2027-01-12"), expandBlockSeriesLocal(
            id = "ov", title = "Night", taskId = null, paraItemId = null,
            startIso = "2027-01-10T22:00:00+07:00", endIso = "2027-01-11T02:00:00+07:00",
            repeat = "daily", rev = 0, skippedDates = emptySet(),
            from = d("2027-01-12"), to = d("2027-01-12"),
        ).map { it.date })

        val midEnd = expandBlockSeriesLocal(
            id = "mid", title = "End mid", taskId = null, paraItemId = null,
            startIso = "2027-01-10T20:00:00+07:00", endIso = "2027-01-11T00:00:00+07:00",
            repeat = null, rev = 0, skippedDates = emptySet(),
            from = d("2027-01-11"), to = d("2027-01-11"),
        )
        assertTrue(midEnd.isEmpty())
    }

    @Test
    fun overlayAppliesCreatePatchSkipRemoveInOrderAndIgnoresDead() {
        val base = listOf(
            PlanBlockDto("s1", "Standup", null, null, "2027-01-04T09:00:00+07:00", "2027-01-04T09:30:00+07:00", "daily", "2027-01-04", 1, "2027-01-04T09:00:00+07:00"),
            // Jan 05 intentionally absent (skipped on server)
            PlanBlockDto("s1", "Standup", null, null, "2027-01-06T09:00:00+07:00", "2027-01-06T09:30:00+07:00", "daily", "2027-01-06", 1, "2027-01-04T09:00:00+07:00"),
        )
        val entries = listOf(
            OutboxEntity(1, "k1", OutboxKind.CREATE_BLOCK, EverythingJson.encodeToString(
                CreateBlockRequest("c1", "Deep work", null, "proj-a", "2027-01-04T10:00:00+07:00", "2027-01-04T11:00:00+07:00", "weekdays"),
            ), createdAtMs = 10),
            // Duplicate create ignored
            OutboxEntity(2, "k2", OutboxKind.CREATE_BLOCK, EverythingJson.encodeToString(
                CreateBlockRequest("c1", "Ignored", null, null, "2027-01-04T10:00:00+07:00", "2027-01-04T11:00:00+07:00", "daily"),
            ), createdAtMs = 11),
            // In-place patch preserves server-side skip on Jan 05
            OutboxEntity(3, "k3", OutboxKind.PATCH_BLOCK, EverythingJson.encodeToString(
                PatchBlockOutboxPayload(blockId = "s1", title = "Daily sync", startIso = "2027-01-04T08:30:00+07:00", endIso = "2027-01-04T09:00:00+07:00"),
            ), createdAtMs = 12),
            // Skip c1 on Jan 05
            OutboxEntity(4, "k4", OutboxKind.SKIP_BLOCK, EverythingJson.encodeToString(
                SkipBlockOutboxPayload("c1", "2027-01-05"),
            ), createdAtMs = 13),
            // Dead remove must be ignored
            OutboxEntity(5, "k5", OutboxKind.REMOVE_BLOCK, EverythingJson.encodeToString(
                RemoveBlockOutboxPayload("s1"),
            ), createdAtMs = 14, dead = true),
            // This-day override on s1 Jan 06: create one-off then skip Jan 06
            OutboxEntity(6, "k6", OutboxKind.CREATE_BLOCK, EverythingJson.encodeToString(
                CreateBlockRequest("s1-jan6", "Moved sync", null, null, "2027-01-06T15:00:00+07:00", "2027-01-06T15:30:00+07:00", null),
            ), createdAtMs = 15),
            OutboxEntity(7, "k7", OutboxKind.SKIP_BLOCK, EverythingJson.encodeToString(
                SkipBlockOutboxPayload("s1", "2027-01-06"),
            ), createdAtMs = 16),
        )
        val result = applyPendingOutboxToBlocks(base, entries, d("2027-01-04"), d("2027-01-06"))
        assertEquals(listOf("s1", "c1", "c1", "s1-jan6"), result.map { it.id })
        assertEquals("Daily sync", result[0].title)
        assertEquals("2027-01-04T08:30:00+07:00", result[0].startIso)
        assertEquals(listOf("2027-01-04", "2027-01-06"), result.filter { it.id == "c1" }.map { it.date })
        assertEquals("Moved sync", result.last().title)

        // Removing s1 clears it cleanly
        val afterRemove = applyPendingOutboxToBlocks(
            result,
            listOf(OutboxEntity(8, "k8", OutboxKind.REMOVE_BLOCK, EverythingJson.encodeToString(RemoveBlockOutboxPayload("c1")), createdAtMs = 20)),
            d("2027-01-04"),
            d("2027-01-06"),
        )
        assertTrue(afterRemove.none { it.id == "c1" })
    }

    @Test
    fun columnLayoutSplitsOverlapsAndKeepsTouchingFullWidth() {
        data class Span(val id: String, val s: Long, val e: Long)
        val spans = listOf(
            Span("touch1", 0, 60),
            Span("touch2", 60, 120),
            Span("a", 200, 320),
            Span("b", 220, 280),
            Span("c", 280, 340), // touches b, overlaps a -> reuses b's column (col 1)
            Span("zero", 400, 400),
        )
        val laidOut = layoutOverlappingItems(spans, { it.s }, { it.e }).associateBy { it.item.id }
        assertEquals(5, laidOut.size)
        assertEquals(1, laidOut["touch1"]!!.totalColumns)
        assertEquals(1, laidOut["touch2"]!!.totalColumns)
        assertEquals(0 to 2, laidOut["a"]!!.let { it.column to it.totalColumns })
        assertEquals(1 to 2, laidOut["b"]!!.let { it.column to it.totalColumns })
        assertEquals(1 to 2, laidOut["c"]!!.let { it.column to it.totalColumns })
    }

    @Test
    fun requestShapesForThisDayAndEveryTimeAndMissingSeriesStart() {
        val repeating = PlanBlockDto(
            id = "rep-1", title = "Standup", taskId = null, paraItemId = "proj-a",
            startIso = "2027-01-12T09:00:00+07:00", endIso = "2027-01-12T09:30:00+07:00",
            repeat = "daily", date = "2027-01-12", rev = 1,
            seriesStartIso = "2027-01-01T09:00:00+07:00",
        )
        val draft = BlockDraft(
            title = "Standup moved", taskId = "t-1", paraItemId = "proj-a",
            date = d("2027-01-12"), startTime = LocalTime.of(10, 30), durationMinutes = 45, repeat = "daily",
        )

        // This day edit: Create one-off FIRST, then Skip
        val thisDay = buildBlockSaveMutations(repeating, BlockEditScope.THIS_DAY, draft) { "new-uuid" }
        assertEquals(2, thisDay.size)
        val create = thisDay[0] as BlockMutation.Create
        val skip = thisDay[1] as BlockMutation.Skip
        assertNotEquals(repeating.id, create.request.id)
        assertEquals("new-uuid", create.request.id)
        assertNull(create.request.repeat)
        assertEquals("2027-01-12T10:30:00+07:00", create.request.startIso)
        assertEquals("2027-01-12T11:15:00+07:00", create.request.endIso)
        assertEquals("rep-1", skip.blockId)
        assertEquals("2027-01-12", skip.date)

        // This day remove -> Skip
        assertEquals(
            listOf(BlockMutation.Skip("rep-1", "2027-01-12")),
            buildBlockRemoveMutations(repeating, BlockEditScope.THIS_DAY),
        )

        // Every time edit -> Patch anchored to seriesStartIso date (2027-01-01)
        val everyTime = buildBlockSaveMutations(repeating, BlockEditScope.EVERY_TIME, draft)
        val patch = everyTime.single() as BlockMutation.Patch
        assertEquals("2027-01-01T10:30:00+07:00", patch.payload.startIso)
        assertEquals("2027-01-01T11:15:00+07:00", patch.payload.endIso)

        // Changing the repeat rule under Every time starts from the edited day, not the series start
        val once = buildBlockSaveMutations(repeating, BlockEditScope.EVERY_TIME, draft.copy(repeat = null))
            .single() as BlockMutation.Patch
        assertEquals("${repeating.date}T10:30:00+07:00", once.payload.startIso)

        // Missing seriesStartIso -> omit startIso and endIso on Every time patch
        val noSeriesStart = repeating.copy(seriesStartIso = null)
        val patchNoTime = buildBlockSaveMutations(noSeriesStart, BlockEditScope.EVERY_TIME, draft).single() as BlockMutation.Patch
        assertNull(patchNoTime.payload.startIso)
        assertNull(patchNoTime.payload.endIso)
        assertEquals("Standup moved", patchNoTime.payload.title)

        // Every time remove -> Remove series
        assertEquals(
            listOf(BlockMutation.Remove("rep-1")),
            buildBlockRemoveMutations(repeating, BlockEditScope.EVERY_TIME),
        )

        // Helpers
        assertEquals(LocalTime.of(14, 0), snapToHalfHourFloor(LocalTime.of(14, 29)))
        assertEquals(LocalTime.of(14, 30), snapToHalfHourFloor(LocalTime.of(14, 30)))
        assertEquals(LocalTime.of(9, 30), snapMinutesToHalfHour(9 * 60 + 47))
        val now = ZonedDateTime.of(2027, 1, 1, 11, 20, 0, 0, BangkokZone).toInstant()
        assertEquals(10, defaultDayScrollHour(d("2027-01-01"), d("2027-01-01"), now, BangkokZone))
        assertEquals(7, defaultDayScrollHour(d("2027-01-02"), d("2027-01-01"), now, BangkokZone))
    }
}
