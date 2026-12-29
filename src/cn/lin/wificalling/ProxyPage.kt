package cn.lin.wificalling

import android.widget.EditText
import android.widget.LinearLayout
import org.json.JSONObject

internal fun MainActivity.launchClient(id: String) {
    val intent = packageManager.getLaunchIntentForPackage(id)
    if (intent == null || runCatching { startActivity(intent) }.isFailure) {
        detailPanel?.dismiss()
        showError("没有找到可打开的应用，请先确认已安装并启用。")
    }
}

internal fun MainActivity.renderProxy() {
    val top = card(0)
    val data = proxyState
    val stopped = data?.optString("status") == "STOPPED"
    toolSectionHeader(top, "NetProxy", "打开应用") { launchClient("com.fanjv.netproxy") }
    if (data == null) {
        paragraph(top, "通过直接 Root 读取模式、策略组和 DNS。代理停止时可编辑已保存的配置。节点名称只在手机上显示。")
        addButton(top, "读取当前状态", true, this::readProxy)
    } else {
        val status = NetProxyStatus.valueOf(data.getString("status"))
        val live = data.optString("active", status.label)
        val ready = status == NetProxyStatus.OTHER || status == NetProxyStatus.IPV4_ONLY
        val saved = data.optString("saved")
        val modes = data.getJSONArray("modes").strings()
        val tone = when { ready -> GREEN; stopped -> INK; else -> WARN }
        top.addView(bold(if (ready) live else status.label, 24, tone), fill(top = 3))
        val age = if (ready) "  ·  运行 ${data.optLong("uptime") / 60} 分钟" else ""
        paragraph(top, "读取于 ${displayTime(data.getLong("at"))}  ·  ${data.optString("backend", "后端未知")}$age")
        if (stopped) paragraph(top, "以下为已保存的设置。修改后下次启动代理时生效。")
        val core = data.getLong("core")
        if (((ready && core > 0) || (stopped && core == 0L)) && saved in modes && modes.size > 1) {
            clickableRow(top, "基础模式", saved) {
                chooseProxyLabel("基础模式", modes.map { it to it }, saved) {
                    previewProxyChange(JSONObject().put("kind", "mode").put("core", data.getLong("core"))
                        .put("before", saved).put("after", it))
                }
            }
        } else value(top, "基础模式", saved.ifEmpty { "未返回" })
        if (ready && live != saved && saved.isNotEmpty())
            paragraph(top, "实际生效的是「$live」。请核对 NetProxy 的 Wi-Fi 策略，当前网络可能覆盖基础模式。", WARN)
        val wifi = column()
        top.addView(wifi)
        bindWifi = {
            wifi.removeAllViews()
            val mode = WifiIpv6Service.mode(this)
            val ipv6 = if (WifiIpv6Service.changedAt >= data.getLong("at"))
                WifiIpv6Service.wifiEnabled else data.opt("wifiIpv6") as? Boolean
            val flag = when (ipv6) { true -> "开" ; false -> "关" ; null -> "未知" }
            clickableRow(wifi, "Wi-Fi IPv6", "${mode.label} · $flag") { open(Screen.IPV6) }
            if (status == NetProxyStatus.IPV4_ONLY && ipv6 == true)
                paragraph(wifi, "仅 IPv4 出站下网卡仍开启 IPv6，请核对手动设置。", WARN)
        }
        bindWifi?.invoke()
        addButton(top, "刷新本机状态", false, this::readProxy)
    }
    page.addView(top)
    if (data != null) {
        val list = data.optJSONArray("groups")?.objects().orEmpty()
        val body = card()
        heading(body, if (stopped) "默认策略组成员" else "策略组")
        if (list.isEmpty()) paragraph(body, if (stopped) "没有可离线配置的策略组。"
            else "未取得运行中的策略组，请确认服务已就绪后刷新。")
        for (group in list) {
            val tag = group.getString("tag")
            val selected = group.optString("selected")
            val items = group.getJSONArray("items").objects()
            val names = items.map { item ->
                val key = item.getString("tag")
                val ms = item.optInt("delay")
                key to (item.optString("name", key) + if (ms > 0) "  ·  $ms ms" else "")
            }
            val selectedName = names.firstOrNull { it.first == selected }?.second
            if (group.getBoolean("selectable") && selectedName != null) {
                clickableRow(body, tag, selectedName) {
                    chooseProxyLabel(tag, names, selected) { target ->
                        previewProxyChange(JSONObject().put("kind", "group").put("core", data.getLong("core"))
                            .put("group", tag).put("before", selected).put("after", target))
                    }
                }
            } else value(body, tag, selectedName ?: selected.ifBlank { "未返回" })
        }
        if (!stopped && list.isNotEmpty()) paragraph(body, "点可选组切换成员。延迟来自 NetProxy 上次测速，可能已过期。")
        page.addView(body)
        page.addView(proxyDnsCard(data.optJSONObject("dns")))
    }
    val related = card()
    listRow(related, R.drawable.ic_shield, "Google VPN 兜底", "自动切换") { open(Screen.VPN_FALLBACK) }
    val tail = when (data?.opt("tailnetConfigured")) {
        true -> "已有组网配置"
        false -> "未配置内置组网"
        else -> "组网与出口"
    }
    listRow(related, R.drawable.ic_shield, "Tailscale", tail) { open(Screen.TAIL) }
    listRow(related, R.drawable.ic_nav_apn, "应用网络", "流量与名单") { open(Screen.TRAFFIC) }
    listRow(related, R.drawable.ic_clock, "网络场景", "手动应用") { open(Screen.SCENES) }
    listRow(related, R.drawable.ic_network, "网络体检", "DNS 与 WebRTC") { open(Screen.HEALTH) }
    listRow(related, R.drawable.ic_pulse, "对比切换前后", "单次检查", this::showNetProxyCheck)
    listRow(related, R.drawable.ic_history, "网络操作记录", "核对与撤销") { open(Screen.JOURNAL) }
    listRow(related, R.drawable.ic_wifi, "Wi-Fi IPv6", "手动控制") { open(Screen.IPV6) }
    page.addView(related)
}

