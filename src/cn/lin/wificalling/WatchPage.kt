package cn.lin.wificalling

import android.app.AlertDialog
import android.content.Intent
import android.location.LocationManager
import android.widget.SeekBar
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.roundToInt

internal class WatchViewState(var log: WatchLog? = null) {
    var snapshot = false
    var cursorMs = log?.duration?.toInt() ?: 0
    var zoomed = false
    var eventKind: WatchChange? = null
    var part = 0
    var gridRat = "LTE"
}

internal fun MainActivity.renderWatch() {
    if (tab == Screen.EXAMPLE) {
        summaries(checkNotNull(watch.log))
        return
    }
    val simReady = rootReady && sim() != null
    val panel = card(if (simReady) 12 else 0)
    toolSectionHeader(panel, "采集状态", "历史记录", this::watchSessions)
    val active = WatchService.current
    val saved = WatchService.recorded
    val info = paragraph(panel, WatchService.summary, if (active != null) GREEN else INK)
    bindWatch = {
        if (active != WatchService.current || saved != WatchService.recorded) render()
        else info.setIfChanged(WatchService.summary)
    }
    if (active != null) {
        paragraph(panel, "${active.label} · 间隔 ${active.interval} 秒 · 计划 ${active.minutes} 分钟")
        val actions = row()
        val progress = if (watch.log?.config == active) "刷新进度" else "查看进度"
        actions.addView(button(progress, false) { loadWatch(active) }.apply { isEnabled = saved == active }, flex())
        actions.addView(button("停止采集", true) { WatchService.stop() }, flex(start = 8))
        panel.addView(actions, fill(6))
    } else {
        if (simReady) {
            if (root.usesShizuku()) paragraph(panel, "IMS 与信号采集会另行请求直接 Root 权限。", WARN)
            addButton(panel, "采集 IMS 与信号", true) { startWatch(networkOnly = false) }
        }
        paragraph(panel, "记录默认网络切换和 Android 联网验证状态，无需 Root、SIM 或定位。")
        addButton(panel, "开始网络采集", !simReady) { startWatch(networkOnly = true) }
        if (!simReady) clickableRow(panel, "采集 IMS 与信号", "需直接 Root", this::showAccess)
    }
    if (active == null && saved != null)
        clickableRow(panel, if (watch.log?.config == saved) "刷新本次结果" else "查看本次结果", "${saved.label} · ${displayTime(saved.at)}") { loadWatch(saved) }
    page.addView(panel)
    val log = watch.log
    if (log == null) {
        val about = card()
        heading(about, "采集说明")
        paragraph(about, "本机网络 · 查看 Wi-Fi、移动网络和 VPN 各自持续多久，找出系统未验证的时段。")
        paragraph(about, "IMS 与信号 · 按 SIM 记录 IMS 注册、WLAN 和跨卡语音能力。可选小区、载波与相对覆盖网格。")
        clickableRow(about, "体验采集回放", "离线示例 · 无需授权") { open(Screen.EXAMPLE) }
        page.addView(about)
    } else summaries(log)
    val recovery = card()
    heading(recovery, "注册异常排查")
    paragraph(recovery, "按当前选择的 SIM 读取 ePDG 历史错误。网关拒绝接入时先核对运营商权限；注册卡住时可在通话页确认后刷新 QNS。")
    listRow(recovery, R.drawable.ic_pulse, "网关与通话诊断", if (rootReady) simName() else "连接后检查") {
        if (rootReady && sim() != null) readDiagnosis() else showAccess()
    }
    listRow(recovery, R.drawable.ic_phone, "WLAN 通话", "设置与恢复") { open(Screen.CALLS) }
    listRow(recovery, R.drawable.ic_info, "后台任务通知", "系统设置", this::configureNotifications)
    page.addView(recovery)
}

