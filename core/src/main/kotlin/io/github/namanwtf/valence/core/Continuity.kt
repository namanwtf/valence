package io.github.namanwtf.valence.core

/**
 * What the home screen keeps when the screen class changes (fold, unfold): the page shown is mapped by the items on it, not by
 * its number, because the two layouts have different grids and page counts.
 */
object Continuity {

    /**
     * The page of [to] to show after switching from page [page] of [from]: the page of [to] that holds the first item (in
     * reading order) of what was shown; else the same index clamped to [to]'s pages. On the inner screen what was shown is the
     * spread holding [page], both its pages.
     */
    fun mapPage(doc: HomeDoc, from: ScreenClass, to: ScreenClass, page: Int): Int {
        val target = doc.screen(to)
        val first = if (GridEngine.pagesPerSpread(from) > 1) spreadStart(page) else page
        val pages = first until first + GridEngine.pagesPerSpread(from)
        val shown = GridEngine.readingOrder(doc.screen(from)).filter { it.cell.page in pages }
        for (p in shown) {
            target.find(p.itemId)?.let { return it.cell.page }
        }
        return page.coerceIn(0, target.pages - 1)
    }

    /** On a spread (two panes side by side) the pages are shown in pairs; this is the left page of the pair holding [page]. */
    fun spreadStart(page: Int): Int = page - page % 2
}
