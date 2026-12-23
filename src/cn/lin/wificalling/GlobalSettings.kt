package cn.lin.wificalling

import android.content.Context
import android.provider.Settings
import org.json.JSONArray
import org.json.JSONObject

/** CarrierConfig uses native persistence; only temporary scan restrictions need boot replay. */
class GlobalSettings(private val context: Context) {
    private val preferences = context.getSharedPreferences("global-configuration", Context.MODE_PRIVATE)
    val enabled: Boolean get() = preferences.getBoolean("keepAfterReboot", false)
    val scanStatus: String get() = preferences.getString("scanStatus", "尚无开机补用结果。")!!
    private val boot: Int get() = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1)

    fun setEnabled(value: Boolean) {
        check(preferences.edit().putBoolean("keepAfterReboot", value).commit()) { "无法保存全局设置。" }
        if (!value) BootConfigReceiver.cancel(context)
    }

    fun needsScanReplay(): Boolean = enabled && (boot < 0 || preferences.getInt("scanBoot", -2) != boot)

    fun attempts(): Int = if (preferences.getInt("attemptBoot", -2) == boot)
        preferences.getInt("scanAttempts", 0) else 0

    fun reapplyScans(root: RootRunner, force: Boolean = false): JSONObject {
        if (!enabled || (!force && !needsScanReplay()))
            return JSONObject().put("succeeded", 0).put("failures", JSONArray())
        val result = try { RadioHistory(context, root).reapply() }
            catch (failure: Exception) {
                JSONObject().put("succeeded", 0).put("failures", JSONArray().put(failure.message ?: "读取扫描记录失败"))
            }
        val failures = result.getJSONArray("failures")
        val message = if (failures.length() == 0) "扫描范围补用完成：${result.getInt("succeeded")} 项。"
            else "扫描范围待处理：" + (0 until failures.length()).joinToString("；") { failures.getString(it) }
        val edit = preferences.edit().putString("scanStatus", message)
            .putInt("attemptBoot", boot).putInt("scanAttempts", attempts() + 1)
        if (failures.length() == 0) edit.putInt("scanBoot", boot) else edit.remove("scanBoot")
        check(edit.commit()) { "无法保存开机补用结果。" }
        return result
    }

    companion object {
        /** Activity actions and the boot job must not rewrite scan records concurrently. */
        val operationLock = Any()
    }
}
