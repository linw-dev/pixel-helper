package cn.lin.wificalling

import android.app.AlertDialog
import android.graphics.Color
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.WindowInsets
import android.widget.LinearLayout
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.ScrollView

private enum class Tool(
    val title: String, val shortTitle: String, val icon: Int, val keywords: String,
    val screen: Screen? = null
) {
    WIFI("Wi-Fi IPv6", "IPv6", R.drawable.ic_wifi, "NetProxy 代理 仅ipv4 手动 磁贴 下拉 快捷设置 WebRTC", Screen.IPV6),
    CHECK("连接检查", "连接检查", R.drawable.ic_pulse, "自检 前后 对照 对比 状态 网络 SIM 代理 变化 排查", Screen.CHECK),
    NETWORK("网络详情", "网络详情", R.drawable.ic_network, "连接 DNS 私人DNS 解析 地址 路由 最近变化 VPN WebRTC MTU NAT64", Screen.NETWORK),
    PROXY("NetProxy 检查", "代理检查", R.drawable.ic_shield, "代理 仅ipv4 出站模式 root 状态 WebRTC Google"),
    HEALTH("网络体检", "网络体检", R.drawable.ic_pulse, "Google DNS HTTPS WebRTC STUN 泄露 出口 IP 隐私 诊断 测试", Screen.HEALTH),
    SCENES("网络场景", "场景", R.drawable.ic_clock, "NetProxy 手动 预设 组合 模式 节点 代理", Screen.SCENES),
    WATCH("长期采集", "长期采集", R.drawable.ic_nav_cells, "网络采集 本机网络 默认网络 系统验证 网络切换 断网 热力图 覆盖 IMS 漫游 注册 时长 跨卡 ePDG 记录 时间轴 基站 频段 驻留 载波聚合 免Root 采集对比 CSV network recorder", Screen.WATCH),
    EXAMPLE("采集示例", "示例回放", R.drawable.ic_clock, "演示 体验 免授权 离线 免Root 回放 覆盖 IMS VoWiFi 网络示例 通话示例 demo replay examples", Screen.EXAMPLE),
    TRAFFIC("应用网络", "应用网络", R.drawable.ic_nav_apn, "App 流量 分应用 黑名单 白名单 绕过 代理 蜂窝 WiFi", Screen.TRAFFIC),
    TAIL("Tailscale", "Tailscale", R.drawable.ic_shield, "NetProxy VPN 组网 出口节点 分流 局域网 MagicDNS exit node", Screen.TAIL),
    DEVICE("设备维护", "设备维护", R.drawable.ic_settings, "OTA 升级 基带 兼容性 检查 Root 模块 状态 电池 充电 耗电 温度", Screen.DEVICE),
    CONTROLS("NetProxy 控制", "代理控制", R.drawable.ic_tune, "节点 策略组 模式 DNS 代理 仅IPv4 分组 选择 切换", Screen.PROXY),
    VPN_FALLBACK("Google VPN 兜底", "VPN 兜底", R.drawable.ic_shield, "NetProxy 自动切换 断线 备用 代理 谷歌 VPN by Google", Screen.VPN_FALLBACK),
    JOURNAL("网络操作记录", "网络记录", R.drawable.ic_history, "恢复 撤销 代理 场景 变化 记录", Screen.JOURNAL),
    COMPARE_IP("核对 WebRTC 地址", "地址核对", R.drawable.ic_shield, "IPv6 归属 泄露 泄漏 候选 ICE 本地 匹配"),
    CALL("WLAN 通话", "通话", R.drawable.ic_phone, "VoWiFi IMS VoLTE Wi-Fi Calling WFC 名称 漫游 配置", Screen.CALLS),
    NAME("WLAN 通话名称", "通话名称", R.drawable.ic_sim, "自定义 名字 运营商 显示"),
    DIAGNOSIS("WLAN 通话诊断", "通话诊断", R.drawable.ic_pulse, "WFC 拒呼 IMS 注册失败 报告"),
    CELL("小区监测", "小区", R.drawable.ic_nav_cells, "信号 采集 载波 邻区 比较 RSRP PCI", Screen.CELLS),
    BANDS("基带频段", "频段", R.drawable.ic_nav_radio, "LTE NR SA NSA 4G 5G 锁频 NV 预设", Screen.BANDS),
    CHANNEL("基带频点", "频点", R.drawable.ic_nav_frequency, "EARFCN SSB ARFCN 锁频 NV 预设", Screen.CHANNELS),
    SCAN("Android 扫描范围", "扫描范围", R.drawable.ic_tune, "自动选择 搜网 频段 频点 限制", Screen.SCAN),
    CALC("频点查询", "频点查询", R.drawable.ic_calculator, "计算 换算 频率 MHz 信道 EARFCN NR ARFCN GSCN 同步栅格 SSB", Screen.CALCULATOR),
    BAND_LOOKUP("频段速查", "频段速查", R.drawable.ic_nav_radio, "下行 范围 编号 band 查询"),
    APN("APN 类型", "APN", R.drawable.ic_nav_apn, "接入点 IMS 数据 网络", Screen.APN),
    LOGS("通话日志", "日志", R.drawable.ic_nav_logs, "错误 拒呼 IWLAN Shannon logcat 网关 SIP 403 IKE 9000 筛选 导出", Screen.LOGS),
    PRESETS("预设管理", "预设管理", R.drawable.ic_save, "草稿 保存 导出 备份 导入 文件 JSON 更名 频段 频点 扫描", Screen.PRESETS),
    BACKUP("加密备份", "加密备份", R.drawable.ic_lock, "口令 导入 导出 场景 预设 迁移"),
    HISTORY("修改与恢复", "修改记录", R.drawable.ic_history, "恢复原值 历史 备份 撤销", Screen.HISTORY),
    KEEP("配置保留与恢复", "配置保留", R.drawable.ic_shield, "开机 重启 持久 保存 一键恢复"),
    ACCESS("授权方式", "授权", R.drawable.ic_access, "Root Shizuku KernelSU 权限 连接"),
    SUPPORT("设备与权限", "设备权限", R.drawable.ic_info, "适配 机型 SKU 系统 基带 版本 固件 硬件 支持 授权"),
    FEEDBACK("问题反馈", "反馈", R.drawable.ic_edit, "GitHub issue bug 源码 开源 兼容性 环境信息"),
    WIDGET("桌面小组件", "小组件", R.drawable.ic_overview, "添加 主屏幕 Widget 网络 IPv6"),
    SETTINGS("设置", "设置", R.drawable.ic_settings, "外观 主题 深色 浅色 关于 隐私", Screen.SETTINGS);

    val lookup by lazy { normalize("$title $shortTitle $keywords") }
    val section get() = when (this) {
        WIFI, CHECK, NETWORK, COMPARE_IP, PROXY, CONTROLS, VPN_FALLBACK, JOURNAL, HEALTH, SCENES, TRAFFIC, TAIL -> "网络与隐私"
        CALL, NAME, DIAGNOSIS, APN, LOGS -> "通话与 SIM"
        CELL, BANDS, CHANNEL, SCAN, CALC, BAND_LOOKUP, PRESETS, WATCH, EXAMPLE -> "信号与无线电"
        BACKUP, HISTORY, KEEP, ACCESS, SUPPORT, FEEDBACK, WIDGET, SETTINGS, DEVICE -> "设备与配置"
    }
}

