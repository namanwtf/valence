package io.github.namanwtf.valence.core

/**
 * Linked layouts: the screen that was not edited follows the one that was. The edited screen's items, in reading order, are
 * flowed into the other screen's grid (packed, page after page), with each widget at its size for that screen; its dock gets
 * the same dock items in the same order. Dock items that do not fit a smaller dock go onto the pages, so nothing is lost.
 */
object Linking {

    /** Flows [order] into [target]'s grid: each item at the first free place at or after the previous one. */
    fun reflow(order: List<String>, items: Map<String, Item>, screen: ScreenClass, target: ScreenLayout): ScreenLayout {
        var layout = target.copy(pages = 1, placed = emptyList())
        var cursor = Cell(0, 0, 0)
        for (id in order) {
            val span = GridEngine.spanOf(items[id], screen, layout.grid, fallback = Span(2, 2))
            var cell = firstFreeFrom(layout, span, cursor)
            while (cell == null) {
                layout = GridEngine.addPage(layout)
                cell = firstFreeFrom(layout, span, Cell(layout.pages - 1, 0, 0))
            }
            layout = layout.copy(placed = layout.placed + Placed(id, cell, span))
            cursor = cell
        }
        return layout
    }

    private fun firstFreeFrom(layout: ScreenLayout, span: Span, from: Cell): Cell? {
        val g = layout.grid
        for (page in from.page until layout.pages) {
            for (row in 0..g.rows - span.rows) for (col in 0..g.columns - span.cols) {
                if (page == from.page && (row < from.row || (row == from.row && col < from.col))) continue
                val cell = Cell(page, col, row)
                if (GridEngine.fits(layout, cell, span)) return cell
            }
        }
        return null
    }

    /** Makes every other screen follow [source] (call after an edit on [source] when [HomeDoc.linked] is on). */
    fun syncFrom(doc: HomeDoc, source: ScreenClass): HomeDoc {
        if (!doc.linked) return doc
        val from = doc.screen(source)
        var out = doc
        for (target in ScreenClass.entries) {
            if (target == source) continue
            out = out.withScreen(target, follow(from, doc.items, target, doc.screen(target)))
        }
        return out
    }

    private fun follow(from: ScreenLayout, items: Map<String, Item>, screen: ScreenClass, target: ScreenLayout): ScreenLayout {
        val dockItems = from.dock.filterNotNull()
        val keptInDock = dockItems.take(target.dockSlots)
        val spill = dockItems.drop(target.dockSlots)
        val order = GridEngine.readingOrder(from).map { it.itemId } + spill
        var layout = reflow(order, items, screen, target)
        val dock = MutableList<String?>(target.dockSlots) { null }
        keptInDock.forEachIndexed { i, id -> dock[i] = id }
        layout = layout.copy(dock = dock)
        val minPages = if (screen == ScreenClass.INNER) 2 else 1
        return GridEngine.compact(layout, minPages = minPages, multipleOf = minPages)
    }
}
