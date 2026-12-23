package cn.lin.wificalling

/** Shared presentation rules, independent of Android so radio edge cases can be tested. */
object CellPresentation {
    @JvmStatic fun role(connection: String?, registered: Boolean): Int = when {
        connection == "primary" -> 0
        connection == "secondary" -> 1
        registered -> 2
        connection == "none" -> 3
        else -> 4
    }

    @JvmStatic fun roleLabel(connection: String?, registered: Boolean): String =
        arrayOf("主服务小区", "辅服务小区", "已注册小区", "邻区", "关系未上报")[role(connection, registered)]

    @JvmStatic fun metric(value: Int?, unit: String): String {
        if (value == null || value == Int.MAX_VALUE) return "未上报"
        return value.toString() + if (unit.isEmpty()) "" else " $unit"
    }

    @JvmStatic fun age(sampleAgeMs: Long): String {
        if (sampleAgeMs < 0) return "未上报"
        val seconds = sampleAgeMs / 1000
        return if (seconds < 1) "不足 1 秒" else "$seconds 秒前"
    }
}
