package cn.lin.wificalling

import android.app.AlertDialog
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import android.widget.LinearLayout

internal fun MainActivity.showComparison() {
    stopComparison()
    if (comparison.subId() != selectedSub) return
    val slot = (sim()?.optInt("slot", -1) ?: -1) + 1
    val panel = column()
    val comparing = comparison.comparing
    val channels = comparison.scopes()
    var channelIndex = 0
    var pcis = emptyList<SignalComparison.Scope>()
    var pciIndex = 0
    fun selection() = pcis.getOrNull(pciIndex) ?: channels[channelIndex]
    val header = row()
    header.addView(bold("SIM $slot  ·  ${comparison.durationSeconds} 秒", 15), flex())
    panel.addView(header)
    val pciRow = row()
    val pciCount = text("", 14, MUTED)
    pciRow.addView(pciCount, flex())
    panel.addView(pciRow)
    val current = bold("", 15)
    panel.addView(current, fill(top = 4, bottom = 5))
    val results = column()
    panel.addView(results)

    fun filter(title: String, scopes: List<SignalComparison.Scope>, index: Int, select: (Int) -> Unit) {
        val names = scopes.mapIndexed { i, item ->
            val previous = if (comparing) "  ·  基准 ${item.previous}" else ""
            val label = if (i == 0 && item.channel != null) "全部 PCI" else item.label
            "$label    本次 ${item.current}$previous"
        }
        AlertDialog.Builder(this).setTitle(title)
            .setSingleChoiceItems(names.toTypedArray(), index) { dialog, position ->
                dialog.dismiss()
                select(position)
            }.setNegativeButton("取消", null).show()
    }

    val channelPicker = toolAction("") {}
    header.addView(channelPicker)
    val pciPicker = toolAction("") {}
    pciRow.addView(pciPicker)
    fun showScope() {
        val scope = selection()
        val frequency = channels[channelIndex]
        channelPicker.text = frequency.label + if (channels.size > 1) " ▾" else ""
        channelPicker.isEnabled = channels.size > 1
        channelPicker.contentDescription = "统计范围，${frequency.label}"
        pciRow.visibility = if (frequency.channel == null) View.GONE else View.VISIBLE
        if (frequency.channel != null) {
            val known = pcis.drop(1)
            val common = known.count { it.current > 0 && it.previous > 0 }
            pciCount.text = when {
                known.isEmpty() -> "没有上报 PCI"
                comparing -> "${known.size} 个 PCI · $common 个两次共有"
                else -> "发现 ${known.size} 个 PCI"
            }
            pciPicker.visibility = if (known.isEmpty()) View.GONE else View.VISIBLE
            pciPicker.text = (if (pciIndex == 0) "全部 PCI" else scope.label) + " ▾"
            pciPicker.contentDescription = "按 PCI 筛选，${pciPicker.text}"
        }
        current.text = "本次 ${scope.current} 条观测" + if (comparing) "   ·   基准 ${scope.previous} 条" else ""
        results.removeAllViews()
        if (scope.channel == null) paragraph(results, comparison.readSummary)
        val metrics = comparison.summary(scope.channel)
        when {
            !comparison.hasSamples() -> paragraph(results, "暂未收到新的 LTE 或 NR 主服务测量，请检查系统是否上报了主服务小区。", WARN)
            scope.current == 0 -> paragraph(results, "只有基准包含这一项，本次没有匹配记录。", WARN)
            comparing && scope.previous == 0 -> paragraph(results, "基准中没有匹配记录，无法计算变化。", WARN)
            metrics.isEmpty() -> paragraph(results, "有主服务观测，系统未上报可用的信号指标。", WARN)
            comparing && scope.channel == null && channels.drop(1).none { it.previous > 0 && it.current > 0 } ->
                paragraph(results, "两次没有可核对的相同主频点。总体均值变化可能与换频有关。", WARN)
            scope.channel == null && channels.size > 1 ->
                paragraph(results, "点「全部频点」选择频点，再按 PCI 筛选可比的观测。")
            comparing && pciIndex == 0 && pcis.size > 1 && pcis.drop(1).none { it.current > 0 && it.previous > 0 } ->
                paragraph(results, "两次没有共同上报的 PCI，同一频点也可能来自不同小区。", WARN)
        }
        if (comparison.hasBaseline() && !comparing) paragraph(results, "已将本次采集设为基准。再次采集后可对比。", GREEN)
        if (metrics.isNotEmpty()) {
            val change = if (comparing) "变化为本次均值减去基准均值。" else ""
            paragraph(results, "横线表示最小值到最大值，圆点表示均值。$change")
            for (metric in metrics) results.addView(rangeCard(metric))
        }
    }
    channelPicker.setOnClickListener {
        filter("按制式和频点筛选", channels, channelIndex) { index ->
            channelIndex = index
            pcis = channels[index].channel?.let(comparison::pciScopes).orEmpty()
            pciIndex = 0
            showScope()
        }
    }
    pciPicker.setOnClickListener {
        filter("${channels[channelIndex].label} · 选择 PCI", pcis, pciIndex) {
            pciIndex = it
            showScope()
        }
    }
    showScope()
    if (comparison.canSaveBaseline) {
        val action = if (comparing) "用本次全部 ${comparison.count} 条替换基准" else "将本次全部 ${comparison.count} 条设为基准"
        addButton(panel, action, true) {
            fun save() {
                comparison.saveBaseline()
                showComparison()
            }
            if (!comparing) save()
            else AlertDialog.Builder(this).setTitle("替换原有基准？")
                .setMessage("将用本次全部 ${comparison.count} 条观测替换原来的 ${channels.first().previous} 条。筛选只影响查看和导出，替换后无法找回原基准。")
                .setNegativeButton("取消", null).setPositiveButton("替换") { _, _ -> save() }.show()
        }
    }
    if (comparison.hasSamples() || comparing) {
        val actions = row()
        actions.addView(button("预览 TXT", false) {
            val text = "SIM $slot\n" + comparison.report(selection().channel)
            reportPreview(text, "采样明细", "pixel-helper-signal-")
        }, flex())
        actions.addView(button("预览 CSV", false) {
            reportPreview(comparison.csv(selection().channel), "逐条测量", "pixel-helper-signal-", ReportType.CSV)
        }, flex(start = 8))
        panel.addView(actions, fill(top = 10))
    }
    paragraph(panel, "切换 SIM 会清空对比。PCI 可被复用，不能唯一确定小区。导出保留筛选结果，省略 PCI 编号。信号变化不能单独说明网速变化。")
    showPanel("主服务对比", panel)
}

