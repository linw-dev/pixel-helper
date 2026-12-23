package cn.lin.wificalling

import android.os.Build
import android.os.Process
import android.os.SystemClock
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileDescriptor
import java.io.FileInputStream
import java.nio.charset.StandardCharsets

/** Root-only Shannon LTE / NR NV entry point. Never starts or stops diagnostics services.
 * Structured replies exit 0; callers must check JSON ok, including per-item outcomes. */
object ModemNvBridge {
    private const val ROUTER = "/dev/umts_router"
    private const val QUERY_TIMEOUT_MS = 2000
    private const val MAX_RESPONSE_BYTES = 16384
    const val ENABLE_ITEM = "!SAEL3.Manual.Band.Select Enb/ Dis"
    const val MODE_ITEM = "NASU.SIPC.NetworkMode.ManualMode"
    const val BITMAP_ITEM = "!SAEL3.Manual.Enabled.RFBands.BitMap"
    const val VERIFIED_BASEBAND = "g5400c-260604-260807-B-16035863"
    private val ITEMS = arrayOf(ENABLE_ITEM, MODE_ITEM, BITMAP_ITEM)
    private val NR_READ_ITEMS = arrayOf(
        "!NRRRC.MANUAL_NR_BAND_LIST", "!NRRRC.NUM_MANUAL_NR_BAND_LIST",
        "!NRRRC.MANUAL_NR_BAND_LIST_DS", "!NRRRC.NUM_MANUAL_NR_BAND_LIST_DS",
        "!NRRRC.SUPPORTED_NR_BAND_LIST", "!NRRRC.NUM_SUPPORTED_NR_BAND_LIST",
        "!NRRRC.SUPPORTED_NR_BAND_LIST_DS", "!NRRRC.NUM_SUPPORTED_NR_BAND_LIST_DS",
        "!NRRRC_SVC_MENU_NSA_NR_BAND_LIST", "!NRRRC_NUM_SVC_MENU_NSA_NR_BAND_LIST",
        "!NRRRC_SVC_MENU_NSA_NR_BAND_LIST_DS", "!NRRRC_NUM_SVC_MENU_NSA_NR_BAND_LIST_DS",
        "!LTE.NR Manual Band Enable/Disable", "!LTE.NR Manual Band List", "!LTE.NR Manual Bwc List"
    )
    private val FREQUENCY_READ_ITEMS = arrayOf(
        FrequencyNv.LTE_ENABLE, FrequencyNv.LTE_LIST, FrequencyNv.LTE_PCI,
        FrequencyNv.LTE_ENABLE + "_DS", FrequencyNv.LTE_LIST + "_DS",
        FrequencyNv.NR_ARFCN, FrequencyNv.NR_SCS, FrequencyNv.NR_PCI, FrequencyNv.NR_SKIP,
        FrequencyNv.NR_ARFCN + "_DS", FrequencyNv.NR_SCS + "_DS",
        FrequencyNv.NR_PCI + "_DS", FrequencyNv.NR_SKIP + "_DS"
    )

