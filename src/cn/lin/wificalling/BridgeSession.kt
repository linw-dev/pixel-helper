package cn.lin.wificalling

import org.json.JSONObject
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * One local bridge, one outstanding request. All requests and close() run on its owner's worker.
 * The reader lets us bound a stalled su prompt or Binder request without blocking the UI thread.
 */
internal class BridgeSession private constructor(builder: ProcessBuilder) : Closeable {
    private val child = builder.redirectError(File("/dev/null")).start()
    private val replies = ArrayBlockingQueue<String>(2)

    init {
        Thread({
            try {
                child.inputStream.bufferedReader().use { output ->
                    while (true) {
                        val reply = output.readLine() ?: break
                        if (!replies.offer(reply)) break
                    }
                }
            } catch (_: IOException) {
                // Closing the child also closes this stream.
            } finally {
                replies.offer("")
            }
        }, "pixel-bridge-output").apply { isDaemon = true }.start()
    }

    fun request(line: String, timeoutSeconds: Long): JSONObject {
        child.outputStream.apply {
            write((line + "\n").toByteArray())
            flush()
        }
        val reply = replies.poll(timeoutSeconds, TimeUnit.SECONDS) ?: throw IOException("等待系统读取超时。")
        if (reply.isEmpty()) throw IOException("读取进程已退出，请检查 Root 授权。")
        return JSONObject(reply)
    }

    override fun close() {
        // EOF releases a Wi-Fi override, including when the parent application exits.
        runCatching { child.outputStream.close() }
        if (!child.waitFor(6, TimeUnit.SECONDS)) child.destroyForcibly()
    }

    companion object {
        fun watch(apkPath: String): BridgeSession {
            val command = "CLASSPATH=${RootRunner.quote(apkPath)} exec /system/bin/app_process " +
                "/system/bin cn.lin.wificalling.RootBridge watch-stream"
            return BridgeSession(ProcessBuilder("su", "1000", "-c", command))
        }

        fun cells(apkPath: String, subId: Int): BridgeSession {
            val command = "CLASSPATH=${RootRunner.quote(apkPath)} exec /system/bin/app_process " +
                "/system/bin cn.lin.wificalling.RootBridge cell-stream $subId"
            return BridgeSession(ProcessBuilder("su", "1000", "-c", command))
        }

        fun proxy(apkPath: String): BridgeSession {
            val command = "CLASSPATH=${RootRunner.quote(apkPath)} exec /system/bin/app_process " +
                "/system/bin cn.lin.wificalling.ProxyBridge"
            return BridgeSession(ProcessBuilder("su", "0", "-c", command))
        }

        fun netProxyControl(apkPath: String): BridgeSession {
            val command = "CLASSPATH=${RootRunner.quote(apkPath)} exec /system/bin/app_process " +
                "/system/bin cn.lin.wificalling.NetProxyLifecycle"
            return BridgeSession(ProcessBuilder("su", "0", "-c", command))
        }

        fun googleVpn(apkPath: String): BridgeSession {
            val command = "CLASSPATH=${RootRunner.quote(apkPath)} exec /system/bin/app_process " +
                "/system/bin cn.lin.wificalling.GoogleVpnBridge"
            return BridgeSession(ProcessBuilder("su", "0", "-c", command))
        }

        fun wifi(apkPath: String): BridgeSession {
            val command = "CLASSPATH=${RootRunner.quote(apkPath)} exec /system/bin/app_process " +
                "/system/bin cn.lin.wificalling.WifiIpv6Bridge"
            return BridgeSession(ProcessBuilder("su", "0", "-c", command))
        }
    }
}
