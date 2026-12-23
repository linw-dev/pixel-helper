package cn.lin.wificalling

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.InputStream

/** A portable list of named drafts. Never serializes history, IDs, SIMs or hardware values. */
object PresetArchive {
    private const val FORMAT = "pixel-helper-presets/1"
    private const val MAX_BYTES = 1024 * 1024
    // An imported scan can later become an Activity saved-state Bundle and a bridge command.
    private const val MAX_DRAFT = 16_384

    class Draft internal constructor(val kind: String, val name: String, val value: String) {
        val key get() = kind to name
    }

    @JvmStatic fun encode(records: List<DraftPresets.Record>): String {
        val items = JSONArray()
        for (record in records) {
            require(record.value.length <= MAX_DRAFT) { "预设「${record.name}」过长，请精简后再导出。" }
            val item = JSONObject().put("kind", record.kind).put("name", record.name)
            item.put("value", if (record.kind == "android-scan") JSONArray(record.value) else record.value)
            items.put(item)
        }
        val output = JSONObject().put("format", FORMAT).put("items", items).toString(2)
        require(output.toByteArray().size <= MAX_BYTES) { "预设超过 1 MB，请改为单项备份。" }
        return output
    }

    @JvmStatic fun read(input: InputStream): List<Draft> {
        val bytes = input.readNBytes(MAX_BYTES + 1)
        require(bytes.size <= MAX_BYTES) { "文件超过 1 MB，请选择助手导出的预设文件。" }
        try {
            val source = JSONObject(String(bytes, Charsets.UTF_8))
            require(source.optString("format") == FORMAT) { "请选择 Pixel 助手 3 或 4 导出的预设 JSON 文件。" }
            val items = source.getJSONArray("items")
            require(items.length() > 0) { "文件中没有预设。" }
            val seen = hashSetOf<Pair<String, String>>()
            return List(items.length()) { index ->
                val item = items.getJSONObject(index)
                val name = (item.opt("name") as? String).orEmpty().trim()
                require(name.length in 1..40 && name.none { it.isISOControl() }) { "第 ${index + 1} 条名称无效。" }
                val kind = item.getString("kind")
                require(seen.add(kind to name)) { "第 ${index + 1} 条与文件中同类预设重名。" }
                val raw = item.get("value")
                require(raw.toString().length <= MAX_DRAFT) { "第 ${index + 1} 条草稿过长，未导入。" }
                val value = try { checkedValue(kind, raw) }
                catch (_: IllegalArgumentException) { error("第 ${index + 1} 条的预设类型或数值无效，未导入。") }
                Draft(kind, name, value)
            }
        } catch (_: JSONException) {
            // JSON parser errors may contain the entire selected document.
            error("无法识别预设文件格式，未导入。")
        } catch (_: StackOverflowError) {
            error("文件嵌套过深，未导入。")
        }
    }

    private fun checkedValue(kind: String, value: Any): String {
        if (kind == "android-scan") {
            require(value is JSONArray && value.length() == 4)
            val fields = Array(4) { requireNotNull(value.opt(it) as? String) }
            RadioSelection.parse(fields[0], fields[1], fields[2], fields[3])
            return value.toString()
        }
        require(value is String)
        val numbers = when (kind) {
            "lte-bands" -> LteBandNv.parseAllowedBands("GR83Y", value)
            "nr-sa-bands", "nr-nsa-bands" -> {
                // Device-specific support is still checked when a slot is selected in the editor.
                val list = RadioSelection.parse("", "", value, "")[0].bands
                val limit = if (kind == "nr-sa-bands") NrBandNv.LIST_SIZE else NrBandNv.NSA_LIST_SIZE
                require(list.size <= limit)
                list
            }
            "lte-frequency" -> FrequencyNv.parseChannels("lte", "GR83Y", value)
            "nr-frequency" -> FrequencyNv.parseChannels("nr", "GR83Y", value)
            else -> throw IllegalArgumentException("未知类型")
        }
        return numbers.joinToString(",")
    }
}
