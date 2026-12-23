package cn.lin.wificalling

import org.json.JSONObject
import java.util.Locale

/** A bounded, in-memory series of fresh primary CellInfo observations for one SIM. */
class SignalComparison {
    private val samples = ArrayList<Sample>()
    private var baseline = ArrayList<Sample>()
    private val lastTimestamp = longArrayOf(-1, -1)
    private var selectedSub = -1
    private var startedAt = 0L
    private var limitMs = 60_000L
    private var checkedAt = 0L
    private var active = false
    private var reads = 0
    private var fresh = 0
    private var repeats = 0
    private var baselineIsCurrent = false

    @JvmOverloads fun start(subId: Int, nowMs: Long, seconds: Int = 60) {
        require(seconds in 1..60)
        limitMs = seconds * 1000L
        if (selectedSub != subId) baseline.clear()
        selectedSub = subId
        startedAt = nowMs
        reads = 0
        fresh = 0
        repeats = 0
        checkedAt = nowMs
        samples.clear()
        lastTimestamp[0] = -1
        lastTimestamp[1] = -1
        baselineIsCurrent = false
        active = true
    }

    fun recording(): Boolean = active
    fun subId(): Int = selectedSub
    fun hasSamples(): Boolean = samples.isNotEmpty()
    fun hasBaseline(): Boolean = baseline.isNotEmpty()
    val count get() = samples.size
    val readSummary get() = "读取 $reads 次，$fresh 次有新测量" +
        (if (repeats > 0) "，$repeats 次重复缓存" else "") +
        (if (reads > fresh + repeats) "，${reads - fresh - repeats} 次无可用主服务测量" else "")
    val targetSeconds get() = (limitMs / 1000L).toInt()
    val durationSeconds get() = ((checkedAt - startedAt).coerceIn(0L, limitMs) / 1000).toInt()
    fun remainingMs(nowMs: Long) = (limitMs - (nowMs - startedAt)).coerceIn(0L, limitMs)
    val canSaveBaseline get() = hasSamples() && !baselineIsCurrent

    data class Channel @JvmOverloads constructor(val technology: String, val number: Int, val pci: Int? = null) {
        val label get() = "$technology $number"
        val reportLabel get() = if (pci == null) label else "$label（已按单一 PCI 筛选，编号省略）"
    }

    class Scope(val channel: Channel?, val current: Int, val previous: Int) {
        val label get() = channel?.pci?.let { "PCI $it" } ?: channel?.label ?: "全部频点"
    }

    val comparing get() = hasBaseline() && !baselineIsCurrent

    /** Show both sides of a switch, including a channel or PCI seen only in the baseline. */
    fun scopes(): List<Scope> = scopesAt(null)

    fun pciScopes(channel: Channel): List<Scope> = scopesAt(channel)

    private fun scopesAt(parent: Channel?): List<Scope> {
        val current = selected(samples, parent)
        val prior = if (comparing) selected(baseline, parent) else emptyList()
        fun counts(values: List<Sample>) = values.mapNotNull { sample ->
            if (parent == null) sample.frequency
            else sample.pci?.let { parent.copy(pci = it) }
        }.groupingBy { it }.eachCount()
        val now = counts(current)
        val before = counts(prior)
        val all = Scope(parent, current.size, prior.size)
        val children = (now.keys + before.keys).map { key -> Scope(key, now[key] ?: 0, before[key] ?: 0) }
            .sortedWith(compareByDescending<Scope> { it.current > 0 && it.previous > 0 }
                .thenByDescending { it.current }.thenByDescending { it.previous })
        return listOf(all) + children
    }

    private fun selected(values: List<Sample>, channel: Channel?): List<Sample> {
        if (channel == null) return values
        val frequency = channel.copy(pci = null)
        return values.filter { it.frequency == frequency && (channel.pci == null || channel.pci == it.pci) }
    }

    internal class Summary(val name: String, val unit: String, val current: Stats, val prior: Stats) {
        val difference = if (current.count > 0 && prior.count > 0) current.mean() - prior.mean() else null
        val delta get() = difference?.let { signed(it) + " dB" }
    }

    /** The on-screen ranges, TXT summary and CSV always use the same selected observations. */
    internal fun summary(channel: Channel?): List<Summary> {
        val current = selected(samples, channel)
        val before = if (comparing) selected(baseline, channel) else emptyList()
        val rows = mutableListOf<Summary>()
        for (rat in RATS.indices) for (index in METRICS.indices) {
            val now = stats(current, rat, index)
            val prior = stats(before, rat, index)
            if (now.count == 0 && prior.count == 0) continue
            rows.add(Summary("${RATS[rat]} ${METRICS[index]}", if (index == 0) "dBm" else "dB", now, prior))
        }
        return rows
    }

