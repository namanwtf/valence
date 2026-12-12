package io.github.namanwtf.valence.core.search

import java.text.BreakIterator
import java.text.Normalizer
import java.util.Locale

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
 * Labels and query are folded the same way: Unicode NFKD (ligatures and fullwidth forms become plain letters) with
 * accents dropped (é → e, Arabic harakat, Hebrew points, tatweel), lowercase, a few letters spelled out (ł → l,
 * ß → ss, æ → ae, ...), and punctuation or whitespace treated as separators. Labels also gain word starts at camelCase
 * and letter/digit boundaries ("WhatsApp" → whats·app, "Note8" → note·8).
 *
 * Tiers, best first: exact, label prefix, word-start prefix, initials ("gm" → Google Maps), substring, in-order fuzzy
 * subsequence, and one-typo word prefix (same first letter) for queries of four or more characters. A one-letter query
 * only matches the exact, prefix and word-start tiers, unless it is a Han, kana or Hangul character, which is a word
 * on its own and also matches as a substring. Keywords match queries of three or more characters, in the exact
 * to substring tiers, and always rank below every label match; the package name words every app shares (com,
 * android, google, ...) are ignored. Queries are cut to 64 characters, and fuzzy and typo matching look at the first
 * 128 characters of a label.
 *
 * Normalised forms are computed once here, so [search] does little per-candidate allocation. An instance is immutable
 * and safe to share between threads.
 */
class AppSearch<T>(candidates: List<Candidate<T>>) {
    private class Entry<T>(val candidate: Candidate<T>, val label: Folded, val keywords: List<Folded>)

    private val entries: List<Entry<T>> = candidates.map { c ->
        val keywords = c.keywords.map { k ->
            fold(k.split(NON_WORD).filterNot { it.lowercase() in STOP_WORDS }.joinToString(" "), splitWords = true)
        }
        Entry(c, fold(c.label, splitWords = true, graphemes = true), keywords.filter { it.text.isNotEmpty() })
    }
    private val scanLength = minOf(entries.maxOfOrNull { it.label.text.length } ?: 0, MAX_SCAN)

