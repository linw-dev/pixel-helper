package cn.lin.wificalling

import android.content.res.Resources
import android.os.IBinder
import android.os.PersistableBundle
import android.os.Process
import android.os.SystemClock
import android.telephony.SubscriptionInfo
import android.telephony.TelephonyManager
import org.json.JSONArray
import org.json.JSONObject
import java.lang.reflect.InvocationTargetException
import kotlin.system.exitProcess

/** Runs under app_process as system UID 1000 or Shizuku Shell UID 2000. */
object RootBridge {
    const val BLOCK_WITHOUT_WWAN = "qns.block_iwlan_in_international_roaming_without_wwan_bool"
    const val DEFAULT_ROAMING = "carrier_default_wfc_ims_roaming_enabled_bool"
    const val WFC_AVAILABLE = "carrier_wfc_ims_available_bool"
    const val WFC_NAME_FORMAT = "wfc_spn_format_idx_int"
    const val WFC_DATA_NAME_FORMAT = "wfc_data_spn_format_idx_int"
    const val WFC_FLIGHT_NAME_FORMAT = "wfc_flight_mode_spn_format_idx_int"
    const val CARRIER_NAME_OVERRIDE = "carrier_name_override_bool"
    const val CARRIER_NAME = "carrier_name_string"
    private val SUB_ID = arrayOf(Int::class.javaPrimitiveType!!)

    @JvmStatic fun main(args: Array<String>) {
        var result = JSONObject()
        try {
            if (Process.myUid() != 1000 && Process.myUid() != 2000)
                throw IllegalStateException("Run RootBridge as Android system UID 1000 or Shizuku Shell UID 2000")
            result = when {
                args.size == 1 && args[0] == "watch-stream" -> WatchBridge.stream()
                args.size == 1 && args[0] == "snapshot" -> snapshot()
                args.contentEquals(arrayOf("snapshot", "wifi")) -> snapshotWithWifi()
                args.size == 2 && args[0] == "diagnostics" -> diagnostics(args[1])
                args.size == 1 && args[0] == "check-no-call" -> {
                    requireNoCall(Service("phone", "com.android.internal.telephony.ITelephony"))
                    result.put("ok", true)
                }
                args.size == 4 && args[0] == "check-apn" -> {
                    val active = activeSubscriptions()
                    val subId = args[1].toInt()
                    val slot = args[2].toInt()
                    if (active.none { it.subscriptionId == subId && it.simSlotIndex == slot && operatorNumeric(it) == args[3] })
                        throw IllegalStateException("SIM 卡槽或运营商已变化，请重新读取后再编辑 APN。")
                    requireNoCall(Service("phone", "com.android.internal.telephony.ITelephony"), active)
                    result.put("ok", true)
                }
                args.size in 1..2 && args[0] == "reconnect-check" -> RadioReconnect.check(args.getOrNull(1))
                args.size == 1 && args[0] == "reconnect-radio" -> RadioReconnect.reconnect()
                args.size == 1 && args[0] == "reload-modem" -> RadioReconnect.reloadModem()
                args.size == 5 && args[0] == "set-config" -> setConfig(args[1].toInt(), parseBoolean(args[2]), parseBoolean(args[3]), parseBoolean(args[4]))
                args.size == 4 && args[0] == "set-wfc-mode" -> setWfcMode(args[1].toInt(), args[2].toInt(), args[3].toInt())
                args.size == 3 && args[0] == "set-wfc-enabled" -> setWfcEnabled(args[1].toInt(), parseBoolean(args[2]))
                args.size == 4 && args[0] == "set-wfc-support" -> setWfcSupport(args[1].toInt(), parseBoolean(args[2]), parseBoolean(args[3]))
                args.size == 8 && args[0] == "set-wfc-name" -> setWfcName(args[1].toInt(), args[2].toInt(), args[3].toInt(), args[4].toInt(), parseBoolean(args[5]), args[6], parseBoolean(args[7]))
                args.size == 2 && args[0] == "radio-status" -> RadioController.status(args[1].toInt())
                args.size == 2 && args[0] == "cell-info" -> CellMonitor.read(args[1].toInt())
                args.size == 2 && args[0] == "cell-stream" -> streamCells(args[1].toInt())
                args.size == 6 && args[0] == "set-radio" -> RadioController.set(args[1].toInt(), args[2], args[3], args[4], args[5])
                args.size == 2 && args[0] == "reset-radio" -> RadioController.reset(args[1].toInt())
                else -> throw IllegalArgumentException("Usage: snapshot | diagnostics SIM_KEY | set-config SUB_ID " +
                    "BLOCK_WITHOUT_WWAN DEFAULT_ROAMING PERSIST (true|false) | " +
                    "set-wfc-mode SUB_ID MODE ROAMING_MODE (0|1|2) | " +
                    "set-wfc-enabled SUB_ID ENABLED (true|false) | " +
                    "set-wfc-support SUB_ID SUPPORTED PERSIST (true|false) | " +
                    "set-wfc-name SUB_ID VOICE_INDEX DATA_INDEX FLIGHT_INDEX OVERRIDE_BOOL NAME PERSIST_BOOL | " +
                    "radio-status SUB_ID | set-radio SUB_ID LTE_BANDS LTE_CHANNELS NR_BANDS NR_CHANNELS | " +
                    "reset-radio SUB_ID | cell-info SUB_ID | reconnect-check [SIM_KEY] | reconnect-radio | reload-modem")
            }
        } catch (failure: Throwable) {
            try { result = JSONObject().put("ok", false).put("error", describe(failure)) }
            catch (_: Exception) {
                println("{\"ok\":false,\"error\":\"Unable to encode error\"}")
                exitProcess(1)
            }
        }
        println(result.toString())
        System.out.flush()
        // reload-modem returns observation details on failure; its caller checks JSON ok.
        val reloadReply = args.size == 1 && args[0] == "reload-modem"
        exitProcess(if (result.optBoolean("ok") || reloadReply) 0 else 1)
    }

