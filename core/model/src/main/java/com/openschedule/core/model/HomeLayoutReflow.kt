package com.openschedule.core.model

/**
 * Pure grid-collision and push-down reflow math for the Home widget canvas.
 *
 * All reflows are evaluated freshly against the immutable pre-drag [HomeLayout]
 * snapshot so dragging over a widget squeezes it downward, and dragging back
 * away lets displaced widgets return cleanly to their original positions.
 */
object HomeLayoutReflow {

    /**
     * Hysteresis threshold along a single grid axis.
     * Requiring > 0.50 (default 0.62) introduces a 0.24-cell dead-zone between
     * adjacent cells so boundary jitter never causes rapid flip-flopping.
     */
    const val DEFAULT_HYSTERESIS_THRESHOLD = 0.62f

    data class Result(
        val layout: HomeLayout,
        val displacedIds: Set<String>,
        val hadCollision: Boolean,
    )

    /**
     * Resolves a discrete cell coordinate from a continuous fractional cell
     * position [floatPos], applying dead-zone hysteresis relative to [currentCell].
     */
    fun resolveHysteresisAxis(
        floatPos: Float,
        currentCell: Int,
        minCell: Int,
        maxCell: Int,
        threshold: Float = DEFAULT_HYSTERESIS_THRESHOLD,
    ): Int {
        if (maxCell <= minCell) return minCell
        var next = currentCell.coerceIn(minCell, maxCell)
        while (floatPos >= next + threshold && next < maxCell) {
            next++
        }
        while (floatPos <= next - threshold && next > minCell) {
            next--
        }
        return next.coerceIn(minCell, maxCell)
    }

    /**
     * Returns true if placing [draggedId] at ([targetRow], [targetCol]) overlaps
     * any other widget in [baseLayout].
     */
    fun collidesWithOthers(
        baseLayout: HomeLayout,
        draggedId: String,
        targetRow: Int,
        targetCol: Int,
    ): Boolean {
        val dragged = baseLayout.widgets.firstOrNull { it.id == draggedId } ?: return false
        val clampedCol = targetCol.coerceIn(0, HomeLayout.COLUMNS - dragged.colSpan)
        val clampedRow = targetRow.coerceIn(0, HomeLayout.MAX_ROWS - dragged.rowSpan)
        val placed = dragged.copy(row = clampedRow, col = clampedCol)
        return baseLayout.widgets.any { other ->
            other.id != draggedId && widgetsOverlap(placed, other)
        }
    }

