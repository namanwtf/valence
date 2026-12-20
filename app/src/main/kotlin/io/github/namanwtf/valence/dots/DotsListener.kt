package io.github.namanwtf.valence.dots

import android.app.Notification
import android.os.UserManager
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * Told by Android when notifications come and go, once the user allowed it. Of each it reads: its key (to know when it
 * goes), its app, its profile, and the accent colour the app set on it (a colour, not text); and whether it may show a
 * dot (the app's own choice, read again whenever Android re-ranks notifications; ongoing ones and group summaries never
 * do). How many an app has is just how many such keys it has. No title, no text, nothing kept on disk, nothing logged.
 * No work happens between notifications.
 */
class DotsListener : NotificationListenerService() {
    // every notification that could show a dot, by key → its app ("package#profile serial") and its accent colour (or null)
    private val byKey = HashMap<String, Entry>()

    private data class Entry(val app: String, val color: Int?)

    override fun onListenerConnected() {
        byKey.clear()
        runCatching { activeNotifications }.getOrNull()?.forEach(::take)
        publish(currentRanking)
    }

    override fun onListenerDisconnected() = clear()

    override fun onDestroy() {
        clear()
        super.onDestroy()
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
        byKey[sbn.key] = Entry(Dots.keyOf(sbn.packageName, serial), color)
    }

    private fun publish(ranking: RankingMap?) {
        // turned off in Valence: Android stops the listener soon, and what it hears until then is not shown
        if (!Dots.listening) return
        val r = Ranking()
        // per app: how many badge-able notifications, and the first accent colour one of them set (null if none did)
        val counts = HashMap<String, Int>()
        val colors = HashMap<String, Int>()
        for ((key, entry) in byKey) {
            if (ranking != null && ranking.getRanking(key, r) && !r.canShowBadge()) continue
            counts[entry.app] = (counts[entry.app] ?: 0) + 1
            if (entry.color != null) colors.putIfAbsent(entry.app, entry.color)
        }
        Dots.publish(counts.mapValues { (app, count) -> DotInfo(count, colors[app]) })
    }

    private fun clear() {
        byKey.clear()
        Dots.publish(emptyMap())
    }
}
