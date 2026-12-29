package cn.lin.wificalling

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** One operation per child. The request is sent on stdin, never in the shell command. */
object ProxyBridge {
    private fun stale() = JSONObject().put("skipped", true).put("problem", "上次读取后配置、节点或服务已变化，请重新读取。")

    @JvmStatic fun main(args: Array<String>) {
        check(android.os.Process.myUid() == 0)
        val result = try {
            val command = JSONObject(System.`in`.bufferedReader().readLine())
            val api = NetProxyApi.connect()
            when (command.getString("kind")) {
                "read" -> overview(api)
                "apps" -> listApps(api)
                "policy", "app", "list" -> changeApp(api, command)
                "mode", "group" -> switch(api, command)
                else -> error("unsupported")
            }
        } catch (failure: NetProxyApi.Failure) {
            JSONObject().put("problem", failure.message?.ifEmpty { failure.status.label } ?: failure.status.label)
        } catch (_: Exception) {
            JSONObject().put("problem", "本机接口返回了无法识别的数据。")
        }
        println(result)
    }

    private fun overview(api: NetProxyApi): JSONObject {
        val service = api.service()
        val stopped = service.optString("state") == "stopped"
        val policies = if (stopped || service.optString("state") == "ready")
            runCatching { api.policies() }.getOrNull() else null
        val value = ProxySnapshot.extract(service, policies)
        val dns = runCatching {
            val directory = api.singBoxDirectory
            val mode = value.optString(if (stopped) "saved" else "active")
            val config = JSONObject(File(directory, "config.json").readText())
            val endpoints = config.optJSONArray("endpoints")?.objects().orEmpty()
            value.put("tailnetConfigured", endpoints.any { it.optString("type") == "tailscale" })
            ProxySnapshot.dns(config, JSONObject(File(directory, "inbound.json").readText()),
                mode, value.optString("backend"))
        }.getOrNull()
        return WifiIpv6Bridge.withFlag(value.put("dns", dns))
    }

    private fun switch(api: NetProxyApi, change: JSONObject): JSONObject {
        val current = overview(api)
        if (runCatching { ProxySnapshot.confirm(current, change) }.isFailure)
            return stale()
        val mode = change.getString("kind") == "mode"
        val target = change.getString("after")
        val reply = runCatching {
            if (mode) api.switchMode(target) else api.select(current.getLong("core"), change.getString("group"), target)
        }
        // A lost response or a failed runtime update can still leave a saved mode behind.
        val readBack = overview(api)
        val verified = if (mode) readBack.optString("saved") == target else
            readBack.optLong("core") == current.optLong("core") &&
                readBack.optJSONArray("groups")?.objects()?.singleOrNull {
                    it.optString("tag") == change.optString("group")
                }?.optString("selected") == target
        if (!verified) return readBack.put("problem", "未能确认目标值，请重新读取并检查 NetProxy。")
        return readBack.put("verified", true).put("responseLost", reply.isFailure)
    }

    private fun listApps(api: NetProxyApi): JSONObject {
        val data = api.apps()
        val app = JSONObject(data.getString("content")).getJSONObject("app")
        val mode = app.getString("mode")
        return JSONObject().put("enabled", app.getBoolean("enabled")).put("mode", mode)
            .put("entries", app.getJSONArray(listName(mode)))
            .put("otherEntries", app.getJSONArray(listName(alternateList(mode))))
            .put("revision", data.getString("revision"))
    }

    private fun listName(mode: String): String = when (mode) {
        "whitelist" -> "proxy_apps"
        "blacklist" -> "bypass_apps"
        else -> error("mode")
    }

    internal fun updateApp(app: JSONObject, change: JSONObject) {
        val mode = app.getString("mode")
        require(mode == change.getString("mode"))
        val kind = change.getString("kind")
        val list = if (kind == "list") alternateList(mode) else change.optString("target", mode)
        val key = listName(list)
        val entries = app.getJSONArray(key).strings()
        if (kind == "list") {
            require(!app.getBoolean("enabled") || list != "whitelist" || entries.isNotEmpty())
            app.put("mode", list)
            return
        }
        if (kind == "policy") {
            require(list == mode)
            val target = change.getBoolean("enable")
            require(app.getBoolean("enabled") != target)
            require(!target || mode != "whitelist" || entries.isNotEmpty())
            app.put("enabled", target)
            return
        }
        val id = change.getString("id")
        require(id.matches(Regex("""[0-9]+:[a-zA-Z0-9_.]+""")))
        val add = change.getBoolean("add")
        require(add != (id in entries))
        val next = if (add) entries + id else entries - id
        if (list == mode && mode == "whitelist" && app.getBoolean("enabled")) require(next.isNotEmpty())
        app.put(key, JSONArray(next))
    }

    private fun changeApp(api: NetProxyApi, change: JSONObject): JSONObject {
        val data = api.apps()
        val revision = data.getString("revision")
        val app = JSONObject(data.getString("content")).getJSONObject("app")
        if (revision != change.getString("revision") || runCatching { updateApp(app, change) }.isFailure)
            return stale()
        api.applyApps(revision, app)
        val after = listApps(api)
        val mode = app.getString("mode")
        val listsMatch = listOf(mode, alternateList(mode)).all { list ->
            after.appEntries(list).toSet() == app.getJSONArray(listName(list)).strings().toSet()
        }
        if (after.getBoolean("enabled") != app.getBoolean("enabled") || after.getString("mode") != mode ||
            !listsMatch) return after.put("problem", "未能确认应用名单，请重新读取。")
        return after.put("verified", true)
    }
}

internal fun alternateList(mode: String) = if (mode == "whitelist") "blacklist" else "whitelist"
internal fun appListLabel(mode: String) = if (mode == "whitelist") "代理名单" else "绕过名单"
internal fun JSONObject.appEntries(list: String) =
    getJSONArray(if (list == getString("mode")) "entries" else "otherEntries").strings()
internal fun isAppChange(kind: String) = kind == "app" || kind == "policy" || kind == "list"

internal class ProxySkipped(message: String) : IllegalStateException(message)

internal fun Context.proxyRequest(command: JSONObject): JSONObject {
    val answer = try {
        BridgeSession.proxy(applicationInfo.sourceDir).use { it.request(command.toString(), 60) }
    } catch (_: Exception) {
        error("本机管理接口未应答，请检查助手的直接 Root 授权和 NetProxy 状态。")
    }
    if (answer.optBoolean("skipped")) throw ProxySkipped(answer.getString("problem"))
    if (answer.has("problem")) error(answer.getString("problem"))
    return answer.put("at", System.currentTimeMillis())
}
