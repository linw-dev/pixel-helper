package cn.lin.wificalling

enum class WifiIpv6Mode { SYSTEM, LINKED, ON, OFF }

enum class ProxyState { IPV4_ONLY, OTHER, STOPPED, UNAVAILABLE }

/**
 * A null target restores only this helper's changes. During a short NetProxy reload, keep
 * the last target instead of briefly re-enabling IPv6. A confirmed stop always restores.
 */
class WifiIpv6Policy {
    data class Decision(val enabled: Boolean?, val reason: String, val uncertain: Boolean = false)
    private var failures = 0
    private var previous: Boolean? = null
    private var firstFailureMs = 0L

    fun decide(mode: WifiIpv6Mode, proxy: ProxyState?, protect: Boolean, nowMs: Long): Decision {
        if (mode == WifiIpv6Mode.LINKED && proxy == ProxyState.UNAVAILABLE && !protect) {
            if (failures++ == 0) firstFailureMs = nowMs
        } else failures = 0
        val decision = when (mode) {
            WifiIpv6Mode.SYSTEM -> Decision(null, "跟随系统")
            WifiIpv6Mode.ON -> Decision(true, "手动保持")
            WifiIpv6Mode.OFF -> Decision(false, "手动保持")
            WifiIpv6Mode.LINKED -> when (checkNotNull(proxy)) {
                ProxyState.IPV4_ONLY -> Decision(false, WifiIpv6Bridge.MODE)
                ProxyState.OTHER -> Decision(null, "其他代理模式")
                ProxyState.STOPPED -> Decision(null, "NetProxy 已停止")
                ProxyState.UNAVAILABLE -> when {
                    protect -> Decision(false, "NetProxy 无响应，按设置关闭 IPv6", true)
                    // A burst of Wi-Fi callbacks during reload must not exhaust the normal grace period.
                    failures < 3 || nowMs - firstFailureMs < 8_000 -> Decision(previous, "正在重连 NetProxy", true)
                    else -> Decision(null, "NetProxy 无响应，已暂停联动", true)
                }
            }
        }
        previous = decision.enabled
        return decision
    }
}
