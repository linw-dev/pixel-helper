package cn.lin.wificalling

import org.json.JSONArray
import org.json.JSONObject
import java.util.EnumSet
import java.util.Locale

internal data class Observation(
    val rat: String, val band: String?, val channel: Int?, val alias: Int?,
    val rsrp: Int?, val rsrq: Int?, val sinr: Int?
) {
    val bandConflict = CellRadioInfo.conflictingRange(rat, band?.drop(1)?.toIntOrNull(), channel) != null
    fun label(words: WatchText) = listOfNotNull(band ?: rat, channel?.toString(), alias?.let { words("小区 $it", "Cell $it") },
        if (bandConflict) words("频点待核对", "Check channel") else null).joinToString(" · ")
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
    val capabilities get() = "WLAN ${availability(wifi)} · 跨卡 ${availability(cross)}"
    private fun availability(value: Boolean?) = when (value) { true -> "可用"; false -> "不可用"; null -> "未知" }
}

internal enum class WatchChange(val title: String, val english: String) {
    CALL("通话", "Voice"), NETWORK("网络", "Route"), VALIDATION("验证", "Check"), CELL("小区", "Cell"), GAP("空档", "Gap")
}
internal data class WatchEvent(val at: Long, val text: String, val kinds: Set<WatchChange>, val target: Long = at)
internal data class WatchPosition(val index: Int, val gap: LongRange? = null)

internal class WatchPeriod(val start: Long, var end: Long) {
    val duration get() = end - start
}

internal class WatchDuration {
    var known = 0L
    var positive = 0L
    val interruptions = ArrayList<WatchPeriod>()
    private var longest: WatchPeriod? = null
    val longestUnavailable get() = longest?.duration ?: 0L
    val longestStart get() = longest?.start ?: 0L

    fun add(flag: Boolean?, start: Long, end: Long) {
        if (flag == null) return
        val millis = end - start
        known += millis
        if (flag) {
            positive += millis
            return
        }
        // An available reading, an unknown value or a skipped interval breaks the run.
        val last = interruptions.lastOrNull()
        if (last != null && last.end == start) last.end = end
        else interruptions.add(WatchPeriod(start, end))
        if (interruptions.last().duration > longestUnavailable) longest = interruptions.last()
    }
    val label get() = percentage(positive, known)
    fun rate(duration: Long) = WatchRate(positive, known, duration)
}

/** The two extremes assign all missing time to unavailable or available respectively. */
internal data class WatchRate(val positive: Long, val known: Long, val duration: Long) {
    val label get() = percentage(positive, known)
    val missing get() = duration - known

    // Round outwards. Ignore the sub-second delay before the first reading in the display.
    val rangeLabel: String? get() {
        if (known == 0L || missing < 1000L) return null
        val low = positive * 1000 / duration
        val high = 1000 - (known - positive) * 1000 / duration
        return "${low / 10}.${low % 10}%–${high / 10}.${high % 10}%"
    }

    fun changeFrom(before: WatchRate): Double? {
        if (known == 0L || before.known == 0L) return null
        return (positive.toDouble() / known - before.positive.toDouble() / before.known) * 100
    }

    fun overlaps(before: WatchRate): Boolean =
        (positive + missing) * before.duration >= before.positive * duration &&
        (before.positive + before.missing) * duration >= positive * before.duration
}

/** Keep only the numbers needed in History, never eight full timelines. */
internal class NetworkOverview(log: WatchLog) {
    val config = log.config
    val rate = log.validated.rate(log.duration)
    val periods = log.validated.interruptions.size
    val longest = log.validated.longestUnavailable
    val gaps = log.gapCount
    val early = log.endsEarly
    val marks = log.marks.size
    val updates = if (config.changes) log.words.updateSummary(log) else null
    val reviewCount = if (config.changes && !log.changesUnavailable) log.changeWindows().count { it.betweenValidations } else null
}

/** The default network visible to the app is independent of the IMS registration path. */
internal class WatchNetwork {
    val ims = WatchDuration()
    val wifi = WatchDuration()
    val validated = WatchDuration()
    val unvalidated = mutableMapOf<Connection, Long>()
    val paths = mutableMapOf<String, Long>()
    var duration = 0L
        private set

