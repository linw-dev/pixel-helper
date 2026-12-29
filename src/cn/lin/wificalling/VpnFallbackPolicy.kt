package cn.lin.wificalling

import org.json.JSONObject

/** One fresh, reduced observation. No network name, device address or proxy secret is retained. */
internal class FallbackSample(val network: JSONObject, val service: JSONObject) {
    val vpn = network.optString("vpn", "UNKNOWN")
    val net = network.optInt("network")
    val state = service.optString("state", "unknown")
    val core = service.optLong("core", -1)
    fun display(reason: String, warning: Boolean = false) = FallbackReading(
        when (vpn) {
            "CONNECTED" -> "已连接"
            "ABSENT" -> "未连接"
            "RETRYING" -> "重连中，尚无隧道"
            "CONNECTING" -> "连接中或待验证"
            "OTHER" -> "其他 VPN"
            else -> "未确认"
        },
        when (state) {
            "ready" -> "运行中"
            "stopped" -> "已停止"
            "unknown" -> "无法读取"
            "failed" -> "启动失败"
            else -> "切换中"
        },
        reason, warning, System.currentTimeMillis()
    )
}

internal data class FallbackReading(
    val vpn: String = "未读取", val proxy: String = "未读取", val reason: String = "尚未开启自动兜底",
    val warning: Boolean = false, val at: Long = 0
)

/** Only stable samples for the same underlying network can authorize a transition. */
internal class VpnFallbackPolicy {
    enum class Action { WAIT, START, STOP, PAUSE }
    data class Decision(val action: Action, val reason: String, val nextMs: Long = 60_000, val warn: Boolean = false)

    private var waiting = Action.WAIT
    private var since = 0L
    private var baseId = 0
    private var waitingForVpn = ""
    private val transitions = ArrayDeque<Long>()

    fun reset() { waiting = Action.WAIT }

    private fun waitFor(reason: String, delay: Long = 60_000, warn: Boolean = false): Decision {
        reset()
        return Decision(Action.WAIT, reason, delay, warn)
    }

    fun decide(sample: FallbackSample, owned: Long, now: Long): Decision = with(sample) {
        if (state == "unknown" || core < 0)
            return waitFor("无法核对 NetProxy，请检查模块与直接 Root 授权。", 30_000, true)
        if (state == "failed")
            return Decision(Action.PAUSE, "NetProxy 启动失败，已暂停自动兜底。")
        if (state != "ready" && state != "stopped") return waitFor("等待 NetProxy 完成切换。", 5_000)
        if (owned > 0 && (core != owned || state != "ready"))
            return Decision(Action.PAUSE, "代理已停止或核心已更换，已暂停自动兜底。")
        if (owned == 0L && state == "ready")
            return Decision(Action.PAUSE, "NetProxy 已由其他方式启动，保留现状并暂停兜底。")
        if (vpn == "OTHER") return waitFor("检测到其他 VPN，暂不切换。")
        if (vpn == "CONNECTING") return waitFor("等待 Google VPN 连接并通过验证。", 10_000)
        val disconnected = vpn == "ABSENT" || vpn == "RETRYING"
        if (vpn != "CONNECTED" && !disconnected)
            return waitFor("暂时无法确认系统 VPN 或默认网络，不执行切换。", 20_000, true)
        if (net <= 0 || !network.optBoolean("usable"))
            return waitFor("等待 Wi-Fi 或移动网络通过系统验证。", 30_000)
        if (vpn == "CONNECTED" && owned == 0L) {
            if (network.optBoolean("airplaneWifi") && !network.optBoolean("allowAirplaneWifi"))
                return waitFor("Google VPN 已连接。飞行模式下未启用 Wi-Fi 兜底。")
            if (!service.optBoolean("eligible"))
                return waitFor("Google VPN 已连接，请核对 NetProxy 9 的 eBPF 后端与非 Direct 模式。", 30_000, true)
            return waitFor("Google VPN 正常，NetProxy 待命。")
        }
        if (disconnected && owned > 0) return waitFor("NetProxy 正在兜底，等待 Google VPN 恢复。", 15_000)
        if (disconnected && network.optBoolean("airplaneWifi") && !network.optBoolean("allowAirplaneWifi"))
            return waitFor("已开启飞行模式，当前设置不启动兜底。", 30_000)
        if (disconnected && network.optBoolean("lockdown", true))
            return waitFor("系统正在阻止无 VPN 连接，未启动代理。", 30_000, true)
        if (disconnected && !service.optBoolean("eligible"))
            return waitFor("请确认使用 NetProxy 9、eBPF 后端及非 Direct 模式。", 30_000, true)
        if (!network.optBoolean("callIdle")) return waitFor("通话中或通话状态未知，稍后核对。", 10_000)

        val start = disconnected
        val action = if (start) Action.START else Action.STOP
        val delay = when (vpn) { "RETRYING" -> 60_000L; "ABSENT" -> 15_000L; else -> 10_000L }
        if (waiting != action || baseId != net || waitingForVpn != vpn) {
            waitingForVpn = vpn
            waiting = action
            baseId = net
            since = now
        }
        val remaining = delay - (now - since)
        if (remaining > 0) {
            val seconds = (remaining + 999) / 1000
            return Decision(Action.WAIT, if (start) "Google VPN 未连接，${seconds} 秒后复核并启动兜底。"
                else "Google VPN 已恢复，${seconds} 秒后复核并停止兜底。", minOf(remaining, 5_000))
        }
        reset()
        while (transitions.isNotEmpty() && now - transitions.first() >= 180_000L) transitions.removeFirst()
        if (transitions.size >= 4) return Decision(Action.PAUSE, "网络反复切换，已暂停兜底，请检查连接。")
        transitions.addLast(now)
        Decision(action, if (start) "正在启动 NetProxy…" else "正在停止助手启动的 NetProxy…")
    }
}
