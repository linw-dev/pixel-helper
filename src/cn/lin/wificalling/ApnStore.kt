package cn.lin.wificalling

import android.content.Context
import org.json.JSONObject
import java.util.Locale
import java.util.UUID
import java.util.regex.Pattern

class ApnStore(private val root: RootRunner, context: Context) {
    class Entry(@JvmField val id: Int, @JvmField val name: String, @JvmField val apn: String, @JvmField val types: String) {
        fun hasIms(): Boolean = types.split(',').any { it.trim().equals("ims", ignoreCase = true) }
    }
    private val history = ApnHistory(context)

    @Throws(Exception::class)
    fun read(operator: String): List<Entry> {
        if (!operator.matches(Regex("[0-9]{5,6}"))) throw Exception("SIM 未提供有效的运营商代码，无法读取 APN。")
        val result = root.run(true, "content query --uri content://telephony/carriers " +
            "--projection _id:name:apn:type:edited --where " + RootRunner.quote("numeric='" + operator + "'"))
        if (result.contains("Error while") || result.contains("Exception")) throw Exception(CallLogParser.sanitize(result))
        val entries = ArrayList<Entry>()
        for (line in result.split(Regex("\\r?\\n"))) {
            val match = ROW.matcher(line.trim { it <= ' ' })
            if (match.matches()) entries.add(Entry(match.group(1)!!.toInt(), match.group(2)!!, match.group(3)!!, match.group(4)!!))
        }
        return entries
    }
    @Throws(Exception::class)
    fun update(sub: JSONObject, original: Entry, newTypes: String): List<Entry> {
        val operator = sub.getString("operatorNumeric")
        val normalized = normalizeTypes(newTypes)
        val entries = read(operator)
        val found = entries.firstOrNull { it.id == original.id }
        if (!sameEntry(original, found) || found!!.types != original.types) throw Exception("APN 已发生变化，请刷新后重新编辑。")
        val current = found
        requireSupportedTypes(current.types)
        if (current.types == normalized) return entries
        var record = history.list().firstOrNull { it.active && it.operator == operator && it.rowId == current.id }
        if (record != null && (!record.matches(current) || !record.accepts(current.types)))
            throw Exception("此 APN 已在应用外发生变化，已保留原值记录；请先核对，未覆盖当前设置。")
        record = if (record == null) ApnHistory.Record(UUID.randomUUID().toString(), operator, current.id, current.apn,
            current.name, current.types, normalized, System.currentTimeMillis(), ApnHistory.WRITING, current.types)
            else record.next(ApnHistory.WRITING, normalized, current.types)
        root.bridge("check-apn", sub.getInt("subId").toString(), sub.getInt("slot").toString(), operator)
        history.save(record)
        val updated = writeTypes(operator, current, normalized)
        finish(record.next(ApnHistory.APPLIED, normalized, normalized), "APN 已保存并读回确认")
        return updated
    }
    @Throws(Exception::class)
    fun history(): List<ApnHistory.Record> = history.list()

    @Throws(Exception::class)
    fun restore(selected: ApnHistory.Record) {
        var record = history.list().firstOrNull { it.id == selected.id }
            ?: throw Exception("找不到此 APN 原值记录，请刷新后重试。")
        if (!record.active) return
        val current = find(record.operator, record.rowId)
        if (!record.matches(current)) throw Exception("APN 条目或运营商已变化，未执行恢复，原值记录仍保留。")
        requireSupportedTypes(current!!.types)
        requireSupportedTypes(record.originalTypes)
        if (!record.accepts(current.types)) throw Exception("当前 APN 类型与本应用的修改记录不一致，未覆盖外部改动；原值记录仍保留。")
        if (current.types != record.originalTypes) {
            root.bridge("check-no-call")
            record = record.next(ApnHistory.RESTORING, record.desiredTypes, current.types)
            history.save(record)
            // Restore the exact saved value, including an originally empty type.
            writeTypes(record.operator, current, record.originalTypes)
        }
        finish(record.next(ApnHistory.RESTORED, record.desiredTypes, record.originalTypes), "APN 原值已恢复并读回确认")
    }
    private fun finish(record: ApnHistory.Record, confirmed: String) {
        try { history.save(record) }
        catch (error: Exception) { throw Exception(confirmed + "，但记录状态未保存；原值记录仍保留，请刷新恢复记录后核对。", error) }
    }
    private fun find(operator: String, id: Int): Entry? = read(operator).firstOrNull { it.id == id }
    private fun writeTypes(operator: String, before: Entry, types: String): List<Entry> {
        // Include observed identity and value so an intervening external edit is not overwritten.
        val where = "_id=" + before.id + " AND numeric=" + sql(operator) + " AND apn=" + sql(before.apn) +
            " AND name=" + sql(before.name) + " AND type=" + sql(before.types)
        val result = root.run(true, "content update --uri content://telephony/carriers --where " +
            RootRunner.quote(where) + " --bind " + RootRunner.quote("type:s:" + types))
        if (result.contains("Error while") || result.contains("Exception")) throw Exception(CallLogParser.sanitize(result))
        val entries = read(operator)
        val actual = entries.firstOrNull { it.id == before.id }
        if (sameEntry(before, actual) && actual!!.types == types) return entries
        throw Exception("APN 读回值不一致，未确认写入结果；原值记录仍保留，可在恢复记录中核对后重试。")
    }

    companion object {
        private val TYPE = Regex("[a-z][a-z0-9_]*|[*]")
        private val ROW = Pattern.compile("^Row: \\d+ _id=(\\d+), name=(.*?), apn=(.*?), type=(.*?), edited=(.*)$")
        @JvmStatic @Throws(Exception::class)
        fun normalizeTypes(text: String): String {
            val items = text.lowercase(Locale.ROOT).split(',', '，').map { it.trim() }
            if (items.any { !TYPE.matches(it) })
                throw Exception("请用逗号分隔各类型，如 default,supl。每项可用字母、数字、下划线或 *，不能留空。")
            return items.distinct().joinToString(",")
        }
        @JvmStatic @Throws(Exception::class)
        fun requireSupportedTypes(types: String) {
            // content query prints SQL NULL as this literal; it is not an empty string.
            if (types == "NULL") throw Exception("APN 类型为数据库 NULL 标记，暂不支持安全修改或恢复此空值；未继续写入。")
        }
        private fun sameEntry(expected: Entry, actual: Entry?): Boolean = actual != null && expected.id == actual.id && expected.apn == actual.apn && expected.name == actual.name
        private fun sql(value: String) = "'" + value.replace("'", "''") + "'"
    }
}
