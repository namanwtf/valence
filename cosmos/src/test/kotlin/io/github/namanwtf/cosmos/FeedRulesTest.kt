package io.github.namanwtf.cosmos

import kotlinx.serialization.json.Json
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FeedRulesTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private fun at(day: Int, hour: Int) = LocalDateTime.of(2026, 12, day, hour, 0).atZone(zone).toInstant().toEpochMilli()
    private val now = at(12, 18)

    private fun item(id: String, created: Long, due: Long? = null, s: Sensitivity = Sensitivity.GENERAL) =
        Item(id = id, createdAt = created, dueAt = due, sensitivity = s)

    @Test
    fun sectionsByDayNewestFirstWithWhatIsComingUpFirst() {
        val items = listOf(
            item("old", at(1, 9)),
            item("today-early", at(12, 8)),
            item("yesterday", at(11, 23)),
            item("today-late", at(12, 17)),
            item("week", at(8, 10)),
            item("flight", at(2, 10), due = at(15, 9)),
            item("lunch", at(10, 10), due = at(13, 13)),
        )
        val sections = FeedRules.sections(items, now, zone)
        assertEquals(listOf("Coming up", "Today", "Yesterday", "This week", "Earlier"), sections.map { it.title })
        assertEquals(listOf("lunch", "flight"), sections[0].items.map { it.id })
        assertEquals(listOf("today-late", "today-early"), sections[1].items.map { it.id })
        assertEquals(listOf("week"), sections[3].items.map { it.id })
        assertEquals(listOf("old"), sections[4].items.map { it.id })
    }

    @Test
    fun hiddenRepeatedAndSensitiveItemsAreLeftOut() {
        val items = listOf(
            item("a", at(12, 9)), item("a", at(12, 9)), item("b", at(12, 10)),
            item("secret", at(12, 11), s = Sensitivity.SENSITIVE),
        )
        val sections = FeedRules.sections(items, now, zone, hidden = setOf("b"))
        assertEquals(listOf("a"), sections.flatMap { it.items }.map { it.id })
    }

    @Test
    fun somethingDueLongAgoOrFarAheadIsNotComingUp() {
        val items = listOf(item("past", at(5, 9), due = at(6, 9)), item("far", at(5, 9), due = now + 30L * 86_400_000L))
        val sections = FeedRules.sections(items, now, zone)
        assertEquals(listOf("Earlier"), sections.map { it.title })
    }

    @Test
    fun thePictureIsTheFirstImageThatIsNotTooBig() {
        val i = Item(
            id = "x",
            attachments = listOf(
                Attachment("engram://file/1", "audio/ogg", 10),
                Attachment("engram://file/2", "image/png", FeedRules.MAX_IMAGE_BYTES + 1),
                Attachment("engram://file/3", "image/jpeg", 2000),
            ),
        )
        assertEquals("engram://file/3", FeedRules.picture(i)?.uri)
        assertNull(FeedRules.picture(Item(id = "y")))
    }

    @Test
    fun theSiteComesFromTheFirstWebAddress() {
        assertEquals("example.com", FeedRules.site(Item(id = "w", text = "Read later https://www.Example.com/a?b=c and more")))
        assertNull(FeedRules.site(Item(id = "n", text = "no address here")))
        assertNull(FeedRules.site(Item(id = "m", kind = ItemKind.MESSAGE, text = "look https://example.com")))
    }

    @Test
    fun theFeedHasAnEnd() {
        assertTrue(FeedRules.mayLoadMore(20, "c"))
        assertFalse(FeedRules.mayLoadMore(20, null))
        assertFalse(FeedRules.mayLoadMore(FeedRules.MAX_ITEMS, "c"))
    }

    @Test
    fun attachmentsDecodeLenientlyAndBadOnesAreDropped() {
        val json = Json { ignoreUnknownKeys = true; coerceInputValues = true; explicitNulls = false }
        val item = json.decodeFromString(
            Item.serializer(),
            """{"id":"1","attachments":[{"uri":"engram://file/a","mime":"image/png","size":5,"extra":1},{"uri":""},{"mime":"x"},7]}""",
        )
        assertEquals(listOf(Attachment("engram://file/a", "image/png", 5)), item.attachments)
        assertEquals(emptyList(), json.decodeFromString(Item.serializer(), """{"id":"2","attachments":"nope"}""").attachments)
    }
}
