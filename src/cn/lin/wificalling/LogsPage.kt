package cn.lin.wificalling

import android.app.AlertDialog
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal fun MainActivity.readDiagnosis() = loadDiagnostics(showReport = true)

private fun MainActivity.loadDiagnostics(showReport: Boolean) {
    val key = sim()?.simKey() ?: return
    if (busy || !rootReady) return
    runRead("正在检查通话和 WLAN 记录…", {
        val snapshot = root.bridge("diagnostics", key)
        val subscriptions = snapshot.getJSONArray("subscriptions")
        val observed = (0 until subscriptions.length()).map { subscriptions.getJSONObject(it) }
            .firstOrNull { it.simKey() == key } ?: throw IllegalStateException("所选 SIM 已变化，请重新读取。")
        val logged = DiagnosticLogs.fromJson(snapshot.getJSONObject("logs"))
        val at = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        snapshot to DiagnosticSession(observed, logged, at)
    }, { (snapshot, reading) ->
        applySnapshot(snapshot)
        diagnostic = reading
        if (showReport) {
            diagnosisPending = true
            taskHandler.post { if (diagnosisPending) showDiagnosis() }
        }
    })
}

internal fun MainActivity.showDiagnosis() {
    if (!foreground || isFinishing || isDestroyed) return
    diagnosisPending = false
    val session = diagnostic?.takeIf { it.identity == sim()?.simKey() } ?: return
    val body = column()
    val sim = session.sim
    val wfc = sim.optJSONObject("wfc")
    val active = wfc?.opt("iwlanVoiceAvailable") == true
    paragraph(body, "${simName()}  ·  ${session.readTime}")
    val current = column().apply {
        background = surface(if (active) TINT else WARN_TINT, false, 18)
        pad(this, 16, 14, 16, 14)
    }
    current.addView(bold(WfcDiagnosis.summary(sim), 17, if (active) GREEN else WARN))
    body.addView(current, fill(top = 6, bottom = 10))
    fun flag(label: String, value: Any?, yes: String = "开启", no: String = "关闭") {
        val description = when (value) { true -> yes; false -> no; else -> "未知" }
        this.value(body, label, description, if (value == true) GREEN else MUTED)
    }
    flag("WLAN 通话", wfc?.opt("enabled"))
    flag("手机侧支持", sim.optJSONObject("config")?.opt(RootBridge.WFC_AVAILABLE))
    flag("IMS 注册", wfc?.opt("imsRegistered"), "已注册", "未注册")
    value(body, "IMS 注册路径", technology(wfc?.measurement("technology")))
    flag("跨卡语音", wfc?.opt("crossVoice"), "可用", "不可用")
    flag("WLAN 语音", wfc?.opt("iwlanVoiceAvailable"), "可用", "不可用")
    separator(body)
    heading(body, "下一步")
    paragraph(body, WfcDiagnosis.nextSteps(sim), INK)
    heading(body, "历史错误")
    paragraph(body, session.brief())
    if (session.logs.readError.isNotEmpty()) paragraph(body, session.logs.readError, WARN)
    if (tab != Screen.LOGS) listRow(body, R.drawable.ic_nav_logs, "查看本次日志", "${session.items.size} 条") {
        open(Screen.LOGS, read = false)
    }
    if (tab != Screen.CALLS) listRow(body, R.drawable.ic_phone, "通话设置", "") { open(Screen.CALLS) }
    addButton(body, "预览与导出诊断报告", true) {
        reportPreview(session.report, "诊断报告", "pixel-helper-diagnosis-")
    }
    showPanel("WLAN 通话诊断", body)
}

private fun DiagnosticSession.brief(): String {
    val counts = "拒呼 ${logs.calls.size}  ·  网关 ${logs.gateway.size}  ·  系统保留 ${logs.latestGateway.size}"
    return "$counts\n历史记录不能判断当前通话是否成功。"
}