    @JvmStatic fun main(args: Array<String>) {
        var result = JSONObject()
        try {
            val baseband = Build.getRadioVersion()
            result.put("ok", false).put("readOnly", true).put("device", Build.DEVICE)
                .put("baseband", baseband ?: JSONObject.NULL).put("items", JSONArray())
            if (Process.myUid() != 0) {
                fail(result, "root_required", "ModemNvBridge requires UID 0")
            } else if (args.size == 1 && args[0] == "read-lte-lock") {
                readItems(result)
            } else if (args.size == 1 && args[0] == "recovery-records") {
                result = NvRecoveryRecords.read()
            } else if (args.size == 1 && args[0] == "lte-status") {
                result = ModemBandController.status().put("readOnly", true)
            } else if (args.size == 3 && args[0] == "set-lte-bands") {
                result.put("readOnly", false)
                result = ModemBandController.setBands(args[1], JSONObject(args[2])).put("readOnly", false)
            } else if (args.size == 2 && args[0] == "exclude-lte-bands") {
                result = ModemBandController.excludeBands(args[1]).put("readOnly", false)
            } else if (args.size == 1 && args[0] == "restore-lte-bands") {
                result.put("readOnly", false)
                result = ModemBandController.restore().put("readOnly", false)
            } else if (args.size == 2 && args[0] == "nr-sa-status") {
                result = NrBandController.status(args[1].toInt()).put("readOnly", true)
            } else if (args.size == 2 && args[0] == "nr-nsa-status") {
                result = NrBandController.nsaStatus(args[1].toInt()).put("readOnly", true)
            } else if (args.size == 5 && args[0] == "set-nr-sa-bands") {
                result = NrBandController.setBands(args[1].toInt(), args[2], JSONObject(args[3]), args[4]).put("readOnly", false)
            } else if (args.size == 2 && args[0] == "restore-nr-sa-bands") {
                result = NrBandController.restore(args[1].toInt()).put("readOnly", false)
            } else if (args.size == 5 && args[0] == "set-nr-nsa-bands") {
                result = NrBandController.setNsaBands(args[1].toInt(), args[2], JSONObject(args[3]), args[4]).put("readOnly", false)
            } else if (args.size == 2 && args[0] == "restore-nr-nsa-bands") {
                result = NrBandController.restoreNsa(args[1].toInt()).put("readOnly", false)
            } else if (args.size == 3 && args[0] == "frequency-status") {
                result = FrequencyController.status(args[1], args[2].toInt()).put("readOnly", true)
            } else if (args.size == 5 && args[0] == "set-frequency") {
                result = FrequencyController.set(args[1], args[2].toInt(), args[3], JSONObject(args[4])).put("readOnly", false)
            } else if (args.size == 3 && args[0] == "restore-frequency") {
                result = FrequencyController.restore(args[1], args[2].toInt()).put("readOnly", false)
            } else if (args.size == 3 && args[0] == "confirm-frequency-restore") {
                result = FrequencyController.confirmRestore(args[1], args[2].toInt()).put("readOnly", true)
            } else {
                fail(result, "invalid_command", "Usage: read-lte-lock | lte-status | "
                    + "set-lte-bands BANDS CURRENT | exclude-lte-bands BANDS | restore-lte-bands | "
                    + "nr-sa-status STACK | nr-nsa-status STACK | set-nr-sa-bands STACK BANDS CURRENT DEFAULTS | "
                    + "restore-nr-sa-bands STACK | set-nr-nsa-bands STACK BANDS CURRENT DEFAULTS | restore-nr-nsa-bands STACK | "
                    + "frequency-status TECH STACK | set-frequency TECH STACK CHANNELS CURRENT | restore-frequency TECH STACK | "
                    + "confirm-frequency-restore TECH STACK")
            }
            result.put("device", Build.DEVICE).put("baseband", baseband ?: JSONObject.NULL)
        } catch (failure: Exception) {
            try { fail(result, failureCode(failure), failure.javaClass.simpleName + ": " + failure.message) }
            catch (ignored: Exception) { }
        }
        System.out.println(result.toString())
        System.out.flush()
        System.exit(0)
    }

    private fun fail(result: JSONObject, code: String, message: String) {
        result.put("ok", false).put("errorCode", code).put("error", message)
    }

    @JvmStatic fun failureCode(failure: Exception): String = if (failure is ProbeFailure) failure.code else "probe_error"

    private fun readItems(result: JSONObject) {
        openSession(false).use { session ->
            val items = result.getJSONArray("items")
            var allOk = true
            var continueSession = true
            for (id in ITEMS) {
                val item: JSONObject
                if (continueSession) {
                    item = session.get(id)
                    // Incomplete responses can arrive late; do not reuse their session.
                    continueSession = item.optBoolean("ok") || item.optString("status") == "modem_error"
                } else {
                    item = JSONObject().put("id", id).put("ok", false)
                        .put("status", "skipped_after_failure").put("entries", JSONArray())
                }
                items.put(item)
                allOk = allOk and item.optBoolean("ok")
            }
            result.put("ok", allOk)
            if (!allOk) fail(result, "read_incomplete", "One or more NV items could not be verified")
        }
    }

    @JvmStatic @Throws(Exception::class)
    fun openSession(forWrite: Boolean): Session {
        if (Process.myUid() != 0) throw ProbeFailure("root_required", "ModemNvBridge requires UID 0")
        val baseband = Build.getRadioVersion()
        if (Build.DEVICE != "caiman" || baseband == null || !baseband.startsWith("g5400c-"))
            throw ProbeFailure("unsupported_device", "Only Pixel 9 Pro caiman / g5400c is supported")
        if (forWrite && !verifiedBaseband(baseband))
            throw ProbeFailure("unverified_firmware", "NV writes require the verified g5400c firmware")
        var conflict = diagnosticConflict()
        if (conflict != null) throw ProbeFailure("diagnostic_conflict", conflict)
        val fd = Os.open(ROUTER, OsConstants.O_RDWR or OsConstants.O_NONBLOCK or OsConstants.O_CLOEXEC, 0)
        try {
            conflict = diagnosticConflict()
            if (conflict != null) throw ProbeFailure("diagnostic_conflict", conflict)
            return Session(fd, forWrite)
        } catch (failure: Exception) {
            Os.close(fd)
            throw failure
        }
    }

