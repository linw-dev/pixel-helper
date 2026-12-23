package cn.lin.wificalling

import org.json.JSONArray
import org.json.JSONObject

/** A primary cell is usable only when the radio identified one unambiguous, fresh measurement. */
internal class PrimarySignal private constructor(cell: JSONObject, val time: Long) {
    val channel = cell.measurement("channel")
    val pci = cell.measurement("pci")
    val rsrp = cell.measurement("rsrp")
    val rsrq = cell.measurement("rsrq")
    val sinr = cell.measurement("sinr")

    fun value(metric: SignalMetric) = when (metric) {
        SignalMetric.RSRP -> rsrp
        SignalMetric.RSRQ -> rsrq
        SignalMetric.SINR -> sinr
    }

    companion object {
        fun read(cells: JSONArray, rat: String, now: Long): PrimarySignal? {
            var primary: JSONObject? = null
            for (i in 0 until cells.length()) {
                val cell = cells.optJSONObject(i) ?: continue
                if (cell.optString("rat") != rat || cell.optString("source") != "cellInfo" ||
                    cell.optString("connectionStatus") != "primary") continue
                if (primary != null) return null
                primary = cell
            }
            val cell = primary ?: return null
            val measured = (cell.opt("timestampMs") as? Number)?.toLong() ?: return null
            if (measured < 0 || measured > now || now - measured > 5_000) return null
            return PrimarySignal(cell, measured)
        }
    }
}

internal fun JSONObject.measurement(key: String): Int? =
    (opt(key) as? Number)?.toInt()?.takeUnless { it == Int.MAX_VALUE }

internal enum class SignalMetric(val unit: String) { RSRP("dBm"), RSRQ("dB"), SINR("dB") }

/** At most one minute of primary observations, held in memory for the selected SIM only. */
internal class SignalTimeline {
    class Point(val signal: PrimarySignal, val joined: Boolean, val changed: Boolean)

    class Track(val rat: String) {
        private val history = ArrayDeque<Point>()
        val points: List<Point> get() = history
        var current: PrimarySignal? = null
            private set
        var cached = false
            private set
        private var gap = true

        fun update(next: PrimarySignal?, now: Long, interval: Long) {
            while (history.isNotEmpty() && history.first().signal.time < now - WINDOW) history.removeFirst()
            val previous = history.lastOrNull()?.signal
            cached = next != null && previous?.time == next.time
            if (next == null || previous != null && next.time <= previous.time) {
                current = if (cached) previous else null
                gap = true
                return
            }
            current = next
            val contiguous = !gap && previous != null && next.time - previous.time <= interval * 2 + 500
            val changed = contiguous && (
                previous.channel != null && next.channel != null && previous.channel != next.channel ||
                previous.pci != null && next.pci != null && previous.pci != next.pci)
            history.addLast(Point(next, contiguous && !changed, changed))
            if (history.size > 120) history.removeFirst()
            gap = false
        }

        fun split() { gap = true }

        fun clear() {
            history.clear()
            current = null
            cached = false
            gap = true
        }
    }

    val tracks = listOf(Track("LTE"), Track("NR"))
    var end = 0L
        private set
    private var sub = -1

    fun add(snapshot: JSONObject, now: Long, interval: Long) {
        val nextSub = snapshot.optInt("subId", -1)
        if (sub != nextSub) clear()
        sub = nextSub
        end = now
        val cells = snapshot.optJSONArray("cells")
        for (track in tracks) {
            track.update(cells?.let { PrimarySignal.read(it, track.rat, now) }, now, interval)
        }
    }

    fun split() = tracks.forEach { it.split() }

    fun clear() {
        tracks.forEach { it.clear() }
        end = 0
        sub = -1
    }

    companion object { const val WINDOW = 60_000L }
}
