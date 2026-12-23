package cn.lin.wificalling

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONObject
import java.util.UUID

/** Named drafts only. Loading a preset never applies a modem setting. */
class DraftPresets(private val preferences: SharedPreferences) {
    constructor(context: Context) : this(context.getSharedPreferences("modem-draft-presets", Context.MODE_PRIVATE))

    @Synchronized
    @Throws(Exception::class)
    fun list(kind: String?): MutableList<Record> {
        requireKind(kind)
        return records(kind)
    }

    @Synchronized fun all(): List<Record> = records(null)

    private fun records(kind: String?): MutableList<Record> {
        val records = load()
        val result = ArrayList<Record>()
        val ids = records.keys()
        while (ids.hasNext()) {
            val id = ids.next()
            val record = Record(id, records.getJSONObject(id))
            if (kind == null || kind == record.kind) result.add(record)
        }
        result.sortWith { a, b ->
            val order = b.savedAt.compareTo(a.savedAt)
            if (order == 0) a.name.compareTo(b.name) else order
        }
        return result
    }

    @Synchronized
    @Throws(Exception::class)
    fun save(kind: String?, name: String?, value: String?) {
        requireKind(kind)
        val title = title(name)
        val draft = value?.trim { it <= ' ' } ?: ""
        if (draft.isEmpty()) throw Exception("请先填写要保存的频段或频点草稿。")
        val records = load()
        var selectedId: String? = null
        val ids = records.keys()
        while (ids.hasNext()) {
            val id = ids.next()
            val record = records.getJSONObject(id)
            if (kind == record.getString("kind") && title == record.getString("name")) {
                selectedId = id
                break
            }
        }
        records.put(selectedId ?: UUID.randomUUID().toString(), entry(kind, title, draft))
        store(records)
    }

    private fun title(name: String?): String {
        val clean = name.orEmpty().trim()
        require(clean.length in 1..40 && clean.none { it.isISOControl() }) { "预设名称需填写 1–40 个字符。" }
        return clean
    }

    private fun entry(kind: String?, name: String, value: String) =
        JSONObject().put("kind", kind).put("name", name).put("value", value).put("savedAt", System.currentTimeMillis())

    @Synchronized fun rename(record: Record, name: String) {
        val newName = title(name)
        val records = load()
        val saved = records.optJSONObject(record.id)
        check(saved != null && saved.getLong("savedAt") == record.savedAt) { "预设已更改，请刷新后重试。" }
        if (newName == record.name) return
        check(record.kind to newName !in keys(records)) { "同类预设已使用这个名称。" }
        saved.put("name", newName).put("savedAt", System.currentTimeMillis())
        store(records)
    }

    private fun keys(records: JSONObject) = records.keys().asSequence().map { id ->
        val item = records.getJSONObject(id)
        item.getString("kind") to item.getString("name")
    }.toMutableSet()

    /** Recheck same-kind names at commit time, and save the entire addition once. */
    @Synchronized fun addMissing(drafts: List<PresetArchive.Draft>): Int {
        val records = load()
        val existing = keys(records)
        var count = 0
        for (draft in drafts) {
            if (!existing.add(draft.key)) continue
            records.put(UUID.randomUUID().toString(), entry(draft.kind, draft.name, draft.value))
            count++
        }
        if (count > 0) store(records)
        return count
    }

    @Synchronized
    @Throws(Exception::class)
    fun remove(record: Record) {
        val records = load()
        records.remove(record.id)
        store(records)
    }

    private fun load(): JSONObject {
        try { return JSONObject(preferences.getString(RECORDS, "{}")!!) }
        catch (failure: Exception) { throw Exception("无法读取草稿预设。", failure) }
    }

    private fun store(records: JSONObject) {
        if (!preferences.edit().putString(RECORDS, records.toString()).commit())
            throw Exception("无法保存草稿预设，请重试。")
    }

    class Record @Throws(Exception::class) constructor(@JvmField val id: String, record: JSONObject) {
        @JvmField val name = record.getString("name")
        @JvmField val kind = record.getString("kind")
        @JvmField val value = record.getString("value")
        @JvmField val savedAt = record.getLong("savedAt")
    }

    companion object {
        private const val RECORDS = "records"
        private fun requireKind(kind: String?) {
            if (kind != "lte-bands" && kind != "nr-sa-bands" && kind != "nr-nsa-bands" &&
                kind != "lte-frequency" && kind != "nr-frequency" && kind != "android-scan") throw Exception("不支持此类草稿预设。")
        }
    }
}
