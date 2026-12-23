package cn.lin.wificalling

/** The four mode numbers match the converter tabs. A band opens its read-only reference instead. */
internal data class SpectrumHit(
    val title: String, val detail: String, val mode: Int, val input: String? = null, val band: Int? = null
)

internal object SpectrumSearch {
    private val bandPattern = Regex("([bn])\\s*([0-9]{1,3})")
    private val numberPattern = Regex("(lte|earfcn|nr|nr-?arfcn|gscn|mhz)?\\s*([0-9]{1,7}(?:\\.[0-9]{1,3})?)\\s*(mhz|gscn)?")

    fun find(query: String): List<SpectrumHit> {
        val key = query.trim().lowercase()
        when (key) {
            "" -> return emptyList()
            "earfcn", "lte" -> return listOf(SpectrumHit("LTE 下行频点", "输入 EARFCN", 0))
            "nr", "nr-arfcn", "nrarfcn" -> return listOf(SpectrumHit("5G NR 频点", "输入 NR-ARFCN", 1))
            "mhz" -> return listOf(SpectrumHit("反查频点", "输入 MHz", 2))
            "gscn" -> return listOf(SpectrumHit("同步栅格换算", "输入 GSCN", 3))
        }
        bandPattern.matchEntire(key)?.let { band ->
            val lte = band.groupValues[1] == "b"
            val number = band.groupValues[2].toInt()
            val range = RadioSpectrum.downlink(lte, number) ?: return emptyList()
            val name = if (lte) "LTE B$number" else "5G n$number"
            return listOf(SpectrumHit(name, range.mhz, if (lte) 0 else 1, band = number))
        }

        val (prefix, raw, suffix) = numberPattern.matchEntire(key)?.destructured ?: return emptyList()
        if (prefix.isNotEmpty() && suffix.isNotEmpty()) return emptyList()
        val unit = prefix.ifEmpty { suffix }
        val number = raw.toIntOrNull()
        val hits = mutableListOf<SpectrumHit>()
        if (number != null) {
            if (unit == "lte" || unit == "earfcn" || unit.isEmpty()) RadioSpectrum.lte(number)?.let { band ->
                val mhz = RadioSpectrum.formatMhz(band.frequency(number))
                hits.add(SpectrumHit("LTE B${band.number} · $number", "$mhz MHz", 0, number.toString()))
            }
            if (unit.startsWith("nr") || (unit.isEmpty() && number >= 100000)) {
                RadioSpectrum.nrFrequency(number)?.let { khz ->
                    hits.add(SpectrumHit("NR-ARFCN $number", "${RadioSpectrum.formatMhz(khz)} MHz", 1, number.toString()))
                }
            }
            if (unit == "gscn" || unit.isEmpty()) RadioSpectrum.syncKhz(number)?.let { khz ->
                val detail = if (number == 2) "保留值" else "${RadioSpectrum.formatMhz(khz)} MHz"
                hits.add(SpectrumHit("GSCN $number", detail, 3, number.toString()))
            }
        }
        if (unit == "mhz" || unit.isEmpty()) RadioSpectrum.parseMhz(raw)?.let { khz ->
            val frequency = RadioSpectrum.formatMhz(khz)
            hits.add(SpectrumHit("$frequency MHz", "反查频点", 2, frequency))
        }
        return hits
    }
}
