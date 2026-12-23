package cn.lin.wificalling

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/** Records Android scan restrictions before writing; it never writes modem NV. */
class RadioHistory(private val preferences: SharedPreferences, private val bridge: ConfigHistory.Bridge) {
    constructor(context: Context, root: RootRunner) : this(
        context.getSharedPreferences("radio-history", Context.MODE_PRIVATE),
        ConfigHistory.Bridge { args -> root.bridge(*args) })

    @Synchronized @Throws(Exception::class)
    fun apply(subId: Int, draft: Array<String>): JSONObject = change(subId, draft)

    @Synchronized @Throws(Exception::class)
    fun reset(subId: Int): JSONObject = change(subId, null)

    /** A null draft is the explicit reset action. A normal draft must never imply reset. */
    @Synchronized @Throws(Exception::class)
    fun applyChecked(viewed: JSONObject, displayed: JSONArray, draft: Array<String>?): JSONObject =
        change(integer(viewed, "subId"), draft, viewed, displayed)

    private fun change(subId: Int, draft: Array<String>?, viewed: JSONObject? = null, displayed: JSONArray? = null): JSONObject {
        if (draft != null && draft.size != 4) throw Exception("扫描范围参数不完整。")
        val desired = if (draft != null) selection(draft) else JSONArray()
        val sim = subscription(call("snapshot"), subId)
        if (viewed != null && identity(viewed) != identity(sim))
            throw Exception("SIM 槽位或运营商已变化，请刷新后重新选择。")
        val current = read(subId)
        if (displayed != null && !same(displayed, current))
            throw Exception("扫描范围已在其他地方变化。请刷新并重新核对，尚未写入。")
        val records = load()
        val id = identity(sim)
        var record = records.optJSONObject(id)
        if (record == null || !record.getBoolean("active")) record = newRecord(sim, current)
        else if (draft != null) requireUnchanged(record, current)
        // An explicit reset can clear an external restriction the user just reviewed.
        checkNoCall()
        record.put("desired", desired).put("before", current).put("active", true)
            .put("stage", if (draft == null) "resetting" else "pending")
        records.put(id, record)
        save(records)
        return if (draft == null) write(records, record, arrayOf("reset-radio", subId.toString()), "reset")
            else write(records, record, arrayOf("set-radio", subId.toString(), *draft), "applied")
    }

