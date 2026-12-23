package cn.lin.wificalling

import android.annotation.SuppressLint
import android.content.Context
import android.net.InetAddresses
import android.os.Handler
import android.os.Looper
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONObject
import java.net.InetAddress

/** Disposable local page. No remote content, JavaScript bridge, tracks, peer or permissions. */
internal class WebRtcProbe(private val context: Context, private val stun: Boolean,
                           private val done: (List<InetAddress>, Int, Boolean) -> Unit) {
    private var page: WebView? = null
    private val handler = Handler(Looper.getMainLooper())

    @SuppressLint("SetJavaScriptEnabled")
    fun start() {
        try {
            val view = WebView(context)
            page = view
            view.settings.apply {
                allowFileAccess = false
                allowContentAccess = false
                blockNetworkLoads = true
                javaScriptEnabled = true
            }
            view.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String) {
                    if (view == page) poll()
                }
                override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                    if (view == page) {
                        handler.removeCallbacksAndMessages(null)
                        page = null
                        view.destroy()
                        done(emptyList(), 0, true)
                    }
                    return true
                }
            }
            val servers = if (stun) """[{urls:"stun:stun.l.google.com:19302"}]""" else "[]"
            view.loadDataWithBaseURL("https://pixel-helper.invalid/", HTML.replace("ICE_SERVERS", servers),
                "text/html", "utf-8", null)
        } catch (_: RuntimeException) {
            close()
            done(emptyList(), 0, true)
        }
    }

    private fun poll() {
        val active = page ?: return
        active.evaluateJavascript("window.probe") { answer ->
            if (active != page) return@evaluateJavascript
            val result = runCatching { JSONObject(answer) }.getOrNull()
            if (result == null || !result.optBoolean("done")) {
                handler.postDelayed(::poll, 300)
                return@evaluateJavascript
            }
            val raw = result.optJSONArray("ips")?.strings().orEmpty().distinct()
            val ips = raw.mapNotNull { value -> runCatching { InetAddresses.parseNumericAddress(value) }.getOrNull() }
            close()
            done(ips, raw.size - ips.size, result.optBoolean("failed"))
        }
    }

    fun close() {
        handler.removeCallbacksAndMessages(null)
        val active = page ?: return
        page = null
        active.stopLoading()
        active.destroy()
    }

    private companion object {
        const val HTML = """<!doctype html><meta charset="utf-8"><script>
            window.probe = {ips:[], done:false, failed:false}
            let pc
            function finish(failed) {
                if (probe.done) return
                probe.failed = failed
                probe.done = true
                if (pc) pc.close()
            }
            async function gather() {
                pc = new RTCPeerConnection({iceServers:ICE_SERVERS})
                pc.onicecandidate = event => {
                    if (!event.candidate) return finish(false)
                    let address = event.candidate.address || event.candidate.candidate.split(" ")[4]
                    if (address) probe.ips.push(address)
                }
                pc.createDataChannel("probe")
                await pc.setLocalDescription(await pc.createOffer())
            }
            setTimeout(() => finish(true), 8000)
            gather().catch(() => finish(true))
        </script>"""
    }
}
