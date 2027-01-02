package com.fromsukong.everything

import com.fromsukong.everything.data.PlanBlockDto
import com.fromsukong.everything.domain.BlockEditScope
import com.fromsukong.everything.domain.BlockMutation
import com.fromsukong.everything.domain.DragTimeRange
import com.fromsukong.everything.domain.buildBlockDragDraft
import com.fromsukong.everything.domain.buildBlockSaveMutations
import com.fromsukong.everything.domain.computeDraggedBlockRange
import com.fromsukong.everything.domain.computeResizedBlockRange
import com.fromsukong.everything.domain.formatMinuteLabel
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BlockDragMathTest {
    private val hourPx = 120f // 2 px per minute, 30 px per 15 min

    @Test
    fun dragSnapsToQuarterHourAndPreservesDuration() {
        // 09:00-10:00 (540..600), drag down by +22 min (44 px) -> snaps to +15 min (09:15-10:15)
        val downSmall = computeDraggedBlockRange(540, 600, 44f, hourPx)
        assertEquals(DragTimeRange(555, 615), downSmall)
        assertEquals("09:15\u201310:15", downSmall.formatLabel())

        // Drag down by +24 min (48 px) -> snaps to +30 min (09:30-10:30)
        val downSnap = computeDraggedBlockRange(540, 600, 48f, hourPx)
        assertEquals(DragTimeRange(570, 630), downSnap)

        // Drag up by -38 min (-76 px) -> snaps to -45 min (08:15-09:15)
        val up = computeDraggedBlockRange(540, 600, -76f, hourPx)
        assertEquals(DragTimeRange(495, 555), up)
    }

    @Test
    fun dragClampsInsideDayBounds() {
        val clampTop = computeDraggedBlockRange(30, 90, -200f, hourPx)
        assertEquals(DragTimeRange(0, 60), clampTop)

        val clampBottom = computeDraggedBlockRange(22 * 60, 23 * 60 + 30, 300f, hourPx)
        assertEquals(DragTimeRange(22 * 60 + 30, 24 * 60), clampBottom)
        assertEquals("22:30\u201324:00", clampBottom.formatLabel())
        assertEquals("24:00", formatMinuteLabel(24 * 60))
    }

    @Test
    fun resizeSnapsEnforcesMin15AndClampsAtMidnight() {
        // 10:00-11:00 resized down by +20 min -> 10:00-11:15
        val grown = computeResizedBlockRange(600, 660, 40f, hourPx)
        assertEquals(DragTimeRange(600, 675), grown)

        // Shrunk far above start -> minimum 15 min
        val minSize = computeResizedBlockRange(600, 660, -400f, hourPx)
        assertEquals(DragTimeRange(600, 615), minSize)
        assertEquals(15, minSize.durationMinutes)

        // Grown far past midnight -> clamped to 24:00
        val maxEnd = computeResizedBlockRange(23 * 60, 23 * 60 + 30, 400f, hourPx)
        assertEquals(DragTimeRange(23 * 60, 24 * 60), maxEnd)

        // Invalid hourHeightPx guard
        assertEquals(DragTimeRange(600, 660), computeDraggedBlockRange(600, 660, 100f, 0f))
        assertEquals(DragTimeRange(600, 660), computeResizedBlockRange(600, 660, 100f, 0f))
    }

    @Test
    fun dragDraftReusesThisDayForRepeatingAndPatchForOneOff() {
        val date = LocalDate.of(2027, 1, 10)
        val range = DragTimeRange(615, 705) // 10:15-11:45

        val repeating = PlanBlockDto(
            id = "rep-1",
            title = "Writing",
            taskId = "t-1",
            paraItemId = "proj-a",
            startIso = "2027-01-10T09:00:00+07:00",
            endIso = "2027-01-10T10:00:00+07:00",
            repeat = "weekdays",
            date = "2027-01-10",
            seriesStartIso = "2027-01-01T09:00:00+07:00",
        )
        val repMuts = buildBlockSaveMutations(
            existing = repeating,
            scope = BlockEditScope.THIS_DAY,
            draft = buildBlockDragDraft(repeating, date, range),
            newId = { "new-occ" },
        )
        assertEquals(2, repMuts.size)
        val create = repMuts[0] as BlockMutation.Create
        assertEquals("new-occ", create.request.id)
        assertEquals("2027-01-10T10:15:00+07:00", create.request.startIso)
        assertEquals("2027-01-10T11:45:00+07:00", create.request.endIso)
        assertEquals(null, create.request.repeat)
        val skip = repMuts[1] as BlockMutation.Skip
        assertEquals("rep-1", skip.blockId)
        assertEquals("2027-01-10", skip.date)

        val oneOff = repeating.copy(id = "one-1", repeat = null, seriesStartIso = repeating.startIso)
        val oneMuts = buildBlockSaveMutations(
            existing = oneOff,
            scope = BlockEditScope.THIS_DAY,
            draft = buildBlockDragDraft(oneOff, date, range),
        )
        assertTrue(oneMuts.single() is BlockMutation.Patch)
        val patch = (oneMuts.single() as BlockMutation.Patch).payload
        assertEquals("one-1", patch.blockId)
        assertEquals("2027-01-10T10:15:00+07:00", patch.startIso)
        assertEquals("2027-01-10T11:45:00+07:00", patch.endIso)
    }
}
