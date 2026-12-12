package io.github.namanwtf.valence.home

import android.app.ActivityOptions
import android.app.Application
import android.content.pm.LauncherApps
import android.graphics.Rect
import android.util.Log
import android.view.View
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.namanwtf.valence.core.AppItem
import io.github.namanwtf.valence.core.Continuity
import io.github.namanwtf.valence.core.HomeDoc
import io.github.namanwtf.valence.core.ScreenClass
import io.github.namanwtf.valence.data.AppInfo
import io.github.namanwtf.valence.search.Atom
import io.github.namanwtf.valence.search.SearchIndex
import io.github.namanwtf.valence.BuildConfig
import io.github.namanwtf.valence.graph
import android.content.ComponentName
import io.github.namanwtf.valence.link.LinkConnection
import io.github.namanwtf.valence.link.Providers
import io.github.namanwtf.valence.now.DemoSource
import io.github.namanwtf.valence.now.EngramSource
import io.github.namanwtf.valence.now.NowSource
import kotlinx.coroutines.withContext
import io.github.namanwtf.valence.now.NowMemory
import io.github.namanwtf.valence.now.NowModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock

/**
 * What the home screen shows, kept by identity so a fold or unfold changes only the layout, never the state: the page of each
 * screen class, whether the drawer is open, its search text and scroll position, and the open folder.
 */
data class HomeUi(
    val screen: ScreenClass = ScreenClass.COVER,
    val pages: Map<ScreenClass, Int> = emptyMap(),
    val drawerOpen: Boolean = false,
    val query: String = "",
    /** The drawer was opened to type: its search field takes the focus and the keyboard shows. */
    val focusSearch: Boolean = false,
    val openFolder: String? = null,
    /** The Now page is showing (left of the first home page). */
    val onNow: Boolean = false,
) {
    fun page(c: ScreenClass = screen): Int = pages[c] ?: 0
}

class HomeViewModel(app: Application) : AndroidViewModel(app) {
    private val graph = app.graph
    val catalog = graph.catalog
    val icons = graph.icons
    val prefs = graph.prefs
    private val home = graph.home
    val edits = home.edits
    val doc: StateFlow<HomeDoc> = home.doc
    private val firstRun = java.util.concurrent.atomic.AtomicBoolean(home.isFirstRun)

    private val _ui = MutableStateFlow(HomeUi())
    val ui: StateFlow<HomeUi> = _ui

    /** Apps for the drawer: hidden apps left out. */
    val drawerApps: StateFlow<List<AppInfo>> = combine(catalog.apps, prefs.look) { apps, look ->
        if (look.hiddenApps.isEmpty()) apps else apps.filter { it.key.toString() !in look.hiddenApps }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** The drawer's search over those apps, built again off the main thread when they change. */
    val searchIndex: StateFlow<SearchIndex> = drawerApps
        .map { SearchIndex(it) }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Eagerly, SearchIndex.EMPTY)

    /** Atom's package when the assistant is installed: checked when the home screen starts, as apps come and go. */
    private val _atom = MutableStateFlow<String?>(null)
    val atom: StateFlow<String?> = _atom

    /** Whether something on the phone takes a web search, checked with Atom. */
    private val _webSearch = MutableStateFlow(false)
    val webSearch: StateFlow<Boolean> = _webSearch

    init {
        catalog.onChanged = {
            refreshApps()
            checkAtom()
        }
        viewModelScope.launch {
            catalog.gone.collect { gone ->
                // an app that is updated is removed and added again: only drop it when it is really gone
                val stillThere = runCatching { catalog.mainActivityOf(gone.packageName, catalog.userOf(gone.user) ?: return@collect) }.getOrNull()
                if (stillThere == null) {
                    home.edit { d -> edits.removeApp(d) { it.packageName == gone.packageName && it.user == gone.user } }
                }
                if (gone.packageName == prefs.look.value.iconPack) checkIconPack()
            }
        }
        // the apps are read in onStart, which follows at once
    }

    private val loading = kotlinx.coroutines.sync.Mutex()

    /** Reads the apps again off the main thread. One read at a time, so an older list never replaces a newer one. */
    private fun refreshApps() {
        viewModelScope.launch(Dispatchers.Default) {
            loading.withLock { catalog.load() }
            if (firstRun.compareAndSet(true, false)) {
                val fresh = DefaultLayout.build(getApplication(), catalog, edits)
                home.edit { if (it.items.isEmpty()) fresh else it }
            }
        }
    }

    fun onStart() {
        catalog.start()
        refreshApps()
        checkAtom()
        checkIconPack()
        if (_ui.value.onNow) now.refresh()
    }

    /** The chosen icon pack was uninstalled while the home screen was away: back to the normal icons. */
    private fun checkIconPack() {
        val pack = prefs.look.value.iconPack ?: return
        viewModelScope.launch(Dispatchers.IO) {
            if (!graph.iconPacks.isInstalled(pack)) {
                graph.dropIconPack(pack)
                icons.clear()
            }
        }
    }

    private fun checkAtom() {
        viewModelScope.launch(Dispatchers.Default) {
            _atom.value = Atom.installed(getApplication())
            _webSearch.value = SystemActions.canWebSearch(getApplication())
        }
    }

