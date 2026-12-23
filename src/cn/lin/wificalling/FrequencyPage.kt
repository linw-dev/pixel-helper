package cn.lin.wificalling

import android.app.AlertDialog
import android.os.Build
import android.text.InputType
import android.view.View
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import org.json.JSONObject

private const val FREQUENCY_HELP = "频点跟随所选 SIM 的逻辑卡槽。更换 SIM 后，基带中的限制可能仍留在原槽位。\n\nLTE 可指定 1–10 个主服务 EARFCN。聚合辅载波和邻区仍可能使用其他频点。5G 只接受一个已确认的 NR SSB ARFCN。普通载波中心编号和 GSCN 都不可直接填入。\n\n该功能不切换 SA 或 NSA，不锁定 PCI，也不支持单独排除频点。应用或恢复时会重载蜂窝基带，可能短暂中断双卡连接，不会重启手机。\n\n连续调整保留最初原值。若写入失败，会尝试恢复。频段和 Android 扫描范围需单独恢复。卸载前请先恢复原值。"

internal fun MainActivity.renderFrequency() {
    val target = modem.frequencyTarget(sim())
    if (target == null) {
        val info = card()
        paragraph(info, "请选择逻辑卡槽 1 或 2 的 SIM。")
        page.addView(info)
        return
    }
    page.addView(segments(listOf("LTE", "5G SSB"), modem.channels) {
        switchModem { modem.channels = it }
    }, fill(top = 10))
    modemStatus(target, FREQUENCY_HELP)
    if (target.kind == ModemKind.EARFCN && Build.DEVICE == "caiman" && Build.SKU != "GR83Y") {
        val info = card()
        paragraph(info, "本机型号未适配 LTE 频点编辑，当前仅支持 GR83Y。", WARN)
        page.addView(info)
    } else frequencyEditor(target)
    modemControls(target)
}

private fun frequencyLine(channel: Int, nr: Boolean): String {
    if (nr) {
        val khz = RadioSpectrum.nrFrequency(channel) ?: return channel.toString()
        val grid = when (val number = RadioSpectrum.gscn(khz)) {
            null -> "未匹配常规 GSCN"
            2 -> "GSCN 2 · 保留值"
            else -> "GSCN $number"
        }
        return "${RadioSpectrum.formatMhz(khz)} MHz  ·  $grid"
    }
    val band = RadioSpectrum.lte(channel) ?: return channel.toString()
    return "B${band.number}  ·  ${RadioSpectrum.formatMhz(band.frequency(channel))} MHz"
}

private fun MainActivity.frequencyWarning(channels: IntArray, nr: Boolean): String? {
    if (nr) {
        val gscn = RadioSpectrum.nrFrequency(channels.single())?.let(RadioSpectrum::gscn)
        return when (gscn) {
            null -> "未匹配大于 3 MHz 带宽的常规同步栅格。请核对 SSB 来源。"
            2 -> "GSCN 2 是保留值，请核对 SSB 来源。"
            else -> "已匹配常规同步栅格，还需确认目标网络是否实际使用此 SSB。"
        }
    }
    // Warn only about a read setting. A draft for another page has no effect on the device.
    val bands = ModemTarget(ModemKind.LTE, -1)
    val reading = modem.readings[bands] ?: return null
    if (!bands.known(reading.value) || !reading.value.optBoolean("manualEnabled")) return null
    val allowed = reading.value.getJSONArray("bands").ints()
    val conflicts = channels.filter { RadioSpectrum.lte(it)?.number?.let { band -> band !in allowed } == true }
    if (conflicts.isEmpty()) return null
    return "${reading.time} 读取的整机 LTE 频段不包含 ${conflicts.joinToString(", ")} 对应的频段，请先核对。"
}

