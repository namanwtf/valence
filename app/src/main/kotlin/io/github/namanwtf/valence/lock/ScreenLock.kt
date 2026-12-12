package io.github.namanwtf.valence.lock

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager

/**
 * Double-tap to lock. Android lets a launcher lock the screen only through an accessibility service, so Valence has one
 * that does nothing else: it hears no events, reads no windows and no text, and its only action is "lock the screen", when
 * the person double-taps empty space on the home screen. It is off (its component disabled) until the person turns
 * "Double-tap to lock" on in Valence, and then works only once they also allow it in Android's accessibility settings.
 */
object ScreenLock {
    fun component(context: Context) = ComponentName(context, LockService::class.java)

    // whether it is on, read once per process and then kept as Settings changes it: the home screen watches this instead
    // of asking the package manager each time it comes back
    @Volatile private var state: MutableStateFlow<Boolean>? = null

    /** [isOn], as a flow that follows the setting. */
    fun onState(context: Context): StateFlow<Boolean> =
        state ?: synchronized(this) { state ?: MutableStateFlow(isOn(context)).also { state = it } }

    /** The person turned double-tap to lock on in Valence (the service's component is enabled). */
    fun isOn(context: Context): Boolean =
        context.packageManager.getComponentEnabledSetting(component(context)) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED

    /** Android runs the service: the person allowed it in Android's accessibility settings. */
    fun isAllowed(context: Context): Boolean {
        val mine = component(context)
        val am = context.getSystemService(AccessibilityManager::class.java) ?: return false
        return runCatching {
            am.getEnabledAccessibilityServiceList(android.accessibilityservice.AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
                .any { it.resolveInfo?.serviceInfo?.let { s -> ComponentName(s.packageName, s.name) } == mine }
        }.getOrDefault(false)
    }

    fun setOn(context: Context, on: Boolean) {
        context.packageManager.setComponentEnabledSetting(
            component(context),
            if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.DONT_KILL_APP,
        )
        (onState(context) as MutableStateFlow).value = on
    }

    /**
     * Android's own setting names Valence's service as allowed, even while it is not running (it was turned off in Valence,
     * which stops it, but the person's "allow" stays). Turning it on again in Valence then needs nothing more in Android.
     */
    fun isListed(context: Context): Boolean {
        val enabled = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        val mine = component(context)
        return enabled.split(':').any { ComponentName.unflattenFromString(it) == mine }
    }

    /** Locks the screen; false when the service is not running (not allowed in Android, or turned off). */
    fun lock(): Boolean = LockService.running?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN) == true

    /**
     * Android's accessibility settings, with Valence's entry picked out where the phone supports it (there is no public
     * intent for one service's own page).
     */
    fun allowIntent(context: Context): Intent {
        val key = component(context).flattenToString()
        return Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            .putExtra(":settings:fragment_args_key", key)
            .putExtra(":settings:show_fragment_args", android.os.Bundle().apply { putString(":settings:fragment_args_key", key) })
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}

/** The accessibility service behind [ScreenLock]: connected while Android runs it, and it only ever locks the screen. */
class LockService : AccessibilityService() {
    override fun onServiceConnected() {
        running = this
    }

    override fun onUnbind(intent: Intent?): Boolean {
        if (running === this) running = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (running === this) running = null
        super.onDestroy()
    }

    // it asks for no events (see res/xml/lock_service.xml), so none come; nothing is read if one does
    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    companion object {
        @Volatile
        internal var running: LockService? = null
            private set
    }
}
