package io.github.namanwtf.valence.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.layout.onGloballyPositioned
import io.github.namanwtf.valence.core.Cell
import io.github.namanwtf.valence.core.Grid
import io.github.namanwtf.valence.data.AppInfo

/** What is being dragged: an item already on the home screen, an app picked up from the drawer, or one out of a folder. */
sealed interface DragSource {
    data class HomeItem(val itemId: String) : DragSource
    data class DrawerApp(val app: AppInfo) : DragSource
    data class FolderApp(val folderId: String, val app: AppInfo) : DragSource
}

/** Where a drag can end, in the coordinates of the home screen's root. */
sealed interface DropTarget {
    val bounds: Rect

    data class Page(val page: Int, val grid: Grid, override val bounds: Rect) : DropTarget {
        fun cellAt(p: Offset): Cell {
            val col = ((p.x - bounds.left) / (bounds.width / grid.columns)).toInt().coerceIn(0, grid.columns - 1)
            val row = ((p.y - bounds.top) / (bounds.height / grid.rows)).toInt().coerceIn(0, grid.rows - 1)
            return Cell(page = page, col = col, row = row)
        }
    }

    /** A run of dock slots starting at [firstSlot] (on a wide inner screen the dock is split at the hinge). */
    data class Dock(val firstSlot: Int, val slots: Int, override val bounds: Rect) : DropTarget {
        fun slotAt(p: Offset): Int = firstSlot + ((p.x - bounds.left) / (bounds.width / slots)).toInt().coerceIn(0, slots - 1)
    }

    data class Remove(override val bounds: Rect) : DropTarget
}

/** Where the finger is over a target, as the home screen shows it: a cell to land in, a dock slot, or the remove zone. */
sealed interface Hover {
    data class OnPage(val cell: Cell) : Hover
    data class OnDock(val slot: Int) : Hover
    data object OnRemove : Hover
}

/**
 * The drag in progress, shared by the home screen, the dock and the drawer. One drag at a time.
 *
 * A tile starts the drag; from then on the root of the home screen follows the finger ([followDrags]), so the drag goes on
 * when the tile it came from scrolls away with its page or the drawer closes under it. Targets tell where they are as they
 * are laid out ([dropTarget]); [onDrop] decides what the drop does.
 */
class DragController(private val onDrop: (DragSource, Hover?) -> Unit) {
    var source by mutableStateOf<DragSource?>(null)
        private set
    /** The finger, in root coordinates. */
    var pointer by mutableStateOf(Offset.Zero)
        private set
    var icon: (@Composable () -> Unit)? by mutableStateOf(null)
        private set
    /** The size of the icon (or widget) as it was picked up, so the floating copy matches it. */
    var iconSizePx by mutableFloatStateOf(0f)
        private set
    var iconHeightPx by mutableFloatStateOf(0f)
        private set
    /** From the finger to the icon's top left corner, so the icon stays where it was grabbed. */
    var grab by mutableStateOf(Offset.Zero)
        private set

    internal var pointerId: PointerId? = null
        private set

    // read when the finger moves, not stored: a page that scrolls, or a drawer that slides, is where it is now
    private val targets = HashMap<Any, () -> DropTarget?>()

    val active: Boolean get() = source != null
    val fromDrawer: Boolean get() = source is DragSource.DrawerApp

    fun register(key: Any, target: (() -> DropTarget?)?) {
        if (target == null) targets.remove(key) else targets[key] = target
    }

    fun start(
        what: DragSource,
        pointer: PointerId,
        at: Offset,
        iconTopLeft: Offset,
        sizePx: Float,
        heightPx: Float = sizePx,
        icon: @Composable () -> Unit,
    ) {
        source = what
        pointerId = pointer
        this.pointer = at
        grab = iconTopLeft - at
        iconSizePx = sizePx
        iconHeightPx = heightPx
        this.icon = icon
    }

    fun moveTo(at: Offset) {
        if (active) pointer = at
    }

    /** What the finger is over now, or null when it is over nothing that takes a drop. */
    val hover: Hover?
        get() {
            if (!active) return null
            val p = pointer
            val now = targets.values.mapNotNull { it() }.filter { it.bounds.contains(p) }
            // the remove zone is drawn over the pages: it wins where they overlap
            if (now.any { it is DropTarget.Remove }) return Hover.OnRemove
            return when (val t = now.firstOrNull()) {
                is DropTarget.Page -> Hover.OnPage(t.cellAt(landing(t)))
                is DropTarget.Dock -> Hover.OnDock(t.slotAt(p))
                else -> null
            }
        }

    /**
     * The point that picks the cell: the middle of the carried icon, or for something larger than a cell (a widget) the
     * middle of its top left cell, so it lands where it is seen, not where the finger holds it.
     */
    private fun landing(t: DropTarget.Page): Offset {
        val cellW = t.bounds.width / t.grid.columns
        val cellH = t.bounds.height / t.grid.rows
        return pointer + grab + Offset(minOf(iconSizePx, cellW) / 2, minOf(iconHeightPx, cellH) / 2)
    }

    /** [hover], for drawing: changes only when the finger moves onto another cell, slot or zone. */
    val hovering: Hover? by derivedStateOf { hover }

    /** Which screen edge the finger rests against (-1 left, 1 right, 0 neither), for turning the page while dragging. */
    fun edge(width: Float, band: Float): Int = when {
        !active -> 0
        pointer.x < band -> -1
        pointer.x > width - band -> 1
        else -> 0
    }

    fun drop() {
        val what = source ?: return
        val where = hover
        clear()
        onDrop(what, where)
    }

    fun cancel() = clear()

    private fun clear() {
        source = null
        icon = null
        pointerId = null
    }
}

val LocalDrag = compositionLocalOf<DragController?> { null }

/**
 * For the root of the home screen: once a drag has started, every move of its finger is the drag's, and lifting it drops.
 * Seen before any child sees it, so the pager, the drawer's list and the swipe for the drawer leave it alone.
 */
fun Modifier.followDrags(drag: DragController): Modifier = pointerInput(drag) {
    awaitPointerEventScope {
        while (true) {
            val e = awaitPointerEvent(PointerEventPass.Initial)
            val id = drag.pointerId ?: continue
            val c = e.changes.firstOrNull { it.id == id }
            if (c == null) {
                drag.cancel()
                continue
            }
            // a touch the system cancelled arrives as an up already consumed: the drag ends where it began, nothing moves
            if (!c.pressed && c.isConsumed) {
                drag.cancel()
                continue
            }
            c.consume()
            drag.moveTo(c.position)
            if (!c.pressed) drag.drop()
        }
    }
}

/**
 * Makes the element this modifier is on a place to drop on, while it is in the composition. [make] gets its bounds in the
 * root, whole even while a page is half scrolled out of view, so its cells keep their size.
 */
@Suppress("ComposableModifierFactory") // registers with the drag in progress, found through the composition
@Composable
fun Modifier.dropTarget(key: Any, make: (Rect) -> DropTarget): Modifier {
    val drag = LocalDrag.current ?: return this
    val holder = remember { CoordinatesHolder() }
    val latest by rememberUpdatedState(make)
    DisposableEffect(drag, key) {
        drag.register(key) { holder.coordinates?.takeIf { it.isAttached }?.let { latest(Rect(it.positionInRoot(), it.size.toSize())) } }
        onDispose { drag.register(key, null) }
    }
    return onGloballyPositioned { holder.coordinates = it }
}

private class CoordinatesHolder {
    var coordinates: LayoutCoordinates? = null
}
