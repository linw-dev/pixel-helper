package cn.lin.wificalling

import android.content.Context
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit

class RootRunner(context: Context) {
    private val apkPath = context.applicationInfo.sourceDir
    private lateinit var shizuku: ShizukuAccess
    private var useShizuku = false
    fun interface ProgressListener { fun onPhase(phase: String) }
    private var progressListener: ProgressListener? = null

    fun setProgressListener(listener: ProgressListener?) { progressListener = listener }
    fun phase(phase: String) { progressListener?.onPhase(phase) }
    fun setShizuku(access: ShizukuAccess) { shizuku = access }
    fun useShizuku(value: Boolean) { useShizuku = value }
    fun usesShizuku() = useShizuku
    fun hasRootIdentity() = !useShizuku || (::shizuku.isInitialized && shizuku.isReady() && shizuku.uid() == 0)

    @Throws(Exception::class)
    fun run(system: Boolean, command: String): String {
        if (useShizuku) return shizuku.run(system, command)
        return runProcess(ProcessBuilder("su", if (system) "1000" else "0", "-c", command))
    }

    internal fun inspectNetProxy(): JSONObject {
        check(!useShizuku)
        val command = "CLASSPATH=${quote(apkPath)} exec /system/bin/app_process " +
            "/system/bin cn.lin.wificalling.WifiIpv6Bridge inspect"
        return JSONObject(run(false, command))
    }

    fun readWifiFlag(): Boolean? {
        check(!useShizuku)
        val flag = WifiIpv6Bridge.FLAG
        return when (run(false, "if [ -e $flag ]; then cat $flag; else echo missing; fi")) {
            "0" -> true
            "1" -> false
            "missing" -> null
            else -> error("无法确认 wlan0 的 IPv6 状态。")
        }
    }

    @Throws(Exception::class)
    fun bridge(vararg args: String): JSONObject = bridge(30, *args)

    private fun bridge(timeoutSeconds: Int, vararg args: String): JSONObject {
        val json = bridgeReply(timeoutSeconds, *args)
        if (!json.optBoolean("ok")) throw Exception(json.optString("error", "系统接口返回失败"))
        return json
    }

    private fun bridgeReply(timeoutSeconds: Int, vararg args: String): JSONObject {
        val action = args.firstOrNull() ?: ""
        when {
            action == "snapshot" -> phase("读取当前 SIM 与通话状态")
            action == "diagnostics" -> phase("读取拒呼和网关记录，核对当前通话状态")
            action == "reconnect-check" -> phase("检查通话与无线电状态")
            action == "reload-modem" -> phase("重载基带，等待无线电恢复")
            action == "reconnect-radio" -> phase("重连蜂窝网络，等待无线电恢复")
            action.startsWith("set-wfc") || action == "set-config" -> phase("写入通话设置并读回核对")
        }
        val command = StringBuilder("CLASSPATH=").append(quote(apkPath))
            .append(" /system/bin/app_process /system/bin cn.lin.wificalling.RootBridge")
        for (arg in args) command.append(' ').append(quote(arg))
        val result = if (useShizuku) shizuku.run(true, command.toString(), timeoutSeconds)
            else runProcess(ProcessBuilder("su", "1000", "-c", command.toString()), timeoutSeconds)
        return JSONObject(result)
    }

    @Throws(Exception::class)
    fun modem(vararg args: String): JSONObject {
        if (!hasRootIdentity()) throw Exception("基带接口检测需要 Root 授权。")
        val action = args.firstOrNull() ?: ""
        phase(when {
            action.startsWith("restore-") -> "恢复基带原值并读回核对"
            action.startsWith("set-") || action.startsWith("exclude-") -> "基带处理中：保存原值、写入与读回；失败时尝试恢复"
            else -> "读取基带设置与恢复记录"
        })
        val command = StringBuilder("CLASSPATH=").append(quote(apkPath))
            .append(" /system/bin/app_process /system/bin cn.lin.wificalling.ModemNvBridge")
        for (arg in args) command.append(' ').append(quote(arg))
        // Keep the Root process alive through bounded restoration after a failed write.
        // NR SA has 60 entries, NSA has 44 per stack; allow a complete write and recovery.
        val timeout = if (args.isNotEmpty() && args[0] in arrayOf("set-nr-sa-bands", "restore-nr-sa-bands",
                "set-nr-nsa-bands", "restore-nr-nsa-bands")) 360 else 90
        val output = if (useShizuku) shizuku.run(false, command.toString(), timeout)
            else runProcess(ProcessBuilder("su", "0", "-c", command.toString()), timeout)
        return JSONObject(output)
    }

    @Throws(Exception::class)
    internal fun modemAndReconnect(target: ModemTarget, args: Array<String>): JSONObject {
        // A recovery remains available even when radio power is already off.
        val setting = args[0] in arrayOf("set-lte-bands", "exclude-lte-bands", "set-nr-sa-bands",
            "set-nr-nsa-bands", "set-frequency")
        if (setting && target.kind.frequency) bridge("reconnect-check", target.simKey)
        else if (setting) bridge("reconnect-check")
        else if (args[0].startsWith("restore-")) bridge("check-no-call")
        val result = modem(*args)
        val changed = result.optBoolean("restored") || (result.optBoolean("ok") && setting)
        if (changed && (args[0] == "set-frequency" || args[0] == "restore-frequency"))
            return reloadFrequencyResult(result, args[1], args[2])
        if (changed) result.put("reconnect", reconnectRadio())
        return result
    }

