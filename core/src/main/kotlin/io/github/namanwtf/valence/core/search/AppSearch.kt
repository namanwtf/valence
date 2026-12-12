package io.github.namanwtf.valence.core.search

import java.text.Normalizer

/**
 * Something the drawer can find: a [label] shown to the user, extra [keywords] that also match (package name words,
 * user tags), and the [value] handed back in a [Match].
 */
data class Candidate<T>(val label: String, val keywords: List<String> = emptyList(), val value: T)

/**
 * One search result. [ranges] are the matched character ranges of the original label (inclusive, in label order) for
 * bold highlighting; they are empty when only a keyword matched.
 */
data class Match<T>(val value: T, val score: Int, val ranges: List<IntRange>)

/**
 * Ranks app labels against what the user is typing, forgiving enough for a launcher drawer.
 *
 * Labels and query are folded the same way: Unicode NFD with combining diacritics dropped (é → e), lowercase, and
 * punctuation or whitespace treated as separators. Labels also gain word starts at camelCase and letter/digit
 * boundaries ("WhatsApp" → whats·app, "Note8" → note·8). Tiers, best first: exact, label prefix, word-start prefix,
 * initials ("gm" → Google Maps), substring, in-order fuzzy subsequence, and one-typo word prefix for queries of four or
 * more characters. Keywords match in the exact to substring tiers, ranked below the label tier of the same kind.
 *
 * Normalised forms are computed once here, so [search] does no per-candidate allocation on its common paths. An
 * instance is immutable and safe to share between threads.
 */
class AppSearch<T>(candidates: List<Candidate<T>>) {
    private class Entry<T>(val candidate: Candidate<T>, val label: Folded, val keywords: List<Folded>)

    private val entries: List<Entry<T>> = candidates.map { c ->
        Entry(c, fold(c.label, splitWords = true), c.keywords.map { fold(it, splitWords = true) }.filter { it.text.isNotEmpty() })
    }
    private val maxLength = entries.maxOfOrNull { it.label.text.length } ?: 0

    /** The best [limit] matches for [query], best first; empty for a blank query. */
    fun search(query: String, limit: Int = 50): List<Match<T>> {
        if (limit <= 0) return emptyList()
        val q = fold(query, splitWords = false)
        if (q.text.isEmpty()) return emptyList()
        val tokens = q.words()
        val scratch = Scratch(minOf(q.text.length, maxLength + 1), maxLength) // longer queries match nothing
        val found = ArrayList<Pair<Entry<T>, Match<T>>>()
        for (e in entries) {
            val hit = matchLabel(e.label, q.text, tokens, scratch)
            var best = hit?.let { Match(e.candidate.value, it.score, e.label.toOriginal(it.positions)) }
            if (best != null && best.score >= EXACT - KEYWORD_PENALTY) { found += e to best; continue }
            for (k in e.keywords) {
                val score = matchKeyword(k, q.text, tokens) ?: continue
                if (best == null || score > best.score) best = Match(e.candidate.value, score, emptyList())
            }
            if (best != null) found += e to best
        }
        found.sortWith(
            compareByDescending<Pair<Entry<T>, Match<T>>> { it.second.score }
                .thenBy { it.first.candidate.label.length }
                .thenBy { it.first.label.text }
                .thenBy { it.first.candidate.label },
        )
        return found.asSequence().take(limit).map { it.second }.toList()
    }

    /** A label hit: its score and the matched positions in the folded text, as [start, end) pairs. */
    private class Hit(val score: Int, val positions: IntArray)

    private fun matchLabel(l: Folded, q: String, tokens: List<String>, s: Scratch): Hit? {
        val t = l.text
        if (t.isEmpty() || q.length > t.length + 1) return null
        if (t == q) return Hit(EXACT, intArrayOf(0, q.length))
        if (t.startsWith(q)) return Hit(PREFIX, intArrayOf(0, q.length))
        wordPrefix(l, q, tokens)?.let { return it }
        initials(l, q)?.let { return it }
        val at = t.indexOf(q)
        if (at >= 0) return Hit(SUBSTRING - at.coerceAtMost(MAX_ADJUST), intArrayOf(at, at + q.length))
        fuzzy(l, q, s)?.let { return it }
        return if (q.length >= TYPO_MIN_LENGTH) typo(l, q, s) else null
    }

