package cn.lin.wificalling

import org.json.JSONArray
import org.json.JSONObject

/** Restores recorded originals, then applies the completed NV writes with one radio interruption.
 * The caller holds GlobalSettings.operationLock and only disables retention for a full restore. */
class ConfigurationRestore(private val bridge: Bridge) {
    interface Bridge {
        @Throws(Exception::class) fun configs(): List<ConfigHistory.Record>
        @Throws(Exception::class) fun apns(): List<ApnHistory.Record>
        @Throws(Exception::class) fun radios(): List<RadioHistory.Record>
        @Throws(Exception::class) fun restoreConfig(record: ConfigHistory.Record): JSONObject
        @Throws(Exception::class) fun restoreApn(record: ApnHistory.Record)
        @Throws(Exception::class) fun prepareRadio(record: RadioHistory.Record)
        @Throws(Exception::class) fun restoreRadio(record: RadioHistory.Record, afterReload: Boolean): JSONObject
        @Throws(Exception::class) fun system(vararg args: String): JSONObject
        @Throws(Exception::class) fun modem(vararg args: String): JSONObject
        @Throws(Exception::class) fun reloadModem(): JSONObject
        @Throws(Exception::class) fun reconnectRadio(): JSONObject
    }

    constructor(root: RootRunner, configs: ConfigHistory, apns: ApnStore, radios: RadioHistory) : this(object : Bridge {
        private val preparedRadios = HashMap<String, RadioHistory.PreparedRestore>()
        override fun configs() = configs.history()
        override fun apns() = apns.history()
        override fun radios() = radios.history()
        override fun restoreConfig(record: ConfigHistory.Record) = configs.restore(record)
        override fun restoreApn(record: ApnHistory.Record) = apns.restore(record)
        override fun prepareRadio(record: RadioHistory.Record) {
            preparedRadios.remove(record.id)
            preparedRadios[record.id] = radios.prepareRestore(record)
        }
        override fun restoreRadio(record: RadioHistory.Record, afterReload: Boolean): JSONObject {
            val prepared = preparedRadios.remove(record.id)
            return if (afterReload) radios.restorePrepared(prepared
                ?: throw Exception("缺少重载前的扫描范围核验，请刷新后重试。")) else radios.restore(record)
        }
        override fun system(vararg args: String) = root.bridge(*args)
        override fun modem(vararg args: String) = root.modem(*args)
        override fun reloadModem() = root.reloadModem()
        override fun reconnectRadio() = root.reconnectRadio()
    })

    sealed interface Target

    class NvRecord(value: JSONObject) : Target {
        @JvmField val kind = value.getString("kind")
        @JvmField val stack = value.getInt("stack")
        @JvmField val savedAt = value.getLong("savedAt")
        @JvmField val title = value.getString("title")
        @JvmField val original = value.getString("original")
        @JvmField val desired = value.getString("desired")
        @JvmField val scope = if (stack < 0) "整机" else "基带槽位 ${stack + 1}"
        @JvmField val frequency = kind == "frequency-lte" || kind == "frequency-nr"
        @JvmField val technology = if (kind == "frequency-lte") "lte" else "nr"

        init {
            if (kind !in arrayOf("lte", "sa", "nsa", "frequency-lte", "frequency-nr") ||
                (if (kind == "lte") stack != -1 else stack !in 0..1))
                throw Exception("基带恢复记录类型或槽位无效。")
        }

        fun label(): String = "$scope · $title"

        fun command(): Array<String> = when (kind) {
            "lte" -> arrayOf("restore-lte-bands")
            "sa" -> arrayOf("restore-nr-sa-bands", stack.toString())
            "nsa" -> arrayOf("restore-nr-nsa-bands", stack.toString())
            else -> arrayOf("restore-frequency", technology, stack.toString())
        }
    }

