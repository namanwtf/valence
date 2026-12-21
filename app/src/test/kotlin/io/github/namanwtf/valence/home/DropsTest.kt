package io.github.namanwtf.valence.home

import io.github.namanwtf.valence.core.AppItem
import io.github.namanwtf.valence.core.AppKey
import io.github.namanwtf.valence.core.Cell
import io.github.namanwtf.valence.core.FolderItem
import io.github.namanwtf.valence.core.GridEngine
import io.github.namanwtf.valence.core.HomeDoc
import io.github.namanwtf.valence.core.HomeEdits
import io.github.namanwtf.valence.core.ScreenClass.COVER
import io.github.namanwtf.valence.core.Span
import io.github.namanwtf.valence.core.WidgetItem
import io.github.namanwtf.valence.core.WidgetStackItem
import io.github.namanwtf.valence.home.Drops.What
import io.github.namanwtf.valence.home.Drops.Where
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DropsTest {
    private var n = 0
    private val edits = HomeEdits { "id${n++}" }
    private val a = AppKey("a/.A")
    private val b = AppKey("b/.B")
    private val c = AppKey("c/.C")

    private fun docWith(vararg apps: AppKey): HomeDoc = apps.fold(HomeDoc()) { d, k -> edits.addApp(d, COVER, k) }

    private fun idOf(doc: HomeDoc, app: AppKey) = doc.items.values.first { it is AppItem && it.app == app }.id

    private fun consistent(doc: HomeDoc) = assertTrue(GridEngine.problems(doc).isEmpty(), GridEngine.problems(doc).toString())

    @Test
    fun anItemMovesToAnEmptyCell() {
        val doc = docWith(a)
        val id = idOf(doc, a)
        val out = assertNotNull(Drops.apply(edits, doc, COVER, What.Item(id), Where.OnCell(Cell(page = 0, col = 2, row = 3))))
        assertEquals(Cell(page = 0, col = 2, row = 3), out.screen(COVER).find(id)?.cell)
        consistent(out)
    }

    @Test
    fun anAppDroppedOnAnAppMakesAFolderInItsPlace() {
        val doc = docWith(a, b)
        val target = doc.screen(COVER).find(idOf(doc, b))!!.cell
        val out = assertNotNull(Drops.apply(edits, doc, COVER, What.Item(idOf(doc, a)), Where.OnCell(target)))
        val folder = out.items.values.filterIsInstance<FolderItem>().single()
        assertEquals(listOf(b, a), folder.apps)
        assertEquals(target, out.screen(COVER).find(folder.id)?.cell)
        consistent(out)
    }

    @Test
    fun anAppFromTheDrawerDroppedOnAFolderJoinsIt() {
        val doc = docWith(a, b).let { d -> Drops.apply(edits, d, COVER, What.Item(idOf(d, a)), Where.OnCell(d.screen(COVER).find(idOf(d, b))!!.cell))!! }
        val folder = doc.items.values.filterIsInstance<FolderItem>().single()
        val out = assertNotNull(Drops.apply(edits, doc, COVER, What.NewApp(c), Where.OnCell(doc.screen(COVER).find(folder.id)!!.cell)))
        assertEquals(listOf(b, a, c), (out.items[folder.id] as FolderItem).apps)
        assertTrue(out.items.values.none { it is AppItem && it.app == c }, "the new app went into the folder, not beside it")
        consistent(out)
    }

    @Test
    fun anAppFromTheDrawerLandsWhereItWasDropped() {
        val out = assertNotNull(Drops.apply(edits, HomeDoc(), COVER, What.NewApp(a), Where.OnCell(Cell(page = 0, col = 3, row = 1))))
        assertEquals(Cell(page = 0, col = 3, row = 1), out.screen(COVER).find(idOf(out, a))?.cell)
        consistent(out)
    }

    @Test
    fun theDockTakesAnAppAndADropOnADockAppMakesAFolder() {
        val doc = docWith(a, b)
        val docked = assertNotNull(Drops.apply(edits, doc, COVER, What.Item(idOf(doc, a)), Where.OnDock(0)))
        assertEquals(idOf(doc, a), docked.screen(COVER).dock[0])
        val folded = assertNotNull(Drops.apply(edits, docked, COVER, What.Item(idOf(doc, b)), Where.OnDock(0)))
        val folder = folded.items.values.filterIsInstance<FolderItem>().single()
        assertEquals(folder.id, folded.screen(COVER).dock[0])
        consistent(folded)
    }

    @Test
    fun theRemoveZoneTakesAnItemOffButNeverADrawerApp() {
        val doc = docWith(a)
        val out = assertNotNull(Drops.apply(edits, doc, COVER, What.Item(idOf(doc, a)), Where.Remove))
        assertTrue(out.items.isEmpty())
        assertNull(Drops.apply(edits, doc, COVER, What.NewApp(b), Where.Remove))
    }

    @Test
    fun aDropOnItsOwnCellChangesNothing() {
        val doc = docWith(a)
        val id = idOf(doc, a)
        val out = Drops.apply(edits, doc, COVER, What.Item(id), Where.OnCell(doc.screen(COVER).find(id)!!.cell))
        assertEquals(doc.screen(COVER), out?.screen(COVER))
    }

    private fun folderOf(vararg apps: AppKey): HomeDoc {
        var d = docWith(*apps)
        for (k in apps.drop(1)) {
            val target = d.items.values.firstOrNull { it is FolderItem }?.id ?: idOf(d, apps[0])
            d = Drops.apply(edits, d, COVER, What.Item(idOf(d, k)), Where.OnCell(d.screen(COVER).find(target)!!.cell))!!
        }
        return d
    }

    @Test
    fun anAppCarriedOutOfAFolderLandsWhereItIsDropped() {
        val doc = folderOf(a, b, c)
        val folder = doc.items.values.filterIsInstance<FolderItem>().single()
        val cell = Cell(page = 0, col = 3, row = 4)
        val out = assertNotNull(Drops.apply(edits, doc, COVER, What.FromFolder(folder.id, c), Where.OnCell(cell)))
        assertEquals(listOf(a, b), (out.items[folder.id] as FolderItem).apps)
        assertEquals(cell, out.screen(COVER).find(idOf(out, c))?.cell)
        consistent(out)
    }

    @Test
    fun aFolderLeftWithOneAppBecomesThatApp() {
        val doc = folderOf(a, b)
        val folder = doc.items.values.filterIsInstance<FolderItem>().single()
        val at = doc.screen(COVER).find(folder.id)!!.cell
        val out = assertNotNull(Drops.apply(edits, doc, COVER, What.FromFolder(folder.id, b), Where.OnDock(0)))
        assertTrue(out.items.values.none { it is FolderItem })
        assertEquals(at, out.screen(COVER).find(idOf(out, a))?.cell, "the app left behind takes the folder's place")
        assertEquals(idOf(out, b), out.screen(COVER).dock[0])
        consistent(out)
    }

    @Test
    fun anAppCarriedOutOfAFolderOntoTheRemoveZoneOnlyLeavesTheFolder() {
        val doc = folderOf(a, b, c)
        val folder = doc.items.values.filterIsInstance<FolderItem>().single()
        val out = assertNotNull(Drops.apply(edits, doc, COVER, What.FromFolder(folder.id, c), Where.Remove))
        assertEquals(listOf(a, b), (out.items[folder.id] as FolderItem).apps)
        assertTrue(out.items.values.none { it is AppItem && it.app == c })
        consistent(out)
    }

    @Test
    fun aDropFromAFolderThatIsGoneChangesNothing() {
        val doc = folderOf(a, b, c)
        assertNull(Drops.apply(edits, doc, COVER, What.FromFolder("gone", c), Where.OnCell(Cell(page = 0, col = 0, row = 0))))
    }

    @Test
    fun anAppLetGoBackOnItsOwnFolderChangesNothing() {
        for (apps in listOf(arrayOf(a, b), arrayOf(a, b, c))) {
            var doc = folderOf(*apps)
            val folder = doc.items.values.filterIsInstance<FolderItem>().single()
            doc = assertNotNull(edits.renameFolder(doc, folder.id, "Work"))
            val at = doc.screen(COVER).find(folder.id)!!.cell
            assertNull(Drops.apply(edits, doc, COVER, What.FromFolder(folder.id, apps.last()), Where.OnCell(at)), "a folder of ${apps.size}")
        }
    }

    @Test
    fun anAppLetGoBackOnItsOwnFolderInTheDockChangesNothing() {
        var doc = folderOf(a, b)
        val folder = doc.items.values.filterIsInstance<FolderItem>().single()
        doc = assertNotNull(Drops.apply(edits, doc, COVER, What.Item(folder.id), Where.OnDock(0)))
        assertEquals(folder.id, doc.screen(COVER).dock[0])
        assertNull(Drops.apply(edits, doc, COVER, What.FromFolder(folder.id, b), Where.OnDock(0)))
    }

    private fun widgetOf(doc: HomeDoc, appWidgetId: Int) =
        doc.items.values.filterIsInstance<WidgetItem>().first { it.appWidgetId == appWidgetId }

    @Test
    fun aWidgetDroppedOnAWidgetMakesAStackInItsPlace() {
        var doc = edits.addWidget(HomeDoc(), COVER, 10, "p/.A", 0, Span(2, 2), null)
        doc = edits.addWidget(doc, COVER, 11, "p/.B", 0, Span(2, 2), null)
        val targetCell = doc.screen(COVER).find(widgetOf(doc, 10).id)!!.cell
        val out = assertNotNull(Drops.apply(edits, doc, COVER, What.Item(widgetOf(doc, 11).id), Where.OnCell(targetCell)))
        val stack = out.items.values.filterIsInstance<WidgetStackItem>().single()
        assertEquals(listOf(10, 11), stack.stack.appWidgetIds)
        assertEquals(targetCell, out.screen(COVER).find(stack.id)!!.cell)
        assertTrue(out.items.values.none { it is WidgetItem }, "both widgets folded into the stack")
        consistent(out)
    }

    @Test
    fun aWidgetDroppedOnAStackJoinsIt() {
        var doc = edits.addWidget(HomeDoc(), COVER, 10, "p/.A", 0, Span(2, 2), null)
        doc = edits.addWidget(doc, COVER, 11, "p/.B", 0, Span(2, 2), null)
        val firstCell = doc.screen(COVER).find(widgetOf(doc, 10).id)!!.cell
        doc = assertNotNull(Drops.apply(edits, doc, COVER, What.Item(widgetOf(doc, 11).id), Where.OnCell(firstCell)))
        doc = edits.addWidget(doc, COVER, 12, "p/.C", 0, Span(2, 2), null)
        val stackCell = doc.screen(COVER).find(doc.items.values.filterIsInstance<WidgetStackItem>().single().id)!!.cell
        val out = assertNotNull(Drops.apply(edits, doc, COVER, What.Item(widgetOf(doc, 12).id), Where.OnCell(stackCell)))
        val stack = out.items.values.filterIsInstance<WidgetStackItem>().single()
        assertEquals(listOf(10, 11, 12), stack.stack.appWidgetIds)
        assertTrue(out.items.values.none { it is WidgetItem }, "the third widget joined the stack")
        consistent(out)
    }
}
