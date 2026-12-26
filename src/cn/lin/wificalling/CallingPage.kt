package cn.lin.wificalling

import android.app.AlertDialog
import android.view.View
import android.widget.LinearLayout
import org.json.JSONObject

private val modeNames = listOf("仅限 WLAN", "移动网络优先", "WLAN 优先")

/** Keys have the same subscription + slot + operator scope as the recovery records. */
internal fun JSONObject.simKey() = "${optInt("subId", -1)}:${optInt("slot", -1)}:${optString("operatorNumeric")}"

private fun Boolean?.label(yes: String, no: String, unknown: String = "未读取") = when (this) {
    true -> yes
    false -> no
    null -> unknown
}

private fun JSONObject.flag(key: String) = opt(key) as? Boolean
private fun JSONObject.mode(key: String) = (opt(key) as? Number)?.toInt()?.takeIf { it in modeNames.indices }

internal fun MainActivity.renderConfig() {
    val sub = sim() ?: return
    val wfc = sub.optJSONObject("wfc") ?: JSONObject()
    val config = sub.optJSONObject("config") ?: JSONObject()
    val support = config.flag(RootBridge.WFC_AVAILABLE)
    val enabled = wfc.flag("enabled")
    val ims = wfc.flag("imsRegistered")
    val voice = wfc.flag("iwlanVoiceAvailable")
    val status = card()
    val header = row()
    val active = voice == true
    header.addView(symbol(R.drawable.ic_phone, if (active) GREEN else WARN, if (active) TINT else WARN_TINT, 46))
    val labels = column()
    labels.addView(bold(voice.label("WLAN 语音可用", "WLAN 语音不可用", "WLAN 语音未确认"), 18))
    val path = wfc.activeImsPath
    labels.addView(text("IMS ${path ?: ims.label("已注册", "未注册")}  ·  $configReadTime", 13, MUTED), fill(top = 4))
    header.addView(labels, flex(start = 12))
    header.addView(iconButton(R.drawable.ic_refresh, "刷新通话状态", this::refresh))
    status.addView(header, fill(top = 4, bottom = 6))
    val tip = when {
        wfc.has("readError") -> "部分状态读取失败，未确认的配置暂时无法编辑。"
        voice == true -> null
        enabled == false -> "WLAN 通话开关已关闭，开启后再检查注册状态。"
        support == false -> "手机侧 WLAN 支持已关闭。是否允许接入还取决于运营商。"
        path != null -> "本次 IMS 通过 $path 注册。可在下方核对连接详情和历史错误。"
        ims == true -> "系统未确认 IMS 注册路径。可在下方诊断网关和拒呼记录。"
        ims == false -> "IMS 还没有注册，请检查网络或运行通话诊断。"
        else -> "系统未提供完整状态，稍后可重新读取。"
    }
    if (tip != null) paragraph(status, tip, WARN)
    separator(status)
    val quick = row()
    quick.addView(toolAction("连接详情") { connectionDetails(wfc, config) }, flex())
    quick.addView(View(this).apply { setBackgroundColor(BORDER) }, LinearLayout.LayoutParams(1, dp(18)))
    quick.addView(toolAction("通话诊断", this::readDiagnosis), flex())
    status.addView(quick)
    listRow(status, R.drawable.ic_clock, "IMS 长期采集", "注册与覆盖") { open(Screen.WATCH) }
    pad(status, 16, 12, 16, 6)
    page.addView(status)

    val switches = card()
    pad(switches, 16, 4, 16, 4)
    addCallSwitch(switches, sub, "WLAN 通话", enabled, support = false)
    addCallSwitch(switches, sub, "手机侧 WLAN 支持", support, support = true)
    page.addView(switches)
    addModePreferences(sub, wfc)

    val customization = card()
    val nameSource = if (config.flag(RootBridge.CARRIER_NAME_OVERRIDE) == true) "自定义" else "显示格式"
    listRow(customization, R.drawable.ic_sim, "WLAN 通话名称", nameSource, this::openWfcName)
    listRow(customization, R.drawable.ic_network, "漫游策略", "默认与限制") { showRoamingPolicy(sub) }
    listRow(customization, R.drawable.ic_nav_apn, "APN 类型", "接入点") { open(Screen.APN) }
    page.addView(customization)
    addWifiSummary()

    val system = card()
    listRow(system, R.drawable.ic_history, "修改与恢复", "查看原值", this::openRecovery)
    listRow(system, R.drawable.ic_settings, "系统 WLAN 通话设置", "") {
        openSystem("android.settings.WIFI_CALLING_SETTINGS")
    }
    val canRestart = root.hasRootIdentity()
    val restart = listRow(system, R.drawable.ic_refresh, "网络选择服务", if (canRestart) "刷新 QNS" else "需要 Root") {
        AlertDialog.Builder(this).setTitle("刷新网络选择服务？")
            .setMessage("会重启 QNS，可能短暂中断注册。请在没有通话时操作。")
            .setNegativeButton("取消", null).setPositiveButton("刷新") { _, _ ->
                runTask("正在刷新网络选择服务…", {
                    root.bridge("check-no-call")
                    root.refreshQns()
                }, { message("已请求刷新 QNS，请稍后重新读取通话状态。", false) })
            }.show()
    }
    restart.isEnabled = canRestart && !busy
    restart.alpha = if (canRestart) 1f else .55f
    page.addView(system)
}

