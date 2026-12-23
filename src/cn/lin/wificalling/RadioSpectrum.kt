package cn.lin.wificalling

/**
 * Display-only channel plans. Units are always kHz, so a reverse lookup never rounds onto a
 * different channel. Based on 3GPP TS 36.101 table 5.7.3-1 and TS 38.104 section 5.4.2.
 */
object RadioSpectrum {
    data class LteBand(val number: Int, val first: Int, val last: Int, val baseKhz: Int) {
        fun contains(channel: Int) = channel in first..last
        fun frequency(channel: Int): Int {
            require(contains(channel))
            return baseKhz + 100 * (channel - first)
        }
        fun channel(khz: Int): Int? {
            if (khz < baseKhz || khz > frequency(last) || (khz - baseKhz) % 100 != 0) return null
            return first + (khz - baseKhz) / 100
        }
    }

    // Android's LTE scan bands plus supplemental downlink B29 for display only.
    private val lteBands = listOf(
        LteBand(1, 0, 599, 2110000), LteBand(2, 600, 1199, 1930000),
        LteBand(3, 1200, 1949, 1805000), LteBand(4, 1950, 2399, 2110000),
        LteBand(5, 2400, 2649, 869000), LteBand(6, 2650, 2749, 875000),
        LteBand(7, 2750, 3449, 2620000), LteBand(8, 3450, 3799, 925000),
        LteBand(9, 3800, 4149, 1844900), LteBand(10, 4150, 4749, 2110000),
        LteBand(11, 4750, 4949, 1475900), LteBand(12, 5010, 5179, 729000),
        LteBand(13, 5180, 5279, 746000), LteBand(14, 5280, 5379, 758000),
        LteBand(17, 5730, 5849, 734000), LteBand(18, 5850, 5999, 860000),
        LteBand(19, 6000, 6149, 875000), LteBand(20, 6150, 6449, 791000),
        LteBand(21, 6450, 6599, 1495900), LteBand(22, 6600, 7399, 3510000),
        LteBand(23, 7500, 7699, 2180000), LteBand(24, 7700, 8039, 1525000),
        LteBand(25, 8040, 8689, 1930000), LteBand(26, 8690, 9039, 859000),
        LteBand(27, 9040, 9209, 852000), LteBand(28, 9210, 9659, 758000),
        LteBand(29, 9660, 9769, 717000), LteBand(30, 9770, 9869, 2350000),
        LteBand(31, 9870, 9919, 462500), LteBand(33, 36000, 36199, 1900000),
        LteBand(34, 36200, 36349, 2010000), LteBand(35, 36350, 36949, 1850000),
        LteBand(36, 36950, 37549, 1930000), LteBand(37, 37550, 37749, 1910000),
        LteBand(38, 37750, 38249, 2570000), LteBand(39, 38250, 38649, 1880000),
        LteBand(40, 38650, 39649, 2300000), LteBand(41, 39650, 41589, 2496000),
        LteBand(42, 41590, 43589, 3400000), LteBand(43, 43590, 45589, 3600000),
        LteBand(44, 45590, 46589, 703000), LteBand(45, 46590, 46789, 1447000),
        LteBand(46, 46790, 54539, 5150000), LteBand(47, 54540, 55239, 5855000),
        LteBand(48, 55240, 56739, 3550000), LteBand(49, 56740, 58239, 3550000),
        LteBand(50, 58240, 59089, 1432000), LteBand(51, 59090, 59139, 1427000),
        LteBand(52, 59140, 60139, 3300000), LteBand(53, 60140, 60254, 2483500),
        LteBand(65, 65536, 66435, 2110000), LteBand(66, 66436, 67335, 2110000),
        LteBand(68, 67536, 67835, 753000), LteBand(70, 68336, 68585, 1995000),
        LteBand(71, 68586, 68935, 617000), LteBand(72, 68936, 68985, 461000),
        LteBand(73, 68986, 69035, 460000), LteBand(74, 69036, 69465, 1475000),
        LteBand(85, 70366, 70545, 728000), LteBand(87, 70546, 70595, 420000),
        LteBand(88, 70596, 70645, 422000)
    )

    @JvmStatic fun lte(channel: Int) = lteBands.firstOrNull { it.contains(channel) }

    @JvmStatic fun lteAt(khz: Int) = lteBands.mapNotNull { band ->
        band.channel(khz)?.let { band.number to it }
    }.toMap()

    @JvmStatic fun nrFrequency(channel: Int): Int? = when (channel) {
        in 0..599999 -> channel * 5
        in 600000..2016666 -> 3000000 + (channel - 600000) * 15
        in 2016667..3279165 -> 24250080 + (channel - 2016667) * 60
        else -> null
    }

