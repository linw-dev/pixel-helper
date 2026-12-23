package cn.lin.wificalling

import android.app.AlertDialog
import android.view.View
import android.widget.LinearLayout
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal class RecoveryCatalog(
    val rows: List<RecoveryRow>,
    val warnings: List<String>,
    var filter: Int = 0
)

internal class RecoveryRow(
    val target: ConfigurationRestore.Target,
    val title: String,
    val scope: String,
    val status: String,
    val original: String,
    val desired: String,
    val note: String,
    val savedAt: Long,
    val active: Boolean,
    val needsRoot: Boolean,
    val icon: Int
)

private fun MainActivity.loadRecovery(): RecoveryCatalog {
    val warnings = mutableListOf<String>()
    val items = mutableListOf<RecoveryRow>()
    fun read(group: String, block: () -> Unit) {
        try { block() }
        catch (error: Exception) { warnings.add(group + " · " + CallLogParser.sanitize(error.message)) }
    }
    read("通话配置") {
        for (record in configHistory.history()) {
            items.add(RecoveryRow(record, record.title, record.scope, record.status, record.originalText,
                record.desiredText, record.note, record.savedAt, record.active, record.requiresRoot, R.drawable.ic_phone))
        }
    }
    read("APN") {
        for (record in apns.history()) {
            items.add(RecoveryRow(record, "APN · ${record.name}", "${record.apn} · 运营商 ${record.operator}",
                record.status, record.originalTypes.ifEmpty { "空类型" }, record.desiredTypes.ifEmpty { "空类型" },
                "同运营商的其他 SIM 也可能使用这个接入点。", record.savedAt, record.active, false, R.drawable.ic_nav_apn))
        }
    }
    read("扫描范围") {
        for (record in radioHistory.history()) {
            items.add(RecoveryRow(record, record.title, record.scope, record.status, record.originalText,
                record.desiredText, record.note, record.savedAt, record.active, false, R.drawable.ic_tune))
        }
    }
    if (rootReady && root.hasRootIdentity()) read("基带") {
        val response = root.modem("recovery-records")
        if (!response.optBoolean("ok")) throw Exception(response.optString("error", "无法读取基带备份。"))
        val records = response.getJSONArray("records")
        for (i in 0 until records.length()) {
            val source = records.getJSONObject(i)
            read(source.optString("title", "基带记录")) {
                if (source.has("error")) throw Exception(source.getString("error"))
                val record = ConfigurationRestore.NvRecord(source)
                val active = source.getBoolean("active")
                val status = when {
                    source.optBoolean("restorePendingReload") -> "原值已写回，等待重载确认"
                    active -> "有备份，尚未读取当前 NV"
                    else -> "已恢复原值"
                }
                val impact = if (record.frequency) "恢复频点会重载基带" else "恢复频段会重连网络"
                items.add(RecoveryRow(record, record.title, record.scope, status, record.original,
                    record.desired, "$impact，可能短暂中断双卡连接。", record.savedAt,
                    active, true, R.drawable.ic_nav_radio))
            }
        }
    } else warnings.add("连接 Root 后还可读取基带备份。")
    return RecoveryCatalog(items.sortedWith(compareByDescending<RecoveryRow> { it.active }.thenByDescending { it.savedAt }),
        warnings)
}

internal fun MainActivity.readRecovery() {
    runRead("正在读取修改记录…", this::loadRecovery, { catalog ->
        catalog.filter = recovery?.filter ?: 0
        recovery = catalog
    })
}

private fun MainActivity.allowed(row: RecoveryRow) =
    row.active && rootReady && (!row.needsRoot || root.hasRootIdentity())

