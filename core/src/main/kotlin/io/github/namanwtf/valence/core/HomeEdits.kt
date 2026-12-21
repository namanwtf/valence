package io.github.namanwtf.valence.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

/**
 * Edits of the whole home document, as the UI asks for them on one screen. Each keeps both screens consistent: when the
 * layouts are linked the other screen follows ([Linking.syncFrom]); items no screen shows any more are dropped from
 * [HomeDoc.items]. An edit of an item that the screen does not show returns null (or the document unchanged). [newId] makes ids
 * for new items (the app passes a random one, tests a counter).
 */
class HomeEdits(private val newId: () -> String) {

    fun addApp(doc: HomeDoc, screen: ScreenClass, app: AppKey, fromPage: Int = 0): HomeDoc {
        val item = AppItem(newId(), app)
        val layout = GridEngine.add(doc.screen(screen), item.id, Span(), fromPage)
        return finish(doc.copy(items = doc.items + (item.id to item)).withScreen(screen, layout), screen)
    }

    /**
     * Newly installed apps, each put on every screen that does not show it yet (on its own, in the dock or in a folder):
     * the first free cell after the first view (one page folded, two side by side unfolded), or from the first page when
     * there is no other, adding a page when all are full. The first view is the one the person arranged to see first, so
     * it is left as it is when there is room elsewhere. Each screen gets its own item, as
     * separate layouts never share one; linked layouts get it once and follow the cover.
     */
    fun addNewApps(doc: HomeDoc, apps: List<AppKey>): HomeDoc {
        var d = doc
        val screens = if (doc.linked) listOf(ScreenClass.COVER) else ScreenClass.entries
        for (app in apps.distinct()) {
            for (screen in screens) {
                if (shows(d, screen, app)) continue
                val item = AppItem(newId(), app)
                val layout = d.screen(screen)
                d = d.copy(items = d.items + (item.id to item))
                    .withScreen(screen, GridEngine.add(layout, item.id, Span(), GridEngine.pagesPerSpread(screen).takeIf { layout.pages > it } ?: 0))
            }
        }
        return if (d === doc) doc else finishAll(d)
    }

    /** True when [screen] shows [app], on a page, in the dock or in a folder. */
    private fun shows(doc: HomeDoc, screen: ScreenClass, app: AppKey): Boolean =
        doc.screen(screen).itemIds().any { id ->
            when (val item = doc.items[id]) {
                is AppItem -> item.app == app
                is FolderItem -> app in item.apps
                else -> false
            }
        }

    fun addShortcut(doc: HomeDoc, screen: ScreenClass, shortcut: ShortcutItem, fromPage: Int = 0): HomeDoc {
        val item = shortcut.copy(id = newId())
        val layout = GridEngine.add(doc.screen(screen), item.id, Span(), fromPage)
        return finish(doc.copy(items = doc.items + (item.id to item)).withScreen(screen, layout), screen)
    }

    /** Adds a widget at [cell] if it fits there, else at the first free place from that page. */
    fun addWidget(doc: HomeDoc, screen: ScreenClass, appWidgetId: Int, provider: String, user: Long, span: Span, cell: Cell?): HomeDoc {
        val item = WidgetItem(newId(), appWidgetId, provider, user, mapOf(screen to span.withinLargestGrid()))
        val base = doc.screen(screen)
        val clamped = GridEngine.spanOf(item, screen, base.grid)
        val layout = cell?.let { GridEngine.placeAt(base, item.id, it, clamped) } ?: GridEngine.add(base, item.id, clamped, cell?.page ?: 0)
        return finish(doc.copy(items = doc.items + (item.id to item)).withScreen(screen, layout), screen)
    }