    fun onStop() {
        now.onHidden()
        now.stop() // before the link is closed: from here on nothing binds
        link?.close()
        catalog.stop()
        home.saveNow()
    }

    override fun onCleared() {
        // synchronous: the view model's scope is already cancelled here
        link?.close()
    }

    /** The window became another screen class (fold, unfold, a resize): keep showing the same items. */
    fun setScreen(screen: ScreenClass) {
        trace("screen $screen")
        _ui.update { ui ->
            if (ui.screen == screen) return@update ui
            val mapped = Continuity.mapPage(home.doc.value, ui.screen, screen, ui.page())
            ui.copy(screen = screen, pages = ui.pages + (screen to mapped))
        }
    }

    fun setPage(page: Int) {
        if (_ui.value.onNow) now.onHidden()
        _ui.update { it.copy(onNow = false, pages = it.pages + (it.screen to page)) }
    }

    /** The Now page came into view: ask for its cards (kept for a minute). */
    fun showNow() {
        _ui.update { it.copy(onNow = true) }
        now.refresh()
    }

    /** Cards come from Engram over Cosmos Link or, in test builds with the setting on, from made-up samples. */
    val now = NowModel(scope = viewModelScope, source = ::nowSource, memory = NowMemory(app))
    private val demo by lazy { DemoSource() }
    private val providers by lazy { Providers(app) }
    private var engram: Pair<ComponentName, EngramSource>? = null
    private var link: LinkConnection? = null

    private suspend fun nowSource(): NowSource? {
        if (prefs.look.value.demoCards && BuildConfig.BUILD_TYPE != "release") return demo
        if (!providers.anyPinned) return null
        val component = withContext(Dispatchers.Default) { providers.find() } ?: return null
        engram?.let { (c, s) -> if (c == component) return s }
        link?.close()
        val conn = LinkConnection(getApplication(), component, viewModelScope, mayBind = { now.active })
        link = conn
        return EngramSource(conn, component.packageName).also { engram = component to it }
    }

    /** State changes, for the emulator tests' logs: events only, never an app name or a search text. */
    private fun trace(event: String) = android.util.Log.d("ValenceUi", event)

    fun openDrawer(focusSearch: Boolean = false) {
        trace("drawer open")
        _ui.update { it.copy(drawerOpen = true, focusSearch = focusSearch, openFolder = null) }
    }

    fun closeDrawer() {
        trace("drawer close")
        _ui.update { it.copy(drawerOpen = false, focusSearch = false, query = "") }
    }

    fun setQuery(q: String) = _ui.update { it.copy(query = q) }

    fun openFolder(id: String?) = _ui.update { it.copy(openFolder = id) }

    /**
     * The home button. Pressed while the home screen was already in front, it closes what is open, else goes back to the
     * first page; pressed from another app, it only closes the drawer and the folder, keeping the page.
     */
    fun onHomeIntent(alreadyOnHome: Boolean) {
        trace("home intent, already on home: $alreadyOnHome")
        val wasOnNow = _ui.value.onNow
        _ui.update {
            when {
                !alreadyOnHome -> it.copy(openFolder = null, drawerOpen = false, focusSearch = false, query = "")
                it.openFolder != null -> it.copy(openFolder = null)
                it.drawerOpen -> it.copy(drawerOpen = false, focusSearch = false, query = "")
                else -> it.copy(onNow = false, pages = it.pages + (it.screen to 0))
            }
        }
        // leaving the Now page hides its sensitive cards again, however it was left
        if (wasOnNow && !_ui.value.onNow) now.onHidden()
    }

    /** Back: close the folder or the drawer. Returns false when there was nothing to close. */
    fun onBack(): Boolean {
        val ui = _ui.value
        if (ui.openFolder == null && !ui.drawerOpen) return false
        onHomeIntent(alreadyOnHome = true)
        return true
    }

    fun setHidden(app: AppInfo, hidden: Boolean) = prefs.update { look ->
        val key = app.key.toString()
        look.copy(hiddenApps = if (hidden) look.hiddenApps + key else look.hiddenApps - key)
    }

    fun addToHome(app: AppInfo) = edit { d -> edits.addApp(d, _ui.value.screen, app.key, _ui.value.page()) }

    fun removeFromHome(itemId: String) = edit { d -> edits.remove(d, _ui.value.screen, itemId) }

    /** An icon let go over the home screen: see [Drops] for what each drop does. */
    fun drop(what: Drops.What, where: Drops.Where) {
        trace("drop ${what::class.simpleName} on ${where::class.simpleName}")
        edit { d -> Drops.apply(edits, d, _ui.value.screen, what, where) }
    }

    fun appFor(item: AppItem): AppInfo? = catalog.find(item.app)

    fun launch(app: AppInfo, view: View?, bounds: Rect?) {
        val launcher = getApplication<Application>().getSystemService(LauncherApps::class.java)
        val opts = if (view != null && bounds != null) {
            ActivityOptions.makeClipRevealAnimation(view, bounds.left, bounds.top, bounds.width(), bounds.height()).toBundle()
        } else null
        try {
            launcher.startMainActivity(app.component, app.user, bounds, opts)
        } catch (e: Exception) {
            Log.w("Valence", "could not start ${app.key}", e)
        }
    }

    fun edit(change: (HomeDoc) -> HomeDoc?) = home.edit(change)
}
