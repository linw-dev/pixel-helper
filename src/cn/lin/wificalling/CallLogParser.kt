package cn.lin.wificalling

import java.util.Locale
import java.util.regex.Matcher
import java.util.regex.Pattern

/** Extracts a small, redacted call-failure report, never the full IMS dump. */
object CallLogParser {
    const val EMPTY_MESSAGE = "暂无拒呼记录，不等于通话成功；日志可能已滚动或被系统清除。"
    private const val MAX_EVENTS = 50
    private val TIMESTAMP = Pattern.compile(
            "(?<!\\d)(?:\\d{4}-)?\\d{2}-\\d{2}[T ]\\d{2}:\\d{2}:\\d{2}(?:\\.\\d{1,9})?")
    private val SIP_CODE = Pattern.compile("\\bsip-error-code\\s*[:=]\\s*(\\d{3})\\b", Pattern.CASE_INSENSITIVE)
    private val WARNING_CODE = Pattern.compile("\\bcauseCode\\s*[:=]\\s*(\\d{3})\\b", Pattern.CASE_INSENSITIVE)
    private val REASON = Pattern.compile("\\breasonText\\s*[:=]\\s*([^\\]\\r\\n]*)", Pattern.CASE_INSENSITIVE)
    private val RELEASE = Pattern.compile("\\bcallReleaseReason\\s*[:=]\\s*([A-Za-z0-9_]+)")
    private val WFC = Pattern.compile("\\bWFC\\s*[:=]\\s*(true|false)\\b", Pattern.CASE_INSENSITIVE)
    private val SLOT = Pattern.compile("\\bSLID\\s*[:=]\\s*(\\d+)\\b")
    private val SENSITIVE_FIELD = Pattern.compile(
            """(?i)["']?\b(?:imsi|iccid|imei|msisdn|subscriberId|subscriptionId|subId|displayName|carrierName|operatorNumeric|""" +
            "phoneNumber|number|dialedNumber|remoteNumber|CURI|NAI|IMPU|IMPI|ssid|bssid|apn|apnName|" +
            """username|password|passphrase|token|secret|epdgAddress|serverAddress)["']?\s*[:=]\s*""" +
            """(?:"(?:\\.|[^"\\\r\n])*+"?|'(?:\\.|[^'\\\r\n])*+'?|[^\s,;\]}>]+)""")
    private val MAC = Pattern.compile("(?i)(?<![\\w])(?:[0-9a-f]{2}[:-]){5}[0-9a-f]{2}(?![\\w])")
    private val URI = Pattern.compile("(?i)\\b(?:sips?|tel):[^\\s\\]<>\"']+")
    private val EMAIL = Pattern.compile("[A-Za-z0-9_.!#$%&'*+/=?^`{|}~-]{1,128}@[A-Za-z0-9_.-]+")
    private val IPV4 = Pattern.compile("(?<![\\w.])(?:\\d{1,3}\\.){3}\\d{1,3}(?::\\d+)?(?![\\w.])")
    private val IPV6 = Pattern.compile("(?i)(?<![\\w:])(?:[0-9a-f]{0,4}:){2,}[0-9a-f:]{0,4}(?:%[A-Za-z0-9]+)?(?![\\w:])")
    private val LONG_NUMBER = Pattern.compile("(?<!\\d)\\+?\\d{7,}(?!\\d)")
    private val SPACED_PHONE = Pattern.compile(
            "(?<![\\w])(?:\\+?\\d{1,3}[ ().-]+)?\\(?\\d{2,4}\\)?(?:[ .()-]+\\d{2,6}){1,4}(?![\\w])")

