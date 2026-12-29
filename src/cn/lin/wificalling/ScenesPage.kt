package cn.lin.wificalling

import android.Manifest
import android.app.AlertDialog
import android.text.InputFilter
import android.widget.EditText
import org.json.JSONObject

internal fun MainActivity.renderScenes() {
    val rules = Scenes.read(this)
    val top = card(0)
    toolSectionHeader(top, "我的场景", "新建") { prepareScene() }
    paragraph(top, "保存常用的 NetProxy 模式和节点组合。预览并确认后才会应用，Wi-Fi IPv6 保持当前设置。")
    if (rules.isEmpty()) {
        addButton(top, "从 NetProxy 创建", true) { prepareScene() }
    } else {
        for ((index, rule) in rules.withIndex()) {
            if (index > 0) separator(top)
            val header = row()
            header.addView(bold(rule.name, 16), flex())
            header.addView(toolAction("预览") { useScene(rule) })
            header.addView(toolAction("管理") { manageScene(rules, index) })
            top.addView(header)
            if (rule.trigger != "manual") paragraph(top, rule.summary)
            paragraph(top, rule.effect, INK)
        }
    }
    page.addView(top)
    val help = card()
    listRow(help, R.drawable.ic_tune, "NetProxy 控制", "查看实际模式") { open(Screen.PROXY) }
    listRow(help, R.drawable.ic_wifi, "Wi-Fi IPv6", "手动设置") { open(Screen.IPV6) }
    listRow(help, R.drawable.ic_pulse, "网络体检", "检查切换结果") { open(Screen.HEALTH) }
    listRow(help, R.drawable.ic_history, "网络操作记录", "核对与撤销") { open(Screen.JOURNAL) }
    page.addView(help)
}

private fun MainActivity.manageScene(rules: List<SceneRule>, index: Int) {
    val rule = rules[index]
    val body = column()
    paragraph(body, rule.summary)
    if (rule.ssid.isNotEmpty()) value(body, "旧 Wi-Fi 条件（已停用）", rule.ssid)
    paragraph(body, rule.effect, INK)
    addButton(body, "编辑", true) { prepareScene(index) }
    addButton(body, "复制为新场景", false) { prepareScene(-1, rule) }
    fun save(next: List<SceneRule>) {
        Scenes.save(this, next)
        detailPanel?.dismiss()
        render()
    }
    if (index > 0) clickableRow(body, "移到首位", "置顶显示") {
        save(listOf(rule) + rules.filterIndexed { i, _ -> i != index })
    }
    clickableRow(body, "删除场景", "不改变当前代理") {
        AlertDialog.Builder(this).setTitle("删除「${rule.name}」？").setNegativeButton("取消", null)
            .setPositiveButton("删除") { _, _ -> save(rules.filterIndexed { i, _ -> i != index }) }.show()
    }
    showPanel(rule.name, body)
}

private fun MainActivity.prepareScene(index: Int = -1, copy: SceneRule? = null) {
    val rules = Scenes.read(this)
    runRead("读取可用模式与节点…", {
        proxyRequest(JSONObject().put("kind", "read"))
    }, { data ->
        proxyState = data
        val seed = rules.getOrNull(index) ?: copy?.let {
            SceneRule("${it.name} 副本", mode = it.mode, group = it.group, member = it.member)
        } ?: SceneRule("", mode = data.optString("saved"))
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
    var draft = seed
    val errors = paragraph(panel, "", WARN)
    fun bind() {
        choices.removeAllViews()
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
    }
    bind()
    addButton(panel, "保存场景", true) {
        val result = draft.copy(name = name.text.toString().trim())
        val other = rules.filterIndexed { i, _ -> i != index }
        val issue = when {
            result.name.isBlank() -> "请输入名称。"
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

private fun MainActivity.useScene(rule: SceneRule) {
    runRead("核对当前模式与节点…", {
        val data = proxyRequest(JSONObject().put("kind", "read"))
        val plan = rule.plan(data.selections())
        Scenes.verify(data, plan)
        data to plan
    }, { (data, plan) ->
        proxyState = data
        val body = column()
        heading(body, rule.name)
        for (step in plan) value(body, step.title, step.detail)
        if (plan.isEmpty()) paragraph(body, "当前选择和场景一致。")
        else {
            val stopped = data.optString("status") == NetProxyStatus.STOPPED.name
            val impact = if (stopped) "代理已停止，保存后将在下次启动时生效。" else "切换可能中断连接。"
            paragraph(body, "${impact}Wi-Fi IPv6 保持「${WifiIpv6Service.mode(this).label}」。每步可在网络操作记录中单独撤销。")
            addButton(body, if (stopped) "确认保存" else "确认应用", true) {
                runTask("执行场景并核对…", { Scenes.run(this, rule.name, data, plan) }, { after ->
                    proxyState = after
                    when {
                        after.optString("status") == NetProxyStatus.STOPPED.name ->
                            message("已保存「${rule.name}」，代理未启动。", false)
                        rule.mode.isNotEmpty() && rule.mode != after.optString("active") ->
                            message("已保存，实际模式不同，请核对 NetProxy 的网络策略。", true)
                        else -> message("已应用「${rule.name}」。", false)
                    }
                })
            }
        }
        showPanel("场景预览", body)
    })
}
