package cn.lin.wificalling

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Handler
import android.os.Looper
import org.json.JSONObject

/** Explicit, non-sticky session. No scheduled wake-ups or privilege probes while conditions stay the same. */
class SceneService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private val cm by lazy { getSystemService(ConnectivityManager::class.java) }
    private var rules = emptyList<SceneRule>()
    private val ownership = SceneOwnership()
    private var selected: SceneRule? = null
    private var selectedStatus = "等待规则匹配"
    private var working = false
    private var pending = false
    @Volatile private var restoring = false
    private var listening = false
    @Volatile private var stopped = false
    private val evaluate = Runnable { evaluateNow() }
    private val clock = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = schedule()
    }
    private val monitor = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = schedule()
        override fun onLost(network: Network) = schedule()
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) = schedule()
    }

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) {
            stopKeeping()
            return START_NOT_STICKY
        }
        if (active === this) return START_NOT_STICKY
        active = this
        getSystemService(NotificationManager::class.java).cancel(RESULT_ID)
        val requested = intent?.getStringArrayListExtra(SELECTED).orEmpty().toSet()
        rules = Scenes.read(this).filter { it.automatic && it.name in requested }
        if (rules.isEmpty()) {
            stopKeeping("未选中可用的自动场景。")
            return START_NOT_STICKY
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "自动场景", NotificationManager.IMPORTANCE_LOW))
        try {
            val location = rules.any { it.ssid.isNotEmpty() }
            val type = (if (location) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0) or
                (if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0)
            description = "正在核对所选的 ${rules.size} 个场景"
            startForeground(ID, notice(description), type)
            cm.registerDefaultNetworkCallback(monitor, main)
            registerReceiver(clock, IntentFilter().apply {
                if (rules.any { it.start != it.end || it.roaming || it.ssid.isNotEmpty() }) addAction(Intent.ACTION_TIME_TICK)
                addAction(Intent.ACTION_TIME_CHANGED)
                addAction(Intent.ACTION_TIMEZONE_CHANGED)
                addAction(Intent.ACTION_SCREEN_ON)
            }, RECEIVER_NOT_EXPORTED)
            listening = true
            changed?.invoke()
            schedule()
        } catch (_: RuntimeException) {
            stopKeeping("场景启动失败，请检查前台服务和定位授权。", alert = true)
        }
        return START_NOT_STICKY
    }

    private fun notice(text: String): Notification {
        val open = PendingIntent.getActivity(this, ID, Intent(this, MainActivity::class.java).setAction(OPEN),
            PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, ID, Intent(this, SceneService::class.java).setAction(STOP),
            PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_tune)
            .setContentTitle("Pixel 助手 · 自动场景").setContentText(text)
            .setVisibility(Notification.VISIBILITY_PRIVATE).setContentIntent(open)
            .addAction(Notification.Action.Builder(null, "暂停并保留", stop).build())
            .setOngoing(true).setOnlyAlertOnce(true).build()
    }

    private fun schedule() {
        if (stopped || restoring) return
        main.removeCallbacks(evaluate)
        main.postDelayed(evaluate, 3500)
    }

    private fun status(text: String) {
        if (description == text) return
        description = text
        getSystemService(NotificationManager::class.java).notify(ID, notice(text))
        changed?.invoke()
    }

    private fun evaluateNow() {
        if (stopped) return
        if (working) {
            pending = true
            return
        }
        val state = if (restoring) null else Scenes.observe(this, rules)
        if (!restoring && state == null) {
            status("等待网络或 Wi-Fi 名称，保留现状")
            return
        }
        val rule = if (state == null) null else rules.firstOrNull { it.matches(state) }
        if (rule == selected) {
            if (restoring) stopKeeping("已结束自动场景。")
            else status(selectedStatus)
            return
        }
        val restoreRequested = restoring
        val desired = rule?.targets.orEmpty()
        val title = rule?.name ?: "离开场景"
        working = true
        pending = false
        status("正在核对 · $title")
        MainActivity.commands.execute {
            if (stopped) return@execute
            fun checkCondition() {
                if (stopped) throw ConditionChanged()
                if (restoreRequested) return
                val actual = if (restoring) null else Scenes.observe(this, rules)
                if (actual == null || rules.firstOrNull { it.matches(actual) } != rule) throw ConditionChanged()
            }
            val attempt = runCatching {
                checkCondition()
                val data = proxyRequest(JSONObject().put("kind", "read"))
                val current = data.selections()
                val changes = ownership.plan(current, desired)
                checkCondition()
                val result = Scenes.run(this, title, data, changes, ::checkCondition)
                ownership.accepted(current, desired)
                result
            }
            main.post {
                if (stopped) return@post
                working = false
                if (attempt.isFailure) {
                    if (attempt.exceptionOrNull() is ConditionChanged) {
                        if (restoring) evaluateNow() else schedule()
                        return@post
                    }
                    val issue = attempt.exceptionOrNull()?.message.orEmpty()
                    val reason = when {
                        issue.contains("手动") || issue.contains("场景未完成") -> issue
                        issue.contains("来电或通话") -> "检测到通话，自动切换已暂停。请在通话后重新开启。"
                        else -> "自动切换未完成，已暂停。请核对授权、通话和网络操作记录。"
                    }
                    stopKeeping(reason, alert = true)
                    return@post
                }
                selected = rule
                if (WifiIpv6Service.mode(this) == WifiIpv6Mode.LINKED) WifiIpv6Service.refresh(this)
                val override = rule != null && rule.mode.isNotBlank() && attempt.getOrNull()?.optString("active") != rule.mode
                selectedStatus = when {
                    override -> "$title · 实际模式不同，请核对网络策略"
                    rule == null -> "已恢复原选择，等待匹配"
                    else -> "已匹配 · $title"
                }
                status(selectedStatus)
                if (restoring) {
                    if (selected == null) stopKeeping("已恢复进入场景前的选择。") else evaluateNow()
                } else if (pending) schedule()
            }
        }
    }

    private class ConditionChanged : Exception()

    private fun stopKeeping(reason: String = "场景已暂停，保留当前选择。", alert: Boolean = false) {
        if (stopped) return
        stopped = true
        if (active === this) active = null
        description = reason
        if (alert) sessionResult(RESULT_ID, CHANNEL, OPEN, R.drawable.ic_tune, "自动场景已暂停", reason)
        NetworkJournal.add(this, "自动场景", reason)
        changed?.invoke()
        stopSelf()
    }

    override fun onDestroy() {
        stopped = true
        if (active === this) {
            active = null
            description = "服务已结束，自动场景暂停。"
            changed?.invoke()
        }
        main.removeCallbacksAndMessages(null)
        if (listening) {
            cm.unregisterNetworkCallback(monitor)
            unregisterReceiver(clock)
        }
        super.onDestroy()
    }

    companion object {
        const val SELECTED = "selectedSceneNames"
        const val OPEN = "cn.lin.wificalling.OPEN_SCENES"
        private const val STOP = "cn.lin.wificalling.STOP_SCENES"
        private const val CHANNEL = "network-scenes"
        private const val ID = 40001
        private const val RESULT_ID = 40101
        private var active: SceneService? = null
        val running get() = active != null
        internal val selectedRules get() = active?.rules
        var description = "自动场景未开启"
            private set
        internal var changed: (() -> Unit)? = null

        fun pause() { active?.stopKeeping() }

        fun restore() {
            active?.let {
                it.restoring = true
                it.main.removeCallbacks(it.evaluate)
                it.evaluateNow()
            }
        }
    }
}