    /** Moves an item (from a page or the dock) to [cell]. A cell on the page just after the last one adds that page. */
    fun move(doc: HomeDoc, screen: ScreenClass, itemId: String, cell: Cell): HomeDoc? {
        var layout = doc.screen(screen)
        if (itemId !in doc.items || !layout.shows(itemId)) return null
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
        val item = doc.items[itemId] ?: return null
        if (item is SpannedItem || !doc.screen(screen).shows(itemId)) return null
        val next = GridEngine.toDock(doc.screen(screen), itemId, slot) ?: return null
        return finish(doc.withScreen(screen, next), screen)
    }

    /** Resizes a widget or a widget stack on [screen] (its size on the other screen is kept). */
    fun resizeWidget(doc: HomeDoc, screen: ScreenClass, itemId: String, span: Span): HomeDoc? {
        val widget = doc.items[itemId] as? SpannedItem ?: return null
        val layout = doc.screen(screen)
        val at = layout.find(itemId) ?: return null
        val next = GridEngine.placeAt(layout, itemId, at.cell, span) ?: return null
        val updated = widget.withSpans(widget.spans + (screen to span.withinLargestGrid()))
        return finish(doc.copy(items = doc.items + (itemId to updated)).withScreen(screen, next), screen)
    }

    /**
     * Stacks [draggedId] onto [targetId] (a widget dropped on a widget, or on a stack, or two stacks): the result is one stack
     * in the target's place, holding the target's widget(s) then the dragged one(s), with the target's footprint. An app widget
     * id already in the stack is not added again. Returns null when either is not a widget or stack, the screen does not show
     * both, or they are the same. Widgets and stacks are shared across linked screens, so one edit serves both.
     */
    fun stackWidgets(doc: HomeDoc, screen: ScreenClass, targetId: String, draggedId: String): HomeDoc? {
        if (targetId == draggedId) return null
        val target = doc.items[targetId] as? SpannedItem ?: return null
        val dragged = doc.items[draggedId] as? SpannedItem ?: return null
        val layout = doc.screen(screen)
        if (!layout.shows(targetId) || !layout.shows(draggedId)) return null
        if (layout.find(targetId) == null) return null // the target must be placed on this screen, not in the dock
        val widgets = (widgetsOf(target) + widgetsOf(dragged)).distinctBy { it.appWidgetId }
        val stackItem = when (target) {
            is WidgetStackItem -> target.copy(stack = target.stack.copy(widgets = widgets).normalised())
            is WidgetItem -> WidgetStackItem(newId(), WidgetStack(widgets, 0), target.spans, target.unknownSpans)
        }
        // widgets and stacks are shared across screens, so every screen is kept consistent: the dragged widget goes from each,
        // and where the target was a plain widget (now a new stack id) the stack takes its place on each screen that showed it.
        var out = doc.copy(items = doc.items - draggedId - targetId + (stackItem.id to stackItem))
        for (c in ScreenClass.entries) {
            var l = GridEngine.remove(doc.screen(c), draggedId)
            if (target is WidgetItem) {
                val at = l.find(targetId)
                l = GridEngine.remove(l, targetId)
                if (at != null) l = l.copy(placed = l.placed + Placed(stackItem.id, at.cell, at.span))
            }
            out = out.withScreen(c, GridEngine.compact(l, c))
        }
        return prune(Linking.syncFrom(out, screen))
    }

    /**
     * Takes the widget with [appWidgetId] out of the stack [stackId]. A stack left with one widget becomes that plain widget in
     * place, and one left with none goes. The widget's own app widget id is freed by the usual path ([removedWidgets]). Returns
     * null when [stackId] is no stack or does not hold that widget.
     */
    fun removeFromStack(doc: HomeDoc, stackId: String, appWidgetId: Int): HomeDoc? {
        val stack = doc.items[stackId] as? WidgetStackItem ?: return null
        if (stack.stack.widgets.none { it.appWidgetId == appWidgetId }) return null
        val rest = stack.stack.remove(appWidgetId)
        return when (rest.size) {
            0 -> finishAll(ScreenClass.entries.fold(doc) { d, c -> if (d.screen(c).shows(stackId)) d.withScreen(c, GridEngine.remove(d.screen(c), stackId)) else d })
            1 -> unwrapStack(doc.copy(items = doc.items + (stackId to stack.copy(stack = rest))), stackId, rest.widgets.single())
            else -> doc.copy(items = doc.items + (stackId to stack.copy(stack = rest)))
        }
    }

