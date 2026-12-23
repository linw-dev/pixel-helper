package cn.lin.wificalling

import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import android.os.Process
import android.os.RemoteException
import android.os.SystemClock
import android.telephony.*
import org.json.JSONArray
import org.json.JSONObject
import java.lang.reflect.InvocationTargetException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Read-only, subscription-scoped cell measurements reported by Android's radio service. */
object CellMonitor {
    private const val CELL_INFO_CALLBACK = "android.telephony.ICellInfoCallback"

    @JvmStatic @JvmOverloads @Throws(Exception::class)
    fun read(subId: Int, aliases: MutableMap<String, Int>? = null): JSONObject {
        RootBridge.requireActiveSubscription(subId)
        val phone = RootBridge.Service("phone", "com.android.internal.telephony.ITelephony")
        val started = SystemClock.elapsedRealtime()
        val cells = JSONArray()
        val statuses = JSONObject()
        try {
            requireShellLocation()
            val measured = readCells(phone, subId)
            val now = SystemClock.elapsedRealtime()
            for (cell in measured) {
                val data = cellJson(cell, now)
                if (aliases != null && data.optString("connectionStatus") == "primary") {
                    val id = when (cell) {
                        is CellInfoLte -> cell.cellIdentity.ci.takeUnless { it == CellInfo.UNAVAILABLE }?.toLong()
                        is CellInfoNr -> (cell.cellIdentity as CellIdentityNr).nci.takeUnless { it == Long.MAX_VALUE }
                        else -> null
                    }
                    if (id != null && id >= 0) {
                        val key = "${data.getString("rat")}:$id"
                        data.put("alias", aliases.getOrPut(key) { aliases.size + 1 })
                    }
                }
                cells.put(data)
            }
            statuses.put("cellInfo", SignalSnapshot.status(if (cells.length() == 0) "empty" else "ok", "cellInfo"))
        } catch (failure: Exception) { statuses.put("cellInfo", SignalSnapshot.failure("cellInfo", failure)) }
        val result = JSONObject().put("subId", subId).put("cells", cells).put("readStatus", statuses)
        SignalSnapshot.append(result, phone, subId)
        var anySucceeded = false
        var anyFailed = false
        for (key in arrayOf("cellInfo", "physicalChannels", "serviceSignals")) {
            val failed = statuses.getJSONObject(key).getString("status") == "error"
            anySucceeded = anySucceeded || !failed
            anyFailed = anyFailed || failed
        }
        result.put("ok", anySucceeded).put("partial", anyFailed).put("collectedAt", System.currentTimeMillis())
            .put("readElapsedMs", SystemClock.elapsedRealtime() - started)
        if (!anySucceeded) result.put("error", "小区、物理载波和服务信号均未能读取，请检查授权后重试。")
        return result
    }
    private fun readCells(phone: RootBridge.Service, subId: Int): List<CellInfo> {
        val callback = CellResult()
        val callbackType = Class.forName(CELL_INFO_CALLBACK)
        val consumer = Class.forName(CELL_INFO_CALLBACK + "\$Stub").getMethod("asInterface", IBinder::class.java).invoke(null, callback)
        try {
            // Unlike getAllCellInfo(), this request belongs only to the selected subscription.
            phone.call("requestCellInfoUpdate", arrayOf(Int::class.javaPrimitiveType!!, callbackType, String::class.java, String::class.java),
                subId, consumer, RootBridge.callingPackage(), null)
        } catch (failure: InvocationTargetException) {
            if (failure.cause is SecurityException) throw IllegalStateException("系统拒绝读取小区信息；请检查定位权限、定位开关及 " +
                "Root / Shizuku 授权。" + RootBridge.describe(failure), failure)
            throw failure
        }
        if (!callback.done.await(10, TimeUnit.SECONDS)) throw IllegalStateException("10 秒内未收到小区测量结果，请稍后重试。")
        callback.error?.let { throw IllegalStateException(it) }
        return callback.cells ?: throw IllegalStateException("系统未返回小区测量列表。")
    }
    private fun requireShellLocation() {
        // Android's LocationAccessPolicy exempts system UID 1000, but not ADB Shell UID 2000.
        if (Process.myUid() != 2000) return
        val location = RootBridge.Service("location", "android.location.ILocationManager")
        val enabled = location.call("isLocationEnabledForUser", arrayOf(Int::class.javaPrimitiveType!!), 0) as Boolean
        if (!enabled) throw IllegalStateException("Shizuku 调试模式读取小区信息需要打开系统“位置”开关；请打开后刷新。")
    }
    private fun cellJson(cell: CellInfo, now: Long): JSONObject {
        val timestamp = cell.timestampMillis
        val item = JSONObject().put("rat", "UNKNOWN").put("source", "cellInfo").put("registered", cell.isRegistered)
            .put("connectionStatus", connectionStatus(cell.cellConnectionStatus)).put("bands", JSONArray())
            .put("dbm", value(cell.cellSignalStrength.dbm))
            .put("timestampMs", if (timestamp >= 0 && timestamp <= now) timestamp else JSONObject.NULL)
            .put("ageMs", if (timestamp >= 0 && timestamp <= now) now - timestamp else JSONObject.NULL)
        for (key in arrayOf("channel", "pci", "rsrp", "rsrq", "sinr", "rssi", "csiRsrp", "csiRsrq", "csiSinr", "bsic", "psc"))
            item.put(key, JSONObject.NULL)
        when (cell) {
            is CellInfoLte -> {
                val identity = cell.cellIdentity
                val signal = cell.cellSignalStrength
                item.put("rat", "LTE").put("bands", bands(identity.bands))
                    .put("channel", value(identity.earfcn)).put("pci", value(identity.pci))
                    .put("rsrp", value(signal.rsrp)).put("rsrq", value(signal.rsrq))
                    // Android 36 getRssnr() is already in dB, not tenths of dB.
                    .put("sinr", value(signal.rssnr)).put("rssi", value(signal.rssi))
            }
            is CellInfoNr -> {
                val identity = cell.cellIdentity as CellIdentityNr
                val signal = cell.cellSignalStrength as CellSignalStrengthNr
                item.put("rat", "NR").put("bands", bands(identity.bands))
                    .put("channel", value(identity.nrarfcn)).put("pci", value(identity.pci))
                    .put("rsrp", value(signal.ssRsrp)).put("rsrq", value(signal.ssRsrq))
                    .put("sinr", value(signal.ssSinr)).put("csiRsrp", value(signal.csiRsrp))
                    .put("csiRsrq", value(signal.csiRsrq)).put("csiSinr", value(signal.csiSinr))
            }
            is CellInfoGsm -> {
                val identity = cell.cellIdentity
                val signal = cell.cellSignalStrength
                item.put("rat", "GSM").put("channel", value(identity.arfcn)).put("bsic", value(identity.bsic)).put("rssi", value(signal.rssi))
            }
            is CellInfoWcdma -> {
                val identity = cell.cellIdentity
                item.put("rat", "WCDMA").put("channel", value(identity.uarfcn)).put("psc", value(identity.psc))
            }
            is CellInfoTdscdma -> item.put("rat", "TD-SCDMA")
            is CellInfoCdma -> item.put("rat", "CDMA")
        }
        item.put("bandsSource", if (item.getJSONArray("bands").length() == 0) "unreported" else "cellInfo")
        return item
    }

