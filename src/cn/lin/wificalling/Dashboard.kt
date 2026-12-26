package cn.lin.wificalling

import android.app.AlertDialog
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Build
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONObject

internal fun MainActivity.accessLabel() = if (root.usesShizuku()) "Shizuku" else "Root"

internal fun MainActivity.renderHome() {
    val hero = NetworkCard(this) { open(Screen.NETWORK) }
    hero.bind(network.state)
    bindNetwork = hero::bind
    page.addView(hero.view)
    addWifiSummary()
    val capture = WatchService.current
    val scenes = SceneService.running
    var live: TextView? = null
    if (capture != null || scenes) {
        val running = card()
        if (capture != null) {
            toolSectionHeader(running, getString(R.string.watch_recording, watchText.label(capture)), getString(R.string.watch_view)) { open(Screen.WATCH) }
            live = paragraph(running, WatchService.summary(this), GREEN)
        }
        if (scenes) {
            toolSectionHeader(running, "自动场景已开启", "管理") { open(Screen.SCENES) }
            paragraph(running, SceneService.description, GREEN)
        }
        page.addView(running)
    }
    bindWatch = {
        if (capture != WatchService.current || scenes != SceneService.running) render()
        else live?.setIfChanged(WatchService.summary(this))
    }
    renderShortcuts()
    val services = column()
    page.addView(services)
    bindServices = {
        services.removeAllViews()
        if (rootReady && subscriptions.length() > 0) renderSims(services) else addConnectionPrompt(services)
    }
    bindServices?.invoke()
}

internal fun MainActivity.renderLockedPage() {
    addConnectionPrompt()
    val tools = card()
    val description = when (tab) {
        Screen.CALLS -> "连接后可按 SIM 查看 IMS 注册、WLAN 语音能力和漫游偏好。"
        Screen.CELLS -> "连接后可读取服务信号、主辅载波和邻区，采集一段信号进行比较。"
        Screen.CHANNELS -> "基带频点跟随所选 SIM。读取和写入需要 Root 权限，换算频率无需授权。"
        Screen.SCAN -> "扫描范围按 SIM 管理。仅限制搜网范围，无法锁定某个 PCI。"
        Screen.APN -> "读取当前运营商的 APN。编辑前会保存原类型，系统专用 IMS 项受保护。"
        Screen.LOGS -> "可以按来源查看拒呼原因、IWLAN 网关错误和系统日志摘要。"
        else -> return
    }
    paragraph(tools, description)
    if (tab.isRadio || tab == Screen.CELLS)
        listRow(tools, R.drawable.ic_calculator, "频点查询", "无需授权") { open(Screen.CALCULATOR) }
    if (tab == Screen.CALLS) listRow(tools, R.drawable.ic_wifi, "Wi-Fi IPv6", "NetProxy 联动") { open(Screen.IPV6) }
    listRow(tools, R.drawable.ic_network, "网络详情", "无需授权") { open(Screen.NETWORK) }
    page.addView(tools)
}

internal fun MainActivity.addConnectionPrompt(parent: LinearLayout = page) {
    val panel = card()
    val header = row()
    pad(header, 0, 4, 0, 8)
    header.addView(symbol(if (rootReady) R.drawable.ic_sim else R.drawable.ic_access))
    val label = when {
        connecting -> "正在通过 ${accessLabel()} 读取"
        rootReady -> "没有启用的 SIM"
        connectionIssue.isNotEmpty() -> "手机服务未连接"
        else -> "连接手机服务"
    }
    header.addView(bold(label, 17), flex(start = 12))
    panel.addView(header)
    if (connecting) {
        paragraph(panel, "等待 SIM 和通话状态。可以先查看网络详情，或使用频点查询。")
    } else if (rootReady) {
        paragraph(panel, "${accessLabel()} 已连接。请确认 SIM 已启用，再刷新配置。")
        addButton(panel, "重新读取 SIM", false, this::refresh)
    } else {
        if (connectionIssue.isEmpty()) {
            paragraph(panel, "通过 Root 或 Shizuku 读取 SIM、WLAN 通话和小区信号。未授权也可记录默认网络和查询频点。")
        } else {
            paragraph(panel, connectionIssue, WARN).apply {
                maxLines = 3
                ellipsize = TextUtils.TruncateAt.END
                setOnClickListener { showHelp("连接未完成", connectionIssue) }
            }
        }
        addButton(panel, "选择授权方式", true, this::showAccess)
        if (tab == Screen.HOME) clickableRow(panel, getString(R.string.watch_try_demo), getString(R.string.watch_offline)) { open(Screen.EXAMPLE) }
    }
    parent.addView(panel)
}