    @JvmStatic fun verifiedBaseband(value: String?): Boolean {
        if (value == null) return false
        for (modem in value.split(',')) if (VERIFIED_BASEBAND != modem) return false
        return true
    }

    class Session(private val fd: FileDescriptor, private val forWrite: Boolean) : AutoCloseable {
        private var usable = true
        private var closed = false

        @Throws(Exception::class) fun get(id: String): JSONObject {
            requireItem(id)
            return exchange(id, "AT+GOOGGETNV=\"" + id + "\"\r", false)
        }
        @Throws(Exception::class) fun set(id: String, index: Int, value: String): JSONObject {
            if (!forWrite) throw IllegalStateException("This session is read-only")
            validateWrite(id, index, value)
            val result = exchange(id, "AT+GOOGSETNV=\"" + id + "\"," + index + ",\"" + value + "\"\r", true)
            return result.put("index", index).put("requestedValue", value)
        }
        private fun exchange(id: String, command: String, write: Boolean): JSONObject {
            if (closed || !usable) throw IllegalStateException("NV session is closed or incomplete")
            val conflict = diagnosticConflict()
            if (conflict != null) {
                usable = false
                throw ProbeFailure("diagnostic_conflict", conflict)
            }
            val result = query(fd, id, command, write)
            usable = result.optBoolean("ok") || result.optString("status") == "modem_error"
            return result
        }
        @Throws(Exception::class) override fun close() {
            if (!closed) { closed = true; usable = false; Os.close(fd) }
        }
    }

    private fun requireItem(id: String) {
        if (id == ENABLE_ITEM || id == MODE_ITEM || id == BITMAP_ITEM) return
        if (id in NR_READ_ITEMS || id in FREQUENCY_READ_ITEMS) return
        throw IllegalArgumentException("NV item is not in the read allowlist")
    }

    @JvmStatic fun validateWrite(id: String, index: Int, value: String?) {
        val maxIndex: Int
        val width: Int
        if (id == BITMAP_ITEM) { maxIndex = 3; width = 8 }
        else if (id == ENABLE_ITEM || id == MODE_ITEM) { maxIndex = 0; width = 1 }
        else if (id == "!NRRRC.MANUAL_NR_BAND_LIST" || id == "!NRRRC.MANUAL_NR_BAND_LIST_DS") { maxIndex = 59; width = 2 }
        else if (id == "!NRRRC.NUM_MANUAL_NR_BAND_LIST" || id == "!NRRRC.NUM_MANUAL_NR_BAND_LIST_DS") { maxIndex = 0; width = 2 }
        else if (id == "!LTE.NR Manual Band Enable/Disable") { maxIndex = 1; width = 1 }
        else if (id == "!LTE.NR Manual Band List") { maxIndex = 87; width = 2 }
        else if (id == FrequencyNv.LTE_ENABLE || id == FrequencyNv.LTE_ENABLE + "_DS") { maxIndex = 0; width = 1 }
        else if (id == FrequencyNv.LTE_LIST || id == FrequencyNv.LTE_LIST + "_DS") { maxIndex = 9; width = 4 }
        else if (id == FrequencyNv.NR_ARFCN || id == FrequencyNv.NR_ARFCN + "_DS") { maxIndex = 0; width = 4 }
        else throw IllegalArgumentException("NV item is not in the write allowlist")
        if (index < 0 || index > maxIndex) throw IllegalArgumentException("Invalid NV index")
        if (value == null || !value.matches(Regex("[0-9A-Fa-f]{2}(,[0-9A-Fa-f]{2}){" + (width - 1) + "}")))
            throw IllegalArgumentException("Invalid NV byte value")
    }

    private class ProbeFailure(val code: String, message: String) : Exception(message)