    /** SignalStrength is scoped to a subscription, not identified by a channel or PCI. */
    @JvmStatic @Throws(Exception::class)
    fun signalJson(signal: CellSignalStrength): JSONObject {
        val item = JSONObject().put("rat", "UNKNOWN").put("dbm", value(signal.dbm))
        for (key in arrayOf("rsrp", "rsrq", "sinr", "rssi", "csiRsrp", "csiRsrq", "csiSinr")) item.put(key, JSONObject.NULL)
        when (signal) {
            is CellSignalStrengthLte -> item.put("rat", "LTE").put("rsrp", value(signal.rsrp))
                .put("rsrq", value(signal.rsrq)).put("sinr", value(signal.rssnr)).put("rssi", value(signal.rssi))
            is CellSignalStrengthNr -> item.put("rat", "NR").put("rsrp", value(signal.ssRsrp))
                .put("rsrq", value(signal.ssRsrq)).put("sinr", value(signal.ssSinr)).put("csiRsrp", value(signal.csiRsrp))
                .put("csiRsrq", value(signal.csiRsrq)).put("csiSinr", value(signal.csiSinr))
            is CellSignalStrengthGsm -> item.put("rat", "GSM").put("rssi", value(signal.rssi))
            is CellSignalStrengthWcdma -> item.put("rat", "WCDMA")
            is CellSignalStrengthTdscdma -> item.put("rat", "TD-SCDMA")
            is CellSignalStrengthCdma -> item.put("rat", "CDMA")
        }
        return item
    }
    private fun value(number: Int): Any = if (number == CellInfo.UNAVAILABLE) JSONObject.NULL else number
    private fun bands(values: IntArray): JSONArray {
        val result = JSONArray()
        for (value in values) if (value > 0 && value != CellInfo.UNAVAILABLE) result.put(value)
        return result
    }
    @JvmStatic fun connectionStatus(status: Int): String = when (status) {
        CellInfo.CONNECTION_PRIMARY_SERVING -> "primary"
        CellInfo.CONNECTION_SECONDARY_SERVING -> "secondary"
        CellInfo.CONNECTION_NONE -> "none"
        else -> "unknown"
    }

    /** Android 36 ICellInfoCallback has oneway onCellInfo(List), then onError(int,String,String). */
    private class CellResult : Binder() {
        val done = CountDownLatch(1)
        var cells: List<CellInfo>? = null
        var error: String? = null
        init { attachInterface(null, CELL_INFO_CALLBACK) }
        @Throws(RemoteException::class)
        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            if (code == FIRST_CALL_TRANSACTION) {
                data.enforceInterface(CELL_INFO_CALLBACK)
                cells = data.createTypedArrayList(CellInfo.CREATOR)
                done.countDown()
                return true
            }
            if (code == FIRST_CALL_TRANSACTION + 1) {
                data.enforceInterface(CELL_INFO_CALLBACK)
                val errorCode = data.readInt()
                val exceptionName = data.readString()
                val message = data.readString()
                error = if (errorCode == TelephonyManager.CellInfoCallback.ERROR_TIMEOUT) "基带读取小区信息超时，请稍后重试。"
                    else "基带未能返回小区信息（错误 " + errorCode + "）。"
                if (exceptionName != null) error += " " + exceptionName
                if (message != null) error += ": " + message
                done.countDown()
                return true
            }
            return super.onTransact(code, data, reply, flags)
        }
    }
}