private fun normalize(value: String) = value.lowercase().filter { it.isLetterOrDigit() }

private val defaultTools = listOf(Tool.HEALTH, Tool.CONTROLS, Tool.SCENES, Tool.CALC)

private fun MainActivity.toolLabel(tool: Tool, short: Boolean = false) = when (tool) {
    Tool.WATCH -> getString(R.string.watch_title)
    Tool.EXAMPLE -> getString(R.string.watch_demo)
    else -> if (short) tool.shortTitle else tool.title
}

private fun MainActivity.shortcuts(): List<Tool> {
    val saved = getPreferences(0).getString("shortcuts", null) ?: return defaultTools
    val chosen = saved.split(',').mapNotNull { name -> Tool.entries.find { it.name == name } }.distinct()
    return (chosen + defaultTools).distinct().take(defaultTools.size)
}

private fun MainActivity.launch(tool: Tool) {
    if (busy) return
    when (tool) {
        Tool.COMPARE_IP -> showAddressCheck()
        Tool.PROXY -> showNetProxyCheck()
        Tool.BAND_LOOKUP -> showBandLookup(true)
        Tool.BACKUP -> privateBackup()
        Tool.KEEP -> showGlobalSettings()
        Tool.ACCESS -> showAccess()
        Tool.SUPPORT -> showDeviceSupport()
        Tool.FEEDBACK -> showFeedback()
        Tool.WIDGET -> requestNetworkWidget()
        Tool.NAME, Tool.DIAGNOSIS -> {
            if (!rootReady || sim() == null) {
                open(Screen.CALLS)
                return
            }
            if (tool == Tool.NAME) openWfcName() else readDiagnosis()
        }
        else -> open(checkNotNull(tool.screen))
    }
}

