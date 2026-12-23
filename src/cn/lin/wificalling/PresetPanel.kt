package cn.lin.wificalling

import android.app.AlertDialog
import android.graphics.Typeface
import android.text.InputFilter
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout

/** Show the selected record in its editor so users can change SIM or stack before confirming. */
internal fun MainActivity.presetHeader(
    editor: LinearLayout,
    title: String,
    extra: View,
    kind: String,
    scope: String,
    current: () -> String,
    description: (String) -> String,
    load: (String) -> Unit
) {
    fun confirm(record: DraftPresets.Record) {
        val summary = try { description(record.value) } catch (error: Exception) {
            showHelp("无法载入预设", error.message ?: "请检查当前设备是否支持。")
            return
        }
        AlertDialog.Builder(this).setTitle("载入「${record.name}」？")
            .setMessage("$scope\n\n$summary\n\n只替换此范围的草稿，核对后仍需单独应用。")
            .setNegativeButton("取消", null).setPositiveButton("载入") { _, _ ->
                load(record.value)
                pendingPreset = null
                detailPanel?.dismiss()
                render()
                message("已载入「${record.name}」，尚未应用。", false)
            }.show()
    }
    val header = row()
    header.addView(bold(title), flex())
    header.addView(toolAction("预设") {
        runRead("正在读取预设…", { presets.list(kind) }, { records ->
            if (!foreground) return@runRead
            val body = column()
            paragraph(body, scope, INK)
            paragraph(body, "载入会替换本页草稿。预设操作不会写入设备配置。")
            addButton(body, "保存当前草稿", true) {
                val value = try { current() } catch (error: Exception) {
                    showHelp("请检查草稿", error.message ?: "草稿不完整。")
                    return@addButton
                }
                namePreset(kind, value, description(value), records)
            }
            if (records.isEmpty()) paragraph(body, "尚未保存这一类预设。")
            presetRows(body, records) { parent, record ->
                separator(parent)
                val line = if (stackLabels) column() else row()
                val labels = column()
                labels.addView(bold(record.name))
                val summary = runCatching { description(record.value) }.getOrElse { it.message ?: "无法解析此预设" }
                labels.addView(text(summary, 13, MUTED).apply {
                    maxLines = 3
                    ellipsize = android.text.TextUtils.TruncateAt.END
                }, fill(top = 5))
                line.addView(labels, if (stackLabels) fill() else flex())
                val actions = row()
                actions.addView(toolAction("载入") { confirm(record) })
                actions.addView(toolAction("删除") { deletePreset(record) }.apply { setTextColor(DANGER) })
                line.addView(actions)
                parent.addView(line, fill(top = 6, bottom = 6))
            }
            listRow(body, R.drawable.ic_save, "预设管理", "备份与导入") { open(Screen.PRESETS) }
            showPanel("草稿预设", body)
        })
    })
    header.addView(extra)
    editor.addView(header)
    val record = pendingPreset?.takeIf { it.kind == kind } ?: return
    val panel = column()
    panel.background = surface(TINT, false, 16)
    pad(panel, 12, 8, 6, 8)
    toolSectionHeader(panel, "待载入 · ${record.name}", "取消") {
        pendingPreset = null
        panel.visibility = View.GONE
    }
    paragraph(panel, scope, INK)
    addButton(panel, "核对并载入草稿", true) { confirm(record) }
    editor.addView(panel, fill(bottom = 8))
}

internal fun MainActivity.deletePreset(record: DraftPresets.Record) {
    AlertDialog.Builder(this).setTitle("删除「${record.name}」？")
        .setMessage("删除后无法找回，当前草稿和设备配置保持不变。")
        .setNegativeButton("取消", null).setPositiveButton("删除") { _, _ ->
            val inLibrary = tab == Screen.PRESETS
            runTask("正在删除预设…", {
                presets.remove(record)
                if (inLibrary) presets.all() else null
            }, {
                savedPresets = it
                if (pendingPreset?.id == record.id) pendingPreset = null
                message("已删除预设。", false)
            })
        }.show()
}

/** Avoid building thousands of views at once when opening an imported collection. */
internal fun <T> MainActivity.presetRows(parent: LinearLayout, records: List<T>, add: (LinearLayout, T) -> Unit) {
    if (records.isEmpty()) return
    if (records.size <= 12) {
        records.forEach { add(parent, it) }
        return
    }
    val rows = column()
    parent.addView(rows)
    var shown = 0
    val more = toolAction("") {}
    fun append() {
        val end = minOf(records.size, shown + 12)
        while (shown < end) add(rows, records[shown++])
        more.text = "显示更多 · 剩余 ${records.size - shown} 条"
        more.visibility = if (shown < records.size) View.VISIBLE else View.GONE
    }
    more.setOnClickListener { append() }
    parent.addView(more, fill())
    append()
}

private fun MainActivity.namePreset(kind: String, value: String, summary: String, records: List<DraftPresets.Record>) {
    val body = column()
    val name = EditText(this).apply {
        inputStyle(this)
        typeface = Typeface.DEFAULT
        isSingleLine = true
        filters = arrayOf(InputFilter.LengthFilter(40))
        hint = "例如家里、通勤"
        contentDescription = "预设名称"
    }
    paragraph(body, summary, INK)
    body.addView(name, fill(top = 10))
    fun store(title: String) {
        runTask("正在保存预设…", { presets.save(kind, title, value) }, {
            savedPresets = null
            if (pendingPreset?.let { it.kind == kind && it.name == title } == true) pendingPreset = null
            message("已保存预设「$title」。", false)
        })
    }
    val save = button("保存预设", true) {
        val title = name.text.toString().trim()
        if (records.none { it.name == title }) store(title)
        else AlertDialog.Builder(this).setTitle("替换已有预设？")
            .setMessage("将用当前草稿更新「$title」。")
            .setNegativeButton("取消", null).setPositiveButton("更新") { _, _ -> store(title) }.show()
    }
    save.isEnabled = false
    name.onTextChanged { save.isEnabled = it.isNotBlank() }
    addFull(body, save)
    showPanel("保存草稿预设", body)
}
