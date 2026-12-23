package cn.lin.wificalling

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.widget.TextView

/** A single live view shared by the dashboard and network detail page. */
internal class NetworkCard(private val ui: PixelActivity, open: (() -> Unit)? = null) {
    val view = ui.column()
    private val white = Color.WHITE
    private val secondary = Color.rgb(195, 233, 227)
    private val mint = Color.rgb(134, 248, 212)
    private val amber = Color.rgb(255, 214, 148)
    private val name = ui.bold("", 33, white)
    private val state = ui.bold("", 13, mint)
    private val mark = ui.icon(R.drawable.ic_network, mint)
    private val ipv4 = ui.bold("", 15, white)
    private val ipv6 = ui.bold("", 15, white)
    private val dns = ui.bold("", 15, white)

    init {
        with(ui) {
            view.background = Waves(ui).apply { cornerRadius = dp(26).toFloat() }
            view.clipToOutline = true
            view.layoutParams = fill()
            pad(view, 20, 18, 20, 19)
            val top = row()
            top.addView(text("默认网络", 13, secondary), flex())
            if (open != null) {
                top.addView(icon(R.drawable.ic_chevron_right, secondary), square(19))
                view.foreground = RippleDrawable(ColorStateList.valueOf(0x22ffffff),
                    null, surface(Color.WHITE, false, 26))
                view.isFocusable = true
                view.setOnClickListener { open() }
            }
            view.addView(top)
            val focus = row()
            val identity = column()
            identity.addView(name)
            identity.addView(state, fill(top = 3))
            focus.addView(identity, flex())
            mark.background = surface(0x18ffffff, false, 40)
            pad(mark, 15, 15, 15, 15)
            focus.addView(mark, square(64).apply { marginEnd = dp(8) })
            view.addView(focus, fill(top = 8, bottom = 17))
            view.addView(View(ui).apply { setBackgroundColor(0x33ffffff) }, fill().apply { height = 1 })
            val metrics = if (stackLabels) column() else row()
            fun addMetric(label: String, detail: TextView) {
                if (stackLabels) {
                    val metric = row()
                    metric.addView(text(label, 12, secondary), flex())
                    detail.gravity = Gravity.END
                    metric.addView(detail, flex())
                    metrics.addView(metric, fill(top = 5))
                } else {
                    val metric = column()
                    metric.addView(text(label, 12, secondary))
                    metric.addView(detail, fill(top = 4))
                    metrics.addView(metric, flex())
                }
            }
            addMetric("IPv4", ipv4)
            addMetric("IPv6", ipv6)
            addMetric("私人 DNS", dns)
            view.addView(metrics, fill(top = 14))
        }
    }

    fun bind(network: NetworkStatus) {
        name.setIfChanged(network.transport.label)
        val color = when (network.connection) {
            Connection.VALID -> mint
            Connection.PENDING -> secondary
            else -> amber
        }
        state.setIfChanged(network.connection.label)
        state.setTextColor(color)
        mark.setImageResource(network.transport.icon)
        mark.imageTintList = ColorStateList.valueOf(color)
        ipv4.setIfChanged(network.ipv4Label)
        ipv6.setIfChanged(network.ipv6Label)
        dns.setIfChanged(network.privateDnsLabel)
    }

    private class Waves(context: Context) : GradientDrawable(Orientation.TL_BR,
        intArrayOf(Color.rgb(8, 49, 58), Color.rgb(11, 78, 79), Color.rgb(12, 102, 91))) {
        private val density = context.resources.displayMetrics.density
        private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = density
        }
        private val point = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x77a4f8df }
        private val sizes = floatArrayOf(43f, 56f, 69f, 82f, 95f, 108f, 121f, 134f)
        private val centerX get() = bounds.width() - 60f * density
        private val centerY get() = 79f * density

        override fun draw(canvas: Canvas) {
            super.draw(canvas)
            ring.color = 0xff9fe7cf.toInt()
            for (i in sizes.indices) {
                ring.alpha = 46 - i * 6
                canvas.drawCircle(centerX, centerY, sizes[i] * density, ring)
            }
            canvas.drawCircle(centerX - density * 44, centerY - density * 35, density * 2.6f, point)
            canvas.drawCircle(centerX + density * 35, centerY + density * 25, density * 2, point)
            canvas.drawCircle(centerX - density * 67, centerY + density * 47, density * 1.6f, point)
        }
    }
}