    fun add(point: WatchPoint, end: Long) {
        val delta = end - point.elapsed
        duration += delta
        validated.add(point.validated, point.elapsed, end)
        if (point.validated == false) {
            val state = checkNotNull(point.validation)
            unvalidated[state] = unvalidated.getOrDefault(state, 0L) + delta
        }
        ims.add(point.registered, point.elapsed, end)
        wifi.add(point.wifi, point.elapsed, end)
        if (point.registered == true) {
            val path = point.registration
            paths[path] = paths.getOrDefault(path, 0L) + delta
        }
    }

    fun pathSummary(words: WatchText) = paths.toList().sortedByDescending { it.second }
        .joinToString(" · ") { "${words.path(it.first)} ${words.time(it.second)}" }
}

/** Compare observed samples only. A VPN may already be using Wi-Fi underneath. */
internal class WifiTransitions(private val networkOnly: Boolean, private val words: WatchText) {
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

    val title get() = if (networkOnly) words("切入 Wi-Fi 后的系统验证", "Wi-Fi to Android validation")
        else words("切入 Wi-Fi 后的语音能力", "Wi-Fi to voice availability")
    val firstLabel get() = if (networkOnly) words("首次读数已验证", "Already validated") else words("首次读数可用", "Already available")
    val laterLabel get() = if (networkOnly) words("稍后通过验证", "Validated later") else words("稍后可用", "Available later")
    val readyLabel get() = if (networkOnly) words("系统通过验证", "Validated") else words("WLAN 语音可用", "Voice available")
    val summary get() = words("切入 Wi-Fi $total 次 · $firstLabel $immediate 次 · $laterLabel $delayed 次 · 未确认 $unresolved 次",
        "Wi-Fi switches $total · $firstLabel $immediate · $laterLabel $delayed · Unconfirmed $unresolved")
}

internal fun percentage(n: Long, total: Long): String {
    if (total == 0L) return "—"
    return percentLabel(n * 100.0 / total)
}

private fun percentLabel(value: Double): String {
    // A single missed 5 s interval in 8 h should still be visible at one decimal place.
    if (value > 0 && value < 0.05) return "<0.1%"
    if (value < 100 && value >= 99.95) return ">99.9%"
    return String.format(Locale.ROOT, "%.1f%%", value)
}

/** A hypothetical time split never replaces the observed validation rate. */
internal class ValidationMix(val wifi: WatchRate, val mobile: WatchRate) {
    private val known = wifi.known + mobile.known
    val observed = percentage(wifi.positive + mobile.positive, known)

    fun atTimesOf(baseline: ValidationMix): String {
        val onWifi = wifi.positive.toDouble() * baseline.wifi.known / wifi.known
        val onMobile = mobile.positive.toDouble() * baseline.mobile.known / mobile.known
        return percentLabel(100 * (onWifi + onMobile) / baseline.known)
    }
}

internal fun span(ms: Long): String = when {
    ms >= 3600000 -> "${ms / 3600000} 小时 ${ms / 60000 % 60} 分"
    ms >= 60000 -> "${ms / 60000} 分 ${ms / 1000 % 60} 秒"
    else -> "${ms / 1000} 秒"
}

internal data class WatchConfig @JvmOverloads constructor(val at: Long, val slot: Int, val interval: Int,
    val minutes: Int, val radio: Boolean, val grid: Boolean, val changes: Boolean = false,
    val recordedWith: String? = null) {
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
        .put("changes", changes).put("recordedWith", recordedWith)

    companion object {
        const val NETWORK_ONLY = -1

        fun parse(header: JSONObject) = WatchConfig(header.getLong("at"), header.getInt("slot"),
            header.getInt("interval"), header.getInt("minutes"), header.getBoolean("radio"), header.getBoolean("grid"),
            header.optBoolean("changes"), header.opt("recordedWith") as? String)
    }
}

