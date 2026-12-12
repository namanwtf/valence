package io.github.namanwtf.valence.core

import kotlin.test.Test
import kotlin.test.assertEquals

class ContinuityTest {
    private val edits = HomeEdits(counter())

    @Test fun pageFollowsItsItems() {
        var d = HomeDoc(linked = true)
        repeat(50) { d = edits.addApp(d, ScreenClass.COVER, app(it)) }
        // cover 4x6 = 24 per page: page 1 starts with item 25; inner 4x5 = 20 per page: item 25 is on inner page 1
        assertEquals(1, Continuity.mapPage(d, ScreenClass.COVER, ScreenClass.INNER, 1))
        // cover page 2 starts with item 49, which is on inner page 2
        assertEquals(2, Continuity.mapPage(d, ScreenClass.COVER, ScreenClass.INNER, 2))
        assertEquals(2, Continuity.spreadStart(3))
    }

    @Test fun unrelatedLayoutsClampTheIndex() {
        var d = HomeDoc()
        repeat(3) { d = edits.addApp(d, ScreenClass.COVER, app(it)) }
        assertEquals(1, Continuity.mapPage(d, ScreenClass.COVER, ScreenClass.INNER, 5))
    }

    @Test fun fromTheInnerScreenTheWholeSpreadCounts() {
        val items = mapOf("a" to AppItem("a", app(0)), "b" to AppItem("b", app(1)))
        val d = HomeDoc(items = items)
            .withScreen(ScreenClass.INNER, Defaults.screen(ScreenClass.INNER).copy(pages = 4, placed = listOf(Placed("a", Cell(3, 0, 0)), Placed("b", Cell(1, 0, 0)))))
            .withScreen(ScreenClass.COVER, Defaults.screen(ScreenClass.COVER).copy(pages = 3, placed = listOf(Placed("b", Cell(2, 0, 0)), Placed("a", Cell(1, 0, 0)))))
        // inner page 0 is empty but its spread shows b, on page 1
        assertEquals(2, Continuity.mapPage(d, ScreenClass.INNER, ScreenClass.COVER, 0))
        assertEquals(2, Continuity.mapPage(d, ScreenClass.INNER, ScreenClass.COVER, 1))
        assertEquals(1, Continuity.mapPage(d, ScreenClass.INNER, ScreenClass.COVER, 2))
        // the cover screen shows one page at a time
        assertEquals(3, Continuity.mapPage(d, ScreenClass.COVER, ScreenClass.INNER, 1))
    }
}