    class Plan(
        @JvmField val configRecords: List<ConfigHistory.Record>,
        @JvmField val apnRecords: List<ApnHistory.Record>,
        @JvmField val radioRecords: List<RadioHistory.Record>,
        @JvmField val nvRecords: List<NvRecord>,
        @JvmField val issues: List<String>
    ) {
        constructor(selected: Collection<Target>) : this(
            selected.filterIsInstance<ConfigHistory.Record>(),
            selected.filterIsInstance<ApnHistory.Record>(),
            selected.filterIsInstance<RadioHistory.Record>(),
            selected.filterIsInstance<NvRecord>(),
            emptyList()
        )

        @JvmField val count = configRecords.size + apnRecords.size + radioRecords.size + nvRecords.size
        @JvmField val description: String

        init {
            val lines = ArrayList<String>()
            for (record in configRecords) lines.add("${record.scope} · ${record.title} → ${record.originalText}")
            for (record in apnRecords) lines.add("APN · ${record.name} · ${record.operator} → ${record.originalTypes.ifEmpty { "空类型" }}")
            for (record in nvRecords) lines.add("${record.label()} → ${record.original}")
            for (record in radioRecords) lines.add("${record.scope} · ${record.title} → ${record.originalText}")
            if (issues.isNotEmpty()) {
                lines.add("以下记录未能纳入恢复：")
                lines.addAll(issues)
            }
            description = lines.joinToString("\n")
        }
    }

    @Throws(Exception::class)
    fun preview(): Plan {
        val issues = ArrayList<String>()
        val configs = try { bridge.configs().filter { it.active } }
            catch (failure: Exception) { issues.add("通话配置：" + detail(failure)); emptyList() }
        val apns = try { bridge.apns().filter { it.active } }
            catch (failure: Exception) { issues.add("APN：" + detail(failure)); emptyList() }
        val radios = try { bridge.radios().filter { it.active } }
            catch (failure: Exception) { issues.add("扫描范围：" + detail(failure)); emptyList() }
        val modem = ArrayList<NvRecord>()
        try {
            val records = nvRecords()
            for (i in 0 until records.length()) {
                val record = records.getJSONObject(i)
                try {
                    if (record.has("error")) throw Exception(record.getString("error"))
                    if (record.getBoolean("active")) modem.add(NvRecord(record))
                } catch (failure: Exception) {
                    issues.add(record.optString("title", "基带记录") + "：" + detail(failure))
                }
            }
        } catch (failure: Exception) { issues.add("基带记录：" + detail(failure)) }
        return Plan(configs, apns, radios, modem, issues)
    }

