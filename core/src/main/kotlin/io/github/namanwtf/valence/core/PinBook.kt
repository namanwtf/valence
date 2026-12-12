package io.github.namanwtf.valence.core

/**
 * What still has to be told to Android about the shortcuts the launcher keeps pinned, per app and profile.
 *
 * Android holds a set of pinned shortcuts per app for the launcher and replaces the whole set on each change. A shortcut
 * that no launcher pins any more is deleted for good if the app made it only to be pinned (a browser's site shortcut), so
 * the rules are strict:
 * - only an edit removes a pin, and only the pins that edit took off the home screen ([edited]);
 * - everything else only adds: a new process checks the apps its layout holds ([check]), and a change Android refused
 *   stays here until it is made;
 * - an app named in an item this version cannot read never loses a pin, as this version cannot tell what that item holds.
 *
 * Pending changes live in memory only: a removal Android refused (a paused work profile) and the process then restarts
 * leaves that pin held, the safe way round, as a new process only adds.
 *
 * Not thread-safe: the caller keeps it behind one lock.
 */
class PinBook {
    private val removals = HashMap<ShortcutOwner, MutableSet<String>>()
    private val checks = HashSet<ShortcutOwner>()

    // counts what was recorded per app, so a change told to Android clears only what it covered
    private val versions = HashMap<ShortcutOwner, Long>()

    private fun bump(owner: ShortcutOwner) {
        versions[owner] = (versions[owner] ?: 0L) + 1
    }

    /** An edit changed the layout from [before] to [after]: the apps whose shortcuts changed are to be told. */
    fun edited(before: HomeDoc, after: HomeDoc): Set<ShortcutOwner> {
        val old = HomeEdits.pinnedShortcuts(before)
        val new = HomeEdits.pinnedShortcuts(after)
        val unmanaged = HomeEdits.unmanagedPackages(before) + HomeEdits.unmanagedPackages(after)
        val changed = (old.keys + new.keys).filterTo(HashSet()) { old[it] != new[it] }
        for (owner in changed) {
            checks += owner
            bump(owner)
            if (owner.packageName in unmanaged) continue
            val gone = old[owner].orEmpty() - new[owner].orEmpty()
            if (gone.isNotEmpty()) removals.getOrPut(owner) { HashSet() } += gone
        }
        return changed
    }

    /** The apps of [doc] are to be checked once, adding any pin Android does not hold (a new process). */
    fun check(doc: HomeDoc) {
        for (owner in HomeEdits.pinnedShortcuts(doc).keys) {
            checks += owner
            bump(owner)
        }
    }

    /** The apps with something still to tell Android. */
    fun pending(): Set<ShortcutOwner> = checks + removals.keys

    /** What [target] said for one app: [ids] to set (null when Android already holds them), as of [version]. */
    data class Plan(val ids: Set<String>?, val version: Long)

    /**
     * The set [owner]'s pins should be now, given what Android [held] and the layout [doc] as it is. A pin the layout holds
     * again is never removed, nor one of an app the layout now names in an item this version cannot read.
     */
    fun target(owner: ShortcutOwner, held: Set<String>, doc: HomeDoc): Plan {
        val wanted = HomeEdits.pinnedShortcuts(doc)[owner].orEmpty()
        val remove = if (owner.packageName in HomeEdits.unmanagedPackages(doc)) emptySet() else removals[owner].orEmpty() - wanted
        val target = (held - remove) + wanted
        return Plan(if (target == held) null else target, versions[owner] ?: 0L)
    }

    /**
     * Android now holds what the [plan] said for [owner]: nothing left to tell, unless something was recorded for the app
     * since the plan was made (that stays for the next sync).
     */
    fun done(owner: ShortcutOwner, plan: Plan) {
        if ((versions[owner] ?: 0L) == plan.version) forget(owner)
    }

    /** The app's profile is gone from the phone: its pins went with it. */
    fun forget(owner: ShortcutOwner) {
        removals.remove(owner)
        checks.remove(owner)
        versions.remove(owner)
    }
}
