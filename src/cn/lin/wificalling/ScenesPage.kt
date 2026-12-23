package cn.lin.wificalling

import android.Manifest
import android.app.AlertDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.text.InputFilter
import android.view.View
import android.widget.EditText
import org.json.JSONObject

internal fun MainActivity.renderScenes() {
    val rules = Scenes.read(this)
    val automatic = SceneService.selectedRules ?: rules.filter { it.automatic }
    val panel = card(0)
    val running = SceneService.running
    toolSectionHeader(panel, "自动场景", "操作记录") { open(Screen.JOURNAL) }
    panel.addView(bold(SceneService.description, 19, if (running) GREEN else INK), fill(4, 6))
    val now = if (automatic.isEmpty()) null else Scenes.observe(this, automatic)
    if (now != null) {
        val match = automatic.firstOrNull { it.matches(now) }
        paragraph(panel, "当前条件  ·  ${match?.name ?: "没有匹配的场景"}")
    }
    paragraph(panel, "从上到下只执行首个匹配项。手动切换代理会暂停自动场景。Wi-Fi IPv6 仍为「${WifiIpv6Service.mode(this).label}」。")
    if (running) {
        addButton(panel, "暂停并保留当前选择", false) { SceneService.pause() }
        addButton(panel, "停止并还原进入前的选择", false) { SceneService.restore() }
    } else if (automatic.isNotEmpty()) {
        addButton(panel, "预览并开启自动场景", true) { startScenes(automatic) }
    }
    page.addView(panel)
    val top = card()
    toolSectionHeader(top, "我的场景", "新建") { prepareScene() }
    if (rules.isEmpty()) {
        paragraph(top, "从本机 NetProxy 选择模式或节点，保存成常用组合。可以仅手动使用，也可以指定网络、漫游与时段。")
        addButton(top, "从 NetProxy 创建", true) { prepareScene() }
    } else {
        for ((index, rule) in rules.withIndex()) {
            if (index > 0) separator(top)
            val header = row()
            header.addView(bold(rule.name, 16), flex())
            header.addView(toolAction("应用") { useScene(rule) })
            header.addView(toolAction("管理") { manageScene(rules, index) })
            top.addView(header)
            val skipped = running && rule.automatic && rule !in automatic
            paragraph(top, rule.summary + if (skipped) " · 本次未开启" else "")
            paragraph(top, rule.effect, INK)
        }
    }
    page.addView(top)
    val help = card()
    listRow(help, R.drawable.ic_tune, "NetProxy 控制", "查看实际模式") { open(Screen.PROXY) }
    listRow(help, R.drawable.ic_wifi, "Wi-Fi IPv6", "手动优先") { open(Screen.IPV6) }
    listRow(help, R.drawable.ic_pulse, "网络体检", "检查切换结果") { open(Screen.HEALTH) }
    listRow(help, R.drawable.ic_info, "后台任务通知", "系统设置", this::configureNotifications)
    page.addView(help)
}

private fun MainActivity.manageScene(rules: List<SceneRule>, index: Int) {
    val rule = rules[index]
    val body = column()
    paragraph(body, rule.summary)
    if (rule.ssid.isNotEmpty()) value(body, "指定 Wi-Fi", rule.ssid)
    paragraph(body, rule.effect, INK)
    if (SceneService.running) paragraph(body, "编辑、排序或删除前，请先暂停本次自动场景。", WARN)
    else {
        addButton(body, "编辑", true) { prepareScene(index) }
        addButton(body, "复制为新场景", false) { prepareScene(-1, rule) }
        fun save(next: List<SceneRule>) {
            Scenes.save(this, next)
            detailPanel?.dismiss()
            render()
        }
        if (index > 0) clickableRow(body, "移到首位", "优先匹配") {
            save(listOf(rule) + rules.filterIndexed { i, _ -> i != index })
        }
        clickableRow(body, "删除场景", "不改变当前代理") {
            AlertDialog.Builder(this).setTitle("删除「${rule.name}」？").setNegativeButton("取消", null)
                .setPositiveButton("删除") { _, _ -> save(rules.filterIndexed { i, _ -> i != index }) }.show()
        }
    }
    showPanel(rule.name, body)
}

private fun MainActivity.prepareScene(index: Int = -1, copy: SceneRule? = null) {
    if (SceneService.running) {
        showError("请先暂停自动场景，再修改规则。")
        return
    }
    val rules = Scenes.read(this)
    runRead("读取可用模式与节点…", {
        proxyRequest(JSONObject().put("kind", "read"))
    }, { data ->
        proxyState = data
        val seed = rules.getOrNull(index) ?: copy?.copy(name = "${copy.name} 副本", trigger = "manual", ssid = "") ?:
            SceneRule("", mode = data.optString("saved"))
        editScene(data, rules, index, seed)
    })
}

