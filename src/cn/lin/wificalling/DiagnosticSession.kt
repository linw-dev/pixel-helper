package cn.lin.wificalling

import org.json.JSONObject

/** Free text is for local inspection only. Copies and files are built from selected structured fields. */
internal class DiagnosticItem private constructor(
    val source: LogSource,
    val call: CallLogParser.Event?,
    val tunnel: WfcLogParser.Event?
) {
    constructor(event: CallLogParser.Event) : this(LogSource.CALL, event, null)
    constructor(event: WfcLogParser.Event) : this(
        if (event.source == "系统最近错误") LogSource.RETAINED else LogSource.CONNECTION, null, event)

    val slot = call?.slotIndex ?: tunnel!!.slotIndex
    val sim = if (slot < 0) "SIM 未知" else "SIM ${slot + 1}"
    val time = call?.timestamp ?: tunnel!!.timestamp
    val repeats = call?.occurrenceCount ?: tunnel!!.occurrenceCount
    val code = when {
        call != null -> "SIP ${call.sipCode}"
        tunnel!!.errorCode > 0 -> "IKE ${tunnel.errorCode}"
        else -> "IWLAN"
    }
    val transport = when (call?.wifiCalling) {
        true -> "WLAN 通话"
        false -> "非 WLAN 通话"
        null -> when (source) {
            LogSource.CALL -> "接入方式未知"
            LogSource.CONNECTION -> "网关连接"
            LogSource.RETAINED -> "系统保留"
        }
    }
    private val credit = call?.reason?.contains("credit limit", ignoreCase = true) == true
    val title = when {
        tunnel != null -> tunnel.reason
        credit -> "网络提示额度限制"
        else -> when (call!!.sipCode) {
            403 -> "网络拒绝呼叫"
            404 -> "未找到号码或呼叫路由"
            408 -> "呼叫请求超时"
            480 -> "被叫暂时不可用"
            486 -> "对端忙线"
            487 -> "请求已终止"
            500 -> "服务端内部错误"
            503 -> "服务暂时不可用"
            603 -> "呼叫被拒绝"
            else -> "呼叫未成功"
        }
    }
    val advice: String get() = when {
        credit -> "请核对套餐、余额和呼出权限。单凭这条记录不能判定欠费。"
        call?.sipCode == 403 -> "可向运营商核实该号码或套餐的呼出权限。SIP 拒呼不能单独说明 WLAN 语音未注册。"
        call?.sipCode == 404 -> "检查拨号格式、区号和号码是否有效。"
        call?.sipCode == 486 -> "对端可能正在通话，也可能按忙线处理。稍后重试。"
        call?.sipCode == 503 -> "当时服务不可用。若只在一个网络复现，可换网比对。"
        call != null -> "请结合呼叫时间和对端状态排查。没有记录也不能证明一次通话成功。"
        tunnel?.errorCode == 9000 -> "当时网关拒绝非 3GPP 接入。可请运营商核对 VoWiFi 开通和机型支持，无法仅凭此码确定后台原因。"
        tunnel?.errorType == "IWLAN_SIM_NOT_READY_EXCEPTION" -> "检查此 SIM 是否启用，待网络完成注册后再试。"
        tunnel?.errorType == "IWLAN_IKE_NETWORK_LOST_EXCEPTION" -> "检查当时是否断开 Wi-Fi、切换网络或移动到弱信号区域。"
        tunnel?.errorType == "IWLAN_EPDG_SELECTOR_SERVER_SELECTION_FAILED" -> "确认网络已连接，并核对 DNS、漫游和运营商接入配置。"
        else -> "检查 Wi-Fi 能否正常联网。若反复失败，可换用另一条 Wi-Fi 对比，再核对运营商的 VoWiFi 支持。"
    }

    // Only include fixed labels, parser-validated timestamps, slots, codes and counts.
    val summary = buildString {
        append(time.ifEmpty { "时间未知" })
        append(" | $sim | ${source.title} | $code | $title")
        if (call != null) {
            append(" | $transport")
            if (call.warningCode > 0) append(" | Warning ${call.warningCode}")
        }
        if (repeats > 1) append(" | 重复日志 ×$repeats")
    }
    private val search = listOfNotNull(summary, call?.reason, call?.releaseReason, tunnel?.errorType)
        .joinToString(" ")

    fun matches(terms: List<String>) = terms.all { search.contains(it, ignoreCase = true) }
}

internal class DiagnosticSession(val sim: JSONObject, val logs: DiagnosticLogs, val readTime: String) {
    val identity = sim.simKey()
    val report = WfcDiagnosis.report(sim, logs, readTime)
    val items = (logs.calls.map(::DiagnosticItem) + logs.gateway.map(::DiagnosticItem)).sortedByDescending {
        val time = it.time.replace('T', ' ')
        if (time.length > 5 && time[4] != '-') "0000-$time" else time
    } + logs.latestGateway.map(::DiagnosticItem)
    val ambiguous = items.count { it.slot < 0 }
    var source: LogSource? = null
    var query = ""
    var includeUnknown = true
    var shown = PAGE_SIZE

    fun filtered(): List<DiagnosticItem> {
        val terms = query.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        return items.filter {
            (source == null || it.source == source) && (includeUnknown || it.slot >= 0) && it.matches(terms)
        }
    }

    fun logReport(selection: List<DiagnosticItem>): String = buildString {
        appendLine("Pixel 助手 4 · 通话与 WLAN 日志")
        appendLine("读取时间  $readTime")
        appendLine("所选逻辑卡槽  ${sim.getInt("slot") + 1}")
        appendLine("已选 ${selection.size} 条去重记录，来源为${source?.title ?: "全部日志"}。")
        appendLine("重复记录数不代表拨打或连接次数。系统保留的错误可能没有发生时间。")
        if (selection.any { it.slot < 0 }) appendLine("SIM 未知的记录可能来自其他卡槽。")
        for (item in logs.unavailable) appendLine("${item.title}读取失败。")
        appendLine()
        for (item in selection) appendLine(item.summary)
        if (selection.isEmpty()) appendLine("没有符合本次条件的记录。")
        appendLine()
        append("历史记录无法证明当前注册或呼叫状态。此摘要不含 SIM 自定义名称、搜索词和原始错误文本。")
    }

    companion object {
        const val PAGE_SIZE = 12
    }
}
