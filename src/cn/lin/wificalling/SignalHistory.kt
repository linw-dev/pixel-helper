package cn.lin.wificalling

import android.app.AlertDialog
import android.content.res.ColorStateList
import android.view.View
import android.widget.SeekBar
import java.util.Locale

/** Freeze a copy for the scrubber. Incoming measurements may still update the main view. */
internal fun MainActivity.reviewTrend() {
    val tracks = timeline.tracks.filter { it.points.isNotEmpty() }.map { it.rat to it.points.toList() }
    if (tracks.isEmpty()) {
        showHelp("主服务趋势", "尚无新鲜的主服务测量。系统提供单一 LTE 或 NR 主服务小区且带有有效时间戳时，才会生成曲线。")
        return
    }
    val end = timeline.end
    val metric = cellOptions.metric
    val body = column()
    val tabs = column()
    body.addView(tabs)
    val chart = SignalGraph(this)
    body.addView(chart, fill(top = 10).apply { height = dp(if (stackLabels) 172 else 148) })
    val summary = text("", 13, MUTED)
    body.addView(summary, fill(top = 8))
    val positionRow = row()
    val stamp = bold("", 14)
    positionRow.addView(stamp, flex())
    val jump = toolAction("") {}
    positionRow.addView(jump)
    body.addView(positionRow, fill(top = 4))
    val slider = SeekBar(this).apply {
        thumbTintList = ColorStateList.valueOf(GREEN)
        progressTintList = ColorStateList.valueOf(GREEN)
        minimumHeight = dp(48)
        contentDescription = "选择要回看的测量"
    }
    body.addView(slider, fill(top = 4))
    val readings = row()
    val values = SignalMetric.entries.mapIndexed { i, field ->
        val tile = column()
        tile.addView(text(field.name, 12, MUTED))
        val value = bold("", 16, INK)
        tile.addView(value, fill(top = 4))
        readings.addView(tile, flex(start = if (i > 0) 8 else 0))
        value
    }
    body.addView(readings, fill(top = 6, bottom = 6))
    val identifiers = text("", 14, MUTED)
    body.addView(identifiers, fill(top = 4))
    val difference = text("", 13, MUTED).apply {
        minLines = 2
        pad(this, 12, 9, 12, 9)
    }
    body.addView(difference, fill(top = 10))
    var selected = 0
    val query = button("查询这次测量的频点", false) {
        val (rat, samples) = tracks[selected]
        samples[slider.progress].signal.channel?.let { lookupChannel(rat, it) }
    }
    addFull(body, query)
    paragraph(body, "横向拖动曲线或滑块回看。橙圈标记连续观测间的频点或 PCI 变化，无法据此确定实际切换次数。")

    fun offset(sample: PrimarySignal) = String.format(Locale.getDefault(), "%.1f", (end - sample.time) / 1000.0)

    fun focus(position: Int) {
        val (rat, points) = tracks[selected]
        val point = points[position]
        val sample = point.signal
        stamp.text = "${position + 1} / ${points.size}  ·  距末次读取 ${offset(sample)} 秒"
        slider.stateDescription = stamp.text
        for ((i, field) in SignalMetric.entries.withIndex()) {
            values[i].text = CellPresentation.metric(sample.value(field), field.unit)
        }
        val channel = if (rat == "NR") "NR-ARFCN" else "EARFCN"
        identifiers.text = "$channel ${sample.channel ?: "未上报"}   ·   PCI ${sample.pci ?: "未上报"}"
        query.isEnabled = sample.channel != null
        val prev = points.getOrNull(position - 1)?.signal
        val change = prev != null && point.changed
        difference.setTextColor(if (change) WARN else INK)
        val color = if (change) WARN_TINT else SOFT
        if (difference.tag != color) {
            difference.background = surface(color, false, 14)
            difference.tag = color
        }
        difference.text = when {
            prev == null -> "这是回看范围内的首条测量。"
            !point.joined && !change -> "两次观测不连续，跳过差值计算。"
            else -> {
                val label = if (change) sample.changeFrom(prev) else "与上一条相比"
                val before = prev.value(metric)
                val after = sample.value(metric)
                val result = if (before == null || after == null) "${metric.name} 测量不全" else {
                    val diff = after - before
                    val delta = if (diff > 0) "+$diff" else diff.toString()
                    "${metric.name}  $before → $after ${metric.unit}  ·  $delta dB"
                }
                "$label\n$result"
            }
        }
        chart.select(sample.time)
    }

    fun seek(index: Int) {
        slider.progress = index
        focus(index)
    }
    chart.selectPoint = ::seek

    fun select(index: Int) {
        selected = index
        val (rat, points) = tracks[index]
        tabs.removeAllViews()
        if (tracks.size > 1) tabs.addView(segments(tracks.map { it.first }, index, ::select))
        else tabs.addView(bold("$rat  ·  ${metric.name}", 16, if (rat == "LTE") GREEN else IRIS))
        val valid = points.mapNotNull { it.signal.value(metric) }
        summary.text = if (valid.isEmpty()) "${metric.name} 未上报" else {
            val average = String.format(Locale.getDefault(), "%.1f", valid.average())
            "${metric.name}   ${valid.min()} ~ ${valid.max()} ${metric.unit}    ·    均值 $average"
        }
        chart.contentDescription = "$rat  ${summary.text}"
        chart.display(metric, end, if (rat == "LTE") points else emptyList(),
            if (rat == "NR") points else emptyList())
        val changes = (1 until points.size).filter { points[it].changed }.asReversed()
        jump.visibility = if (changes.isEmpty()) View.GONE else View.VISIBLE
        jump.text = "变化 ${changes.size} ›"
        jump.contentDescription = "定位频点或 PCI 变化，共 ${changes.size} 次"
        jump.setOnClickListener {
            if (changes.size == 1) seek(changes.first()) else {
                val labels = changes.map { i ->
                    val sample = points[i].signal
                    "${offset(sample)} 秒前  ·  ${sample.changeFrom(points[i - 1].signal)}"
                }.toTypedArray()
                AlertDialog.Builder(this).setTitle("$rat · 定位到变化")
                    .setItems(labels) { _, index -> seek(changes[index]) }
                    .setNegativeButton("取消", null).show()
            }
        }
        slider.max = points.lastIndex
        slider.isEnabled = points.size > 1
        seek(points.lastIndex)
    }
    slider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
        override fun onStartTrackingTouch(bar: SeekBar) = Unit
        override fun onStopTrackingTouch(bar: SeekBar) = Unit
        override fun onProgressChanged(bar: SeekBar, value: Int, byUser: Boolean) {
            if (byUser) focus(value)
        }
    })
    select(0)
    showPanel("测量回看", body)
}

private fun PrimarySignal.changeFrom(previous: PrimarySignal) = listOfNotNull(
    if (previous.channel != null && channel != null && previous.channel != channel)
        "频点 ${previous.channel} → $channel" else null,
    if (previous.pci != null && pci != null && previous.pci != pci)
        "PCI ${previous.pci} → $pci" else null
).joinToString("  ·  ")
