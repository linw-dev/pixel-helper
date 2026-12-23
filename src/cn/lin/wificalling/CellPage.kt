package cn.lin.wificalling

import android.app.AlertDialog
import android.content.res.ColorStateList
import android.os.SystemClock
import android.widget.ProgressBar
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal class CellOptions {
    var metric = SignalMetric.RSRP
    var sampleSeconds = 60
    var filter = 0
    var sort = 0
}

/** Created once on navigation. A sample only changes bound text, chart geometry and row count. */
internal class CellPage(private val ui: MainActivity) {
    private val options = ui.cellOptions
    private val clock = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
    private val phase = ui.bold("", 15, ui.GREEN)
    private val interval = ui.toolAction("", ui::chooseCellInterval)
    private val pause = ui.button("", false, ui::toggleCellAuto)
    private val refresh = ui.iconButton(R.drawable.ic_refresh, "读取一次", ui::readCells)
    private val notice = ui.text("", 13, ui.WARN)
    private val metric = ui.toolAction("", ::chooseMetric)
    private val time = ui.text("", 12, ui.MUTED)
    private val lte = ui.bold("", 20, ui.GREEN)
    private val nr = ui.bold("", 20, ui.IRIS)
    private val graph = SignalGraph(ui)
    private val trendNote = ui.text("", 12, ui.MUTED)
    private val capture = ui.toolAction("", ui::startComparison).apply {
        setOnLongClickListener { ui.showCellTools(); true }
    }
    private val progress = ProgressBar(ui, null, android.R.attr.progressBarStyleHorizontal).apply {
        progressTintList = ColorStateList.valueOf(ui.GREEN)
        progressBackgroundTintList = ColorStateList.valueOf(ui.BORDER)
    }
    private val compare = ui.toolAction("", ::comparisonAction)
    private val details = ui.toolAction("回看", ui::reviewTrend)
    private val carriers = ui.toolAction("", { ui.cellSnapshot?.let(ui::showCarriers) })
    private val signals = ui.toolAction("", { ui.cellSnapshot?.let(ui::showServiceSignals) })
    private val filter = ui.toolAction("", ::chooseFilter)
    private val sort = ui.toolAction("", ::chooseSort)
    private val listTitle = ui.bold("小区测量", 16)
    private val empty = ui.text("", 14, ui.MUTED)
    private val list = ui.column()
    private val tiles = mutableListOf<CellTile>()
    private val filters = arrayOf("全部", "服务小区", "邻区", "LTE", "5G NR")
    private val sorts = arrayOf("连接优先", "强度优先", "质量优先", "按频点")

    init {
        with(ui) {
            val bar = row()
            pad(bar, 4, 4, 0, 4)
            bar.addView(phase, flex())
            bar.addView(interval)
            bar.addView(pause, LinearLayout.LayoutParams(dp(78), -2).apply { marginStart = dp(4) })
            bar.addView(refresh)
            bar.addView(iconButton(R.drawable.ic_tune, "小区工具", this::showCellTools))
            page.addView(bar)
            page.addView(notice, fill(bottom = 6))

            val chart = card(top = 2)
            pad(chart, 16, 5, 16, 4)
            val heading = row()
            heading.addView(bold("主服务趋势").apply { isAccessibilityHeading = true }, flex())
            if (stackLabels) chart.addView(time, fill(top = 6))
            else heading.addView(time)
            heading.addView(metric)
            chart.addView(heading)
            fun series(title: String, target: TextView, color: Int): LinearLayout = column().apply {
                addView(text(title, 12, color))
                addView(target, fill(top = 3))
            }
            val numbers = row()
            numbers.addView(series("●  LTE", lte, GREEN), flex())
            numbers.addView(series("■  5G NR", nr, IRIS), flex(start = 12))
            chart.addView(numbers, fill(top = 6, bottom = 4))
            graph.isFocusable = true
            graph.setOnClickListener { reviewTrend() }
            chart.addView(graph, fill(top = 5).apply { height = dp(if (stackLabels) 164 else 128) })
            chart.addView(trendNote, fill(top = 6))
            separator(chart)
            chart.addView(progress, fill().apply { height = dp(5) })
            val actions = row()
            actions.addView(details, flex(.8f))
            actions.addView(capture, flex(1.15f))
            if (!stackLabels) actions.addView(compare, flex())
            chart.addView(actions)
            if (stackLabels) chart.addView(compare, fill())
            page.addView(chart)

            val sources = row().apply {
                background = surface(SURFACE, false, 18)
                pad(this, 6, 4, 6, 4)
            }
            sources.addView(signals, flex())
            sources.addView(View(this).apply { setBackgroundColor(BORDER) }, LinearLayout.LayoutParams(1, dp(18)))
            sources.addView(carriers, flex())
            page.addView(sources, fill(top = 10))
            val header = row()
            listTitle.isAccessibilityHeading = true
            if (stackLabels) {
                page.addView(listTitle, fill(top = 16))
                header.addView(filter, flex())
                header.addView(sort, flex())
            } else {
                header.addView(listTitle, flex())
                header.addView(filter)
                header.addView(sort)
            }
            page.addView(header, fill(top = 6))
            pad(empty, 0, 8, 0, 16)
            page.addView(empty)
            page.addView(list)
        }
        update()
    }