    class Event(
        @JvmField val timestamp: String,
        /** SIM slot from SLID; -1 means this entry supplied no slot. */
        @JvmField val slotIndex: Int,
        /** Zero means the source did not supply a SIP response code. */
        @JvmField val sipCode: Int,
        @JvmField val reason: String,
        @JvmField val warningCode: Int,
        /** Null means this log entry did not say whether this call used WLAN. */
        @JvmField val wifiCalling: Boolean?,
        @JvmField val releaseReason: String,
        /** Duplicate log records, not a count of independent phone calls. */
        @JvmField val occurrenceCount: Int
    ) {
        /** A generated, redacted field summary, not a copied raw log line. */
        @JvmField val sanitizedLine: String

        init {
            val text = StringBuilder(if (timestamp.isEmpty()) "时间未知" else timestamp)
            text.append(" | SIM 槽位:").append(if (slotIndex < 0) "未知" else (slotIndex + 1).toString())
            if (sipCode != 0) text.append(" | SIP ").append(sipCode)
            if (warningCode != 0) text.append(" | Warning ").append(warningCode)
            text.append(" | WFC:").append(wifiCalling ?: "未知")
            if (reason.isNotEmpty()) text.append(" | ").append(reason)
            if (releaseReason.isNotEmpty()) text.append(" | ").append(releaseReason)
            if (occurrenceCount > 1) text.append(" | 相同日志记录 ×").append(occurrenceCount)
            sanitizedLine = text.toString()
        }

        fun repeated(): Event = Event(timestamp, slotIndex, sipCode, reason, warningCode, wifiCalling,
            releaseReason, occurrenceCount + 1)

        fun key(): String = "$timestamp|$slotIndex|$sipCode|$reason|$warningCode|$wifiCalling|$releaseReason"
    }

    /** Filter before applying the limit so a busy second SIM cannot evict this slot's history. */
    @JvmStatic @JvmOverloads fun parse(raw: String?, slot: Int = -1): List<Event> {
        if (raw.isNullOrBlank()) return emptyList()
        val primary = LinkedHashMap<String, Event>()
        val callbacks = LinkedHashMap<String, Event>()
        val hasSections = raw.contains("ImsCall History")
        var inCalls = !hasSections
        for (line in raw.lineSequence()) {
            if (line.contains("ImsCall History")) {
                inCalls = true
                continue
            }
            if (!inCalls) continue
            if (hasSections && line.contains("History") && !TIMESTAMP.matcher(line).find()) {
                inCalls = false
                continue
            }
            val fallback = !line.contains("callReleaseReason")
            if (fallback && (primary.isNotEmpty() || !line.contains("callSessionStartFailed") ||
                    !line.contains("ImsReasonInfo") || !line.contains("CODE_SIP_FORBIDDEN"))) continue
            if (isStackLine(line)) continue
            val foundSlot = field(SLOT, line).toIntOrNull() ?: -1
            if (slot >= 0 && foundSlot >= 0 && slot != foundSlot) continue
            val event = parseLine(line, fallback, foundSlot) ?: continue
            val group = if (fallback) callbacks else primary
            val key = event.key()
            group[key] = group[key]?.repeated() ?: event
        }
        // Full termination entries take priority over repeated listener callbacks.
        val events = ArrayList((if (primary.isEmpty()) callbacks else primary).values)
        events.reverse()
        events.sortWith { first, second -> sortTime(second.timestamp).compareTo(sortTime(first.timestamp)) }
        return events.take(MAX_EVENTS)
    }

    private fun parseLine(line: String, forbiddenFallback: Boolean, slot: Int): Event? {
        var sip = number(SIP_CODE, line)
        if (sip == 0 && forbiddenFallback) sip = 403
        if (sip < 400 || sip > 699) return null
        var reason = field(REASON, line).trim { it <= ' ' }
        if (reason.length >= 2 && reason.startsWith("\"") && reason.endsWith("\""))
            reason = reason.substring(1, reason.length - 1)
        if (reason.isEmpty()) reason = sipDescription(sip)
        reason = sanitize(reason)
        if (reason.length > 240) reason = reason.substring(0, 240) + "…"
        val wfc = field(WFC, line)
        val wifi = if (wfc.isEmpty()) null else java.lang.Boolean.valueOf(wfc)
        return Event(field(TIMESTAMP, line), slot, sip, reason,
            number(WARNING_CODE, line), wifi, sanitize(field(RELEASE, line)).take(80), 1)
    }

