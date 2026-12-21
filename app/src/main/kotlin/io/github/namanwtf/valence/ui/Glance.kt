package io.github.namanwtf.valence.ui

import android.Manifest
import android.app.ActivityOptions
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.text.format.DateFormat
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.namanwtf.valence.R
import io.github.namanwtf.valence.home.SystemActions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext
import java.util.Locale

/** The next calendar event At a Glance shows: under way, or starting within [GlanceRules.EVENT_AHEAD_MS]. */
data class GlanceEvent(val id: Long, val title: String, val begin: Long, val end: Long)

/** What At a Glance knows now. Each part is null when there is nothing to say. */
data class GlanceInfo(
    val now: Long,
    /** The next alarm, when it rings within [GlanceRules.ALARM_AHEAD_MS]. */
    val alarm: Long? = null,
    /** The clock app's own screen for that alarm (needs no permission to open), if it gave one. */
    val alarmScreen: PendingIntent? = null,
    /** The battery level while the phone is plugged in. */
    val charging: Int? = null,
    val event: GlanceEvent? = null,
)

object GlanceRules {
    const val ALARM_AHEAD_MS = 12 * 3_600_000L
    const val EVENT_AHEAD_MS = 12 * 3_600_000L

    /** An event longer than this in all (a work block, a trip) is not shown while under way: the next one is. */
    const val LONG_EVENT_MS = 4 * 3_600_000L

    /** The alarm at [at], if it rings within [ALARM_AHEAD_MS] of [now]. */
    fun alarm(at: Long?, now: Long): Long? = at?.takeIf { it - now in 0..ALARM_AHEAD_MS }

    /**
     * The event to show from [events] (any order): a short one under way, else the next to start within [EVENT_AHEAD_MS].
     * A long one under way is not shown: it would hide the meeting in the middle of it.
     */
    fun pick(events: List<GlanceEvent>, now: Long): GlanceEvent? {
        val underway = events.filter { it.begin <= now && it.end > now && it.end - it.begin <= LONG_EVENT_MS }.minByOrNull { it.begin }
        return underway ?: events.filter { it.begin > now && it.begin - now <= EVENT_AHEAD_MS }.minByOrNull { it.begin }
    }

    /** The battery level in percent while plugged in, else null (a missing scale is read as percent). */
    fun charging(plugged: Boolean, level: Int, scale: Int): Int? =
        if (plugged && level >= 0) (level * 100 / (if (scale > 0) scale else 100)).coerceIn(0, 100) else null

    /** "Standup · now", "Standup · in 20 min", "Standup · 14:00". */
    fun eventText(e: GlanceEvent, now: Long, time: (Long) -> String): String {
        val title = e.title.ifBlank { "Event" }
        val minutes = ((e.begin - now) / 60_000L).toInt()
        return when {
            e.begin <= now -> "$title · now, until ${time(e.end)}"
            minutes < 1 -> "$title · starting now"
            minutes < 60 -> "$title · in $minutes min"
            else -> "$title · ${time(e.begin)}"
        }
    }
}

/**
 * At a Glance, read only while the home screen is started: the date (each minute, and on date and time-zone changes), the
 * next alarm (when it changes), the battery while plugged in (Android's own battery broadcasts) and, when [calendar] is on
 * and allowed, the next calendar event (read again each minute and when the calendar changes). Nothing is listened for
 * while stopped. Returned as a state, so only what shows it is drawn again when it changes.
 */