private fun MainActivity.editScene(data: JSONObject, rules: List<SceneRule>, index: Int, seed: SceneRule) {
    val panel = column()
    val name = EditText(this).apply {
        inputStyle(this)
        isSingleLine = true
        hint = "场景名称"
        filters = arrayOf(InputFilter.LengthFilter(40))
        setText(seed.name)
    }
    panel.addView(name, fill(8, 6))
    val choices = column()
    panel.addView(choices)
    val ssid = EditText(this).apply {
        inputStyle(this)
        hint = "Wi-Fi 名称，留空匹配全部"
        isSingleLine = true
        isSaveEnabled = false
        setText(seed.ssid)
    }
    panel.addView(ssid, fill(6, 6))
    val fillSsid = clickableRow(panel, "使用当前 Wi-Fi", "需精确定位授权") {
        if (!Scenes.canLocate(this)) requestLocation()
        else {
            val current = Scenes.ssid(this)
            if (current != null) ssid.setText(current)
            else showHelp("未取得 Wi-Fi 名称", "请检查 Wi-Fi 连接和系统定位开关。")
        }
    }
    val extra = column()
    panel.addView(extra)
    var draft = seed
    val roaming = toggle(extra, "仅默认 SIM 漫游时", seed.roaming)
    val times = column()
    extra.addView(times)
    val errors = paragraph(panel, "", WARN)
    fun bind() {
        choices.removeAllViews()
        times.removeAllViews()
        val wifi = draft.trigger == "wifi"
        ssid.visibility = if (wifi) View.VISIBLE else View.GONE
        fillSsid.visibility = ssid.visibility
        extra.visibility = if (draft.automatic) View.VISIBLE else View.GONE
        clickableRow(choices, "基础模式", draft.mode.ifBlank { "保持" }) {
            val modes = listOf("") + data.getJSONArray("modes").strings()
            val labels = modes.map { it.ifEmpty { "保持" } }.toTypedArray()
            AlertDialog.Builder(this).setTitle("基础模式").setSingleChoiceItems(labels, modes.indexOf(draft.mode)) { dialog, i ->
                dialog.dismiss()
                draft = draft.copy(mode = modes[i])
                bind()
            }.show()
        }
        clickableRow(choices, "策略组与成员", if (draft.member.isEmpty()) "保持" else "${draft.group} / ${draft.member}") {
            val groups = data.optJSONArray("groups")?.objects().orEmpty().filter { it.optBoolean("selectable") }
            val options = listOf("保持") + groups.map { it.getString("tag") }
            AlertDialog.Builder(this).setTitle("策略组").setItems(options.toTypedArray()) { _, i ->
                if (i == 0) {
                    draft = draft.copy(group = "", member = "")
                    bind()
                } else {
                    val group = groups[i - 1]
                    val tags = group.getJSONArray("items").objects().map { it.getString("tag") }
                    val checked = if (draft.group == options[i]) tags.indexOf(draft.member) else -1
                    AlertDialog.Builder(this).setTitle(options[i])
                        .setSingleChoiceItems(tags.toTypedArray(), checked) { dialog, member ->
                            dialog.dismiss()
                            draft = draft.copy(group = options[i], member = tags[member])
                            bind()
                        }.setNegativeButton("取消", null).show()
                }
            }.show()
        }
        clickableRow(choices, "触发条件", SceneRule.triggers.getValue(draft.trigger)) {
            AlertDialog.Builder(this).setTitle("按默认网络匹配").setItems(SceneRule.triggers.values.toTypedArray()) { _, i ->
                draft = draft.copy(trigger = SceneRule.triggers.keys.elementAt(i))
                bind()
            }.show()
        }
        fun time(start: Boolean) {
            val minutes = if (start) draft.start else draft.end
            clickableRow(times, if (start) "开始" else "结束", SceneRule.time(minutes)) {
                TimePickerDialog(this, { _, h, m ->
                    val value = h * 60 + m
                    draft = if (start) draft.copy(start = value) else draft.copy(end = value)
                    bind()
                }, minutes / 60, minutes % 60, true).show()
            }
        }
        time(true)
        time(false)
        paragraph(times, if (draft.start == draft.end) "起止相同表示全天。" else if (draft.start > draft.end) "跨午夜，到次日结束。" else "按手机本地时间匹配。")
    }
    bind()
    addButton(panel, "保存场景", true) {
        val result = draft.copy(name = name.text.toString().trim(), roaming = draft.automatic && roaming.isChecked,
            start = if (draft.automatic) draft.start else 0, end = if (draft.automatic) draft.end else 0,
            ssid = if (draft.trigger == "wifi") ssid.text.toString() else "")
        val other = rules.filterIndexed { i, _ -> i != index }
        val issue = when {
            result.name.isBlank() -> "请输入名称。"
            result.ssid.toByteArray().size > 32 -> "Wi-Fi 名称不能超过 32 字节。"
            other.any { it.name == result.name } -> "该名称已存在，请换一个。"
            result.targets.isEmpty() -> "请选择要切换的模式或节点。"
            else -> ""
        }
        if (issue.isNotEmpty()) errors.text = issue
        else {
            Scenes.save(this, rules.toMutableList().apply { if (index < 0) add(result) else set(index, result) })
            detailPanel?.dismiss()
            render()
            message("已保存，尚未应用。", false)
        }
    }
    showPanel(if (index < 0) "新建场景" else "编辑场景", panel)
}

