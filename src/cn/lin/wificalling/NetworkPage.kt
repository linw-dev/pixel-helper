package cn.lin.wificalling

import android.provider.Settings
import android.view.View
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal fun MainActivity.renderNetwork() {
    val hero = NetworkCard(this)
    page.addView(hero.view)

    val privacy = card()
    toolSectionHeader(privacy, "IPv6 地址", "WebRTC 说明", this::explainWebRtc)
    val wifi = value(privacy, "Wi-Fi · wlan0", "")
    val mobile = value(privacy, "移动网络", "")
    val hint = paragraph(privacy, "")
    listRow(privacy, R.drawable.ic_pulse, "核对 WebRTC 地址", "本机匹配", this::showAddressCheck)
    listRow(privacy, R.drawable.ic_shield, "Wi-Fi IPv6", "查看控制方式") { open(Screen.IPV6) }
    page.addView(privacy)

    val details = card()
    val head = row()
    head.addView(bold("连接状态").apply { isAccessibilityHeading = true }, flex())
    val recent = toolAction("", this::showNetworkChanges)
    head.addView(recent)
    details.addView(head)
    val status = paragraph(details, "")
    val metered = value(details, "流量计费", "")
    val mtu = value(details, "接口 MTU", "")
    val routes = value(details, "默认路由", "")
    val translation = paragraph(details, "系统提供了 NAT64 前缀。此网络可能通过 IPv6 访问 IPv4 服务，关闭 IPv6 前请确认有其他可用连接。", WARN)
    listRow(details, R.drawable.ic_clock, "长期采集", "记录网络切换与验证") { open(Screen.WATCH) }
    page.addView(details)

    val resolver = card()
    heading(resolver, "默认网络的 DNS")
    val dns = value(resolver, "服务器数量", "")
    val encryption = value(resolver, "私人 DNS", "")
    paragraph(resolver, "这些是 Android 的解析设置。NetProxy 或浏览器可能单独处理 DNS，无法据此确认实际解析出口。")
    page.addView(resolver)

    val system = card()
    listRow(system, R.drawable.ic_pulse, "连接检查", "切换前后对比") { open(Screen.CHECK) }
    listRow(system, R.drawable.ic_pulse, "网络体检", "Google、DNS 与 ICE") { open(Screen.HEALTH) }
    listRow(system, R.drawable.ic_shield, "Tailscale 出口", "VPN 与节点") { open(Screen.TAIL) }
    listRow(system, R.drawable.ic_nav_apn, "应用网络", "流量与策略") { open(Screen.TRAFFIC) }
    listRow(system, R.drawable.ic_wifi, "系统 Wi-Fi 设置", "") { openSystem(Settings.ACTION_WIFI_SETTINGS) }
    listRow(system, R.drawable.ic_settings, "网络和互联网", "系统设置") { openSystem(Settings.ACTION_WIRELESS_SETTINGS) }
    page.addView(system)

    fun bindAddress(label: TextView, scope: Ipv6Scope?) {
        label.text = scope?.label ?: "系统未提供"
        label.setTextColor(when (scope) {
            Ipv6Scope.GLOBAL -> WARN
            null -> MUTED
            else -> INK
        })
    }
    bindNetwork = { state ->
        hero.bind(state)
        val link = state.link
        bindAddress(wifi, state.wifi)
        bindAddress(mobile, state.mobile)
        hint.text = state.privacyHint
        hint.setTextColor(if (state.visibleV6) WARN else INK)
        recent.text = "最近变化 · ${network.changes.size}"
        status.text = state.connection.explanation
        status.setTextColor(if (state.connection == Connection.VALID) MUTED else WARN)
        metered.text = state.meteredLabel
        mtu.text = link?.mtu?.takeIf { it > 0 }?.let { "$it 字节" } ?: "未提供"
        routes.text = link?.routeLabel ?: "未提供"
        translation.visibility = if (link?.nat64 == true) View.VISIBLE else View.GONE
        dns.text = link?.let { "IPv4 × ${it.dns4}   IPv6 × ${it.dns6}" } ?: "未提供"
        encryption.text = link?.dnsLabel ?: "未提供"
        encryption.setTextColor(if (link?.strictDns == true && !link.privateDns) WARN else INK)
    }
    bindNetwork?.invoke(network.state)
}

private fun MainActivity.explainWebRtc() {
    val body = column()
    heading(body, "全局地址意味着什么")
    paragraph(body, "浏览器建立 WebRTC 连接时，可能使用默认网络之外的地址。即便 VPN 没有 IPv6，Wi-Fi 或移动网络也可能有。地址存在本身不能证明网页已经获取了它。")
    heading(body, "如何排查")
    paragraph(body, "先看 wlan0，再看移动网络。切换代理或 Wi-Fi 后，等系统更新地址，再到「最近变化」对比。仅 IPv4 的代理解析策略不会移除网卡的 IPv6。")
    paragraph(body, "如果要确认实际暴露的地址，请在目标浏览器里检查 WebRTC 候选。外部检测网站可能收到你的地址，请自行决定是否访问。")
    heading(body, "读取范围")
    paragraph(body, "助手只查看 Android 提供的接口信息，忽略链路本地地址。移动网络汇总可见的蜂窝连接。「系统未提供」表示无法判断。不会主动连接检测网站。")
    showPanel("WebRTC 与 IPv6", body)
}

private fun MainActivity.showNetworkChanges() {
    val body = column()
    paragraph(body, "仅记录应用在前台看到的最近 12 次状态，按时间倒序排列。回到前台时只比较当时的状态。记录留在内存中，不含 IP 地址、Wi-Fi 名称或 DNS 主机名。")
    if (network.changes.isEmpty()) {
        paragraph(body, "暂无记录，网络状态变化后再来看看。", INK)
    } else {
        val clock = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
        for ((time, state) in network.changes.asReversed()) {
            separator(body)
            val title = row()
            title.addView(bold(state.transport.label), flex())
            title.addView(mono(clock.format(Date(time)), 13, MUTED))
            body.addView(title, fill(top = 6))
            paragraph(body, "${state.connection.label} · ${state.meteredLabel}", INK)
            paragraph(body, "Wi-Fi  ${state.wifi?.label ?: "未知"}    移动  ${state.mobile?.label ?: "未知"}",
                if (state.visibleV6) WARN else MUTED)
            state.link?.let {
                paragraph(body, "默认 IPv6  ${it.ipv6.label}  ·  路由  ${it.routeLabel}")
                paragraph(body, "私人 DNS  ${it.dnsLabel}  ·  DNS ${it.dns4 + it.dns6} 个")
            }
        }
        addButton(body, "清空变化记录", false) {
            network.changes.clear()
            detailPanel?.dismiss()
            bindNetwork?.invoke(network.state)
        }
    }
    showPanel("网络变化", body)
}
