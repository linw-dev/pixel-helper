package cn.lin.wificalling

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Private, bounded operation history. Recovery uses the inverse delta, never a complete proxy config. */
internal object NetworkJournal {
    private fun prefs(context: Context) = context.getSharedPreferences("network-journal", Context.MODE_PRIVATE)

    @Synchronized fun entries(context: Context) = JSONArray(prefs(context).getString("recent", "[]")).objects()

    @Synchronized fun add(context: Context, title: String, detail: String, undo: JSONObject? = null,
                          pending: Boolean = false): Long {
        val at = System.currentTimeMillis()
        val entry = JSONObject().put("at", at).put("title", title).put("detail", detail)
            .put("undo", undo).put("pending", pending)
        val rows = JSONArray(listOf(entry) + entries(context).take(39))
        val edit = prefs(context).edit().putString("recent", rows.toString())
        if (pending) check(edit.commit()) { "无法保存恢复记录，本次修改已停止。" } else edit.apply()
        return at
    }

    @Synchronized fun complete(context: Context, at: Long, text: String, skipped: Boolean = false) {
        val rows = entries(context)
        val entry = rows.firstOrNull { it.getLong("at") == at && it.optBoolean("pending") } ?: return
        entry.put("pending", false).put("result", text)
        if (skipped) entry.remove("undo")
        prefs(context).edit().putString("recent", JSONArray(rows).toString()).apply()
    }

    @Synchronized fun clear(context: Context) = prefs(context).edit().clear().apply()
}

internal fun Context.applyProxyChange(command: JSONObject, title: String, detail: String): JSONObject {
    val undo = JSONObject(command.toString())
    val kind = command.getString("kind")
    if (isAppChange(kind)) {
        if (kind == "list") undo.put("mode", alternateList(command.getString("mode")))
        else {
            val key = if (kind == "app") "add" else "enable"
            undo.put(key, !command.getBoolean(key))
        }
        undo.remove("revision")
    } else {
        undo.put("after", command.getString("before")).put("before", command.getString("after"))
        if (kind == "group") undo.put("offline", command.getLong("core") == 0L)
        undo.remove("core")
    }
    val id = NetworkJournal.add(this, title, detail, undo, pending = true)
    val result = try { proxyRequest(command) } catch (skipped: ProxySkipped) {
        NetworkJournal.complete(this, id, "先前选择已变化，未提交修改", skipped = true)
        throw skipped
    }
    val note = when {
        !result.optBoolean("verified") -> "请重新核对"
        result.optBoolean("responseLost") -> "响应异常，目标值已读回"
        result.optString("status") == "STOPPED" -> "已保存，代理未启动"
        command.optString("kind") == "mode" && result.optString("active") != command.getString("after") ->
            "已保存，实际模式不同"
        else -> "已读回"
    }
    NetworkJournal.complete(this, id, note)
    return result
}

internal fun MainActivity.renderJournal() {
    val events = NetworkJournal.entries(this)
    val top = card(0)
    toolSectionHeader(top, "网络操作记录", "清空") {
        android.app.AlertDialog.Builder(this).setTitle("清空网络记录？")
            .setMessage("将移除这里的记录和对应的撤销入口。当前设置、通话和基带备份都保持不变。")
            .setNegativeButton("取消", null).setPositiveButton("清空") { _, _ ->
                NetworkJournal.clear(this)
                render()
            }.show()
    }
    paragraph(top, "保留最近 40 条，含本机的策略组、节点名称或应用包名。撤销前会先读取现状，只还原选中的改动。")
    listRow(top, R.drawable.ic_history, "通话与无线电", "原值与恢复", this::openRecovery)
    if (events.isEmpty()) paragraph(top, "目前没有网络操作。", INK)
    page.addView(top)
    for (event in events) {
        val body = card()
        val undo = event.optJSONObject("undo")?.takeIf {
            it.optString("kind") != "wifi" || (WifiIpv6Mode.recorded(it.optString("before")) != null &&
                WifiIpv6Mode.recorded(it.optString("after")) != null)
        }
        val pending = event.optBoolean("pending")
        body.addView(text(displayTime(event.getLong("at"), true), 12, MUTED))
        if (undo == null) heading(body, event.getString("title"))
        else toolSectionHeader(body, event.getString("title"), "核对与撤销") { previewUndo(undo) }
        paragraph(body, event.getString("detail"), INK)
        if (pending) paragraph(body, "结果未确认，可能尚未执行或已经生效。请先核对。", WARN)
        else if (event.has("result")) paragraph(body, event.getString("result"))
        page.addView(body)
    }
}

private fun MainActivity.previewUndo(undo: JSONObject) {
    val kind = undo.getString("kind")
    if (kind == "wifi") {
        if (WifiIpv6Service.mode(this).name != undo.getString("before")) {
            showError("当前控制方式与记录不同，已保留现状。")
            return
        }
        confirmWifiMode(WifiIpv6Mode.recorded(undo.optString("after")) ?: return)
        return
    }
    val app = isAppChange(kind)
    runRead("核对当前设置…", {
        val current = proxyRequest(JSONObject().put("kind", if (app) "apps" else "read"))
        if (app) {
            val changed = when (kind) {
                "policy" -> current.getBoolean("enabled") != undo.getBoolean("enable")
                "list" -> true
                else -> {
                    val target = undo.optString("target", undo.getString("mode"))
                    (undo.getString("id") in current.appEntries(target)) != undo.getBoolean("add")
                }
            }
            check(current.getString("mode") == undo.getString("mode") && changed) { "当前应用设置与记录不同，已保留现状。" }
            undo.put("revision", current.getString("revision"))
        } else {
            // Older journal entries always referred to a running core.
            if (kind == "group") check(undo.optBoolean("offline") == (current.getLong("core") == 0L)) {
                "代理运行状态已变化，无法在运行时选择与离线默认值之间撤销。"
            }
            undo.put("core", current.getLong("core"))
            check(runCatching { ProxySnapshot.confirm(current, undo) }.isSuccess) { "当前模式或节点与记录不同，已保留现状。" }
        }
        current
    }, { current ->
        if (app) appPolicy = current else proxyState = current
        previewProxyChange(undo, true)
    })
}