internal fun MainActivity.renderSims(parent: LinearLayout, refresh: Boolean = false) {
    val card = card()
    val top = row()
    val title = bold("SIM 与通话").apply { isAccessibilityHeading = true }
    val time = text("读取于 $configReadTime", 12, MUTED)
    if (stackLabels) {
        val labels = column()
        labels.addView(title)
        labels.addView(time, fill(top = 4))
        top.addView(labels, flex())
    } else {
        top.addView(title, flex())
        top.addView(time)
    }
    if (refresh) top.addView(toolAction("刷新", this::refresh))
    else top.addView(toolAction(accessLabel(), this::showAccess).apply {
        contentDescription = "${accessLabel()} 已连接，切换授权方式"
    })
    card.addView(top)
    for (i in 0 until subscriptions.length()) {
        val sub = subscriptions.getJSONObject(i)
        if (i > 0) separator(card)
        card.addView(simStatusRow(sub))
    }
    if (subscriptions.length() == 2) {
        val comparison = SimCallComparison(subscriptions.getJSONObject(0), subscriptions.getJSONObject(1))
        val readAt = configReadTime
        separator(card)
        clickableRow(card, "双卡通话差异", comparison.summary) { showCallingComparison(comparison, readAt) }
    }
    parent.addView(card)
}

private fun MainActivity.simStatusRow(sub: JSONObject): LinearLayout {
    val subId = sub.getInt("subId")
    val wfc = sub.optJSONObject("wfc")
    val voice = wfc?.opt("iwlanVoiceAvailable") as? Boolean
    val ims = wfc?.opt("imsRegistered") as? Boolean
    val enabled = wfc?.opt("enabled") as? Boolean
    val status = when {
        voice == true -> "WLAN 语音可用"
        enabled == false -> "WLAN 通话已关"
        voice == false -> "WLAN 语音不可用"
        else -> "通话状态未知"
    }
    val sim = row().apply {
        minimumHeight = dp(68)
        background = ripple(Color.TRANSPARENT, false)
        isFocusable = true
        pad(this, 0, 8, 0, 8)
        setOnClickListener {
            selectSim(subId)
            open(Screen.CALLS)
        }
    }
    val active = subId == selectedSub
    val slot = sub.optInt("slot") + 1
    val slotMark = badge("$slot", if (active) GREEN else MUTED, if (active) TINT else SOFT)
    slotMark.contentDescription = "SIM $slot" + if (active) "，当前选择" else ""
    slotMark.textSize = 16f
    pad(slotMark, 0, 0, 0, 0)
    sim.addView(slotMark, square(if (stackLabels) 40 else 36))
    val content = column()
    content.addView(bold(sub.optString("displayName", "SIM $slot"), 15).apply {
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    })
    val imsLabel = when (ims) {
        true -> wfc.activeImsPath?.let { "IMS · $it" } ?: "IMS 已注册"
        false -> "IMS 未注册"
        null -> "IMS 未读取"
    }
    content.addView(text(imsLabel, 13, MUTED), fill(top = 4))
    sim.addView(content, flex(start = 10))
    val statusLabel = text(status, 13, if (voice == true) GREEN else if (enabled == true) WARN else MUTED)
    if (stackLabels) content.addView(statusLabel, fill(top = 3))
    else {
        statusLabel.maxWidth = dp(130)
        statusLabel.gravity = Gravity.END
        sim.addView(statusLabel)
    }
    sim.addView(icon(R.drawable.ic_chevron_right, MUTED), square(18).apply { marginStart = dp(5) })
    return sim
}