    /** CSV is built only from fixed labels and integers. Missing values remain empty. */
    fun csv(channel: Channel?): String = buildString {
        append("series,technology,elapsed_ms,channel,rsrp_dbm,rsrq_db,sinr_db\r\n")
        fun appendRows(name: String, values: List<Sample>) {
            for (sample in selected(values, channel)) {
                append(name).append(',').append(RATS[sample.rat]).append(',').append(sample.elapsed)
                append(',').append(sample.channel ?: "")
                for (reading in sample.metrics) append(',').append(reading ?: "")
                append("\r\n")
            }
        }
        if (comparing) appendRows("baseline", baseline)
        appendRows("current", samples)
    }

    /** Returns true only when at least one new observation was accepted. */
    fun add(snapshot: JSONObject?, nowMs: Long): Boolean {
        if (!active) return false
        checkedAt = maxOf(checkedAt, nowMs)
        if (nowMs - startedAt >= limitMs) { stop(nowMs); return false }
        if (snapshot == null || snapshot.optInt("subId", -1) != selectedSub) return false
        reads++
        val cells = snapshot.optJSONArray("cells") ?: return false
        var added = false
        var repeated = false
        for (rat in RATS.indices) {
            val primary = PrimarySignal.read(cells, RATS[rat], nowMs) ?: continue
            if (primary.time < startedAt) continue
            if (primary.time == lastTimestamp[rat]) repeated = true
            if (primary.time <= lastTimestamp[rat]) continue
            samples.add(Sample(rat, primary.time - startedAt, primary.channel, primary.pci,
                primary.rsrp, primary.rsrq, primary.sinr))
            lastTimestamp[rat] = primary.time
            added = true
        }
        // LTE and NR may both be reported in a single poll. Count the poll once.
        if (added) fresh++ else if (repeated) repeats++
        if (fresh == MAX_READS) stop(nowMs)
        return added
    }

    fun stop() { active = false }

    fun stop(nowMs: Long) {
        if (active) checkedAt = maxOf(checkedAt, nowMs)
        active = false
    }

    fun saveBaseline() {
        if (!hasSamples()) return
        stop()
        baseline = ArrayList(samples)
        baselineIsCurrent = true
    }

    fun clear() {
        active = false
        selectedSub = -1
        reads = 0
        fresh = 0
        repeats = 0
        startedAt = 0
        checkedAt = 0
        samples.clear()
        baseline.clear()
        baselineIsCurrent = false
        lastTimestamp[0] = -1
        lastTimestamp[1] = -1
    }

    fun report() = report(null)

    fun report(channel: Channel?): String {
        val samples = selected(this.samples, channel)
        val baseline = selected(this.baseline, channel)
        val out = StringBuilder("Pixel 助手 4 · 主服务信号对比\n")
        out.append("统计范围  ").append(channel?.reportLabel ?: "全部频点").append('\n')
        out.append("状态：").append(if (active) "采集中" else "已停止")
            .append("\n采集时长：").append(decimal(minOf(limitMs, maxOf(0L, checkedAt - startedAt)) / 1000.0))
            .append(" 秒（截至最近读取或停止）\n有效观测：").append(samples.size).append(" 条\n")
            .append("本次全部频点  ").append(readSummary).append('\n')
            .append("只统计明确主服务 LTE / NR，测量年龄不超过 5 秒且不早于采集开始；同一缓存测量不重复计数。本次上限 $targetSeconds 秒、$MAX_READS 次有效读取。\n")
        for (rat in RATS.indices) {
            if (channel == null || RATS[rat] == channel.technology) appendStats(out, rat, samples, channel == null)
        }
        if (hasBaseline()) {
            out.append("\n同 SIM 基准对比\n")
            if (baselineIsCurrent) out.append("本次已保存为基准；开始下一次采集后显示均值变化。\n")
            else {
                out.append("基准观测：").append(baseline.size).append(" 条；变化 = 本次均值 − 基准均值。\n")
                for (rat in RATS.indices) {
                    if (channel != null && RATS[rat] != channel.technology) continue
                    if (baseline.any { it.rat == rat }) appendStats(out, rat, baseline, channel == null, "基准 ")
                    out.append(RATS[rat]).append('：')
                    for (metric in METRICS.indices) {
                        if (metric > 0) out.append("；")
                        val current = stats(samples, rat, metric)
                        val before = stats(baseline, rat, metric)
                        out.append(METRICS[metric]).append(" 均值变化 ")
                        if (current.count == 0 || before.count == 0) out.append("未知")
                        else out.append(signed(current.mean() - before.mean())).append(" dB")
                    }
                    out.append('\n')
                }
                out.append("两次采集的小区和环境可能不同，均值变化不能单独归因于某项设置。\n")
            }
        } else out.append("\n尚未保存基准；可将本次采集保存为基准，再在同一 SIM 开始下一次采集。\n")

        out.append("\n时间序列（按读取顺序；时间为相对开始的测量时间）\n")
        if (samples.isEmpty()) out.append("未知：尚无符合条件的新鲜主服务观测。\n")
        for (sample in samples) {
            out.append('+').append(decimal(sample.elapsed / 1000.0)).append("s ").append(RATS[sample.rat])
                .append(" 频点 ").append(value(sample.channel))
            for (metric in METRICS.indices)
                out.append(" | ").append(METRICS[metric]).append(' ').append(value(sample.metrics[metric]))
            out.append('\n')
        }
        out.append("\n频点变化仅反映采样时观测到的主频点变化，不是完整小区切换次数。CA 辅载波与邻区不纳入统计，NR 频点是载波中心编号，不代表 SSB 锁频编号。\n")
            .append("RSRP 单位为 dBm，RSRQ / SINR 为 dB；NR 使用 SS 测量。强度和质量不代表网速。数据只保留在本次应用内存中。\n")
        return out.toString()
    }

