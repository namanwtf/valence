package io.github.namanwtf.valence.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WidgetStackTest {
    private fun w(id: Int) = StackWidget(id, "com.example.w$id/.P")
    private fun stack(vararg ids: Int) = WidgetStack(ids.map { w(it) })

    @Test fun sizeAndEmptiness() {
        assertTrue(WidgetStack().isEmpty)
        assertEquals(0, WidgetStack().size)
        assertEquals(listOf(1, 2, 3), stack(1, 2, 3).appWidgetIds)
    }

    @Test fun currentResolvesInRangeEvenWhenWrittenOutOfRange() {
        assertEquals(1, WidgetStack(listOf(w(1), w(2), w(3)), current = 1).currentIndex)
        assertEquals(2, WidgetStack(listOf(w(1), w(2), w(3)), current = 9).currentIndex, "clamped to the last")
        assertEquals(0, WidgetStack(listOf(w(1), w(2), w(3)), current = -4).currentIndex, "clamped to the first")
        assertEquals(0, WidgetStack(emptyList(), current = 5).currentIndex, "0 when empty")
        assertEquals(w(2), WidgetStack(listOf(w(1), w(2), w(3)), current = 1).currentWidget)
        assertNull(WidgetStack().currentWidget)
    }

    @Test fun normalisingBringsCurrentIntoRange() {
        assertEquals(WidgetStack(listOf(w(1), w(2)), 1), WidgetStack(listOf(w(1), w(2)), 7).normalised())
        assertEquals(WidgetStack(emptyList(), 0), WidgetStack(emptyList(), 3).normalised())
        val fine = WidgetStack(listOf(w(1), w(2)), 1)
        assertTrue(fine === fine.normalised(), "already in range: unchanged")
    }

    @Test fun addAppendsAndShows() {
        val s = stack(1).add(w(2)).add(w(3))
        assertEquals(listOf(1, 2, 3), s.appWidgetIds)
        assertEquals(2, s.currentIndex, "the newest is shown")
    }

    @Test fun addFoldsARepeatedAppWidgetId() {
        val s = stack(1, 2, 3).add(StackWidget(2, "other/.P"))
        assertEquals(listOf(1, 2, 3), s.appWidgetIds, "no second entry for id 2")
        assertEquals(1, s.currentIndex, "the existing one is shown instead")
    }

    @Test fun removeAtKeepsTheShownWidgetWhereItCan() {
        // shown is index 2 (id 3)
        val base = WidgetStack(listOf(w(1), w(2), w(3), w(4)), current = 2)
        assertEquals(WidgetStack(listOf(w(2), w(3), w(4)), 1), base.removeAt(0), "a widget before the shown one: shift left")
        assertEquals(WidgetStack(listOf(w(1), w(2), w(4)), 2), base.removeAt(2), "the shown one goes: the slot now holds the next")
        assertEquals(WidgetStack(listOf(w(1), w(2), w(3)), 2), base.removeAt(3), "a widget after the shown one: unchanged index")
        assertEquals(base.normalised(), base.removeAt(9), "out of range: no change")
    }

    @Test fun removingTheShownLastShowsTheNewLast() {
        assertEquals(WidgetStack(listOf(w(1), w(2)), 1), WidgetStack(listOf(w(1), w(2), w(3)), current = 2).removeAt(2))
    }

    @Test fun removeByAppWidgetId() {
        assertEquals(stack(1, 3).normalised(), stack(1, 2, 3).remove(2))
        assertEquals(stack(1, 2, 3).normalised(), stack(1, 2, 3).remove(9), "absent: no change")
    }

    @Test fun moveFollowsTheShownWidget() {
        val base = WidgetStack(listOf(w(1), w(2), w(3)), current = 0) // showing id 1
        val moved = base.move(0, 2) // id 1 goes to the end
        assertEquals(listOf(2, 3, 1), moved.appWidgetIds)
        assertEquals(2, moved.currentIndex, "still showing id 1, now at the end")
        assertEquals(base.normalised(), base.move(1, 1), "same place: no change")
        assertEquals(WidgetStack(listOf(w(1)), 0), stack(1).move(0, 0), "fewer than two: unchanged")
    }

    @Test fun showClampsIntoRange() {
        assertEquals(2, stack(1, 2, 3).show(5).currentIndex)
        assertEquals(0, stack(1, 2, 3).show(-1).currentIndex)
        assertEquals(WidgetStack(), WidgetStack().show(3), "empty stays empty")
    }

    @Test fun nextAndPreviousWrapAround() {
        val three = stack(1, 2, 3)
        assertEquals(1, three.next().currentIndex)
        assertEquals(0, three.next().next().next().currentIndex, "wraps past the last")
        assertEquals(2, three.previous().currentIndex, "wraps before the first")
        assertEquals(WidgetStack(listOf(w(1)), 0), stack(1).next(), "one widget: no change")
    }

    @Test fun ofBuildsAStackShowingTheFirst() {
        assertEquals(WidgetStack(listOf(w(1), w(2)), 0), WidgetStack.of(w(1), w(2)))
    }
}
