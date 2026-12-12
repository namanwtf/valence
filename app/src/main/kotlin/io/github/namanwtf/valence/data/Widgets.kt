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
import io.github.namanwtf.valence.core.ScreenClass
import io.github.namanwtf.valence.core.Span
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlin.math.ceil

/** A widget an app offers, as the picker lists it. */
class WidgetChoice(val info: AppWidgetProviderInfo, val appLabel: String, val label: String) {
    val provider: ComponentName get() = info.provider
    val packageName: String get() = info.provider.packageName
    val user: UserHandle get() = info.profile
}

/**
 * The widgets on the home screen, through one [AppWidgetHost]. It listens for updates only while the home screen is started:
 * a widget's app is not woken for a screen nobody sees. On a device without app widgets (no widget service) [available] is
 * false and every call does nothing: the home screen works, it simply offers no widgets.
 */
class Widgets(context: Context, private val catalog: AppCatalog) {
    private val app = context.applicationContext
    private val manager: AppWidgetManager? = runCatching { AppWidgetManager.getInstance(app) }.getOrNull()
    private val host: AppWidgetHost? = manager?.let { runCatching { Host(app) }.getOrNull() }

    /** Whether widgets can be added and shown on this device. */
    val available: Boolean get() = host != null

    private val _providers = MutableStateFlow(0)

    /**
     * Bumped when the installed widget providers may have changed (an app with widgets installed, updated or removed, and each
     * time the home screen starts): what was read of a widget's provider is read again.
     */
    val providers: StateFlow<Int> = _providers

    private inner class Host(context: Context) : AppWidgetHost(context, HOST_ID) {
        override fun onProvidersChanged() {
            super.onProvidersChanged()
            _providers.update { it + 1 }
        }
    }

    fun startListening() {
        val host = host ?: return
        // a phone short of memory, or a widget app gone wrong, can make this throw: the home screen still works
        runCatching { host.startListening() }.onFailure { Log.w(TAG, "could not listen for widget updates: ${it.javaClass.simpleName}") }
        // providers that changed while the home screen was stopped were not reported
        _providers.update { it + 1 }
    }

    fun stopListening() {
        host?.let { runCatching { it.stopListening() } }
    }

    // the size of a cell of each screen class as the home screen last laid it out, in dp: a new widget asks for a number of
    // dp, whether it is added from the widget list or another app asks for it
    private val cellDp = java.util.concurrent.ConcurrentHashMap<ScreenClass, Pair<Float, Float>>()

    fun setCellSize(screen: ScreenClass, widthDp: Float, heightDp: Float) {
        cellDp[screen] = widthDp to heightDp
    }

    fun cellSize(screen: ScreenClass): Pair<Float, Float> = cellDp[screen] ?: (80f to 100f)

    /** What the provider of an app widget id says about it, or null when the id is not bound here (a backup from another phone). */
    fun info(appWidgetId: Int): AppWidgetProviderInfo? = manager?.let { runCatching { it.getAppWidgetInfo(appWidgetId) }.getOrNull() }

    /**
     * A new view showing the widget; [context] (the home screen) themes it. Not kept: the composable that shows it holds it
     * for as long as it is on screen, and the host updates the latest view made for each id.
     */
    fun viewFor(context: Context, appWidgetId: Int, info: AppWidgetProviderInfo): AppWidgetHostView? =
        host?.let { runCatching { it.createView(context, appWidgetId, info) }.getOrNull() }

    /** Opens the widget's own setup screen; its answer comes to [activity]'s onActivityResult with [requestCode]. */
    fun startConfigure(activity: android.app.Activity, appWidgetId: Int, requestCode: Int) {
        val host = host ?: throw IllegalStateException("no widget host")
        host.startAppWidgetConfigureActivityForResult(activity, appWidgetId, 0, requestCode, null)
    }

    // Ids allocated by this process and not freed since. deleteUnused runs off the main thread with what the home screen
    // used a moment before; an id allocated meanwhile (a widget added at once) is not in it, and must not be freed.
    private val madeHere = HashSet<Int>()

    /** A new app widget id, or null when none can be had (no widget service, or it failed). */
    fun allocate(): Int? {
        val host = host ?: return null
        return synchronized(madeHere) {
            runCatching { host.allocateAppWidgetId() }.getOrNull()?.also { madeHere += it }
        }
    }

    /** [appWidgetId] was allocated by an earlier process for a widget still being added: it is not freed as a leftover. */
    fun adopt(appWidgetId: Int) {
        synchronized(madeHere) { madeHere += appWidgetId }
    }

    /** Binds [appWidgetId] to [choice] if the user already allowed Valence to add widgets; false means asking first. */
    fun bindIfAllowed(appWidgetId: Int, choice: WidgetChoice): Boolean = bindIfAllowed(appWidgetId, choice.info)

    /** Binds [appWidgetId] to the widget [info] describes if the user already allowed Valence to add widgets. */
    fun bindIfAllowed(appWidgetId: Int, info: AppWidgetProviderInfo): Boolean =
        manager?.let { runCatching { it.bindAppWidgetIdIfAllowed(appWidgetId, info.profile, info.provider, Bundle()) }.getOrNull() } ?: false

    fun delete(appWidgetId: Int) {
        val host = host ?: return
        synchronized(madeHere) { madeHere -= appWidgetId }
        runCatching { host.deleteAppWidgetId(appWidgetId) }
    }

    /**
     * The ids this host holds that nothing on the home screen uses ([used]) and that are not being added ([keep], and any id
     * allocated since this process started), freed: what is left of a setup that never finished.
     */
    fun deleteUnused(used: Set<Int>, keep: Int?) {
        val held = host?.let { runCatching { it.appWidgetIds }.getOrNull() } ?: return
        for (id in held) {
            if (id in used || id == keep) continue
            val free = synchronized(madeHere) { id !in madeHere }
            if (free) delete(id)
        }
    }

    /** The ids this host holds, bound to a widget, that are not in [used]: widgets being added when the process was stopped. */
    fun boundButUnused(used: Set<Int>): List<Int> {
        val held = host?.let { runCatching { it.appWidgetIds }.getOrNull() } ?: return emptyList()
        return held.filter { it !in used && info(it) != null }
    }

    /**
     * Every widget offered by the apps of the main and work profiles, sorted by app and then by name. Widgets their app asks
     * to keep out of widget lists are left out.
     */
    fun choices(): List<WidgetChoice> {
        val manager = manager ?: return emptyList()
        if (host == null) return emptyList()
        val pm = app.packageManager
        val out = ArrayList<WidgetChoice>()
        for (user in catalog.profiles()) {
            val infos = runCatching { manager.getInstalledProvidersForProfile(user) }.getOrNull() ?: continue
            for (info in infos) {
                if (info.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_HIDE_FROM_PICKER != 0) continue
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
            // as the platform does: a minimum resize size larger than the minimum size is ignored
            val w = if (info.minResizeWidth > 0) minOf(info.minResizeWidth, info.minWidth) else info.minWidth
            val h = if (info.minResizeHeight > 0) minOf(info.minResizeHeight, info.minHeight) else info.minHeight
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
