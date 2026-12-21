package io.github.namanwtf.valence.core

import kotlinx.serialization.Serializable

/** One widget bound inside a stack: its host-assigned app widget id, its provider component, and the user profile. */
@Serializable
data class StackWidget(val appWidgetId: Int, val provider: String, val user: Long = 0)

/**
 * An ordered set of widgets that share one footprint on the home screen, one shown at a time: a Pixel-style widget stack.
 * [current] is the index of the shown widget. It is stored as written (a file may carry one out of range); every reader resolves
 * it through [currentIndex], which is always a valid index when there is a widget, and every operation here returns a stack whose
 * [current] is already in range. No app widget id ever appears twice ([add] folds a repeat into the one already there).
 */
@Serializable
data class WidgetStack(
    val widgets: List<StackWidget> = emptyList(),
    val current: Int = 0,
) {
    val size: Int get() = widgets.size
    val isEmpty: Boolean get() = widgets.isEmpty()

    /** The index [current] resolves to: clamped into the widgets, or 0 when there are none. */
    val currentIndex: Int get() = if (widgets.isEmpty()) 0 else current.coerceIn(0, widgets.lastIndex)

    /** The shown widget, or null when the stack is empty. */
    val currentWidget: StackWidget? get() = widgets.getOrNull(currentIndex)

    /** Every app widget id in the stack, in order. */
    val appWidgetIds: List<Int> get() = widgets.map { it.appWidgetId }

    /** This stack with [current] brought into range (0 when empty), so what is written matches what is shown. */
    fun normalised(): WidgetStack = if (current == currentIndex) this else copy(current = currentIndex)

    /** Adds [widget] at the end and shows it; if its app widget id is already here, shows that one instead and adds nothing. */
    fun add(widget: StackWidget): WidgetStack {
        val at = widgets.indexOfFirst { it.appWidgetId == widget.appWidgetId }
        return if (at >= 0) copy(current = at) else WidgetStack(widgets + widget, widgets.size)
    }

    /** Drops the widget at [index] (no change when out of range), keeping the same widget shown where it can. */
    fun removeAt(index: Int): WidgetStack {
        if (index !in widgets.indices) return normalised()
        val rest = widgets.toMutableList().apply { removeAt(index) }
        val cur = currentIndex
        val next = when {
            rest.isEmpty() -> 0
            index < cur -> cur - 1 // the shown widget shifted left
            index == cur -> cur.coerceAtMost(rest.lastIndex) // the shown widget went; show the one that took its slot (or the new last)
            else -> cur // a widget after the shown one went
        }
        return WidgetStack(rest, next)
    }

    /** Drops the widget with [appWidgetId] if it is in the stack. */
    fun remove(appWidgetId: Int): WidgetStack {
        val at = widgets.indexOfFirst { it.appWidgetId == appWidgetId }
        return if (at < 0) normalised() else removeAt(at)
    }

    /** Moves the widget at [from] to [to] (both brought into range), following it so the same widget stays shown. */
    fun move(from: Int, to: Int): WidgetStack {
        if (widgets.size < 2) return normalised()
        val f = from.coerceIn(widgets.indices)
        val t = to.coerceIn(widgets.indices)
        if (f == t) return normalised()
        val shown = currentWidget
        val list = widgets.toMutableList().apply { add(t, removeAt(f)) }
        val next = list.indexOfFirst { it.appWidgetId == shown?.appWidgetId }
        return WidgetStack(list, if (next >= 0) next else currentIndex)
    }

    /** Shows the widget at [index] (brought into range). */
    fun show(index: Int): WidgetStack =
        if (widgets.isEmpty()) normalised() else copy(current = index.coerceIn(0, widgets.lastIndex))

    /** Shows the next widget, wrapping past the last to the first. */
    fun next(): WidgetStack = if (widgets.size < 2) normalised() else copy(current = (currentIndex + 1).mod(widgets.size))

    /** Shows the previous widget, wrapping before the first to the last. */
    fun previous(): WidgetStack = if (widgets.size < 2) normalised() else copy(current = (currentIndex - 1).mod(widgets.size))

    companion object {
        fun of(vararg widgets: StackWidget): WidgetStack = WidgetStack(widgets.toList(), 0)
    }
}
