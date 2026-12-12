package io.github.namanwtf.valence.core

import io.github.namanwtf.valence.core.Nudge.Way
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class NudgeTest {
    private val grid = Grid(4, 5)

    private fun layout(pages: Int, vararg placed: Placed) = ScreenLayout(grid = grid, dockSlots = 4, pages = pages, placed = placed.toList())

    @Test
    fun oneCellEachWayWithinTheGrid() {
        val l = layout(1, Placed("a", Cell(0, 0, 0)))
        assertNull(Nudge.target(l, "a", Way.LEFT))
        assertNull(Nudge.target(l, "a", Way.UP))
        assertEquals(Cell(0, 1, 0), Nudge.target(l, "a", Way.RIGHT))
        assertEquals(Cell(0, 0, 1), Nudge.target(l, "a", Way.DOWN))
        val corner = layout(1, Placed("a", Cell(0, 3, 4)))
        assertNull(Nudge.target(corner, "a", Way.RIGHT))
        assertNull(Nudge.target(corner, "a", Way.DOWN))
    }

    @Test
    fun anAppNextToItSwapsButAWidgetDoesNot() {
        val apps = layout(1, Placed("a", Cell(0, 0, 0)), Placed("b", Cell(0, 1, 0)))
        assertEquals(Cell(0, 1, 0), Nudge.target(apps, "a", Way.RIGHT))
        val widget = layout(1, Placed("a", Cell(0, 0, 0)), Placed("w", Cell(0, 1, 0), Span(2, 2)))
        assertNull(Nudge.target(widget, "a", Way.RIGHT))
    }

    @Test
    fun pagesTakeTheFirstFreeCellOrANewPage() {
        val l = layout(2, Placed("a", Cell(0, 2, 2)), Placed("b", Cell(0, 0, 0)), Placed("c", Cell(1, 0, 0)))
        assertEquals(Cell(1, 1, 0), Nudge.target(l, "a", Way.NEXT_PAGE))
        assertEquals(Cell(0, 1, 0), Nudge.target(l, "c", Way.PREVIOUS_PAGE))
        assertNull(Nudge.target(l, "a", Way.PREVIOUS_PAGE))
        // alone on the last page: no new page for it; with company: a new one
        assertNull(Nudge.target(l, "c", Way.NEXT_PAGE))
        val one = layout(1, Placed("a", Cell(0, 0, 0)), Placed("b", Cell(0, 1, 0)))
        assertEquals(Cell(1, 0, 0), Nudge.target(one, "a", Way.NEXT_PAGE))
    }

    @Test
    fun aFullPageTakesNothing() {
        val full = (0 until 20).map { Placed("f$it", Cell(1, it % 4, it / 4)) }
        val l = layout(2, Placed("a", Cell(0, 0, 0)), *full.toTypedArray())
        assertNull(Nudge.target(l, "a", Way.NEXT_PAGE))
    }

    @Test
    fun unfoldedTheSpreadCountsNotThePage() {
        // pages 2 and 3 side by side: X alone on page 3 still has company on its spread, so it may go on
        val l = layout(4, Placed("a", Cell(2, 0, 0)), Placed("x", Cell(3, 0, 0)))
        assertNull(Nudge.target(l, "x", Way.NEXT_PAGE))
        assertEquals(Cell(4, 0, 0), Nudge.target(l, "x", Way.NEXT_PAGE, perSpread = 2))
        val alone = layout(4, Placed("a", Cell(0, 0, 0)), Placed("x", Cell(3, 0, 0)))
        assertNull(Nudge.target(alone, "x", Way.NEXT_PAGE, perSpread = 2))
    }

    @Test
    fun aMoveToANewPageKeepsItUnfolded() {
        val edits = HomeEdits(counter())
        var doc = HomeDoc()
        // two apps on the last page of the only spread, so the next page is a new one
        repeat(2) { doc = edits.addApp(doc, ScreenClass.INNER, AppKey("p$it/.Main"), fromPage = 1) }
        val inner = doc.screen(ScreenClass.INNER)
        assertEquals(2, inner.pages)
        val id = inner.placedOn(1).first().itemId
        val to = assertNotNull(Nudge.target(inner, id, Way.NEXT_PAGE, perSpread = GridEngine.pagesPerSpread(ScreenClass.INNER)))
        assertEquals(Cell(2, 0, 0), to)
        val moved = assertNotNull(edits.move(doc, ScreenClass.INNER, id, to)).screen(ScreenClass.INNER)
        // the new page stays, with its pair: a spread of two
        assertEquals(to, moved.find(id)?.cell)
        assertEquals(4, moved.pages)
    }
}
