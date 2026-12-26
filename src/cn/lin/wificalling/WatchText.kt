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

    fun validation(point: WatchPoint) = validation(point.validation)

    fun validation(state: Connection?) = when (state) {
        null, Connection.PENDING -> invoke("网络状态未知", "Unknown")
        Connection.OFFLINE -> invoke("未见默认网络", "No default network visible")
        Connection.PORTAL -> invoke(state.label, "Sign-in needed")
        Connection.LOCAL -> invoke(state.label, "Local only")
        Connection.WAITING -> invoke(state.label, "Not validated")
        Connection.VALID -> invoke(state.label, "Validated")
        Connection.BLOCKED -> invoke(state.label, "Restricted")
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

    fun caption(point: WatchPoint) = point.validation?.let { caption(point.route, it) }
        ?: "${voice(point)} · ${capabilities(point)}"

    fun caption(network: String, state: Connection) = when (state) {
        Connection.OFFLINE, Connection.PENDING, Connection.BLOCKED -> validation(state)
        else -> "${route(network)} · ${validation(state)}"
    }

    fun updateSummary(log: WatchLog) = when {
        log.changesUnavailable -> invoke("未能开启补记，定时采集继续", "Change log unavailable. Scheduled recording continued.")
        log.updates.size == WatchUpdate.LIMIT -> invoke("已达 ${WatchUpdate.LIMIT} 条上限", "Limit reached · ${WatchUpdate.LIMIT}")
        log.updates.size == 1 -> invoke("1 条补记", "1 update")
        else -> invoke("${log.updates.size} 条补记", "${log.updates.size} updates")
    }
}
