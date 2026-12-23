package cn.lin.wificalling

import android.app.AlertDialog
import android.os.Build
import android.widget.LinearLayout
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal fun cellRole(item: JSONObject) =
    CellPresentation.role(item.optString("connectionStatus"), item.optBoolean("registered"))

internal fun cellRoleLabel(item: JSONObject) =
    CellPresentation.roleLabel(item.optString("connectionStatus"), item.optBoolean("registered"))

internal fun cellPower(item: JSONObject) = item.measurement("rsrp") ?: item.measurement("dbm") ?: Int.MIN_VALUE

internal fun cellQuality(item: JSONObject) =
    CellRadioInfo.qualityLevel(item.optString("rat"), item.measurement("rsrq"), item.measurement("sinr"))

internal fun PixelActivity.qualityColor(level: Int) = when {
    level < 0 -> MUTED
    level < 2 -> WARN
    else -> GREEN
}

internal fun cellMetric(item: JSONObject, key: String, unit: String) =
    CellPresentation.metric(item.measurement(key), unit)

internal fun cellIdentityField(item: JSONObject) = when (item.optString("rat")) {
    "GSM" -> "bsic"
    "WCDMA" -> "psc"
    else -> "pci"
}

internal fun cellIdentityLabel(item: JSONObject) = when (item.optString("rat")) {
    "LTE", "NR", "GSM", "WCDMA" -> cellIdentityField(item).uppercase(Locale.ROOT)
    else -> "小区标识"
}

internal fun cellChannelLabel(item: JSONObject) = when (item.optString("rat")) {
    "LTE" -> "EARFCN"
    "NR" -> "NR-ARFCN"
    "GSM" -> "ARFCN"
    "WCDMA" -> "UARFCN"
    else -> "频点"
}

private fun inferredBand(item: JSONObject) =
    if ((item.optJSONArray("bands")?.length() ?: 0) > 0) null
    else CellRadioInfo.inferredBand(item.optString("rat"), item.measurement("channel"))

private fun cellBands(item: JSONObject, prefix: String = ""): String {
    val reported = item.optJSONArray("bands")
    if (reported != null && reported.length() > 0)
        return (0 until reported.length()).joinToString(", ") { prefix + reported.optInt(it) }
    return inferredBand(item)?.let { "$prefix$it" }.orEmpty()
}

internal fun cellBandSource(item: JSONObject): String = when {
    inferredBand(item) != null -> "EARFCN 推算"
    item.optString("bandsSource") == "physicalChannelConfig" -> "匹配载波配置"
    item.optJSONArray("bands").let { it == null || it.length() == 0 } -> "频段未上报"
    else -> ""
}

internal fun cellName(item: JSONObject): String {
    val rat = item.optString("rat", "UNKNOWN")
    val name = when (rat) { "NR" -> "5G"; "UNKNOWN" -> "未知制式"; else -> rat }
    val prefix = when (rat) { "LTE" -> "B"; "NR" -> "n"; else -> "" }
    val bands = cellBands(item, prefix)
    return if (bands.isEmpty()) "$name · 频段未知" else "$name $bands"
}

private fun cellSnapshotCaption(snapshot: JSONObject): String {
    val at = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(snapshot.optLong("collectedAt")))
    return "$at 的快照  ·  内容已固定"
}

private fun carrierName(item: JSONObject): String {
    val rat = item.optString("rat")
    val band = item.measurement("band")
    val name = if (rat == "NR") "5G" else rat
    return if (band == null) "$name · 频段未知" else "$name ${if (rat == "NR") "n" else "B"}$band"
}

private fun carrierRole(item: JSONObject): String = when (item.optString("connectionStatus")) {
    "primary" -> "主载波"
    "secondary" -> "辅载波"
    else -> "角色未上报"
}

private fun mhz(item: JSONObject, key: String) =
    item.measurement(key)?.takeIf { it > 0 }?.let { "${RadioSpectrum.formatMhz(it)} MHz" } ?: "未上报"

