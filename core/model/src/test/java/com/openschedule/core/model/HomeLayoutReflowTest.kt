package com.openschedule.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeLayoutReflowTest {

    @Test
    fun hysteresisPreventsBoundaryOscillation() {
        // Must cross 0.62 to move from 0 to 1
        assertEquals(0, HomeLayoutReflow.resolveHysteresisAxis(0.55f, currentCell = 0, minCell = 0, maxCell = 3))
        assertEquals(0, HomeLayoutReflow.resolveHysteresisAxis(0.61f, currentCell = 0, minCell = 0, maxCell = 3))
        assertEquals(1, HomeLayoutReflow.resolveHysteresisAxis(0.63f, currentCell = 0, minCell = 0, maxCell = 3))

        // Once in cell 1, slight pullback into [0.39, 0.61] stays in cell 1
        assertEquals(1, HomeLayoutReflow.resolveHysteresisAxis(0.50f, currentCell = 1, minCell = 0, maxCell = 3))
        assertEquals(1, HomeLayoutReflow.resolveHysteresisAxis(0.39f, currentCell = 1, minCell = 0, maxCell = 3))
        assertEquals(0, HomeLayoutReflow.resolveHysteresisAxis(0.37f, currentCell = 1, minCell = 0, maxCell = 3))
    }

    @Test
    fun dragOntoSingleWidgetPushesDownAndCascades() {
        val base = HomeLayout(
            rows = 4,
            widgets = listOf(
                HomeWidgetPlacement(id = "a", type = "today", row = 0, col = 0),
                HomeWidgetPlacement(id = "b", type = "hotwater", row = 1, col = 0),
                HomeWidgetPlacement(id = "c", type = "scores", row = 2, col = 0),
                HomeWidgetPlacement(id = "d", type = "date", row = 3, col = 0),
                HomeWidgetPlacement(id = "side", type = "folder", row = 1, col = 1),
            ),
        )

        val result = HomeLayoutReflow.reflowWithPushDown(base, draggedId = "a", targetRow = 1, targetCol = 0)
        assertNotNull(result)
        result!!

        assertTrue(result.hadCollision)
        assertEquals(setOf("b", "c", "d"), result.displacedIds)
        assertEquals(5, result.layout.rows)

        val byId = result.layout.widgets.associateBy { it.id }
        assertEquals(1 to 0, byId["a"]!!.let { it.row to it.col })
        assertEquals(2 to 0, byId["b"]!!.let { it.row to it.col })
        assertEquals(3 to 0, byId["c"]!!.let { it.row to it.col })
        assertEquals(4 to 0, byId["d"]!!.let { it.row to it.col })
        // Other column stays untouched
        assertEquals(1 to 1, byId["side"]!!.let { it.row to it.col })
        assertFalse(HomeLayoutReflow.hasAnyOverlap(result.layout.widgets))
    }

    @Test
    fun dragSmallWidgetOntoWideWidgetPushesWideWidgetAndRowBelowDown() {
        val base = HomeLayout(
            rows = 4,
            widgets = listOf(
                HomeWidgetPlacement(id = "weather", type = "weather", row = 0, col = 0, colSpan = 2),
                HomeWidgetPlacement(id = "today", type = "today", row = 1, col = 0),
                HomeWidgetPlacement(id = "hotwater", type = "hotwater", row = 1, col = 1),
                HomeWidgetPlacement(id = "scores", type = "scores", row = 2, col = 0),
            ),
        )

        val result = HomeLayoutReflow.reflowWithPushDown(base, draggedId = "scores", targetRow = 0, targetCol = 1)
        assertNotNull(result)
        result!!

        assertTrue(result.hadCollision)
        val byId = result.layout.widgets.associateBy { it.id }
        assertEquals(0 to 1, byId["scores"]!!.let { it.row to it.col })
        assertEquals(1 to 0, byId["weather"]!!.let { it.row to it.col })
        assertEquals(2 to 0, byId["today"]!!.let { it.row to it.col })
        assertEquals(2 to 1, byId["hotwater"]!!.let { it.row to it.col })
        assertFalse(HomeLayoutReflow.hasAnyOverlap(result.layout.widgets))
    }

    @Test
    fun dragTallWidgetPreservesRelativeOrderOfDisplacedWidgets() {
        val base = HomeLayout(
            rows = 4,
            widgets = listOf(
                HomeWidgetPlacement(id = "b", type = "today", row = 0, col = 0),
                HomeWidgetPlacement(id = "c", type = "hotwater", row = 1, col = 0),
                HomeWidgetPlacement(id = "tall", type = "scores", row = 0, col = 1, rowSpan = 2),
            ),
        )

        val result = HomeLayoutReflow.reflowWithPushDown(base, draggedId = "tall", targetRow = 0, targetCol = 0)
        assertNotNull(result)
        result!!

        val byId = result.layout.widgets.associateBy { it.id }
        assertEquals(0 to 0, byId["tall"]!!.let { it.row to it.col })
        assertEquals(2 to 0, byId["b"]!!.let { it.row to it.col })
        assertEquals(3 to 0, byId["c"]!!.let { it.row to it.col })
        assertFalse(HomeLayoutReflow.hasAnyOverlap(result.layout.widgets))
    }

    @Test
    fun dragOntoEmptyCellHasNoCollision() {
        val base = HomeLayout(
            rows = 4,
            widgets = listOf(
                HomeWidgetPlacement(id = "a", type = "today", row = 0, col = 0),
                HomeWidgetPlacement(id = "b", type = "hotwater", row = 1, col = 0),
            ),
        )

        val result = HomeLayoutReflow.reflowWithPushDown(base, draggedId = "a", targetRow = 0, targetCol = 1)
        assertNotNull(result)
        result!!

        assertFalse(result.hadCollision)
        assertTrue(result.displacedIds.isEmpty())
        assertEquals(0 to 1, result.layout.widgets.first { it.id == "a" }.let { it.row to it.col })
    }

    @Test
    fun fullMaxRowsColumnFallsBackToSwapOrRejects() {
        val widgets = (0 until HomeLayout.MAX_ROWS).map { r ->
            HomeWidgetPlacement(id = "w$r", type = "folder", row = r, col = 0)
        }
        val base = HomeLayout(rows = HomeLayout.MAX_ROWS, widgets = widgets)

        // Same-size 1x1 widget in a completely full MAX_ROWS column falls back cleanly to swap
        val swapped = HomeLayoutReflow.reflowWithPushDown(base, draggedId = "w0", targetRow = HomeLayout.MAX_ROWS - 1, targetCol = 0)
        assertNotNull(swapped)
        val byId = swapped!!.layout.widgets.associateBy { it.id }
        assertEquals(HomeLayout.MAX_ROWS - 1, byId["w0"]!!.row)
        assertEquals(0, byId["w${HomeLayout.MAX_ROWS - 1}"]!!.row)
        assertFalse(HomeLayoutReflow.hasAnyOverlap(swapped.layout.widgets))

        // Dragging a 2x1 widget from the bottom row to row 0 in a full grid cascades rows 0..10 into 1..11 cleanly!
        val fullBothCols = (0 until HomeLayout.MAX_ROWS - 1).flatMap { r ->
            listOf(
                HomeWidgetPlacement(id = "l$r", type = "folder", row = r, col = 0),
                HomeWidgetPlacement(id = "r$r", type = "folder", row = r, col = 1),
            )
        } + HomeWidgetPlacement(id = "wide", type = "weather", row = HomeLayout.MAX_ROWS - 1, col = 0, colSpan = 2)
        val fullLayout = HomeLayout(rows = HomeLayout.MAX_ROWS, widgets = fullBothCols)
        val shifted = HomeLayoutReflow.reflowWithPushDown(fullLayout, draggedId = "wide", targetRow = 0, targetCol = 0)
        assertNotNull(shifted)
        assertEquals(HomeLayout.MAX_ROWS, shifted!!.layout.rows)
        assertFalse(HomeLayoutReflow.hasAnyOverlap(shifted.layout.widgets))
        assertEquals(0, shifted.layout.widgets.first { it.id == "wide" }.row)
        assertEquals(HomeLayout.MAX_ROWS - 1, shifted.layout.widgets.first { it.id == "l${HomeLayout.MAX_ROWS - 2}" }.row)

        // When dragging a 2x1 widget onto row 1 where a 1x2 tall widget starts at row 0,
        // pushing the tall widget below row 1 strands row 0 and overflows MAX_ROWS -> rejects cleanly.
        val tallBlockedWidgets = listOf(
            HomeWidgetPlacement(id = "tall", type = "folder", row = 0, col = 0, rowSpan = 2),
            HomeWidgetPlacement(id = "r0", type = "folder", row = 0, col = 1),
            HomeWidgetPlacement(id = "r1", type = "folder", row = 1, col = 1),
        ) + (2 until HomeLayout.MAX_ROWS - 1).flatMap { r ->
            listOf(
                HomeWidgetPlacement(id = "l$r", type = "folder", row = r, col = 0),
                HomeWidgetPlacement(id = "r$r", type = "folder", row = r, col = 1),
            )
        } + HomeWidgetPlacement(id = "wide", type = "weather", row = HomeLayout.MAX_ROWS - 1, col = 0, colSpan = 2)
        val tallBlockedLayout = HomeLayout(rows = HomeLayout.MAX_ROWS, widgets = tallBlockedWidgets)
        val blocked = HomeLayoutReflow.reflowWithPushDown(tallBlockedLayout, draggedId = "wide", targetRow = 1, targetCol = 0)
        assertNull(blocked)
    }
}