    /**
     * Moves [draggedId] to ([targetRow], [targetCol]) and pushes any colliding
     * widgets downward in a top-to-bottom cascade, automatically expanding
     * `layout.rows` up to [HomeLayout.MAX_ROWS] when needed.
     *
     * Falls back to a clean 1-to-1 swap with the vacated origin cell only if
     * pushing down would exceed [HomeLayout.MAX_ROWS]. Returns `null` if no
     * valid non-overlapping placement exists.
     */
    fun reflowWithPushDown(
        baseLayout: HomeLayout,
        draggedId: String,
        targetRow: Int,
        targetCol: Int,
    ): Result? {
        val dragged = baseLayout.widgets.firstOrNull { it.id == draggedId } ?: return null
        val clampedCol = targetCol.coerceIn(0, HomeLayout.COLUMNS - dragged.colSpan)
        val clampedRow = targetRow.coerceIn(0, HomeLayout.MAX_ROWS - dragged.rowSpan)
        if (clampedRow == dragged.row && clampedCol == dragged.col) {
            return Result(
                layout = baseLayout,
                displacedIds = emptySet(),
                hadCollision = false,
            )
        }

        val placedDragged = dragged.copy(row = clampedRow, col = clampedCol)
        val originalPositions = baseLayout.widgets.associate { it.id to (it.row to it.col) }
        val mutable = baseLayout.widgets
            .map { if (it.id == draggedId) placedDragged else it }
            .toMutableList()

        var hadCollision = false
        val maxIterations = mutable.size * HomeLayout.MAX_ROWS * 2 + 16
        var iter = 0
        while (iter++ < maxIterations) {
            var changed = false

            // Step 1: push any widget colliding with the dragged widget directly below it.
            for (i in mutable.indices) {
                val widget = mutable[i]
                if (widget.id == draggedId) continue
                if (widgetsOverlap(placedDragged, widget)) {
                    hadCollision = true
                    val pushedRow = placedDragged.row + placedDragged.rowSpan
                    if (pushedRow + widget.rowSpan > HomeLayout.MAX_ROWS) {
                        return fallbackSwap(baseLayout, dragged, clampedRow, clampedCol)
                    }
                    if (widget.row != pushedRow) {
                        mutable[i] = widget.copy(row = pushedRow)
                        changed = true
                    }
                }
            }
            if (changed) continue

            // Step 2: cascade collisions among non-dragged widgets top-to-bottom,
            // preserving original vertical ordering when two widgets land on the same row.
            val order = mutable.indices
                .filter { mutable[it].id != draggedId }
                .sortedWith(
                    compareBy<Int>(
                        { mutable[it].row },
                        { originalPositions[mutable[it].id]?.first ?: mutable[it].row },
                        { mutable[it].col },
                    ),
                )

            outer@ for (aPos in order.indices) {
                val aIdx = order[aPos]
                val a = mutable[aIdx]
                for (bPos in (aPos + 1) until order.size) {
                    val bIdx = order[bPos]
                    val b = mutable[bIdx]
                    if (widgetsOverlap(a, b)) {
                        val pushedRow = a.row + a.rowSpan
                        if (pushedRow + b.rowSpan > HomeLayout.MAX_ROWS) {
                            return fallbackSwap(baseLayout, dragged, clampedRow, clampedCol)
                        }
                        mutable[bIdx] = b.copy(row = pushedRow)
                        changed = true
                        break@outer
                    }
                }
            }
            if (!changed) break
        }

        if (hasAnyOverlap(mutable)) {
            return fallbackSwap(baseLayout, dragged, clampedRow, clampedCol)
        }
        val maxBottom = mutable.maxOfOrNull { it.row + it.rowSpan } ?: HomeLayout.MIN_ROWS
        if (maxBottom > HomeLayout.MAX_ROWS) {
            return fallbackSwap(baseLayout, dragged, clampedRow, clampedCol)
        }

        val neededRows = maxOf(baseLayout.rows, maxBottom)
            .coerceIn(HomeLayout.MIN_ROWS, HomeLayout.MAX_ROWS)

        val displacedIds = mutable
            .filter { it.id != draggedId && (it.row to it.col) != originalPositions[it.id] }
            .map { it.id }
            .toSet()

        return Result(
            layout = HomeLayout(rows = neededRows, widgets = mutable),
            displacedIds = displacedIds,
            hadCollision = hadCollision,
        )
    }

    private fun fallbackSwap(
        baseLayout: HomeLayout,
        dragged: HomeWidgetPlacement,
        targetRow: Int,
        targetCol: Int,
    ): Result? {
        val placedDragged = dragged.copy(row = targetRow, col = targetCol)
        val colliding = baseLayout.widgets.filter { other ->
            other.id != dragged.id && widgetsOverlap(placedDragged, other)
        }
        if (colliding.size != 1) return null
        val other = colliding.single()
        val swappedOther = other.copy(row = dragged.row, col = dragged.col)
        if (swappedOther.col + swappedOther.colSpan > HomeLayout.COLUMNS ||
            swappedOther.row + swappedOther.rowSpan > HomeLayout.MAX_ROWS
        ) {
            return null
        }
        val next = baseLayout.widgets.map { item ->
            when (item.id) {
                dragged.id -> placedDragged
                other.id -> swappedOther
                else -> item
            }
        }
        if (hasAnyOverlap(next)) return null
        val maxBottom = next.maxOfOrNull { it.row + it.rowSpan } ?: HomeLayout.MIN_ROWS
        if (maxBottom > HomeLayout.MAX_ROWS) return null
        val neededRows = maxOf(baseLayout.rows, maxBottom)
            .coerceIn(HomeLayout.MIN_ROWS, HomeLayout.MAX_ROWS)
        return Result(
            layout = HomeLayout(rows = neededRows, widgets = next),
            displacedIds = setOf(other.id),
            hadCollision = true,
        )
    }

    internal fun widgetsOverlap(a: HomeWidgetPlacement, b: HomeWidgetPlacement): Boolean {
        val rowOverlap = a.row < b.row + b.rowSpan && b.row < a.row + a.rowSpan
        val colOverlap = a.col < b.col + b.colSpan && b.col < a.col + a.colSpan
        return rowOverlap && colOverlap
    }

    internal fun hasAnyOverlap(widgets: List<HomeWidgetPlacement>): Boolean {
        for (i in widgets.indices) {
            for (j in (i + 1) until widgets.size) {
                if (widgetsOverlap(widgets[i], widgets[j])) return true
            }
        }
        return false
    }
}