internal fun MainActivity.renderLogs() {
    val session = diagnostic?.takeIf { it.identity == sim()?.simKey() }
    if (session == null) {
        val intro = card()
        val title = row()
        title.addView(symbol(R.drawable.ic_pulse))
        title.addView(bold("检查拒呼与 WLAN 连接", 17), flex(start = 12))
        intro.addView(title, fill(top = 4, bottom = 8))
        paragraph(intro, "同时检查 IMS 注册、WLAN 语音和系统留存的错误。只在你点击时读取。")
        addButton(intro, "读取日志并诊断", true) { loadDiagnostics(false) }
        page.addView(intro)
        val privacy = card()
        heading(privacy, "在本机处理")
        paragraph(privacy, "按所选卡槽提取记录，未标明卡槽的日志会单独标注。每个来源最多提取 50 条，重复记录会合并。")
        paragraph(privacy, "切换 SIM 或结束本次会话会清除页面记录。导出前可预览内容，自定义名称和原始错误文本不会写入报告。")
        page.addView(privacy)
        return
    }
    val summary = card()
    val header = row()
    val info = column()
    info.addView(bold("本次诊断", 16))
    info.addView(text(session.readTime, 13, MUTED), fill(top = 3))
    header.addView(info, flex())
    header.addView(toolAction("详情", this::showDiagnosis))
    header.addView(iconButton(R.drawable.ic_refresh, "重新读取日志和诊断") { loadDiagnostics(false) })
    summary.addView(header)
    val voice = session.sim.optJSONObject("wfc")?.opt("iwlanVoiceAvailable")
    paragraph(summary, WfcDiagnosis.summary(session.sim), if (voice == true) GREEN else WARN)
    val errors = session.logs.unavailable
    if (errors.isNotEmpty()) paragraph(summary, session.logs.readError, WARN)
    separator(summary)
    val links = row()
    val sourceCount = LogSource.entries.size
    links.addView(toolAction("来源 ${sourceCount - errors.size} / $sourceCount") { logSources(session) }, flex())
    links.addView(toolAction("清除本次记录") {
        AlertDialog.Builder(this).setTitle("清除本次读取结果？")
            .setMessage("只清除助手内的诊断和筛选条件。系统日志和已导出的文件都会保留。")
            .setNegativeButton("取消", null).setPositiveButton("清除") { _, _ ->
                diagnostic = null
                render()
            }.show()
    }, flex())
    summary.addView(links)
    pad(summary, 16, 14, 16, 4)
    page.addView(summary)
    if (session.items.isEmpty()) {
        val empty = card()
        val message = if (errors.isEmpty()) "没有找到错误记录" else "可用来源中没有错误记录"
        heading(empty, message)
        paragraph(empty, "系统日志可能已经滚动或被清除，暂无记录无法证明通话成功。")
        addButton(empty, "预览与导出诊断报告", false) {
            reportPreview(session.report, "诊断报告", "pixel-helper-diagnosis-")
        }
        page.addView(empty)
        return
    }
    addHistory(session)
}

private fun MainActivity.logSources(session: DiagnosticSession) {
    val panel = column()
    val unavailable = session.logs.unavailable
    for (source in LogSource.entries) {
        val label = when (source) {
            LogSource.CALL -> "Shannon IMS 通话终止记录，提取 SIP 拒呼和失败原因。"
            LogSource.CONNECTION -> "IWLAN 连接日志，只提取 IMS 隧道关闭时报告的错误。"
            LogSource.RETAINED -> "IWLAN 服务保留的最近错误。系统可能未提供时间，不能用来判断当前连接。"
        }
        val size = session.items.count { it.source == source }
        val missing = source in unavailable
        value(panel, source.title, if (missing) "读取失败" else "$size 条", if (missing) WARN else GREEN)
        paragraph(panel, label)
        separator(panel)
    }
    paragraph(panel, "各来源最多保留 50 条。相同时间和内容的日志合并计数，重复条数不代表呼叫次数。")
    if (session.ambiguous > 0) paragraph(panel, "其中 ${session.ambiguous} 条没有标明 SIM，可能属于另一张卡。", WARN)
    showPanel("记录来源", panel)
}

