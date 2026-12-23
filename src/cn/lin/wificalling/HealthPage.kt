package cn.lin.wificalling

import android.net.ConnectivityManager
import android.view.WindowManager

internal class HealthState {
    var current: HealthReport? = null
    var previous: HealthReport? = null
    var details: Map<String, String> = emptyMap()
    var probe: HealthProbe? = null
    var showingAddresses = false
}

internal fun MainActivity.leaveHealth() {
    health.probe?.close()
    health.probe = null
    health.details = emptyMap()
    if (health.showingAddresses) detailPanel?.dismiss()
    health.showingAddresses = false
}

internal fun MainActivity.renderHealth() {
    val top = card(0)
    val title = row()
    title.addView(symbol(R.drawable.ic_pulse))
    val name = bold("", 19)
    title.addView(name, flex(start = 10))
    top.addView(title)
    val state = paragraph(top, "")
    val dns = value(top, "私人 DNS", "")
    val route = value(top, "默认路由", "")
    val ipv6 = paragraph(top, "")
    bindNetwork = { current ->
        name.text = "${current.transport.label} · ${current.connection.label}"
        state.text = current.connection.explanation
        dns.text = current.link?.dnsLabel ?: "未知"
        route.text = current.link?.routeLabel ?: "未知"
        ipv6.text = current.privacyHint
        ipv6.setTextColor(if (current.visibleV6) WARN else MUTED)
    }
    bindNetwork?.invoke(network.state)
    val running = health.probe != null
    if (running) {
        paragraph(top, "正在检测，最多等待 12 秒。离开页面会停止检测。", GREEN)
        addButton(top, "停止检测", false) {
            leaveHealth()
            render()
            message("已停止，本次结果未保留。", false)
        }
    } else {
        addButton(top, "选择联网检测项目", true, this::confirmProbe)
        addButton(top, "WebRTC 本机检查", false) {
            val info = column()
            paragraph(info, "只让系统 WebView 收集本机 ICE 候选。不配置 STUN 服务器，不访问 Google 或公网 IP 查询服务。")
            paragraph(info, "系统可能在局域网内使用 mDNS 隐藏地址。结果仅说明此 WebView 能看到什么，无法代替 Chrome 或真实出口测试。")
            addButton(info, "仅检查一次本机候选", true) { runHealthCheck(false, RtcCheck.LOCAL) }
            showPanel("WebRTC 本机检查", info)
        }
        paragraph(top, "联网检测每次需要确认。报告不含 IP 地址。")
    }
    page.addView(top)
    val report = health.current
    if (report != null) {
        val panel = card()
        val baseline = health.previous
        toolSectionHeader(panel, "上次体检 · ${displayTime(report.at)}", "预览报告") {
            reportPreview(report.summary(baseline), "网络体检摘要", "pixel-helper-health-")
        }
        paragraph(panel, report.network, INK)
        if (baseline != null) paragraph(panel, "对照 ${displayTime(baseline.at)} 的同名项目，时间和地址不参与比较。")
        for (row in report.rows) {
            val old = baseline?.rows?.firstOrNull { it.key == row.key }?.value
            value(panel, row.key, row.value, if (row.attention) WARN else INK)
            if (old != null && old != row.value) paragraph(panel, "基准为「$old」", SKY)
            if (row.explanation.isNotEmpty()) paragraph(panel, row.explanation)
        }
        if (health.details.isNotEmpty()) clickableRow(panel, "查看本次地址", "仅当前页可见") {
            val info = column()
            paragraph(info, "地址可能识别你的网络。离开此页或进入后台后清除，报告中始终省略。")
            for ((key, address) in health.details) value(info, key, address)
            showPanel("本次地址", info) { health.showingAddresses = false }
            health.showingAddresses = true
            detailPanel?.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        if (!running) {
            addButton(panel, if (baseline == null) "设为对照基准" else "清除对照基准", false) {
                health.previous = if (baseline == null) report else null
                render()
            }
            clickableRow(panel, "清除体检结果", "本次会话") {
                health.current = null
                health.previous = null
                health.details = emptyMap()
                render()
            }
        }
        page.addView(panel)
    }
    val tools = card()
    heading(tools, "继续排查")
    listRow(tools, R.drawable.ic_tune, "NetProxy 控制", "模式、节点与 DNS") { open(Screen.PROXY) }
    listRow(tools, R.drawable.ic_nav_apn, "应用网络", "核对分应用名单") { open(Screen.TRAFFIC) }
    listRow(tools, R.drawable.ic_wifi, "Wi-Fi IPv6", "联动与手动") { open(Screen.IPV6) }
    listRow(tools, R.drawable.ic_shield, "核对浏览器候选", "粘贴 IPv6", this::showAddressCheck)
    listRow(tools, R.drawable.ic_network, "连接前后对比", "离线检查") { open(Screen.CHECK) }
    page.addView(tools)
}

private fun MainActivity.confirmProbe() {
    val body = column()
    val connectivity = toggle(body, "Google 连通性与 DNS", true)
    paragraph(body, "查询 www.google.com 的 A、AAAA 和 whoami.akamai.net 的 A，访问 Google 的 generate_204。Akamai 可看到递归解析器地址。")
    val privacy = toggle(body, "出口与 WebRTC 对比", false)
    paragraph(body, "访问 api.ipify.org 和 api6.ipify.org 获取出口。使用本机 WebView 收集 ICE 候选，向 stun.l.google.com 发起 STUN 请求。无需摄像头和麦克风。")
    paragraph(body, "所选服务会看到对应路径的来源 IP，未走代理时可能是真实公网地址。WebView 与 Chrome 的权限及分流可能不同。", WARN)
    appPolicy?.let { showAppRoutes(body, it) }
    clickableRow(body, "先核对 NetProxy 分应用", "不发起检测") { open(Screen.TRAFFIC) }
    val run = button("同意并检测一次", true) {
        runHealthCheck(connectivity.isChecked, if (privacy.isChecked) RtcCheck.WITH_STUN else RtcCheck.SKIP)
    }
    connectivity.setOnCheckedChangeListener { _, _ -> run.isEnabled = connectivity.isChecked || privacy.isChecked }
    privacy.setOnCheckedChangeListener { _, _ -> run.isEnabled = connectivity.isChecked || privacy.isChecked }
    addFull(body, run)
    showPanel("一次性联网检测", body)
}

private fun MainActivity.runHealthCheck(connectivity: Boolean, rtc: RtcCheck) {
    detailPanel?.dismiss()
    val active = getSystemService(ConnectivityManager::class.java).activeNetwork
    if (active == null) {
        showError("当前没有默认网络，连接后再试。")
        return
    }
    val observed = network.state
    health.details = emptyMap()
    val label = "${observed.transport.label} · ${observed.link?.routeLabel ?: "路由未知"} · ${WifiIpv6Service.mode(this).label}"
    val probe = HealthProbe(this, active, connectivity, rtc) { results, details ->
        health.probe = null
        if (results == null) showError("检测期间网络已切换，本次结果已丢弃。")
        else {
            health.current = HealthReport(System.currentTimeMillis(), label, results)
            health.details = details
        }
        render()
    }
    health.probe = probe
    render()
    probe.start()
}
