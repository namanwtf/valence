package io.github.namanwtf.valence.data

import android.content.Context
import android.content.SharedPreferences
import io.github.namanwtf.valence.core.Gesture
import io.github.namanwtf.valence.core.GestureAction
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** How the home screen looks and behaves. Everything defaults to quiet: no badges, no new icons added by themselves. */
data class Look(
    /** Light, dark, black or following the system. */
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    /** The app's typeface. */
    val appFont: AppFont = AppFont.DM_SANS,
    /** A chosen accent colour (opaque ARGB), or null to follow the wallpaper's Material You colours. */
    val accentColor: Int? = null,
    val iconShape: IconShape = IconShape.SYSTEM,
    val themedIcons: Boolean = false,
    /** Labels under the icons on the home screen. */
    val showLabels: Boolean = true,
    /** Labels under the icons in the dock (off by default, as on Pixel). */
    val dockLabels: Boolean = false,
    /** Labels under the icons in the app drawer. */
    val drawerLabels: Boolean = true,
    /** Label text size, as a percent of the normal size (80..120). */
    val labelSizePercent: Int = 100,
    /** Labels may wrap to a second line instead of being cut off at one. */
    val twoLineLabels: Boolean = false,
    val iconSizePercent: Int = 100,
    /** The icon pack's package, or null for Valence's own icons. */
    val iconPack: String? = null,
    val hiddenApps: Set<String> = emptySet(),
    /** Apps the person renamed: [io.github.namanwtf.valence.core.AppKey] as text to the name they chose. */
    val appNames: Map<String, String> = emptyMap(),
    /** Icons the person chose for single apps: app key as text to `pack/drawable` ([IconChoice]). */
    val iconChoices: Map<String, String> = emptyMap(),
    /** What each home screen gesture does (D37); a gesture left out does its default ([GestureAction.DEFAULTS]). */
    val gestures: Map<Gesture, GestureAction> = GestureAction.DEFAULTS,
    val searchAtBottom: Boolean = false,
    /** The search bar on the home screen. Off hides it (the drawer still has its own search). */
    val searchBar: Boolean = true,
    /** The look of the home search bar: a filled pill, a filled rounded rectangle, or a thin outline. */
    val searchStyle: SearchBarStyle = SearchBarStyle.PILL,
    /** Hide the status bar while the home screen is shown (it slides back on a swipe down). */
    val hideStatusBar: Boolean = false,
    /** A rounded panel behind the dock. */
    val dockBackground: Boolean = false,
    /** The dock panel's opacity, 0..100, when [dockBackground] is on. */
    val dockOpacity: Int = 60,
    /** Empty dock slots show the apps opened most often lately (counted on this phone only), the way a Pixel does. */
    val dockPredictions: Boolean = false,
    /** The Now page, left of the first home page. Shows nothing until a Cosmos memory app (Engram) provides cards. */
    val nowPage: Boolean = true,
    /** Sample cards on the Now page, to try it without Engram. Offered only in test builds. */
    val demoCards: Boolean = false,
    /** The drawer shows a row of the apps opened most often lately (counted on this phone only). */
    val suggestions: Boolean = true,
    /** The order the drawer lists apps in. */
    val drawerSort: DrawerSort = DrawerSort.AZ,
    /** Columns in the drawer grid, or 0 to choose by screen width (so a folded and an unfolded screen each fit well). */
    val drawerColumns: Int = 0,
    /** The drawer background's opacity, 0..100; 100 is the solid surface (as before). */
    val drawerOpacity: Int = 100,
    /** The drawer's search also looks in Engram's memories (asked over Cosmos Link, only while searching). */
    val memorySearch: Boolean = true,
    /** The drawer's search also finds people in the phone's contacts (asks for contacts access when turned on). */
    val contactSearch: Boolean = false,
    /** At a Glance shows the next calendar event (asks for calendar access when turned on). */
    val glanceCalendar: Boolean = false,
    /** Nothing on the home screens can be moved, removed, resized or added while this is on (apps still open). */
    val lockLayout: Boolean = false,
    /** The wallpaper moves a little as the home pages are swiped, as on Pixel phones. */
    val wallpaperScroll: Boolean = true,
    /** The home pages wrap around (Lawnchair's infinite scroll): swiping past the last goes to the first, and back. */
    val infiniteScroll: Boolean = false,
    /** An app installed from now on gets an icon on the home screen, as on Pixel phones. */
    val addNewApps: Boolean = true,
    /** A notification dot shows how many notifications the app has, not just that it has some. */
    val dotCount: Boolean = false,
    /** A notification dot takes the accent colour the app set on its notification, instead of the theme's. */
    val dotColor: Boolean = false,
    /** An app's long-press menu shows its notifications' title and text at the top. Kept in memory only, never on disk. */
    val notifPreviews: Boolean = false,
    /** How many columns an open folder shows, or 0 to choose by the screen (3 folded, 4 unfolded). */
    val folderColumns: Int = 0,
    /** The open folder's background opacity, as a percent (MIN_FOLDER_OPACITY..100). */
    val folderOpacity: Int = 100,
    /** The tint of a folder's background: the theme's own, or one of the accent container tones. */
    val folderTint: FolderTint = FolderTint.THEME,
    /** How a folder's icon previews the apps inside: a small grid, or a stack. */
    val folderPreview: FolderPreview = FolderPreview.GRID,
    /** The first-run compatibility report was shown. */
    val compatSeen: Boolean = false,
)

