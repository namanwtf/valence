package io.github.namanwtf.valence.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PinnedShortcutsTest {
    private val edits = HomeEdits(counter())

    private fun shortcut(pkg: String, id: String, user: Long = 0) = ShortcutItem("", pkg, id, user, id)

    @Test
    fun addingAndRemovingChangesOnlyThatApp() {
        var doc = HomeDoc()
        doc = edits.addShortcut(doc, ScreenClass.COVER, shortcut("com.mail", "compose"))
        doc = edits.addShortcut(doc, ScreenClass.COVER, shortcut("com.maps", "home"))
        val before = doc
        val after = edits.addShortcut(doc, ScreenClass.COVER, shortcut("com.mail", "inbox"))
        assertEquals(mapOf(ShortcutOwner("com.mail", 0) to setOf("compose", "inbox")), HomeEdits.changedPins(before, after))

        val id = after.items.values.filterIsInstance<ShortcutItem>().first { it.shortcutId == "home" }.id
        val removed = edits.remove(after, ScreenClass.COVER, id)
        assertEquals(mapOf(ShortcutOwner("com.maps", 0) to emptySet()), HomeEdits.changedPins(after, removed))
    }

    @Test
    fun profilesAreKeptApart() {
        var doc = edits.addShortcut(HomeDoc(), ScreenClass.COVER, shortcut("com.mail", "compose", 0))
        doc = edits.addShortcut(doc, ScreenClass.COVER, shortcut("com.mail", "compose", 10))
        assertEquals(
            mapOf(ShortcutOwner("com.mail", 0) to setOf("compose"), ShortcutOwner("com.mail", 10) to setOf("compose")),
            HomeEdits.pinnedShortcuts(doc),
        )
        assertTrue(HomeEdits.changedPins(doc, doc).isEmpty())
    }
}
