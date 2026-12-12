package io.github.namanwtf.valence.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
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
        assertEquals(1, c.find("a")!!.cell.page, "the right pane of its spread stays the right pane")
    }

    @Test fun compactKeepsSpreadsWithOneEmptyPane() {
        val l = empty.copy(pages = 4, placed = listOf(Placed("a", Cell(0, 0, 0)), Placed("b", Cell(2, 0, 0)), Placed("c", Cell(3, 0, 0))))
        val c = GridEngine.compact(l, minPages = 2, multipleOf = 2)
        assertEquals(l, c, "page 1 is empty but its spread is not")
        assertEquals(1, GridEngine.compact(l, minPages = 1).find("b")!!.cell.page, "single pages close up")
    }

    @Test fun cellsOutsideTheGridAreReportedNotThrown() {
        val l = empty.copy(placed = listOf(Placed("a", Cell(0, -1, 0)), Placed("b", Cell(0, 3, 4), Span(2, 2)), Placed("c", Cell(0, 9, 9))))
        val found = GridEngine.problems(l)
        for (id in listOf("a", "b", "c")) assertTrue(found.any { "$id is outside" in it }, "$found")
        assertTrue(GridEngine.fits(l, Cell(0, 0, 0), Span()))
        assertEquals(Cell(0, 0, 0), GridEngine.add(l, "d").find("d")!!.cell)
        assertNull(GridEngine.move(l, "d", Cell(0, 0, 0)))
    }

    @Test fun problemsFindsOverlap() {
        val l = empty.copy(placed = listOf(Placed("a", Cell(0, 0, 0), Span(2, 2)), Placed("b", Cell(0, 1, 1))))
        assertTrue(GridEngine.problems(l).any { "overlap" in it })
    }

    @Test fun documentProblems() {
        val doc = HomeDoc(
            items = mapOf(
                "a" to AppItem("a", app(0)),
                "f" to FolderItem("f", "", listOf(app(1))),
                "w" to WidgetItem("w", 7, "com.w/.P"),
                "x" to AppItem("y", app(2)),
            ),
            screens = mapOf(
                ScreenClass.COVER to Defaults.screen(ScreenClass.COVER).copy(
                    placed = listOf(Placed("a", Cell(0, 0, 0)), Placed("f", Cell(0, 0, 0)), Placed("ghost", Cell(0, 1, 0)), Placed("x", Cell(0, -1, 0))),
                    dock = listOf("w", null, null, null),
                ),
                ScreenClass.INNER to Defaults.screen(ScreenClass.INNER).copy(pages = 3),
            ),
        )
        val found = GridEngine.problems(doc)
        val expected = listOf(
            "item x has the id y", "folder f holds 1 app", "COVER: items overlap", "COVER: x is outside", "COVER: ghost is shown but is no item",
            "COVER: widget w is in the dock", "INNER: 3 pages",
        )
        for (e in expected) assertTrue(found.any { e in it }, "'$e' not in $found")
        assertEquals(expected.size, found.size, "$found")
    }

    @Test fun noCellOrSpanOverflows() {
        val max = Int.MAX_VALUE
        val min = Int.MIN_VALUE
        val corrupt = listOf(
            Placed("a", Cell(0, 0, 0), Span(max, max)),
            Placed("b", Cell(0, max, 0)),
            Placed("c", Cell(0, 1, max), Span(1, max)),
            Placed("d", Cell(0, min, min), Span(max, max)),
            Placed("e", Cell(0, max, max), Span(max, max)),
        )
        for (p in corrupt) {
            assertFalse(GridEngine.inBounds(empty.grid, p.cell, p.span), "$p")
            val l = empty.copy(placed = listOf(p))
            assertTrue(GridEngine.problems(l).any { "${p.itemId} is outside" in it }, "$p")
            assertNull(GridEngine.placeAt(empty, p.itemId, p.cell, p.span), "$p")
        }
        val l = empty.copy(placed = corrupt + Placed("x", Cell(0, 0, 0)))
        assertTrue(GridEngine.problems(l).any { "overlap" in it }, "a covers the whole grid, x too")
    }

    @Test fun twoWidgetsOfOneAppWidgetIdOnAScreenIsAProblem() {
        val doc = HomeDoc(
            items = mapOf("w" to WidgetItem("w", 7, "com.w/.P"), "v" to WidgetItem("v", 7, "com.w/.P")),
            screens = mapOf(ScreenClass.COVER to Defaults.screen(ScreenClass.COVER).copy(placed = listOf(Placed("w", Cell(0, 0, 0)), Placed("v", Cell(0, 1, 0))))),
        )
        assertTrue(GridEngine.problems(doc).any { "share the app widget id 7" in it }, "${GridEngine.problems(doc)}")
    }
}
