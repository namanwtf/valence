package io.github.namanwtf.valence.data

import android.content.Context

/**
 * Finds the apps installed since the app list was last read, for "Add new apps to home screen" (D28). Android tells each
 * launchable activity when its app was first installed; an update keeps that time, a reinstall sets a new one. Valence keeps
 * one number, the time of the last read, so nothing runs in the background and an app installed while the home screen was
 * away is still found the next time it comes back.
 */
class Installs(context: Context, private val clock: () -> Long = System::currentTimeMillis) {
    private val sp = context.getSharedPreferences("installs", Context.MODE_PRIVATE)

    /**
     * The apps among [apps] first installed since the last call, then remembers now. The first call ever finds none: the
     * phone's existing apps are already where the person (or the default layout) put them.
     */
    @Synchronized
    fun newSince(apps: List<AppInfo>): List<AppInfo> {
        val since = sp.getLong(KEY, 0L)
        val now = clock()
        // the clock set back: start again from now rather than finding nothing for a long while
        sp.edit().putLong(KEY, now).apply()
        if (since <= 0L || since > now) return emptyList()
        return apps.filter { a -> runCatching { a.activity.firstInstallTime }.getOrDefault(0L).let { it > since && it <= now } }
    }

    private companion object {
        const val KEY = "lastRead"
    }
}
