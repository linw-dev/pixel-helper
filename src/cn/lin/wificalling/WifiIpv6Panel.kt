package cn.lin.wificalling

import android.Manifest
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal fun MainActivity.renderWifiIpv6() {
    val service = WifiIpv6Service
    val summary = card(top = 0)
    val title = row()
    title.addView(symbol(R.drawable.ic_wifi))
    title.addView(bold("wlan0 · 网卡状态", 16), flex(start = 12))
    val refresh = iconButton(R.drawable.ic_refresh, "重新检查 Wi-Fi IPv6") { readWifiState() }
    title.addView(refresh)
    summary.addView(title)
    val statusLine = row()
    val actual = bold("", 28)
    statusLine.addView(actual, flex())
    val manual = Switch(this)
    manual.contentDescription = "手动切换 Wi-Fi IPv6"
    manual.minimumWidth = dp(60)
    manual.minimumHeight = dp(48)
    manual.gravity = Gravity.CENTER
    statusLine.addView(manual)
    summary.addView(statusLine, fill(top = 8))
    val status = paragraph(summary, "")
    val time = text("", 12, MUTED)
    summary.addView(time)
    val connect = button("通过直接 Root 读取网卡", true) { readWifiState() }
    addFull(summary, connect)
    page.addView(summary)

    val controls = card()
    heading(controls, "控制方式")
    val options = mutableMapOf<WifiIpv6Mode, Pair<LinearLayout, RadioButton>>()
    fun option(mode: WifiIpv6Mode, name: String, detail: String) {
        val entry = row().apply {
            minimumHeight = dp(66)
            pad(this, 0, 9, 0, 9)
            background = ripple(Color.TRANSPARENT, false)
            isFocusable = true
            contentDescription = "$name，$detail"
            setOnClickListener {
                if (mode != service.mode(this@renderWifiIpv6)) confirmWifiMode(mode)
            }
        }
        val caption = column()
        caption.addView(bold(name, 15))
        caption.addView(text(detail, 13, MUTED), fill(top = 4))
        entry.addView(caption, flex())
        val selected = RadioButton(this)
        selected.isClickable = false
        selected.isFocusable = false
        selected.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        entry.addView(selected, square(36).apply { marginStart = dp(8) })
        controls.addView(entry)
        options[mode] = entry to selected
    }
    option(WifiIpv6Mode.SYSTEM, "跟随系统", "释放助手的控制，恢复同一网卡的原值")
    option(WifiIpv6Mode.LINKED, "NetProxy 联动", "仅在「代理（仅 IPv4）」模式下关闭")
    option(WifiIpv6Mode.ON, "手动开启", "持续开启，不跟随代理模式")
    option(WifiIpv6Mode.OFF, "手动关闭", "持续关闭，不跟随代理模式")
    separator(controls)
    listRow(controls, R.drawable.ic_tune, "NetProxy 控制", "模式与策略组") { open(Screen.PROXY) }
    listRow(controls, R.drawable.ic_shield, "NetProxy 检查", "只读本机状态", this::showNetProxyCheck)
    page.addView(controls)

    val fallback = card()
    val protect = toggle(fallback, "联动异常时关闭 IPv6", service.protect(this))
    val protectionSummary = paragraph(fallback, "")
    page.addView(fallback)

    val tile = card()
    listRow(tile, R.drawable.ic_tune, "添加到快捷设置", "Wi-Fi IPv6", this::requestWifiTile)
    paragraph(tile, "手动或联动期间，已读到网卡状态时点按磁贴即可确认切换。长按进入此页。")
    listRow(tile, R.drawable.ic_overview, "添加桌面小组件", "网络与 IPv6", this::requestNetworkWidget)
    paragraph(tile, "显示控制方式和上次状态时间。点右侧检查连接，拉高后可使用更多工具。")
    page.addView(tile)

    val privacy = card()
    heading(privacy, "作用范围")
    val address = paragraph(privacy, "")
    paragraph(privacy, "只控制 wlan0，影响使用该网卡的所有应用。不会禁用移动数据的 IPv6，也不会屏蔽 IPv4。")
    listRow(privacy, R.drawable.ic_network, "网络详情", "地址与最近变化") { open(Screen.NETWORK) }
    page.addView(privacy)
    val behavior = card()
    heading(behavior, "后台运行")
    paragraph(behavior, "手动和联动模式会在重启首次解锁后继续。Wi-Fi 连接变化时重新核对，联动约每 4 秒检查代理，手动约每 15 秒复查网卡。没有 wlan0 时跳过代理查询。网络切换时仍可能短暂暴露地址。")
    val notices = listRow(behavior, R.drawable.ic_info, "状态通知", "") { configureNotifications() }
    val noticeState = text("", 13, MUTED)
    notices.addView(noticeState, notices.childCount - 1)
    paragraph(behavior, "允许通知后，后台控制暂停时会留下提醒，点开可检查直接 Root 授权。")
    page.addView(behavior)

    var binding = false
    manual.setOnCheckedChangeListener { _, enabled ->
        if (binding) return@setOnCheckedChangeListener
        binding = true
        manual.isChecked = service.wifiEnabled == true
        binding = false
        if (service.wifiEnabled != null && enabled != service.wifiEnabled && !busy)
            confirmWifiMode(if (enabled) WifiIpv6Mode.ON else WifiIpv6Mode.OFF)
    }
    protect.setOnCheckedChangeListener { _, enabled ->
        if (binding) return@setOnCheckedChangeListener
        binding = true
        protect.isChecked = service.protect(this)
        binding = false
        val description = if (enabled)
            "只要无法确认 NetProxy 状态，就关闭 Wi-Fi IPv6。即使本次还没有成功连接代理，也可能影响 Wi-Fi 通话或仅支持 IPv6 的网络。"
        else "暂时无法读取时维持上次选择。持续至少 8 秒且连续 3 次无法确认后，助手会恢复网卡原值，可能再次出现公网 IPv6。"
        AlertDialog.Builder(this).setTitle(if (enabled) "异常时关闭 IPv6？" else "恢复默认联动行为？")
            .setMessage(description).setNegativeButton("取消", null).setPositiveButton("确认") { _, _ ->
                service.setProtection(this, enabled)
                bindWifi?.invoke()
            }.show()
    }
    bindWifi = {
        binding = true
        val selected = service.mode(this)
        val reading = service.reading
        val enabled = reading.enabled
        val verified = directWifiReady || (!root.usesShizuku() && rootReady) ||
            enabled != null || reading.waitingForWifi
        val canChange = !busy && !reading.checking
        actual.text = when {
            reading.checking -> "正在检查"
            reading.paused -> "控制已暂停"
            enabled == true -> "已开启"
            enabled == false -> "已关闭"
            reading.warning -> "未能确认"
            verified && reading.reason.isNotEmpty() -> "等待网卡"
            else -> "尚未读取"
        }
        actual.setTextColor(if (reading.warning) WARN else INK)
        status.text = when {
            reading.reason.isNotEmpty() -> reading.reason
            selected != WifiIpv6Mode.SYSTEM -> "已保留控制方式，等待后台核对。"
            verified -> "点击刷新，读取当前 Wi-Fi 网卡状态。"
            else -> "需要直接 Root，与 SIM 配置和 Shizuku 授权相互独立。"
        }
        status.setTextColor(if (reading.warning) WARN else MUTED)
        time.visibility = if (enabled != null && service.changedAt > 0) View.VISIBLE else View.GONE
        if (time.visibility == View.VISIBLE) {
            val at = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(service.changedAt))
            time.text = if (selected == WifiIpv6Mode.SYSTEM) "读取于 $at" else "状态更新于 $at"
        }
        manual.visibility = if (enabled == null) View.GONE else View.VISIBLE
        manual.isChecked = enabled == true
        manual.isEnabled = canChange && verified
        refresh.visibility = if (verified && !reading.paused) View.VISIBLE else View.GONE
        refresh.isEnabled = canChange
        connect.visibility = if ((!verified || reading.paused) && !reading.checking) View.VISIBLE else View.GONE
        connect.text = if (selected != WifiIpv6Mode.SYSTEM) "重新连接直接 Root" else "通过直接 Root 读取网卡"
        connect.isEnabled = canChange
        for ((mode, pair) in options) {
            val (entry, indicator) = pair
            val chosen = selected == mode
            entry.isSelected = chosen
            entry.stateDescription = if (chosen) "已选" else "未选"
            entry.isEnabled = canChange && (mode == WifiIpv6Mode.SYSTEM || verified)
            entry.alpha = if (entry.isEnabled || chosen) 1f else .52f
            indicator.isChecked = chosen
        }
        fallback.visibility = if (selected == WifiIpv6Mode.LINKED) View.VISIBLE else View.GONE
        protect.isChecked = service.protect(this)
        protect.isEnabled = canChange && verified
        protectionSummary.text = if (protect.isChecked) "无法确认代理状态时也关闭 IPv6。明确停止代理或切到其他模式后恢复原值。"
            else "短暂重载时保持上次状态。连续 3 次读取失败且持续至少 8 秒后，暂停联动并恢复网卡原值。"
        noticeState.text = if (WifiNotifications.enabled(this)) "已允许" else "未允许"
        binding = false
    }
    bindNetwork = { state ->
        val wifi = when (state.wifi) {
            Ipv6Scope.GLOBAL -> "wlan0 已分配全局 IPv6，浏览器可能通过 WebRTC 获取。"
            Ipv6Scope.LOCAL, Ipv6Scope.NONE -> "当前 wlan0 未见全局 IPv6，浏览器候选地址仍需单独确认。"
            null -> "Android 暂未提供 wlan0 的地址，无法判断当前暴露情况。"
        }
        val mobile = state.mobile == Ipv6Scope.GLOBAL
        address.text = wifi + if (mobile) "移动网络仍有全局 IPv6。" else ""
        address.setTextColor(if (state.wifi == Ipv6Scope.GLOBAL || mobile) WARN else INK)
    }
    bindNetwork?.invoke(network.state)
    bindWifi?.invoke()
}

