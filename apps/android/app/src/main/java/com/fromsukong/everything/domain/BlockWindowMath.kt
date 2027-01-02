package com.fromsukong.everything.domain

import com.fromsukong.everything.data.BlockPlaceDto
import com.fromsukong.everything.data.OutboxEntity
import com.fromsukong.everything.data.PlanBlockDto
import java.time.LocalDate
import java.time.temporal.ChronoUnit

const val MAX_SERVER_BLOCK_RANGE_DAYS = 62L
private const val EXTRA_WINDOW_BACK_DAYS = 30L
private const val EXTRA_WINDOW_NEAR_DAYS = 14L

data class BlockDateRange(
    val from: LocalDate,
    val to: LocalDate,
) {
    val inclusiveDays: Long
        get() = if (to.isBefore(from)) 0L else ChronoUnit.DAYS.between(from, to) + 1L

    fun contains(date: LocalDate): Boolean =
        !date.isBefore(from) && !date.isAfter(to)
}

/**
 * Computes an inclusive fetch range <= 62 days covering [date] outside `[cachedFrom, cachedTo]`,
 * biased away from the cached window so stepping day-by-day reuses the in-memory fetch.
 */
fun computeOutOfWindowBlockRange(
    date: LocalDate,
    cachedFrom: LocalDate,
    cachedTo: LocalDate,
): BlockDateRange {
    val range = when {
        date.isBefore(cachedFrom) -> {
            val from = date.minusDays(EXTRA_WINDOW_BACK_DAYS)
            val candidateTo = date.plusDays(EXTRA_WINDOW_NEAR_DAYS)
            val maxTo = cachedFrom.minusDays(1)
            val to = if (candidateTo.isBefore(maxTo)) candidateTo else maxTo
            BlockDateRange(from, to)
        }
        date.isAfter(cachedTo) -> {
            val minFrom = cachedTo.plusDays(1)
            val candidateFrom = date.minusDays(EXTRA_WINDOW_NEAR_DAYS)
            val from = if (candidateFrom.isAfter(minFrom)) candidateFrom else minFrom
            val to = date.plusDays(EXTRA_WINDOW_BACK_DAYS)
            BlockDateRange(from, to)
        }
        else -> BlockDateRange(cachedFrom, cachedTo)
    }
    return clampBlockRange(range, date)
}

private fun clampBlockRange(range: BlockDateRange, anchor: LocalDate): BlockDateRange {
    if (range.inclusiveDays in 1..MAX_SERVER_BLOCK_RANGE_DAYS) return range
    val from = anchor.minusDays(14)
    val to = from.plusDays(MAX_SERVER_BLOCK_RANGE_DAYS - 1)
    return BlockDateRange(from, to)
}

/**
 * Overlays pending offline block mutations onto both the cached window and any in-memory
 * out-of-window fetches, then deduplicates occurrences by `(id, date, startIso)`.
 */
fun mergeBlocksWithOutbox(
    cachedBlocks: List<PlanBlockDto>,
    cachedRange: BlockDateRange,
    extraRanges: Map<BlockDateRange, List<PlanBlockDto>>,
    pendingOutbox: List<OutboxEntity>,
    contactNamesById: Map<String, String> = emptyMap(),
    placesById: Map<String, BlockPlaceDto> = emptyMap(),
): List<PlanBlockDto> {
    val combined = LinkedHashMap<String, PlanBlockDto>()

    fun addAll(items: List<PlanBlockDto>) {
        for (block in items) {
            val key = "${block.id}|${block.date}|${block.startIso}"
            combined[key] = block
        }
    }

    addAll(applyPendingOutboxToBlocks(cachedBlocks, pendingOutbox, cachedRange.from, cachedRange.to, contactNamesById, placesById))
    for ((range, blocks) in extraRanges) {
        addAll(applyPendingOutboxToBlocks(blocks, pendingOutbox, range.from, range.to, contactNamesById, placesById))
    }

    return combined.values.sortedWith(compareBy<PlanBlockDto> { it.startIso }.thenBy { it.id })
}
