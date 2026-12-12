package io.github.namanwtf.valence.core.iconpack

/**
 * The contents of an icon pack's `appfilter.xml`, the format shared by Nova, ADW, Lawnchair and most icon packs.
 *
 * Most packs ship it compiled, as `res/xml/appfilter.xml`; the Android side reads that one with `XmlResourceParser`
 * into this same model. [parse] handles the plain text copy many packs also put in `assets/`.
 *
 * Components are keyed in flattened form, `package/fully.qualified.Class`.
 */
class AppFilter internal constructor(
    /** Drawable name per flattened component, in file order; for a component listed twice the first entry wins. */
    val drawables: Map<String, String>,
    /** Drawable name prefix per flattened component for dynamic calendar icons (the day of month 1..31 is appended). */
    val calendars: Map<String, String>,
    /** `<iconback>` images, in order, for drawing unthemed icons on a pack background. */
    val backImages: List<String>,
    /** `<iconmask>` image that cuts unthemed icons to the pack's shape, if any. */
    val mask: String?,
    /** `<iconupon>` image drawn over unthemed icons, if any. */
    val upon: String?,
    /** `<scale factor>` for unthemed icons drawn on [backImages]: a plain decimal in 0.1..2, otherwise 1. */
    val scale: Float,
) {
    /** The drawable for [component] (`pkg/cls`, `pkg/.Short` or `ComponentInfo{pkg/cls}`), or null if the pack has none. */
    fun drawableFor(component: String): String? = flatten(component)?.let(drawables::get)

    /** The calendar drawable prefix for [component], or null if it has no dynamic calendar icon. */
    fun calendarPrefixFor(component: String): String? = flatten(component)?.let(calendars::get)

    /** The calendar drawable for [component] on [dayOfMonth] (1..31), e.g. `calendar_12`, or null. */
    fun calendarDrawableFor(component: String, dayOfMonth: Int): String? {
        require(dayOfMonth in 1..31) { "day of month out of range: $dayOfMonth" }
        return calendarPrefixFor(component)?.let { it + dayOfMonth }
    }

    companion object {
        private val JAVA_NAME = Regex("[\\p{L}\\p{N}_$]+(\\.[\\p{L}\\p{N}_$]+)*")
        private val DECIMAL = Regex("\\d{1,3}(\\.\\d{0,6})?|\\.\\d{1,6}")

        /**
         * Parses an `appfilter.xml`. Never throws on bad input: malformed or incomplete entries are skipped.
         *
         * This is a small tolerant tag scanner rather than a full XML parser: many packs ship files a strict parser
         * rejects (unescaped `&`, stray tags), and the JDK's StAX is not available on Android. It never processes DTDs,
         * so external entities (XXE) and entity expansion attacks are impossible: a `<!DOCTYPE>` is skipped, and an
         * attribute that uses any entity besides the five predefined ones and character references is dropped.
         *
         * Parsing takes time linear in the input, but callers should still cap the input (8 MB is far more than any real
         * pack needs) and parse off the main thread.
         */
        fun parse(xml: String): AppFilter = fromElements(scanTags(xml).map { it.name to it.attributes })

        /**
         * Builds the model from elements already read by another parser (the compiled `res/xml/appfilter.xml`, read with
         * Android's `XmlResourceParser`): each a tag name and its attributes. Names are matched without regard to case, and
         * the same rules as [parse] apply to the values.
         */
        fun fromElements(elements: Sequence<Pair<String, Map<String, String>>>): AppFilter {
            val drawables = LinkedHashMap<String, String>()
            val calendars = LinkedHashMap<String, String>()
            val backs = ArrayList<String>()
            var mask: String? = null
            var upon: String? = null
            var scale: Float? = null
            for ((name, attributes) in elements) {
                val a = if (attributes.keys.all { it == it.lowercase() }) attributes else attributes.mapKeys { it.key.lowercase() }
                when (name.lowercase()) {
                    "item" -> {
                        val component = a["component"]?.let(::flatten) ?: continue
                        val drawable = a["drawable"]?.trim()?.takeIf { it.isNotEmpty() } ?: continue
                        drawables.putIfAbsent(component, drawable)
                    }
                    "calendar" -> {
                        val component = a["component"]?.let(::flatten) ?: continue
                        val prefix = a["prefix"]?.trim()?.takeIf { it.isNotEmpty() } ?: continue
                        calendars.putIfAbsent(component, prefix)
                    }
                    "iconback" -> backs += images(a)
                    "iconmask" -> if (mask == null) mask = images(a).firstOrNull()
                    "iconupon" -> if (upon == null) upon = images(a).firstOrNull()
                    "scale" -> if (scale == null) {
                        scale = a["factor"]?.trim()?.replace(',', '.')?.takeIf(DECIMAL::matches)?.toFloat()?.takeIf { it in 0.1f..2f }
                    }
                }
            }
            return AppFilter(drawables, calendars, backs.distinct(), mask, upon, scale ?: 1f)
        }

        /**
         * Flattens a component to `pkg/cls`: unwraps `ComponentInfo{...}`, drops whitespace (never valid in package or
         * class names) and expands a short class name (`pkg/.Main` → `pkg/pkg.Main`). Null when it is not a component.
         */
        internal fun flatten(component: String): String? {
            var c = component.filterNot { it.isWhitespace() }
            if (c.startsWith("ComponentInfo{", ignoreCase = true)) {
                if (!c.endsWith("}")) return null
                c = c.substring("ComponentInfo{".length, c.length - 1)
            }
            val slash = c.indexOf('/')
            if (slash <= 0 || slash == c.length - 1 || c.indexOf('/', slash + 1) >= 0) return null
            val pkg = c.substring(0, slash)
            val cls = c.substring(slash + 1).let { if (it.startsWith('.')) pkg + it else it }
            return if (JAVA_NAME.matches(pkg) && JAVA_NAME.matches(cls)) "$pkg/$cls" else null
        }

        /** `img1`, `img2`, ... values in numeric order; a bare `img` counts as `img0`. */
        private fun images(a: Map<String, String>): List<String> = a.entries
            .mapNotNull { (k, v) ->
                val n = if (k == "img") 0 else k.removePrefix("img").takeIf { k.startsWith("img") }?.toIntOrNull()
                n?.let { it to v.trim() }
            }
            .filter { it.second.isNotEmpty() }
            .sortedBy { it.first }
            .map { it.second }
    }
}

