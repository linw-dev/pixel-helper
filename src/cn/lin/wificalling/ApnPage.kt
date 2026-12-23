package cn.lin.wificalling

import android.app.AlertDialog
import android.graphics.Typeface
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.Button
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val APN_BATCH = 12

internal class ApnItem(val entry: ApnStore.Entry, val record: ApnHistory.Record?) {
    val ims = entry.hasIms()
    val searchable = "${entry.name} ${entry.apn} ${entry.types}".lowercase()
}

internal class ApnPage(entries: List<ApnStore.Entry>, records: List<ApnHistory.Record>, operator: String) {
    private val changes = records.filter { it.active && it.operator == operator }.associateBy { it.rowId }
    val items = entries.map { ApnItem(it, changes[it.id]) }
    val readTime = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
    var filter = 0
    var query = ""
    var shown = APN_BATCH

    fun filtered(): List<ApnItem> {
        val terms = query.lowercase().split(' ').filter { it.isNotBlank() }
        if (filter == 0 && terms.isEmpty()) return items
        return items.filter { item ->
            val include = when (filter) {
                1 -> item.ims
                2 -> item.record != null
                else -> true
            }
            include && terms.all { it in item.searchable }
        }
    }
}

internal fun MainActivity.readApn() {
    val current = sim() ?: return
    val operator = current.optString("operatorNumeric")
    runRead("正在读取接入点…", {
        ApnPage(apns.read(operator), apns.history(), operator)
    }, this::bindApnPage)
}

private fun MainActivity.bindApnPage(next: ApnPage) {
    apnPage?.let {
        next.filter = it.filter
        next.query = it.query
        next.shown = it.shown
    }
    apnPage = next
}

internal fun MainActivity.renderApn() {
    val current = sim() ?: return
    val state = apnPage
    val panel = card()
    val line = row()
    val count = bold("运营商接入点")
    line.addView(count, flex())
    if (state != null) line.addView(text(state.readTime, 13, MUTED))
    line.addView(if (state == null) toolAction("读取", this::readApn)
        else iconButton(R.drawable.ic_refresh, "刷新 APN 类型", this::readApn))
    panel.addView(line)
    page.addView(panel)
    if (state == null || state.items.isEmpty()) {
        paragraph(panel, if (state == null) "读取后可核对 APN 类型。修改会影响同运营商的其他 SIM。"
            else "没有找到 APN 条目，请确认 SIM 和授权状态。")
        listRow(panel, R.drawable.ic_history, "修改与恢复", "查看原值", this::openRecovery)
        return
    }
    val search = EditText(this).apply {
        inputStyle(this)
        isSingleLine = true
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        typeface = Typeface.DEFAULT
        hint = "搜索名称、APN 或类型"
        contentDescription = "搜索接入点"
        setText(state.query)
        setSelection(text.length)
        imeOptions = imeOptions or EditorInfo.IME_ACTION_DONE
        setOnEditorActionListener { _, action, _ ->
            if (action != EditorInfo.IME_ACTION_DONE) false else {
                clearFocus()
                windowInsetsController?.hide(WindowInsets.Type.ime())
                true
            }
        }
    }
    val searchRow = row()
    val clear = iconButton(R.drawable.ic_close, "清除接入点搜索") { search.setText("") }
    searchRow.addView(search, flex())
    searchRow.addView(clear)
    panel.addView(searchRow, fill(top = 6))
    val filters = column()
    panel.addView(filters, fill(top = 10))
    val rows = column()
    val empty = paragraph(rows, "没有匹配条目。可切换到全部或清空搜索。")
    page.addView(rows)

    val tiles = mutableListOf<ApnRow>()
    var result = state.filtered()
    lateinit var next: Button
    fun update() {
        count.setIfChanged("接入点  ${result.size}")
        clear.visibility = if (state.query.isEmpty()) View.GONE else View.VISIBLE
        empty.visibility = if (result.isEmpty()) View.VISIBLE else View.GONE
        val size = minOf(state.shown, result.size)
        while (tiles.size < size) {
            val tile = ApnRow(this) { editApn(current, it.entry, it.record) }
            tiles.add(tile)
            rows.addView(tile.view, fill(top = 8))
        }
        for (index in tiles.indices) tiles[index].bind(if (index < size) result[index] else null)
        val left = result.size - size
        next.visibility = if (left > 0) View.VISIBLE else View.GONE
        next.setIfChanged("再显示 ${minOf(left, APN_BATCH)} 条  ·  剩余 $left 条")
    }
    next = button("显示更多", false) {
        state.shown += APN_BATCH
        update()
    }
    addFull(page, next)
    fun filter() {
        result = state.filtered()
        state.shown = APN_BATCH
        update()
    }
    val names = listOf("全部 ${state.items.size}", "IMS ${state.items.count { it.ims }}",
        "有记录 ${state.items.count { it.record != null }}")
    fun select() {
        filters.removeAllViews()
        filters.addView(segments(names, state.filter) {
            state.filter = it
            select()
            filter()
        })
    }
    select()
    search.onTextChanged { state.query = it; filter() }
    update()
    val more = card()
    listRow(more, R.drawable.ic_history, "修改与恢复", "查看原值", this::openRecovery)
    paragraph(more, "IMS 筛选只显示明确标注 ims 的条目。APN 可能由同运营商的多张 SIM 共享。")
    page.addView(more)
}

