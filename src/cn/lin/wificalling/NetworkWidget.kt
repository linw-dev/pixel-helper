package cn.lin.wificalling

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** No polling, permission request or privileged reads. Use only an existing IPv6 observation. */
class NetworkWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        manager.updateAppWidget(ids, views(context))
    }

    companion object {
        const val HOME = "cn.lin.wificalling.OPEN_HOME"
        const val CALLS = "cn.lin.wificalling.OPEN_CALLS"
        const val CHECK = "cn.lin.wificalling.OPEN_CHECK"
        const val PROXY = "cn.lin.wificalling.OPEN_PROXY_CHECK"

        fun refresh(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, NetworkWidget::class.java))
            if (ids.isNotEmpty()) manager.updateAppWidget(ids, views(context))
        }

        private fun views(context: Context): RemoteViews {
            fun open(action: String): PendingIntent {
                val intent = Intent(context, MainActivity::class.java).setAction(action)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                return PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE)
            }
            val home = open(HOME)
            val calls = open(CALLS)
            val calc = open("cn.lin.wificalling.OPEN_CALCULATOR")
            val control = open(MainActivity.OPEN_IPV6)
            val check = open(CHECK)
            val proxy = open(PROXY)
            val cells = open("cn.lin.wificalling.OPEN_CELLS")
            val mode = WifiIpv6Service.mode(context)
            val state = WifiIpv6Service.reading
            val short = when (mode) {
                WifiIpv6Mode.SYSTEM -> "系统"
                WifiIpv6Mode.LINKED -> "联动"
                WifiIpv6Mode.ON, WifiIpv6Mode.OFF -> "手动"
            }
            val detail = when {
                state.paused -> "$short · 已暂停"
                state.checking -> "$short · 核对中"
                state.warning -> "$short · 需检查"
                state.waitingForWifi -> "$short · 等待网卡"
                state.enabled != null -> {
                    val time = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(WifiIpv6Service.changedAt))
                    "$short · $time ${if (state.enabled) "已开" else "已关"}"
                }
                else -> mode.label
            }
            fun layout(wide: Boolean, rows: Int) = RemoteViews(context.packageName, R.layout.network_widget).apply {
                setTextViewText(R.id.widget_detail, detail)
                setColor(R.id.widget_detail, "setTextColor", if (state.warning) R.color.warning else R.color.muted)
                setContentDescription(R.id.widget_wifi, "Wi-Fi IPv6，${mode.label}，$detail，打开控制页")
                setViewVisibility(R.id.widget_icon, if (wide) View.VISIBLE else View.GONE)
                setViewVisibility(R.id.widget_check, if (wide) View.GONE else View.VISIBLE)
                setViewVisibility(R.id.widget_check_label, if (wide) View.VISIBLE else View.GONE)
                setViewVisibility(R.id.widget_tools, if (rows >= 2) View.VISIBLE else View.GONE)
                setViewVisibility(R.id.widget_more, if (rows >= 3) View.VISIBLE else View.GONE)
                setViewVisibility(R.id.widget_home, if (rows >= 3) View.VISIBLE else View.GONE)
                setOnClickPendingIntent(R.id.widget_home, home)
                setOnClickPendingIntent(R.id.widget_calls, calls)
                setOnClickPendingIntent(R.id.widget_calc, calc)
                setOnClickPendingIntent(R.id.widget_check_label, check)
                setOnClickPendingIntent(R.id.widget_wifi, control)
                setOnClickPendingIntent(R.id.widget_check, check)
                setOnClickPendingIntent(R.id.widget_proxy, proxy)
                setOnClickPendingIntent(R.id.widget_cells, cells)
            }
            return RemoteViews(mapOf(
                SizeF(180f, 52f) to layout(false, 1),
                SizeF(270f, 52f) to layout(true, 1),
                SizeF(180f, 115f) to layout(false, 2),
                SizeF(270f, 115f) to layout(true, 2),
                SizeF(180f, 228f) to layout(false, 3),
                SizeF(270f, 228f) to layout(true, 3)
            ))
        }
    }
}

internal fun MainActivity.requestNetworkWidget() {
    val manager = AppWidgetManager.getInstance(this)
    val component = ComponentName(this, NetworkWidget::class.java)
    if (!manager.isRequestPinAppWidgetSupported || !manager.requestPinAppWidget(component, null, null)) {
        showHelp("添加桌面小组件", "当前桌面不支持从应用内添加。请长按桌面空白处，打开「小组件」，找到 Pixel 助手 4 的「网络与 IPv6」。")
    }
}
