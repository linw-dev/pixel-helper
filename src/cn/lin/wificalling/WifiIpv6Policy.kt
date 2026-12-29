package cn.lin.wificalling

/** Only a manual choice can change wlan0. A null target releases this helper's override. */
enum class WifiIpv6Mode(val enabled: Boolean?) {
    SYSTEM(null), ON(true), OFF(false);

    companion object {
        // A legacy linked preference never counts as an explicit manual choice.
        fun restored(linked: Boolean, manual: Boolean?): WifiIpv6Mode = when {
            linked || manual == null -> SYSTEM
            manual -> ON
            else -> OFF
        }

        fun recorded(name: String): WifiIpv6Mode? = entries.firstOrNull { it.name == name }
    }
}
