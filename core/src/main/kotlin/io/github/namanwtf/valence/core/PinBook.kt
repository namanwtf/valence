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
 * Not thread-safe: the caller keeps it behind one lock.
 */
class PinBook {
    private val removals = HashMap<ShortcutOwner, MutableSet<String>>()
    private val checks = HashSet<ShortcutOwner>()

    /** An edit changed the layout from [before] to [after]: the apps whose shortcuts changed are to be told. */
    fun edited(before: HomeDoc, after: HomeDoc): Set<ShortcutOwner> {
        val old = HomeEdits.pinnedShortcuts(before)
        val new = HomeEdits.pinnedShortcuts(after)
        val unmanaged = HomeEdits.unmanagedPackages(before) + HomeEdits.unmanagedPackages(after)
        val changed = (old.keys + new.keys).filterTo(HashSet()) { old[it] != new[it] }
        for (owner in changed) {
            checks += owner
            if (owner.packageName in unmanaged) continue
            val gone = old[owner].orEmpty() - new[owner].orEmpty()
            if (gone.isNotEmpty()) removals.getOrPut(owner) { HashSet() } += gone
        }
        return changed
    }

    /** The apps of [doc] are to be checked once, adding any pin Android does not hold (a new process). */
    fun check(doc: HomeDoc) {
        checks += HomeEdits.pinnedShortcuts(doc).keys
    }

    /** The apps with something still to tell Android. */
    fun pending(): Set<ShortcutOwner> = checks + removals.keys

    /**
     * The set [owner]'s pins should be now, given what Android [held] and the layout [doc] as it is; null when it already
     * is that (nothing to tell). A pin the layout holds again is never removed.
     */
    fun target(owner: ShortcutOwner, held: Set<String>, doc: HomeDoc): Set<String>? {
        val wanted = HomeEdits.pinnedShortcuts(doc)[owner].orEmpty()
        val remove = removals[owner].orEmpty() - wanted
        val target = (held - remove) + wanted
        return if (target == held) null else target
    }

    /** Android now holds what [target] said for [owner] (or the app's profile is gone): nothing left to tell. */
    fun done(owner: ShortcutOwner) {
        removals.remove(owner)
        checks.remove(owner)
    }
}
