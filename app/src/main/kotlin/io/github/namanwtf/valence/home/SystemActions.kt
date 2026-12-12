package io.github.namanwtf.valence.home

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherApps
import android.graphics.Rect
import android.net.Uri
import android.util.Log
import io.github.namanwtf.valence.data.AppInfo

/** Things the home screen asks the system to do. Each fails quietly: a missing screen is no reason to crash the home app. */
object SystemActions {

    /**
     * Pulls down the notification shade. There is no public API for it; the status bar service's method has been
     * reachable by apps holding EXPAND_STATUS_BAR since Android 4.2 and is what home apps use.
     */
    @SuppressLint("WrongConstant")
    fun expandNotifications(context: Context) {
        try {
            val sbm = context.getSystemService("statusbar") ?: return
            sbm.javaClass.getMethod("expandNotificationsPanel").invoke(sbm)
        } catch (e: Exception) {
            Log.i("Valence", "the notification shade cannot be opened from here: ${e.javaClass.simpleName}")
        }
    }

    /** Opens Android's quick settings (the full shade with its tiles). */
    fun expandQuickSettings(context: Context) {
        try {
            val sbm = context.getSystemService("statusbar") ?: return
            sbm.javaClass.getMethod("expandSettingsPanel").invoke(sbm)
        } catch (e: Exception) {
            Log.i("Valence", "quick settings cannot be opened from here: ${e.javaClass.simpleName}")
        }
    }

    fun appInfo(context: Context, app: AppInfo, bounds: Rect?) {
        try {
            context.getSystemService(LauncherApps::class.java).startAppDetailsActivity(app.component, app.user, bounds, null)
        } catch (e: Exception) {
            // the exception's message names the app: only its class is logged
            Log.w("Valence", "no app info screen: ${e.javaClass.simpleName}")
        }
    }

    fun canUninstall(app: AppInfo): Boolean =
        app.activity.applicationInfo.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0

    /** Opens the system's uninstall confirmation; the system asks the user, Valence never removes an app itself. */
    fun uninstall(context: Context, app: AppInfo) {
        val intent = Intent(Intent.ACTION_DELETE, Uri.fromParts("package", app.component.packageName, null))
            .putExtra(Intent.EXTRA_USER, app.user)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
        start(context, intent)
    }

    fun openCalendar(context: Context) =
        start(context, Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALENDAR).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

    fun openWallpaperPicker(context: Context) =
        start(context, Intent.createChooser(Intent(Intent.ACTION_SET_WALLPAPER), null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

    /** Valence's settings, in a task of their own so the home task only ever holds the home screen. */
    fun openSettings(context: Context) =
        start(context, Intent(context, io.github.namanwtf.valence.settings.SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

    /** A page of the phone's settings found by search; the main Settings screen when this phone has no such page. */
    fun openSettingsPage(context: Context, page: io.github.namanwtf.valence.search.SettingsPage) {
        if (page.action == io.github.namanwtf.valence.search.SettingsPage.VALENCE) return openSettings(context)
        try {
            context.startActivity(page.intent())
        } catch (e: ActivityNotFoundException) {
            start(context, Intent(android.provider.Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: SecurityException) {
            start(context, Intent(android.provider.Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    /** Whether something on the phone takes a web search (seen through the manifest's `<queries>`). Off the main thread. */
    fun canWebSearch(context: Context): Boolean =
        context.packageManager.resolveActivity(Intent(Intent.ACTION_WEB_SEARCH), android.content.pm.PackageManager.MATCH_DEFAULT_ONLY) != null

    /** Hands [query] to the phone's web search (the browser or search app the user has). Only when the user taps. */
    fun webSearch(context: Context, query: String) = start(
        context,
        Intent(Intent.ACTION_WEB_SEARCH).putExtra(android.app.SearchManager.QUERY, query).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )

    /** One calendar event in the calendar app. */
    /** Opens one occurrence of a calendar event (the times say which, for a repeating one). */
    fun openCalendarEvent(context: Context, eventId: Long, begin: Long, end: Long) = start(
        context,
        Intent(Intent.ACTION_VIEW, android.content.ContentUris.withAppendedId(android.provider.CalendarContract.Events.CONTENT_URI, eventId))
            .putExtra(android.provider.CalendarContract.EXTRA_EVENT_BEGIN_TIME, begin)
            .putExtra(android.provider.CalendarContract.EXTRA_EVENT_END_TIME, end)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )

    fun start(context: Context, intent: Intent) {
        try {
            context.startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            // never the intent itself: it prints the package and data it carries
            Log.i("Valence", "nothing handles this: ${e.javaClass.simpleName}")
        } catch (e: SecurityException) {
            Log.w("Valence", "not allowed: ${e.javaClass.simpleName}")
        }
    }
}
