package cn.lin.wificalling

import org.json.JSONObject

internal data class SceneRule(
    val name: String,
    // Retain legacy conditions for round-tripping saved scenes and private archives only.
    val trigger: String = "manual",
    val ssid: String = "",
    val roaming: Boolean = false,
    val start: Int = 0,
    val end: Int = 0,
    val mode: String = "",
    val group: String = "",
    val member: String = ""
) {
    val targets get() = buildMap {
        // Apply a group selection before changing the base mode, which can reload the core.
        if (group.isNotEmpty() && member.isNotEmpty()) put(group, member)
        if (mode.isNotEmpty()) put("", mode)
    }
    val summary get() = if (trigger == "manual") "仅手动" else "仅手动 · 旧触发条件已停用"
    val effect get() = targets.map { (key, value) -> if (key.isEmpty()) value else "$key → $value" }.joinToString("  /  ")

    fun plan(current: Map<String, String>): List<ProxyDelta> = targets.mapNotNull { (key, target) ->
        val before = checkNotNull(current[key]) { "无法确认基础模式或策略组，请先在 NetProxy 控制中核对可用选项。" }
        if (target == before) null else ProxyDelta(key, before, target)
    }

    fun json() = JSONObject().put("name", name).put("trigger", trigger).put("ssid", ssid).put("roaming", roaming)
        .put("start", start).put("end", end).put("mode", mode).put("group", group).put("member", member)

    companion object {
        val triggers = setOf("manual", "wifi", "mobile", "vpn", "any")

        fun parse(source: JSONObject) = SceneRule(source.getString("name"), source.getString("trigger"),
            source.getString("ssid"), source.getBoolean("roaming"), source.getInt("start"), source.getInt("end"),
            source.getString("mode"), source.getString("group"), source.getString("member"))
    }
}

internal data class ProxyDelta(val group: String, val before: String, val after: String) {
    val title get() = group.ifEmpty { "基础模式" }
    val detail get() = "$before → $after"
    fun command(core: Long) = JSONObject().put("kind", if (group.isEmpty()) "mode" else "group")
        .put("group", group).put("core", core).put("before", before).put("after", after)
    fun reversed() = ProxyDelta(group, after, before)
}

internal fun JSONObject.selections(): Map<String, String> = buildMap {
    optString("saved").takeIf { it.isNotEmpty() }?.let { put("", it) }
    for (group in optJSONArray("groups")?.objects().orEmpty()) {
        if (group.optBoolean("selectable") && group.has("selected"))
            put(group.getString("tag"), group.getString("selected"))
    }
}
