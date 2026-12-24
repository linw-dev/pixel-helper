package cn.lin.wificalling

import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import android.widget.*
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.*
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future

class MainActivity : PixelActivity() {
    private val worker = commands
    internal val appVersion by lazy {
        packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0)).versionName.orEmpty()
    }

    private val reports = ReportExport(this, worker)
    internal lateinit var root: RootRunner

    private var shizuku: ShizukuAccess? = null

    internal val apns by lazy { ApnStore(root, this) }

    internal val configHistory by lazy { ConfigHistory(this, root) }
    internal val globalSettings by lazy { GlobalSettings(this) }
    internal val radioHistory by lazy { RadioHistory(this, root) }
    private var bootReplayChecked = false
    internal var connecting = false
        private set
    internal var connectionIssue = ""
        private set
    internal var bindServices: (() -> Unit)? = null
    private var deferAccess = false
    internal var directWifiReady = false
        private set

    internal val presets by lazy { DraftPresets(this) }
    internal var savedPresets: List<DraftPresets.Record>? = null
    internal var pendingPreset: DraftPresets.Record? = null

    private val comparisons = lazy { SignalComparison() }
    internal val comparison by comparisons
    private val comparisonTick = object : Runnable {
        override fun run() {
            if (!comparison.recording()) return
            val left = comparison.remainingMs(SystemClock.elapsedRealtime())
            if (left == 0L) stopComparison()
            else {
                cellPage?.comparisonControls()
                taskHandler.postDelayed(this, minOf(1000L, left))
            }
        }
    }
    private var restorePause = false

    internal val restore by lazy { ConfigurationRestore(root, configHistory, apns, radioHistory) }
    internal var recovery: RecoveryCatalog? = null
    private var configRefreshPending: Boolean = false
    internal var diagnosisPending = false

    internal var configReadTime: String = ""
    internal var diagnostic: DiagnosticSession? = null

    private var pendingRead: Future<*>? = null
    private var taskStartedAt: Long = 0

    private var taskPhase: String = ""

    internal val taskHandler: Handler = Handler(Looper.getMainLooper())

    private val taskTick: Runnable = object : Runnable {
        override fun run(): Unit {
            if (((!busy || isFinishing()) || isDestroyed())) return
            val elapsed = (SystemClock.elapsedRealtime() - taskStartedAt) / 1000
            shell.updatePhase("$taskPhase · $elapsed 秒")
            taskHandler.postDelayed(this, 1000)
        }
    }

    internal var subscriptions: JSONArray = JSONArray()

    internal var apnPage: ApnPage? = null

    internal var selectedSub: Int = -1
    internal var tab = Screen.HOME
        private set

    internal override var busy: Boolean = false
        private set
    internal var rootReady: Boolean = false
    private var waitingForShizuku: Boolean = false
    private var autoWaitingForShizuku: Boolean = false

    internal val scan by lazy { ScanState() }

    internal val modem by lazy { ModemState() }

    private val cellHandler = Handler(Looper.getMainLooper())
    private val cellPoll = Runnable { readCells() }
    private var cellPage: CellPage? = null
    private var sampler: CellSampler? = null
    private var cellReadStartedAt = 0L
    internal var foreground = false
    private var resumedBefore = false
    internal val cellOptions = CellOptions()
    private val signals = lazy { SignalTimeline() }
    internal val timeline by signals
    internal val cellReading get() = sampler?.reading == true
    internal var cellRefreshMs = 1000L
        private set
    internal var cellAuto = true
        private set
    internal var cellSnapshot: JSONObject? = null
        private set
    internal var cellError = ""
        private set

    internal lateinit var shell: AppShell
        private set
    internal val page get() = shell.page
    private val scroll get() = shell.scroll

    internal lateinit var network: NetworkObserver
        private set
    internal val health by lazy { HealthState() }
    private val recordings by lazy { WatchViewState() }
    private val example by lazy { WatchViewState(watchExample(watchText)).apply { cursorMs = 300_000 } }
    private val networkDemo by lazy { WatchViewState(networkExample(watchText)).apply { cursorMs = 45_000 } }
    internal var showNetworkDemo = false
    internal val watch get() = when {
        tab != Screen.EXAMPLE -> recordings
        showNetworkDemo -> networkDemo
        else -> example
    }
    internal var bindWatch: (() -> Unit)? = null
    internal lateinit var traffic: TrafficData
    internal val visibleApps get() = if (::traffic.isInitialized) traffic.groups else emptyList()
    internal var deviceFacts: JSONObject? = null
    internal var proxyState: JSONObject? = null
    internal var appPolicy: JSONObject? = null
    internal var connectionMark: ConnectionPoint? = null
    internal var bindNetwork: ((NetworkStatus) -> Unit)? = null
    internal var bindWifi: (() -> Unit)? = null
    private val wifiListener: () -> Unit = { bindWifi?.invoke() }
    internal val channelQuery by lazy { ChannelQuery() }
    internal var callChanges = Bundle()
        private set
    private val trail = mutableListOf<Screen>()
    private val positions = mutableMapOf<Screen, Int>()
    private var radioPage = Screen.BANDS
    private var interceptsBack = false
    private val backCallback = OnBackInvokedCallback { back() }
    private var snapshotTime = 0L
    private val recoveryPage get() = tab == Screen.HISTORY

    companion object {
        // A launcher shortcut or a theme change can replace an Activity during a write.
        // Queue subsequent commands behind the complete read-back and any rollback.
        internal val commands: ExecutorService = Executors.newSingleThreadExecutor()
        const val OPEN_IPV6 = "cn.lin.wificalling.OPEN_IPV6"
    }

    private fun shortcut(intent: Intent): Screen? = when (intent.action) {
        OPEN_IPV6, WifiIpv6Tile.REQUEST_SWITCH, android.service.quicksettings.TileService.ACTION_QS_TILE_PREFERENCES -> Screen.IPV6
        WatchService.OPEN -> Screen.WATCH
        SceneService.OPEN -> Screen.SCENES
        NetworkWidget.HOME -> Screen.HOME
        NetworkWidget.CALLS -> Screen.CALLS
        NetworkWidget.CHECK -> Screen.CHECK
        NetworkWidget.PROXY -> Screen.IPV6
        "cn.lin.wificalling.OPEN_HEALTH" -> Screen.HEALTH
        "cn.lin.wificalling.OPEN_CELLS" -> Screen.CELLS
        "cn.lin.wificalling.OPEN_CALCULATOR" -> Screen.CALCULATOR
        else -> null
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        shortcut(intent)?.let {
            if (busy && pendingRead == null) {
                Toast.makeText(this, "请等当前任务结束后重试", Toast.LENGTH_SHORT).show()
                return
            }
            open(it)
            if (intent.action == WifiIpv6Tile.REQUEST_SWITCH) offerWifiSwitch()
            if (intent.action == NetworkWidget.PROXY) showNetProxyCheck()
        }
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val prefs = getPreferences(MODE_PRIVATE)
        if (state != null) {
            channelQuery.restore(state)
            modem.restore(state)
            callChanges = state.getBundle("callChanges") ?: Bundle()
            scan.drafts = state.getBundle("scanDrafts") ?: Bundle()
        }
        reports.pending = state?.getString("pendingReport")
        selectedSub = prefs.getInt("selectedSub", -1)
        cellRefreshMs = prefs.getLong("cellRefreshMs", 1000L)
        cellAuto = prefs.getBoolean("cellAuto", true)
        cellOptions.sampleSeconds = prefs.getInt("sampleSeconds", 60)
        cellOptions.metric = SignalMetric.entries[prefs.getInt("signalMetric", 0)]
        cellOptions.sort = prefs.getInt("cellSort", 0)
        tab = Screen.entries.getOrNull(state?.getInt("screen") ?: 0) ?: Screen.HOME
        state?.getIntArray("trail")?.forEach { index -> Screen.entries.getOrNull(index)?.let { trail += it } }
        if (state == null) shortcut(intent)?.let { tab = it }
        if (tab != Screen.HOME && trail.isEmpty()) trail += Screen.HOME
        positions[tab] = state?.getInt("scroll") ?: 0
        if (tab.isRadio) radioPage = tab
        root = RootRunner(this)
        // The boot receiver schedules independently. Retry pending replay after the first frame.
        window.decorView.post { worker.execute { BootConfigReceiver.schedule(applicationContext) } }
        root.useShizuku(prefs.getBoolean("shizuku", false))
        network = NetworkObserver(this, worker) { bindNetwork?.invoke(it) }
        shell = AppShell(this, ::selectMain, ::back, ::showSearch, ::refresh) { open(Screen.SETTINGS) }
        deferAccess = !tab.showsCalls && !tab.needsSim && tab != Screen.HISTORY && tab != Screen.SETTINGS
        if (!deferAccess) restoreAccess()
        render()
        if (state == null && intent.action == WifiIpv6Tile.REQUEST_SWITCH) offerWifiSwitch()
        if (state == null && intent.action == NetworkWidget.PROXY) showNetProxyCheck()
        if (tab == Screen.PRESETS) readPresetLibrary()
        restoreScroll()
    }

    internal fun sim(): JSONObject? {
        for (i in 0 until subscriptions.length()) {
            val item = subscriptions.optJSONObject(i) ?: continue
            if (item.optInt("subId", -1) == selectedSub) return item
        }
        return null
    }

    internal fun simName(): String {
        val sub = sim() ?: return "未选择 SIM"
        return "${sub.optString("displayName", "SIM")} · 卡槽 ${sub.optInt("slot") + 1}"
    }

    private fun selectMain(section: Screen) {
        if (busy && !endRead()) return
        val next = if (section == Screen.BANDS) radioPage else section
        if (tab == next) {
            scroll.smoothScrollTo(0, 0)
            return
        }
        trail.clear()
        if (next != Screen.HOME) trail += Screen.HOME
        navigate(next)
    }

    internal fun open(next: Screen, read: Boolean = true) {
        if (busy && !endRead()) return
        detailPanel?.dismiss()
        if (next == tab) {
            scroll.smoothScrollTo(0, 0)
            return
        }
        val existing = trail.indexOf(next)
        if (existing >= 0) trail.subList(existing, trail.size).clear()
        else if (!(tab.isRadio && next.isRadio)) trail += tab
        navigate(next, read)
    }

    private fun back() {
        if (busy && !endRead()) {
            Toast.makeText(this, "任务进行中，可先返回桌面", Toast.LENGTH_SHORT).show()
            return
        }
        navigate(trail.removeLastOrNull() ?: Screen.HOME, returning = true)
    }

    private fun navigate(next: Screen, read: Boolean = true, returning: Boolean = false) {
        if (tab == Screen.CELLS) stopCellSession()
        if (tab == Screen.HEALTH) leaveHealth()
        detailPanel?.dismiss()
        positions[tab] = scroll.scrollY
        tab = next
        if (tab.isRadio) radioPage = tab else pendingPreset = null
        message("", false)
        render()
        restoreScroll()
        page.animate().cancel()
        page.alpha = .6f
        page.translationY = dp(7).toFloat()
        page.animate().alpha(1f).translationY(0f).setDuration(160).start()
        if (deferAccess && (tab.showsCalls || tab.needsSim || tab == Screen.HISTORY)) {
            deferAccess = false
            restoreAccess()
        }
        if (!read || connecting) return
        when (tab) {
            Screen.HOME, Screen.CALLS, Screen.CHECK -> refreshIfStale()
            Screen.BANDS, Screen.CHANNELS -> readSelectedModem()
            Screen.SCAN -> if (!returning || scan.reading == null) readScan()
            Screen.APN -> if (rootReady && apnPage == null) readApn()
            Screen.HISTORY -> if (!returning || recovery == null) readRecovery()
            Screen.PRESETS -> readPresetLibrary()
            else -> Unit
        }
    }

    private fun restoreScroll() {
        val target = tab
        val y = positions[target] ?: 0
        scroll.scrollTo(0, 0)
        if (y > 0) scroll.post { if (tab == target) scroll.scrollTo(0, y) }
    }

    internal fun expireCallingState() {
        snapshotTime = 0L
        configRefreshPending = true
    }

    private fun refreshIfStale() {
        if (!busy && rootReady && (configRefreshPending || SystemClock.elapsedRealtime() - snapshotTime >= 15_000))
            refresh(false)
    }

    internal fun render() {
        cellPage = null
        bindWatch = null
        bindServices = null
        bindWifi = null
        bindNetwork = null
        page.removeAllViews()

        val needsBack = tab != Screen.HOME
        if (needsBack != interceptsBack) {
            if (needsBack) onBackInvokedDispatcher.registerOnBackInvokedCallback(
                OnBackInvokedDispatcher.PRIORITY_DEFAULT, backCallback)
            else onBackInvokedDispatcher.unregisterOnBackInvokedCallback(backCallback)
            interceptsBack = needsBack
        }
        val section = (trail + tab).lastOrNull { (it.needsSim && it != Screen.APN) || it == Screen.HOME } ?: Screen.HOME
        shell.select(tab, if (section.isRadio) Screen.BANDS else section, rootReady || connecting)
        if (tab.isRadio) {
            val radioTabs = listOf(Screen.BANDS, Screen.CHANNELS, Screen.SCAN)
            page.addView(segments(listOf("频段", "频点", "扫描范围"), radioTabs.indexOf(tab)) {
                open(radioTabs[it])
            }, fill(bottom = 10))
        }
        if (tab.needsSim && tab != Screen.BANDS || tab == Screen.WATCH) addSimSelector()
        val canReadSim = rootReady && sim() != null
        when {
            tab.needsSim && !canReadSim && tab != Screen.BANDS -> renderLockedPage()
            tab == Screen.HOME -> renderHome()
            tab == Screen.CALLS -> renderConfig()
            tab == Screen.BANDS -> renderRadio()
            tab == Screen.CHANNELS -> renderFrequency()
            tab == Screen.SCAN -> renderScan()
            tab == Screen.CELLS -> cellPage = CellPage(this)
            tab == Screen.APN -> renderApn()
            tab == Screen.LOGS -> renderLogs()
            tab == Screen.HISTORY -> renderRecovery()
            tab == Screen.PRESETS -> renderPresetLibrary()
            tab == Screen.NETWORK -> renderNetwork()
            tab == Screen.CHECK -> renderConnectionCheck()
            tab == Screen.HEALTH -> renderHealth()
            tab == Screen.SCENES -> renderScenes()
            tab == Screen.WATCH || tab == Screen.EXAMPLE -> renderWatch()
            tab == Screen.TRAFFIC -> {
                if (!::traffic.isInitialized) traffic = TrafficData()
                renderTraffic()
            }
            tab == Screen.TAIL -> renderTail()
            tab == Screen.DEVICE -> renderDevice()
            tab == Screen.PROXY -> renderProxy()
            tab == Screen.JOURNAL -> renderJournal()
            tab == Screen.IPV6 -> renderWifiIpv6()
            tab == Screen.CALCULATOR -> renderCalculator()
            tab == Screen.SETTINGS -> renderSettings()
        }
        scheduleCellPoll()
    }

    private fun addSimSelector() {
        val sub = sim() ?: return
        if (!rootReady) return
        val selector = row()
        selector.background = surface(SURFACE, false, 18)
        pad(selector, 6, 2, 6, 2)
        val pick = row()
        pad(pick, 8, 8, 8, 8)
        pick.minimumHeight = dp(50)
        pick.addView(icon(R.drawable.ic_sim, GREEN), square(22))
        val slot = sub.optInt("slot") + 1
        val label = bold("SIM $slot  ·  ${sub.optString("displayName", "SIM")}", 14)
        label.maxLines = 1
        label.ellipsize = android.text.TextUtils.TruncateAt.END
        pick.addView(label, flex(start = 8))
        if (subscriptions.length() > 1) {
            pick.addView(icon(R.drawable.ic_down, MUTED), square(18))
            pick.background = ripple(Color.TRANSPARENT, false)
            pick.isFocusable = true
            pick.contentDescription = "${label.text}，切换 SIM"
            pick.setOnClickListener {
                val sims = List(subscriptions.length()) { subscriptions.getJSONObject(it) }
                val names = sims.map { "SIM ${it.optInt("slot") + 1}  ·  ${it.optString("displayName", "SIM")}" }
                AlertDialog.Builder(this).setTitle("选择 SIM").setSingleChoiceItems(names.toTypedArray(),
                    sims.indexOfFirst { it.optInt("subId") == selectedSub }) { dialog, position ->
                    dialog.dismiss()
                    selectSim(sims[position].getInt("subId"))
                }.setNegativeButton("取消", null).show()
            }
        }
        selector.addView(pick, flex())
        selector.addView(toolAction(accessLabel(), this::showAccess))
        page.addView(selector)
    }

    internal fun selectSim(sub: Int) {
        if (sub == selectedSub || busy) return
        selectedSub = sub
        message("", false)
        resetSimResults()
        rememberSub()
        if (tab != Screen.HOME) render()
        if (tab == Screen.APN && rootReady) readApn()
        if (tab == Screen.SCAN) readScan()
        if (tab == Screen.CHANNELS) readSelectedModem()
    }

    private fun resetSimResults() {
        if (comparisons.isInitialized()) comparison.clear()
        apnPage = null
        diagnostic = null
        diagnosisPending = false
        clearRadio()
        clearCells()
    }

    internal fun readWifiState() {
        if (busy) return
        if (WifiIpv6Service.mode(this) != WifiIpv6Mode.SYSTEM) {
            WifiIpv6Service.refresh(this)
            return
        }
        if (waitingForSnapshot()) return
        directWifiReady = false
        runRead("正在通过直接 Root 读取网卡…", {
            runCatching { RootRunner(this).readWifiFlag() }
        }, { result ->
            directWifiReady = result.isSuccess
            WifiIpv6Service.systemReading(this, result.getOrNull(), result.isFailure)
            result.exceptionOrNull()?.let { showError(it.message) }
        })
    }

    internal fun showGlobalSettings() {
        if (waitingForSnapshot()) return
        val body = column()
        val keep = toggle(body, "重启后保持配置", globalSettings.enabled)
        paragraph(body, "开启后，将已有通话修改记录持久保存；之后的 WLAN 名称、手机侧支持和漫游策略统一保留。", MUTED)
        paragraph(body, "通话开关、偏好、APN 与基带频段/频点由系统或基带保存。扫描范围在重启首次解锁后补用，需要直接 Root 授权；未完成时，打开应用连接授权后会再尝试。", MUTED)
        paragraph(body, "关闭开关不会撤销已经保存的配置。还原前可以逐项核对备份值。", MUTED)
        var reverting = false
        keep.isEnabled = !busy && (globalSettings.enabled || (rootReady && root.hasRootIdentity()))
        keep.setOnCheckedChangeListener { _, enabled ->
            if (!reverting) {
                reverting = true
                keep.isChecked = globalSettings.enabled
                reverting = false
                if (enabled) enableGlobalRetention()
                else runTask("正在关闭全局保留…", {
                    synchronized(GlobalSettings.operationLock) { globalSettings.setEnabled(false) }
                }, { message("全局保留已关闭；已保存的系统配置仍保留，可一键恢复原值。", false) })
            }
        }
        if (globalSettings.enabled) {
            paragraph(body, globalSettings.scanStatus, MUTED)
            addButton(body, "重新保留已有配置", false, this::enableGlobalRetention)
        }
        if (!rootReady || !root.hasRootIdentity()) paragraph(body, "保留和批量恢复需要先连接 Root 或 Root 启动的 Shizuku。", WARN)
        val restore = button("预览全部原值", false, this::previewRestoreAll)
        restore.isEnabled = !busy && rootReady && root.hasRootIdentity()
        addFull(body, restore)
        paragraph(body, "恢复每项首次修改前备份的原值，并关闭全局保留。涵盖本应用的通话、APN、扫描范围与已有基带记录；没有备份的设置不会猜测还原。", MUTED)
        paragraph(body, "这项操作只恢复配置。早期 Java 版的独立记录需在原应用中恢复。", MUTED)
        clickableRow(body, "修改与恢复", "逐项或多选", this::openRecovery)
        showPanel("配置保留与恢复", body)
    }

    private fun enableGlobalRetention() {
        if (busy) return
        if (!rootReady || !root.hasRootIdentity()) {
            showError("请先连接 Root 或 Root 启动的 Shizuku。")
            return
        }
        runTask("正在持久保存已有配置…", {
            synchronized(GlobalSettings.operationLock) {
                root.bridge("check-no-call")
                globalSettings.setEnabled(true)
                val result = try { configHistory.keepApplied() }
                    catch (failure: Exception) { JSONObject().put("succeeded", 0)
                        .put("failures", JSONArray().put(failure.message ?: "读取通话记录失败")) }
                val scans = globalSettings.reapplyScans(root!!, true)
                val failures = result.getJSONArray("failures")
                val scanFailures = scans.getJSONArray("failures")
                for (i in 0 until scanFailures.length()) failures.put(scanFailures.getString(i))
                result.put("succeeded", result.getInt("succeeded") + scans.getInt("succeeded"))
                BootConfigReceiver.schedule(this)
                result
            }
        }, { result ->
            message("全局保留已开启。", false)
            showHelp("全局保留已开启", batchSummary(result, "已保存或补用") +
                "\n\n以后的修改统一保留；未完成项仍保留原值记录，可检查后重试。")
        })
    }

    private fun previewRestoreAll() {
        if (busy || !rootReady || !root.hasRootIdentity()) return
        runRead("正在读取可恢复的原始配置…", { restore.preview() }, { plan ->
            confirmRestore(plan, all = true)
        })
    }

    internal fun batchSummary(result: JSONObject, action: String): String {
        val text = StringBuilder(action + " " + result.optInt("succeeded") + " 项。")
        val failures = result.optJSONArray("failures") ?: JSONArray()
        if (failures.length() > 0) text.append("\n\n未完成：\n").append(
            (0 until failures.length()).joinToString("\n") { failures.getString(it) })
        val warnings = result.optJSONArray("warnings") ?: JSONArray()
        if (warnings.length() > 0) text.append("\n\n说明：\n").append(
            (0 until warnings.length()).joinToString("\n") { warnings.getString(it) })
        return text.toString()
    }

    private fun shizukuAccess(): ShizukuAccess {
        shizuku?.let { return it }
        shizuku = ShizukuAccess(this) {
            if (isFinishing || isDestroyed || !root.usesShizuku()) return@ShizukuAccess
            val access = shizuku ?: return@ShizukuAccess
            val ready = access.isReady()
            if (!ready && (rootReady || waitingForShizuku)) {
                rootReady = false
                connectionIssue = access.describe()
                if (!access.requestingPermission) waitingForShizuku = false
                stopCellSession()
                if (!busy && !connecting) updateConnectionView()
            }
            // A normal user-service bind is not a new authorization. Leave any editor intact.
            if (!busy && !connecting &&
                ((autoWaitingForShizuku && access.available()) || (waitingForShizuku && ready))) refresh(false)
        }
        root.setShizuku(shizuku!!)
        return shizuku!!
    }

    internal fun showAccess() {
        if (busy || waitingForSnapshot()) return
        val prefs = getPreferences(MODE_PRIVATE)
        val content = column()
        var useShizuku = root.usesShizuku()
        val method = column()
        val status = text("", 14, INK)
        val help = text("", 14, MUTED)
        content.addView(method)
        content.addView(status, fill(top = 18))
        content.addView(help, fill(top = 8, bottom = 6))
        separator(content)
        val remember = toggle(content, "启动时自动连接", prefs.getBoolean("autoConnect", true))
        remember.setOnCheckedChangeListener { _, checked ->
            prefs.edit().putBoolean("autoConnect", checked).apply()
        }
        paragraph(content, "只自动连接已成功授权的方式。关闭不会停止 Wi-Fi IPv6 后台控制或取消重启保留。")
        val connect = button("", true) {
            if (busy || waitingForSnapshot()) return@button
            detailPanel?.dismiss()
            if (useShizuku != root.usesShizuku()) {
                root.useShizuku(useShizuku)
                waitingForShizuku = false
                autoWaitingForShizuku = false
                rootReady = false
                subscriptions = JSONArray()
                modem.readings.clear()
                resetSimResults()
                prefs.edit().putBoolean("shizuku", useShizuku).apply()
            }
            refresh()
        }
        addFull(content, connect)
        fun bind() {
            method.removeAllViews()
            method.addView(segments(listOf("直接 Root", "Shizuku"), if (useShizuku) 1 else 0) {
                useShizuku = it == 1
                bind()
            })
            val current = rootReady && root.usesShizuku() == useShizuku
            if (useShizuku) {
                status.text = shizukuAccess().describe()
                help.text = "调试模式可用功能取决于系统权限。修改运营商配置和基带需要用 Root 启动 Shizuku，Wi-Fi IPv6 单独使用直接 Root。"
            } else {
                status.text = if (current) "已通过直接 Root 读取系统配置。" else "需要在 Root 管理器中允许 Pixel 助手 4。"
                help.text = "读取 SIM 和通话状态。基带设置还需要受支持的设备与型号，授权不会解除这些限制。"
            }
            connect.text = if (current) "重新读取" else if (useShizuku) "通过 Shizuku 读取" else "通过 Root 读取"
        }
        bind()
        showPanel("授权方式", content)
    }

    internal fun clearRadio() = scan.expire()

    internal fun openRecovery() = open(Screen.HISTORY)

    internal fun clearCells() {
        stopCellSession()
        if (signals.isInitialized()) timeline.clear()
        cellSnapshot = null
        cellError = ""
        cellReadStartedAt = 0
    }

    internal fun chooseCellInterval() {
        val intervals = longArrayOf(1000, 3000, 5000)
        val names = arrayOf("1 秒  ·  实时观察", "3 秒  ·  日常监测", "5 秒  ·  减少读取")
        AlertDialog.Builder(this).setTitle("小区刷新间隔")
            .setSingleChoiceItems(names, intervals.indexOf(cellRefreshMs)) { dialog, which ->
                dialog.dismiss()
                cellRefreshMs = intervals[which]
                getPreferences(MODE_PRIVATE).edit().putLong("cellRefreshMs", cellRefreshMs).apply()
                cellPage?.controls()
                scheduleCellPoll()
            }.setNegativeButton("取消", null).show()
    }

    internal fun toggleCellAuto() {
        cellAuto = !cellAuto
        getPreferences(MODE_PRIVATE).edit().putBoolean("cellAuto", cellAuto).apply()
        if (cellAuto) readCells() else stopCellSession()
        cellPage?.controls()
    }

    internal fun startComparison() {
        if (comparison.recording()) {
            stopComparison()
            return
        }
        if (!cellPageActive()) return
        comparison.start(selectedSub, SystemClock.elapsedRealtime(), cellOptions.sampleSeconds)
        taskHandler.removeCallbacks(comparisonTick)
        taskHandler.postDelayed(comparisonTick, 1000)
        restorePause = !cellAuto
        cellAuto = true
        cellPage?.comparisonControls()
        readCells()
    }

    internal fun stopComparison() {
        if (comparison.recording()) comparison.stop(SystemClock.elapsedRealtime())
        taskHandler.removeCallbacks(comparisonTick)
        if (restorePause) {
            restorePause = false
            cellAuto = false
            cellHandler.removeCallbacks(cellPoll)
            sampler?.stop()
            timeline.split()
            cellPage?.controls()
        }
        cellPage?.comparisonControls()
    }

    internal fun sampleDuration(seconds: Int) {
        cellOptions.sampleSeconds = seconds
        getPreferences(MODE_PRIVATE).edit().putInt("sampleSeconds", seconds).apply()
        cellPage?.comparisonControls()
    }

    internal fun clearMeasurements() {
        clearCells()
        comparison.clear()
        cellPage?.update()
        scheduleCellPoll()
    }

    private fun cellPageActive() = foreground && tab == Screen.CELLS && !busy && rootReady && sim() != null

    private fun stopCellSession() {
        cellHandler.removeCallbacks(cellPoll)
        sampler?.stop()
        if (signals.isInitialized()) timeline.split()
        if (comparisons.isInitialized()) stopComparison()
    }

    private fun scheduleCellPoll() {
        cellHandler.removeCallbacks(cellPoll)
        if (!cellPageActive() || !cellAuto) {
            sampler?.stop()
            return
        }
        if (!cellReading) {
            val elapsed = SystemClock.elapsedRealtime() - cellReadStartedAt
            cellHandler.postDelayed(cellPoll, (cellRefreshMs - elapsed).coerceAtLeast(0))
        }
    }

    internal fun readCells() {
        if (!cellPageActive() || cellReading) return
        cellHandler.removeCallbacks(cellPoll)
        val sub = selectedSub
        val access = if (root.usesShizuku()) shizukuAccess() else null
        val source = sampler ?: CellSampler(this, cellHandler).also { sampler = it }
        cellReadStartedAt = SystemClock.elapsedRealtime()
        cellError = ""
        source.read(sub, access, cellAuto) { outcome ->
            if (!cellPageActive() || selectedSub != sub) return@read
            outcome.onSuccess { snapshot ->
                cellSnapshot = snapshot
                val now = SystemClock.elapsedRealtime()
                timeline.add(snapshot, now, cellRefreshMs)
                if (comparison.recording()) {
                    comparison.add(snapshot, now)
                    if (!comparison.recording()) stopComparison()
                }
            }.onFailure { failure ->
                timeline.split()
                stopComparison()
                cellAuto = false
                cellError = CallLogParser.sanitize(failure.message ?: failure.javaClass.simpleName).take(600)
            }
            cellPage?.update()
            scheduleCellPoll()
        }
        cellPage?.controls()
    }

    internal fun exportText(text: String, prefix: String, format: ReportType) = reports.choose(text, prefix, format)

    protected override fun onSaveInstanceState(state: Bundle): Unit {
        super.onSaveInstanceState(state)
        channelQuery.save(state)
        modem.save(state)
        state.putBundle("callChanges", callChanges)
        state.putBundle("scanDrafts", scan.drafts)
        state.putString("pendingReport", reports.pending)
        state.putInt("screen", tab.ordinal)
        state.putIntArray("trail", trail.map { it.ordinal }.toIntArray())
        state.putInt("scroll", scroll.scrollY)
    }

    protected override fun onActivityResult(request: Int, result: Int, data: Intent?): Unit {
        super.onActivityResult(request, result, data)
        val uri = if (result == RESULT_OK) data?.data else null
        if (request == ReportExport.REQUEST) reports.finish(uri)
        if (request == PRIVATE_IMPORT && uri != null) archivePassword(uri)
        if (request == PRESET_IMPORT && uri != null && tab == Screen.PRESETS) {
            if (pendingRead != null) endRead()
            readPresetArchive(uri)
        }
    }

    private fun accessMemoryKey() = if (root.usesShizuku()) "shizukuAccessConfirmed" else "rootAccessConfirmed"

    private fun restoreAccess() {
        val prefs = getPreferences(MODE_PRIVATE)
        if (!prefs.getBoolean("autoConnect", true)) return
        if (!prefs.contains("rootAccessConfirmed") && !prefs.contains("shizukuAccessConfirmed") && selectedSub >= 0)
            prefs.edit().putBoolean(accessMemoryKey(), true).apply()
        if (!prefs.getBoolean(accessMemoryKey(), false)) return
        if (root.usesShizuku() && !shizukuAccess().available()) {
            autoWaitingForShizuku = true
            message("正在等待上次使用的 Shizuku 连接…", false)
            taskHandler.postDelayed({
                if (isFinishing || isDestroyed || !autoWaitingForShizuku) return@postDelayed
                autoWaitingForShizuku = false
                accessFailed(shizukuAccess().describe())
            }, 3000)
            return
        }
        refresh(false)
    }

    private fun waitingForSnapshot(): Boolean {
        if (connecting) Toast.makeText(this, "正在读取手机状态，请稍后再试", Toast.LENGTH_SHORT).show()
        return connecting
    }

    internal fun refresh() = refresh(true)

    internal fun refresh(requestPermission: Boolean) {
        if (busy || connecting) return
        autoWaitingForShizuku = false
        deferAccess = false
        val hadSnapshot = rootReady
        rootReady = false
        if (tab == Screen.CELLS) stopCellSession()
        if (root.usesShizuku() && !shizukuAccess().isReady()) {
            val access = shizukuAccess()
            waitingForShizuku = false
            if (requestPermission) {
                try {
                    waitingForShizuku = access.available()
                    access.requestPermission()
                } catch (error: Exception) {
                    waitingForShizuku = false
                    accessFailed(error.message)
                    return
                }
            }
            accessFailed(access.describe())
            return
        }
        waitingForShizuku = false
        connectionIssue = ""
        val wifi = !root.usesShizuku() && WifiIpv6Service.mode(this) == WifiIpv6Mode.SYSTEM
        fun read() = if (wifi) root.bridge("snapshot", "wifi") else root.bridge("snapshot")

        // Boot replay can write scan restrictions, so keep the normal exclusive command UI.
        if (!bootReplayChecked && globalSettings.needsScanReplay()) {
            runTask("正在读取配置并核对重启保留…", {
                val result = read()
                bootReplayChecked = true
                val replay = synchronized(GlobalSettings.operationLock) { globalSettings.reapplyScans(root) }
                if (replay.getJSONArray("failures").length() > 0) result.put("retentionWarning", globalSettings.scanStatus)
                result
            }, { result ->
                acceptConnection(result)
                if (result.has("retentionWarning")) showError(result.optString("retentionWarning"))
            })
            return
        }

        // Allow navigation, search and offline tools while waiting for a read-only snapshot.
        connecting = true
        shell.setReading(true)
        if (hadSnapshot && (tab.needsSim || recoveryPage)) shell.freezePage() else updateConnectionView()
        worker.execute {
            val outcome = runCatching { read() }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                connecting = false
                shell.setReading(false)
                try {
                    val result = outcome.getOrThrow()
                    if (root.usesShizuku() && !shizukuAccess().isReady()) error(shizukuAccess().describe())
                    acceptConnection(result)
                    updateConnectionView()
                } catch (failure: Exception) {
                    accessFailed(failure.message)
                }
            }
        }
    }

    private fun updateConnectionView() {
        when (tab) {
            Screen.HOME -> {
                shell.select(tab, Screen.HOME, rootReady || connecting)
                bindServices?.invoke()
            }
            Screen.CHECK -> bindServices?.invoke()
            Screen.IPV6 -> bindWifi?.invoke()
            Screen.CALCULATOR, Screen.NETWORK, Screen.HEALTH, Screen.PROXY, Screen.JOURNAL,
            Screen.SCENES, Screen.TRAFFIC, Screen.TAIL, Screen.DEVICE -> Unit
            else -> render()
        }
    }

    private fun accessFailed(detail: String?) {
        rootReady = false
        connectionIssue = CallLogParser.sanitize(detail).take(600).ifEmpty { "未能连接手机服务，请检查授权。" }
        updateConnectionView()
        if (tab == Screen.SETTINGS || tab == Screen.HISTORY || tab == Screen.BANDS) showError(connectionIssue)
        else if (tab.showsCalls || tab.needsSim) message("", false)
        if (recoveryPage && recovery == null && !busy) readRecovery()
        if (tab == Screen.PRESETS && savedPresets == null && !busy) readPresetLibrary()
    }

    private fun acceptConnection(result: JSONObject) {
        applySnapshot(result)
        if (result.has("wifiIpv6")) WifiIpv6Service.systemReading(this, result.opt("wifiIpv6") as? Boolean,
            result.optBoolean("wifiReadFailed"))
        if (tab.showsCalls || tab.needsSim) message("", false)
        taskHandler.post {
            if (busy || connecting || !foreground || detailPanel != null) return@post
            when (tab) {
                Screen.APN -> if (apnPage == null) readApn()
                Screen.HISTORY -> readRecovery()
                Screen.PRESETS -> readPresetLibrary()
                Screen.SCAN -> if (scan.reading == null) readScan()
                Screen.BANDS, Screen.CHANNELS -> readSelectedModem()
                else -> Unit
            }
        }
    }

    internal fun applySnapshot(result: JSONObject): Unit {
        configRefreshPending = false
        configReadTime = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        snapshotTime = SystemClock.elapsedRealtime()
        val previous = sim()
        val previousSub = selectedSub
        var sims: JSONArray? = result.optJSONArray("subscriptions")
        subscriptions = (if ((sims == null)) JSONArray() else sims)
        rootReady = true
        if (((sim() == null) && (subscriptions.length() > 0))) selectedSub = subscriptions.optJSONObject(0)!!.optInt("subId", -1)
        val selected = sim()
        if (previousSub != selectedSub || selected == null || previous?.optInt("slot") != selected.optInt("slot") ||
            previous.optString("operatorNumeric") != selected.optString("operatorNumeric")) resetSimResults()
        rememberSub()
        getPreferences(MODE_PRIVATE).edit().putBoolean(accessMemoryKey(), true).apply()
    }

    private fun rememberSub(): Unit {
        getPreferences(MODE_PRIVATE).edit().putInt("selectedSub", selectedSub).apply()
    }

    internal fun interface Task<T> {
        fun run(): T
    }

    internal fun interface Result<T> {
        fun accept(value: T): Unit
    }

    // Leaving a read never signals a privileged process. The worker finishes an already
    // started request in order, and a late result cannot mutate the next screen.
    internal fun endRead(): Boolean {
        val request = pendingRead ?: return false
        request.cancel(false)
        finishCommand()
        render()
        return true
    }

    private fun finishCommand() {
        pendingRead = null
        busy = false
        taskHandler.removeCallbacks(taskTick)
        shell.setBusy(false)
        message("", false)
        if (waitingForShizuku || autoWaitingForShizuku) taskHandler.post {
            if (isFinishing || isDestroyed || busy || connecting || !root.usesShizuku()) return@post
            if ((autoWaitingForShizuku && shizukuAccess().available()) ||
                (waitingForShizuku && shizukuAccess().isReady())) refresh(false)
        }
    }

    internal fun <T> runRead(label: String, task: Task<T>, result: Result<T>) =
        runCommand(label, task, result, readOnly = true)

    internal fun <T> runTask(label: String, task: Task<T>, result: Result<T>) =
        runCommand(label, task, result, readOnly = false)

    private fun <T> runCommand(label: String, task: Task<T>, result: Result<T>, readOnly: Boolean) {
        if (busy || waitingForSnapshot()) return
        if (tab == Screen.CELLS) stopCellSession()
        if (!readOnly && !recoveryPage) recovery = null
        busy = true
        message(label, false)
        detailPanel?.dismiss()
        shell.setBusy(true, if (readOnly) Runnable { endRead() } else null)
        taskStartedAt = SystemClock.elapsedRealtime()
        taskPhase = label
        taskHandler.removeCallbacks(taskTick)
        taskHandler.postDelayed(taskTick, 1000)
        lateinit var request: Future<*>
        request = worker.submit {
            root.setProgressListener(if (readOnly) null else RootRunner.ProgressListener { phase ->
                runOnUiThread { if (busy) taskPhase = phase }
            })
            val outcome: kotlin.Result<T> = try {
                kotlin.Result.success(task.run())
            } catch (failure: Exception) {
                kotlin.Result.failure(failure)
            } finally {
                root.setProgressListener(null)
            }
            runOnUiThread {
                if (isFinishing || isDestroyed || (readOnly && request !== pendingRead)) return@runOnUiThread
                finishCommand()
                try {
                    result.accept(outcome.getOrThrow())
                } catch (failure: Exception) {
                    if (failure is ProxySkipped) {
                        if (tab == Screen.TRAFFIC) appPolicy = null else proxyState = null
                    }
                    showError(failure.message ?: failure.toString())
                }
                render()
                if (configRefreshPending && foreground && tab.showsCalls && rootReady) {
                    configRefreshPending = false
                    taskHandler.post { refresh(false) }
                }
            }
        }
        if (readOnly) pendingRead = request
    }

    internal fun showError(text: String?): Unit {
        var clean: String = CallLogParser.sanitize(text)
        if ((clean.length > 1000)) clean = clean.substring(0, 1000)
        message(clean, true)
    }

    internal fun message(text: String, error: Boolean) = shell.message(text, error)

    override fun onResume() {
        super.onResume()
        network.start()
        WifiIpv6Service.listeners.add(wifiListener)
        WifiIpv6Service.resume(this)
        bindWifi?.invoke()
        foreground = true
        WatchService.updates = { if (foreground && !busy) bindWatch?.invoke() }
        if (resumedBefore && !busy) bindWatch?.invoke()
        SceneService.changed = {
            if (foreground && tab in listOf(Screen.SCENES, Screen.HOME) && detailPanel == null && !busy) render()
        }
        if (resumedBefore && (tab == Screen.SCENES || tab == Screen.TRAFFIC ||
                tab == Screen.HOME && SceneService.running) && detailPanel == null && !busy) render()
        resumedBefore = true
        scheduleCellPoll()
        if (diagnosisPending) {
            showDiagnosis()
            return
        }
        if (tab.showsCalls && rootReady && detailPanel == null) {
            if (busy) configRefreshPending = true else refreshIfStale()
        }
        if (detailPanel == null) readSelectedModem()
    }

    override fun onPause() {
        if (tab == Screen.HEALTH) {
            leaveHealth()
            render()
        }
        network.stop()
        WifiIpv6Service.listeners.remove(wifiListener)
        foreground = false
        WatchService.updates = null
        SceneService.changed = null
        if (tab == Screen.CELLS) stopCellSession()
        super.onPause()
    }

    override fun onDestroy(): Unit {
        sampler?.close()
        cellHandler.removeCallbacksAndMessages(null)
        taskHandler.removeCallbacksAndMessages(null)
        pendingRead?.cancel(false)
        shizuku?.let { access -> worker.execute { access.close() } }
        super.onDestroy()
    }
}
