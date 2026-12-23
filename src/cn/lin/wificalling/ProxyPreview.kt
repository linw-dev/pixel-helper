package cn.lin.wificalling

import org.json.JSONObject

internal fun MainActivity.previewProxyChange(change: JSONObject, undo: Boolean = false) {
    val kind = change.getString("kind")
    val title = when (kind) {
        "mode" -> "基础模式"
        "group" -> "策略组 · ${change.getString("group")}"
        else -> "分应用名单"
    }
    val app = isAppChange(kind)
    val mode = change.optString("mode")
    val target = if (kind == "list") alternateList(mode) else change.optString("target", mode)
    val entries = if (app) appPolicy?.appEntries(target).orEmpty() else emptyList()
    val list = appListLabel(target)
    val enabled = appPolicy?.optBoolean("enabled") == true
    val detail = when (kind) {
        "list" -> "${appListLabel(mode)} → $list · ${entries.size} 项"
        "policy" -> {
            val action = if (change.getBoolean("enable")) "启用" else "停用"
            "$action$list · ${entries.size} 项"
        }
        "app" -> {
            val verb = if (change.getBoolean("add")) "加入" else "移出"
            "${change.getString("id")}  ·  $verb$list"
        }
        else -> "${change.getString("before")}  →  ${change.getString("after")}"
    }
    val body = column()
    heading(body, title)
    paragraph(body, detail, INK)
    when (kind) {
        "mode" -> paragraph(body, "修改 NetProxy 保存的基础模式，Wi-Fi 策略可能继续覆盖它。")
        "group" -> paragraph(body, "切换运行中策略组的成员，使用这个组的连接可能断开。")
        "policy", "list" -> {
            val enabling = if (kind == "list") enabled else change.getBoolean("enable")
            val whitelist = target == "whitelist"
            if (enabling && whitelist && entries.isEmpty()) {
                showHelp("代理名单为空", "请先添加需要代理的应用，再启用此名单。")
                return
            }
            val description = when {
                !enabling && kind == "list" -> "两份名单都将保留，切换后仍停用。"
                !enabling -> "停用后名单保留，所有应用回到原生入站策略。"
                whitelist -> "仅名单内应用由此策略接管，其余可能直连。"
                else -> "名单中的应用将绕过代理，可能暴露真实 IP。"
            }
            paragraph(body, description + "可能重载代理并短暂断网。", WARN)
            if (entries.isNotEmpty()) paragraph(body, entries.joinToString("\n"))
        }
        else -> {
            if (enabled && target == mode && mode == "whitelist" && !change.getBoolean("add") && entries.size == 1) {
                showHelp("这是代理名单的最后一项", "清空启用中的代理名单可能让所有应用直连。请先添加其他应用，或明确停用名单再移除。")
                return
            }
            paragraph(body, when {
                target != mode -> "仅保存备用名单的成员，当前仍选择${appListLabel(mode)}。"
                !enabled -> "名单已停用，本次仅保存成员。需另行开启名单才会生效。"
                else -> "修改可能重载代理并短暂断网。同 UID 的其他应用也可能受影响。绕过代理会改变出口和隐私保护。"
            })
        }
    }
    val wifi = WifiIpv6Service.mode(this)
    paragraph(body, if (wifi == WifiIpv6Mode.LINKED)
        "已开启 IPv6 联动，切换后会按实际出站模式核对网卡。"
    else "保留 Wi-Fi IPv6 的「${wifi.label}」设置。")
    if (SceneService.running) paragraph(body, "手动修改将暂停本次自动场景。", WARN)
    paragraph(body, "将先检查通话状态并保存撤销记录。需要直接 Root。", WARN)
    addButton(body, if (undo) "确认撤销" else "确认应用", true) {
        SceneService.pause()
        runTask("核对当前选择并应用…", {
            RootRunner(this).bridge("check-no-call")
            applyProxyChange(change, title, detail)
        }, { result ->
            if (app) appPolicy = result else proxyState = result
            if (WifiIpv6Service.mode(this) == WifiIpv6Mode.LINKED) WifiIpv6Service.refresh(this)
            val different = kind == "mode" && result.optString("active") != change.getString("after")
            val lost = result.optBoolean("responseLost")
            val message = when {
                different -> "基础模式已保存，实际出站为 ${result.optString("active", "未知")}，请核对网络策略。"
                lost -> "目标值已读回，接口响应异常，请核对实际使用情况。"
                else -> "$title 已读回，可在网络操作记录中撤销。"
            }
            message(message, different || lost)
        })
    }
    showPanel(if (undo) "撤销预览" else "切换预览", body)
}