    /** The subscription is fixed when the child starts. stdin cannot dispatch bridge commands. */
    private fun streamCells(subId: Int): Nothing {
        val requests = System.`in`.bufferedReader()
        while (requests.readLine() == "READ") {
            // read() confirms the selected subscription on every sample.
            val sample = CellMonitor.read(subId)
            println(sample.toString())
            if (System.out.checkError() || !sample.optBoolean("ok")) break
        }
        exitProcess(0)
    }

    private fun diagnostics(key: String): JSONObject {
        val selected = activeSubscriptions().firstOrNull { simKey(it) == key }
            ?: throw IllegalStateException("所选 SIM 已变化，请刷新后再诊断。")
        val logs = DiagnosticLogs.read(selected.simSlotIndex)
        val active = activeSubscriptions()
        if (active.none { simKey(it) == key }) throw IllegalStateException("诊断期间 SIM 已变化，请重新诊断。")
        return snapshot(active).put("logs", logs.toJson())
    }

    /** Optional, read-only sysctl alongside a direct Root snapshot. SIM results stand on their own. */
    private fun snapshotWithWifi() = WifiIpv6Bridge.withFlag(snapshot())

    private fun snapshot(active: List<SubscriptionInfo> = activeSubscriptions()): JSONObject {
        val carrier = Service("carrier_config", "com.android.internal.telephony.ICarrierConfigLoader")
        val phone = Service("phone", "com.android.internal.telephony.ITelephony")
        val subscriptions = JSONArray()
        for (info in active) {
            val subId = info.subscriptionId
            val item = JSONObject().put("subId", subId).put("slot", info.simSlotIndex)
                .put("displayName", text(info.displayName)).put("carrierName", text(info.carrierName))
                .put("operatorNumeric", operatorNumeric(info)).put("config", readConfig(carrier, subId))
            val wfc = JSONObject()
            // Each status query can fail independently of editable carrier configuration.
            readStatus(wfc, "enabled", phone, "isVoWiFiSettingEnabled", subId)
            readStatus(wfc, "roamingEnabled", phone, "isVoWiFiRoamingSettingEnabled", subId)
            readStatus(wfc, "mode", phone, "getVoWiFiModeSetting", subId)
            readStatus(wfc, "roamingMode", phone, "getVoWiFiRoamingModeSetting", subId)
            registration(wfc, phone, subId)
            readStatus(wfc, "wifiCallingAvailable", phone, "isWifiCallingAvailable", subId)
            item.put("wfc", wfc)
            subscriptions.put(item)
        }
        return JSONObject().put("ok", true).put("subscriptions", subscriptions)
    }

