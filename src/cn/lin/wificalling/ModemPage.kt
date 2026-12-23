package cn.lin.wificalling

import android.app.AlertDialog
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Only drafts survive recreation. Never restore write authorization or a hardware snapshot from a Bundle. */
internal class ModemState {
    var bands = 0
    var stack = 0
    var channels = 0
    var drafts = Bundle()
        private set

    class Reading(val value: JSONObject) {
        val at = SystemClock.elapsedRealtime()
        val time = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
    }

    val readings = mutableMapOf<ModemTarget, Reading>()

    fun save(state: Bundle) {
        state.putBundle("modem.drafts", drafts)
        state.putInt("modem.bands", bands)
        state.putInt("modem.stack", stack)
        state.putInt("modem.channels", channels)
    }

    fun restore(state: Bundle?) {
        if (state == null) return
        drafts = state.getBundle("modem.drafts") ?: Bundle()
        bands = state.getInt("modem.bands")
        stack = state.getInt("modem.stack")
        channels = state.getInt("modem.channels")
    }

    fun bandTarget() = when (bands) {
        0 -> ModemTarget(ModemKind.LTE, -1)
        1 -> ModemTarget(ModemKind.SA, stack)
        else -> ModemTarget(ModemKind.NSA, stack)
    }

    fun frequencyTarget(sub: JSONObject?): ModemTarget? {
        if (sub == null || sub.optInt("slot", -1) !in 0..1) return null
        return ModemTarget(if (channels == 0) ModemKind.EARFCN else ModemKind.SSB, sub.getInt("slot"), sub.simKey())
    }
}

internal fun MainActivity.clearRestoredNv(kind: String, stack: Int) {
    modem.readings.clear()
    val prefix = "$kind:$stack:"
    modem.drafts.keySet().filter { it.startsWith(prefix) }.forEach { modem.drafts.remove(it) }
}

private fun MainActivity.currentTarget() = when (tab) {
    Screen.BANDS -> modem.bandTarget()
    Screen.CHANNELS -> modem.frequencyTarget(sim())
    else -> null
}

private fun MainActivity.modemIssue(): String? = modemDeviceIssue()
    ?: if (!rootReady || !root.hasRootIdentity()) "基带读写需要直接 Root 或由 Root 启动的 Shizuku。" else null

internal fun MainActivity.readSelectedModem(force: Boolean = false, after: ((JSONObject) -> Unit)? = null) {
    val target = currentTarget() ?: return
    if (busy || !foreground || modemIssue() != null) return
    val recent = modem.readings[target]
    if (!force && recent != null && (modem.drafts.containsKey(target.key) ||
            SystemClock.elapsedRealtime() - recent.at < 30_000)) return
    modem.readings.remove(target)
    runRead("正在读取${target.kind.label}…", { root.modem(*target.readArgs()) }, { value ->
        modem.readings[target] = ModemState.Reading(value)
        if (target.known(value)) after?.invoke(value)
        else showError("未读到完整的${target.kind.label}设置，未修改草稿。")
    })
}

internal fun MainActivity.switchModem(change: () -> Unit) {
    if (busy) return
    change()
    message("", false)
    render()
    readSelectedModem()
}

private fun modemError(value: JSONObject) = when (value.optString("errorCode")) {
    "read_incomplete" -> "未能完整读取基带设置，请检查固件或诊断接口占用。"
    "root_required" -> "需要 Root 授权。"
    "unsupported_device" -> "仅适配 Pixel 9 Pro 的 g5400c 基带。"
    "unverified_firmware" -> "此固件尚未通过适配，无法操作。"
    else -> CallLogParser.sanitize(value.optString("error", "未能确认操作结果。"))
}

private fun reconnectMessage(result: JSONObject): String {
    val reload = result.optString("method") == "modem-reboot"
    if (result.optBoolean("ok")) return if (reload) "基带已重载，实际驻留请到小区页核对。"
        else "蜂窝网络已重新开启，注册和驻留仍需核对。"
    val error = result.optString("error", result.optString("message", "请检查网络状态。"))
    return (if (reload) "基带重载未确认。" else "蜂窝重连未完成。") + CallLogParser.sanitize(error)
}

internal fun ModemTarget.setting(data: JSONObject?): String {
    if (data == null) return "尚未读取"
    if (!known(data)) return "未能确认"
    if (!data.optBoolean("manualEnabled")) return if (kind.frequency) "未限定" else "自动选择"
    val values = data.getJSONArray(if (kind.frequency) "channels" else "bands").ints()
    if (values.isEmpty()) return "手动列表为空"
    return values.joinToString(", ") { kind.prefix + it }
}

