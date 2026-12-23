package cn.lin.wificalling

import android.app.AlertDialog
import android.os.Build
import android.view.View
import org.json.JSONObject

private const val LTE_HELP = "LTE 频段作用于整机。自动模式下无法读取运营商实际开放的默认列表，草稿按 GR83Y 官方规格起草。手动模式下使用基带读回的允许列表。\n\n点击频段可切换允许或排除。B29 仅作补充下行。全选会写入手动允许列表，要回到备份状态请用「恢复原值」。\n\n应用时还会写入 NR/LTE 网络模式并重连双卡。连续调整保留最初原值，写入失败会尝试恢复。卸载前请恢复原值。Android 扫描范围需单独恢复。"
private const val NR_HELP = "基带槽位 1 和 2 独立设置。5G SA 与 NSA 的允许列表也分开保存，不会切换网络制式。NSA 需要 LTE 锚点。\n\n默认列表来自当前制式、当前槽位的基带回读。全选仍会启用手动模式。允许列表不保证实际驻留，不锁定 PCI。\n\n应用和恢复都会重连蜂窝网络，可能中断双卡连接。会保留最初原值，写入失败会尝试恢复。卸载前请恢复原值。"

private fun Set<Int>.labels(prefix: String) = sorted().joinToString(", ") { prefix + it }.ifEmpty { "无" }

private fun lteBaseline(value: JSONObject): Set<Int> =
    if (value.getBoolean("manualEnabled")) value.getJSONArray("bands").ints().toSet()
    else LteBandNv.supportedBands(Build.SKU).toSet()

internal fun MainActivity.renderRadio() {
    val target = modem.bandTarget()
    val lte = target.kind == ModemKind.LTE
    page.addView(segments(listOf("LTE", "5G SA", "5G NSA"), modem.bands) {
        switchModem { modem.bands = it }
    })
    if (!lte) page.addView(segments(listOf("基带槽位 1", "基带槽位 2"), modem.stack) {
        switchModem { modem.stack = it }
    }, fill(top = 8))
    modemStatus(target, if (lte) LTE_HELP else NR_HELP)
    val data = modem.readings[target]?.value
    val known = target.known(data)
    if (lte && Build.DEVICE == "caiman" && Build.SKU != "GR83Y") {
        val notice = card()
        paragraph(notice, "本机型号未适配 LTE 频段编辑，当前仅支持 GR83Y。", WARN)
        page.addView(notice)
    } else if (lte || known) {
        bandEditor(target, data?.takeIf { known })
    } else if (modem.drafts.containsKey(target.key)) {
        val notice = card()
        heading(notice, "此槽位的草稿已保留")
        paragraph(notice, "重新读取默认列表后可继续编辑。")
        page.addView(notice)
    }
    modemControls(target)
}

