package com.fromsukong.everything.ui

import com.fromsukong.everything.data.EverythingApi
import com.fromsukong.everything.data.HttpStatusException
import com.fromsukong.everything.data.PlanBlockDto
import com.fromsukong.everything.data.ServerConfig
import com.fromsukong.everything.domain.BlockDateRange
import com.fromsukong.everything.domain.computeOutOfWindowBlockRange
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap

/**
 * In-memory cache for block ranges fetched on demand outside the persisted `today-7..today+28`
 * snapshot window. Never writes out-of-window blocks to Room.
 */
class BlockWindowLoader {
    private val fetchedRanges = ConcurrentHashMap<BlockDateRange, List<PlanBlockDto>>()
    private val inFlightRanges = ConcurrentHashMap.newKeySet<BlockDateRange>()

    fun snapshot(): Map<BlockDateRange, List<PlanBlockDto>> = fetchedRanges.toMap()

    fun needsFetch(date: LocalDate, today: LocalDate): Boolean {
        val (from, to) = blockWindowRange(today)
        if (BlockDateRange(from, to).contains(date)) return false
        return fetchedRanges.keys.none { it.contains(date) }
    }

    suspend fun fetchIfNeeded(
        date: LocalDate,
        today: LocalDate,
        config: ServerConfig,
        api: EverythingApi,
    ): Boolean {
        if (!config.isConfigured || !needsFetch(date, today)) return false
        val (from, to) = blockWindowRange(today)
        val range = computeOutOfWindowBlockRange(date, from, to)
        if (!inFlightRanges.add(range)) return false
        return try {
            fetchAndStore(range, config, api)
        } finally {
            inFlightRanges.remove(range)
        }
    }

    suspend fun refreshForDateIfOutsideWindow(
        date: LocalDate,
        today: LocalDate,
        config: ServerConfig,
        api: EverythingApi,
    ): Boolean {
        if (!config.isConfigured) return false
        val (from, to) = blockWindowRange(today)
        if (BlockDateRange(from, to).contains(date)) return false
        val range = fetchedRanges.keys.firstOrNull { it.contains(date) }
            ?: computeOutOfWindowBlockRange(date, from, to)
        if (!inFlightRanges.add(range)) return false
        return try {
            fetchAndStore(range, config, api)
        } finally {
            inFlightRanges.remove(range)
        }
    }

    private suspend fun fetchAndStore(
        range: BlockDateRange,
        config: ServerConfig,
        api: EverythingApi,
    ): Boolean {
        var updated = false
        api.listBlocks(config, from = range.from.toString(), to = range.to.toString())
            .onSuccess { res ->
                fetchedRanges[range] = res.blocks
                updated = true
            }
            .onFailure { err ->
                if (err is HttpStatusException && (err.code == 403 || err.code == 404)) {
                    fetchedRanges[range] = emptyList()
                    updated = true
                }
            }
        return updated
    }
}
