package cn.lin.wificalling

import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import kotlin.math.abs

private fun exampleStart() = Calendar.getInstance().apply {
    clear()
    set(2026, Calendar.JANUARY, 1, 8, 0)
}.timeInMillis

/** The six updates from the viewer's simulated review example. */
internal fun changesExample(words: WatchText): WatchLog {
    val log = WatchLog(WatchConfig(exampleStart(), WatchConfig.NETWORK_ONLY, 60, 5, false, false, changes = true), words)
    for (minute in 0..5) {
        val network = if (minute == 1 || minute == 3) "移动网络" else "Wi-Fi"
        log.add(WatchPoint(JSONObject().put("ms", minute * 60_000).put("network", network).put("validation", "VALID")))
    }
    log.updates.add(WatchUpdate(75_000, "无默认网络", Connection.OFFLINE))
    log.updates.add(WatchUpdate(110_000, "Wi-Fi", Connection.VALID))
    log.updates.add(WatchUpdate(170_000, "移动网络", Connection.VALID))
    log.updates.add(WatchUpdate(225_000, "Wi-Fi", Connection.WAITING))
    log.updates.add(WatchUpdate(227_000, "Wi-Fi", Connection.PORTAL))
    log.updates.add(WatchUpdate(230_000, "Wi-Fi", Connection.VALID))
    return log
}

/** Known times in the viewer's ten-minute Wi-Fi and mobile comparison. */
internal fun validationExample(wifiMinutes: Int? = null): ValidationMix {
    fun rate(up: Long, time: Long) = WatchRate(up, time, time)
    if (wifiMinutes == null) return ValidationMix(rate(420_000, 480_000), rate(30_000, 120_000))
    val wifi = wifiMinutes * 60_000L
    val mobile = 600_000L - wifi
    return ValidationMix(rate(wifi, wifi), rate(mobile / 2, mobile))
}

/** Same five-minute sign-in sequence as the offline viewer. No service or archive is involved. */
internal fun networkExample(words: WatchText): WatchLog {
    val log = WatchLog(WatchConfig(exampleStart(), WatchConfig.NETWORK_ONLY, 15, 5, radio = false, grid = false), words)
    for (second in 0..300 step 15) {
        val (route, state) = when {
            second < 45 -> "移动网络" to Connection.VALID
            second < 105 -> "Wi-Fi" to Connection.PORTAL
            second < 195 -> "Wi-Fi" to Connection.VALID
            second < 210 -> "无默认网络" to Connection.OFFLINE
            second < 240 -> "移动网络" to Connection.VALID
            else -> "VPN" to Connection.VALID
        }
        log.add(WatchPoint(JSONObject().put("ms", second * 1000L).put("network", route).put("validation", state.name)))
    }
    log.marks.add(52_000)
    log.marks.add(202_000)
    return log
}

/** A ten-minute walk shown by the normal replay views. */
internal fun watchExample(words: WatchText): WatchLog {
    val log = WatchLog(WatchConfig(exampleStart(), 0, 15, 10, radio = true, grid = true), words)
    for (i in 0..40) {
        // One minute without observations between 08:06:45 and 08:07:45.
        if (i in 28..30) continue
        val wifi = i !in 8..19
        val registered = i !in 8..10
        val wlanVoice = wifi && i != 20
        val nr = i in 12..19
        val east = if (i / 8 % 2 == 0) i % 8 else 7 - i % 8
        val north = i / 8
        val dbm = -84 - (18 - abs(18 - i)).coerceAtLeast(0) * 2
        val cells = JSONArray().put(JSONObject().put("rat", "LTE")
            .put("band", if (i < 12) "B3" else "B8").put("channel", if (i < 12) 1300 else 3550)
            .put("cell", if (i < 12) 1 else 2).put("rsrp", dbm))
        if (nr) cells.put(JSONObject().put("rat", "NR").put("band", "n78")
            .put("channel", 630000).put("cell", 3).put("rsrp", dbm + 7))
        val sample = JSONObject().put("ms", i * 15_000L).put("network", if (wifi) "Wi-Fi" else "移动网络")
            .put("imsRegistered", registered).put("iwlanVoiceAvailable", wlanVoice)
            .put("technology", when { !registered -> -1; wlanVoice -> 1; else -> 0 })
            .put("radio", cells).put("x", east).put("y", north)
            .put("carriers", if (nr) 2 else 1)
        if (nr) sample.put("combination", "B8 + n78")
        log.add(WatchPoint(sample))
    }
    return log
}