/** Intervals are measured using elapsedRealtime. Unknown readings and long sleep gaps do not imply outages. */
internal class WatchLog @JvmOverloads constructor(val config: WatchConfig, val words: WatchText = WatchText.ZH) {
    val points = ArrayList<WatchPoint>()
    val events = ArrayList<WatchEvent>()
    val updates = ArrayList<WatchUpdate>()
    val marks = ArrayList<Long>()
    var changesUnavailable = false
        private set
    val ims = WatchDuration()
    val wifi = WatchDuration()
    val cross = WatchDuration()
    val connected = WatchDuration()
    val validated = WatchDuration()
    val networks = mutableMapOf<String, WatchNetwork>()
    val returns = WifiTransitions(config.networkOnly, words)
    val multiple = WatchDuration()
    val bands = mutableMapOf<String, Long>()
    val combinations = mutableMapOf<String, Int>()
    private var conflicts = 0
    val bandNotice get() = if (conflicts == 0) null else
        words("$conflicts 条主服务观测的频点超出所报频段的下行范围。保留原始读数，未将其计入频段驻留。",
            "$conflicts primary readings outside the reported downlink band. Kept in the timeline and excluded from band time.")
    var handovers = 0
    var unknownGap = 0L
    var longestInterval = 0L
        private set
    val gaps = ArrayList<WatchPeriod>()
    val gapCount get() = gaps.size
    val duration get() = points.lastOrNull()?.elapsed ?: 0L
    // Only network recordings schedule a final reading at the limit.
    val endsEarly get() = duration + (if (config.networkOnly) 0L else config.interval * 1000L) < config.minutes * 60_000L
    val latest get() = points.lastOrNull()

    fun readRecord(row: JSONObject) {
        when {
            row.has("marked_ms") -> marks.add(row.getLong("marked_ms"))
            row.has("observed_ms") -> updates.add(WatchUpdate.parse(row))
            row.optBoolean("changesUnavailable") -> changesUnavailable = true
            else -> add(WatchPoint(row))
        }
    }

