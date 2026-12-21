package io.github.namanwtf.valence.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * The two kinds of screen a home layout is made for. COVER: a phone, or a foldable folded (smallest width under 600 dp).
 * INNER: an unfolded foldable or a tablet. Each has its own layout; see [HomeDoc.linked].
 */
@Serializable
enum class ScreenClass { COVER, INNER }

/** A home screen grid of one page: columns by rows of cells. A file with a grid out of range is read clamped into it. */
@Serializable(with = GridSerializer::class)
data class Grid(val columns: Int, val rows: Int) {
    init {
        require(columns in SIZES && rows in SIZES) { "grid out of range: ${columns}x$rows" }
    }

    val cells: Int get() = columns * rows

    companion object {
        /** The columns and rows a grid can have. */
        val SIZES = 2..12
    }
}

/** An app of a user profile: the flattened component ("package/class") and the profile's serial number. */
@Serializable
data class AppKey(val component: String, val user: Long = 0) {
    val packageName: String get() = component.substringBefore('/')
    override fun toString() = "$component#$user"
}

/** Something on the home screen or in the dock. Written as a JSON object with a "type" (see [ItemSerializer]). */
@Serializable(with = ItemSerializer::class)
sealed interface Item {
    val id: String
}

@Serializable
@SerialName("app")
data class AppItem(override val id: String, val app: AppKey) : Item

/** A pinned shortcut (LauncherApps deep shortcut) of an app. */
@Serializable
@SerialName("shortcut")
data class ShortcutItem(
    override val id: String,
    val packageName: String,
    val shortcutId: String,
    val user: Long = 0,
    val label: String = "",
) : Item

@Serializable
@SerialName("folder")
data class FolderItem(override val id: String, val title: String, val apps: List<AppKey>) : Item

/**
 * An item that takes a block of cells sized per screen class: a widget, or a stack of widgets. [spans] holds a size per screen
 * class (a widget resized on the inner screen keeps its own size on the cover screen); [unknownSpans] holds the sizes a file has
 * for screen classes this version does not know, kept as they were read and written back (see [ItemSerializer]).
 */
sealed interface SpannedItem : Item {
    val spans: Map<ScreenClass, Span>
    val unknownSpans: Map<String, JsonElement>

    /** The app widget ids this item hosts: one for a widget, the stack's own for a stack. */
    val appWidgetIds: List<Int>

    /** This item with its [spans] replaced; [unknownSpans] and everything else are kept. */
    fun withSpans(spans: Map<ScreenClass, Span>): SpannedItem
}

/**
 * A widget. One app widget id serves both screens (only one is visible at a time); its size is kept per screen class, so
 * a widget resized on the inner screen keeps its own size on the cover screen.
 */
@Serializable
@SerialName("widget")
data class WidgetItem(
    override val id: String,
    val appWidgetId: Int,
    val provider: String,
    val user: Long = 0,
    @Serializable(with = ScreenSpansSerializer::class)
    override val spans: Map<ScreenClass, Span> = emptyMap(),
    @Transient override val unknownSpans: Map<String, JsonElement> = emptyMap(), // read and written by ItemSerializer
) : SpannedItem {
    override val appWidgetIds: List<Int> get() = listOf(appWidgetId)
    override fun withSpans(spans: Map<ScreenClass, Span>): WidgetItem = copy(spans = spans)
}

/**
 * A stack of widgets sharing one footprint on the home screen, one shown at a time (Pixel's widget stacks). [stack] holds the
 * widgets in order and which is shown; [spans] is the footprint's size per screen class, as for a [WidgetItem]. A stack is never
 * empty in a consistent document: a repair turns a stack of one into a plain widget and drops an empty one (see HomeEdits).
 */
@Serializable
@SerialName("widgetstack")
data class WidgetStackItem(
    override val id: String,
    val stack: WidgetStack = WidgetStack(),
    @Serializable(with = ScreenSpansSerializer::class)
    override val spans: Map<ScreenClass, Span> = emptyMap(),
    @Transient override val unknownSpans: Map<String, JsonElement> = emptyMap(), // read and written by ItemSerializer
) : SpannedItem {
    override val appWidgetIds: List<Int> get() = stack.appWidgetIds
    override fun withSpans(spans: Map<ScreenClass, Span>): WidgetStackItem = copy(spans = spans)
}

