package io.github.namanwtf.valence.data

import android.content.ComponentName
import android.content.Context
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.os.Handler
import android.os.Looper
import android.os.UserHandle
import android.os.UserManager
import io.github.namanwtf.valence.core.AppKey
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import java.text.Collator

/** An app the user can open, in one profile (personal or work). */
data class AppInfo(
    val key: AppKey,
    val label: String,
    val user: UserHandle,
    val isWork: Boolean,
    val activity: LauncherActivityInfo,
    /**
     * Where the installed version of the app lives (its APK's path, which Android changes with each install and update). Part
     * of the icon cache's key, so an app read again after an update draws its new icon, even when the update happened while
     * the home screen was stopped and not listening.
     */
    val build: String = activity.applicationInfo?.sourceDir.orEmpty(),
    /** The name Android gives the app; [label] differs only when the person renamed it. Search finds the app by both. */
    val androidLabel: String = label,
    /** When the package was first installed on this phone, for the drawer's "newest" order. */
    val firstInstall: Long = activity.firstInstallTime,
    /**
     * The category the app declares about itself (Android's `ApplicationInfo.category`: games, social, and so on), or
     * [io.github.namanwtf.valence.core.AppCategories.OTHER] when it declares none. Used only to group the drawer by category.
     */
    val category: Int = activity.applicationInfo?.category ?: io.github.namanwtf.valence.core.AppCategories.OTHER,
) {
    val component: ComponentName get() = activity.componentName
}

/** What changed about a package, for the home layout (an uninstalled app disappears from it). */
data class PackageGone(val packageName: String, val user: Long)

/**
 * The apps of every profile, from LauncherApps (no QUERY_ALL_PACKAGES needed). It listens for package changes only while the
 * home screen is started ([start]/[stop]); on each start the list is read again, so nothing is missed while stopped and
 * nothing wakes the process while the home screen is not visible.
 */
class AppCatalog(context: Context) {
    private val launcherApps = context.getSystemService(LauncherApps::class.java)
    private val users = context.getSystemService(UserManager::class.java)
    private val ownUser = android.os.Process.myUserHandle()
    private val main = Handler(Looper.getMainLooper())

    private val _apps = MutableStateFlow<List<AppInfo>>(emptyList())
    val apps: StateFlow<List<AppInfo>> = _apps

    private val _gone = MutableSharedFlow<PackageGone>(extraBufferCapacity = 16)
    val gone: SharedFlow<PackageGone> = _gone

    /** Called (on the main thread) when the list should be read again. */
    var onChanged: () -> Unit = {}

    /** A package was installed again, updated or changed: what is cached of it (its icons) is stale. */
    var onPackageUpdated: (String) -> Unit = {}

    /** Told when an app's shortcuts changed (added, removed, renamed, disabled), while the home screen is started. */
    var onShortcutsChanged: (String) -> Unit = {}

    fun serialOf(user: UserHandle): Long = users.getSerialNumberForUser(user)

    fun userOf(serial: Long): UserHandle? = users.getUserForSerialNumber(serial)

    fun profiles(): List<UserHandle> = launcherApps.profiles

    fun isQuietMode(user: UserHandle): Boolean = user != ownUser && users.isQuietModeEnabled(user)

    /** Reads every profile's launchable activities. Blocking (binder calls and label loading): call off the main thread. */
    fun load(): List<AppInfo> {
        val out = ArrayList<AppInfo>()
        for (user in launcherApps.profiles) {
            val serial = serialOf(user)
            for (a in launcherApps.getActivityList(null, user)) {
                out += AppInfo(
                    key = AppKey(a.componentName.flattenToShortString(), serial),
                    label = a.label?.toString()?.trim().orEmpty().ifEmpty { a.componentName.packageName },
                    user = user,
                    isWork = user != ownUser,
                    activity = a,
                )
            }
        }
        return publish(out)
    }

    // the apps as Android names them, before the person's own names are put on
    private var read: List<AppInfo> = emptyList()

    @Volatile private var names: Map<String, String> = emptyMap()

    /**
     * The person's own names for apps ([AppKey] as text to name), put on every app list from now on: the drawer, search
     * and the home screen show them, sorted by them.
     */
    fun setNames(names: Map<String, String>) {
        if (names == this.names) return
        this.names = names
        synchronized(this) { publish(read) }
    }

    private fun publish(fromAndroid: List<AppInfo>): List<AppInfo> = synchronized(this) {
        read = fromAndroid
        val own = names
        val collator = Collator.getInstance().apply { strength = Collator.PRIMARY }
        val out = fromAndroid.map { a -> own[a.key.toString()]?.let { a.copy(label = it) } ?: a }
            .sortedWith { x, y -> collator.compare(x.label, y.label).takeIf { it != 0 } ?: x.key.component.compareTo(y.key.component) }
        _apps.value = out
        out
    }

    fun find(key: AppKey): AppInfo? = _apps.value.firstOrNull { it.key == key }

    /** The launchable activity of a package in a profile (for default apps resolved by intent). */
    fun mainActivityOf(packageName: String, user: UserHandle = ownUser): LauncherActivityInfo? =
        launcherApps.getActivityList(packageName, user).firstOrNull()

    private val callback = object : LauncherApps.Callback() {
        override fun onPackageRemoved(packageName: String, user: UserHandle) {
            _gone.tryEmit(PackageGone(packageName, serialOf(user)))
            onChanged()
        }

        override fun onPackageAdded(packageName: String, user: UserHandle) {
            onPackageUpdated(packageName)
            onChanged()
        }

        override fun onPackageChanged(packageName: String, user: UserHandle) {
            onPackageUpdated(packageName)
            onChanged()
        }

        override fun onPackagesAvailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) {
            packageNames.forEach(onPackageUpdated)
            onChanged()
        }
        override fun onPackagesUnavailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) = onChanged()
        override fun onShortcutsChanged(packageName: String, shortcuts: MutableList<android.content.pm.ShortcutInfo>, user: UserHandle) {
            onShortcutsChanged(packageName)
        }

        override fun onPackagesSuspended(packageNames: Array<out String>, user: UserHandle) = onChanged()
        override fun onPackagesUnsuspended(packageNames: Array<out String>, user: UserHandle) = onChanged()
    }

    private var listening = false

    fun start() {
        if (listening) return
        launcherApps.registerCallback(callback, main)
        listening = true
    }

    fun stop() {
        if (!listening) return
        launcherApps.unregisterCallback(callback)
        listening = false
    }
}
