package io.github.namanwtf.valence.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GridEngineTest {
    private val empty = ScreenLayout(Grid(4, 5), dockSlots = 4)

    @Test fun gridBounds() {
        assertEquals(20, Grid(4, 5).cells)
        assertFailsWith<IllegalArgumentException> { Grid(1, 5) }
    }

    @Test fun addFillsInReadingOrderThenAddsAPage() {
        var l = empty
        repeat(21) { l = GridEngine.add(l, "a$it") }
        assertEquals(2, l.pages)
        assertEquals(Cell(0, 0, 0), l.find("a0")!!.cell)
        assertEquals(Cell(0, 1, 0), l.find("a1")!!.cell)
        assertEquals(Cell(0, 3, 4), l.find("a19")!!.cell)
        assertEquals(Cell(1, 0, 0), l.find("a20")!!.cell)
        assertEquals(emptyList(), GridEngine.problems(l))
    }

    @Test fun widgetsNeedRoom() {
        var l = GridEngine.add(empty, "w", Span(4, 2))
        l = GridEngine.add(l, "x")
        assertEquals(Cell(0, 0, 2), l.find("x")!!.cell)
        assertNull(GridEngine.placeAt(l, "y", Cell(0, 3, 1)), "inside the widget")
        assertNotNull(GridEngine.placeAt(l, "y", Cell(0, 3, 4)))
    }

    @Test fun oversizedSpansAreClamped() {
        val l = GridEngine.add(empty, "w", Span(9, 9))
        assertEquals(Span(4, 5), l.find("w")!!.span)
    }

    @Test fun moveSwapsTwoIcons() {
        var l = GridEngine.add(GridEngine.add(empty, "a"), "b")
        l = GridEngine.move(l, "a", Cell(0, 1, 0))!!
        assertEquals(Cell(0, 1, 0), l.find("a")!!.cell)
        assertEquals(Cell(0, 0, 0), l.find("b")!!.cell)
    }

    @Test fun moveOntoAWidgetIsRefused() {
        var l = GridEngine.add(empty, "w", Span(2, 2))
        l = GridEngine.add(l, "a")
        assertNull(GridEngine.move(l, "a", Cell(0, 1, 1)))
    }

    @Test fun dockSwapsWithItsSlot() {
        var l = GridEngine.add(empty, "a")
        l = GridEngine.toDock(l, "a", 0)!!
        assertEquals(listOf("a", null, null, null), l.dock)
        l = GridEngine.add(l, "b")
        l = GridEngine.toDock(l, "b", 0)!!
        assertEquals("b", l.dock[0])
        assertEquals(Cell(0, 0, 0), l.find("a")!!.cell, "the displaced dock item takes b's old place")
        assertEquals(emptyList(), GridEngine.problems(l))
    }

    @Test fun compactDropsEmptyPagesKeepingPairs() {
        val l = empty.copy(pages = 5, placed = listOf(Placed("a", Cell(3, 0, 0))))
        val c = GridEngine.compact(l, minPages = 2, multipleOf = 2)
        assertEquals(2, c.pages)
        assertEquals(0, c.find("a")!!.cell.page)
    }

    @Test fun problemsFindsOverlap() {
        val l = empty.copy(placed = listOf(Placed("a", Cell(0, 0, 0), Span(2, 2)), Placed("b", Cell(0, 1, 1))))
        assertTrue(GridEngine.problems(l).any { "overlap" in it })
    }
}
