package cn.lin.wificalling

import android.os.Build

/** Same device and firmware conditions as the NV controllers. Does not probe the modem. */
internal fun modemDeviceIssue(version: String? = Build.getRadioVersion()): String? = when {
    Build.DEVICE != "caiman" -> "基带功能仅适用于已适配的 Pixel 9 Pro（caiman）。"
    version.isNullOrBlank() -> "系统未提供基带版本，暂时无法确认适配。"
    !ModemNvBridge.verifiedBaseband(version) -> "当前基带版本未适配，已停用基带读写。"
    else -> null
}

internal fun MainActivity.showDeviceSupport() {
    val body = column()
    val firmware = Build.getRadioVersion()
    val modemIssue = modemDeviceIssue(firmware)
    val access = when {
        connecting -> "正在读取"
        !rootReady -> "未连接"
        !root.usesShizuku() -> "直接 Root"
        root.hasRootIdentity() -> "Shizuku · Root"
        else -> "Shizuku · Shell"
    }
    val rootAccess = rootReady && root.hasRootIdentity()
    val simReady = rootReady && sim() != null
    val info = card(top = 0, inset = 14).apply { background = surface(SOFT, false, 16) }
    info.addView(bold(Build.MODEL, 18))
    value(info, "系统", "Android ${Build.VERSION.RELEASE} · API ${Build.VERSION.SDK_INT}")
    value(info, "设备代号", Build.DEVICE)
    value(info, "硬件 SKU", Build.SKU.takeUnless { it == Build.UNKNOWN || it.isEmpty() } ?: "未提供")
    value(info, "基带版本", firmware?.split(',')?.distinct()?.joinToString("\n").orEmpty().ifBlank { "未提供" })
    body.addView(info, fill(bottom = 8))
    listRow(body, R.drawable.ic_access, "授权方式", access, this::showAccess)
    if (connectionIssue.isNotEmpty() && !rootReady) paragraph(body, connectionIssue, WARN)
    heading(body, "当前条件")
    fun item(label: String, reason: String?, ready: String = "条件符合") {
        value(body, label, reason ?: ready, if (reason == null) GREEN else MUTED)
    }
    item("网络详情与频点查询", null, "无需授权")
    item("SIM 与 WLAN 通话", when {
        !rootReady -> "需 Root 或 Shizuku"
        !simReady -> "没有启用的 SIM"
        else -> null
    }, "已读取 ${subscriptions.length()} 张卡")
    item("修改运营商配置", when {
        !rootAccess -> "需 Root 身份"
        !simReady -> "需启用 SIM"
        else -> null
    })
    item("Wi-Fi IPv6 控制", when {
        WifiIpv6Service.reading.paused -> "控制已暂停"
        WifiIpv6Service.reading.warning -> "请检查网卡"
        WifiIpv6Service.wifiEnabled != null -> null
        WifiIpv6Service.reading.waitingForWifi -> "等待网卡"
        else -> "需直接 Root 读取"
    }, "已读到网卡")
    item("网络体检", null, "每次确认后联网")
    item("NetProxy 控制与场景", null, "另需直接 Root")
    item("长期采集", if (!simReady) "先连接并选择 SIM" else null, "另需直接 Root")
    item("覆盖图与指定 Wi-Fi", if (Scenes.canLocate(this)) null else "可选精确定位", "已授权定位")
    item("分应用流量", if (TrafficData.authorized(this)) null else "可选使用情况权限", "已授权")
    item("Android 扫描写入", when {
        Build.DEVICE != "caiman" -> "仅支持 caiman"
        !simReady -> "需连接并选择 SIM"
        else -> null
    }, "需系统接受")
    val radio = when {
        modemIssue != null -> "机型或固件不符"
        !rootAccess -> "需 Root 身份"
        else -> null
    }
    item("LTE 基带写入", radio ?: if (Build.SKU != "GR83Y") "仅支持 GR83Y" else null)
    item("5G 基带写入", radio)
    if (modemIssue != null) paragraph(body, modemIssue, WARN)
    paragraph(body, "仅根据上次授权和系统信息判断，没有试写设备。Shizuku 的 Shell 模式受系统权限限制。修改前仍需核对当前值、通话状态和设备支持。")
    listRow(body, R.drawable.ic_wifi, "Wi-Fi IPv6", WifiIpv6Service.mode(this).label) { open(Screen.IPV6) }
    listRow(body, R.drawable.ic_pulse, "连接检查", "查看当前网络") { open(Screen.CHECK) }
    showPanel("设备与权限", body)
}
