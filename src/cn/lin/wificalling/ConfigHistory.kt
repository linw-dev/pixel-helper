package cn.lin.wificalling

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/** Saves only the settings this app writes, before issuing any privileged command. */
class ConfigHistory @JvmOverloads constructor(
    private val preferences: SharedPreferences,
    private val bridge: Bridge,
    private val retain: () -> Boolean = { false }
) {
    fun interface Bridge {
        @Throws(Exception::class)
        fun call(vararg args: String): JSONObject
    }

    constructor(context: Context, root: RootRunner) : this(
        context.getSharedPreferences("calling-original-values", Context.MODE_PRIVATE),
        Bridge { args -> root.bridge(*args) }, { GlobalSettings(context).enabled })

    @Synchronized
    @Throws(Exception::class)
    fun apply(vararg args: String): JSONObject = applyChange(args)

    /** Use the snapshot behind the confirmation UI. Reuse the pre-write read for conflict checks. */
    @Synchronized
    @Throws(Exception::class)
    fun applyChecked(viewed: JSONObject, command: String, vararg desired: String): JSONObject {
        val args = arrayOf(command, integer(viewed, "subId").toString(), *desired)
        return applyChange(args, viewed = viewed)
    }

    private fun applyChange(args: Array<out String>, expectedRecord: JSONObject? = null,
                            viewed: JSONObject? = null): JSONObject {
        val change = Change(args)
        val persistent = change.persistent || (carrier(change.command) && retain())
        val writeArgs = Array(args.size) { args[it] }
        if (carrier(change.command)) writeArgs[writeArgs.lastIndex] = persistent.toString()
        val before = bridge.call("snapshot")
        val subscription = if (expectedRecord == null) subscription(before, change.subId)
            else matchingSubscription(before, expectedRecord)
        val slot = integer(subscription, "slot")
        val operator = subscription.getString("operatorNumeric")
        if (slot < 0 || !operator.matches(Regex("[0-9]{5,6}")))
            throw Exception("无法确认 SIM 槽位或运营商身份，尚未修改设置。请重新读取状态。")
        val current = values(subscription, change.command)
        if (viewed != null) {
            if (integer(viewed, "slot") != slot || viewed.getString("operatorNumeric") != operator)
                throw Exception("SIM 卡槽或运营商已变化。请刷新后重新选择，尚未写入。")
            if (!sameValues(values(viewed, change.command), current))
                throw Exception("这项通话设置已在其他地方改变。请刷新后核对，尚未写入。")
        }
        if (!carrier(change.command) && sameValues(change.desired, current)) return before
        val records = load()
        val id = "${change.command}:${change.subId}:$slot:$operator"
        var record = records.optJSONObject(id)
        if (record == null || !record.getBoolean("active")) {
            record = JSONObject().put("command", change.command).put("subId", change.subId)
                .put("slot", slot).put("operator", operator).put("original", current)
                .put("savedAt", System.currentTimeMillis()).put("persistent", false)
        } else requireUnchanged(record, current)
        record.put("desired", change.desired).put("before", current).put("active", true)
            .put("persistent", record.getBoolean("persistent") || persistent)
            .put("status", "写入待确认")
        records.put(id, record)
        save(records)
        return write(records, record, writeArgs, false)
    }

    @Synchronized
    @Throws(Exception::class)
    fun history(): MutableList<Record> {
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
    fun keepApplied(): JSONObject {
        val records = load()
        val failures = JSONArray()
        var succeeded = 0
        val ids = records.keys()
        while (ids.hasNext()) {
            val id = ids.next()
            var description = id
            try {
                val record = records.getJSONObject(id)
                if (!record.getBoolean("active") || !carrier(record.getString("command"))) continue
                val selected = Record(id, record)
                description = selected.scope + " · " + selected.title
                // Reuse normal writes so the first original and external-change checks survive.
                applyChange(recordArgs(record, "desired", true), record)
                succeeded++
            } catch (failure: Exception) {
                failures.put(description + "：" + failure.message)
            }
        }
        return JSONObject().put("succeeded", succeeded).put("failures", failures)
    }

    @Synchronized
    @Throws(Exception::class)
    fun restore(selected: Record): JSONObject {
        val records = load()
        val record = records.optJSONObject(selected.id)
        if (record == null || !record.getBoolean("active"))
            throw Exception("这条记录已恢复或已不存在，请刷新改动记录。")
        if (record.getLong("savedAt") != selected.savedAt)
            throw Exception("这项设置已有新的原值记录，请刷新后再恢复。")
        val before = bridge.call("snapshot")
        val subscription = matchingSubscription(before, record)
        requireUnchanged(record, values(subscription, record.getString("command")))
        record.put("status", "恢复待确认")
        save(records)
        return write(records, record, recordArgs(record, "original", record.getBoolean("persistent")), true)
    }

    private fun write(records: JSONObject, record: JSONObject, args: Array<out String>, restoring: Boolean): JSONObject {
        try {
            bridge.call(*args)
            val after = bridge.call("snapshot")
            val subscription = matchingSubscription(after, record)
            val expected = record.getJSONObject(if (restoring) "original" else "desired")
            val actual = values(subscription, record.getString("command"))
            if (!sameValues(expected, actual)) throw Exception("重新读取的设置与请求不一致")
            record.put("active", !restoring).put("status", if (restoring) "已恢复原值" else "已应用")
            record.remove("before")
            save(records)
            return after
        } catch (failure: Exception) {
            // A command may partially apply; preserve the original and last observed values.
            record.put("active", true).put("status", if (restoring) "恢复未确认" else "写入未确认")
            try { save(records) } catch (ignored: Exception) { /* Pre-write record is already on disk. */ }
            throw Exception((if (restoring) "恢复" else "写入") + "未确认，原值记录已保留：" + failure.message, failure)
        }
    }

    private fun load(): JSONObject {
        try { return JSONObject(preferences.getString(RECORDS, "{}")!!) }
        catch (failure: Exception) { throw Exception("无法读取通话设置原值记录，未执行修改。", failure) }
    }

    private fun save(records: JSONObject) {
        if (!preferences.edit().putString(RECORDS, records.toString()).commit())
            throw Exception("无法保存通话设置原值记录，未继续写入。")
    }

    private class Change(args: Array<out String>) {
        val command: String
        val subId: Int
        val desired = JSONObject()
        val persistent: Boolean

        init {
            if (args.size < 3) throw Exception("通话设置参数不完整。")
            command = args[0]
            val keys = keys(command)
            if (args.size != keys.size + 2 + if (carrier(command)) 1 else 0)
                throw Exception("通话设置参数不完整。")
            subId = args[1].toInt()
            if (subId < 0) throw Exception("无效 SIM 编号。")
            for (i in keys.indices) {
                if (command == "set-wfc-mode") {
                    val mode = args[i + 2].toInt()
                    if (mode < 0 || mode > 2) throw Exception("无效 WLAN 通话偏好。")
                    desired.put(keys[i], mode)
                } else if (command == "set-wfc-name" && nameFormat(keys[i])) {
                    val format = args[i + 2].toInt()
                    if (format < if (keys[i] == RootBridge.WFC_FLIGHT_NAME_FORMAT) -1 else 0)
                        throw Exception("无效 WLAN 通话名称格式。")
                    desired.put(keys[i], format)
                } else if (command == "set-wfc-name" && keys[i] == RootBridge.CARRIER_NAME) {
                    desired.put(keys[i], carrierName(args[i + 2]))
                } else desired.put(keys[i], parseBoolean(args[i + 2]))
            }
            persistent = !carrier(command) || parseBoolean(args[args.size - 1])
        }
    }

    class Record @Throws(Exception::class) constructor(@JvmField val id: String, record: JSONObject) : ConfigurationRestore.Target {
        @JvmField val title: String
        val requiresRoot: Boolean
        @JvmField val scope: String
        @JvmField val originalText: String
        @JvmField val desiredText: String
        @JvmField val status: String
        @JvmField val note: String
        @JvmField val savedAt: Long
        @JvmField val active: Boolean
        @JvmField val persistent: Boolean
        @JvmField val subId: Int
        @JvmField val slot: Int

        init {
            val command = record.getString("command")
            requiresRoot = carrier(command)
            title = when (command) {
                "set-wfc-enabled" -> "WLAN 通话开关"
                "set-wfc-support" -> "手机侧 WLAN 通话支持"
                "set-wfc-name" -> "WLAN 通话名称"
                "set-wfc-mode" -> "WLAN 通话偏好"
                else -> "国际漫游通话配置"
            }
            subId = record.getInt("subId")
            slot = record.getInt("slot")
            scope = "SIM ${slot + 1} · 运营商 ${record.getString("operator")}"
            originalText = describe(command, record.getJSONObject("original"))
            desiredText = describe(command, record.getJSONObject("desired"))
            status = record.getString("status")
            savedAt = record.getLong("savedAt")
            active = record.getBoolean("active")
            persistent = record.getBoolean("persistent")
            note = if (carrier(command)) "恢复修改前的有效值，不清除 CarrierConfig 覆盖。" +
                (if (persistent) "本记录曾请求持久写入，恢复也会持久保存。"
                 else "本记录为临时写入，恢复不会删除已有持久覆盖，重启后可能重新生效。")
            else "恢复此记录中的系统通话设置。"
        }

        companion object {
            private fun describe(command: String, value: JSONObject): String = when (command) {
                "set-wfc-mode" -> "普通：" + mode(value.getInt("mode")) + "；漫游：" + mode(value.getInt("roamingMode"))
                "set-config" -> "无蜂窝网络时阻止 WLAN：" + enabled(value.getBoolean(RootBridge.BLOCK_WITHOUT_WWAN)) +
                    "；默认允许漫游 WLAN：" + enabled(value.getBoolean(RootBridge.DEFAULT_ROAMING))
                "set-wfc-name" -> "普通：" + nameFormatLabel(value.getInt(RootBridge.WFC_NAME_FORMAT)) +
                    "；数据：" + nameFormatLabel(value.getInt(RootBridge.WFC_DATA_NAME_FORMAT)) +
                    "；飞行模式：" + nameFormatLabel(value.getInt(RootBridge.WFC_FLIGHT_NAME_FORMAT)) +
                    "；覆盖运营商名：" + enabled(value.getBoolean(RootBridge.CARRIER_NAME_OVERRIDE)) +
                    "；名称：\"" + value.getString(RootBridge.CARRIER_NAME) + "\""
                else -> enabled(value.getBoolean(keys(command)[0]))
            }
            private fun enabled(enabled: Boolean): String = if (enabled) "开启" else "关闭"
            private fun nameFormatLabel(format: Int): String = when (format) {
                -1 -> "跟随普通格式"
                0 -> "仅名称"
                2 -> "仅 WLAN 通话"
                3 -> "名称 + WLAN 通话"
                else -> "系统格式 $format"
            }
            private fun mode(mode: Int): String = if (mode == 0) "仅 WLAN" else if (mode == 1) "蜂窝优先" else "WLAN 优先"
        }
    }

    companion object {
        private const val RECORDS = "records"

        private fun subscription(snapshot: JSONObject, subId: Int): JSONObject {
            if (!snapshot.getBoolean("ok")) throw Exception("读取 SIM 状态失败。")
            val subscriptions = snapshot.getJSONArray("subscriptions")
            for (i in 0 until subscriptions.length()) {
                val item = subscriptions.getJSONObject(i)
                if (integer(item, "subId") == subId) return item
            }
            throw Exception("原记录的 SIM 当前未启用，请启用同一张 SIM 后重试。")
        }

        private fun matchingSubscription(snapshot: JSONObject, record: JSONObject): JSONObject {
            val item = subscription(snapshot, record.getInt("subId"))
            if (integer(item, "slot") != record.getInt("slot") ||
                record.getString("operator") != item.getString("operatorNumeric"))
                throw Exception("SIM 槽位或运营商与原记录不同，未继续写入。")
            return item
        }

        private fun values(subscription: JSONObject, command: String): JSONObject {
            val result = JSONObject()
            val source = subscription.getJSONObject(if (carrier(command)) "config" else "wfc")
            for (key in keys(command)) {
                val value = source.get(key)
                if (command == "set-wfc-mode") {
                    val mode = integer(source, key)
                    if (mode < 0 || mode > 2) throw Exception("无法确认当前 WLAN 通话偏好。")
                    result.put(key, mode)
                } else if (command == "set-wfc-name" && nameFormat(key)) {
                    result.put(key, integer(source, key, if (key == RootBridge.WFC_FLIGHT_NAME_FORMAT) -1 else 0))
                } else if (command == "set-wfc-name" && key == RootBridge.CARRIER_NAME) {
                    if (value !is String) throw Exception("无法确认设置原值：$key")
                    result.put(key, carrierName(value))
                } else {
                    if (value !is Boolean) throw Exception("无法确认设置原值：$key")
                    result.put(key, value)
                }
            }
            return result
        }

        private fun integer(obj: JSONObject, key: String, minimum: Int = 0): Int {
            val value = obj.get(key)
            if (value !is Int && value !is Long) throw Exception("无法确认数值：$key")
            val number = (value as Number).toLong()
            if (number < minimum || number > Int.MAX_VALUE) throw Exception("无效数值：$key")
            return number.toInt()
        }

        private fun nameFormat(key: String): Boolean = key == RootBridge.WFC_NAME_FORMAT ||
            key == RootBridge.WFC_DATA_NAME_FORMAT || key == RootBridge.WFC_FLIGHT_NAME_FORMAT

        private fun carrierName(value: String): String {
            for (char in value) if (Character.isISOControl(char)) throw Exception("WLAN 通话名称不能包含控制字符。")
            return value
        }

        private fun requireUnchanged(record: JSONObject, current: JSONObject) {
            val original = record.getJSONObject("original")
            val desired = record.getJSONObject("desired")
            val status = record.getString("status")
            val uncertain = status == "写入待确认" || status == "写入未确认" || status == "恢复待确认" || status == "恢复未确认"
            if (!uncertain) {
                if (!sameValues(original, current) && !sameValues(desired, current))
                    throw Exception("当前设置已在本记录之外变化，未覆盖。请检查系统设置后再恢复。")
                return
            }
            // Only an unconfirmed command can leave a partial combination of its fields.
            val before = record.optJSONObject("before")
            for (key in keys(record.getString("command"))) {
                val actual = current.get(key)
                if (actual != original.get(key) && actual != desired.get(key) &&
                    (before == null || actual != before.get(key)))
                    throw Exception("当前设置已在本记录之外变化，未覆盖。请检查系统设置后再恢复。")
            }
        }

        private fun sameValues(expected: JSONObject, actual: JSONObject): Boolean {
            val keys = expected.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                if (expected.get(key) != actual.get(key)) return false
            }
            return true
        }

        private fun carrier(command: String): Boolean =
            command == "set-config" || command == "set-wfc-support" || command == "set-wfc-name"

        private fun keys(command: String): Array<String> = when (command) {
            "set-wfc-enabled" -> arrayOf("enabled")
            "set-wfc-support" -> arrayOf(RootBridge.WFC_AVAILABLE)
            "set-wfc-mode" -> arrayOf("mode", "roamingMode")
            "set-config" -> arrayOf(RootBridge.BLOCK_WITHOUT_WWAN, RootBridge.DEFAULT_ROAMING)
            "set-wfc-name" -> arrayOf(RootBridge.WFC_NAME_FORMAT, RootBridge.WFC_DATA_NAME_FORMAT,
                RootBridge.WFC_FLIGHT_NAME_FORMAT, RootBridge.CARRIER_NAME_OVERRIDE, RootBridge.CARRIER_NAME)
            else -> throw Exception("不支持的通话设置记录。")
        }

        private fun recordArgs(record: JSONObject, field: String, persistent: Boolean): Array<String> {
            val command = record.getString("command")
            val args = ArrayList<String>()
            args.add(command)
            args.add(record.getInt("subId").toString())
            val values = record.getJSONObject(field)
            for (key in keys(command)) args.add(values.get(key).toString())
            if (carrier(command)) args.add(persistent.toString())
            return args.toTypedArray()
        }

        private fun parseBoolean(value: String): Boolean = when (value) {
            "true" -> true
            "false" -> false
            else -> throw Exception("无效开关值。")
        }
    }
}
