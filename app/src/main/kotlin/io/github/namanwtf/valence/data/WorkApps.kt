package io.github.namanwtf.valence.data

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.LauncherApps
import android.os.Build
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The work profile's pause (Android's quiet mode), as on Pixel phones: paused work apps cannot run or send notifications
 * until they are turned on again (D32). Only work profiles count: a clone or private profile is left alone. Android tells
 * the launcher when the state changes; nothing is polled.
 */
class WorkApps(private val context: Context) {
    private val users = context.getSystemService(UserManager::class.java)
    private val launcherApps = context.getSystemService(LauncherApps::class.java)
    private val _paused = MutableStateFlow<Set<Long>>(emptySet())

    /** The serial numbers of the work profiles that are paused now; empty until first read (see [refresh]). */
    val pausedUsers: StateFlow<Set<Long>> = _paused

    private val changed = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            // a few binder calls; the broadcast is rare (a pause, a profile added or removed)
            Thread(::refresh, "work-apps").start()
        }
    }

    init {
        // before the first read, so no change made in between is missed
        val f = IntentFilter().apply {
            addAction(Intent.ACTION_MANAGED_PROFILE_AVAILABLE)
            addAction(Intent.ACTION_MANAGED_PROFILE_UNAVAILABLE)
            addAction(Intent.ACTION_MANAGED_PROFILE_ADDED)
            addAction(Intent.ACTION_MANAGED_PROFILE_REMOVED)
        }
        // system broadcasts, delivered while the launcher runs; nothing wakes it for them
        ContextCompat.registerReceiver(context, changed, f, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    /** Reads which work profiles are paused. Blocking: call off the main thread. One at a time, so the last read wins. */
    @Synchronized
    fun refresh() {
        _paused.value = profiles().filter { runCatching { users.isQuietModeEnabled(it) }.getOrDefault(false) }
            .mapNotNull { runCatching { users.getSerialNumberForUser(it) }.getOrNull() }
            .toSet()
    }

    /**
     * The work profiles. From Android 15 a profile's type is known and clone and private profiles are left out; before 15
     * every other profile is taken for one, and one that cannot be paused (an OEM's app twins) is skipped when pausing.
     */
    private fun profiles(): List<UserHandle> = runCatching {
        val me = Process.myUserHandle()
        launcherApps.profiles.filter { it != me && isWorkProfile(it) }
    }.getOrDefault(emptyList())

    private fun isWorkProfile(user: UserHandle): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return true
        val type = runCatching { launcherApps.getLauncherUserInfo(user)?.userType }.getOrNull() ?: return true
        return type != UserManager.USER_TYPE_PROFILE_PRIVATE && type != CLONE_PROFILE
    }

    /**
     * Pauses the work apps, or turns them on. Blocking: call off the main thread. Android lets the default home app do this
     * while it is in front, without a permission; turning them on may first ask for the work profile's lock.
     */
    fun setPaused(paused: Boolean): PauseResult {
        var refused = false
        var asked = false
        for (user in profiles()) {
            try {
                // false when Android first asks for the work profile's lock: it turns the apps on once that is given
                users.requestQuietModeEnabled(paused, user)
                asked = true
            } catch (e: SecurityException) {
                refused = true
            } catch (e: IllegalArgumentException) {
                // a profile that cannot be paused: not a refusal
            }
        }
        refresh()
        return when {
            refused -> PauseResult.REFUSED
            // only profiles Android cannot pause (an OEM's app twins): nothing happened
            !asked -> PauseResult.NOTHING
            else -> PauseResult.DONE
        }
    }

    enum class PauseResult { DONE, REFUSED, NOTHING }

    private companion object {
        const val CLONE_PROFILE = "android.os.usertype.profile.CLONE"
    }
}
