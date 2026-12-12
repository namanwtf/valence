package io.github.namanwtf.valence.core.compat

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CompatTest {
    private val phone = PhoneFacts(36, "Google", "Pixel 9", "BP2A", largeScreen = false, navBarBottomDp = 24f, tappableBottomDp = 0f, isDefaultHome = true)

    @Test
    fun gestureNavigationHasNoTappableBar() {
        assertEquals(Navigation.GESTURES, Compat.navigation(phone))
        assertEquals(Navigation.BUTTONS, Compat.navigation(phone.copy(navBarBottomDp = 48f, tappableBottomDp = 48f)))
        assertEquals(Navigation.UNKNOWN, Compat.navigation(phone.copy(navBarBottomDp = 0f)))
    }

    @Test
    fun thePhonesOwnSettingWinsOverTheInsets() {
        val buttons = phone.copy(navBarBottomDp = 48f, tappableBottomDp = 48f)
        assertEquals(Navigation.GESTURES, Compat.navigation(buttons.copy(navigationMode = Compat.NAV_MODE_GESTURES)))
        assertEquals(Navigation.BUTTONS, Compat.navigation(phone.copy(navigationMode = Compat.NAV_MODE_THREE_BUTTONS)))
        assertEquals(Navigation.BUTTONS, Compat.navigation(phone.copy(navigationMode = Compat.NAV_MODE_TWO_BUTTONS)))
        assertEquals(Navigation.GESTURES, Compat.navigation(buttons.copy(navigationMode = 7, tappableBottomDp = 0f)))
    }

    @Test
    fun anUnfoldedTaskbarUnderGesturesIsNotCalledButtons() {
        val fold = phone.copy(largeScreen = true, navBarBottomDp = 56f, tappableBottomDp = 56f, navigationMode = Compat.NAV_MODE_GESTURES)
        assertEquals(Navigation.GESTURES, Compat.navigation(fold))
        assertTrue(Compat.report(fold).any { it.topic == "Gestures" })
        assertFalse(Compat.report(fold).any { it.finding.startsWith("Button navigation") })
        // the setting unread: a taskbar alone does not say which navigation is on
        val unknown = fold.copy(navigationMode = Compat.NAV_MODE_UNKNOWN)
        assertEquals(Navigation.UNKNOWN, Compat.navigation(unknown))
        assertTrue(Compat.report(unknown).single { it.topic == "Navigation" }.finding.contains("did not say"))
    }

    @Test
    fun taskbarOnlyOnLargeScreensWithATallTappableBar() {
        val fold = phone.copy(largeScreen = true, navBarBottomDp = 56f, tappableBottomDp = 56f)
        assertTrue(Compat.taskbarShown(fold))
        assertEquals(Navigation.UNKNOWN, Compat.navigation(fold))
        assertFalse(Compat.taskbarShown(fold.copy(largeScreen = false)))
        assertFalse(Compat.taskbarShown(fold.copy(tappableBottomDp = 0f, navBarBottomDp = 24f)))
    }

    @Test
    fun honorPhonesAreMagicOs() {
        val honor = phone.copy(manufacturer = "HONOR", model = "Magic V6", display = "MagicOS 10.0")
        assertEquals("MagicOS", Compat.skin(honor))
        assertTrue(Compat.report(honor).any { it.topic == "MagicOS" })
    }

    @Test
    fun notDefaultHomeComesFirstAsAnAction() {
        val r = Compat.report(phone.copy(isDefaultHome = false))
        assertEquals(Level.ACTION, r.first().level)
    }

    @Test
    fun taskbarLineOnlyOnLargeScreens() {
        assertFalse(Compat.report(phone).any { it.topic == "Taskbar" })
        assertTrue(Compat.report(phone.copy(largeScreen = true)).any { it.topic == "Taskbar" })
    }

    @Test
    fun recentsIsNeverClaimedAsValences() {
        val recents = Compat.report(phone).single { it.topic == "Recent apps" }
        assertEquals(Level.LIMITED, recents.level)
    }
}
