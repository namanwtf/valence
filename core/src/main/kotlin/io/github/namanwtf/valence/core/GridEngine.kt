package io.github.namanwtf.valence.core

/**
 * Pure operations on one screen's layout. Every function returns a new layout (or null when the operation is not possible)
 * and never leaves two items overlapping, an item outside the grid, or an item on a page that does not exist.
 */
object GridEngine {

    /** The span an item takes on a screen: widgets and stacks have one per screen class, everything else is 1x1. Clamped to the grid. */
    fun spanOf(item: Item?, screen: ScreenClass, grid: Grid, fallback: Span = Span()): Span {
        val s = (item as? SpannedItem)?.let { it.spans[screen] ?: fallback } ?: Span()
        return Span(s.cols.coerceAtMost(grid.columns), s.rows.coerceAtMost(grid.rows))
    }

    /**
     * Cells of [page] taken by items other than [ignoring]: grid[row][col] = item id or null. An item partly or wholly outside
     * the grid (a corrupt layout) takes only its cells inside it.
     */
    fun occupancy(layout: ScreenLayout, page: Int, ignoring: String? = null): Array<Array<String?>> {
        val taken = Array(layout.grid.rows) { arrayOfNulls<String>(layout.grid.columns) }
        for (p in layout.placedOn(page)) {
            if (p.itemId != ignoring) forEachCellInGrid(layout.grid, p) { r, c -> taken[r][c] = p.itemId }
        }
        return taken
    }

    private inline fun forEachCellInGrid(grid: Grid, p: Placed, action: (row: Int, col: Int) -> Unit) {
        // in Long: a corrupt cell or span near Int.MAX_VALUE must not wrap around
        val rows = (p.cell.row.toLong() + p.span.rows).coerceAtMost(grid.rows.toLong()).toInt()
        val cols = (p.cell.col.toLong() + p.span.cols).coerceAtMost(grid.columns.toLong()).toInt()
        for (r in p.cell.row.coerceAtLeast(0) until rows) for (c in p.cell.col.coerceAtLeast(0) until cols) action(r, c)
    }

    /** Whether [span] at [cell] lies inside [grid]. Written so that no value of a corrupt cell or span can overflow. */
    fun inBounds(grid: Grid, cell: Cell, span: Span): Boolean =
        cell.col >= 0 && cell.row >= 0 && span.cols <= grid.columns - cell.col && span.rows <= grid.rows - cell.row

    /** Whether [span] at [cell] is inside the grid and free (cells of [ignoring] count as free). */
    fun fits(layout: ScreenLayout, cell: Cell, span: Span, ignoring: String? = null): Boolean {
        if (cell.page !in 0 until layout.pages || !inBounds(layout.grid, cell, span)) return false
        val taken = occupancy(layout, cell.page, ignoring)
        for (r in cell.row until cell.row + span.rows) for (c in cell.col until cell.col + span.cols) {
            if (taken[r][c] != null) return false
        }
        return true
    }

    /** The first free place for [span], searching pages from [fromPage] on, in reading order; null when every page is full. */
    fun firstFree(layout: ScreenLayout, span: Span, fromPage: Int = 0): Cell? {
        val g = layout.grid
        if (span.cols > g.columns || span.rows > g.rows) return null
        for (page in fromPage.coerceAtLeast(0) until layout.pages) {
            for (row in 0..g.rows - span.rows) for (col in 0..g.columns - span.cols) {
                val cell = Cell(page, col, row)
                if (fits(layout, cell, span)) return cell
            }
        }
        return null
    }

    /**
     * Places [itemId] at the first free cell from [fromPage] on, adding a page at the end when those pages are full. The span
     * is clamped to the grid first, so this always succeeds.
     */
    fun add(layout: ScreenLayout, itemId: String, span: Span = Span(), fromPage: Int = 0): ScreenLayout {
        val clean = remove(layout, itemId)
        val s = Span(span.cols.coerceAtMost(clean.grid.columns), span.rows.coerceAtMost(clean.grid.rows))
        firstFree(clean, s, fromPage)?.let { return clean.copy(placed = clean.placed + Placed(itemId, it, s)) }
        val grown = addPage(clean)
        val cell = Cell(grown.pages - 1, 0, 0) // an empty new page always has room for a clamped span
        return grown.copy(placed = grown.placed + Placed(itemId, cell, s))
    }

