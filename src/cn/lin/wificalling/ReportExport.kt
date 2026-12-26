package cn.lin.wificalling

import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PersistableBundle
import android.view.Gravity
import android.widget.ScrollView
import android.widget.Toast
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executor

internal enum class ReportType(val suffix: String, val mime: String) {
    TXT("txt", "text/plain"), CSV("csv", "text/csv"), JSON("json", "application/json")
}

/** Only an explicitly requested report enters private cache while the system document picker is open. */
internal class ReportExport(private val ui: MainActivity, private val worker: Executor) {
    var pending: String? = null

    fun choose(report: String, prefix: String, format: ReportType) {
        if (ui.busy || pending != null) return
        ui.runTask(ui.getString(R.string.watch_export_start), {
            val cache = ui.cacheDir
            // A process killed before the picker returns can leave an abandoned export.
            cache.listFiles()?.filter { it.name.startsWith(TEMP_PREFIX) &&
                System.currentTimeMillis() - it.lastModified() > 86_400_000L }?.forEach { it.delete() }
            val file = File.createTempFile(TEMP_PREFIX, ".${format.suffix}", cache)
            try {
                file.writeText(report, Charsets.UTF_8)
                file.name
            } catch (error: Exception) {
                file.delete()
                throw error
            }
        }, { name ->
            pending = name
            if (!ui.foreground) finish(null)
            else {
                val date = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
                val picker = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = format.mime
                    putExtra(Intent.EXTRA_TITLE, "$prefix$date.${format.suffix}")
                }
                try { ui.startActivityForResult(picker, REQUEST) }
                catch (error: Exception) {
                    finish(null)
                    ui.showError(ui.getString(R.string.watch_export_error))
                }
            }
        })
    }

    fun finish(uri: Uri?) {
        val name = pending ?: return
        pending = null
        worker.execute {
            val file = File(ui.cacheDir, name)
            val message = try {
                if (uri == null) return@execute
                file.inputStream().use { input ->
                    val output = ui.contentResolver.openOutputStream(uri) ?: error("无法打开目标文件。")
                    output.use { input.copyTo(it) }
                }
                ui.getString(R.string.watch_exported, file.extension.uppercase(Locale.ROOT))
            } catch (error: Exception) {
                ui.getString(R.string.watch_export_failed)
            } finally {
                file.delete()
            }
            ui.runOnUiThread {
                if (!ui.isDestroyed && !ui.isFinishing) Toast.makeText(ui, message, Toast.LENGTH_SHORT).show()
            }
        }
    }

    companion object {
        const val REQUEST = 41
        private const val TEMP_PREFIX = "pixel-pending-report-"
    }
}

internal fun MainActivity.copyReport(title: String, report: String) {
    val clip = ClipData.newPlainText(title, report)
    clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
    getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
}

internal fun MainActivity.openProject(path: String) {
    val url = "https://github.com/linw-dev/pixel-helper$path"
    try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
    catch (_: ActivityNotFoundException) {
        AlertDialog.Builder(this).setTitle(R.string.recorder_no_browser).setMessage(url)
            .setPositiveButton(R.string.recorder_copy_link) { _, _ -> copyReport("GitHub", url) }
            .setNegativeButton(android.R.string.cancel, null).show()
    }
}

