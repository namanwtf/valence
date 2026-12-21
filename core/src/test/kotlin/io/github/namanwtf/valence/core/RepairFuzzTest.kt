package io.github.namanwtf.valence.core

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Damages documents at random (with a fixed seed) and checks what a repair and a load make of them. */
class RepairFuzzTest {
    private val cover = ScreenClass.COVER
    private val inner = ScreenClass.INNER
    private val edges = listOf(Int.MIN_VALUE, -1, 0, 1, 2, 3, 5, 11, 13, Int.MAX_VALUE - 1, Int.MAX_VALUE)

    @Test fun damagedDocumentsAreRepaired() {
        val rnd = Random(20261212)
        var broken = 0
        repeat(400) { n ->
            val d = damaged(rnd)
            if (GridEngine.problems(d).isNotEmpty()) broken++
            var next = 0
            val edits = HomeEdits { "new${++next}" }
            val r = edits.repair(d)
            assertEquals(emptyList(), GridEngine.problems(r), "document $n: $d")
            assertEquals(r, edits.repair(r), "document $n: a repaired document needs no repair")
            assertTrue(shownApps(r).containsAll(shownApps(d)), "document $n lost ${shownApps(d) - shownApps(r)}")
            assertEquals(r, decodeHomeDoc(encodeHomeDoc(r)), "document $n: written and read back")
            val loaded = assertNotNull(loadHomeDoc(encodeHomeDoc(d)), "document $n")
            assertEquals(emptyList(), GridEngine.problems(loaded), "document $n loaded")
        }
        assertTrue(broken > 200, "only $broken of 400 documents were broken")
    }

    private fun shownApps(doc: HomeDoc): Set<AppKey> = ScreenClass.entries.flatMap { doc.screen(it).itemIds() }.flatMap {
        when (val item = doc.items[it]) {
            is AppItem -> listOf(item.app)
            is FolderItem -> item.apps
            else -> emptyList()
        }
    }.toSet()

    /** A document made with edits, then damaged a few times. */
    private fun damaged(rnd: Random): HomeDoc {
        var i = 0
        val edits = HomeEdits { "i${++i}" }
        var d = HomeDoc(linked = rnd.nextInt(3) == 0)
        repeat(rnd.nextInt(40)) {
            val screen = if (rnd.nextBoolean()) cover else inner
            d = when (rnd.nextInt(10)) {
                0 -> edits.addWidget(d, screen, rnd.nextInt(5), "com.example.w/.P", 0, Span(1 + rnd.nextInt(3), 1 + rnd.nextInt(3)), null)
                1 -> edits.addShortcut(d, screen, ShortcutItem("", "com.example.app${rnd.nextInt(9)}", "s$it"))
                else -> edits.addApp(d, screen, app(rnd.nextInt(30)), rnd.nextInt(3))
            }
        }
        repeat(rnd.nextInt(6)) {
            val screen = if (rnd.nextBoolean()) cover else inner
            // sometimes link then unlink, which leaves widgets and stacks shared across both screens
            if (rnd.nextInt(4) == 0) d = edits.setLinked(d, rnd.nextBoolean())
            val ids = d.screen(screen).itemIds().toList()
            if (ids.size >= 2) d = edits.dropOnto(d, screen, ids.random(rnd), ids.random(rnd)) ?: d
            if (ids.isNotEmpty()) d = edits.toDock(d, screen, ids.random(rnd), rnd.nextInt(4)) ?: d
            // stack a widget onto another widget (or a stack), to make widget stacks
            val spanned = d.screen(screen).itemIds().filter { d.items[it] is SpannedItem }
            if (spanned.size >= 2) d = edits.stackWidgets(d, screen, spanned.random(rnd), spanned.random(rnd)) ?: d
        }
        repeat(1 + rnd.nextInt(5)) { d = damage(d, rnd) }
        return d
    }

    private fun damage(doc: HomeDoc, rnd: Random): HomeDoc {
        val c = if (rnd.nextBoolean()) cover else inner
        val l = doc.screen(c)
        val ids = doc.items.keys.toList()
        fun anyId() = if (ids.isEmpty() || rnd.nextInt(4) == 0) "ghost${rnd.nextInt(3)}" else ids.random(rnd)
        fun edge() = edges.random(rnd)
        return when (rnd.nextInt(12)) {
            0 -> if (l.placed.isEmpty()) doc else {
                val k = rnd.nextInt(l.placed.size)
                val p = l.placed[k]
                val moved = p.copy(cell = Cell(if (rnd.nextBoolean()) p.cell.page else edge(), edge(), edge()))
                doc.withScreen(c, l.copy(placed = l.placed.toMutableList().also { it[k] = moved }))
            }
            1 -> if (l.placed.isEmpty()) doc else {
                val k = rnd.nextInt(l.placed.size)
                val span = Span(edge().coerceAtLeast(1), edge().coerceAtLeast(1))
                doc.withScreen(c, l.copy(placed = l.placed.toMutableList().also { it[k] = it[k].copy(span = span) }))
            }
            2 -> doc.withScreen(c, l.copy(placed = l.placed + Placed(anyId(), Cell(rnd.nextInt(3), rnd.nextInt(5), rnd.nextInt(7)))))
            3 -> if (l.dockSlots == 0) doc else doc.withScreen(c, l.copy(dock = l.dock.toMutableList().also { it[rnd.nextInt(l.dockSlots)] = anyId() }))
            4 -> doc.withScreen(c, l.copy(pages = listOf(1, 2, 3, 7, 2_000_000_000).random(rnd)))
            5 -> doc.withScreen(c, l.copy(grid = Grid(2 + rnd.nextInt(11), 2 + rnd.nextInt(11))))
            6 -> {
                val slots = rnd.nextInt(10)
                doc.withScreen(c, l.copy(dockSlots = slots, dock = List(slots) { l.dock.getOrNull(it) }))
            }
            7 -> {
                val folder = doc.items.values.filterIsInstance<FolderItem>().randomOrNull(rnd) ?: return doc
                val apps = listOf(emptyList(), folder.apps.take(1), folder.apps + folder.apps.take(1)).random(rnd)
                doc.copy(items = doc.items + (folder.id to folder.copy(apps = apps)))
            }
            8 -> {
                val widgets = doc.items.values.filterIsInstance<WidgetItem>()
                if (widgets.size < 2) doc else doc.copy(items = doc.items + (widgets[1].id to widgets[1].copy(appWidgetId = widgets[0].appWidgetId)))
            }
            9 -> {
                val item = doc.items.values.randomOrNull(rnd) as? AppItem ?: return doc
                doc.copy(items = doc.items + (item.id to item.copy(id = "other")))
            }
            11 -> {
                val stack = doc.items.values.filterIsInstance<WidgetStackItem>().randomOrNull(rnd) ?: return doc
                val broken = listOf(
                    stack.copy(stack = stack.stack.copy(current = edge())), // which widget is shown, out of range
                    stack.copy(stack = stack.stack.copy(widgets = stack.stack.widgets + stack.stack.widgets.take(1))), // a duplicate member
                    stack.copy(stack = WidgetStack(stack.stack.widgets.take(1))), // a stack of one
                    stack.copy(stack = WidgetStack()), // an empty stack
                ).random(rnd)
                doc.copy(items = doc.items + (stack.id to broken))
            }
            else -> doc.copy(linked = !doc.linked)
        }
    }
}
