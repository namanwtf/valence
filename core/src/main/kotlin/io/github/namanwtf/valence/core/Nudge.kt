package io.github.namanwtf.valence.core

/**
 * Moving an item one step without dragging it (D34): what TalkBack's actions on a home screen item do, so a person who
 * cannot drag can still arrange the home screen. Pure.
 */
object Nudge {
    enum class Way { LEFT, RIGHT, UP, DOWN, PREVIOUS_PAGE, NEXT_PAGE }

    /**
     * Where [itemId] goes when moved one step [way] on [layout], or null when it cannot go that way. Left, right, up and down
     * are by one cell, in the grid's own order (a right-to-left screen maps them before asking); a 1x1 item there swaps
     * places with it, as a drop does. A page step goes to the first free cell of that page (a full page is not passed);
     * past the last page a new one is made, unless the item is alone on its spread already ([perSpread] pages shown side by
     * side, see [GridEngine.pagesPerSpread]): empty pages are taken away again a spread at a time.
     */
    fun target(layout: ScreenLayout, itemId: String, way: Way, perSpread: Int = 1): Cell? {
        val placed = layout.find(itemId) ?: return null
        val c = placed.cell
        val cell = when (way) {
            Way.LEFT -> c.copy(col = c.col - 1)
            Way.RIGHT -> c.copy(col = c.col + 1)
            Way.UP -> c.copy(row = c.row - 1)
            Way.DOWN -> c.copy(row = c.row + 1)
            Way.PREVIOUS_PAGE -> if (c.page == 0) null else freeOn(layout, placed, c.page - 1)
            Way.NEXT_PAGE -> when {
                c.page + 1 < layout.pages -> freeOn(layout, placed, c.page + 1)
                spreadOf(layout, c.page, perSpread) > 1 -> return Cell(layout.pages, 0, 0)
                else -> null
            }
        } ?: return null
        return cell.takeIf { GridEngine.move(layout, itemId, it) != null }
    }

    private fun spreadOf(layout: ScreenLayout, page: Int, perSpread: Int): Int {
        val first = page / perSpread * perSpread
        return layout.placed.count { it.cell.page in first until first + perSpread }
    }

    private fun freeOn(layout: ScreenLayout, placed: Placed, page: Int): Cell? =
        GridEngine.firstFree(layout, placed.span, page)?.takeIf { it.page == page }
}
