package cn.lin.wificalling

import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress

internal data class Finding(val key: String, val value: String, val explanation: String = "",
                            val attention: Boolean = false)

/** Treat missing ICE, browser-specific results and mismatched exits as distinct observations. */
internal object PrivacyFindings {
    fun localIce(candidates: List<InetAddress>, local: Map<InetAddress, String>, masked: Int, failed: Boolean): Finding {
        val public = candidates.distinct().filter(::isPublic)
        val matches = public.mapNotNull { ip -> local[ip]?.let { "$it ${family(ip)}" } }.distinct()
        val result = when {
            matches.isNotEmpty() -> "与本机公网地址一致"
            public.isNotEmpty() -> "发现公网候选"
            failed -> "未完成收集"
            masked > 0 -> "仅见本地或隐藏地址"
            candidates.isEmpty() -> "未取得候选"
            else -> "仅见本地地址"
        }
        val note = buildString {
            if (matches.isNotEmpty()) append("WebView 可获取 ${matches.joinToString("、")} 的完整地址。")
            if (public.isNotEmpty()) append("发现 ${public.size} 个公网候选。")
            if (masked > 0) append("有 $masked 个候选隐藏了地址。")
            if (failed) append("系统 WebView 不可用、受限或超时。")
            append("本次未使用 STUN，不能判断公网出口或 Chrome 是否暴露地址。")
        }
        return Finding("WebRTC 本机", result, note, public.isNotEmpty() || failed)
    }

    private fun isPublic(ip: InetAddress) = if (ip is Inet6Address) ip.globalUnicast else publicV4(ip)

    fun webRtc(candidates: List<InetAddress>, local: Map<InetAddress, String>, exits: List<InetAddress>,
               masked: Int, failed: Boolean): Finding {
        val public = candidates.distinct().filter(::isPublic)
        val matches = public.mapNotNull { ip -> local[ip]?.let { "$it ${family(ip)}" } }.distinct()
        val differs = public.filter { ip -> exits.any { it.javaClass == ip.javaClass } && ip !in exits }
        val uncovered = public.filter { ip -> exits.none { it.javaClass == ip.javaClass } }
        val result = when {
            matches.isNotEmpty() -> "与本机公网地址一致"
            differs.isNotEmpty() -> "与 HTTPS 出口不同"
            uncovered.isNotEmpty() -> "缺少同类 HTTPS 对照"
            public.isNotEmpty() -> "与同类 HTTPS 出口一致"
            failed -> "未取得检测结果"
            masked > 0 -> "仅见本地或隐藏地址"
            else -> "未见公网候选"
        }
        val note = buildList {
            if (matches.isNotEmpty()) add("WebView 获取到 ${matches.joinToString("、")} 的完整地址。")
            if (differs.isNotEmpty()) add("${differs.map(::family).distinct().joinToString("、")} 路径有差异，可能分流。")
            if (uncovered.isNotEmpty()) add("${uncovered.map(::family).distinct().joinToString("、")} 暂不能对比出口。")
            if (public.isNotEmpty()) add("发现 ${public.size} 个公网候选。")
            if (failed) add("WebRTC 不可用、被限制或超时。")
            if (masked > 0) add("另有 $masked 个隐藏候选。")
            if (public.isEmpty()) add("STUN 可能受阻，无法排除其他浏览器或应用暴露地址。")
        }.joinToString("")
        return Finding("WebRTC", result, note, matches.isNotEmpty() || differs.isNotEmpty() || uncovered.isNotEmpty())
    }

    fun publicV4(ip: InetAddress): Boolean {
        if (ip !is Inet4Address || ip.isLoopbackAddress || ip.isSiteLocalAddress || ip.isLinkLocalAddress ||
            ip.isAnyLocalAddress || ip.isMulticastAddress) return false
        val first = ip.address[0].toInt() and 255
        val second = ip.address[1].toInt() and 255
        return first in 1..223 && !(first == 100 && second in 64..127) && !(first == 198 && second in 18..19)
    }

    private fun family(ip: InetAddress) = if (ip is Inet6Address) "IPv6" else "IPv4"
}

internal data class HealthReport(val at: Long, val network: String, val rows: List<Finding>) {
    fun summary(previous: HealthReport?): String = buildString {
        appendLine("Pixel 助手 4 · 网络体检  ${displayTime(at, true)}")
        appendLine(network)
        if (previous != null) appendLine("对比 ${displayTime(previous.at, true)} · ${previous.network}")
        for (row in rows) {
            val old = previous?.rows?.find { it.key == row.key }?.value
            appendLine()
            appendLine(row.key + "  " + (if (old != null && old != row.value) "$old → " else "") + row.value)
            if (row.explanation.isNotEmpty()) appendLine(row.explanation)
        }
        appendLine()
        append("结论仅适用于本次助手连接和系统 WebView。报告省略了 IP、网络名称与节点标签。")
    }
}
