package io.github.namanwtf.valence.data

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import io.github.namanwtf.valence.core.GridEngine
import io.github.namanwtf.valence.core.HomeDoc
import io.github.namanwtf.valence.core.ScreenClass
import kotlinx.serialization.json.Json
import java.io.File

/**
 * The home layout on disk: one JSON file in the app's private storage, replaced atomically on every save (a crash mid-write
 * keeps the previous version). Small (tens of kilobytes), so it is read in one go when the home screen starts.
 */
class LayoutStore(context: Context) {
    private val file = AtomicFile(File(context.filesDir, "home.json"))

    /** The saved layout, or null when there is none yet (first run) or it cannot be read. */
    fun load(): HomeDoc? = try {
        if (!file.baseFile.exists()) null else decode(file.readFully().decodeToString())
    } catch (e: Exception) {
        Log.w(TAG, "home layout unreadable, starting fresh", e)
        null
    }

    fun save(doc: HomeDoc) {
        val out = file.startWrite()
        try {
            out.write(encode(doc).encodeToByteArray())
            file.finishWrite(out)
        } catch (e: Exception) {
            file.failWrite(out)
            Log.w(TAG, "could not save the home layout", e)
        }
    }

    companion object {
        private const val TAG = "ValenceLayout"
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; explicitNulls = false }

        fun encode(doc: HomeDoc): String = json.encodeToString(HomeDoc.serializer(), doc)

        /** Reads a document and rejects one whose layouts break the invariants (overlaps, items outside the grid). */
        fun decode(text: String): HomeDoc? {
            val doc = json.decodeFromString(HomeDoc.serializer(), text)
            val broken = ScreenClass.entries.flatMap { GridEngine.problems(doc.screen(it)) }
            if (broken.isNotEmpty()) {
                Log.w(TAG, "home layout rejected: $broken")
                return null
            }
            return doc
        }
    }
}
