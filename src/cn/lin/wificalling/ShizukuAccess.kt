package cn.lin.wificalling

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import org.json.JSONException
import org.json.JSONObject
import rikka.shizuku.Shizuku

/** Owns Shizuku permission and the lifecycle of this app's non-daemon UserService. */
class ShizukuAccess(context: Context, private val onStateChanged: Runnable?) {
    private val main = Handler(Looper.getMainLooper())
    private val serviceLock = java.lang.Object()
    private val serviceArgs = Shizuku.UserServiceArgs(ComponentName(context.applicationContext, PrivilegedService::class.java))
        .daemon(false).version(3).processNameSuffix("wfc_shizuku")
    @Volatile private var closed = false
    @Volatile private var permissionDenied = false
    @Volatile var requestingPermission = false
        private set
    @Volatile private var stateError = ""
    private var service: IPrivilegedService? = null
    private var binding = false

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            if (closed) { unbind(); return }
            synchronized(serviceLock) {
                service = IPrivilegedService.Stub.asInterface(binder)
                binding = false
                stateError = ""
                serviceLock.notifyAll()
            }
            notifyStateChanged()
        }
        override fun onServiceDisconnected(name: ComponentName) {
            clearService("Shizuku 用户服务已断开，请重试。")
            notifyStateChanged()
        }
    }
    private val binderReceived = Shizuku.OnBinderReceivedListener {
        permissionDenied = false
        clearService("")
        notifyStateChanged()
    }
    private val binderDead = Shizuku.OnBinderDeadListener {
        requestingPermission = false
        clearService("Shizuku 连接已断开，请重新启动 Shizuku。")
        notifyStateChanged()
    }
    private val permissionResult = Shizuku.OnRequestPermissionResultListener { requestCode, result ->
        if (requestCode == PERMISSION_REQUEST) {
            requestingPermission = false
            permissionDenied = result != PackageManager.PERMISSION_GRANTED
            stateError = ""
            notifyStateChanged()
        }
    }
    init {
        Shizuku.addBinderReceivedListenerSticky(binderReceived, main)
        Shizuku.addBinderDeadListener(binderDead, main)
        Shizuku.addRequestPermissionResultListener(permissionResult, main)
    }

    /** True if a Shizuku binder is reachable, even if permission is not granted. */
    fun available(): Boolean {
        if (closed) return false
        return try { Shizuku.pingBinder() } catch (_: RuntimeException) { false }
    }

    /** Ready to bind lazily. This does not imply Root privileges or an active call. */
    fun isReady(): Boolean {
        if (!available()) return false
        return try { Shizuku.getVersion() >= 13 && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED }
            catch (_: RuntimeException) { false }
    }

    fun uid(): Int {
        if (!available()) return -1
        return try { Shizuku.getUid() } catch (_: RuntimeException) { -1 }
    }

    fun describe(): String {
        if (!available()) return "Shizuku 未连接，请安装并启动 Shizuku 13 或更新版本。"
        try {
            if (Shizuku.getVersion() < 13) return "当前 Shizuku 版本不受支持，请升级至 Shizuku 13 或更新版本。"
            if (requestingPermission) return "正在等待 Shizuku 授权。"
            if (stateError.isNotEmpty()) return stateError
            if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
                if (permissionDenied || Shizuku.shouldShowRequestPermissionRationale())
                    return "Shizuku 授权被拒绝，请在 Shizuku 的已授权应用中允许“Pixel 助手”。"
                return "Shizuku 已连接，尚未授权。点击授权后可使用。"
            }
            return when (val uid = Shizuku.getUid()) {
                0 -> "Shizuku 已授权 · Root（UID 0）"
                2000 -> "Shizuku 已授权 · ADB / Shell（UID 2000）"
                else -> "Shizuku 已授权 · UID " + uid
            }
        } catch (_: RuntimeException) { return "Shizuku 状态不可用，请重新启动后重试。" }
    }

    fun requestPermission() {
        onMain {
            if (closed || requestingPermission) return@onMain
            try {
                if (!available() || Shizuku.getVersion() < 13) { notifyStateChanged(); return@onMain }
                if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                    permissionDenied = false
                    stateError = ""
                } else if (Shizuku.shouldShowRequestPermissionRationale()) {
                    permissionDenied = true
                } else {
                    stateError = ""
                    requestingPermission = true
                    Shizuku.requestPermission(PERMISSION_REQUEST)
                }
            } catch (error: RuntimeException) {
                requestingPermission = false
                stateError = "无法请求 Shizuku 授权：" + CallLogParser.sanitize(error.message)
            }
            notifyStateChanged()
        }
    }

    /** Only call on a worker thread; UserService binding callbacks use the main thread. */
    @Throws(Exception::class)
    fun run(system: Boolean, command: String): String = run(system, command, 30)

    @Throws(Exception::class)
    fun run(system: Boolean, command: String, timeoutSeconds: Int): String {
        if (Looper.myLooper() == Looper.getMainLooper()) throw Exception("Shizuku 命令必须在后台线程执行。")
        if (!isReady()) throw Exception(describe())
        val descriptor = awaitService().execute(command, system, timeoutSeconds)
            ?: throw Exception("Shizuku 未返回输出管道，请重新连接后重试。")
        val bytes = ByteArrayOutputStream()
        ParcelFileDescriptor.AutoCloseInputStream(descriptor).use { input ->
            val buffer = ByteArray(8192)
            while (true) {
                val count = input.read(buffer)
                if (count == -1) break
                bytes.write(buffer, 0, count)
            }
        }
        val response = try { JSONObject(String(bytes.toByteArray(), StandardCharsets.UTF_8)) }
            catch (_: JSONException) { throw Exception("Shizuku 返回内容不完整，请重新连接后重试。") }
        if (!response.optBoolean("ok"))
            throw Exception(CallLogParser.sanitize(response.optString("error", "Shizuku 命令失败。")))
        return response.optString("output", "")
    }

    private fun awaitService(): IPrivilegedService {
        val deadline = SystemClock.elapsedRealtime() + 10_000
        synchronized(serviceLock) {
            service?.let { if (it.asBinder().pingBinder()) return it }
            service = null
            if (!binding) {
                binding = true
                stateError = ""
                main.post { bind() }
            }
            while (service == null) {
                if (closed || !isReady()) throw Exception(describe())
                if (!binding && stateError.isNotEmpty()) throw Exception(stateError)
                val remaining = deadline - SystemClock.elapsedRealtime()
                if (remaining <= 0) {
                    val timeout = "连接 Shizuku 用户服务超时，请确认 Shizuku 正在运行后重试。"
                    binding = false
                    main.post {
                        unbind()
                        clearService(timeout)
                        notifyStateChanged()
                    }
                    throw Exception(timeout)
                }
                serviceLock.wait(remaining)
            }
            return service!!
        }
    }

    private fun bind() {
        if (closed || !isReady()) { clearService(describe()); return }
        try { Shizuku.bindUserService(serviceArgs, connection) }
        catch (error: RuntimeException) {
            clearService("无法连接 Shizuku 用户服务：" + CallLogParser.sanitize(error.message))
            notifyStateChanged()
        }
    }

    private fun clearService(error: String) {
        synchronized(serviceLock) {
            service = null
            binding = false
            stateError = error
            serviceLock.notifyAll()
        }
    }
    private fun unbind() {
        try { Shizuku.unbindUserService(serviceArgs, connection, true) } catch (_: RuntimeException) { }
    }

    fun close() {
        closed = true
        Shizuku.removeBinderReceivedListener(binderReceived)
        Shizuku.removeBinderDeadListener(binderDead)
        Shizuku.removeRequestPermissionResultListener(permissionResult)
        synchronized(serviceLock) {
            service = null
            binding = false
            serviceLock.notifyAll()
        }
        // Also remove any registration left by a disconnected or timed-out bind.
        onMain { unbind() }
    }
    private fun onMain(action: Runnable) {
        if (Looper.myLooper() == Looper.getMainLooper()) action.run() else main.post(action)
    }
    private fun notifyStateChanged() {
        // Posting avoids invoking the owner before it has stored this instance.
        main.post { if (!closed) onStateChanged?.run() }
    }
    companion object { private const val PERMISSION_REQUEST = 9321 }
}
