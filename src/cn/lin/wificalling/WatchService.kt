package cn.lin.wificalling

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import org.json.JSONObject
import java.util.concurrent.Executors

/** The recorder build supplies only NetworkInput. SIM and location access live in the full app. */
internal interface WatchInput {
    fun read(first: Boolean): JSONObject?
    val grid: Pair<Long, GridPoint>? get() = null
    fun stop() {}
    fun close() {}
}

internal object NetworkInput : WatchInput {
    override fun read(first: Boolean) = JSONObject()
}

/** Bounded user-started foreground observation. No wake lock or boot receiver. */
class WatchService : Service() {
    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val archive by lazy { WatchArchive(this) }
    private var input: WatchInput = NetworkInput
    private var changeListener: ConnectivityManager.NetworkCallback? = null
    private var started = 0L
    private lateinit var config: WatchConfig
    private var count = 0
    private var latest: WatchPoint? = null
    private var lastUpdate = -1L
    private var markCount = 0
    private var lastMark = 0L
    private var pendingWrites = 0
    private var writeFailed = false
    @Volatile private var stopped = false
    private val poll = Runnable { capture() }

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null || intent.action == STOP || intent.action == MARK) {
            // A delayed notification action must never start or control a different recording.
            if (running !== this) stopSelf(startId)
            else if (intent == null || intent.identifier == config.at.toString()) {
                if (intent?.action == MARK) markNow() else finish(R.string.watch_ended)
            }
            return START_NOT_STICKY
        }
        if (running != null) return START_NOT_STICKY
        config = WatchConfig.parse(JSONObject(intent.getStringExtra("config")!!))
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
            message = if (config.networkOnly) R.string.watch_read_network else R.string.watch_connect_sim
            startForeground(ID, notice(), type)
            input = openWatchInput(config, intent)
        } catch (_: RuntimeException) {
            finish(if (config.grid) R.string.watch_failed_grid else R.string.watch_failed, notify = true)
            return START_NOT_STICKY
        }
        updates?.invoke()
        capture()
        return START_NOT_STICKY
    }

    private fun notice(): Notification {
        val open = PendingIntent.getActivity(this, ID, Intent(this, MainActivity::class.java).setAction(OPEN),
            PendingIntent.FLAG_IMMUTABLE)
        fun action(name: String, title: Int): Notification.Action {
            val intent = Intent(this, WatchService::class.java).setAction(name).setIdentifier(config.at.toString())
            val pending = PendingIntent.getService(this, ID, intent, PendingIntent.FLAG_IMMUTABLE)
            return Notification.Action.Builder(null, getString(title), pending).build()
        }
        val title = if (markCount == 0) getString(R.string.watch_title) else getString(R.string.watch_mark_saved, markCount)
        val notice = Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_pulse)
            .setContentTitle("${watchText.label(config)} · $title").setContentText(summary(this))
            .setWhen(System.currentTimeMillis() - (SystemClock.elapsedRealtime() - started))
            .setShowWhen(true).setUsesChronometer(true)
            .setVisibility(Notification.VISIBILITY_PRIVATE).setContentIntent(open)
            .setOnlyAlertOnce(true).setOngoing(true)
            .addAction(action(STOP, R.string.watch_stop))
        if (latest != null) notice.addAction(action(MARK, R.string.watch_mark))
        return notice.build()
    }

    private fun markNow() {
        val elapsed = SystemClock.elapsedRealtime() - started
        if (stopped || latest == null || elapsed >= config.minutes * 60_000L) return
        saveExtra(JSONObject().put("marked_ms", elapsed)) {
            lastMark = elapsed
            markCount++
            getSystemService(NotificationManager::class.java).notify(ID, notice())
            updates?.invoke()
        }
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

    // Subscribe only after the first scheduled reading has created the archive.
    private fun listenForChanges(first: WatchPoint) {
        val changes = NetworkUpdates(first)
        val listener = object : ConnectivityManager.NetworkCallback() {
            private var current: Network? = null
            private var status: Pair<String, Connection>? = null
            private var blocked: Boolean? = null

            override fun onAvailable(network: Network) {
                current = network
                status = null
                blocked = null
            }

            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                if (network != current) return
                status = caps.transportKind.label to caps.validationState
                report()
            }

            override fun onBlockedStatusChanged(network: Network, blocked: Boolean) {
                if (network != current) return
                this.blocked = blocked
                report()
            }

            // The first capabilities callback precedes the app-specific blocked status.
            private fun report() {
                when (blocked) {
                    true -> record("未知", Connection.BLOCKED)
                    false -> status?.let { record(it.first, it.second) }
                    null -> return
                }
            }

            override fun onLost(network: Network) {
                if (network != current) return
                current = null
                record("无默认网络", Connection.OFFLINE)
            }

            private fun record(route: String, state: Connection) {
                val elapsed = SystemClock.elapsedRealtime() - started
                if (stopped || elapsed >= config.minutes * 60_000L) return
                val update = changes.receive(elapsed, route, state) ?: return
                saveExtra(update.json())
                if (changes.full) stopListening()
            }
        }
        try {
            getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(listener, main)
            changeListener = listener
        } catch (_: RuntimeException) {
            saveExtra(JSONObject().put("changesUnavailable", true))
        }
    }

    private fun saveExtra(row: JSONObject, saved: (() -> Unit)? = null) {
        pendingWrites++
        io.execute {
            val result = runCatching { archive.append(config, row) }
            main.post {
                pendingWrites--
                if (result.isFailure) {
                    writeFailed = true
                    finish(R.string.watch_interrupted, notify = true)
                } else if (!stopped) saved?.invoke()
            }
        }
    }

    private fun stopListening() {
        val listener = changeListener ?: return
        changeListener = null
        getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(listener)
    }

    private fun capture() {
        if (stopped) return
        val begin = SystemClock.elapsedRealtime()
        val deadline = started + config.minutes * 60_000L
        // Close the last interval with a local sample. Never start a SIM query after the deadline.
        if (begin >= deadline && (!config.networkOnly || begin - deadline >= config.interval * 1000L)) {
            finish(R.string.watch_deadline, notify = true)
            return
        }
        val first = count == 0
        io.execute {
            val outcome = runCatching {
                val json = input.read(first) ?: return@runCatching null
                recordNetwork(json)
                val now = SystemClock.elapsedRealtime()
                json.put("ms", now - started)
                val fix = input.grid
                if (config.grid && fix != null && now - fix.first in 0..30000L)
                    json.put("x", fix.second.east).put("y", fix.second.north)
                val point = WatchPoint(json)
                if (!stopped) {
                    if (first) archive.start(config, json, keptWatch)
                    else archive.append(config, json)
                }
                point
            }
            main.post {
                if (stopped) return@post
                val point = outcome.getOrNull()
                if (point == null) {
                    finish(when {
                        config.networkOnly -> R.string.watch_interrupted
                        outcome.isFailure -> R.string.watch_interrupted_root
                        else -> R.string.watch_sim_changed
                    }, notify = true)
                    return@post
                }
                count++
                if (first) recorded = config
                if (started + point.elapsed >= deadline) {
                    finish(R.string.watch_deadline, notify = true)
                    return@post
                }
                if (first && config.networkOnly && config.changes) listenForChanges(point)
                latest = point
                if (point.elapsed / 60_000 != lastUpdate) {
                    lastUpdate = point.elapsed / 60_000
                    getSystemService(NotificationManager::class.java).notify(ID, notice())
                }
                updates?.invoke()
                main.postDelayed(poll, config.nextDelay(SystemClock.elapsedRealtime() - started))
            }
        }
    }

    private fun finish(reason: Int, notify: Boolean = false) {
        if (stopped) return
        stopped = true
        input.stop()
        latest = null
        message = reason
        fun complete() {
            if (writeFailed) message = R.string.watch_interrupted
            if (notify || writeFailed) sessionResult(RESULT_ID, CHANNEL, OPEN, R.drawable.ic_pulse,
                getString(R.string.watch_finished), getString(message), recorded?.at)
            stopSelf()
        }
        // A mark or callback accepted just before Stop must be readable with the result.
        if (pendingWrites > 0) io.execute { main.post { complete() } } else complete()
    }

    override fun onDestroy() {
        if (!stopped) {
            message = R.string.watch_system_stop
            input.stop()
        }
        stopped = true
        stopListening()
        main.removeCallbacksAndMessages(null)
        io.execute { input.close() }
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
        private const val MARK = "cn.lin.wificalling.MARK_WATCH"
        private const val CHANNEL = "registration-observation"
        private const val ID = 40002
        private const val RESULT_ID = 40102
        private var running: WatchService? = null
        internal val timerBase get() = checkNotNull(running).started
        internal var current: WatchConfig? = null
            private set
        internal var recorded: WatchConfig? = null
        private var message = R.string.watch_idle

        // Android may recreate the activity in another language while this process stays alive.
        internal fun summary(context: Context): String {
            val service = running
            val point = service?.latest ?: return context.getString(message)
            val words = context.watchText
            val status = if (service.config.networkOnly) words.caption(point) else words.voice(point)
            return context.getString(R.string.watch_live, words.time(point.elapsed), service.count, status)
        }

        internal var updates: (() -> Unit)? = null
        internal fun markSummary(context: Context): String? {
            val service = running ?: return null
            if (service.markCount == 0) return null
            return context.getString(R.string.watch_marked, service.markCount, elapsedStamp(service.lastMark))
        }
        fun mark() { running?.markNow() }
        fun stop() { running?.finish(R.string.watch_ended) }
    }
}