internal fun MainActivity.readProxy() {
    if (!busy && !connecting) proxyState = null
    runRead("读取本机出站和策略组…", { proxyRequest(JSONObject().put("kind", "read")) }, { data ->
        proxyState = data
        WifiIpv6Service.systemReading(this, data.opt("wifiIpv6") as? Boolean, data.optBoolean("wifiReadFailed"))
    })
}

internal fun MainActivity.proxyDnsCard(data: JSONObject?): LinearLayout {
    val panel = card()
    heading(panel, "DNS 设置")
    if (data == null) {
        paragraph(panel, "本机未提供可识别的 DNS 设置。")
        return panel
    }
    val intercept = when (data.optString("intercept")) {
        "hijack" -> "接管 53 端口"
        "respect_policy" -> "按入站策略接管"
        "off", "disabled" -> "未接管"
        "native" -> "原生模式"
        else -> "未知"
    }
    val route = when (data.optString("path")) {
        "direct" -> "指定直连"
        "group" -> "交给策略组"
        "detour" -> "指定出站"
        "mixed" -> "多种路径"
        "default" -> "未指定出站"
        else -> "无法判断"
    }
    value(panel, "本机入站", intercept, if (intercept == "未接管") WARN else INK)
    value(panel, if (data.optBoolean("modeRule")) "模式 DNS 规则" else "兜底 DNS", route)
    value(panel, "解析偏好", when (data.optString("strategy")) {
        "ipv4_only" -> "仅 IPv4"
        "ipv6_only" -> "仅 IPv6"
        "prefer_ipv4" -> "优先 IPv4"
        "prefer_ipv6" -> "优先 IPv6"
        else -> "未指定或未知"
    })
    paragraph(panel, "按已保存的简单模式规则或兜底配置分析。更早的规则、私人 DNS 和浏览器加密 DNS 可能改变实际路径。")
    return panel
}

/** Filter in memory and keep large subscriptions out of the view tree. */
internal fun MainActivity.chooseProxyLabel(title: String, items: List<Pair<String, String>>, selected: String,
                                           choose: (String) -> Unit) {
    val panel = column()
    val search = EditText(this).apply {
        inputStyle(this)
        hint = "搜索名称或标签"
        isSingleLine = true
        isSaveEnabled = false
    }
    if (items.size > 6) panel.addView(search, fill(6, 6))
    val matches = column()
    panel.addView(matches)
    fun update(query: String, limit: Int = 30) {
        matches.removeAllViews()
        val result = items.filter { it.first.contains(query, true) || it.second.contains(query, true) }
        if (result.isEmpty()) paragraph(matches, "没有匹配的项目。")
        for ((key, label) in result.take(limit)) {
            if (key == selected) value(matches, "当前", label, GREEN)
            else clickableRow(matches, label, "") { choose(key) }
        }
        if (result.size > limit) addButton(matches, "再显示 ${minOf(result.size - limit, 30)} 项", false) {
            update(query, limit + 30)
        }
    }
    search.onTextChanged { update(it.trim()) }
    update("")
    showPanel(title, panel)
}
