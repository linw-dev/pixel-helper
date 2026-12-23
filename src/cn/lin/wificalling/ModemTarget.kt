package cn.lin.wificalling

import org.json.JSONArray
import org.json.JSONObject

internal enum class ModemKind(val id: String, val label: String, val preset: String, val technology: String) {
    LTE("lte", "LTE 频段", "lte-bands", "lte"),
    SA("sa", "5G SA 频段", "nr-sa-bands", "nr-sa"),
    NSA("nsa", "5G NSA 频段", "nr-nsa-bands", "nr-nsa"),
    EARFCN("frequency-lte", "LTE EARFCN", "lte-frequency", "lte"),
    SSB("frequency-nr", "NR SSB ARFCN", "nr-frequency", "nr");

    val frequency get() = this == EARFCN || this == SSB
    val prefix get() = if (this == LTE) "B" else if (frequency) "" else "n"
}

/** LTE bands are device-wide. NR bands use an explicit baseband stack. Only frequencies follow a SIM. */
internal data class ModemTarget(val kind: ModemKind, val stack: Int, val simKey: String = "") {
    init {
        if (kind == ModemKind.LTE) require(stack == -1)
        else require(stack in 0..1)
        require(kind.frequency == simKey.isNotEmpty())
    }

    val key get() = "${kind.id}:$stack:$simKey"
    val scope get() = when {
        kind == ModemKind.LTE -> "整机 · 两张 SIM 共用"
        kind.frequency -> "SIM ${stack + 1} · 逻辑卡槽 ${stack + 1}"
        else -> "基带槽位 ${stack + 1} · 独立于 SIM 选择"
    }

    fun readArgs(): Array<String> = when {
        kind == ModemKind.LTE -> arrayOf("lte-status")
        kind.frequency -> arrayOf("frequency-status", kind.technology, stack.toString())
        else -> arrayOf("${kind.technology}-status", stack.toString())
    }

    fun restoreArgs(): Array<String> = when {
        kind == ModemKind.LTE -> arrayOf("restore-lte-bands")
        kind.frequency -> arrayOf("restore-frequency", kind.technology, stack.toString())
        else -> arrayOf("restore-${kind.technology}-bands", stack.toString())
    }

    fun known(data: JSONObject?): Boolean {
        if (data == null) return false
        val current = data.optJSONObject("current") ?: return false
        if (!data.optBoolean("ok") && !(data.optBoolean("restored") && data.optBoolean("verified"))) return false
        if (data.opt("manualEnabled") !is Boolean) return false
        if (kind == ModemKind.LTE)
            return data.optString("scope") == "device" && current.optString("enable") in listOf("00", "01") &&
                data.optJSONArray("bands") != null
        if (!data.optBoolean("known") || !data.optBoolean("readComplete") || data.optInt("stack", -1) != stack)
            return false
        return if (kind.frequency) data.optString("technology") == kind.preset && data.optJSONArray("channels") != null
        else data.optString("technology") == kind.technology && data.optJSONArray("bands") != null &&
            data.optJSONArray("supportedBands") != null
    }

    fun writeBlock(data: JSONObject?): String? = when {
        !known(data) -> "请先读取当前${kind.label}设置。"
        data!!.optBoolean("restorePendingReload") -> "原值已写回，需重载基带并确认后才能继续。"
        data.optBoolean("active") && !data.optBoolean("verified") -> "当前设置与记录不一致，请先核对并恢复原值。"
        else -> null
    }

    fun validate(text: String, sku: String, data: JSONObject?): IntArray = when {
        kind == ModemKind.LTE -> LteBandNv.parseAllowedBands(sku, text)
        kind.frequency -> FrequencyNv.parseChannels(kind.technology, sku, text)
        else -> {
            require(known(data)) { "请先读取所选基带槽位的默认列表。" }
            require(text.isNotBlank()) { "请至少选择一个频段。" }
            val bands = NrBandNv.parseAllowedBands(text, data!!.getJSONArray("supportedBands").ints())
            val limit = if (kind == ModemKind.NSA) NrBandNv.NSA_LIST_SIZE else NrBandNv.LIST_SIZE
            require(bands.size <= limit) { "此制式最多可选 $limit 个频段。" }
            bands
        }
    }

    /** Include the exact snapshot the user reviewed. The controller compares inside its existing lock. */
    fun setArgs(data: JSONObject, text: String, sku: String): Array<String> {
        writeBlock(data)?.let { throw IllegalStateException(it) }
        val proposal = validate(text, sku, data).joinToString(",")
        val current = data.getJSONObject("current").toString()
        return when {
            kind == ModemKind.LTE -> arrayOf("set-lte-bands", proposal, current)
            kind.frequency -> arrayOf("set-frequency", kind.technology, stack.toString(), proposal, current)
            else -> arrayOf("set-${kind.technology}-bands", stack.toString(), proposal, current,
                data.getJSONArray("supportedBands").join(","))
        }
    }
}

internal fun JSONArray.ints() = IntArray(length()) { getInt(it) }