/** What [gesture] does. */
fun Look.action(gesture: Gesture): GestureAction = gestures[gesture] ?: GestureAction.DEFAULTS.getValue(gesture)

/** Some gesture needs Valence's accessibility service (to lock, open recents, take a screenshot or show the power menu). */
val Look.gesturesNeedService: Boolean get() = Gesture.entries.any { action(it).needsService }

/** Settings, in one small SharedPreferences file; observed as a flow by the UI. */
class Prefs(private val context: Context) {
    private val sp: SharedPreferences = context.getSharedPreferences("valence", Context.MODE_PRIVATE)
    private val _look = MutableStateFlow(read())
    val look: StateFlow<Look> = _look

    private fun read() = Look(
        themeMode = runCatching { ThemeMode.valueOf(sp.getString("themeMode", null) ?: "") }.getOrDefault(ThemeMode.SYSTEM),
        appFont = runCatching { AppFont.valueOf(sp.getString("appFont", null) ?: "") }.getOrDefault(AppFont.DM_SANS),
        // 0 (transparent) is the "no accent, follow the wallpaper" marker; any stored opaque colour wins
        accentColor = sp.getInt("accentColor", 0).takeIf { it != 0 },
        iconShape = runCatching { IconShape.valueOf(sp.getString("iconShape", null) ?: "") }.getOrDefault(IconShape.SYSTEM),
        themedIcons = sp.getBoolean("themedIcons", false),
        showLabels = sp.getBoolean("showLabels", true),
        dockLabels = sp.getBoolean("dockLabels", false),
        drawerLabels = sp.getBoolean("drawerLabels", true),
        labelSizePercent = sp.getInt("labelSizePercent", 100).coerceIn(80, 120),
        twoLineLabels = sp.getBoolean("twoLineLabels", false),
        iconSizePercent = sp.getInt("iconSizePercent", 100).coerceIn(70, 130),
        iconPack = sp.getString("iconPack", null)?.takeIf { it.isNotEmpty() },
        hiddenApps = sp.getStringSet("hiddenApps", emptySet())!!.toSet(),
        appNames = pairs(sp.getStringSet("appNames", emptySet())!!),
        iconChoices = pairs(sp.getStringSet("iconChoices", emptySet())!!).filterValues { IconChoice.parse(it) != null },
        gestures = readGestures(),
        searchAtBottom = sp.getBoolean("searchAtBottom", false),
        searchBar = sp.getBoolean("searchBar", true),
        searchStyle = runCatching { SearchBarStyle.valueOf(sp.getString("searchStyle", null) ?: "") }.getOrDefault(SearchBarStyle.PILL),
        hideStatusBar = sp.getBoolean("hideStatusBar", false),
        dockBackground = sp.getBoolean("dockBackground", false),
        dockOpacity = sp.getInt("dockOpacity", 60).coerceIn(0, 100),
        dockPredictions = sp.getBoolean("dockPredictions", false),
        nowPage = sp.getBoolean("nowPage", true),
        demoCards = sp.getBoolean("demoCards", false),
        suggestions = sp.getBoolean("suggestions", true),
        drawerSort = runCatching { DrawerSort.valueOf(sp.getString("drawerSort", null) ?: "") }.getOrDefault(DrawerSort.AZ),
        drawerColumns = sp.getInt("drawerColumns", 0).let { if (it in DRAWER_COLUMNS) it else 0 },
        drawerOpacity = sp.getInt("drawerOpacity", 100).coerceIn(MIN_DRAWER_OPACITY, 100),
        memorySearch = sp.getBoolean("memorySearch", true),
        glanceCalendar = sp.getBoolean("glanceCalendar", false),
        contactSearch = sp.getBoolean("contactSearch", false),
        lockLayout = sp.getBoolean("lockLayout", false),
        wallpaperScroll = sp.getBoolean("wallpaperScroll", true),
        infiniteScroll = sp.getBoolean("infiniteScroll", false),
        addNewApps = sp.getBoolean("addNewApps", true),
        dotCount = sp.getBoolean("dotCount", false),
        dotColor = sp.getBoolean("dotColor", false),
        notifPreviews = sp.getBoolean("notifPreviews", false),
        folderColumns = sp.getInt("folderColumns", 0).let { if (it in FOLDER_COLUMNS) it else 0 },
        folderOpacity = sp.getInt("folderOpacity", 100).coerceIn(MIN_FOLDER_OPACITY, 100),
        folderTint = runCatching { FolderTint.valueOf(sp.getString("folderTint", null) ?: "") }.getOrDefault(FolderTint.THEME),
        folderPreview = runCatching { FolderPreview.valueOf(sp.getString("folderPreview", null) ?: "") }.getOrDefault(FolderPreview.GRID),
        compatSeen = sp.getBoolean("compatSeen", false),
    )

