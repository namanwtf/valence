package io.github.namanwtf.valence

import android.app.Application
import android.content.Context
import io.github.namanwtf.valence.data.AppCatalog
import io.github.namanwtf.valence.data.HomeRepository
import io.github.namanwtf.valence.data.IconCache
import io.github.namanwtf.valence.data.LayoutStore
import io.github.namanwtf.valence.data.Prefs

/** The launcher process. Nothing starts here: no services, jobs or alarms; work begins when the home screen is shown. */
class ValenceApp : Application() {
    val graph by lazy { Graph(this) }
}

/** The few long-lived objects the home screen shares, created on first use. */
class Graph(context: Context) {
    val catalog = AppCatalog(context)
    val icons = IconCache(context, catalog)
    val home by lazy { HomeRepository(LayoutStore(context)) }
    val prefs = Prefs(context)
}

val Context.graph: Graph get() = (applicationContext as ValenceApp).graph
