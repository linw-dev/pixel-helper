package cn.lin.wificalling

import android.content.res.ColorStateList
import android.graphics.Color
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView

internal enum class Screen(val title: String) {
    HOME("Pixel 助手"),
    CALLS("WLAN 通话"),
    CELLS("小区监测"),
    BANDS("无线电"),
    CHANNELS("无线电"),
    SCAN("无线电"),
    LOGS("通话日志"),
    APN("APN 类型"),
    HISTORY("修改与恢复"),
    NETWORK("网络详情"),
    IPV6("Wi-Fi IPv6"),
    CALCULATOR("频点查询"),
    SETTINGS("设置"),
    CHECK("连接检查"),
    PRESETS("预设管理"),
    PROXY("NetProxy 控制"),
    VPN_FALLBACK("Google VPN 兜底"),
    JOURNAL("网络操作记录"),
    HEALTH("网络体检"),
    SCENES("网络场景"),
    WATCH("长期采集"),
    EXAMPLE("采集示例"),
    TRAFFIC("应用网络"),
    TAIL("Tailscale"),
    DEVICE("设备维护");

    val showsCalls get() = this == HOME || this == CALLS || this == CHECK
    val isRadio get() = this == BANDS || this == CHANNELS || this == SCAN
    val needsSim get() = this == CALLS || this == CELLS || isRadio || this == LOGS || this == APN
}

