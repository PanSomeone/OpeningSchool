package com.openschedule.core.model

/**
 * Computes side-by-side column placements for overlapping timetable items within
 * a single day column, matching calendar-style concurrent interval packing.
 */
object TimetableOverlapLayout {

    data class Placement<T>(
        val item: T,
        val startPeriod: Int,
        val endPeriod: Int,
        /** Zero-based horizontal column index inside the day column. */
        val columnIndex: Int,
        /** Total equal-width sub-columns in this overlapping cluster (>= 1). */
        val columnCount: Int,
        /** Number of adjacent sub-columns this item spans without overlapping neighbors (>= 1). */
        val columnSpan: Int = 1,
    )

    private data class IndexedSpan<T>(
        val originalIndex: Int,
        val item: T,
        val start: Int,
        val end: Int,
    )

    fun <T> layout(
        items: List<T>,
        periodCount: Int,
        startPeriodOf: (T) -> Int,
        endPeriodOf: (T) -> Int,
    ): List<Placement<T>> {
        if (items.isEmpty() || periodCount <= 0) return emptyList()

        val valid = items.mapIndexedNotNull { idx, item ->
            val s = startPeriodOf(item).coerceAtLeast(1)
            val e = endPeriodOf(item).coerceAtMost(periodCount)
            if (s > e) null else IndexedSpan(idx, item, s, e)
        }
        if (valid.isEmpty()) return emptyList()

        val sorted = valid.sortedWith(
            compareBy<IndexedSpan<T>> { it.start }
                .thenByDescending { it.end }
                .thenBy { it.originalIndex },
        )

        val result = mutableListOf<Placement<T>>()
        var cluster = mutableListOf<IndexedSpan<T>>()
        var clusterMaxEnd = Int.MIN_VALUE

        fun flushCluster() {
            if (cluster.isEmpty()) return
            val columnEnd = mutableListOf<Int>()
            val assigned = mutableListOf<Pair<IndexedSpan<T>, Int>>()
            val columnMembers = mutableListOf<MutableList<IndexedSpan<T>>>()

            for (span in cluster) {
                var targetCol = -1
                for (c in columnEnd.indices) {
                    if (columnEnd[c] < span.start) {
                        targetCol = c
                        break
                    }
                }
                if (targetCol < 0) {
                    targetCol = columnEnd.size
                    columnEnd += span.end
                    columnMembers += mutableListOf(span)
                } else {
                    columnEnd[targetCol] = span.end
                    columnMembers[targetCol] += span
                }
                assigned += span to targetCol
            }

            val totalCols = columnEnd.size.coerceAtLeast(1)
            for ((span, col) in assigned) {
                var colSpan = 1
                while (col + colSpan < totalCols) {
                    val nextCol = col + colSpan
                    val blocked = columnMembers[nextCol].any { other ->
                        other.start <= span.end && span.start <= other.end
                    }
                    if (blocked) break
                    colSpan += 1
                }
                result += Placement(
                    item = span.item,
                    startPeriod = span.start,
                    endPeriod = span.end,
                    columnIndex = col,
                    columnCount = totalCols,
                    columnSpan = colSpan,
                )
            }
            cluster = mutableListOf()
            clusterMaxEnd = Int.MIN_VALUE
        }

        for (span in sorted) {
            if (cluster.isEmpty() || span.start <= clusterMaxEnd) {
                cluster += span
                if (span.end > clusterMaxEnd) clusterMaxEnd = span.end
            } else {
                flushCluster()
                cluster += span
                clusterMaxEnd = span.end
            }
        }
        flushCluster()

        return result
    }
}
