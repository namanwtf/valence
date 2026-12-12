package io.github.namanwtf.valence.core

/**
 * Edits of the whole home document, as the UI asks for them on one screen. Each keeps both screens consistent: when the
 * layouts are linked the other screen follows ([Linking.syncFrom]); items no screen shows any more are dropped from
 * [HomeDoc.items]. [newId] makes ids for new items (the app passes a random one, tests a counter).
 */
class HomeEdits(private val newId: () -> String) {

    fun addApp(doc: HomeDoc, screen: ScreenClass, app: AppKey, fromPage: Int = 0): HomeDoc {
        val item = AppItem(newId(), app)
        val layout = GridEngine.add(doc.screen(screen), item.id, Span(), fromPage)
        return finish(doc.copy(items = doc.items + (item.id to item)).withScreen(screen, layout), screen)
    }

    fun addShortcut(doc: HomeDoc, screen: ScreenClass, shortcut: ShortcutItem, fromPage: Int = 0): HomeDoc {
        val item = shortcut.copy(id = newId())
        val layout = GridEngine.add(doc.screen(screen), item.id, Span(), fromPage)
        return finish(doc.copy(items = doc.items + (item.id to item)).withScreen(screen, layout), screen)
    }

    /** Adds a widget at [cell] if it fits there, else at the first free place from that page. */
    fun addWidget(doc: HomeDoc, screen: ScreenClass, appWidgetId: Int, provider: String, user: Long, span: Span, cell: Cell?): HomeDoc {
        val item = WidgetItem(newId(), appWidgetId, provider, user, mapOf(screen to span))
        val base = doc.screen(screen)
        val clamped = GridEngine.spanOf(item, screen, base.grid)
        val layout = cell?.let { GridEngine.placeAt(base, item.id, it, clamped) } ?: GridEngine.add(base, item.id, clamped, cell?.page ?: 0)
        return finish(doc.copy(items = doc.items + (item.id to item)).withScreen(screen, layout), screen)
    }

    /** Moves an item (from a page or the dock) to [cell]. A cell on the page just after the last one adds that page. */
    fun move(doc: HomeDoc, screen: ScreenClass, itemId: String, cell: Cell): HomeDoc? {
        var layout = doc.screen(screen)
        if (cell.page == layout.pages) layout = GridEngine.addPage(layout)
        val next = if (layout.find(itemId) == null) {
            // from the dock to a page
            GridEngine.placeAt(GridEngine.remove(layout, itemId), itemId, cell, GridEngine.spanOf(doc.items[itemId], screen, layout.grid))
        } else {
            GridEngine.move(layout, itemId, cell)
        } ?: return null
        return finish(doc.withScreen(screen, next), screen)
    }

    fun toDock(doc: HomeDoc, screen: ScreenClass, itemId: String, slot: Int): HomeDoc? {
        if (doc.items[itemId] is WidgetItem) return null
        val next = GridEngine.toDock(doc.screen(screen), itemId, slot) ?: return null
        return finish(doc.withScreen(screen, next), screen)
    }

    /** Resizes a widget on [screen] (its size on the other screen is kept). */
    fun resizeWidget(doc: HomeDoc, screen: ScreenClass, itemId: String, span: Span): HomeDoc? {
        val widget = doc.items[itemId] as? WidgetItem ?: return null
        val layout = doc.screen(screen)
        val at = layout.find(itemId) ?: return null
        val next = GridEngine.placeAt(layout, itemId, at.cell, span) ?: return null
        val updated = widget.copy(spans = widget.spans + (screen to span))
        return finish(doc.copy(items = doc.items + (itemId to updated)).withScreen(screen, next), screen)
    }

    /** Takes an item off [screen] (on linked layouts, off both). */
    fun remove(doc: HomeDoc, screen: ScreenClass, itemId: String): HomeDoc =
        finish(doc.withScreen(screen, GridEngine.remove(doc.screen(screen), itemId)), screen)

    /**
     * Drops [draggedId] onto [targetId]: two apps make a folder in the target's place; an app dropped on a folder joins it.
     * Returns null when that combination makes no folder (widgets, shortcuts, folder on folder).
     */
    fun dropOnto(doc: HomeDoc, screen: ScreenClass, draggedId: String, targetId: String, folderTitle: String = ""): HomeDoc? {
        if (draggedId == targetId) return null
        val dragged = doc.items[draggedId] as? AppItem ?: return null
        val layout = doc.screen(screen)
        return when (val target = doc.items[targetId]) {
            is FolderItem -> {
                if (dragged.app in target.apps) return finish(doc.withScreen(screen, GridEngine.remove(layout, draggedId)), screen)
                val folder = target.copy(apps = target.apps + dragged.app)
                finish(doc.copy(items = doc.items + (folder.id to folder)).withScreen(screen, GridEngine.remove(layout, draggedId)), screen)
            }
            is AppItem -> {
                val folder = FolderItem(newId(), folderTitle, listOf(target.app, dragged.app).distinct())
                val placed = layout.find(targetId)
                val dockSlot = layout.dock.indexOf(targetId)
                var next = GridEngine.remove(GridEngine.remove(layout, draggedId), targetId)
                next = when {
                    placed != null -> next.copy(placed = next.placed + Placed(folder.id, placed.cell))
                    dockSlot >= 0 -> next.copy(dock = next.dock.toMutableList().also { it[dockSlot] = folder.id })
                    else -> return null
                }
                finish(doc.copy(items = doc.items + (folder.id to folder)).withScreen(screen, next), screen)
            }
            else -> null
        }
    }