private fun MainActivity.startWatch(networkOnly: Boolean) {
    val sub = if (networkOnly) null else sim() ?: return
    val key = sub?.simKey()
    val body = column()
    heading(body, if (networkOnly) "本机网络" else simName())
    val intervals = listOf(5, 15, 30, 60)
    val lengths = listOf(5, 30, 120, 480)
    var interval = 15
    var minutes = 30
    val options = column()
    body.addView(options)
    fun bind() {
        options.removeAllViews()
        paragraph(options, "采集间隔")
        options.addView(segments(intervals.map { "$it 秒" }, intervals.indexOf(interval)) {
            interval = intervals[it]
            bind()
        })
        paragraph(options, "最长时长")
        options.addView(segments(listOf("5 分", "30 分", "2 小时", "8 小时"), lengths.indexOf(minutes)) {
            minutes = lengths[it]
            bind()
        })
    }
    bind()
    val radio = if (networkOnly) null else toggle(body, "同时记录小区与载波", true)
    val grid = if (networkOnly) null else toggle(body, "生成相对覆盖热力图", false)
    if (radio != null && grid != null) {
        radio.setOnCheckedChangeListener { _, on ->
            if (!on) grid.isChecked = false
            grid.isEnabled = on
        }
        paragraph(body, "使用直接 Root。覆盖图另需精确定位，只保存约 60 米的相对网格。网格代表采样点，无法推算基站位置。")
    } else {
        paragraph(body, "仅读取助手可见的默认网络类型和系统验证状态，不发起联网检测，不读取 SIM 或位置，不保存网络名称或 IP 地址。")
    }
    paragraph(body, "离页后继续，随时可回到此页停止。开启通知后也可从通知停止。短间隔会增加耗电。休眠时可能出现空档。两种采集合计保留最近 8 次。", WARN)
    addButton(body, "确认开始", true) {
        if (grid?.isChecked == true) {
            if (!Scenes.canLocate(this)) {
                requestLocation()
                return@addButton
            }
            if (!getSystemService(LocationManager::class.java).isLocationEnabled) {
                showHelp("定位已关闭", "请先开启系统定位，或取消覆盖图。")
                return@addButton
            }
        }
        if ((!networkOnly && sim()?.simKey() != key) || WatchService.current != null) {
            detailPanel?.dismiss()
            showError("采集条件发生变化，请重新确认。")
            return@addButton
        }
        val config = WatchConfig(System.currentTimeMillis(), sub?.getInt("slot") ?: WatchConfig.NETWORK_ONLY,
            interval, minutes, radio?.isChecked == true, grid?.isChecked == true)
        detailPanel?.dismiss()
        watch.log = null
        try {
            startForegroundService(Intent(this, WatchService::class.java)
                .putExtra("config", config.json().toString()).putExtra("sim", key))
        } catch (_: RuntimeException) { showError("无法启动采集，请检查前台服务权限。") }
    }
    showPanel("长期采集", body)
}

private fun MainActivity.watchSessions() {
    runRead("读取采集记录…", { WatchArchive(this).sessions() }, { sessions ->
        val body = column()
        if (sessions.isEmpty()) paragraph(body, "还没有采集记录。")
        for (session in sessions) {
            val name = "${displayTime(session.at, true)} · ${session.label}"
            val type = when { session.networkOnly -> "联网验证"; session.grid -> "含网格"; session.radio -> "含信号"; else -> "仅通话" }
            clickableRow(body, name, type) { loadWatch(session) }
        }
        showPanel("最近 8 次采集", body)
    })
}

private fun MainActivity.loadWatch(session: WatchConfig) {
    val snapshot = WatchService.current == session
    runRead("整理采集结果与切换记录…", { WatchArchive(this).read(session) }, { log ->
        watch.log = log
        watch.snapshot = snapshot
        watch.cursorMs = log.duration.toInt()
        watch.zoomed = false
        watch.eventKind = null
        watch.part = 0
        watch.gridRat = if (log.points.any { p -> p.cells.any { it.rat == "LTE" } }) "LTE" else "NR"
        shell.scroll.scrollTo(0, 0)
    })
}

