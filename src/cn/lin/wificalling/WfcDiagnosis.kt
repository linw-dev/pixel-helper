package cn.lin.wificalling

import org.json.JSONObject

/** Combines current subscription state with explicitly historical, sanitized diagnostics. */
object WfcDiagnosis {
    private const val MAX_LOGS_PER_SOURCE = 5

    @JvmStatic fun summary(sim: JSONObject?): String {
        val wfc = child(sim, "wfc")
        if (flag(wfc, "iwlanVoiceAvailable") == true) return "本次读取已确认 WLAN 语音可用。"
        if (flag(wfc, "enabled") == false) return "WLAN 通话用户开关已关闭。"
        if (flag(child(sim, "config"), RootBridge.WFC_AVAILABLE) == false) return "手机侧 WLAN 支持配置已关闭。"
        if (flag(wfc, "iwlanVoiceAvailable") == null) return "本次未能确认 WLAN 语音状态。"
        wfc?.activeImsPath?.let { return "IMS 通过 $it 注册，WLAN 语音暂不可用。" }
        if (flag(wfc, "imsRegistered") == true) return "IMS 已注册，WLAN 语音暂不可用。"
        return "WLAN 语音暂不可用，当前原因尚未确认。"
    }

    @JvmStatic fun report(sim: JSONObject?, logs: DiagnosticLogs, readTime: String?): String {
        val wfc = child(sim, "wfc")
        val config = child(sim, "config")
        val slot = sim?.optInt("slot", -1) ?: -1
        val out = StringBuilder("Pixel 助手 4 · WLAN 通话诊断\n")
        out.append("读取时间：").append(if (readTime.isNullOrEmpty()) "未知" else readTime)
            .append("\n逻辑卡槽：").append(if (slot < 0) "未知" else (slot + 1).toString())
            .append("\n\n本次读取的连接与配置\n")
        status(out, "WLAN 通话用户开关", flag(wfc, "enabled"), "开启", "关闭")
        status(out, "手机侧 WLAN 支持配置", flag(config, RootBridge.WFC_AVAILABLE), "开启", "关闭")
        status(out, "IMS 注册", flag(wfc, "imsRegistered"), "已注册", "未注册")
        out.append("IMS 注册路径  ").append(technology(wfc?.measurement("technology"))).append('\n')
        status(out, "跨卡语音能力", flag(wfc, "crossVoice"), "可用", "不可用")
        status(out, "实际 WLAN 语音能力", flag(wfc, "iwlanVoiceAvailable"), "可用", "不可用")
        status(out, "漫游通话实际开关", flag(wfc, "roamingEnabled"), "开启", "关闭")
        out.append("普通通话偏好：").append(mode(wfc, "mode"))
            .append("\n漫游通话偏好：").append(mode(wfc, "roamingMode")).append('\n')
        status(out, "允许漫游时使用 WLAN 通话（默认策略）", flag(config, RootBridge.DEFAULT_ROAMING), "开启", "关闭")
        status(out, "无蜂窝网络时阻止国际漫游 WLAN 通话", flag(config, RootBridge.BLOCK_WITHOUT_WWAN), "开启", "关闭")
        val errors = child(wfc, "readError")
        if (errors != null) {
            val keys = arrayOf("enabled", "imsRegistered", "iwlanVoiceAvailable", "roamingEnabled", "mode", "roamingMode")
            for (key in keys) if (!errors.isNull(key))
                out.append("状态读取失败（").append(key).append("）：")
                    .append(if ("权限" in errors.optString(key)) "权限不足" else "系统未返回此项").append('\n')
        }

        out.append("\n已确认状态\n").append(summary(sim))
            .append("\nIMS 注册可以来自蜂窝网络；开关开启不等于已获运营商接入许可。\n\n下一步\n")
        out.append(nextSteps(sim)).append('\n')

        out.append("\n系统保留的历史错误\n")
            .append("以下记录不代表当前仍失败；无记录也不等于通话成功。各来源最多展示最近 5 条，未提供的时间或 SIM 归属保持未知。\n")
        if (logs.readError.isNotEmpty()) {
            out.append("\n日志读取异常\n")
            for (source in logs.unavailable) out.append(source.title).append("读取失败\n")
        }
        out.append("\n系统最近错误（IWLAN 网关保留，可能没有发生时间）\n")
        appendGateway(out, logs.latestGateway)
        out.append("\nWLAN 连接失败记录\n")
        appendGateway(out, logs.gateway)
        out.append("\n拒呼记录\n")
        if (logs.calls.isEmpty()) out.append("未取得记录。\n")
        for (i in 0 until minOf(MAX_LOGS_PER_SOURCE, logs.calls.size)) out.append(DiagnosticItem(logs.calls[i]).summary).append('\n')
        var ikeDenied = false
        var forbidden = false
        for (event in logs.latestGateway)
            ikeDenied = ikeDenied || (event.errorCode == 9000 && event.errorType == "IWLAN_IKE_PROTOCOL_EXCEPTION")
        for (event in logs.gateway)
            ikeDenied = ikeDenied || (event.errorCode == 9000 && event.errorType == "IWLAN_IKE_PROTOCOL_EXCEPTION")
        for (event in logs.calls) forbidden = forbidden || event.sipCode == 403
        if (ikeDenied || forbidden) out.append("\n历史错误说明（不用于判定当前连接）\n")
        if (ikeDenied) out.append("历史 IKE 9000 表示网关当时拒绝非 3GPP 接入。若当前仍无法使用，请运营商核查 VoWiFi 权限与机型支持；不能据此确定具体后台原因。\n")
        if (forbidden) out.append("历史 SIP 403 表示当时呼叫被拒绝，需结合原因文本核查套餐、号码支持与呼出权限；不能仅据此认定欠费，也不能据此判断当前 WLAN 未注册。\n")
        out.append("\n本报告仅含所选卡槽的状态与错误摘要。未标明卡槽的记录可能属于其他 SIM。未执行任何配置修改。\n")
        return out.toString()
    }

