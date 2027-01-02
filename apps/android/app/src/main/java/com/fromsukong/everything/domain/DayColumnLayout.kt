package com.fromsukong.everything.domain

data class PositionedTimelineItem<T>(
    val item: T,
    val startEpochMs: Long,
    val endEpochMs: Long,
    val column: Int,
    val totalColumns: Int,
)

/**
 * Splits overlapping timeline items into side-by-side columns using greedy interval packing
 * within each connected overlap cluster. Touching items (`next.start == prev.end`) do not overlap.
 */
fun <T> layoutOverlappingItems(
    items: List<T>,
    startOf: (T) -> Long,
    endOf: (T) -> Long,
): List<PositionedTimelineItem<T>> {
    if (items.isEmpty()) return emptyList()

    val valid = items
        .mapNotNull { item ->
            val start = startOf(item)
            val end = endOf(item)
            if (end <= start) null else Triple(item, start, end)
        }
        .sortedWith(
            compareBy<Triple<T, Long, Long>> { it.second }
                .thenByDescending { it.third - it.second },
        )

    if (valid.isEmpty()) return emptyList()

    val results = ArrayList<PositionedTimelineItem<T>>(valid.size)
    val cluster = mutableListOf<Triple<T, Long, Long>>()
    var clusterEnd = Long.MIN_VALUE

    fun flushCluster() {
        if (cluster.isEmpty()) return
        val columnEnds = mutableListOf<Long>()
        val assignments = ArrayList<Pair<Triple<T, Long, Long>, Int>>(cluster.size)
        for (entry in cluster) {
            val start = entry.second
            val end = entry.third
            val freeCol = columnEnds.indexOfFirst { it <= start }
            val col = if (freeCol >= 0) {
                columnEnds[freeCol] = end
                freeCol
            } else {
                columnEnds.add(end)
                columnEnds.lastIndex
            }
            assignments.add(entry to col)
        }
        val totalCols = columnEnds.size.coerceAtLeast(1)
        for ((entry, col) in assignments) {
            results.add(
                PositionedTimelineItem(
                    item = entry.first,
                    startEpochMs = entry.second,
                    endEpochMs = entry.third,
                    column = col,
                    totalColumns = totalCols,
                ),
            )
        }
        cluster.clear()
        clusterEnd = Long.MIN_VALUE
    }

    for (entry in valid) {
        if (cluster.isNotEmpty() && entry.second >= clusterEnd) {
            flushCluster()
        }
        cluster.add(entry)
        if (entry.third > clusterEnd) {
            clusterEnd = entry.third
        }
    }
    flushCluster()
    return results
}
