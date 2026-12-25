package cn.lin.wificalling

import android.content.Context
import android.net.ConnectivityManager
import android.net.ConnectivityManager.NetworkCallback
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Handler
import android.os.Looper
import java.net.Inet4Address
import java.net.Inet6Address
import java.util.concurrent.Executor

internal val Inet6Address.globalUnicast get() = (address[0].toInt() and 0xe0) == 0x20

/** No raw addresses, DNS names, SSIDs or network handles in UI state or history. */
internal enum class Ipv6Scope(val label: String) {
    NONE("未分配"), LOCAL("本地地址"), GLOBAL("全局地址")
}

internal data class LinkFacts(
    val ipv4: Boolean,
    val ipv6: Ipv6Scope,
    val dns4: Int,
    val dns6: Int,
    val privateDns: Boolean,
    val strictDns: Boolean,
    val mtu: Int,
    val wlan0: Boolean,
    val route4: Boolean,
    val route6: Boolean,
    val nat64: Boolean
) {
    val routeLabel get() = when {
        route4 && route6 -> "IPv4 与 IPv6"
        route4 -> "仅 IPv4"
        route6 -> "仅 IPv6"
        else -> "未报告"
    }

    val dnsLabel get() = when {
        privateDns && strictDns -> "指定主机 · 使用中"
        privateDns -> "自动模式 · 使用中"
        strictDns -> "指定主机 · 未生效"
        else -> "未使用"
    }

    companion object {
        fun read(link: LinkProperties): LinkFacts {
            var ipv4 = false
            var ipv6 = Ipv6Scope.NONE
            for (entry in link.linkAddresses) {
                val address = entry.address
                if (address.isLoopbackAddress || address.isAnyLocalAddress ||
                    address.isMulticastAddress || address.isLinkLocalAddress) continue
                when (address) {
                    is Inet4Address -> ipv4 = true
                    is Inet6Address -> {
                        // 2000::/3 is the currently assigned global unicast range.
                        if (address.globalUnicast) ipv6 = Ipv6Scope.GLOBAL
                        else if (ipv6 == Ipv6Scope.NONE) ipv6 = Ipv6Scope.LOCAL
                    }
                }
            }
            val dns = link.dnsServers
            val routes = link.routes
            return LinkFacts(ipv4, ipv6, dns.count { it is Inet4Address }, dns.count { it is Inet6Address },
                link.isPrivateDnsActive, link.privateDnsServerName != null, link.mtu, link.interfaceName == "wlan0",
                routes.any { it.isDefaultRoute && it.destination.address is Inet4Address },
                routes.any { it.isDefaultRoute && it.destination.address is Inet6Address }, link.nat64Prefix != null)
        }
    }
}

internal data class NetworkStatus(
    val transport: Transport = Transport.PENDING,
    val validation: Connection = Connection.PENDING,
    val link: LinkFacts? = null,
    val metered: Boolean? = null,
    val blocked: Boolean = false,
    val wifi: Ipv6Scope? = null,
    val mobile: Ipv6Scope? = null
) {
    val connection get() = if (blocked) Connection.BLOCKED else validation
    val ipv4Label get() = link?.let { if (it.ipv4) "已分配" else "未分配" } ?: "—"
    val ipv6Label get() = link?.ipv6?.label ?: "—"
    val privateDnsLabel get() = link?.let { if (it.privateDns) "使用中" else "未使用" } ?: "—"
    val meteredLabel get() = metered?.let { if (it) "按流量计费" else "不计流量" } ?: "未知"

    val visibleV6 get() = link?.ipv6 == Ipv6Scope.GLOBAL ||
        wifi == Ipv6Scope.GLOBAL || mobile == Ipv6Scope.GLOBAL

    val privacyHint get() = when {
        wifi == Ipv6Scope.GLOBAL -> "wlan0 有全局 IPv6。即使默认网络经过代理，浏览器也可能获取这个 Wi-Fi 地址。"
        mobile == Ipv6Scope.GLOBAL -> "移动网络有全局 IPv6。助手的 Wi-Fi IPv6 开关不影响移动数据。"
        link?.ipv6 == Ipv6Scope.GLOBAL -> "默认网络有全局 IPv6。浏览器是否会使用它取决于路由和代理策略。"
        link == null && wifi == null && mobile == null -> "暂时没有可检查的接口信息。"
        else -> "当前可见接口未见全局 IPv6。网络切换后，浏览器能获取的地址可能变化。"
    }
}

internal data class NetworkChange(val time: Long, val status: NetworkStatus)