internal fun MainActivity.renderShortcuts() {
    val shortcuts = card()
    pad(shortcuts, 12, 4, 12, 12)
    val heading = row()
    pad(heading, 4, 0, 0, 0)
    heading.addView(bold("常用工具").apply { isAccessibilityHeading = true }, flex())
    heading.addView(toolAction("编辑", this::editShortcuts).apply { contentDescription = "编辑首页常用工具" })
    heading.addView(toolAction("全部") { openFinder(false) }.apply { contentDescription = "查看全部工具" })
    shortcuts.addView(heading)
    val colors = listOf(SKY to SKY_TINT, GREEN to TINT, IRIS to IRIS_TINT, WARN to WARN_TINT)
    val wide = stackLabels
    val cols = if (wide) 2 else 4
    val items = shortcuts()
    items.chunked(cols).forEachIndexed { group, entries ->
        val line = row()
        entries.forEachIndexed { position, tool ->
            val index = group * cols + position
            val tile = (if (wide) row() else column()).apply {
                if (!wide) gravity = Gravity.CENTER
                background = ripple(Color.TRANSPARENT, false, 16)
                contentDescription = toolLabel(tool)
                isFocusable = true
                setOnClickListener { launch(tool) }
                setOnLongClickListener { chooseShortcut(index); true }
                pad(this, 0, if (wide) 7 else 2, 0, 6)
            }
            tile.addView(symbol(tool.icon, colors[index].first, colors[index].second, if (wide) 40 else 46))
            val label = text(toolLabel(tool, short = true), 13, INK)
            if (!wide) label.gravity = Gravity.CENTER
            label.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            tile.addView(label, if (wide) flex(start = 8) else fill(top = 8))
            line.addView(tile, flex(start = if (wide && position > 0) 8 else 0))
        }
        shortcuts.addView(line)
    }
    if (Tool.WATCH !in items && WatchService.current == null) {
        separator(shortcuts)
        listRow(shortcuts, R.drawable.ic_clock, getString(R.string.watch_home), getString(R.string.watch_home_hint)) { open(Screen.WATCH) }
    }
    page.addView(shortcuts)
}

internal fun MainActivity.editShortcuts() {
    val names = shortcuts().mapIndexed { index, tool -> "${index + 1}    ${toolLabel(tool)}" }
    AlertDialog.Builder(this).setTitle("选择要更换的工具").setItems(names.toTypedArray()) { _, index ->
        chooseShortcut(index)
    }.setNegativeButton("完成", null).setNeutralButton("恢复默认") { _, _ ->
        getPreferences(0).edit().remove("shortcuts").apply()
        render()
        message("已恢复首页常用工具。", false)
    }.show()
}

private fun MainActivity.setShortcut(index: Int, next: Tool) {
    val current = shortcuts().toMutableList()
    val other = current.indexOf(next)
    if (other == index) return
    if (other >= 0) current[other] = current[index]
    current[index] = next
    getPreferences(0).edit().putString("shortcuts", current.joinToString(",") { it.name }).apply()
    if (tab == Screen.HOME) render()
    message("「${toolLabel(next)}」已放在首页第 ${index + 1} 位。", false)
}

private fun MainActivity.chooseShortcut(index: Int) {
    val names = Tool.entries.map { toolLabel(it) }.toTypedArray()
    AlertDialog.Builder(this).setTitle("常用工具 · 位置 ${index + 1}")
        .setSingleChoiceItems(names, shortcuts()[index].ordinal) { dialog, which ->
            dialog.dismiss()
            setShortcut(index, Tool.entries[which])
        }.setNegativeButton("取消", null).show()
}

private fun MainActivity.pin(tool: Tool) {
    val current = shortcuts()
    val names = current.mapIndexed { i, item -> "${i + 1}    ${toolLabel(item)}" }.toTypedArray()
    AlertDialog.Builder(this).setTitle("把「${toolLabel(tool)}」放到首页")
        .setSingleChoiceItems(names, current.indexOf(tool)) { dialog, index ->
            dialog.dismiss()
            setShortcut(index, tool)
        }.setNegativeButton("取消", null).show()
}

internal fun MainActivity.showSearch() = openFinder(true)

