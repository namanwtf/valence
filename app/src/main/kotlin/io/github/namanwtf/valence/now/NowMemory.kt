package io.github.namanwtf.valence.now

import android.content.Context
import androidx.core.content.edit

/**
 * Which cards the user dismissed or snoozed, on this phone only. A dismissed card stays hidden for 30 days (cards are about
 * the days ahead, so it will have expired by then); entries are dropped once they have run out, so the file stays small.
 */
class NowMemory(context: Context, private val clock: () -> Long = System::currentTimeMillis) {
    private val sp = context.getSharedPreferences("now", Context.MODE_PRIVATE)

    /** Card id to the time (epoch ms) it may show again; only entries still in force. */
    fun hiddenUntil(): Map<String, Long> {
        val now = clock()
        val all = sp.all.mapNotNull { (k, v) -> (v as? Long)?.let { k to it } }.toMap()
        val over = all.filterValues { it <= now }.keys
        if (over.isNotEmpty()) sp.edit { over.forEach { remove(it) } }
        return all - over
    }

    fun dismiss(id: String) = sp.edit { putLong(id, clock() + DISMISS_FOR) }

    fun snooze(id: String, until: Long) = sp.edit { putLong(id, until) }

    private companion object {
        const val DISMISS_FOR = 30 * 24 * 3_600_000L
    }
}
