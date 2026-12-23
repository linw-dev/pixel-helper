package cn.lin.wificalling

import java.util.Arrays
import java.util.TreeSet
import java.util.regex.Pattern

/** Input for Android's system-selection scan restrictions, not a serving-cell lock. */
object RadioSelection {
    private val separators = Pattern.compile("[,，\\s]+")
    private val digits = Regex("[0-9]+")
    private val lteNumber = Regex("[bB][0-9]+")
    private val nrNumber = Regex("[nN][0-9]+")

    // Bands defined by Android SDK 36, not a claim about this phone's RF support.
    private val LTE_BANDS = intArrayOf(1,2,3,4,5,6,7,8,9,10,11,12,13,14,17,18,19,
        20,21,22,23,24,25,26,27,28,30,31,33,34,35,36,37,38,39,40,41,42,43,44,
        45,46,47,48,49,50,51,52,53,65,66,68,70,71,72,73,74,85,87,88)
    private val NR_BANDS = intArrayOf(1,2,3,5,7,8,12,14,18,20,25,26,28,29,30,
        34,38,39,40,41,46,48,50,51,53,65,66,70,71,74,75,76,77,78,79,80,81,
        82,83,84,86,89,90,91,92,93,94,95,96,257,258,260,261)

    fun availableBands(lte: Boolean) = (if (lte) LTE_BANDS else NR_BANDS).copyOf()

    fun parseBands(text: String, lte: Boolean): IntArray = numbers(text, true, lte)

    class Entry(@JvmField val accessNetwork: Int, @JvmField val bands: IntArray, @JvmField val channels: IntArray) {
        val lte get() = accessNetwork == 3
        val technology get() = if (lte) "LTE" else "5G NR"
        val label get() = bands.joinToString(", ") { if (lte) "B$it" else "n$it" }
        val range get() = if (channels.isEmpty()) "不限频点" else channels.joinToString(", ")

        /** Advisory only. A downlink span is not proof of a supported raster or device capability. */
        fun mismatch(): String? {
            for (channel in channels) {
                if (lte) {
                    val band = RadioSpectrum.lte(channel)
                        ?: return "未收录 EARFCN $channel 的下行范围，请核对。"
                    if (band.number !in bands) return "EARFCN $channel 属于 B${band.number}，与选中频段不符。"
                } else {
                    val candidates = RadioSpectrum.nrCandidates(channel)
                    if (candidates.none { it in bands })
                        return "NR-ARFCN $channel 未匹配选中频段的已知下行范围，请核对。"
                }
            }
            return null
        }
    }

    @JvmStatic fun parse(lteBands: String, lteChannels: String, nrBands: String, nrChannels: String): MutableList<Entry> {
        val entries = ArrayList<Entry>()
        add(entries, 3, lteBands, lteChannels)
        add(entries, 6, nrBands, nrChannels)
        if (entries.isEmpty()) throw IllegalArgumentException("请至少填写一个频段或频点；取消限制请用“恢复自动选择”。")
        return entries
    }

    private fun add(entries: MutableList<Entry>, network: Int, bandText: String, channelText: String) {
        val lte = network == 3
        val bands = numbers(bandText, true, lte)
        val channels = numbers(channelText, false, lte)
        if (channels.isNotEmpty() && bands.isEmpty())
            throw IllegalArgumentException((if (lte) "LTE" else "5G NR") + "填写频点时必须同时填写对应频段，否则系统可能忽略频点。")
        if (bands.isNotEmpty() || channels.isNotEmpty()) entries.add(Entry(network, bands, channels))
    }

    private fun numbers(text: String, band: Boolean, lte: Boolean): IntArray {
        val trimmed = text.trim { it <= ' ' }
        if (trimmed.isEmpty()) return intArrayOf()
        val label = (if (lte) "LTE " else "5G NR ") + if (band) "频段" else "频点"
        val values = TreeSet<Int>()
        for (part in separators.split(trimmed)) {
            var token = part
            if (band && token.matches(if (lte) lteNumber else nrNumber)) token = token.substring(1)
            if (!token.matches(digits)) throw IllegalArgumentException(label + "请用整数，以逗号或空格分隔。")
            val value = try { token.toInt() }
                catch (e: NumberFormatException) { throw IllegalArgumentException(label + "数值过大。") }
            if (band) {
                if (Arrays.binarySearch(if (lte) LTE_BANDS else NR_BANDS, value) < 0)
                    throw IllegalArgumentException(label + "不在当前 Android 接口的频段列表中：" + value)
            } else if (value > if (lte) 262143 else 3279165) {
                throw IllegalArgumentException(label + "超出范围：" + if (lte) "0–262143 EARFCN" else "0–3279165 NR-ARFCN")
            }
            values.add(value)
        }
        if (values.isEmpty()) throw IllegalArgumentException(label + "不能为空分隔符。")
        return values.toIntArray()
    }
}