internal fun MainActivity.showWatchInfo(log: WatchLog? = null, snapshot: Boolean = false) {
    val body = column()
    val title = getString(if (log == null) R.string.recorder_help else R.string.watch_sampling)
    val preview = buildString {
        val version = if (log == null) appVersion else getString(R.string.watch_viewer_version, appVersion)
        appendLine("${applicationInfo.loadLabel(packageManager)} · $version")
        if (log != null) appendLine(getString(R.string.watch_recorded_with, log.config.recordedWith ?: "—"))
        append("${Build.MODEL} · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        if (log != null) {
            appendLine()
            if (snapshot) appendLine(getString(R.string.watch_in_progress))
            if (log.changesUnavailable) appendLine(watchText.updateSummary(log))
            else if (log.config.changes) appendLine(getString(R.string.watch_changes_setting))
            append(log.samplingSummary())
        }
    }
    heading(body, getString(R.string.recorder_preview))
    paragraph(body, preview, INK)
    if (log != null) paragraph(body, getString(R.string.watch_sampling_note))
    addButton(body, getString(R.string.recorder_copy), true) { copyReport(title, preview) }
    paragraph(body, getString(R.string.recorder_warning), WARN)
    clickableRow(body, getString(R.string.recorder_feedback), getString(R.string.recorder_browser)) {
        openProject("/issues/new?template=compatibility.yml")
    }
    clickableRow(body, getString(R.string.recorder_bug), getString(R.string.recorder_browser)) {
        openProject("/issues/new?template=bug.yml")
    }
    if (log == null) clickableRow(body, getString(R.string.recorder_source), getString(R.string.recorder_browser)) {
        openProject("")
    }
    showPanel(title, body)
}

// Bound TextView layout and clipboard transactions. Prefer complete lines, even in large reports.
private fun reportPages(report: String) = buildList {
    val limit = 16_000
    var start = 0
    while (report.length - start > limit) {
        var end = start + limit
        val newline = report.lastIndexOf('\n', end - 1)
        if (newline >= start) end = newline + 1
        else if (report[end - 1].isHighSurrogate()) end--
        add(report.substring(start, end))
        start = end
    }
    add(report.substring(start))
}

internal fun MainActivity.reportPreview(report: String, title: String, prefix: String,
                                        format: ReportType = ReportType.TXT) {
    val body = column()
    val csv = format == ReportType.CSV
    val pages = reportPages(report)
    val paged = pages.size > 1
    var index = 0
    val hint = when (format) {
        ReportType.CSV -> "baseline 为基准，current 为本次。时间是相对各自开始的毫秒数，未上报的值留空。仅导出筛选范围内的观测，省略 PCI 编号。"
        ReportType.JSON -> "预设文件包含自定义名称和草稿内容，分享前请核对。未包含 SIM 身份、恢复记录或当前设备设置。"
        ReportType.TXT -> getString(R.string.watch_choose_text)
    }
    paragraph(body, hint)
    val controls = row()
    if (format != ReportType.JSON) {
        val copy = when { paged -> getString(R.string.watch_copy_page); csv -> "复制数据"; else -> getString(R.string.watch_copy_summary) }
        controls.addView(button(copy, false) { copyReport(title, pages[index]) }, flex())
    }
    controls.addView(button(getString(R.string.watch_export_format, format.name), true) { exportText(report, prefix, format) }, flex(start = if (format == ReportType.JSON) 0 else 10))
    body.addView(controls, fill(top = 6, bottom = 10))
    separator(body)
    val preview = if (csv) mono(pages.first(), 13, INK) else text(pages.first(), 14, INK)
    if (!paged) body.addView(preview, fill(top = 6))
    else {
        paragraph(body, getString(R.string.watch_pages), WARN)
        val top = row()
        val bottom = row()
        body.addView(top, fill(4, 6))
        body.addView(preview, fill(top = 6))
        body.addView(bottom, fill(8))
        fun show(page: Int) {
            index = page
            preview.text = pages[page]
            for (nav in listOf(top, bottom)) {
                nav.removeAllViews()
                nav.addView(button(getString(R.string.watch_prev_page), false) { show(page - 1) }.apply { isEnabled = page > 0 }, flex())
                nav.addView(bold("${page + 1} / ${pages.size}", 14).apply { gravity = Gravity.CENTER }, flex())
                nav.addView(button(getString(R.string.watch_next_page), false) { show(page + 1) }.apply { isEnabled = page < pages.lastIndex }, flex())
            }
            (body.parent as? ScrollView)?.scrollTo(0, 0)
        }
        show(0)
    }
    showPanel(title, body)
}
