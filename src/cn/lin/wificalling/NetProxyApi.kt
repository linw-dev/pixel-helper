package cn.lin.wificalling

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URL

/** NetProxy v8 and v9 share /api/v1. Credentials stay in the privileged child. */
internal class NetProxyApi private constructor(
    private val endpoint: String,
    private val token: String,
    val singBoxDirectory: File,
    override val lifecycleLog: File?
) : NetProxyControl {
    class Failure(val status: NetProxyStatus, message: String = "") : Exception(message)

    override fun service() = request("service", "service.status")

    override fun changeService(action: String): JSONObject {
        require(lifecycleLog != null && (action == "start" || action == "stop"))
        val result = request("service/$action", "service.$action", "POST")
        require(result.getString("action") == action)
        return result.getJSONObject("status")
    }
    fun policies() = request("policy-groups", "policy.groups")
    fun apps() = request(APP_PATH, "config.read")

    fun switchMode(target: String) {
        request("mode", "mode.changed", "PUT", JSONObject().put("mode", target))
    }

    fun select(core: Long, group: String, member: String) {
        request("policy-groups/select", "policy.selected", "POST", JSONObject()
            .put("core_started_at_millis", core).put("group_tag", group).put("member_tag", member))
    }

    fun applyApps(revision: String, app: JSONObject) {
        val draft = JSONObject().put("revision", revision)
            .put("content", JSONObject().put("app", app).toString())
        request("$APP_PATH/validate", "config.validate", "POST", draft)
        request(APP_PATH, "config.apply", "PUT", draft)
    }

    private fun request(path: String, code: String, method: String = "GET", body: JSONObject? = null): JSONObject {
        val http = URL("http://$endpoint/api/v1/$path").openConnection(Proxy.NO_PROXY) as HttpURLConnection
        try {
            http.instanceFollowRedirects = false
            http.useCaches = false
            http.connectTimeout = 1500
            http.readTimeout = when {
                method == "GET" -> 2500
                path == "service/start" -> 40_000
                else -> 20_000
            }
            http.requestMethod = method
            if (token.isNotEmpty()) http.setRequestProperty("Authorization", "Bearer $token")
            if (method != "GET") {
                val content = body?.toString()?.toByteArray() ?: ByteArray(0)
                http.doOutput = true
                http.setFixedLengthStreamingMode(content.size)
                if (body != null) http.setRequestProperty("Content-Type", "application/json")
                http.outputStream.use { it.write(content) }
            }
            when (http.responseCode) {
                200 -> Unit
                401, 403 -> throw Failure(NetProxyStatus.DENIED)
                409 -> throw Failure(NetProxyStatus.INVALID_REPLY, "配置或服务已变化，请重新读取。")
                else -> throw Failure(NetProxyStatus.INVALID_REPLY)
            }
            val reply = JSONObject(http.inputStream.bufferedReader().use { it.readText() })
            if (reply.optInt("schema") != 1 || !reply.optBoolean("ok") || reply.optString("code") != code)
                throw Failure(NetProxyStatus.INVALID_REPLY)
            return reply.getJSONObject("data")
        } catch (failure: Failure) {
            throw failure
        } catch (_: IOException) {
            throw Failure(NetProxyStatus.UNREACHABLE)
        } catch (_: Exception) {
            throw Failure(NetProxyStatus.INVALID_REPLY)
        } finally {
            http.disconnect()
        }
    }

    companion object {
        private const val APP_PATH = "configs/inbound%2Fapp"
        fun connect(adbRoot: File = File("/data/adb")): NetProxyApi {
            // Select one layout for the entire operation, including DNS and inbound reads.
            // Never retry with old credentials if a v9 configuration exists but is invalid.
            val modern = File(adbRoot, "netproxy/config/netproxy.json")
            val config = if (modern.exists()) modern else File(adbRoot, "modules/netproxy/config/api.json")
            if (!config.exists()) throw Failure(NetProxyStatus.NO_CONFIG)
            try {
                require(config.isFile)
                val document = JSONObject(config.readText())
                val json = if (config == modern) document.getJSONObject("api") else document
                val listener = json.getString("listen")
                val local = when (listener.substringBeforeLast(':')) {
                    "127.0.0.1", "0.0.0.0" -> "127.0.0.1"
                    "[::1]" -> "[::1]"
                    else -> throw IllegalArgumentException()
                }
                val port = listener.substringAfterLast(':').toInt()
                require(port in 1..65535)
                val secret = json.opt("secret") ?: ""
                require(secret is String && secret.none { it.isISOControl() })
                val log = if (config == modern) File(adbRoot, "netproxy/logs/service.log") else null
                return NetProxyApi("$local:$port", secret, File(config.parentFile, "singbox"), log)
            } catch (_: Exception) {
                throw Failure(NetProxyStatus.INVALID_CONFIG)
            }
        }
    }
}

internal fun JSONArray.strings() = List(length()) { getString(it) }
