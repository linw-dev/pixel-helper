package cn.lin.wificalling

import android.content.Context

internal val Context.watchText get() =
    if (resources.getBoolean(R.bool.watch_english)) WatchText.EN else WatchText.ZH

/** Display labels only. Older JSONL recordings and both CSV formats keep their original values. */
internal enum class WatchText {
    ZH, EN;

    operator fun invoke(zh: String, en: String) = if (this == EN) en else zh

    fun time(ms: Long) = buildString {
        val seconds = (ms + 500) / 1000
        if (seconds >= 3600) append("${seconds / 3600} " + invoke("小时 ", "h "))
        if (seconds >= 60) append("${seconds / 60 % 60} " + invoke("分 ", "min "))
        append("${seconds % 60} " + invoke("秒", "s"))
    }

    fun label(config: WatchConfig) = if (config.networkOnly) invoke("本机网络", "Network") else config.label

    fun route(value: String) = if (this == ZH) value else when (value) {
        "移动网络" -> "Mobile"
        "无默认网络" -> "No default"
        "以太网" -> "Ethernet"
        "蓝牙网络" -> "Bluetooth"
        "其他网络", "其他" -> "Other"
        "未知" -> "Unknown"
        else -> value
    }

    fun validation(point: WatchPoint) = if (this == ZH) point.networkState else when (point.validation) {
        null, Connection.PENDING -> "Unknown"
        Connection.OFFLINE -> "No default network visible"
        Connection.PORTAL -> "Sign-in needed"
        Connection.LOCAL -> "Local only"
        Connection.WAITING -> "Not validated"
        Connection.VALID -> "Validated"
        Connection.BLOCKED -> "Restricted"
    }

    fun path(raw: String) = when (raw) {
        "跨卡" -> invoke(raw, "Cross-SIM")
        "未知" -> invoke(raw, "Unknown")
        else -> raw
    }

    fun voice(point: WatchPoint) = if (this == ZH) point.voice else when (point.registered) {
        true -> if (point.registration == "未知") "IMS registered" else "IMS · ${path(point.registration)}"
        false -> "IMS unregistered"
        null -> "IMS unknown"
    }

    private fun available(flag: Boolean?) = when (flag) {
        true -> "available"
        false -> "unavailable"
        null -> "unknown"
    }

    fun capabilities(point: WatchPoint) = if (this == ZH) point.capabilities else
        "Wi-Fi voice ${available(point.wifi)} · Cross-SIM ${available(point.cross)}"

    fun caption(point: WatchPoint) = when (point.validation) {
        null -> "${voice(point)} · ${capabilities(point)}"
        Connection.OFFLINE, Connection.PENDING -> validation(point)
        else -> "${route(point.route)} · ${validation(point)}"
    }
}