internal fun MainActivity.modemStatus(target: ModemTarget, help: String) {
    val reading = modem.readings[target]
    val data = reading?.value
    val issue = modemIssue()
    val known = target.known(data)
    val summary = card()
    val top = row()
    top.addView(bold(target.kind.label), flex())
    top.addView(toolAction("说明") { showHelp(target.kind.label, help) })
    if (issue == null) top.addView(toolAction(if (reading == null) "读取" else "刷新") { readSelectedModem(true) })
    summary.addView(top)
    val scope = if (target.kind.frequency) simName() else target.scope
    summary.addView(text(scope, 14, INK))
    if (issue != null) {
        paragraph(summary, issue, WARN)
        if (modemDeviceIssue() != null) clickableRow(summary, "设备与权限", "查看适配条件", this::showDeviceSupport)
        else addButton(summary, "查看授权方式", false, this::showAccess)
    }
    if (issue == null || data != null) {
        val mode = if (known && data!!.optBoolean("manualEnabled")) "当前手动" else "当前设置"
        val time = reading?.let { " · ${it.time}" }.orEmpty()
        separator(summary)
        paragraph(summary, mode + time)
        summary.addView(bold(target.setting(data), 16, if (known) GREEN else MUTED), fill(bottom = 6))
    }
    if (data != null) {
        if (data.has("error")) paragraph(summary, modemError(data), WARN)
        if (data.has("recoveryError")) paragraph(summary,
            "恢复未完成。${CallLogParser.sanitize(data.optString("recoveryError"))}", WARN)
        data.optJSONObject("reconnect")?.let {
            paragraph(summary, reconnectMessage(it), if (it.optBoolean("ok")) MUTED else WARN)
        }
        if (data.optBoolean("active")) {
            val block = target.writeBlock(data)
            if (block != null && known) paragraph(summary, block, WARN)
            else paragraph(summary, "已保留最初原值，可单独恢复。")
        }
    }
    page.addView(summary)
}

internal fun MainActivity.modemControls(target: ModemTarget) {
    val data = modem.readings[target]?.value
    val panel = card()
    val available = modemIssue() == null
    if (available) {
        val recovery = row()
        val restore = button("恢复原值", false) { confirmRestoreModem(target) }
        restore.isEnabled = !target.known(data) || data!!.optBoolean("active")
        recovery.addView(restore, flex())
        val reconnect = button(if (target.kind.frequency) "重载基带" else "重连网络", false) {
            confirmReconnect(target)
        }
        reconnect.isEnabled = !target.kind.frequency || target.known(data)
        recovery.addView(reconnect, flex(start = 10))
        panel.addView(recovery, fill(top = 4, bottom = 4))
        listRow(panel, R.drawable.ic_history, "修改与恢复", "备份记录") { openRecovery() }
    }
    listRow(panel, R.drawable.ic_calculator, "频点查询", "LTE / NR / MHz") { open(Screen.CALCULATOR) }
    if (sim() != null) listRow(panel, R.drawable.ic_nav_cells, "小区监测", "查看实际驻留") { open(Screen.CELLS) }
    pad(panel, 16, 12, 16, 8)
    page.addView(panel)
}

internal fun MainActivity.reviewModem(target: ModemTarget, text: String, summary: String) {
    if (busy || target != currentTarget()) return
    val kind = target.kind
    val data = modem.readings[target]?.value
    val block = modemIssue() ?: target.writeBlock(data)
    val allowed = block == null && data != null
    val scope = if (kind.frequency) simName() else target.scope
    val action = if (kind.frequency) "应用并重载" else "应用并重连"
    val details = buildString {
        appendLine(scope)
        appendLine()
        appendLine("当前设置")
        appendLine(target.setting(data))
        appendLine()
        appendLine(summary)
        appendLine()
        when (kind) {
            ModemKind.LTE -> appendLine("此设置影响整机 LTE 允许列表和 NR/LTE 网络模式。全选仍为手动设置。")
            ModemKind.SA, ModemKind.NSA -> appendLine("只修改所选槽位和制式，不切换网络制式。NSA 需保留 LTE 锚点。")
            ModemKind.EARFCN -> appendLine("限制 LTE 主服务频点，聚合辅载波仍可能使用其他频点。")
            ModemKind.SSB -> appendLine("请确认是 SSB ARFCN。载波中心编号不能代替 SSB 编号。")
        }
        if (allowed) {
            appendLine("保留最初原值，写入失败会尝试恢复。")
            append(if (kind.frequency) "写入后重载蜂窝基带" else "写入后重连蜂窝网络")
            append("，可能短暂中断双卡连接。请在没有通话时操作。")
        } else append("当前仅可预览。$block")
    }
    val dialog = AlertDialog.Builder(this).setTitle("核对${kind.label}").setMessage(details)
        .setNegativeButton(if (allowed) "取消" else "关闭", null)
    if (allowed) dialog.setPositiveButton(action) { _, _ ->
        val args = try { target.setArgs(data!!, text, Build.SKU) }
        catch (error: Exception) {
            showError(error.message)
            return@setPositiveButton
        }
        changeModem(target, args, false)
    }
    dialog.show()
}

