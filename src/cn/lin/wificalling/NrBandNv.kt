package cn.lin.wificalling

import java.util.Arrays
import java.util.Locale

/** Verified g5400c layout: counted 60-entry SA lists and two 44-entry NSA instances. */
object NrBandNv {
    const val LIST_SIZE = 60
    const val NSA_LIST_SIZE = 44
    const val NSA_TOTAL_SIZE = NSA_LIST_SIZE * 2
    const val MANUAL_LIST = "!NRRRC.MANUAL_NR_BAND_LIST"
    const val MANUAL_COUNT = "!NRRRC.NUM_MANUAL_NR_BAND_LIST"
    const val SUPPORTED_LIST = "!NRRRC.SUPPORTED_NR_BAND_LIST"
    const val SUPPORTED_COUNT = "!NRRRC.NUM_SUPPORTED_NR_BAND_LIST"
    const val NSA_DEFAULT_LIST = "!NRRRC_SVC_MENU_NSA_NR_BAND_LIST"
    const val NSA_DEFAULT_COUNT = "!NRRRC_NUM_SVC_MENU_NSA_NR_BAND_LIST"
    const val NSA_ENABLE = "!LTE.NR Manual Band Enable/Disable"
    const val NSA_MANUAL_LIST = "!LTE.NR Manual Band List"

    @JvmStatic fun item(id: String, stack: Int): String {
        requireStack(stack)
        return if (stack == 0) id else id + "_DS"
    }

    @JvmStatic fun requireStack(stack: Int) {
        if (stack != 0 && stack != 1) throw IllegalArgumentException("基带槽位必须为 0 或 1")
    }

    @JvmStatic fun nsaIndex(stack: Int, index: Int): Int {
        requireStack(stack)
        if (index < 0 || index >= NSA_LIST_SIZE) throw IllegalArgumentException("NSA 槽位内 index 必须为 0–43")
        return stack * NSA_LIST_SIZE + index
    }

    @JvmStatic fun uint16(value: String): Int {
        val bytes = LteBandNv.normalize(value, 2).split(',')
        return bytes[0].toInt(16) or (bytes[1].toInt(16) shl 8)
    }

    @JvmStatic fun uint16(value: Int): String {
        if (value < 0 || value > 65535) throw IllegalArgumentException("NR 数值超出 uint16 范围")
        return String.format(Locale.ROOT, "%02X,%02X", value and 255, value shr 8)
    }

    @JvmStatic fun normalizeList(values: Array<String>): Array<String> = normalizeList(values, LIST_SIZE)
    @JvmStatic fun normalizeList(values: Array<String>, size: Int): Array<String> {
        if (values.size != size) throw IllegalArgumentException("NR 列表长度必须为 " + size)
        return Array(size) { LteBandNv.normalize(values[it], 2) }
    }

    @JvmStatic fun bands(countValue: String, values: Array<String>): IntArray {
        val list = normalizeList(values)
        val count = uint16(countValue)
        if (count > LIST_SIZE) throw IllegalArgumentException("NR 频段数量超出列表长度")
        return countedBands(list, count)
    }

    @JvmStatic fun nsaBands(enableValue: String, values: Array<String>): IntArray {
        val enable = LteBandNv.normalize(enableValue, 1)
        if (enable != "00" && enable != "01") throw IllegalArgumentException("NSA 手动频段开关值未知")
        val list = normalizeList(values, NSA_LIST_SIZE)
        if (enable == "00") return intArrayOf()
        // This firmware's engineering-menu getter scans all 44 entries and skips zero slots.
        val selected = list.filter { uint16(it) != 0 }.toTypedArray()
        if (selected.isEmpty()) throw IllegalArgumentException("NSA 手动列表为空")
        return countedBands(selected, selected.size)
    }

    private fun countedBands(list: Array<String>, count: Int): IntArray {
        if (count == 0) return intArrayOf()
        val text = (0 until count).joinToString(",") { uint16(list[it]).toString() }
        val result = RadioSelection.parse("", "", text, "")[0].bands
        if (result.size != count) throw IllegalArgumentException("NR 有效频段列表包含重复项")
        return result
    }

    @JvmStatic fun parseAllowedBands(text: String, supported: IntArray): IntArray {
        val requested = RadioSelection.parse("", "", text, "")[0].bands
        val sorted = supported.clone()
        Arrays.sort(sorted)
        for (band in requested) {
            if (Arrays.binarySearch(sorted, band) < 0)
                throw IllegalArgumentException("频段不在当前槽位的默认列表中：n" + band)
        }
        return requested
    }

    @JvmStatic fun list(bands: IntArray): Array<String> = list(bands, false)
    @JvmStatic fun list(bands: IntArray, nsa: Boolean): Array<String> {
        val size = if (nsa) NSA_LIST_SIZE else LIST_SIZE
        if (bands.size > size) throw IllegalArgumentException("NR 频段数量超出列表长度")
        val values = Array(size) { "00,00" }
        for (i in bands.indices) values[i] = uint16(bands[i])
        if (nsa) nsaBands("01", values) else bands(uint16(bands.size), values)
        return values
    }
}
