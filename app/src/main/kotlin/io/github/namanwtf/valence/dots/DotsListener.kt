package io.github.namanwtf.valence.dots

import android.app.Notification
import android.content.Context
import android.os.UserManager
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * Told by Android when notifications come and go, once the user allowed it. Of each it reads: its key (to know when it
 * goes), its app, its profile, and the accent colour the app set on it (a colour, not text); and whether it may show a
 * dot (the app's own choice, read again whenever Android re-ranks notifications; ongoing ones and group summaries never
 * do). How many an app has is just how many such keys it has. By default no title and no text are read; only if the user
 * turns previews on as well does it also keep each notification's title and a short line of text, in memory. Nothing is
 * ever kept on disk, logged, or sent anywhere. No work happens between notifications.
 */
class DotsListener : NotificationListenerService() {
    // every notification that could show a dot, by key → its app ("package#profile serial"), accent colour, and (only
    // while previews are on) a short title and text
    private val byKey = HashMap<String, Entry>()

    private data class Entry(val app: String, val color: Int?, val preview: NotePreview?)

    override fun onListenerConnected() {
        // the process can start for this service alone, before any UI, so read the previews choice straight from storage
        Dots.previews = getSharedPreferences("valence", Context.MODE_PRIVATE).getBoolean("notifPreviews", false)
        // let turning previews on later re-read what is already showing, so it is not only new notifications that preview
        Dots.rescanForPreviews = ::rescan
        rescan()
    }

    override fun onListenerDisconnected() = clear()

    override fun onDestroy() {
        clear()
        super.onDestroy()
    }

    // read every notification now showing afresh and publish; used on connect and when previews are turned on
    private fun rescan() {
        byKey.clear()
        runCatching { activeNotifications }.getOrNull()?.forEach(::take)
        publish(currentRanking)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification, rankingMap: RankingMap) {
        byKey.remove(sbn.key)
        take(sbn)
        publish(rankingMap)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification, rankingMap: RankingMap) {
        if (byKey.remove(sbn.key) != null) publish(rankingMap)
    }

    // the user turned an app's dots off (or on) in Android: the same notifications, checked again against the new ranking
    override fun onNotificationRankingUpdate(rankingMap: RankingMap) = publish(rankingMap)

    private fun take(sbn: StatusBarNotification) {
        val flags = sbn.notification.flags
        if (flags and (Notification.FLAG_ONGOING_EVENT or Notification.FLAG_FOREGROUND_SERVICE or Notification.FLAG_GROUP_SUMMARY) != 0) return
        val serial = getSystemService(UserManager::class.java)?.getSerialNumberForUser(sbn.user) ?: return
        val color = sbn.notification.color.takeIf { it != 0 }
        // the title and text are read and kept only while the user has previews on; otherwise nothing of the content is touched
        val preview = if (Dots.previews) previewOf(sbn.notification) else null
        byKey[sbn.key] = Entry(Dots.keyOf(sbn.packageName, serial), color, preview)
    }

    private fun previewOf(n: Notification): NotePreview? {
        val extras = n.extras ?: return null
        fun clip(key: String) = extras.getCharSequence(key)?.toString()?.trim()?.take(Dots.MAX_PREVIEW_LEN).orEmpty()
        val title = clip(Notification.EXTRA_TITLE)
        // the collapsed line; only when the app set none do we fall back to its expanded big text
        val text = clip(Notification.EXTRA_TEXT).ifEmpty { clip(Notification.EXTRA_BIG_TEXT) }
        return if (title.isEmpty() && text.isEmpty()) null else NotePreview(title, text)
    }

    private fun publish(ranking: RankingMap?) {
        // turned off in Valence: Android stops the listener soon, and what it hears until then is not shown
        if (!Dots.listening) return
        val r = Ranking()
        // per app: how many badge-able notifications, the first accent colour one set (null if none), and their previews
        val counts = HashMap<String, Int>()
        val colors = HashMap<String, Int>()
        val notes = HashMap<String, MutableList<NotePreview>>()
        for ((key, entry) in byKey) {
            if (ranking != null && ranking.getRanking(key, r) && !r.canShowBadge()) continue
            counts[entry.app] = (counts[entry.app] ?: 0) + 1
            if (entry.color != null) colors.putIfAbsent(entry.app, entry.color)
            if (entry.preview != null) notes.getOrPut(entry.app) { ArrayList() }.add(entry.preview)
        }
        Dots.publish(counts.mapValues { (app, count) -> DotInfo(count, colors[app]) })
        // publish previews only while on, so turning them off (which also clears) is not undone by the next ranking update
        if (Dots.previews) Dots.publishNotes(notes)
    }

    private fun clear() {
        Dots.rescanForPreviews = null
        byKey.clear()
        Dots.publish(emptyMap())
        Dots.publishNotes(emptyMap())
    }
}