    private fun matchKeyword(k: Folded, q: String, tokens: List<String>): Int? {
        val t = k.text
        val tier = when {
            t == q -> EXACT
            t.startsWith(q) -> PREFIX
            wordPrefix(k, q, tokens) != null -> WORD_PREFIX
            q.length >= 2 && t.contains(q) -> SUBSTRING
            else -> return null
        }
        return tier - KEYWORD_PENALTY
    }

    /** The query (or each of its words, in order) starts a word of the label. */
    private fun wordPrefix(l: Folded, q: String, tokens: List<String>): Hit? {
        val t = l.text
        for (i in l.starts.indices) {
            val start = l.starts[i]
            if (t.startsWith(q, start)) return Hit(WORD_PREFIX - i.coerceAtMost(MAX_ADJUST), intArrayOf(start, start + q.length))
        }
        if (tokens.size < 2) return null
        val positions = IntArray(tokens.size * 2)
        var from = 0
        var word = 0
        for ((n, token) in tokens.withIndex()) {
            while (word < l.starts.size && (l.starts[word] < from || !t.startsWith(token, l.starts[word]))) word++
            if (word == l.starts.size) return null
            positions[2 * n] = l.starts[word]
            positions[2 * n + 1] = l.starts[word] + token.length
            from = positions[2 * n + 1]
        }
        return Hit(WORD_PREFIX - MULTI_WORD_PENALTY, positions)
    }

    /** Each query character is the first letter of a word, in order ("gm" → Google Maps, "yt" → YouTube). */
    private fun initials(l: Folded, q: String): Hit? {
        if (q.length < 2 || q.length > l.starts.size) return null
        val positions = IntArray(q.length * 2)
        var word = 0
        for (i in q.indices) {
            while (word < l.starts.size && l.text[l.starts[word]] != q[i]) word++
            if (word == l.starts.size) return null
            positions[2 * i] = l.starts[word]
            positions[2 * i + 1] = l.starts[word] + 1
            word++
        }
        val skipped = word - q.length
        return Hit(INITIALS - (skipped * 5).coerceAtMost(MAX_ADJUST), positions)
    }

    /**
     * All query characters appear in order. Scored by dynamic programming: word starts and runs earn a bonus, each
     * skipped character costs one. Rejected when the match is too scattered: the span may be at most three times the
     * query length, unless the query has four or more characters and every run of the match begins a word.
     */
    private fun fuzzy(l: Folded, q: String, s: Scratch): Hit? {
        val t = l.text
        val n = t.length
        val m = q.length
        if (m < 2 || m > n || !isSubsequence(q, t)) return null
        val prev = s.prev
        val cur = s.cur
        val parent = s.parent
        for (j in 0 until n) prev[j] = if (t[j] == q[0]) bonus(l, j) else NONE
        for (i in 1 until m) {
            var best = NONE
            var bestAt = -1
            for (j in 0 until n) {
                cur[j] = NONE
                if (j >= 2 && prev[j - 2] != NONE && prev[j - 2] + (j - 2) > best) {
                    best = prev[j - 2] + (j - 2)
                    bestAt = j - 2
                }
                if (t[j] != q[i] || j < i) continue
                val run = if (prev[j - 1] != NONE) prev[j - 1] + RUN_BONUS else NONE
                val gap = if (bestAt >= 0) best - (j - 1) else NONE
                if (run == NONE && gap == NONE) continue
                cur[j] = bonus(l, j) + maxOf(run, gap)
                parent[i * n + j] = if (run >= gap) j - 1 else bestAt
            }
            System.arraycopy(cur, 0, prev, 0, n)
        }
        var end = -1
        for (j in 0 until n) if (prev[j] != NONE && (end < 0 || prev[j] > prev[end])) end = j
        if (end < 0) return null
        val at = IntArray(m)
        at[m - 1] = end
        for (i in m - 1 downTo 1) at[i - 1] = parent[i * n + at[i]]
        val span = at[m - 1] - at[0] + 1
        val runsStartWords = (0 until m).all { i -> (i > 0 && at[i - 1] == at[i] - 1) || l.isStart(at[i]) }
        if (span > m * 3 && !(m >= 4 && runsStartWords)) return null
        val quality = prev[end] - m * (WORD_BONUS + RUN_BONUS)
        return Hit(FUZZY + MAX_ADJUST + quality.coerceAtLeast(-MAX_ADJUST), runs(at))
    }

