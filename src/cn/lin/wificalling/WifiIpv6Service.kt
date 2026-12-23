package cn.lin.wificalling

import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Handler
import android.os.Looper
import java.util.concurrent.Executors

/** The requested mode is durable. The actual value is only published after a fresh kernel read. */
class WifiIpv6Service : Service() {
    data class Reading(
        val reason: String = "",
        val enabled: Boolean? = null,
        val warning: Boolean = false,
        val paused: Boolean = false,
        val checking: Boolean = false
    ) {
        val waitingForWifi get() = enabled == null && !warning && !checking && reason.isNotEmpty()
        val text get() = when (enabled) {
            true -> "$reason · Wi-Fi IPv6 已开启"
            false -> "$reason · Wi-Fi IPv6 已关闭"
            null -> if (checking || warning || reason.isEmpty()) reason else "$reason · 等待 Wi-Fi 接口"
        }
    }

    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var session: BridgeSession? = null // Worker only. Preserve the same interface baseline across switches.
    private var active: WifiIpv6Mode? = null
    private var guard = false
    private var generation = 0
    private var stopping = false
    private var inFlight = false
    private var pendingSync = false
    private val poll = Runnable { sync() }
    private val wifi = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = onWifiChanged()
        override fun onLinkPropertiesChanged(network: Network, link: LinkProperties) = onWifiChanged()
        override fun onLost(network: Network) = onWifiChanged()
    }

    override fun onBind(intent: Intent?) = null

    override fun onCreate() {
        super.onCreate()
        running = true
        WifiNotifications.prepare(this)
        val request = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build()
        getSystemService(ConnectivityManager::class.java).registerNetworkCallback(request, wifi, main)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val requested = mode(this)
        WifiNotifications.clear(this)
        if (requested == WifiIpv6Mode.SYSTEM && active == null) {
            stopSelfResult(startId)
            return START_NOT_STICKY
        }
        val changed = requested != active || guard != protect(this)
        active = requested
        guard = protect(this)
        generation = startId
        if (changed || intent?.action == REFRESH) {
            val message = if (requested == WifiIpv6Mode.SYSTEM) "正在恢复网卡原值…" else "正在核对 Wi-Fi IPv6…"
            publish(Reading(message, checking = true))
        }
        sync()
        return if (requested == WifiIpv6Mode.SYSTEM) START_NOT_STICKY else START_STICKY
    }

    private fun onWifiChanged() {
        if (stopping || active == null || active == WifiIpv6Mode.SYSTEM) return
        // Merge the ordered availability and link callbacks without delaying a reconnect.
        main.removeCallbacks(poll)
        main.post(poll)
    }

    private fun sync() {
        main.removeCallbacks(poll)
        val requested = active ?: return
        if (stopping) return
        if (inFlight) {
            pendingSync = true
            return
        }
        val startId = generation
        val command = if (requested == WifiIpv6Mode.LINKED && guard) "LINKED_GUARD" else requested.name
        inFlight = true
        pendingSync = false
        worker.execute {
            val result = try {
                val pipe = session ?: BridgeSession.wifi(applicationInfo.sourceDir).also { session = it }
                val response = pipe.request(command, 20)
                if (requested == WifiIpv6Mode.SYSTEM) closeSession()
                Reading(response.getString("reason"), response.opt("enabled") as? Boolean, response.optBoolean("warning"))
            } catch (_: Exception) {
                closeSession()
                val failure = if (requested == WifiIpv6Mode.SYSTEM) "未能确认原值，请检查网卡和 Root 权限。"
                    else "控制已暂停，已保留所选模式。请检查直接 Root 授权后重试。"
                Reading(failure, warning = true, paused = true)
            }
            main.post {
                if (stopping) return@post
                inFlight = false
                if (generation != startId) {
                    sync()
                    return@post
                }
                if (mode(this) != requested) return@post
                if (requested == WifiIpv6Mode.SYSTEM || result.paused) {
                    update(this, result)
                    if (result.paused) WifiNotifications.paused(this, result)
                    active = null
                    stopSelfResult(startId)
                    return@post
                }
                if (result != reading) publish(result)
                val delay = when {
                    pendingSync -> 200L
                    requested == WifiIpv6Mode.LINKED || result.warning -> 4_000L
                    else -> 15_000L
                }
                main.removeCallbacks(poll)
                main.postDelayed(poll, delay)
            }
        }
    }

    private fun publish(result: Reading) {
        startForeground(WifiNotifications.FOREGROUND, WifiNotifications.status(this, result))
        update(this, result)
    }

    private fun closeSession() {
        session?.close()
        session = null
    }

    override fun onDestroy() {
        stopping = true
        running = false
        getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(wifi)
        main.removeCallbacksAndMessages(null)
        worker.execute { closeSession() }
        worker.shutdown()
        if (active != null && mode(this) != WifiIpv6Mode.SYSTEM)
            update(this, Reading("后台控制已停止，等待重新连接。", warning = true))
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "netproxy-wifi"
        private const val REFRESH = "cn.lin.wificalling.REFRESH_WIFI"
        private var running = false
        var reading = Reading()
            private set
        var changedAt = 0L
            private set
        val wifiEnabled get() = reading.enabled
        internal val listeners = mutableSetOf<() -> Unit>()

        private fun update(context: Context, value: Reading) {
            reading = value
            changedAt = System.currentTimeMillis()
            listeners.forEach { it() }
            NetworkWidget.refresh(context)
        }

        private fun prefs(context: Context) = context.getSharedPreferences(CHANNEL, Context.MODE_PRIVATE)

        fun mode(context: Context): WifiIpv6Mode {
            val settings = prefs(context)
            if (settings.getBoolean("enabled", false)) return WifiIpv6Mode.LINKED
            if (!settings.contains("manual")) return WifiIpv6Mode.SYSTEM
            return if (settings.getBoolean("manual", false)) WifiIpv6Mode.ON else WifiIpv6Mode.OFF
        }

        fun protect(context: Context) = prefs(context).getBoolean("protectOnUnknown", false)

        fun setProtection(context: Context, enabled: Boolean) {
            prefs(context).edit().putBoolean("protectOnUnknown", enabled).apply()
            if (mode(context) == WifiIpv6Mode.LINKED) refresh(context)
        }

        fun systemReading(context: Context, enabled: Boolean?, failed: Boolean = false) {
            if (mode(context) != WifiIpv6Mode.SYSTEM || running) return
            if (failed) update(context, Reading("读取失败，请检查直接 Root 授权。", warning = true))
            else {
                if (reading.paused) WifiNotifications.clear(context)
                update(context, Reading("跟随系统", enabled))
            }
        }

        fun resume(context: Context) {
            if (!running && !reading.paused && mode(context) != WifiIpv6Mode.SYSTEM) refresh(context)
        }

        fun refresh(context: Context) {
            val intent = Intent(context, WifiIpv6Service::class.java).setAction(REFRESH)
            val system = mode(context) == WifiIpv6Mode.SYSTEM
            if (system && !running) {
                WifiNotifications.clear(context)
                update(context, if (reading.paused) Reading("未能确认原值，请重新读取网卡。", warning = true) else Reading())
                return
            }
            try {
                if (system) context.startService(intent) else context.startForegroundService(intent)
            } catch (_: RuntimeException) {
                val paused = Reading("后台服务无法启动，请打开应用并检查运行权限。", warning = true, paused = true)
                update(context, paused)
                WifiNotifications.paused(context, paused)
            }
        }

        fun setMode(context: Context, requested: WifiIpv6Mode) {
            val edit = prefs(context).edit().putBoolean("enabled", requested == WifiIpv6Mode.LINKED)
            if (requested == WifiIpv6Mode.ON || requested == WifiIpv6Mode.OFF)
                edit.putBoolean("manual", requested == WifiIpv6Mode.ON)
            else edit.remove("manual")
            edit.apply()
            refresh(context)
        }
    }
}
