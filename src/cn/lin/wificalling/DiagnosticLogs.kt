package cn.lin.wificalling

import org.json.JSONArray
import org.json.JSONObject

internal enum class LogSource(val title: String, val short: String) {
    CALL("拒呼记录", "拒呼"), CONNECTION("网关连接日志", "网关"), RETAINED("网关最近错误", "系统")
}

/** Collect independent sources in the short-lived system process. Never return an entire dump. */
class DiagnosticLogs {
    @JvmField val calls: MutableList<CallLogParser.Event> = ArrayList()
    @JvmField val gateway: MutableList<WfcLogParser.Event> = ArrayList()
    @JvmField val latestGateway: MutableList<WfcLogParser.Event> = ArrayList()
    @JvmField var readError = ""

    internal val unavailable: List<LogSource> get() = LogSource.entries.filter { readError.contains(it.title + "读取失败") }

    private fun failed(source: LogSource, detail: String) {
        if (readError.isNotEmpty()) readError += "\n"
        readError += source.title + "读取失败 · " + detail
    }

    private fun readSource(source: LogSource, vararg command: String, parse: (String) -> Unit) {
        try {
            val dump = RootRunner.runProcess(ProcessBuilder(*command), 7)
            if (dump.startsWith("Permission Denial") || dump.startsWith("Permission denied")) {
                failed(source, "权限不足")
                return
            }
            parse(dump)
        } catch (error: Exception) {
            val message = error.message.orEmpty()
            val detail = when {
                "超时" in message -> "服务超时"
                "8 MB" in message -> "系统输出过大"
                message.contains("permission", ignoreCase = true) -> "权限不足"
                else -> "请检查授权和系统服务"
            }
            failed(source, detail)
        }
    }

    fun toJson(): JSONObject {
        val records = JSONArray()
        for (event in calls) records.put(JSONObject().put("time", event.timestamp).put("slot", event.slotIndex)
            .put("sip", event.sipCode).put("reason", event.reason).put("warning", event.warningCode)
            .put("wfc", event.wifiCalling).put("release", event.releaseReason).put("count", event.occurrenceCount))
        fun tunnels(list: List<WfcLogParser.Event>) = JSONArray().apply {
            for (event in list) put(JSONObject().put("time", event.timestamp).put("slot", event.slotIndex)
                .put("code", event.errorCode).put("type", event.errorType).put("count", event.occurrenceCount))
        }
        return JSONObject().put("calls", records).put("gateway", tunnels(gateway))
            .put("retained", tunnels(latestGateway)).put("readError", readError)
    }

    companion object {
        fun read(slot: Int): DiagnosticLogs {
            val result = DiagnosticLogs()
            result.readSource(LogSource.CALL, "/system/bin/dumpsys", "activity", "service", "com.shannon.imsservice") {
                if ("ShannonImsService" !in it && "ImsCall History" !in it) result.failed(LogSource.CALL, "未找到 Shannon IMS 服务")
                else result.calls.addAll(CallLogParser.parse(it, slot))
            }
            result.readSource(LogSource.RETAINED, "/system/bin/dumpsys", "activity", "service",
                "com.google.android.iwlan/.IwlanDataService") {
                if ("IwlanDataServiceProvider[" !in it) result.failed(LogSource.RETAINED, "未找到 IWLAN 服务")
                else result.latestGateway.addAll(WfcLogParser.parseLastErrors(it, slot))
            }
            result.readSource(LogSource.CONNECTION, "/system/bin/logcat", "-b", "all", "-d", "-v", "threadtime",
                "-v", "year", "-e", "Tunnel closed! APN: ims", "-s", "IwlanDataService[0]:D",
                "IwlanDataService[1]:D", "IwlanDataService:D") {
                result.gateway.addAll(WfcLogParser.parse(it, slot))
            }
            return result
        }

        @JvmStatic fun fromJson(json: JSONObject): DiagnosticLogs {
            val logs = DiagnosticLogs()
            logs.readError = json.optString("readError")
            val calls = json.getJSONArray("calls")
            for (i in 0 until calls.length()) {
                val item = calls.getJSONObject(i)
                logs.calls.add(CallLogParser.Event(item.getString("time"), item.getInt("slot"),
                    item.getInt("sip"), item.getString("reason"), item.getInt("warning"), item.opt("wfc") as? Boolean,
                    item.getString("release"), item.getInt("count")))
            }
            fun tunnels(items: JSONArray, source: String, target: MutableList<WfcLogParser.Event>) {
                for (i in 0 until items.length()) {
                    val item = items.getJSONObject(i)
                    target.add(WfcLogParser.Event(item.getString("time"), item.getInt("slot"), item.getInt("code"),
                        item.getString("type"), source, item.getInt("count")))
                }
            }
            tunnels(json.getJSONArray("gateway"), "连接日志", logs.gateway)
            tunnels(json.getJSONArray("retained"), "系统最近错误", logs.latestGateway)
            return logs
        }
    }
}
