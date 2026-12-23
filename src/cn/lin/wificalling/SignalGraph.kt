package cn.lin.wificalling

import android.graphics.Canvas
import android.graphics.Paint
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.abs
import kotlin.math.ceil

/** Times are elapsedRealtime ticks, so a system clock adjustment cannot move plotted readings. */
internal class SignalGraph(private val ui: PixelActivity) : View(ui) {
    private val density = resources.displayMetrics.density
    private val grid = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ui.BORDER
        strokeWidth = density * .7f
    }
    private val labels = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ui.MUTED
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 11f, resources.displayMetrics)
    }
    private val axisWidth = maxOf(34f * density, labels.measureText("-155") + 7f * density)
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        strokeWidth = density * 2.2f
    }
    private val axis = Array(3) { "" }
    private var lte: List<SignalTimeline.Point> = emptyList()
    private var nr: List<SignalTimeline.Point> = emptyList()
    private var metric = SignalMetric.RSRP
    private var end = 0L
    private var span = SignalTimeline.WINDOW
    private var lower = 0
    private var upper = 0
    private var empty = true
    private var cursor = -1L
    private var startText = ""
    private var centerText = ""
    var selectPoint: ((Int) -> Unit)? = null
    private val slop = ViewConfiguration.get(ui).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var dragging = false

    // Enabled only in the frozen, single-series review. Keep vertical scrolling on the sheet.
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val select = selectPoint ?: return super.onTouchEvent(event)
        if (empty) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                dragging = false
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = abs(event.x - downX)
                if (!dragging && dx > slop && dx > abs(event.y - downY)) {
                    dragging = true
                    parent.requestDisallowInterceptTouchEvent(true)
                }
                if (dragging) pick(event.x, select)
            }
            MotionEvent.ACTION_UP -> {
                if (dragging || abs(event.y - downY) <= slop) pick(event.x, select)
                if (!dragging) performClick()
            }
        }
        return true
    }

    private fun pick(x: Float, select: (Int) -> Unit) {
        val right = width - 6f * density
        val fraction = ((right - x) / (right - axisWidth)).coerceIn(0f, 1f)
        val time = end - (span * fraction).toLong()
        val points = lte.ifEmpty { nr }
        val index = points.indices.minByOrNull { abs(points[it].signal.time - time) } ?: return
        if (points[index].signal.time != cursor) select(index)
    }

    fun select(time: Long) {
        cursor = time
        invalidate()
    }

    fun display(metric: SignalMetric, end: Long, lte: List<SignalTimeline.Point>, nr: List<SignalTimeline.Point>) {
        this.metric = metric
        this.end = end
        this.lte = lte
        this.nr = nr
        var first = end
        var min = Int.MAX_VALUE
        var max = Int.MIN_VALUE
        fun range(points: List<SignalTimeline.Point>) {
            for (point in points) {
                first = minOf(first, point.signal.time)
                val value = point.signal.value(metric) ?: continue
                min = minOf(min, value)
                max = maxOf(max, value)
            }
        }
        range(lte)
        range(nr)
        empty = min > max
        if (!empty) {
            val unit = if (metric == SignalMetric.RSRP) 5 else 2
            val center = ((min + max) / (2.0 * unit)).let { kotlin.math.round(it).toInt() * unit }
            val half = maxOf(unit * 2, ceil(maxOf(center - min, max - center).toDouble() / unit).toInt() * unit + unit)
            upper = center + half
            lower = center - half
            axis[0] = upper.toString()
            axis[1] = center.toString()
            axis[2] = lower.toString()
            span = when {
                end - first <= 15_000 -> 15_000
                end - first <= 30_000 -> 30_000
                else -> SignalTimeline.WINDOW
            }
            startText = "${span / 1000} 秒前"
            centerText = if (span == 15_000L) "7.5 秒前" else "${span / 2000} 秒前"
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (empty) {
            labels.textAlign = Paint.Align.CENTER
            canvas.drawText("暂无 ${metric.name} 测量", width / 2f, height / 2f, labels)
            return
        }
        val left = axisWidth
        val right = width - 6f * density
        val top = labels.textSize + density
        val bottom = height - labels.textSize * 2 - 4f * density
        labels.textAlign = Paint.Align.LEFT
        for (i in 0..2) {
            val y = top + (bottom - top) * i / 2
            canvas.drawLine(left, y, right, y, grid)
            canvas.drawText(axis[i], 0f, y - (labels.ascent() + labels.descent()) / 2, labels)
        }
        val baseline = height - labels.descent() - 2f * density
        canvas.drawText(startText, left, baseline, labels)
        labels.textAlign = Paint.Align.CENTER
        val required = labels.measureText(centerText) +
            2 * maxOf(labels.measureText(startText), labels.measureText("本次读取")) + 12 * density
        if (right - left >= required) canvas.drawText(centerText, (left + right) / 2, baseline, labels)
        labels.textAlign = Paint.Align.RIGHT
        canvas.drawText("本次读取", right, baseline, labels)
        val xScale = (right - left) / span
        val yScale = (bottom - top) / (upper - lower)
        if (cursor >= 0 && cursor >= end - span && cursor <= end) {
            val x = right - (end - cursor) * xScale
            canvas.drawLine(x, top, x, bottom, grid)
        }
        drawTrack(canvas, right, bottom, xScale, yScale, lte, ui.GREEN, true)
        drawTrack(canvas, right, bottom, xScale, yScale, nr, ui.IRIS, false)
    }

    private fun drawTrack(canvas: Canvas, right: Float, bottom: Float, xScale: Float, yScale: Float,
                          points: List<SignalTimeline.Point>, color: Int, round: Boolean) {
        var lastX = 0f
        var lastY = 0f
        var previous = false
        for (i in points.indices) {
            val point = points[i]
            val sample = point.signal
            val value = sample.value(metric)
            if (value == null || sample.time < end - span) {
                previous = false
                continue
            }
            val x = right - (end - sample.time) * xScale
            val y = bottom - (value - lower) * yScale
            ink.color = color
            if (previous && point.joined) canvas.drawLine(lastX, lastY, x, y, ink)
            val selected = cursor == sample.time
            val changed = i > 0 && point.changed
            val radius = density * when {
                selected -> 5f
                changed || i == points.lastIndex -> 3.7f
                else -> 2.3f
            }
            if (changed || selected) {
                ink.color = if (changed) ui.WARN else color
                canvas.drawCircle(x, y, radius + 3f * density, ink)
                ink.color = ui.SURFACE
                canvas.drawCircle(x, y, radius + 1.5f * density, ink)
                ink.color = color
            }
            if (round) canvas.drawCircle(x, y, radius, ink)
            else canvas.drawRect(x - radius, y - radius, x + radius, y + radius, ink)
            lastX = x
            lastY = y
            previous = true
        }
    }
}
