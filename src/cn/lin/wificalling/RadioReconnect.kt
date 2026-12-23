package cn.lin.wificalling

import android.os.Build
import android.os.Process
import android.os.SystemClock
import android.telephony.SubscriptionInfo
import android.telephony.TelephonyManager
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.FutureTask

/** Android's radio-power reason API affects all logical phones, even with a subId. */
class RadioReconnect private constructor() {
    private val phone: RootBridge.Service
    private val subscriptions: List<SubscriptionInfo>
    private val modemCount: Int
    init {
        if (Process.myUid() != 1000) throw IllegalStateException("蜂窝重连需要 Root 系统身份。")
        phone = RootBridge.Service("phone", "com.android.internal.telephony.ITelephony")
        val manager = TelephonyManager::class.java.getMethod("getDefault").invoke(null) as TelephonyManager
        modemCount = manager.activeModemCount
        subscriptions = RootBridge.activeSubscriptions()
    }

    private fun airplaneMode(): Boolean {
        // app_process has no registered ApplicationThread for ContentResolver access.
        val value = RootRunner.runProcess(ProcessBuilder("/system/bin/settings", "get", "global", "airplane_mode_on"), 5)
        if (value != "0" && value != "1") throw IllegalStateException("无法确认飞行模式状态，未继续重连。")
        return value == "1"
    }
    private fun requireReady() {
        if (airplaneMode()) throw IllegalStateException("当前已开启飞行模式，请先手动关闭。")
        if (modemCount < 1 || subscriptions.isEmpty()) throw IllegalStateException("没有可重连的蜂窝线路。")
        for (info in subscriptions) {
            val subId = info.subscriptionId
            val callState = phone.call("getCallStateForSubscription", WITH_PACKAGE, subId, RootBridge.callingPackage(), null) as Int
            if (callState != TelephonyManager.CALL_STATE_IDLE) throw IllegalStateException("当前有来电或通话，请结束后再重连。")
            val reasons = phone.call("getRadioPowerOffReasons", WITH_PACKAGE, subId, RootBridge.callingPackage(), null) as List<*>?
            if (reasons == null || reasons.isNotEmpty()) throw IllegalStateException("已有蜂窝关闭请求，未执行重连，请先检查系统网络设置。")
        }
        for (slot in 0 until modemCount) {
            if (state(slot) != ON) throw IllegalStateException("SIM 卡槽 " + (slot + 1) +
                " 的蜂窝无线电未开启或暂不可用，未执行重连。请先检查系统网络设置。")
        }
    }
    private fun power(method: String, subId: Int) {
        if (phone.call(method, WITH_REASON, subId, USER_REASON) != true)
            throw IllegalStateException("系统未接受蜂窝重连请求：" + method)
    }
    private fun state(slot: Int): Int = phone.call("getRadioPowerState", WITH_PACKAGE, slot, RootBridge.callingPackage(), null) as Int
    private fun states(): JSONArray {
        val result = JSONArray()
        for (slot in 0 until modemCount) result.put(JSONObject().put("slot", slot).put("power", state(slot)))
        return result
    }
    private fun await(expected: Int) {
        val deadline = SystemClock.elapsedRealtime() + 15000
        while (true) {
            var ready = true
            for (slot in 0 until modemCount) ready = (state(slot) == expected) && ready
            if (ready) return
            if (SystemClock.elapsedRealtime() >= deadline)
                throw IllegalStateException("15 秒内未确认全部蜂窝无线电" + if (expected == OFF) "关闭" else "开启")
            SystemClock.sleep(100)
        }
    }

