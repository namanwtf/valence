package io.github.namanwtf.valence.home

import io.github.namanwtf.valence.core.AppItem
import io.github.namanwtf.valence.core.AppKey
import io.github.namanwtf.valence.core.Cell
import io.github.namanwtf.valence.core.FolderItem
import io.github.namanwtf.valence.core.GridEngine
import io.github.namanwtf.valence.core.HomeDoc
import io.github.namanwtf.valence.core.HomeEdits
import io.github.namanwtf.valence.core.ScreenClass

/**
 * What a drop does to the home layout, apart from any screen: pure, so it is unit tested.
 *
 * - On an empty cell: the item moves there (a new app from the drawer is added there).
 * - On a cell with an icon of the same size: an app dropped on an app makes a folder, an app on a folder joins it; anything
 *   else swaps places with it.
 * - On a dock slot: the same, in the dock.
 * - On the remove zone: the item leaves the home screen (the app stays installed).
 *
 * A drop that cannot be made (no room, a widget in the way) changes nothing, except that an app from the drawer is still
 * added, at the first free place: the user asked for it to be on the home screen.
 */
object Drops {
    sealed interface What {
        data class Item(val id: String) : What
        data class NewApp(val app: AppKey) : What
    }

    sealed interface Where {
        data class OnCell(val cell: Cell) : Where
        data class OnDock(val slot: Int) : Where
        data object Remove : Where
    }

    fun apply(edits: HomeEdits, doc: HomeDoc, screen: ScreenClass, what: What, where: Where): HomeDoc? {
        if (where == Where.Remove) {
            return (what as? What.Item)?.let { edits.remove(doc, screen, it.id) }
        }
        // an app from the drawer is first added, then placed like any other item
        val (start, id) = when (what) {
            is What.Item -> doc to what.id
            is What.NewApp -> {
                val page = (where as? Where.OnCell)?.cell?.page ?: 0
                val added = edits.addApp(doc, screen, what.app, page)
                added to ((added.items.keys - doc.items.keys).singleOrNull() ?: return added)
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
        val placed = when (where) {
            is Where.OnCell -> edits.move(start, screen, id, where.cell)
            is Where.OnDock -> edits.toDock(start, screen, id, where.slot)
            Where.Remove -> null
        }
        return placed ?: start.takeIf { what is What.NewApp }
    }
}
