package io.github.namanwtf.valence.now

import io.github.namanwtf.cosmos.FeedRules
import io.github.namanwtf.cosmos.Item
import io.github.namanwtf.cosmos.ItemKind
import io.github.namanwtf.cosmos.Sensitivity

/** The Discover feed's filter by kind of memory (notes, saved pages, photos...) and what a memory shares (D30). */
object FeedFilter {
    /** The filter is offered once the feed holds at least this many kinds: one kind has nothing to choose between. */
    const val MIN_KINDS = 2

    /** The text a shared memory carries at most, so a long note does not fill another app's box. */
    const val MAX_SHARE = 2_000

    /** The kinds in [sections], most items first; ties keep the kinds' own order, so the chips do not jump about. */
    fun kinds(sections: List<FeedRules.Section>): List<ItemKind> {
        val counts = sections.flatMap { it.items }.groupingBy { it.kind }.eachCount()
        return counts.keys.sortedWith(compareByDescending<ItemKind> { counts.getValue(it) }.thenBy { it.ordinal })
    }

    /** [sections] with only [kind]'s memories; a section left empty is dropped. Null shows everything. */
    fun only(sections: List<FeedRules.Section>, kind: ItemKind?): List<FeedRules.Section> {
        if (kind == null) return sections
        return sections.mapNotNull { s -> s.items.filter { it.kind == kind }.takeIf { it.isNotEmpty() }?.let { s.copy(items = it) } }
    }

    /** A memory can be shared unless it is sensitive (the feed shows none of those, but a provider could mark one later). */
    fun canShare(item: Item): Boolean = item.sensitivity != Sensitivity.SENSITIVE && shareText(item).isNotEmpty()

    /** What sharing a memory sends: its title, then its text, cut at [MAX_SHARE] characters. */
    fun shareText(item: Item): String {
        val parts = listOf(item.title.trim(), item.text.trim()).filter { it.isNotEmpty() }.distinct()
        val text = parts.joinToString("\n\n")
        return if (text.length <= MAX_SHARE) text else text.take(MAX_SHARE - 1).trimEnd() + "…"
    }
}