internal fun MainActivity.addWifiSummary() {
    val panel = row().apply {
        background = ripple(SURFACE, false, 22)
        minimumHeight = dp(84)
        pad(this, 16, 14, 14, 14)
        isFocusable = true
        setOnClickListener { open(Screen.IPV6) }
    }
    panel.addView(symbol(R.drawable.ic_wifi))
    val labels = column()
    labels.addView(bold("Wi-Fi IPv6", 16))
    val mode = text("", 13, MUTED)
    labels.addView(mode, fill(top = 4))
    panel.addView(labels, flex(start = 12))
    val status = badge("")
    panel.addView(status)
    panel.addView(icon(R.drawable.ic_chevron_right, MUTED), square(18).apply { marginStart = dp(6) })
    bindWifi = {
        val selected = WifiIpv6Service.mode(this)
        mode.text = selected.label
        val actual = WifiIpv6Service.wifiEnabled
        status.text = when (actual) {
            true -> "已开启"
            false -> "已关闭"
            null -> when {
                WifiIpv6Service.reading.paused -> "已暂停"
                WifiIpv6Service.reading.checking -> "核对中"
                selected == WifiIpv6Mode.SYSTEM -> "未读取"
                else -> "待确认"
            }
        }
        val warning = WifiIpv6Service.reading.warning
        val color = if (warning) WARN else if (actual == null) MUTED else GREEN
        status.setTextColor(color)
        status.background = surface(if (warning) WARN_TINT else if (actual == null) SOFT else TINT, false, 25)
    }
    bindWifi?.invoke()
    page.addView(panel, fill(top = 12))
}

internal fun MainActivity.openSystem(action: String) {
    try {
        startActivity(Intent(action))
    } catch (_: Exception) {
        showError("无法打开此页面，请在系统设置中查找。")
    }
}