private fun MainActivity.summaries(log: WatchLog) {
    val example = tab == Screen.EXAMPLE
    val head = if (example) card(0) else card()
    val config = log.config
    if (example) {
        heading(head, "离开 Wi-Fi 后，通话能力怎么变？")
        paragraph(head, "离线演示 · 全部为模拟数据，不读取 SIM 或位置，不写入历史。", GREEN)
    } else heading(head, "${config.label}  ·  ${displayTime(config.at, true)}")
    paragraph(head, "${span(log.duration)}  ·  ${log.points.size} 次采集  ·  间隔 ${config.interval} 秒")
    if (watch.snapshot) paragraph(head, if (WatchService.current == config)
        "当前显示查看时的进度，点「刷新进度」读取后续记录。"
        else "这里仍是采集中的进度，点「刷新本次结果」查看完整记录。", WARN)
    val tabs = buildList {
        add(if (config.networkOnly) "网络" else "通话")
        add("回放")
        if (config.radio) add("信号")
        if (config.grid) add("覆盖")
    }
    head.addView(segments(tabs, watch.part) {
        watch.part = it
        render()
    }, fill(8))
    page.addView(head)
    val section = card()
    if (log.points.isEmpty()) paragraph(section, "尚未保存有效记录，请稍后再看。")
    else when (watch.part) {
        0 -> {
            fun openReplay(ms: Long) {
                detailPanel?.dismiss()
                val y = minOf(shell.scroll.scrollY, section.top)
                watch.cursorMs = ms.toInt()
                watch.eventKind = null
                watch.part = 1
                render()
                shell.scroll.scrollTo(0, y)
            }
            val title = if (config.networkOnly) "连接与系统验证" else "注册与语音在线率"
            if (log.networks.isEmpty()) heading(section, title)
            else toolSectionHeader(section, title, "按网络对照") { watchNetworks(log, ::openReplay) }
            for ((key, metric) in log.metrics) {
                value(section, key, metric.label)
                if (metric.known > 0) {
                    val missing = log.duration - metric.known
                    val unknown = if (missing >= 1000) " · 未知 ${span(missing)}" else ""
                    watchBar(section, metric.positive, metric.known, "${span(metric.positive)} / ${span(metric.known)}$unknown")
                } else paragraph(section, "没有可统计的已知时长。")
            }
            paragraph(section, if (config.networkOnly)
                "两项均按已知时长计算，无默认网络时计为未验证。系统限制助手联网时也可能看不到默认网络。验证通过无法保证特定网站可用。"
                else "按已知时长计算。状态延续至下次采样，超过 2.5 倍间隔的空档不计。语音可用不代表实际发生通话。")
            if (log.unknownGap > 0) paragraph(section, "采集空档共 ${span(log.unknownGap)}，已计入未知时长。", WARN)
            fun longest(label: String, data: WatchDuration) {
                if (data.longestUnavailable == 0L) return
                val at = displayTime(config.at + data.longestStart)
                clickableRow(section, label, "$at · ${span(data.longestUnavailable)}") {
                    openReplay(data.longestStart)
                }
            }
            if (config.networkOnly) {
                longest("最长未见默认网络", log.connected)
                longest("最长未验证", log.validated)
            } else {
                longest("IMS 最长未注册", log.ims)
                longest("WLAN 语音最长不可用", log.wifi)
            }
            if (log.returns.total > 0) clickableRow(section, log.returns.title, "${log.returns.total} 次") {
                showWifiReturns(log, ::openReplay)
            }
            paragraph(section, log.latest!!.caption, INK)
            addButton(section, "回放 ${log.events.size} 个事件", false) { openReplay(watch.cursorMs.toLong()) }
        }
        1 -> replay(section, log)
        2 -> radioSummary(section, log)
        3 -> heatMap(section, log)
    }
    page.addView(section)
    if (example) return
    val files = card()
    listRow(files, R.drawable.ic_save, "导出采集结果", "TXT 或 CSV") {
        val body = column()
        if (watch.snapshot) {
            paragraph(body, "当前只包含已加载的 ${log.points.size} 次采集。", WARN)
            addButton(body, "重新读取本次记录", false) { detailPanel?.dismiss(); loadWatch(config) }
        }
        paragraph(body, "公开反馈建议只分享统计摘要。摘要省略具体时刻、卡槽、频点、小区和逐次记录。")
        addButton(body, "预览统计摘要", true) {
            val stats = "Pixel Helper $appVersion · 采集统计\n${log.feedbackStats()}"
            reportPreview(stats, "采集统计摘要", "pixel-helper-watch-stats-")
        }
        separator(body)
        paragraph(body, if (config.networkOnly)
            "完整报告含时刻。CSV 仅含相对时间、网络类型和验证状态。分享前请核对网络切换记录。"
            else "完整报告和 CSV 省略坐标、网格、真实小区 ID、PCI 和订阅标识。频点和时间仍可能暗示位置。", WARN)
        addButton(body, "预览完整 TXT 报告", false) {
            runRead("准备摘要…", { log.report() }, { report -> reportPreview(report, "长期采集报告", "pixel-helper-watch-") })
        }
        addButton(body, "导出逐次 CSV", false) {
            runRead("整理采集明细…", { log.csv() }, { csv ->
                taskHandler.post {
                    if (foreground && tab == Screen.WATCH)
                        exportText(csv, "pixel-helper-watch-${config.interval}s-", ReportType.CSV)
                }
            })
        }
        showPanel("采集结果", body)
    }
    if (WatchService.current?.at != config.at) clickableRow(files, "删除这次记录", if (config.grid) "包含相对网格" else "仅本机") {
        AlertDialog.Builder(this).setTitle("删除本次采集？").setNegativeButton("取消", null)
            .setPositiveButton("删除") { _, _ ->
                runTask("正在删除记录…", { WatchArchive(this).delete(config) }, {
                    watch.log = null
                    if (WatchService.recorded == config) WatchService.recorded = null
                })
            }.show()
    }
    page.addView(files)
}

