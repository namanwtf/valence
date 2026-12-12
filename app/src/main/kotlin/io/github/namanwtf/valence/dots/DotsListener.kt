package io.github.namanwtf.valence.dots

import android.app.Notification
import android.os.UserManager
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * Told by Android when notifications come and go, once the user allowed it. It reads three things of each: its key (to
 * know when it goes), its app and its profile; and whether it may show a dot (the app's own choice, ongoing ones and group
 * summaries never do). No title, no text, nothing kept on disk, nothing logged. No work happens between notifications.
 */
class DotsListener : NotificationListenerService() {
    private val byKey = HashMap<String, String>()

    override fun onListenerConnected() {
        byKey.clear()
        runCatching { activeNotifications }.getOrNull()?.forEach(::take)
        publish()
    }

    override fun onListenerDisconnected() {
        byKey.clear()
        Dots.publish(emptySet())
    }

    override fun onNotificationPosted(sbn: StatusBarNotification, rankingMap: RankingMap) {
        byKey.remove(sbn.key)
        take(sbn, rankingMap)
        publish()
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification, rankingMap: RankingMap) {
        if (byKey.remove(sbn.key) != null) publish()
    }

    private fun take(sbn: StatusBarNotification, ranking: RankingMap? = currentRanking) {
        val flags = sbn.notification.flags
        if (flags and (Notification.FLAG_ONGOING_EVENT or Notification.FLAG_FOREGROUND_SERVICE or Notification.FLAG_GROUP_SUMMARY) != 0) return
        val r = Ranking()
        if (ranking != null && ranking.getRanking(sbn.key, r) && !r.canShowBadge()) return
        val serial = getSystemService(UserManager::class.java)?.getSerialNumberForUser(sbn.user) ?: return
        byKey[sbn.key] = Dots.keyOf(sbn.packageName, serial)
    }

    private fun publish() = Dots.publish(byKey.values.toHashSet())
}