internal fun MainActivity.showServiceSignals(snapshot: JSONObject) {
    val body = column()
    paragraph(body, cellSnapshotCaption(snapshot))
    paragraph(body, "系统返回的 SIM 级信号，无法逐一对应到小区或载波。")
    val signals = snapshot.optJSONArray("serviceSignals") ?: JSONArray()
    if (signals.length() == 0) paragraph(body, "暂无服务信号。")
    for (i in 0 until signals.length()) {
        val signal = signals.optJSONObject(i) ?: continue
        val rat = signal.optString("rat")
        separator(body)
        val header = row()
        header.addView(bold(if (rat == "NR") "5G NR" else rat), flex())
        header.addView(text("读取时 ${CellPresentation.age(signal.optLong("ageMs", -1))}", 12, MUTED))
        body.addView(header)
        if (rat == "LTE" || rat == "NR") {
            val prefix = if (rat == "NR") "SS-" else ""
            value(body, "${prefix}RSRP", cellMetric(signal, "rsrp", "dBm"))
            value(body, "${prefix}RSRQ", cellMetric(signal, "rsrq", "dB"))
            value(body, if (rat == "NR") "SS-SINR" else "RSSNR", cellMetric(signal, "sinr", "dB"))
        }
        value(body, "系统信号强度", cellMetric(signal, "dbm", "dBm"))
    }
    snapshot.optJSONObject("readStatus")?.optJSONObject("serviceSignals")?.optString("error")
        ?.takeIf { it.isNotEmpty() }?.let { paragraph(body, CallLogParser.sanitize(it), WARN) }
    showPanel("服务信号", body)
}

internal fun MainActivity.showCarriers(snapshot: JSONObject) {
    val panel = column()
    paragraph(panel, cellSnapshotCaption(snapshot))
    paragraph(panel, "系统配置没有测量时间戳。列出的载波可能并未同时传输。")
    val channels = snapshot.optJSONArray("physicalChannels") ?: JSONArray()
    if (channels.length() == 0) paragraph(panel, "系统没有返回载波。")
    for (index in 0 until channels.length()) {
        val item = channels.optJSONObject(index) ?: continue
        val channel = "${cellChannelLabel(item)} ${cellMetric(item, "channel", "")}"
        val title = "${carrierName(item)}  ·  ${carrierRole(item)}"
        val pci = cellMetric(item, "pci", "")
        val line = row().apply {
            pad(this, 12, 12, 12, 12)
            background = ripple(SOFT, false, 14)
            isFocusable = true
            setOnClickListener { showCarrier(item, snapshot) }
        }
        val labels = column()
        labels.addView(bold(title, 15))
        labels.addView(text("$channel  ·  PCI $pci  ·  ${mhz(item, "bandwidthDownlinkKhz")}", 13, MUTED), fill(top = 5))
        line.addView(labels, flex())
        line.addView(icon(R.drawable.ic_chevron_right, MUTED), square(18))
        panel.addView(line, fill(top = 8))
    }
    snapshot.optJSONObject("readStatus")?.optJSONObject("physicalChannels")?.optString("error")
        ?.takeIf { it.isNotEmpty() }?.let { paragraph(panel, CallLogParser.sanitize(it), WARN) }
    showPanel("载波配置", panel)
}

private fun MainActivity.showCarrier(item: JSONObject, snapshot: JSONObject) {
    val panel = column()
    paragraph(panel, cellSnapshotCaption(snapshot))
    value(panel, "角色", carrierRole(item))
    value(panel, "PCI", cellMetric(item, "pci", ""))
    value(panel, "下行频点", cellMetric(item, "channel", ""))
    value(panel, "下行频率", mhz(item, "downlinkFrequencyKhz"))
    value(panel, "下行带宽", mhz(item, "bandwidthDownlinkKhz"))
    value(panel, "上行频点", cellMetric(item, "uplinkChannel", ""))
    value(panel, "上行频率", mhz(item, "uplinkFrequencyKhz"))
    value(panel, "上行带宽", mhz(item, "bandwidthUplinkKhz"))
    paragraph(panel, "数据来自系统载波配置，没有测量时间戳。")
    addRadioActions(panel, item, snapshot, carrier = true)
    showPanel(carrierName(item), panel)
}

