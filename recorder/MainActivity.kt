package cn.lin.wificalling

import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.WindowInsets
import android.widget.ScrollView
import android.widget.Toast
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import java.util.concurrent.Executors

internal enum class Screen { WATCH, EXAMPLE }

internal fun WatchService.openWatchInput(config: WatchConfig, intent: Intent): WatchInput {
    check(config.networkOnly && !config.grid && !config.radio)
    return NetworkInput
}

/** Standalone launcher. This source set has no SIM, privileged bridge or network client. */
class MainActivity : PixelActivity() {
    internal val appVersion by lazy {
        packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0)).versionName.orEmpty()
    }
    private val worker = Executors.newSingleThreadExecutor()
    private val reports = ReportExport(this, worker)
    internal val taskHandler = Handler(Looper.getMainLooper())
    internal val watchPages by lazy { WatchPages(this, showNetworkDemo = true) }
    internal var bindWatch: (() -> Unit)? = null
    internal var tab = Screen.WATCH
        private set
    internal override var busy = false
        private set
    internal var foreground = false
        private set
    internal val page by lazy { column() }
    internal val scroll by lazy { ScrollView(this) }
    private val header by lazy { row() }
    private val title by lazy { bold("", 21).apply { isAccessibilityHeading = true } }
    private val back = OnBackInvokedCallback { open(Screen.WATCH) }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        reports.pending = state?.getString("pendingReport")
        val outer = column()
        outer.setBackgroundColor(BG)
        outer.addView(header, fill())
        scroll.addView(page)
        outer.addView(scroll)
        outer.setOnApplyWindowInsetsListener { view, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        outer.addOnLayoutChangeListener { _, left, _, right, _, _, _, _, _ ->
            val side = maxOf(dp(16), (right - left - outer.paddingLeft - outer.paddingRight - dp(660)) / 2)
            page.setPadding(side, 0, side, dp(24))
            header.setPadding(side, dp(8), side, dp(8))
        }
        window.setDecorFitsSystemWindows(false)
        setContentView(outer)
        if (state?.getBoolean("example") == true && intent.action != WatchService.OPEN) open(Screen.EXAMPLE)
        else render()
        if (state == null) openWatchResult(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == WatchService.OPEN) {
            open(Screen.WATCH)
            openWatchResult(intent)
        }
    }

    internal fun open(next: Screen) {
        if (busy) return
        detailPanel?.dismiss()
        if (next != tab) {
            tab = next
            if (tab == Screen.EXAMPLE) onBackInvokedDispatcher.registerOnBackInvokedCallback(
                OnBackInvokedDispatcher.PRIORITY_DEFAULT, back)
            else onBackInvokedDispatcher.unregisterOnBackInvokedCallback(back)
            render()
        }
        scroll.scrollTo(0, 0)
    }

    internal fun render() {
        bindWatch = null
        header.removeAllViews()
        page.removeAllViews()
        val demo = tab == Screen.EXAMPLE
        if (demo) header.addView(iconButton(R.drawable.ic_back, getString(R.string.recorder_back)) { open(Screen.WATCH) })
        else header.addView(symbol(R.drawable.ic_pulse, ON_GREEN, GREEN, 36))
        title.text = getString(if (demo) R.string.watch_demo else R.string.watch_home)
        header.addView(title, flex(start = if (demo) 0 else 12))
        header.addView(iconButton(R.drawable.ic_info, getString(R.string.recorder_help)) { showWatchInfo() })
        renderRecorder()
        if (demo) return
        val privacy = card()
        heading(privacy, getString(R.string.recorder_name))
        paragraph(privacy, getString(R.string.recorder_privacy))
        listRow(privacy, R.drawable.ic_settings, getString(R.string.watch_notifications),
            getString(R.string.watch_system_settings), this::configureNotifications)
        listRow(privacy, R.drawable.ic_edit, getString(R.string.recorder_help), appVersion) { showWatchInfo() }
        page.addView(privacy)
    }

    internal fun <T> runRead(label: String, task: () -> T, result: (T) -> Unit) = runTask(label, task, result)

    internal fun <T> runTask(label: String, task: () -> T, result: (T) -> Unit) {
        if (busy) return
        busy = true
        detailPanel?.dismiss()
        title.text = label
        worker.execute {
            val outcome = runCatching(task)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                busy = false
                outcome.onSuccess(result).onFailure { showError(getString(R.string.recorder_error)) }
                render()
            }
        }
    }

    internal fun showError(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    internal fun exportText(text: String, prefix: String, format: ReportType) = reports.choose(text, prefix, format)

    override fun onSaveInstanceState(state: Bundle) {
        super.onSaveInstanceState(state)
        state.putString("pendingReport", reports.pending)
        state.putBoolean("example", tab == Screen.EXAMPLE)
    }

    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        super.onActivityResult(request, result, data)
        if (request == ReportExport.REQUEST) reports.finish(if (result == RESULT_OK) data?.data else null)
    }

    override fun onResume() {
        super.onResume()
        foreground = true
        WatchService.updates = { if (!busy) bindWatch?.invoke() }
        WatchService.updates?.invoke()
    }

    override fun onPause() {
        foreground = false
        WatchService.updates = null
        super.onPause()
    }

    override fun onDestroy() {
        taskHandler.removeCallbacksAndMessages(null)
        worker.shutdown()
        super.onDestroy()
    }
}
