package io.github.namanwtf.valence.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DrawerRulesTest {
    @Test fun lettersComeWithoutAccentsAndInCapitals() {
        assertEquals("E", DrawerRules.letter("éclair"))
        assertEquals("C", DrawerRules.letter("  Camera"))
        assertEquals("#", DrawerRules.letter("2048"))
        assertEquals("#", DrawerRules.letter(""))
        assertEquals("क", DrawerRules.letter("कैमरा"))
    }

    @Test fun eachLetterPointsAtItsFirstApp() {
        val labels = listOf("1Password", "Calendar", "Camera", "Clock", "Éditeur", "Email", "Files")
        assertEquals(listOf("#" to 0, "C" to 1, "E" to 4, "F" to 6), DrawerRules.letters(labels))
    }

    @Test fun theRailIsForLongLists() {
        assertFalse(DrawerRules.showRail(30, 5))
        assertTrue(DrawerRules.showRail(41, 5))
    }
}
