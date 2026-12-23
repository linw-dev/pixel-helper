package cn.lin.wificalling

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Original APN values are committed before a provider write is attempted. */
class ApnHistory(context: Context) {
    private val preferences = context.getSharedPreferences("apn-history", Context.MODE_PRIVATE)

    class Record(
        @JvmField val id: String, @JvmField val operator: String, @JvmField val rowId: Int,
        @JvmField val apn: String, @JvmField val name: String, @JvmField val originalTypes: String,
        @JvmField val desiredTypes: String, @JvmField val savedAt: Long, @JvmField val stage: String,
        @JvmField val beforeTypes: String
    ) : ConfigurationRestore.Target {
        @JvmField val active = stage != RESTORED
        @JvmField val status = when (stage) {
            WRITING -> "写入结果待确认"
            APPLIED -> "已修改，可恢复原值"
            RESTORING -> "恢复结果待确认"
            else -> "已恢复原值"
        }

        fun matches(entry: ApnStore.Entry?): Boolean =
            entry != null && rowId == entry.id && apn == entry.apn && name == entry.name

        fun accepts(currentTypes: String): Boolean = currentTypes == originalTypes || currentTypes == desiredTypes ||
            (stage != APPLIED && currentTypes == beforeTypes)

        fun next(nextStage: String, desired: String, before: String): Record =
            Record(id, operator, rowId, apn, name, originalTypes, desired, savedAt, nextStage, before)

        @Throws(Exception::class)
        fun json(): JSONObject = JSONObject().put("id", id).put("operator", operator).put("rowId", rowId)
            .put("apn", apn).put("name", name).put("originalTypes", originalTypes)
            .put("desiredTypes", desiredTypes).put("savedAt", savedAt).put("stage", stage)
            .put("beforeTypes", beforeTypes)

        companion object {
            @JvmStatic
            @Throws(Exception::class)
            fun fromJson(value: JSONObject): Record {
                val stage = value.getString("stage")
                if (stage != WRITING && stage != APPLIED && stage != RESTORING && stage != RESTORED)
                    throw Exception("APN 原值记录状态无效。")
                return Record(value.getString("id"), value.getString("operator"), value.getInt("rowId"),
                    value.getString("apn"), value.getString("name"), value.getString("originalTypes"),
                    value.getString("desiredTypes"), value.getLong("savedAt"), stage, value.getString("beforeTypes"))
            }
        }
    }

    @Throws(Exception::class)
    fun list(): MutableList<Record> {
        try {
            val saved = JSONArray(preferences.getString("records", "[]"))
            val records = ArrayList<Record>()
            for (i in 0 until saved.length()) records.add(Record.fromJson(saved.getJSONObject(i)))
            return records
        } catch (error: Exception) {
            throw Exception("无法读取 APN 原值记录，未执行修改。", error)
        }
    }

    @Throws(Exception::class)
    fun save(record: Record) {
        val records = list()
        val index = records.indexOfFirst { it.id == record.id }
        if (index < 0) records.add(0, record) else records[index] = record
        val saved = JSONArray()
        for (item in records) saved.put(item.json())
        if (!preferences.edit().putString("records", saved.toString()).commit())
            throw Exception("无法保存 APN 原值记录，请检查应用存储后重试。")
    }

    companion object {
        const val WRITING = "writing"
        const val APPLIED = "applied"
        const val RESTORING = "restoring"
        const val RESTORED = "restored"
    }
}
