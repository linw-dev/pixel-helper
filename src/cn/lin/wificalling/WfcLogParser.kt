package cn.lin.wificalling

import java.util.Collections
import java.util.regex.Pattern

/** Extracts IMS tunnel failures without retaining subscriber or network identities. */
object WfcLogParser {
    const val EMPTY_MESSAGE = "暂无 WLAN 接入错误记录；日志可能已滚动，不代表 WLAN 语音已可用。"
    private const val MAX_EVENTS = 50
    private val TIMESTAMP = Pattern.compile(
            "^\\s*((?:\\d{4}-)?\\d{2}-\\d{2}[T ]\\d{2}:\\d{2}:\\d{2}(?:\\.\\d{1,9})?)")
    private val FAILURE = Pattern.compile(
            "\\bIwlanDataService(?:\\[(\\d{1,2})\\])?\\s*:\\s*Tunnel closed!\\s*"
                    + "APN:\\s*ims\\s*,\\s*Error:\\s*TYPE:\\s*"
                    + "((?:IWLAN|IKE|EPDG)_[A-Z][A-Z0-9_]{0,79})\\b")
    private val PROTOCOL_CODE = Pattern.compile("^\\s+ERR:\\s*(\\d{1,5})\\b")
    private val PROVIDER = Pattern.compile(
            "^-+\\s*IwlanDataServiceProvider\\[(\\d{1,2})\\]\\s*-+$")
    private val LAST_RETRY = Pattern.compile(
            "^Last RetryAction:.*?\\berror=TYPE:\\s*"
                    + "((?:IWLAN|IKE|EPDG)_[A-Z][A-Z0-9_]{0,79})\\b")


    class Event(
        @JvmField val timestamp: String,
        /** Explicit IwlanDataService slot, or -1 when its tag supplied no slot. */
        @JvmField val slotIndex: Int,
        /** IKE protocol response code; zero means the record did not supply one. */
        @JvmField val errorCode: Int,
        @JvmField val errorType: String,
        /** Separates retained system state from timestamped connection history. */
        @JvmField val source: String,
        /** Identical records, not a count of connection attempts. */
        @JvmField val occurrenceCount: Int
    ) {
        @JvmField val reason = describe(errorType, errorCode)
        /** Generated only from selected fields, never a copied raw log line. */
        @JvmField val sanitizedLine: String

        init {
            val text = StringBuilder(if (timestamp.isEmpty()) "时间未知" else timestamp)
            text.append(" | SIM 槽位:").append(if (slotIndex < 0) "未知" else (slotIndex + 1).toString())
            text.append(" | ").append(reason)
            if (errorCode != 0) text.append(" | IKE ").append(errorCode)
            text.append(" | ").append(errorType)
            text.append(" | ").append(source)
            if (occurrenceCount > 1) text.append(" | 相同日志记录 ×").append(occurrenceCount)
            sanitizedLine = text.toString()
        }

        fun key(): String = "$timestamp|$slotIndex|$errorCode|$errorType|$source"
        fun repeated(): Event = Event(timestamp, slotIndex, errorCode, errorType, source, occurrenceCount + 1)
    }

    /** Newest first, at most 50 distinct IMS tunnel errors. No raw text is retained. */
    @JvmStatic @JvmOverloads fun parse(raw: String?, selected: Int = -1): List<Event> {
        if (raw.isNullOrBlank()) return Collections.emptyList()
        val unique = LinkedHashMap<String, Event>()
        for (line in raw.lineSequence()) {
            // One source supplies both the SIM slot and IMS APN, avoiding duplicate callbacks.
            val failure = FAILURE.matcher(line)
            if (!failure.find()) continue
            val type = failure.group(2)!!
            if (type == "IWLAN_NO_ERROR") continue
            val slot = failure.group(1)?.toInt() ?: -1
            if (selected >= 0 && slot >= 0 && slot != selected) continue
            val code = protocolCode(type, line.substring(failure.end()))
            val time = TIMESTAMP.matcher(line)
            val event = Event(if (time.find()) time.group(1)!! else "", slot, code, type, "连接日志", 1)
            val existing = unique[event.key()]
            unique[event.key()] = existing?.repeated() ?: event
        }
        var events = ArrayList(unique.values)
        events.reverse()
        events.sortWith { first, second -> sortTime(second.timestamp).compareTo(sortTime(first.timestamp)) }
        if (events.size > MAX_EVENTS) events = ArrayList(events.subList(0, MAX_EVENTS))
        return Collections.unmodifiableList(events)
    }

