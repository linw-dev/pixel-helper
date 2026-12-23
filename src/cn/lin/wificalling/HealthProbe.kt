package cn.lin.wificalling

import android.net.ConnectivityManager
import android.net.DnsResolver
import android.net.InetAddresses
import android.net.Network
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import javax.net.ssl.SSLException

internal enum class RtcCheck { SKIP, LOCAL, WITH_STUN }

/** Only created on explicit consent. Every request uses the current default network. */
internal class HealthProbe(private val ui: MainActivity, private val network: Network,
                           private val connectivity: Boolean, private val rtc: RtcCheck,
                           private val done: (List<Finding>?, Map<String, String>) -> Unit) {
    private val rtcKey = if (rtc == RtcCheck.LOCAL) "WebRTC 本机" else "WebRTC"
    private val manager = ui.getSystemService(ConnectivityManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private val io = Executors.newFixedThreadPool(3)
    private val dns = mutableListOf<CancellationSignal>()
    private val calls = ConcurrentHashMap.newKeySet<HttpURLConnection>()
    private var web: WebRtcProbe? = null
    private var candidates = emptyList<InetAddress>()
    private var hidden = 0
    private var iceFailed = false
    private val rows = linkedMapOf<String, Finding?>()
    private val addresses = mutableMapOf<String, InetAddress>()
    @Volatile private var closed = false

    fun start() {
        if (connectivity) {
            rows["A"] = null
            rows["AAAA"] = null
            rows["Google"] = null
            rows["DNS 出口"] = null
        }
        if (rtc == RtcCheck.WITH_STUN) {
            rows["HTTPS IPv4"] = null
            rows["HTTPS IPv6"] = null
        }
        if (rtc != RtcCheck.SKIP) rows[rtcKey] = null
        handler.postDelayed({ finish() }, 12_000)
        if (connectivity) {
            resolve("A", "www.google.com", DnsResolver.TYPE_A)
            resolve("AAAA", "www.google.com", DnsResolver.TYPE_AAAA)
            resolve("DNS 出口", "whoami.akamai.net", DnsResolver.TYPE_A)
            https("Google", "https://www.google.com/generate_204")
        }
        if (rtc == RtcCheck.WITH_STUN) {
            https("HTTPS IPv4", "https://api.ipify.org/")
            https("HTTPS IPv6", "https://api6.ipify.org/")
        }
        if (rtc != RtcCheck.SKIP) {
            web = WebRtcProbe(ui, rtc == RtcCheck.WITH_STUN) { values, masked, failed ->
                candidates = values
                hidden = masked
                iceFailed = failed
                accept(Finding(rtcKey, ""))
            }
            web?.start()
        }
    }

    private fun resolve(key: String, name: String, type: Int) {
        val signal = CancellationSignal()
        dns.add(signal)
        val start = SystemClock.elapsedRealtime()
        val flags = DnsResolver.FLAG_NO_CACHE_LOOKUP or DnsResolver.FLAG_NO_CACHE_STORE
        val callback = object : DnsResolver.Callback<List<InetAddress>> {
            override fun onAnswer(answer: List<InetAddress>, rcode: Int) {
                if (closed) return
                val elapsed = SystemClock.elapsedRealtime() - start
                val resolver = key == "DNS 出口"
                val result = when {
                    rcode != 0 -> "响应码 $rcode"
                    answer.isEmpty() -> "无记录"
                    resolver -> "取得解析器样本"
                    else -> "${answer.size} 条记录"
                }
                val note = when {
                    resolver -> "Akamai 看到的递归解析器，可能是转发链末端。它与代理 IP 不同也不能单独证明泄露。"
                    key == "AAAA" && answer.isEmpty() -> "仅 IPv4 的解析策略可能主动过滤 AAAA。"
                    else -> "www.google.com  ·  $elapsed ms"
                }
                accept(Finding(key, result, note, rcode != 0 || key == "A" && answer.isEmpty()),
                    if (resolver) answer.firstOrNull() else null)
            }
            override fun onError(error: DnsResolver.DnsException) {
                accept(Finding(key, "查询失败", "系统解析器未能完成查询。", true))
            }
        }
        try {
            DnsResolver.getInstance().query(network, name, type, flags, ui.mainExecutor, signal, callback)
        } catch (_: RuntimeException) {
            handler.post { accept(Finding(key, "查询不可用", attention = true)) }
        }
    }

    private fun https(key: String, url: String) {
        io.execute {
            val start = SystemClock.elapsedRealtime()
            var address: InetAddress? = null
            val result = try {
                val http = network.openConnection(URL(url)) as HttpURLConnection
                calls.add(http)
                try {
                    if (closed) return@execute
                    http.instanceFollowRedirects = false
                    http.useCaches = false
                    http.connectTimeout = 5000
                    http.readTimeout = 4200
                    val code = http.responseCode
                    val elapsed = SystemClock.elapsedRealtime() - start
                    if (key == "Google") {
                        Finding(key, if (code == 204) "已连通" else "HTTP $code", "HTTPS  ·  $elapsed ms，预期 204，不跟随跳转。", code != 204)
                    } else if (code == 200) {
                        val bytes = http.inputStream.use { it.readNBytes(65) }
                        require(bytes.size in 1..64)
                        val raw = String(bytes, Charsets.US_ASCII).trim()
                        val ip = InetAddresses.parseNumericAddress(raw)
                        require(if (key == "HTTPS IPv4") ip is Inet4Address else ip is Inet6Address)
                        address = ip
                        Finding(key, "已取得出口", "$elapsed ms")
                    } else Finding(key, "HTTP $code", attention = true)
                } finally {
                    calls.remove(http)
                    http.disconnect()
                }
            } catch (failure: Exception) {
                val reason = when (failure) {
                    is java.net.UnknownHostException -> "域名未解析"
                    is java.net.SocketTimeoutException -> "连接超时"
                    is SSLException -> "TLS 失败"
                    else -> "未连通"
                }
                val optional = key == "HTTPS IPv6"
                Finding(key, reason, if (optional) "仅 IPv4、IPv6 未分配或服务不可用时均可能出现。" else "", !optional)
            }
            handler.post { accept(result, address) }
        }
    }

    private fun accept(row: Finding, ip: InetAddress? = null) {
        if (closed) return
        if (ip != null) addresses[row.key] = ip
        rows[row.key] = row
        if (rows.values.none { it == null }) finish()
    }

    private fun finish() {
        if (closed) return
        if (manager.activeNetwork != network) {
            close()
            done(null, emptyMap())
            return
        }
        val details = mutableMapOf<String, String>()
        addresses.forEach { (key, ip) -> details[key] = ip.hostAddress.orEmpty() }
        if (rtc != RtcCheck.SKIP) {
            val local = mutableMapOf<InetAddress, String>()
            for ((link, label) in ui.network.visibleLinks()) {
                manager.getLinkProperties(link)?.linkAddresses?.forEach { local[it.address] = label }
            }
            val exits = addresses.filterKeys { it.startsWith("HTTPS") }.values.toList()
            val incomplete = rows[rtcKey] == null || iceFailed
            rows[rtcKey] = if (rtc == RtcCheck.LOCAL) PrivacyFindings.localIce(candidates, local, hidden, incomplete)
                else PrivacyFindings.webRtc(candidates, local, exits, hidden, incomplete)
            candidates.forEachIndexed { i, ip -> details["ICE ${i + 1}"] = ip.hostAddress.orEmpty() }
            for ((key, ip) in addresses) {
                if (key.startsWith("HTTPS") && local.containsKey(ip))
                    rows[key] = Finding(key, "与本机地址一致", "${local[ip]} 的接口地址与该 HTTPS 出口相同。", true)
            }
        }
        val result = rows.map { (key, value) -> value ?: Finding(key, "等待超时", attention = true) }
        close()
        done(result, details)
    }

    fun close() {
        if (closed) return
        closed = true
        handler.removeCallbacksAndMessages(null)
        web?.close()
        web = null
        dns.forEach { it.cancel() }
        io.shutdownNow()
        for (call in calls) Thread { runCatching { call.disconnect() } }.start()
    }
}