    fun controls(): Unit = with(ui) {
        val active = cellAuto
        phase.setIfChanged(when {
            !active -> "已暂停"
            cellSnapshot == null -> if (cellReading) "首次读取中" else "等待测量"
            else -> "监测中"
        })
        phase.setTextColor(if (active) GREEN else MUTED)
        interval.setIfChanged("${cellRefreshMs / 1000} 秒 ▾")
        interval.contentDescription = "设置刷新间隔，当前 ${cellRefreshMs / 1000} 秒"
        pause.setIfChanged(if (active) "暂停" else "继续")
        refresh.isEnabled = !busy && !cellReading
        refresh.alpha = if (refresh.isEnabled) 1f else .45f
        val hint = when {
            cellError.isNotEmpty() -> "自动刷新已暂停。$cellError" +
                if (cellSnapshot != null) "\n下方保留上一次成功的测量。" else ""
            !active && cellReading -> "正在读取一次测量…"
            cellSnapshot?.optBoolean("partial") == true -> "部分数据未能读取，点开相应项目可查看原因。"
            else -> ""
        }
        notice.setIfChanged(hint)
        notice.visibility = if (hint.isEmpty()) View.GONE else View.VISIBLE
    }

    fun comparisonControls(): Unit = with(ui) {
        val recording = comparison.recording()
        val available = comparison.subId() == selectedSub
        progress.visibility = if (recording) View.VISIBLE else View.GONE
        if (recording) {
            val seconds = (comparison.remainingMs(SystemClock.elapsedRealtime()) + 999) / 1000
            progress.max = comparison.targetSeconds
            progress.progress = comparison.targetSeconds - seconds.toInt()
            progress.contentDescription = "采集剩余 $seconds 秒"
            capture.setIfChanged("停止 · ${seconds}s")
            capture.contentDescription = "停止采集，剩余 $seconds 秒"
        } else {
            capture.setIfChanged("采集 ${options.sampleSeconds} 秒")
            capture.contentDescription = "采集 ${options.sampleSeconds} 秒，长按设置时长"
        }
        capture.setTextColor(if (recording) WARN else GREEN)
        compare.setIfChanged(when {
            recording -> "已采 ${comparison.count} 条"
            available -> if (comparison.hasBaseline()) "基准对比" else "采集结果"
            else -> "对比说明"
        })
    }

    private fun comparisonAction(): Unit = with(ui) {
        if (comparison.subId() == selectedSub) showComparison()
        else showHelp("调整前后对比", "先在固定位置采集一次，把结果设为基准。调整网络配置后，在同一位置再次采集，查看主服务信号均值变化。\n\n长按采集按钮可以选择 15、30 或 60 秒。获取 60 次新测量、点开结果、切换页面或进入后台会停止采集。一次读取可以同时有 LTE 和 NR 两条观测。基准只在当前 SIM 的本次会话内保留。")
    }

    fun update(): Unit = with(ui) {
        controls()
        comparisonControls()
        val snapshot = cellSnapshot
        time.setIfChanged(snapshot?.let { clock.format(Date(it.optLong("collectedAt"))) }.orEmpty())
        val sources = snapshot?.optJSONObject("readStatus")
        fun source(button: TextView, name: String, key: String) {
            val failed = sources?.optJSONObject(key)?.has("error") == true
            val count = snapshot?.optJSONArray(key)?.length()
            val value = if (failed) "读取失败" else count?.toString() ?: "—"
            button.setIfChanged("$name  $value  ›")
            button.isEnabled = snapshot != null
            button.setTextColor(if (failed) WARN else if (snapshot == null) MUTED else GREEN)
        }
        source(carriers, "载波配置", "physicalChannels")
        source(signals, "服务信号", "serviceSignals")
        updateTrend()
        updateRows()
    }