private fun MainActivity.frequencyEditor(target: ModemTarget) {
    val data = modem.readings[target]?.value
    val known = target.known(data)
    val kind = target.kind
    val nr = kind == ModemKind.SSB
    val original = if (known) data!!.getJSONArray("channels").ints() else intArrayOf()
    val initial = original.joinToString(", ")
    val editor = card()
    fun current() = modem.drafts.getString(target.key) ?: initial
    fun validate(raw: String) = target.validate(raw, "GR83Y", data)
    fun details(channels: IntArray) = channels.joinToString("\n") { "$it  ·  ${frequencyLine(it, nr)}" }
    val input = EditText(this).apply {
        isSingleLine = true
        inputType = if (nr) InputType.TYPE_CLASS_NUMBER else
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        inputStyle(this)
        imeOptions = imeOptions or EditorInfo.IME_ACTION_DONE
        contentDescription = kind.label
        hint = if (nr) "单个 SSB ARFCN" else "如 1300, 6300"
        setText(current())
        setOnEditorActionListener { _, action, _ ->
            if (action != EditorInfo.IME_ACTION_DONE) false else {
                clearFocus()
                window.insetsController?.hide(WindowInsets.Type.ime())
                true
            }
        }
    }
    val undo = toolAction("撤销") {
        input.setText(initial)
        input.setSelection(input.length())
    }
    presetHeader(editor, "频点草稿", undo, kind.preset, "${kind.label}  ·  ${simName()}", {
        validate(current()).joinToString(",")
    }, { details(validate(it)) }, { raw ->
        modem.drafts.putString(target.key, validate(raw).joinToString(", "))
    })
    paragraph(editor, if (nr) "只填已确认的 SSB ARFCN。请勿填写载波中心编号或 GSCN。"
        else "最多 10 个主服务 EARFCN。逗号或空格分隔，自动去重。")
    editor.addView(input, fill(top = 4, bottom = 4))
    val info = text("", 14, MUTED)
    editor.addView(info, fill(top = 8, bottom = 6))
    val list = column()
    editor.addView(list)
    val warning = text("", 14, WARN)
    editor.addView(warning, fill(top = 5, bottom = 4))
    val review = button("核对频点", true) {
        val channels = validate(current())
        val description = buildString {
            append("拟设置\n${details(channels)}")
            frequencyWarning(channels, nr)?.let { append("\n\n$it") }
        }
        reviewModem(target, current(), description)
    }
    addFull(editor, review)
    val rows = mutableListOf<(Int) -> Unit>()
    fun addChannelRow() {
        val item = row()
        val label = bold("", 14)
        val frequency = text("", 13, MUTED)
        val group = column()
        group.addView(label)
        group.addView(frequency, fill(top = 2))
        item.addView(group, flex())
        var channel = 0
        val remove = iconButton(R.drawable.ic_close, "移除频点") {
            val rest = validate(current()).filter { it != channel }
            input.setText(rest.joinToString(", "))
            input.setSelection(input.length())
        }
        item.addView(remove)
        list.addView(item)
        rows.add { number ->
            channel = number
            label.setIfChanged(number.toString())
            frequency.setIfChanged(frequencyLine(number, nr))
            remove.contentDescription = "从草稿移除频点 $number"
        }
    }
    fun bind() {
        val draft = current()
        val parsed = runCatching { validate(draft) }
        val channels = parsed.getOrNull()
        val editing = modem.drafts.containsKey(target.key)
        undo.isEnabled = editing
        undo.alpha = if (editing) 1f else .42f
        review.isEnabled = editing && channels != null && (!known || !channels.contentEquals(original))
        val tip = when {
            draft.isBlank() -> "清空输入框不会解除限制。取消已应用的设置请恢复原值。"
            channels == null -> parsed.exceptionOrNull()?.message.orEmpty()
            original.contentEquals(channels) -> "与当前设置相同。"
            nr -> "同步频率换算"
            else -> "${channels.size} / ${FrequencyNv.LTE_LIST_SIZE} 个频点  ·  频段由 EARFCN 推算"
        }
        info.setIfChanged(tip)
        info.setTextColor(if (draft.isNotBlank() && channels == null) WARN else MUTED)
        val count = channels?.size ?: 0
        while (rows.size < count) addChannelRow()
        for (index in rows.indices) {
            val visible = index < count
            list.getChildAt(index).visibility = if (visible) View.VISIBLE else View.GONE
            if (visible) rows[index](channels!![index])
        }
        val note = if (channels == null) null else frequencyWarning(channels, nr)
        warning.setIfChanged(note.orEmpty())
        warning.visibility = if (note == null) View.GONE else View.VISIBLE
    }
    input.onTextChanged { raw ->
        if (raw == initial) modem.drafts.remove(target.key)
        else modem.drafts.putString(target.key, raw)
        bind()
    }
    bind()
    page.addView(editor)
}

internal fun MainActivity.openLteFrequency(item: JSONObject) {
    val channel = item.measurement("channel") ?: return
    val sub = sim() ?: return
    if (busy || !rootReady || sub.optInt("slot", -1) !in 0..1) return
    val target = ModemTarget(ModemKind.EARFCN, sub.getInt("slot"), sub.simKey())
    val draft = modem.drafts.getString(target.key)
    fun stage(text: String) {
        val values = try { target.validate(text, Build.SKU, null) }
        catch (error: IllegalArgumentException) {
            showHelp("无法带入频点", error.message.orEmpty())
            return
        }
        modem.drafts.putString(target.key, values.joinToString(", "))
        modem.channels = 0
        open(Screen.CHANNELS)
    }
    if (draft.isNullOrBlank()) stage(channel.toString())
    else AlertDialog.Builder(this).setTitle("更新 LTE 频点草稿？")
        .setMessage("${simName()}\n\n现有草稿\n$draft\n\n带入频点\n$channel  ·  ${frequencyLine(channel, false)}\n\n只修改草稿，不会立即写入。")
        .setNegativeButton("取消", null)
        .setNeutralButton("替换草稿") { _, _ -> stage(channel.toString()) }
        .setPositiveButton("追加频点") { _, _ -> stage("$draft,$channel") }.show()
}