    /** The best [limit] matches for [query], best first; empty for a blank query. */
    fun search(query: String, limit: Int = 50): List<Match<T>> {
        if (limit <= 0) return emptyList()
        val cut = if (query.length <= MAX_QUERY) MAX_QUERY else MAX_QUERY - (if (query[MAX_QUERY - 1].isHighSurrogate()) 1 else 0)
        val q = fold(query.take(cut), splitWords = false)
        if (q.text.isEmpty()) return emptyList()
        val tokens = q.words()
        val scratch = Scratch(minOf(q.text.length, scanLength + 1), scanLength) // longer queries match nothing
        val found = ArrayList<Pair<Entry<T>, Match<T>>>()
        for (e in entries) {
            val hit = matchLabel(e.label, q.text, tokens, scratch)
            var best = hit?.let { Match(e.candidate.value, it.score, e.label.toOriginal(it.positions)) }
            if (best == null && q.text.length >= KEYWORD_MIN_LENGTH) {
                val score = e.keywords.maxOfOrNull { matchKeyword(it, q.text, tokens) ?: 0 } ?: 0
                if (score > 0) best = Match(e.candidate.value, score, emptyList())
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
        if (q.length < 2 && !isWholeWord(q[0])) return null
        initials(l, q)?.let { return it }
        val at = t.indexOf(q)
        if (at >= 0) return Hit(score(SUBSTRING, at), intArrayOf(at, at + q.length))
        fuzzy(l, q, s)?.let { return it }
        return if (q.length >= TYPO_MIN_LENGTH) typo(l, q, s) else null
    }

    /** A keyword hit scores in its own band below every label tier: exact, then prefix, word prefix, substring. */
    private fun matchKeyword(k: Folded, q: String, tokens: List<String>): Int? {
        val t = k.text
        val rank = when {
            t == q -> 0
            t.startsWith(q) -> 1
            wordPrefix(k, q, tokens) != null -> 2
            t.contains(q) -> 3
            else -> return null
        }
        return KEYWORD - rank * 10
    }

    /** The query (or each of its words, in order) starts a word of the label. */
    private fun wordPrefix(l: Folded, q: String, tokens: List<String>): Hit? {
        val t = l.text
        for (i in l.starts.indices) {
            val start = l.starts[i]
            if (t.startsWith(q, start)) return Hit(score(WORD_PREFIX, i), intArrayOf(start, start + q.length))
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
        return Hit(score(WORD_PREFIX, MULTI_WORD_PENALTY), positions)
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
        return Hit(score(INITIALS, skipped * 5), positions)
    }

    /**
     * All query characters appear in order. Scored by dynamic programming: word starts and runs earn a bonus, each
     * skipped character costs one. Rejected when the match is too scattered: the span may be at most three times the
     * query length, unless the query has four or more characters and every run of the match begins a word.
     */
    private fun fuzzy(l: Folded, q: String, s: Scratch): Hit? {
        val t = l.text
        val n = minOf(t.length, MAX_SCAN)
        val m = q.length
        if (m < 2 || m > n || !isSubsequence(q, t, n)) return null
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
        return Hit(score(FUZZY, m * (WORD_BONUS + RUN_BONUS) - prev[end]), runs(at))
    }

    /** The query is within one edit (insert, delete, substitute or swap) of a prefix of some word, first letter kept. */
    private fun typo(l: Folded, q: String, s: Scratch): Hit? {
        val t = l.text
        val n = minOf(t.length, MAX_SCAN)
        val m = q.length
        for (w in l.starts.indices) {
            val start = l.starts[w]
            if (start >= n) break
            val cols = minOf(m + 1, n - start)
            if (cols < m - 1 || t[start] != q[0]) continue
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

    private fun typoHit(word: Int, start: Int, length: Int) = Hit(score(TYPO, word), intArrayOf(start, start + length))

    /** A score in [tier]'s band: [penalty] is clamped so it never reaches the band below. */
    private fun score(tier: Int, penalty: Int) = tier - penalty.coerceIn(0, MAX_ADJUST)

    private fun bonus(l: Folded, j: Int) = if (l.isStart(j)) WORD_BONUS else 0

    /** Han, kana and Hangul characters stand for whole words or syllables, so one of them may match mid-label. */
    private fun isWholeWord(c: Char) = when (Character.UnicodeScript.of(c.code)) {
        Character.UnicodeScript.HAN, Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA,
        Character.UnicodeScript.HANGUL -> true
        else -> false
    }

    private fun isSubsequence(q: String, t: String, n: Int): Boolean {
        var i = 0
        for (j in 0 until n) if (t[j] == q[i] && ++i == q.length) return true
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
        const val FUZZY = 500
        const val TYPO = 400
        const val KEYWORD = 300

        /** Each tier scores in (tier - 100, tier]: penalties are clamped to this, so tiers never overlap. */
        const val MAX_ADJUST = 99
        const val MULTI_WORD_PENALTY = 50
        const val TYPO_MIN_LENGTH = 4
        const val KEYWORD_MIN_LENGTH = 3
        const val MAX_QUERY = 64
        const val MAX_SCAN = 128
        val NON_WORD = Regex("[^\\p{L}\\p{N}]+")
        val STOP_WORDS = setOf("com", "org", "net", "android", "google", "app", "apps")
        const val WORD_BONUS = 6
        const val RUN_BONUS = 4
        const val NONE = Int.MIN_VALUE / 4
    }
}

/**
 * Folded [text] for matching: one entry per folded character, with [srcStart]/[srcEnd] (exclusive) giving the original
 * characters it came from, and [starts] the indices that begin a word.
 */
internal class Folded(
    val text: String,
    private val srcStart: IntArray,
    private val srcEnd: IntArray,
    val starts: IntArray,
    /** Grapheme boundaries of the original text (length + 1 flags), or null when every character is its own grapheme. */
    private val graphemes: BooleanArray? = null,
) {
    private val startFlags = BooleanArray(text.length).also { f -> starts.forEach { f[it] = true } }

    fun isStart(i: Int) = startFlags[i]

    /** The words between word starts, e.g. the separate words of a query. */
    fun words(): List<String> = starts.indices.map { i -> text.substring(starts[i], if (i + 1 < starts.size) starts[i + 1] else text.length) }

    /** Maps folded [start, end) pairs to inclusive ranges of the original text, whole graphemes, merging neighbours. */
    fun toOriginal(positions: IntArray): List<IntRange> {
        val out = ArrayList<IntRange>()
        for (p in positions.indices step 2) {
            for (k in positions[p] until positions[p + 1]) {
                var from = srcStart[k]
                var to = srcEnd[k]
                if (graphemes != null) {
                    while (!graphemes[from]) from--
                    while (!graphemes[to]) to++
                }
                val last = out.lastOrNull()
                if (last != null && from <= last.last + 1) {
                    if (to - 1 > last.last) out[out.size - 1] = last.first until to
                } else {
                    out += from until to
                }
            }
        }
        return out
    }
}

/**
 * Folds [s] for matching (see [AppSearch]). With [splitWords], camelCase and letter/digit boundaries also start words;
 * otherwise only separators do. With [graphemes], highlight ranges are widened to whole graphemes.
 */
internal fun fold(s: String, splitWords: Boolean, graphemes: Boolean = false): Folded {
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
            if (text.length == before) {
                // A dropped accent is highlighted with the letter it belongs to.
                if (before > 0 && srcEnd[before - 1] == i) srcEnd[before - 1] = next
            } else if (kind != Kind.MARK) {
                prevKind = kind
            }
        } else {
            prevKind = Kind.SEPARATOR
        }
        i = next
    }
    val clusters = if (graphemes && s.any { it.code >= 0x300 }) graphemeBoundaries(s) else null
    return Folded(text.toString(), srcStart.copyOf(text.length), srcEnd.copyOf(text.length), starts.toIntArray(), clusters)
}

private fun graphemeBoundaries(s: String): BooleanArray {
    val flags = BooleanArray(s.length + 1)
    val it = BreakIterator.getCharacterInstance(Locale.ROOT)
    it.setText(s)
    var b = it.first()
    while (b != BreakIterator.DONE) { flags[b] = true; b = it.next() }
    return flags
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

/**
 * Accents that are dropped: combining diacritics (é → e), Arabic harakat and tatweel, Hebrew points. Marks of scripts
 * such as Devanagari are kept: they are letters there.
 */
private fun isAccent(cp: Int): Boolean =
    cp in 0x0300..0x036F || cp in 0x1AB0..0x1AFF || cp in 0x1DC0..0x1DFF || cp in 0x20D0..0x20FF || cp in 0xFE20..0xFE2F ||
        cp in 0x064B..0x065F || cp == 0x0670 || cp == 0x0640 || cp in 0x0591..0x05C7

/** Letters NFKD leaves alone that people type as plain Latin. */
private fun spelledOut(lower: Int): String? = when (lower) {
    'ı'.code -> "i"
    'ł'.code -> "l"
    'ø'.code -> "o"
    'đ'.code -> "d"
    'ß'.code -> "ss"
    'æ'.code -> "ae"
    'œ'.code -> "oe"
    'þ'.code -> "th"
    else -> null
}

private fun appendFolded(out: StringBuilder, cp: Int) {
    if (cp < 0x80) {
        out.append(if (cp in 'A'.code..'Z'.code) (cp + 32).toChar() else cp.toChar())
        return
    }
    if (isAccent(cp)) return
    val decomposed = Normalizer.normalize(String(Character.toChars(cp)), Normalizer.Form.NFKD)
    val kept = StringBuilder(decomposed.length + 1)
    var i = 0
    while (i < decomposed.length) {
        val c = decomposed.codePointAt(i)
        i += Character.charCount(c)
        if (isAccent(c) || kindOf(c) == Kind.SEPARATOR) continue // e.g. the spaces inside a ligature such as U+FDFA
        val lower = Character.toLowerCase(c)
        val spelled = spelledOut(lower)
        if (spelled != null) kept.append(spelled) else kept.appendCodePoint(lower)
    }
    // Recompose what is left so, for example, Hangul syllables stay whole.
    out.append(if (kept.length > 1) Normalizer.normalize(kept, Normalizer.Form.NFC) else kept)
}
