package io.github.namanwtf.valence.data

import android.content.Context
import io.github.namanwtf.valence.core.AppKey
import io.github.namanwtf.valence.core.NewApps

/**
 * The apps Valence has seen, to tell a newly installed one when the app list is read again (D28). Kept on this phone only,
 * not in backups. Nothing runs in the background: an app installed while the home screen was away is found when it is back.
 */
class Installs(context: Context, private val clock: () -> Long = System::currentTimeMillis) {
    private val sp = context.getSharedPreferences("installs", Context.MODE_PRIVATE)

    /** The apps in [apps] whose package is new since the last read (none on the first read ever), and remembers them. */
    @Synchronized
    fun newApps(apps: List<AppInfo>): List<AppInfo> {
        val seen = sp.getStringSet(SEEN, null)?.toSet()
        val found = NewApps.found(seen, apps.map { it.key })
        if (found.seen != seen) sp.edit().putStringSet(SEEN, found.seen).apply()
        val keys = found.new.toSet()
        return apps.filter { it.key in keys }
    }

    /** True when [count] apps just found may get icons (at most [NewApps.LIMIT] in half an hour); counts them either way. */
    @Synchronized
    fun allow(count: Int): Boolean {
        val recent = sp.getString(FOUND, "").orEmpty().split(',').mapNotNull { it.toLongOrNull() }
        val (ok, kept) = NewApps.allow(recent, clock(), count)
        sp.edit().putString(FOUND, kept.joinToString(",")).apply()
        return ok
    }

    /** An app really uninstalled: installed again, it is new again. */
    @Synchronized
    fun forget(packageName: String, user: Long) {
        val seen = sp.getStringSet(SEEN, null) ?: return
        val id = NewApps.id(AppKey("$packageName/.", user))
        if (id in seen) sp.edit().putStringSet(SEEN, seen - id).apply()
    }

    private companion object {
        const val SEEN = "seen"
        const val FOUND = "found"
    }
}
