package cn.lin.wificalling

import org.json.JSONObject
import java.io.File

/** A null target releases the override on this instance of wlan0. */
class WifiIpv6Control(private val flag: File, private val ifindex: File) {
    private var changedIndex: String? = null
    private var original: String? = null

    fun available(): Boolean {
        if (ifindex.exists() && flag.exists()) return true
        changedIndex = null
        original = null
        return false
    }

    fun apply(enabled: Boolean?): Boolean? {
        if (!available()) return null
        val index = ifindex.readText().trim()
        if (index != changedIndex) {
            changedIndex = null
            original = null
        }
        val value = flag.readText().trim()
        check(value == "0" || value == "1")
        val target = when (enabled) {
            true -> "0"
            false -> "1"
            null -> original ?: value
        }
        if (target != value) {
            if (original == null) original = value
            changedIndex = index
            check(ifindex.readText().trim() == index)
            flag.writeText(target)
            check(flag.readText().trim() == target)
        }
        if (target == original) {
            original = null
            changedIndex = null
        }
        return target == "0"
    }
}

/** Only these coarse results are allowed out of the local API client. */
enum class NetProxyStatus(val policy: ProxyState = ProxyState.UNAVAILABLE) {
    IPV4_ONLY(ProxyState.IPV4_ONLY), OTHER(ProxyState.OTHER), STOPPED(ProxyState.STOPPED),
    RELOADING, UNKNOWN_MODE, NO_CONFIG, INVALID_CONFIG, UNREACHABLE, DENIED, INVALID_REPLY
}

/** Runs under su. Neither NetProxy credentials nor network addresses cross the pipe. */
object WifiIpv6Bridge {
    const val MODE = "代理（仅 IPv4）"
    const val FLAG = "/proc/sys/net/ipv6/conf/wlan0/disable_ipv6"

    private fun currentMode(): NetProxyStatus = try {
        proxyStatus(NetProxyApi.connect().service())
    } catch (failure: NetProxyApi.Failure) {
        failure.status
    }

    @JvmStatic fun proxyStatus(service: JSONObject): NetProxyStatus = when (service.optString("state")) {
        "ready" -> when (service.opt("outbound_mode") as? String) {
            MODE -> NetProxyStatus.IPV4_ONLY
            null, "unknown", "" -> NetProxyStatus.UNKNOWN_MODE
            else -> NetProxyStatus.OTHER
        }
        "stopped" -> NetProxyStatus.STOPPED
        "starting", "reloading", "stopping" -> NetProxyStatus.RELOADING
        else -> NetProxyStatus.INVALID_REPLY
    }

    internal fun withFlag(result: JSONObject): JSONObject {
        val flag = File(FLAG)
        val enabled = try {
            if (!flag.exists()) null else when (flag.readText().trim()) {
                "0" -> true
                "1" -> false
                else -> error("unknown flag")
            }
        } catch (_: Exception) {
            result.put("wifiReadFailed", true)
            null
        }
        return result.put("wifiIpv6", enabled ?: JSONObject.NULL)
    }

    @JvmStatic fun main(args: Array<String>) {
        check(android.os.Process.myUid() == 0)
        // This one-shot path cannot enter the control loop or change the kernel flag.
        if (args.contentEquals(arrayOf("inspect"))) {
            println(withFlag(JSONObject().put("status", currentMode().name)))
            return
        }
        val wifi = WifiIpv6Control(File(FLAG), File("/sys/class/net/wlan0/ifindex"))
        val input = System.`in`.bufferedReader()
        val policy = WifiIpv6Policy()
        fun report(reason: String, enabled: Boolean?, warning: Boolean = false) {
            println(JSONObject().put("reason", reason).put("enabled", enabled).put("warning", warning))
            System.out.flush()
        }
        try {
            while (true) {
                val command = input.readLine() ?: break
                if (command == WifiIpv6Mode.SYSTEM.name) break
                val protect = command == "LINKED_GUARD"
                val mode = if (protect) WifiIpv6Mode.LINKED else WifiIpv6Mode.valueOf(command)
                // No interface to control. Keep watching for its return without polling NetProxy.
                if (mode == WifiIpv6Mode.LINKED && !wifi.available()) {
                    report("NetProxy 联动", null)
                    continue
                }
                val proxy = if (mode != WifiIpv6Mode.LINKED) null else try {
                    currentMode().policy
                } catch (_: Exception) {
                    ProxyState.UNAVAILABLE
                }
                val decision = policy.decide(mode, proxy, protect, android.os.SystemClock.elapsedRealtime())
                try {
                    report(decision.reason, wifi.apply(decision.enabled), decision.uncertain)
                } catch (_: Exception) {
                    report("无法读回网卡设置，请检查 Root 权限", null, true)
                }
            }
        } finally {
            // EOF also covers termination or replacement of the application process.
            report("跟随系统", wifi.apply(null))
        }
    }
}
