package cn.lin.wificalling

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent

internal object WifiNotifications {
    const val FOREGROUND = 20004
    private const val PAUSED = 30001
    private const val CHANNEL = "netproxy-wifi"

    fun prepare(context: Context) {
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Wi-Fi IPv6 控制", NotificationManager.IMPORTANCE_LOW))
    }

    fun enabled(context: Context): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java)
        return manager.areNotificationsEnabled() &&
            manager.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
    }

    fun status(context: Context, reading: WifiIpv6Service.Reading): Notification {
        val intent = Intent(context, MainActivity::class.java).setAction(MainActivity.OPEN_IPV6)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val open = PendingIntent.getActivity(context, 0, intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val title = when {
            !reading.paused -> "Pixel 助手 4 · Wi-Fi IPv6"
            WifiIpv6Service.mode(context) == WifiIpv6Mode.SYSTEM -> "Wi-Fi IPv6 · 需要核对网卡"
            else -> "Wi-Fi IPv6 · 控制已暂停"
        }
        return Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_wifi)
            .setContentTitle(title).setContentText(reading.text)
            .setStyle(Notification.BigTextStyle().bigText(reading.text))
            .setContentIntent(open).setVisibility(Notification.VISIBILITY_PRIVATE)
            .setOngoing(!reading.paused).setAutoCancel(reading.paused).setOnlyAlertOnce(true).build()
    }

    // Stopping the foreground service removes its notification. Leave one dismissible
    // reminder only when Android permits it. Tapping it never applies a new preference.
    fun paused(context: Context, reading: WifiIpv6Service.Reading) {
        if (!enabled(context)) return
        prepare(context)
        try {
            context.getSystemService(NotificationManager::class.java).notify(PAUSED, status(context, reading))
        } catch (_: SecurityException) {
            // Permission can be revoked while a command is running. The app and tile still show it.
        }
    }

    fun clear(context: Context) {
        context.getSystemService(NotificationManager::class.java).cancel(PAUSED)
    }
}