private class CallingDetails(wfc: JSONObject, config: JSONObject) {
    class Field(val title: String, val reading: String?, missing: String = "未读取") {
        val display = reading ?: missing
    }

    private fun flag(title: String, source: JSONObject, key: String, yes: String = "已开启", no: String = "已关闭") =
        Field(title, source.flag(key)?.let { if (it) yes else no })

    val status = listOf(
        flag("WLAN 通话", wfc, "enabled"),
        flag("手机侧支持", config, RootBridge.WFC_AVAILABLE),
        flag("IMS 注册", wfc, "imsRegistered", "已注册", "未注册"),
        Field("IMS 注册路径", wfc.activeImsPath, wfc.imsPathLabel),
        flag("跨卡语音", wfc, "crossVoice", "可用", "不可用"),
        flag("WLAN 语音", wfc, "iwlanVoiceAvailable", "可用", "不可用"),
        flag("漫游通话实际开关", wfc, "roamingEnabled")
    )
    val preferences = listOf(
        Field("普通偏好", wfc.mode("mode")?.let(modeNames::get)),
        Field("漫游偏好", wfc.mode("roamingMode")?.let(modeNames::get))
    )
}

private fun MainActivity.connectionDetails(wfc: JSONObject, config: JSONObject) {
    val detail = column()
    paragraph(detail, "${simName()}  ·  $configReadTime")
    val fields = CallingDetails(wfc, config)
    for (item in fields.status) value(detail, item.title, item.display)
    separator(detail)
    for (item in fields.preferences) value(detail, item.title, item.display)
    paragraph(detail, "这里显示上次读回的值，不含草稿。IMS 可以通过蜂窝网络注册。WLAN 语音可用表示系统报告具备该能力，通话结果还取决于运营商和对端。")
    showPanel("连接详情", detail)
}

/** Compare one snapshot. An inactive or unknown IMS path is never a second registration difference. */
internal class SimCallComparison(first: JSONObject, second: JSONObject) {
    class Row(val title: String, val left: String, val right: String)
    val leftSlot = first.getInt("slot") + 1
    val rightSlot = second.getInt("slot") + 1
    val different = mutableListOf<Row>()
    val unconfirmed = mutableListOf<Row>()
    val matching = mutableListOf<Row>()

    init {
        fun fields(sub: JSONObject): List<CallingDetails.Field> {
            val details = CallingDetails(sub.optJSONObject("wfc") ?: JSONObject(), sub.optJSONObject("config") ?: JSONObject())
            return details.status + details.preferences
        }
        for ((a, b) in fields(first).zip(fields(second))) {
            val group = when {
                a.reading == null || b.reading == null -> unconfirmed
                a.reading == b.reading -> matching
                else -> different
            }
            group.add(Row(a.title, a.display, b.display))
        }
    }

    val summary = when {
        different.isNotEmpty() -> "${different.size} 项不同"
        matching.isEmpty() -> "暂无可比项"
        unconfirmed.isNotEmpty() -> "可比项一致"
        else -> "全部一致"
    }
}

internal fun MainActivity.showCallingComparison(comparison: SimCallComparison, readAt: String) {
    val body = column()
    val left = "SIM ${comparison.leftSlot}"
    val right = "SIM ${comparison.rightSlot}"
    paragraph(body, "读取于 $readAt · 仅对照已读取的状态，不含草稿。")
    fun group(title: String, items: List<SimCallComparison.Row>) {
        if (items.isEmpty()) return
        separator(body)
        val header = row()
        header.addView(bold("$title ${items.size} 项", 15).apply { isAccessibilityHeading = true }, flex(1.35f))
        if (!stackLabels) {
            header.addView(bold(left, 14), flex(start = 8))
            header.addView(bold(right, 14), flex(start = 8))
        }
        body.addView(header, fill(4, 4))
        for (item in items) {
            if (stackLabels) {
                value(body, item.title, "$left  ${item.left}\n$right  ${item.right}")
            } else {
                val line = row()
                line.addView(text(item.title, 14, MUTED), flex(1.35f))
                line.addView(text(item.left, 14, INK), flex(start = 8))
                line.addView(text(item.right, 14, INK), flex(start = 8))
                line.contentDescription = "${item.title}，$left ${item.left}，$right ${item.right}"
                body.addView(line, fill(7, 7))
            }
        }
    }
    group("不同", comparison.different)
    group("未对比", comparison.unconfirmed)
    group("相同", comparison.matching)
    separator(body)
    paragraph(body, "只有两张卡都已注册且路径明确时才对比 IMS 路径。两张卡的运营商和套餐可能不同，设置有差异不一定有问题。")
    showPanel("双卡通话差异", body)
}