private fun MainActivity.addHistory(session: DiagnosticSession) {
    val controls = card()
    val title = row()
    val count = bold("历史记录")
    title.addView(count, flex())
    val export = toolAction("预览与导出") {
        val filtered = session.filtered()
        reportPreview(session.logReport(filtered), "筛选结果 · ${filtered.size} 条", "pixel-helper-logs-")
    }
    title.addView(export)
    controls.addView(title)
    val sources = column()
    controls.addView(sources, fill(top = 3, bottom = 10))
    val search = row()
    val input = EditText(this).apply {
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        isSingleLine = true
        inputStyle(this)
        typeface = android.graphics.Typeface.DEFAULT
        hint = "搜索 403、9000、超时等"
        contentDescription = "搜索本次日志"
        setText(session.query)
        setSelection(length())
        setOnEditorActionListener { _, action, _ ->
            if (action != EditorInfo.IME_ACTION_DONE) false else {
                clearFocus()
                window.insetsController?.hide(WindowInsets.Type.ime())
                true
            }
        }
    }
    input.setOnFocusChangeListener { field, focused ->
        if (focused && field.isInTouchMode) {
            // Make room for matches below the field, instead of showing only the search box.
            shell.scroll.smoothScrollTo(0, (controls.top - dp(8)).coerceAtLeast(0))
        }
    }
    search.addView(input, flex())
    val clear = iconButton(R.drawable.ic_close, "清除日志搜索") { input.setText("") }
    search.addView(clear)
    controls.addView(search)
    page.addView(controls)
    val rows = column()
    val bound = mutableListOf<LogRow>()
    val empty = text("没有匹配的记录，请尝试其他关键词或来源。", 14, MUTED)
    page.addView(empty, fill(top = 16))
    page.addView(rows)
    var result = session.filtered()
    lateinit var next: android.widget.Button
    fun update() {
        count.setIfChanged("历史记录  ${result.size}")
        clear.visibility = if (session.query.isEmpty()) View.GONE else View.VISIBLE
        export.isEnabled = result.isNotEmpty()
        export.alpha = if (export.isEnabled) 1f else .45f
        empty.visibility = if (result.isEmpty()) View.VISIBLE else View.GONE
        val n = minOf(result.size, session.shown)
        while (bound.size < n) {
            val row = LogRow(this)
            bound.add(row)
            rows.addView(row.view)
        }
        for (index in bound.indices) bound[index].bind(result.getOrNull(index)?.takeIf { index < n })
        val remaining = result.size - n
        next.visibility = if (remaining > 0) View.VISIBLE else View.GONE
        next.setIfChanged("再显示 ${minOf(remaining, DiagnosticSession.PAGE_SIZE)} 条  ·  剩余 $remaining 条")
    }
    next = button("显示更多", false) {
        session.shown += DiagnosticSession.PAGE_SIZE
        update()
    }
    addFull(page, next)
    fun filter() {
        session.shown = DiagnosticSession.PAGE_SIZE
        result = session.filtered()
        update()
    }
    fun chooseSource() {
        sources.removeAllViews()
        val current = session.source?.let { it.ordinal + 1 } ?: 0
        sources.addView(segments(listOf("全部") + LogSource.entries.map { it.short }, current) {
            session.source = LogSource.entries.getOrNull(it - 1)
            chooseSource()
            filter()
        })
    }
    chooseSource()
    if (session.ambiguous > 0) {
        val label = "包含未标明 SIM 的 ${session.ambiguous} 条"
        toggle(controls, label, session.includeUnknown).setOnCheckedChangeListener { _, checked ->
            session.includeUnknown = checked
            filter()
        }
    }
    if (session.ambiguous == 0) paragraph(controls, "按时间排列，系统保留的无时间记录在末尾。")
    input.onTextChanged {
        session.query = it
        filter()
    }
    update()
}

private class LogRow(private val ui: MainActivity) {
    val view = ui.card(top = 9)
    private val code = ui.badge("", ui.WARN, ui.WARN_TINT)
    private val at = ui.text("", 12, ui.MUTED)
    private val headline = ui.bold("", 15)
    private val detail = ui.text("", 13, ui.MUTED)
    private var current: DiagnosticItem? = null

    init {
        with(ui) {
            val header = row()
            header.addView(code)
            at.gravity = Gravity.END
            header.addView(at, flex(start = 6))
            view.addView(header)
            view.addView(headline, fill(top = 8))
            val bottom = row()
            bottom.addView(detail, flex())
            bottom.addView(icon(R.drawable.ic_chevron_right, MUTED), square(18))
            view.addView(bottom, fill(top = 6))
            view.background = ripple(SURFACE, false, 20)
            view.isFocusable = true
            view.setOnClickListener { current?.let { showLogDetail(it) } }
        }
    }

    fun bind(item: DiagnosticItem?) {
        if (current === item) return
        current = item
        view.visibility = if (item == null) View.GONE else View.VISIBLE
        if (item == null) return
        code.setIfChanged(item.code)
        at.setIfChanged(item.time.replace('T', ' ').substringBefore('.').ifEmpty { "时间未知" })
        headline.setIfChanged(item.title)
        val duplicate = if (item.repeats > 1) "  ·  相同日志 ×${item.repeats}" else ""
        detail.setIfChanged("${item.sim}  ·  ${item.transport}$duplicate")
        view.contentDescription = "${item.summary}，查看详情"
    }
}

private fun MainActivity.showLogDetail(item: DiagnosticItem) {
    val body = column()
    body.addView(bold(item.code, 23, WARN))
    body.addView(bold(item.title, 17), fill(top = 8, bottom = 8))
    value(body, "时间", item.time.replace('T', ' ').ifEmpty { "系统未提供" })
    value(body, "卡槽", item.sim)
    value(body, "来源", item.source.title)
    if (item.slot < 0) paragraph(body, "这条记录未标明卡槽，可能来自其他 SIM。", WARN)
    item.call?.let { call ->
        value(body, "接入方式", item.transport)
        if (call.warningCode > 0) value(body, "Warning", call.warningCode.toString())
    }
    if (item.repeats > 1) value(body, "相同日志", "${item.repeats} 条")
    separator(body)
    paragraph(body, item.advice, INK)
    val fields = listOfNotNull(item.call?.reason, item.call?.releaseReason, item.tunnel?.errorType)
        .filter { it.isNotBlank() }
    if (fields.isNotEmpty()) {
        heading(body, "仅在本机显示")
        for (field in fields) body.addView(mono(field, 13, MUTED), fill(top = 4, bottom = 5))
    }
    separator(body)
    paragraph(body, "可复制的摘要")
    paragraph(body, item.summary, INK)
    addButton(body, "复制摘要", false) { copyReport("通话日志", item.summary) }
    showPanel("记录详情", body)
}