private fun MainActivity.confirmRestoreModem(target: ModemTarget) {
    val scope = if (target.kind.frequency) "逻辑卡槽 ${target.stack + 1}" else target.scope
    val impact = if (target.kind.frequency) "重载蜂窝基带" else "重连蜂窝网络"
    AlertDialog.Builder(this).setTitle("恢复${target.kind.label}原值？")
        .setMessage("$scope\n\n恢复最初备份的设置。其他制式和 Android 扫描范围需要分别恢复。"
            + "\n\n有待恢复记录时会$impact，可能短暂中断双卡网络。请在没有通话时操作。")
        .setNegativeButton("取消", null).setPositiveButton("恢复原值") { _, _ ->
            changeModem(target, target.restoreArgs(), true)
        }.show()
}

private fun MainActivity.changeModem(target: ModemTarget, args: Array<String>, restoring: Boolean) {
    if (busy || target != currentTarget() || modemIssue() != null) return
    val action = if (restoring) "恢复" else "应用"
    modem.readings.remove(target)
    runTask("正在$action${target.kind.label}…", {
        synchronized(GlobalSettings.operationLock) { root.modemAndReconnect(target, args) }
    }, { result ->
        bindModemResult(target, result)
        val interrupted = result.optJSONObject("reconnect")
        val restored = result.optBoolean("restored")
        val ok = result.optBoolean("ok")
        val verified = result.optBoolean("verified")
        when {
            result.optBoolean("restorePendingReload") -> showError("原值已写回。请重载基带后再确认结果。")
            interrupted != null && !interrupted.optBoolean("ok") -> showError(reconnectMessage(interrupted))
            !ok && restored && verified -> showError("设置未完成，原值已恢复并读回。请检查实际驻留。")
            !ok -> showError("操作未完成，请查看当前设置和恢复状态。")
            restoring && !restored -> message("没有待恢复的记录，未写入旧原值。", false)
            !verified -> showError("暂未确认读回一致，请重新读取设置。")
            else -> {
                modem.drafts.remove(target.key)
                message("${target.kind.label}已${action}并读回一致。请到小区页核对实际驻留。", false)
            }
        }
    })
}

private fun MainActivity.bindModemResult(target: ModemTarget, result: JSONObject) {
    if (result.has("reconnect")) {
        expireCallingState()
        clearCells()
        clearRadio()
        modem.readings.clear()
    }
    modem.readings[target] = ModemState.Reading(result)
}

private fun MainActivity.confirmReconnect(target: ModemTarget) {
    val reload = target.kind.frequency
    val action = if (reload) "重载基带" else "重连蜂窝网络"
    val effect = if (reload) "重新加载已保存的基带配置，不会重启手机。" else "短暂关闭并重新开启蜂窝网络，不切换飞行模式。"
    AlertDialog.Builder(this).setTitle("$action？")
        .setMessage("$effect\n\n双卡网络可能中断，请在没有通话时操作。不会应用输入中的草稿。")
        .setNegativeButton("取消", null).setPositiveButton(action) { _, _ ->
            if (busy || target != currentTarget() || modemIssue() != null) return@setPositiveButton
            runTask("正在$action…", {
                synchronized(GlobalSettings.operationLock) {
                    if (reload) root.reloadFrequency(target.kind.technology, target.stack.toString())
                    else root.reconnectRadio()
                }
            }, { result ->
                if (reload) bindModemResult(target, result) else {
                    expireCallingState()
                    clearCells()
                    clearRadio()
                }
                val status = if (reload) result.optJSONObject("reconnect") else result
                if (status == null || !result.optBoolean("ok")) showError(modemError(result))
                else message(reconnectMessage(status), !status.optBoolean("ok"))
            })
        }.show()
}
