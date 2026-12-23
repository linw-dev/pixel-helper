package cn.lin.wificalling

import org.json.JSONObject
import java.util.EnumSet
import java.util.Locale

internal data class Observation(
    val rat: String, val band: String?, val channel: Int?, val alias: Int?,
    val rsrp: Int?, val rsrq: Int?, val sinr: Int?
) {
    val bandConflict = CellRadioInfo.conflictingRange(rat, band?.drop(1)?.toIntOrNull(), channel) != null
    val label get() = listOfNotNull(band ?: rat, channel?.toString(), alias?.let { "小区 $it" },
        if (bandConflict) "频点待核对" else null).joinToString(" · ")
}

internal data class GridPoint(val east: Int, val north: Int)

internal class WatchPoint(json: JSONObject) {
    val elapsed = json.getLong("ms")
    val registered = json.opt("imsRegistered") as? Boolean
    val wifi = json.opt("iwlanVoiceAvailable") as? Boolean
    val cross = json.opt("crossVoice") as? Boolean
    val registration = json.imsPathLabel
    val route = json.optString("network", "未知")
    val validation = (json.opt("validation") as? String)?.let { Connection.valueOf(it) }
    val hasRoute get() = if (validation == null || validation == Connection.PENDING) null else validation != Connection.OFFLINE
    val validated get() = if (validation == null || validation == Connection.PENDING) null else validation == Connection.VALID
    val carriers = json.measurement("carriers")
    val combination = json.opt("combination") as? String
    val cells = json.optJSONArray("radio")?.objects().orEmpty().map {
        Observation(it.getString("rat"), it.opt("band") as? String, it.measurement("channel"),
            it.measurement("cell"), it.measurement("rsrp"), it.measurement("rsrq"), it.measurement("sinr"))
    }
    val position = if (json.has("x") && json.has("y")) GridPoint(json.getInt("x"), json.getInt("y")) else null
    val voice = when (registered) {
        true -> json.activeImsPath?.let { "IMS · $it" } ?: "IMS 已注册"
        false -> "IMS 未注册"
        null -> "IMS 未知"
    }
    val networkState get() = when (validation) {
        null, Connection.PENDING -> "网络状态未知"
        Connection.OFFLINE -> "未见默认网络"
        else -> validation.label
    }
    val caption get() = when (validation) {
        null -> "$voice · $capabilities"
        Connection.OFFLINE, Connection.PENDING -> networkState
        else -> "$route · $networkState"
    }
    val capabilities get() = "WLAN ${availability(wifi)} · 跨卡 ${availability(cross)}"
    private fun availability(value: Boolean?) = when (value) { true -> "可用"; false -> "不可用"; null -> "未知" }
}

internal enum class WatchChange(val title: String) {
    CALL("通话"), NETWORK("网络"), VALIDATION("验证"), CELL("小区"), GAP("空档")
}
internal data class WatchEvent(val at: Long, val text: String, val kinds: Set<WatchChange>, val target: Long = at)
internal data class WatchPosition(val index: Int, val gap: LongRange? = null)

internal class WatchDuration {
    var known = 0L
    var positive = 0L
    var longestUnavailable = 0L
        private set
    var longestStart = 0L
        private set
    private var run = 0L
    private var runEnd = -1L

    fun add(flag: Boolean?, start: Long, end: Long) {
        if (flag == null) return
        val millis = end - start
        known += millis
        if (flag) {
            positive += millis
            return
        }
        // An available reading, an unknown value or a skipped interval breaks the run.
        run = if (runEnd == start) run + millis else millis
        runEnd = end
        if (run > longestUnavailable) {
            longestUnavailable = run
            longestStart = end - run
        }
    }
    val label get() = percentage(positive, known)
}

/** The default network visible to the app is independent of the IMS registration path. */
internal class WatchNetwork {
    val ims = WatchDuration()
    val wifi = WatchDuration()
    val validated = WatchDuration()
    val paths = mutableMapOf<String, Long>()
    var duration = 0L
        private set

    fun add(point: WatchPoint, end: Long) {
        val delta = end - point.elapsed
        duration += delta
        validated.add(point.validated, point.elapsed, end)
        ims.add(point.registered, point.elapsed, end)
        wifi.add(point.wifi, point.elapsed, end)
        if (point.registered == true) {
            val path = point.registration
            paths[path] = paths.getOrDefault(path, 0L) + delta
        }
    }

