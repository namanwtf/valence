package io.github.namanwtf.valence.core

import kotlinx.serialization.json.jsonObject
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
        fun shown(doc: HomeDoc) = doc.screen(inner).placed.map { (doc.items[it.itemId] as AppItem).app to it.cell }
        assertEquals(shown(linked), shown(d), "the same apps in the same places, as the inner screen's own items")
        assertConsistent(d)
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

    @Test fun aNewAppGoesOnEveryScreenThatLacksIt() {
        val d = edits.addNewApps(docWith(2), listOf(app(7)))
        for (screen in listOf(cover, inner)) {
            val shown = d.screen(screen).itemIds().mapNotNull { (d.items[it] as? AppItem)?.app }
            assertTrue(app(7) in shown, "$screen")
        }
        // one item per screen: separate layouts share none
        assertEquals(2, d.items.values.count { (it as? AppItem)?.app == app(7) })
    }

    @Test fun aNewAppLeavesTheFirstViewAsItIs() {
        // the cover with two pages: page 0 has room, the app still goes to page 1
        var start = edits.addApp(HomeDoc(), cover, app(1))
        start = start.withScreen(cover, start.screen(cover).copy(pages = 2))
        val d = edits.addNewApps(start, listOf(app(3)))
        val id = d.screen(cover).itemIds().single { (d.items[it] as? AppItem)?.app == app(3) }
        assertEquals(1, d.screen(cover).find(id)?.cell?.page)
        // the inner screen's two pages are its first view, side by side: with no other, the app goes there
        assertTrue(d.screen(inner).placed.single().cell.page in 0..1)
        // with a second spread, it goes on that
        var wide = edits.addApp(HomeDoc(), inner, app(9))
        wide = wide.withScreen(inner, wide.screen(inner).copy(pages = 4))
        val w = edits.addNewApps(wide, listOf(app(4)))
        val wid = w.screen(inner).itemIds().single { (w.items[it] as? AppItem)?.app == app(4) }
        assertEquals(2, w.screen(inner).find(wid)?.cell?.page)
    }

    @Test fun aNewAppAlreadyShownIsNotAddedAgain() {
        val start = docWith(3)
        val inFolder = assertNotNull(edits.dropOnto(start, cover, start.screen(cover).placed[0].itemId, start.screen(cover).placed[1].itemId))
        val folderApps = (inFolder.items.values.single { it is FolderItem } as FolderItem).apps
        val d = edits.addNewApps(inFolder, folderApps + app(2))
        // on the cover every one is shown already; the inner screen gets them
        assertEquals(inFolder.screen(cover), d.screen(cover))
        assertEquals(3, d.screen(inner).placed.size)
        assertEquals(d, edits.addNewApps(d, folderApps + app(2)))
    }

    @Test fun aNewAppOnAFullPageStartsANewOne() {
        var d = HomeDoc()
        val g = d.screen(cover).grid
        repeat(g.columns * g.rows) { d = edits.addApp(d, cover, app(it)) }
        d = edits.addNewApps(d, listOf(app(999)))
        val id = d.screen(cover).itemIds().single { (d.items[it] as? AppItem)?.app == app(999) }
        assertEquals(1, d.screen(cover).find(id)?.cell?.page)
    }

    @Test fun linkedLayoutsGetANewAppOnce() {
        val d = edits.addNewApps(docWith(1, linked = true), listOf(app(5)))
        assertEquals(1, d.items.values.count { (it as? AppItem)?.app == app(5) })
        assertTrue(d.screen(inner).itemIds().any { (d.items[it] as? AppItem)?.app == app(5) })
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

    @Test fun anAppTakenOutOfAFolderGoesNowhereElse() {
        var d = docWith(3)
        val (a, b, c) = d.screen(cover).placed.map { it.itemId }
        d = edits.dropOnto(d, cover, b, a, "Work")!!
        val folderId = d.items.values.single { it is FolderItem }.id
        d = edits.dropOnto(d, cover, c, folderId)!!
        val at = d.screen(cover).find(folderId)!!.cell
        // three: it leaves, the folder keeps its name, its place and the others' order
        val two = edits.removeFromFolder(d, folderId, app(1))!!
        assertEquals(FolderItem(folderId, "Work", listOf(app(0), app(2))), two.items[folderId])
        assertTrue(two.items.values.none { it is AppItem }, "the app is not put anywhere")
        assertConsistent(two)
        // two: the one left takes the folder's place, on both screens
        val one = edits.removeFromFolder(two, folderId, app(2))!!
        val left = one.items.values.single()
        assertEquals(app(0), (left as AppItem).app)
        assertEquals(at, one.screen(cover).find(left.id)!!.cell)
        assertConsistent(one)
        // an app the folder does not hold, or a folder that is gone: nothing
        assertNull(edits.removeFromFolder(two, folderId, app(9)))
        assertNull(edits.removeFromFolder(two, "gone", app(0)))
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

    /** An inner layout of four pages with one app on each of [pages]. */
    private fun innerDoc(vararg pages: Int): HomeDoc {
        val items = pages.indices.associate { "a$it" to AppItem("a$it", app(it)) }
        val placed = pages.mapIndexed { i, p -> Placed("a$i", Cell(p, 0, 0)) }
        return HomeDoc(items = items).withScreen(inner, Defaults.screen(inner).copy(pages = 4, placed = placed))
    }

    private fun idOf(d: HomeDoc, screen: ScreenClass, key: AppKey): String =
        d.screen(screen).itemIds().first { (d.items[it] as? AppItem)?.app == key }

    @Test fun emptyingTheRightPaneKeepsLaterSpreadsInPlace() {
        val d = edits.remove(innerDoc(0, 1, 2, 3), inner, "a1")
        assertEquals(4, d.screen(inner).pages)
        assertEquals(2, d.screen(inner).find("a2")!!.cell.page)
        assertEquals(3, d.screen(inner).find("a3")!!.cell.page)
        val both = edits.remove(d, inner, "a0")
        assertEquals(0, both.screen(inner).find("a2")!!.cell.page, "an empty spread goes")
        assertConsistent(both)
    }

    @Test fun unlinkedScreensDoNotShareItems() {
        var d = docWith(3)
        val (a, b) = d.screen(cover).placed.take(2).map { it.itemId }
        d = edits.dropOnto(d, cover, b, a)!!
        d = edits.setLinked(edits.setLinked(d, true), false)
        assertEquals(emptySet(), d.screen(cover).itemIds() intersect d.screen(inner).itemIds())
        assertConsistent(d)
        val coverFolder = d.screen(cover).itemIds().first { d.items[it] is FolderItem }
        val innerFolder = d.screen(inner).itemIds().first { d.items[it] is FolderItem }

        val taken = edits.takeOutOfFolder(d, cover, coverFolder, app(1))!!
        assertEquals(d.screen(inner), taken.screen(inner))
        assertEquals(listOf(app(0), app(1)), (taken.items[innerFolder] as FolderItem).apps)
        assertConsistent(taken)

        val dropped = edits.dropOnto(d, cover, idOf(d, cover, app(2)), coverFolder)!!
        assertEquals(d.screen(inner), dropped.screen(inner))
        assertEquals(listOf(app(0), app(1)), (dropped.items[innerFolder] as FolderItem).apps)
        assertEquals(listOf(app(0), app(1), app(2)), (dropped.items[coverFolder] as FolderItem).apps)
        assertConsistent(dropped)
    }

    @Test fun droppingAnAppOntoItsDuplicateRemovesTheDuplicate() {
        var d = edits.addApp(edits.addApp(HomeDoc(), cover, app(0)), cover, app(0))
        val (a, b) = d.screen(cover).placed.map { it.itemId }
        d = edits.dropOnto(d, cover, b, a)!!
        assertEquals(listOf(a), d.items.keys.toList())
        assertIs<AppItem>(d.items[a])
        assertConsistent(d)
    }

    @Test fun aFolderIsRenamedWithItsNameTrimmed() {
        val folder = FolderItem("f", "", listOf(app(0), app(1)))
        val d0 = HomeDoc(items = mapOf("f" to folder)).withScreen(cover, Defaults.screen(cover).copy(placed = listOf(Placed("f", Cell(0, 1, 0)))))
        val d = edits.renameFolder(d0, "f", "  Games ")!!
        assertEquals("Games", (d.items["f"] as FolderItem).title)
        assertEquals(folder.apps, (d.items["f"] as FolderItem).apps)
        assertEquals(null, edits.renameFolder(d0, "nope", "x"))
    }

    @Test fun takingTheOnlyAppOutOfAFolderOfOneLeavesTheApp() {
        val folder = FolderItem("f", "", listOf(app(0)))
        val d0 = HomeDoc(items = mapOf("f" to folder)).withScreen(cover, Defaults.screen(cover).copy(placed = listOf(Placed("f", Cell(0, 1, 0)))))
        val d = edits.takeOutOfFolder(d0, cover, "f", app(0))!!
        assertTrue(d.items.values.none { it is FolderItem })
        assertEquals(Cell(0, 1, 0), d.screen(cover).find(idOf(d, cover, app(0)))!!.cell, "the app takes the folder's place")
        assertConsistent(d)
    }

    @Test fun takenOutAppStaysOnTheFoldersPage() {
        var d = docWith(3)
        val (a, b) = d.screen(cover).placed.take(2).map { it.itemId }
        d = edits.move(d, cover, a, Cell(1, 0, 0))!!
        d = edits.move(d, cover, b, Cell(1, 1, 0))!!
        d = edits.dropOnto(d, cover, b, a)!!
        val folder = d.items.values.single { it is FolderItem }.id
        assertEquals(1, d.screen(cover).find(folder)!!.cell.page)
        d = edits.takeOutOfFolder(d, cover, folder, app(1))!!
        assertEquals(1, d.screen(cover).find(idOf(d, cover, app(1)))!!.cell.page)
        assertEquals(1, d.screen(cover).find(idOf(d, cover, app(0)))!!.cell.page)
        assertConsistent(d)
    }

    @Test fun largerGridKeepsPlacesAndDockSlots() {
        var d = docWith(3)
        val (a, b, c) = d.screen(cover).placed.map { it.itemId }
        d = edits.move(d, cover, a, Cell(0, 3, 5))!!
        d = edits.toDock(d, cover, b, 1)!!
        d = edits.toDock(d, cover, c, 3)!!
        d = edits.resizeGrid(d, cover, Grid(5, 7), 5)
        assertEquals(Cell(0, 3, 5), d.screen(cover).find(a)!!.cell)
        assertEquals(listOf(null, b, null, c, null), d.screen(cover).dock)
        // a smaller grid moves only what no longer fits
        d = edits.resizeGrid(d, cover, Grid(3, 3), 2)
        assertEquals(listOf(c, b), d.screen(cover).dock, "slot 3 is gone: its app takes the free slot 0")
        assertEquals(Cell(0, 0, 0), d.screen(cover).find(a)!!.cell)
        assertConsistent(d)
    }

    @Test fun uninstallRemovesShortcutsAndWidgetsAndClosesPages() {
        var d = docWith(23)
        d = edits.addShortcut(d, cover, ShortcutItem("", "com.example.app0", "s2", user = 10)) // fills page 0
        d = edits.addShortcut(d, cover, ShortcutItem("", "com.example.app0", "s1"))
        d = edits.addWidget(d, cover, 7, "com.example.app0/.Clock", 0, Span(2, 2), null)
        assertEquals(2, d.screen(cover).pages)
        d = edits.removeApp(d) { it.packageName == "com.example.app0" && it.user == 0L }
        assertEquals(1, d.screen(cover).pages, "page 1 held only the package's shortcut and widget")
        assertEquals(listOf("s2"), d.items.values.filterIsInstance<ShortcutItem>().map { it.shortcutId }, "another profile's shortcut stays")
        assertTrue(d.items.values.none { it is WidgetItem })
        assertTrue(d.items.values.none { it is AppItem && it.app == app(0) })
        assertConsistent(d)
    }

    @Test fun linkedDockKeepsSlotPositions() {
        var d = docWith(2, linked = true)
        val (a, b) = d.screen(cover).placed.map { it.itemId }
        d = edits.toDock(d, cover, a, 1)!!
        d = edits.toDock(d, cover, b, 3)!!
        assertEquals(listOf(null, a, null, b, null, null), d.screen(inner).dock)
        assertConsistent(d)
    }

    @Test fun editsOfUnknownOrUnshownItemsChangeNothing() {
        var d = edits.addApp(docWith(2), inner, app(9))
        val a = d.screen(cover).placed.first().itemId
        val innerOnly = idOf(d, inner, app(9))
        assertNull(edits.move(d, cover, "nope", Cell(0, 3, 3)))
        assertNull(edits.move(d, cover, innerOnly, Cell(0, 3, 3)), "shown on the other screen only")
        assertNull(edits.toDock(d, cover, "nope", 0))
        assertNull(edits.toDock(d, cover, innerOnly, 0))
        assertNull(edits.dropOnto(d, cover, "nope", a))
        assertNull(edits.dropOnto(d, cover, innerOnly, a))
        assertNull(edits.dropOnto(d, cover, a, innerOnly))
        assertNull(edits.takeOutOfFolder(d, cover, "nope", app(0)))
        assertNull(edits.resizeWidget(d, cover, "nope", Span(2, 2)))
        assertEquals(d, edits.remove(d, cover, "nope"))
        assertEquals(d, edits.remove(d, cover, innerOnly))
        assertEquals(d, edits.removeApp(d) { it == app(42) })
    }

    @Test fun widgetsThatGoAreReported() {
        val d = edits.addApp(edits.addWidget(HomeDoc(), inner, 7, "com.w/.P", 0, Span(2, 2), null), cover, app(1))
        val linked = edits.setLinked(d, true)
        assertEquals(listOf(7), HomeEdits.removedWidgets(d, linked).map { it.appWidgetId }, "only the inner screen had it")
        assertConsistent(linked)

        val both = edits.setLinked(edits.setLinked(edits.addWidget(HomeDoc(), cover, 8, "com.w/.P", 0, Span(2, 2), null), true), false)
        val w = both.items.keys.single()
        val offCover = edits.remove(both, cover, w)
        assertEquals(emptyList(), HomeEdits.removedWidgets(both, offCover), "the inner screen still shows it")
        val offBoth = edits.remove(offCover, inner, w)
        assertEquals(listOf(8), HomeEdits.removedWidgets(offCover, offBoth).map { it.appWidgetId })

        val uninstalled = edits.removeApp(both, "com.w", 0)
        assertEquals(listOf(8), HomeEdits.removedWidgets(both, uninstalled).map { it.appWidgetId })
    }

    @Test fun widgetIdsIncludeThoseOfItemsThisVersionCannotRead() {
        val d = edits.addWidget(HomeDoc(), cover, 7, "com.w/.P", 0, Span(2, 2), null)
        // a widget of a newer version (a field this one cannot read), and a newer kind of item holding widgets inside it
        val newer = HomeJson.parseToJsonElement("""{"type":"widget","id":"n","appWidgetId":9,"provider":"com.w/.P","depth":{"x":1}}""")
        val stack = HomeJson.parseToJsonElement(
            """{"type":"stack","id":"s","title":"12","children":[{"appWidgetId":11},{"appWidgetId":"12"},{"appWidgetId":null},{"other":13}]}""",
        )
        val withUnknown = d.copy(
            items = d.items + ("n" to UnknownItem("n", newer.jsonObject)) + ("s" to UnknownItem("s", stack.jsonObject)),
        )
        assertEquals(setOf(7, 9, 11, 12), HomeEdits.widgetIds(withUnknown), "a plain number elsewhere is not an id")
        assertEquals(setOf(7), HomeEdits.widgetIds(d))
        assertEquals(emptySet(), HomeEdits.widgetIds(HomeDoc()))
    }

    @Test fun aWidgetIdHeldByAnUnreadItemIsNotReportedAsRemoved() {
        val d = edits.addWidget(HomeDoc(), cover, 7, "com.w/.P", 0, Span(2, 2), null)
        val w = d.items.keys.single()
        val removed = edits.remove(d, cover, w)
        val unread = UnknownItem("u", HomeJson.parseToJsonElement("""{"type":"widget","id":"u","appWidgetId":7,"x":[]}""").jsonObject)
        assertEquals(emptyList(), HomeEdits.removedWidgets(d, removed.copy(items = removed.items + ("u" to unread))))
        assertEquals(listOf(7), HomeEdits.removedWidgets(d, removed).map { it.appWidgetId })
    }

    private fun widgetId(d: HomeDoc, appWidgetId: Int) =
        d.items.values.filterIsInstance<WidgetItem>().first { it.appWidgetId == appWidgetId }.id

    private fun threeWidgets(): HomeDoc {
        var d = edits.addWidget(HomeDoc(), cover, 7, "com.a/.P", 0, Span(2, 2), null)
        d = edits.addWidget(d, cover, 8, "com.b/.P", 0, Span(2, 2), null)
        return edits.addWidget(d, cover, 9, "com.c/.P", 0, Span(2, 2), null)
    }

    @Test fun stackingTwoWidgetsMakesAStackInTheTargetsPlace() {
        var d = edits.addWidget(HomeDoc(), cover, 7, "com.a/.P", 0, Span(4, 2), null)
        d = edits.addWidget(d, cover, 8, "com.b/.P", 0, Span(2, 2), null)
        val target = widgetId(d, 7)
        val targetCell = d.screen(cover).find(target)!!.cell
        d = assertNotNull(edits.stackWidgets(d, cover, target, widgetId(d, 8)))
        val stack = d.items.values.filterIsInstance<WidgetStackItem>().single()
        assertTrue(d.items.values.none { it is WidgetItem }, "both widgets folded into the stack")
        assertEquals(listOf(7, 8), stack.stack.appWidgetIds)
        assertEquals(targetCell, d.screen(cover).find(stack.id)!!.cell, "in the target's place")
        assertEquals(Span(4, 2), d.screen(cover).find(stack.id)!!.span, "with the target's footprint")
        assertNull(edits.stackWidgets(d, cover, stack.id, stack.id), "nothing stacks onto itself")
        assertConsistent(d)
    }

    @Test fun stackingAddsToAnExistingStackAndMergesStacks() {
        val d = threeWidgets()
        var s = edits.stackWidgets(d, cover, widgetId(d, 7), widgetId(d, 8))!!
        val id = s.items.values.filterIsInstance<WidgetStackItem>().single().id
        s = assertNotNull(edits.stackWidgets(s, cover, id, widgetId(s, 9)), "a third widget onto the stack")
        val stack = s.items.values.filterIsInstance<WidgetStackItem>().single()
        assertEquals(listOf(7, 8, 9), stack.stack.appWidgetIds)
        assertEquals(id, stack.id, "the stack kept its id and place")
        assertTrue(s.items.values.none { it is WidgetItem })
        assertConsistent(s)
    }

    @Test fun aWidgetTakenOutOfAStackShrinksItAndIsFreed() {
        val d = threeWidgets()
        var s = edits.stackWidgets(d, cover, widgetId(d, 7), widgetId(d, 8))!!
        val id = s.items.values.filterIsInstance<WidgetStackItem>().single().id
        s = edits.stackWidgets(s, cover, id, widgetId(s, 9))!! // 7, 8, 9
        val less = assertNotNull(edits.removeFromStack(s, id, 8))
        assertEquals(listOf(7, 9), (less.items[id] as WidgetStackItem).stack.appWidgetIds)
        assertEquals(listOf(8), HomeEdits.removedWidgets(s, less).map { it.appWidgetId }, "its host id is freed")
        assertConsistent(less)
        // down to one widget: the stack becomes a plain widget in its place
        val one = assertNotNull(edits.removeFromStack(less, id, 7))
        assertTrue(one.items.values.none { it is WidgetStackItem })
        val widget = one.items.values.filterIsInstance<WidgetItem>().single()
        assertEquals(9, widget.appWidgetId)
        assertNotNull(one.screen(cover).find(widget.id), "the last widget keeps the stack's place")
        assertConsistent(one)
        assertNull(edits.removeFromStack(one, "nope", 9))
        assertNull(edits.removeFromStack(s, id, 999), "a widget the stack does not hold")
    }

    @Test fun showAndReorderWithinAStack() {
        val d = threeWidgets()
        var s = edits.stackWidgets(d, cover, widgetId(d, 7), widgetId(d, 8))!!
        val id = s.items.values.filterIsInstance<WidgetStackItem>().single().id
        s = edits.showInStack(s, id, 1)!!
        assertEquals(1, (s.items[id] as WidgetStackItem).stack.currentIndex, "widget 8 is shown")
        val reordered = assertNotNull(edits.reorderStack(s, id, 0, 1))
        assertEquals(listOf(8, 7), (reordered.items[id] as WidgetStackItem).stack.appWidgetIds)
        assertEquals(0, (reordered.items[id] as WidgetStackItem).stack.currentIndex, "still showing widget 8, now first")
        assertConsistent(reordered)
        assertNull(edits.showInStack(s, "nope", 0))
        assertNull(edits.reorderStack(s, "nope", 0, 1))
    }

    @Test fun uninstallingAnAppRemovesItsWidgetsFromAStack() {
        var d = edits.addWidget(HomeDoc(), cover, 7, "com.a/.P", 0, Span(2, 2), null)
        d = edits.addWidget(d, cover, 8, "com.b/.P", 0, Span(2, 2), null)
        d = edits.addWidget(d, cover, 9, "com.a/.W2", 0, Span(2, 2), null)
        d = edits.addWidget(d, cover, 10, "com.c/.P", 0, Span(2, 2), null)
        var s = edits.stackWidgets(d, cover, widgetId(d, 7), widgetId(d, 8))!!
        val id = s.items.values.filterIsInstance<WidgetStackItem>().single().id
        s = edits.stackWidgets(s, cover, id, widgetId(s, 9))!!
        s = edits.stackWidgets(s, cover, id, widgetId(s, 10))!! // 7(a), 8(b), 9(a), 10(c)
        val gone = edits.removeApp(s, "com.a", 0)
        val stack = gone.items.values.filterIsInstance<WidgetStackItem>().single()
        assertEquals(listOf(8, 10), stack.stack.appWidgetIds, "both com.a widgets go; com.b and com.c stay")
        assertEquals(listOf(7, 9), HomeEdits.removedWidgets(s, gone).map { it.appWidgetId }.sorted(), "their host ids are freed")
        assertConsistent(gone)
    }

    @Test fun resizingAStack() {
        val d = threeWidgets()
        val s = edits.stackWidgets(d, cover, widgetId(d, 7), widgetId(d, 8))!!
        val id = s.items.values.filterIsInstance<WidgetStackItem>().single().id
        val bigger = assertNotNull(edits.resizeWidget(s, cover, id, Span(3, 2)))
        assertEquals(Span(3, 2), (bigger.items[id] as WidgetStackItem).spans[cover])
        assertEquals(Span(3, 2), bigger.screen(cover).find(id)!!.span)
        assertConsistent(bigger)
    }

    @Test fun repairUnwrapsAStackOfOneAndDropsAnEmptyOne() {
        val one = WidgetStackItem("s1", WidgetStack(listOf(StackWidget(7, "com.a/.P"))), spans = mapOf(cover to Span(2, 2)))
        val empty = WidgetStackItem("s0", WidgetStack())
        val d = HomeDoc(
            items = mapOf("s1" to one, "s0" to empty),
            screens = mapOf(cover to ScreenLayout(Grid(4, 6), 4, placed = listOf(Placed("s1", Cell(0, 0, 0), Span(2, 2)), Placed("s0", Cell(0, 2, 0), Span(2, 2))))),
        )
        assertTrue(GridEngine.problems(d).isNotEmpty(), "a stack of one and an empty stack are problems")
        val r = edits.repair(d)
        assertEquals(emptyList(), GridEngine.problems(r))
        assertTrue(r.items.values.none { it is WidgetStackItem })
        val w = r.items.values.filterIsInstance<WidgetItem>().single()
        assertEquals(7, w.appWidgetId)
        assertEquals(Span(2, 2), w.spans[cover], "the unwrapped widget keeps the stack's footprint")
        assertNotNull(r.screen(cover).find(w.id), "it keeps the stack's place")
    }

    @Test fun stackingKeepsWidgetsSharedAcrossScreensConsistent() {
        // two widgets shown on both screens, sharing one id each, in an unlinked document (as link-then-unlink leaves them)
        var d = edits.addWidget(HomeDoc(), cover, 7, "com.a/.P", 0, Span(2, 2), null)
        d = edits.addWidget(d, cover, 8, "com.b/.P", 0, Span(2, 2), null)
        d = edits.setLinked(edits.setLinked(d, true), false)
        val id7 = widgetId(d, 7)
        val id8 = widgetId(d, 8)
        assertTrue(d.screen(inner).shows(id7) && d.screen(inner).shows(id8), "both widgets are on the inner screen too")
        val stacked = assertNotNull(edits.stackWidgets(d, cover, id7, id8))
        assertConsistent(stacked) // the inner screen has no dangling references and nothing was lost
        val stack = stacked.items.values.filterIsInstance<WidgetStackItem>().single()
        assertEquals(listOf(7, 8), stack.stack.appWidgetIds)
        assertTrue(stacked.screen(cover).shows(stack.id) && stacked.screen(inner).shows(stack.id), "the stack is on both screens")
        assertTrue(stacked.items.values.none { it is WidgetItem }, "no widget is left behind")
        assertEquals(emptyList(), HomeEdits.removedWidgets(d, stacked), "no host id is freed: both are still in the stack")
    }

    @Test fun repairMovesAStackOutOfTheDock() {
        val stack = WidgetStackItem("s", WidgetStack(listOf(StackWidget(7, "com.a/.P"), StackWidget(8, "com.b/.P"))), spans = mapOf(cover to Span(2, 2)))
        val d = HomeDoc(
            items = mapOf("s" to stack),
            screens = mapOf(cover to ScreenLayout(Grid(4, 6), 4, dock = listOf("s", null, null, null))),
        )
        assertTrue(GridEngine.problems(d).any { "in the dock" in it }, "a stack in the dock is a problem")
        val r = edits.repair(d)
        assertEquals(emptyList(), GridEngine.problems(r))
        assertTrue("s" !in r.screen(cover).dock, "the stack left the dock")
        assertNotNull(r.screen(cover).find("s"), "it is on a page now")
        assertEquals(listOf(7, 8), (r.items["s"] as WidgetStackItem).stack.appWidgetIds)
    }
}
