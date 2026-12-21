package io.github.namanwtf.valence.core

import kotlin.test.Test
import kotlin.test.assertEquals

class DockPredictionsTest {
    @Test
    fun emptyCountCountsOnlyNullSlots() {
        assertEquals(2, DockPredictions.emptyCount(listOf("a", null, "b", null)))
        assertEquals(0, DockPredictions.emptyCount(listOf("a", "b")))
        assertEquals(3, DockPredictions.emptyCount(listOf(null, null, null)))
    }

    @Test
    fun predictionsFillEmptySlotsInOrderAndLeaveFilledSlotsAlone() {
        val out = DockPredictions.fill(listOf("a", null, "b", null), listOf("x", "y"))
        // filled slots return null (the dock keeps its own item there); empty slots take x then y
        assertEquals(listOf(null, "x", null, "y"), out)
    }

    @Test
    fun sparePredictionsAreDropped() {
        val out = DockPredictions.fill(listOf(null, "b"), listOf("x", "y", "z"))
        assertEquals(listOf("x", null), out)
    }

    @Test
    fun whenPredictionsRunOutTheRestStayEmpty() {
        val out = DockPredictions.fill(listOf(null, null, null), listOf("x"))
        assertEquals(listOf("x", null, null), out)
    }

    @Test
    fun noPredictionsLeavesEveryoneNull() {
        val out = DockPredictions.fill(listOf("a", null, null), emptyList())
        assertEquals(listOf(null, null, null), out)
        assertEquals(3, out.size)
    }

    @Test
    fun aFullDockGetsNoPredictions() {
        val out = DockPredictions.fill(listOf("a", "b"), listOf("x", "y"))
        assertEquals(listOf(null, null), out)
    }
}
