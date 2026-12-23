package cn.lin.wificalling

import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.text.InputFilter
import android.widget.EditText
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal const val PRESET_IMPORT = 42

internal fun MainActivity.readPresetLibrary() {
    runRead("正在读取本机预设…", presets::all, { savedPresets = it })
}

private fun presetTitle(kind: String) =
    ModemKind.entries.find { it.preset == kind }?.label ?: "Android 扫描范围"

private fun presetDetails(kind: String, value: String) = when (kind) {
    "android-scan" -> describeDraft(decodePreset(value))
    "lte-bands" -> value.split(',').joinToString("  ") { "B$it" }
    "nr-sa-bands", "nr-nsa-bands" -> value.split(',').joinToString("  ") { "n$it" }
    else -> value.replace(",", ", ")
}

internal fun MainActivity.renderPresetLibrary() {
    val records = savedPresets
    val info = card(top = 0)
    toolSectionHeader(info, "草稿预设" + (records?.let { "  ${it.size}" } ?: ""), "刷新", this::readPresetLibrary)
    paragraph(info, "普通 JSON 备份不加密。导入只增加本机预设，载入草稿和应用设置都需要另外操作。")
    val actions = row()
    actions.addView(button("从文件导入", false, this::choosePresetArchive), flex())
    actions.addView(button("备份全部", true) {
        if (!records.isNullOrEmpty()) backup(records)
    }.apply { isEnabled = !records.isNullOrEmpty() }, flex(start = 8))
    info.addView(actions, fill(top = 8))
    listRow(info, R.drawable.ic_lock, "加密备份", "预设与场景", this::privateBackup)
    page.addView(info)
    if (records == null) return
    if (records.isEmpty()) {
        val empty = card()
        heading(empty, "尚未保存预设")
        paragraph(empty, "在无线电页填写草稿后，点「预设」即可命名保存。")
        listRow(empty, R.drawable.ic_nav_radio, "前往无线电", "频段与扫描") { open(Screen.BANDS) }
        page.addView(empty)
        return
    }
    val time = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
    for ((kind, group) in records.groupBy { it.kind }) {
        val list = card()
        toolSectionHeader(list, presetTitle(kind), "打开编辑页") { openPresetEditor(kind) }
        presetRows(list, group) { rows, record ->
            clickableRow(rows, record.name, time.format(Date(record.savedAt))) { presetDetail(record) }
        }
        page.addView(list)
    }
}

private fun MainActivity.openPresetEditor(kind: String, record: DraftPresets.Record? = null) {
    pendingPreset = record
    val screen = when (kind) {
        "android-scan" -> Screen.SCAN
        "lte-frequency", "nr-frequency" -> {
            modem.channels = if (kind == "lte-frequency") 0 else 1
            Screen.CHANNELS
        }
        else -> {
            modem.bands = when (kind) { "nr-sa-bands" -> 1; "nr-nsa-bands" -> 2; else -> 0 }
            Screen.BANDS
        }
    }
    open(screen)
}

private fun MainActivity.presetDetail(record: DraftPresets.Record) {
    val body = column()
    heading(body, presetTitle(record.kind))
    val summary = runCatching { presetDetails(record.kind, record.value) }.getOrDefault("无法解析此预设。")
    paragraph(body, summary, INK)
    paragraph(body, "先在编辑页核对作用范围，确认载入后才会替换草稿。")
    listRow(body, R.drawable.ic_nav_radio, "带到编辑页", "待确认载入") { openPresetEditor(record.kind, record) }
    listRow(body, R.drawable.ic_save, "单独备份", "JSON") { backup(listOf(record)) }
    listRow(body, R.drawable.ic_edit, "重命名", "") { renamePreset(record) }
    val remove = toolAction("删除此预设") { deletePreset(record) }
    remove.setTextColor(DANGER)
    body.addView(remove, fill(top = 8))
    showPanel(record.name, body)
}

