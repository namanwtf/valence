package io.github.namanwtf.valence.data

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.os.UserHandle
import android.util.Log
import io.github.namanwtf.valence.core.ShortcutItem
import io.github.namanwtf.valence.core.ShortcutOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

/** One of an app's shortcuts, as a menu or the home screen shows it. */
class AppShortcut(
    val packageName: String,
    val id: String,
    val user: UserHandle,
    val serial: Long,
    val label: String,
    val enabled: Boolean,
    val disabledMessage: String?,
    val info: ShortcutInfo,
)

/**
 * App shortcuts (LauncherApps): the ones an app offers in its long-press menu, and the ones pinned to the home screen.
 * Only the default home app may read them; on any other the menus simply have none. Nothing is read in the background: a
 * menu asks when it opens, a pinned shortcut when it is drawn.
 */
class Shortcuts(private val context: Context, private val catalog: AppCatalog) : HomeRepository.Pins {
    private val apps = context.getSystemService(LauncherApps::class.java)

    private val _version = MutableStateFlow(0)

    /** Changes when an app's shortcuts changed: pinned shortcuts on screen read theirs again. */
    val version: StateFlow<Int> = _version

    fun changed() = _version.update { it + 1 }

    /** Valence is the home app, so Android lets it read and pin shortcuts. */
    override fun allowed(): Boolean = runCatching { apps.hasShortcutHostPermission() }.getOrDefault(false)

    /** The shortcuts [activity] offers in its menu: the app's own first, then the dynamic ones, by rank; four at most. */
    suspend fun forActivity(activity: ComponentName, user: UserHandle): List<AppShortcut> = withContext(Dispatchers.IO) {
        val query = LauncherApps.ShortcutQuery()
            .setPackage(activity.packageName)
            .setActivity(activity)
            .setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC)
        query(query, user)
            .filter { it.enabled }
            .sortedWith(compareBy({ !it.info.isDeclaredInManifest }, { it.info.rank }))
            .take(MENU_MAX)
    }

    /** Every shortcut the apps of every profile offer in their menus, for search: read when a search starts, never kept. */
    suspend fun all(): List<AppShortcut> = withContext(Dispatchers.IO) {
        val profiles = runCatching { apps.profiles }.getOrDefault(emptyList())
        profiles.flatMap { user ->
            val query = LauncherApps.ShortcutQuery()
                .setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC)
            query(query, user).filter { it.enabled }
        }
    }

    /** Pinned shortcuts of one app by id (a disabled one is still there, with [AppShortcut.enabled] false). */
    suspend fun pinned(packageName: String, serial: Long, ids: Collection<String>): Map<String, AppShortcut> = withContext(Dispatchers.IO) {
        val user = catalog.userOf(serial) ?: return@withContext emptyMap()
        val query = LauncherApps.ShortcutQuery()
            .setPackage(packageName)
            .setShortcutIds(ids.toList())
            .setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED)
        query(query, user).associateBy { it.id }
    }

    private fun query(query: LauncherApps.ShortcutQuery, user: UserHandle): List<AppShortcut> {
        if (!allowed()) return emptyList()
        // not the home app any more, a locked profile, or the system said no: no shortcuts, never a crash
        val found = try {
            apps.getShortcuts(query, user).orEmpty()
        } catch (e: RuntimeException) {
            Log.w(TAG, "shortcuts not readable: ${e.javaClass.simpleName}")
            return emptyList()
        }
        val serial = catalog.serialOf(user)
        return found.map {
            AppShortcut(
                it.`package`, it.id, user, serial,
                label = (it.shortLabel ?: it.longLabel)?.toString().orEmpty(),
                enabled = it.isEnabled,
                disabledMessage = it.disabledMessage?.toString(),
                info = it,
            )
        }
    }

    /** The shortcut's icon as its app drew it, at the screen's density; null if it has none or cannot be read. */
    fun iconOf(shortcut: AppShortcut): Drawable? = try {
        apps.getShortcutIconDrawable(shortcut.info, context.resources.displayMetrics.densityDpi)
    } catch (e: RuntimeException) {
        null
    }

    /** Opens a shortcut. False when it cannot be opened (the app removed it, the profile is locked). */
    fun start(packageName: String, id: String, serial: Long, bounds: Rect?, options: Bundle?): Boolean {
        val user = catalog.userOf(serial) ?: return false
        return try {
            apps.startShortcut(packageName, id, bounds, options, user)
            true
        } catch (e: ActivityNotFoundException) {
            false
        } catch (e: RuntimeException) { // IllegalStateException for a locked profile, SecurityException when not the home app
            Log.w(TAG, "shortcut not started: ${e.javaClass.simpleName}")
            false
        }
    }

    /**
     * Makes the system keep exactly [ids] of an app pinned for Valence (the home screen's shortcuts of that app); an empty
     * set unpins them all. Android replaces the whole set on each call.
     */
    override fun set(owner: ShortcutOwner, ids: Set<String>): Boolean {
        if (!allowed()) return false
        // a profile that is gone has no pins left to change
        val user = catalog.userOf(owner.user) ?: return true
        return try {
            apps.pinShortcuts(owner.packageName, ids.toList(), user)
            true
        } catch (e: RuntimeException) { // IllegalStateException while the profile is paused or locked
            Log.w(TAG, "pins not changed: ${e.javaClass.simpleName}")
            false
        }
    }

    override fun gone(user: Long): Boolean = catalog.userOf(user) == null

    override fun available(user: Long): Boolean {
        val handle = catalog.userOf(user) ?: return false
        return !catalog.isQuietMode(handle) && context.getSystemService(android.os.UserManager::class.java).isUserUnlocked(handle)
    }

    override fun heldIds(owner: ShortcutOwner): Set<String>? {
        if (!allowed()) return null
        val user = catalog.userOf(owner.user) ?: return null
        val query = LauncherApps.ShortcutQuery()
            .setPackage(owner.packageName)
            .setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED or LauncherApps.ShortcutQuery.FLAG_GET_KEY_FIELDS_ONLY)
        return try {
            apps.getShortcuts(query, user).orEmpty().mapTo(HashSet()) { it.id }
        } catch (e: RuntimeException) {
            null
        }
    }

    /** Whether Valence really holds this pin with Android (a request it accepted, say). */
    suspend fun holds(packageName: String, serial: Long, id: String): Boolean = pinned(packageName, serial, listOf(id)).containsKey(id)

    /** A home-screen item for [shortcut]. */
    fun itemOf(shortcut: AppShortcut) = ShortcutItem("", shortcut.packageName, shortcut.id, shortcut.serial, shortcut.label)

    private companion object {
        const val TAG = "Valence"
        const val MENU_MAX = 4
    }
}
