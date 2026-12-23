package cn.lin.wificalling

import android.os.SystemClock
import android.telephony.CellInfo
import android.telephony.PhysicalChannelConfig
import android.telephony.SignalStrength
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit

/** Read-only subscription-scoped physical channels and aggregate service signal. */
object SignalSnapshot {
    private const val CHANNEL_SOURCE = "physicalChannelConfig"
    private const val SIGNAL_SOURCE = "signalStrength"

    @JvmStatic
    @Throws(Exception::class)
    fun append(result: JSONObject, phone: RootBridge.Service, subId: Int) {
        val statuses = result.getJSONObject("readStatus")
        val physical = JSONArray()
        val signals = JSONArray()
        result.put("physicalChannels", physical).put("serviceSignals", signals)
        val candidates = ArrayList<PhysicalChannelMatch.Channel>()
        try {
            val configs = readChannels(subId)
            for (config in configs) {
                val rat = networkType(config.networkType)
                val band = config.band
                physical.put(JSONObject().put("subId", subId).put("rat", rat)
                    .put("source", CHANNEL_SOURCE).put("band", positive(band))
                    .put("channel", known(config.downlinkChannelNumber))
                    .put("uplinkChannel", if (config.uplinkFrequencyKhz < 0 && config.cellBandwidthUplinkKhz <= 0)
                        JSONObject.NULL else known(config.uplinkChannelNumber))
                    .put("pci", known(config.physicalCellId))
                    .put("bandwidthDownlinkKhz", positive(config.cellBandwidthDownlinkKhz))
                    .put("bandwidthUplinkKhz", positive(config.cellBandwidthUplinkKhz))
                    .put("downlinkFrequencyKhz", positive(config.downlinkFrequencyKhz))
                    .put("uplinkFrequencyKhz", positive(config.uplinkFrequencyKhz))
                    .put("connectionStatus", CellMonitor.connectionStatus(config.connectionStatus))
                    // PCC has no measurement timestamp or signal-quality fields.
                    .put("ageMs", JSONObject.NULL))
                candidates.add(PhysicalChannelMatch.Channel(rat, config.downlinkChannelNumber, config.physicalCellId, band))
            }
            statuses.put("physicalChannels", status(if (physical.length() == 0) "empty" else "ok", CHANNEL_SOURCE))
        } catch (failure: Exception) {
            statuses.put("physicalChannels", failure(CHANNEL_SOURCE, failure))
        }

        try {
            val strength = phone.call("getSignalStrength", arrayOf(Int::class.javaPrimitiveType!!), subId) as SignalStrength?
            if (strength != null) {
                val now = SystemClock.elapsedRealtime()
                val timestamp = strength.timestampMillis
                val age: Any = if (timestamp >= 0 && timestamp <= now) now - timestamp else JSONObject.NULL
                for (signal in strength.cellSignalStrengths) {
                    signals.put(CellMonitor.signalJson(signal).put("subId", subId)
                        .put("source", SIGNAL_SOURCE).put("ageMs", age))
                }
            }
            statuses.put("serviceSignals", status(if (signals.length() == 0) "empty" else "ok", SIGNAL_SOURCE))
        } catch (failure: Exception) {
            statuses.put("serviceSignals", failure(SIGNAL_SOURCE, failure))
        }

        val cells = result.getJSONArray("cells")
        for (i in 0 until cells.length()) {
            val cell = cells.getJSONObject(i)
            if (cell.getJSONArray("bands").length() > 0) continue
            val band = PhysicalChannelMatch.band(cell.optString("rat"), cell.optInt("channel", -1),
                cell.optInt("pci", -1), cell.optLong("ageMs", -1), candidates)
            if (band > 0) cell.put("bands", JSONArray().put(band)).put("bandsSource", CHANNEL_SOURCE)
        }
    }

    private fun readChannels(subId: Int): List<PhysicalChannelConfig> {
        val registry = RootBridge.Service("telephony.registry", "com.android.internal.telephony.ITelephonyRegistry")
        val callback = ChannelCallback()
        // Use the framework's typed Stub so Parcel layout follows the running Android version.
        TelephonyCallback::class.java.getMethod("init", Executor::class.java).invoke(callback, Executor { it.run() })
        val listener = TelephonyCallback::class.java.getField("callback").get(callback)
        val listenerType = Class.forName("com.android.internal.telephony.IPhoneStateListener")
        val signature = arrayOf(Boolean::class.javaPrimitiveType!!, Boolean::class.javaPrimitiveType!!,
            Int::class.javaPrimitiveType!!, String::class.java, String::class.java, listenerType,
            IntArray::class.java, Boolean::class.javaPrimitiveType!!)
        val event = TelephonyCallback::class.java.getField("EVENT_PHYSICAL_CHANNEL_CONFIG_CHANGED").getInt(null)
        registry.call("listenWithEventList", signature, false, false, subId,
            RootBridge.callingPackage(), null, listener, intArrayOf(event), true)
        try {
            if (!callback.done.await(1500, TimeUnit.MILLISECONDS))
                throw IllegalStateException("未收到当前订阅的物理载波配置。")
            return callback.configs!!
        } finally {
            registry.call("listenWithEventList", signature, false, false, subId,
                RootBridge.callingPackage(), null, listener, intArrayOf(), false)
        }
    }

    @JvmStatic
    @Throws(Exception::class)
    fun status(status: String, source: String): JSONObject = JSONObject().put("status", status).put("source", source)

    @JvmStatic
    @Throws(Exception::class)
    fun failure(source: String, failure: Exception): JSONObject = status("error", source).put("error", RootBridge.describe(failure))

    private fun known(number: Int): Any = if (number < 0 || number == CellInfo.UNAVAILABLE) JSONObject.NULL else number
    private fun positive(number: Int): Any = if (number <= 0 || number == CellInfo.UNAVAILABLE) JSONObject.NULL else number

    private fun networkType(type: Int): String = when (type) {
        TelephonyManager.NETWORK_TYPE_LTE -> "LTE"
        TelephonyManager.NETWORK_TYPE_NR -> "NR"
        TelephonyManager.NETWORK_TYPE_GSM, TelephonyManager.NETWORK_TYPE_GPRS, TelephonyManager.NETWORK_TYPE_EDGE -> "GSM"
        TelephonyManager.NETWORK_TYPE_UMTS, TelephonyManager.NETWORK_TYPE_HSDPA, TelephonyManager.NETWORK_TYPE_HSUPA,
        TelephonyManager.NETWORK_TYPE_HSPA, TelephonyManager.NETWORK_TYPE_HSPAP -> "WCDMA"
        else -> "UNKNOWN"
    }

    private class ChannelCallback : TelephonyCallback(), TelephonyCallback.PhysicalChannelConfigListener {
        val done = CountDownLatch(1)
        var configs: List<PhysicalChannelConfig>? = null

        @Synchronized
        override fun onPhysicalChannelConfigChanged(value: MutableList<PhysicalChannelConfig>) {
            if (configs != null) return
            configs = ArrayList(value)
            done.countDown()
        }
    }
}
