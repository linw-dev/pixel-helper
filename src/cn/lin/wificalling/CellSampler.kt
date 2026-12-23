package cn.lin.wificalling

import android.content.Context
import android.os.Handler
import org.json.JSONObject
import java.io.Closeable
import java.util.concurrent.Executors
import java.util.concurrent.Future

/**
 * The main thread owns the active request. All child I/O and cleanup share one worker.
 * Discarding a reader invalidates already posted results, including a late Shizuku reply.
 */
internal class CellSampler(context: Context, private val main: Handler) : Closeable {
    private val app = context.applicationContext
    private val io = Executors.newSingleThreadExecutor()
    private var active: Reader? = null
    private var pending: Future<*>? = null
    val reading get() = pending != null

    private inner class Reader(val subId: Int, val access: ShizukuAccess?) {
        private val shizuku = access?.let {
            RootRunner(app).apply { setShizuku(it); useShizuku(true) }
        }
        private var child: BridgeSession? = null

        fun next(): JSONObject {
            // Shizuku owns its own UserService and remains scoped to individual requests.
            val result = if (shizuku != null) shizuku.bridge("cell-info", subId.toString())
            else {
                val stream = child ?: BridgeSession.cells(app.applicationInfo.sourceDir, subId).also { child = it }
                stream.request("READ", 18)
            }
            if (!result.optBoolean("ok")) throw Exception(result.optString("error", "小区读取失败。"))
            if (result.optInt("subId", -1) != subId || result.optJSONArray("cells") == null)
                throw Exception("系统返回的小区数据不完整。")
            return result
        }

        fun release() {
            child?.close()
            child = null
        }
    }

    fun read(sub: Int, access: ShizukuAccess?, continuous: Boolean, accept: (Result<JSONObject>) -> Unit) {
        val reader = active?.takeIf { it.subId == sub && it.access === access } ?: run {
            stop()
            Reader(sub, access).also { active = it }
        }
        if (reading) return
        pending = io.submit {
            val outcome = runCatching { reader.next() }
            main.post {
                if (active !== reader) return@post
                pending = null
                if (outcome.isFailure || !continuous) stop()
                accept(outcome)
            }
        }
    }

    fun stop() {
        val reader = active ?: return
        active = null
        if (reader.access == null) pending?.cancel(true)
        pending = null
        io.execute { reader.release() }
    }

    override fun close() {
        stop()
        io.shutdown()
    }
}
