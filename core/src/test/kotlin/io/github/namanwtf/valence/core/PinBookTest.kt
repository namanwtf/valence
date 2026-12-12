package io.github.namanwtf.valence.core

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PinBookTest {
    private val edits = HomeEdits(counter())
    private val chrome = ShortcutOwner("com.chrome", 0)

    private fun add(doc: HomeDoc, id: String, pkg: String = "com.chrome") =
        edits.addShortcut(doc, ScreenClass.COVER, ShortcutItem("", pkg, id, 0, id))

    private fun idOf(doc: HomeDoc, shortcutId: String) =
        doc.items.values.filterIsInstance<ShortcutItem>().first { it.shortcutId == shortcutId }.id

    @Test
    fun anEditRemovesOnlyWhatItTookOff() {
        val one = add(HomeDoc(), "site-a")
        val two = add(one, "site-b")
        val book = PinBook()
        val removed = edits.remove(two, ScreenClass.COVER, idOf(two, "site-a"))
        assertEquals(setOf(chrome), book.edited(two, removed))
        // Android also holds a pin the layout never had (a fresh layout after an unreadable file): it is kept
        assertEquals(setOf("site-b", "old-site"), book.target(chrome, setOf("site-a", "site-b", "old-site"), removed).ids)
    }

    @Test
    fun aFreshLayoutsFirstEditAddsWithoutDroppingOldPins() {
        val book = PinBook()
        val fresh = HomeDoc()
        val after = add(fresh, "new-site")
        book.edited(fresh, after)
        assertEquals(setOf("old-1", "old-2", "new-site"), book.target(chrome, setOf("old-1", "old-2"), after).ids)
    }

    @Test
    fun checksOnlyAddAndFinishWhenAllIsHeld() {
        val doc = add(HomeDoc(), "site-a")
        val book = PinBook()
        book.check(doc)
        assertEquals(setOf(chrome), book.pending())
        assertNull(book.target(chrome, setOf("site-a", "other"), doc).ids)
        val plan = book.target(chrome, setOf("other"), doc)
        assertEquals(setOf("site-a", "other"), plan.ids)
        book.done(chrome, plan)
        assertTrue(book.pending().isEmpty())
    }

    @Test
    fun aRefusedRemovalStaysUntilDoneAndNeverRemovesWhatIsBack() {
        val doc = add(HomeDoc(), "site-a")
        val book = PinBook()
        val removed = edits.remove(doc, ScreenClass.COVER, idOf(doc, "site-a"))
        book.edited(doc, removed)
        // Android refused (a paused profile): the removal is still pending
        assertEquals(setOf(chrome), book.pending())
        // the person put the same shortcut back before it was made: it is not removed
        val back = add(removed, "site-a")
        book.edited(removed, back)
        assertNull(book.target(chrome, setOf("site-a"), back).ids)
    }

    @Test
    fun appsNamedInUnreadableItemsNeverLosePins() {
        val unknown = UnknownItem("u1", buildJsonObject { put("packageName", JsonPrimitive("com.chrome")) })
        // an unplaced item is pruned by edits: added after the shortcut, it is in the layout the removal starts from
        val doc = add(HomeDoc(), "site-a").let { it.copy(items = it.items + (unknown.id to unknown)) }
        val book = PinBook()
        val removed = edits.remove(doc, ScreenClass.COVER, idOf(doc, "site-a"))
        book.edited(doc, removed)
        assertNull(book.target(chrome, setOf("site-a"), removed).ids)
    }

    @Test
    fun aRemovalRecordedWhileASetRunsIsNotLost() {
        val one = add(add(HomeDoc(), "site-a"), "site-b")
        val book = PinBook()
        val noA = edits.remove(one, ScreenClass.COVER, idOf(one, "site-a"))
        book.edited(one, noA)
        val plan = book.target(chrome, setOf("site-a", "site-b"), noA)
        assertEquals(setOf("site-b"), plan.ids)
        // while Android is told, the person removes site-b too
        val none = edits.remove(noA, ScreenClass.COVER, idOf(noA, "site-b"))
        book.edited(noA, none)
        book.done(chrome, plan)
        assertEquals(setOf(chrome), book.pending())
        assertEquals(emptySet(), book.target(chrome, setOf("site-b"), none).ids)
    }

    @Test
    fun aPendingRemovalIsNotMadeWhenTheLayoutLaterNamesTheAppInAnUnreadableItem() {
        val doc = add(HomeDoc(), "site-a")
        val book = PinBook()
        val removed = edits.remove(doc, ScreenClass.COVER, idOf(doc, "site-a"))
        book.edited(doc, removed)
        val unknown = UnknownItem("u1", buildJsonObject { put("packageName", JsonPrimitive("com.chrome")) })
        val restored = removed.copy(items = removed.items + (unknown.id to unknown))
        assertNull(book.target(chrome, setOf("site-a"), restored).ids)
        // still to tell until a sync finds nothing to change
        assertEquals(setOf(chrome), book.pending())
    }
}
