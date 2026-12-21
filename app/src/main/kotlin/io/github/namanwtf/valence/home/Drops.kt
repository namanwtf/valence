package io.github.namanwtf.valence.home

import io.github.namanwtf.valence.core.AppItem
import io.github.namanwtf.valence.core.AppKey
import io.github.namanwtf.valence.core.Cell
import io.github.namanwtf.valence.core.FolderItem
import io.github.namanwtf.valence.core.GridEngine
import io.github.namanwtf.valence.core.HomeDoc
import io.github.namanwtf.valence.core.HomeEdits
import io.github.namanwtf.valence.core.ScreenClass
import io.github.namanwtf.valence.core.SpannedItem

/**
 * What a drop does to the home layout, apart from any screen: pure, so it is unit tested.
 *
 * - On an empty cell: the item moves there (a new app from the drawer is added there).
 * - On a cell with an icon of the same size: an app dropped on an app makes a folder, an app on a folder joins it; anything
 *   else swaps places with it.
 * - On a dock slot: the same, in the dock.
 * - On the remove zone: the item leaves the home screen (the app stays installed).
 * - An app carried out of an open folder leaves the folder first (a folder left with one app becomes that app), then lands
 *   like an app from the drawer; on the remove zone it only leaves the folder; back on its own folder nothing changes.
 *
 * A drop that cannot be made (no room, a widget in the way) changes nothing, except that an app from the drawer is still
 * added, at the first free place: the user asked for it to be on the home screen.
 */
object Drops {
    sealed interface What {
        data class Item(val id: String) : What
        data class NewApp(val app: AppKey) : What
        data class FromFolder(val folderId: String, val app: AppKey) : What
    }

    sealed interface Where {
        data class OnCell(val cell: Cell) : Where
        data class OnDock(val slot: Int) : Where
        data object Remove : Where
    }

    private fun occupantOf(doc: HomeDoc, screen: ScreenClass, where: Where): String? {
        val layout = doc.screen(screen)
        return when (where) {
            is Where.OnCell -> {
                val c = where.cell
                if (c.page !in 0 until layout.pages || c.row !in 0 until layout.grid.rows || c.col !in 0 until layout.grid.columns) null
                else GridEngine.occupancy(layout, c.page)[c.row][c.col]
            }
            is Where.OnDock -> layout.dock.getOrNull(where.slot)
            Where.Remove -> null
        }
    }

    fun apply(edits: HomeEdits, doc: HomeDoc, screen: ScreenClass, what: What, where: Where): HomeDoc? {
        if (where == Where.Remove) {
            return when (what) {
                is What.Item -> edits.remove(doc, screen, what.id)
                is What.FromFolder ->
                    if (doc.screen(screen).shows(what.folderId)) edits.removeFromFolder(doc, what.folderId, what.app) else null
                is What.NewApp -> null
            }
        }
        // an app from the drawer, or out of a folder, is first added, then placed like any other item
        val (start, id) = when (what) {
            is What.Item -> doc to what.id
            is What.NewApp, is What.FromFolder -> {
                val page = (where as? Where.OnCell)?.cell?.page ?: 0
                val base = if (what is What.FromFolder) {
                    // the folder must still be on this screen and hold the app: a drop from a stale sheet changes nothing
                    if (!doc.screen(screen).shows(what.folderId)) return null
                    // let go back on its own folder: a change of mind, the folder stays as it was (its name and order too)
                    if (occupantOf(doc, screen, where) == what.folderId) return null
                    edits.removeFromFolder(doc, what.folderId, what.app) ?: return null
                } else doc
                val app = if (what is What.FromFolder) what.app else (what as What.NewApp).app
                val added = edits.addApp(base, screen, app, page)
                added to ((added.items.keys - base.items.keys).singleOrNull() ?: return added)
            }
        }
        if (!start.screen(screen).shows(id)) return null
        val layout = start.screen(screen)
        val occupant = when (where) {
            is Where.OnCell -> {
                val c = where.cell
                if (c.page !in 0 until layout.pages || c.row !in 0 until layout.grid.rows || c.col !in 0 until layout.grid.columns) null
                else GridEngine.occupancy(layout, c.page, ignoring = id)[c.row][c.col]
            }
            is Where.OnDock -> layout.dock.getOrNull(where.slot)?.takeIf { it != id }
            Where.Remove -> null
        }
        val dragged = start.items[id]
        val target = occupant?.let { start.items[it] }
        if (dragged is AppItem && (target is AppItem || target is FolderItem)) {
            edits.dropOnto(start, screen, id, occupant)?.let { return it }
        }
        // a widget (or stack) let go on another makes a stack in the target's place, the way a Pixel does (stackWidgets
        // itself declines when the target is not placed on this screen — a dock slot, say)
        if (occupant != null && dragged is SpannedItem && target is SpannedItem) {
            edits.stackWidgets(start, screen, occupant, id)?.let { return it }
        }
        val placed = when (where) {
            is Where.OnCell -> edits.move(start, screen, id, where.cell)
            is Where.OnDock -> edits.toDock(start, screen, id, where.slot)
            Where.Remove -> null
        }
        // an app from the drawer or a folder stays at the first free place if it cannot go where it was dropped: it is
        // never lost
        return placed ?: start.takeIf { what !is What.Item }
    }
}
