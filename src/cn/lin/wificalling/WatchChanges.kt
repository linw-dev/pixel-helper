package cn.lin.wificalling

import org.json.JSONObject
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale

internal const val REPLAY_WINDOW = 300_000
internal val WatchLog.canZoom get() = duration >= REPLAY_WINDOW + config.interval * 1000

internal data class WatchPeak(val center: Long, val duration: Long)

/** Slide over disjoint periods. The final period may extend beyond the five-minute window. */
internal fun peakTime(periods: List<WatchPeriod>): WatchPeak? {
    var best: WatchPeak? = null
    var right = 0
    var sum = 0L
    for (period in periods) {
        val until = period.start + REPLAY_WINDOW
        while (right < periods.size && periods[right].start < until) sum += periods[right++].duration
        val end = periods[right - 1].end
        val time = sum - (end - until).coerceAtLeast(0)
        if (time > (best?.duration ?: 0)) best = WatchPeak((period.start + minOf(end, until)) / 2, time)
        sum -= period.duration
    }
    return best
}

/** Marks and callbacks count as instants. Leave entries after the last reading in their own lists. */
internal fun WatchLog.busiestTimes(times: List<Long>): List<Long> {
    var first = 0
    var best = emptyList<Long>()
    for ((i, at) in times.withIndex()) {
        if (at > duration) break
        while (at - times[first] > REPLAY_WINDOW) first++
        if (i - first + 1 > best.size) best = times.subList(first, i + 1)
    }
    return best
}

/** A callback marks receipt of a change. Only scheduled readings have an "ms" field. */
internal data class WatchUpdate(val elapsed: Long, val route: String, val state: Connection) {
    fun json() = JSONObject().put("observed_ms", elapsed).put("network", route).put("validation", state.name)

    companion object {
        const val LIMIT = 1000
        fun parse(row: JSONObject) = WatchUpdate(row.getLong("observed_ms"), row.getString("network"),
            Connection.valueOf(row.getString("validation")))
    }
}

/** Ignore the initial notification and capability changes unrelated to transport or validation. */
internal class NetworkUpdates(first: WatchPoint) {
    private var previous = first.route to first.validation
    private var count = 0
    val full get() = count >= WatchUpdate.LIMIT

    fun receive(elapsed: Long, route: String, state: Connection): WatchUpdate? {
        val current = route to state
        if (full || current == previous) return null
        previous = current
        count++
        return WatchUpdate(elapsed, route, state)
    }
}

internal fun elapsedStamp(ms: Long) = String.format(Locale.ROOT, "+%02d:%02d:%02d.%03d",
    ms / 3600000, ms / 60000 % 60, ms / 1000 % 60, ms % 1000)

internal data class ChangeWindow(val before: WatchPoint?, val after: WatchPoint?,
                                val updates: List<WatchUpdate>, val gap: Boolean) {
    val reviewUpdate = if (gap || before?.validated != true || after?.validated != true) null
        else updates.firstOrNull {
            it.elapsed > before.elapsed && it.elapsed < after.elapsed &&
                it.state != Connection.VALID && it.state != Connection.BLOCKED && it.state != Connection.PENDING
        }
    val betweenValidations get() = reviewUpdate != null
}

// Use receipt times, not file order. The sampling thread may be finishing a write during a callback.
internal fun WatchLog.changeWindows() = updates.groupBy { update ->
    val index = points.binarySearchBy(update.elapsed) { it.elapsed }
    if (index >= 0) index else -index - 2
}.map { (index, changes) ->
    val before = points.getOrNull(index)
    val after = points.getOrNull(index + 1)
    ChangeWindow(before, after, changes, before != null && after != null && !config.continuous(after.elapsed - before.elapsed))
}

/** A user-supplied time is not a reading. Keep only the nearest updates inside its sampling interval. */
internal data class WatchMoment(val before: WatchPoint?, val after: WatchPoint?, val gap: Boolean,
                                val previousUpdate: WatchUpdate?, val nextUpdate: WatchUpdate?)

internal fun WatchLog.moment(ms: Long): WatchMoment {
    val index = points.binarySearchBy(ms) { it.elapsed }
    val before = points.getOrNull(if (index >= 0) index else -index - 2)
    val after = points.getOrNull(if (index >= 0) index else -index - 1)
    val gap = index < 0 && before != null && after != null && !config.continuous(after.elapsed - before.elapsed)
    return WatchMoment(before, after, gap,
        updates.lastOrNull { it.elapsed <= ms && (before == null || it.elapsed >= before.elapsed) },
        updates.firstOrNull { it.elapsed > ms && (after == null || it.elapsed < after.elapsed) })
}

private fun WatchLog.clockSecond(input: String, zone: ZoneId): Long? {
    // displayTime uses the device locale, while LocalTime parses ASCII digits.
    val text = input.trim().map { if (it.isDigit()) '0' + it.digitToInt() else it }.joinToString("")
    val clock = runCatching {
        LocalTime.parse(if (text.length == 6) text.chunked(2).joinToString(":") else text)
    }.getOrNull() ?: return null
    val start = Instant.ofEpochMilli(config.at)
    val dates = setOf(start.atZone(zone).toLocalDate(), start.plusMillis(duration).atZone(zone).toLocalDate())
    // The clock can repeat an hour. Never silently choose between two matches.
    return dates.flatMap { date ->
        val time = date.atTime(clock)
        zone.rules.getValidOffsets(time).map { time.toInstant(it).toEpochMilli() - config.at }
    }.singleOrNull { it in -999L..duration }
}

/** Match the second shown on screen, including a reading partway through that second. */
internal fun WatchLog.findTime(input: String, zone: ZoneId = ZoneId.systemDefault()): Long? {
    val from = clockSecond(input, zone) ?: return null
    val index = points.binarySearchBy(from) { it.elapsed }
    if (index >= 0) return from
    val next = points.getOrNull(-index - 1)
    return next?.elapsed?.takeIf { it < from + 1000 } ?: from.coerceAtLeast(0)
}

/** Keep exact clock boundaries even if a scheduled reading arrived later in that second. */
internal fun WatchLog.findRange(start: String, end: String, zone: ZoneId = ZoneId.systemDefault()): IntRange? {
    val from = clockSecond(start, zone)?.coerceAtLeast(0) ?: return null
    val to = clockSecond(end, zone) ?: return null
    return if (to > from) from.toInt()..to.toInt() else null
}

internal data class WatchWindow(val rate: WatchRate, val gap: Long, val wait: Long, val estimateFrom: Long?)

internal fun WatchLog.windowStats(window: IntRange): WatchWindow {
    val from = window.first.toLong()
    val to = window.last.toLong()
    val time = WatchDuration()
    var gap = 0L
    var estimateFrom: Long? = null
    for (i in 1 until points.size) {
        val before = points[i - 1]
        val next = points[i].elapsed
        if (next <= from) continue
        if (before.elapsed >= to) break
        val start = maxOf(from, before.elapsed)
        val end = minOf(to, next)
        // Test the original interval. Even a short overlap with a sampling gap stays unknown.
        if (!config.continuous(next - before.elapsed)) gap += end - start
        else {
            val state = if (config.networkOnly) before.validated else before.wifi
            time.add(state, start, end)
            if (state != null && before.elapsed < from && next >= to) estimateFrom = before.elapsed
        }
    }
    val wait = (points.first().elapsed - from).coerceIn(0, to - from)
    return WatchWindow(time.rate(to - from), gap, wait, estimateFrom)
}
