package io.github.namanwtf.valence.ui

import kotlin.test.Test
import kotlin.test.assertEquals

class WallpaperOffsetTest {
    @Test
    fun oneHomePageStaysCentred() {
        assertEquals(0.5f to 1f, wallpaperOffset(0f, off = 0, homePages = 1, rtl = false))
        // the empty page an icon being carried adds is past the last: still centred
        assertEquals(0.5f to 1f, wallpaperOffset(1f, off = 0, homePages = 1, rtl = false))
    }

    @Test
    fun firstToLastHomePageSpansTheWallpaper() {
        assertEquals(0f to 0.5f, wallpaperOffset(0f, off = 0, homePages = 3, rtl = false))
        assertEquals(0.5f to 0.5f, wallpaperOffset(1f, off = 0, homePages = 3, rtl = false))
        assertEquals(1f to 0.5f, wallpaperOffset(2f, off = 0, homePages = 3, rtl = false))
        assertEquals(0.25f, wallpaperOffset(0.5f, off = 0, homePages = 3, rtl = false).first)
    }

    @Test
    fun theCarriedIconsExtraPageMovesNothing() {
        // two home pages, on the last: the drag's empty third page stays at the right edge
        assertEquals(1f, wallpaperOffset(1f, off = 0, homePages = 2, rtl = false).first)
        assertEquals(1f, wallpaperOffset(2f, off = 0, homePages = 2, rtl = false).first)
    }

    @Test
    fun theNowPageKeepsTheLeftEdge() {
        assertEquals(0f, wallpaperOffset(0f, off = 1, homePages = 2, rtl = false).first)
        assertEquals(0f, wallpaperOffset(1f, off = 1, homePages = 2, rtl = false).first)
        assertEquals(1f, wallpaperOffset(2f, off = 1, homePages = 2, rtl = false).first)
    }

    @Test
    fun rightToLeftIsMirrored() {
        assertEquals(1f, wallpaperOffset(0f, off = 0, homePages = 3, rtl = true).first)
        assertEquals(0f, wallpaperOffset(2f, off = 0, homePages = 3, rtl = true).first)
        assertEquals(0.5f to 1f, wallpaperOffset(0f, off = 0, homePages = 1, rtl = true))
    }
}