internal fun MainActivity.renderSettings() {
    val device = card(top = 0)
    val top = row()
    val mark = android.widget.ImageView(this).apply { setImageResource(R.drawable.ic_brand) }
    top.addView(mark, square(52))
    val summary = column()
    summary.addView(bold("Pixel 助手 4", 20))
    summary.addView(text("${Build.MODEL}  ·  Android ${Build.VERSION.RELEASE}", 13, MUTED), fill(top = 4))
    top.addView(summary, flex(start = 14))
    top.addView(badge(appVersion))
    pad(top, 0, 8, 0, 6)
    device.addView(top)
    clickableRow(device, "设备维护", "电池、Root 与 OTA") { open(Screen.DEVICE) }
    clickableRow(device, "设备与权限", "查看适配条件", this::showDeviceSupport)
    listRow(device, R.drawable.ic_access, "授权方式", if (connecting) "读取中" else if (rootReady) "${accessLabel()} 已连接" else "未连接", this::showAccess)
    page.addView(device)

    val net = card()
    heading(net, "网络与隐私")
    listRow(net, R.drawable.ic_pulse, "网络体检", "Google、DNS 与 WebRTC") { open(Screen.HEALTH) }
    listRow(net, R.drawable.ic_tune, "NetProxy 控制", "节点与模式") { open(Screen.PROXY) }
    listRow(net, R.drawable.ic_wifi, "Wi-Fi IPv6", WifiIpv6Service.mode(this).label) { open(Screen.IPV6) }
    listRow(net, R.drawable.ic_clock, "网络场景", if (SceneService.running) "运行中" else "自动与手动") { open(Screen.SCENES) }
    listRow(net, R.drawable.ic_shield, "Tailscale 出口", "VPN 与节点") { open(Screen.TAIL) }
    listRow(net, R.drawable.ic_nav_apn, "应用网络", "流量与名单") { open(Screen.TRAFFIC) }
    listRow(net, R.drawable.ic_history, "网络操作记录", "核对与撤销") { open(Screen.JOURNAL) }
    page.addView(net)

    val access = card()
    heading(access, "采集与配置")
    listRow(access, R.drawable.ic_nav_cells, "长期采集", if (WatchService.current != null) "采集中" else "网络、IMS 与信号") { open(Screen.WATCH) }
    listRow(access, R.drawable.ic_shield, "配置保留与恢复", if (globalSettings.enabled) "已开启" else "未开启", this::showGlobalSettings)
    listRow(access, R.drawable.ic_history, "修改与恢复", "通话与无线电", this::openRecovery)
    listRow(access, R.drawable.ic_lock, "加密备份", "预设与场景", this::privateBackup)
    listRow(access, R.drawable.ic_save, "预设管理", "导入与备份") { open(Screen.PRESETS) }
    page.addView(access)
    val preferences = card()
    heading(preferences, "显示与通知")
    listRow(preferences, R.drawable.ic_info, "后台任务通知", "管理", this::configureNotifications)
    listRow(preferences, R.drawable.ic_edit, "首页常用工具", "编辑", this::editShortcuts)
    listRow(preferences, R.drawable.ic_overview, "桌面小组件", "网络与 IPv6", this::requestNetworkWidget)
    listRow(preferences, R.drawable.ic_theme, "外观", themeLabel()) { chooseTheme() }
    listRow(preferences, R.drawable.ic_info, "关于与隐私", "") { showAbout() }
    page.addView(preferences)
}

private val themes = listOf("跟随系统", "浅色", "深色")
private fun MainActivity.themeLabel() = themes[getPreferences(0).getInt("appearance", 0)]

private fun MainActivity.chooseTheme() {
    val prefs = getPreferences(0)
    val current = prefs.getInt("appearance", 0)
    AlertDialog.Builder(this).setTitle("外观").setSingleChoiceItems(themes.toTypedArray(), current) { dialog, which ->
        dialog.dismiss()
        if (which == current) return@setSingleChoiceItems
        val modes = intArrayOf(android.app.UiModeManager.MODE_NIGHT_AUTO, android.app.UiModeManager.MODE_NIGHT_NO,
            android.app.UiModeManager.MODE_NIGHT_YES)
        prefs.edit().putInt("appearance", which).apply()
        getSystemService(android.app.UiModeManager::class.java).setApplicationNightMode(modes[which])
        render()
    }.setNegativeButton("取消", null).show()
}

private fun MainActivity.showAbout() {
    val body = column()
    heading(body, "Pixel 助手 $appVersion")
    paragraph(body, "适配 Pixel 9 Pro 的网络和通话工具，支持 Android 13 及以上。基带修改受设备型号、SKU 和基带接口限制。")
    heading(body, "数据与联网")
    paragraph(body, "默认使用本机信息。网络体检会在每次确认后向所选服务发起请求，对方可看到来源 IP。原始地址只在体检页临时显示。NetProxy 通过直接 Root 进程访问本机管理接口，密钥不会传给界面。")
    paragraph(body, "工作记录和预设保存在本机。建议分享诊断文件前先预览内容。卸载应用前，请先恢复需要撤销的修改，并将 Wi-Fi IPv6 切回跟随系统。")
    heading(body, "开源与反馈")
    paragraph(body, "Pixel 助手采用 GPL-3.0 许可。Kotlin 标准库、Shizuku API、AndroidX Annotation 和 Lucide 图标保留各自许可。许可证随 APK 提供。")
    listRow(body, R.drawable.ic_edit, "问题反馈与项目源码", "GitHub", this::showFeedback)
    showPanel("关于与隐私", body)
}
