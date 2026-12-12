package io.github.namanwtf.valence.core

/** A rectangle in dp, left/top inclusive. */
data class RectDp(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
}

/** How a foldable is held, from Jetpack WindowManager's FoldingFeature (state, orientation). */
enum class Posture {
    /** No fold, or fully open and flat. */
    FLAT,

    /** Half open with a vertical hinge, like a book. */
    BOOK,

    /** Half open with a horizontal hinge, standing on a table. */
    TABLETOP,
}

/** What the window manager says about a fold inside the window (all in window dp). */
data class Fold(val bounds: RectDp, val vertical: Boolean, val halfOpened: Boolean, val separating: Boolean)

/**
 * How the home screen splits the window: one pane, or two panes side by side (vertical gutter) or stacked (horizontal gutter).
 * [first] is the left (or top) pane, [second] the right (or bottom) one, [gutter] what lies between them.
 */
data class PaneSplit(val posture: Posture, val first: RectDp, val second: RectDp?, val gutter: RectDp?, val sideBySide: Boolean)

object FoldPolicy {
    /** Android's large-screen breakpoint (smallest width): from 600 dp a window is a tablet or an unfolded foldable. */
    const val INNER_MIN_SMALLEST_WIDTH_DP = 600

    /** A gutter for two panes with no hinge between them (a flat inner screen or a tablet), in dp. */
    const val DEFAULT_GUTTER_DP = 24f

    /** Two home pages side by side need at least this width (two 4-column panes of about 76 dp per column, plus gutters). */
    const val SPREAD_MIN_WIDTH_DP = 640f

    fun screenClass(smallestWidthDp: Int): ScreenClass =
        if (smallestWidthDp >= INNER_MIN_SMALLEST_WIDTH_DP) ScreenClass.INNER else ScreenClass.COVER

    fun posture(fold: Fold?): Posture = when {
        fold == null || !fold.halfOpened -> Posture.FLAT
        fold.vertical -> Posture.BOOK
        else -> Posture.TABLETOP
    }

    /**
     * Splits a window of [widthDp] x [heightDp] for the inner screen. A separating fold (a hinge, or a fold that is half open)
     * becomes the gutter, so nothing is drawn across it; without one, a wide window gets two panes with a default gutter.
     * Tabletop stacks the panes: the top one for things to look at, the bottom one for things to touch.
     */
    fun split(screen: ScreenClass, widthDp: Float, heightDp: Float, fold: Fold?): PaneSplit {
        val whole = RectDp(0f, 0f, widthDp, heightDp)
        val posture = posture(fold)
        if (fold != null && (fold.separating || fold.halfOpened)) {
            val b = fold.bounds
            return if (fold.vertical) {
                val gutter = widen(RectDp(b.left, 0f, b.right, heightDp), vertical = true)
                PaneSplit(posture, RectDp(0f, 0f, gutter.left, heightDp), RectDp(gutter.right, 0f, widthDp, heightDp), gutter, sideBySide = true)
            } else {
                val gutter = widen(RectDp(0f, b.top, widthDp, b.bottom), vertical = false)
                PaneSplit(posture, RectDp(0f, 0f, widthDp, gutter.top), RectDp(0f, gutter.bottom, widthDp, heightDp), gutter, sideBySide = false)
            }
        }
        if (screen == ScreenClass.INNER && widthDp >= SPREAD_MIN_WIDTH_DP) {
            val mid = widthDp / 2
            val gutter = RectDp(mid - DEFAULT_GUTTER_DP / 2, 0f, mid + DEFAULT_GUTTER_DP / 2, heightDp)
            return PaneSplit(posture, RectDp(0f, 0f, gutter.left, heightDp), RectDp(gutter.right, 0f, widthDp, heightDp), gutter, sideBySide = true)
        }
        return PaneSplit(posture, whole, null, null, sideBySide = false)
    }

    /** A hinge that is a thin line (a flexible screen's fold) still gets a gutter of at least [DEFAULT_GUTTER_DP]. */
    private fun widen(r: RectDp, vertical: Boolean): RectDp {
        val size = if (vertical) r.width else r.height
        if (size >= DEFAULT_GUTTER_DP) return r
        val grow = (DEFAULT_GUTTER_DP - size) / 2
        return if (vertical) r.copy(left = r.left - grow, right = r.right + grow) else r.copy(top = r.top - grow, bottom = r.bottom + grow)
    }
}