    @Throws(Exception::class)
    fun reloadFrequency(technology: String, stack: String): JSONObject {
        val before = modem("frequency-status", technology, stack)
        if (!before.optBoolean("ok")) return before
        return reloadFrequencyResult(before, technology, stack)
    }

    private fun reloadFrequencyResult(before: JSONObject, technology: String, stack: String): JSONObject {
        val reload = try { bridgeReply(90, "reload-modem") }
            catch (failure: Exception) { JSONObject().put("ok", false).put("error", failure.message) }
        reload.put("method", "modem-reboot")
        if (!reload.optBoolean("ok")) return before.put("readOnly", false).put("reconnect", reload)
        // A restarted modem may reload a different persisted value; read the NV again.
        val confirmingRestore = before.optBoolean("restored") || before.optBoolean("restorePendingReload")
        val after = try { modem(if (confirmingRestore) "confirm-frequency-restore" else "frequency-status", technology, stack) }
            catch (failure: Exception) {
                JSONObject().put("ok", false).put("known", false).put("readComplete", false)
                    .put("error", "基带重启后读取频点失败：" + failure.message)
            }
        if (after.optBoolean("ok") && !confirmingRestore) {
            val expected = before.getJSONObject("current")
            val actual = after.getJSONObject("current")
            val same = if (technology == "nr") expected.getString("arfcn") == actual.getString("arfcn")
                else expected.getString("enable") == actual.getString("enable") &&
                    expected.getJSONArray("list").toString() == actual.getJSONArray("list").toString()
            if (!same) reload.put("ok", false).put("error", "基带已重启，但频点设置与重启前不一致，请检查原值记录。")
        }
        if (!before.optBoolean("ok")) {
            var error = before.optString("error")
            if (after.has("error")) error += "；重载后检查：" + after.optString("error")
            after.put("ok", false).put("error", error)
        }
        if (before.optBoolean("restored")) after.put("restored", true)
        return after.put("readOnly", false).put("reconnect", reload)
    }

    @Throws(Exception::class)
    fun reloadModem(): JSONObject = bridgeReply(90, "reload-modem")

    @Throws(Exception::class)
    fun reconnectRadio(): JSONObject = try {
        if (!hasRootIdentity()) throw Exception("蜂窝重连需要 Root 授权。")
        bridge(60, "reconnect-radio")
    } catch (failure: Exception) { JSONObject().put("ok", false).put("error", failure.message) }

    @Throws(Exception::class)
    fun refreshQns() {
        if (!hasRootIdentity()) throw Exception("Shizuku 调试模式不能重启 QNS。请在系统设置中重新开关 WLAN 通话。")
        val pids = run(false, "pidof com.android.qns").trim { it <= ' ' }
        if (!pids.matches(Regex("[0-9]+"))) throw Exception("未找到唯一的网络选择服务进程，请使用系统设置重新开关 WLAN 通话。")
        run(false, "kill -TERM " + pids)
    }

    companion object {
        @JvmStatic fun quote(value: String): String = "'" + value.replace("'", "'\\''") + "'"

        @JvmStatic @Throws(Exception::class)
        fun runProcess(builder: ProcessBuilder): String = runProcess(builder, 30)

        @JvmStatic @Throws(Exception::class)
        fun runProcess(builder: ProcessBuilder, timeoutSeconds: Int): String {
            val process = try { builder.redirectErrorStream(true).start() }
                catch (error: java.io.IOException) {
                    throw Exception("无法启动权限命令。直接 Root 模式请检查 KernelSU 授权；Shizuku 模式请检查服务状态。", error)
                }
            val output = ByteArrayOutputStream()
            var streamError: Exception? = null
            val reader = Thread({
                try {
                    process.inputStream.use { input ->
                        val buffer = ByteArray(8192)
                        while (true) {
                            val count = input.read(buffer)
                            if (count == -1) break
                            if (output.size() + count > 8 * 1024 * 1024)
                                throw java.io.IOException("输出超过 8 MB，请重试读取当前日志。")
                            output.write(buffer, 0, count)
                        }
                    }
                } catch (error: Exception) { streamError = error }
            }, "root-output")
            reader.isDaemon = true
            reader.start()
            if (!process.waitFor(timeoutSeconds.toLong(), TimeUnit.SECONDS)) {
                process.destroyForcibly()
                throw Exception("权限操作超时。请检查当前授权服务后重试。")
            }
            reader.join(3000)
            if (reader.isAlive) throw Exception("读取命令输出超时。")
            streamError?.let { throw it }
            val result = output.toString(StandardCharsets.UTF_8.name()).trim { it <= ' ' }
            if (process.exitValue() != 0) {
                var detail = CallLogParser.sanitize(result)
                if (detail.length > 600) detail = detail.substring(0, 600)
                throw Exception("命令失败（" + process.exitValue() + "）" +
                    if (detail.isEmpty()) "。请检查超级用户授权。" else "：" + detail)
            }
            return result
        }
    }
}