    private fun appendStats(out: StringBuilder, rat: Int, samples: List<Sample>, allChannels: Boolean, prefix: String = "") {
        val channels = LinkedHashMap<Int, Int>()
        var count = 0
        var unknownChannels = 0
        var changes = 0
        var comparisons = 0
        var previous: Int? = null
        for (sample in samples) if (sample.rat == rat) {
            count++
            if (sample.channel == null) { unknownChannels++; previous = null; continue }
            val occurrences = channels[sample.channel]
            channels[sample.channel] = if (occurrences == null) 1 else occurrences + 1
            if (previous != null) { comparisons++; if (previous != sample.channel) changes++ }
            previous = sample.channel
        }
        out.append('\n').append(prefix).append(RATS[rat]).append(" 主服务：").append(count).append(" 条观测\n主频点分布：")
        if (channels.isEmpty()) out.append("未知")
        else {
            var first = true
            for ((channel, occurrences) in channels) {
                if (!first) out.append("，")
                first = false
                out.append(channel).append(" × ").append(occurrences)
            }
        }
        if (unknownChannels > 0) out.append("（另有 ").append(unknownChannels).append(" 条频点未知）")
        if (allChannels) out.append("\n观测到主频点变化：").append(if (comparisons == 0) "未知（可比较观测不足）" else "$changes 次").append('\n')
        for (metric in METRICS.indices) {
            val stats = stats(samples, rat, metric)
            out.append(METRICS[metric]).append('：')
            if (stats.count == 0) out.append("未知（未上报）")
            else out.append(stats.min).append(" ～ ").append(stats.max).append("；均值 ")
                .append(decimal(stats.mean())).append(if (metric == 0) " dBm" else " dB")
                .append("（").append(stats.count).append(" 条有效值）")
            out.append('\n')
        }
    }

    private class Sample(val rat: Int, val elapsed: Long, val channel: Int?, val pci: Int?, rsrp: Int?, rsrq: Int?, sinr: Int?) {
        val metrics = arrayOf(rsrp, rsrq, sinr)
        val frequency = channel?.let { Channel(RATS[rat], it) }
    }

    internal class Stats {
        var count = 0
        var min = Int.MAX_VALUE
        var max = Int.MIN_VALUE
        var total = 0L
        fun add(value: Int) { count++; total += value; min = minOf(min, value); max = maxOf(max, value) }
        fun mean(): Double = total.toDouble() / count
        fun label() = decimal(mean())
    }

    companion object {
        private const val MAX_READS = 60
        private val RATS = arrayOf("LTE", "NR")
        private val METRICS = arrayOf("RSRP", "RSRQ", "SINR")

        private fun stats(values: List<Sample>, rat: Int, metric: Int): Stats {
            val stats = Stats()
            for (sample in values) if (sample.rat == rat && sample.metrics[metric] != null)
                stats.add(sample.metrics[metric]!!)
            return stats
        }

        private fun value(value: Int?): String = value?.toString() ?: "未知"
        private fun decimal(value: Double): String = String.format(Locale.ROOT, "%.1f", value)
        private fun signed(value: Double): String = if (kotlin.math.abs(value) < .05) "0.0" else String.format(Locale.ROOT, "%+.1f", value)
    }
}