@Composable
fun rememberGlance(calendar: Boolean): State<GlanceInfo> {
    val context = LocalContext.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var alarmAt by remember { mutableStateOf<Long?>(null) }
    var alarmScreen by remember { mutableStateOf<PendingIntent?>(null) }
    var charging by remember { mutableStateOf<Int?>(null) }
    var event by remember { mutableStateOf<GlanceEvent?>(null) }
    var calendarChanged by remember { mutableIntStateOf(0) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, calendar) {
        val alarms = context.getSystemService(AlarmManager::class.java)
        fun readAlarm() {
            val next = runCatching { alarms?.nextAlarmClock }.getOrNull()
            alarmAt = next?.triggerTime
            alarmScreen = next?.showIntent
        }
        fun readBattery(i: Intent?) {
            if (i == null) return
            charging = GlanceRules.charging(
                plugged = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0,
                level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1),
                scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100),
            )
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                // the battery broadcast comes often while charging: it changes only the battery part
                if (i.action == Intent.ACTION_BATTERY_CHANGED) return readBattery(i)
                now = System.currentTimeMillis()
                when (i.action) {
                    AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED -> readAlarm()
                }
            }
        }
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { calendarChanged++ }
        }
        var registered = false
        var observing = false
        fun start() {
            now = System.currentTimeMillis()
            readAlarm()
            val f = IntentFilter().apply {
                addAction(Intent.ACTION_DATE_CHANGED)
                addAction(Intent.ACTION_TIMEZONE_CHANGED)
                addAction(Intent.ACTION_TIME_CHANGED)
                addAction(Intent.ACTION_TIME_TICK)
                addAction(AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED)
                addAction(Intent.ACTION_BATTERY_CHANGED)
            }
            // the battery broadcast is sticky: registering returns the current state at once
            readBattery(ContextCompat.registerReceiver(context, receiver, f, ContextCompat.RECEIVER_NOT_EXPORTED))
            registered = true
            if (calendar && calendarAllowed(context)) {
                observing = runCatching {
                    context.contentResolver.registerContentObserver(CalendarContract.Instances.CONTENT_URI, true, observer)
                }.isSuccess
            }
            calendarChanged++
        }
        fun stop() {
            if (registered) runCatching { context.unregisterReceiver(receiver) }
            if (observing) runCatching { context.contentResolver.unregisterContentObserver(observer) }
            registered = false
            observing = false
        }
        val lifecycleObserver = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_START -> start()
                Lifecycle.Event.ON_STOP -> stop()
                else -> Unit
            }
        }
        lifecycle.addObserver(lifecycleObserver)
        onDispose {
            lifecycle.removeObserver(lifecycleObserver)
            stop()
        }
    }
    // the calendar is read off the main thread: when started, when it changes, and each minute (the event moves on); the
    // states are read inside the flow, so a tick does not redraw the home screen around it
    LaunchedEffect(calendar) {
        snapshotFlow { calendarChanged to now / 60_000L }.collectLatest {
            delay(CALENDAR_SETTLE_MS) // a sync changes the calendar many times in a row: read once it settles
            event = if (calendar && calendarAllowed(context)) withContext(Dispatchers.IO) { nextEvent(context, System.currentTimeMillis()) } else null
        }
    }
    return remember {
        derivedStateOf {
            val alarm = GlanceRules.alarm(alarmAt, now)
            GlanceInfo(now, alarm, alarmScreen.takeIf { alarm != null }, charging, event)
        }
    }
}

private const val CALENDAR_SETTLE_MS = 300L
private const val MAX_EVENTS = 20

fun calendarAllowed(context: Context) =
    ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

/** The event to show (see [GlanceRules.pick]), on calendars shown in the calendar app; all-day and declined ones are left out. */
private fun nextEvent(context: Context, now: Long): GlanceEvent? {
    val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also {
        ContentUris.appendId(it, now - GlanceRules.LONG_EVENT_MS) // a longer one under way is not shown anyway
        ContentUris.appendId(it, now + GlanceRules.EVENT_AHEAD_MS)
    }.build()
    val columns = arrayOf(
        CalendarContract.Instances.EVENT_ID, CalendarContract.Instances.TITLE,
        CalendarContract.Instances.BEGIN, CalendarContract.Instances.END,
    )
    val where = "${CalendarContract.Instances.ALL_DAY} = 0 AND ${CalendarContract.Instances.VISIBLE} = 1 AND " +
        "${CalendarContract.Instances.END} > ? AND ${CalendarContract.Instances.SELF_ATTENDEE_STATUS} != ${CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED}"
    return runCatching {
        context.contentResolver.query(uri, columns, where, arrayOf(now.toString()), "${CalendarContract.Instances.BEGIN} ASC")?.use { c ->
            val events = ArrayList<GlanceEvent>()
            while (events.size < MAX_EVENTS && c.moveToNext()) events += GlanceEvent(c.getLong(0), c.getString(1).orEmpty(), c.getLong(2), c.getLong(3))
            GlanceRules.pick(events, now)
        }
    }.getOrNull()
}

