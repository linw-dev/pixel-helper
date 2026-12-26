package cn.lin.wificalling

import org.json.JSONObject
import java.util.Locale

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
    val betweenValidations = !gap && before?.validated == true && after?.validated == true &&
        updates.any { it.state != Connection.VALID && it.state != Connection.BLOCKED && it.state != Connection.PENDING }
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