internal fun MainActivity.renderCellFocus(item: JSONObject, snapshot: JSONObject) {
    val rat = item.optString("rat")
    val detail = column()
    val header = row()
    header.addView(badge(cellRoleLabel(item)))
    header.addView(text(cellSnapshotCaption(snapshot), 13, MUTED), flex(start = 10))
    detail.addView(header, fill(top = 6))
    val source = cellBandSource(item)
    if (source.isNotEmpty()) paragraph(detail, "频段来源  ·  $source")
    val strength = CellRadioInfo.strengthLevel(rat, item.measurement("rsrp"))
    val quality = cellQuality(item)
    val useRsrp = item.measurement("rsrp") != null
    val hasQuality = rat == "LTE" || rat == "NR"
    val nr = rat == "NR"
    val reading = column().apply {
        background = surface(SOFT, false, 18)
        pad(this, 14, 14, 14, 12)
    }
    val stacked = resources.configuration.screenWidthDp < 360 || resources.configuration.fontScale > 1.2f
    val group = if (stacked) column() else row()
    val level = column()
    level.addView(text(if (useRsrp) (if (nr) "SS-RSRP" else "RSRP") else "信号强度", 13, MUTED))
    val power = item.measurement(if (useRsrp) "rsrp" else "dbm")
    level.addView(bold(power?.toString() ?: "未上报", if (power == null) 21 else 34), fill(top = 4))
    if (power != null) level.addView(text("dBm", 14, MUTED))
    group.addView(level, if (stacked) fill() else flex())
    if (hasQuality) {
        fun measure(key: String, label: String) {
            val metric = column()
            metric.addView(text(label, 12, MUTED))
            metric.addView(bold(cellMetric(item, key, "dB"), 16), fill(top = 6))
            group.addView(metric, if (stacked) fill(top = 10) else flex(start = 6))
        }
        measure("rsrq", if (nr) "SS-RSRQ" else "RSRQ")
        measure("sinr", if (nr) "SS-SINR" else "RSSNR")
    }
    reading.addView(group)
    if (strength >= 0 || quality >= 0) {
        separator(reading)
        val scale = "强度 ${CellRadioInfo.strengthLabel(strength)}  ·  质量 ${CellRadioInfo.qualityLabel(quality)}  ·  参考分级"
        reading.addView(text(scale, 13, qualityColor(quality)), fill(top = 3))
    }
    detail.addView(reading, fill(top = 12, bottom = 6))
    value(detail, cellIdentityLabel(item), cellMetric(item, cellIdentityField(item), ""))
    value(detail, cellChannelLabel(item), cellMetric(item, "channel", ""))
    value(detail, "读取时数据年龄", CellPresentation.age(item.optLong("ageMs", -1)))
    if (rat == "LTE" || rat == "GSM") value(detail, "RSSI", cellMetric(item, "rssi", "dBm"))
    if (nr) {
        value(detail, "CSI-RSRP", cellMetric(item, "csiRsrp", "dBm"))
        value(detail, "CSI-RSRQ", cellMetric(item, "csiRsrq", "dB"))
        value(detail, "CSI-SINR", cellMetric(item, "csiSinr", "dB"))
    }
    if (useRsrp) value(detail, "系统信号强度", cellMetric(item, "dbm", "dBm"))
    addRadioActions(detail, item, snapshot, carrier = false)
    showPanel(cellName(item), detail)
}

