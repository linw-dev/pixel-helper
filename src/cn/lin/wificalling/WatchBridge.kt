package cn.lin.wificalling

import android.os.SystemClock
import org.json.JSONArray
import org.json.JSONObject
import kotlin.system.exitProcess

/** A private read-only stream scoped to the initially selected SIM. Only aliases leave this process. */
internal object WatchBridge {
    fun stream(): Nothing {
        val input = System.`in`.bufferedReader()
        val first = JSONObject(input.readLine())
        val key = first.getString("sim")
        val radio = first.getBoolean("radio")
        val aliases = mutableMapOf<String, Int>()
        val timestamps = mutableMapOf<String, Long>()
        val phone = RootBridge.Service("phone", "com.android.internal.telephony.ITelephony")
        do {
            val selected = RootBridge.activeSubscriptions().firstOrNull { RootBridge.simKey(it) == key }
            if (selected == null) {
                println(JSONObject().put("changed", true))
                break
            }
            val subId = selected.subscriptionId
            val snapshot = if (radio) CellMonitor.read(subId, aliases) else null
            val reading = JSONObject()
            RootBridge.registration(reading, phone, subId)
            reading.remove("readError")
            if (snapshot != null) {
                val now = SystemClock.elapsedRealtime()
                reading.put("radio", primary(snapshot.getJSONArray("cells"), now, timestamps))
                val carriers = snapshot.optJSONArray("physicalChannels")?.objects().orEmpty()
                    .filter { it.optString("connectionStatus") in setOf("primary", "secondary") }
                if (carriers.isNotEmpty()) {
                    val labels = carriers.mapNotNull {
                        val band = it.measurement("band") ?: return@mapNotNull null
                        bandLabel(it.optString("rat"), band)
                    }
                    reading.put("carriers", carriers.size)
                    if (labels.size == carriers.size) reading.put("combination", labels.sorted().joinToString(" + "))
                }
            }
            println(reading)
            if (System.out.checkError()) break
        } while (input.readLine() == "READ")
        exitProcess(0)
    }

    private fun bandLabel(rat: String, value: Int) = when (rat) {
        "NR" -> "n$value"
        "LTE" -> "B$value"
        else -> "$rat $value"
    }

    fun primary(cells: JSONArray, now: Long, timestamps: MutableMap<String, Long>): JSONArray {
        val result = JSONArray()
        for (rat in listOf("LTE", "NR")) {
            val signal = PrimarySignal.read(cells, rat, now) ?: continue
            if (signal.time <= timestamps.getOrDefault(rat, -1)) continue
            timestamps[rat] = signal.time
            val cell = cells.objects().first { it.optString("rat") == rat && it.optString("connectionStatus") == "primary" }
            val bands = cell.optJSONArray("bands")
            val band = if (bands?.length() == 1) bandLabel(rat, bands.getInt(0)) else null
            result.put(JSONObject().put("rat", rat).put("band", band).put("cell", cell.measurement("alias"))
                .put("channel", signal.channel).put("rsrp", signal.rsrp).put("sinr", signal.sinr).put("rsrq", signal.rsrq))
        }
        return result
    }
}

// The registration flag and the MmTel path come from separate Android calls.
// Only attribute a path to an active registration when both are known.
internal val JSONObject.activeImsPath: String?
    get() = if (opt("imsRegistered") == true) imsPath(measurement("technology")) else null

private fun imsPath(value: Int?) = when (value) {
    0 -> "LTE"
    1 -> "WLAN"
    2 -> "跨卡"
    3 -> "5G NR"
    4 -> "3G"
    else -> null
}

internal val JSONObject?.imsPathLabel: String
    get() = if (this?.opt("imsRegistered") == false) "未注册" else this?.activeImsPath ?: "未知"