    private fun query(fd: FileDescriptor, id: String, text: String, write: Boolean): JSONObject {
        val response = ModemNvResponse(id, write)
        var failure: String? = null
        var errorDetail: String? = null
        var stage = "preflight"
        var sent = 0
        var received = 0
        val deadline = SystemClock.elapsedRealtime() + QUERY_TIMEOUT_MS
        try {
            if (poll(fd, OsConstants.POLLIN, 0) != 0) {
                failure = "pending_data"
            } else {
                val command = text.toByteArray(StandardCharsets.US_ASCII)
                stage = "write"
                while (sent < command.size) {
                    if (remaining(deadline) == 0) { failure = "write_timeout"; break }
                    // The driver need not advertise POLLOUT even when a nonblocking write succeeds.
                    try {
                        val count = Os.write(fd, command, sent, command.size - sent)
                        if (count == 0) poll(fd, OsConstants.POLLOUT, minOf(50, remaining(deadline)))
                        sent += count
                    } catch (error: ErrnoException) {
                        if (!retryable(error)) throw error
                        if (error.errno == OsConstants.EAGAIN) poll(fd, OsConstants.POLLOUT, minOf(50, remaining(deadline)))
                    }
                }
                val buffer = ByteArray(1024)
                if (failure == null) stage = "read"
                while (failure == null && !response.done()) {
                    val left = remaining(deadline)
                    if (left == 0) { failure = "timeout"; break }
                    if (poll(fd, OsConstants.POLLIN, left) == 0) continue
                    val count = try { Os.read(fd, buffer, 0, buffer.size) }
                        catch (error: ErrnoException) { if (retryable(error)) continue; throw error }
                    if (count == 0) { failure = "end_of_stream"; break }
                    received += count
                    if (received > MAX_RESPONSE_BYTES) { failure = "response_too_large"; break }
                    response.append(buffer, count)
                }
            }
        } catch (error: Exception) {
            failure = "io_error"
            errorDetail = error.javaClass.simpleName + ": " + error.message
        }
        val entries = JSONArray()
        for (entry in response.entries) entries.put(JSONObject().put("index", entry.index).put("value", entry.value))
        val result = JSONObject().put("id", id).put("ok", failure == null && response.ok())
            .put("operation", if (write) "set" else "get").put("status", failure ?: response.status())
            .put("terminal", response.terminal).put("entries", entries)
            .put("stage", if (response.done()) "complete" else stage).put("bytesSent", sent).put("bytesRead", received)
        if (errorDetail != null) result.put("error", errorDetail)
        return result
    }

    private fun remaining(deadline: Long): Int = maxOf(0L, deadline - SystemClock.elapsedRealtime()).toInt()
    private fun poll(fd: FileDescriptor, events: Int, timeout: Int): Int {
        val entry = StructPollfd()
        entry.fd = fd
        entry.events = events.toShort()
        try { Os.poll(arrayOf(entry), timeout) }
        catch (error: ErrnoException) { if (error.errno == OsConstants.EINTR) return 0; throw error }
        if ((entry.revents.toInt() and (OsConstants.POLLERR or OsConstants.POLLHUP or OsConstants.POLLNVAL)) != 0)
            throw IllegalStateException("Modem router is unavailable")
        return entry.revents.toInt() and events
    }
    private fun retryable(error: ErrnoException): Boolean = error.errno == OsConstants.EAGAIN || error.errno == OsConstants.EINTR

    private fun diagnosticConflict(): String? {
        val processes = File("/proc").listFiles()
            ?: throw ProbeFailure("diagnostic_check_failed", "无法检查基带接口占用，请检查 Root 权限后重试。")
        for (process in processes) {
            if (!process.name.matches(Regex("[0-9]+")) || process.name == Process.myPid().toString()) continue
            val descriptors = File(process, "fd").listFiles()
            if (descriptors == null) {
                if (process.exists()) throw ProbeFailure("diagnostic_check_failed",
                    "无法检查进程 " + process.name + " 的基带接口占用，请检查 Root 权限后重试。")
                continue
            }
            for (descriptor in descriptors) {
                val target = try { Os.readlink(descriptor.absolutePath) }
                    catch (gone: ErrnoException) {
                        if (gone.errno == OsConstants.ENOENT) continue
                        throw ProbeFailure("diagnostic_check_failed",
                            "无法检查进程 " + process.name + " 的基带接口占用，请检查 Root 权限后重试。")
                    }
                if (target == ROUTER) return diagnosticOwner(process) + "正在使用基带诊断接口，请暂停其诊断或退出后重试。"
            }
        }
        return null
    }
    private fun diagnosticOwner(process: File): String {
        // Process names describe an observed port owner; a running app alone is not a conflict.
        try {
            FileInputStream(File(process, "cmdline")).use { input ->
                val command = ByteArray(512)
                val count = input.read(command)
                if (count > 0) {
                    val name = String(command, 0, count, StandardCharsets.UTF_8)
                    if (name.contains("com.qtrun.QuickTest") || name.startsWith("systemhelper\u0000")) return "网络信号大师"
                }
            }
        } catch (ignored: java.io.IOException) { }
        return "其他进程（PID " + process.name + "）"
    }
}