    @Synchronized
    @Throws(Exception::class)
    fun history(): List<Record> {
        val records = load()
        val result = ArrayList<Record>()
        val keys = records.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            result.add(Record(key, records.getJSONObject(key)))
        }
        result.sortWith { a, b -> b.savedAt.compareTo(a.savedAt) }
        return result
    }

    @Synchronized
    @Throws(Exception::class)
    fun restore(selected: Record): JSONObject = restore(selected, null)

    /** Prepare immediately before a controlled modem reload/reconnect, under the operation lock. */
    @Synchronized
    @Throws(Exception::class)
    fun prepareRestore(selected: Record): PreparedRestore {
        val records = load()
        val record = restoreRecord(records, selected)
        matchingSubscription(call("snapshot"), record)
        requireUnchanged(record, read(record.getInt("subId")))
        args(record.getInt("subId"), record.getJSONArray("original"))
        return PreparedRestore(this, selected, record.toString())
    }

    /** Only use after the caller confirms its prepared modem reload/reconnect succeeded. */
    @Synchronized
    @Throws(Exception::class)
    fun restorePrepared(prepared: PreparedRestore): JSONObject {
        if (prepared.owner !== this || prepared.consumed)
            throw Exception("扫描范围恢复准备已失效，请重新检查记录。")
        prepared.consumed = true
        return restore(prepared.selected, prepared.recordJson)
    }

    private fun restore(selected: Record, preparedRecord: String?): JSONObject {
        val records = load()
        val record = restoreRecord(records, selected)
        if (preparedRecord != null && record.toString() != preparedRecord)
            throw Exception("准备后扫描范围记录已变化，未继续恢复。")
        matchingSubscription(call("snapshot"), record)
        val current = read(record.getInt("subId"))
        if (preparedRecord == null || current.length() != 0) requireUnchanged(record, current)
        val args = args(record.getInt("subId"), record.getJSONArray("original"))
        checkNoCall()
        record.put("before", current).put("stage", "restoring")
        save(records)
        return write(records, record, args, "restored")
    }

    class PreparedRestore internal constructor(
        internal val owner: RadioHistory, internal val selected: Record, internal val recordJson: String
    ) {
        internal var consumed = false
    }

    @Synchronized
    @Throws(Exception::class)
    fun reapply(): JSONObject {
        val records = load()
        val failures = JSONArray()
        var succeeded = 0
        val keys = records.keys()
        while (keys.hasNext()) {
            val id = keys.next()
            val record = records.getJSONObject(id)
            if (!record.getBoolean("active")) continue
            try {
                if (record.getString("stage") != "applied")
                    throw Exception("上次写入或恢复未确认，未自动重放。")
                matchingSubscription(call("snapshot"), record)
                val current = read(record.getInt("subId"))
                // Android can clear system-selection channels during a reboot.
                if (current.length() != 0) requireUnchanged(record, current)
                val args = args(record.getInt("subId"), record.getJSONArray("desired"))
                checkNoCall()
                record.put("before", current).put("stage", "pending")
                save(records)
                val result = write(records, record, args, "applied")
                if (result.optBoolean("verified")) succeeded++
                else throw Exception(result.optString("message", "基带未确认扫描范围。"))
            } catch (failure: Exception) {
                failures.put("SIM ${record.getInt("slot") + 1} · ${record.getString("operator")}：${failure.message}")
            }
        }
        return JSONObject().put("succeeded", succeeded).put("failures", failures)
    }

    private fun write(records: JSONObject, record: JSONObject, args: Array<String>, completed: String): JSONObject {
        try {
            val result = call(*args)
            val verified = result.optBoolean("verified") && !result.has("readError")
            result.put("verified", verified)
            record.put("stage", if (verified) completed else "unconfirmed")
                .put("active", !verified || completed == "applied")
            if (verified) record.remove("before")
            save(records)
            return result
        } catch (failure: Exception) {
            record.put("stage", "unconfirmed").put("active", true)
            try { save(records) } catch (ignored: Exception) { /* The pending record is already committed. */ }
            throw Exception("扫描范围操作未确认，原值记录已保留：" + failure.message, failure)
        }
    }

    private fun call(vararg args: String): JSONObject {
        val result = bridge.call(*args)
        if (!result.getBoolean("ok")) throw Exception(result.optString("error", "读取或修改扫描范围失败。"))
        return result
    }

    private fun checkNoCall() { call("check-no-call") }

    private fun read(subId: Int): JSONArray {
        val result = call("radio-status", subId.toString())
        if (result.getInt("subId") != subId) throw Exception("扫描范围返回的 SIM 编号不一致。")
        if (result.has("readError")) throw Exception("无法读取扫描范围原值，未执行修改：" + result.getString("readError"))
        val current = result.getJSONArray("selection")
        // Validate the stored shape even for an unknown RAT, which cannot later be restored by set-radio.
        for (i in 0 until current.length()) {
            val item = current.getJSONObject(i)
            integer(item, "accessNetwork")
            numbers(item.getJSONArray("bands"))
            numbers(item.getJSONArray("channels"))
        }
        return JSONArray(current.toString())
    }

    private fun load(): JSONObject {
        try { return JSONObject(preferences.getString("records", "{}")!!) }
        catch (failure: Exception) { throw Exception("无法读取扫描范围原值记录，未执行修改。", failure) }
    }

    private fun save(records: JSONObject) {
        if (!preferences.edit().putString("records", records.toString()).commit())
            throw Exception("无法保存扫描范围原值记录。")
    }

    class Record(@JvmField val id: String, record: JSONObject) : ConfigurationRestore.Target {
        @JvmField val title = "扫描范围"
        @JvmField val subId = record.getInt("subId")
        @JvmField val slot = record.getInt("slot")
        @JvmField val scope = "SIM ${slot + 1} · 运营商 ${record.getString("operator")}"
        @JvmField val savedAt = record.getLong("savedAt")
        @JvmField val active = record.getBoolean("active")
        @JvmField val stage = record.getString("stage")
        @JvmField val status = when (stage) {
            "applied" -> "已应用，可在启动后重新应用"
            "restored" -> "已恢复原值"
            "reset" -> "已恢复自动选择"
            else -> "操作未确认，不会自动重新应用"
        }
        @JvmField val originalText = describe(record.getJSONArray("original"))
        @JvmField val desiredText = describe(record.getJSONArray("desired"))
        @JvmField val note = "仅记录 Android 扫描范围，不修改基带 NV。空回读不保证固件支持读取。"
    }

    companion object {
        private fun restoreRecord(records: JSONObject, selected: Record): JSONObject {
            val record = records.optJSONObject(selected.id)
            if (record == null || !record.getBoolean("active"))
                throw Exception("这条扫描范围记录已恢复或已不存在，请刷新改动记录。")
            if (record.getLong("savedAt") != selected.savedAt)
                throw Exception("该 SIM 已有新的扫描范围原值记录，请刷新后再恢复。")
            return record
        }

        private fun subscription(snapshot: JSONObject, subId: Int): JSONObject {
            if (subId < 0) throw Exception("无效 SIM 编号。")
            val subscriptions = snapshot.getJSONArray("subscriptions")
            for (i in 0 until subscriptions.length()) {
                val sim = subscriptions.getJSONObject(i)
                if (integer(sim, "subId") != subId) continue
                integer(sim, "slot")
                if (!sim.getString("operatorNumeric").matches(Regex("[0-9]{5,6}")))
                    throw Exception("无法确认 SIM 运营商身份，未执行修改。")
                return sim
            }
            throw Exception("原记录的 SIM 当前未启用，请启用同一张 SIM 后重试。")
        }

        private fun matchingSubscription(snapshot: JSONObject, record: JSONObject) {
            val sim = subscription(snapshot, record.getInt("subId"))
            if (integer(sim, "slot") != record.getInt("slot") ||
                sim.getString("operatorNumeric") != record.getString("operator"))
                throw Exception("SIM 槽位或运营商与原记录不同，未继续写入。")
        }

        private fun identity(sim: JSONObject): String =
            "radio:${sim.getInt("subId")}:${sim.getInt("slot")}:${sim.getString("operatorNumeric")}"

        private fun newRecord(sim: JSONObject, current: JSONArray): JSONObject = JSONObject()
            .put("subId", sim.getInt("subId")).put("slot", sim.getInt("slot"))
            .put("operator", sim.getString("operatorNumeric")).put("original", current)
            .put("savedAt", System.currentTimeMillis())

        private fun requireUnchanged(record: JSONObject, current: JSONArray) {
            if (same(record.getJSONArray("original"), current) || same(record.getJSONArray("desired"), current)) return
            val before = record.optJSONArray("before")
            if (record.getString("stage") != "applied" && before != null && same(before, current)) return
            throw Exception("当前扫描范围已在本记录之外变化，未覆盖。")
        }

        private fun same(expected: JSONArray, actual: JSONArray): Boolean {
            if (expected.length() != actual.length()) return false
            val remaining = ArrayList<JSONObject>()
            for (i in 0 until actual.length()) remaining.add(actual.getJSONObject(i))
            for (i in 0 until expected.length()) {
                val entry = expected.getJSONObject(i)
                val index = remaining.indexOfFirst { item ->
                    integer(entry, "accessNetwork") == integer(item, "accessNetwork") &&
                        numbers(entry.getJSONArray("bands")) == numbers(item.getJSONArray("bands")) &&
                        numbers(entry.getJSONArray("channels")) == numbers(item.getJSONArray("channels"))
                }
                if (index < 0) return false
                remaining.removeAt(index)
            }
            return true
        }

        private fun integer(value: JSONObject, key: String): Int = integer(value.get(key))

        private fun integer(value: Any): Int {
            if ((value !is Int && value !is Long) || (value as Number).toLong() !in 0..Int.MAX_VALUE.toLong())
                throw Exception("无法确认扫描范围或 SIM 数值。")
            return (value as Number).toInt()
        }

        private fun numbers(array: JSONArray): List<Int> =
            (0 until array.length()).map { integer(array.get(it)) }.sorted()

        private fun selection(draft: Array<String>): JSONArray {
            val result = JSONArray()
            for (entry in RadioSelection.parse(draft[0], draft[1], draft[2], draft[3])) {
                val bands = JSONArray()
                val channels = JSONArray()
                for (value in entry.bands) bands.put(value)
                for (value in entry.channels) channels.put(value)
                result.put(JSONObject().put("accessNetwork", entry.accessNetwork).put("bands", bands).put("channels", channels))
            }
            return result
        }

        private fun args(subId: Int, selection: JSONArray): Array<String> {
            if (selection.length() == 0) return arrayOf("reset-radio", subId.toString())
            return arrayOf("set-radio", subId.toString(), *draftFor(selection))
        }

        /** Reject lossy conversions such as several restrictions for the same RAT. */
        @JvmStatic @Throws(Exception::class)
        fun draftFor(selection: JSONArray): Array<String> {
            val draft = arrayOf("", "", "", "")
            if (selection.length() == 0) return draft
            val seen = HashSet<Int>()
            for (i in 0 until selection.length()) {
                val entry = selection.getJSONObject(i)
                val network = integer(entry, "accessNetwork")
                val offset = when (network) {
                    3 -> 0
                    6 -> 2
                    else -> throw Exception("原值包含不支持恢复的制式 $network，未用其他制式代替。")
                }
                if (!seen.add(network)) throw Exception("原值包含同一制式的多组范围，无法原样恢复。")
                draft[offset] = numbers(entry.getJSONArray("bands")).joinToString(",")
                draft[offset + 1] = numbers(entry.getJSONArray("channels")).joinToString(",")
            }
            if (!same(selection, selection(draft))) throw Exception("扫描范围无法通过当前接口原样恢复。")
            return draft
        }

        private fun describe(selection: JSONArray): String {
            if (selection.length() == 0) return "空列表（未返回扫描限制）"
            return (0 until selection.length()).joinToString("；") { index ->
                val item = selection.getJSONObject(index)
                val network = item.getInt("accessNetwork")
                val label = when (network) { 3 -> "LTE"; 6 -> "5G NR"; else -> "制式 $network" }
                "$label 频段 ${item.getJSONArray("bands")}，频点 ${item.getJSONArray("channels")}"
            }
        }
    }
}
