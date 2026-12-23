package cn.lin.wificalling

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.telephony.TelephonyManager
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalTime

internal object Scenes {
    private fun prefs(context: Context) = context.getSharedPreferences("network-scenes", Context.MODE_PRIVATE)

    fun read(context: Context): List<SceneRule> =
        JSONArray(prefs(context).getString("rules", "[]")).objects().map(SceneRule::parse)

    fun save(context: Context, rules: List<SceneRule>) {
        prefs(context).edit().putString("rules", JSONArray(rules.map { it.json() }).toString()).apply()
    }

    fun canLocate(context: Context) =
        context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    @Suppress("DEPRECATION")
    fun ssid(context: Context): String? {
        if (!canLocate(context)) return null
        val raw = runCatching { context.applicationContext.getSystemService(WifiManager::class.java)
            .connectionInfo.ssid }.getOrNull() ?: return null
        return raw.removeSurrounding("\"").takeIf { it.isNotBlank() && it != "<unknown ssid>" }
    }

    fun observe(context: Context, rules: List<SceneRule>): SceneContext? {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return null
        val transport = when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "vpn"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "mobile"
            else -> "other"
        }
        val ssid = if (transport == "wifi" && rules.any { it.ssid.isNotEmpty() }) ssid(context) ?: return null else null
        val roaming = if (rules.any { it.roaming })
            runCatching { context.getSystemService(TelephonyManager::class.java).isNetworkRoaming }.getOrNull() ?: return null
        else null
        return SceneContext(transport, ssid, roaming, LocalTime.now().toSecondOfDay() / 60)
    }

    fun verify(current: JSONObject, changes: List<ProxyDelta>) {
        check(changes.all { delta ->
            runCatching { ProxySnapshot.confirm(current, delta.command(current.getLong("core"))) }.isSuccess
        }) { "无法确认当前模式或节点，未执行切换。请在 NetProxy 控制中刷新。" }
    }

    /** On failure, reverse only fields still holding the value this run applied. */
    fun run(context: Context, title: String, source: JSONObject, changes: List<ProxyDelta>,
            checkCondition: () -> Unit = {}): JSONObject {
        if (changes.isEmpty()) return source
        verify(source, changes)
        RootRunner(context).bridge("check-no-call")
        val applied = mutableListOf<ProxyDelta>()
        var current = source
        try {
            for (delta in changes) {
                checkCondition()
                val command = delta.command(current.getLong("core"))
                current = context.applyProxyChange(command, "$title · ${delta.title}", delta.detail)
                applied += delta
            }
            check(applied.all { current.selections()[it.group] == it.after })
            return current
        } catch (failure: Exception) {
            if (applied.isEmpty()) throw failure
            val restored = runCatching {
                current = context.proxyRequest(JSONObject().put("kind", "read"))
                for (delta in applied.asReversed()) {
                    val reverse = delta.reversed()
                    val command = reverse.command(current.getLong("core"))
                    ProxySnapshot.confirm(current, command)
                    current = context.applyProxyChange(command, "失败恢复 · ${delta.title}", reverse.detail)
                }
            }.isSuccess
            error(if (restored) "场景未完成，已回退确认过的步骤。请核对最后一次请求。"
                else "场景未完成，部分改动无法确认。请到网络操作记录核对。")
        }
    }
}