internal fun MainActivity.offerWifiSwitch() {
    // External intents never supply the desired mode or apply a change on their own.
    if (tab != Screen.IPV6 || WifiIpv6Service.mode(this) == WifiIpv6Mode.SYSTEM) return
    val actual = WifiIpv6Service.wifiEnabled ?: return
    confirmWifiMode(if (actual) WifiIpv6Mode.OFF else WifiIpv6Mode.ON)
}

internal fun MainActivity.confirmWifiMode(mode: WifiIpv6Mode) {
    if (busy) return
    val current = WifiIpv6Service.mode(this)
    val action = when (mode) {
        WifiIpv6Mode.ON -> "手动开启"
        WifiIpv6Mode.OFF -> "手动关闭"
        WifiIpv6Mode.LINKED -> "开启联动"
        WifiIpv6Mode.SYSTEM -> "跟随系统"
    }
    val explanation = when (mode) {
        WifiIpv6Mode.ON, WifiIpv6Mode.OFF -> {
            val stop = if (current == WifiIpv6Mode.LINKED) "这会退出 NetProxy 联动。" else ""
            val impact = if (mode == WifiIpv6Mode.ON) "浏览器可能再次通过 WebRTC 获取 Wi-Fi 公网 IPv6 地址。"
                else "可能中断 Wi-Fi 通话，或使仅支持 IPv6 的网络无法连接。"
            stop + "切换代理、重连 Wi-Fi 或重启解锁后仍保持手动选择，直到你重新开启联动或选择跟随系统。\n\n" + impact
        }
        WifiIpv6Mode.LINKED -> {
            val failure = if (WifiIpv6Service.protect(this)) "无法确认代理状态时也关闭 IPv6。"
                else "连续 3 次读取失败且持续至少 8 秒后恢复原值。"
            "结束手动保持。NetProxy 处于「代理（仅 IPv4）」时关闭 IPv6，明确停止或切换模式后恢复原值。$failure\n\n可能中断 Wi-Fi 通话或仅支持 IPv6 的连接。"
        }
        WifiIpv6Mode.SYSTEM -> "结束手动保持或联动，停止后台控制。助手会尝试恢复接管前同一网卡的原值。若原先已关闭，IPv6 将维持关闭。"
    }
    AlertDialog.Builder(this).setTitle("$action · Wi-Fi IPv6")
        .setMessage("$explanation\n\n仅作用于 wlan0，影响该 Wi-Fi 上的所有应用。")
        .setNegativeButton("取消", null).setPositiveButton(action) { _, _ ->
            if (WifiIpv6Service.mode(this) != current || WifiIpv6Service.reading.checking) {
                message("控制方式已变化，请核对后重试。", true)
            } else if (!busy) {
                NetworkJournal.add(this, "Wi-Fi IPv6 · 控制方式", "${current.label} → ${mode.label}",
                    org.json.JSONObject().put("kind", "wifi").put("before", mode.name).put("after", current.name))
                WifiIpv6Service.setMode(this, mode)
                if (tab == Screen.JOURNAL) render()
            }
        }.show()
}

internal fun MainActivity.configureNotifications() {
    val permission = Manifest.permission.POST_NOTIFICATIONS
    val prefs = getPreferences(Context.MODE_PRIVATE)
    if (checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED && !prefs.getBoolean("askedForNotice", false)) {
        prefs.edit().putBoolean("askedForNotice", true).apply()
        requestPermissions(arrayOf(permission), 310)
        return
    }
    try {
        startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
    } catch (_: Exception) {
        showError("请在系统设置中打开 Pixel 助手 4 的通知。")
    }
}
