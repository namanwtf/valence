package io.github.namanwtf.valence.data

import io.github.namanwtf.valence.core.HomeDoc
import io.github.namanwtf.valence.core.HomeEdits
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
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

    private val saved = store.load()
    private val _doc = MutableStateFlow(saved ?: HomeDoc())
    val doc: StateFlow<HomeDoc> = _doc

    /** There was no saved layout: the first home screen is still to be made. */
    val isFirstRun: Boolean = saved == null

    val edits = HomeEdits { LayoutStore.newId() }

    init {
        scope.launch { _doc.drop(1).debounce(500).collect { write(it) } }
    }

    /** Applies [change]; a null result (an edit that does not apply) leaves the layout as it was. */
    fun edit(change: (HomeDoc) -> HomeDoc?) = _doc.update { change(it) ?: it }

    /** Replaces the whole layout (a restored backup): the home screen shows it at once, and it is written at once. */
    fun replace(doc: HomeDoc) {
        _doc.value = doc
        scope.launch { write(doc) }
    }

    /** Writes the layout now (when the home screen stops); blocks for the few milliseconds a write takes. */
    fun saveNow() = runBlocking(Dispatchers.IO) { write(_doc.value) }

    private suspend fun write(doc: HomeDoc) = writing.withLock { store.save(doc) }
}
