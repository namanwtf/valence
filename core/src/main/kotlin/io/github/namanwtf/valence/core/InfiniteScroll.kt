package io.github.namanwtf.valence.core

/**
 * The index arithmetic for the home screen's optional infinite (wrap-around) page scroll, Lawnchair style. Pure, so it is
 * tested without a device.
 *
 * The launcher's pager normally has one slot per home page. To wrap without a visible seam, when infinite scroll is on the
 * pager is given many copies of the pages laid end to end ([count] slots) and is started in the middle band ([initial]); a
 * virtual slot maps back to the real page it shows with [realPage]. The middle is so far from either end ([LOOPS] bands)
 * that a person swiping one page at a time never reaches it, so no re-centring is needed and every swipe simply lands on the
 * next or previous real page, wrapping past the ends.
 */
object InfiniteScroll {
    /** How many copies of the pages the pager holds. Odd, so there is a single middle band to start in. */
    const val LOOPS = 2001

    /** The first slot of the middle band: a multiple of [pagerPages], so a band boundary never splits a page. */
    fun base(pagerPages: Int): Int = (LOOPS / 2) * pagerPages

    /** How many virtual slots the pager has in all. */
    fun count(pagerPages: Int): Int = pagerPages * LOOPS

    /** The real page (0-based) a virtual slot shows. Always in 0 until [pagerPages], for any slot. */
    fun realPage(virtual: Int, pagerPages: Int): Int = if (pagerPages <= 0) 0 else virtual.mod(pagerPages)

    /** The slot to start on, in the middle band, showing [realPage]. */
    fun initial(realPage: Int, pagerPages: Int): Int = base(pagerPages) + realPage.coerceIn(0, (pagerPages - 1).coerceAtLeast(0))

    /**
     * The slot in the same band as [fromVirtual] that shows real page [toReal] — used to jump to a chosen page (the home
     * button, a fold) without unwinding the whole band. Staying in [fromVirtual]'s band keeps the move to at most one loop.
     */
    fun sameBand(fromVirtual: Int, toReal: Int, pagerPages: Int): Int =
        if (pagerPages <= 0) fromVirtual
        else fromVirtual - realPage(fromVirtual, pagerPages) + toReal.coerceIn(0, pagerPages - 1)
}