private fun MainActivity.showWifiReturns(log: WatchLog, replay: (Long) -> Unit) {
    val body = column()
    val data = log.returns
    paragraph(body, "共观察到 ${data.total} 次切换。只统计默认网络由移动网络或无默认网络变为 Wi-Fi 的情况。退出 VPN 时无法判断底层网络，未计入。")
    value(body, data.firstLabel, "${data.immediate} 次")
    value(body, data.laterLabel, "${data.delayed} 次")
    value(body, "未确认", "${data.unresolved} 次")
    if (data.longest > 0) {
        separator(body)
        heading(body, "已确认的最长等待 · ${span(data.longest)}")
        fun moment(label: String, elapsed: Long) {
            clickableRow(body, label, displayTime(log.config.at + elapsed)) { replay(elapsed) }
        }
        moment("切入 Wi-Fi", data.longestStart)
        moment("首次观察到${data.readyLabel}", data.longestStart + data.longest)
    }
    paragraph(body, "时长按采样时刻计算，实际变化可能更早。如果确认前出现缺测、切离 Wi-Fi 或结束采集，该次切换记为未确认。")
    showPanel(data.title, body)
}

private fun MainActivity.watchNetworks(log: WatchLog, replay: (Long) -> Unit) {
    val body = column()
    paragraph(body, "按助手看到的默认网络分组，VPN 单列。各项按已知时长统计，采集空档不计。"
        + if (log.config.networkOnly) "系统验证状态来自 Android，助手未发起联网检测。" else "IMS 注册路径无法证明实际通话走向。")
    for ((route, data) in log.networks) {
        separator(body)
        heading(body, "$route  ·  ${span(data.duration)}")
        val metrics = if (log.config.networkOnly) listOf("系统已验证" to data.validated)
            else listOf("IMS 注册" to data.ims, "WLAN 语音" to data.wifi)
        for ((label, metric) in metrics) {
            value(body, label, metric.label)
            if (metric.known > 0) watchBar(body, metric.positive, metric.known,
                "${span(metric.positive)} / ${span(metric.known)} 已知")
        }
        if (data.paths.isNotEmpty()) paragraph(body, "IMS 注册路径  ·  ${data.pathSummary}", INK)
        if (data.validated.longestUnavailable > 0) {
            clickableRow(body, "最长未验证", span(data.validated.longestUnavailable)) {
                replay(data.validated.longestStart)
            }
        }
        if (route == "Wi-Fi" && data.wifi.longestUnavailable > 0) {
            clickableRow(body, "WLAN 语音最长不可用", span(data.wifi.longestUnavailable)) {
                replay(data.wifi.longestStart)
            }
        }
        if (data.ims.longestUnavailable > 0) {
            clickableRow(body, "IMS 最长未注册", span(data.ims.longestUnavailable)) {
                replay(data.ims.longestStart)
            }
        }
    }
    showPanel("按默认网络对照", body)
}

