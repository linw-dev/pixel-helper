package cn.lin.wificalling

import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Typeface
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout

internal class ChannelQuery {
    var mode = 0
    val fields = arrayOf("", "", "", "")

    fun save(out: Bundle) {
        out.putInt("calculator.mode", mode)
        out.putStringArray("calculator.fields", fields)
    }

    fun restore(saved: Bundle?) {
        if (saved == null) return
        mode = saved.getInt("calculator.mode")
        saved.getStringArray("calculator.fields")?.copyInto(fields)
    }
}

internal fun MainActivity.lookupChannel(rat: String, channel: Int) {
    val kind = when (rat) {
        "LTE" -> 0
        "NR" -> 1
        else -> return
    }
    openCalculator(kind, channel.toString())
}

internal fun MainActivity.openCalculator(kind: Int, input: String? = null) {
    if (input != null) channelQuery.fields[kind] = input
    channelQuery.mode = kind
    if (tab == Screen.CALCULATOR) render()
    open(Screen.CALCULATOR)
}

internal fun MainActivity.renderCalculator() {
    val query = channelQuery
    val kind = query.mode
    val mhz = kind == 2
    val modes = listOf("LTE", "5G NR", "MHz 反查", "GSCN")
    val prompts = listOf("下行 EARFCN", "NR-ARFCN", "频率 · MHz", "同步栅格编号 · GSCN")
    val examples = listOf(listOf("1300", "6300", "40540"), listOf("422000", "630000", "640000"),
        listOf("1815", "2110", "3500"), listOf("7499", "7811", "7916"))
    val tabs = segments(modes, kind) {
        query.mode = it
        render()
    }
    page.addView(tabs)
    val form = card()
    heading(form, prompts[kind])
    val input = EditText(this)
    inputStyle(input)
    input.inputType = InputType.TYPE_CLASS_NUMBER or if (mhz) InputType.TYPE_NUMBER_FLAG_DECIMAL else 0
    input.imeOptions = input.imeOptions or EditorInfo.IME_ACTION_DONE
    input.filters = arrayOf(InputFilter.LengthFilter(14))
    input.isSingleLine = true
    input.typeface = Typeface.MONOSPACE
    input.textSize = 20f
    input.hint = if (mhz) "最多 3 位小数" else "输入频点编号"
    input.contentDescription = prompts[kind]
    input.setText(query.fields[kind])
    input.setSelection(input.length())
    input.setOnEditorActionListener { _, action, _ ->
        if (action != EditorInfo.IME_ACTION_DONE) false else {
            input.clearFocus()
            window.insetsController?.hide(WindowInsets.Type.ime())
            true
        }
    }
    form.addView(input, fill(top = 5))
    val samples = row()
    samples.addView(text("示例", 13, MUTED))
    for (example in examples[kind]) {
        val item = toolAction(example) {
            input.setText(example)
            input.setSelection(input.length())
        }
        pad(item, 0, 6, 0, 6)
        samples.addView(item, flex())
    }
    form.addView(samples, fill(top = 4))
    pad(form, 16, 16, 16, 5)
    val output = column()
    val prompt = column().apply {
        background = surface(TINT, false, 22)
        pad(this, 16, 18, 16, 18)
        addView(bold("离线换算", 16, GREEN))
        addView(text("输入${prompts[kind]}，或点选示例查看换算结果。", 14, INK), fill(top = 8))
        visibility = View.GONE
    }
    val results = column()
    output.addView(prompt, fill(top = 12))
    output.addView(results)
    val pair = column().apply {
        gravity = Gravity.TOP
        addView(form)
        addView(output)
        setOnApplyWindowInsetsListener { _, insets ->
            val cfg = resources.configuration
            val wide = cfg.screenWidthDp >= 720 && cfg.screenHeightDp < 520 && !stackLabels
            val compact = cfg.screenHeightDp < 520 && insets.isVisible(WindowInsets.Type.ime())
            if (!compact && tabs.visibility == View.GONE && input.hasFocus()) {
                post { if (isAttachedToWindow && shell.scroll.scrollY < dp(72)) shell.scroll.scrollTo(0, 0) }
            }
            tabs.visibility = if (compact) View.GONE else View.VISIBLE
            prompt.visibility = if (wide && input.text.isEmpty()) View.VISIBLE else View.GONE
            samples.visibility = if (compact) View.GONE else View.VISIBLE
            if (wide != (orientation == LinearLayout.HORIZONTAL)) {
                orientation = if (wide) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
                form.layoutParams = if (wide) flex().apply { topMargin = dp(12) } else fill(top = 12)
                output.layoutParams = if (wide) flex(1.12f, 12) else fill()
            }
            insets
        }
    }
    page.addView(pair)

    fun renderResult() {
        results.removeAllViews()
        val raw = query.fields[kind]
        prompt.visibility = if (pair.orientation == LinearLayout.HORIZONTAL && raw.isEmpty()) View.VISIBLE else View.GONE
        if (raw.isEmpty()) return
        val result = card()
        results.addView(result)
        val channel = raw.toIntOrNull()
        val band = channel?.let(RadioSpectrum::lte)
        val khz = when (kind) {
            0 -> if (channel != null) band?.frequency(channel) else null
            1 -> channel?.let(RadioSpectrum::nrFrequency)
            2 -> RadioSpectrum.parseMhz(raw)
            else -> channel?.let(RadioSpectrum::syncKhz)
        }
        if (khz == null) {
            paragraph(result, when (kind) {
                0 -> "未匹配到 LTE 下行频段，请检查 EARFCN。"
                1 -> "请输入 0 到 3279165 之间的 NR-ARFCN 整数。"
                2 -> "请输入有效频率，最多保留 3 位小数。"
                else -> "常规同步栅格支持 GSCN 2 到 26639。"
            }, WARN)
            return
        }
        val frequency = "${RadioSpectrum.formatMhz(khz)} MHz"
        val line = row()
        line.addView(bold(frequency, 25, GREEN).apply { setTextIsSelectable(true) }, flex())
        val resultText = StringBuilder(frequency)
        line.addView(iconButton(R.drawable.ic_copy, "复制查询结果") {
            getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("频点查询", resultText.toString()))
        })
        result.addView(line)
        fun metric(title: String, description: String) {
            value(result, title, description)
            resultText.append("\n$title  $description")
        }
        when (kind) {
            0 -> {
                metric("LTE 下行", "B${band!!.number} · $channel")
                metric("频点范围", "${band.first} – ${band.last}")
                if (band.number == 29) paragraph(result, "B29 只用于补充下行，不能单独驻留。", WARN)
            }
            1 -> metric("NR-ARFCN", "$channel")
            3 -> metric("NR-ARFCN", RadioSpectrum.nrChannel(khz).toString())
            2 -> {
                val lte = RadioSpectrum.lteAt(khz)
                if (lte.isEmpty()) metric("LTE 下行", "无精确匹配")
                for ((number, earfcn) in lte) metric("LTE B$number", "EARFCN $earfcn")
                val nr = RadioSpectrum.nrChannel(khz)
                metric("NR-ARFCN", nr?.toString() ?: "无精确匹配")
            }
        }
        val nr = RadioSpectrum.nrChannel(khz)
        if (kind != 0 && nr != null) {
            val sync = RadioSpectrum.gscn(khz)
            metric("常规 GSCN", when (sync) {
                2 -> "2 · 保留值"
                null -> "无精确匹配"
                else -> sync.toString()
            })
            val candidates = RadioSpectrum.nrCandidates(nr).joinToString("  ·  ") { "n$it" }
            metric("NR 候选范围", candidates.ifEmpty { "未收录" })
        }
    }

    renderResult()
    input.onTextChanged {
        query.fields[kind] = it
        renderResult()
    }
    val bands = card()
    listRow(bands, R.drawable.ic_nav_radio, "频段速查", "B3、n78 等") {
        val number = query.fields[kind].toIntOrNull()
        val initial = when (kind) {
            0 -> number?.let { RadioSpectrum.lte(it)?.number }
            1 -> number?.let { RadioSpectrum.nrCandidates(it).singleOrNull() }
            else -> null
        }
        showBandLookup(kind == 0, initial)
    }
    page.addView(bands)
    val notes = card()
    heading(notes, "换算说明")
    paragraph(notes, when (kind) {
        0 -> "按 LTE 下行频点表换算。涵盖 Android 扫描接口的频段和 B29，预留区间不推算。"
        3 -> "按 3GPP TS 38.104 表 5.4.3.1-1 换算带宽大于 3 MHz 的常规同步栅格。具体频段还受子载波间隔、带宽等条件限制。匹配不代表所在小区使用了此 SSB。"
        1 -> "按 5G NR 全局频率栅格换算。可能有多个频段覆盖同一频率，候选范围不代表实测频段，也不能据此确定 SSB 频点。"
        else -> "仅列出与输入频率精确匹配的 LTE 下行频点和 5G 全局栅格编号。NR 候选按下行范围列出，未检查特定频段的步进或带宽。"
    })
    if (kind == 1 || kind == 2) paragraph(notes, "常规 GSCN 仅检查大于 3 MHz 带宽的全局同步栅格，不自动取最近值。")
    paragraph(notes, "离线查询，无需授权。结果不代表本机支持的频段，不会修改基带。")
    page.addView(notes)
}
