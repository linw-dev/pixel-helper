package cn.lin.wificalling

import android.os.Build
import android.os.Process
import android.system.Os
import android.system.OsConstants
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets

/** Per-stack NR SA / NSA band NV transactions. */
object NrBandController {
    private const val STORE = "/data/adb/pixel-helper"

    @JvmStatic @Throws(Exception::class) fun status(stack: Int): JSONObject = run("status", stack, "", false)
    @JvmStatic @Throws(Exception::class) fun setBands(stack: Int, bands: String, viewed: JSONObject, defaults: String): JSONObject =
        run("set", stack, bands, false, viewed, defaults)
    @JvmStatic @Throws(Exception::class) fun restore(stack: Int): JSONObject = run("restore", stack, "", false)
    @JvmStatic @Throws(Exception::class) fun nsaStatus(stack: Int): JSONObject = run("status", stack, "", true)
    @JvmStatic @Throws(Exception::class) fun setNsaBands(stack: Int, bands: String, viewed: JSONObject, defaults: String): JSONObject =
        run("set", stack, bands, true, viewed, defaults)
    @JvmStatic @Throws(Exception::class) fun restoreNsa(stack: Int): JSONObject = run("restore", stack, "", true)

    private fun result(action: String, stack: Int, technology: String): JSONObject =
        JSONObject().put("ok", false).put("verified", false).put("known", false)
            .put("readComplete", false).put("active", false).put("bands", JSONArray())
            .put("supportedBands", JSONArray()).put("originalSaved", false)
            .put("restored", false).put("scope", "baseband-stack").put("stack", stack)
            .put("technology", technology).put("device", Build.DEVICE)
            .put("baseband", Build.getRadioVersion()).put("action", action)

