package cn.lin.wificalling

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Intent
import android.os.PersistableBundle
import android.net.Uri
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
        ui.runTask("正在准备导出文件…", {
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
                    ui.showError("无法打开系统文件选择器，请检查系统文件应用。")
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
                "已导出 ${file.extension.uppercase(Locale.ROOT)} 文件。"
            } catch (error: Exception) {
                "导出失败。请检查保存位置和可用空间，重新导出。"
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

internal fun MainActivity.reportPreview(report: String, title: String, prefix: String,
                                        format: ReportType = ReportType.TXT) {
    val body = column()
    val csv = format == ReportType.CSV
    val hint = when (format) {
        ReportType.CSV -> "baseline 为基准，current 为本次。时间是相对各自开始的毫秒数，未上报的值留空。仅导出筛选范围内的观测，省略 PCI 编号。"
        ReportType.JSON -> "预设文件包含自定义名称和草稿内容，分享前请核对。未包含 SIM 身份、恢复记录或当前设备设置。"
        ReportType.TXT -> "文件只包含以下内容，分享前请核对。保存位置由系统文件选择器决定。"
    }
    paragraph(body, hint)
    val controls = row()
    if (format != ReportType.JSON) controls.addView(button(if (csv) "复制数据" else "复制摘要", false) {
        copyReport(title, report)
    }, flex())
    controls.addView(button("导出 ${format.name}", true) { exportText(report, prefix, format) }, flex(start = if (format == ReportType.JSON) 0 else 10))
    body.addView(controls, fill(top = 6, bottom = 10))
    separator(body)
    val preview = if (format == ReportType.JSON && report.length > 16_000) {
        paragraph(body, "此处仅预览前 16,000 个字符，文件会导出所选的全部预设。", WARN)
        report.take(16_000) + "…"
    } else report
    body.addView(if (csv) mono(preview, 13, INK) else text(preview, 14, INK), fill(top = 6))
    showPanel(title, body)
}
