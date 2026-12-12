package io.github.namanwtf.valence

import android.app.Application
import android.content.Context
import io.github.namanwtf.valence.data.AppCatalog
import io.github.namanwtf.valence.data.HomeRepository
import io.github.namanwtf.valence.data.IconCache
import io.github.namanwtf.valence.data.IconPacks
import io.github.namanwtf.valence.data.LayoutStore
import io.github.namanwtf.valence.data.Prefs
import io.github.namanwtf.valence.data.Shortcuts
import io.github.namanwtf.valence.data.Widgets

/** The launcher process. Nothing starts here: no services, jobs or alarms; work begins when the home screen is shown. */
class ValenceApp : Application() {
    val graph by lazy { Graph(this) }
}

/** The few long-lived objects the home screen shares, created on first use. */
class Graph(context: Context) {
    val catalog = AppCatalog(context)
    val prefs = Prefs(context)

    init {
        // the person's own names for apps are on the very first list read, so no app shows its old name first
        catalog.setNames(prefs.look.value.appNames)
    }
    val iconPacks = IconPacks(context)
    val icons = IconCache(context, catalog, iconPacks, onPackUnavailable = ::dropIconPack).also { cache ->
        catalog.onPackageUpdated = { cache.forget(it) }
    }
    val widgets by lazy { Widgets(context, catalog) }
    val workApps by lazy { io.github.namanwtf.valence.data.WorkApps(context) }
    val shortcuts = Shortcuts(context, catalog).also { s ->
        catalog.onShortcutsChanged = { s.changed() }
    }
    val home by lazy {
        HomeRepository(LayoutStore(context)).also { repo ->
            repo.onWidgetsGone = { gone -> gone.forEach { widgets.delete(it.appWidgetId) } }
            repo.pins = shortcuts
        }
    }

    /** The chosen icon pack was uninstalled or cannot be read: back to Valence's own icons, quietly. */
    fun dropIconPack(packageName: String) {
        // a pack still installed but unreadable this once (storage not mounted yet, mid-update) keeps the choice
        if (iconPacks.isInstalled(packageName)) return
        prefs.update { if (it.iconPack == packageName) it.copy(iconPack = null) else it }
    }
}

val Context.graph: Graph get() = (applicationContext as ValenceApp).graph
