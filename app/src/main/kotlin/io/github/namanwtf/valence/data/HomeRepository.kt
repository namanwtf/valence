package io.github.namanwtf.valence.data

import io.github.namanwtf.valence.core.HomeDoc
import io.github.namanwtf.valence.core.HomeEdits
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

    /** How the pins Valence holds with Android are read and set (see [syncPins]). */
    interface Pins {
        fun allowed(): Boolean

        /** The app's profile is there and running (not a paused work profile, not a locked space). */
        fun available(owner: ShortcutOwner): Boolean

        /** The ids of the app's shortcuts Valence holds pinned now; null if they cannot be read. */
        fun heldIds(owner: ShortcutOwner): Set<String>?

        /** Sets an app's pins to exactly [ids]; false if Android could not be told (not the home app, a paused profile). */
        fun set(owner: ShortcutOwner, ids: Set<String>): Boolean
    }

    var pins: Pins? = null

    // the apps whose last pin change Android refused: tried again later, and only those. A new process starts with the apps
    // of the layout it read (a refusal before it may not have been put right); an unreadable layout gives none, so nothing
    // Valence holds is ever unpinned because a file could not be read
    private val failed = java.util.Collections.synchronizedSet(HashSet(HomeEdits.pinnedShortcuts(saved ?: HomeDoc()).keys))

    /**
     * Makes the pins of [owners] match the layout as it is when this runs, one change after the other: a later layout
     * always wins, whatever order the edits came in. Only an edit of the layout ever removes a pin. An app named in items
     * this version cannot read only gains pins, never loses one, as this version cannot tell which of them those items hold.
     */
    private fun syncPins(owners: Collection<ShortcutOwner>) = scope.launch(pinning) {
        val p = pins ?: return@launch
        val doc = _doc.value
        val wanted = HomeEdits.pinnedShortcuts(doc)
        val unmanaged = HomeEdits.unmanagedPackages(doc)
        for (owner in owners) {
            var ids = wanted[owner].orEmpty()
            if (owner.packageName in unmanaged) {
                val held = p.heldIds(owner) ?: continue
                if (held.containsAll(ids)) continue
                ids = held + ids
            }
            if (p.set(owner, ids)) failed -= owner else failed += owner
        }
    }

    /**
     * The home screen started, or a profile came back: the apps whose pin change Android refused are tried again, once their
     * profile is running and Valence is the home app. Nothing at all happens when no change was refused.
     */
    fun repairPins() {
        if (failed.isEmpty()) return
        scope.launch(pinning) {
            val p = pins ?: return@launch
            if (!p.allowed()) return@launch
            val ready = synchronized(failed) { failed.toList() }.filter { p.available(it) }
            if (ready.isNotEmpty()) syncPins(ready)
        }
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
        val changed = HomeEdits.changedPins(before, after)
        if (changed.isNotEmpty()) syncPins(changed.keys)
    }

    /** Writes the layout now (when the home screen stops); blocks for the few milliseconds a write takes. */
    fun saveNow() = runBlocking(Dispatchers.IO) { write(_doc.value) }

    private suspend fun write(doc: HomeDoc) = writing.withLock { store.save(doc) }
}
