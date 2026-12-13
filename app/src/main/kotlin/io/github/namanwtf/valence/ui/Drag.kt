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
import androidx.compose.ui.graphics.graphicsLayer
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

    /** The icon just let go, for the tile it became to glide from there into its place; null once it has. */
    var landing by mutableStateOf<Landing?>(null)
        private set

    /** Something larger than an icon (a widget) is carried. */
    val carryingWide: Boolean
        get() = iconHeightPx > iconSizePx * 1.2f || iconSizePx > iconHeightPx * 1.2f

    /** How much larger the carried copy is drawn: an icon a little, a widget (already large) only just. */
    val liftScale: Float get() = if (carryingWide) 1.03f else LIFT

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
        landing = null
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

    /** The ids of the items on the home screen now; read as an icon is let go (see [Landing.before]). */
    var itemIds: () -> Set<String> = { emptySet() }

    fun drop() {
        val what = source ?: return
        val where = hover
        // an icon that lands (or goes back where it was) glides from under the finger; one removed simply goes
        landing = if (where == Hover.OnRemove || carryingWide) null else when (what) {
            is DragSource.HomeItem -> Landing(what.itemId, pointer + grab, liftScale, android.os.SystemClock.uptimeMillis(), emptySet())
            // an app new to the home screen has no item yet: the landing names the app, and the items already there are
            // left out, so other icons of the same app stay where they are
            is DragSource.DrawerApp -> Landing(what.app.key, pointer + grab, liftScale, android.os.SystemClock.uptimeMillis(), itemIds())
            is DragSource.FolderApp -> Landing(what.app.key, pointer + grab, liftScale, android.os.SystemClock.uptimeMillis(), itemIds())
        }
        clear()
        onDrop(what, where)
    }

    /** The tile that took [l] is in place. */
    fun settled(l: Landing) {
        if (landing === l) landing = null
    }

    fun cancel() = clear()

    private fun clear() {
        source = null
        icon = null
        pointerId = null
    }
}

/**
 * Where a dropped icon's floating copy was ([from], its top left in the root) and how much larger it was drawn. [key] is
 * the item, or for an app new to the home screen the app; then [before] holds the items that were there already, which it
 * is not.
 */
class Landing(val key: Any, val from: Offset, val scale: Float, val at: Long, val before: Set<String>) {
    fun isFor(itemId: String, app: Any?): Boolean = key == itemId || (app != null && key == app && itemId !in before)
}

private const val LIFT = 1.12f

/**
 * A landing first seen by its tile later than this is not played: the tile it was for never came (it went into a folder,
 * or off screen). It is decided once per landing, so a glide under way is not cut short.
 */
private const val LANDING_MS = 600L

val LocalDrag = compositionLocalOf<DragController?> { null }

/** The landing [itemId] (an app's icon also by its [app]) is to glide in from, or null. */
@Composable
fun landingFor(itemId: String, app: Any? = null): Landing? {
    val l = LocalDrag.current?.landing ?: return null
    if (!l.isFor(itemId, app)) return null
    val fresh = remember(l) { android.os.SystemClock.uptimeMillis() - l.at <= LANDING_MS }
    return l.takeIf { fresh }
}

/**
 * On a home screen icon: when the icon carried there is let go, the icon glides from where its floating copy was and
 * shrinks back to its size, instead of appearing in place. Read while drawing, so nothing recomposes per frame. Whatever
 * holds the icon must not clip it while it glides (see [Tile]'s settling).
 */
@Composable
fun Modifier.settles(itemId: String, app: Any? = null): Modifier {
    val drag = LocalDrag.current ?: return this
    val l = landingFor(itemId, app) ?: return this
    val place = remember(l) { mutableStateOf<Offset?>(null) }
    val p = remember(l) { androidx.compose.animation.core.Animatable(0f) }
    androidx.compose.runtime.LaunchedEffect(l) {
        p.animateTo(1f, androidx.compose.animation.core.spring(dampingRatio = 0.72f, stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow))
        drag.settled(l)
    }
    return onGloballyPositioned { place.value = it.positionInRoot() }.graphicsLayer {
        val at = place.value
        if (at == null) {
            // not laid out yet: hidden for that one frame rather than shown in place and then thrown back
            alpha = 0f
            return@graphicsLayer
        }
        val t = p.value
        val s = l.scale + (1f - l.scale) * t
        scaleX = s
        scaleY = s
        translationX = (l.from.x - at.x) * (1f - t)
        translationY = (l.from.y - at.y) * (1f - t)
    }
}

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
