package io.github.namanwtf.valence.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NewAppsTest {
    private val a = AppKey("com.a/.Main")
    private val a2 = AppKey("com.a/.Second")
    private val b = AppKey("com.b/.Main")
    private val bWork = AppKey("com.b/.Main", user = 10)

    @Test
    fun theFirstReadFindsNothing() {
        val f = NewApps.found(null, listOf(a, b))
        assertEquals(emptyList(), f.new)
        assertEquals(setOf("com.a#0", "com.b#0"), f.seen)
    }

    @Test
    fun aNewPackageOnceEvenWithTwoActivities() {
        val f = NewApps.found(setOf("com.b#0"), listOf(a, a2, b))
        assertEquals(listOf(a), f.new)
        assertEquals(setOf("com.a#0", "com.b#0"), f.seen)
    }

    @Test
    fun aWorkTwinIsNewButAnAppMissingForAWhileIsNot() {
        val seen = setOf("com.a#0", "com.b#0")
        // the work profile paused: its apps missing, nothing forgotten
        assertEquals(seen, NewApps.found(seen, listOf(b)).seen)
        assertEquals(emptyList(), NewApps.found(seen, listOf(a, b)).new)
        assertEquals(listOf(bWork), NewApps.found(seen, listOf(a, b, bWork)).new)
    }

    @Test
    fun manyInHalfAnHourStopTheIcons() {
        val now = 10_000_000L
        val (ok, kept) = NewApps.allow(emptyList(), now, 3)
        assertTrue(ok)
        assertEquals(3, kept.size)
        // one at a time, as a restore installs them: the ninth within the window is refused, and so is the next
        var recent = kept
        repeat(5) { recent = NewApps.allow(recent, now + it, 1).second }
        val (ninth, after) = NewApps.allow(recent, now + 10, 1)
        assertFalse(ninth)
        assertFalse(NewApps.allow(after, now + 20, 1).first)
        // a quiet half hour later, an install is placed again
        assertTrue(NewApps.allow(after, now + 20 + NewApps.WINDOW_MS + 1, 1).first)
        // more than the limit at once is refused outright
        assertFalse(NewApps.allow(emptyList(), now, NewApps.LIMIT + 1).first)
    }

    @Test
    fun timesInTheFutureAreDropped() {
        val (ok, kept) = NewApps.allow(List(20) { 99_999_999L }, 1_000L, 1)
        assertTrue(ok)
        assertEquals(listOf(1_000L), kept)
    }
}
