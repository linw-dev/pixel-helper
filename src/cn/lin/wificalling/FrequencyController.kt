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

/** Frequency NV transactions, independent of band-selection backups and radio apply. */
object FrequencyController {
    private const val STORE = "/data/adb/pixel-helper"

    @JvmStatic @Throws(Exception::class) fun status(technology: String, stack: Int): JSONObject = run("status", technology, stack, "")
    @JvmStatic @Throws(Exception::class) fun set(technology: String, stack: Int, channels: String, viewed: JSONObject): JSONObject =
        run("set", technology, stack, channels, viewed)
    @JvmStatic @Throws(Exception::class) fun restore(technology: String, stack: Int): JSONObject = run("restore", technology, stack, "")
    @JvmStatic @Throws(Exception::class) fun confirmRestore(technology: String, stack: Int): JSONObject = run("confirm-restore", technology, stack, "")

    private fun run(action: String, technology: String, stack: Int, channelText: String, viewed: JSONObject? = null): JSONObject {
        val nr = technology == "nr"
        val label = if (nr) "NR SSB" else "LTE"
        val result = JSONObject().put("ok", false).put("known", false).put("readComplete", false)
            .put("verified", false).put("active", false).put("originalSaved", false).put("restored", false)
            .put("restorePendingReload", false)
            .put("channels", JSONArray()).put("scope", "baseband-stack").put("stack", stack)
            .put("technology", technology + "-frequency").put("action", action)
            .put("device", Build.DEVICE).put("baseband", Build.getRadioVersion())
        try {
            FrequencyNv.requireTechnology(technology)
            FrequencyNv.requireStack(stack)
            requireDevice()
            val setting = action == "set"
            val confirming = action == "confirm-restore"
            val requested = if (setting) FrequencyNv.parseChannels(technology, Build.SKU, channelText) else null
            ModemBandController.StoreLock().use {
                var record = readRecord(technology, stack)
                describeRecord(result, record)
                if (action == "restore" && record == null)
                    throw IllegalStateException("没有此基带槽位的 " + label + " 频点原值记录，无法恢复")
                val pending = record != null && record.optBoolean("restorePendingReload")
                if (setting && pending)
                    throw IllegalStateException(label + " 频点原值尚待重载确认，请先重载基带或恢复原值再调整。")
                if (confirming && !pending)
                    throw IllegalStateException("没有等待重载确认的 " + label + " 频点恢复记录")
                var original: Snapshot? = null
                var mutationStarted = false
                try {
                    ModemNvBridge.openSession(setting || action == "restore").use { session ->
                        var current: Snapshot? = null
                        // Recovery uses saved values even when a preliminary GET would fail.
                        if (action != "restore" || !record!!.getBoolean("active")) {
                            current = readSnapshot(session, stack, nr)
                            describeCurrent(result, current)
                            if (nr && action != "restore" && !confirming) result.put("related", readNrRelated(session, stack))
                        }
                        if (action == "status") {
                            val matches = record != null && current!!.same(Snapshot.fromJson(
                                record.getJSONObject(if (record.getBoolean("active") && !pending) "desired" else "original"), nr))
                            return result.put("ok", true).put("verified", matches)
                        }
                        if (confirming) {
                            original = Snapshot.fromJson(record!!.getJSONObject("original"), nr)
                            if (!current!!.same(original!!))
                                throw IllegalStateException("重载后 " + label + " 频点原值读回不一致，已保留待恢复记录，请再次恢复原值。")
                            markRestored(technology, stack, record)
                            describeRecord(result, record)
                            return result.put("ok", true).put("verified", true).put("restored", true)
                                .put("message", label + " 频点原值在重载后读回一致，恢复已确认")
                        }
                        if (setting) {
                            if (!current!!.same(Snapshot.fromJson(requireNotNull(viewed), nr)))
                                throw IllegalStateException("$label 频点已变化，未写入。请刷新后重新核对。")
                            val updating = record != null && record.getBoolean("active")
                            if (updating && !current!!.same(Snapshot.fromJson(record!!.getJSONObject("desired"), nr)))
                                throw IllegalStateException("当前 " + label + " 频点设置与上次写入不一致，请先恢复原值再调整。")
                            if (nr) {
                                val related = result.getJSONObject("related")
                                if (related.getString("scs") != "FF" || related.getString("pci") != "FF,FF,FF,FF"
                                    || related.getString("skipScell") != "00")
                                    throw IllegalStateException("此槽位已有其他 NR 锁定设置，请先在原工具恢复后再设置 SSB 频点")
                            } else {
                                // PCI is global on this firmware; frequency-only changes must not inherit a cell lock.
                                val pci = readItem(session, FrequencyNv.LTE_PCI, 1, 2)[0]
                                if (pci != "FF,FF")
                                    throw IllegalStateException("当前已有全局 LTE PCI 限制，请先在原工具恢复后再设置频点")
                            }
                            original = if (updating) Snapshot.fromJson(record!!.getJSONObject("original"), nr) else current!!
                            val desired = if (nr) Snapshot(true, null, arrayOf(FrequencyNv.uint32(requested!![0].toLong())))
                                else Snapshot(false, "01", FrequencyNv.list(requested!!))
                            if (!updating) {
                                record = JSONObject().put("version", 1).put("device", Build.DEVICE)
                                    .put("baseband", Build.getRadioVersion()).put("technology", technology + "-frequency")
                                    .put("stack", stack).put("active", true).put("savedAt", System.currentTimeMillis())
                                    .put("original", original!!.toJson())
                            }
                            record!!.put("desired", desired.toJson())
                            saveRecord(technology, stack, record)
                            describeRecord(result, record)
                            mutationStarted = true
                            clearCurrent(result)
                            writeSnapshot(session, stack, desired, false)
                            current = readSnapshot(session, stack, nr)
                            if (!current.same(desired)) throw IllegalStateException(label + " 频点 NV 读回与请求不一致")
                            describeCurrent(result, current)
                            return result.put("ok", true).put("verified", true).put("active", true)
                                .put("message", label + " 频点 NV 已写入并读回一致；实际选频效果仍需观察")
                        }
                        original = Snapshot.fromJson(record!!.getJSONObject("original"), nr)
                        if (!record.getBoolean("active")) {
                            return result.put("ok", true).put("verified", current!!.same(original!!))
                                .put("message", "没有待恢复的本 App " + label + " 频点设置，未写入旧原值")
                        }
                        mutationStarted = true
                        clearCurrent(result)
                        restoreSnapshot(session, stack, original!!)
                        markRestorePending(technology, stack, record)
                        describeRecord(result, record)
                        describeCurrent(result, original!!)
                        return result.put("ok", true).put("verified", true).put("restored", true)
                            .put("message", label + " 频点原值已写回并读回一致，等待重载基带后确认")
                    }
                } catch (failure: Exception) {
                    result.put("ok", false).put("error", detail(failure)).put("errorCode", ModemNvBridge.failureCode(failure))
                    if (!mutationStarted) return result
                    try {
                        ModemNvBridge.openSession(true).use { recovery ->
                            restoreSnapshot(recovery, stack, original!!)
                            markRestorePending(technology, stack, record!!)
                            describeRecord(result, record)
                            describeCurrent(result, original!!)
                            result.put("restored", true).put("verified", true)
                                .put("message", "本次操作失败，" + label + " 频点原值已写回并读回一致，等待重载基带后确认")
                        }
                    } catch (recoveryFailure: Exception) {
                        clearCurrent(result)
                        result.put("restored", false).put("verified", false).put("active", true)
                            .put("recoveryError", detail(recoveryFailure))
                            .put("recoveryErrorCode", ModemNvBridge.failureCode(recoveryFailure))
                            .put("message", "未能确认 " + label + " 频点原值恢复，已保留原值记录，请再次恢复")
                    }
                    return result
                }
            }
        } catch (failure: Exception) {
            return result.put("ok", false).put("error", detail(failure)).put("errorCode", ModemNvBridge.failureCode(failure))
        }
    }

