package io.github.namanwtf.valence.home

import android.app.ActivityOptions
import android.app.Application
import android.content.pm.LauncherApps
import android.graphics.Rect
import android.util.Log
import android.view.View
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Intent
import io.github.namanwtf.valence.core.AppItem
import io.github.namanwtf.valence.core.Cell
import io.github.namanwtf.valence.core.Span
import io.github.namanwtf.valence.data.WidgetChoice
import io.github.namanwtf.valence.data.Widgets
import io.github.namanwtf.valence.core.Continuity
import io.github.namanwtf.valence.core.HomeDoc
import io.github.namanwtf.valence.core.HomeEdits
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
import io.github.namanwtf.valence.now.FixedSource
import io.github.namanwtf.valence.now.NowResult
import io.github.namanwtf.valence.now.NowSource
import kotlinx.coroutines.withContext
import io.github.namanwtf.valence.now.NowMemory
import io.github.namanwtf.valence.now.NowModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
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
    /** The widget list is open; a widget chosen goes to [WidgetPick.cell] when it fits there. */
    val widgetPick: WidgetPick? = null,
    /** The widget whose size is being changed (its frame and handles are shown). */
    val resizing: String? = null,
) {
    fun page(c: ScreenClass = screen): Int = pages[c] ?: 0
}

data class WidgetPick(val cell: Cell?)

/** The next step of adding a widget, for the home activity to take. */
sealed interface WidgetStep {
    /** The user is asked once to let Valence add widgets (the system's own dialog). */
    data class AskToBind(val intent: Intent) : WidgetStep
    /** The widget's own setup screen, when it is added ([again] false) or from its menu later ([again] true). */
    data class Configure(val appWidgetId: Int, val again: Boolean = false) : WidgetStep
    data object Done : WidgetStep
}

class HomeViewModel(app: Application) : AndroidViewModel(app) {
    private val graph = app.graph
    val catalog = graph.catalog
    val icons = graph.icons
    val prefs = graph.prefs

    /** Which apps are opened from Valence, for suggestions (on this phone only; see [Usage]). */
    val usage = io.github.namanwtf.valence.data.Usage(app)
    private val installs = io.github.namanwtf.valence.data.Installs(app)
    private val home = graph.home
    val edits = home.edits
    val doc: StateFlow<HomeDoc> = home.doc
    private val firstRun = java.util.concurrent.atomic.AtomicBoolean(home.isFirstRun)

    private val _ui = MutableStateFlow(HomeUi())

    // the home button (or gesture) pressed while already on the first home page, idle: the UI runs the chosen action (D37)
    private val _homePressed = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val homePressed: kotlinx.coroutines.flow.SharedFlow<Unit> = _homePressed

    // declared before init, whose collectors may run at once
    private val loading = kotlinx.coroutines.sync.Mutex()
    /** The app whose name is being changed (its dialog is open), or null. */
    private val _renaming = MutableStateFlow<AppInfo?>(null)
    val renaming: StateFlow<AppInfo?> = _renaming

    /** The app whose icon is being chosen (its picker is open), or null. */
    private val _choosingIcon = MutableStateFlow<AppInfo?>(null)
    val choosingIcon: StateFlow<AppInfo?> = _choosingIcon
    val ui: StateFlow<HomeUi> = _ui

