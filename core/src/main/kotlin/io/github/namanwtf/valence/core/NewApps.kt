package io.github.namanwtf.valence.core

/**
 * Which apps are new since the app list was last read, for "Add new apps to home screen" (D28). Pure rules; the app keeps
 * the set of apps it has seen and the times it last found new ones.
 */
object NewApps {
    /** At most this many new apps in [WINDOW_MS] get icons; more is a phone being restored or a work profile being set up. */
    const val LIMIT = 8

    const val WINDOW_MS = 30 * 60 * 1000L

    /** One app, whatever its launcher activities: its package in its profile. */
    fun id(key: AppKey): String = "${key.packageName}#${key.user}"

    /** [new]: the apps to place, one per package; [seen]: the set to keep for the next read. */
    data class Found(val new: List<AppKey>, val seen: Set<String>)

    /**
     * The apps in [current] (in the catalog's order) whose package was not [seen] before; the first of a package's
     * activities stands for it. [seen] null is the first read ever: nothing is new, the phone's apps are where they are.
     * Nothing leaves [seen] here: an app that is missing for a while (a paused work profile, an unmounted card) is not new
     * when it is back. An app really uninstalled is forgotten by the caller.
     */
    fun found(seen: Set<String>?, current: List<AppKey>): Found {
        val ids = current.mapTo(LinkedHashSet()) { id(it) }
        if (seen == null) return Found(emptyList(), ids)
        val fresh = current.filter { id(it) !in seen }.distinctBy { id(it) }
        return Found(fresh, if (fresh.isEmpty()) seen else seen + ids)
    }

    /**
     * Whether [count] new apps found at [now] may get icons, given the times new apps were found lately ([recent]); and
     * the times to keep. Every app found counts, placed or not, so a long restore stays over the limit while it runs and
     * the next install after a quiet half hour is placed again. A time in the future (the clock set back) is dropped.
     */
    fun allow(recent: List<Long>, now: Long, count: Int): Pair<Boolean, List<Long>> {
        val kept = recent.filter { it in (now - WINDOW_MS)..now }
        val all = kept + List(count) { now }
        return (all.size <= LIMIT) to all.takeLast(KEEP)
    }

    // enough to stay over the limit; a restore of hundreds of apps keeps the list short
    private const val KEEP = 64
}
