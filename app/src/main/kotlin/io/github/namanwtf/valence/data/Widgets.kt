package io.github.namanwtf.valence.data

import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.os.UserHandle
import android.util.Log
import android.util.SizeF
import io.github.namanwtf.valence.core.Span
import kotlin.math.ceil

/** A widget an app offers, as the picker lists it. */
class WidgetChoice(val info: AppWidgetProviderInfo, val appLabel: String, val label: String) {
    val provider: ComponentName get() = info.provider
    val user: UserHandle get() = info.profile
}

/**
 * The widgets on the home screen, through one [AppWidgetHost]. It listens for updates only while the home screen is started:
 * a widget's app is not woken for a screen nobody sees.
 */
class Widgets(context: Context, private val catalog: AppCatalog) {
    private val app = context.applicationContext
    private val manager: AppWidgetManager = AppWidgetManager.getInstance(app)
    private val host = AppWidgetHost(app, HOST_ID)

    fun startListening() {
        // a phone short of memory, or a widget app gone wrong, can make this throw: the home screen still works
        runCatching { host.startListening() }.onFailure { Log.w(TAG, "could not listen for widget updates: ${it.javaClass.simpleName}") }
    }

    fun stopListening() {
        runCatching { host.stopListening() }
        synchronized(views) { views.clear() }
    }

    /** What the provider of an app widget id says about it, or null when the id is not bound here (a backup from another phone). */
    fun info(appWidgetId: Int): AppWidgetProviderInfo? = runCatching { manager.getAppWidgetInfo(appWidgetId) }.getOrNull()

    // The last view made for each widget, while the home screen is started. A fold or unfold lays the page out again; the
    // widget keeps its view and its content instead of drawing itself from nothing. Let go when the home screen stops.
    private val views = HashMap<Int, AppWidgetHostView>()

    /** A view showing the widget, the one it already has when that one is free. [context] (the home screen) themes it. */
    fun viewFor(context: Context, appWidgetId: Int, info: AppWidgetProviderInfo): AppWidgetHostView {
        synchronized(views) { views[appWidgetId] }?.takeIf { it.parent == null && it.context === context }?.let { return it }
        return host.createView(context, appWidgetId, info).also { synchronized(views) { views[appWidgetId] = it } }
    }

    /** Opens the widget's own setup screen; its answer comes to [activity]'s onActivityResult with [requestCode]. */
    fun startConfigure(activity: android.app.Activity, appWidgetId: Int, requestCode: Int) =
        host.startAppWidgetConfigureActivityForResult(activity, appWidgetId, 0, requestCode, null)

    fun allocate(): Int = host.allocateAppWidgetId()

    /** Binds [appWidgetId] to [choice] if the user already allowed Valence to add widgets; false means asking first. */
    fun bindIfAllowed(appWidgetId: Int, choice: WidgetChoice): Boolean =
        runCatching { manager.bindAppWidgetIdIfAllowed(appWidgetId, choice.user, choice.provider, Bundle()) }.getOrDefault(false)

    fun delete(appWidgetId: Int) {
        synchronized(views) { views.remove(appWidgetId) }
        runCatching { host.deleteAppWidgetId(appWidgetId) }
    }

    /** The ids this host holds that no widget on the home screen uses (one whose setup was left half way), freed. */
    fun deleteUnused(used: Set<Int>, keep: Int?) {
        val held = runCatching { host.appWidgetIds }.getOrNull() ?: return
        for (id in held) if (id !in used && id != keep) delete(id)
    }

    /** Every widget offered by the apps of the main and work profiles, sorted by app and then by name. */
    fun choices(): List<WidgetChoice> {
        val pm = app.packageManager
        val out = ArrayList<WidgetChoice>()
        for (user in catalog.profiles()) {
            val infos = runCatching { manager.getInstalledProvidersForProfile(user) }.getOrNull() ?: continue
            for (info in infos) {
                val appLabel = runCatching {
                    @Suppress("DEPRECATION")
                    pm.getApplicationLabel(pm.getApplicationInfo(info.provider.packageName, 0)).toString()
                }.getOrDefault(info.provider.packageName)
                out += WidgetChoice(info, appLabel, runCatching { info.loadLabel(pm) }.getOrNull() ?: appLabel)
            }
        }
        return out.sortedWith(compareBy({ it.appLabel.lowercase() }, { it.label.lowercase() }))
    }

    companion object {
        const val HOST_ID = 0x7a1e
        private const val TAG = "Valence"

        /** The cells a new widget takes: the size it asks for, or else enough cells for its minimum size. */
        fun spanFor(info: AppWidgetProviderInfo, cellWidthDp: Float, cellHeightDp: Float, density: Float): Span {
            if (info.targetCellWidth > 0 && info.targetCellHeight > 0) return Span(info.targetCellWidth, info.targetCellHeight)
            return Span(cellsFor(info.minWidth / density, cellWidthDp), cellsFor(info.minHeight / density, cellHeightDp))
        }

        /** The smallest span the user may resize the widget to, and whether it resizes at all in each direction. */
        fun minSpan(info: AppWidgetProviderInfo, cellWidthDp: Float, cellHeightDp: Float, density: Float): Span {
            val w = if (info.minResizeWidth > 0) info.minResizeWidth else info.minWidth
            val h = if (info.minResizeHeight > 0) info.minResizeHeight else info.minHeight
            return Span(cellsFor(w / density, cellWidthDp), cellsFor(h / density, cellHeightDp))
        }

        /** The largest span, when the widget sets one (0 means no limit). */
        fun maxSpan(info: AppWidgetProviderInfo, cellWidthDp: Float, cellHeightDp: Float, density: Float): Span = Span(
            if (info.maxResizeWidth > 0) cellsFor(info.maxResizeWidth / density, cellWidthDp, round = false) else 0,
            if (info.maxResizeHeight > 0) cellsFor(info.maxResizeHeight / density, cellHeightDp, round = false) else 0,
        )

        private fun cellsFor(dp: Float, cellDp: Float, round: Boolean = true): Int {
            if (cellDp <= 0f) return 1
            val n = dp / cellDp
            return (if (round) ceil(n - 0.1f).toInt() else n.toInt()).coerceAtLeast(1)
        }

        /** Tells the widget the size it is drawn at, so it can choose its layout (Android 12 and later read the list). */
        fun reportSize(view: AppWidgetHostView, widthDp: Float, heightDp: Float) {
            runCatching { view.updateAppWidgetSize(Bundle(), listOf(SizeF(widthDp, heightDp))) }
        }
    }
}
