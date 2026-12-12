package io.github.namanwtf.valence.search

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SettingsSearchTest {
    private val index = SearchIndex(emptyList())

    private fun first(query: String) = index.find(query).settings.firstOrNull()?.value?.label

    @Test
    fun findsPagesByNameAndByTheWordsPeopleUse() {
        assertEquals("Wi-Fi", first("wifi"))
        assertEquals("Bluetooth", first("blue"))
        assertEquals("Display", first("brightness"))
        assertEquals("Battery", first("battery"))
        val launcher = index.find("launcher").settings.map { it.value.label }
        assertTrue("Home settings" in launcher && "Default apps" in launcher, "$launcher")
        assertEquals("Home settings", first("home settings"))
        assertEquals("Developer options", first("usb debugging"))
    }

    @Test
    fun aLetterOrTwoFindsNoSettings() {
        assertTrue(index.find("w").settings.isEmpty())
        assertTrue(index.find("bl").settings.isEmpty())
    }

    @Test
    fun aBlankQueryFindsNothing() {
        assertEquals(SearchResults.NONE, index.find("   "))
    }

    @Test
    fun atMostAFewPagesAndEveryActionIsDistinct() {
        assertTrue(index.find("settings").settings.size <= SearchIndex.SETTINGS_LIMIT)
        val actions = SettingsPage.all.map { it.action }
        assertEquals(actions.size, actions.toSet().size)
    }

    @Test
    fun theMatchedLettersOfTheLabelAreReported() {
        val found = index.find("blue").settings.first()
        assertEquals(listOf(0..3), found.ranges)
    }
}
