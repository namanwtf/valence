package io.github.namanwtf.valence.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FoldPolicyTest {
    @Test fun screenClassBySmallestWidth() {
        assertEquals(ScreenClass.COVER, FoldPolicy.screenClass(411))
        assertEquals(ScreenClass.COVER, FoldPolicy.screenClass(360)) // a phone in landscape
        assertEquals(ScreenClass.INNER, FoldPolicy.screenClass(673))
    }

    @Test fun phoneHasOnePane() {
        val s = FoldPolicy.split(ScreenClass.COVER, 411f, 900f, null)
        assertNull(s.second)
    }

    @Test fun flatInnerScreenIsASpreadWithAGutter() {
        val s = FoldPolicy.split(ScreenClass.INNER, 840f, 780f, null)
        assertTrue(s.sideBySide)
        assertEquals(FoldPolicy.DEFAULT_GUTTER_DP, s.gutter!!.width)
        assertEquals(s.first.width, s.second!!.width)
    }

    @Test fun bookPostureUsesTheHinge() {
        val hinge = Fold(RectDp(400f, 0f, 440f, 780f), vertical = true, halfOpened = true, separating = true)
        val s = FoldPolicy.split(ScreenClass.INNER, 840f, 780f, hinge)
        assertEquals(Posture.BOOK, s.posture)
        assertEquals(400f, s.first.right)
        assertEquals(440f, s.second!!.left)
    }

    @Test fun tabletopStacksAndWidensAThinFold() {
        val fold = Fold(RectDp(0f, 390f, 840f, 390f), vertical = false, halfOpened = true, separating = true)
        val s = FoldPolicy.split(ScreenClass.INNER, 840f, 780f, fold)
        assertEquals(Posture.TABLETOP, s.posture)
        assertEquals(false, s.sideBySide)
        assertEquals(FoldPolicy.DEFAULT_GUTTER_DP, s.gutter!!.height)
    }

    @Test fun aHingeOfNoWidthGetsTheDefaultGutter() {
        val fold = Fold(RectDp(420f, 0f, 420f, 780f), vertical = true, halfOpened = false, separating = true)
        val s = FoldPolicy.split(ScreenClass.INNER, 840f, 780f, fold)
        assertEquals(Posture.FLAT, s.posture)
        assertTrue(s.sideBySide)
        assertEquals(RectDp(408f, 0f, 432f, 780f), s.gutter)
        assertEquals(408f, s.first.right)
        assertEquals(432f, s.second!!.left)
    }

    @Test fun anOffCentreHingeSplitsWhereItIs() {
        val hinge = Fold(RectDp(300f, 0f, 340f, 780f), vertical = true, halfOpened = true, separating = true)
        val s = FoldPolicy.split(ScreenClass.INNER, 840f, 780f, hinge)
        assertEquals(RectDp(0f, 0f, 300f, 780f), s.first)
        assertEquals(RectDp(300f, 0f, 340f, 780f), s.gutter)
        assertEquals(RectDp(340f, 0f, 840f, 780f), s.second)
    }
}