    private fun run(action: String, stack: Int, bandText: String, nsa: Boolean,
                    viewed: JSONObject? = null, defaults: String? = null): JSONObject {
        val label = if (nsa) "NSA" else "SA"
        val result = result(action, stack, if (nsa) "nr-nsa" else "nr-sa")
        try {
            requireDevice()
            NrBandNv.requireStack(stack)
            val setting = action == "set"
            ModemBandController.StoreLock().use {
                var record = readRecord(stack, nsa)
                describeRecord(result, record)
                if (action == "restore" && record == null)
                    throw IllegalStateException("没有此基带槽位的 " + label + " 原值记录，无法恢复")
                var original: Snapshot? = null
                var supported: Snapshot? = null
                var mutationStarted = false
                try {
                    ModemNvBridge.openSession(action != "status").use { session ->
                        var current: Snapshot? = null
                        // Active recovery must not depend on a preliminary GET succeeding.
                        if (action != "restore" || !record!!.getBoolean("active")) {
                            current = readSnapshot(session, stack, nsa)
                            supported = readSupported(session, stack, nsa)
                            describeCurrent(result, current, supported!!)
                        }
                        if (action == "status") {
                            val matches = record != null && current!!.same(Snapshot.fromJson(
                                record.getJSONObject(if (record.getBoolean("active")) "desired" else "original"), nsa))
                            return result.put("ok", true).put("verified", matches)
                        }
                        if (setting) {
                            val available = supported!!.bands()
                            if (!current!!.same(Snapshot.fromJson(requireNotNull(viewed), nsa)) ||
                                available.joinToString(",") != defaults)
                                throw IllegalStateException("$label 频段或默认列表已变化，未写入。请刷新后重新核对。")
                            val requested = NrBandNv.parseAllowedBands(bandText, available)
                            val updating = record != null && record.getBoolean("active")
                            if (updating && !current!!.same(Snapshot.fromJson(record!!.getJSONObject("desired"), nsa)))
                                throw IllegalStateException("当前 " + label + " 设置与上次写入不一致，请先恢复原值再调整频段。")
                            if (nsa) {
                                val bandwidth = readItem(session, "!LTE.NR Manual Bwc List", NrBandNv.NSA_TOTAL_SIZE, 2)
                                val start = NrBandNv.nsaIndex(stack, 0)
                                for (i in 0 until NrBandNv.NSA_LIST_SIZE) {
                                    if (bandwidth[start + i] != "00,00")
                                        throw IllegalStateException("此槽位已有 NSA 带宽限制，暂不能调整频段，请先在原工具恢复")
                                }
                            }
                            original = if (updating) Snapshot.fromJson(record!!.getJSONObject("original"), nsa) else current!!
                            val desired = Snapshot(nsa, if (nsa) "01" else NrBandNv.uint16(requested.size), NrBandNv.list(requested, nsa))
                            if (!updating) {
                                record = JSONObject().put("version", 1).put("device", Build.DEVICE)
                                    .put("baseband", Build.getRadioVersion()).put("technology", if (nsa) "nr-nsa" else "nr-sa")
                                    .put("stack", stack).put("active", true)
                                    .put("savedAt", System.currentTimeMillis()).put("original", original!!.toJson())
                            }
                            record!!.put("desired", desired.toJson())
                            saveRecord(stack, nsa, record)
                            describeRecord(result, record)
                            mutationStarted = true
                            clearCurrent(result)
                            writeSnapshot(session, stack, desired, false)
                            current = readSnapshot(session, stack, nsa)
                            if (!current.same(desired)) throw IllegalStateException(label + " NV 读回与请求频段不一致")
                            describeCurrent(result, current, supported!!)
                            return result.put("ok", true).put("verified", true).put("active", true)
                                .put("message", label + " NV 已写入并读回一致；实际选频效果仍需观察")
                        }
                        original = Snapshot.fromJson(record!!.getJSONObject("original"), nsa)
                        if (!record.getBoolean("active")) {
                            return result.put("ok", true).put("verified", current!!.same(original!!))
                                .put("message", "没有待恢复的本 App " + label + " 设置，未写入旧原值")
                        }
                        mutationStarted = true
                        clearCurrent(result)
                        restoreSnapshot(session, stack, original!!)
                        markRestored(stack, nsa, record)
                        describeRecord(result, record)
                        result.put("restored", true).put("verified", true)
                            .put("message", label + " 原值已恢复并读回一致；正在读取默认频段")
                        // Failed default reads must not turn successful recovery into failed rollback.
                        mutationStarted = false
                        supported = readSupported(session, stack, nsa)
                        describeCurrent(result, original!!, supported!!)
                        return result.put("ok", true).put("message", label + " 原值已恢复并读回一致")
                    }
                } catch (failure: Exception) {
                    result.put("ok", false).put("error", detail(failure)).put("errorCode", ModemNvBridge.failureCode(failure))
                    if (!mutationStarted) return result
                    try {
                        ModemNvBridge.openSession(true).use { recovery ->
                            restoreSnapshot(recovery, stack, original!!)
                            markRestored(stack, nsa, record!!)
                            describeRecord(result, record)
                            if (supported != null) describeCurrent(result, original!!, supported!!)
                            result.put("restored", true).put("verified", true).put("active", false)
                                .put("message", "本次操作失败，" + label + " 原值已恢复并读回一致")
                        }
                    } catch (recoveryFailure: Exception) {
                        clearCurrent(result)
                        result.put("restored", false).put("verified", false).put("active", true)
                            .put("recoveryError", detail(recoveryFailure))
                            .put("recoveryErrorCode", ModemNvBridge.failureCode(recoveryFailure))
                            .put("message", "未能确认 " + label + " 原值恢复，已保留原值记录，请再次恢复")
                    }
                    return result
                }
            }
        } catch (failure: Exception) {
            return result.put("ok", false).put("error", detail(failure)).put("errorCode", ModemNvBridge.failureCode(failure))
        }
    }

