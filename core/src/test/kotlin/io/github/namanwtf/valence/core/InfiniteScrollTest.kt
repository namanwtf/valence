package io.github.namanwtf.valence.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class InfiniteScrollTest {
    @Test
    fun baseIsAMultipleOfPagerPagesSoNoPageIsSplit() {
        for (pp in 2..7) assertEquals(0, InfiniteScroll.base(pp) % pp)
    }

    @Test
    fun countIsEveryBand() {
        assertEquals(3 * InfiniteScroll.LOOPS, InfiniteScroll.count(3))
    }

    @Test
    fun realPageWrapsBothWays() {
        val pp = 3
        val base = InfiniteScroll.base(pp)
        // forward across the end: base..base+2 are pages 0,1,2, then base+3 wraps to page 0
        assertEquals(0, InfiniteScroll.realPage(base, pp))
        assertEquals(1, InfiniteScroll.realPage(base + 1, pp))
        assertEquals(2, InfiniteScroll.realPage(base + 2, pp))
        assertEquals(0, InfiniteScroll.realPage(base + 3, pp))
        // backward past the start wraps to the last page
        assertEquals(2, InfiniteScroll.realPage(base - 1, pp))
    }

    @Test
    fun realPageIsAlwaysInRangeEvenForLowSlots() {
        val pp = 4
        for (v in -10..10) assertTrue(InfiniteScroll.realPage(v, pp) in 0 until pp)
    }

    @Test
    fun initialStartsInTheMiddleOnTheAskedPage() {
        val pp = 5
        val start = InfiniteScroll.initial(2, pp)
        assertEquals(2, InfiniteScroll.realPage(start, pp))
        // far from both ends: at least many bands of room each way
        assertTrue(start > pp * 100)
        assertTrue(InfiniteScroll.count(pp) - start > pp * 100)
    }

    @Test
    fun initialClampsAnOutOfRangePage() {
        val pp = 3
        assertEquals(InfiniteScroll.realPage(InfiniteScroll.initial(2, pp), pp), InfiniteScroll.realPage(InfiniteScroll.initial(9, pp), pp))
        assertEquals(2, InfiniteScroll.realPage(InfiniteScroll.initial(9, pp), pp))
    }

    @Test
    fun sameBandLandsOnTheTargetPageNearby() {
        val pp = 4
        val from = InfiniteScroll.base(pp) + 1 // showing page 1
        val to = InfiniteScroll.sameBand(from, 3, pp)
        assertEquals(3, InfiniteScroll.realPage(to, pp))
        // within one loop of where we were
        assertTrue(kotlin.math.abs(to - from) < pp)
    }

    @Test
    fun sameBandToTheCurrentPageStaysPut() {
        val pp = 3
        val from = InfiniteScroll.base(pp) + 2
        assertEquals(from, InfiniteScroll.sameBand(from, 2, pp))
    }
}
