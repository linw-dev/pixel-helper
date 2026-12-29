package cn.lin.wificalling

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import org.json.JSONObject
import java.io.Closeable
import java.util.concurrent.Executors

/** The only control verbs are start and stop. The VPN, routing rules and credentials stay untouched. */
private class FallbackSession(private val path: String) : Closeable {
    private var probe: BridgeSession? = null
    private var controller: BridgeSession? = null

    fun sample(): FallbackSample {
        val proxy = proxy("status", 0)
        val detector = probe ?: BridgeSession.googleVpn(path).also { probe = it }
        return FallbackSample(detector.request("inspect", 12), proxy)
    }

    fun proxy(kind: String, core: Long): JSONObject {
        val child = controller ?: BridgeSession.netProxyControl(path).also { controller = it }
        val command = JSONObject().put("kind", kind).put("core", core)
        return child.request(command.toString(), if (kind == "status") 10 else 60)
    }

    override fun close() {
        controller?.close()
        probe?.close()
        controller = null
        probe = null
    }
}

/** Network events wake the controller. Decisions use fresh system ownership and core identity. */
class VpnFallbackService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val session by lazy { FallbackSession(applicationInfo.sourceDir) }
    private val policy = VpnFallbackPolicy()
    private val tick = Runnable { inspect() }
    private var busy = false
    private var pending = false
    private var watching = false
    @Volatile private var closing = false
    @Volatile private var generation = 0
    private val observed = mutableMapOf<Network, Pair<Boolean, Boolean>>()
    private val callbacks = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            val now = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) to
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_SUSPENDED)
            if (observed.put(network, now) != now) networkChanged()
        }

        override fun onLost(network: Network) {
            observed.remove(network)
            networkChanged()
        }
    }

    override fun onBind(intent: Intent?) = null

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Google VPN 自动兜底", NotificationManager.IMPORTANCE_LOW))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == PAUSE) {
            pause(this)
            stopSelf()
            return START_NOT_STICKY
        }
        // This service is not exported. An external launch of the activity can only open the page.
        if (intent?.action == ENABLE && !enabled(this)) {
            prefs(this).edit().putBoolean("enabled", true).remove("core").putInt("bootCount",
                Settings.Global.getInt(contentResolver, Settings.Global.BOOT_COUNT, -1)).apply()
            NetworkJournal.add(this, TITLE, "已开启。Google VPN 断开 15 秒后启用兜底，恢复 10 秒后退出。")
        }
        if (!enabled(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (!watching) {
            running = true
            startForeground(ID, notification("正在核对 Google VPN 与 NetProxy…"))
            getSystemService(NotificationManager::class.java).cancel(RESULT)
            publish(FallbackReading(reason = "正在核对 Google VPN 与 NetProxy…"))
            val request = NetworkRequest.Builder()
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build()
            try {
                getSystemService(ConnectivityManager::class.java).registerNetworkCallback(request, callbacks, main)
                watching = true
            } catch (_: RuntimeException) {
                suspendControl("无法监听网络变化，请检查系统权限。")
                return START_NOT_STICKY
            }
        }
        schedule(300)
        return START_STICKY
    }

    private fun networkChanged() {
        generation++
        policy.reset()
        schedule(800)
    }

    private fun schedule(delay: Long) {
        main.removeCallbacks(tick)
        if (!closing && enabled(this)) main.postDelayed(tick, delay)
    }

    private fun inspect() {
        if (closing || !enabled(this)) return
        if (busy) {
            pending = true
            return
        }
        busy = true
        val version = generation
        worker.execute {
            val sample = try {
                session.sample().also { it.network.put("allowAirplaneWifi", airplaneWifi(this)) }
            } catch (_: Exception) {
                session.close()
                null
            }
            main.post {
                if (closing || !enabled(this)) return@post
                busy = false
                if (version != generation) {
                    pending = false
                    schedule(500)
                    return@post
                }
                if (sample == null) {
                    policy.reset()
                    show(FallbackReading(reason = "未能读取状态，请检查助手的直接 Root 授权。", warning = true))
                    schedule(30_000)
                    return@post
                }
                val owner = prefs(this).getLong("core", 0)
                val decision = policy.decide(sample, owner, SystemClock.elapsedRealtime())
                show(sample.display(decision.reason, decision.warn))
                when (decision.action) {
                    VpnFallbackPolicy.Action.PAUSE -> suspendControl(decision.reason)
                    VpnFallbackPolicy.Action.WAIT -> schedule(if (pending) 500 else decision.nextMs)
                    else -> change(decision.action == VpnFallbackPolicy.Action.START, owner, version, sample)
                }
                pending = false
            }
        }
    }

    private fun change(start: Boolean, owner: Long, version: Int, sample: FallbackSample) {
        busy = true
        worker.execute {
            val result = try {
                if (closing || version != generation || !enabled(this) ||
                    (start && sample.network.optBoolean("airplaneWifi") && !airplaneWifi(this))) null
                else session.proxy(if (start) "start" else "stop", owner)
            } catch (_: Exception) { JSONObject().put("problem", "未能确认启停结果，请在 NetProxy 核对。") }
            main.post {
                busy = false
                if (closing || !enabled(this)) return@post
                if (result == null) {
                    schedule(500)
                    return@post
                }
                val core = result.optLong("core", -1)
                val ok = if (start) result.optBoolean("owned") && core > 0 && result.optString("state") == "ready"
                    else result.optString("state") == "stopped" && core == 0L
                if (!ok || result.has("problem")) {
                    suspendControl(result.optString("problem", "代理已变化，保留当前状态。"))
                    return@post
                }
                prefs(this).edit().putLong("core", core).apply()
                val detail = if (start) "Google VPN 未连接，已启动 NetProxy 兜底。"
                    else "Google VPN 已恢复，已停止助手启动的 NetProxy。"
                NetworkJournal.add(this, TITLE, detail)
                show(FallbackSample(sample.network, result).display(detail))
                schedule(1_000)
            }
        }
    }

    private fun suspendControl(reason: String) {
        disable(this, reason, true)
        sessionResult(RESULT, CHANNEL, OPEN, R.drawable.ic_shield, "Google VPN 兜底已暂停", reason)
        stopSelf()
    }

    private fun show(value: FallbackReading) {
        val changed = value.reason != reading.reason
        publish(value)
        if (changed) startForeground(ID, notification(value.reason))
    }

    private fun notification(message: String): Notification {
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val open = PendingIntent.getActivity(this, ID, Intent(this, MainActivity::class.java).setAction(OPEN), flags)
        val pause = PendingIntent.getService(this, ID, Intent(this, VpnFallbackService::class.java).setAction(PAUSE), flags)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_shield).setContentTitle(TITLE).setContentText(message)
            .setStyle(Notification.BigTextStyle().bigText(message)).setContentIntent(open)
            .setVisibility(Notification.VISIBILITY_PRIVATE).setOnlyAlertOnce(true).setOngoing(true)
            .addAction(Notification.Action.Builder(null, "暂停兜底", pause).build()).build()
    }

    override fun onDestroy() {
        closing = true
        running = false
        main.removeCallbacksAndMessages(null)
        if (watching) getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(callbacks)
        worker.execute { session.close() }
        worker.shutdown()
        if (enabled(this)) publish(reading.copy(reason = "后台已停止，请刷新以恢复检查。", warning = true))
        super.onDestroy()
    }

    companion object {
        const val OPEN = "cn.lin.wificalling.OPEN_VPN_FALLBACK"
        private const val ENABLE = "cn.lin.wificalling.ENABLE_VPN_FALLBACK"
        private const val PAUSE = "cn.lin.wificalling.PAUSE_VPN_FALLBACK"
        private const val CHANNEL = "google-vpn-fallback"
        private const val TITLE = "Google VPN 自动兜底"
        private const val ID = 20009
        private const val RESULT = 30009
        private var refreshing = false
        internal val listeners = mutableSetOf<() -> Unit>()
        internal var running = false
            private set
        internal var reading = FallbackReading()
            private set

        private fun publish(value: FallbackReading) {
            reading = value
            listeners.toList().forEach { it() }
        }

        private fun prefs(context: Context) = context.getSharedPreferences(CHANNEL, Context.MODE_PRIVATE)
        fun enabled(context: Context) = prefs(context).getBoolean("enabled", false)
        fun boot(context: Context) = prefs(context).getBoolean("boot", true)
        fun airplaneWifi(context: Context) = prefs(context).getBoolean("airplaneWifi", false)
        fun setAirplaneWifi(context: Context, allow: Boolean) {
            prefs(context).edit().putBoolean("airplaneWifi", allow).apply()
            if (enabled(context)) launch(context, false)
        }
        fun setBoot(context: Context, start: Boolean) = prefs(context).edit().putBoolean("boot", start).apply()

        fun resume(context: Context, reboot: Boolean = false) {
            if (!enabled(context) || running) return
            val count = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1)
            val settings = prefs(context)
            if (settings.getInt("bootCount", -1) != count || (count == -1 && reboot)) {
                settings.edit().remove("core").putInt("bootCount", count).apply()
                if (!boot(context)) {
                    disable(context, "已按设置在重启后暂停兜底。", false)
                    return
                }
            }
            launch(context, false)
        }

        private fun launch(context: Context, explicit: Boolean) {
            try {
                context.startForegroundService(Intent(context, VpnFallbackService::class.java)
                    .apply { if (explicit) action = ENABLE })
            } catch (_: RuntimeException) {
                publish(reading.copy(reason = "系统未允许启动后台服务，请在前台重试。", warning = true))
            }
        }

        fun enable(context: Context) {
            launch(context, true)
        }

        private fun disable(context: Context, reason: String, warn: Boolean) {
            prefs(context).edit().putBoolean("enabled", false).remove("core").apply()
            NetworkJournal.add(context, TITLE, reason)
            publish(reading.copy(reason = reason, warning = warn))
        }

        fun pause(context: Context) {
            if (enabled(context)) disable(context, "已暂停自动兜底，保留当前网络连接。", false)
            context.stopService(Intent(context, VpnFallbackService::class.java))
        }

        fun refresh(context: Context) {
            if (enabled(context)) return launch(context, false)
            if (refreshing) return
            refreshing = true
            publish(FallbackReading(reason = "正在读取本机状态…"))
            val app = context.applicationContext
            Thread({
                val result = runCatching {
                    FallbackSession(app.applicationInfo.sourceDir).use { it.sample().display("仅读取状态，未开启自动兜底。") }
                }.getOrElse { FallbackReading(reason = "请检查助手的直接 Root 授权。", warning = true) }
                Handler(Looper.getMainLooper()).post {
                    refreshing = false
                    if (!enabled(app)) publish(result)
                }
            }, "vpn-fallback-read").start()
        }
    }
}