internal class Tag(val name: String, val attributes: Map<String, String>)

/** Start (and empty) element tags of [xml], skipping comments, CDATA, declarations, processing instructions and end tags. */
internal fun scanTags(xml: String): Sequence<Tag> = sequence {
    var i = 0
    while (true) {
        val lt = xml.indexOf('<', i)
        if (lt < 0) break
        i = when {
            xml.startsWith("<!--", lt) -> skipPast(xml, "-->", lt + 4)
            xml.startsWith("<![CDATA[", lt) -> skipPast(xml, "]]>", lt + 9)
            xml.startsWith("<!", lt) -> skipDeclaration(xml, lt + 2)
            xml.startsWith("<?", lt) -> skipPast(xml, "?>", lt + 2)
            xml.startsWith("</", lt) -> skipPast(xml, ">", lt + 2)
            else -> {
                val (tag, end) = readTag(xml, lt + 1)
                if (tag != null) yield(tag)
                end
            }
        }
    }
}

private fun skipPast(xml: String, marker: String, from: Int): Int =
    xml.indexOf(marker, from).let { if (it < 0) xml.length else it + marker.length }

/** Skips `<!DOCTYPE ...>` and similar, including an internal subset in brackets and quoted strings. */
private fun skipDeclaration(xml: String, from: Int): Int {
    var depth = 0
    var quote = 0.toChar()
    var i = from
    while (i < xml.length) {
        val c = xml[i++]
        when {
            quote != 0.toChar() -> if (c == quote) quote = 0.toChar()
            c == '"' || c == '\'' -> quote = c
            c == '[' -> depth++
            c == ']' -> depth--
            c == '>' && depth <= 0 -> return i
            c == '<' && xml.startsWith("!--", i) -> i = skipPast(xml, "-->", i + 3)
        }
    }
    return xml.length
}