    internal fun registration(wfc: JSONObject, phone: Service, subId: Int) {
        readStatus(wfc, "imsRegistered", phone, "isImsRegistered", subId)
        // VOICE = 1. IWLAN (1) and cross-SIM (2) must not count as the same path.
        val signature = Array(3) { Int::class.javaPrimitiveType!! }
        readStatus(wfc, "iwlanVoiceAvailable", phone, "isAvailable", signature, subId, 1, 1)
        runCatching { phone.call("getImsRegTechnologyForMmTel", SUB_ID, subId) as? Int }.getOrNull()?.let {
            wfc.put("technology", it)
        }
        runCatching { phone.call("isAvailable", signature, subId, 1, 2) as? Boolean }.getOrNull()?.let {
            wfc.put("crossVoice", it)
        }
    }

    private fun setConfig(subId: Int, blockWithoutWwan: Boolean, defaultRoaming: Boolean, persistent: Boolean): JSONObject {
        if (Process.myUid() != 1000) throw IllegalStateException("Shizuku 调试模式不能修改 CarrierConfig，请使用 Root 或 Root 启动的 Shizuku。")
        requireActiveSubscription(subId)
        requireNoCall(Service("phone", "com.android.internal.telephony.ITelephony"))
        val values = PersistableBundle()
        values.putBoolean(BLOCK_WITHOUT_WWAN, blockWithoutWwan)
        values.putBoolean(DEFAULT_ROAMING, defaultRoaming)
        val carrier = Service("carrier_config", "com.android.internal.telephony.ICarrierConfigLoader")
        try {
            carrier.call("overrideConfig", arrayOf(Int::class.javaPrimitiveType!!, PersistableBundle::class.java, Boolean::class.javaPrimitiveType!!), subId, values, persistent)
            // CarrierConfigLoader posts to a Handler; the Binder return is not a barrier.
            val deadline = SystemClock.elapsedRealtime() + 2000
            var actual: JSONObject
            while (true) {
                actual = readConfig(carrier, subId)
                if (!actual.isNull(BLOCK_WITHOUT_WWAN) && !actual.isNull(DEFAULT_ROAMING) &&
                    actual.getBoolean(BLOCK_WITHOUT_WWAN) == blockWithoutWwan && actual.getBoolean(DEFAULT_ROAMING) == defaultRoaming) break
                val remaining = deadline - SystemClock.elapsedRealtime()
                if (remaining <= 0) throw IllegalStateException("2 秒后读取的 CarrierConfig 仍与请求不一致")
                SystemClock.sleep(minOf(100L, remaining))
            }
            return JSONObject().put("ok", true).put("subId", subId).put("persistent", persistent)
                .put("requested", configJson(values)).put("config", actual)
        } catch (failure: Throwable) { throw writeNotConfirmed(failure) }
    }

    private fun setWfcMode(subId: Int, mode: Int, roamingMode: Int): JSONObject {
        if (mode !in 0..2 || roamingMode !in 0..2) throw IllegalArgumentException("WLAN calling modes must be 0, 1 or 2")
        requireActiveSubscription(subId)
        val phone = Service("phone", "com.android.internal.telephony.ITelephony")
        requireNoCall(phone)
        val parameters = arrayOf(Int::class.javaPrimitiveType!!, Int::class.javaPrimitiveType!!)
        try {
            phone.call("setVoWiFiModeSetting", parameters, subId, mode)
            phone.call("setVoWiFiRoamingModeSetting", parameters, subId, roamingMode)
            val deadline = SystemClock.elapsedRealtime() + 2000
            var wfc: JSONObject
            while (true) {
                wfc = JSONObject().put("mode", phone.call("getVoWiFiModeSetting", SUB_ID, subId))
                    .put("roamingMode", phone.call("getVoWiFiRoamingModeSetting", SUB_ID, subId))
                if (wfc.getInt("mode") == mode && wfc.getInt("roamingMode") == roamingMode) break
                val remaining = deadline - SystemClock.elapsedRealtime()
                if (remaining <= 0) throw IllegalStateException("2 秒后读取的 WLAN 通话偏好仍与请求不一致")
                SystemClock.sleep(minOf(100L, remaining))
            }
            return JSONObject().put("ok", true).put("subId", subId).put("wfc", wfc)
        } catch (failure: Throwable) { throw writeNotConfirmed(failure) }
    }

