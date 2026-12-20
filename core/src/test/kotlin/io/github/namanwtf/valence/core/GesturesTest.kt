package io.github.namanwtf.valence.core

import io.github.namanwtf.valence.core.GestureAction.Kind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class GesturesTest {
    @Test
    fun actionsRoundTripThroughText() {
        for (kind in Kind.entries) {
            val a = if (kind == Kind.APP) GestureAction.app("com.x/.Main#0") else GestureAction(kind)
            assertEquals(a, GestureAction.parse(a.encode()))
        }
    }

    @Test
    fun badActionTextIsRejected() {
        assertNull(GestureAction.parse("SHAKE"))
        assertNull(GestureAction.parse("APP"))
        assertNull(GestureAction.parse("APP:"))
        assertNull(GestureAction.parse("APP:" + "x".repeat(2000)))
        assertNull(GestureAction.parse("APP:line\nbreak"))
        // "APP" on its own is not a plain kind: an app needs a key
        assertNull(GestureAction.parse("APP").let { it })
    }

    @Test
    fun parseAllKeepsKnownGesturesAndActions() {
        val parsed = GestureAction.parseAll(
            mapOf(
                "swipeUp" to "SEARCH",
                "swipeDown" to "SHAKE", // unknown action: dropped
                "wiggle" to "DRAWER", // unknown gesture: dropped
                "doubleTap" to "APP:com.a/.M#0",
            ),
        )
        assertEquals(GestureAction(Kind.SEARCH), parsed[Gesture.SWIPE_UP])
        assertEquals(GestureAction.app("com.a/.M#0"), parsed[Gesture.DOUBLE_TAP])
        assertNull(parsed[Gesture.SWIPE_DOWN])
        assertEquals(2, parsed.size)
    }

    @Test
    fun onlyLockRecentsScreenshotPowerNeedTheService() {
        assertEquals(
            setOf(Kind.LOCK, Kind.RECENTS, Kind.SCREENSHOT, Kind.POWER_MENU),
            Kind.entries.filter { GestureAction(it).needsService }.toSet(),
        )
    }

    @Test
    fun encodeAllAndParseAllAreInverse() {
        val actions = mapOf(
            Gesture.DOUBLE_TAP to GestureAction(Kind.LOCK),
            Gesture.SWIPE_UP to GestureAction(Kind.DRAWER),
            Gesture.SWIPE_DOWN to GestureAction(Kind.NOTIFICATIONS),
            Gesture.HOME_BUTTON to GestureAction.app("com.b/.M#0"),
        )
        assertEquals(actions, GestureAction.parseAll(GestureAction.encodeAll(actions)))
    }
}