/**
 * Reads a tag whose name starts at [from]. Returns the tag (null when malformed) and where scanning resumes; a tag
 * broken by a stray `<` resumes at that `<` so the next tag is not lost.
 */
private fun readTag(xml: String, from: Int): Pair<Tag?, Int> {
    var i = from
    while (i < xml.length && isNameChar(xml[i])) i++
    if (i == from) return null to from
    val name = xml.substring(from, i).lowercase()
    val attributes = HashMap<String, String>()
    var valid = true
    while (true) {
        while (i < xml.length && xml[i].isWhitespace()) i++
        if (i >= xml.length) return null to i
        when (xml[i]) {
            '>' -> return (if (valid) Tag(name, attributes) else null) to i + 1
            '/', '"', '\'' -> { i++; continue } // a stray quote is skipped
            '<' -> return null to i
        }
        val nameStart = i
        while (i < xml.length && isNameChar(xml[i])) i++
        if (i == nameStart) { valid = false; i++; continue }
        val attr = xml.substring(nameStart, i).lowercase()
        while (i < xml.length && xml[i].isWhitespace()) i++
        if (i >= xml.length || xml[i] != '=') { attributes.putIfAbsent(attr, ""); continue }
        i++
        while (i < xml.length && xml[i].isWhitespace()) i++
        if (i >= xml.length) return null to i
        val raw: String
        if (xml[i] == '"' || xml[i] == '\'') {
            val quote = xml[i]
            var close = i + 1
            while (close < xml.length && xml[close] != quote && xml[close] != '<') close++
            if (close == xml.length || xml[close] == '<') return null to close // unterminated: resume at the stray '<'
            raw = xml.substring(i + 1, close)
            i = close + 1
        } else {
            val start = i
            while (i < xml.length && !xml[i].isWhitespace() && xml[i] != '>' && xml[i] != '<' && !xml.startsWith("/>", i)) i++
            raw = xml.substring(start, i)
        }
        val value = decodeEntities(raw)
        if (value == null) valid = false else attributes.putIfAbsent(attr, value)
    }
}

/** Longest entity or character reference looked for, e.g. `#x10FFFF`. */
private const val MAX_REFERENCE = 10

private fun isNameChar(c: Char) = c.isLetterOrDigit() || c == '_' || c == '-' || c == ':' || c == '.'

/** Decodes the predefined entities and character references; null if [s] uses any other entity. A lone `&` is kept. */
private fun decodeEntities(s: String): String? {
    if ('&' !in s) return s
    val out = StringBuilder(s.length)
    var i = 0
    while (i < s.length) {
        val c = s[i]
        var semi = -1
        if (c == '&') { // look ahead at most a short reference's length, so a run of '&' stays linear
            var j = i + 1
            while (j < s.length && j - i <= MAX_REFERENCE && (s[j].isLetterOrDigit() || s[j] == '#')) j++
            if (j < s.length && s[j] == ';' && j > i + 1) semi = j
        }
        val ref = if (semi > 0) s.substring(i + 1, semi) else null
        if (ref == null) {
            out.append(c)
            i++
            continue
        }
        val decoded: Int? = when {
            ref == "amp" -> '&'.code
            ref == "lt" -> '<'.code
            ref == "gt" -> '>'.code
            ref == "quot" -> '"'.code
            ref == "apos" -> '\''.code
            ref.startsWith("#x") || ref.startsWith("#X") -> ref.substring(2).toIntOrNull(16)
            ref.startsWith("#") -> ref.substring(1).toIntOrNull()
            else -> return null
        }
        if (decoded == null || !Character.isValidCodePoint(decoded)) return null
        out.appendCodePoint(decoded)
        i = semi + 1
    }
    return out.toString()
}
