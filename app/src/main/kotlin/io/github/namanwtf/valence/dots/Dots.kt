package io.github.namanwtf.valence.dots

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * What a dot shows for one app: how many notifications it has that may show a dot, and the accent colour the app set on
 * them (ARGB), or null when none set one. The count is always at least 1 for an app that has a dot.
 */
data class DotInfo(val count: Int, val color: Int?)

/**
 * Notification dots: which apps have a notification that may show a dot, how many, and the colour each chose. Off until
 * the user turns it on in Valence's settings and then allows it in Android's; turning it off in Valence disables the
 * listener, so Android stops it.
 *
 * Only the app and profile of each notification are kept, with how many there are and the accent colour the app put on
 * them — never its title or text, never written anywhere, never logged.
 */
object Dots {
    private val _apps = MutableStateFlow<Map<String, DotInfo>>(emptyMap())

    /** "package#profile serial" → what its dot shows, for each app with a dot. */
    val apps: StateFlow<Map<String, DotInfo>> = _apps

    fun keyOf(packageName: String, userSerial: Long) = "$packageName#$userSerial"

    internal fun publish(apps: Map<String, DotInfo>) {
        _apps.value = apps
    }

    /**
     * False from the moment dots are turned off in Valence. Android takes a moment to stop the listener once its component
     * is disabled; what the listener hears meanwhile is not published. A new process starts true: Android only runs the
     * listener while it is enabled.
     */
    @Volatile
    internal var listening = true
        private set

    fun component(context: Context) = ComponentName(context, DotsListener::class.java)

    /** The user turned dots on in Valence (the listener component is enabled). */
    fun isOn(context: Context): Boolean =
        context.packageManager.getComponentEnabledSetting(component(context)) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED

    /** Android lets the listener see notifications (the user allowed it in Android's settings). */
    fun isAllowed(context: Context): Boolean =
        context.getSystemService(NotificationManager::class.java)?.isNotificationListenerAccessGranted(component(context)) == true

    fun setOn(context: Context, on: Boolean) {
        listening = on
        context.packageManager.setComponentEnabledSetting(
            component(context),
            if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.DONT_KILL_APP,
        )
        if (!on) publish(emptyMap())
    }

    /** Android's page where the user allows (or stops) Valence's access, for this listener only. */
    fun allowIntent(context: Context): Intent =
        Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
            .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, component(context).flattenToString())
}
