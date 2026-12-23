package cn.lin.wificalling

import android.view.View
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** A before/after view over the same passive observations as the dashboard. */
internal fun MainActivity.renderConnectionCheck() {
    val compare = card(top = 0)
    val header = row()
    val title = bold("切换前后对比").apply { isAccessibilityHeading = true }
    header.addView(title, flex())
    val clear = toolAction("清除") {
        connectionMark = null
        bindNetwork?.invoke(network.state)
    }
    header.addView(clear)
    compare.addView(header)
    val notice = paragraph(compare, "")
    val changes = column()
    compare.addView(changes)
    val mark = button("记下当前状态", true) {
        connectionMark = connectionPoint()
        bindNetwork?.invoke(network.state)
    }
    val export = button("预览摘要", false) { previewConnection(connectionPoint()) }
    val actions = row()
    actions.addView(mark, flex())
    actions.addView(export, flex(start = 8))
    compare.addView(actions, fill(top = 8))
    page.addView(compare)

    val connection = card()
    toolSectionHeader(connection, "默认网络", "网络详情") { open(Screen.NETWORK) }
    val current = bold("", 21)
    connection.addView(current, fill(top = 2, bottom = 6))
    val explain = paragraph(connection, "")
    val route = value(connection, "默认路由", "")
    val dns = value(connection, "私人 DNS", "")
    listRow(connection, R.drawable.ic_pulse, "网络体检", "Google 与 DNS") { open(Screen.HEALTH) }
    listRow(connection, R.drawable.ic_shield, "NetProxy 检查", "出站与网卡", this::showNetProxyCheck)
    page.addView(connection)

    val addresses = card()
    toolSectionHeader(addresses, "IPv6 与 WebRTC", "Wi-Fi 控制") { open(Screen.IPV6) }
    val wifi = value(addresses, "Wi-Fi", "")
    val mobile = value(addresses, "移动网络", "")
    val exposure = paragraph(addresses, "")
    listRow(addresses, R.drawable.ic_shield, "核对 WebRTC 地址", "本机匹配", this::showAddressCheck)
    page.addView(addresses)

    val service = column()
    page.addView(service)
    val tips = card()
    paragraph(tips, "网络状态随系统更新。通话和网卡开关来自最近一次读取，切换后请刷新。这里只看本机状态，不能确认浏览器或 DNS 的实际出口。")
    page.addView(tips)

    fun bind(state: NetworkStatus) {
        val old = connectionMark
        val waiting = state.transport == Transport.PENDING || connecting || WifiIpv6Service.reading.checking
        mark.isEnabled = !waiting && !busy
        export.isEnabled = !waiting && !busy
        title.text = if (old == null) "切换前后对比" else "对比 ${old.at}"
        clear.visibility = if (old != null) View.VISIBLE else View.GONE
        mark.visibility = if (old == null) View.VISIBLE else View.GONE
        changes.removeAllViews()
        when {
            old == null -> notice.text = "先记下状态，再切换 Wi-Fi 或代理。回来后会列出变化，仅本次使用。"
            waiting -> notice.text = "正在等待最新状态…"
            else -> {
                val diff = connectionPoint().changesSince(old)
                notice.text = if (diff.isEmpty()) "已记录的项目暂无变化。" else "有 ${diff.size} 项变化或提示"
                for (line in diff) paragraph(changes, line, INK)
                if (old.proxy != null) paragraph(changes, "基准包含 NetProxy 状态。点下方「NetProxy 检查」可对比出站模式。")
            }
        }
        val link = state.link
        current.text = "${state.transport.label} · ${state.connection.label}"
        current.setTextColor(when (state.connection) {
            Connection.VALID -> GREEN
            Connection.PENDING -> MUTED
            else -> WARN
        })
        explain.text = when {
            state.connection != Connection.VALID -> state.connection.explanation
            link?.strictDns == true && !link.privateDns -> "指定的私人 DNS 尚未生效，请核对系统设置。"
            link?.nat64 == true -> "检测到 NAT64。关闭 IPv6 可能同时影响 IPv4 服务。"
            else -> state.connection.explanation
        }
        route.text = link?.routeLabel ?: "未提供"
        dns.text = link?.dnsLabel ?: "未提供"
        dns.setTextColor(if (link?.strictDns == true && !link.privateDns) WARN else INK)
        wifi.text = state.wifi?.label ?: "未提供"
        mobile.text = state.mobile?.label ?: "未提供"
        wifi.setTextColor(if (state.wifi == Ipv6Scope.GLOBAL) WARN else INK)
        mobile.setTextColor(if (state.mobile == Ipv6Scope.GLOBAL) WARN else INK)
        val reading = WifiIpv6Service.reading
        exposure.text = when {
            reading.warning -> "${reading.text}\n${state.privacyHint}"
            state.wifi == Ipv6Scope.GLOBAL && state.mobile == Ipv6Scope.GLOBAL ->
                "两个接口都有全局 IPv6。关闭 Wi-Fi IPv6 后，浏览器仍可能使用移动网络地址。"
            else -> state.privacyHint
        }
        exposure.setTextColor(if (reading.warning || state.visibleV6) WARN else MUTED)
    }
    bindServices = {
        service.removeAllViews()
        if (rootReady && subscriptions.length() > 0) renderSims(service, refresh = true)
        else addConnectionPrompt(service)
        bind(network.state)
    }
    bindNetwork = ::bind
    bindWifi = { bind(network.state) }
    bindServices?.invoke()
}

internal fun MainActivity.previewConnection(point: ConnectionPoint) {
    reportPreview(point.report(connectionMark), "本机检查摘要", "pixel-helper-network-")
}

internal fun MainActivity.connectionPoint(
    proxy: NetProxyStatus? = null,
    flag: Boolean? = WifiIpv6Service.wifiEnabled
): ConnectionPoint {
    val calls = if (!rootReady) null else List(subscriptions.length()) { VoicePoint(subscriptions.getJSONObject(it)) }
    val clock = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
    val at = clock.format(Date())
    val flagAt = when {
        flag == null -> null
        proxy != null -> at
        WifiIpv6Service.changedAt > 0 -> clock.format(Date(WifiIpv6Service.changedAt))
        else -> null
    }
    return ConnectionPoint(at, network.state, WifiIpv6Service.mode(this), flag, flagAt, calls,
        configReadTime.takeIf { it.isNotEmpty() }, proxy)
}
