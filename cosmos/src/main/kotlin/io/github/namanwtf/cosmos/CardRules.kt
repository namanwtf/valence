package io.github.namanwtf.cosmos

/** Display rules for the launcher's Now screen, kept here so they are tested without Android. */
object CardRules {
    /** The most cards the Now screen shows. */
    const val NOW_SCREEN_MAX = 5

    /**
     * The cards to show at time [now] (epoch milliseconds): drops expired cards (`expiresAt <= now`), [dismissed] ids and
     * cards snoozed past [now] (a snooze ending exactly at [now] is over), keeps the first of cards sharing an id, sorts by
     * priority (highest first) then id, and returns at most [max].
     */
    fun forNowScreen(
        cards: List<Card>,
        now: Long,
        dismissed: Set<String> = emptySet(),
        snoozedUntil: Map<String, Long> = emptyMap(),
        max: Int = NOW_SCREEN_MAX,
    ): List<Card> = cards
        .asSequence()
        .filter { card -> card.expiresAt.let { it == null || it > now } }
        .filter { it.id !in dismissed }
        .filter { card -> snoozedUntil[card.id].let { it == null || it <= now } }
        .distinctBy { it.id }
        .sortedWith(compareByDescending<Card> { it.priority }.thenBy { it.id })
        .take(max.coerceAtLeast(0))
        .toList()

    /** Whether the card's text stays hidden until the user taps it: only [Sensitivity.SENSITIVE] cards; personal ones show. */
    fun isBlurredUntilTapped(card: Card): Boolean = card.sensitivity == Sensitivity.SENSITIVE
}
