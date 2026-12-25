package cn.lin.wificalling

import android.net.NetworkCapabilities

internal enum class Transport(val label: String, val icon: Int) {
    PENDING("检测中", R.drawable.ic_network),
    NONE("未连接", R.drawable.ic_network),
    VPN("VPN", R.drawable.ic_shield),
    WIFI("Wi-Fi", R.drawable.ic_wifi),
    MOBILE("移动网络", R.drawable.ic_nav_cells),
    ETHERNET("以太网", R.drawable.ic_nav_apn),
    BLUETOOTH("蓝牙网络", R.drawable.ic_network),
    OTHER("其他网络", R.drawable.ic_network)
}

internal enum class Connection(val label: String, val explanation: String) {
    PENDING("正在检查", "正在等待系统提供默认网络信息。"),
    OFFLINE("无默认网络", "Android 暂未分配默认网络。请检查 Wi-Fi 或移动数据。"),
    BLOCKED("访问受限", "系统限制了本应用使用此网络，请检查流量节省和后台数据设置。"),
    PORTAL("需要登录", "系统检测到网络登录页。请先在系统中完成网络认证。"),
    LOCAL("仅本地", "当前网络没有声明互联网能力，可能仅用于局域网。"),
    WAITING("尚未验证", "系统尚未验证互联网连接。刚切换网络时，验证可能需要几秒钟。"),
    VALID("系统已验证", "Android 已验证互联网连接。个别域名、代理出口或通话注册仍可能不可用。")
}

internal val NetworkCapabilities.transportKind: Transport
    get() = when {
        hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> Transport.VPN
        hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> Transport.WIFI
        hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> Transport.MOBILE
        hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> Transport.ETHERNET
        hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH) -> Transport.BLUETOOTH
        else -> Transport.OTHER
    }

internal val NetworkCapabilities.validationState: Connection
    get() = when {
        hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL) -> Connection.PORTAL
        hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) -> Connection.VALID
        !hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) -> Connection.LOCAL
        else -> Connection.WAITING
    }