private fun MainActivity.addCallSwitch(parent: LinearLayout, sub: JSONObject, label: String,
                                       actual: Boolean?, support: Boolean) {
    val editable = !support || root.hasRootIdentity()
    val title = when {
        actual == null -> "$label · 未读取"
        !editable -> "$label · 只读"
        else -> label
    }
    val control = toggle(parent, title, actual == true)
    control.isEnabled = !busy && actual != null && editable
    if (actual == null || !editable) return
    control.setOnCheckedChangeListener { _, request ->
        if (request == actual) return@setOnCheckedChangeListener
        control.isChecked = actual
        if (busy || sim()?.simKey() != sub.simKey()) return@setOnCheckedChangeListener
        val action = if (request) "开启" else "关闭"
        if (support) {
            val keep = globalSettings.enabled
            AlertDialog.Builder(this).setTitle("${action}手机侧 WLAN 支持？")
                .setMessage("${simName()}\n\n手机侧支持无法替代运营商开通。${retentionDescription()}")
                .setNegativeButton("取消", null).setPositiveButton(action) { _, _ ->
                    saveCalling(sub, "set-wfc-support", arrayOf(request.toString(), keep.toString()),
                        "手机侧支持已$action。${if (keep) "重启后保留。" else "本次临时生效。"}")
                }.show()
        } else {
            saveCalling(sub, "set-wfc-enabled", arrayOf(request.toString()), "WLAN 通话已$action。")
        }
    }
}

/** Keep only edited fields. Unedited values follow a fresh snapshot without overwriting another SIM. */
private fun MainActivity.addModePreferences(sub: JSONObject, wfc: JSONObject) {
    val normal = wfc.mode("mode")
    val roaming = wfc.mode("roamingMode")
    val panel = card()
    page.addView(panel)
    val key = sub.simKey()
    val values = callChanges.getIntArray(key) ?: intArrayOf(-1, -1)
    val actual = arrayOf(normal, roaming)
    val names = listOf("普通偏好", "漫游偏好")
    val editable = normal != null && roaming != null
    val heading = row()
    heading.addView(bold("通话偏好").apply { isAccessibilityHeading = true }, flex())
    val draft = badge("草稿", WARN, WARN_TINT)
    heading.addView(draft)
    panel.addView(heading, fill(top = 4, bottom = 4))
    val choices = Array(2) { column() }
    choices.forEach { panel.addView(it) }
    val actions = row()
    panel.addView(actions, fill(top = 8))
    if (!editable) paragraph(panel, "偏好未读完整，请刷新后再编辑。", WARN)

    fun desired(index: Int) = values[index].takeIf { it in modeNames.indices } ?: actual[index]
    fun updateChoices() {
        for (i in 0..1) {
            if (values[i] == actual[i]) values[i] = -1
            val label = desired(i)?.let(modeNames::get) ?: "未读取"
            choices[i].removeAllViews()
            val pick = clickableRow(choices[i], names[i], label) {
                AlertDialog.Builder(this).setTitle(names[i] + " · " + simName())
                    .setSingleChoiceItems(modeNames.toTypedArray(), desired(i) ?: -1) { dialog, choice ->
                        dialog.dismiss()
                        values[i] = choice
                        updateChoices()
                    }.setNegativeButton("取消", null).show()
            }
            pick.isEnabled = editable && !busy
        }
        val changed = values.any { it >= 0 }
        if (changed) callChanges.putIntArray(key, values) else callChanges.remove(key)
        draft.visibility = if (changed) View.VISIBLE else View.GONE
        actions.visibility = draft.visibility
    }
    actions.addView(button("撤销草稿", false) {
        values.fill(-1)
        updateChoices()
    }, flex())
    val save = button("保存通话偏好", true) {
        val next = Array(2) { desired(it)!! }
        val changes = (0..1).filter { actual[it] != next[it] }.joinToString("\n") { index ->
            "${names[index]}   ${modeNames[actual[index]!!]} → ${modeNames[next[index]]}"
        }
        AlertDialog.Builder(this).setTitle("保存到 ${simName()}？")
            .setMessage("$changes\n\n由系统持久保存，不受重启保留开关影响。运营商可能不支持某些偏好。")
            .setNegativeButton("取消", null).setPositiveButton("保存") { _, _ ->
                saveCalling(sub, "set-wfc-mode", Array(2) { next[it].toString() }, "通话偏好已保存并读回确认。")
            }.show()
    }
    save.isEnabled = editable && !busy
    actions.addView(save, flex(1.45f, 8))
    updateChoices()
}

internal fun MainActivity.retentionDescription() = if (globalSettings.enabled)
    "已开启重启保留，本次修改会持久保存。" else "本次临时应用，重启后可能恢复之前的配置。"

internal fun MainActivity.saveCalling(sub: JSONObject, command: String, values: Array<String>, success: String) {
    if (busy || !rootReady || sim()?.simKey() != sub.simKey()) return
    runTask("正在保存并核对通话配置…", {
        configHistory.applyChecked(sub, command, *values)
    }, { snapshot ->
        if (command == "set-wfc-mode") callChanges.remove(sub.simKey())
        applySnapshot(snapshot)
        message(success, false)
    })
}
