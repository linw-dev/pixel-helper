package cn.lin.wificalling

import android.app.AlertDialog
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal class ScanState {
    var drafts = Bundle()
    var reading: JSONObject? = null
    var readTime = ""
    var source = ""

    fun accept(result: JSONObject) {
        reading = result
        readTime = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
    }

    fun expire() {
        reading = null
        readTime = ""
        source = ""
    }
}

private fun scanEntries(draft: Array<String>) = RadioSelection.parse(draft[0], draft[1], draft[2], draft[3])

internal fun describeDraft(draft: Array<String>) = scanEntries(draft).joinToString("\n") {
    "${it.technology}  ·  ${it.label}  ·  ${it.range}"
}

internal fun decodePreset(value: String): Array<String> {
    val data = JSONArray(value)
    require(data.length() == 4) { "预设需要完整的 LTE 和 NR 范围。" }
    return Array(4) { data.getString(it) }.also { scanEntries(it) }
}

private fun describeSelection(selection: JSONArray): String {
    if (selection.length() == 0) return "空列表（系统未返回限制）"
    return (0 until selection.length()).joinToString("\n") { i ->
        val entry = selection.getJSONObject(i)
        val network = entry.getInt("accessNetwork")
        val name = when (network) { 3 -> "LTE"; 6 -> "5G NR"; else -> "制式 $network" }
        val prefix = when (network) { 3 -> "B"; 6 -> "n"; else -> "" }
        val bands = entry.getJSONArray("bands")
        val channels = entry.getJSONArray("channels")
        val bandText = (0 until bands.length()).joinToString(", ") { prefix + bands.getInt(it) }
        val channelText = (0 until channels.length()).joinToString(", ") { channels.getInt(it).toString() }
        "$name  ·  ${bandText.ifEmpty { "不限频段" }}  ·  ${channelText.ifEmpty { "不限频点" }}"
    }
}

internal fun MainActivity.readScan(after: ((JSONObject) -> Unit)? = null) {
    val current = sim() ?: return
    if (!rootReady || busy) return
    scan.reading = null
    runRead("正在读取扫描范围…", {
        val result = root.bridge("radio-status", current.getInt("subId").toString())
        if (result.optInt("subId", -1) != current.getInt("subId")) throw Exception("扫描范围返回的 SIM 编号不符。")
        result
    }, { result ->
        scan.accept(result)
        if (result.has("readError")) showError("读取扫描范围失败，请检查授权和系统支持。")
        else if (foreground && sim()?.simKey() == current.simKey()) after?.invoke(result)
    })
}

internal fun MainActivity.stageScanDraft(draft: Array<String>, note: String) {
    val key = sim()?.simKey() ?: return
    fun insert() {
        if (draft.all { it.isBlank() }) scan.drafts.remove(key)
        else scan.drafts.putStringArray(key, draft.copyOf())
        scan.source = note
        open(Screen.SCAN)
    }
    if (scan.drafts.containsKey(key)) {
        AlertDialog.Builder(this).setTitle("替换此 SIM 的扫描草稿？")
            .setMessage("现有草稿尚未应用。带入这次测量会覆盖草稿，无线电设置保持不变。")
            .setNegativeButton("取消", null).setPositiveButton("替换") { _, _ -> insert() }.show()
    } else insert()
}