    private fun readGestures(): Map<Gesture, GestureAction> = Gesture.entries.associateWith { g ->
        sp.getString("gesture." + g.key, null)?.let { GestureAction.parse(it) } ?: when (g) {
            // before any gesture could be chosen: the swipe-down choice (or, before that, on or off) still counts
            Gesture.SWIPE_DOWN -> (
                sp.getString("swipeDown", null)?.let { n -> SwipeDown.entries.firstOrNull { it.name == n } }
                    ?: if (sp.getBoolean("swipeDownForNotifications", true)) SwipeDown.NOTIFICATIONS else SwipeDown.NOTHING
                ).action
            // and "Double-tap to lock" was on while Valence's lock service was
            Gesture.DOUBLE_TAP -> if (io.github.namanwtf.valence.lock.ScreenLock.isOn(context)) GestureAction(GestureAction.Kind.LOCK) else GestureAction.NOTHING
            else -> GestureAction.DEFAULTS.getValue(g)
        }
    }

    /** Changes the settings; safe from any thread (an icon pack that cannot be read is dropped from the icon worker). */
    @Synchronized
    fun update(change: (Look) -> Look) {
        val before = _look.value
        val next = change(before)
        // the lock service runs only while some gesture needs it: turned on, Android asks the person to allow it once
        if (next.gesturesNeedService != before.gesturesNeedService) io.github.namanwtf.valence.lock.ScreenLock.setOn(context, next.gesturesNeedService)
        sp.edit()
            .putString("themeMode", next.themeMode.name)
            .putString("appFont", next.appFont.name)
            .putInt("accentColor", next.accentColor ?: 0)
            .putString("iconShape", next.iconShape.name)
            .putBoolean("themedIcons", next.themedIcons)
            .putBoolean("showLabels", next.showLabels)
            .putBoolean("dockLabels", next.dockLabels)
            .putBoolean("drawerLabels", next.drawerLabels)
            .putInt("labelSizePercent", next.labelSizePercent)
            .putBoolean("twoLineLabels", next.twoLineLabels)
            .putInt("iconSizePercent", next.iconSizePercent)
            .putString("iconPack", next.iconPack)
            .putStringSet("hiddenApps", next.hiddenApps)
            .putStringSet("appNames", next.appNames.mapTo(HashSet()) { (k, v) -> k + NAME_SEPARATOR + v })
            .putStringSet("iconChoices", next.iconChoices.mapTo(HashSet()) { (k, v) -> k + NAME_SEPARATOR + v })
            .apply { for (g in Gesture.entries) putString("gesture." + g.key, next.action(g).encode()) }
            .putBoolean("searchAtBottom", next.searchAtBottom)
            .putBoolean("searchBar", next.searchBar)
            .putString("searchStyle", next.searchStyle.name)
            .putBoolean("hideStatusBar", next.hideStatusBar)
            .putBoolean("dockBackground", next.dockBackground)
            .putInt("dockOpacity", next.dockOpacity)
            .putBoolean("dockPredictions", next.dockPredictions)
            .putBoolean("nowPage", next.nowPage)
            .putBoolean("demoCards", next.demoCards)
            .putBoolean("suggestions", next.suggestions)
            .putString("drawerSort", next.drawerSort.name)
            .putInt("drawerColumns", next.drawerColumns)
            .putInt("drawerOpacity", next.drawerOpacity)
            .putBoolean("memorySearch", next.memorySearch)
            .putBoolean("glanceCalendar", next.glanceCalendar)
            .putBoolean("contactSearch", next.contactSearch)
            .putBoolean("lockLayout", next.lockLayout)
            .putBoolean("wallpaperScroll", next.wallpaperScroll)
            .putBoolean("infiniteScroll", next.infiniteScroll)
            .putBoolean("addNewApps", next.addNewApps)
            .putBoolean("dotCount", next.dotCount)
            .putBoolean("dotColor", next.dotColor)
            .putBoolean("notifPreviews", next.notifPreviews)
            .putInt("folderColumns", next.folderColumns)
            .putInt("folderOpacity", next.folderOpacity)
            .putString("folderTint", next.folderTint.name)
            .putString("folderPreview", next.folderPreview.name)
            .putBoolean("compatSeen", next.compatSeen)
            .apply()
        _look.value = next
    }
}

