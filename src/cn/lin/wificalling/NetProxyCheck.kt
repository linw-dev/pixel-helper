package cn.lin.wificalling

/** Explicit, read-only check. Manual mode never needs a background proxy query. */
internal fun MainActivity.showNetProxyCheck() {
    val body = column()
    heading(body, "核对出站模式与 Wi-Fi IPv6")
    paragraph(body, "通过直接 Root 读取一次本机 NetProxy 服务状态和 wlan0 开关，再与 Android 提供的地址类型对照。")
    paragraph(body, "不会开启联动、切换节点或修改网卡。只连接本机管理接口，不访问外部网站。")
    addButton(body, "通过直接 Root 检查", true, this::inspectProxy)
    listRow(body, R.drawable.ic_tune, "NetProxy 控制", "模式与策略组") { open(Screen.PROXY) }
    showPanel("NetProxy 检查", body)
}

private fun MainActivity.inspectProxy() {
    runRead("正在核对 NetProxy 与网卡…", {
        try { RootRunner(this).inspectNetProxy() }
        catch (_: Exception) { error("未能读取本机状态。请确认已单独授予 Pixel 助手 4 直接 Root 权限。") }
    }, { result ->
        val status = NetProxyStatus.valueOf(result.getString("status"))
        val flag = result.opt("wifiIpv6") as? Boolean
        val failed = result.optBoolean("wifiReadFailed")
        WifiIpv6Service.systemReading(this, flag, failed)
        if (foreground) showProxyResult(status, flag, failed)
    })
}

internal val NetProxyStatus.label get() = when (this) {
    NetProxyStatus.IPV4_ONLY -> WifiIpv6Bridge.MODE
    NetProxyStatus.OTHER -> "其他出站模式"
    NetProxyStatus.STOPPED -> "服务已停止"
    NetProxyStatus.RELOADING -> "服务切换中"
    NetProxyStatus.UNKNOWN_MODE -> "未返回出站模式"
    NetProxyStatus.NO_CONFIG -> "未找到接口配置"
    NetProxyStatus.INVALID_CONFIG -> "接口配置无法读取"
    NetProxyStatus.UNREACHABLE -> "本机接口无响应"
    NetProxyStatus.DENIED -> "本机接口拒绝访问"
    NetProxyStatus.INVALID_REPLY -> "未识别服务响应"
}

private fun NetProxyStatus.advice(mode: WifiIpv6Mode, flag: Boolean?, guarded: Boolean): String {
    val proxy = when (this) {
        NetProxyStatus.IPV4_ONLY -> "当前出站符合联动关闭 IPv6 的条件。"
        NetProxyStatus.OTHER, NetProxyStatus.STOPPED -> "当前出站不要求关闭 IPv6，联动会释放助手的修改。"
        NetProxyStatus.RELOADING -> "启动、重载或停止期间可能暂时读不到模式。请等几秒再检查。"
        NetProxyStatus.UNKNOWN_MODE, NetProxyStatus.INVALID_REPLY -> "请核对 NetProxy 服务版本与当前配置，确认已选出站模式。"
        NetProxyStatus.NO_CONFIG, NetProxyStatus.INVALID_CONFIG -> "请确认已安装并启用 NetProxy 模块，本机管理接口配置可用。"
        NetProxyStatus.UNREACHABLE -> "请检查 NetProxy 是否正常运行、本机管理接口是否开启。"
        NetProxyStatus.DENIED -> "请核对 NetProxy 的本机接口授权。无需在助手中输入密钥。"
    }
    val control = when (mode) {
        WifiIpv6Mode.SYSTEM -> "目前由系统管理，助手不会随代理切换。"
        WifiIpv6Mode.ON, WifiIpv6Mode.OFF -> "手动模式优先，切换代理后仍保持你的选择。"
        WifiIpv6Mode.LINKED -> when {
            policy == ProxyState.UNAVAILABLE && guarded -> "已设置在无法确认代理状态时关闭 Wi-Fi IPv6。"
            policy == ProxyState.UNAVAILABLE -> "连续失败 3 次且持续至少 8 秒后，联动会尝试恢复网卡原值。"
            this == NetProxyStatus.IPV4_ONLY && flag == true -> "网卡还开着 IPv6。请等待一次联动检查，若仍不一致，请查看后台控制状态。"
            else -> ""
        }
    }
    return proxy + control
}

internal fun MainActivity.showProxyResult(status: NetProxyStatus, flag: Boolean?, failed: Boolean) {
    val mode = WifiIpv6Service.mode(this)
    val state = network.state
    val paused = WifiIpv6Service.reading.paused && mode != WifiIpv6Mode.SYSTEM
    val attention = failed || paused || status.policy == ProxyState.UNAVAILABLE ||
        (status == NetProxyStatus.IPV4_ONLY && flag == true)
    val point = connectionPoint(status, flag)
    val old = connectionMark
    val body = column()
    body.addView(badge("${point.at} · 单次检查", MUTED, SOFT))
    body.addView(bold(status.label, 21, if (attention) WARN else INK), fill(top = 12, bottom = 6))
    value(body, "控制方式", mode.label)
    val flagLabel = when {
        failed -> "未能读取"
        flag == null -> "未找到接口"
        flag -> "开启"
        else -> "关闭"
    }
    value(body, "wlan0 IPv6", flagLabel)
    paragraph(body, status.advice(mode, flag, WifiIpv6Service.protect(this)), if (attention) WARN else INK)
    if (paused) paragraph(body, "当前后台控制已暂停，请到 Wi-Fi IPv6 页重新连接。", WARN)
    separator(body)
    heading(body, "Android 可见的 IPv6")
    value(body, "Wi-Fi", state.wifi?.label ?: "未提供")
    value(body, "移动网络", state.mobile?.label ?: "未提供")
    paragraph(body, state.privacyHint, if (state.visibleV6) WARN else MUTED)
    paragraph(body, "只反映检查时刻的状态，无法确认浏览器是否发出候选地址，也无法验证实际 DNS 出口。")
    if (old != null) {
        separator(body)
        heading(body, "对比 ${old.at}")
        val changes = point.changesSince(old)
        if (changes.isEmpty()) paragraph(body, "可对比的项目暂无变化。")
        for (line in changes) paragraph(body, line, INK)
        if (old.proxy == null) paragraph(body, "基准未检查 NetProxy，出站模式只显示本次结果。")
    }
    val actions = row()
    if (old == null) actions.addView(button("记下当前状态", false) {
        connectionMark = point
        detailPanel?.dismiss()
        bindNetwork?.invoke(network.state)
        message("已记下 ${point.at} 的状态。切换后再做一次 NetProxy 检查即可对比。", false)
    }, flex())
    actions.addView(button("预览摘要", false) { previewConnection(point) }, flex(start = if (old == null) 8 else 0))
    body.addView(actions, fill(top = 6, bottom = 4))
    listRow(body, R.drawable.ic_shield, "核对 WebRTC 地址", "本机匹配", this::showAddressCheck)
    if (tab != Screen.IPV6) listRow(body, R.drawable.ic_wifi, "Wi-Fi IPv6", "控制方式") { open(Screen.IPV6) }
    addButton(body, "重新检查", false, this::inspectProxy)
    showPanel("NetProxy 检查", body)
}