    /** The query is within one edit (insert, delete, substitute or swap) of a prefix of some word. */
    private fun typo(l: Folded, q: String, s: Scratch): Hit? {
        val t = l.text
        val m = q.length
        for (w in l.starts.indices) {
            val start = l.starts[w]
            val cols = minOf(m + 1, t.length - start)
            if (cols < m - 1) continue
            val d = s.dist
            val width = cols + 1
            for (j in 0..cols) d[j] = j
            for (i in 1..m) {
                d[i * width] = i
                var rowMin = i
                for (j in 1..cols) {
                    val cost = if (q[i - 1] == t[start + j - 1]) 0 else 1
                    var v = minOf(d[(i - 1) * width + j] + 1, d[i * width + j - 1] + 1, d[(i - 1) * width + j - 1] + cost)
                    if (i > 1 && j > 1 && q[i - 1] == t[start + j - 2] && q[i - 2] == t[start + j - 1]) {
                        v = minOf(v, d[(i - 2) * width + j - 2] + 1)
                    }
                    d[i * width + j] = v
                    if (v < rowMin) rowMin = v
                }
                if (rowMin > 1) break
                if (i == m) {
                    for (len in m downTo m - 1) if (len <= cols && d[m * width + len] <= 1) return typoHit(w, start, len)
                    if (m + 1 <= cols && d[m * width + m + 1] <= 1) return typoHit(w, start, m + 1)
                }
            }
        }
        return null
    }

    private fun typoHit(word: Int, start: Int, length: Int) = Hit(TYPO - word.coerceAtMost(MAX_ADJUST), intArrayOf(start, start + length))

    private fun bonus(l: Folded, j: Int) = if (l.isStart(j)) WORD_BONUS else 0

    private fun isSubsequence(q: String, t: String): Boolean {
        var i = 0
        for (c in t) if (c == q[i] && ++i == q.length) return true
        return false
    }

    /** Matched positions grouped into [start, end) runs. */
    private fun runs(at: IntArray): IntArray {
        val out = ArrayList<Int>()
        for (p in at) {
            if (out.isNotEmpty() && out.last() == p) out[out.size - 1] = p + 1 else { out += p; out += p + 1 }
        }
        return out.toIntArray()
    }

    /** Reusable buffers for one [search] call. */
    private class Scratch(queryLength: Int, maxLength: Int) {
        val prev = IntArray(maxLength)
        val cur = IntArray(maxLength)
        val parent = IntArray(queryLength * maxLength)
        val dist = IntArray((queryLength + 1) * (queryLength + 2))
    }

    private companion object {
        const val EXACT = 1000
        const val PREFIX = 900
        const val WORD_PREFIX = 800
        const val INITIALS = 700
        const val SUBSTRING = 600
        const val FUZZY = 400
        const val TYPO = 300

        /** Adjustments within a tier stay below this, so tiers never overlap. */
        const val MAX_ADJUST = 99
        const val MULTI_WORD_PENALTY = 50
        const val KEYWORD_PENALTY = 450
        const val TYPO_MIN_LENGTH = 4
        const val WORD_BONUS = 6
        const val RUN_BONUS = 4
        const val NONE = Int.MIN_VALUE / 4
    }
}

/**
 * Folded [text] for matching: one entry per folded character, with [srcStart]/[srcEnd] (exclusive) giving the original
 * characters it came from, and [starts] the indices that begin a word.
 */
internal class Folded(val text: String, private val srcStart: IntArray, private val srcEnd: IntArray, val starts: IntArray) {
    private val startFlags = BooleanArray(text.length).also { f -> starts.forEach { f[it] = true } }

    fun isStart(i: Int) = startFlags[i]

    /** The words between word starts, e.g. the separate words of a query. */
    fun words(): List<String> = starts.indices.map { i -> text.substring(starts[i], if (i + 1 < starts.size) starts[i + 1] else text.length) }

    /** Maps folded [start, end) pairs to inclusive ranges of the original text, merging neighbours. */
    fun toOriginal(positions: IntArray): List<IntRange> {
        val out = ArrayList<IntRange>()
        for (p in positions.indices step 2) {
            for (k in positions[p] until positions[p + 1]) {
                val last = out.lastOrNull()
                if (last != null && srcStart[k] <= last.last + 1) {
                    if (srcEnd[k] - 1 > last.last) out[out.size - 1] = last.first until srcEnd[k]
                } else {
                    out += srcStart[k] until srcEnd[k]
                }
            }
        }
        return out
    }
}