    private fun setWfcEnabled(subId: Int, enabled: Boolean): JSONObject {
        requireActiveSubscription(subId)
        val phone = Service("phone", "com.android.internal.telephony.ITelephony")
        requireNoCall(phone)
        try {
            phone.call("setVoWiFiSettingEnabled", arrayOf(Int::class.javaPrimitiveType!!, Boolean::class.javaPrimitiveType!!), subId, enabled)
            val deadline = SystemClock.elapsedRealtime() + 2000
            var actual: Boolean
            while (true) {
                actual = phone.call("isVoWiFiSettingEnabled", SUB_ID, subId) as Boolean
                if (actual == enabled) break
                val remaining = deadline - SystemClock.elapsedRealtime()
                if (remaining <= 0) throw IllegalStateException("2 秒后读取的 WLAN 通话开关仍与请求不一致")
                SystemClock.sleep(minOf(100L, remaining))
            }
            return JSONObject().put("ok", true).put("subId", subId).put("wfc", JSONObject().put("enabled", actual))
        } catch (failure: Throwable) { throw writeNotConfirmed(failure) }
    }

    private fun setWfcSupport(subId: Int, supported: Boolean, persistent: Boolean): JSONObject {
        if (Process.myUid() != 1000) throw IllegalStateException("Shizuku 调试模式不能修改 CarrierConfig，请使用 Root 或 Root 启动的 Shizuku。")
        requireActiveSubscription(subId)
        val phone = Service("phone", "com.android.internal.telephony.ITelephony")
        requireNoCall(phone)
        val values = PersistableBundle()
        values.putBoolean(WFC_AVAILABLE, supported)
        val carrier = Service("carrier_config", "com.android.internal.telephony.ICarrierConfigLoader")
        try {
            // Non-null overrides merge with putAll; never clear unrelated carrier overrides.
            carrier.call("overrideConfig", arrayOf(Int::class.javaPrimitiveType!!, PersistableBundle::class.java, Boolean::class.javaPrimitiveType!!), subId, values, persistent)
            val deadline = SystemClock.elapsedRealtime() + 2000
            var actual: JSONObject
            while (true) {
                actual = readConfig(carrier, subId)
                if (!actual.isNull(WFC_AVAILABLE) && actual.getBoolean(WFC_AVAILABLE) == supported) break
                val remaining = deadline - SystemClock.elapsedRealtime()
                if (remaining <= 0) throw IllegalStateException("2 秒后读取的 WLAN 通话支持配置仍与请求不一致")
                SystemClock.sleep(minOf(100L, remaining))
            }
            return JSONObject().put("ok", true).put("subId", subId).put("persistent", persistent)
                .put("requested", JSONObject().put(WFC_AVAILABLE, supported)).put("config", actual)
        } catch (failure: Throwable) { throw writeNotConfirmed(failure) }
    }