    /** Places [itemId] exactly at [cell] if it fits there (the item's own old cells count as free). */
    fun placeAt(layout: ScreenLayout, itemId: String, cell: Cell, span: Span = Span()): ScreenLayout? {
        if (!fits(layout, cell, span, ignoring = itemId)) return null
        val others = layout.placed.filter { it.itemId != itemId }
        return layout.copy(placed = others + Placed(itemId, cell, span), dock = layout.dock.map { if (it == itemId) null else it })
    }

    /**
     * Moves a placed 1x1 item to [cell]. When a single other 1x1 item is there, the two swap places; otherwise the target must
     * be free. Returns null when the move is not possible.
     */
    fun move(layout: ScreenLayout, itemId: String, cell: Cell): ScreenLayout? {
        val from = layout.find(itemId) ?: return null
        if (fits(layout, cell, from.span, ignoring = itemId)) return placeAt(layout, itemId, cell, from.span)
        if (from.span != Span() || cell.page !in 0 until layout.pages || !inBounds(layout.grid, cell, Span())) return null
        val other = occupancy(layout, cell.page, ignoring = itemId)[cell.row][cell.col] ?: return null
        val otherPlaced = layout.find(other) ?: return null
        if (otherPlaced.span != Span()) return null
        val placed = layout.placed.map {
            when (it.itemId) {
                itemId -> it.copy(cell = cell)
                other -> it.copy(cell = from.cell)
                else -> it
            }
        }
        return layout.copy(placed = placed)
    }

    /** Takes [itemId] off the pages and out of the dock. */
    fun remove(layout: ScreenLayout, itemId: String): ScreenLayout =
        layout.copy(placed = layout.placed.filter { it.itemId != itemId }, dock = layout.dock.map { if (it == itemId) null else it })

    /** Puts [itemId] into dock slot [slot] (taking it off the pages). An item already in that slot moves to the item's old place. */
    fun toDock(layout: ScreenLayout, itemId: String, slot: Int): ScreenLayout? {
        if (slot !in 0 until layout.dockSlots) return null
        val displaced = layout.dock[slot]?.takeIf { it != itemId }
        val from = layout.find(itemId)
        val oldSlot = layout.dock.indexOf(itemId)
        var next = remove(layout, itemId)
        next = next.copy(dock = next.dock.toMutableList().also { it[slot] = itemId })
        if (displaced != null) {
            next = when {
                oldSlot >= 0 -> next.copy(dock = next.dock.toMutableList().also { it[oldSlot] = displaced })
                from != null && from.span == Span() -> next.copy(placed = next.placed + Placed(displaced, from.cell))
                else -> add(next, displaced)
            }
        }
        return next
    }

    /**
     * Fits [dock] entries into a dock of [slots]: each keeps its slot where that slot exists, the others take the free slots in
     * order. Returns the new dock and the ids that found no slot (in their old order), to be placed on the pages.
     */
    fun fitDock(dock: List<String?>, slots: Int): Pair<List<String?>, List<String>> {
        val out = MutableList(slots) { dock.getOrNull(it) }
        val spill = mutableListOf<String>()
        for (id in dock.drop(slots).filterNotNull()) {
            val free = out.indexOf(null)
            if (free >= 0) out[free] = id else spill += id
        }
        return out to spill
    }

    /** Adds a page at the end. */
    fun addPage(layout: ScreenLayout): ScreenLayout = layout.copy(pages = layout.pages + 1)

    /**
     * Removes empty pages, keeping at least [minPages], and renumbers the rest. Pages are taken in groups of [multipleOf]: on the
     * inner screen they are shown in pairs (spreads), so pass 2 there and a pair goes only when both its pages are empty; the
     * pages of a pair that stays keep their side. The number of pages is a multiple of [multipleOf].
     */
    fun compact(layout: ScreenLayout, minPages: Int = 1, multipleOf: Int = 1): ScreenLayout {
        val group = multipleOf.coerceAtLeast(1)
        val used = layout.placed.map { it.cell.page.floorDiv(group) }.toSortedSet()
        val renumber = used.withIndex().associate { (i, g) -> g to i }
        var pages = maxOf(used.size * group, minPages)
        if (pages % group != 0) pages += group - pages % group
        val placed = layout.placed.map {
            val page = renumber.getValue(it.cell.page.floorDiv(group)) * group + it.cell.page.mod(group)
            it.copy(cell = it.cell.copy(page = page))
        }
        return layout.copy(pages = pages, placed = placed)
    }

