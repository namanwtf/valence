package io.github.namanwtf.cosmos

import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * How a launcher lays out a provider's memories as a feed (the Discover page): newest first, in sections by day, with what
 * is coming up first. Pure rules, the same for every client of the suite.
 */
object FeedRules {
    /** Items asked for per page (the provider allows 50). */
    const val PAGE = 20

    /** The feed ends here, however many pages the provider has: a feed with an end, not an endless one. */
    const val MAX_ITEMS = 200

    /** Something due within this long shows under "Coming up". */
    const val COMING_UP_DAYS = 14L

    /** The largest picture a feed shows (bytes); a bigger file is not read. */
    const val MAX_IMAGE_BYTES = 8L * 1024 * 1024

    data class Section(val title: String, val items: List<Item>)

    /**
     * The feed's sections for [items] (the pages read so far, in the provider's order), at [now] in [zone]. [hidden] ids
     * are left out, as are repeated ids (a later page can repeat an item) and sensitive items (a feed shows nothing that has
     * to be blurred). Items due between now and [COMING_UP_DAYS] ahead come first, soonest first, under "Coming up"; the
     * rest follow newest first under Today, Yesterday, This week and Earlier. Empty sections are left out.
     */
    fun sections(items: List<Item>, now: Long, zone: ZoneId, hidden: Set<String> = emptySet()): List<Section> {
        val seen = HashSet<String>()
        val shown = items.filter { it.id !in hidden && it.sensitivity != Sensitivity.SENSITIVE && seen.add(it.id) }
        val horizon = now + COMING_UP_DAYS * DAY
        val (coming, rest) = shown.partition { val due = it.dueAt; due != null && due in now..horizon }
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val byDay = rest.sortedByDescending { it.createdAt }.groupBy { item ->
            val day = Instant.ofEpochMilli(item.createdAt).atZone(zone).toLocalDate()
            when (ChronoUnit.DAYS.between(day, today)) {
                in Long.MIN_VALUE..0L -> "Today" // a clock a little ahead is still today
                1L -> "Yesterday"
                in 2L..6L -> "This week"
                else -> "Earlier"
            }
        }
        return buildList {
            if (coming.isNotEmpty()) add(Section("Coming up", coming.sortedBy { it.dueAt }))
            for (title in listOf("Today", "Yesterday", "This week", "Earlier")) byDay[title]?.let { add(Section(title, it)) }
        }
    }

    /** The picture a feed shows for [item]: its first image attachment no bigger than [MAX_IMAGE_BYTES]; null if none. */
    fun picture(item: Item): Attachment? =
        item.attachments.firstOrNull { it.mime.startsWith("image/", ignoreCase = true) && it.size in 0..MAX_IMAGE_BYTES }

    /**
     * The site a saved page is from ("example.com"), from the first web address in its text or title; null if none, or the
     * memory is not a saved page (a message with a link in it is still a message).
     */
    fun site(item: Item): String? {
        if (item.kind != ItemKind.WEB && item.kind != ItemKind.OTHER) return null
        val m = URL.find(item.text) ?: URL.find(item.title) ?: return null
        return m.groupValues[1].lowercase().removePrefix("www.").takeIf { it.contains('.') }
    }

    /** Whether more pages may be asked for: the provider has one, and the feed has not reached [MAX_ITEMS]. */
    fun mayLoadMore(loaded: Int, nextCursor: String?): Boolean = nextCursor != null && loaded < MAX_ITEMS

    private const val DAY = 86_400_000L
    private val URL = Regex("""https?://([A-Za-z0-9.-]+)""")
}