private class ApnRow(private val ui: MainActivity, edit: (ApnItem) -> Unit) {
    val view = ui.row()
    private val name = ui.bold("", 15)
    private val apn = ui.text("", 14, ui.MUTED)
    private val types = ui.mono("", 13, ui.INK)
    private val badge = ui.badge("")
    private var current: ApnItem? = null

    init {
        with(ui) {
            view.background = ripple(SURFACE, false, 18)
            pad(view, 16, 14, 12, 14)
            view.isFocusable = true
            view.setOnClickListener { current?.let(edit) }
            val data = column()
            val header = row()
            header.addView(name, flex())
            header.addView(badge)
            data.addView(header)
            data.addView(apn, fill(top = 4))
            data.addView(types, fill(top = 6))
            view.addView(data, flex())
            view.addView(icon(R.drawable.ic_chevron_right, MUTED), square(18).apply { marginStart = dp(8) })
        }
    }

    fun bind(item: ApnItem?) {
        if (current === item) return
        current = item
        view.visibility = if (item == null) View.GONE else View.VISIBLE
        if (item == null) return
        name.setIfChanged(item.entry.name.ifBlank { "未命名接入点" })
        apn.setIfChanged(item.entry.apn)
        types.setIfChanged(typeLabel(item.entry.types))
        types.setTextColor(if (item.ims) ui.GREEN else ui.INK)
        val changed = item.record != null
        badge.visibility = if (changed || item.ims) View.VISIBLE else View.GONE
        if (changed || item.ims) {
            badge.setIfChanged(if (changed) "有记录" else "IMS")
            badge.setTextColor(if (changed) ui.WARN else ui.GREEN)
            badge.background = ui.surface(if (changed) ui.WARN_TINT else ui.TINT, false, 24)
        }
    }
}

private fun typeLabel(types: String) = when (types) {
    "" -> "空类型"
    "NULL" -> "数据库 NULL"
    else -> types
}