    private fun requireDevice() {
        if (Process.myUid() != 0) throw IllegalStateException("NR NV 设置需要 Root")
        if (Build.DEVICE != "caiman" || !ModemNvBridge.verifiedBaseband(Build.getRadioVersion()))
            throw IllegalStateException("NR NV 设置仅适用于已验证版本的 Pixel 9 Pro 基带")
    }
    private fun readSnapshot(session: ModemNvBridge.Session, stack: Int, nsa: Boolean): Snapshot {
        if (nsa) {
            val enable = readItem(session, NrBandNv.NSA_ENABLE, 2, 1)
            val all = readItem(session, NrBandNv.NSA_MANUAL_LIST, NrBandNv.NSA_TOTAL_SIZE, 2)
            val start = NrBandNv.nsaIndex(stack, 0)
            return Snapshot(true, enable[stack], all.copyOfRange(start, start + NrBandNv.NSA_LIST_SIZE))
        }
        return Snapshot(false, readItem(session, NrBandNv.item(NrBandNv.MANUAL_COUNT, stack), 1, 2)[0],
            readItem(session, NrBandNv.item(NrBandNv.MANUAL_LIST, stack), NrBandNv.LIST_SIZE, 2))
    }
    private fun readSupported(session: ModemNvBridge.Session, stack: Int, nsa: Boolean): Snapshot {
        val countId = if (nsa) NrBandNv.NSA_DEFAULT_COUNT else NrBandNv.SUPPORTED_COUNT
        val listId = if (nsa) NrBandNv.NSA_DEFAULT_LIST else NrBandNv.SUPPORTED_LIST
        val supported = Snapshot(false, readItem(session, NrBandNv.item(countId, stack), 1, 2)[0],
            readItem(session, NrBandNv.item(listId, stack), NrBandNv.LIST_SIZE, 2))
        if (supported.bands().isEmpty()) throw IllegalStateException("NR 默认频段列表为空")
        return supported
    }
    private fun readItem(session: ModemNvBridge.Session, id: String, count: Int, width: Int): Array<String> {
        val reply = session.get(id)
        if (!reply.optBoolean("ok") || id != reply.optString("id"))
            throw IllegalStateException("读取 " + id + " 失败：" + reply.optString("status"))
        val entries = reply.getJSONArray("entries")
        if (entries.length() != count) throw IllegalStateException(id + " 的 index 数量不完整")
        val values = arrayOfNulls<String>(count)
        for (i in 0 until entries.length()) {
            val entry = entries.getJSONObject(i)
            val index = entry.getInt("index")
            if (index < 0 || index >= count || values[index] != null) throw IllegalStateException(id + " 的 index 不匹配")
            values[index] = LteBandNv.normalize(entry.getString("value"), width)
        }
        return Array(count) { values[it]!! }
    }
    private fun writeSnapshot(session: ModemNvBridge.Session, stack: Int, value: Snapshot, continueOnError: Boolean) {
        val controlId = if (value.nsa) NrBandNv.NSA_ENABLE else NrBandNv.item(NrBandNv.MANUAL_COUNT, stack)
        val listId = if (value.nsa) NrBandNv.NSA_MANUAL_LIST else NrBandNv.item(NrBandNv.MANUAL_LIST, stack)
        val size = value.list.size
        var failure: Exception? = null
        for (step in 0 until size + 2) {
            val control = step == 0 || step == size + 1
            val id = if (control) controlId else listId
            val index = if (control) { if (value.nsa) stack else 0 }
                else if (value.nsa) NrBandNv.nsaIndex(stack, step - 1) else step - 1
            val bytes = if (step == 0) { if (value.nsa) "00" else "00,00" }
                else if (control) value.control else value.list[step - 1]
            try {
                val reply = session.set(id, index, bytes)
                if (!reply.optBoolean("ok")) throw IllegalStateException("写入 " + id + "[" + index + "]：" + reply.optString("status"))
            } catch (error: Exception) {
                if (!continueOnError) throw error
                if (failure == null) failure = error
            }
        }
        if (failure != null) throw failure
    }
    private fun restoreSnapshot(session: ModemNvBridge.Session, stack: Int, original: Snapshot) {
        var writeFailure: Exception? = null
        try { writeSnapshot(session, stack, original, true) } catch (error: Exception) { writeFailure = error }
        val readback = try { readSnapshot(session, stack, original.nsa) }
            catch (readFailure: Exception) { throw writeFailure ?: readFailure }
        if (!readback.same(original)) throw IllegalStateException("NR 原值恢复读回不一致"
            + if (writeFailure == null) "" else "；" + detail(writeFailure))
    }
    private fun describeRecord(result: JSONObject, record: JSONObject?) {
        result.put("originalSaved", record != null).put("active", record != null && record.getBoolean("active"))
    }
    private fun describeCurrent(result: JSONObject, current: Snapshot, supported: Snapshot) {
        val manual = if (current.nsa) current.control == "01" else NrBandNv.uint16(current.control) > 0
        result.put("current", current.toJson()).put("supportedBands", ints(supported.bands()))
            .put("manualEnabled", manual).put("bands", ints(if (manual) current.bands() else supported.bands()))
            .put("known", true).put("selectionKnown", true).put("readComplete", true)
    }
    private fun clearCurrent(result: JSONObject) {
        result.remove("current")
        result.put("known", false).put("selectionKnown", false).put("readComplete", false)
            .put("manualEnabled", JSONObject.NULL).put("bands", JSONArray())
    }
    private fun backup(stack: Int, nsa: Boolean): File = File(STORE, "nr-" + (if (nsa) "nsa" else "sa") + "-band-original-" + stack + ".json")
    private fun readRecord(stack: Int, nsa: Boolean): JSONObject? {
        val file = backup(stack, nsa)
        if (!file.exists()) return null
        requirePrivateFile(file)
        val record = JSONObject(readFile(file))
        if (record.getInt("version") != 1 || Build.DEVICE != record.getString("device")
            || !ModemNvBridge.verifiedBaseband(record.getString("baseband"))
            || (if (nsa) "nr-nsa" else "nr-sa") != record.getString("technology") || record.getInt("stack") != stack)
            throw IllegalStateException("NR 原值记录不属于当前设备、基带版本、类型及槽位")
        record.getBoolean("active")
        Snapshot.fromJson(record.getJSONObject("original"), nsa)
        Snapshot.fromJson(record.getJSONObject("desired"), nsa)
        return record
    }
    private fun markRestored(stack: Int, nsa: Boolean, record: JSONObject) {
        record.put("active", false).put("restoredAt", System.currentTimeMillis())
        saveRecord(stack, nsa, record)
    }
    private fun saveRecord(stack: Int, nsa: Boolean, record: JSONObject) {
        val file = backup(stack, nsa)
        val temporary = File(file.path + ".tmp")
        val fd = Os.open(temporary.path, OsConstants.O_WRONLY or OsConstants.O_CREAT or OsConstants.O_TRUNC or OsConstants.O_CLOEXEC, 384)
        FileOutputStream(fd).use { output ->
            Os.fchmod(fd, 384)
            Os.fchown(fd, 0, 0)
            output.write(record.toString().toByteArray(StandardCharsets.UTF_8))
            output.flush()
            output.fd.sync()
        }
        Os.rename(temporary.path, file.path)
        val directory = Os.open(STORE, OsConstants.O_RDONLY, 0)
        try { Os.fsync(directory) } finally { Os.close(directory) }
        requirePrivateFile(file)
        if (record.toString() != readFile(file)) throw IllegalStateException("NR 原值记录保存后校验失败，未继续写入")
    }
    private fun readFile(file: File): String = FileInputStream(file).use { input ->
        val output = java.io.ByteArrayOutputStream()
        val bytes = ByteArray(1024)
        while (true) {
            val count = input.read(bytes)
            if (count == -1) break
            output.write(bytes, 0, count)
        }
        String(output.toByteArray(), StandardCharsets.UTF_8)
    }
    private fun requirePrivateFile(file: File) {
        val stat = Os.stat(file.path)
        if (stat.st_uid != 0 || stat.st_gid != 0 || (stat.st_mode and 511) != 384)
            throw IllegalStateException("NR 原值记录必须是 root:root 0600")
    }
    private fun detail(failure: Exception): String = failure.message ?: failure.javaClass.simpleName
    private fun ints(values: IntArray): JSONArray {
        val result = JSONArray()
        for (value in values) result.put(value)
        return result
    }
    private fun strings(values: Array<String>): JSONArray {
        val result = JSONArray()
        for (value in values) result.put(value)
        return result
    }
    private class Snapshot(val nsa: Boolean, control: String, list: Array<String>) {
        val control = LteBandNv.normalize(control, if (nsa) 1 else 2)
        val list = NrBandNv.normalizeList(list, if (nsa) NrBandNv.NSA_LIST_SIZE else NrBandNv.LIST_SIZE)
        init { bands() }
        fun bands(): IntArray = if (nsa) NrBandNv.nsaBands(control, list) else NrBandNv.bands(control, list)
        fun same(other: Snapshot): Boolean = nsa == other.nsa && control == other.control && list.contentEquals(other.list)
        fun toJson(): JSONObject = JSONObject().put(if (nsa) "enable" else "count", control).put("list", strings(list))
        companion object {
            fun fromJson(value: JSONObject, nsa: Boolean): Snapshot {
                val values = value.getJSONArray("list")
                val size = if (nsa) NrBandNv.NSA_LIST_SIZE else NrBandNv.LIST_SIZE
                if (values.length() != size) throw IllegalArgumentException("原值 NR 列表不完整")
                return Snapshot(nsa, value.getString(if (nsa) "enable" else "count"), Array(size) { values.getString(it) })
            }
        }
    }
}
