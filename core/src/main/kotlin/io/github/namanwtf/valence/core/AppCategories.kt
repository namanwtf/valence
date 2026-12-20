package io.github.namanwtf.valence.core

/**
 * The app drawer, grouped by the category each app declares about itself (Android's `ApplicationInfo.category`, set by the
 * developer in the manifest). Pure, so it is tested without a device: the drawer passes the apps in A–Z order and gets back
 * the sections to draw, each category's apps still A–Z within it.
 *
 * The codes are Android's own `CATEGORY_*` values, repeated here so this module stays free of Android. An app whose category
 * is not one of these (none declared, or a value from a newer Android than we know) falls into [OTHER].
 */
object AppCategories {
    const val GAME = 0
    const val AUDIO = 1
    const val VIDEO = 2
    const val IMAGE = 3
    const val SOCIAL = 4
    const val NEWS = 5
    const val MAPS = 6
    const val PRODUCTIVITY = 7
    const val ACCESSIBILITY = 8
    const val OTHER = -1

    /**
     * The order the sections appear in: the categories people reach for most first, games before the long tail, and "Other"
     * (apps that declare nothing) always last, so a drawer that is mostly uncategorised does not open on a wall of "Other".
     */
    val ORDER = listOf(SOCIAL, PRODUCTIVITY, NEWS, MAPS, AUDIO, VIDEO, IMAGE, GAME, ACCESSIBILITY, OTHER)

    /** The heading shown for a category. */
    fun label(category: Int): String = when (category) {
        GAME -> "Games"
        AUDIO -> "Music & audio"
        VIDEO -> "Video"
        IMAGE -> "Photos"
        SOCIAL -> "Social & communication"
        NEWS -> "News"
        MAPS -> "Maps & navigation"
        PRODUCTIVITY -> "Productivity"
        ACCESSIBILITY -> "Accessibility"
        else -> "Other"
    }

    /** One category's heading and the apps under it, in the order they were given (A–Z, as the drawer sends them). */
    data class Section<T>(val category: Int, val label: String, val items: List<T>)

    /**
     * Groups [items] by the category [categoryOf] reports, into sections in [ORDER]; a category with no apps is left out, and
     * anything outside [ORDER] is folded into [OTHER]. The apps inside each section keep the order they arrived in, so a drawer
     * that hands them over A–Z stays A–Z within every heading.
     */
    fun <T> group(items: List<T>, categoryOf: (T) -> Int): List<Section<T>> {
        if (items.isEmpty()) return emptyList()
        val buckets = LinkedHashMap<Int, MutableList<T>>()
        for (item in items) {
            val c = categoryOf(item).let { if (it in ORDER) it else OTHER }
            buckets.getOrPut(c) { mutableListOf() }.add(item)
        }
        return ORDER.mapNotNull { c -> buckets[c]?.let { Section(c, label(c), it) } }
    }
}
