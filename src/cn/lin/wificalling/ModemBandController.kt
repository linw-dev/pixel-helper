package cn.lin.wificalling

import android.os.Build
import android.os.Process
import android.system.Os
import android.system.OsConstants
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileDescriptor
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.channels.FileLock
import java.nio.charset.StandardCharsets

/** Device-wide LTE band NV transaction. No claim of per-SIM or serving-cell locking. */
object ModemBandController {
    private const val STORE = "/data/adb/pixel-helper"
    private val BACKUP = File(STORE, "lte-band-original.json")
    private const val ENABLE = "!SAEL3.Manual.Band.Select Enb/ Dis"
    private const val MODE = "NASU.SIPC.NetworkMode.ManualMode"
    private const val BITMAP = "!SAEL3.Manual.Enabled.RFBands.BitMap"

    @JvmStatic @Throws(Exception::class) fun status(): JSONObject = run("status", "")
    @JvmStatic @Throws(Exception::class) fun setBands(bands: String, viewed: JSONObject): JSONObject = run("set", bands, viewed)
    @JvmStatic @Throws(Exception::class) fun excludeBands(bands: String): JSONObject = run("exclude", bands)
    @JvmStatic @Throws(Exception::class) fun restore(): JSONObject = run("restore", "")

    private fun run(action: String, bandText: String, viewed: JSONObject? = null): JSONObject {
        val result = JSONObject().put("ok", false).put("verified", false)
            .put("active", false).put("bands", JSONArray()).put("originalSaved", false)
            .put("restored", false).put("scope", "device").put("device", Build.DEVICE)
            .put("baseband", Build.getRadioVersion()).put("action", action)
        try {
            requireDevice()
            val excluding = action == "exclude"
            val setting = action == "set" || excluding
            val excluded = if (excluding) LteBandNv.parseExcludedBands(Build.SKU, bandText) else null
            val requested = if (excluding) LteBandNv.allowedAfterExclusion(Build.SKU, bandText)
                else if (setting) LteBandNv.parseAllowedBands(Build.SKU, bandText) else null
            StoreLock().use {
                var record = readRecord()
                describeRecord(result, record)
                if (excluding && record != null && record.getBoolean("active"))
                    throw IllegalStateException("已有待恢复的原值记录，请先恢复原值再设置频段")
                if (action == "restore" && record == null) throw IllegalStateException("没有本机的原值记录，无法恢复")
                var original: Snapshot? = null
                var mutationStarted = false
                try {
                    ModemNvBridge.openSession(action != "status").use { session ->
                        var current: Snapshot? = null
                        // Recovery uses saved originals directly even after a partial earlier write.
                        if (action != "restore" || !record!!.getBoolean("active")) {
                            current = readSnapshot(session)
                            describeCurrent(result, current)
                        }
                        if (action == "status") {
                            val matches = record != null && current!!.same(Snapshot.fromJson(
                                record.getJSONObject(if (record.getBoolean("active")) "desired" else "original")))
                            return result.put("ok", true).put("verified", matches).put("readComplete", true)
                        }
                        if (setting) {
                            if (!excluding && !current!!.same(Snapshot.fromJson(requireNotNull(viewed))))
                                throw IllegalStateException("LTE 频段或网络模式已变化，未写入。请刷新后重新核对。")
                            if (excluding && current!!.enable != "00")
                                throw IllegalStateException("当前已有手动 LTE 频段限制，请先解除既有限制再排除频段。")
                            val updating = record != null && record.getBoolean("active")
                            if (updating && !current!!.same(Snapshot.fromJson(record!!.getJSONObject("desired"))))
                                throw IllegalStateException("当前基带设置与上次写入不一致，请先恢复原值再调整频段。")
                            original = if (updating) Snapshot.fromJson(record!!.getJSONObject("original")) else current!!
                            val desired = Snapshot("01", "0D", LteBandNv.bitmap(requested!!))
                            if (!updating) {
                                record = JSONObject().put("version", 1).put("device", Build.DEVICE)
                                    .put("baseband", Build.getRadioVersion()).put("active", true)
                                    .put("savedAt", System.currentTimeMillis()).put("original", original!!.toJson())
                            }
                            record!!.put("desired", desired.toJson())
                            if (excluding) record.put("selectionMode", "exclude")
                                .put("excludedBands", ints(excluded!!)).put("bandProfile", LteBandNv.EXCLUSION_PROFILE)
                            else {
                                record.put("selectionMode", "allow")
                                record.remove("excludedBands"); record.remove("bandProfile")
                            }
                            saveRecord(record)
                            describeRecord(result, record)
                            mutationStarted = true
                            writeSnapshot(session, desired, false)
                            current = readSnapshot(session)
                            if (!current.same(desired)) throw IllegalStateException("NV 读回与请求频段不一致")
                            describeCurrent(result, current)
                            return result.put("ok", true).put("verified", true).put("active", true)
                                .put("message", "NV 已写入并读回一致；实际选频效果需观察，可能影响双卡")
                        }
                        original = Snapshot.fromJson(record!!.getJSONObject("original"))
                        if (!record.getBoolean("active")) {
                            val unchanged = current!!.same(original!!)
                            return result.put("ok", true).put("verified", unchanged).put("restored", false)
                                .put("message", "没有待恢复的本 App 设置，未写入旧原值")
                        }
                        mutationStarted = true
                        restoreSnapshot(session, original!!)
                        markRestored(record)
                        describeRecord(result, record)
                        describeCurrent(result, original!!)
                        return result.put("ok", true).put("verified", true).put("active", false)
                            .put("restored", true).put("message", "所有原值已恢复并读回一致")
                    }
                } catch (failure: Exception) {
                    result.put("ok", false).put("error", detail(failure)).put("errorCode", ModemNvBridge.failureCode(failure))
                    if (!mutationStarted) return result
                    // Close a failed/partial response session before restoring the full original state.
                    try {
                        ModemNvBridge.openSession(true).use { recovery ->
                            restoreSnapshot(recovery, original!!)
                            markRestored(record!!)
                            describeRecord(result, record)
                            describeCurrent(result, original!!)
                            result.put("restored", true).put("verified", true).put("active", false)
                                .put("message", "本次操作失败，所有原值已恢复并读回一致")
                        }
                    } catch (recoveryFailure: Exception) {
                        result.put("restored", false).put("verified", false).put("active", true)
                            .put("recoveryError", detail(recoveryFailure))
                            .put("recoveryErrorCode", ModemNvBridge.failureCode(recoveryFailure))
                            .put("message", "未能确认原值恢复，已保留原值记录，请再次恢复")
                    }
                    return result
                }
            }
        } catch (failure: Exception) {
            return result.put("ok", false).put("error", detail(failure)).put("errorCode", ModemNvBridge.failureCode(failure))
        }
    }