private fun MainActivity.watchBar(body: LinearLayout, part: Long, total: Long, description: String) {
    val track = android.widget.FrameLayout(this)
    track.background = surface(SOFT, false, 4)
    val fill = android.view.View(this)
    fill.background = surface(GREEN, false, 4)
    track.addView(fill)
    track.addOnLayoutChangeListener { _, left, _, right, _, _, _, _, _ ->
        val size = ((right - left) * part.toFloat() / total).roundToInt()
        if (fill.layoutParams.width != size) fill.layoutParams = android.widget.FrameLayout.LayoutParams(size, -1)
    }
    body.addView(track, fill(0, 5).apply { height = dp(8) })
    body.addView(text(description, 12, MUTED), fill(1, 8))
}

private fun MainActivity.replay(body: LinearLayout, log: WatchLog) {
    val duration = log.duration.toInt()
    val fiveMinutes = 300_000
    val networkOnly = log.config.networkOnly
    val title = if (networkOnly) "默认网络 / 系统验证" else "IMS 注册 / WLAN 语音"
    val canZoom = duration >= fiveMinutes + log.config.interval * 1000
    if (canZoom) toolSectionHeader(body, title, if (watch.zoomed) "查看全程" else "放大 5 分钟") {
        watch.zoomed = !watch.zoomed
        render()
    } else heading(body, title)
    val window = if (watch.zoomed && canZoom) {
        val start = (watch.cursorMs - fiveMinutes / 2).coerceIn(0, duration - fiveMinutes)
        val at = log.config.at + start
        paragraph(body, "局部时间轴  ·  ${displayTime(at)} — ${displayTime(at + fiveMinutes)}")
        start..start + fiveMinutes
    } else 0..duration
    val seek = SeekBar(this).apply {
        max = window.last - window.first
        minimumHeight = dp(48)
        contentDescription = "选择采集时刻"
    }
    val strip = RegistrationStrip(this, log, window) { seek.progress = it - window.first }
    body.addView(strip, fill(6).apply {
        height = dp(48)
        leftMargin = seek.paddingLeft
        rightMargin = seek.paddingRight
    })
    body.addView(seek, fill(4, 4))
    val time = bold("", 16)
    body.addView(time)
    val detail = paragraph(body, "", INK)
    var eventTime = 0L
    fun select(ms: Int) {
        val position = log.locate(ms.toLong())
        val point = log.points[position.index]
        val gap = position.gap
        watch.cursorMs = if (gap != null) ms else point.elapsed.toInt()
        eventTime = if (gap != null) gap.first + (gap.last - gap.first) / 2 else point.elapsed
        strip.cursorMs = watch.cursorMs
        if (gap != null) {
            val from = displayTime(log.config.at + gap.first)
            val to = displayTime(log.config.at + gap.last)
            time.text = "${displayTime(log.config.at + ms)} · 采集空档"
            seek.stateDescription = "${time.text} · $from 至 $to"
            detail.text = "$from → $to · ${span(gap.last - gap.first)}\n这段时间没有连续读数，未计入统计。"
            return
        }
        time.text = "${displayTime(log.config.at + point.elapsed)} · ${point.route}"
        val state = if (networkOnly) point.networkState else point.caption
        seek.stateDescription = "${time.text} · $state"
        detail.text = buildList {
            add(state)
            for (cell in point.cells) add(cell.label + (cell.rsrp?.let { "  $it dBm" } ?: ""))
            point.combination?.let { add(it) }
        }.joinToString("\n")
    }
    seek.progress = watch.cursorMs - window.first
    select(watch.cursorMs)
    if (networkOnly) {
        for (routes in log.networks.keys.chunked(if (stackLabels) 2 else 3)) {
            val legend = row()
            for (route in routes) {
                legend.addView(android.view.View(this).apply { background = surface(routeColor(route), false, 4) }, square(12))
                legend.addView(text(route, 13, MUTED), flex(start = 6))
            }
            body.addView(legend, fill(4, 4))
        }
        paragraph(body, "上排为默认网络。下排绿色为系统已验证，橙色为未验证。浅灰色表示未知。")
    } else paragraph(body, "上排 IMS，下排 WLAN。绿色可用，橙色不可用，灰色为缺失。拖动或点按时间轴查看。")
    val options = WatchChange.entries.filter { kind -> log.events.any { kind in it.kinds } }
    val filters = column()
    val nearby = column()
    body.addView(filters)
    body.addView(nearby)
    var events: List<WatchEvent> = log.events
    fun bindEvents() {
        nearby.removeAllViews()
        renderNearby(nearby, events, eventTime, log.config.at) { event ->
            val y = minOf(shell.scroll.scrollY, body.top)
            val target = event.target.toInt()
            if (target in window) seek.progress = target - window.first
            else {
                watch.cursorMs = target
                render()
            }
            shell.scroll.smoothScrollTo(0, y)
        }
    }
    fun filter(index: Int) {
        filters.removeAllViews()
        filters.addView(segments(listOf("全部") + options.map { it.title }, index, ::filter))
        watch.eventKind = options.getOrNull(index - 1)
        events = if (index == 0) log.events else log.events.filter { options[index - 1] in it.kinds }
        bindEvents()
    }
    if (options.size > 1) filter(options.indexOfFirst { it == watch.eventKind } + 1) else bindEvents()
    seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
        private var dragging = false
        override fun onProgressChanged(bar: SeekBar, value: Int, user: Boolean) {
            val at = window.first + value
            if (at != watch.cursorMs) select(at)
            if (!dragging) bindEvents()
        }
        override fun onStartTrackingTouch(bar: SeekBar) { dragging = true }
        override fun onStopTrackingTouch(bar: SeekBar) {
            bar.progress = watch.cursorMs - window.first
            dragging = false
            bindEvents()
        }
    })
}