private fun MainActivity.renamePreset(record: DraftPresets.Record) {
    val body = column()
    paragraph(body, presetTitle(record.kind))
    val input = EditText(this).apply {
        inputStyle(this)
        isSingleLine = true
        typeface = Typeface.DEFAULT
        filters = arrayOf(InputFilter.LengthFilter(40))
        contentDescription = "预设名称"
        setText(record.name)
        selectAll()
    }
    body.addView(input, fill(top = 8))
    val save = button("保存名称", true) {
        val name = input.text.toString().trim()
        if (savedPresets.orEmpty().any { it.kind == record.kind && it.name == name }) {
            input.error = "同类预设已使用这个名称。"
            return@button
        }
        runTask("正在保存预设名称…", {
            presets.rename(record, name)
            presets.all()
        }, { savedPresets = it; message("已更新预设名称。", false) })
    }
    save.isEnabled = false
    input.onTextChanged { save.isEnabled = it.isNotBlank() && it.trim() != record.name }
    addFull(body, save)
    showPanel("重命名", body)
}

private fun MainActivity.backup(records: List<DraftPresets.Record>) {
    runRead("正在整理草稿…", { PresetArchive.encode(records) }, {
        reportPreview(it, "预设备份 · ${records.size} 条", "pixel-helper-presets-", ReportType.JSON)
    })
}

private fun MainActivity.choosePresetArchive() {
    val picker = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
        addCategory(Intent.CATEGORY_OPENABLE)
        type = ReportType.JSON.mime
    }
    try { startActivityForResult(picker, PRESET_IMPORT) }
    catch (_: Exception) { showError("无法打开系统文件选择器。") }
}

internal fun MainActivity.readPresetArchive(uri: Uri) {
    runRead("正在检查预设文件…", {
        require(uri.scheme == "content") { "请通过系统文件选择器选择文件。" }
        val drafts = try {
            contentResolver.openInputStream(uri)?.use(PresetArchive::read) ?: error("无法读取文件。")
        } catch (_: java.io.IOException) { error("文件读取失败，请重新选择。") }
        val records = presets.all()
        val existing = records.mapTo(hashSetOf()) { it.kind to it.name }
        val (additions, skipped) = drafts.partition { it.key !in existing }
        Triple(records, additions, skipped)
    }, { (records, additions, skipped) ->
        savedPresets = records
        val body = column()
        heading(body, "可新增 ${additions.size} 条  ·  跳过 ${skipped.size} 条")
        paragraph(body, "同类同名时保留本机版本。导入不会载入草稿，也不会应用到设备。")
        if (additions.isNotEmpty()) {
            val selected = additions.toMutableSet()
            val controls = mutableListOf<android.widget.Switch>()
            val save = button("", true) {
                val chosen = additions.filter { it in selected }
                runTask("正在保存预设…", {
                    presets.addMissing(chosen) to presets.all()
                }, { (count, saved) ->
                    savedPresets = saved
                    message("已新增 $count 条预设，设备配置保持不变。", false)
                })
            }
            val all = toolAction("") {}
            fun update() {
                save.isEnabled = selected.isNotEmpty()
                save.text = if (selected.isEmpty()) "请先选择预设" else "导入 ${selected.size} 条预设"
                all.text = if (selected.isEmpty()) "全选" else "取消全选"
            }
            if (additions.size > 1) {
                all.setOnClickListener {
                    val select = selected.isEmpty()
                    if (select) selected.addAll(additions) else selected.clear()
                    controls.forEach { it.isChecked = select }
                    update()
                }
                body.addView(all)
            }
            presetRows(body, additions) { rows, draft ->
                val control = toggle(rows, "${draft.name}  ·  ${presetTitle(draft.kind)}", draft in selected)
                controls.add(control)
                control.setOnCheckedChangeListener { _, on ->
                    if (on) selected.add(draft) else selected.remove(draft)
                    update()
                }
                paragraph(rows, presetDetails(draft.kind, draft.value))
            }
            update()
            addFull(body, save)
        }
        if (skipped.isNotEmpty()) {
            heading(body, "已跳过")
            presetRows(body, skipped) { rows, draft ->
                paragraph(rows, "${draft.name}  ·  ${presetTitle(draft.kind)}")
            }
        }
        showPanel("导入预览", body)
    })
}