    companion object {
        private const val USER_REASON = 0
        private const val OFF = 0
        private const val ON = 1
        private const val UNAVAILABLE = 2
        private val WITH_PACKAGE = arrayOf(Int::class.javaPrimitiveType!!, String::class.java, String::class.java)
        private val WITH_REASON = arrayOf(Int::class.javaPrimitiveType!!, Int::class.javaPrimitiveType!!)

        @JvmStatic @Throws(Exception::class)
        fun check(expectedSim: String?): JSONObject {
            val radio = RadioReconnect()
            if (expectedSim != null && radio.subscriptions.none { RootBridge.simKey(it) == expectedSim })
                throw IllegalStateException("所选 SIM、逻辑卡槽或运营商已变化。未设置频点，请重新读取。")
            radio.requireReady()
            return JSONObject().put("ok", true).put("scope", "device").put("radios", radio.states())
        }
        @JvmStatic @Throws(Exception::class)
        fun reconnect(): JSONObject {
            val radio = RadioReconnect()
            radio.requireReady()
            val subId = radio.subscriptions[0].subscriptionId
            val started = SystemClock.elapsedRealtime()
            val result = JSONObject().put("ok", false).put("scope", "device").put("before", radio.states())
                .put("offConfirmed", false).put("onConfirmed", false)
            var failure: Exception? = null
            // The vote persists beyond process death. Cleanup stays in this independent helper.
            try {
                radio.power("requestRadioPowerOffForReason", subId)
                radio.await(OFF)
                result.put("offConfirmed", true).put("off", radio.states())
            } catch (error: Exception) { failure = error }
            finally {
                try {
                    // USER is shared; do not undo airplane mode enabled during shutdown.
                    if (radio.airplaneMode()) throw IllegalStateException("重连期间开启了飞行模式，已保留该状态；请手动关闭后重试。")
                    radio.power("clearRadioPowerOffForReason", subId)
                    radio.await(ON)
                    result.put("onConfirmed", true)
                } catch (recovery: Exception) {
                    val first = failure?.let { RootBridge.describe(it) + "；" } ?: ""
                    failure = IllegalStateException(first + "蜂窝恢复未确认：" + RootBridge.describe(recovery) +
                        "。若蜂窝仍关闭，请在系统中开关飞行模式恢复。", recovery)
                }
            }
            result.put("after", radio.states()).put("elapsedMs", SystemClock.elapsedRealtime() - started)
            failure?.let { return result.put("error", RootBridge.describe(it)) }
            return result.put("ok", true).put("message", "蜂窝无线电已关闭并重新开启，正在重新注册网络；请到小区页刷新核对。")
        }
        @JvmStatic @Throws(Exception::class)
        fun reloadModem(): JSONObject {
            if (Build.DEVICE != "caiman" || !ModemNvBridge.verifiedBaseband(Build.getRadioVersion()))
                throw IllegalStateException("基带重启仅适用于已适配版本的 Pixel 9 Pro。")
            val radio = RadioReconnect()
            radio.requireReady()
            val started = SystemClock.elapsedRealtime()
            var after = radio.states()
            val result = JSONObject().put("ok", false).put("scope", "device").put("method", "rebootModem").put("before", after)
                .put("accepted", JSONObject.NULL).put("restartObserved", false).put("onConfirmed", false)
            // Phone.rebootModem selects NV RELOAD; never pass reset/erase enum values.
            // Observe concurrently because the synchronous Binder reply may arrive after restart.
            val request = FutureTask<Boolean> { radio.phone.call("rebootModem", arrayOf(Int::class.javaPrimitiveType!!), 0) == true }
            val caller = Thread(request, "pixel-helper-modem-reload")
            caller.isDaemon = true
            caller.start()
            var accepted: Boolean? = null
            var restartObserved = false
            var onConfirmed = false
            var failure: String? = null
            while (SystemClock.elapsedRealtime() - started < 60000) {
                try {
                    after = radio.states()
                    var allOn = true
                    var stopped = false
                    for (slot in 0 until after.length()) {
                        val power = after.getJSONObject(slot).getInt("power")
                        allOn = allOn && power == ON
                        stopped = stopped || power == OFF || power == UNAVAILABLE
                    }
                    if (!restartObserved && stopped) result.put("offline", after)
                    restartObserved = restartObserved || stopped
                    onConfirmed = restartObserved && allOn
                    if (accepted == null && request.isDone) {
                        accepted = request.get()
                        if (!accepted) { failure = "系统未接受基带重启请求；未自动重试。"; break }
                    }
                    if (accepted == true && onConfirmed) break
                } catch (error: Exception) {
                    failure = "基带重启未确认：" + RootBridge.describe(error.cause ?: error) + "；未自动重试。"
                    break
                }
                SystemClock.sleep(100)
            }
            result.put("accepted", accepted ?: JSONObject.NULL).put("restartObserved", restartObserved).put("onConfirmed", onConfirmed)
                .put("after", after).put("elapsedMs", SystemClock.elapsedRealtime() - started)
            if (failure == null && !(accepted == true && onConfirmed)) failure = when {
                accepted == null -> "60 秒内系统未返回基带重启结果；请求可能仍在处理中，未自动重试。"
                !restartObserved -> "请求已接受，但 60 秒内未观察到无线电关闭或暂不可用，未确认基带重启；未自动重试。"
                else -> "60 秒内未确认全部蜂窝无线电重新开启；未自动重试，请检查系统网络状态。"
            }
            if (failure != null) return result.put("error", failure)
            return result.put("ok", true).put("message", "基带重启请求已接受，已观察到无线电中断并重新开启；请重新读取设置并在小区页核对驻留。")
        }
    }
}
