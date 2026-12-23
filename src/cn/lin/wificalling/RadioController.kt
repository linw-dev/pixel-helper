package cn.lin.wificalling

import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.os.Parcel
import android.os.RemoteException
import android.telephony.RadioAccessSpecifier
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** System selection controls restrict background scanning, not serving-cell handover. */
object RadioController {
    private const val BOOLEAN_CONSUMER = "com.android.internal.telephony.IBooleanConsumer"

    @JvmStatic @Throws(Exception::class)
    fun status(subId: Int): JSONObject {
        RootBridge.requireActiveSubscription(subId)
        val phone = phone()
        val result = JSONObject().put("ok", true).put("subId", subId)
        try {
            val selection = read(phone, subId)
            result.put("selection", json(selection))
            if (selection.isEmpty()) result.put("message", "系统回读为空：可能没有选频限制，也可能是当前固件未实现读取。")
        } catch (failure: Throwable) {
            result.put("readError", RootBridge.describe(failure))
            result.put("message", "当前系统无法读取扫描范围原值，暂时无法修改或恢复。")
        }
        return result
    }
    @JvmStatic @Throws(Exception::class)
    fun set(subId: Int, lteBands: String, lteChannels: String, nrBands: String, nrChannels: String): JSONObject {
        val selection = ArrayList<RadioAccessSpecifier>()
        for (entry in RadioSelection.parse(lteBands, lteChannels, nrBands, nrChannels))
            selection.add(RadioAccessSpecifier(entry.accessNetwork, entry.bands, entry.channels))
        return apply(subId, selection, false)
    }
    @JvmStatic @Throws(Exception::class)
    fun reset(subId: Int): JSONObject = apply(subId, emptyList(), true)

    private fun apply(subId: Int, requested: List<RadioAccessSpecifier>, reset: Boolean): JSONObject {
        if (Build.DEVICE != "caiman") throw IllegalStateException("当前选频功能仅适配 Pixel 9 Pro（caiman）。")
        RootBridge.requireActiveSubscription(subId)
        val phone = phone()
        val callback = BooleanResult()
        val callbackType = Class.forName(BOOLEAN_CONSUMER)
        val consumer = Class.forName(BOOLEAN_CONSUMER + "\$Stub").getMethod("asInterface", IBinder::class.java).invoke(null, callback)
        phone.call("setSystemSelectionChannels", arrayOf(List::class.java, Int::class.javaPrimitiveType!!, callbackType), requested, subId, consumer)
        if (!callback.done.await(10, TimeUnit.SECONDS)) throw IllegalStateException("10 秒内未收到基带确认，配置可能已提交；请读取当前状态，或恢复自动选频。")
        if (!callback.accepted) throw IllegalStateException("基带拒绝此次选频请求：当前固件、频段或频点组合可能不受支持。")
        val result = JSONObject().put("ok", true).put("subId", subId).put("accepted", true)
            .put("verified", false).put("requested", json(requested))
        try {
            val actual = read(phone, subId)
            result.put("selection", json(actual))
            val verified = if (reset) actual.isEmpty() else matches(requested, actual)
            result.put("verified", verified)
            if (reset) result.put("message", if (actual.isEmpty()) "基带已接受恢复自动选频，系统回读为空；请检查蜂窝网络状态。"
                else "基带已接受恢复自动选频；系统仍返回频段列表，无法确认是否已解除限制。")
            else result.put("message", if (verified) "基带已接受请求，系统回读与设置一致。这是搜网范围限制，不保证驻留小区或切换被锁定。"
                else "基带已接受请求，但系统回读与设置不一致，尚未确认限制生效；可尝试恢复自动选频。")
        } catch (failure: Throwable) {
            result.put("readError", RootBridge.describe(failure))
            result.put("message", if (reset) "基带已接受恢复自动选频，但无法读取结果；请检查蜂窝网络状态。"
                else "基带已接受请求，但无法读取结果，尚未确认限制生效；可尝试恢复自动选频。")
        }
        return result
    }
    private fun phone() = RootBridge.Service("phone", "com.android.internal.telephony.ITelephony")
    @Suppress("UNCHECKED_CAST")
    private fun read(phone: RootBridge.Service, subId: Int): List<RadioAccessSpecifier> {
        val value = phone.call("getSystemSelectionChannels", arrayOf(Int::class.javaPrimitiveType!!), subId)
            ?: throw IllegalStateException("系统没有返回选频数据。")
        return value as List<RadioAccessSpecifier>
    }
    private fun json(selection: List<RadioAccessSpecifier>): JSONArray {
        val result = JSONArray()
        for (item in selection) result.put(JSONObject().put("accessNetwork", item.radioAccessNetwork)
            .put("bands", array(item.bands)).put("channels", array(item.channels)))
        return result
    }
    private fun array(values: IntArray?): JSONArray {
        val result = JSONArray()
        if (values != null) for (value in values) result.put(value)
        return result
    }
    private fun matches(requested: List<RadioAccessSpecifier>, actual: List<RadioAccessSpecifier>): Boolean {
        if (requested.size != actual.size) return false
        val remaining = ArrayList(actual)
        for (expected in requested) {
            var match = -1
            for (i in remaining.indices) {
                val item = remaining[i]
                if (expected.radioAccessNetwork == item.radioAccessNetwork &&
                    sorted(expected.bands).contentEquals(sorted(item.bands)) && sorted(expected.channels).contentEquals(sorted(item.channels))) {
                    match = i
                    break
                }
            }
            if (match == -1) return false
            remaining.removeAt(match)
        }
        return true
    }
    private fun sorted(values: IntArray?): IntArray = (values?.clone() ?: IntArray(0)).also { it.sort() }

    /** The hidden AIDL has one oneway accept(boolean) transaction. */
    private class BooleanResult : Binder() {
        val done = CountDownLatch(1)
        var accepted = false
        init { attachInterface(null, BOOLEAN_CONSUMER) }
        @Throws(RemoteException::class)
        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            if (code == FIRST_CALL_TRANSACTION) {
                data.enforceInterface(BOOLEAN_CONSUMER)
                accepted = data.readInt() != 0
                done.countDown()
                return true
            }
            return super.onTransact(code, data, reply, flags)
        }
    }
}