    private fun requireDevice() {
        if (Process.myUid() != 0) throw IllegalStateException("LTE NV 设置需要 Root")
        if (Build.DEVICE != "caiman" || !ModemNvBridge.verifiedBaseband(Build.getRadioVersion()))
            throw IllegalStateException("LTE NV 设置仅适用于已验证版本的 Pixel 9 Pro 基带")
    }

    private fun readSnapshot(session: ModemNvBridge.Session): Snapshot {
        val enable = readItem(session, ENABLE, 1, 1)
        val mode = readItem(session, MODE, 1, 1)
        val bitmap = readItem(session, BITMAP, 4, 8)
        return Snapshot(enable[0], mode[0], bitmap)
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

    private fun writeSnapshot(session: ModemNvBridge.Session, value: Snapshot, continueOnError: Boolean) {
        var failure: Exception? = null
        val ids = arrayOf(ENABLE, BITMAP, BITMAP, BITMAP, BITMAP, MODE, ENABLE)
        val indices = intArrayOf(0, 0, 1, 2, 3, 0, 0)
        val values = arrayOf("00", value.bitmap[0], value.bitmap[1], value.bitmap[2], value.bitmap[3], value.mode, value.enable)
        for (i in ids.indices) {
            try {
                val reply = session.set(ids[i], indices[i], values[i])
                if (!reply.optBoolean("ok")) throw IllegalStateException("写入 " + ids[i] + "[" + indices[i] + "]：" + reply.optString("status"))
            } catch (error: Exception) {
                if (!continueOnError) throw error
                if (failure == null) failure = error
            }
        }
        if (failure != null) throw failure
    }

    private fun restoreSnapshot(session: ModemNvBridge.Session, original: Snapshot) {
        var writeFailure: Exception? = null
        try { writeSnapshot(session, original, true) } catch (error: Exception) { writeFailure = error }
        // A lost SET acknowledgement may still apply. Only a complete matching GET proves recovery.
        val readback = try { readSnapshot(session) } catch (readFailure: Exception) { throw writeFailure ?: readFailure }
        if (!readback.same(original)) throw IllegalStateException("原值恢复读回不一致"
            + if (writeFailure == null) "" else "；" + detail(writeFailure))
    }

    private fun markRestored(record: JSONObject) {
        record.put("active", false).put("restoredAt", System.currentTimeMillis())
        saveRecord(record)
    }
    private fun describeRecord(result: JSONObject, record: JSONObject?) {
        val active = record != null && record.getBoolean("active")
        result.put("originalSaved", record != null).put("active", active)
        if (active) result.put("selectionMode", record!!.optString("selectionMode", "allow")) else result.remove("selectionMode")
        if (active && record!!.optString("selectionMode") == "exclude") {
            result.put("excludedBands", record.getJSONArray("excludedBands")).put("bandProfile", record.getString("bandProfile"))
        } else {
            result.remove("excludedBands"); result.remove("bandProfile")
        }
    }
    private fun describeCurrent(result: JSONObject, current: Snapshot) {
        result.put("manualEnabled", current.enable == "01").put("mode", current.mode)
            .put("bands", ints(if (current.enable == "01") LteBandNv.bands(current.bitmap) else intArrayOf()))
            .put("current", current.toJson())
    }
    private fun ints(values: IntArray): JSONArray {
        val result = JSONArray()
        for (value in values) result.put(value)
        return result
    }
    private fun readRecord(): JSONObject? {
        if (!BACKUP.exists()) return null
        requirePrivateFile(BACKUP)
        val record = JSONObject(readFile(BACKUP))
        if (record.getInt("version") != 1 || Build.DEVICE != record.getString("device")
            || !ModemNvBridge.verifiedBaseband(record.getString("baseband")))
            throw IllegalStateException("原值记录不属于当前设备及基带版本")
        record.getBoolean("active")
        Snapshot.fromJson(record.getJSONObject("original"))
        Snapshot.fromJson(record.getJSONObject("desired"))
        return record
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
    private fun saveRecord(record: JSONObject) {
        val temporary = File(STORE, "lte-band-original.json.tmp")
        val fd = Os.open(temporary.path, OsConstants.O_WRONLY or OsConstants.O_CREAT or OsConstants.O_TRUNC or OsConstants.O_CLOEXEC, 384)
        FileOutputStream(fd).use { output ->
            Os.fchmod(fd, 384)
            Os.fchown(fd, 0, 0)
            output.write(record.toString().toByteArray(StandardCharsets.UTF_8))
            output.flush()
            output.fd.sync()
        }
        Os.rename(temporary.path, BACKUP.path)
        val directory = Os.open(STORE, OsConstants.O_RDONLY, 0)
        try { Os.fsync(directory) } finally { Os.close(directory) }
        requirePrivateFile(BACKUP)
        if (record.toString() != readFile(BACKUP)) throw IllegalStateException("原值记录保存后校验失败，未继续写入")
    }
    private fun requirePrivateFile(file: File) {
        val stat = Os.stat(file.path)
        if (stat.st_uid != 0 || stat.st_gid != 0 || (stat.st_mode and 511) != 384)
            throw IllegalStateException("原值记录必须是 root:root 0600")
    }
    private fun detail(failure: Exception): String = failure.message ?: failure.javaClass.simpleName

    class StoreLock @Throws(Exception::class) constructor() : AutoCloseable {
        @JvmField val file: RandomAccessFile
        @JvmField val lock: FileLock
        init {
            val directory = File(STORE)
            if (!directory.isDirectory && !directory.mkdirs()) throw IllegalStateException("无法创建原值记录目录")
            Os.chown(STORE, 0, 0)
            Os.chmod(STORE, 448)
            val lockFile = File(STORE, "lte-band.lock")
            file = RandomAccessFile(lockFile, "rw")
            Os.chown(lockFile.path, 0, 0)
            Os.chmod(lockFile.path, 384)
            val acquired = try { file.channel.tryLock() } catch (error: Exception) { file.close(); throw error }
            if (acquired == null) {
                file.close()
                throw IllegalStateException("另一个频段操作正在进行")
            }
            lock = acquired
        }
        @Throws(Exception::class) override fun close() {
            try { lock.release() } finally { file.close() }
        }
    }

    private class Snapshot(enable: String, mode: String, bitmap: Array<String>) {
        val enable = LteBandNv.normalize(enable, 1)
        val mode = LteBandNv.normalize(mode, 1)
        val bitmap: Array<String>
        init {
            if (bitmap.size != 4) throw IllegalArgumentException("LTE 位图必须包含 index 0–3")
            this.bitmap = Array(4) { LteBandNv.normalize(bitmap[it], 8) }
        }
        fun same(other: Snapshot): Boolean = enable == other.enable && mode == other.mode && bitmap.contentEquals(other.bitmap)
        fun toJson(): JSONObject {
            val chunks = JSONArray()
            for (value in bitmap) chunks.put(value)
            return JSONObject().put("enable", enable).put("mode", mode).put("bitmap", chunks)
        }
        companion object {
            fun fromJson(value: JSONObject): Snapshot {
                val chunks = value.getJSONArray("bitmap")
                if (chunks.length() != 4) throw IllegalArgumentException("原值 LTE 位图不完整")
                return Snapshot(value.getString("enable"), value.getString("mode"), Array(4) { chunks.getString(it) })
            }
        }
    }
}
