package cn.lin.wificalling

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.Files

/** Reads this app's saved recovery metadata without opening the modem interface. */
object NvRecoveryRecords {
    @JvmStatic @Throws(Exception::class)
    fun read(): JSONObject = read(File("/data/adb/pixel-helper"))

    @JvmStatic @Throws(Exception::class)
    fun read(directory: File): JSONObject {
        val records = JSONArray()
        add(records, directory, "lte-band-original.json", "lte", -1, "LTE 频段")
        for (stack in 0 until 2) {
            add(records, directory, "nr-sa-band-original-$stack.json", "sa", stack, "5G SA 频段")
            add(records, directory, "nr-nsa-band-original-$stack.json", "nsa", stack, "5G NSA 频段")
            add(records, directory, "frequency-lte-original-$stack.json", "frequency-lte", stack, "LTE 频点")
            add(records, directory, "frequency-nr-original-$stack.json", "frequency-nr", stack, "5G SSB 频点")
        }
        return JSONObject().put("ok", true).put("readOnly", true).put("records", records)
    }

    private fun add(records: JSONArray, directory: File, name: String, kind: String, stack: Int, title: String) {
        val file = File(directory, name)
        if (!file.exists()) return
        val entry = JSONObject().put("kind", kind).put("stack", stack).put("title", title)
        try {
            val record = JSONObject(String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8))
            entry.put("active", record.getBoolean("active")).put("savedAt", record.getLong("savedAt"))
                    .put("restorePendingReload", record.optBoolean("restorePendingReload"))
                    .put("original", describe(kind, record.getJSONObject("original")))
                    .put("desired", describe(kind, record.getJSONObject("desired")))
        } catch (failure: Exception) {
            entry.put("error", "原值记录未能完整读取，请到对应设置页核对。")
        }
        records.put(entry)
    }

    private fun describe(kind: String, value: JSONObject): String {
        val values: IntArray
        var prefix = ""
        if (kind == "lte") {
            if (LteBandNv.normalize(value.getString("enable"), 1) != "01") return "自动选择"
            values = LteBandNv.bands(strings(value.getJSONArray("bitmap"))); prefix = "B"
        } else if (kind == "sa" || kind == "nsa") {
            val nsa = kind == "nsa"
            val control = value.getString(if (nsa) "enable" else "count")
            values = if (nsa) NrBandNv.nsaBands(control, strings(value.getJSONArray("list")))
                else NrBandNv.bands(control, strings(value.getJSONArray("list")))
            prefix = "n"
        } else if (kind == "frequency-nr") values = FrequencyNv.nrChannels(value.getString("arfcn"))
        else values = FrequencyNv.channels(value.getString("enable"), strings(value.getJSONArray("list")))
        if (values.isEmpty()) return if (kind.startsWith("frequency-")) "未限定" else "自动选择"
        return values.joinToString(", ") { prefix + it }
    }

    private fun strings(array: JSONArray): Array<String> = Array(array.length()) { array.getString(it) }
}
