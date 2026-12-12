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
 * The work profile's pause (Android's quiet mode), as on Pixel phones: paused work apps cannot run, send notifications or
 * be opened until they are turned on again (D32). Only work profiles count: a private space is left alone. Android tells
 * the launcher when the state changes; nothing is polled.
 */
class WorkApps(private val context: Context) {
    private val users = context.getSystemService(UserManager::class.java)
    private val launcherApps = context.getSystemService(LauncherApps::class.java)
    private val _paused = MutableStateFlow(read())

    /** Whether every work profile is paused (false with none). */
    val paused: StateFlow<Boolean> = _paused

    private val changed = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            _paused.value = read()
        }
    }

    init {
        val f = IntentFilter().apply {
            addAction(Intent.ACTION_MANAGED_PROFILE_AVAILABLE)
            addAction(Intent.ACTION_MANAGED_PROFILE_UNAVAILABLE)
            addAction(Intent.ACTION_MANAGED_PROFILE_ADDED)
            addAction(Intent.ACTION_MANAGED_PROFILE_REMOVED)
        }
        // system broadcasts, delivered while the launcher runs; nothing wakes it for them
        ContextCompat.registerReceiver(context, changed, f, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    /** The work profiles. Before Android 15 every other profile is one; from 15 a private space is told apart. */
    private fun profiles(): List<UserHandle> = runCatching {
        val me = Process.myUserHandle()
        launcherApps.profiles.filter { it != me && isWorkProfile(it) }
    }.getOrDefault(emptyList())

    private fun isWorkProfile(user: UserHandle): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return true
        return runCatching { launcherApps.getLauncherUserInfo(user)?.userType == UserManager.USER_TYPE_PROFILE_MANAGED }.getOrDefault(false)
    }

    private fun read(): Boolean = profiles().let { p -> p.isNotEmpty() && p.all { runCatching { users.isQuietModeEnabled(it) }.getOrDefault(false) } }

    /**
     * Pauses the work apps, or turns them on. Android lets the default home app do this without a permission; turning them
     * on may first ask for the work profile's lock. False when Android refused (Valence is not the home app).
     */
    fun setPaused(paused: Boolean): Boolean {
        var refused = false
        for (user in profiles()) {
            try {
                // false when Android first asks for the work profile's lock: it turns the apps on once that is given
                users.requestQuietModeEnabled(paused, user)
            } catch (e: SecurityException) {
                refused = true
            } catch (e: IllegalArgumentException) {
                refused = true
            }
        }
        _paused.value = read()
        return !refused
    }
}