    private fun requireDevice() {
        if (Process.myUid() != 0) throw IllegalStateException("频点 NV 设置需要 Root")
        if (Build.DEVICE != "caiman" || !ModemNvBridge.verifiedBaseband(Build.getRadioVersion()))
            throw IllegalStateException("频点 NV 设置仅适用于已验证版本的 Pixel 9 Pro 基带")
    }
    private fun readSnapshot(session: ModemNvBridge.Session, stack: Int, nr: Boolean): Snapshot {
        if (nr) return Snapshot(true, null, readItem(session, FrequencyNv.item(FrequencyNv.NR_ARFCN, stack), 1, 4))
        return Snapshot(false, readItem(session, FrequencyNv.item(FrequencyNv.LTE_ENABLE, stack), 1, 1)[0],
            readItem(session, FrequencyNv.item(FrequencyNv.LTE_LIST, stack), FrequencyNv.LTE_LIST_SIZE, 4))
    }
    private fun readNrRelated(session: ModemNvBridge.Session, stack: Int): JSONObject =
        JSONObject().put("scs", readItem(session, FrequencyNv.item(FrequencyNv.NR_SCS, stack), 1, 1)[0])
            .put("pci", readItem(session, FrequencyNv.item(FrequencyNv.NR_PCI, stack), 1, 4)[0])
            .put("skipScell", readItem(session, FrequencyNv.item(FrequencyNv.NR_SKIP, stack), 1, 1)[0])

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
        if (value.nr) {
            val reply = session.set(FrequencyNv.item(FrequencyNv.NR_ARFCN, stack), 0, value.list[0])
            if (!reply.optBoolean("ok")) throw IllegalStateException("写入 NR SSB 频点：" + reply.optString("status"))
            return
        }
        val enableId = FrequencyNv.item(FrequencyNv.LTE_ENABLE, stack)
        val listId = FrequencyNv.item(FrequencyNv.LTE_LIST, stack)
        var failure: Exception? = null
        for (step in 0 until FrequencyNv.LTE_LIST_SIZE + 2) {
            val control = step == 0 || step == FrequencyNv.LTE_LIST_SIZE + 1
            val id = if (control) enableId else listId
            val index = if (control) 0 else step - 1
            val bytes = if (step == 0) "00" else if (control) value.enable!! else value.list[index]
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
        val readback = try { readSnapshot(session, stack, original.nr) }
            catch (readFailure: Exception) { throw writeFailure ?: readFailure }
        if (!readback.same(original)) throw IllegalStateException("频点原值恢复读回不一致"
            + if (writeFailure == null) "" else "；" + detail(writeFailure))
    }
    private fun describeRecord(result: JSONObject, record: JSONObject?) {
        result.put("originalSaved", record != null).put("active", record != null && record.getBoolean("active"))
            .put("restorePendingReload", record != null && record.optBoolean("restorePendingReload"))
    }
    private fun describeCurrent(result: JSONObject, current: Snapshot) {
        val channels = current.channels()
        result.put("current", current.toJson()).put("manualEnabled", if (current.nr) channels.isNotEmpty() else current.enable == "01")
            .put("channels", ints(channels)).put("known", true).put("readComplete", true)
    }
    private fun clearCurrent(result: JSONObject) {
        result.remove("current")
        result.put("known", false).put("readComplete", false).put("manualEnabled", JSONObject.NULL).put("channels", JSONArray())
    }
    private fun backup(technology: String, stack: Int): File = File(STORE, "frequency-" + technology + "-original-" + stack + ".json")
    private fun readRecord(technology: String, stack: Int): JSONObject? {
        val file = backup(technology, stack)
        if (!file.exists()) return null
        requirePrivateFile(file)
        val record = JSONObject(readFile(file))
        if (record.getInt("version") != 1 || Build.DEVICE != record.getString("device")
            || !ModemNvBridge.verifiedBaseband(record.getString("baseband"))
            || technology + "-frequency" != record.getString("technology") || record.getInt("stack") != stack)
            throw IllegalStateException("频点原值记录不属于当前设备、基带版本及槽位")
        record.getBoolean("active")
        Snapshot.fromJson(record.getJSONObject("original"), technology == "nr")
        Snapshot.fromJson(record.getJSONObject("desired"), technology == "nr")
        return record
    }
    private fun markRestorePending(technology: String, stack: Int, record: JSONObject) {
        record.put("active", true).put("restorePendingReload", true)
        record.remove("restoredAt")
        saveRecord(technology, stack, record)
    }
    private fun markRestored(technology: String, stack: Int, record: JSONObject) {
        record.put("active", false).put("restorePendingReload", false).put("restoredAt", System.currentTimeMillis())
        saveRecord(technology, stack, record)
    }
    private fun saveRecord(technology: String, stack: Int, record: JSONObject) {
        val file = backup(technology, stack)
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
        if (record.toString() != readFile(file)) throw IllegalStateException("频点原值记录保存后校验失败，未继续写入")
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
            throw IllegalStateException("频点原值记录必须是 root:root 0600")
    }
    private fun detail(failure: Exception): String = failure.message ?: failure.javaClass.simpleName
    private fun ints(values: IntArray): JSONArray {
        val result = JSONArray()
        for (value in values) result.put(value)
        return result
    }
    private class Snapshot(val nr: Boolean, enable: String?, list: Array<String>) {
        val enable: String?
        val list: Array<String>
        init {
            if (nr) {
                if (list.size != 1) throw IllegalArgumentException("NR SSB 频点原值必须为单项")
                this.enable = null
                this.list = arrayOf(LteBandNv.normalize(list[0], 4))
            } else {
                this.enable = LteBandNv.normalize(enable!!, 1)
                this.list = FrequencyNv.normalizeList(list)
            }
            channels()
        }
        fun channels(): IntArray = if (nr) FrequencyNv.nrChannels(list[0]) else FrequencyNv.channels(enable!!, list)
        fun same(other: Snapshot): Boolean = nr == other.nr && (nr || enable == other.enable) && list.contentEquals(other.list)
        fun toJson(): JSONObject {
            if (nr) return JSONObject().put("arfcn", list[0])
            val values = JSONArray()
            for (value in list) values.put(value)
            return JSONObject().put("enable", enable).put("list", values)
        }
        companion object {
            fun fromJson(value: JSONObject, nr: Boolean): Snapshot {
                if (nr) return Snapshot(true, null, arrayOf(value.getString("arfcn")))
                val values = value.getJSONArray("list")
                if (values.length() != FrequencyNv.LTE_LIST_SIZE) throw IllegalArgumentException("原值 LTE 频点列表不完整")
                return Snapshot(false, value.getString("enable"), Array(FrequencyNv.LTE_LIST_SIZE) { values.getString(it) })
            }
        }
    }
}