    /** Shows the widget at [index] of the stack [stackId] (brought into range). Null when [stackId] is no stack. */
    fun showInStack(doc: HomeDoc, stackId: String, index: Int): HomeDoc? {
        val stack = doc.items[stackId] as? WidgetStackItem ?: return null
        val shown = stack.stack.show(index)
        return if (shown == stack.stack) doc else doc.copy(items = doc.items + (stackId to stack.copy(stack = shown)))
    }

    /** Moves the widget at [from] to [to] within the stack [stackId], keeping the same widget shown. Null when no stack. */
    fun reorderStack(doc: HomeDoc, stackId: String, from: Int, to: Int): HomeDoc? {
        val stack = doc.items[stackId] as? WidgetStackItem ?: return null
        val moved = stack.stack.move(from, to)
        return if (moved == stack.stack) doc else doc.copy(items = doc.items + (stackId to stack.copy(stack = moved)))
    }

    private fun widgetsOf(item: SpannedItem): List<StackWidget> = when (item) {
        is WidgetItem -> listOf(StackWidget(item.appWidgetId, item.provider, item.user))
        is WidgetStackItem -> item.stack.widgets
    }

    /** Takes an item off [screen] (on linked layouts, off both). */
    fun remove(doc: HomeDoc, screen: ScreenClass, itemId: String): HomeDoc {
        if (!doc.screen(screen).shows(itemId)) return doc
        return finish(doc.withScreen(screen, GridEngine.remove(doc.screen(screen), itemId)), screen)
    }

