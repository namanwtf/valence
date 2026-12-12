package io.github.namanwtf.valence.dots

import android.app.Notification
import android.os.UserManager
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * Told by Android when notifications come and go, once the user allowed it. It reads three things of each: its key (to
 * know when it goes), its app and its profile; and whether it may show a dot (the app's own choice, read again whenever
 * Android re-ranks notifications; ongoing ones and group summaries never do). No title, no text, nothing kept on disk,
 * nothing logged. No work happens between notifications.
 */
class DotsListener : NotificationListenerService() {
    // every notification that could show a dot, by key: its "package#profile serial"; whether it does is the ranking's say
    private val byKey = HashMap<String, String>()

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
        byKey[sbn.key] = Dots.keyOf(sbn.packageName, serial)
    }

    private fun publish(ranking: RankingMap?) {
        // turned off in Valence: Android stops the listener soon, and what it hears until then is not shown
        if (!Dots.listening) return
        val r = Ranking()
        val apps = HashSet<String>()
        for ((key, app) in byKey) {
            if (ranking != null && ranking.getRanking(key, r) && !r.canShowBadge()) continue
            apps += app
        }
        Dots.publish(apps)
    }

    private fun clear() {
        byKey.clear()
        Dots.publish(emptySet())
    }
}
