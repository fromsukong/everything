package com.fromsukong.everything.domain

import com.fromsukong.everything.data.PlanBlockDto
import java.time.LocalDate
import java.time.LocalTime
import java.util.Locale
import kotlin.math.roundToInt

const val BLOCK_SNAP_MINUTES = 15
const val MIN_BLOCK_DURATION_MINUTES = 15
const val DAY_TOTAL_MINUTES = 24 * 60

data class DragTimeRange(
    val startMinute: Int,
    val endMinute: Int,
) {
    val durationMinutes: Int get() = (endMinute - startMinute).coerceAtLeast(MIN_BLOCK_DURATION_MINUTES)

    val startTime: LocalTime
        get() {
            val clamped = startMinute.coerceIn(0, DAY_TOTAL_MINUTES - 1)
            return LocalTime.of(clamped / 60, clamped % 60)
        }

    fun formatLabel(): String = "${formatMinuteLabel(startMinute)}\u2013${formatMinuteLabel(endMinute)}"
}

fun formatMinuteLabel(totalMinutes: Int): String {
    val clamped = totalMinutes.coerceIn(0, DAY_TOTAL_MINUTES)
    return if (clamped == DAY_TOTAL_MINUTES) {
        "24:00"
    } else {
        String.format(Locale.US, "%02d:%02d", clamped / 60, clamped % 60)
    }
}

fun snapMinuteToQuarter(minute: Float): Int =
    (minute / BLOCK_SNAP_MINUTES).roundToInt() * BLOCK_SNAP_MINUTES

/**
 * Computes the snapped [DragTimeRange] while dragging a block vertically on the day grid.
 * Preserves the block duration (minimum 15 min) and clamps strictly inside `[0, 1440]`.
 */
fun computeDraggedBlockRange(
    originalStartMin: Int,
    originalEndMin: Int,
    deltaY: Float,
    hourHeightPx: Float,
): DragTimeRange {
    val clampedStart = originalStartMin.coerceIn(0, DAY_TOTAL_MINUTES - MIN_BLOCK_DURATION_MINUTES)
    val duration = (originalEndMin - originalStartMin).coerceIn(MIN_BLOCK_DURATION_MINUTES, DAY_TOTAL_MINUTES)
    if (hourHeightPx <= 0f) {
        val safeEnd = (clampedStart + duration).coerceAtMost(DAY_TOTAL_MINUTES)
        val safeStart = (safeEnd - duration).coerceAtLeast(0)
        return DragTimeRange(safeStart, safeEnd)
    }
    val deltaMinutes = (deltaY / hourHeightPx) * 60f
    val maxStart = (DAY_TOTAL_MINUTES - duration).coerceAtLeast(0)
    val snappedStart = snapMinuteToQuarter(clampedStart + deltaMinutes).coerceIn(0, maxStart)
    return DragTimeRange(snappedStart, snappedStart + duration)
}

/**
 * Computes the snapped [DragTimeRange] while dragging a block's bottom resize handle.
 * Keeps start fixed, enforces a 15-minute minimum, and clamps the end to `1440` (24:00).
 */
fun computeResizedBlockRange(
    originalStartMin: Int,
    originalEndMin: Int,
    deltaY: Float,
    hourHeightPx: Float,
): DragTimeRange {
    val start = originalStartMin.coerceIn(0, DAY_TOTAL_MINUTES - MIN_BLOCK_DURATION_MINUTES)
    val minEnd = (start + MIN_BLOCK_DURATION_MINUTES).coerceAtMost(DAY_TOTAL_MINUTES)
    val safeOriginalEnd = originalEndMin.coerceIn(minEnd, DAY_TOTAL_MINUTES)
    if (hourHeightPx <= 0f) {
        return DragTimeRange(start, safeOriginalEnd)
    }
    val deltaMinutes = (deltaY / hourHeightPx) * 60f
    val snappedEnd = snapMinuteToQuarter(safeOriginalEnd + deltaMinutes).coerceIn(minEnd, DAY_TOTAL_MINUTES)
    return DragTimeRange(start, snappedEnd)
}

fun buildBlockDragDraft(
    block: PlanBlockDto,
    date: LocalDate,
    range: DragTimeRange,
): BlockDraft = BlockDraft(
    title = block.title,
    taskId = block.taskId,
    paraItemId = block.paraItemId,
    date = date,
    startTime = range.startTime,
    durationMinutes = range.durationMinutes,
    repeat = block.repeat,
    contactIds = block.people.map { it.contactId },
)