private fun MainActivity.addRadioActions(panel: LinearLayout, item: JSONObject, snapshot: JSONObject,
                                         carrier: Boolean) {
    val rat = item.optString("rat")
    if (rat != "LTE" && rat != "NR") return
    val channel = item.measurement("channel")
    val bandText = if (carrier) item.measurement("band")?.toString().orEmpty() else cellBands(item)
    separator(panel)
    CellRadioInfo.conflictingRange(rat, bandText.toIntOrNull(), channel)?.let { range ->
        val band = if (rat == "LTE") "B$bandText" else "n$bandText"
        paragraph(panel, "系统上报的 ${cellChannelLabel(item)} $channel 超出 $band 的下行范围 ${range.first}–${range.last}。请先核对，勿直接用于配置。", WARN)
    }
    if (channel != null) {
        val khz = if (rat == "LTE") RadioSpectrum.lte(channel)?.frequency(channel) else RadioSpectrum.nrFrequency(channel)
        listRow(panel, R.drawable.ic_calculator, "频点查询", khz?.let { "${RadioSpectrum.formatMhz(it)} MHz" } ?: "") {
            lookupChannel(rat, channel)
        }
    }
    if (rat == "NR") paragraph(panel, "这里的 NR 载波编号不能直接作为 SSB 锁频编号。")
    if (Build.DEVICE != "caiman" || !rootReady) {
        paragraph(panel, "当前设备仅提供测量和查询。无线电写入限已适配的 Pixel 9 Pro。")
        return
    }
    fun sameSim() = !busy && rootReady && selectedSub == snapshot.optInt("subId", -1)
    if (rat == "LTE" && root.hasRootIdentity()) {
        if (channel != null) clickableRow(panel, "带入 LTE 频点草稿", channel.toString()) {
            if (sameSim()) openLteFrequency(item)
        }
        if (bandText.isNotBlank()) {
            clickableRow(panel, "带入 LTE 频段草稿", bandText) {
                if (sameSim()) openModemBandSelection(bandText, false)
            }
            if (Build.SKU == "GR83Y") clickableRow(panel, "从允许列表排除", bandText) {
                if (sameSim()) openModemBandSelection(bandText, true)
            }
        }
    }
    if (!carrier) clickableRow(panel, "带入 Android 扫描范围", "编辑草稿") {
        if (sameSim()) prepareScan(item, snapshot)
    }
}

private fun MainActivity.prepareScan(item: JSONObject, snapshot: JSONObject) {
    val nr = item.optString("rat") == "NR"
    val bands = cellBands(item)
    val channel = item.measurement("channel")
    val cells = snapshot.optJSONArray("cells") ?: JSONArray()
    val anchor = if (nr) (0 until cells.length()).mapNotNull { cells.optJSONObject(it) }
        .filter { it.optString("rat") == "LTE" && cellRole(it) in listOf(0, 2) && cellBands(it).isNotEmpty() }
        .minByOrNull { cellRole(it) } else null
    val messages = mutableListOf<String>()
    if (bands.isEmpty()) messages.add("频段未确认，请手动补充后再核对。")
    if (inferredBand(item) != null) messages.add("LTE 频段由 EARFCN 推算。")
    if (anchor != null) messages.add("已带入 LTE ${cellBands(anchor)} 作为 NSA 锚点，未限定 LTE 频点。")
    else if (nr) messages.add("未发现 LTE 服务频段。若使用 NSA，请手动补充 LTE。")
    else messages.add("这次只带入 LTE。请核对是否还需要 NR。")
    messages.add("下一步只填入草稿。应用时将替换该 SIM 的扫描范围，无法锁定 PCI。")
    fun load(includeChannel: Boolean) {
        if (busy || !rootReady || snapshot.optInt("subId", -1) != selectedSub) return
        val draft = arrayOf("", "", "", "")
        val offset = if (nr) 2 else 0
        draft[offset] = bands
        if (includeChannel && channel != null) draft[offset + 1] = channel.toString()
        if (anchor != null) draft[0] = cellBands(anchor)
        stageScanDraft(draft, messages.dropLast(1).joinToString(""))
    }
    val title = cellName(item)
    val dialog = AlertDialog.Builder(this).setTitle("填入扫描草稿 · $title")
        .setMessage(messages.joinToString("\n")).setNegativeButton("取消", null)
    if (channel != null) dialog.setPositiveButton("带入频点 $channel") { _, _ -> load(true) }
    if (bands.isNotEmpty()) dialog.setNeutralButton("仅频段") { _, _ -> load(false) }
    if (bands.isEmpty() && channel == null) dialog.setPositiveButton("手动填写") { _, _ -> load(false) }
    dialog.show()
}