    fun add(next: WatchPoint) {
        val last = latest
        points.add(next)
        conflicts += next.cells.count { it.bandConflict }
        if (next.combination != null && (next.carriers ?: 0) > 1) {
            combinations[next.combination] = (combinations[next.combination] ?: 0) + 1
        }
        if (last == null) return
        val dt = next.elapsed - last.elapsed
        longestInterval = maxOf(longestInterval, dt)
        val continuous = config.continuous(dt)
        returns.observe(last, next, continuous)
        if (!continuous) {
            if (dt > 0) {
                gaps.add(WatchPeriod(last.elapsed, next.elapsed))
                unknownGap += dt
                // The timestamp marks the start. Seek inside the gap, not to either valid reading.
                events.add(WatchEvent(last.elapsed, words("采集空档 ", "Sampling gap · ") + words.time(dt),
                    setOf(WatchChange.GAP), last.elapsed + dt / 2))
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
        if (last.route != next.route) change(WatchChange.NETWORK, "${words.route(last.route)} → ${words.route(next.route)}")
        if (last.validation != next.validation) {
            change(WatchChange.VALIDATION, "${words.validation(last)} → ${words.validation(next)}")
        }
        if (last.voice != next.voice) change(WatchChange.CALL, "${words.voice(last)} → ${words.voice(next)}")
        if (last.wifi != next.wifi || last.cross != next.cross) change(WatchChange.CALL, words.capabilities(next))
        for (old in last.cells) {
            val cell = next.cells.singleOrNull { it.rat == old.rat } ?: continue
            if (old.band != null && !old.bandConflict) bands[old.band] = bands.getOrDefault(old.band, 0L) + dt
            val newIdentity = old.alias != null && cell.alias != null && old.alias != cell.alias
            val newChannel = old.channel != null && cell.channel != null && old.channel != cell.channel
            if (newIdentity || newChannel) {
                if (newIdentity) handovers++
                change(WatchChange.CELL, "${old.label(words)} → ${cell.label(words)}")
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

    val metrics get() = if (config.networkOnly) listOf(words("有默认网络", "Default network visible") to connected,
        words("系统已验证", "Android validated") to validated)
        else listOf(words("IMS 注册", "IMS registered") to ims, words("WLAN 语音", "Wi-Fi voice") to wifi,
            words("跨卡语音", "Cross-SIM voice") to cross)

    // Return only totals so comparing a long session doesn't retain the other timeline.
    fun rates() = metrics.map { (title, data) -> title to data.rate(duration) }

    fun validationMix(): ValidationMix? {
        if (!config.networkOnly) return null
        val wifi = networks["Wi-Fi"]?.validated ?: return null
        val mobile = networks["移动网络"]?.validated ?: return null
        // Include all known time or skip the estimate, even if a third route was brief.
        if (wifi.known == 0L || mobile.known == 0L || wifi.known + mobile.known != validated.known) return null
        return ValidationMix(wifi.rate(wifi.known), mobile.rate(mobile.known))
    }

    private fun longest(data: WatchDuration) = when (data) {
        connected -> words("最长未见默认网络", "Longest period without a default network")
        validated -> words("最长未通过验证", "Longest unvalidated period")
        ims -> words("最长未注册", "Longest unregistered period")
        else -> words("最长不可用", "Longest unavailable period")
    }

    private fun known(data: WatchDuration) = "${data.label} · " + words("已知 ", "Known ") + words.time(data.known)

    private fun StringBuilder.appendRange(data: WatchDuration) {
        data.rate(duration).rangeLabel?.let {
            appendLine("  " + words("含未知时段的全程范围", "Full-session range including unknown time") + "  $it")
        }
    }

    private fun sessionLength() = words("采集 ${words.time(duration)} · ${points.size} 次 · 间隔 ${config.interval} 秒",
        "${words.time(duration)} · ${points.size} readings · ${config.interval} s interval")

    // Share the sampling cadence independently of the network, radio and clock-time data.
    fun samplingSummary() = buildString {
        fun seconds(ms: Long) = String.format(Locale.ROOT, "%.3f", ms / 1000.0) + words(" 秒", " s")
        val kind = if (config.networkOnly) words("本机网络", "Network") else "IMS"
        appendLine(words("$kind · 上限 ${config.minutes} 分钟 · 每 ${config.interval} 秒",
            "$kind · ${config.minutes} min limit · ${config.interval} s interval"))
        append(words("读数 ${points.size} 次", "Readings ${points.size}"))
        if (config.networkOnly) {
            // The network recorder samples both the start and the duration limit.
            val target = config.minutes * 60 / config.interval + 1
            append(words(" · 全程计划 $target 次", " · Full run target $target"))
        }
        appendLine()
        if (points.isEmpty()) return@buildString
        appendLine(words("首次读数距开始 ", "First reading at +") + seconds(points.first().elapsed))
        appendLine(words("末次读数距开始 ", "Last reading at +") + seconds(duration))
        if (points.size < 2) return@buildString
        appendLine(words("相邻读数最长间隔 ", "Longest interval ") + seconds(longestInterval))
        append(words("采样空档 $gapCount 次 · 合计 ", "Gaps $gapCount · Total ") + seconds(unknownGap))
    }

    // Build the feedback preview from aggregate counters only. Never redact a full timeline.
    fun feedbackStats() = buildString {
        appendLine(sessionLength())
        appendLine(words("采集空档 ", "Sampling gaps ") + words.time(unknownGap))
        for ((title, data) in metrics) {
            appendLine("$title  ${known(data)}")
            appendRange(data)
            if (data.longestUnavailable > 0) {
                appendLine("  ${longest(data)}  ${words.time(data.longestUnavailable)}")
            }
        }
        networks["Wi-Fi"]?.let {
            val metric = if (config.networkOnly) it.validated else it.wifi
            val title = if (config.networkOnly) words("Wi-Fi 下的系统已验证", "Validated on Wi-Fi")
                else words("Wi-Fi 下的WLAN 语音", "Voice on Wi-Fi")
            appendLine("$title  ${known(metric)}")
        }
        if (returns.total > 0) appendLine(returns.summary)
    }

    fun report() = buildString {
        appendLine(words("Pixel 助手 4", "Pixel Helper 4") + " · ${displayTime(config.at, true)} · ${words.label(config)}")
        appendLine(sessionLength())
        for ((title, data) in metrics) {
            appendLine("$title  ${known(data)} · " + words("未知 ", "Unknown ") + words.time(duration - data.known))
            appendRange(data)
            if (data.longestUnavailable > 0) {
                val from = config.at + data.longestStart
                val to = from + data.longestUnavailable
                appendLine("  ${longest(data)}  ${words.time(data.longestUnavailable)} · ${displayTime(from)} → ${displayTime(to)}")
            }
        }
        appendLine(words("未知与长间隔未计入在线率。采集空档合计 ", "Unknown time is excluded from rates. Sampling gaps ") + words.time(unknownGap))
        if (networks.isNotEmpty()) {
            appendLine(if (config.networkOnly) words("按助手可见的默认网络对照 · 系统验证无法保证特定网站可用",
                "By visible network · Validation cannot guarantee access to a specific site")
                else words("按默认网络对照 · IMS 注册路径无法证明实际通话走向",
                    "By default network · IMS registration cannot confirm the path of a call"))
            for ((route, network) in networks) {
                appendLine("${words.route(route)}  ${words.time(network.duration)}")
                if (config.networkOnly) appendLine("  " + words("系统已验证 ", "Validated ") + known(network.validated))
                else appendLine("  IMS ${known(network.ims)} · " + words("WLAN 语音 ", "Wi-Fi voice ") + known(network.wifi))
                if (network.paths.isNotEmpty()) appendLine("  " + words("注册路径  ", "IMS paths  ") + network.pathSummary(words))
            }
        }
        if (returns.total > 0) {
            appendLine(returns.summary)
            if (returns.longest > 0) {
                val from = config.at + returns.longestStart
                val label = words("从切入到首次观察到${returns.readyLabel}，最长", "Longest observed wait · ${returns.readyLabel}")
                appendLine("  $label ${words.time(returns.longest)} · ${displayTime(from)} → ${displayTime(from + returns.longest)}")
            }
        }
        if (config.radio) {
            appendLine(words("多载波  ", "Multiple carriers  ") + known(multiple))
            appendLine(words("同制式主小区变化 $handovers 次", "Primary cell changes within a radio type · $handovers"))
            bandNotice?.let { appendLine(it) }
            for ((key, value) in bands.toList().sortedByDescending { it.second }) appendLine("$key  ${words.time(value)}")
            for ((key, count) in combinations.toList().sortedByDescending { it.second }) appendLine("$key  $count" + words(" 次", ""))
        }
        appendLine()
        for (change in events) appendLine("${displayTime(config.at + change.at)}  ${change.text}")
        if (config.changes) {
            appendLine()
            appendLine(words("网络变化补记 · 收到通知的相对时刻，不参与定时统计",
                "Network changes · Receipt times since start, excluded from scheduled statistics"))
            appendLine(words.updateSummary(this@WatchLog))
            for (update in updates) appendLine("${elapsedStamp(update.elapsed)}  ${words.caption(update.route, update.state)}")
        }
        if (config.networkOnly) appendLine(words("网络受限时助手也可能看不到默认网络。未主动联网检测，未保存网络名称或地址。",
            "Android may hide the default network from a restricted app. No probes sent. No network names or addresses stored."))
        else appendLine(words("小区编号仅供本次对照。未包含实际小区 ID、PCI、位置或 SIM 标识。",
            "Cell aliases apply only to this session. Actual cell IDs, PCI, location and SIM identifiers are omitted."))
    }

    // Build a portable network timeline from public fields. Never serialize the archive header or marks.
    fun networkReplay(): String {
        check(config.networkOnly)
        val readings = JSONArray()
        for (point in points) readings.put(JSONObject().put("ms", point.elapsed)
            .put("network", point.route).put("validation", point.validation?.name))
        val changes = JSONArray()
        for (update in updates) changes.put(update.json())
        return JSONObject().put("format", "pixel-helper-network-v1").put("interval_s", config.interval)
            .put("readings", readings).put("updates", changes).toString()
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
