package cn.lin.wificalling

/**
 * Display-only radio interpretation; these estimates do not describe throughput or modem support.
 * LTE ranges follow 3GPP TS 36.101 table 5.7.3-1 and Android SDK 36. Only bands accepted
 * by RadioSelection are included. The result must be labelled "由频点推算".
 * Reference levels are Android SDK 36 defaults; carriers may use other thresholds.
 * Quality uses reported RSRQ/SINR, never substitutes RSRP for quality.
 */
object CellRadioInfo {
    private val LTE_RSRP = intArrayOf(-128, -118, -108, -98)
    private val LTE_RSRQ = intArrayOf(-20, -17, -14, -11)
    private val LTE_SINR = intArrayOf(-3, 1, 5, 13)
    private val NR_RSRP = intArrayOf(-110, -90, -80, -65)
    private val NR_RSRQ = intArrayOf(-31, -19, -7, 6)
    private val NR_SINR = intArrayOf(-5, 5, 15, 30)

    @JvmStatic fun inferredBand(rat: String?, channel: Int?): Int? {
        if (rat != "LTE" || channel == null) return null
        // The display calculator also knows B29. Never feed supplemental-only B29 to a scan.
        return RadioSpectrum.lte(channel)?.number?.takeUnless { it == 29 }
    }

    /** Only flag a contradiction with a single known downlink band. Never infer a replacement. */
    @JvmStatic fun conflictingRange(rat: String, band: Int?, channel: Int?): IntRange? {
        if (band == null || channel == null || rat != "LTE" && rat != "NR") return null
        val range = RadioSpectrum.downlink(rat == "LTE", band)?.channels ?: return null
        return range.takeUnless { channel in it }
    }

    /** Returns -1 if unavailable/unsupported, otherwise 0 (very weak) through 4 (excellent). */
    @JvmStatic fun strengthLevel(rat: String?, rsrp: Int?): Int = when (rat) {
        "LTE" -> level(rsrp, -140, -44, LTE_RSRP)
        "NR" -> level(rsrp, -156, -31, NR_RSRP)
        else -> -1
    }

    /** Uses the lower of available quality levels, without substituting RSRP for quality. */
    @JvmStatic fun qualityLevel(rat: String?, rsrq: Int?, sinr: Int?): Int {
        val rq: Int
        val snr: Int
        when (rat) {
            "LTE" -> { rq = level(rsrq, -34, 3, LTE_RSRQ); snr = level(sinr, -20, 30, LTE_SINR) }
            "NR" -> { rq = level(rsrq, -43, 20, NR_RSRQ); snr = level(sinr, -23, 40, NR_SINR) }
            else -> return -1
        }
        if (rq < 0) return snr
        if (snr < 0) return rq
        return minOf(rq, snr)
    }

    @JvmStatic fun strengthLabel(level: Int): String =
        if (level < 0) "未上报" else arrayOf("很弱", "较弱", "一般", "良好", "优秀")[level]

    @JvmStatic fun qualityLabel(level: Int): String =
        if (level < 0) "未上报" else arrayOf("很差", "较差", "一般", "良好", "优秀")[level]

    private fun level(value: Int?, min: Int, max: Int, thresholds: IntArray): Int {
        if (value == null || value < min || value > max) return -1
        var result = 0
        for (threshold in thresholds) if (value >= threshold) result++
        return result
    }
}
