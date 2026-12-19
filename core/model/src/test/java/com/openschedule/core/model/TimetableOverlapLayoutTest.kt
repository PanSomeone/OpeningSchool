package com.openschedule.core.model

import org.junit.Assert.assertEquals
import org.junit.Test

class TimetableOverlapLayoutTest {

    private data class Item(val id: String, val start: Int, val end: Int)

    @Test
    fun nonOverlappingItemsTakeFullWidth() {
        val items = listOf(Item("A", 1, 2), Item("B", 3, 4), Item("C", 5, 6))
        val placements = TimetableOverlapLayout.layout(items, 12, { it.start }, { it.end })
        assertEquals(3, placements.size)
        placements.forEach { p ->
            assertEquals(0, p.columnIndex)
            assertEquals(1, p.columnCount)
            assertEquals(1, p.columnSpan)
        }
    }

    @Test
    fun exactSameTimeItemsSplitSideBySide() {
        val items = listOf(Item("Class", 1, 2), Item("Exam", 1, 2))
        val placements = TimetableOverlapLayout.layout(items, 12, { it.start }, { it.end })
        val byId = placements.associateBy { it.item.id }
        assertEquals(0, byId.getValue("Class").columnIndex)
        assertEquals(2, byId.getValue("Class").columnCount)
        assertEquals(1, byId.getValue("Class").columnSpan)
        assertEquals(1, byId.getValue("Exam").columnIndex)
        assertEquals(2, byId.getValue("Exam").columnCount)
        assertEquals(1, byId.getValue("Exam").columnSpan)
    }

    @Test
    fun threeSimultaneousItemsSplitIntoThreeColumns() {
        val items = listOf(Item("A", 3, 4), Item("B", 3, 4), Item("C", 3, 4))
        val placements = TimetableOverlapLayout.layout(items, 12, { it.start }, { it.end })
        assertEquals(listOf(0, 1, 2), placements.map { it.columnIndex })
        placements.forEach { p ->
            assertEquals(3, p.columnCount)
            assertEquals(1, p.columnSpan)
        }
    }

    @Test
    fun staggeredOverlapChainReusesColumnsWithoutExtraColumn() {
        // A: 1-2, B: 2-3, C: 3-4 -> A and C share col 0, B takes col 1 (only 2 columns total).
        val items = listOf(Item("A", 1, 2), Item("B", 2, 3), Item("C", 3, 4))
        val placements = TimetableOverlapLayout.layout(items, 12, { it.start }, { it.end })
        val byId = placements.associateBy { it.item.id }
        assertEquals(2, byId.getValue("A").columnCount)
        assertEquals(0, byId.getValue("A").columnIndex)
        assertEquals(1, byId.getValue("B").columnIndex)
        assertEquals(0, byId.getValue("C").columnIndex)
    }

    @Test
    fun itemExpandsIntoUnusedRightSubColumnsWhenUnblocked() {
        // A: 1-4 (col 0), B: 1-2 (col 1), C: 1-2 (col 2), D: 3-4 (col 1, expands across col 1..2).
        val items = listOf(
            Item("A", 1, 4),
            Item("B", 1, 2),
            Item("C", 1, 2),
            Item("D", 3, 4),
        )
        val placements = TimetableOverlapLayout.layout(items, 12, { it.start }, { it.end })
        val byId = placements.associateBy { it.item.id }
        assertEquals(3, byId.getValue("A").columnCount)
        assertEquals(0, byId.getValue("A").columnIndex)
        assertEquals(1, byId.getValue("A").columnSpan)
        assertEquals(1, byId.getValue("D").columnIndex)
        assertEquals(2, byId.getValue("D").columnSpan)
    }
}
