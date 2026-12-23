package cn.lin.wificalling

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

internal fun MainActivity.routeColor(route: String) = when (route) {
    Transport.WIFI.label -> GREEN
    Transport.MOBILE.label -> SKY
    Transport.VPN.label -> IRIS
    "无默认网络" -> WARN
    else -> MUTED
}

/** The scrubber also exposes the position through the accessible SeekBar under the strip. */
internal class RegistrationStrip(private val ui: MainActivity, private val log: WatchLog,
                                 private val window: IntRange,
                                 private val seekTo: (Int) -> Unit) : View(ui) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val gap = ui.dp(5).toFloat()
    private data class Segment(val start: Long, var end: Long, val color: Int)

    // A long recording can have thousands of samples but only a few changes.
    // Merge adjacent intervals once so dragging the cursor only paints the runs.
    private fun segments(colorOf: (WatchPoint) -> Int?) = buildList<Segment> {
        for (i in 0 until log.points.lastIndex) {
            val start = log.points[i].elapsed
            val end = log.points[i + 1].elapsed
            if (end <= window.first) continue
            if (start >= window.last) break
            if (!log.config.continuous(end - start)) continue
            val color = colorOf(log.points[i]) ?: continue
            val last = lastOrNull()
            if (last != null && last.color == color && last.end == start) last.end = end
            else add(Segment(start, end, color))
        }
    }
    private fun statusColor(flag: Boolean?) = when (flag) { true -> ui.GREEN; false -> ui.WARN; null -> null }
    private val upper = segments {
        if (!log.config.networkOnly) statusColor(it.registered)
        else if (it.hasRoute == null) null else ui.routeColor(it.route)
    }
    private val lower = segments { statusColor(if (log.config.networkOnly) it.validated else it.wifi) }
    var cursorMs = 0
        set(value) {
            field = value
            invalidate()
        }

    init {
        contentDescription = if (log.config.networkOnly) "上方为默认网络类型，下方为系统验证状态。拖动下方滑块可查看具体读数。"
            else "上方为 IMS 注册，下方为 WLAN 语音。绿色可用，橙色不可用，灰色表示未知。"
    }

    override fun onDraw(canvas: Canvas) {
        val scale = width.toFloat() / max(1, window.last - window.first)
        val h = (height - gap) / 2f
        paint.color = ui.SOFT
        canvas.drawRect(0f, 0f, width.toFloat(), h, paint)
        canvas.drawRect(0f, h + gap, width.toFloat(), height.toFloat(), paint)
        fun track(y: Float, segments: List<Segment>) {
            for (segment in segments) {
                paint.color = segment.color
                canvas.drawRect((segment.start - window.first) * scale, y, (segment.end - window.first) * scale, y + h, paint)
            }
        }
        track(0f, upper)
        track(h + gap, lower)
        val x = (cursorMs.coerceIn(window) - window.first) * scale
        paint.color = ui.INK
        paint.strokeWidth = ui.dp(3).toFloat()
        canvas.drawLine(x, 0f, x, height.toFloat(), paint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_UP) {
            val offset = (event.x / width * (window.last - window.first)).roundToInt()
            seekTo((window.first + offset).coerceIn(window))
            performClick()
        }
        return true
    }
    override fun performClick(): Boolean { super.performClick(); return true }
}

/** Local metre grid only. Never loads remote tiles or receives geographic coordinates. */
internal class CoverageMap(private val ui: MainActivity, points: Map<GridPoint, List<Int>>,
                           private val describe: (String) -> Unit) : View(ui) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private var factor = 1
    private val bins: Map<GridPoint, List<Int>>
    private val minX: Int
    private val maxY: Int
    private val cols: Int
    private val rows: Int
    private var left = 0f
    private var top = 0f
    private var scale = 1f
    private var chosen: GridPoint? = null

    init {
        val dx = points.keys.maxOf { it.east } - points.keys.minOf { it.east }
        val dy = points.keys.maxOf { it.north } - points.keys.minOf { it.north }
        while (max(dx, dy) / factor > 20) factor *= 2
        bins = points.entries.groupBy {
            GridPoint(Math.floorDiv(it.key.east, factor), Math.floorDiv(it.key.north, factor))
        }.mapValues { entry -> entry.value.flatMap { it.value } }
        minX = bins.keys.minOf { it.east } - 1
        maxY = bins.keys.maxOf { it.north } + 1
        cols = bins.keys.maxOf { it.east } - minX + 2
        rows = maxY - bins.keys.minOf { it.north } + 2
        contentDescription = "相对覆盖热力图，北向上。${bins.size} 个有信号观测的网格，边长约 ${factor * 60} 米。"
        describe("北向上 · 每格约 ${factor * 60} 米 · ${bins.size} 格，点按查看均值")
        background = ui.surface(ui.SOFT, false, 16)
    }

    override fun onDraw(canvas: Canvas) {
        scale = min(width.toFloat() / cols, height.toFloat() / rows)
        left = (width - cols * scale) / 2
        top = (height - rows * scale) / 2
        paint.strokeWidth = 1f
        paint.color = ui.BORDER
        for (i in 0..cols) canvas.drawLine(left + i * scale, top, left + i * scale, top + rows * scale, paint)
        for (i in 0..rows) canvas.drawLine(left, top + i * scale, left + cols * scale, top + i * scale, paint)
        for ((key, values) in bins) {
            val x = left + (key.east - minX) * scale
            val y = top + (maxY - key.north) * scale
            val dbm = values.average().roundToInt()
            paint.color = when {
                dbm >= -90 -> ui.GREEN
                dbm >= -105 -> ui.SKY
                dbm >= -115 -> ui.WARN
                else -> ui.DANGER
            }
            rect.set(x + 1, y + 1, x + scale - 1, y + scale - 1)
            canvas.drawRoundRect(rect, scale * .12f, scale * .12f, paint)
            if (scale > ui.dp(40)) {
                paint.color = ui.SURFACE
                paint.textSize = minOf(scale / 3, ui.dp(16).toFloat())
                paint.textAlign = Paint.Align.CENTER
                canvas.drawText(dbm.toString(), x + scale / 2, y + scale / 2 - (paint.ascent() + paint.descent()) / 2, paint)
            }
            if (key == chosen) {
                paint.style = Paint.Style.STROKE
                paint.color = ui.INK
                paint.strokeWidth = ui.dp(2).toFloat()
                canvas.drawRoundRect(rect, scale * .12f, scale * .12f, paint)
                paint.style = Paint.Style.FILL
            }
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_UP) {
            val key = GridPoint(minX + floor((event.x - left) / scale).toInt(), maxY - floor((event.y - top) / scale).toInt())
            val values = bins[key]
            chosen = key
            describe(if (values == null) "这格没有可用观测。" else
                if (values.size == 1) "观测  ${values.first()} dBm  ·  1 次"
                else "平均 ${values.average().roundToInt()} dBm  ·  ${values.min()} 至 ${values.max()}  ·  ${values.size} 次")
            invalidate()
            performClick()
        }
        return true
    }
    override fun performClick(): Boolean { super.performClick(); return true }
}
