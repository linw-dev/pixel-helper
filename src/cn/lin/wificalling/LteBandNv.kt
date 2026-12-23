package cn.lin.wificalling

import java.util.Arrays
import java.util.Locale
import java.util.TreeSet

/** Shannon LTE band bitmap. Indices are 64-band chunks, not SIM slots. */
object LteBandNv {
    const val EXCLUSION_PROFILE = "GR83Y-spec"
    // GR83Y hardware specifications, not a snapshot of carrier/region-enabled bands.
    // https://support.google.com/pixelphone/answer/7158570?hl=en-GB
    // https://fi.google.com/about/phones/pixel-9-pro-specs
    private val GR83Y_LTE_BANDS = intArrayOf(1,2,3,4,5,7,8,12,13,14,17,18,19,20,
            25,26,28,29,30,38,40,41,48,66,71)

    @JvmStatic fun parseBands(text: String): IntArray = RadioSelection.parse(text, "", "", "")[0].bands

    @JvmStatic fun supportedBands(sku: String): IntArray {
        if (sku != "GR83Y") throw IllegalArgumentException("LTE 基带频段设置仅支持 GR83Y 型号。")
        return GR83Y_LTE_BANDS.clone()
    }

    @JvmStatic fun parseAllowedBands(sku: String, text: String): IntArray {
        val allowed = parseHardwareBands(sku, text)
        if (allowed.size == 1 && allowed[0] == 29)
            throw IllegalArgumentException("B29 仅支持补充下行，请至少选择一个可独立驻留的 LTE 频段。")
        return allowed
    }

    @JvmStatic fun parseExcludedBands(sku: String, text: String): IntArray {
        val excluded = parseHardwareBands(sku, text)
        if (excluded.size == GR83Y_LTE_BANDS.size)
            throw IllegalArgumentException("不能排除全部 LTE 频段，请至少保留一个频段。")
        if (excluded.size == GR83Y_LTE_BANDS.size - 1 && Arrays.binarySearch(excluded, 29) < 0)
            throw IllegalArgumentException("B29 仅支持补充下行，请至少保留一个可独立驻留的 LTE 频段。")
        return excluded
    }

    private fun parseHardwareBands(sku: String, text: String): IntArray {
        val supported = supportedBands(sku)
        if (text.trim { it <= ' ' }.isEmpty()) throw IllegalArgumentException("请至少选择一个 LTE 频段。")
        val values = TreeSet<Int>()
        for (raw in text.trim { it <= ' ' }.split(Regex("[,，\\s]+")).dropLastWhile { it.isEmpty() }) {
            val token = if (raw.matches(Regex("[bB][0-9]+"))) raw.substring(1) else raw
            if (!token.matches(Regex("[0-9]+")))
                throw IllegalArgumentException("LTE 频段请填写整数或 B 编号，以逗号或空格分隔。")
            val band = try { token.toInt() }
                catch (error: NumberFormatException) { throw IllegalArgumentException("LTE 频段编号过大。") }
            if (Arrays.binarySearch(supported, band) < 0)
                throw IllegalArgumentException("频段不在 GR83Y 官方规格中：B" + band)
            values.add(band)
        }
        if (values.isEmpty()) throw IllegalArgumentException("请至少选择一个 LTE 频段。")
        return values.toIntArray()
    }

    @JvmStatic fun allowedAfterExclusion(sku: String, text: String): IntArray {
        val excluded = parseExcludedBands(sku, text)
        return GR83Y_LTE_BANDS.filter { Arrays.binarySearch(excluded, it) < 0 }.toIntArray()
    }

    @JvmStatic fun bitmap(bands: IntArray): Array<String> {
        val chunks = Array(4) { ByteArray(8) }
        for (band in bands) {
            if (band < 1 || band > 256) throw IllegalArgumentException("LTE band exceeds bitmap range")
            val bit = band - 1
            val chunk = chunks[bit / 64]
            val index = (bit % 64) / 8
            chunk[index] = (chunk[index].toInt() or (1 shl (bit % 8))).toByte()
        }
        return Array(4) { i -> chunks[i].joinToString(",") { String.format(Locale.ROOT, "%02X", it.toInt() and 0xff) } }
    }

    @JvmStatic fun normalize(value: String, bytes: Int): String {
        val parts = value.split(',')
        if (parts.size != bytes) throw IllegalArgumentException("Unexpected NV byte count")
        return parts.joinToString(",") { part ->
            val hex = part.trim { it <= ' ' }
            if (!hex.matches(Regex("[0-9A-Fa-f]{2}"))) throw IllegalArgumentException("Invalid NV hex byte")
            hex.uppercase(Locale.ROOT)
        }
    }

    @JvmStatic fun bands(chunks: Array<String>): IntArray {
        if (chunks.size != 4) throw IllegalArgumentException("Expected four LTE bitmap chunks")
        val result = ArrayList<Int>()
        for (i in chunks.indices) {
            val bytes = normalize(chunks[i], 8).split(',')
            for (j in bytes.indices) {
                val value = bytes[j].toInt(16)
                for (bit in 0 until 8)
                    if ((value and (1 shl bit)) != 0) result.add(i * 64 + j * 8 + bit + 1)
            }
        }
        return result.toIntArray()
    }
}
