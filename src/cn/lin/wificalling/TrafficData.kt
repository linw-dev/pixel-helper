package cn.lin.wificalling

import android.app.AppOpsManager
import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.os.Process
import android.text.format.Formatter
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZoneId

internal data class ClientApp(val app: String, val name: String, val uid: Int) {
    // Android UserHandle.PER_USER_RANGE. Match the NetProxy user:package key, not an app ID.
    val identity get() = "${uid / 100000}:$app"
}

/** Only the saved application list. Other UID filters and routing rules can still apply. */
internal class AppListScope(policy: JSONObject) {
    private val whitelist = policy.getString("mode") == "whitelist"
    private val entries = policy.getJSONArray("entries").strings().toSet()

    fun includes(apps: List<ClientApp>) = apps.any { it.identity in entries } == whitelist
}

internal class Transfer {
    var download = 0L
    var upload = 0L
    val total get() = download + upload
}

internal class ClientUsage {
    val wifi = Transfer()
    val mobile = Transfer()
    val total get() = wifi.total + mobile.total
}

internal class TrafficData {
    data class Group(val apps: List<ClientApp>, val usage: ClientUsage)
    var groups = emptyList<Group>()
    var at = 0L
    var period = 0
    var loaded = false
    var viewing: String? = null
    var filter = 0
    var limit = 20
    var search = ""

    companion object {
        val periods = listOf("今日", "近 7 天", "本月")

        fun authorized(context: Context) = context.getSystemService(AppOpsManager::class.java)
            .unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName) ==
            AppOpsManager.MODE_ALLOWED

        fun read(context: Context, period: Int, stats: Boolean): TrafficData {
            val pm = context.packageManager
            val apps = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),
                PackageManager.ResolveInfoFlags.of(0)).map { it.activityInfo.applicationInfo }
                .distinctBy { it.packageName }.map { ClientApp(it.packageName, it.loadLabel(pm).toString(), it.uid) }
                .sortedBy { it.name.lowercase() }
            val time = System.currentTimeMillis()
            val usage = mutableMapOf<Int, ClientUsage>()
            if (stats) {
                val date = LocalDate.now()
                val since = when (period) {
                    1 -> date.minusDays(6)
                    2 -> date.withDayOfMonth(1)
                    else -> date
                }.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
                val manager = context.getSystemService(NetworkStatsManager::class.java)
                for (mode in listOf(ConnectivityManager.TYPE_WIFI, ConnectivityManager.TYPE_MOBILE)) {
                    val summary = runCatching { manager.querySummary(mode, null, since, time) }.getOrNull()
                        ?: error("系统没有返回完整流量统计，请检查使用情况访问权限。")
                    summary.use {
                        val bucket = NetworkStats.Bucket()
                        while (it.getNextBucket(bucket)) {
                            val target = usage.getOrPut(bucket.uid) { ClientUsage() }
                            val counter = if (mode == ConnectivityManager.TYPE_WIFI) target.wifi else target.mobile
                            counter.download += bucket.rxBytes
                            counter.upload += bucket.txBytes
                        }
                    }
                }
            }
            return TrafficData().apply {
                groups = apps.groupBy { it.uid }.map { (uid, members) -> Group(members, usage[uid] ?: ClientUsage()) }
                    .sortedByDescending { it.usage.total }
                this.at = time
                this.period = period
                loaded = stats
            }
        }
    }
}

internal fun Context.sizeLabel(bytes: Long) = Formatter.formatShortFileSize(this, bytes)
