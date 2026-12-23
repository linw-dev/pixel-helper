package cn.lin.wificalling

import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Edits the caller's draft, never the device. Keep each chip in place while changing selection
 * so keyboard focus, TalkBack and scroll position survive multi-band edits.
 */
internal fun PixelActivity.bandGrid(
    prefix: String,
    available: Set<Int>,
    selected: MutableSet<Int>,
    editable: Boolean = true,
    changed: () -> Unit
): LinearLayout {
    val body = column()
    val header = row()
    val count = text("", 13, MUTED)
    header.addView(count, flex())
    body.addView(header)
    val choices = (available + selected).sorted()
    val config = resources.configuration
    val width = minOf(config.screenWidthDp, 640) - 76
    val columns = (width / (54 * config.fontScale.coerceAtLeast(1f))).toInt().coerceIn(3, 7)
    val chips = linkedMapOf<Int, TextView>()
    fun bind(band: Int, chip: TextView) {
        val checked = band in selected
        val valid = band in available
        if (chip.background != null && chip.isSelected == checked) return
        chip.isSelected = checked
        chip.isEnabled = editable && (valid || checked)
        chip.setTextColor(when {
            !valid -> WARN
            checked -> ON_GREEN
            else -> INK
        })
        chip.background = ripple(when {
            !valid -> WARN_TINT
            checked -> GREEN
            else -> SOFT
        }, false, 13)
        val state = if (checked) "已选" else "未选"
        val hint = when {
            !valid -> "，不在可用列表中"
            prefix == "B" && band == 29 -> "，仅补充下行"
            else -> ""
        }
        chip.contentDescription = "$prefix$band，$state$hint"
    }
    fun update(notify: Boolean) {
        count.setIfChanged("已选 ${selected.size} / ${choices.size}")
        for ((band, chip) in chips) bind(band, chip)
        if (notify) changed()
    }
    fun bulk(label: String, action: () -> Unit) {
        header.addView(toolAction(label) { action(); update(true) }.apply { isEnabled = editable })
    }
    bulk("全选") { selected.clear(); selected.addAll(available) }
    bulk("反选") {
        val inverse = available - selected
        selected.clear()
        selected.addAll(inverse)
    }
    bulk("清空") { selected.clear() }
    for (group in choices.chunked(columns)) {
        val line = row()
        for (i in 0 until columns) {
            val params = flex(start = if (i == 0) 0 else 6)
            val band = group.getOrNull(i)
            if (band == null) {
                line.addView(View(this), params)
                continue
            }
            val chip = bold("$prefix$band", 14).apply {
                isFocusable = true
                gravity = Gravity.CENTER
                minimumHeight = dp(48)
                pad(this, 1, 4, 1, 4)
                setOnClickListener {
                    if (!selected.remove(band)) selected.add(band)
                    update(true)
                }
            }
            line.addView(chip, params)
            chips[band] = chip
        }
        body.addView(line, fill(bottom = 6))
    }
    update(false)
    return body
}