/** Only the page body changes when a command completes. Header, feedback and navigation stay attached. */
internal class AppShell(
    private val ui: PixelActivity,
    navigate: (Screen) -> Unit,
    goBack: () -> Unit,
    search: () -> Unit,
    refresh: () -> Unit,
    settings: () -> Unit
) {
    private class Tab(val screen: Screen, val view: LinearLayout, val icon: ImageView, val label: TextView)

    val page = ui.column()
    val scroll = ScrollView(ui)
    private val top = ui.row()
    private val pageTitle = ui.bold("", 23)
    private val brand = ImageView(ui)
    private val back = ui.iconButton(R.drawable.ic_back, "返回", goBack)
    private val searchButton = ui.iconButton(R.drawable.ic_search, "搜索功能", search)
    private val refreshButton = ui.iconButton(R.drawable.ic_refresh, "刷新通话状态", refresh)
    private val settingsButton = ui.iconButton(R.drawable.ic_settings, "设置", settings)
    private val progressSlot = android.widget.FrameLayout(ui)
    private val progress by lazy {
        ProgressBar(ui, null, android.R.attr.progressBarStyleHorizontal).also {
            it.indeterminateTintList = ColorStateList.valueOf(ui.GREEN)
            it.isIndeterminate = true
            progressSlot.addView(it, -1, -1)
        }
    }
    private val bar = ui.row()
    private val tabs = mutableListOf<Tab>()
    private var activeTab: Screen? = null
    private val banner = ui.row()
    private val notice by lazy { ui.text("", 14, ui.INK) }
    private val noticeIcon by lazy { ui.icon(R.drawable.ic_info, ui.INK) }
    private val stopWaiting by lazy { ui.toolAction("结束等待") {}.apply { visibility = View.GONE } }
    private val closeNotice by lazy { ui.iconButton(R.drawable.ic_close, "关闭提示") { message("", false) } }
    private val hideNotice = Runnable { banner.visibility = View.GONE }
    private var messageTitle = ""
    private var horizontalInset = 0

    init {
        with(ui) {
            val outer = column()
            val content = column()
            outer.setBackgroundColor(BG)
            outer.addView(content, LinearLayout.LayoutParams(-1, 0, 1f))
            top.minimumHeight = dp(64)
            top.addView(back)
            brand.setImageResource(R.drawable.ic_brand)
            brand.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            top.addView(brand, square(34).apply { marginEnd = dp(10) })
            pageTitle.isAccessibilityHeading = true
            pageTitle.maxLines = 1
            pageTitle.ellipsize = TextUtils.TruncateAt.END
            top.addView(pageTitle, flex())
            top.addView(refreshButton)
            top.addView(searchButton)
            top.addView(settingsButton)
            content.addView(top)
            content.addView(progressSlot, LinearLayout.LayoutParams(-1, dp(3)))

            scroll.isFillViewport = true
            scroll.clipToPadding = false
            scroll.isVerticalScrollBarEnabled = false
            scroll.addView(page)
            content.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

            banner.visibility = View.GONE
            content.addView(banner, fill(top = 6, bottom = 10))

            bar.setBackgroundColor(SURFACE)
            bar.elevation = dp(2).toFloat()
            fun addTab(screen: Screen, name: String, resource: Int) {
                val tab = column().apply {
                    gravity = Gravity.CENTER
                    minimumHeight = dp(60)
                    background = ripple(Color.TRANSPARENT, false, 22)
                    isFocusable = true
                    contentDescription = name
                    setOnClickListener { navigate(screen) }
                }
                val image = icon(resource, MUTED)
                pad(image, 0, 5, 0, 5)
                tab.addView(image, LinearLayout.LayoutParams(dp(56), dp(32)))
                val caption = bold(name, 12, MUTED)
                caption.gravity = Gravity.CENTER
                caption.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                pad(caption, 0, 3, 0, 0)
                tab.addView(caption)
                bar.addView(tab, flex())
                tabs += Tab(screen, tab, image, caption)
            }
            addTab(Screen.HOME, "概览", R.drawable.ic_overview)
            addTab(Screen.CALLS, "通话", R.drawable.ic_phone)
            addTab(Screen.CELLS, "小区", R.drawable.ic_nav_cells)
            addTab(Screen.BANDS, "无线电", R.drawable.ic_nav_radio)
            addTab(Screen.LOGS, "日志", R.drawable.ic_nav_logs)
            outer.addView(bar)
            var rail = false
            var bodyWidth = 0
            fun arrange(width: Int) {
                if (width == bodyWidth || width <= 0) return
                bodyWidth = width
                horizontalInset = ((width - dp(704)) / 2).coerceAtLeast(0)
                val side = horizontalInset + dp(if (width < dp(380)) 12 else 18)
                page.setPadding(side, dp(4), side, dp(26))
                val edge = if (rail) dp(4) else horizontalInset + dp(4)
                bar.setPadding(edge, bar.paddingTop, edge, bar.paddingBottom)
                val params = banner.layoutParams as LinearLayout.LayoutParams
                params.leftMargin = side
                params.rightMargin = side
                banner.layoutParams = params
                alignTop()
            }
            outer.setOnApplyWindowInsetsListener { view, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                val ime = insets.getInsets(WindowInsets.Type.ime())
                val editing = insets.isVisible(WindowInsets.Type.ime())
                val config = resources.configuration
                val short = config.screenHeightDp < 520
                val useRail = short && config.screenWidthDp >= 640 && config.screenHeightDp >= 360
                if (rail != useRail) {
                    rail = useRail
                    bodyWidth = 0
                    outer.removeView(bar)
                    outer.orientation = if (rail) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
                    bar.orientation = if (rail) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
                    if (rail) {
                        content.layoutParams = LinearLayout.LayoutParams(0, -1, 1f)
                        outer.addView(bar, 0, LinearLayout.LayoutParams(dp(92), -1))
                    } else {
                        content.layoutParams = LinearLayout.LayoutParams(-1, 0, 1f)
                        outer.addView(bar, fill())
                    }
                    for (tab in tabs)
                        tab.view.layoutParams = if (rail) LinearLayout.LayoutParams(-1, 0, 1f) else flex()
                }
                val bottom = if (editing) maxOf(bars.bottom, ime.bottom) else if (rail) bars.bottom else 0
                view.setPadding(bars.left, bars.top, bars.right, bottom)
                top.minimumHeight = dp(if (short) 52 else 64)
                top.visibility = if (short && editing) View.GONE else View.VISIBLE
                bar.visibility = if (editing) View.GONE else View.VISIBLE
                val gap = if (rail) 0 else bars.bottom
                bar.setPadding(bar.paddingLeft, dp(6), bar.paddingRight, gap + dp(6))
                val width = windowManager.currentWindowMetrics.bounds.width() - bars.left - bars.right
                arrange(width - if (rail && !editing) dp(92) else 0)
                insets
            }
            content.addOnLayoutChangeListener { _, left, _, right, _, _, _, _, _ -> arrange(right - left) }
            window.setDecorFitsSystemWindows(false)
            setContentView(outer)
            val flags = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            window.insetsController?.setSystemBarsAppearance(
                if (resources.getBoolean(R.bool.light_system_bars)) flags else 0, flags)
        }
    }

    private fun alignTop() = with(ui) {
        top.setPadding(if (back.visibility == View.VISIBLE) horizontalInset + dp(2) else page.paddingLeft, 0,
            horizontalInset + dp(6), 0)
    }

    fun select(screen: Screen, section: Screen, canRefresh: Boolean) = with(ui) {
        val home = screen == Screen.HOME
        back.visibility = if (home) View.GONE else View.VISIBLE
        brand.visibility = if (home) View.VISIBLE else View.GONE
        val title = when (screen) {
            Screen.WATCH -> getString(R.string.watch_title)
            Screen.EXAMPLE -> getString(R.string.watch_demo)
            else -> screen.title
        }
        if (pageTitle.text != title) pageTitle.text = title
        settingsButton.visibility = if (screen == Screen.SETTINGS) View.GONE else View.VISIBLE
        refreshButton.visibility = if (home && canRefresh) View.VISIBLE else View.GONE
        alignTop()
        if (activeTab == section) return@with
        activeTab = section
        for (tab in tabs) {
            val selected = tab.screen == section
            val color = if (selected) GREEN else MUTED
            tab.view.isSelected = selected
            tab.icon.imageTintList = ColorStateList.valueOf(color)
            tab.icon.background = if (selected) surface(TINT, false, 30) else null
            tab.label.setTextColor(color)
        }
    }

    fun setReading(reading: Boolean) {
        progress.visibility = if (reading) View.VISIBLE else View.INVISIBLE
        refreshButton.isEnabled = !reading
    }

    fun setBusy(busy: Boolean, leave: Runnable? = null) {
        setReading(busy)
        val navigate = !busy || leave != null
        for (button in listOf(back, searchButton, settingsButton)) button.isEnabled = navigate
        for (tab in tabs) tab.view.isEnabled = navigate
        stopWaiting.visibility = if (leave != null) View.VISIBLE else View.GONE
        stopWaiting.setOnClickListener(if (leave == null) null else View.OnClickListener { leave.run() })
        if (busy) freezePage()
    }

    // Don't let stale SIM or configuration controls submit a second command.
    fun freezePage() {
        fun disable(view: View) {
            if (view.isClickable || view.isFocusable) view.isEnabled = false
            if (view is ViewGroup) for (i in 0 until view.childCount) disable(view.getChildAt(i))
        }
        disable(page)
    }

    fun message(text: String, error: Boolean): Unit = with(ui) {
        banner.removeCallbacks(hideNotice)
        if (text.isEmpty()) {
            banner.visibility = View.GONE
            return@with
        }
        if (banner.childCount == 0) {
            banner.elevation = dp(4).toFloat()
            pad(banner, 14, 2, 2, 2)
            banner.addView(noticeIcon, square(20))
            notice.maxLines = 3
            notice.ellipsize = TextUtils.TruncateAt.END
            pad(notice, 0, 8, 0, 8)
            banner.addView(notice, flex(start = 10))
            banner.addView(stopWaiting)
            banner.addView(closeNotice)
            banner.setOnClickListener { showHelp(messageTitle, notice.text.toString()) }
            stopWaiting.isEnabled = true
            closeNotice.isEnabled = true
        }
        val color = if (error) WARN else if (busy) INK else ON_GREEN
        val fill = if (error) WARN_TINT else if (busy) SURFACE else GREEN
        messageTitle = when {
            error -> "需要留意"
            busy -> "正在处理"
            else -> "操作提示"
        }
        notice.text = text
        notice.setTextColor(color)
        noticeIcon.setImageResource(if (error || busy) R.drawable.ic_info else R.drawable.ic_check)
        noticeIcon.imageTintList = ColorStateList.valueOf(color)
        closeNotice.imageTintList = ColorStateList.valueOf(color)
        closeNotice.visibility = if (busy) View.GONE else View.VISIBLE
        banner.background = ripple(fill, false, 18)
        banner.visibility = View.VISIBLE
        banner.accessibilityLiveRegion = if (busy) View.ACCESSIBILITY_LIVE_REGION_NONE else View.ACCESSIBILITY_LIVE_REGION_POLITE
        if (!error && !busy) banner.postDelayed(hideNotice, 5000)
    }

    fun updatePhase(label: String) { notice.text = label }
}
