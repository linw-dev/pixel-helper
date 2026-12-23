package cn.lin.wificalling

/** Conservative association of a recent CellInfo measurement with a physical channel. */
object PhysicalChannelMatch {
    @JvmStatic fun band(rat: String?, channel: Int, pci: Int, ageMs: Long, channels: List<Channel>): Int {
        if ((rat != "LTE" && rat != "NR") || channel < 0 || channel == Int.MAX_VALUE || pci < 0 ||
            pci == Int.MAX_VALUE || ageMs < 0 || ageMs > 30000) return 0
        var foundBand = 0
        var matches = 0
        for (candidate in channels) {
            if (rat == candidate.rat && channel == candidate.channel && pci == candidate.pci) {
                matches++
                foundBand = candidate.band
            }
        }
        return if (matches == 1 && foundBand > 0 && foundBand != Int.MAX_VALUE) foundBand else 0
    }

    class Channel(@JvmField val rat: String, @JvmField val channel: Int,
                  @JvmField val pci: Int, @JvmField val band: Int)
}
