package io.github.namanwtf.valence.core.iconpack

/** What an icon pack gives one app: its own drawable, the app's icon on the pack's background, or nothing. */
sealed interface PackIcon {
    /** The pack draws this app: [drawable] is the name of one of the pack's drawables. */
    data class Drawn(val drawable: String) : PackIcon

    /**
     * The pack has no icon for this app, but says how to dress any icon: the app's own icon, scaled by [scale], on [back],
     * cut by [mask] and covered by [upon]. Each is the name of one of the pack's drawables, or null when the pack has none.
     */
    data class Dressed(val back: String?, val mask: String?, val upon: String?, val scale: Float) : PackIcon

    /** The pack has nothing for this app: it keeps Valence's own icon. */
    data object None : PackIcon
}

/** How an icon pack's appfilter applies to apps. Pure: the pack's drawables are looked up through [exists]. */
object PackIcons {
    /**
     * The pack's icon for [component] (`pkg/cls`, any form [AppFilter.drawableFor] takes), on [dayOfMonth] (1..31) for packs
     * with dynamic calendar icons. A drawable the appfilter names but the pack lacks ([exists] false) is passed over: first
     * the calendar icon of the day, then the app's own entry, then the pack's background rules, then nothing.
     */
    fun resolve(filter: AppFilter, component: String, dayOfMonth: Int, exists: (String) -> Boolean): PackIcon {
        val candidates = listOfNotNull(
            if (dayOfMonth in 1..31) filter.calendarDrawableFor(component, dayOfMonth) else null,
            filter.drawableFor(component),
        )
        candidates.firstOrNull(exists)?.let { return PackIcon.Drawn(it) }
        return dress(filter, component, exists)
    }

    /** The pack's background rules for an app it does not draw, keeping only the images the pack has. */
    fun dress(filter: AppFilter, component: String, exists: (String) -> Boolean): PackIcon {
        val backs = filter.backImages.filter(exists)
        val back = if (backs.isEmpty()) null else backs[pick(component, backs.size)]
        val mask = filter.mask?.takeIf(exists)
        val upon = filter.upon?.takeIf(exists)
        if (back == null && mask == null && upon == null) return PackIcon.None
        return PackIcon.Dressed(back, mask, upon, filter.scale)
    }

    /**
     * Which of [count] backgrounds an app gets: always the same one for the same app (so icons do not change from one start to
     * the next), spread over all of them. Uses the flattened component, so `pkg/.Main` and `pkg/pkg.Main` agree.
     */
    fun pick(component: String, count: Int): Int {
        require(count > 0) { "no backgrounds to pick from" }
        val key = AppFilter.flatten(component) ?: component
        return Math.floorMod(key.hashCode(), count)
    }

    /**
     * Where the app's own icon goes on a pack background of [sizePx]: a centred square [scale] times the size, as
     * `left, top, right, bottom`. Never larger than the background, never empty.
     */
    fun scaledBounds(sizePx: Int, scale: Float): IntArray {
        val s = (sizePx * scale.coerceIn(0.1f, 1f)).toInt().coerceIn(1, sizePx.coerceAtLeast(1))
        val left = (sizePx - s) / 2
        return intArrayOf(left, left, left + s, left + s)
    }
}
