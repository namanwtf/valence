package io.github.namanwtf.valence.core

/**
 * Which app, if any, a Pixel-style prediction fills each empty dock slot with. Pure, so it is tested without a device: the
 * home screen hands over the dock (one entry per slot, null where the slot is empty) and the predicted app keys in order
 * (most-used first), and gets back one entry per slot — the slot's own item left as null, each empty slot taking the next
 * prediction, in order. Predictions that are left over (more candidates than empty slots) are dropped; when the candidates
 * run out, the remaining empty slots stay empty.
 */
object DockPredictions {
    /**
     * For each slot of [dock]: null where the slot already holds an item, otherwise the next key from [predicted] (consumed
     * left to right), or null once [predicted] is exhausted. The result is always the same length as [dock].
     */
    fun fill(dock: List<String?>, predicted: List<String>): List<String?> {
        if (predicted.isEmpty()) return List(dock.size) { null }
        val it = predicted.iterator()
        return dock.map { slot -> if (slot != null) null else if (it.hasNext()) it.next() else null }
    }

    /** How many empty slots [dock] has, so the caller asks usage for only as many predictions as it can show. */
    fun emptyCount(dock: List<String?>): Int = dock.count { it == null }
}