// between an app and its name in the stored set: a character no app key or typed name holds
private const val NAME_SEPARATOR = '\u001F'

/** The longest name an app can be given. */
const val MAX_APP_NAME = 40

/**
 * An app's name as the person typed it, made safe to keep: control characters (a pasted line break, the separator) are
 * left out, spaces trimmed, and at most [MAX_APP_NAME] characters kept without cutting an emoji in half.
 */
fun cleanAppName(name: String): String {
    val plain = buildString { name.codePoints().forEach { if (!Character.isISOControl(it)) appendCodePoint(it) } }.trim()
    if (plain.length <= MAX_APP_NAME) return plain
    var end = MAX_APP_NAME
    if (Character.isHighSurrogate(plain[end - 1])) end--
    return plain.substring(0, end).trim()
}

/** The order the drawer lists its apps in. */
enum class DrawerSort { AZ, MOST_USED, NEWEST, BY_CATEGORY }

/** Whether the app follows the system theme, or is forced light, dark, or black (a true-black dark, for OLED screens). */
enum class ThemeMode { SYSTEM, LIGHT, DARK, BLACK }

/** The app's typeface: Valence's bundled DM Sans, or the phone's own system font. */
enum class AppFont { DM_SANS, SYSTEM }

/**
 * The look of the home search bar: a filled pill (the default), a filled rounded rectangle, or a transparent bar with a
 * thin outline. Only its shape and fill change — it searches the same.
 */
enum class SearchBarStyle { PILL, RECTANGLE, OUTLINE }

/**
 * The accent colours the setting offers as swatches (name to opaque ARGB seed). A hue only: the theme builds the light and
 * dark accent roles from it. "From wallpaper" (the null choice) is offered alongside these, not in this list.
 */
val ACCENT_PRESETS: List<Pair<String, Int>> = listOf(
    "Blue" to 0xFF1A73E8.toInt(),
    "Teal" to 0xFF008577.toInt(),
    "Green" to 0xFF3B873E.toInt(),
    "Lime" to 0xFF7CB342.toInt(),
    "Amber" to 0xFFE8A000.toInt(),
    "Orange" to 0xFFE8590C.toInt(),
    "Red" to 0xFFD93025.toInt(),
    "Rose" to 0xFFD81B60.toInt(),
    "Violet" to 0xFF7C4DFF.toInt(),
    "Indigo" to 0xFF3F51B5.toInt(),
)

/** The lowest drawer background opacity the setting offers, so the drawer stays legible. */
const val MIN_DRAWER_OPACITY = 40

/** The fixed drawer column counts the setting offers; 0 (outside this range) means choose by screen width. */
val DRAWER_COLUMNS = 3..8

/** The lowest open-folder background opacity the setting offers, so the folder stays legible. */
const val MIN_FOLDER_OPACITY = 50

/** The fixed open-folder column counts the setting offers; 0 (outside this range) means choose by the screen. */
val FOLDER_COLUMNS = 3..6

/** A folder background's tint: the theme's own surface tone, or one of the accent container tones. */
enum class FolderTint { THEME, PRIMARY, SECONDARY, TERTIARY }

/** How a folder's icon previews the apps inside. */
enum class FolderPreview { GRID, STACK }

/** What a swipe down did before every gesture could be given any action (D29); read from older settings and backups. */
enum class SwipeDown {
    NOTIFICATIONS, QUICK_SETTINGS, SEARCH, NOTHING;

    val action: GestureAction get() = when (this) {
        NOTIFICATIONS -> GestureAction(GestureAction.Kind.NOTIFICATIONS)
        QUICK_SETTINGS -> GestureAction(GestureAction.Kind.QUICK_SETTINGS)
        SEARCH -> GestureAction(GestureAction.Kind.SEARCH)
        NOTHING -> GestureAction.NOTHING
    }

    companion object {
        /** The older choice that does the same as [a], for backups read by older versions; null when there is none. */
        fun of(a: GestureAction): SwipeDown? = when (a.kind) {
            GestureAction.Kind.NOTIFICATIONS -> NOTIFICATIONS
            GestureAction.Kind.QUICK_SETTINGS -> QUICK_SETTINGS
            GestureAction.Kind.SEARCH -> SEARCH
            GestureAction.Kind.NOTHING -> NOTHING
            else -> null
        }
    }
}

// app key and value, kept as one string each in a string set
private fun pairs(entries: Set<String>): Map<String, String> = entries.mapNotNull { e ->
    val at = e.indexOf(NAME_SEPARATOR)
    if (at <= 0 || at == e.length - 1) null else e.substring(0, at) to e.substring(at + 1)
}.toMap()