    private fun updateTrend(): Unit = with(ui) {
        val field = options.metric
        metric.setIfChanged("${field.name} ▾")
        metric.contentDescription = "选择曲线指标，当前 ${field.name}"
        val first = timeline.tracks[0].points
        val second = timeline.tracks[1].points
        fun reading(track: SignalTimeline.Track) =
            track.current?.value(field)?.let { "$it ${field.unit}" } ?: "—"
        lte.setIfChanged(reading(timeline.tracks[0]))
        nr.setIfChanged(reading(timeline.tracks[1]))
        fun changesIn(points: List<SignalTimeline.Point>) = (1 until points.size).count { points[it].changed }
        val changes = changesIn(first) + changesIn(second)
        val count = first.size + second.size
        val note = when {
            count == 0 -> "等待带有效时间戳的 LTE 或 NR 主服务测量。"
            timeline.tracks.all { it.current == null } -> "本次没有新鲜的主服务测量，曲线保留历史记录。"
            timeline.tracks.any { it.cached } -> "系统返回了缓存测量，重复样本不计入曲线。"
            changes > 0 -> "近 60 秒  ·  $count 条观测  ·  $changes 次频点或 PCI 变化"
            else -> "近 60 秒  ·  $count 条观测  ·  缓存和缺测不补线"
        }
        trendNote.setIfChanged(note)
        graph.display(field, timeline.end, first, second)
        graph.contentDescription = "${field.name} 曲线，LTE ${lte.text}，5G NR ${nr.text}，$note，点按回看"
    }

    private fun updateRows(): Unit = with(ui) {
        sort.setIfChanged("${sorts[options.sort]} ▾")
        filter.setIfChanged("${filters[options.filter]} ▾")
        val snapshot = cellSnapshot
        val source = snapshot?.optJSONArray("cells")
        val items = mutableListOf<JSONObject>()
        for (i in 0 until (source?.length() ?: 0)) {
            val cell = source?.optJSONObject(i) ?: continue
            val include = when (options.filter) {
                1 -> cellRole(cell) < 3
                2 -> cellRole(cell) == 3
                3 -> cell.optString("rat") == "LTE"
                4 -> cell.optString("rat") == "NR"
                else -> true
            }
            if (include) items.add(cell)
        }
        val byConnection = compareBy<JSONObject> { cellRole(it) }.thenByDescending { cellPower(it) }
        val rule = when (options.sort) {
            1 -> compareByDescending<JSONObject> { cellPower(it) }.thenBy { cellRole(it) }
            2 -> compareByDescending<JSONObject> { cellQuality(it) }.then(byConnection)
            3 -> compareBy<JSONObject> { it.optString("rat") }.thenBy { it.measurement("channel") ?: Int.MAX_VALUE }
            else -> byConnection
        }
        items.sortWith(rule)
        listTitle.setIfChanged("小区测量  ${items.size}")
        val failure = snapshot?.optJSONObject("readStatus")?.optJSONObject("cellInfo")?.optString("error")
        val hint = when {
            !failure.isNullOrEmpty() -> CallLogParser.sanitize(failure)
            snapshot == null -> if (cellAuto) "等待读取小区…" else "可继续监测，或点刷新读取一次。"
            source == null || source.length() == 0 -> "系统没有返回小区，请检查授权或位置设置。"
            items.isEmpty() -> "没有匹配的小区。可切换到全部。"
            else -> ""
        }
        empty.setIfChanged(hint)
        empty.visibility = if (hint.isEmpty()) View.GONE else View.VISIBLE
        empty.setTextColor(if (failure.isNullOrEmpty()) MUTED else WARN)
        while (tiles.size > items.size) {
            list.removeViewAt(tiles.lastIndex)
            tiles.removeAt(tiles.lastIndex)
        }
        if (snapshot == null) return@with
        for (index in items.indices) {
            if (index == tiles.size) {
                val tile = CellTile(this)
                tiles.add(tile)
                list.addView(tile.view, fill(bottom = 8))
            }
            tiles[index].bind(items[index], snapshot)
        }
    }

    private fun chooseMetric() {
        val fields = SignalMetric.entries
        val labels = arrayOf("RSRP  ·  信号强度", "RSRQ  ·  参考信号接收质量", "SINR  ·  信噪与干扰")
        choose("趋势指标", labels, options.metric.ordinal) {
            options.metric = fields[it]
            ui.getPreferences(0).edit().putInt("signalMetric", it).apply()
            updateTrend()
        }
    }

