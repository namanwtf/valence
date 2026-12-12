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
    val hiddenApps: Set<String> = emptySet(),
    val swipeDownForNotifications: Boolean = true,
    val searchAtBottom: Boolean = false,
    /** The Now page, left of the first home page. Shows nothing until a Cosmos memory app (Engram) provides cards. */
    val nowPage: Boolean = true,
    /** Sample cards on the Now page, to try it without Engram. Offered only in test builds. */
    val demoCards: Boolean = false,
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
        hiddenApps = sp.getStringSet("hiddenApps", emptySet())!!.toSet(),
        swipeDownForNotifications = sp.getBoolean("swipeDownForNotifications", true),
        searchAtBottom = sp.getBoolean("searchAtBottom", false),
        nowPage = sp.getBoolean("nowPage", true),
        demoCards = sp.getBoolean("demoCards", false),
        compatSeen = sp.getBoolean("compatSeen", false),
    )

    fun update(change: (Look) -> Look) {
        val next = change(_look.value)
        sp.edit()
            .putString("iconShape", next.iconShape.name)
            .putBoolean("themedIcons", next.themedIcons)
            .putBoolean("showLabels", next.showLabels)
            .putInt("iconSizePercent", next.iconSizePercent)
            .putStringSet("hiddenApps", next.hiddenApps)
            .putBoolean("swipeDownForNotifications", next.swipeDownForNotifications)
            .putBoolean("searchAtBottom", next.searchAtBottom)
            .putBoolean("nowPage", next.nowPage)
            .putBoolean("demoCards", next.demoCards)
            .putBoolean("compatSeen", next.compatSeen)
            .apply()
        _look.value = next
    }
}
