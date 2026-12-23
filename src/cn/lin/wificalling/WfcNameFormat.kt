package cn.lin.wificalling

import org.json.JSONObject

/** The UI's format choice is independent of the carrier-name override. */
object WfcNameFormat {
    const val KEEP = 0
    const val NAME_AND_WLAN = 1
    const val NAME_ONLY = 2
    const val WLAN_ONLY = 3

    @JvmStatic
    fun selection(config: JSONObject): Int {
        val current = currentFormats(config)
        if (current[1] != current[0] || (current[2] != -1 && current[2] != current[0])) return KEEP
        return when (current[0]) {
            3 -> NAME_AND_WLAN
            0 -> NAME_ONLY
            2 -> WLAN_ONLY
            else -> KEEP
        }
    }

    @JvmStatic
    fun resolve(choice: Int, config: JSONObject): IntArray {
        // Changing only the name must preserve explicit flight-mode settings too.
        if (choice == KEEP || choice == selection(config)) return currentFormats(config)
        val index = when (choice) {
            NAME_AND_WLAN -> 3
            NAME_ONLY -> 0
            WLAN_ONLY -> 2
            else -> throw IllegalArgumentException("请选择显示格式。")
        }
        return intArrayOf(index, index, -1)
    }

    @JvmStatic
    fun includesName(formats: IntArray): Boolean = formats.indices.all { position ->
        // Android uses the ordinary voice format when the flight-mode index is -1.
        val index = if (position == 2 && formats[position] == -1) formats[0] else formats[position]
        index in intArrayOf(0, 1, 3, 4, 5, 6, 11)
    }

    private fun currentFormats(config: JSONObject): IntArray = intArrayOf(
        config.getInt(RootBridge.WFC_NAME_FORMAT),
        config.getInt(RootBridge.WFC_DATA_NAME_FORMAT),
        config.getInt(RootBridge.WFC_FLIGHT_NAME_FORMAT)
    )
}