    /** Apps for the drawer: hidden apps left out, in the order the person chose (A–Z by default). */
    val drawerApps: StateFlow<List<AppInfo>> = combine(catalog.apps, prefs.look) { apps, look ->
        val shown = if (look.hiddenApps.isEmpty()) apps else apps.filter { it.key.toString() !in look.hiddenApps }
        // apps arrive A–Z, and sortedByDescending is stable, so ties keep that order under any sort
        when (look.drawerSort) {
            io.github.namanwtf.valence.data.DrawerSort.AZ -> shown
            io.github.namanwtf.valence.data.DrawerSort.MOST_USED -> {
                // read each app's score once, then sort, rather than re-reading it on every comparison
                val scores = shown.associateWith { usage.scoreOf(it.key.toString()) }
                shown.sortedByDescending { scores.getValue(it) }
            }
            io.github.namanwtf.valence.data.DrawerSort.NEWEST -> shown.sortedByDescending { it.firstInstall }
            // grouped by category in the drawer; A–Z here so each category reads alphabetically under its heading
            io.github.namanwtf.valence.data.DrawerSort.BY_CATEGORY -> shown
        }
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
            // a profile paused or resumed, an app enabled: pinned shortcuts are read again, refused pins tried again
            shortcuts.changed()
            home.repairPins()
        }
        viewModelScope.launch {
            catalog.gone.collect { gone ->
                // an app that is updated is removed and added again: only drop it when it is really gone
                val stillThere = runCatching { catalog.mainActivityOf(gone.packageName, catalog.userOf(gone.user) ?: return@collect) }.getOrNull()
                if (stillThere == null) {
                    fun isGone(a: AppInfo?) = a?.key?.let { it.packageName == gone.packageName && it.user == gone.user } == true
                    if (isGone(_renaming.value)) _renaming.value = null
                    if (isGone(_choosingIcon.value)) _choosingIcon.value = null
                    // an icon pack icons were chosen from is gone: those apps get their own icons back (D31)
                    icons.forget(gone.packageName)
                    // after any read under way: an app that read found and placed is taken off again, and forgotten.
                    // In a coroutine of its own, so this collector never waits and no uninstall is dropped from its queue.
                    viewModelScope.launch {
                        loading.withLock {
                            installs.forget(gone.packageName, gone.user)
                            home.edit { d -> edits.removeApp(d) { it.packageName == gone.packageName && it.user == gone.user } }
                        }
                    }
                }
                if (gone.packageName == prefs.look.value.iconPack) checkIconPack()
            }
        }
        // the lock going on (in Settings, or with a restored backup) closes a widget's resize frame and the widget list
        viewModelScope.launch {
            prefs.look.map { it.lockLayout }.distinctUntilChanged().filter { it }.collect {
                _ui.update { it.copy(resizing = null, widgetPick = null) }
                _renaming.value = null
                _choosingIcon.value = null
            }
        }
        // a rename, a reset or a restore: every list of apps shows the new names
        viewModelScope.launch {
            prefs.look.map { it.appNames }.distinctUntilChanged().collect { catalog.setNames(it) }
        }
        // the usage score is forgotten only once nothing needs it any more: neither the drawer's suggested row nor the
        // dock's predictions. (Clearing on suggestions alone would wipe the score a predictions-only user depends on.)
        viewModelScope.launch {
            prefs.look.map { !it.suggestions && !it.dockPredictions }.distinctUntilChanged().filter { it }.collect { usage.clear() }
        }
        // the apps are read in onStart, which follows at once
    }


    /**
     * Apps installed since the list was last read get an icon on the home screen, when that is on and the home screen is not
     * locked (D28). Hidden apps get none. Many in a short while (a phone being restored, a new work profile) get none
     * either: a home screen filled with dozens of icons is worse than none, and they are all in the drawer.
     */
    private fun placeNewApps(fresh: List<AppInfo>) {
        if (fresh.isEmpty()) return
        // counted whatever happens next, so a long restore stays over the limit while it runs
        val allowed = installs.allow(fresh.size)
        val look = prefs.look.value
        if (!allowed || !look.addNewApps || look.lockLayout) return
        val keys = fresh.filter { it.key.toString() !in look.hiddenApps }.map { it.key }
        if (keys.isEmpty()) return
        trace("new apps ${keys.size}")
        home.edit { d -> edits.addNewApps(d, keys).takeIf { it != d } }
    }

    /** Reads the apps again off the main thread. One read at a time, so an older list never replaces a newer one. */
    private fun refreshApps() {
        viewModelScope.launch(Dispatchers.Default) {
            // all in one read at a time: a second read cannot place an app before the first run's layout is built
            loading.withLock {
                val fresh = installs.newApps(catalog.load())
                if (firstRun.compareAndSet(true, false)) {
                    val first = DefaultLayout.build(getApplication(), catalog, edits)
                    home.edit { if (it.items.isEmpty()) first else it }
                }
                placeNewApps(fresh)
            }
        }
    }

    fun onStart() {
        // back on the home screen: a pair's second app, not opened yet, stays closed
        cancelPair()
        // which work profiles are paused, read off the main thread (broadcasts keep it up to date from then on)
        viewModelScope.launch(Dispatchers.IO) { graph.workApps.refresh() }
        widgets.startListening()
        catalog.start()
        // shortcuts may have changed while home was in the background (an app updated, a profile resumed): the home
        // screen's own shortcuts, if it has any, are read again
        if (home.doc.value.items.values.any { it is io.github.namanwtf.valence.core.ShortcutItem }) shortcuts.changed()
        home.repairPins()
        refreshApps()
        checkAtom()
        checkIconPack()
        // a pack icons were chosen from may have come, gone or changed meanwhile
        viewModelScope.launch(Dispatchers.IO) { icons.recheckChosen() }
        icons.checkDay()
        now.start()
        if (_ui.value.onNow) now.refresh()
    }

    /**
     * Gives back the app widget ids left from a setup that never finished (the process was stopped half way). Called when the
     * home screen is resumed, after the results of the widget dialogs have come back: a widget they place is on the home
     * screen by then, so its id is not freed. What is in use is read here, on the main thread, where widgets are placed.
     */
    fun freeUnusedWidgets() {
        val used = HomeEdits.widgetIds(home.doc.value)
        val keep = setup?.appWidgetId
        viewModelScope.launch(Dispatchers.Default) { widgets.deleteUnused(used, keep) }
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
        widgets.stopListening()
        now.onHidden()
        now.stop() // before the link is dropped: from here on nothing binds
        link?.disconnect()
        catalog.stop()
        home.saveNow()
    }

    override fun onCleared() {
        cancelPair()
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

    /** The pager of [screen] settled on [page]; a pager of a screen class no longer shown is not listened to. */
    fun setPage(screen: ScreenClass, page: Int) {
        if (_ui.value.screen != screen) return
        if (_ui.value.onNow) now.onHidden()
        _ui.update { it.copy(onNow = false, pages = it.pages + (it.screen to page)) }
    }

    /** The Now page came into view: ask for its cards (kept for a minute). */
    fun showNow(screen: ScreenClass) {
        if (_ui.value.screen != screen) return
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
        val component = when (val found = withContext(Dispatchers.Default) { providers.find() }) {
            is Providers.Lookup.Found -> found.service
            // an Engram-like app is installed but its signature is not the one this build trusts (often a debug build)
            Providers.Lookup.Untrusted -> return FixedSource(NowResult.UntrustedProvider)
            Providers.Lookup.None -> return null
        }
        engram?.let { (c, s) -> if (c == component) return s }
        // another provider: the old link ends for good, even a bind of it under way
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
        cancelPair()
        _renaming.value = null
        _choosingIcon.value = null
        val before = _ui.value
        val wasOnNow = before.onNow
        // already on the first page with nothing open: pressing home navigates nowhere, so it runs its action (D37)
        val homeIdle = alreadyOnHome && !wasOnNow && before.resizing == null && before.widgetPick == null &&
            before.openFolder == null && !before.drawerOpen && before.page() == 0
        _ui.update {
            when {
                it.resizing != null || it.widgetPick != null -> it.copy(resizing = null, widgetPick = null)
                !alreadyOnHome -> it.copy(openFolder = null, drawerOpen = false, focusSearch = false, query = "")
                it.openFolder != null -> it.copy(openFolder = null)
                it.drawerOpen -> it.copy(drawerOpen = false, focusSearch = false, query = "")
                else -> it.copy(onNow = false, pages = it.pages + (it.screen to 0))
            }
        }
        if (homeIdle) _homePressed.tryEmit(Unit)
        // leaving the Now page hides its sensitive cards again, however it was left
        if (wasOnNow && !_ui.value.onNow) now.onHidden()
    }

    /** Back: close the folder or the drawer. Returns false when there was nothing to close. */
    fun onBack(): Boolean {
        val ui = _ui.value
        if (ui.resizing != null || ui.widgetPick != null) {
            _ui.update { it.copy(resizing = null, widgetPick = null) }
            return true
        }
        if (ui.openFolder == null && !ui.drawerOpen) return false
        onHomeIntent(alreadyOnHome = true)
        return true
    }

    /** The serial numbers of the paused work profiles (D32). */
    val pausedWorkUsers: StateFlow<Set<Long>> get() = graph.workApps.pausedUsers

    /** Pauses the work apps, or turns them on, off the main thread; [onNotDone] runs on it with Android's answer otherwise. */
    fun pauseWork(paused: Boolean, onNotDone: (io.github.namanwtf.valence.data.WorkApps.PauseResult) -> Unit) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { graph.workApps.setPaused(paused) }
            if (result != io.github.namanwtf.valence.data.WorkApps.PauseResult.DONE) onNotDone(result)
        }
    }

    fun setHidden(app: AppInfo, hidden: Boolean) = prefs.update { look ->
        val key = app.key.toString()
        look.copy(hiddenApps = if (hidden) look.hiddenApps + key else look.hiddenApps - key)
    }

    /**
     * The home screen is locked (D26): the person's own changes to it are refused here as well as hidden in the UI, so a
     * menu or frame left open when the lock went on changes nothing. Requests from other apps are still shown and asked.
     */
    private val locked: Boolean get() = prefs.look.value.lockLayout

    fun addToHome(app: AppInfo) = if (locked) Unit else edit { d -> edits.addApp(d, _ui.value.screen, app.key, _ui.value.page()) }

    val shortcuts = graph.shortcuts

    /** The shortcuts [app] offers in its menu (none when Valence is not the home app). */
    suspend fun shortcutsOf(app: AppInfo): List<io.github.namanwtf.valence.data.AppShortcut> = shortcuts.forActivity(app.component, app.user)

    /** The drawer's suggested apps: the [n] opened most often lately, among [apps] (never hidden ones). */
    fun suggestions(apps: List<AppInfo>, n: Int): List<AppInfo> {
        if (!prefs.look.value.suggestions) return emptyList()
        val byKey = apps.associateBy { it.key.toString() }
        return usage.top(n, byKey.keys).mapNotNull { byKey[it] }
    }

    /**
     * Apps to fill the dock's empty slots with when dock predictions are on: the [n] opened most often lately among [apps],
     * leaving out whatever [exclude] (keys) already sits in the dock, so a predicted app never doubles one that is pinned.
     */
    fun dockPredictions(apps: List<AppInfo>, exclude: Set<String>, n: Int): List<AppInfo> {
        if (!prefs.look.value.dockPredictions || n <= 0) return emptyList()
        // never predict a hidden app (the drawer's suggested row leaves them out too) nor one the dock already pins
        val hidden = prefs.look.value.hiddenApps
        val byKey = apps.associateBy { it.key.toString() }.filterKeys { it !in exclude && it !in hidden }
        return usage.top(n, byKey.keys).mapNotNull { byKey[it] }
    }

    /** Engram's memories matching [query], for the drawer's search; empty when it is off, or Engram cannot be asked now. */
    suspend fun searchMemory(query: String): io.github.namanwtf.valence.now.MemoryHits =
        if (!prefs.look.value.memorySearch) io.github.namanwtf.valence.now.MemoryHits.NONE else now.search(query, MEMORY_RESULTS)

    /** The shortcuts of the apps the drawer shows, for search: read once when a search starts. */
    suspend fun shortcutIndex(): io.github.namanwtf.valence.search.ShortcutIndex {
        val shown = drawerApps.value.associateBy { it.component.packageName to it.key.user }
        val hits = shortcuts.all().mapNotNull { s ->
            // an app's shortcuts belong to one of its launcher activities; one of those names them
            shown[s.packageName to s.serial]?.let { io.github.namanwtf.valence.search.ShortcutHit(s, it) }
        }
        return withContext(Dispatchers.Default) { io.github.namanwtf.valence.search.ShortcutIndex(hits) }
    }

    /** Puts one of an app's shortcuts on the current page, or the first page after it with room. */
    fun pinShortcut(shortcut: io.github.namanwtf.valence.data.AppShortcut) =
        if (locked) Unit else edit { d -> edits.addShortcut(d, _ui.value.screen, shortcuts.itemOf(shortcut), _ui.value.page()) }

    /** Opens a shortcut, with the same reveal as an app. False when it is gone or cannot be opened now. */
    fun openShortcut(packageName: String, id: String, serial: Long, view: View?, bounds: Rect?): Boolean {
        val opts = if (view != null && bounds != null) {
            ActivityOptions.makeClipRevealAnimation(view, bounds.left, bounds.top, bounds.width(), bounds.height()).toBundle()
        } else null
        return shortcuts.start(packageName, id, serial, bounds, opts)
    }

    /** Takes [app] out of a folder onto the first free cell of [screen]. */
    fun takeOutOfFolder(screen: ScreenClass, folderId: String, app: io.github.namanwtf.valence.core.AppKey) =
        if (locked) Unit else edit { d -> edits.takeOutOfFolder(d, screen, folderId, app) }

    fun removeFromHome(itemId: String) = if (locked) Unit else edit { d -> edits.remove(d, _ui.value.screen, itemId) }

    /** Moves [itemId] one step [way] on the screen shown, for TalkBack (D34); the pages follow it to another page. */
    fun nudge(itemId: String, way: io.github.namanwtf.valence.core.Nudge.Way) {
        if (locked) return
        val screen = _ui.value.screen
        val perSpread = io.github.namanwtf.valence.core.GridEngine.pagesPerSpread(screen)
        edit { d -> io.github.namanwtf.valence.core.Nudge.target(d.screen(screen), itemId, way, perSpread)?.let { edits.move(d, screen, itemId, it) } }
        // the pager follows the item: how many pages it shows at once is the screen's to say, so any change of page is passed on
        val page = home.doc.value.screen(screen).find(itemId)?.cell?.page ?: return
        if (page != _ui.value.page()) setPage(screen, page)
    }

    /** An icon let go over the home screen: see [Drops] for what each drop does. */
    fun drop(what: Drops.What, where: Drops.Where) {
        trace("drop ${what::class.simpleName} on ${where::class.simpleName}")
        if (locked) return
        edit { d -> Drops.apply(edits, d, _ui.value.screen, what, where) }
    }

    val widgets = graph.widgets

    /** A widget being added: its id is allocated, it is not on the home screen yet. */
    private class Setup(val appWidgetId: Int, val choice: WidgetChoice, val cell: Cell?, val screen: ScreenClass)
    private var setup: Setup? = null

    /** The size of a cell of each screen class as last laid out, in dp: a new widget asks for a number of dp. */
    fun setCellSize(screen: ScreenClass, widthDp: Float, heightDp: Float) = widgets.setCellSize(screen, widthDp, heightDp)

    fun cellSize(screen: ScreenClass = _ui.value.screen): Pair<Float, Float> = widgets.cellSize(screen)

    fun openWidgetPicker(cell: Cell?) = if (locked) Unit else _ui.update { it.copy(widgetPick = WidgetPick(cell), openFolder = null) }

    fun closeWidgetPicker() = _ui.update { it.copy(widgetPick = null) }

    /** Steps of adding a widget that need the activity (the system's dialog, the widget's setup screen). */
    private val _widgetSteps = Channel<WidgetStep>(Channel.BUFFERED)
    val widgetSteps = _widgetSteps.receiveAsFlow()

    /** The user chose [choice] in the widget list. */
    fun pickWidget(choice: WidgetChoice) = next(beginWidget(choice))

    fun reconfigure(appWidgetId: Int) = next(WidgetStep.Configure(appWidgetId, again = true))

    private fun next(step: WidgetStep) {
        if (step != WidgetStep.Done) _widgetSteps.trySend(step)
    }

    /** Widgets the apps offer, read off the main thread. */
    suspend fun widgetChoices(): List<WidgetChoice> = withContext(Dispatchers.Default) { widgets.choices() }

    /** The user chose [choice]: bind it (asking first if needed), then its setup screen, then onto the home screen. */
    fun beginWidget(choice: WidgetChoice): WidgetStep {
        val pick = _ui.value.widgetPick
        closeWidgetPicker()
        setup?.let { widgets.delete(it.appWidgetId) }
        setup = null
        val id = widgets.allocate() ?: return WidgetStep.Done.also { trace("widget: no id") }
        setup = Setup(id, choice, pick?.cell, _ui.value.screen)
        trace("widget: allocated")
        if (widgets.bindIfAllowed(id, choice)) return afterBind()
        return WidgetStep.AskToBind(
            Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, choice.provider)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, choice.user),
        )
    }

    /** The system's dialog answered; [appWidgetId] is the id its result names, if any. */
    fun widgetBound(allowed: Boolean, appWidgetId: Int? = null): WidgetStep = when {
        setup == null -> recoverWidget(allowed, appWidgetId, configured = false)
        allowed -> afterBind()
        else -> abandonWidget()
    }

    /** The widget's setup screen answered; [appWidgetId] is the id its result names, if any. */
    fun widgetConfigured(done: Boolean, appWidgetId: Int? = null): WidgetStep = when {
        setup == null -> recoverWidget(done, appWidgetId, configured = true)
        done -> placeWidget()
        else -> abandonWidget()
    }

    /**
     * A result for a widget being added came back to a home screen that no longer knew of it: Android stopped Valence's process
     * while the system's dialog or the widget's setup screen was open. The widget is the one the result names or, when it
     * names none, the one id this host holds bound but unused. A widget bound here carries on (its setup screen, if it still
     * needs one) and goes to the first free place from the current page; one that was refused or is not bound is freed.
     */
    private fun recoverWidget(ok: Boolean, named: Int?, configured: Boolean): WidgetStep {
        val used = HomeEdits.widgetIds(home.doc.value)
        val id = named?.takeIf { it != AppWidgetManager.INVALID_APPWIDGET_ID }
            ?: widgets.boundButUnused(used).singleOrNull()
            ?: return WidgetStep.Done
        if (id in used) return WidgetStep.Done
        val info = widgets.info(id)
        if (!ok || info == null) {
            widgets.delete(id)
            trace("widget: abandoned after a restart")
            return WidgetStep.Done
        }
        val ui = _ui.value
        setup = Setup(id, WidgetChoice(info, "", ""), Cell(page = ui.page(), col = 0, row = 0), ui.screen)
        trace("widget: recovered after a restart")
        return if (configured) placeWidget() else afterBind()
    }

    private fun afterBind(): WidgetStep {
        val s = setup ?: return WidgetStep.Done
        // the dialog said yes; the widget is only set up if it really is bound now
        val info = widgets.info(s.appWidgetId) ?: return abandonWidget()
        val optional = info.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL != 0
        return if (info.configure != null && !optional) WidgetStep.Configure(s.appWidgetId) else placeWidget()
    }

    private fun placeWidget(): WidgetStep {
        val s = setup ?: return WidgetStep.Done
        setup = null
        val info = widgets.info(s.appWidgetId) ?: s.choice.info
        val (w, h) = cellSize(s.screen)
        val span = Widgets.spanFor(info, w, h, getApplication<Application>().resources.displayMetrics.density)
        trace("widget: placed ${span.cols}x${span.rows}")
        edit { d ->
            edits.addWidget(d, s.screen, s.appWidgetId, info.provider.flattenToShortString(), catalog.serialOf(info.profile), span, s.cell)
        }
        return WidgetStep.Done
    }

    private fun abandonWidget(): WidgetStep {
        setup?.let { widgets.delete(it.appWidgetId) }
        setup = null
        trace("widget: abandoned")
        return WidgetStep.Done
    }

    fun startResize(itemId: String) = if (locked) Unit else _ui.update { it.copy(resizing = itemId) }

    fun endResize() = _ui.update { it.copy(resizing = null) }

    /** A widget let go at a new size; one that would cover something else keeps its size. */
    fun resizeWidget(itemId: String, span: Span) = if (locked) Unit else edit { d -> edits.resizeWidget(d, _ui.value.screen, itemId, span) }

    /** The stack [stackId] now shows the widget at [index] (a swipe settled there); kept across both screens if they share it. */
    fun showInStack(stackId: String, index: Int) = edit { d -> edits.showInStack(d, stackId, index) }

    /**
     * Takes the widget [appWidgetId] out of the stack [stackId]: its host id is freed by the repository's own cleanup, a stack
     * left with one widget becomes that widget, and an empty stack leaves the home screen.
     */
    fun removeFromStack(stackId: String, appWidgetId: Int) = if (locked) Unit else edit { d -> edits.removeFromStack(d, stackId, appWidgetId) }

    fun appFor(item: AppItem): AppInfo? = catalog.find(item.app)

    fun startRename(app: AppInfo) {
        if (locked) return
        _renaming.value = app
    }

    fun endRename() {
        _renaming.value = null
    }

    /** Gives [app] the person's own name; a blank name, or Android's own, goes back to Android's. */
    fun rename(app: AppInfo, name: String) {
        if (locked) return endRename()
        val key = app.key.toString()
        val clean = io.github.namanwtf.valence.data.cleanAppName(name)
        val system = app.androidLabel
        prefs.update { look ->
            // Android's own name, also cut to the limit as the field shows a long one, is no rename
            val names = if (clean.isEmpty() || clean == io.github.namanwtf.valence.data.cleanAppName(system)) look.appNames - key else look.appNames + (key to clean)
            look.copy(appNames = names)
        }
        _renaming.value = null
    }

    /** The installed icon packs, for the icon picker; read off the main thread. */
    suspend fun installedIconPacks(): List<io.github.namanwtf.valence.data.IconPackInfo> =
        withContext(Dispatchers.IO) { graph.iconPacks.installed() }

    /** [pack] and its icons by name, for the icon picker; null when the pack cannot be read. */
    suspend fun iconNamesOf(pack: String): Pair<io.github.namanwtf.valence.data.LoadedPack, List<String>>? {
        val loaded = icons.browse(pack) ?: return null
        // only icons the pack really has: a name it lists but lacks would leave a hole in the grid
        return loaded to withContext(Dispatchers.IO) { loaded.iconNames.filter(loaded::has) }
    }

    fun startIconChoice(app: AppInfo) {
        if (locked) return
        _choosingIcon.value = app
    }

    fun endIconChoice() {
        _choosingIcon.value = null
    }

    /** Gives [app] the icon [choice], or its normal icon again when null (D31). */
    fun setIcon(app: AppInfo, choice: io.github.namanwtf.valence.data.IconChoice?) {
        if (locked) return endIconChoice()
        // one that could not be read back (too long) is not kept
        if (choice != null && io.github.namanwtf.valence.data.IconChoice.parse(choice.toString()) == null) return endIconChoice()
        val key = app.key.toString()
        prefs.update { look ->
            look.copy(iconChoices = if (choice == null) look.iconChoices - key else look.iconChoices + (key to choice.toString()))
        }
        _choosingIcon.value = null
    }

    /** The name Android gives [app], shown when renaming it. */
    fun systemLabel(app: AppInfo): String = app.androidLabel

    /** Opens [app]; false when it could not be started. */
    fun launch(app: AppInfo, view: View?, bounds: Rect?): Boolean {
        val launcher = getApplication<Application>().getSystemService(LauncherApps::class.java)
        val opts = if (view != null && bounds != null) {
            ActivityOptions.makeClipRevealAnimation(view, bounds.left, bounds.top, bounds.width(), bounds.height()).toBundle()
        } else null
        return try {
            launcher.startMainActivity(app.component, app.user, bounds, opts)
            // only launches that happened count, and only while something uses the score (the drawer row or the dock)
            if (prefs.look.value.suggestions || prefs.look.value.dockPredictions) usage.launched(app.key.toString())
            true
        } catch (e: Exception) {
            Log.w("Valence", "could not start an app: ${e.javaClass.simpleName}")
            false
        }
    }

    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    /** The second app of a pair, waiting for the first to be on its way. */
    private var pendingPair: Runnable? = null

    private fun cancelPair() {
        pendingPair?.let(main::removeCallbacks)
        pendingPair = null
    }

    /**
     * Opens two apps side by side: the first as usual, the second next to it (split screen). Where the phone does not split
     * the screen for a launcher, the second simply opens over the first. Only apps of the main profile: a work app is
     * started through the system's launcher service, which cannot ask for the side.
     */
    fun launchPair(first: AppInfo, second: AppInfo, view: View?, bounds: Rect?) {
        trace("pair open")
        cancelPair()
        // the first did not open: the second is not opened alone
        if (!launch(first, view, bounds)) return
        // no FLAG_ACTIVITY_MULTIPLE_TASK: an app already open is brought beside the first, not opened again in a new task
        val intent = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .setComponent(second.component)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT)
        // after the first is on its way, so the second has something to open beside; cancelled if the home screen comes back
        // to the front first (onStart, the home button)
        val open = Runnable {
            pendingPair = null
            try {
                getApplication<Application>().startActivity(intent)
            } catch (e: RuntimeException) {
                Log.w("Valence", "the second app of a pair did not open (${e.javaClass.simpleName})")
            }
        }
        pendingPair = open
        main.postDelayed(open, PAIR_DELAY_MS)
    }

    fun edit(change: (HomeDoc) -> HomeDoc?) = home.edit(change)

    private companion object {
        const val MEMORY_RESULTS = 3
        const val PAIR_DELAY_MS = 300L
    }
}
