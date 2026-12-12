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
}