    /**
     * Drops [draggedId] onto [targetId]: two apps make a folder in the target's place; an app dropped on a folder joins it; an
     * app dropped on another icon of the same app (or on a folder that has it) is a duplicate and goes. Returns null when that
     * combination makes no folder (widgets, shortcuts, folder on folder) or the screen does not show both.
     */
    fun dropOnto(doc: HomeDoc, screen: ScreenClass, draggedId: String, targetId: String, folderTitle: String = ""): HomeDoc? {
        if (draggedId == targetId) return null
        val dragged = doc.items[draggedId] as? AppItem ?: return null
        val layout = doc.screen(screen)
        if (!layout.shows(draggedId) || !layout.shows(targetId)) return null
        val withoutDragged = GridEngine.remove(layout, draggedId)
        return when (val target = doc.items[targetId]) {
            is FolderItem -> {
                val folder = if (dragged.app in target.apps) target else target.copy(apps = target.apps + dragged.app)
                finish(doc.copy(items = doc.items + (folder.id to folder)).withScreen(screen, withoutDragged), screen)
            }
            is AppItem -> {
                if (target.app == dragged.app) return finish(doc.withScreen(screen, withoutDragged), screen)
                val folder = FolderItem(newId(), folderTitle, listOf(target.app, dragged.app))
                val placed = layout.find(targetId)
                val next = GridEngine.remove(withoutDragged, targetId).let { l ->
                    if (placed != null) l.copy(placed = l.placed + Placed(folder.id, placed.cell))
                    else l.copy(dock = l.dock.toMutableList().also { it[layout.dock.indexOf(targetId)] = folder.id })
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

    /**
     * Takes [app] out of a folder and puts it on [screen] at the first free place from the folder's page. A folder left with one
     * app becomes that app; a folder of one (from an older file) becomes its app in place.
     */
    fun takeOutOfFolder(doc: HomeDoc, screen: ScreenClass, folderId: String, app: AppKey): HomeDoc? {
        val folder = doc.items[folderId] as? FolderItem ?: return null
        val layout = doc.screen(screen)
        if (app !in folder.apps || !layout.shows(folderId)) return null
        val page = layout.find(folderId)?.cell?.page ?: 0 // read now: unwrapping the folder replaces its id
        if (folder.apps.size == 1) return finish(unwrapFolder(doc, folderId, app), screen)
        return addApp(removeFromFolder(doc, folderId, app) ?: return null, screen, app, page)
    }

    /**
     * Takes [app] out of a folder without putting it anywhere: for a drag that carries it out, which places it itself, or
     * drops it on the remove zone. A folder left with one app becomes that app, and one left with none goes.
     */
    fun removeFromFolder(doc: HomeDoc, folderId: String, app: AppKey): HomeDoc? {
        val folder = doc.items[folderId] as? FolderItem ?: return null
        if (app !in folder.apps) return null
        val rest = folder.apps - app
        return when (rest.size) {
            0 -> finishAll(ScreenClass.entries.fold(doc) { d, c -> if (d.screen(c).shows(folderId)) d.withScreen(c, GridEngine.remove(d.screen(c), folderId)) else d })
            1 -> unwrapFolder(doc.copy(items = doc.items + (folderId to folder.copy(apps = rest))), folderId, rest.single())
            else -> doc.copy(items = doc.items + (folderId to folder.copy(apps = rest)))
        }
    }

    private fun unwrapFolder(doc: HomeDoc, folderId: String, last: AppKey): HomeDoc {
        val item = AppItem(newId(), last)
        val out = renamed(doc.copy(items = doc.items + (item.id to item)), mapOf(folderId to item.id), ScreenClass.entries)
        return prune(out)
    }

    /** Turns the stack [stackId] into a plain widget holding its one remaining [last] widget, keeping the stack's footprint. */
    private fun unwrapStack(doc: HomeDoc, stackId: String, last: StackWidget): HomeDoc {
        val stack = doc.items[stackId] as? WidgetStackItem
        val item = WidgetItem(newId(), last.appWidgetId, last.provider, last.user, stack?.spans.orEmpty(), stack?.unknownSpans.orEmpty())
        val out = renamed(doc.copy(items = doc.items + (item.id to item)), mapOf(stackId to item.id), ScreenClass.entries)
        return prune(out)
    }

    /**
     * An app was uninstalled (or its profile removed): it disappears everywhere, from folders too, with its shortcuts and
     * widgets. A shortcut is matched as `AppKey(packageName, user)` and a widget as `AppKey(provider, user)`, so a predicate on
     * [AppKey.packageName] and [AppKey.user] matches all three.
     */
    fun removeApp(doc: HomeDoc, matches: (AppKey) -> Boolean): HomeDoc {
        var out = doc
        for ((id, item) in doc.items) {
            val gone = when (item) {
                is AppItem -> matches(item.app)
                is ShortcutItem -> matches(AppKey(item.packageName, item.user))
                is WidgetItem -> matches(AppKey(item.provider, item.user))
                is FolderItem -> {
                    val rest = item.apps.filterNot(matches)
                    if (rest.size != item.apps.size) when (rest.size) {
                        0 -> Unit
                        1 -> out = unwrapFolder(out.copy(items = out.items + (id to item.copy(apps = rest))), id, rest.single())
                        else -> out = out.copy(items = out.items + (id to item.copy(apps = rest)))
                    }
                    rest.isEmpty() && item.apps.isNotEmpty()
                }
                is WidgetStackItem -> {
                    val rest = item.stack.widgets.filterNot { matches(AppKey(it.provider, it.user)) }
                    if (rest.size != item.stack.widgets.size) when (rest.size) {
                        0 -> Unit
                        1 -> out = unwrapStack(out.copy(items = out.items + (id to item.copy(stack = item.stack.copy(widgets = rest).normalised()))), id, rest.single())
                        else -> out = out.copy(items = out.items + (id to item.copy(stack = item.stack.copy(widgets = rest).normalised())))
                    }
                    rest.isEmpty() && item.stack.widgets.isNotEmpty()
                }
                is UnknownItem -> false
            }
            if (gone) out = ScreenClass.entries.fold(out) { d, c -> d.withScreen(c, GridEngine.remove(d.screen(c), id)) }
        }
        return if (out == doc) doc else finishAll(out)
    }

    /** [removeApp] for every app, shortcut and widget of [packageName] in the profile [user]. */
    fun removeApp(doc: HomeDoc, packageName: String, user: Long): HomeDoc =
        removeApp(doc) { it.packageName == packageName && it.user == user }

    /**
     * Turns linking on (the other screen follows [source], and what only it showed goes) or off (each screen keeps what it shows
     * now, as its own items: see [unshare]). Widgets that go are in [removedWidgets].
     */
    fun setLinked(doc: HomeDoc, linked: Boolean, source: ScreenClass = ScreenClass.COVER): HomeDoc =
        if (linked) prune(Linking.syncFrom(doc.copy(linked = true), source)) else unshare(doc.copy(linked = false))

    /**
     * Gives each screen its own copy of every item that more than one screen shows, so that an edit of a folder on one screen
     * does not change the other. The first screen class keeps the ids. Widgets and widget stacks stay shared: one app widget id
     * serves both screens, with a size per screen; unknown items stay shared too, as they are never edited.
     */
    private fun unshare(doc: HomeDoc): HomeDoc {
        var out = doc
        val seen = HashSet<String>()
        for (c in ScreenClass.entries) {
            val renames = HashMap<String, String>()
            val shown = out.screen(c).itemIds()
            for (id in shown) {
                if (id !in seen) continue
                val item = out.items[id]
                if (item == null || item is SpannedItem || item is UnknownItem) continue
                val copy = item.withId(newId())
                renames[id] = copy.id
                out = out.copy(items = out.items + (copy.id to copy))
            }
            seen += shown
            out = renamed(out, renames, listOf(c))
        }
        return out
    }

    private fun Item.withId(id: String): Item = when (this) {
        is AppItem -> copy(id = id)
        is ShortcutItem -> copy(id = id)
        is FolderItem -> copy(id = id)
        is WidgetItem -> copy(id = id)
        is WidgetStackItem -> copy(id = id)
        is UnknownItem -> copy(id = id)
    }

    /** Replaces item ids on the pages and in the docks of [screens]: [ids] maps each old id to its new one. */
    private fun renamed(doc: HomeDoc, ids: Map<String, String>, screens: List<ScreenClass>): HomeDoc {
        if (ids.isEmpty()) return doc
        return screens.fold(doc) { d, c ->
            val l = d.screen(c)
            val placed = l.placed.map { p -> ids[p.itemId]?.let { p.copy(itemId = it) } ?: p }
            d.withScreen(c, l.copy(placed = placed, dock = l.dock.map { id -> id?.let { ids[it] ?: it } }))
        }
    }

    /**
     * Changes a screen's grid or dock size. Items whose cell and span still fit keep them, and dock items keep their slot where it
     * still exists; the rest are placed again in reading order: on the pages from their own page on, in a free dock slot, or
     * (dock items with no slot left) on the pages.
     */
    fun resizeGrid(doc: HomeDoc, screen: ScreenClass, grid: Grid, dockSlots: Int): HomeDoc {
        val old = doc.screen(screen)
        val (dock, spill) = GridEngine.fitDock(old.dock, dockSlots)
        var layout = ScreenLayout(grid = grid, dockSlots = dockSlots, pages = old.pages, dock = dock)
        val again = mutableListOf<Placed>()
        for (p in GridEngine.readingOrder(old)) {
            if (GridEngine.fits(layout, p.cell, p.span)) layout = layout.copy(placed = layout.placed + p) else again += p
        }
        for (p in again) {
            layout = GridEngine.add(layout, p.itemId, GridEngine.spanOf(doc.items[p.itemId], screen, grid, fallback = p.span), p.cell.page)
        }
        for (id in spill) layout = GridEngine.add(layout, id)
        return finish(doc.withScreen(screen, layout), screen)
    }

    /**
     * Repairs a document read from a file, keeping all it can, so that it has no [GridEngine.problems]: each item takes the id
     * of its key; a folder of one becomes its app and an empty one goes; a widget stack of one becomes a plain widget and an
     * empty one goes; ids that are no item go; an item outside the grid,
     * overlapping one before it (in reading order) or shown twice is placed again from its own page; a widget or stack in the
     * dock goes onto the pages, and a second item of one app widget id on a screen goes; then the pages are compacted (whole spreads on
     * the inner screen), linked layouts that differ follow the cover again ([relinked]), and items no screen shows are dropped.
     * A consistent document as this app writes it comes back unchanged.
     */
    fun repair(doc: HomeDoc): HomeDoc {
        var out = doc.copy(items = doc.items.mapValues { (key, item) -> if (item.id == key) item else item.withId(key) })
        for (folder in out.items.values.filterIsInstance<FolderItem>()) {
            val apps = folder.apps.distinct()
            out = when (apps.size) {
                0 -> out.copy(items = out.items - folder.id) // its places go below, as ids that are no item
                1 -> unwrapFolder(out, folder.id, apps.single())
                else -> if (apps == folder.apps) out else out.copy(items = out.items + (folder.id to folder.copy(apps = apps)))
            }
        }
        for (stack in out.items.values.filterIsInstance<WidgetStackItem>()) {
            val widgets = stack.stack.widgets.distinctBy { it.appWidgetId }
            out = when (widgets.size) {
                0 -> out.copy(items = out.items - stack.id) // its places go below, as ids that are no item
                1 -> unwrapStack(out, stack.id, widgets.single())
                else -> stack.stack.copy(widgets = widgets).normalised().let { if (it == stack.stack) out else out.copy(items = out.items + (stack.id to stack.copy(stack = it))) }
            }
        }
        for (c in ScreenClass.entries) out = out.withScreen(c, repaired(out.screen(c), out.items, c))
        return prune(if (out.linked) relinked(out) else out)
    }

    /**
     * Linked layouts that do not show the same items (a damaged file) follow the cover again, with what only another screen
     * shows added to the cover's end first, so the next edit does not drop it unseen.
     */
    private fun relinked(doc: HomeDoc): HomeDoc {
        val shown = ScreenClass.entries.map { doc.screen(it).itemIds() }
        if (shown.distinct().size == 1) return doc
        var cover = doc.screen(ScreenClass.COVER)
        val widgetIds = cover.itemIds().flatMapTo(HashSet()) { (doc.items[it] as? SpannedItem)?.appWidgetIds.orEmpty() }
        val lastPage = cover.pages - 1 // from the cover's last page on, filling it before adding pages
        for (id in shown.flatten().distinct() - cover.itemIds()) {
            val item = doc.items[id]
            val ids = (item as? SpannedItem)?.appWidgetIds
            if (ids != null) { if (ids.any { it in widgetIds }) continue; widgetIds += ids }
            cover = GridEngine.add(cover, id, GridEngine.spanOf(item, ScreenClass.COVER, cover.grid, fallback = Span(2, 2)), lastPage)
        }
        return Linking.syncFrom(doc.withScreen(ScreenClass.COVER, GridEngine.compact(cover, ScreenClass.COVER)), ScreenClass.COVER)
    }

    private fun repaired(layout: ScreenLayout, items: Map<String, Item>, screen: ScreenClass): ScreenLayout {
        val shown = HashSet<String>()
        val widgetIds = HashSet<Int>() // one app widget id is shown once per screen: the first in reading order stays
        fun firstOfItsWidget(id: String): Boolean {
            val ids = (items[id] as? SpannedItem)?.appWidgetIds ?: return true
            if (ids.distinct().size != ids.size || ids.any { it in widgetIds }) return false
            widgetIds += ids
            return true
        }
        val keep = sortedSetOf<Int>() // indices into layout.placed, so that what is kept keeps its order
        val again = mutableListOf<Placed>()
        var kept = layout.copy(placed = emptyList(), dock = List(layout.dockSlots) { null })
        val byReading = layout.placed.indices.sortedWith(compareBy({ layout.placed[it].cell.page }, { layout.placed[it].cell.row }, { layout.placed[it].cell.col }))
        for (i in byReading) {
            val p = layout.placed[i]
            if (p.itemId !in items || p.itemId in shown) continue
            if (p.cell.page in 0 until layout.pages && GridEngine.fits(kept, p.cell, p.span) && firstOfItsWidget(p.itemId)) {
                shown += p.itemId
                keep += i
                kept = kept.copy(placed = kept.placed + p)
            } else {
                again += p
            }
        }
        // a dock slot comes before a place that has to be found again; a widget in the dock goes onto the pages
        val dock = MutableList<String?>(layout.dockSlots) { null }
        layout.dock.forEachIndexed { slot, id ->
            when {
                id == null || id !in items || id in shown -> Unit
                items[id] is SpannedItem -> again += Placed(id, Cell(0, 0, 0))
                else -> {
                    shown += id
                    dock[slot] = id
                }
            }
        }
        // no more pages than those in use, so that an absurd page count costs nothing
        val pages = (kept.placed.maxOfOrNull { it.cell.page } ?: 0) + 1
        kept = kept.copy(pages = pages, placed = keep.map { layout.placed[it] }, dock = dock)
        for (p in again) {
            if (!shown.add(p.itemId) || !firstOfItsWidget(p.itemId)) continue
            val span = when (val item = items[p.itemId]) {
                is SpannedItem -> GridEngine.spanOf(item, screen, kept.grid, fallback = Span(2, 2))
                is UnknownItem -> p.span // add clamps it to the grid
                else -> Span()
            }
            kept = GridEngine.add(kept, p.itemId, span, p.cell.page.coerceIn(0, kept.pages))
        }
        return GridEngine.compact(kept, screen)
    }

    private fun finish(doc: HomeDoc, screen: ScreenClass): HomeDoc {
        val compacted = doc.withScreen(screen, GridEngine.compact(doc.screen(screen), screen))
        return prune(Linking.syncFrom(compacted, screen))
    }

    /** [finish] after an edit of every screen: each is compacted; linked layouts then follow the cover. */
    private fun finishAll(doc: HomeDoc): HomeDoc {
        val compacted = ScreenClass.entries.fold(doc) { d, c -> d.withScreen(c, GridEngine.compact(d.screen(c), c)) }
        return prune(Linking.syncFrom(compacted, ScreenClass.COVER))
    }

    /**
     * Drops items that no screen shows. A layout of a screen class this version does not know ([HomeDoc.unknownScreens]) counts
     * as showing every id it names anywhere, as its shape is not known.
     */
    fun prune(doc: HomeDoc): HomeDoc {
        val used = ScreenClass.entries.flatMapTo(HashSet()) { doc.screen(it).itemIds() }
        for (layout in doc.unknownScreens.values) collectStrings(layout, used)
        return if (doc.items.keys.all { it in used }) doc else doc.copy(items = doc.items.filterKeys { it in used })
    }

    companion object {
        /**
         * The shortcuts the home screen holds, by app and profile: what the launcher keeps pinned with the system. An app
         * whose set changed has its pins replaced with the new set (an empty set unpins them all).
         */
        fun pinnedShortcuts(doc: HomeDoc): Map<ShortcutOwner, Set<String>> =
            doc.items.values.filterIsInstance<ShortcutItem>()
                .groupBy({ ShortcutOwner(it.packageName, it.user) }, { it.shortcutId })
                .mapValues { it.value.toSet() }

        /** The apps whose pinned shortcuts differ between [before] and [after], with the set each should have now. */
        fun changedPins(before: HomeDoc, after: HomeDoc): Map<ShortcutOwner, Set<String>> {
            val old = pinnedShortcuts(before)
            val new = pinnedShortcuts(after)
            return (old.keys + new.keys).filter { old[it] != new[it] }.associateWith { new[it].orEmpty() }
        }

        /**
         * The widgets (plain, or members of a stack) of [before] whose app widget id nothing in [after] uses: after an edit
         * (removing, unlinking, an uninstall, a widget taken out of a stack), the UI frees their ids with the widget host. A
         * dropped stack member is returned as a plain [WidgetItem] carrying its app widget id, since the caller frees by id.
         */
        fun removedWidgets(before: HomeDoc, after: HomeDoc): List<WidgetItem> {
            val kept = widgetIds(after)
            val held = before.items.values.flatMap { item ->
                when (item) {
                    is WidgetItem -> listOf(item)
                    // a dropped stack member is reported as a plain widget carrying its app widget id, for the host to free
                    is WidgetStackItem -> item.stack.widgets.map { WidgetItem(item.id, it.appWidgetId, it.provider, it.user) }
                    else -> emptyList()
                }
            }
            return held.filter { it.appWidgetId !in kept }.distinctBy { it.appWidgetId }
        }

        /**
         * Apps named anywhere in items this version cannot read (a newer version's shortcut, say): their pins are only ever
         * added to, since this version cannot tell which of them those items hold.
         */
        fun unmanagedPackages(doc: HomeDoc): Set<String> {
            val names = HashSet<String>()
            for (item in doc.items.values) if (item is UnknownItem) collectStrings(item.json, names)
            return names
        }

        /**
         * Every app widget id the document holds: its widgets', and any "appWidgetId" number inside an item this version cannot
         * read ([UnknownItem]: a widget written by a newer version, or one with fields this one does not know). The widget host
         * frees only ids outside this set, so a widget kept unread is still there for the version that reads it.
         */
        fun widgetIds(doc: HomeDoc): Set<Int> {
            val ids = HashSet<Int>()
            for (item in doc.items.values) when (item) {
                is WidgetItem -> ids += item.appWidgetId
                is WidgetStackItem -> ids += item.stack.appWidgetIds
                is UnknownItem -> collectWidgetIds(item.json, ids)
                else -> Unit
            }
            return ids
        }
    }
}

/**
 * The integers under an "appWidgetId" key anywhere in [e] (a newer item may hold widgets inside it). A number written as a
 * string counts too: keeping an id too many only costs a widget id, freeing one too many loses a widget.
 */
internal fun collectWidgetIds(e: JsonElement, into: MutableSet<Int>) {
    when (e) {
        is JsonObject -> for ((key, value) in e) {
            if (key == WIDGET_ID_KEY && value is JsonPrimitive) value.intOrNull?.let { into += it }
            else collectWidgetIds(value, into)
        }
        is JsonArray -> e.forEach { collectWidgetIds(it, into) }
        is JsonPrimitive -> Unit
    }
}

private const val WIDGET_ID_KEY = "appWidgetId"

private fun collectStrings(e: JsonElement, into: MutableSet<String>) {
    when (e) {
        is JsonObject -> e.values.forEach { collectStrings(it, into) }
        is JsonArray -> e.forEach { collectStrings(it, into) }
        is JsonPrimitive -> if (e.isString) into += e.content
    }
}

/** An app in one profile, as the owner of shortcuts. */
data class ShortcutOwner(val packageName: String, val user: Long)
