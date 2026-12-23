package cn.lin.wificalling

import android.app.AlertDialog
import android.content.res.Resources
import android.graphics.Typeface
import android.text.InputFilter
import android.view.View
import android.widget.EditText
import org.json.JSONObject

internal fun MainActivity.openWfcName() {
    if (busy || !rootReady) return
    val key = sim()?.simKey() ?: return
    val origin = tab
    runRead("正在读取 WLAN 通话名称…", {
        val snapshot = root.bridge("snapshot")
        val record = configHistory.history().firstOrNull { it.active && it.id == "set-wfc-name:$key" }
        snapshot to record
    }, { (snapshot, record) ->
        applySnapshot(snapshot)
        taskHandler.post {
            if (!foreground || isFinishing || isDestroyed || tab != origin) return@post
            val current = sim()
            if (current == null || current.simKey() != key) {
                showError("所选 SIM 已变化，请重新选择。")
            } else showNameOptions(current, record)
        }
    })
}

private val nameFormats = arrayOf("保持当前格式", "名称 + WLAN 通话", "仅名称", "仅 WLAN 通话")

internal fun MainActivity.showNameOptions(sub: JSONObject, original: ConfigHistory.Record?) {
    val config = sub.optJSONObject("config") ?: JSONObject()
    val override = config.opt(RootBridge.CARRIER_NAME_OVERRIDE) as? Boolean
    val currentName = config.opt(RootBridge.CARRIER_NAME) as? String
    val scope = simName()
    val body = column()
    paragraph(body, "$scope  ·  仅设置这张 SIM")
    val known = listOf(RootBridge.WFC_NAME_FORMAT, RootBridge.WFC_DATA_NAME_FORMAT,
        RootBridge.WFC_FLIGHT_NAME_FORMAT).all { config.opt(it) is Number }
    if (!known || currentName == null || override == null) {
        paragraph(body, "名称配置未读完整。请关闭此面板，刷新通话状态后再试。", WARN)
        showPanel("WLAN 通话名称", body)
        return
    }

    val currentChoice = WfcNameFormat.selection(config)
    var choice = currentChoice
    val carrier = if (override) currentName else sub.optString("carrierName").ifBlank { "运营商" }
    val editable = rootReady && root.hasRootIdentity()
    val system = Resources.getSystem()
    val formatId = system.getIdentifier("wfcSpnFormats", "array", "android")
    val templates = if (formatId != 0) system.getStringArray(formatId) else emptyArray()
    val preview = column().apply {
        background = surface(TINT, false, 18)
        pad(this, 16, 14, 16, 14)
        addView(text("普通通话显示示例", 12, GREEN))
    }
    val example = bold("", 19, GREEN)
    preview.addView(example, fill(top = 6))
    body.addView(preview, fill(top = 8, bottom = 8))
    value(body, "当前名称", if (override) "$carrier · 自定义" else "$carrier · 运营商")
    val formatRow = column()
    body.addView(formatRow)
    val custom = toggle(body, "使用新的自定义名称", false)
    custom.isEnabled = editable
    val name = EditText(this).apply {
        inputStyle(this)
        typeface = Typeface.DEFAULT
        isSingleLine = true
        hint = "例如主卡、工作卡"
        contentDescription = "自定义通话名称"
        filters = arrayOf(InputFilter.LengthFilter(40))
        if (override) setText(currentName)
        visibility = View.GONE
    }
    body.addView(name, fill(top = 4))
    val warning = paragraph(body, "", WARN)
    paragraph(body, "新格式用于普通与飞行模式。只改名称会保留原有格式，关闭自定义开关会沿用当前名称。")
    if (!editable) paragraph(body, "当前只能查看。修改需要 Root 或由 Root 启动的 Shizuku。", WARN)
    else paragraph(body, retentionDescription())
    val save = button("应用名称设置", true) {
        val formats = WfcNameFormat.resolve(choice, config)
        val text = if (custom.isChecked) name.text.toString().trim() else currentName
        val desired = arrayOf(formats[0].toString(), formats[1].toString(), formats[2].toString(),
            (custom.isChecked || override).toString(), text, globalSettings.enabled.toString())
        saveCalling(sub, "set-wfc-name", desired, "名称已写入并读回。可在名称设置中恢复原值。")
    }
    if (editable) addFull(body, save)

    fun update() {
        val rename = custom.isChecked
        val input = name.text.toString().trim()
        val formats = WfcNameFormat.resolve(choice, config)
        val title = if (rename) input.ifEmpty { "自定义名称" } else carrier
        example.text = templates.getOrNull(formats[0])?.format(title)
            ?: "系统显示格式 ${formats[0]}"
        val issue = when {
            !rename -> null
            !WfcNameFormat.includesName(formats) -> "自定义名称请搭配「名称 + WLAN 通话」或「仅名称」。"
            input.isEmpty() -> "输入名称后即可预览。"
            input.any { it.isISOControl() } -> "名称不能包含换行或控制字符。"
            else -> null
        }
        warning.visibility = if (rename) View.VISIBLE else View.GONE
        warning.text = issue ?: "可能同时改变蜂窝网络下的运营商名称。"
        val formatChanged = choice != WfcNameFormat.KEEP && choice != currentChoice
        save.isEnabled = editable && issue == null && (formatChanged || rename && (!override || input != currentName))
    }

    fun renderChoice() {
        formatRow.removeAllViews()
        clickableRow(formatRow, "显示格式", nameFormats[choice]) {
            AlertDialog.Builder(this).setTitle("显示格式").setSingleChoiceItems(nameFormats, choice) { dialog, which ->
                choice = which
                dialog.dismiss()
                renderChoice()
                update()
            }.setNegativeButton("取消", null).show()
        }.isEnabled = editable
    }
    renderChoice()
    name.onTextChanged { update() }
    custom.setOnCheckedChangeListener { _, checked ->
        name.visibility = if (checked) View.VISIBLE else View.GONE
        if (checked) name.requestFocus()
        update()
    }
    update()
    if (original != null && editable) {
        addButton(body, "恢复修改前的名称设置", false) {
            AlertDialog.Builder(this).setTitle("恢复名称设置？")
                .setMessage("$scope\n${original.originalText}\n\n${original.note}")
                .setNegativeButton("取消", null).setPositiveButton("恢复") { _, _ ->
                    if (busy || sim()?.simKey() != sub.simKey()) return@setPositiveButton
                    runTask("正在恢复 WLAN 通话名称…", { configHistory.restore(original) }, {
                        applySnapshot(it)
                        message("已恢复修改前的名称设置并读回确认。", false)
                    })
                }.show()
        }
    }
    showPanel("WLAN 通话名称", body)
}