internal fun MainActivity.renderScan() {
    val sub = sim() ?: return
    val key = sub.simKey()
    val reading = scan.reading?.takeIf { it.optInt("subId", -1) == selectedSub }
    val selection = reading?.optJSONArray("selection")
    val summary = card()
    toolSectionHeader(summary, "当前扫描范围", "读取") { readScan() }
    when {
        reading == null -> paragraph(summary, "尚未读取。此处只显示系统的搜网限制。")
        reading.has("readError") -> paragraph(summary, "读取失败。请检查授权和当前固件支持。", WARN)
        selection == null -> paragraph(summary, "未获得有效的范围。", WARN)
        else -> {
            paragraph(summary, describeSelection(selection), INK)
            if (selection.length() == 0) paragraph(summary, "可能为自动选择，也可能是固件不支持回读。")
            paragraph(summary, "${scan.readTime}  ·  当前连接请看「小区」")
            if (reading.has("accepted")) paragraph(summary, reading.optString("message"),
                if (reading.optBoolean("verified")) GREEN else WARN)
            val actions = row()
            if (selection.length() > 0) {
                val original = runCatching { RadioHistory.draftFor(selection) }
                if (original.isSuccess) {
                    actions.addView(toolAction("复制为草稿") {
                        replaceDraft(key, original.getOrThrow())
                    }, flex())
                } else paragraph(summary, "原范围无法完整转换为草稿，修改后可能无法原样恢复。", WARN)
            }
            if (Build.DEVICE == "caiman") actions.addView(toolAction("恢复自动选择", this::resetRadio), flex())
            if (actions.childCount > 0) summary.addView(actions)
        }
    }
    page.addView(summary)

    val draft = scan.drafts.getStringArray(key) ?: arrayOf("", "", "", "")
    val editor = card()
    val help = toolAction("说明") {
        showHelp("如何填写扫描范围", "只限制所选 SIM 的搜网范围，无法锁定驻留小区或 PCI。\n\n频段可直接填 B3、n78 等。频点单位为 EARFCN 或 NR-ARFCN，请勿填写 MHz。多个值用逗号或空格分隔。\n\n频点留空表示不限制频点。某制式两项都留空则从范围中排除。5G NSA 需保留 LTE 锚点。\n\n开启重启保留后，首次解锁会尝试补用已确认的扫描范围。重连后建议重新读取。要恢复备份，请进入「修改与恢复」。")
    }
    presetHeader(editor, "扫描草稿", help, "android-scan", "Android 扫描范围  ·  ${simName()}", {
        scanEntries(draft)
        JSONArray(draft.toList()).toString()
    }, { describeDraft(decodePreset(it)) }, { value ->
        scan.drafts.putStringArray(key, decodePreset(value))
        scan.source = ""
    })
    val source = paragraph(editor, scan.source, GREEN)
    source.visibility = if (scan.source.isBlank()) View.GONE else View.VISIBLE
    val hint = text("", 14, MUTED)
    val preview = button("核对扫描范围", true) { reviewScan(draft.copyOf()) }
    val clear = button("清空草稿", false) { replaceDraft(key, arrayOf("", "", "", "")) }
    fun bind() {
        val empty = draft.all { it.isBlank() }
        clear.isEnabled = !empty
        val entries = runCatching { scanEntries(draft) }
        preview.isEnabled = !empty && entries.isSuccess
        val warning = entries.getOrNull()?.mapNotNull { it.mismatch() }?.joinToString("\n").orEmpty()
        val message = when {
            empty -> "至少选一个频段。频点留空表示不限频点。"
            entries.isFailure -> entries.exceptionOrNull()?.message.orEmpty()
            warning.isNotEmpty() -> warning
            entries.getOrThrow().none { it.lte } -> "仅扫描 NR。使用 5G NSA 时需要保留 LTE。"
            entries.getOrThrow().none { !it.lte } -> "仅扫描 LTE，NR 未纳入范围。"
            else -> "LTE 和 NR 均已纳入范围。"
        }
        hint.setIfChanged(message)
        hint.setTextColor(when {
            empty -> MUTED
            entries.isFailure || warning.isNotEmpty() -> WARN
            else -> GREEN
        })
    }
    fun changed() {
        if (draft.all { it.isBlank() }) scan.drafts.remove(key)
        else scan.drafts.putStringArray(key, draft)
        scan.source = ""
        source.visibility = View.GONE
        bind()
    }
    scanRow(editor, "LTE", "EARFCN", draft, 0, ::changed)
    separator(editor)
    scanRow(editor, "5G NR", "NR-ARFCN", draft, 2, ::changed)
    editor.addView(hint, fill(top = 12, bottom = 4))
    if (Build.DEVICE != "caiman") paragraph(editor, "此设备仅可预览。写入仅适用于 Pixel 9 Pro（caiman）。", WARN)
    addFull(editor, preview)
    addFull(editor, clear)
    bind()
    page.addView(editor)
}

private fun MainActivity.replaceDraft(key: String, replacement: Array<String>) {
    val empty = replacement.all { it.isBlank() }
    fun replace() {
        if (empty) scan.drafts.remove(key) else scan.drafts.putStringArray(key, replacement)
        scan.source = ""
        render()
    }
    if (!scan.drafts.containsKey(key)) return replace()
    val action = if (empty) "清空" else "替换"
    AlertDialog.Builder(this).setTitle("${action}此 SIM 的草稿？")
        .setMessage("已应用的扫描范围和保存的预设都会保留。")
        .setNegativeButton("取消", null).setPositiveButton(action) { _, _ -> replace() }.show()
}