private fun MainActivity.openFinder(withKeyboard: Boolean) {
    if (busy && !endRead()) return
    val header = column()
    pad(header, 18, 16, 14, 4)
    val top = row()
    val input = EditText(this)
    inputStyle(input)
    input.typeface = android.graphics.Typeface.DEFAULT
    input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
    input.isSingleLine = true
    input.imeOptions = input.imeOptions or EditorInfo.IME_ACTION_SEARCH
    input.hint = "搜功能、频点或频段，如 n78"
    input.contentDescription = "搜索功能"
    top.addView(input, flex())
    header.addView(top)
    val scroll = ScrollView(this)
    val results = column()
    pad(results, 22, 0, 22, 14)
    scroll.addView(results)
    // Keep the editor inside the dialog's custom view so AlertDialog enables the IME.
    val content = column()
    content.addView(header)
    content.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
    val dialog = AlertDialog.Builder(this).setView(content).create()
    top.addView(iconButton(R.drawable.ic_close, "关闭搜索") { dialog.dismiss() })
    fun select(tool: Tool) {
        dialog.dismiss()
        launch(tool)
    }
    fun selectHit(hit: SpectrumHit) {
        dialog.dismiss()
        if (hit.band != null) showBandLookup(hit.mode == 0, hit.band)
        else openCalculator(hit.mode, hit.input)
    }
    val quick = column()
    results.addView(quick)
    val selected = if (rootReady) sim() else null
    val sections = mutableListOf<View>()
    if (!withKeyboard) sections.add(paragraph(results, "长按工具可以换到首页。"))
    val rows = linkedMapOf<Tool, LinearLayout>()
    for ((title, tools) in Tool.entries.groupBy { it.section }) {
        val section = bold(title, 14, GREEN).apply { isAccessibilityHeading = true }
        results.addView(section, fill(top = 14, bottom = 4))
        sections.add(section)
        for (tool in tools) {
            val detail = when (tool) {
                Tool.NAME, Tool.DIAGNOSIS -> if (selected == null) "需连接 SIM" else "SIM ${selected.optInt("slot") + 1}"
                Tool.CALC, Tool.BAND_LOOKUP, Tool.NETWORK, Tool.COMPARE_IP, Tool.PRESETS -> "无需授权"
                Tool.WIFI, Tool.VPN_FALLBACK -> "需直接 Root"
                else -> ""
            }
            rows[tool] = listRow(results, tool.icon, toolLabel(tool), detail) { select(tool) }.apply {
                setOnLongClickListener {
                    dialog.dismiss()
                    pin(tool)
                    true
                }
            }
        }
    }
    val empty = text("没有匹配的工具，换个关键词试试。", 14, MUTED)
    pad(empty, 0, 25, 0, 35)
    results.addView(empty)
    var matches = emptyList<Tool>()
    var hits = emptyList<SpectrumHit>()
    fun filter(query: String) {
        val terms = query.trim().split(' ').map(::normalize).filter { it.isNotEmpty() }
        hits = SpectrumSearch.find(query)
        quick.removeAllViews()
        for (hit in hits) {
            val icon = if (hit.band == null) R.drawable.ic_calculator else R.drawable.ic_nav_radio
            listRow(quick, icon, hit.title, hit.detail) { selectHit(hit) }
        }
        for (section in sections) section.visibility = if (query.isBlank()) View.VISIBLE else View.GONE
        matches = rows.keys.filter { tool ->
            (tool != Tool.CALC || hits.isEmpty()) && terms.all { it in tool.lookup }
        }
        for ((tool, row) in rows) row.visibility = if (tool in matches) View.VISIBLE else View.GONE
        empty.visibility = if (matches.isEmpty() && hits.isEmpty()) View.VISIBLE else View.GONE
        scroll.scrollTo(0, 0)
    }
    input.onTextChanged(::filter)
    input.setOnEditorActionListener { _, action, _ ->
        if (action != EditorInfo.IME_ACTION_SEARCH || matches.size + hits.size != 1) false
        else {
            if (hits.isNotEmpty()) selectHit(hits.first()) else select(matches.first())
            true
        }
    }
    filter("")
    val keyboard = if (withKeyboard) WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
        else WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
    dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or keyboard)
    dialog.window?.setGravity(Gravity.TOP)
    dialog.show()
    dialog.window?.setLayout(minOf(windowManager.currentWindowMetrics.bounds.width(), dp(620)), -2)
    if (withKeyboard) {
        input.requestFocus()
        input.post { dialog.window?.insetsController?.show(WindowInsets.Type.ime()) }
    }
}
