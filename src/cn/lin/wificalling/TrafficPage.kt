package cn.lin.wificalling

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.EditText
import org.json.JSONObject

internal fun MainActivity.showAppRoutes(body: android.widget.LinearLayout, policy: JSONObject,
                                        compared: TrafficData.Group? = null) {
    if (!policy.getBoolean("enabled")) {
        paragraph(body, "上次读取时分应用名单已停用，实际流量由其他网络规则决定。")
        return
    }
    val scope = AppListScope(policy)
    val helper = visibleApps.firstOrNull { it.apps.first().uid == applicationInfo.uid }?.apps
        ?: listOf(ClientApp(packageName, "Pixel 助手", applicationInfo.uid))
    val other = compared ?: visibleApps.firstOrNull { group -> group.apps.any { it.app == "com.android.chrome" } }
    val included = scope.includes(helper)
    val sameUid = other?.apps?.firstOrNull()?.uid == applicationInfo.uid
    val second = if (other == null || sameUid) null else scope.includes(other.apps)
    val differs = second != null && second != included
    val label = if (compared == null) "Chrome" else "此应用"
    fun route(yes: Boolean) = if (yes) "列入接管" else "可能直连"
    val comparison = buildString {
        append("${displayTime(policy.getLong("at"))} 的名单 · 助手${route(included)}")
        if (second != null) append("，$label${route(second)}")
        append("。")
        if (differs) append("两者分流不同，助手的体检不能代表$label。")
        else append("实际路径还取决于当前服务和其他路由规则。")
    }
    paragraph(body, comparison, if (differs || !included) WARN else MUTED)
}

internal fun MainActivity.renderTraffic() {
    val allowed = TrafficData.authorized(this)
    if (!allowed && traffic.loaded) traffic = TrafficData()
    val info = traffic
    val usage = card(0)
    toolSectionHeader(usage, "应用流量", "刷新") { loadTraffic(info.period, allowed) }
    usage.addView(segments(TrafficData.periods, info.period) { loadTraffic(it, allowed) })
    if (info.loaded) {
        val wifi = info.groups.sumOf { it.usage.wifi.total }
        val mobile = info.groups.sumOf { it.usage.mobile.total }
        value(usage, "Wi-Fi", sizeLabel(wifi))
        value(usage, "移动网络", sizeLabel(mobile))
        paragraph(usage, "截至 ${displayTime(info.at)} · 可见桌面应用按 UID 合计。系统统计有延迟，双卡移动流量合并显示。")
    } else {
        paragraph(usage, "仅查询当前用户有桌面入口的应用。读取流量需系统的使用情况访问权限。名单管理可以单独使用。")
        if (!allowed) clickableRow(usage, "使用情况访问权限", "系统设置") {
            val intent = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, Uri.parse("package:$packageName"))
            try { startActivity(intent) }
            catch (_: Exception) { openSystem(Settings.ACTION_USAGE_ACCESS_SETTINGS) }
        }
        addButton(usage, if (allowed) "读取应用和流量" else "仅查看应用列表", true) { loadTraffic(info.period, allowed) }
    }
    page.addView(usage)
    val policy = appPolicy
    val panel = card()
    toolSectionHeader(panel, "NetProxy 分应用", if (policy == null) "读取" else "刷新") { loadAppPolicy() }
    val selected = policy?.getString("mode")
    val viewing = info.viewing ?: selected
    val entries = if (policy != null && viewing != null) policy.appEntries(viewing).toSet() else emptySet()
    val enabled = policy?.optBoolean("enabled") == true
    if (policy == null || viewing == null || selected == null) {
        paragraph(panel, "通过直接 Root 读取两份名单。可以先编辑备用名单，切换前再预览。")
    } else {
        val name = appListLabel(viewing)
        val active = appListLabel(selected)
        value(panel, "当前策略", "$active · " + if (enabled) "已启用" else "已停用")
        if (enabled) showAppRoutes(panel, policy)
        val lists = listOf("blacklist", "whitelist")
        panel.addView(segments(lists.map { appListLabel(it) }, lists.indexOf(viewing)) {
            info.viewing = lists[it]
            info.limit = 20
            render()
        }, fill(5, 5))
        val hint = if (viewing == "whitelist") "名单内应用交给代理处理，其余应用可能直连。"
            else "名单内应用绕过代理，系统代发的 DNS 可能走其他路径。"
        paragraph(panel, if (selected == viewing) hint else "正在查看备用名单，编辑不会切换当前策略。切换后，$hint")
        clickableRow(panel, "查看 $name · ${entries.size} 项", displayTime(policy.getLong("at"))) {
            val body = column()
            paragraph(body, if (entries.isEmpty()) "名单为空。" else entries.joinToString("\n"), INK)
            showPanel(name, body)
        }
        if (selected == viewing) {
            clickableRow(panel, if (enabled) "停用名单" else "启用名单", "先预览") {
                previewProxyChange(JSONObject().put("kind", "policy").put("mode", selected)
                    .put("enable", !enabled).put("revision", policy.getString("revision")))
            }
        } else {
            clickableRow(panel, "切换到$name", "先预览") {
                previewProxyChange(JSONObject().put("kind", "list").put("mode", selected)
                    .put("revision", policy.getString("revision")))
            }
        }
        clickableRow(panel, "网络操作记录", "查看与撤销") { open(Screen.JOURNAL) }
    }
    page.addView(panel)
    if (info.groups.isEmpty()) return
    val list = card()
    val search = EditText(this).apply {
        inputStyle(this)
        hint = "搜索应用或包名"
        isSingleLine = true
        isSaveEnabled = false
        setText(info.search)
    }
    list.addView(search, fill(4, 8))
    val filters = column()
    list.addView(filters)
    val rows = column()
    list.addView(rows)
    page.addView(list)
    fun bindRows() {
        rows.removeAllViews()
        val matches = info.groups.filter { group ->
            group.apps.any { it.name.contains(info.search, true) || it.app.contains(info.search, true) } &&
                when (info.filter) {
                    1 -> group.usage.mobile.total > 0
                    2 -> group.apps.any { it.identity in entries }
                    else -> true
                }
        }
        if (matches.isEmpty()) paragraph(rows, "没有匹配的应用。")
        for (group in matches.take(info.limit)) {
            val labels = group.apps.joinToString("、") { it.name }
            val usageLabel = if (info.loaded) sizeLabel(group.usage.total) else ""
            val member = group.apps.any { it.identity in entries }
            val hint = when {
                !member -> usageLabel
                viewing != selected -> "备用名单"
                !enabled -> "已列入 · 未启用"
                else -> appListLabel(selected ?: "")
            }
            clickableRow(rows, labels, hint) { showAppTraffic(group, policy) }
        }
        if (matches.size > info.limit) addButton(rows, "显示更多 · 共 ${matches.size} 组", false) {
            info.limit += 20
            bindRows()
        }
    }
    fun bindFilters() {
        filters.removeAllViews()
        val types = listOf("全部", "用过移动流量", "名单内")
        filters.addView(segments(types, info.filter) { index ->
            if (index == 1 && !info.loaded) {
                message("请先授权并读取流量。", false)
                return@segments
            }
            if (index == 2 && policy == null) {
                loadAppPolicy(showMembers = true)
                return@segments
            }
            info.filter = index
            info.limit = 20
            bindFilters()
            bindRows()
        })
    }
    search.onTextChanged {
        info.search = it.trim()
        info.limit = 20
        bindRows()
    }
    bindFilters()
    bindRows()
}

