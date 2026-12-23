package cn.lin.wificalling

import org.json.JSONObject

/** Only keep comparison fields from this session. No endpoint, network name or SIM name. */
internal class ConnectionPoint(
    val at: String,
    private val network: NetworkStatus,
    private val control: WifiIpv6Mode,
    private val flag: Boolean?,
    private val flagAt: String?,
    private val calls: List<VoicePoint>?,
    private val callsAt: String?,
    val proxy: NetProxyStatus?
) {
    fun changesSince(old: ConnectionPoint): List<String> = buildList {
        fun compare(name: String, from: String?, to: String?) {
            if (from != to) add("$name  ·  ${from ?: "未知"} → ${to ?: "未知"}")
        }
        val before = old.network
        compare("默认网络", before.transport.label, network.transport.label)
        compare("连接", before.connection.label, network.connection.label)
        compare("计费", before.meteredLabel, network.meteredLabel)
        compare("IPv4", before.ipv4Label, network.ipv4Label)
        compare("IPv6", before.ipv6Label, network.ipv6Label)
        compare("默认路由", before.link?.routeLabel, network.link?.routeLabel)
        compare("NAT64 前缀", before.link?.nat64.word("有", "无"), network.link?.nat64.word("有", "无"))
        compare("MTU", before.link?.mtuLabel, network.link?.mtuLabel)
        compare("私人 DNS", before.link?.dnsLabel, network.link?.dnsLabel)
        compare("DNS 数量", before.link?.dnsCount, network.link?.dnsCount)
        compare("Wi-Fi IPv6", before.wifi?.label, network.wifi?.label)
        compare("移动 IPv6", before.mobile?.label, network.mobile?.label)
        if (old.proxy != null && proxy != null) compare("NetProxy", old.proxy.label, proxy.label)
        compare("Wi-Fi 控制", old.control.label, control.label)
        compare("网卡 IPv6", old.flag.word("开启", "关闭"), flag.word("开启", "关闭"))

        if (old.calls == null || calls == null) {
            if (old.calls != calls) add("通话数据不全，未对比 SIM")
            return@buildList
        }
        // Matching by slot alone could misreport replacing a SIM as a change in registration.
        if (calls.map { it.key }.toSet() != old.calls.map { it.key }.toSet())
            add("SIM 或运营商已变化，只对比两次一致的卡")
        for (current in calls) {
            val previous = old.calls.find { it.key == current.key } ?: continue
            val name = "SIM ${current.slot}"
            compare("$name 通话开关", previous.enabled, current.enabled)
            compare("$name IMS", previous.ims, current.ims)
            if (previous.path != null && current.path != null)
                compare("$name IMS 注册路径", previous.path, current.path)
            compare("$name WLAN 语音", previous.voice, current.voice)
            compare("$name 跨卡语音", previous.cross, current.cross)
        }
    }

    /** Export only fixed labels and measurements. Never serialize a SIM key, JSONObject or a LinkProperties. */
    fun report(old: ConnectionPoint?): String = buildString {
        appendLine("Pixel 助手 4 · 本机连接检查")
        if (old != null) {
            appendLine("切换前 ${old.at} → 本次 $at")
            val changes = changesSince(old)
            if (changes.isEmpty()) appendLine("可对比的项目暂无变化。")
            else for (line in changes) appendLine("• $line")
            if ((old.proxy != null) != (proxy != null)) appendLine("仅一侧检查了 NetProxy，未对比出站模式。")
            appendLine()
        }
        appendLine("本次状态 · $at")
        appendLine("默认网络  ${network.transport.label} · ${network.connection.label} · ${network.meteredLabel}")
        val link = network.link
        if (link == null) appendLine("Android 暂未提供默认网络的接口详情。")
        else {
            appendLine("IPv4 ${network.ipv4Label}  ·  IPv6 ${network.ipv6Label}")
            appendLine("默认路由  ${link.routeLabel}  ·  MTU ${link.mtuLabel}")
            appendLine("NAT64 前缀  ${if (link.nat64) "有" else "无"}")
            appendLine("DNS  ${link.dnsCount}  ·  私人 DNS ${link.dnsLabel}")
        }
        appendLine()
        appendLine("Wi-Fi IPv6  ${network.wifi?.label ?: "未知"}")
        appendLine("移动 IPv6  ${network.mobile?.label ?: "未知"}")
        appendLine("控制方式  ${control.label}")
        val time = flagAt?.let { "  ·  $it" }.orEmpty()
        appendLine("wlan0 最近读回  ${flag.word("开启", "关闭") ?: "未知"}$time")
        appendLine("NetProxy  ${proxy?.label ?: "本次未检查"}")
        appendLine()
        when {
            calls == null -> appendLine("通话状态未读取。")
            calls.isEmpty() -> appendLine("未发现启用的 SIM。")
            else -> {
                appendLine("通话状态" + callsAt?.let { " · $it" }.orEmpty())
                for (card in calls) {
                    val path = card.path?.let { "（$it）" }.orEmpty()
                    appendLine("SIM ${card.slot}  WLAN 通话 ${card.enabled ?: "未知"}  ·  IMS ${card.ims ?: "未知"}$path")
                    appendLine("WLAN 语音 ${card.voice ?: "未知"}  ·  跨卡语音 ${card.cross ?: "未知"}")
                }
            }
        }
        appendLine()
        appendLine(network.connection.explanation)
        appendLine(network.privacyHint)
        if (link?.nat64 == true) appendLine("网络报告 NAT64 前缀，关闭 IPv6 可能同时影响 IPv4 连接。")
        if (link?.strictDns == true && !link.privateDns) appendLine("指定的私人 DNS 尚未生效，请核对系统设置。")
        append("本机状态无法确认实际 DNS 出口、浏览器 WebRTC 候选或特定网站的连通性。")
    }
}

internal class VoicePoint(sub: JSONObject) {
    val key = sub.simKey()
    val slot = sub.optInt("slot") + 1
    val enabled: String?
    val ims: String?
    val path: String?
    val voice: String?
    val cross: String?

    init {
        val wfc = sub.optJSONObject("wfc")
        enabled = (wfc?.opt("enabled") as? Boolean).word("开启", "关闭")
        ims = (wfc?.opt("imsRegistered") as? Boolean).word("已注册", "未注册")
        path = wfc?.activeImsPath
        voice = (wfc?.opt("iwlanVoiceAvailable") as? Boolean).word("可用", "不可用")
        cross = (wfc?.opt("crossVoice") as? Boolean).word("可用", "不可用")
    }
}

private fun Boolean?.word(yes: String, no: String) = when (this) {
    true -> yes
    false -> no
    null -> null
}

private val LinkFacts.mtuLabel get() = mtu.takeIf { it > 0 }?.toString() ?: "未知"
private val LinkFacts.dnsCount get() = "v4 × $dns4 / v6 × $dns6"

internal val WifiIpv6Mode.label get() = when (this) {
    WifiIpv6Mode.SYSTEM -> "跟随系统"
    WifiIpv6Mode.LINKED -> "NetProxy 联动"
    WifiIpv6Mode.ON -> "手动保持开启"
    WifiIpv6Mode.OFF -> "手动保持关闭"
}