internal fun MainActivity.renderRecovery() {
    val catalog = recovery
    val intro = card(top = 2)
    val title = row()
    title.addView(bold("原值备份", 18), flex())
    val restorable = catalog?.rows.orEmpty().filter { allowed(it) }
    if (restorable.size > 1) title.addView(toolAction("多选恢复") { chooseRecovery(restorable) })
    title.addView(iconButton(R.drawable.ic_refresh, "刷新修改记录", this::readRecovery))
    intro.addView(title)
    page.addView(intro)
    listRow(intro, R.drawable.ic_network, "网络操作记录", "代理与 IPv6") { open(Screen.JOURNAL) }
    paragraph(intro, "按首次备份时间排列，涵盖全部 SIM。点开记录可查看原值和最近的请求值。")
    if (catalog == null) {
        addButton(intro, "读取修改记录", true, this::readRecovery)
        return
    }
    if (catalog.warnings.isNotEmpty()) paragraph(intro, catalog.warnings.joinToString("\n"), WARN)
    if (!rootReady || !root.hasRootIdentity()) {
        clickableRow(intro, "授权方式", if (rootReady) "当前为 Shell" else "未连接", this::showAccess)
    }
    if (catalog.rows.isEmpty()) {
        val blank = card()
        heading(blank, "暂无可查看的记录")
        paragraph(blank, "修改配置时会先备份原值。只有保存过原值的项目才能恢复。")
        page.addView(blank)
    } else {
        val filters = column()
        intro.addView(filters, fill(top = 8))
        val group = column()
        page.addView(group)
        val active = catalog.rows.count { it.active }
        val total = catalog.rows.size
        val labels = listOf("全部 $total", "未恢复 $active", "已结束 ${total - active}")
        fun show(index: Int) {
            catalog.filter = index
            filters.removeAllViews()
            filters.addView(segments(labels, index, ::show))
            group.removeAllViews()
            for (item in catalog.rows) {
                if (index == 1 && !item.active || index == 2 && item.active) continue
                group.addView(recoveryTile(item), fill(top = 10))
            }
            if (group.childCount == 0) paragraph(group, "这个分类下没有记录。")
        }
        show(catalog.filter)
    }
    val links = card()
    listRow(links, R.drawable.ic_tune, "Android 扫描范围", "自动选择") { open(Screen.SCAN) }
    listRow(links, R.drawable.ic_shield, "配置保留与恢复", "全部原值", this::showGlobalSettings)
    page.addView(links)
}

private fun MainActivity.recoveryTile(item: RecoveryRow): LinearLayout {
    val tile = row().apply {
        pad(this, 14, 14, 12, 14)
        background = ripple(SURFACE, false, 20)
        isFocusable = true
        setOnClickListener { recoveryDetail(item) }
    }
    val color = if (item.active) GREEN else MUTED
    tile.addView(symbol(item.icon, color, if (item.active) TINT else SOFT, 38))
    val data = column()
    data.addView(bold(item.title, 15))
    data.addView(text(item.scope, 13, MUTED), fill(top = 3))
    val uncertain = item.status.contains("确认")
    data.addView(text(item.status, 13, if (uncertain) WARN else color), fill(top = 4))
    tile.addView(data, flex(start = 12))
    tile.addView(icon(R.drawable.ic_chevron_right, MUTED), square(18))
    return tile
}

private fun MainActivity.recoveryDetail(item: RecoveryRow) {
    val detail = column()
    paragraph(detail, "${item.scope}  ·  ${item.status}", if (item.active) GREEN else MUTED)
    val time = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(item.savedAt))
    paragraph(detail, "首次备份  $time")
    val values = card(inset = 14).apply { background = surface(SOFT, false, 16) }
    values.addView(text("修改前原值", 13, GREEN))
    values.addView(bold(item.original, 15), fill(top = 6, bottom = 8))
    separator(values)
    values.addView(text("最近请求值", 13, MUTED), fill(top = 8))
    values.addView(text(item.desired, 15, INK), fill(top = 6))
    detail.addView(values, fill(top = 8, bottom = 12))
    paragraph(detail, item.note)
    paragraph(detail, "这里只显示备份记录，恢复前会重新核对。")
    if (allowed(item)) {
        addButton(detail, "核对并恢复此项", true) {
            confirmRestore(ConfigurationRestore.Plan(listOf(item.target)))
        }
    } else if (item.active) {
        addButton(detail, if (item.needsRoot) "连接 Root 后恢复" else "连接授权后恢复", false, this::showAccess)
    }
    showPanel(item.title, detail)
}

