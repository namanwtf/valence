package io.github.namanwtf.valence.data

/**
 * An icon the person chose for one app (D31): a drawable of an installed icon pack, kept as `pack/drawable`. Package names
 * and drawable names can hold neither a slash nor anything outside these characters, so the text is checked as it is read
 * back (from settings or a backup) and anything else is dropped.
 */
data class IconChoice(val pack: String, val drawable: String) {
    override fun toString() = "$pack/$drawable"

    companion object {
        private val PACKAGE = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+")
        private val DRAWABLE = Regex("[A-Za-z0-9_]+")
        private const val MAX = 300

        /** Whether [name] can be a drawable's name (letters, digits and underscores). */
        fun isDrawableName(name: String): Boolean = name.length < MAX && DRAWABLE.matches(name)

        fun parse(text: String): IconChoice? {
            if (text.length > MAX) return null
            val at = text.indexOf('/')
            if (at <= 0 || at != text.lastIndexOf('/')) return null
            val pack = text.substring(0, at)
            val drawable = text.substring(at + 1)
            return if (PACKAGE.matches(pack) && DRAWABLE.matches(drawable)) IconChoice(pack, drawable) else null
        }
    }
}