/**
 * An item of a type this version does not know (written by a newer one), or one it cannot read. It is kept as it was read and
 * written back unchanged, keeps its place, and is not shown.
 */
data class UnknownItem(override val id: String, val json: JsonObject) : Item

@Serializable
data class Cell(val page: Int, val col: Int, val row: Int)

/** How many cells an item takes. A file with a span under 1x1 is read as 1x1. */
@Serializable(with = SpanSerializer::class)
data class Span(val cols: Int = 1, val rows: Int = 1) {
    init {
        require(cols >= 1 && rows >= 1) { "span must be at least 1x1" }
    }
}

/** This span clamped to what the largest grid can hold ([Grid.SIZES]): the most a widget's size is kept as. */
fun Span.withinLargestGrid(): Span = Span(cols.coerceAtMost(Grid.SIZES.last), rows.coerceAtMost(Grid.SIZES.last))

/** An item placed on a page. */
@Serializable
data class Placed(val itemId: String, val cell: Cell, val span: Span = Span())

/**
 * The home layout of one screen class. [dock] has exactly [Grid]-independent [dockSlots] entries; null is an empty slot. A file
 * whose dock does not match its slots is read repaired (see [ScreenLayoutSerializer]).
 */
@Serializable(with = ScreenLayoutSerializer::class)
data class ScreenLayout(
    val grid: Grid,
    val dockSlots: Int,
    val pages: Int = 1,
    val placed: List<Placed> = emptyList(),
    val dock: List<String?> = List(dockSlots) { null },
) {
    init {
        require(dockSlots in DOCK_SLOTS) { "dock slots out of range: $dockSlots" }
        require(dock.size == dockSlots) { "dock has ${dock.size} entries for $dockSlots slots" }
        require(pages >= 1) { "at least one page" }
    }

    fun placedOn(page: Int): List<Placed> = placed.filter { it.cell.page == page }

    fun find(itemId: String): Placed? = placed.firstOrNull { it.itemId == itemId }

    /** Whether this screen shows [itemId], on a page or in the dock. */
    fun shows(itemId: String): Boolean = find(itemId) != null || itemId in dock

    /** Every item id this screen shows, on pages and in the dock. */
    fun itemIds(): Set<String> = placed.mapTo(LinkedHashSet()) { it.itemId } + dock.filterNotNull()

    companion object {
        /** The sizes a dock can have. */
        val DOCK_SLOTS = 0..9
    }
}

/**
 * Everything the home screen shows, for both screen classes: the persisted document (see LayoutStore in the app).
 *
 * [v] is the format version, always written. [linked]: when true, the screen that was not edited follows the one that was, in
 * reading order (see [Linking]). [unknownScreens]: the layouts a file has for screen classes this version does not know, kept
 * as they were read and written back. Read it with [loadHomeDoc] and write it with [encodeHomeDoc] (see [HomeDocSerializer]).
 */
@Serializable(with = HomeDocSerializer::class)
data class HomeDoc(
    val v: Int = 1,
    val linked: Boolean = false,
    val items: Map<String, Item> = emptyMap(),
    val screens: Map<ScreenClass, ScreenLayout> = Defaults.screens(),
    val unknownScreens: Map<String, JsonElement> = emptyMap(),
) {
    fun screen(c: ScreenClass): ScreenLayout = screens[c] ?: Defaults.screen(c)

    fun withScreen(c: ScreenClass, layout: ScreenLayout): HomeDoc = copy(screens = screens + (c to layout))
}

object Defaults {
    /** Cover: a phone grid. Inner: one page is one pane; two panes are shown side by side (a spread) where there is room. */
    fun screen(c: ScreenClass): ScreenLayout = when (c) {
        ScreenClass.COVER -> ScreenLayout(grid = Grid(4, 6), dockSlots = 4)
        ScreenClass.INNER -> ScreenLayout(grid = Grid(4, 5), dockSlots = 6, pages = 2)
    }

    fun screens(): Map<ScreenClass, ScreenLayout> = ScreenClass.entries.associateWith { screen(it) }
}
