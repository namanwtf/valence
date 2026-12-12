package io.github.namanwtf.valence.data

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import io.github.namanwtf.valence.core.HomeDoc
import io.github.namanwtf.valence.core.encodeHomeDoc
import io.github.namanwtf.valence.core.loadHomeDoc
import java.io.File
import java.util.UUID

/**
 * The home layout on disk: one JSON file in the app's private storage, replaced atomically on every save (a crash mid-write
 * keeps the previous version). Small (tens of kilobytes), so it is read in one go when the home screen starts.
 *
 * A damaged file is repaired, not thrown away: an entry that cannot be read is skipped, an overlap or an item outside its
 * grid is placed again, and an item from a newer version of Valence is kept as it is. Only a file that is not a layout at
 * all is set aside (as home.unreadable.json, never deleted) and the home screen starts fresh.
 */
class LayoutStore(context: Context) {
    private val file = AtomicFile(File(context.filesDir, "home.json"))
    private val setAside = File(context.filesDir, "home.unreadable.json")

    /** The saved layout, or null when there is none yet (first run) or it is not a layout at all. */
    fun load(): HomeDoc? {
        if (!file.baseFile.exists()) return null
        val text = try {
            file.readFully().decodeToString()
        } catch (e: Exception) {
            Log.w(TAG, "home layout could not be read: ${e.javaClass.simpleName}")
            return null
        }
        val doc = decode(text)
        if (doc == null) {
            Log.w(TAG, "home layout is not a layout: set aside, starting fresh")
            runCatching { setAside.writeText(text) }
        }
        return doc
    }

    fun save(doc: HomeDoc) {
        val out = try {
            file.startWrite()
        } catch (e: Exception) {
            Log.w(TAG, "could not save the home layout: ${e.javaClass.simpleName}")
            return
        }
        try {
            out.write(encode(doc).encodeToByteArray())
            file.finishWrite(out)
        } catch (e: Exception) {
            file.failWrite(out)
            Log.w(TAG, "could not save the home layout: ${e.javaClass.simpleName}")
        }
    }

    companion object {
        private const val TAG = "ValenceLayout"

        fun encode(doc: HomeDoc): String = encodeHomeDoc(doc)

        /** Reads and repairs a document; null only when the text is not a layout at all. */
        fun decode(text: String): HomeDoc? = loadHomeDoc(text) { newId() }

        /** The ids Valence gives new items: short, random, never reused. */
        fun newId(): String = UUID.randomUUID().toString().substring(0, 12)
    }
}