    fun renameFolder(doc: HomeDoc, folderId: String, title: String): HomeDoc? {
        val folder = doc.items[folderId] as? FolderItem ?: return null
        return doc.copy(items = doc.items + (folderId to folder.copy(title = title.trim())))
    }

    /** Takes [app] out of a folder and puts it on [screen] at the first free place. A folder left with one app becomes that app. */
    fun takeOutOfFolder(doc: HomeDoc, screen: ScreenClass, folderId: String, app: AppKey): HomeDoc? {
        val folder = doc.items[folderId] as? FolderItem ?: return null
        if (app !in folder.apps) return null
        val rest = folder.apps - app
        var next = doc.copy(items = doc.items + (folderId to folder.copy(apps = rest)))
        if (rest.size == 1) next = unwrapFolder(next, folderId, rest.single())
        val page = next.screen(screen).find(folderId)?.cell?.page ?: 0
        return addApp(next, screen, app, page)
    }

    private fun unwrapFolder(doc: HomeDoc, folderId: String, last: AppKey): HomeDoc {
        val item = AppItem(newId(), last)
        var out = doc.copy(items = doc.items + (item.id to item))
        for (c in ScreenClass.entries) {
            val l = out.screen(c)
            val placed = l.placed.map { if (it.itemId == folderId) it.copy(itemId = item.id) else it }
            val dock = l.dock.map { if (it == folderId) item.id else it }
            out = out.withScreen(c, l.copy(placed = placed, dock = dock))
        }
        return prune(out)
    }

    /** An app was uninstalled (or its profile removed): it disappears everywhere, from folders too. */
    fun removeApp(doc: HomeDoc, matches: (AppKey) -> Boolean): HomeDoc {
        var out = doc
        for ((id, item) in doc.items) {
            when (item) {
                is AppItem -> if (matches(item.app)) {
                    for (c in ScreenClass.entries) out = out.withScreen(c, GridEngine.remove(out.screen(c), id))
                }
                is FolderItem -> {
                    val rest = item.apps.filterNot(matches)
                    if (rest.size != item.apps.size) {
                        out = when (rest.size) {
                            0 -> ScreenClass.entries.fold(out) { d, c -> d.withScreen(c, GridEngine.remove(d.screen(c), id)) }
                            1 -> unwrapFolder(out.copy(items = out.items + (id to item.copy(apps = rest))), id, rest.single())
                            else -> out.copy(items = out.items + (id to item.copy(apps = rest)))
                        }
                    }
                }
                else -> Unit
            }
        }
        return prune(out)
    }

    /** Turns linking on (the inner screen follows [source]) or off (each screen keeps what it shows now). */
    fun setLinked(doc: HomeDoc, linked: Boolean, source: ScreenClass = ScreenClass.COVER): HomeDoc =
        if (linked) Linking.syncFrom(doc.copy(linked = true), source) else doc.copy(linked = false)

    /** Changes a screen's grid or dock size; items that no longer fit are placed again in reading order. */
    fun resizeGrid(doc: HomeDoc, screen: ScreenClass, grid: Grid, dockSlots: Int): HomeDoc {
        val old = doc.screen(screen)
        val dockItems = old.dock.filterNotNull()
        val kept = dockItems.take(dockSlots)
        val order = GridEngine.readingOrder(old).map { it.itemId } + dockItems.drop(dockSlots)
        val target = ScreenLayout(grid = grid, dockSlots = dockSlots)
        var layout = if (grid == old.grid) old.copy(dockSlots = dockSlots, dock = List(dockSlots) { null })
        else Linking.reflow(order.filter { it !in kept }, doc.items, screen, target)
        if (grid == old.grid) {
            for (id in dockItems.drop(dockSlots)) layout = GridEngine.add(layout, id, GridEngine.spanOf(doc.items[id], screen, grid))
        }
        layout = layout.copy(dockSlots = dockSlots, dock = List(dockSlots) { i -> kept.getOrNull(i) })
        return finish(doc.withScreen(screen, layout), screen)
    }

    private fun finish(doc: HomeDoc, screen: ScreenClass): HomeDoc {
        val minPages = if (screen == ScreenClass.INNER) 2 else 1
        val compacted = doc.withScreen(screen, GridEngine.compact(doc.screen(screen), minPages, multipleOf = minPages))
        return prune(Linking.syncFrom(compacted, screen))
    }

    /** Drops items that no screen shows. */
    fun prune(doc: HomeDoc): HomeDoc {
        val used = ScreenClass.entries.flatMapTo(HashSet()) { doc.screen(it).itemIds() }
        return if (doc.items.keys.all { it in used }) doc else doc.copy(items = doc.items.filterKeys { it in used })
    }
}
