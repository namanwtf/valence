package io.github.namanwtf.cosmos

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CardRulesTest {
    private val now = 1_765_800_000_000L
    private fun card(id: String, priority: Int = 50, expiresAt: Long? = null, sensitivity: Sensitivity = Sensitivity.GENERAL) =
        Card(id = id, priority = priority, expiresAt = expiresAt, sensitivity = sensitivity)
    private fun ids(cards: List<Card>) = cards.map { it.id }

    @Test fun dropsExpiredCards() {
        val cards = listOf(card("past", expiresAt = now - 1), card("edge", expiresAt = now), card("soon", expiresAt = now + 1), card("never"))
        assertEquals(listOf("never", "soon"), ids(CardRules.forNowScreen(cards, now)))
    }

    @Test fun dropsDismissedAndCurrentlySnoozedCards() {
        val cards = listOf(card("a"), card("b"), card("c"), card("d"), card("e"))
        val shown = CardRules.forNowScreen(
            cards, now,
            dismissed = setOf("a"),
            snoozedUntil = mapOf("b" to now + 60_000, "c" to now, "d" to now - 1, "unknown" to now + 1),
        )
        assertEquals(listOf("c", "d", "e"), ids(shown))
    }

    @Test fun sortsByPriorityThenId() {
        val cards = listOf(card("b", 10), card("z", 90), card("a", 10), card("m", 90), card("c", 100))
        assertEquals(listOf("c", "m", "z", "a", "b"), ids(CardRules.forNowScreen(cards, now)))
    }

    @Test fun capsAtFiveByDefault() {
        val cards = (1..8).map { card("c$it", priority = it) }
        assertEquals(listOf("c8", "c7", "c6", "c5", "c4"), ids(CardRules.forNowScreen(cards, now)))
        assertEquals(listOf("c8", "c7"), ids(CardRules.forNowScreen(cards, now, max = 2)))
        assertEquals(emptyList(), CardRules.forNowScreen(cards, now, max = -1))
    }

    @Test fun filtersBeforeCapping() {
        val cards = (1..6).map { card("c$it", priority = 100 - it) } + card("low", priority = 0)
        val shown = CardRules.forNowScreen(cards, now, dismissed = setOf("c1", "c2"))
        assertEquals(listOf("c3", "c4", "c5", "c6", "low"), ids(shown))
    }

    @Test fun duplicateIdsAppearOnce() {
        val cards = listOf(card("a", 10), card("a", 90), card("b", 50))
        assertEquals(listOf(card("b", 50), card("a", 10)), CardRules.forNowScreen(cards, now))
    }

    @Test fun onlySensitiveCardsAreBlurred() {
        assertTrue(CardRules.isBlurredUntilTapped(card("s", sensitivity = Sensitivity.SENSITIVE)))
        assertFalse(CardRules.isBlurredUntilTapped(card("p", sensitivity = Sensitivity.PERSONAL)))
        assertFalse(CardRules.isBlurredUntilTapped(card("g", sensitivity = Sensitivity.GENERAL)))
        assertTrue(CardRules.isBlurredUntilTapped(Card(id = "default")), "a card that did not say is treated as sensitive")
    }
}
