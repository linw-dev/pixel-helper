package cn.lin.wificalling

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent

/** The foreground notification disappears on stop. Keep a separate result only for unattended stops. */
internal fun Service.sessionResult(id: Int, channel: String, action: String, icon: Int, title: String, reason: String) {
    val manager = getSystemService(NotificationManager::class.java)
    if (!manager.areNotificationsEnabled()) return
    val intent = PendingIntent.getActivity(this, id, Intent(this, MainActivity::class.java).setAction(action),
        PendingIntent.FLAG_IMMUTABLE)
    val notice = Notification.Builder(this, channel)
        .setContentTitle(title).setContentText(reason).setStyle(Notification.BigTextStyle().bigText(reason))
        .setContentIntent(intent).setSmallIcon(icon).setVisibility(Notification.VISIBILITY_PRIVATE)
        .setAutoCancel(true).build()
    try { manager.notify(id, notice) }
    catch (_: SecurityException) { /* The page still shows the result if permission changed. */ }
}
