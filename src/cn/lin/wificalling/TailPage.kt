package cn.lin.wificalling

import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.provider.Settings
import android.text.InputFilter
import android.widget.EditText

private const val TAIL = "com.tailscale.ipn"
private const val CONNECT = "$TAIL.CONNECT_VPN"
private const val DISCONNECT = "$TAIL.DISCONNECT_VPN"
private const val EXIT = "$TAIL.USE_EXIT_NODE"

private fun MainActivity.tailIntent(action: String): Intent? {
    val intent = Intent(action).setPackage(TAIL)
    val receiver = packageManager.queryBroadcastReceivers(intent, PackageManager.ResolveInfoFlags.of(0))
        .singleOrNull { it.activityInfo.exported && it.activityInfo.packageName == TAIL } ?: return null
    return intent.setClassName(TAIL, receiver.activityInfo.name)
}

internal fun MainActivity.renderTail() {
    val installed = runCatching { packageManager.getPackageInfo(TAIL, PackageManager.PackageInfoFlags.of(0)) }.getOrNull()
    val top = card(0)
    if (installed == null) {
        heading(top, "未找到 Tailscale")
        paragraph(top, "安装并登录官方客户端后，可请求连接 VPN 和切换出口节点。")
    } else {
        toolSectionHeader(top, "Tailscale · ${installed.versionName}", "打开应用") { launchClient(TAIL) }
    }
    val status = bold("", 21)
    top.addView(status, fill(3, 5))
    val route = value(top, "默认路由", "")
    val system = value(top, "系统验证", "")
    val cm = getSystemService(ConnectivityManager::class.java)
    bindNetwork = { state ->
        val owner = cm.getNetworkCapabilities(cm.activeNetwork)?.ownerUid
        status.text = when {
            state.transport != Transport.VPN -> "默认网络 · ${state.transport.label}"
            owner != null && owner >= 0 && owner == installed?.applicationInfo?.uid -> "Tailscale VPN"
            else -> "VPN · 未确认所属应用"
        }
        route.text = state.link?.routeLabel ?: "未知"
        system.text = state.connection.label
    }
    bindNetwork?.invoke(network.state)
    paragraph(top, "这里显示 Android 的默认网络。VPN 已连接不能证明某个出口节点正在使用，请在 Tailscale 里核对。")
    if (installed != null) {
        val buttons = row()
        buttons.addView(button("请求连接", true) { confirmTail(CONNECT) }, flex())
        buttons.addView(button("请求断开", false) { confirmTail(DISCONNECT) }, flex(start = 8))
        top.addView(buttons, fill(8))
    }
    page.addView(top)
    if (installed != null) tailExits()
    val tools = card()
    listRow(tools, R.drawable.ic_network, "系统 VPN 设置", "") { openSystem(Settings.ACTION_VPN_SETTINGS) }
    listRow(tools, R.drawable.ic_pulse, "检查出口", "网络体检") { open(Screen.HEALTH) }
    listRow(tools, R.drawable.ic_tune, "NetProxy 控制", "检查入站后端") { open(Screen.PROXY) }
    page.addView(tools)
}

private fun MainActivity.tailExits() {
    val card = card()
    heading(card, "使用出口节点")
    if (tailIntent(EXIT) == null) {
        paragraph(card, "当前客户端没有提供可用的出口切换入口。请直接打开 Tailscale 选择。", WARN)
        page.addView(card)
        return
    }
    paragraph(card, "输入 Tailscale 中唯一且已获准作为出口的设备显示名，区分大小写。节点由 Tailscale 管理。")
    val prefs = getSharedPreferences("tailscale-prefs", android.content.Context.MODE_PRIVATE)
    val previous = prefs.getString("exit", "").orEmpty()
    val name = EditText(this).apply {
        inputStyle(this)
        hint = "设备显示名"
        isSingleLine = true
        isSaveEnabled = false
        filters = arrayOf(InputFilter.LengthFilter(150))
        setText(previous)
    }
    card.addView(name, fill(8))
    val lan = toggle(card, "允许访问本地局域网", prefs.getBoolean("lan", false))
    val remember = toggle(card, "在手机记住这次填写", previous.isNotEmpty())
    val request = button("预览出口请求", true) {
        val node = name.text.toString().trim()
        if (node.isNotEmpty()) confirmTail(EXIT, node, lan.isChecked, remember.isChecked)
    }
    request.isEnabled = previous.isNotEmpty()
    name.onTextChanged { request.isEnabled = it.isNotBlank() }
    addFull(card, request)
    clickableRow(card, "停止使用出口节点", "保留 VPN") { confirmTail(EXIT, "", false, previous.isNotEmpty()) }
    if (previous.isNotEmpty()) clickableRow(card, "清除记住的名称", "不改变连接") {
        prefs.edit().clear().apply()
        render()
    }
    page.addView(card)
}

private fun MainActivity.confirmTail(action: String, node: String = "", lan: Boolean = false, remember: Boolean = false) {
    val intent = tailIntent(action)
    if (intent == null) {
        showHelp("无法发送请求", "客户端没有提供对应入口，请打开 Tailscale 操作。")
        return
    }
    if (action == EXIT) intent.putExtra("exitNode", node).putExtra("allowLanAccess", lan)
    val label = when (action) {
        CONNECT -> "连接 Tailscale VPN"
        DISCONNECT -> "断开 Tailscale VPN"
        else -> if (node.isEmpty()) "停止使用出口节点" else "使用指定出口节点"
    }
    val message = buildString {
        if (node.isNotEmpty()) appendLine("$node · " + if (lan) "允许本地局域网" else "不允许本地局域网")
        append("请求交给 Tailscale 处理。此操作可能改变默认路由、DNS 和现有连接。")
        if (action == CONNECT) append("首次授权请在 Tailscale 中完成，其他 VPN 可能断开。")
        if (action == EXIT && node.isEmpty()) append("同时取消允许本地局域网的出口选项。")
        if (SceneService.running) append("助手将暂停自动场景。")
        append("\n\nNetProxy 仍按自己的设置运行。切换后请打开 Tailscale 确认结果。")
    }
    AlertDialog.Builder(this).setTitle(label).setMessage(message).setNegativeButton("取消", null)
        .setPositiveButton("发送请求") { _, _ ->
            SceneService.pause()
            try {
                sendBroadcast(intent)
                if (node.isNotEmpty()) {
                    val edit = getSharedPreferences("tailscale-prefs", android.content.Context.MODE_PRIVATE).edit()
                    if (remember) edit.putString("exit", node).putBoolean("lan", lan) else edit.clear()
                    edit.apply()
                }
                NetworkJournal.add(this, "Tailscale · 已发送请求", "$label。执行情况需在客户端核对。")
                render()
                message("请求已发送，请在 Tailscale 中核对。", false)
            } catch (_: SecurityException) {
                showError("Tailscale 未允许此请求，请打开客户端操作。")
            }
        }.show()
}