/**
 * Folds [s] for matching (see [AppSearch]). With [splitWords], camelCase and letter/digit boundaries also start words;
 * otherwise only separators do.
 */
internal fun fold(s: String, splitWords: Boolean): Folded {
    val text = StringBuilder(s.length)
    var srcStart = IntArray(s.length + 4)
    var srcEnd = IntArray(s.length + 4)
    val starts = ArrayList<Int>()
    var prevKind = Kind.SEPARATOR
    var i = 0
    while (i < s.length) {
        val cp = s.codePointAt(i)
        val next = i + Character.charCount(cp)
        val kind = kindOf(cp)
        if (kind != Kind.SEPARATOR) {
            val before = text.length
            appendFolded(text, cp)
            if (text.length > before) {
                if (text.length > srcStart.size) {
                    srcStart = srcStart.copyOf(text.length * 2)
                    srcEnd = srcEnd.copyOf(text.length * 2)
                }
                for (k in before until text.length) { srcStart[k] = i; srcEnd[k] = next }
                val nextKind = if (next < s.length) kindOf(s.codePointAt(next)) else Kind.SEPARATOR
                if (prevKind == Kind.SEPARATOR || splitWords && isBoundary(prevKind, kind, nextKind)) starts += before
            }
            // A dropped diacritic is highlighted with the letter it belongs to.
            if (text.length == before && before > 0 && srcEnd[before - 1] == i) srcEnd[before - 1] = next
            if (kind != Kind.MARK) prevKind = kind
        } else {
            prevKind = Kind.SEPARATOR
        }
        i = next
    }
    return Folded(text.toString(), srcStart.copyOf(text.length), srcEnd.copyOf(text.length), starts.toIntArray())
}

private enum class Kind { SEPARATOR, LOWER, UPPER, DIGIT, OTHER_LETTER, MARK }

private fun kindOf(cp: Int): Kind = when {
    Character.isDigit(cp) -> Kind.DIGIT
    Character.isUpperCase(cp) || Character.isTitleCase(cp) -> Kind.UPPER
    Character.isLowerCase(cp) -> Kind.LOWER
    Character.isLetter(cp) -> Kind.OTHER_LETTER
    isMark(cp) -> Kind.MARK
    else -> Kind.SEPARATOR
}

/** "whatsA" → A starts a word; "HBOMax" → M does (an upper case letter followed by lower case after capitals); "Note8" → 8. */
private fun isBoundary(prev: Kind, cur: Kind, next: Kind): Boolean = when {
    cur == Kind.UPPER -> prev == Kind.LOWER || prev == Kind.UPPER && next == Kind.LOWER || prev == Kind.DIGIT
    cur == Kind.DIGIT -> prev != Kind.DIGIT
    cur == Kind.LOWER || cur == Kind.OTHER_LETTER -> prev == Kind.DIGIT
    else -> false
}

private fun isMark(cp: Int): Boolean = when (Character.getType(cp).toByte()) {
    Character.NON_SPACING_MARK, Character.COMBINING_SPACING_MARK, Character.ENCLOSING_MARK -> true
    else -> false
}

/** Combining diacritics that are dropped (é → e). Marks of scripts such as Devanagari are kept: they are letters there. */
private fun isDiacritic(cp: Int): Boolean =
    cp in 0x0300..0x036F || cp in 0x1AB0..0x1AFF || cp in 0x1DC0..0x1DFF || cp in 0x20D0..0x20FF || cp in 0xFE20..0xFE2F

private fun appendFolded(out: StringBuilder, cp: Int) {
    if (cp < 0x80) {
        out.append(if (cp in 'A'.code..'Z'.code) (cp + 32).toChar() else cp.toChar())
        return
    }
    if (isDiacritic(cp)) return
    val decomposed = Normalizer.normalize(String(Character.toChars(cp)), Normalizer.Form.NFD)
    val kept = StringBuilder(decomposed.length)
    var i = 0
    while (i < decomposed.length) {
        val c = decomposed.codePointAt(i)
        if (!isDiacritic(c)) kept.appendCodePoint(Character.toLowerCase(c))
        i += Character.charCount(c)
    }
    // Recompose what is left so, for example, Hangul syllables stay whole.
    out.append(if (kept.length > 1) Normalizer.normalize(kept, Normalizer.Form.NFC) else kept)
}