    @JvmOverloads @Throws(Exception::class)
    fun restore(plan: Plan, onReady: Runnable? = null): JSONObject {
        val failures = JSONArray()
        val warnings = JSONArray()
        for (issue in plan.issues) failures.put(issue)
        var succeeded = 0
        var started = false
        fun result() = JSONObject().put("started", started).put("succeeded", succeeded)
            .put("failures", failures).put("warnings", warnings)
        if (plan.count == 0) return result()
        try { requireOk(bridge.system("check-no-call"), "无法确认通话状态，未开始恢复。") }
        catch (failure: Exception) {
            failures.put("未开始恢复：" + detail(failure))
            return result()
        }
        onReady?.run()
        started = true
        for (record in plan.configRecords) {
            try {
                requireOk(bridge.restoreConfig(record), "通话设置恢复未确认。")
                succeeded++
            } catch (failure: Exception) { failures.put("${record.scope} · ${record.title}：${detail(failure)}") }
        }
        for (record in plan.apnRecords) {
            try {
                bridge.restoreApn(record)
                succeeded++
            } catch (failure: Exception) { failures.put("APN · ${record.name} · ${record.operator}：${detail(failure)}") }
        }

        val pendingFrequencies = ArrayList<NvRecord>()
        var bandsRestored = false
        for (record in plan.nvRecords) {
            try {
                requireCurrent(record)
                requireOk(bridge.system("check-no-call"), "无法确认通话状态，未写回此项基带原值。")
                // Do not use modemAndReconnect: every item shares the final reload/reconnect.
                val restored = bridge.modem(*record.command())
                if (!restored.optBoolean("restored") || !restored.optBoolean("verified"))
                    throw Exception(replyDetail(restored, "原值恢复未确认，已保留恢复记录。"))
                if (!restored.optBoolean("ok")) warnings.put(record.label() + "：原值已写回并读回；" +
                    replyDetail(restored, "其他状态未能完整读取。"))
                if (record.frequency) pendingFrequencies.add(record)
                else {
                    bandsRestored = true
                    succeeded++
                }
            } catch (failure: Exception) { failures.put(record.label() + "：" + detail(failure)) }
        }
        val skippedRadios = HashSet<String>()
        if (pendingFrequencies.isNotEmpty() || bandsRestored) {
            // Preserve the pre-restart external-change check before a reload can clear the list.
            for (record in plan.radioRecords) {
                try { bridge.prepareRadio(record) }
                catch (failure: Exception) {
                    skippedRadios.add(record.id)
                    failures.put("${record.scope} · ${record.title}：重载前核验失败，未恢复：${detail(failure)}")
                }
            }
        }
        var radioRestarted = false
        if (pendingFrequencies.isNotEmpty()) {
            var reloaded = false
            try {
                requireOk(bridge.system("check-no-call"), "当前无法安全重载基带。")
                requireOk(bridge.reloadModem(), "基带重载未确认。")
                reloaded = true
                radioRestarted = true
            } catch (failure: Exception) {
                failures.put("基带重载：${detail(failure)}；频点原值仍待重载确认，恢复记录已保留。")
            }
            if (reloaded) {
                for (record in pendingFrequencies) {
                    try {
                        requireCurrent(record)
                        val confirmed = bridge.modem("confirm-frequency-restore", record.technology, record.stack.toString())
                        if (!confirmed.optBoolean("restored") || !confirmed.optBoolean("verified") ||
                            confirmed.optBoolean("active") || confirmed.optBoolean("restorePendingReload"))
                            throw Exception(replyDetail(confirmed, "重载后的原值读回未确认，恢复记录已保留。"))
                        succeeded++
                    } catch (failure: Exception) { failures.put(record.label() + "：" + detail(failure)) }
                }
            }
        } else if (bandsRestored) {
            try {
                requireOk(bridge.system("check-no-call"), "当前无法安全重连蜂窝网络。")
                requireOk(bridge.reconnectRadio(), "蜂窝重连未确认。")
                radioRestarted = true
            }
            catch (failure: Exception) { failures.put("基带频段已写回，但蜂窝重连未完成：" + detail(failure)) }
        }

        // Reloading the modem can clear Android's scan range, so restore it last.
        for (record in plan.radioRecords) {
            if (record.id in skippedRadios) continue
            try {
                val restored = bridge.restoreRadio(record, radioRestarted)
                requireOk(restored, "扫描范围恢复未确认。")
                if (!restored.optBoolean("verified") || restored.has("readError"))
                    throw Exception(replyDetail(restored, "扫描范围读回未确认，恢复记录已保留。"))
                succeeded++
            } catch (failure: Exception) { failures.put("${record.scope} · ${record.title}：${detail(failure)}") }
        }
        return result()
    }

    private fun nvRecords(): JSONArray {
        val result = bridge.modem("recovery-records")
        requireOk(result, "无法读取基带恢复记录。")
        return result.getJSONArray("records")
    }

    private fun requireCurrent(selected: NvRecord) {
        val records = nvRecords()
        for (i in 0 until records.length()) {
            val current = records.getJSONObject(i)
            if (current.optString("kind") != selected.kind || current.optInt("stack", -2) != selected.stack) continue
            if (current.has("error")) throw Exception(current.getString("error"))
            if (!current.getBoolean("active")) throw Exception("这条基带记录已恢复，请刷新后重试。")
            if (current.getLong("savedAt") != selected.savedAt)
                throw Exception("预览后基带原值记录已变化，请刷新后再恢复。")
            return
        }
        throw Exception("找不到预览中的基带原值记录，请刷新后重试。")
    }

    private fun requireOk(result: JSONObject, fallback: String) {
        if (!result.optBoolean("ok")) throw Exception(replyDetail(result, fallback))
    }

    private fun replyDetail(result: JSONObject, fallback: String): String =
        result.optString("error", result.optString("recoveryError", result.optString("message", fallback)))

    private fun detail(failure: Exception): String = failure.message ?: failure.javaClass.simpleName
}