internal class NetworkObserver(context: Context, private val worker: Executor,
                               private val onChange: (NetworkStatus) -> Unit) {
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private var session: Session? = null
    var state = NetworkStatus()
        private set
    val changes = ArrayDeque<NetworkChange>()

    fun start() {
        if (session != null) return
        val observer = Session()
        session = observer
        if (connectivity.activeNetwork == null) observer.offline()
        connectivity.registerDefaultNetworkCallback(observer, main)
        // Passive only: don't bring up mobile data just to check an address.
        val request = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN).build()
        connectivity.registerNetworkCallback(request, observer.interfaces, main)
    }

    fun stop() {
        val observer = session ?: return
        session = null
        main.removeCallbacks(observer)
        connectivity.unregisterNetworkCallback(observer)
        connectivity.unregisterNetworkCallback(observer.interfaces)
    }

    fun visibleLinks() = session?.visible().orEmpty()

    // Only an explicit compare request resolves live addresses, outside network callbacks.
    fun compare(target: Inet6Address, reply: (AddressMatch?) -> Unit) {
        val source = session
        val visible = source?.visible().orEmpty()
        worker.execute {
            val result = try {
                val links = visible.mapNotNull { (network, label) ->
                    connectivity.getLinkProperties(network)?.let { label to it.linkAddresses }
                }
                AddressMatch.find(target, links)
            } catch (_: SecurityException) { null }
            main.post {
                reply(if (source === session && visible == source?.visible()) result else null)
            }
        }
    }

    private class VisibleLink(var mobile: Boolean, var facts: LinkFacts? = null)

    // Each foreground session owns its two callbacks. Late events can't modify a later session.
    private inner class Session : NetworkCallback(), Runnable {
        private var current: Network? = null
        private var default = NetworkStatus()
        private val links = mutableMapOf<Network, VisibleLink>()
        private var queued = false

        fun visible(): Map<Network, String> = buildMap {
            current?.let { put(it, "默认网络（${default.transport.label}）") }
            for ((network, item) in links) put(network, when {
                item.mobile -> "移动网络"
                item.facts?.wlan0 == true -> "Wi-Fi · wlan0"
                else -> "Wi-Fi"
            })
        }

        private fun schedule() {
            if (session !== this || queued) return
            queued = true
            // The initial ordered callback batch can populate the first frame without a debounce.
            if (state.transport == Transport.PENDING) main.post(this) else main.postDelayed(this, 120)
        }

        override fun run() {
            queued = false
            if (session !== this || default.transport == Transport.PENDING) return
            val wifi = links.values.firstOrNull { it.facts?.wlan0 == true }?.facts?.ipv6
            val mobile = links.values.filter { it.mobile }.mapNotNull { it.facts?.ipv6 }
            val cellularDefault = default.link?.takeIf { default.transport == Transport.MOBILE }
            val next = default.copy(wifi = wifi ?: default.link?.takeIf { it.wlan0 }?.ipv6,
                mobile = (mobile + listOfNotNull(cellularDefault?.ipv6)).maxOrNull())
            if (next == state) return
            state = next
            if (changes.size == 12) changes.removeFirst()
            changes.addLast(NetworkChange(System.currentTimeMillis(), next))
            onChange(next)
        }

        val interfaces = object : NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                val mobile = caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
                val item = links.getOrPut(network) { VisibleLink(mobile) }
                if (item.mobile != mobile) {
                    item.mobile = mobile
                    schedule()
                }
            }

            override fun onLinkPropertiesChanged(network: Network, link: LinkProperties) {
                val item = links[network] ?: return
                item.facts = LinkFacts.read(link)
                schedule()
            }

            override fun onLost(network: Network) {
                links.remove(network)
                schedule()
            }
        }

        override fun onAvailable(network: Network) {
            current = network
            default = NetworkStatus()
        }

        fun offline() {
            current = null
            default = NetworkStatus(Transport.NONE, Connection.OFFLINE)
            schedule()
        }

        override fun onLost(network: Network) {
            if (network == current) offline()
        }

        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            if (network != current) return
            val updated = default.copy(transport = caps.transportKind, validation = caps.validationState,
                metered = !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED))
            if (updated != default) {
                default = updated
                schedule()
            }
        }

        override fun onLinkPropertiesChanged(network: Network, link: LinkProperties) {
            if (network != current) return
            default = default.copy(link = LinkFacts.read(link))
            schedule()
        }

        override fun onBlockedStatusChanged(network: Network, blocked: Boolean) {
            if (network != current) return
            default = default.copy(blocked = blocked)
            schedule()
        }
    }
}
