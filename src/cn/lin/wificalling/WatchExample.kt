package cn.lin.wificalling

import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import kotlin.math.abs

/** A ten-minute walk shown by the normal replay views. No service or archive is involved. */
internal fun watchExample(): WatchLog {
    val start = Calendar.getInstance().apply {
        clear()
        set(2026, Calendar.JANUARY, 1, 8, 0)
    }.timeInMillis
    val log = WatchLog(WatchConfig(start, 0, 15, 10, radio = true, grid = true))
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
