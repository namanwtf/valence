package io.github.namanwtf.valence.ui

import android.Manifest
import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.text.format.DateFormat
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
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
import kotlinx.coroutines.withContext
import java.util.Locale

/** The next calendar event At a Glance shows: under way, or starting within [GlanceRules.EVENT_AHEAD_MS]. */
data class GlanceEvent(val id: Long, val title: String, val begin: Long, val end: Long)

/** What At a Glance knows now. Each part is null when there is nothing to say. */
data class GlanceInfo(
    val now: Long,
    /** The next alarm, when it rings within [GlanceRules.ALARM_AHEAD_MS]. */
    val alarm: Long? = null,
    /** The battery level while the phone is plugged in. */
    val charging: Int? = null,
    val event: GlanceEvent? = null,
)

object GlanceRules {
    const val ALARM_AHEAD_MS = 12 * 3_600_000L
    const val EVENT_AHEAD_MS = 12 * 3_600_000L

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
 * At a Glance, read only while the home screen is started: the date (on date and time-zone changes), the next alarm (when
 * it changes), the battery while plugged in (Android's own battery broadcasts) and, when [calendar] is on and allowed, the
 * next calendar event (read again each minute and when the calendar changes). Nothing is listened for while stopped.
 */
@Composable
fun rememberGlance(calendar: Boolean): GlanceInfo {
    val context = LocalContext.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var alarm by remember { mutableStateOf<Long?>(null) }
    var charging by remember { mutableStateOf<Int?>(null) }
    var event by remember { mutableStateOf<GlanceEvent?>(null) }
    var calendarChanged by remember { mutableIntStateOf(0) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, calendar) {
        val alarms = context.getSystemService(AlarmManager::class.java)
        fun readAlarm() {
            val next = runCatching { alarms?.nextAlarmClock?.triggerTime }.getOrNull()
            alarm = next?.takeIf { it - System.currentTimeMillis() in 0..GlanceRules.ALARM_AHEAD_MS }
        }
        fun readBattery(i: Intent?) {
            if (i == null) return
            val plugged = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
            val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
            charging = if (plugged && level >= 0) (level * 100 / scale).coerceIn(0, 100) else null
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                now = System.currentTimeMillis()
                when (i.action) {
                    Intent.ACTION_BATTERY_CHANGED -> readBattery(i)
                    AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED -> readAlarm()
                    Intent.ACTION_TIME_TICK -> if (alarm != null) readAlarm()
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
    // the calendar is read off the main thread: when started, when it changes, and each minute (the event moves on)
    LaunchedEffect(calendar, calendarChanged, now / 60_000L) {
        event = if (calendar && calendarAllowed(context)) withContext(Dispatchers.IO) { nextEvent(context, System.currentTimeMillis()) } else null
    }
    return GlanceInfo(now, alarm, charging, event)
}

fun calendarAllowed(context: Context) =
    ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

/** The event under way or starting soonest within the next hours, on calendars shown in the calendar app; all-day ones are left out. */
private fun nextEvent(context: Context, now: Long): GlanceEvent? {
    val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also {
        ContentUris.appendId(it, now - GlanceRules.EVENT_AHEAD_MS)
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
            if (!c.moveToFirst()) null
            else GlanceEvent(c.getLong(0), c.getString(1).orEmpty(), c.getLong(2), c.getLong(3)).takeIf { it.begin - now <= GlanceRules.EVENT_AHEAD_MS }
        }
    }.getOrNull()
}

/** The date, large, then what is coming: the next event, the alarm, the battery while charging. Each part opens its app. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GlanceView(info: GlanceInfo, modifier: Modifier = Modifier, large: Boolean = true) {
    val context = LocalContext.current
    val date = remember(info.now / 60_000L) {
        DateFormat.format(DateFormat.getBestDateTimePattern(Locale.getDefault(), "EEEEMMMMd"), info.now).toString()
    }
    val time = { t: Long -> DateFormat.getTimeFormat(context).format(java.util.Date(t)) }
    Column(modifier) {
        Text(
            date,
            modifier = Modifier.clickable(onClickLabel = "Open the calendar", role = Role.Button) { SystemActions.openCalendar(context) },
            style = wallpaperLabel.copy(
                fontSize = if (large) 28.sp else 15.sp, lineHeight = if (large) 34.sp else 20.sp,
                fontWeight = FontWeight.Normal, textAlign = TextAlign.Start,
            ),
        )
        val parts = buildList<@Composable () -> Unit> {
            info.event?.let { e ->
                add { GlancePart(R.drawable.ic_event, GlanceRules.eventText(e, info.now, time), "Open the event") { SystemActions.openCalendarEvent(context, e.id) } }
            }
            info.alarm?.let { a -> add { GlancePart(R.drawable.ic_alarm, time(a), "Open alarms") { SystemActions.start(context, Intent(AlarmClock.ACTION_SHOW_ALARMS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } } }
            info.charging?.let { p -> add { GlancePart(R.drawable.ic_bolt, if (p >= 100) "Charged" else "Charging · $p%", "Open battery settings") { SystemActions.start(context, Intent(Intent.ACTION_POWER_USAGE_SUMMARY).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } } }
        }
        if (parts.isNotEmpty()) {
            FlowRow(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) { parts.forEach { it() } }
        }
    }
}

@Composable
private fun GlancePart(icon: Int, text: String, label: String, onClick: () -> Unit) {
    Row(
        Modifier.clickable(onClickLabel = label, role = Role.Button, onClick = onClick).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp).padding(end = 2.dp))
        Text(
            text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 4.dp),
            style = wallpaperLabel.copy(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Start),
        )
    }
}
