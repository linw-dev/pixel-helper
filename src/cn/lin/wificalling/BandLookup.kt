package cn.lin.wificalling

import android.text.InputFilter
import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.widget.EditText

internal fun MainActivity.showBandLookup(initialLte: Boolean, number: Int? = null) {
    var lte = initialLte
    val body = column()
    val selector = column()
    body.addView(selector)
    val editor = row()
    val mark = bold("", 19, GREEN)
    val input = EditText(this).apply {
        inputStyle(this)
        inputType = InputType.TYPE_CLASS_NUMBER
        isSingleLine = true
        filters = arrayOf(InputFilter.LengthFilter(3))
        imeOptions = imeOptions or EditorInfo.IME_ACTION_DONE
        hint = "输入频段编号"
        setText(number?.toString().orEmpty())
        setSelection(length())
    }
    editor.addView(mark, square(32).apply { mark.gravity = android.view.Gravity.CENTER })
    editor.addView(input, flex(start = 6))
    body.addView(editor, fill(top = 15))
    val examples = row()
    body.addView(examples, fill(top = 4))
    val result = column()
    body.addView(result)
    fun update() {
        result.removeAllViews()
        val band = input.text.toString().toIntOrNull()
        if (band == null) {
            paragraph(result, "按频段编号查看下行频点和中心频率范围。也可在全局搜索直接输入 B3 或 n78。")
            return
        }
        val range = RadioSpectrum.downlink(lte, band)
        if (range == null) {
            paragraph(result, "没有收录 ${mark.text}$band 的下行范围。请核对制式和编号，部分频段只用于上行。", WARN)
            return
        }
        val hero = column().apply {
            background = surface(TINT, false, 18)
            pad(this, 15, 14, 15, 14)
        }
        val label = if (lte) "LTE B$band" else "5G NR n$band"
        val unit = if (lte) "EARFCN" else "NR-ARFCN"
        val first = range.channels.first
        val last = range.channels.last
        hero.addView(bold("$label 下行", 14, GREEN))
        hero.addView(bold(range.mhz, 20), fill(top = 6))
        hero.addView(text("$unit   $first – $last", 14, INK), fill(top = 7))
        result.addView(hero, fill(top = 4, bottom = 8))
        if (band == 29) paragraph(result, "补充下行频段，不能单独驻留。", WARN)
        if (!lte) paragraph(result, "这是下行编号跨度，具体可用频点还受信道栅格、带宽和设备能力限制。不能据此推断 SSB。")
        else paragraph(result, "显示首末下行频点的中心频率。实际支持情况受设备和运营商限制。")
        fun open(channel: Int) {
            detailPanel?.dismiss()
            lookupChannel(if (lte) "LTE" else "NR", channel)
        }
        clickableRow(result, "查询首个编号", first.toString()) { open(first) }
        clickableRow(result, "查询末个编号", last.toString()) { open(last) }
    }
    fun bind() {
        selector.removeAllViews()
        selector.addView(segments(listOf("LTE", "5G NR"), if (lte) 0 else 1) {
            lte = it == 0
            bind()
        })
        mark.text = if (lte) "B" else "n"
        input.contentDescription = if (lte) "LTE 频段编号" else "5G NR 频段编号"
        examples.removeAllViews()
        val numbers = if (lte) listOf(1, 3, 8, 20, 41) else listOf(28, 41, 77, 78, 79)
        for (band in numbers) {
            val example = toolAction("${mark.text}$band") {
                input.setText(band.toString())
                input.setSelection(input.length())
            }
            pad(example, 0, 6, 0, 6)
            examples.addView(example, flex())
        }
        update()
    }
    input.onTextChanged { update() }
    bind()
    showPanel("频段速查", body)
}