    private fun setWfcName(subId: Int, voiceIndex: Int, dataIndex: Int, flightIndex: Int,
                           overrideName: Boolean, name: String, persistent: Boolean): JSONObject {
        if (Process.myUid() != 1000) throw IllegalStateException("Shizuku 调试模式不能修改 CarrierConfig，请使用 Root 或 Root 启动的 Shizuku。")
        val resources = Resources.getSystem()
        val formatsId = resources.getIdentifier("wfcSpnFormats", "array", "android")
        if (formatsId == 0) throw IllegalStateException("系统未提供 WLAN 通话名称格式。")
        val formatCount = resources.getStringArray(formatsId).size
        if (voiceIndex < 0 || voiceIndex >= formatCount || dataIndex < 0 || dataIndex >= formatCount ||
            flightIndex < -1 || flightIndex >= formatCount)
            throw IllegalArgumentException("WLAN 通话名称格式不在系统支持的范围内。")
        for (c in name) if (Character.isISOControl(c)) throw IllegalArgumentException("显示名称不能包含换行或控制字符。")
        requireActiveSubscription(subId)
        requireNoCall(Service("phone", "com.android.internal.telephony.ITelephony"))
        val values = PersistableBundle()
        values.putInt(WFC_NAME_FORMAT, voiceIndex)
        values.putInt(WFC_DATA_NAME_FORMAT, dataIndex)
        values.putInt(WFC_FLIGHT_NAME_FORMAT, flightIndex)
        values.putBoolean(CARRIER_NAME_OVERRIDE, overrideName)
        values.putString(CARRIER_NAME, name)
        val carrier = Service("carrier_config", "com.android.internal.telephony.ICarrierConfigLoader")
        var actual: JSONObject
        try {
            // Merge only these five fields; preserve unrelated carrier overrides.
            carrier.call("overrideConfig", arrayOf(Int::class.javaPrimitiveType!!, PersistableBundle::class.java, Boolean::class.javaPrimitiveType!!), subId, values, persistent)
            val deadline = SystemClock.elapsedRealtime() + 2000
            while (true) {
                actual = readConfig(carrier, subId)
                if (!actual.isNull(WFC_NAME_FORMAT) && !actual.isNull(WFC_DATA_NAME_FORMAT) &&
                    !actual.isNull(WFC_FLIGHT_NAME_FORMAT) && !actual.isNull(CARRIER_NAME_OVERRIDE) && !actual.isNull(CARRIER_NAME) &&
                    actual.getInt(WFC_NAME_FORMAT) == voiceIndex && actual.getInt(WFC_DATA_NAME_FORMAT) == dataIndex &&
                    actual.getInt(WFC_FLIGHT_NAME_FORMAT) == flightIndex && actual.getBoolean(CARRIER_NAME_OVERRIDE) == overrideName &&
                    actual.getString(CARRIER_NAME) == name) break
                val remaining = deadline - SystemClock.elapsedRealtime()
                if (remaining <= 0) throw IllegalStateException("2 秒后读取的 WLAN 通话名称配置仍与请求不一致")
                SystemClock.sleep(minOf(100L, remaining))
            }
        } catch (failure: Throwable) { throw writeNotConfirmed(failure) }
        try {
            // A format-only CarrierConfig change can leave ServiceState unchanged, so SST skips
            // updating the displayed name. Its locale receiver explicitly refreshes that name.
            // Limit delivery to existing phone-process receivers; this does not change the locale.
            RootRunner.runProcess(ProcessBuilder("/system/bin/am", "broadcast", "-a",
                "android.intent.action.LOCALE_CHANGED", "-p", "com.android.phone",
                "--receiver-registered-only", "--receiver-foreground"), 10)
        } catch (failure: Exception) {
            throw IllegalStateException("名称配置已写入并读回，但系统名称刷新失败：" + describe(failure), failure)
        }
        return JSONObject().put("ok", true).put("subId", subId).put("persistent", persistent)
            .put("requested", configJson(values)).put("config", actual)
    }

    private fun requireNoCall(phone: Service, active: List<SubscriptionInfo> = activeSubscriptions()) {
        for (info in active) {
            val state = phone.call("getCallStateForSubscription", arrayOf(Int::class.javaPrimitiveType!!, String::class.java, String::class.java),
                info.subscriptionId, callingPackage(), null) as Int
            if (state != TelephonyManager.CALL_STATE_IDLE) throw IllegalStateException("当前有来电或通话，请结束后再调整网络设置。")
        }
    }
    private fun writeNotConfirmed(failure: Throwable) = IllegalStateException("未能确认写入结果；配置可能已写入，请刷新后检查。 " + describe(failure), failure)