    /** [compact] as [screen] needs it: the inner screen's pages in pairs. */
    fun compact(layout: ScreenLayout, screen: ScreenClass): ScreenLayout {
        val group = pagesPerSpread(screen)
        return compact(layout, minPages = group, multipleOf = group)
    }

    /** The pages a screen shows side by side at most: 2 on the inner screen (a spread), else 1. */
    fun pagesPerSpread(screen: ScreenClass): Int = if (screen == ScreenClass.INNER) 2 else 1

    /** Items in reading order: page, then row, then column; the dock is not included. */
    fun readingOrder(layout: ScreenLayout): List<Placed> =
        layout.placed.sortedWith(compareBy<Placed>({ it.cell.page }, { it.cell.row }, { it.cell.col }))

    /**
     * Checks the invariants of one layout; returns the problems found (empty when the layout is consistent). Never throws, so it
     * can check a layout just read from a file.
     */
    fun problems(layout: ScreenLayout): List<String> {
        val out = mutableListOf<String>()
        val seen = HashSet<String>()
        for (p in layout.placed) {
            if (!seen.add(p.itemId)) out += "${p.itemId} is placed twice"
            if (p.cell.page !in 0 until layout.pages) out += "${p.itemId} is on page ${p.cell.page} of ${layout.pages}"
            if (!inBounds(layout.grid, p.cell, p.span)) out += "${p.itemId} is outside the ${layout.grid.columns}x${layout.grid.rows} grid"
        }
        for (page in layout.placed.mapTo(sortedSetOf()) { it.cell.page }) { // the pages with items, however many pages there are
            if (page !in 0 until layout.pages) continue
            val count = Array(layout.grid.rows) { IntArray(layout.grid.columns) }
            for (p in layout.placedOn(page)) forEachCellInGrid(layout.grid, p) { r, c -> count[r][c]++ }
            if (count.any { row -> row.any { it > 1 } }) out += "items overlap on page $page"
        }
        layout.dock.filterNotNull().forEach { if (!seen.add(it)) out += "$it is both placed and in the dock (or twice in it)" }
        return out
    }

    /**
     * Checks the invariants of a whole document: each layout's ([problems] of a layout), every id shown is an item, folders hold
     * two apps or more, no widget is in a dock, the inner screen has whole spreads, and no screen shows one app widget id twice.
     * Empty when the document is consistent.
     */
    fun problems(doc: HomeDoc): List<String> {
        val out = mutableListOf<String>()
        for ((key, item) in doc.items) if (key != item.id) out += "item $key has the id ${item.id}"
        for (item in doc.items.values) {
            if (item is FolderItem && item.apps.distinct().size < 2) out += "folder ${item.id} holds ${item.apps.distinct().size} app(s)"
            if (item is WidgetStackItem && item.stack.size < 2) out += "stack ${item.id} holds ${item.stack.size} widget(s)"
        }
        for (c in ScreenClass.entries) {
            val layout = doc.screen(c)
            problems(layout).mapTo(out) { "$c: $it" }
            for (id in layout.itemIds()) if (id !in doc.items) out += "$c: $id is shown but is no item"
            for (id in layout.dock.filterNotNull()) if (doc.items[id] is SpannedItem) out += "$c: widget $id is in the dock"
            if (layout.pages % pagesPerSpread(c) != 0) out += "$c: ${layout.pages} pages do not make whole spreads"
            val owners = layout.itemIds().mapNotNull { doc.items[it] as? SpannedItem }.flatMap { item -> item.appWidgetIds.map { it to item.id } }
            for ((appWidgetId, same) in owners.groupBy({ it.first }, { it.second })) {
                if (same.size > 1) out += "$c: widgets ${same.distinct().joinToString()} share the app widget id $appWidgetId"
            }
        }
        return out
    }
}
