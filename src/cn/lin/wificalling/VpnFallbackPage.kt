package cn.lin.wificalling

import android.app.AlertDialog
import android.provider.Settings
import android.view.View

internal fun MainActivity.renderVpnFallback() {
    val service = VpnFallbackService
    val status = card(0)
    val header = row()
    val title = bold("", 21).apply { isAccessibilityHeading = true }
    header.addView(title, flex())
    header.addView(toolAction("刷新") { service.refresh(this) })
    status.addView(header)
    val reason = paragraph(status, "")
    separator(status)
    val vpn = value(status, "Google VPN", "")
    val proxy = value(status, "NetProxy", "")
    val time = text("", 12, MUTED)
    status.addView(time, fill(top = 4, bottom = 4))
    val enable = button("开启自动兜底", true) {
        AlertDialog.Builder(this).setTitle("开启自动兜底？")
            .setMessage("助手将通过直接 Root 在后台检查连接。网络可用时，Google VPN 断开或暂停满 15 秒会启动 NetProxy。Google VPN 稳定恢复 10 秒后，助手只停止自己启动的代理。\n\n切换期间可能短暂直连。想让两者都停止时，请先暂停自动兜底。")
            .setNegativeButton("取消", null)
            .setPositiveButton("确认开启") { _, _ ->
                if (!service.enabled(this)) service.enable(this)
                bindFallback?.invoke()
            }.show()
    }
    val pause = button("暂停自动兜底", false) {
        service.pause(this)
        bindFallback?.invoke()
    }
    addFull(status, enable)
    addFull(status, pause)
    page.addView(status)

    val rules = card()
    heading(rules, "切换条件")
    value(rules, "断开 15 秒", "启动 NetProxy")
    value(rules, "重试 60 秒仍无隧道", "启动 NetProxy")
    value(rules, "恢复 10 秒", "停止助手启动的代理")
    paragraph(rules, "系统中暂停 Google VPN 也会被视为断开。等待期间可能短暂直连。")
    separator(rules)
    val airplane = toggle(rules, "飞行模式下允许已验证的 Wi-Fi 兜底", service.airplaneWifi(this))
    airplane.setOnCheckedChangeListener { _, checked -> service.setAirplaneWifi(this, checked) }
    val boot = toggle(rules, "开机解锁后继续自动兜底", service.boot(this))
    boot.setOnCheckedChangeListener { _, checked -> service.setBoot(this, checked) }
    paragraph(rules, "手动启停 NetProxy 会暂停自动兜底。暂停后保留当前连接，重启手机也不会自行开启。")
    page.addView(rules)

    val links = card()
    listRow(links, R.drawable.ic_history, "网络操作记录", "查看切换记录") { open(Screen.JOURNAL) }
    listRow(links, R.drawable.ic_shield, "系统 VPN 设置", "Google VPN") { openSystem(Settings.ACTION_VPN_SETTINGS) }
    listRow(links, R.drawable.ic_tune, "NetProxy 控制", "节点与模式") { open(Screen.PROXY) }
    page.addView(links)

    bindFallback = {
        val enabled = service.enabled(this)
        val reading = service.reading
        title.text = when {
            !enabled -> "自动兜底未开启"
            !service.running -> "等待后台启动"
            else -> "自动兜底已开启"
        }
        title.setTextColor(if (enabled && service.running && !reading.warning) GREEN else INK)
        reason.text = reading.reason.ifEmpty { "优先使用 Google VPN，断开后由 NetProxy 接替。" }
        reason.setTextColor(if (reading.warning) WARN else MUTED)
        vpn.text = reading.vpn.ifEmpty { "未读取" }
        proxy.text = reading.proxy.ifEmpty { "未读取" }
        time.text = if (reading.at > 0L) "上次核对  ${displayTime(reading.at, true)}" else "点击刷新，仅读取本机状态"
        enable.visibility = if (enabled) View.GONE else View.VISIBLE
        pause.visibility = if (enabled) View.VISIBLE else View.GONE
    }
    bindFallback?.invoke()
}
