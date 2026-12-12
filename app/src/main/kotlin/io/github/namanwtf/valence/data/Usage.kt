package io.github.namanwtf.valence.data

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.pow

/**
 * Which apps are opened from Valence, on this phone only, for the drawer's suggested apps: one decaying score per app (a
 * launch adds one, and the score halves every [HALF_LIFE_MS]), so what you open often and lately comes first. Nothing else
 * is kept: no times of day, no history, and it never leaves the phone or goes into a backup. [clear] forgets it all.
 */
class Usage(context: Context, private val clock: () -> Long = System::currentTimeMillis) {
    private val sp = context.getSharedPreferences("usage", Context.MODE_PRIVATE)
    private val _version = MutableStateFlow(0)

    /** Changes after each launch and each [clear], so suggestions can be read again. */
    val version: StateFlow<Int> = _version

    @Synchronized
    fun launched(key: String) {
        val now = clock()
        val score = decayed(sp.getFloat(key, 0f), sp.getLong("$key@", now), now) + 1f
        sp.edit {
            putFloat(key, score)
            putLong("$key@", now)
            // apps whose score has faded away are dropped, so the file stays small
            for ((k, v) in sp.all) {
                if (v is Float && k != key && decayed(v, sp.getLong("$k@", now), now) < FORGET_BELOW) {
                    remove(k)
                    remove("$k@")
                }
            }
        }
        _version.value++
    }

    /** The [n] apps among [among] (keys) with the highest score now, best first; only apps opened more than once lately. */
    @Synchronized
    fun top(n: Int, among: Set<String>): List<String> {
        val now = clock()
        return sp.all.asSequence()
            .mapNotNull { (k, v) -> (v as? Float)?.let { k to decayed(it, sp.getLong("$k@", now), now) } }
            .filter { (k, s) -> k in among && s >= SUGGEST_FROM }
            .sortedByDescending { it.second }
            .take(n)
            .map { it.first }
            .toList()
    }

    @Synchronized
    fun clear() {
        sp.edit { clear() }
        _version.value++
    }

    private fun decayed(score: Float, at: Long, now: Long): Float =
        (score * 0.5.pow((now - at).coerceAtLeast(0L).toDouble() / HALF_LIFE_MS)).toFloat()

    private companion object {
        const val HALF_LIFE_MS = 5 * 24 * 3_600_000.0
        const val SUGGEST_FROM = 1.5f
        const val FORGET_BELOW = 0.05f
    }
}
