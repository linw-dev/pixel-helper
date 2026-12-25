package cn.lin.wificalling

import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal fun displayTime(at: Long, day: Boolean = false): String =
    SimpleDateFormat(if (day) "MM-dd HH:mm:ss" else "HH:mm:ss", Locale.getDefault()).format(Date(at))

internal fun JSONArray.objects() = List(length()) { getJSONObject(it) }

internal fun JSONObject.measurement(key: String): Int? =
    (opt(key) as? Number)?.toInt()?.takeUnless { it == Int.MAX_VALUE }

// The registration flag and the MmTel path come from separate Android calls.
// Only attribute a path to an active registration when both are known.
internal val JSONObject.activeImsPath: String?
    get() = if (opt("imsRegistered") == true) imsPath(measurement("technology")) else null

private fun imsPath(value: Int?) = when (value) {
    0 -> "LTE"
    1 -> "WLAN"
    2 -> "跨卡"
    3 -> "5G NR"
    4 -> "3G"
    else -> null
}

internal val JSONObject?.imsPathLabel: String
    get() = if (this?.opt("imsRegistered") == false) "未注册" else this?.activeImsPath ?: "未知"
