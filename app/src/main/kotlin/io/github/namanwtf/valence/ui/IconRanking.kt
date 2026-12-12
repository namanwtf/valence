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

    /** A pack's drawable names, with their plain forms worked out once, for ranking again on every key typed. */
    class Names(val names: List<String>) {
        internal val plain: List<String> = names.map(::plain)
    }

    fun rank(names: List<String>, label: String, packageName: String, query: String = "", first: String? = null): List<String> =
        rank(Names(names), label, packageName, query, first)

    /**
     * [names] (a pack's drawable names, in its order) for the app called [label] in [packageName]: with a [query], only the
     * names holding it; [first] (the icon chosen now) before everything, then the names that hold the app's whole label,
     * then those holding more of its words, then the rest in the pack's order.
     */
    fun rank(names: Names, label: String, packageName: String, query: String = "", first: String? = null): List<String> {
        val q = plain(query)
        val whole = plain(label).takeIf { it.length >= 3 }
        val words = tokens(label, packageName)
        val shown = names.names.indices.filter { q.isEmpty() || q in names.plain[it] }
        fun score(i: Int): Int {
            if (names.names[i] == first) return Int.MAX_VALUE
            val p = names.plain[i]
            var s = words.count { it in p }
            if (whole != null && whole in p) s += 10
            return s
        }
        val scores = shown.associateWith(::score)
        return shown.sortedWith(compareByDescending<Int> { scores.getValue(it) }.thenBy { it }).map { names.names[it] }
    }
}
