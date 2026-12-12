package io.github.namanwtf.valence.now

import io.github.namanwtf.cosmos.FeedRules
import io.github.namanwtf.cosmos.Item
import io.github.namanwtf.cosmos.ItemKind
import io.github.namanwtf.cosmos.Sensitivity
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FeedFilterTest {
    private fun item(id: String, kind: ItemKind) = Item(id = id, kind = kind, title = id, sensitivity = Sensitivity.GENERAL)

    private val sections = listOf(
        FeedRules.Section("Today", listOf(item("a", ItemKind.NOTE), item("b", ItemKind.PHOTO), item("c", ItemKind.NOTE))),
        FeedRules.Section("Earlier", listOf(item("d", ItemKind.PHOTO), item("e", ItemKind.WEB), item("f", ItemKind.NOTE))),
    )

    @Test
    fun kindsInAFixedOrder() {
        val expected = listOf(ItemKind.NOTE, ItemKind.PHOTO, ItemKind.WEB).sortedBy { it.ordinal }
        assertEquals(expected, FeedFilter.kinds(sections))
        assertEquals(expected, FeedFilter.kinds(sections.reversed()))
        assertEquals(emptyList(), FeedFilter.kinds(emptyList()))
    }

    @Test
    fun onlyOneKindDropsEmptiedSections() {
        val web = FeedFilter.only(sections, ItemKind.WEB)
        assertEquals(listOf("Earlier"), web.map { it.title })
        assertEquals(listOf("e"), web.single().items.map { it.id })
        assertEquals(sections, FeedFilter.only(sections, null))
        assertEquals(emptyList(), FeedFilter.only(sections, ItemKind.VOICE))
    }

    @Test
    fun sharingSendsTitleAndTextButNothingSensitive() {
        val note = Item(id = "n", title = "Gift ideas", text = "A film camera", sensitivity = Sensitivity.PERSONAL)
        assertEquals("Gift ideas\n\nA film camera", FeedFilter.shareText(note))
        assertTrue(FeedFilter.canShare(note))
        assertFalse(FeedFilter.canShare(note.copy(sensitivity = Sensitivity.SENSITIVE)))
        assertFalse(FeedFilter.canShare(Item(id = "empty", sensitivity = Sensitivity.GENERAL)))
        assertEquals("Same", FeedFilter.shareText(Item(id = "s", title = "Same", text = "Same")))
        val long = FeedFilter.shareText(Item(id = "l", text = "x".repeat(5_000)))
        assertEquals(FeedFilter.MAX_SHARE, long.length)
        val emoji = FeedFilter.shareText(Item(id = "e", text = "x".repeat(FeedFilter.MAX_SHARE - 2) + "\uD83D\uDE00".repeat(10)))
        assertFalse(emoji.dropLast(1).last().isHighSurrogate())
        assertTrue(emoji.length <= FeedFilter.MAX_SHARE)
    }
}
