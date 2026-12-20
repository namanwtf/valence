package io.github.namanwtf.valence.core

/** A gesture on the home screen that the person can give an action to (D37). [key] is how it is stored and backed up. */
enum class Gesture(val key: String) {
    DOUBLE_TAP("doubleTap"),
    SWIPE_UP("swipeUp"),
    SWIPE_DOWN("swipeDown"),
    /** The home button (or the home gesture) pressed while the home screen is already showing its first page. */
    HOME_BUTTON("homeButton"),
    ;

    companion object {
        fun ofKey(key: String): Gesture? = entries.firstOrNull { it.key == key }
    }
}

/**
 * What a gesture does. [app] is set only for [Kind.APP]: the app's key as text ([AppKey.toString]).
 *
 * Stored as one string: the kind's name, or `APP:` and the app's key.
 */
data class GestureAction(val kind: Kind, val app: String? = null) {
    enum class Kind {
        NOTHING,
        DRAWER,
        SEARCH,
        NOTIFICATIONS,
        QUICK_SETTINGS,
        /** The page left of the home screen (Engram). */
        NOW,
        LOCK,
        RECENTS,
        SCREENSHOT,
        POWER_MENU,
        APP,
    }

    /** Android lets a launcher do this only through an accessibility service (Valence's, which does nothing else). */
    val needsService: Boolean get() = kind == Kind.LOCK || kind == Kind.RECENTS || kind == Kind.SCREENSHOT || kind == Kind.POWER_MENU

    fun encode(): String = if (kind == Kind.APP) "APP:$app" else kind.name

    companion object {
        val NOTHING = GestureAction(Kind.NOTHING)

        /** What each gesture does until the person chooses: as on Pixel phones. */
        val DEFAULTS: Map<Gesture, GestureAction> = mapOf(
            Gesture.DOUBLE_TAP to NOTHING,
            Gesture.SWIPE_UP to GestureAction(Kind.DRAWER),
            Gesture.SWIPE_DOWN to GestureAction(Kind.NOTIFICATIONS),
            Gesture.HOME_BUTTON to NOTHING,
        )

        fun app(key: String) = GestureAction(Kind.APP, key)

        /** The action [text] names, or null when it names none this version knows (or an app key that cannot be one). */
        fun parse(text: String): GestureAction? {
            if (text.startsWith("APP:")) {
                val key = text.removePrefix("APP:")
                return if (key.isNotEmpty() && key.length <= 1024 && key.none { it.isISOControl() }) app(key) else null
            }
            val kind = Kind.entries.firstOrNull { it.name == text } ?: return null
            return if (kind == Kind.APP) null else GestureAction(kind)
        }

        /** Gesture keys to stored actions, read leniently: an unknown gesture or action is left out (its default stays). */
        fun parseAll(stored: Map<String, String>): Map<Gesture, GestureAction> = buildMap {
            for ((k, v) in stored) {
                val g = Gesture.ofKey(k) ?: continue
                val a = parse(v) ?: continue
                put(g, a)
            }
        }

        fun encodeAll(actions: Map<Gesture, GestureAction>): Map<String, String> =
            actions.entries.associate { (g, a) -> g.key to a.encode() }
    }
}