private fun MainActivity.chooseRecovery(items: List<RecoveryRow>) {
    val panel = column()
    paragraph(panel, "只恢复选中的项目，保留全局设置。下一步可核对每条原值。")
    val selected = linkedSetOf<ConfigurationRestore.Target>()
    val next = button("请先选择", true) { confirmRestore(ConfigurationRestore.Plan(selected)) }
    next.isEnabled = false
    for (item in items) {
        val itemSwitch = toggle(panel, item.title, false)
        paragraph(panel, item.scope)
        itemSwitch.setOnCheckedChangeListener { _, on ->
            if (on) selected.add(item.target) else selected.remove(item.target)
            next.isEnabled = selected.isNotEmpty()
            next.text = if (selected.isEmpty()) "请先选择" else "核对 ${selected.size} 项原值"
        }
    }
    addFull(panel, next)
    showPanel("选择恢复项目", panel)
}

internal fun MainActivity.confirmRestore(plan: ConfigurationRestore.Plan, all: Boolean = false) {
    if (busy || !rootReady) return
    if (plan.count == 0) {
        showHelp("没有可恢复的项目", listOf(plan.description, "全局保留保持不变。").filter { it.isNotBlank() }.joinToString("\n\n"))
        return
    }
    val warnings = mutableListOf<String>()
    if (all) warnings.add("将关闭全局保留，已写入的设置按上面的备份逐项恢复。")
    else warnings.add("仅恢复所选项目，全局保留保持不变。")
    if (plan.apnRecords.isNotEmpty()) warnings.add("APN 可能由同运营商多张 SIM 共享。")
    if (plan.configRecords.any { it.requiresRoot })
        warnings.add("运营商配置恢复为备份时的有效值，保留覆盖项。曾经持久写入的记录也会持久恢复。")
    if (plan.nvRecords.isNotEmpty()) {
        val interruption = if (plan.nvRecords.any { it.frequency }) "重载基带" else "重连蜂窝网络"
        warnings.add("将$interruption，双卡连接可能短暂中断。")
    }
    if (plan.radioRecords.isNotEmpty()) warnings.add("调整扫描范围可能短暂影响搜网。")
    warnings.add("请在没有通话时操作。")
    AlertDialog.Builder(this).setTitle("恢复 ${plan.count} 项原值？")
        .setMessage(plan.description + "\n\n" + warnings.joinToString("\n"))
        .setNegativeButton("取消", null)
        .setPositiveButton("确认恢复") { _, _ -> performRestore(plan, all) }.show()
}

private fun MainActivity.performRestore(plan: ConfigurationRestore.Plan, all: Boolean) {
    if (busy || !rootReady) return
    val refreshRecords = tab == Screen.HISTORY
    runTask("正在恢复 ${plan.count} 项配置…", {
        val result = synchronized(GlobalSettings.operationLock) {
            restore.restore(plan) { if (all) globalSettings.setEnabled(false) }
        }
        if (result.getBoolean("started") && (plan.configRecords.isNotEmpty() || plan.nvRecords.isNotEmpty())) {
            try { result.put("snapshot", root.bridge("snapshot")) }
            catch (failure: Exception) {
                result.getJSONArray("warnings").put("请重新读取通话状态。${failure.message}")
            }
        }
        result to if (refreshRecords) loadRecovery() else null
    }, { (result, catalog) ->
        catalog?.filter = recovery?.filter ?: 0
        recovery = catalog
        val started = result.getBoolean("started")
        if (started) {
            if (plan.radioRecords.isNotEmpty() || plan.nvRecords.isNotEmpty()) {
                clearRadio()
                clearCells()
                for (item in plan.nvRecords) clearRestoredNv(item.kind, item.stack)
            }
            if (plan.apnRecords.isNotEmpty()) apnPage = null
            if (plan.configRecords.isNotEmpty() || plan.nvRecords.isNotEmpty()) {
                val snapshot = result.optJSONObject("snapshot")
                if (snapshot == null) expireCallingState() else applySnapshot(snapshot)
            }
        }
        val failed = result.getJSONArray("failures").length() > 0
        val status = when {
            !started -> "未开始恢复，全局保留保持不变。"
            all -> "已关闭全局保留。"
            else -> "全局保留保持不变。"
        }
        val summary = batchSummary(result, "已恢复")
        if (failed || result.getJSONArray("warnings").length() > 0 || all || plan.count > 1) {
            showHelp("恢复结果", "$summary\n\n$status")
        }
        message("已恢复 ${result.getInt("succeeded")} / ${plan.count} 项。$status", failed)
    })
}
