package io.github.namanwtf.valence.core

/**
 * Pure operations on one screen's layout. Every function returns a new layout (or null when the operation is not possible)
 * and never leaves two items overlapping, an item outside the grid, or an item on a page that does not exist.
 */
object GridEngine {

    /** The span an item takes on a screen: widgets have one per screen class, everything else is 1x1. Clamped to the grid. */
    fun spanOf(item: Item?, screen: ScreenClass, grid: Grid, fallback: Span = Span()): Span {
        val s = (item as? WidgetItem)?.spans?.get(screen) ?: if (item is WidgetItem) fallback else Span()
        return Span(s.cols.coerceAtMost(grid.columns), s.rows.coerceAtMost(grid.rows))
    }

    /** Cells of [page] taken by items other than [ignoring]: grid[row][col] = item id or null. */
    fun occupancy(layout: ScreenLayout, page: Int, ignoring: String? = null): Array<Array<String?>> {
        val g = layout.grid
        val taken = Array(g.rows) { arrayOfNulls<String>(g.columns) }
        for (p in layout.placedOn(page)) {
            if (p.itemId == ignoring) continue
            for (r in p.cell.row until (p.cell.row + p.span.rows).coerceAtMost(g.rows)) {
                for (c in p.cell.col until (p.cell.col + p.span.cols).coerceAtMost(g.columns)) taken[r][c] = p.itemId
            }
        }
        return taken
    }

    fun inBounds(grid: Grid, cell: Cell, span: Span): Boolean =
        cell.col >= 0 && cell.row >= 0 && cell.col + span.cols <= grid.columns && cell.row + span.rows <= grid.rows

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

    /** Adds a page at the end. */
    fun addPage(layout: ScreenLayout): ScreenLayout = layout.copy(pages = layout.pages + 1)

    /**
     * Removes empty pages (keeping at least [minPages]; on the inner screen pages come in pairs, so pass 2 there) and renumbers
     * the rest. The number of pages is then rounded up to a multiple of [multipleOf].
     */
    fun compact(layout: ScreenLayout, minPages: Int = 1, multipleOf: Int = 1): ScreenLayout {
        val used = layout.placed.map { it.cell.page }.toSortedSet()
        val renumber = used.withIndex().associate { (i, p) -> p to i }
        var pages = maxOf(used.size, minPages)
        if (multipleOf > 1 && pages % multipleOf != 0) pages += multipleOf - pages % multipleOf
        return layout.copy(pages = pages, placed = layout.placed.map { it.copy(cell = it.cell.copy(page = renumber.getValue(it.cell.page))) })
    }

    /** Items in reading order: page, then row, then column; the dock is not included. */
    fun readingOrder(layout: ScreenLayout): List<Placed> =
        layout.placed.sortedWith(compareBy<Placed>({ it.cell.page }, { it.cell.row }, { it.cell.col }))

    /** Checks the invariants; returns the problems found (empty when the layout is consistent). Used by tests and on load. */
    fun problems(layout: ScreenLayout): List<String> {
        val out = mutableListOf<String>()
        val seen = HashSet<String>()
        for (p in layout.placed) {
            if (!seen.add(p.itemId)) out += "${p.itemId} is placed twice"
            if (p.cell.page !in 0 until layout.pages) out += "${p.itemId} is on page ${p.cell.page} of ${layout.pages}"
            if (!inBounds(layout.grid, p.cell, p.span)) out += "${p.itemId} is outside the ${layout.grid.columns}x${layout.grid.rows} grid"
        }
        for (page in 0 until layout.pages) {
            val g = layout.grid
            val count = Array(g.rows) { IntArray(g.columns) }
            for (p in layout.placedOn(page)) {
                for (r in p.cell.row until (p.cell.row + p.span.rows).coerceAtMost(g.rows)) {
                    for (c in p.cell.col until (p.cell.col + p.span.cols).coerceAtMost(g.columns)) count[r][c]++
                }
            }
            if (count.any { row -> row.any { it > 1 } }) out += "items overlap on page $page"
        }
        layout.dock.filterNotNull().forEach { if (!seen.add(it)) out += "$it is both placed and in the dock (or twice in it)" }
        return out
    }
}
