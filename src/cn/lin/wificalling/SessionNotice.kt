package cn.lin.wificalling

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings

/** The foreground notification disappears on stop. Keep a separate result only for unattended stops. */
internal fun Service.sessionResult(id: Int, channel: String, action: String, icon: Int, title: String, reason: String,
                                   session: Long? = null) {
    val manager = getSystemService(NotificationManager::class.java)
    if (!manager.areNotificationsEnabled()) return
    val open = Intent(this, MainActivity::class.java).setAction(action).setIdentifier(session?.toString())
    val intent = PendingIntent.getActivity(this, id, open, PendingIntent.FLAG_IMMUTABLE)
    val notice = Notification.Builder(this, channel)
        .setContentTitle(title).setContentText(reason).setStyle(Notification.BigTextStyle().bigText(reason))
        .setContentIntent(intent).setSmallIcon(icon).setVisibility(Notification.VISIBILITY_PRIVATE)
        .setAutoCancel(true).build()
    try { manager.notify(id, notice) }
    catch (_: SecurityException) { /* The page still shows the result if permission changed. */ }
}

internal fun MainActivity.configureNotifications() {
    val permission = Manifest.permission.POST_NOTIFICATIONS
    val prefs = getPreferences(Context.MODE_PRIVATE)
    if (checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED && !prefs.getBoolean("askedForNotice", false)) {
        prefs.edit().putBoolean("askedForNotice", true).apply()
        requestPermissions(arrayOf(permission), 310)
        return
    }
    try {
        startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
    } catch (_: Exception) {
        showError(getString(R.string.watch_notification_error))
    }
}
