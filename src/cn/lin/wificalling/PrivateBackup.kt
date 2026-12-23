package cn.lin.wificalling

import android.content.Intent
import android.net.Uri
import android.text.InputType
import android.view.WindowManager
import android.widget.EditText

internal const val PRIVATE_IMPORT = 44

internal fun MainActivity.privateBackup() {
    val body = column()
    heading(body, "加密备份与迁移")
    paragraph(body, "打包无线电草稿和网络场景。可能包含 Wi-Fi 名称、策略组和节点标签。不包含代理凭据、SIM、授权、原值备份或采集记录。")
    paragraph(body, "用口令在本机加密后交给系统文件选择器。助手不保存口令，遗忘后无法恢复。")
    addButton(body, "选择备份内容", true) { archivePassword() }
    addButton(body, "打开加密备份", false) {
        detailPanel?.dismiss()
        val picker = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(ReportType.JSON.mime)
        try { startActivityForResult(picker, PRIVATE_IMPORT) }
        catch (_: Exception) { showError("无法打开系统文件选择器。") }
    }
    listRow(body, R.drawable.ic_save, "普通预设 JSON", "不加密") { open(Screen.PRESETS) }
    showPanel("加密备份", body)
}

internal fun MainActivity.archivePassword(uri: Uri? = null) {
    val exporting = uri == null
    val body = column()
    val drafts = if (exporting) toggle(body, "无线电预设", true) else null
    val rules = if (exporting) toggle(body, "网络场景", true) else null
    paragraph(body, if (exporting) "建议使用一组独立的长口令。文件中不会包含恢复密钥。"
        else "在本机解密后可以预览内容。没有确认导入前不会保存或应用。")
    fun input(label: String) = EditText(this).apply {
        inputStyle(this)
        hint = label
        contentDescription = label
        isSingleLine = true
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        isSaveEnabled = false
        importantForAutofill = android.view.View.IMPORTANT_FOR_AUTOFILL_NO
        body.addView(this, fill(8))
    }
    val pass = input("备份口令")
    val repeat = if (exporting) input("再次输入口令") else null
    addButton(body, if (exporting) "加密并选择保存位置" else "解密预览", true) {
        if (pass.text.isEmpty()) {
            pass.error = "请输入口令"
            return@addButton
        }
        if (repeat != null && !android.text.TextUtils.equals(pass.text, repeat.text)) {
            repeat.error = "两次输入的口令不一致"
            return@addButton
        }
        val chars = CharArray(pass.length())
        pass.text.getChars(0, chars.size, chars, 0)
        pass.text.clear()
        repeat?.text?.clear()
        if (uri == null) {
            val includeDrafts = drafts?.isChecked == true
            val includeRules = rules?.isChecked == true
            runRead("正在本机加密…", {
                PrivateArchive.seal(if (includeDrafts) presets.all() else emptyList(),
                    if (includeRules) Scenes.read(this) else emptyList(), chars)
            }, { encrypted ->
                taskHandler.post { if (foreground) exportText(encrypted, "pixel-helper-private-", ReportType.JSON) }
            })
        } else {
            runRead("正在本机解密…", {
                try {
                    require(uri.scheme == "content") { "请使用系统文件选择器。" }
                    val data = contentResolver.openInputStream(uri)?.use { it.readNBytes(PrivateArchive.LIMIT + 1) }
                        ?: error("无法读取文件。")
                    require(data.size <= PrivateArchive.LIMIT) { "所选文件超过 2 MB。" }
                    PrivateArchive.open(String(data, Charsets.UTF_8), chars) to presets.all()
                } finally { chars.fill('\u0000') }
            }, { (items, existing) ->
                savedPresets = existing
                previewPrivateImport(items)
            })
        }
    }
    showPanel(if (exporting) "新建加密备份" else "解密备份", body)
    detailPanel?.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
}

private fun MainActivity.previewPrivateImport(items: PrivateArchive.Contents) {
    val oldDrafts = savedPresets.orEmpty().map { it.kind to it.name }.toSet()
    val oldScenes = Scenes.read(this).map { it.name }.toSet()
    val drafts = items.drafts.filterNot { it.key in oldDrafts }
    val scenes = items.scenes.filterNot { it.name in oldScenes }
    val body = column()
    paragraph(body, "跳过本机同名项目。导入只增加草稿和场景，不改变当前网络，也不会启动任何自动场景。")
    val includeDrafts = if (drafts.isNotEmpty()) toggle(body, "新增 ${drafts.size} 条预设", true) else null
    presetRows(body, drafts) { rows, entry -> paragraph(rows, "${entry.name}  ·  ${entry.kind}") }
    val includeScenes = if (scenes.isNotEmpty()) toggle(body, "新增 ${scenes.size} 个场景", true) else null
    presetRows(body, scenes) { rows, rule ->
        paragraph(rows, "${rule.name}  ·  ${rule.summary}\n${rule.effect}")
    }
    if (drafts.isEmpty() && scenes.isEmpty()) paragraph(body, "没有可新增的项目。")
    else addButton(body, "确认导入所选类别", true) {
        val addDrafts = includeDrafts?.isChecked == true
        val addScenes = includeScenes?.isChecked == true
        runTask("保存选中的项目…", {
            val count = if (addDrafts) presets.addMissing(drafts) else 0
            val current = Scenes.read(this)
            val additions = if (addScenes) scenes.filter { rule -> current.none { it.name == rule.name } } else emptyList()
            if (additions.isNotEmpty()) Scenes.save(this, current + additions)
            Triple(count, additions.size, presets.all())
        }, { (count, extra, records) ->
            savedPresets = records
            message("已新增 $count 条预设和 $extra 个场景，未应用到设备。", false)
        })
    }
    showPanel("加密备份 · 导入预览", body)
    detailPanel?.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
}
