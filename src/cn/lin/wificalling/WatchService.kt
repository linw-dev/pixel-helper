package cn.lin.wificalling

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.ConnectivityManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import org.json.JSONObject
import java.util.concurrent.Executors
import kotlin.math.cos
import kotlin.math.roundToInt

/** Bounded user-started foreground observation. No wake lock or boot receiver. */
class WatchService : Service() {
    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val archive by lazy { WatchArchive(this) }
    private var child: BridgeSession? = null
    private var started = 0L
    private lateinit var config: WatchConfig
    private var initial = ""
    private var count = 0
    private var lastUpdate = -1L
    @Volatile private var stopped = false
    @Volatile private var grid: Pair<Long, GridPoint>? = null
    private var origin: Location? = null
    private val location = LocationListener { next ->
        if (stopped || !next.hasAccuracy() || next.accuracy > 60) return@LocationListener
        val base = origin ?: next.also { origin = it }
        val dx = ((next.longitude - base.longitude + 540) % 360 - 180) * cos(Math.toRadians(base.latitude))
        val dy = next.latitude - base.latitude
        grid = next.elapsedRealtimeMillis to GridPoint((dx * 111320 / 60).roundToInt(), (dy * 111320 / 60).roundToInt())
    }
    private val poll = Runnable { capture() }

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null || intent.action == STOP) {
            finish(getString(R.string.watch_ended))
            return START_NOT_STICKY
        }
        if (running != null) return START_NOT_STICKY
        config = WatchConfig.parse(JSONObject(intent.getStringExtra("config")!!))
        if (!config.networkOnly) initial = JSONObject().put("sim", intent.getStringExtra("sim")).put("radio", config.radio).toString()
        running = this
        current = config
        recorded = null
        started = SystemClock.elapsedRealtime()
        val notificationManager = getSystemService(NotificationManager::class.java)
        notificationManager.cancel(RESULT_ID)
        notificationManager.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.watch_title), NotificationManager.IMPORTANCE_LOW))
        try {
            val type = (if (config.grid) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0) or
                (if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0)
            summary = if (config.networkOnly) getString(R.string.watch_read_network) else getString(R.string.watch_connect_sim)
            startForeground(ID, notice(summary), type)
            if (config.grid) getSystemService(LocationManager::class.java).requestLocationUpdates(
                LocationManager.FUSED_PROVIDER, config.interval * 1000L, 0f, mainExecutor, location)
        } catch (_: RuntimeException) {
            finish(if (config.grid) getString(R.string.watch_failed_grid) else getString(R.string.watch_failed), notify = true)
            return START_NOT_STICKY
        }
        updates?.invoke()
        capture()
        return START_NOT_STICKY
    }

    private fun notice(text: String): Notification {
        val open = PendingIntent.getActivity(this, ID, Intent(this, MainActivity::class.java).setAction(OPEN),
            PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, ID, Intent(this, WatchService::class.java).setAction(STOP),
            PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_pulse)
            .setContentTitle("${watchText.label(config)} · ${getString(R.string.watch_title)}").setContentText(text)
            .setVisibility(Notification.VISIBILITY_PRIVATE).setContentIntent(open)
            .addAction(Notification.Action.Builder(null, getString(R.string.watch_stop), stop).build())
            .setOnlyAlertOnce(true).setOngoing(true).build()
    }

    private fun recordNetwork(json: JSONObject) {
        val cm = getSystemService(ConnectivityManager::class.java)
        val active = cm.activeNetwork
        val caps = active?.let { cm.getNetworkCapabilities(it) }
        // The route can disappear between the two calls. Don't report a handoff as an outage.
        json.put("network", if (active == null) "无默认网络" else caps?.transportKind?.label ?: "未知")
        if (config.networkOnly) {
            val state = if (active == null) Connection.OFFLINE else caps?.validationState ?: Connection.PENDING
            json.put("validation", state.name)
        }
    }

    private fun capture() {
        if (stopped) return
        val begin = SystemClock.elapsedRealtime()
        val deadline = started + config.minutes * 60_000L
        // Close the last interval with a local sample. Never start a SIM query after the deadline.
        if (begin >= deadline && (!config.networkOnly || begin - deadline >= config.interval * 1000L)) {
            finish(getString(R.string.watch_deadline), notify = true)
            return
        }
        val first = count == 0
        io.execute {
            val outcome = runCatching {
                val json = if (config.networkOnly) JSONObject() else {
                    val pipe = child ?: BridgeSession.watch(applicationInfo.sourceDir).also { child = it }
                    val reading = pipe.request(if (first) initial else "READ", 20)
                    if (reading.optBoolean("changed")) return@runCatching null
                    check(!reading.has("error"))
                    reading
                }
                recordNetwork(json)
                val now = SystemClock.elapsedRealtime()
                json.put("ms", now - started)
                val fix = grid
                if (config.grid && fix != null && now - fix.first in 0..30000L)
                    json.put("x", fix.second.east).put("y", fix.second.north)
                val point = WatchPoint(json)
                if (!stopped) {
                    if (first) archive.start(config)
                    archive.append(config, json)
                }
                point
            }
            main.post {
                if (stopped) return@post
                val point = outcome.getOrNull()
                if (point == null) {
                    finish(when {
                        config.networkOnly -> getString(R.string.watch_interrupted)
                        outcome.isFailure -> getString(R.string.watch_interrupted_root)
                        else -> getString(R.string.watch_sim_changed)
                    }, notify = true)
                    return@post
                }
                count++
                if (first) recorded = config
                if (started + point.elapsed >= deadline) {
                    finish(getString(R.string.watch_deadline), notify = true)
                    return@post
                }
                val status = if (config.networkOnly) watchText.caption(point) else watchText.voice(point)
                summary = getString(R.string.watch_live, watchText.time(point.elapsed), count, status)
                if (point.elapsed / 60_000 != lastUpdate) {
                    lastUpdate = point.elapsed / 60_000
                    getSystemService(NotificationManager::class.java).notify(ID, notice(summary))
                }
                updates?.invoke()
                main.postDelayed(poll, config.nextDelay(SystemClock.elapsedRealtime() - started))
            }
        }
    }

    private fun finish(reason: String, notify: Boolean = false) {
        if (stopped) return
        stopped = true
        summary = reason
        if (notify) sessionResult(RESULT_ID, CHANNEL, OPEN, R.drawable.ic_pulse, getString(R.string.watch_finished), reason)
        stopSelf()
    }

    override fun onDestroy() {
        if (!stopped) summary = getString(R.string.watch_system_stop)
        stopped = true
        if (::config.isInitialized && config.grid) getSystemService(LocationManager::class.java).removeUpdates(location)
        grid = null
        origin = null
        main.removeCallbacksAndMessages(null)
        io.execute { child?.close() }
        io.shutdown()
        if (running === this) {
            running = null
            current = null
            updates?.invoke()
        }
        super.onDestroy()
    }

    companion object {
        const val OPEN = "cn.lin.wificalling.OPEN_WATCH"
        private const val STOP = "cn.lin.wificalling.STOP_WATCH"
        private const val CHANNEL = "registration-observation"
        private const val ID = 40002
        private const val RESULT_ID = 40102
        private var running: WatchService? = null
        internal var current: WatchConfig? = null
            private set
        internal var recorded: WatchConfig? = null
        var summary = ""
            private set
        internal var updates: (() -> Unit)? = null
        fun stop() { running?.run { finish(getString(R.string.watch_ended)) } }
    }
}
