package io.github.namanwtf.valence.ui

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Rect

/**
 * Where each folder's icon was last laid out, in the home screen's own coordinates, so an open folder can grow out of
 * the icon that was tapped and shrink back into it. Written by layout, read by the open folder's animation; not state,
 * as nothing is drawn from it directly.
 */
class FolderOrigins {
    private val bounds = HashMap<String, Rect>()

    operator fun get(id: String): Rect? = bounds[id]

    operator fun set(id: String, rect: Rect) {
        bounds[id] = rect
    }

    /** The icon is gone (the folder deleted, or a fold to a screen without it): the folder then simply scales in place. */
    fun remove(id: String) {
        bounds.remove(id)
    }
}

val LocalFolderOrigins = staticCompositionLocalOf { FolderOrigins() }