    private fun chooseFilter(): Unit = choose("筛选小区", filters, options.filter) {
        options.filter = it
        updateRows()
    }

    private fun chooseSort(): Unit = choose("小区排序", sorts, options.sort) {
        options.sort = it
        ui.getPreferences(0).edit().putInt("cellSort", it).apply()
        updateRows()
    }

    private fun choose(title: String, labels: Array<String>, index: Int, select: (Int) -> Unit) {
        AlertDialog.Builder(ui).setTitle(title).setSingleChoiceItems(labels, index) { dialog, which ->
            dialog.dismiss()
            select(which)
        }.setNegativeButton("取消", null).show()
    }
}

private class CellTile(private val ui: MainActivity) {
    val view = ui.column()
    private val name = ui.bold("", 15)
    private val role = ui.text("", 12, ui.GREEN)
    private val power = ui.bold("", 16)
    private val identity = ui.text("", 13, ui.MUTED)
    private val rating = ui.text("", 13, ui.MUTED)
    private val detail = ui.text("", 12, ui.MUTED)
    private val age = ui.text("", 12, ui.MUTED)
    private lateinit var cell: JSONObject
    private lateinit var captured: JSONObject
    private var wasServing: Boolean? = null

    init {
        with(ui) {
            pad(view, 14, 14, 12, 14)
            view.background = ripple(SURFACE, false, 18)
            view.isFocusable = true
            val title = row()
            title.addView(name, flex())
            pad(role, 7, 4, 7, 4)
            title.addView(role)
            if (!stackLabels) {
                pad(power, 8, 0, 0, 0)
                title.addView(power)
            }
            title.addView(icon(R.drawable.ic_chevron_right, MUTED), square(16).apply { marginStart = dp(4) })
            view.addView(title)
            val info = row()
            info.addView(if (stackLabels) power else identity, flex())
            info.addView(rating)
            view.addView(info, fill(top = 9))
            if (stackLabels) {
                view.addView(identity, fill(top = 6))
                view.addView(detail, fill(top = 6))
                view.addView(age, fill(top = 6))
            } else {
                val line = row()
                line.addView(detail, flex())
                line.addView(age)
                view.addView(line, fill(top = 6))
            }
            view.setOnClickListener { renderCellFocus(cell, captured) }
        }
    }

    fun bind(item: JSONObject, snapshot: JSONObject) = with(ui) {
        // Don't change the object about to be opened under an already pressed finger.
        if (view.isPressed) return@with
        cell = item
        captured = snapshot
        val serving = cellRole(item) < 3
        if (serving != wasServing) {
            wasServing = serving
            role.setTextColor(if (serving) GREEN else MUTED)
            role.background = surface(if (serving) TINT else SOFT, false, 12)
        }
        val rat = item.optString("rat")
        name.setIfChanged(cellName(item))
        role.setIfChanged(cellRoleLabel(item))
        power.setIfChanged(cellMetric(item, if (item.isNull("rsrp")) "dbm" else "rsrp", "dBm"))
        val channel = item.measurement("channel")?.toString() ?: "—"
        val id = item.measurement(cellIdentityField(item))?.toString() ?: "—"
        identity.setIfChanged("${cellChannelLabel(item)} $channel  ·  ${cellIdentityLabel(item)} $id")
        val quality = cellQuality(item)
        rating.setIfChanged(if (quality < 0) "" else "质量 ${CellRadioInfo.qualityLabel(quality)}")
        val color = qualityColor(quality)
        if (rating.currentTextColor != color) rating.setTextColor(color)
        val measurements = when (rat) {
            "LTE", "NR" -> {
                val rsrq = if (rat == "NR") "SS-RSRQ" else "RSRQ"
                "$rsrq ${cellMetric(item, "rsrq", "dB")}"
            }
            else -> "信号强度"
        }
        val source = cellBandSource(item)
        detail.setIfChanged(if (source.isBlank()) measurements else "$measurements  ·  $source")
        age.setIfChanged("读取时 ${CellPresentation.age(item.optLong("ageMs", -1))}")
        val description = "${name.text}，${role.text}，${identity.text}，${power.text}，${rating.text}，${detail.text}，${age.text}，查看快照"
        if (view.contentDescription != description) view.contentDescription = description
    }
}