private fun MainActivity.scanRow(
    parent: LinearLayout, name: String, channel: String, draft: Array<String>, offset: Int, changed: () -> Unit
) {
    val lte = offset == 0
    val stacked = resources.configuration.let { it.screenWidthDp < 360 || it.fontScale > 1.15f }
    fun field(index: Int, label: String, example: String) = EditText(this).apply {
        isSingleLine = true
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        inputStyle(this)
        hint = example
        contentDescription = "$name $label"
        setText(draft[index])
        onTextChanged {
            draft[index] = it
            changed()
        }
    }
    val bands = field(offset, "频段", if (lte) "B1, B3" else "n78")
    val channels = field(offset + 1, channel, "不限")
    toolSectionHeader(parent, name, "选择频段") {
        val selected = runCatching { RadioSelection.parseBands(bands.text.toString(), lte) }.getOrElse {
            showHelp("请检查频段", it.message.orEmpty())
            return@toolSectionHeader
        }.toSortedSet()
        val prefix = if (lte) "B" else "n"
        val panel = column()
        paragraph(panel, "以下为 Android 接口定义的频段。设备与运营商支持情况需另行确认。")
        val grid = bandGrid(prefix, RadioSelection.availableBands(lte).toSet(), selected) {}
        panel.addView(grid)
        addButton(panel, "填入 $name 草稿", true) {
            bands.setText(selected.joinToString(", ") { "$prefix$it" })
            detailPanel?.dismiss()
        }
        showPanel("$name 频段", panel)
    }
    val inputs = if (stacked) column() else row()
    fun addField(label: String, input: EditText, second: Boolean) {
        val group = column()
        group.addView(text(label, 12, MUTED), fill(bottom = 5))
        group.addView(input, fill())
        inputs.addView(group, if (stacked) fill(top = if (second) 8 else 0) else flex(start = if (second) 10 else 0))
    }
    addField("频段", bands, false)
    addField(channel, channels, true)
    parent.addView(inputs, fill(bottom = 6))
}

internal fun MainActivity.resetRadio() {
    if (Build.DEVICE != "caiman") {
        showHelp("此设备仅可预览", "恢复自动选择需要 Pixel 9 Pro（caiman）和可用的系统接口。")
        return
    }
    reviewScan(null)
}

private fun MainActivity.reviewScan(draft: Array<String>?) {
    val sub = sim() ?: return
    if (!rootReady || busy) return
    val supported = Build.DEVICE == "caiman"
    val status = scan.reading?.takeIf { it.optInt("subId", -1) == selectedSub && !it.has("readError") }
    val displayed = status?.optJSONArray("selection")
    if (supported && displayed == null) {
        readScan { result ->
            if (result.optJSONArray("selection") == null) showError("无法读取原值，未执行修改。")
            else reviewScan(draft)
        }
        return
    }
    val resetting = draft == null
    val details = buildString {
        appendLine(simName())
        appendLine()
        appendLine("当前范围")
        appendLine(displayed?.let { describeSelection(it) } ?: "未读取")
        appendLine()
        appendLine("修改后")
        appendLine(if (draft == null) "清空 Android 扫描限制" else describeDraft(draft))
        if (draft != null) {
            for (entry in scanEntries(draft)) entry.mismatch()?.let { appendLine(it) }
        }
        appendLine()
        if (!supported) {
            append("当前设备仅可预览，未开放写入。")
            return@buildString
        }
        if (displayed != null && runCatching { RadioHistory.draftFor(displayed) }.isFailure)
            appendLine("现有范围无法完整转换，修改后可能无法原样恢复。")
        if (resetting) appendLine("保留当前草稿和基带频段、频点设置。")
        else {
            appendLine("替换此 SIM 的扫描范围，无法锁定驻留小区。")
            if (globalSettings.enabled) appendLine("已开启重启保留，解锁后会尝试重新应用。")
        }
        append("可能短暂影响通话和数据服务。")
    }
    val dialog = AlertDialog.Builder(this)
        .setTitle(if (resetting) "恢复自动选择？" else "核对扫描范围")
        .setMessage(details).setNegativeButton(if (supported) "取消" else "关闭", null)
    if (supported && displayed != null) {
        dialog.setPositiveButton(if (resetting) "恢复" else "应用") { _, _ ->
            if (busy || !rootReady || sim()?.simKey() != sub.simKey()) return@setPositiveButton
            scan.reading = null
            runTask("正在核对并提交扫描范围…", {
                synchronized(GlobalSettings.operationLock) { radioHistory.applyChecked(sub, displayed, draft) }
            }, { result ->
                scan.accept(result)
                expireCallingState()
                clearCells()
                val verified = result.optBoolean("verified")
                if (verified && !resetting) {
                    scan.drafts.remove(sub.simKey())
                    scan.source = ""
                }
                message(result.optString("message"), !verified)
            })
        }
    }
    dialog.show()
}
