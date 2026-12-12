package io.github.namanwtf.valence.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** How the home screen looks and behaves. Everything defaults to quiet: no badges, no new icons added by themselves. */
data class Look(
    val iconShape: IconShape = IconShape.SYSTEM,
    val themedIcons: Boolean = false,
    val showLabels: Boolean = true,
    val iconSizePercent: Int = 100,
    /** The icon pack's package, or null for Valence's own icons. */
    val iconPack: String? = null,
    val hiddenApps: Set<String> = emptySet(),
    /** Apps the person renamed: [io.github.namanwtf.valence.core.AppKey] as text to the name they chose. */
    val appNames: Map<String, String> = emptyMap(),
    /** Icons the person chose for single apps: app key as text to `pack/drawable` ([IconChoice]). */
    val iconChoices: Map<String, String> = emptyMap(),
    /** What a swipe down on the home screen does. */
    val swipeDown: SwipeDown = SwipeDown.NOTIFICATIONS,
    val searchAtBottom: Boolean = false,
    /** The Now page, left of the first home page. Shows nothing until a Cosmos memory app (Engram) provides cards. */
    val nowPage: Boolean = true,
    /** Sample cards on the Now page, to try it without Engram. Offered only in test builds. */
    val demoCards: Boolean = false,
    /** The drawer shows a row of the apps opened most often lately (counted on this phone only). */
    val suggestions: Boolean = true,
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
    /** An app installed from now on gets an icon on the home screen, as on Pixel phones. */
    val addNewApps: Boolean = true,
    /** The first-run compatibility report was shown. */
    val compatSeen: Boolean = false,
)

/** Settings, in one small SharedPreferences file; observed as a flow by the UI. */
class Prefs(context: Context) {
    private val sp: SharedPreferences = context.getSharedPreferences("valence", Context.MODE_PRIVATE)
    private val _look = MutableStateFlow(read())
    val look: StateFlow<Look> = _look

    private fun read() = Look(
        iconShape = runCatching { IconShape.valueOf(sp.getString("iconShape", null) ?: "") }.getOrDefault(IconShape.SYSTEM),
        themedIcons = sp.getBoolean("themedIcons", false),
        showLabels = sp.getBoolean("showLabels", true),
        iconSizePercent = sp.getInt("iconSizePercent", 100).coerceIn(70, 130),
        iconPack = sp.getString("iconPack", null)?.takeIf { it.isNotEmpty() },
        hiddenApps = sp.getStringSet("hiddenApps", emptySet())!!.toSet(),
        appNames = pairs(sp.getStringSet("appNames", emptySet())!!),
        iconChoices = pairs(sp.getStringSet("iconChoices", emptySet())!!).filterValues { IconChoice.parse(it) != null },
        // before there was a choice it was on or off: that setting still counts until a choice is made
        swipeDown = sp.getString("swipeDown", null)?.let { n -> SwipeDown.entries.firstOrNull { it.name == n } }
            ?: if (sp.getBoolean("swipeDownForNotifications", true)) SwipeDown.NOTIFICATIONS else SwipeDown.NOTHING,
        searchAtBottom = sp.getBoolean("searchAtBottom", false),
        nowPage = sp.getBoolean("nowPage", true),
        demoCards = sp.getBoolean("demoCards", false),
        suggestions = sp.getBoolean("suggestions", true),
        memorySearch = sp.getBoolean("memorySearch", true),
        glanceCalendar = sp.getBoolean("glanceCalendar", false),
        contactSearch = sp.getBoolean("contactSearch", false),
        lockLayout = sp.getBoolean("lockLayout", false),
        wallpaperScroll = sp.getBoolean("wallpaperScroll", true),
        addNewApps = sp.getBoolean("addNewApps", true),
        compatSeen = sp.getBoolean("compatSeen", false),
    )

    /** Changes the settings; safe from any thread (an icon pack that cannot be read is dropped from the icon worker). */
    @Synchronized
    fun update(change: (Look) -> Look) {
        val next = change(_look.value)
        sp.edit()
            .putString("iconShape", next.iconShape.name)
            .putBoolean("themedIcons", next.themedIcons)
            .putBoolean("showLabels", next.showLabels)
            .putInt("iconSizePercent", next.iconSizePercent)
            .putString("iconPack", next.iconPack)
            .putStringSet("hiddenApps", next.hiddenApps)
            .putStringSet("appNames", next.appNames.mapTo(HashSet()) { (k, v) -> k + NAME_SEPARATOR + v })
            .putStringSet("iconChoices", next.iconChoices.mapTo(HashSet()) { (k, v) -> k + NAME_SEPARATOR + v })
            .putString("swipeDown", next.swipeDown.name)
            .putBoolean("searchAtBottom", next.searchAtBottom)
            .putBoolean("nowPage", next.nowPage)
            .putBoolean("demoCards", next.demoCards)
            .putBoolean("suggestions", next.suggestions)
            .putBoolean("memorySearch", next.memorySearch)
            .putBoolean("glanceCalendar", next.glanceCalendar)
            .putBoolean("contactSearch", next.contactSearch)
            .putBoolean("lockLayout", next.lockLayout)
            .putBoolean("wallpaperScroll", next.wallpaperScroll)
            .putBoolean("addNewApps", next.addNewApps)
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

/** What a swipe down on the home screen does (D29). */
enum class SwipeDown { NOTIFICATIONS, QUICK_SETTINGS, SEARCH, NOTHING }

// app key and value, kept as one string each in a string set
private fun pairs(entries: Set<String>): Map<String, String> = entries.mapNotNull { e ->
    val at = e.indexOf(NAME_SEPARATOR)
    if (at <= 0 || at == e.length - 1) null else e.substring(0, at) to e.substring(at + 1)
}.toMap()
