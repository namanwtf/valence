package io.github.namanwtf.valence.ui

/** The order the icon picker shows a pack's icons in for one app: the ones that look like it first (D31). Pure. */
object IconRanking {
    private val COMMON = setOf("com", "org", "net", "android", "app", "apps", "mobile", "lite", "the")

    /** Lower-case letters and digits of [s], nothing else: "Google_Maps" and "google maps" both read "googlemaps". */
    fun plain(s: String): String = buildString { for (c in s.lowercase()) if (c.isLetterOrDigit()) append(c) }

    /** The words that name the app: its label's words and its package's, three letters or more, without the common ones. */
    fun tokens(label: String, packageName: String): List<String> =
        (label.lowercase().split(Regex("[^\\p{L}\\p{N}]+")) + packageName.lowercase().split('.', '_'))
            .filter { it.length >= 3 && it !in COMMON }
            .distinct()

    /**
     * [names] (a pack's drawable names, in its order) for the app called [label] in [packageName]: with a [query], only the
     * names holding it; the names that hold the app's whole label come first, then those holding more of its words, then
     * the rest in the pack's order.
     */
    fun rank(names: List<String>, label: String, packageName: String, query: String = ""): List<String> {
        val q = plain(query)
        val shown = if (q.isEmpty()) names else names.filter { q in plain(it) }
        val whole = plain(label).takeIf { it.length >= 3 }
        val words = tokens(label, packageName)
        fun score(name: String): Int {
            val p = plain(name)
            var s = words.count { it in p }
            if (whole != null && whole in p) s += 10
            return s
        }
        val scored = shown.withIndex().map { (i, n) -> Triple(n, score(n), i) }
        return scored.sortedWith(compareByDescending<Triple<String, Int, Int>> { it.second }.thenBy { it.third }).map { it.first }
    }
}
