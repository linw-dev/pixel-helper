package cn.lin.wificalling

import android.content.Intent
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import org.json.JSONObject
import kotlin.math.cos
import kotlin.math.roundToInt

internal fun WatchService.openWatchInput(config: WatchConfig, intent: Intent): WatchInput =
    if (config.networkOnly) NetworkInput else SignalInput(this, config, intent)

private class SignalInput(service: WatchService, config: WatchConfig, intent: Intent) : WatchInput {
    private val apk = service.applicationInfo.sourceDir
    private val initial = JSONObject().put("sim", intent.getStringExtra("sim")).put("radio", config.radio).toString()
    private var child: BridgeSession? = null
    private val manager = if (config.grid) service.getSystemService(LocationManager::class.java) else null
    private var stopped = false
    @Volatile override var grid: Pair<Long, GridPoint>? = null
        private set
    private var origin: Location? = null
    private val location = LocationListener { next ->
        if (stopped || !next.hasAccuracy() || next.accuracy > 60) return@LocationListener
        val base = origin ?: next.also { origin = it }
        val dx = ((next.longitude - base.longitude + 540) % 360 - 180) * cos(Math.toRadians(base.latitude))
        val dy = next.latitude - base.latitude
        grid = next.elapsedRealtimeMillis to GridPoint((dx * 111320 / 60).roundToInt(), (dy * 111320 / 60).roundToInt())
    }

    init {
        manager?.requestLocationUpdates(LocationManager.FUSED_PROVIDER, config.interval * 1000L, 0f, service.mainExecutor, location)
    }

    override fun read(first: Boolean): JSONObject? {
        val pipe = child ?: BridgeSession.watch(apk).also { child = it }
        val reading = pipe.request(if (first) initial else "READ", 20)
        if (reading.optBoolean("changed")) return null
        check(!reading.has("error"))
        return reading
    }

    override fun stop() {
        stopped = true
        manager?.removeUpdates(location)
        grid = null
        origin = null
    }

    override fun close() {
        child?.close()
    }
}
