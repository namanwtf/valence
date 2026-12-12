package io.github.namanwtf.valence.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * The two kinds of screen a home layout is made for. COVER: a phone, or a foldable folded (smallest width under 600 dp).
 * INNER: an unfolded foldable or a tablet. Each has its own layout; see [HomeDoc.linked].
 */
@Serializable
enum class ScreenClass { COVER, INNER }

/** A home screen grid of one page: columns by rows of cells. */
@Serializable
data class Grid(val columns: Int, val rows: Int) {
    init {
        require(columns in 2..12 && rows in 2..12) { "grid out of range: ${columns}x$rows" }
    }

    val cells: Int get() = columns * rows
}

/** An app of a user profile: the flattened component ("package/class") and the profile's serial number. */
@Serializable
data class AppKey(val component: String, val user: Long = 0) {
    val packageName: String get() = component.substringBefore('/')
    override fun toString() = "$component#$user"
}

/** Something on the home screen or in the dock. */
@Serializable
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
    val spans: Map<ScreenClass, Span> = emptyMap(),
) : Item

@Serializable
data class Cell(val page: Int, val col: Int, val row: Int)

@Serializable
data class Span(val cols: Int = 1, val rows: Int = 1) {
    init {
        require(cols >= 1 && rows >= 1) { "span must be at least 1x1" }
    }
}

/** An item placed on a page. */
@Serializable
data class Placed(val itemId: String, val cell: Cell, val span: Span = Span())

/** The home layout of one screen class. [dock] has exactly [Grid]-independent [dockSlots] entries; null is an empty slot. */
@Serializable
data class ScreenLayout(
    val grid: Grid,
    val dockSlots: Int,
    val pages: Int = 1,
    val placed: List<Placed> = emptyList(),
    val dock: List<String?> = List(dockSlots) { null },
) {
    init {
        require(dockSlots in 0..9) { "dock slots out of range: $dockSlots" }
        require(dock.size == dockSlots) { "dock has ${dock.size} entries for $dockSlots slots" }
        require(pages >= 1) { "at least one page" }
    }

    fun placedOn(page: Int): List<Placed> = placed.filter { it.cell.page == page }

    fun find(itemId: String): Placed? = placed.firstOrNull { it.itemId == itemId }

    /** Every item id this screen shows, on pages and in the dock. */
    fun itemIds(): Set<String> = placed.mapTo(LinkedHashSet()) { it.itemId } + dock.filterNotNull()
}

/**
 * Everything the home screen shows, for both screen classes: the persisted document (see LayoutStore in the app).
 *
 * [linked]: when true, the screen that was not edited follows the one that was, in reading order (see [Linking]).
 */
@Serializable
data class HomeDoc(
    val v: Int = 1,
    val linked: Boolean = false,
    val items: Map<String, Item> = emptyMap(),
    val screens: Map<ScreenClass, ScreenLayout> = Defaults.screens(),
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
