package cn.lin.wificalling

import org.json.JSONArray
import org.json.JSONObject

/** Keep only user-visible labels. Never forward node definitions or API configuration. */
internal object ProxySnapshot {
    private val address = Regex("""\d{1,3}(?:\.\d{1,3}){3}|[0-9a-fA-F]{0,4}:[0-9a-fA-F]{0,4}:""")

    private fun label(value: String): Boolean = value.isNotBlank() && value.length <= 150 &&
        value.none { it.isISOControl() } && !value.contains("://") && '@' !in value &&
        !address.containsMatchIn(value)

    fun extract(service: JSONObject, policy: JSONObject?): JSONObject {
        val stopped = service.optString("state") == "stopped"
        val id = service.optLong("core_started_at_millis", -1)
        val backend = if (stopped) "configured_backend" else "active_backend"
        val result = JSONObject().put("status", WifiIpv6Bridge.proxyStatus(service).name)
            .put("core", id).put("uptime", service.optLong("uptime_seconds"))
            .put("backend", (service.opt(backend) as? String)?.takeIf { it == "tun" || it == "ebpf" })
        fun mode(key: String) = (service.opt(key) as? String)?.takeIf { it != "unknown" && label(it) }
        if (!stopped) result.put("active", mode("outbound_mode"))
        result.put("saved", mode("configured_outbound_mode"))
        val modes = service.optJSONArray("available_outbound_modes")?.strings().orEmpty().filter(::label)
        result.put("modes", JSONArray(modes))
        if (policy == null || policy.optLong("core_started_at_millis", -1) != id) return result
        // Stopped cores expose configured defaults, not live selections. Require explicit support.
        if (stopped) {
            if (id != 0L || policy.opt("live") != false || policy.opt("can_select_offline") != true) return result
        } else if (service.optString("state") != "ready" || id <= 0 || !policy.optBoolean("live")) return result
        val groups = JSONArray()
        for (source in policy.getJSONArray("groups").objects()) {
            if (stopped && source.optString("type") != "selector") continue
            val group = source.optString("tag")
            if (!label(group)) continue
            val items = JSONArray()
            for (item in source.getJSONArray("items").objects()) {
                val tag = item.optString("tag")
                if (!label(tag) || (stopped && (item.opt("type") as? String).isNullOrBlank())) continue
                val name = item.optString("display_name").takeIf(::label)
                items.put(JSONObject().put("tag", tag).put("name", name).put("delay", item.optInt("url_test_delay")))
            }
            val selected = source.optString(if (stopped) "configured_default" else "selected").takeIf(::label)
            val selectable = if (stopped) items.objects().any { it.optString("tag") == selected }
                else source.optBoolean("selectable")
            groups.put(JSONObject().put("tag", group).put("selectable", selectable)
                .put("selected", selected).put("items", items))
        }
        return result.put("groups", groups)
    }

    fun confirm(snapshot: JSONObject, operation: JSONObject) {
        val before = operation.getString("before")
        val after = operation.getString("after")
        val core = snapshot.getLong("core")
        require(before != after && core == operation.getLong("core"))
        require(if (core == 0L) snapshot.getString("status") == "STOPPED"
            else core > 0 && snapshot.getString("status") in setOf("IPV4_ONLY", "OTHER"))
        when (operation.getString("kind")) {
            "mode" -> {
                val available = snapshot.getJSONArray("modes").strings()
                require(snapshot.optString("saved") == before && before in available && after in available)
            }
            "group" -> {
                val group = snapshot.getJSONArray("groups").objects().single { it.getString("tag") == operation.getString("group") }
                val available = group.getJSONArray("items").objects().map { it.getString("tag") }
                require(group.getBoolean("selectable") && group.optString("selected") == before &&
                    before in available && after in available)
            }
            else -> error("unsupported")
        }
    }

    /** A saved rule can describe intent, never proof of the resolver used by a browser. */
    fun dns(config: JSONObject, inbound: JSONObject, mode: String, backend: String): JSONObject {
        val dns = config.getJSONObject("dns")
        val rules = dns.optJSONArray("rules")?.objects().orEmpty()
        val simple = rules.firstOrNull {
            it.opt("clash_mode") == mode && mode.isNotEmpty() &&
                it.keys().asSequence().all { key -> key in setOf("clash_mode", "action", "strategy", "server") } &&
                it.optString("action", "route") == "route"
        }
        val target = simple?.optString("server")?.takeIf { it.isNotEmpty() } ?: dns.optString("final")
        val strategy = simple?.optString("strategy")?.takeIf { it.isNotEmpty() } ?: dns.optString("strategy")
        val servers = dns.optJSONArray("servers")?.objects().orEmpty().associateBy { it.optString("tag") }
        val outbounds = config.optJSONArray("outbounds")?.objects().orEmpty().associateBy { it.optString("tag") }
        fun path(tag: String, visited: Set<String>): String {
            if (tag in visited) return "unknown"
            val server = servers[tag] ?: return "unknown"
            if (server.optString("type") == "group") {
                val members = server.optJSONArray("servers")?.strings().orEmpty()
                return members.map { path(it, visited + tag) }.distinct().singleOrNull() ?: "mixed"
            }
            val detour = server.optString("detour")
            if (detour.isBlank()) return "default"
            val outbound = outbounds[detour] ?: return "unknown"
            return when (outbound.optString("type")) {
                "direct" -> "direct"
                "selector", "urltest", "loadbalance" -> "group"
                else -> "detour"
            }
        }
        val input = when (backend) {
            "tun" -> inbound.optJSONObject("tun")
            "ebpf" -> inbound.optJSONObject("ebpf")?.optJSONObject("local")
            else -> null
        }
        return JSONObject().put("modeRule", simple != null)
            .put("strategy", strategy.takeIf { it in setOf("ipv4_only", "ipv6_only", "prefer_ipv4", "prefer_ipv6") })
            .put("path", path(target, emptySet()))
            .put("intercept", input?.optString("dns_mode")?.takeIf {
                it in setOf("hijack", "respect_policy", "native", "disabled", "off")
            })
    }
}
