package cn.lin.wificalling

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import org.json.JSONObject
import java.util.Locale

private fun batteryStatus(status: Int) = when (status) {
    BatteryManager.BATTERY_STATUS_CHARGING -> "正在充电"
    BatteryManager.BATTERY_STATUS_DISCHARGING -> "正在放电"
    BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "未充电"
    BatteryManager.BATTERY_STATUS_FULL -> "已充满"
    else -> "状态未知"
}

private fun firmware() = linkedMapOf(
    "系统版本" to "Android ${Build.VERSION.RELEASE} · API ${Build.VERSION.SDK_INT}",
    "内部版本" to Build.DISPLAY,
    "安全补丁" to Build.VERSION.SECURITY_PATCH,
    "基带" to (Build.getRadioVersion()?.split(',')?.distinct()?.joinToString("\n") ?: "未知"),
    "SKU" to Build.SKU
)

internal fun MainActivity.renderDevice() {
    val prefs = getSharedPreferences("maintenance", Context.MODE_PRIVATE)
    val now = System.currentTimeMillis()
    val manager = getSystemService(BatteryManager::class.java)
    val state = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    val power = getSystemService(PowerManager::class.java)
    val battery = card(0)
    toolSectionHeader(battery, "电池与充电", "刷新") { render() }
    val level = manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
    val status = manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_STATUS)
    val remaining = manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)
    val current = manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
    val percentage = if (level in 0..100) "$level%" else "—"
    battery.addView(bold("$percentage  ·  ${batteryStatus(status)}", 23), fill(4, 8))
    if (state?.hasExtra(BatteryManager.EXTRA_TEMPERATURE) == true)
        value(battery, "电池温度", "${state.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10.0} °C")
    if (state?.hasExtra(BatteryManager.EXTRA_VOLTAGE) == true)
        value(battery, "电池电压", "${state.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0)} mV")
    if (current != Int.MIN_VALUE) value(battery, "瞬时电流", "${current / 1000} mA")
    if (remaining > 0) value(battery, "剩余电量", "${remaining / 1000} mAh")
    if (Build.VERSION.SDK_INT >= 34 && state?.hasExtra(BatteryManager.EXTRA_CYCLE_COUNT) == true)
        value(battery, "系统循环计数", state.getIntExtra(BatteryManager.EXTRA_CYCLE_COUNT, 0).toString())
    value(battery, "省电模式", if (power.isPowerSaveMode) "已开启" else "未开启")
    value(battery, "助手电池优化", if (power.isIgnoringBatteryOptimizations(packageName)) "不受限制" else "系统管理")
    val elapsed = SystemClock.elapsedRealtime()
    val boot = Settings.Global.getInt(contentResolver, Settings.Global.BOOT_COUNT, -1)
    val saved = prefs.getLong("powerElapsed", -1)
    val sameBoot = boot >= 0 && prefs.getInt("powerBoot", -2) == boot
    if (sameBoot && saved in 0 until elapsed && level in 0..100) {
        val before = prefs.getInt("level", -1)
        val previous = prefs.getInt("remaining", -1)
        val amount = if (previous > 0 && remaining > 0) " · ${(remaining - previous) / 1000} mAh" else ""
        paragraph(battery, "过去 ${span(elapsed - saved)} 电量从 $before% 到 $percentage$amount。期间充电也会计入净变化。", SKY)
    }
    if (level in 0..100 && boot >= 0) addButton(battery, "记下当前电量", false) {
        prefs.edit().putLong("powerElapsed", elapsed).putInt("powerBoot", boot).putInt("level", level)
            .putInt("remaining", remaining).apply()
        message("已记下 $percentage，稍后刷新可看净变化。重启后基准失效。", false)
    }
    clickableRow(battery, "充电优化与耗电明细", "系统电池页") { openSystem("android.intent.action.POWER_USAGE_SUMMARY") }
    page.addView(battery)

    val access = card()
    toolSectionHeader(access, "Root 只读检查", "检查") { deviceProbe() }
    val facts = deviceFacts
    if (facts == null) paragraph(access, "通过直接 Root 核对授权、NetProxy 模块、充电阈值与容量读数。不会改动内核、模块或基带。")
    else {
        paragraph(access, "${displayTime(facts.getLong("at"))} · 直接 Root 已确认", GREEN)
        value(access, "NetProxy 模块", facts.optString("module", "未找到"))
        val capacity = facts.optInt("charge_full")
        val design = facts.optInt("charge_full_design")
        if (capacity > 0) value(access, "满充容量", "${capacity / 1000} mAh")
        if (design > 0) value(access, "设计容量", "${design / 1000} mAh")
        if (design > 0 && capacity > 0)
            value(access, "两者比值 · 仅参考", String.format(Locale.ROOT, "%.1f%%", capacity * 100.0 / design))
        if (facts.has("cycle_count")) value(access, "内核循环计数", facts.getString("cycle_count"))
        val limit = facts.optInt("charge_control_end_threshold", -1)
        value(access, "标准停止阈值", if (limit in 0..100) "$limit%" else "未读取到")
        paragraph(access, "容量为内核估算值。充电阈值由系统与设备保护策略共同管理，本页只读。")
    }
    clickableRow(access, "设备与权限", "功能支持范围", this::showDeviceSupport)
    page.addView(access)

    val updates = card()
    heading(updates, "OTA 兼容性")
    val previous = prefs.getString("firmware", null)?.let(::JSONObject)
    val snapshot = firmware()
    if (previous != null) paragraph(updates, "与 ${displayTime(prefs.getLong("firmwareAt", 0), true)} 的基准对比。")
    for ((name, observed) in snapshot) {
        val old = previous?.optString(name)
        value(updates, name, observed, if (old != null && old != observed) WARN else INK)
        if (old != null && old != observed) paragraph(updates, "原值  $old", WARN)
    }
    val issue = modemDeviceIssue()
    paragraph(updates, issue ?: "机型与固件在支持范围内。LTE 写入还需核对 SKU 和授权。", if (issue != null) WARN else GREEN)
    if (issue != null) paragraph(updates, "当前适配的基带为 ${ModemNvBridge.VERIFIED_BASEBAND}。")
    if (globalSettings.enabled) paragraph(updates, "重启保留已开启。${globalSettings.scanStatus}")
    paragraph(updates, "升级后重新检查 Root、代理和通话状态。记录版本只用于对照，不能回退系统。")
    addButton(updates, if (previous == null) "保存升级前基准" else "更新版本基准", false) {
        fun save() {
            prefs.edit().putString("firmware", JSONObject(snapshot).toString()).putLong("firmwareAt", now).apply()
            render()
        }
        if (previous == null) save() else AlertDialog.Builder(this).setTitle("使用当前版本覆盖旧基准？")
            .setNegativeButton("取消", null).setPositiveButton("更新") { _, _ -> save() }.show()
    }
    listRow(updates, R.drawable.ic_history, "修改与恢复", "原值备份", this::openRecovery)
    listRow(updates, R.drawable.ic_settings, "系统更新", "查看系统页面") { openSystem("android.settings.SYSTEM_UPDATE_SETTINGS") }
    page.addView(updates)
}

private fun MainActivity.deviceProbe() {
    deviceFacts = null
    runRead("通过直接 Root 核对设备能力…", {
        val output = RootRunner(this).run(false, """
            [ "$(id -u)" = 0 ] || exit 1
            for item in charge_full charge_full_design charge_control_end_threshold cycle_count; do
                path=/sys/class/power_supply/battery/${'$'}item
                if [ -r "${'$'}path" ]; then echo "${'$'}item=$(cat "${'$'}path" 2>/dev/null)"; fi
            done
            if [ -f /data/adb/modules/netproxy/module.prop ]; then
                if [ -f /data/adb/modules/netproxy/disable ]; then echo module=disabled; else echo module=present; fi
            fi
        """.trimIndent())
        val facts = JSONObject().put("at", System.currentTimeMillis())
        for (line in output.lines()) {
            val key = line.substringBefore("=")
            val value = line.substringAfter("=")
            if (key == "module") facts.put("module", if (value == "disabled") "已标记停用" else "已安装")
            else value.toIntOrNull()?.let { facts.put(key, it) }
        }
        facts
    }, { deviceFacts = it })
}
