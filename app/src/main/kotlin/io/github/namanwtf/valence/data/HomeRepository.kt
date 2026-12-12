package io.github.namanwtf.valence.data

import io.github.namanwtf.valence.core.HomeDoc
import io.github.namanwtf.valence.core.HomeEdits
import io.github.namanwtf.valence.core.PinBook
import io.github.namanwtf.valence.core.ShortcutOwner
import io.github.namanwtf.valence.core.WidgetItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The home layout, shared by the home screen and the settings: one document in memory, every change through [edit], written
 * to disk half a second after the last change (and at once with [saveNow]). Writes never overlap.
 */
@OptIn(FlowPreview::class)
class HomeRepository(private val store: LayoutStore) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writing = Mutex()

    // pins are set one change after the other, in order, so a later set never loses to an earlier one
    private val pinning = Dispatchers.IO.limitedParallelism(1)

    // held while pins are read and set, so nothing else changes them in between
    private val pinLock = Mutex()

    private val saved = store.load()
    private val _doc = MutableStateFlow(saved ?: HomeDoc())
    val doc: StateFlow<HomeDoc> = _doc

    /** There was no saved layout: the first home screen is still to be made. */
    val isFirstRun: Boolean = saved == null

    val edits = HomeEdits { LayoutStore.newId() }

    init {
        scope.launch { _doc.drop(1).debounce(500).collect { write(it) } }
    }

    /** Told of the widgets an edit took off every screen, so their app widget ids are freed. */
    var onWidgetsGone: ((List<WidgetItem>) -> Unit)? = null

    /** How the pins Valence holds with Android are read and set (see [PinBook] for the rules). */
    interface Pins {
        fun allowed(): Boolean

        /** The profile is gone from the phone: its apps' pins went with it. */
        fun gone(user: Long): Boolean

        /** The profile is there and running (not a paused work profile, not a locked space). */
        fun available(user: Long): Boolean

        /** The ids of the app's shortcuts Valence holds pinned now; null if they cannot be read now. */
        fun heldIds(owner: ShortcutOwner): Set<String>?

        /** Sets an app's pins to exactly [ids]; false if Android refused. */
        fun set(owner: ShortcutOwner, ids: Set<String>): Boolean
    }

    var pins: Pins? = null

    // what is still to be told to Android; a new process checks once that it holds every pin its layout has
    private val book = PinBook().also { it.check(saved ?: HomeDoc()) }

    /**
     * Tells Android what [owners] still need, one change after the other, against the layout as it is when this runs. An
     * app whose profile is paused, or that Android refused, stays in the book for the next try; nothing else is touched.
     */
    private fun syncPins(owners: Collection<ShortcutOwner>) = scope.launch(pinning) {
        val p = pins ?: return@launch
        if (owners.isEmpty() || !p.allowed()) return@launch
        pinLock.withLock {
            val gone = HashMap<Long, Boolean>() // one check of each per profile
            val available = HashMap<Long, Boolean>()
            for (owner in owners) {
                if (gone.getOrPut(owner.user) { p.gone(owner.user) }) {
                    synchronized(book) { book.forget(owner) }
                    continue
                }
                if (!available.getOrPut(owner.user) { p.available(owner.user) }) continue
                val held = p.heldIds(owner) ?: continue
                val plan = synchronized(book) { book.target(owner, held, _doc.value) }
                val ids = plan.ids
                if (ids == null || p.set(owner, ids)) synchronized(book) { book.done(owner, plan) }
            }
        }
    }

    /**
     * Runs [block] while no pins are being set: a change to Android's pins made outside the book (accepting another app's
     * request, then putting it on the home screen) is not undone by a sync that read the pins before it.
     */
    suspend fun <T> whilePinning(block: suspend () -> T): T = pinLock.withLock { block() }

    /**
     * The home screen started, or a profile came back: what is still to be told to Android is tried again. Nothing at all
     * happens when everything was told.
     */
    fun repairPins() {
        val owners = synchronized(book) { book.pending() }
        if (owners.isNotEmpty()) syncPins(owners)
    }

    /** Applies [change]; a null result (an edit that does not apply) leaves the layout as it was. */
    fun edit(change: (HomeDoc) -> HomeDoc?) {
        var before: HomeDoc? = null
        var after: HomeDoc? = null
        _doc.update { d -> (change(d) ?: d).also { before = d; after = it } }
        gone(before, after)
    }

    /** Replaces the whole layout (a restored backup): the home screen shows it at once, and it is written at once. */
    fun replace(doc: HomeDoc) {
        val before = _doc.getAndUpdate { doc }
        gone(before, doc)
        scope.launch { write(doc) }
    }

    private fun gone(before: HomeDoc?, after: HomeDoc?) {
        if (before == null || after == null || before === after) return
        val removed = HomeEdits.removedWidgets(before, after)
        if (removed.isNotEmpty()) onWidgetsGone?.invoke(removed)
        val changed = synchronized(book) { book.edited(before, after) }
        if (changed.isNotEmpty()) syncPins(changed)
    }

    /** Writes the layout now (when the home screen stops); blocks for the few milliseconds a write takes. */
    fun saveNow() = runBlocking(Dispatchers.IO) { write(_doc.value) }

    private suspend fun write(doc: HomeDoc) = writing.withLock { store.save(doc) }
}