    @JvmStatic fun nrChannel(khz: Int): Int? {
        val channel = when (khz) {
            in 0..2999995 -> khz / 5
            in 3000000..24249990 -> 600000 + (khz - 3000000) / 15
            in 24250080..99999960 -> 2016667 + (khz - 24250080) / 60
            else -> return null
        }
        return channel.takeIf { nrFrequency(it) == khz }
    }

    // TS 38.104 table 5.4.3.1-1, ordinary global synchronization raster (>3 MHz bandwidth).
    // Excludes the separate 3 MHz/special rasters. Never round a measured carrier to an SSB.
    @JvmStatic fun syncKhz(gscn: Int): Int? = when (gscn) {
        in 2..7498 -> {
            val n = (gscn + 1) / 3
            val m = 3 + 2 * (gscn - 3 * n)
            n * 1200 + m * 50
        }
        in 7499..22255 -> 3000000 + (gscn - 7499) * 1440
        in 22256..26639 -> 24250080 + (gscn - 22256) * 17280
        else -> null
    }

    @JvmStatic fun gscn(khz: Int): Int? {
        val number = when (khz) {
            in 1250..2999999 -> {
                val n = khz / 1200
                val m = khz % 1200 / 50
                3 * n + (m - 3) / 2
            }
            in 3000000..24250079 -> 7499 + (khz - 3000000) / 1440
            in 24250080..100000000 -> 22256 + (khz - 24250080) / 17280
            else -> return null
        }
        return number.takeIf { syncKhz(it) == khz }
    }

    // Downlink frequency spans for the Android 36 NR band set. Do not infer a serving band
    // or an SSB from these: bands overlap and their channel / sync rasters differ.
    private val nrSpans = mapOf(
        1 to 422000..434000, 2 to 386000..398000, 3 to 361000..376000,
        5 to 173800..178800, 7 to 524000..538000, 8 to 185000..192000,
        12 to 145800..149200, 14 to 151600..153600, 18 to 172000..175000,
        20 to 158200..164200, 25 to 386000..399000, 26 to 171800..178800,
        28 to 151600..160600, 29 to 143400..145600, 30 to 470000..472000,
        34 to 402000..405000, 38 to 514000..524000, 39 to 376000..384000,
        40 to 460000..480000, 41 to 499200..537999, 46 to 743334..795000,
        48 to 636667..646666, 50 to 286400..303400, 51 to 285400..286400,
        53 to 496700..499000, 65 to 422000..440000, 66 to 422000..440000,
        70 to 399000..404000, 71 to 123400..130400, 74 to 295000..303600,
        75 to 286400..303400, 76 to 285400..286400, 77 to 620000..680000,
        78 to 620000..653333, 79 to 693334..733333, 90 to 499200..538000,
        91 to 285400..286400, 92 to 286400..303400, 93 to 285400..286400,
        94 to 286400..303400, 96 to 795000..875000,
        257 to 2054166..2104165, 258 to 2016667..2070832,
        260 to 2229166..2279165, 261 to 2070833..2084999
    )

    @JvmStatic fun nrCandidates(channel: Int) = nrSpans.filterValues { channel in it }.keys

    data class Downlink(val channels: IntRange, val lowKhz: Int, val highKhz: Int) {
        val mhz get() = "${formatMhz(lowKhz)} – ${formatMhz(highKhz)} MHz"
    }

    fun downlink(lte: Boolean, number: Int): Downlink? {
        if (lte) {
            val band = lteBands.firstOrNull { it.number == number } ?: return null
            return Downlink(band.first..band.last, band.baseKhz, band.frequency(band.last))
        }
        val span = nrSpans[number] ?: return null
        return Downlink(span, checkNotNull(nrFrequency(span.first)), checkNotNull(nrFrequency(span.last)))
    }

    @JvmStatic fun parseMhz(text: String): Int? {
        val parts = text.trim().split('.')
        if (parts.size > 2 || parts[0].length !in 1..5 || parts.any { !it.all(Char::isDigit) }) return null
        val fraction = parts.getOrNull(1).orEmpty()
        if (fraction.length > 3) return null
        return parts[0].toInt() * 1000 + fraction.padEnd(3, '0').toInt()
    }

    @JvmStatic fun formatMhz(khz: Int): String {
        val remainder = (khz % 1000).toString().padStart(3, '0').trimEnd('0')
        return (khz / 1000).toString() + if (remainder.isEmpty()) "" else ".$remainder"
    }
}
