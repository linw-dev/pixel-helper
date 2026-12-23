package cn.lin.wificalling

import android.os.ParcelFileDescriptor
import android.os.Process
import android.os.RemoteException
import java.io.IOException
import java.nio.charset.StandardCharsets
import org.json.JSONObject

/** Runs in the Root or Shell process supplied by Shizuku, not the app process. */
class PrivilegedService : IPrivilegedService.Stub() {
    @Throws(RemoteException::class)
    override fun execute(command: String, system: Boolean, timeoutSeconds: Int): ParcelFileDescriptor {
        val pipe = try { ParcelFileDescriptor.createPipe() }
            catch (error: IOException) {
                throw RemoteException("无法创建 Shizuku 输出管道：" + CallLogParser.sanitize(error.message))
            }
        val worker = Thread({
            val response = JSONObject()
            try {
                // ADB-started Shizuku stays Shell; only an already-root service may switch UID.
                val builder = if (Process.myUid() == 0 && system) ProcessBuilder("su", "1000", "-c", command)
                    else ProcessBuilder("/system/bin/sh", "-c", command)
                val output = RootRunner.runProcess(builder, timeoutSeconds)
                response.put("ok", true).put("output", output)
            } catch (error: Exception) {
                try {
                    var detail = CallLogParser.sanitize(error.message ?: error.javaClass.simpleName)
                    if (detail.length > 1000) detail = detail.substring(0, 1000)
                    response.put("ok", false).put("error", detail)
                } catch (_: org.json.JSONException) { }
            }
            try {
                ParcelFileDescriptor.AutoCloseOutputStream(pipe[1]).use { output ->
                    output.write(response.toString().toByteArray(StandardCharsets.UTF_8))
                }
            } catch (_: IOException) { /* The app may close its pipe or exit during a command. */ }
        }, "shizuku-command")
        worker.isDaemon = true
        worker.start()
        return pipe[0]
    }
    override fun destroy() { kotlin.system.exitProcess(0) }
}