private fun MainActivity.renderNearby(body: LinearLayout, events: List<WatchEvent>, cursor: Long, start: Long,
                                      jump: (WatchEvent) -> Unit) {
    if (events.isEmpty()) {
        paragraph(body, "尚未观察到变化。")
        return
    }
    val match = events.binarySearchBy(cursor) { it.target }
    val position = if (match >= 0) match else -match - 1
    val previous = events.getOrNull(position - 1)
    val next = events.getOrNull(if (match >= 0) match + 1 else position)
    val nav = row()
    nav.addView(button("上次变化", false) { previous?.let(jump) }.apply { isEnabled = previous != null }, flex())
    nav.addView(button("下次变化", false) { next?.let(jump) }.apply { isEnabled = next != null }, flex(start = 8))
    body.addView(nav, fill(4, 10))
    val from = (position - 3).coerceIn(0, maxOf(0, events.size - 7))
    val to = minOf(from + 7, events.size)
    heading(body, if (events.size > 7) "附近事件 · ${from + 1}–$to / ${events.size}" else "事件 · 共 $to 个")
    for (event in events.subList(from, to)) {
        val stamp = displayTime(start + event.at)
        val row = clickableRow(body, event.text, stamp) { jump(event) }
        if (event.target == cursor) {
            row.isSelected = true
            row.background = ripple(TINT, false)
            pad(row, 8, 7, 8, 7)
        }
    }
}

