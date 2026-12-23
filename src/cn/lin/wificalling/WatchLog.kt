package cn.lin.wificalling

import org.json.JSONObject
import java.util.Locale

internal data class Observation(
    val rat: String, val band: String?, val channel: Int?, val alias: Int?,
    val rsrp: Int?, val rsrq: Int?, val sinr: Int?
) {
    val label get() = listOfNotNull(band ?: rat, channel?.toString(), alias?.let { "小区 $it" }).joinToString(" · ")
}

internal data class GridPoint(val east: Int, val north: Int)

internal class WatchPoint(json: JSONObject) {
    val elapsed = json.getLong("ms")
    val registered = json.opt("imsRegistered") as? Boolean
    val wifi = json.opt("iwlanVoiceAvailable") as? Boolean
    val cross = json.opt("crossVoice") as? Boolean
    val tech = json.measurement("technology")
    val route = json.optString("network", "未知")
    val carriers = json.measurement("carriers")
    val combination = json.opt("combination") as? String
    val cells = json.optJSONArray("radio")?.objects().orEmpty().map {
        Observation(it.getString("rat"), it.opt("band") as? String, it.measurement("channel"),
            it.measurement("cell"), it.measurement("rsrp"), it.measurement("rsrq"), it.measurement("sinr"))
    }
    val position = if (json.has("x") && json.has("y")) GridPoint(json.getInt("x"), json.getInt("y")) else null
    val voice get() = when (registered) {
        true -> if (tech != null && tech >= 0) "IMS · ${technology(tech)}" else "IMS 已注册"
        false -> "IMS 未注册"
        null -> "IMS 未知"
    }
    val caption get() = "$voice · $capabilities"
    val capabilities get() = "WLAN ${availability(wifi)} · 跨卡 ${availability(cross)}"
    private fun availability(value: Boolean?) = when (value) { true -> "可用"; false -> "不可用"; null -> "未知" }
}

internal data class WatchEvent(val index: Int, val text: String)

internal class WatchDuration {
    var known = 0L
    var positive = 0L
    fun add(flag: Boolean?, millis: Long) {
        if (flag == null) return
        known += millis
        if (flag) positive += millis
    }
    val label get() = percentage(positive, known)
}

internal fun percentage(n: Long, total: Long) = if (total == 0L) "—"
    else String.format(Locale.ROOT, "%.1f%%", n * 100.0 / total)

internal fun span(ms: Long): String = when {
    ms >= 3600000 -> "${ms / 3600000} 小时 ${ms / 60000 % 60} 分"
    ms >= 60000 -> "${ms / 60000} 分 ${ms / 1000 % 60} 秒"
    else -> "${ms / 1000} 秒"
}

internal data class WatchConfig(val at: Long, val slot: Int, val interval: Int, val minutes: Int,
                                val radio: Boolean, val grid: Boolean) {
    fun json() = JSONObject().put("at", at).put("slot", slot).put("interval", interval)
        .put("minutes", minutes).put("radio", radio).put("grid", grid)

    companion object {
        fun parse(header: JSONObject) = WatchConfig(header.getLong("at"), header.getInt("slot"),
            header.getInt("interval"), header.getInt("minutes"), header.getBoolean("radio"), header.getBoolean("grid"))
    }
}

/** Intervals are measured using elapsedRealtime. Unknown readings and long sleep gaps do not imply outages. */
internal class WatchLog(val config: WatchConfig) {
    val points = ArrayList<WatchPoint>()
    val events = ArrayList<WatchEvent>()
    val ims = WatchDuration()
    val wifi = WatchDuration()
    val cross = WatchDuration()
    val multiple = WatchDuration()
    val bands = mutableMapOf<String, Long>()
    val combinations = mutableMapOf<String, Int>()
    var handovers = 0
    var unknownGap = 0L
    val duration get() = points.lastOrNull()?.elapsed ?: 0L
    val latest get() = points.lastOrNull()

