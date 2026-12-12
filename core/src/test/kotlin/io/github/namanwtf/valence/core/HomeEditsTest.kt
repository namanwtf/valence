package io.github.namanwtf.valence.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HomeEditsTest {
    private val edits = HomeEdits(counter())
    private val cover = ScreenClass.COVER
    private val inner = ScreenClass.INNER

    private fun docWith(n: Int, screen: ScreenClass = cover, linked: Boolean = false): HomeDoc {
        var d = HomeDoc(linked = linked)
        repeat(n) { d = edits.addApp(d, screen, app(it)) }
        return d
    }

    @Test fun separateLayoutsStaySeparate() {
        val d = docWith(3)
        assertEquals(3, d.screen(cover).placed.size)
        assertEquals(0, d.screen(inner).placed.size)
        assertConsistent(d)
    }

    @Test fun linkedInnerFollowsCoverInReadingOrder() {
        var d = edits.setLinked(docWith(30), true)
        val coverOrder = GridEngine.readingOrder(d.screen(cover)).map { it.itemId }
        val innerOrder = GridEngine.readingOrder(d.screen(inner)).map { it.itemId }
        assertEquals(coverOrder, innerOrder)
        assertEquals(2, d.screen(inner).pages, "30 apps on 4x5 panes need 2 pages")
        assertConsistent(d)
        // an edit on the inner screen flows back to the cover
        val first = innerOrder.first()
        d = edits.move(d, inner, first, Cell(1, 3, 4))!!
        assertEquals(first, GridEngine.readingOrder(d.screen(cover)).last().itemId)
        assertConsistent(d)
    }

    @Test fun unlinkingKeepsWhatIsShown() {
        val linked = edits.setLinked(docWith(5), true)
        val d = edits.setLinked(linked, false)
        assertEquals(linked.screen(inner), d.screen(inner))
        val more = edits.addApp(d, cover, app(99))
        assertEquals(5, more.screen(inner).placed.size, "inner no longer follows")
    }

    @Test fun linkedDockSpillsOntoPagesInsteadOfLosingApps() {
        var d = HomeDoc(linked = true)
        repeat(6) { d = edits.addApp(d, inner, app(it)) }
        val ids = d.screen(inner).placed.map { it.itemId }
        ids.forEachIndexed { i, id -> d = edits.toDock(d, inner, id, i)!! }
        assertEquals(6, d.screen(inner).dock.count { it != null })
        assertEquals(4, d.screen(cover).dock.count { it != null })
        assertEquals(2, d.screen(cover).placed.size, "two dock apps moved to the cover's pages")
        assertConsistent(d)
    }

    @Test fun twoAppsMakeAFolderAndOneLeftUnwraps() {
        var d = docWith(2)
        val (a, b) = d.screen(cover).placed.map { it.itemId }
        d = edits.dropOnto(d, cover, b, a, "Work")!!
        val folder = d.items.values.single()
        assertIs<FolderItem>(folder)
        assertEquals(listOf(app(0), app(1)), folder.apps)
        assertEquals(Cell(0, 0, 0), d.screen(cover).find(folder.id)!!.cell)
        d = edits.takeOutOfFolder(d, cover, folder.id, app(1))!!
        assertTrue(d.items.values.none { it is FolderItem }, "a folder of one becomes that app")
        assertEquals(setOf(app(0), app(1)), d.items.values.map { (it as AppItem).app }.toSet())
        assertConsistent(d)
    }

    @Test fun widgetsCannotGoIntoFoldersOrTheDock() {
        var d = edits.addWidget(HomeDoc(), cover, 7, "com.w/.P", 0, Span(2, 2), null)
        d = edits.addApp(d, cover, app(1))
        val w = d.items.values.first { it is WidgetItem }.id
        val a = d.items.values.first { it is AppItem }.id
        assertNull(edits.dropOnto(d, cover, w, a))
        assertNull(edits.toDock(d, cover, w, 0))
    }

    @Test fun widgetKeepsAnOwnSizePerScreen() {
        var d = edits.setLinked(edits.addWidget(HomeDoc(), cover, 7, "com.w/.P", 0, Span(4, 2), null), true)
        val w = d.items.keys.single()
        d = edits.resizeWidget(d, inner, w, Span(3, 3))!!
        val item = d.items[w] as WidgetItem
        assertEquals(Span(4, 2), item.spans[cover])
        assertEquals(Span(3, 3), item.spans[inner])
        assertEquals(Span(4, 2), d.screen(cover).find(w)!!.span)
        assertConsistent(d)
    }

    @Test fun uninstallRemovesEverywhereIncludingFolders() {
        var d = edits.setLinked(docWith(3), true)
        val (a, b) = d.screen(cover).placed.take(2).map { it.itemId }
        d = edits.dropOnto(d, cover, b, a)!!
        d = edits.removeApp(d) { it == app(0) || it == app(2) }
        assertEquals(listOf(app(1)), d.items.values.map { (it as AppItem).app })
        assertConsistent(d)
    }

    @Test fun movingToTheNextPageAddsIt() {
        val d = docWith(1)
        val id = d.items.keys.single()
        val moved = assertNotNull(edits.move(d, cover, id, Cell(1, 0, 0)))
        // page 0 is now empty and compacted away: the app is on the only page
        assertEquals(1, moved.screen(cover).pages)
        assertConsistent(moved)
    }

    @Test fun smallerGridReflowsWithoutLosingItems() {
        var d = docWith(24)
        d = edits.resizeGrid(d, cover, Grid(3, 3), 3)
        assertEquals(24, d.screen(cover).placed.size)
        assertEquals(3, d.screen(cover).pages)
        assertConsistent(d)
    }
}
