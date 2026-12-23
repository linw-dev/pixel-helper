package cn.lin.wificalling

import org.json.JSONObject
import java.util.Locale

internal data class SceneContext(val transport: String, val ssid: String?, val roaming: Boolean?, val minute: Int)

internal data class SceneRule(
    val name: String,
    val trigger: String = "manual",
    val ssid: String = "",
    val roaming: Boolean = false,
    val start: Int = 0,
    val end: Int = 0,
    val mode: String = "",
    val group: String = "",
    val member: String = ""
) {
    val automatic get() = trigger != "manual"
    val targets get() = buildMap {
        if (mode.isNotEmpty()) put("", mode)
        if (group.isNotEmpty() && member.isNotEmpty()) put(group, member)
    }
    val summary get() = buildList {
        add(triggers.getValue(trigger))
        if (ssid.isNotEmpty()) add("指定网络")
        if (roaming) add("漫游时")
        if (start != end) add("${time(start)}–${time(end)}")
    }.joinToString(" · ")
    val effect get() = targets.map { (key, value) -> if (key.isEmpty()) value else "$key → $value" }.joinToString("  /  ")

    fun matches(state: SceneContext): Boolean {
        if (!automatic || trigger != "any" && state.transport != trigger) return false
        if (ssid.isNotEmpty() && state.ssid != ssid || roaming && state.roaming != true) return false
        return when {
            start < end -> state.minute in start until end
            start > end -> state.minute >= start || state.minute < end
            else -> true
        }
    }

    fun json() = JSONObject().put("name", name).put("trigger", trigger).put("ssid", ssid).put("roaming", roaming)
        .put("start", start).put("end", end).put("mode", mode).put("group", group).put("member", member)

    companion object {
        val triggers = linkedMapOf("manual" to "仅手动", "wifi" to "Wi-Fi", "mobile" to "移动网络",
            "vpn" to "VPN", "any" to "任意网络")

        fun parse(source: JSONObject) = SceneRule(source.getString("name"), source.getString("trigger"),
            source.getString("ssid"), source.getBoolean("roaming"), source.getInt("start"), source.getInt("end"),
            source.getString("mode"), source.getString("group"), source.getString("member"))

        fun time(minutes: Int) = String.format(Locale.ROOT, "%02d:%02d", minutes / 60, minutes % 60)
    }
}

internal data class ProxyDelta(val group: String, val before: String, val after: String) {
    val title get() = group.ifEmpty { "基础模式" }
    val detail get() = "$before → $after"
    fun command(core: Long) = JSONObject().put("kind", if (group.isEmpty()) "mode" else "group")
        .put("group", group).put("core", core).put("before", before).put("after", after)
    fun reversed() = ProxyDelta(group, after, before)
}

/** A rule releases fields it no longer owns. An external selection always wins. */
internal class SceneOwnership {
    private val baseline = mutableMapOf<String, String>()
    private var expected: Map<String, String> = emptyMap()

    fun plan(current: Map<String, String>, desired: Map<String, String>): List<ProxyDelta> {
        check(expected.all { (key, value) -> current[key] == value }) { "检测到手动或外部修改，已保留现状并暂停场景。" }
        val changes = mutableListOf<ProxyDelta>()
        for (key in (expected.keys + desired.keys).sortedBy { it.isEmpty() }) {
            val before = checkNotNull(current[key]) { "找不到可恢复的模式或策略组。" }
            val target = desired[key] ?: baseline.getValue(key)
            if (target != before) changes.add(ProxyDelta(key, before, target))
        }
        return changes
    }

    fun accepted(current: Map<String, String>, desired: Map<String, String>) {
        baseline.keys.retainAll(desired.keys)
        desired.keys.forEach { key -> baseline.putIfAbsent(key, current.getValue(key)) }
        expected = desired
    }
}

internal fun JSONObject.selections(): Map<String, String> = buildMap {
    optString("saved").takeIf { it.isNotEmpty() }?.let { put("", it) }
    for (group in optJSONArray("groups")?.objects().orEmpty()) {
        if (group.optBoolean("selectable") && group.has("selected"))
            put(group.getString("tag"), group.getString("selected"))
    }
}