internal fun MainActivity.requestLocation() {
    requestPermissions(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION), 407)
}

private fun MainActivity.startScenes(rules: List<SceneRule>) {
    val body = column()
    paragraph(body, "只启用本次勾选的场景。条件稳定约 3.5 秒后，从上到下匹配第一项。网络或所需 Wi-Fi 名称不明时保持现状，休眠时可能延后。")
    val prediction = paragraph(body, "", GREEN)
    val options = rules.mapIndexed { index, rule ->
        val item = toggle(body, "${index + 1}  ${rule.name}", true)
        val ssid = if (rule.ssid.isEmpty()) "" else "「${rule.ssid}」"
        paragraph(body, "${rule.summary}$ssid\n${rule.effect}", INK)
        item
    }
    fun selected() = rules.filterIndexed { i, _ -> options[i].isChecked }
    val locationNotice = paragraph(body, "指定 Wi-Fi 需要开启系统定位并授予精确位置。名称在本机保存，可随场景导出到加密备份。")
    paragraph(body, "需要直接 Root。自动切换 NetProxy 可能短暂断网。退出匹配时恢复进入前的选择，手动修改或重启后需重新开启。", WARN)
    val start = button("开启本次自动场景", true) {
        val chosen = selected()
        val location = chosen.any { it.ssid.isNotEmpty() }
        when {
            location && !Scenes.canLocate(this) -> requestLocation()
            location && !getSystemService(android.location.LocationManager::class.java).isLocationEnabled ->
                showHelp("定位已关闭", "Android 需要开启系统定位才能提供 Wi-Fi 名称。")
            else -> {
                detailPanel?.dismiss()
                val intent = Intent(this, SceneService::class.java)
                    .putStringArrayListExtra(SceneService.SELECTED, ArrayList(chosen.map { it.name }))
                try { startForegroundService(intent) }
                catch (_: RuntimeException) { showError("无法启动自动场景，请检查后台使用限制。") }
            }
        }
    }
    addFull(body, start)
    fun preview() {
        val chosen = selected()
        start.isEnabled = chosen.isNotEmpty()
        locationNotice.visibility = if (chosen.any { it.ssid.isNotEmpty() }) View.VISIBLE else View.GONE
        val state = Scenes.observe(this, chosen)
        val matches = if (state != null) chosen.filter { it.matches(state) } else emptyList()
        prediction.text = when {
            chosen.isEmpty() -> "请选择至少一个场景。"
            state == null -> "暂时无法预判，等待网络或 Wi-Fi 名称。"
            matches.isEmpty() -> "当前条件下，没有场景会触发。"
            matches.size == 1 -> "按当前条件将匹配「${matches.first().name}」。"
            else -> "有 ${matches.size} 项符合，只执行排在前面的「${matches.first().name}」。"
        }
    }
    options.forEach { item -> item.setOnCheckedChangeListener { _, _ -> preview() } }
    preview()
    showPanel("检查自动场景", body)
}

private fun MainActivity.useScene(rule: SceneRule) {
    runRead("核对当前模式与节点…", {
        val data = proxyRequest(JSONObject().put("kind", "read"))
        val plan = SceneOwnership().plan(data.selections(), rule.targets)
        Scenes.verify(data, plan)
        data to plan
    }, { (data, plan) ->
        proxyState = data
        val body = column()
        heading(body, rule.name)
        for (step in plan) value(body, step.title, step.detail)
        if (plan.isEmpty()) paragraph(body, "当前选择和场景一致。")
        if (SceneService.running) paragraph(body, "手动应用会暂停本次自动场景。", WARN)
        if (plan.isNotEmpty() || SceneService.running) {
            paragraph(body, "保留 Wi-Fi IPv6「${WifiIpv6Service.mode(this).label}」。切换可能中断连接，每步可在网络记录中单独撤销。")
            addButton(body, "确认应用", true) {
                SceneService.pause()
                runTask("执行场景并核对…", { Scenes.run(this, rule.name, data, plan) }, { after ->
                    proxyState = after
                    if (WifiIpv6Service.mode(this) == WifiIpv6Mode.LINKED) WifiIpv6Service.refresh(this)
                    val differs = rule.mode.isNotEmpty() && rule.mode != after.optString("active")
                    message(if (differs) "已保存，实际模式不同，请核对 NetProxy 的网络策略。" else "已应用「${rule.name}」。", differs)
                })
            }
        }
        showPanel("场景预览", body)
    })
}
