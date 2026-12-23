package cn.lin.wificalling

import java.util.Arrays
import java.util.Locale
import java.util.TreeSet

/** Verified frequency layout: a terminated LTE EARFCN list and one NR SSB ARFCN per stack. */
object FrequencyNv {
    const val LTE_LIST_SIZE = 10
    const val LTE_ENABLE = "!LTEL3.Use Only Fixed Earfcn List"
    const val LTE_LIST = "!LTEL3.Fixed Earfcn List"
    const val LTE_PCI = "!LTEL3.Fixed PCI"
    const val LTE_END = "FF,FF,00,00"
    const val NR_ARFCN = "!NRRRC.NR_FIXED_ARFCN"
    const val NR_SCS = "!NRRRC.NR_FIXED_SCS"
    const val NR_PCI = "!NRRRM.NR_FIXED_PCID"
    const val NR_SKIP = "!NRRRM.NR_FIXED_ARFCN_PCID_SKIP_SCELL_MR"

    @JvmStatic fun requireTechnology(technology: String) {
        if (technology != "lte" && technology != "nr") throw IllegalArgumentException("频点类型必须为 LTE 或 NR")
    }
    @JvmStatic fun requireStack(stack: Int) {
        if (stack != 0 && stack != 1) throw IllegalArgumentException("基带槽位必须为 0 或 1")
    }
    @JvmStatic fun item(id: String, stack: Int): String {
        requireStack(stack)
        return if (stack == 0) id else id + "_DS"
    }
    @JvmStatic fun uint32(value: String): Long {
        val bytes = LteBandNv.normalize(value, 4).split(',')
        var result = 0L
        for (i in bytes.indices) result = result or (bytes[i].toLong(16) shl (8 * i))
        return result
    }
    @JvmStatic fun uint32(value: Long): String {
        if (value < 0 || value > 0xffffffffL) throw IllegalArgumentException("频点数值超出 uint32 范围")
        return String.format(Locale.ROOT, "%02X,%02X,%02X,%02X",
                value and 255, (value shr 8) and 255, (value shr 16) and 255, (value shr 24) and 255)
    }
    @JvmStatic fun parseChannels(technology: String, sku: String, text: String): IntArray {
        requireTechnology(technology)
        if (technology == "nr") {
            val value = text.trim { it <= ' ' }
            if (!value.matches(Regex("[0-9]+"))) throw IllegalArgumentException("请填写单个 NR SSB ARFCN 整数")
            val channel = try { value.toInt() }
                catch (error: NumberFormatException) { throw IllegalArgumentException("NR SSB ARFCN 数值过大") }
            if (channel < 1 || channel > 3279165)
                throw IllegalArgumentException("NR SSB ARFCN 范围为 1–3279165；取消限制请使用恢复原值")
            return intArrayOf(channel)
        }
        val supported = LteBandNv.supportedBands(sku)
        if (text.trim { it <= ' ' }.isEmpty()) throw IllegalArgumentException("请至少填写一个 LTE EARFCN")
        val values = TreeSet<Int>()
        for (token in text.trim { it <= ' ' }.split(Regex("[,，\\s]+")).dropLastWhile { it.isEmpty() }) {
            if (!token.matches(Regex("[0-9]+"))) throw IllegalArgumentException("LTE EARFCN 请填写整数，以逗号或空格分隔")
            val channel = try { token.toInt() }
                catch (error: NumberFormatException) { throw IllegalArgumentException("LTE EARFCN 数值过大") }
            val band = CellRadioInfo.inferredBand("LTE", channel)
            if (band == null || Arrays.binarySearch(supported, band) < 0)
                throw IllegalArgumentException("EARFCN 不在 GR83Y 已支持的 LTE 下行频段内：" + channel)
            values.add(channel)
        }
        if (values.isEmpty() || values.size > LTE_LIST_SIZE) throw IllegalArgumentException("请填写 1–10 个不同的 LTE EARFCN")
        return values.toIntArray()
    }
    @JvmStatic fun nrChannels(value: String): IntArray {
        val channel = uint32(value)
        if (channel > 3279165) throw IllegalArgumentException("NR SSB ARFCN 包含未知数值")
        return if (channel == 0L) intArrayOf() else intArrayOf(channel.toInt())
    }
    @JvmStatic fun normalizeList(values: Array<String>): Array<String> {
        if (values.size != LTE_LIST_SIZE) throw IllegalArgumentException("LTE 频点列表必须包含 index 0–9")
        return Array(LTE_LIST_SIZE) { LteBandNv.normalize(values[it], 4) }
    }
    @JvmStatic fun list(channels: IntArray): Array<String> {
        if (channels.isEmpty() || channels.size > LTE_LIST_SIZE) throw IllegalArgumentException("请填写 1–10 个 LTE EARFCN")
        val result = Array(LTE_LIST_SIZE) { LTE_END }
        for (i in channels.indices) {
            val channel = channels[i]
            if (channel < 0 || channel > 262143 || channel == 65535) throw IllegalArgumentException("LTE EARFCN 超出可写范围")
            result[i] = uint32(channel.toLong())
        }
        return result
    }
    @JvmStatic fun channels(enableValue: String, values: Array<String>): IntArray {
        val enable = LteBandNv.normalize(enableValue, 1)
        if (enable != "00" && enable != "01") throw IllegalArgumentException("LTE 频点限制开关值未知")
        val list = normalizeList(values)
        if (enable == "00") return intArrayOf()
        val channels = IntArray(LTE_LIST_SIZE)
        var count = 0
        for (value in list) {
            val channel = uint32(value)
            if (channel == 65535L) break
            if (channel > 262143) throw IllegalArgumentException("LTE 固定频点列表包含未知数值")
            channels[count++] = channel.toInt()
        }
        if (count == 0) throw IllegalArgumentException("LTE 频点限制已启用，但有效列表为空")
        return channels.copyOf(count)
    }
}