private fun MainActivity.loadTraffic(period: Int, usage: Boolean) {
    runRead("读取本机应用${if (usage) "与流量" else ""}…", { TrafficData.read(this, period, usage) }, { updated ->
        updated.viewing = traffic.viewing
        updated.filter = traffic.filter
        updated.search = traffic.search
        traffic = updated
    })
}

private fun MainActivity.loadAppPolicy(showMembers: Boolean = false) {
    runRead("通过直接 Root 读取 NetProxy 名单…", {
        val policy = proxyRequest(JSONObject().put("kind", "apps"))
        val clients = if (traffic.groups.isEmpty()) TrafficData.read(this, traffic.period, false) else null
        policy to clients
    }, { (policy, clients) ->
        appPolicy = policy
        if (clients != null) traffic = clients
        if (showMembers) {
            traffic.filter = 2
            traffic.limit = 20
        }
    })
}

private fun MainActivity.showAppTraffic(group: TrafficData.Group, policy: JSONObject?) {
    val body = column()
    if (traffic.loaded) {
        heading(body, "${TrafficData.periods[traffic.period]} · UID ${group.apps.first().uid}")
        for ((type, data) in listOf("Wi-Fi" to group.usage.wifi, "移动网络" to group.usage.mobile)) {
            value(body, type, "↓ ${sizeLabel(data.download)}   ↑ ${sizeLabel(data.upload)}")
        }
    }
    if (policy != null) showAppRoutes(body, policy, group)
    if (group.apps.size > 1) paragraph(body, "这些应用共用同一 UID，流量不能分开统计，代理规则也可能影响整个组。", WARN)
    for (item in group.apps) {
        separator(body)
        heading(body, item.name)
        paragraph(body, item.app)
        if (policy != null) {
            val target = traffic.viewing ?: policy.getString("mode")
            val selected = item.identity in policy.appEntries(target)
            val list = appListLabel(target)
            val verb = if (selected) "移出" else "加入"
            addButton(body, "$verb$list", false) {
                previewProxyChange(JSONObject().put("kind", "app").put("mode", policy.getString("mode"))
                    .put("target", target).put("id", item.identity).put("add", !selected).put("revision", policy.getString("revision")))
            }
        }
        clickableRow(body, "后台数据与电池", "应用信息") {
            try { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${item.app}"))) }
            catch (_: Exception) { showHelp("未能打开", "请在系统设置中打开应用信息。") }
        }
    }
    if (policy == null) addButton(body, "读取 NetProxy 名单", false) { loadAppPolicy() }
    showPanel("应用网络", body)
}