    val pathSummary get() = paths.toList().sortedByDescending { it.second }
        .joinToString(" · ") { "${it.first} ${span(it.second)}" }
}

/** Compare observed samples only. A VPN may already be using Wi-Fi underneath. */
internal class WifiTransitions(private val networkOnly: Boolean) {
    var total = 0
        private set
    var immediate = 0
        private set
    var delayed = 0
        private set
    val unresolved get() = total - immediate - delayed
    var longest = 0L
        private set
    var longestStart = 0L
        private set
    private var waiting: Long? = null

    fun observe(previous: WatchPoint, next: WatchPoint, continuous: Boolean) {
        if (!continuous || next.route != "Wi-Fi") {
            waiting = null
            return
        }
        if (previous.route == "移动网络" || previous.route == "无默认网络") {
            total++
            waiting = next.elapsed
        }
        val start = waiting ?: return
        val ready = if (networkOnly) next.validated else next.wifi
        if (ready == false) return
        waiting = null
        if (ready == null) return
        val elapsed = next.elapsed - start
        if (elapsed == 0L) immediate++ else delayed++
        if (elapsed > longest) {
            longest = elapsed
            longestStart = start
        }
    }

    val title get() = if (networkOnly) "切入 Wi-Fi 后的系统验证" else "切入 Wi-Fi 后的语音能力"
    val firstLabel get() = if (networkOnly) "首次读数已验证" else "首次读数可用"
    val laterLabel get() = if (networkOnly) "稍后通过验证" else "稍后可用"
    val readyLabel get() = if (networkOnly) "系统通过验证" else "WLAN 语音可用"
    val summary get() = "切入 Wi-Fi $total 次 · $firstLabel $immediate 次 · $laterLabel $delayed 次 · 未确认 $unresolved 次"
}

internal fun percentage(n: Long, total: Long): String {
    if (total == 0L) return "—"
    val value = n * 100.0 / total
    // A single missed 5 s interval in 8 h should still be visible at one decimal place.
    if (n > 0 && value < 0.05) return "<0.1%"
    if (n < total && value >= 99.95) return ">99.9%"
    return String.format(Locale.ROOT, "%.1f%%", value)
}

internal fun span(ms: Long): String = when {
    ms >= 3600000 -> "${ms / 3600000} 小时 ${ms / 60000 % 60} 分"
    ms >= 60000 -> "${ms / 60000} 分 ${ms / 1000 % 60} 秒"
    else -> "${ms / 1000} 秒"
}