    fun nextSteps(sim: JSONObject?): String {
        val wfc = child(sim, "wfc")
        val config = child(sim, "config")
        val out = StringBuilder()
        if (flag(wfc, "iwlanVoiceAvailable") == true) {
            out.append("如需确认呼出能力，请手动拨打已知可用号码；语音能力可用不代表任意号码都可呼出。\n")
        } else {
            if (flag(wfc, "enabled") == false)
                out.append("需要 WLAN 通话时，先在通话配置中开启用户开关，再重新诊断。\n")
            if (flag(config, RootBridge.WFC_AVAILABLE) == false)
                out.append("核对手机侧 WLAN 支持配置；开启支持仍不能替代运营商开通。\n")
            if (flag(wfc, "enabled") == null || flag(config, RootBridge.WFC_AVAILABLE) == null ||
                flag(wfc, "iwlanVoiceAvailable") == null)
                out.append("部分关键状态未能读取，请检查授权并重新诊断；未知状态不表示已关闭。\n")
            out.append("确认已连接可用 Wi-Fi，并核对系统 WLAN 通话设置及运营商 VoWiFi 开通情况。\n")
            if (flag(wfc, "roamingEnabled") == false || flag(config, RootBridge.DEFAULT_ROAMING) == false ||
                flag(config, RootBridge.BLOCK_WITHOUT_WWAN) == true)
                out.append("若正在漫游，核对漫游开关和运营商策略；这些值本身不能证明当前失败由漫游策略造成。\n")
        }
        return out.toString().trimEnd()
    }

    private fun appendGateway(out: StringBuilder, events: List<WfcLogParser.Event>) {
        if (events.isEmpty()) out.append("未取得记录。\n")
        for (i in 0 until minOf(MAX_LOGS_PER_SOURCE, events.size)) out.append(DiagnosticItem(events[i]).summary).append('\n')
    }

    private fun child(parent: JSONObject?, key: String): JSONObject? = parent?.optJSONObject(key)
    private fun flag(obj: JSONObject?, key: String): Boolean? = obj?.opt(key) as? Boolean

    private fun status(out: StringBuilder, label: String, value: Boolean?, yes: String, no: String) {
        out.append(label).append('：').append(if (value == null) "未知（未能读取）" else if (value) yes else no).append('\n')
    }

    private fun mode(wfc: JSONObject?, key: String): String {
        val value = wfc?.opt(key)
        if (value !is Number) return "未知（未能读取）"
        val mode = value.toInt()
        return when (mode) {
            0 -> "仅限 WLAN"
            1 -> "蜂窝网络优先"
            2 -> "WLAN 优先"
            else -> "未知（系统值 $mode）"
        }
    }
}