private fun MainActivity.editApn(sub: JSONObject, entry: ApnStore.Entry, record: ApnHistory.Record?) {
    if (busy || sim()?.simKey() != sub.simKey()) return
    val panel = column()
    panel.addView(bold(entry.name))
    paragraph(panel, "${entry.apn}  ·  运营商 ${sub.optString("operatorNumeric")}")
    value(panel, "读回类型", typeLabel(entry.types))
    val conflict = record != null && (!record.matches(entry) || !record.accepts(entry.types))
    if (record != null && record.matches(entry)) {
        value(panel, "首次修改前", typeLabel(record.originalTypes))
        clickableRow(panel, "修改与恢复", record.status, this::openRecovery)
    }
    if (entry.types == "NULL" || conflict) {
        paragraph(panel, if (conflict) "条目或类型与原值记录不一致。请核对外部修改，暂不覆盖。"
            else "数据库 NULL 与空字符串含义不同。此条目仅供查看。", WARN)
        showPanel("APN 类型", panel)
        return
    }
    val input = EditText(this).apply {
        inputStyle(this)
        isSingleLine = true
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        typeface = Typeface.MONOSPACE
        hint = "例如 default,supl"
        contentDescription = "接入点类型，用逗号分隔"
        setText(entry.types)
        setSelection(text.length)
    }
    panel.addView(input, fill(top = 10))
    val controls = row()
    controls.addView(text("点选增减类型", 13, MUTED), flex())
    controls.addView(toolAction("撤销编辑") {
        input.setText(entry.types)
        input.setSelection(input.length())
    })
    panel.addView(controls)
    val chips = listOf("default", "supl", "mms", "ims", "dun", "xcap")
    val buttons = chips.associateWith { token ->
        bold(token, 14).apply {
            gravity = Gravity.CENTER
            minimumHeight = dp(48)
            isFocusable = true
            setOnClickListener {
                val values = if (input.text.isBlank()) mutableListOf() else {
                    val text = try { ApnStore.normalizeTypes(input.text.toString()) }
                    catch (failure: Exception) {
                        input.error = failure.message
                        return@setOnClickListener
                    }
                    text.split(',').toMutableList()
                }
                if (!values.remove(token)) values.add(token)
                input.setText(values.joinToString(","))
                input.setSelection(input.length())
            }
        }
    }
    buttons.values.chunked(3).forEach { group ->
        val line = row()
        group.forEachIndexed { index, view -> line.addView(view, flex(start = if (index == 0) 0 else 6)) }
        panel.addView(line, fill(top = 6))
    }
    val note = paragraph(panel, "", GREEN)
    if (entry.apn.equals("ims", true) || entry.types.equals("ims", true))
        paragraph(panel, "这可能是专用 IMS 接入点，更改类型可能导致通话或短信异常。", WARN)
    paragraph(panel, "一经保存即生效，可能影响同运营商的其他 SIM。助手会先备份原类型。")
    val review = button("核对更改", true) {
        val desired = ApnStore.normalizeTypes(input.text.toString())
        confirmApn(sub, entry, desired)
    }
    addFull(panel, review)

    val before = entry.types.lowercase().split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    fun update(text: String) {
        val result = runCatching { ApnStore.normalizeTypes(text) }
        val after = result.getOrNull()?.split(',')?.toSet().orEmpty()
        for ((token, chip) in buttons) {
            val enabled = token in after
            if (chip.isSelected == enabled && chip.background != null) continue
            chip.isSelected = enabled
            chip.setTextColor(if (enabled) ON_GREEN else INK)
            chip.background = ripple(if (enabled) GREEN else SOFT, false, 14)
        }
        val changed = text != entry.types && after != before
        val error = result.exceptionOrNull()?.message
        note.text = when {
            text == entry.types -> "尚未更改类型"
            error != null -> error
            !changed -> "类型与当前值相同"
            else -> listOfNotNull(
                (after - before).takeIf { it.isNotEmpty() }?.joinToString(", ", "新增  "),
                (before - after).takeIf { it.isNotEmpty() }?.joinToString(", ", "移除  ")
            ).joinToString("\n")
        }
        note.setTextColor(when {
            text != entry.types && error != null -> WARN
            changed -> GREEN
            else -> MUTED
        })
        review.isEnabled = changed && error == null
    }
    input.onTextChanged(::update)
    update(entry.types)
    showPanel("编辑 APN 类型", panel)
}

private fun MainActivity.confirmApn(sub: JSONObject, entry: ApnStore.Entry, desired: String) {
    val operator = sub.getString("operatorNumeric")
    val detail = "${entry.name}  ·  ${entry.apn}\n${simName()}  ·  $operator\n\n" +
        "当前   ${typeLabel(entry.types)}\n改为   $desired\n\n" +
        "这可能同时影响其他 SIM 的数据、IMS 和 MMS。请在没有通话时保存。"
    AlertDialog.Builder(this).setTitle("保存 APN 类型？").setMessage(detail)
        .setNegativeButton("返回编辑", null).setPositiveButton("保存") { _, _ ->
            if (busy || sim()?.simKey() != sub.simKey()) return@setPositiveButton
            runTask("正在备份并核对 APN…", {
                ApnPage(apns.update(sub, entry, desired), apns.history(), operator)
            }, {
                bindApnPage(it)
                expireCallingState()
                message("APN 已写入并读回。可以在「修改与恢复」中撤销。", false)
            })
        }.show()
}