private fun MainActivity.rangeCard(metric: SignalComparison.Summary): LinearLayout {
    val panel = column().apply {
        background = surface(SOFT, false, 18)
        pad(this, 14, 12, 14, 12)
        layoutParams = fill(top = 8)
    }
    val head = row()
    head.addView(bold(metric.name, 16), flex())
    metric.delta?.let {
        val delta = metric.difference!!
        head.addView(when {
            delta <= -.05 -> badge(it, WARN, WARN_TINT)
            delta >= .05 -> badge(it)
            else -> badge("0.0 dB", MUTED, SURFACE)
        })
    }
    panel.addView(head)
    val low = minOf(metric.current.min, metric.prior.min)
    val high = maxOf(metric.current.max, metric.prior.max)
    fun entry(name: String, data: SignalComparison.Stats, color: Int) {
        if (data.count == 0) {
            paragraph(panel, "$name · 缺少可用测量")
            return
        }
        val line = if (stackLabels) column() else row()
        val mean = bold("$name  ${data.label()} ${metric.unit}", 14, color)
        line.addView(mean, if (stackLabels) fill() else flex())
        line.addView(text("${data.min} ~ ${data.max}  ·  ${data.count} 条", 12, MUTED))
        line.contentDescription = "${name}均值 ${data.label()} ${metric.unit}，最小 ${data.min}，最大 ${data.max}，有效 ${data.count} 条"
        line.isScreenReaderFocusable = true
        panel.addView(line, fill(top = 9))
        panel.addView(RangeTrack(this, data, low, high, color), fill(top = 4).apply { height = dp(16) })
    }
    entry("本次", metric.current, GREEN)
    if (comparison.comparing) entry("基准", metric.prior, IRIS)
    return panel
}

/** Both runs of a metric share one scale. A constant series has only a single marker. */
private class RangeTrack(private val ui: PixelActivity, private val stats: SignalComparison.Stats,
                         low: Int, high: Int, private val tint: Int) : View(ui) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val range = maxOf(6f, (high - low).toFloat())
    private val start = (low + high - range) / 2
    private val radius = ui.dp(6).toFloat()

    override fun onDraw(canvas: Canvas) {
        val y = height / 2f
        val span = (width - radius * 2) / range
        fun x(value: Float) = radius + (value - start) * span
        paint.color = ui.BORDER
        paint.strokeWidth = ui.dp(2).toFloat()
        canvas.drawLine(radius, y, width - radius, y, paint)
        paint.color = tint
        paint.strokeWidth = ui.dp(4).toFloat()
        canvas.drawLine(x(stats.min.toFloat()), y, x(stats.max.toFloat()), y, paint)
        val center = x(stats.mean().toFloat())
        canvas.drawCircle(center, y, radius, paint)
        paint.color = ui.SURFACE
        canvas.drawCircle(center, y, radius * .46f, paint)
    }
}