private fun MainActivity.bandEditor(target: ModemTarget, data: JSONObject?) {
    val kind = target.kind
    val lte = kind == ModemKind.LTE
    val available = if (lte) LteBandNv.supportedBands("GR83Y").toSet()
        else data!!.getJSONArray("supportedBands").ints().toSet()
    val manual = data?.optBoolean("manualEnabled") == true
    val initial = when {
        data == null -> emptySet()
        lte && !manual -> available
        else -> data.getJSONArray("bands").ints().toSet()
    }
    val saved = modem.drafts.getString(target.key)
    val selected = (saved?.split(',')?.mapNotNull { it.toIntOrNull() } ?: initial).toSortedSet()
    val prefix = kind.prefix
    fun draft() = selected.joinToString(",")
    fun validate(raw: String) = target.validate(raw, "GR83Y", data)

    val editor = card()
    val undo = toolAction("撤销") {
        modem.drafts.remove(target.key)
        render()
    }.apply { contentDescription = "撤销此页的频段草稿" }
    presetHeader(editor, "允许频段", undo, kind.preset, "${kind.label}  ·  ${target.scope}", {
        validate(draft()).joinToString(",")
    }, { raw -> validate(raw).toSet().labels(prefix) }, { raw ->
        modem.drafts.putString(target.key, validate(raw).joinToString(","))
    })
    val note = when {
        data == null -> "按 GR83Y 规格起草，尚未读取本机设置。"
        lte && !manual -> "按 GR83Y 规格预选，实际可用频段取决于运营商。"
        !lte && !manual -> "按所选基带槽位的默认列表预选。"
        else -> "已按基带读回的手动列表预选。"
    }
    paragraph(editor, note)
    val diff = text("", 14, MUTED)
    val excluded = text("", 14, MUTED)
    val review = button("核对频段", true) {
        val summary = "允许 ${selected.size} 个频段\n${selected.labels(prefix)}" +
            "\n\n排除\n${(available - selected).labels(prefix)}"
        reviewModem(target, draft(), summary)
    }
    fun bind() {
        val editing = modem.drafts.containsKey(target.key)
        val error = runCatching { validate(draft()) }.exceptionOrNull()
        undo.isEnabled = editing
        undo.alpha = if (editing) 1f else .42f
        review.isEnabled = editing && error == null && (!manual || initial != selected)
        val plus = selected - initial
        val minus = initial - selected
        val summary = when {
            !editing -> "点选频段修改草稿，核对后再应用。"
            error != null -> error.message.orEmpty()
            data == null -> "草稿已选 ${selected.size} 个频段，暂未写入。"
            !manual -> "自动选择 → 手动允许 ${selected.size} 个频段"
            initial == selected -> "与当前设置相同。"
            else -> listOfNotNull(plus.takeIf { it.isNotEmpty() }?.let { "新增  " + it.labels(prefix) },
                minus.takeIf { it.isNotEmpty() }?.let { "移除  " + it.labels(prefix) }).joinToString("\n")
        }
        diff.setIfChanged(summary)
        diff.setTextColor(when {
            !editing -> MUTED
            error != null -> WARN
            else -> GREEN
        })
        val dropped = available - selected
        excluded.visibility = if (editing && !manual && error == null && dropped.isNotEmpty()) View.VISIBLE else View.GONE
        if (excluded.visibility == View.VISIBLE) excluded.setIfChanged("拟排除  ${dropped.labels(prefix)}")
    }
    editor.addView(bandGrid(prefix, available, selected) {
        modem.drafts.putString(target.key, draft())
        bind()
    })
    editor.addView(diff, fill(top = 6, bottom = 3))
    editor.addView(excluded, fill(top = 4, bottom = 3))
    addFull(editor, review)
    bind()
    page.addView(editor)
}

/** Import from a measured cell without silently replacing another proposal. */
internal fun MainActivity.openModemBandSelection(bandText: String, excluding: Boolean) {
    if (busy || !rootReady) return
    val requested = try {
        if (excluding) LteBandNv.parseExcludedBands(Build.SKU, bandText)
        else LteBandNv.parseAllowedBands(Build.SKU, bandText)
    } catch (error: IllegalArgumentException) {
        showHelp("无法带入频段", error.message.orEmpty())
        return
    }.toSet()
    val target = ModemTarget(ModemKind.LTE, -1)
    val previous = modem.drafts.getString(target.key)
    fun stage(bands: Set<Int>) {
        modem.drafts.putString(target.key, bands.sorted().joinToString(","))
        modem.bands = 0
        open(Screen.BANDS)
    }
    if (previous != null) {
        val list = previous.split(',').mapNotNull { it.toIntOrNull() }.toSet()
        val label = requested.labels("B")
        val dialog = AlertDialog.Builder(this).setTitle("更新整机 LTE 草稿？")
            .setMessage("现有草稿\n${list.labels("B")}\n\n本次带入\n$label\n\n只修改草稿，不写入基带。")
            .setNegativeButton("取消", null)
        if (excluding) dialog.setPositiveButton("从草稿排除") { _, _ -> stage(list - requested) }
        else dialog.setPositiveButton("加入草稿") { _, _ -> stage(list + requested) }
            .setNeutralButton("替换草稿") { _, _ -> stage(requested) }
        dialog.show()
    } else if (!excluding) stage(requested)
    else {
        modem.bands = 0
        open(Screen.BANDS, read = false)
        readSelectedModem(true) { reading ->
            val allowed = lteBaseline(reading)
            modem.drafts.putString(target.key, (allowed - requested).sorted().joinToString(","))
        }
    }
}