/** The date, large, then what is coming: the next event, the alarm, the battery while charging. Each part opens its app. */
@Composable
fun GlanceView(glance: State<GlanceInfo>, modifier: Modifier = Modifier, large: Boolean = true) {
    val info by glance
    val context = LocalContext.current
    val date = remember(info.now / 60_000L) {
        DateFormat.format(DateFormat.getBestDateTimePattern(Locale.getDefault(), "EEEEMMMMd"), info.now).toString()
    }
    val time = { t: Long -> DateFormat.getTimeFormat(context).format(java.util.Date(t)) }
    // the large date is the home's glanceable anchor, so give it a stronger shadow than a small app label: it has to stay
    // legible over a busy or mixed wallpaper where the shared label shadow is too faint (what read as washed out)
    val dark = LocalOnWallpaper.current.dark
    val dateShadow = if (dark) Shadow(Color.White.copy(alpha = 0.45f), blurRadius = 10f)
    else Shadow(Color.Black.copy(alpha = 0.65f), offset = Offset(0f, 1f), blurRadius = 12f)
    Column(modifier) {
        Text(
            date,
            modifier = Modifier.clickable(onClickLabel = "Open the calendar", role = Role.Button) { SystemActions.openCalendar(context) },
            style = wallpaperLabel.copy(
                fontFamily = if (large) io.github.namanwtf.valence.ui.theme.ValenceFonts.Display else io.github.namanwtf.valence.ui.theme.ValenceFonts.Text,
                fontSize = if (large) 26.sp else 15.sp, lineHeight = if (large) 32.sp else 20.sp,
                letterSpacing = if (large) (-0.4).sp else 0.sp,
                fontWeight = if (large) FontWeight.Normal else FontWeight.Medium, textAlign = TextAlign.Start,
                shadow = if (large) dateShadow else wallpaperLabel.shadow,
            ),
        )
        val event = info.event
        val alarm = info.alarm
        val charging = info.charging
        if (event != null || alarm != null || charging != null) {
            // one line that never wraps (a long title is cut short), so the icons below do not jump when a part comes or goes
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                if (event != null) key("event") {
                    val text = GlanceRules.eventText(event, info.now, time)
                    GlancePart(R.drawable.ic_event, text, text, "Open the event", Modifier.weight(1f, fill = false)) {
                        SystemActions.openCalendarEvent(context, event.id, event.begin, event.end)
                    }
                }
                if (alarm != null) key("alarm") {
                    GlancePart(R.drawable.ic_alarm, time(alarm), "Alarm " + time(alarm), "Open the alarm") { openAlarm(context, info.alarmScreen) }
                }
                if (charging != null) key("battery") {
                    val text = if (charging >= 100) "Charged" else "Charging · $charging%"
                    GlancePart(R.drawable.ic_bolt, text, text, "Open battery settings") {
                        SystemActions.start(context, Intent(Intent.ACTION_POWER_USAGE_SUMMARY).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                }
            }
        }
    }
}

/**
 * The clock app's own screen for the next alarm: its PendingIntent needs no permission, unlike the "show alarms" action
 * (which most clock apps guard with SET_ALARM). Started as the tap's own activity start; the action is the fallback.
 */
private fun openAlarm(context: Context, screen: PendingIntent?) {
    if (screen != null) {
        val options = ActivityOptions.makeBasic()
        if (Build.VERSION.SDK_INT >= 36) {
            options.setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_IF_VISIBLE)
        } else if (Build.VERSION.SDK_INT >= 34) {
            @Suppress("DEPRECATION")
            options.setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
        }
        val sent = runCatching { screen.send(context, 0, null, null, null, null, options.toBundle()) }.isSuccess
        if (sent) return
    }
    SystemActions.start(context, Intent(AlarmClock.ACTION_SHOW_ALARMS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

/** One part of At a Glance: an icon and a line, read out as [spoken], a full-size touch target that opens its app. */
@Composable
private fun GlancePart(icon: Int, text: String, spoken: String, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier
            .heightIn(min = 48.dp)
            .clickable(onClickLabel = label, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = spoken },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = wallpaperContent, modifier = Modifier.size(16.dp).padding(end = 2.dp))
        Text(
            text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 4.dp).clearAndSetSemantics {},
            style = wallpaperLabel.copy(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Start),
        )
    }
}
