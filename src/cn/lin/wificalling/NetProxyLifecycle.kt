package cn.lin.wificalling

import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile

internal interface NetProxyControl {
    /** Legacy v8 installations are read-only for automatic failover. */
    val lifecycleLog: File?
    fun service(): JSONObject
    fun changeService(action: String): JSONObject
}

/** Narrow root bridge. Credentials, service errors and log contents never leave the child. */
internal object NetProxyLifecycle {
    private val states = setOf("preparing", "starting", "ready", "reloading", "stopping", "stopped", "failed")

    @JvmStatic fun main(args: Array<String>) {
        check(android.os.Process.myUid() == 0)
        val input = System.`in`.bufferedReader()
        while (true) {
            val line = input.readLine() ?: break
            val result = try {
                execute(NetProxyApi.connect(), JSONObject(line))
            } catch (_: Exception) {
                unavailable()
            }
            println(result)
            System.out.flush()
        }
    }

    private fun unavailable() = JSONObject().put("state", "unknown").put("core", 0L)
        .put("eligible", false).put("owned", false).put("problem", "无法核对 NetProxy 本机服务。")

    private fun snapshot(status: JSONObject, log: File?): JSONObject {
        val state = status.optString("state")
        val core = status.optLong("core_started_at_millis", -1)
        if (state !in states || core < 0 || (state == "stopped" && core != 0L) ||
            (state == "ready" && core == 0L)) return unavailable()
        val mode = status.opt("configured_outbound_mode") as? String
        val eligible = state == "stopped" && log != null && log.isFile && log.canRead() &&
            status.optString("configured_backend") == "ebpf" && !mode.isNullOrBlank() &&
            mode != "Direct" && mode != "unknown" &&
            status.optJSONArray("available_outbound_modes")?.strings()?.contains(mode) == true
        return JSONObject().put("state", state).put("core", core).put("eligible", eligible).put("owned", false)
    }

    // A duplicate POST /start can return 200 for a manually started core. Look only at newly
    // appended service events. A rotated log or ambiguous start must never confer stop authority.
    private fun singleStart(log: File, offset: Long): Boolean = runCatching {
        RandomAccessFile(log, "r").use { file ->
            val count = file.length() - offset
            if (count !in 1L..65536L) return false
            file.seek(offset)
            val bytes = ByteArray(count.toInt())
            file.readFully(bytes)
            val events = bytes.toString(Charsets.UTF_8).lineSequence()
                .filter { it.contains("[service] [service.start]") }
                .map { it.substringAfter("[service] [service.start] [").substringBefore(']') }.toList()
            events == listOf("started", "success")
        }
    }.getOrDefault(false)

    fun execute(api: NetProxyControl, request: JSONObject): JSONObject {
        val kind = request.getString("kind")
        val log = api.lifecycleLog
        val before = snapshot(api.service(), log)
        if (kind == "status") return before
        val core = request.optLong("core", -1)
        val allowed = when (kind) {
            "start" -> before.getBoolean("eligible") && core == 0L
            "stop" -> before.getString("state") == "ready" && core > 0 && before.getLong("core") == core
            else -> false
        }
        if (!allowed || log == null) return before.put("problem", "NetProxy 状态或配置已变化，未执行操作。")

        val offset = if (kind == "start") log.length() else 0L
        val sentAt = System.currentTimeMillis()
        val reply = runCatching { api.changeService(kind) }.getOrNull()
        // Never retry a POST on a lost response. Read the authoritative status even on failure.
        val after = snapshot(api.service(), log)
        val observed = after.getLong("core")
        if (kind == "stop") {
            if (after.getString("state") != "stopped") after.put("problem", "未能确认 NetProxy 已停止。")
        } else if (after.getString("state") == "ready" && observed >= sentAt &&
            reply?.optString("state") == "ready" && reply.optLong("core_started_at_millis") == observed &&
            singleStart(log, offset)) {
            after.put("owned", true)
        } else {
            after.put("problem", "未确认本次启动的核心，助手不会自动停止它。")
        }
        return after
    }
}