internal fun MainActivity.showRoamingPolicy(sub: JSONObject) {
    val config = sub.optJSONObject("config")
    val defaultRoam = config?.opt(RootBridge.DEFAULT_ROAMING) as? Boolean
    val noCell = config?.opt(RootBridge.BLOCK_WITHOUT_WWAN) as? Boolean
    val body = column()
    paragraph(body, simName())
    if (defaultRoam == null || noCell == null) {
        paragraph(body, "漫游配置未读完整，请刷新后再编辑。", WARN)
        showPanel("漫游策略", body)
        return
    }
    val canEdit = rootReady && root.hasRootIdentity()
    val roam = toggle(body, "默认允许漫游 WLAN 通话", defaultRoam)
    paragraph(body, "这里调整默认值，当前实际开关请查看连接详情。")
    val block = toggle(body, "境外无蜂窝网络时阻止 WLAN 通话", noCell)
    paragraph(body, "开启后，境外飞行模式下可能无法使用 WLAN 通话。")
    roam.isEnabled = canEdit
    block.isEnabled = canEdit
    separator(body)
    if (canEdit) {
        val presets = row()
        presets.addView(toolAction("VOXI 参考值") {
            roam.isChecked = true
            block.isChecked = false
        }, flex())
        presets.addView(toolAction("VOXI 原值") {
            roam.isChecked = false
            block.isChecked = true
        }, flex())
        body.addView(presets)
        paragraph(body, "点选仅填入两项开关。VOXI 示例不代表其他运营商的默认设置。")
        paragraph(body, retentionDescription())
        val save = button("核对并保存", true) {
            val roaming = roam.isChecked
            val blocked = block.isChecked
            val details = listOfNotNull(
                if (roaming != defaultRoam) "漫游 WLAN 默认值  →  " + if (roaming) "允许" else "关闭" else null,
                if (blocked != noCell) "境外无蜂窝网络  →  " + if (blocked) "阻止 WLAN 通话" else "允许尝试 WLAN 通话" else null
            ).joinToString("\n")
            AlertDialog.Builder(this).setTitle("保存到 ${simName()}？")
                .setMessage("$details\n\n${retentionDescription()}")
                .setNegativeButton("取消", null).setPositiveButton("保存") { _, _ ->
                    saveCalling(sub, "set-config", arrayOf(blocked.toString(), roaming.toString(),
                        globalSettings.enabled.toString()), "漫游策略已写入并读回确认。")
                }.show()
        }
        fun update() { save.isEnabled = roam.isChecked != defaultRoam || block.isChecked != noCell }
        roam.setOnCheckedChangeListener { _, _ -> update() }
        block.setOnCheckedChangeListener { _, _ -> update() }
        update()
        addFull(body, save)
    } else paragraph(body, "当前只能查看。修改需要 Root 或由 Root 启动的 Shizuku。", WARN)
    clickableRow(body, "查看系统配置键", "CarrierConfig") {
        showHelp("漫游策略配置键", "漫游默认值\n${RootBridge.DEFAULT_ROAMING}\n\n境外无蜂窝限制\n${RootBridge.BLOCK_WITHOUT_WWAN}")
    }
    showPanel("漫游策略", body)
}