private fun MainActivity.radioSummary(body: LinearLayout, log: WatchLog) {
    heading(body, "实际主服务频段")
    value(body, "同制式主小区变化", "${log.handovers} 次")
    log.bandNotice?.let { paragraph(body, it, WARN) }
    for ((key, ms) in log.bands.toList().sortedByDescending { it.second }) {
        val total = log.bands.filterKeys { it.first() == key.first() }.values.sum()
        value(body, key, percentage(ms, total))
        watchBar(body, ms, total, "${span(ms)} · 同制式有效驻留占比")
    }
    if (log.bands.isEmpty()) paragraph(body, "未取得连续且频段明确的主服务测量。")
    paragraph(body, "仅统计前后均有新主服务测量的短间隔。多频段不猜测，LTE 与 NR 分别统计。小区变化是采样观察，可能错过中间切换。")
    separator(body)
    heading(body, "载波组合")
    value(body, "多载波占比", log.multiple.label)
    for ((key, count) in log.combinations.toList().sortedByDescending { it.second }.take(10)) value(body, key, "$count 次")
    paragraph(body, "按 Android 上报的主辅载波配置统计，可能包含双连接。无法确认所有载波都在同时传输。")
    separator(body)
    heading(body, "服务小区")
    val cells = log.points.flatMap { it.cells }.filter { it.alias != null }.groupBy { it.alias }
    if (cells.isEmpty()) paragraph(body, "系统没有提供可区分的小区标识。")
    for ((alias, seen) in cells.entries.sortedByDescending { it.value.size }.take(12)) {
        val levels = seen.mapNotNull { it.rsrp }
        val signal = if (levels.isEmpty()) "—" else "${levels.average().roundToInt()} dBm"
        value(body, "小区 $alias · ${seen.first().rat}", "均值 $signal · ${seen.size} 次")
    }
    paragraph(body, "同一基站可以有多个小区。此处编号仅在本次采集中有效。")
}

private fun MainActivity.heatMap(body: LinearLayout, log: WatchLog) {
    val radios = listOf("LTE", "NR")
    body.addView(segments(radios, radios.indexOf(watch.gridRat)) {
        watch.gridRat = radios[it]
        render()
    })
    val points = log.heat(watch.gridRat)
    if (points.isEmpty()) {
        paragraph(body, "没有对应的有效信号和定位组合。需要 30 秒内、精度 60 米以内的位置及新主服务 RSRP。")
        return
    }
    val description = paragraph(body, "", INK)
    body.addView(CoverageMap(this, points) { description.text = it }, fill(8, 10).apply { height = dp(276) })
    val rows = listOf("≥ −90 dBm" to GREEN, "−105 至 −91" to SKY, "−115 至 −106" to WARN, "< −115" to DANGER)
    for (group in rows.chunked(2)) {
        val line = row()
        for ((label, color) in group) {
            line.addView(android.view.View(this).apply { background = surface(color, false, 4) }, square(13))
            line.addView(text(label, 13, MUTED), flex(start = 6))
        }
        body.addView(line, fill(8))
    }
    paragraph(body, "按采样位置汇总平均 RSRP。相对网格没有地图底图，空白表示没有数据。")
}