    /** Latest retained error per IMS provider; timestamps are unavailable in this dump. */
    @JvmStatic @JvmOverloads fun parseLastErrors(raw: String?, selected: Int = -1): List<Event> {
        if (raw.isNullOrBlank()) return Collections.emptyList()
        val events = ArrayList<Event>()
        var slot = -1
        var inErrorPolicy = false
        var imsApn = false
        for (line in raw.lineSequence()) {
            val text = line.trim { it <= ' ' }
            val provider = PROVIDER.matcher(text)
            if (provider.matches()) {
                slot = provider.group(1)!!.toInt()
                inErrorPolicy = false
                imsApn = false
            } else if (text == "---- ErrorPolicyManager ----") {
                inErrorPolicy = slot >= 0 && (selected < 0 || selected == slot)
                imsApn = false
            } else if (text.startsWith("----") || text == "ErrorStats") {
                inErrorPolicy = false
                imsApn = false
            } else if (inErrorPolicy && text.startsWith("APN:")) {
                imsApn = text.substring(4).trim { it <= ' ' } == "ims"
            } else if (inErrorPolicy && imsApn) {
                val retry = LAST_RETRY.matcher(text)
                if (!retry.find()) continue
                val type = retry.group(1)!!
                if (type == "IWLAN_NO_ERROR") continue
                events.add(Event("", slot, protocolCode(type, text.substring(retry.end())), type, "系统最近错误", 1))
                if (events.size == MAX_EVENTS) break
            }
        }
        return Collections.unmodifiableList(events)
    }

    private fun protocolCode(type: String, details: String): Int {
        if (type != "IWLAN_IKE_PROTOCOL_EXCEPTION") return 0
        val protocol = PROTOCOL_CODE.matcher(details)
        return if (protocol.find()) protocol.group(1)!!.toInt() else 0
    }

    private fun describe(type: String, code: Int): String = when (type) {
        "IWLAN_IKE_PROTOCOL_EXCEPTION" -> if (code == 9000) "网络不允许 Wi-Fi 接入（非 3GPP）" else "网关返回 IKE 协议错误"
        "IKE_INIT_TIMEOUT", "IKE_MOBILITY_TIMEOUT", "IKE_DPD_TIMEOUT" -> "Wi-Fi 通话连接超时"
        "IWLAN_EPDG_SELECTOR_SERVER_SELECTION_FAILED" -> "无法选择 Wi-Fi 通话网关"
        "IWLAN_IKE_NETWORK_LOST_EXCEPTION" -> "Wi-Fi 通话连接所用网络已断开"
        "IWLAN_SIM_NOT_READY_EXCEPTION" -> "SIM 尚未就绪"
        else -> "Wi-Fi 通话连接失败"
    }

    private fun sortTime(value: String): String {
        val normalized = if (value.length > 5 && value[4] != '-') "0000-$value" else value
        return normalized.replace('T', ' ')
    }

    @JvmStatic fun summarize(events: List<Event>?): String {
        if (events.isNullOrEmpty()) return EMPTY_MESSAGE
        val report = StringBuilder("最近 WLAN 接入错误（已脱敏）\n")
        for (event in events) report.append(event.sanitizedLine).append('\n')
        report.append("这是历史接入记录，当前 WLAN 语音状态请查看通话配置。\n")
        return report.toString()
    }
}