internal data class WatchConfig(val at: Long, val slot: Int, val interval: Int, val minutes: Int,
                                val radio: Boolean, val grid: Boolean) {
    val networkOnly get() = slot == NETWORK_ONLY
    val label get() = if (networkOnly) "本机网络" else "SIM ${slot + 1}"
    fun continuous(millis: Long) = millis in 1L..(interval * 2500L)

    // Stay on the original time grid. Skip missed ticks after sleep or a slow read.
    fun nextDelay(elapsed: Long): Long {
        val period = interval * 1000L
        val next = (elapsed / period + 1) * period
        return (minOf(next, minutes * 60_000L) - elapsed).coerceAtLeast(500)
    }

    fun json() = JSONObject().put("at", at).put("slot", slot).put("interval", interval)
        .put("minutes", minutes).put("radio", radio).put("grid", grid)

    companion object {
        const val NETWORK_ONLY = -1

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
    val connected = WatchDuration()
    val validated = WatchDuration()
    val networks = mutableMapOf<String, WatchNetwork>()
    val returns = WifiTransitions(config.networkOnly)
    val multiple = WatchDuration()
    val bands = mutableMapOf<String, Long>()
    val combinations = mutableMapOf<String, Int>()
    private var conflicts = 0
    val bandNotice get() = if (conflicts == 0) null else
        "$conflicts 条主服务观测的频点超出所报频段的下行范围。保留原始读数，未将其计入频段驻留。"
    var handovers = 0
    var unknownGap = 0L
    val duration get() = points.lastOrNull()?.elapsed ?: 0L
    val latest get() = points.lastOrNull()

    fun add(next: WatchPoint) {
        val last = latest
        points.add(next)
        conflicts += next.cells.count { it.bandConflict }
        if (next.combination != null && (next.carriers ?: 0) > 1) {
            combinations[next.combination] = (combinations[next.combination] ?: 0) + 1
        }
        if (last == null) return
        val dt = next.elapsed - last.elapsed
        val continuous = config.continuous(dt)
        returns.observe(last, next, continuous)
        if (!continuous) {
            if (dt > 0) {
                unknownGap += dt
                // The timestamp marks the start. Seek inside the gap, not to either valid reading.
                events.add(WatchEvent(last.elapsed, "采集空档 ${span(dt)}", setOf(WatchChange.GAP), last.elapsed + dt / 2))
            }
            return
        }
        if (config.networkOnly) {
            connected.add(last.hasRoute, last.elapsed, next.elapsed)
            validated.add(last.validated, last.elapsed, next.elapsed)
        } else {
            ims.add(last.registered, last.elapsed, next.elapsed)
            wifi.add(last.wifi, last.elapsed, next.elapsed)
            cross.add(last.cross, last.elapsed, next.elapsed)
        }
        if (last.route != "未知") networks.getOrPut(last.route) { WatchNetwork() }.add(last, next.elapsed)
        multiple.add(last.carriers?.let { it > 1 }, last.elapsed, next.elapsed)
        val changes = mutableListOf<String>()
        val kinds = EnumSet.noneOf(WatchChange::class.java)
        fun change(kind: WatchChange, text: String) {
            kinds.add(kind)
            changes.add(text)
        }
        if (last.route != next.route) change(WatchChange.NETWORK, "${last.route} → ${next.route}")
        if (last.validation != next.validation) {
            change(WatchChange.VALIDATION, "${last.networkState} → ${next.networkState}")
        }
        if (last.voice != next.voice) change(WatchChange.CALL, "${last.voice} → ${next.voice}")
        if (last.wifi != next.wifi || last.cross != next.cross) change(WatchChange.CALL, next.capabilities)
        for (old in last.cells) {
            val cell = next.cells.singleOrNull { it.rat == old.rat } ?: continue
            if (old.band != null && !old.bandConflict) bands[old.band] = bands.getOrDefault(old.band, 0L) + dt
            val newIdentity = old.alias != null && cell.alias != null && old.alias != cell.alias
            val newChannel = old.channel != null && cell.channel != null && old.channel != cell.channel
            if (newIdentity || newChannel) {
                if (newIdentity) handovers++
                change(WatchChange.CELL, "${old.label} → ${cell.label}")
            }
        }
        if (changes.isNotEmpty()) events.add(WatchEvent(next.elapsed, changes.joinToString("\n"), kinds))
    }

    fun locate(ms: Long): WatchPosition {
        val index = points.binarySearchBy(ms) { it.elapsed }
        if (index >= 0) return WatchPosition(index)
        val right = -index - 1
        if (right == points.size) return WatchPosition(points.lastIndex)
        val end = points[right].elapsed
        if (right == 0) return WatchPosition(0, 0L..end)
        val start = points[right - 1].elapsed
        // The same left-hand sample supplies the timeline colour and duration totals.
        return WatchPosition(right - 1, if (config.continuous(end - start)) null else start..end)
    }

    fun heat(rat: String): Map<GridPoint, List<Int>> = points.mapNotNull { point ->
        val grid = point.position ?: return@mapNotNull null
        val value = point.cells.singleOrNull { it.rat == rat }?.rsrp ?: return@mapNotNull null
        grid to value
    }.groupBy({ it.first }, { it.second })

    val metrics get() = if (config.networkOnly) listOf("有默认网络" to connected, "系统已验证" to validated)
        else listOf("IMS 注册" to ims, "WLAN 语音" to wifi, "跨卡语音" to cross)

    private fun negative(data: WatchDuration) = when (data) {
        connected -> "未见默认网络"
        validated -> "未通过验证"
        ims -> "未注册"
        else -> "不可用"
    }

    // Build the feedback preview from aggregate counters only. Never redact a full timeline.
    fun feedbackStats() = buildString {
        appendLine("采集 ${span(duration)} · ${points.size} 次 · 间隔 ${config.interval} 秒")
        appendLine("采集空档 ${span(unknownGap)}")
        for ((title, data) in metrics) {
            appendLine("$title  ${data.label} · 已知 ${span(data.known)}")
            if (data.longestUnavailable > 0) {
                appendLine("  最长${negative(data)}  ${span(data.longestUnavailable)}")
            }
        }
        networks["Wi-Fi"]?.let {
            val metric = if (config.networkOnly) it.validated else it.wifi
            val title = if (config.networkOnly) "系统已验证" else "WLAN 语音"
            appendLine("Wi-Fi 下的$title  ${metric.label} · 已知 ${span(metric.known)}")
        }
        if (returns.total > 0) appendLine(returns.summary)
    }

    fun report() = buildString {
        appendLine("Pixel 助手 4 · ${displayTime(config.at, true)} · ${config.label}")
        appendLine("采集 ${span(duration)} · ${points.size} 次 · 目标间隔 ${config.interval} 秒")
        for ((title, data) in metrics) {
            appendLine("$title  ${data.label} · 可统计 ${span(data.known)} · 未知 ${span(duration - data.known)}")
            if (data.longestUnavailable > 0) {
                val from = config.at + data.longestStart
                val to = from + data.longestUnavailable
                appendLine("  最长${negative(data)}  ${span(data.longestUnavailable)} · ${displayTime(from)} → ${displayTime(to)}")
            }
        }
        appendLine("未知与长间隔未计入在线率。较长中断合计 ${span(unknownGap)}。")
        if (networks.isNotEmpty()) {
            appendLine(if (config.networkOnly) "按助手可见的默认网络对照 · 系统验证无法保证特定网站可用"
                else "按默认网络对照 · IMS 注册路径无法证明实际通话走向")
            for ((route, network) in networks) {
                appendLine("$route  ${span(network.duration)}")
                if (config.networkOnly) appendLine("  系统已验证 ${network.validated.label}（已知 ${span(network.validated.known)}）")
                else appendLine("  IMS 注册 ${network.ims.label}（已知 ${span(network.ims.known)}） · WLAN 语音 ${network.wifi.label}（已知 ${span(network.wifi.known)}）")
                if (network.paths.isNotEmpty()) appendLine("  注册路径  ${network.pathSummary}")
            }
        }
        if (returns.total > 0) {
            appendLine(returns.summary)
            if (returns.longest > 0) {
                val from = config.at + returns.longestStart
                appendLine("  从切入到首次观察到${returns.readyLabel}，最长 ${span(returns.longest)} · ${displayTime(from)} → ${displayTime(from + returns.longest)}")
            }
        }
        if (config.radio) {
            appendLine("多载波  ${multiple.label} · 可统计 ${span(multiple.known)}")
            appendLine("同制式主小区变化 $handovers 次")
            bandNotice?.let { appendLine(it) }
            for ((key, value) in bands.toList().sortedByDescending { it.second }) appendLine("$key  ${span(value)}")
            for ((key, count) in combinations.toList().sortedByDescending { it.second }) appendLine("$key  $count 次")
        }
        appendLine()
        for (change in events) appendLine("${displayTime(config.at + change.at)}  ${change.text}")
        if (config.networkOnly) appendLine("网络受限时助手也可能看不到默认网络。未主动联网检测，未保存网络名称或地址。")
        else appendLine("小区编号仅供本次对照。未包含实际小区 ID、PCI、位置或 SIM 标识。")
    }

    fun csv() = buildString {
        if (config.networkOnly) {
            appendLine("elapsed_ms,network,validation")
            for (point in points) appendLine("${point.elapsed},${point.route},${point.validation?.name.orEmpty()}")
            return@buildString
        }
        appendLine("elapsed_ms,ims,iwlan,cross_sim,registration,network,carriers,rat,band,channel,cell_alias,rsrp,rsrq,sinr")
        for (point in points) {
            val data = listOf(point.elapsed, point.registered, point.wifi, point.cross,
                point.registration, point.route, point.carriers)
            val cells = point.cells.ifEmpty { listOf(null) }
            for (cell in cells) {
                val row = data + listOf(cell?.rat, cell?.band, cell?.channel, cell?.alias, cell?.rsrp, cell?.rsrq, cell?.sinr)
                appendLine(row.joinToString(",") { it?.toString().orEmpty() })
            }
        }
    }
}