    @JvmStatic @Throws(Exception::class)
    fun requireActiveSubscription(subId: Int) {
        for (info in activeSubscriptions()) if (info.subscriptionId == subId) return
        throw IllegalArgumentException("Subscription is no longer active: " + subId)
    }
    @JvmStatic @Suppress("UNCHECKED_CAST") @Throws(Exception::class)
    fun activeSubscriptions(): List<SubscriptionInfo> {
        val subscriptions = Service("isub", "com.android.internal.telephony.ISub")
        val result = subscriptions.call("getActiveSubscriptionInfoList", arrayOf(String::class.java, String::class.java, Boolean::class.javaPrimitiveType!!),
            callingPackage(), null, false) ?: throw IllegalStateException("Subscription service returned no list")
        return result as List<SubscriptionInfo>
    }
    private fun readConfig(carrier: Service, subId: Int): JSONObject {
        val config = carrier.call("getConfigForSubIdWithFeature", arrayOf(Int::class.javaPrimitiveType!!, String::class.java, String::class.java),
            subId, callingPackage(), null) as PersistableBundle?
            ?: throw IllegalStateException("Carrier configuration is unavailable")
        return configJson(config)
    }
    private fun configJson(bundle: PersistableBundle): JSONObject {
        val result = JSONObject()
        for (key in arrayOf(BLOCK_WITHOUT_WWAN, DEFAULT_ROAMING, WFC_AVAILABLE))
            result.put(key, if (bundle.containsKey(key)) bundle.getBoolean(key) else JSONObject.NULL)
        for (key in arrayOf(WFC_NAME_FORMAT, WFC_DATA_NAME_FORMAT, WFC_FLIGHT_NAME_FORMAT)) {
            val value = bundle.get(key)
            result.put(key, if (value is Int) value else JSONObject.NULL)
        }
        val overrideName = bundle.get(CARRIER_NAME_OVERRIDE)
        result.put(CARRIER_NAME_OVERRIDE, if (overrideName is Boolean) overrideName else JSONObject.NULL)
        val name = bundle.get(CARRIER_NAME)
        result.put(CARRIER_NAME, if (name is String) name else JSONObject.NULL)
        return result
    }
    private fun readStatus(result: JSONObject, key: String, phone: Service, method: String, subId: Int) {
        readStatus(result, key, phone, method, SUB_ID, subId)
    }
    private fun readStatus(result: JSONObject, key: String, phone: Service, method: String,
                           parameters: Array<out Class<*>>, vararg values: Any?) {
        try { result.put(key, phone.call(method, parameters, *values) ?: JSONObject.NULL) }
        catch (failure: Throwable) {
            result.put(key, JSONObject.NULL)
            val errors = result.optJSONObject("readError") ?: JSONObject().also { result.put("readError", it) }
            errors.put(key, describe(failure))
        }
    }
    private fun parseBoolean(value: String): Boolean = when (value) {
        "true" -> true
        "false" -> false
        else -> throw IllegalArgumentException("Expected true or false; got " + value)
    }
    private fun text(value: CharSequence?) = value?.toString() ?: ""
    @JvmStatic fun callingPackage() = if (Process.myUid() == 2000) "com.android.shell" else "android"
    internal fun simKey(info: SubscriptionInfo) = "${info.subscriptionId}:${info.simSlotIndex}:${operatorNumeric(info)}"

    private fun operatorNumeric(info: SubscriptionInfo): String {
        val mcc = info.mccString
        val mnc = info.mncString
        return if (mcc == null || mnc == null) "" else mcc + mnc
    }
    @JvmStatic fun describe(failure: Throwable): String {
        var cause = failure
        while (cause is InvocationTargetException && cause.cause != null) cause = cause.cause!!
        return cause.javaClass.simpleName + ": " + cause.message
    }
    class Service @Throws(Exception::class) constructor(name: String, interfaceName: String) {
        private val api: Class<*>
        private val instance: Any?
        init {
            val binder = Class.forName("android.os.ServiceManager").getMethod("getService", String::class.java)
                .invoke(null, name) as IBinder? ?: throw IllegalStateException("Service unavailable: " + name)
            api = Class.forName(interfaceName)
            instance = Class.forName(interfaceName + "\$Stub").getMethod("asInterface", IBinder::class.java).invoke(null, binder)
        }
        @Throws(Exception::class)
        fun call(method: String, parameters: Array<out Class<*>>, vararg values: Any?): Any? =
            api.getMethod(method, *parameters).invoke(instance, *values)
    }
}