    private fun sipDescription(code: Int): String = when (code) {
        403 -> "Forbidden（网络拒绝；具体原因未提供）"
        404 -> "Not Found（目标未找到）"
        408 -> "Request Timeout（请求超时）"
        480 -> "Temporarily Unavailable（暂时不可用）"
        486 -> "Busy Here（忙线）"
        500 -> "Server Internal Error（服务器内部错误）"
        503 -> "Service Unavailable（服务不可用）"
        603 -> "Decline（呼叫被拒绝）"
        else -> "SIP 错误（日志未提供原因文本）"
    }

    private fun isStackLine(line: String): Boolean {
        val trimmed = line.trim { it <= ' ' }
        return trimmed.startsWith("at ") || trimmed.startsWith("Caused by:") || trimmed.startsWith("...")
    }

    private fun field(pattern: Pattern, line: String): String {
        val matcher = pattern.matcher(line)
        if (!matcher.find()) return ""
        return if (matcher.groupCount() == 0) matcher.group() else matcher.group(1)
    }

    private fun number(pattern: Pattern, line: String): Int {
        val value = field(pattern, line)
        return if (value.isEmpty()) 0 else value.toInt()
    }

    private fun sortTime(value: String): String {
        val normalized = if (value.length > 5 && value[4] != '-') "0000-$value" else value
        return normalized.replace('T', ' ')
    }

    /** Protect timestamps in one pass instead of repeatedly replacing each one in the whole report. */
    @JvmStatic fun sanitize(value: String?): String {
        if (value.isNullOrEmpty()) return ""
        // Remove entire private values before preserving timestamps that may also occur inside them.
        val filtered = SENSITIVE_FIELD.matcher(value).replaceAll("[身份字段已隐藏]")
        val time = TIMESTAMP.matcher(filtered)
        if (!time.find()) return redact(filtered)
        return buildString(filtered.length) {
            var from = 0
            do {
                append(redact(filtered.substring(from, time.start())))
                append(time.group())
                from = time.end()
            } while (time.find())
            append(redact(filtered.substring(from)))
        }
    }

    private fun redact(text: String): String {
        if (text.isEmpty()) return text
        var result = URI.matcher(text).replaceAll("[URI已隐藏]")
        result = EMAIL.matcher(result).replaceAll("[身份已隐藏]")
        result = MAC.matcher(result).replaceAll("[设备地址已隐藏]")
        result = IPV4.matcher(result).replaceAll("[IP已隐藏]")
        result = IPV6.matcher(result).replaceAll("[IP已隐藏]")
        result = LONG_NUMBER.matcher(result).replaceAll("[号码已隐藏]")
        val phone = SPACED_PHONE.matcher(result)
        if (!phone.find()) return result
        val redacted = StringBuffer()
        do {
            val candidate = phone.group()
            val hidden = if (candidate.count { it.isDigit() } >= 7) "[号码已隐藏]" else candidate
            phone.appendReplacement(redacted, Matcher.quoteReplacement(hidden))
        } while (phone.find())
        phone.appendTail(redacted)
        return redacted.toString()
    }

    @JvmStatic fun summarize(events: List<Event>?): String {
        if (events.isNullOrEmpty()) return EMPTY_MESSAGE
        val report = StringBuilder("最近拒呼记录（已脱敏；重复条数不等于拨打次数）\n")
        for (event in events) report.append(event.sanitizedLine).append('\n')
        val latest = events[0]
        if (latest.sipCode == 403 && latest.reason.lowercase(Locale.ROOT).contains("credit limit reached"))
            report.append("\n网络返回额度限制，需检查套餐、余额或呼出计费限制；仅凭该提示不能认定欠费。\n")
        report.append("这是历史日志；不能据此确认当前 IMS 注册或通话成功。原日志未提供的号码、WFC 状态和原因不会推测。\n")
        return report.toString()
    }
}