    fun add(next: WatchPoint) {
        val last = latest
        val index = points.size
        points.add(next)
        if (next.combination != null && (next.carriers ?: 0) > 1) {
            combinations[next.combination] = (combinations[next.combination] ?: 0) + 1
        }
        if (last == null) return
        val dt = next.elapsed - last.elapsed
        if (dt !in 1L..(config.interval * 2500L)) {
            if (dt > 0) {
                unknownGap += dt
                events.add(WatchEvent(index, "采集中断 ${span(dt)}"))
            }
            return
        }
        ims.add(last.registered, dt)
        wifi.add(last.wifi, dt)
        cross.add(last.cross, dt)
        multiple.add(last.carriers?.let { it > 1 }, dt)
        val change = mutableListOf<String>()
        if (last.route != next.route) change += "${last.route} → ${next.route}"
        if (last.voice != next.voice) change += "${last.voice} → ${next.voice}"
        if (last.wifi != next.wifi || last.cross != next.cross) change += next.capabilities
        for (old in last.cells) {
            val cell = next.cells.singleOrNull { it.rat == old.rat } ?: continue
            if (old.band != null) bands[old.band] = bands.getOrDefault(old.band, 0L) + dt
            val newIdentity = old.alias != null && cell.alias != null && old.alias != cell.alias
            val newChannel = old.channel != null && cell.channel != null && old.channel != cell.channel
            if (newIdentity || newChannel) {
                if (newIdentity) handovers++
                change += "${old.label} → ${cell.label}"
            }
        }
        if (change.isNotEmpty()) events.add(WatchEvent(index, change.joinToString("\n")))
    }

    fun nearest(ms: Long): Int {
        val index = points.binarySearchBy(ms) { it.elapsed }
        if (index >= 0) return index
        val right = -index - 1
        return when {
            right == 0 -> 0
            right == points.size -> points.lastIndex
            ms - points[right - 1].elapsed <= points[right].elapsed - ms -> right - 1
            else -> right
        }
    }

    fun heat(rat: String): Map<GridPoint, List<Int>> = points.mapNotNull { point ->
        val grid = point.position ?: return@mapNotNull null
        val value = point.cells.singleOrNull { it.rat == rat }?.rsrp ?: return@mapNotNull null
        grid to value
    }.groupBy({ it.first }, { it.second })

    fun report() = buildString {
        appendLine("Pixel 助手 4 · ${displayTime(config.at, true)} · SIM ${config.slot + 1}")
        appendLine("采集 ${span(duration)} · ${points.size} 次 · 目标间隔 ${config.interval} 秒")
        for ((title, data) in listOf("IMS 注册" to ims, "WLAN 语音" to wifi, "跨卡语音" to cross, "多载波" to multiple))
            appendLine("$title  ${data.label} · 可统计 ${span(data.known)}")
        appendLine("未知与长间隔未计入在线率。较长中断合计 ${span(unknownGap)}。")
        if (config.radio) {
            appendLine("同制式主小区变化 $handovers 次")
            for ((key, value) in bands.toList().sortedByDescending { it.second }) appendLine("$key  ${span(value)}")
            for ((key, count) in combinations.toList().sortedByDescending { it.second }) appendLine("$key  $count 次")
        }
        appendLine()
        for (change in events) appendLine("${displayTime(config.at + points[change.index].elapsed)}  ${change.text}")
        appendLine("小区编号仅供本次对照。未包含实际小区 ID、PCI、位置或 SIM 标识。")
    }

    fun csv() = buildString {
        appendLine("elapsed_ms,ims,iwlan,cross_sim,registration,network,carriers,rat,band,channel,cell_alias,rsrp,rsrq,sinr")
        for (point in points) {
            val data = listOf(point.elapsed, point.registered, point.wifi, point.cross,
                technology(point.tech), point.route, point.carriers)
            val cells = point.cells.ifEmpty { listOf(null) }
            for (cell in cells) {
                val row = data + listOf(cell?.rat, cell?.band, cell?.channel, cell?.alias, cell?.rsrp, cell?.rsrq, cell?.sinr)
                appendLine(row.joinToString(",") { it?.toString().orEmpty() })
            }
        }
    }
}
