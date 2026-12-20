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

/** One notification's title and a short line of its text, for the long-press preview. Either may be empty. */
data class NotePreview(val title: String, val text: String)

/**
 * Notification dots: which apps have a notification that may show a dot, how many, and the colour each chose. Off until
 * the user turns it on in Valence's settings and then allows it in Android's; turning it off in Valence disables the
 * listener, so Android stops it.
 *
 * By default only the app and profile of each notification are kept, with how many there are and the accent colour the
 * app put on them — never its title or text. If the user turns previews on as well, each notification's title and a short
 * line of its text are kept too, in memory only. Nothing here is ever written to disk, logged, or sent anywhere (Valence
 * has no INTERNET permission).
 */
object Dots {
    private val _apps = MutableStateFlow<Map<String, DotInfo>>(emptyMap())

    /** "package#profile serial" → what its dot shows, for each app with a dot. */
    val apps: StateFlow<Map<String, DotInfo>> = _apps

    private val _notes = MutableStateFlow<Map<String, List<NotePreview>>>(emptyMap())

    /** "package#profile serial" → the previews of its notifications, while previews are on; empty otherwise. */
    val notes: StateFlow<Map<String, List<NotePreview>>> = _notes

    fun keyOf(packageName: String, userSerial: Long) = "$packageName#$userSerial"

    internal fun publish(apps: Map<String, DotInfo>) {
        _apps.value = apps
    }

    internal fun publishNotes(notes: Map<String, List<NotePreview>>) {
        _notes.value = notes
    }

    /** Whether the user asked for notification previews as well as dots. The listener keeps content only while this is on. */
    @Volatile
    var previews = false

    /**
     * Set by the listener while it is connected: re-read the notifications it is holding, keeping each one's title and
     * text only if previews are on now, and publish. Called whenever previews are turned on or off: on, so an app's
     * current notifications show at once, not only ones that arrive later; off, so the content kept for those already
     * seen is dropped from the listener's own store too, not just from what is published. Runs on the process's main
     * thread, the same thread the listener's own callbacks use, so it does not race them.
     */
    @Volatile
    internal var rescanForPreviews: (() -> Unit)? = null

    /** The longest preview title and text kept, so a very long notification cannot grow memory without bound. */
    const val MAX_PREVIEW_LEN = 120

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
        if (!on) {
            publish(emptyMap())
            publishNotes(emptyMap())
        }
    }

    /**
     * Turn previews on or off. Off forgets at once whatever titles and text were kept in memory — both the published
     * previews and the copies the listener holds for notifications already seen — and the listener stops keeping any
     * from here. On, the listener keeps them again, starting with the notifications showing now.
     */
    fun setPreviewsOn(on: Boolean) {
        previews = on
        // clear the published previews first so they are gone even when no listener is connected to re-read its store
        if (!on) publishNotes(emptyMap())
        // re-read the listener's own store so it keeps content only while on (dropping it from byKey when off)
        rescanForPreviews?.invoke()
    }

    /** Android's page where the user allows (or stops) Valence's access, for this listener only. */
    fun allowIntent(context: Context): Intent =
        Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
            .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, component(context).flattenToString())
}
