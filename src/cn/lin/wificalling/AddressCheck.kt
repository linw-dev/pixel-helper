package cn.lin.wificalling

import android.net.InetAddresses
import android.net.IpPrefix
import android.net.LinkAddress
import android.text.InputType
import android.view.View
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import java.net.Inet6Address

/** Results describe a match without retaining the input or any address from LinkProperties. */
internal data class AddressMatch(val title: String, val explanation: String, val exact: Boolean = false) {
    companion object {
        fun find(target: Inet6Address, links: List<Pair<String, List<LinkAddress>>>): AddressMatch? {
            if (links.isEmpty()) return null
            val exact = linkedSetOf<String>()
            val prefixes = linkedSetOf<String>()
            for ((label, addresses) in links) for (entry in addresses) {
                val ip = entry.address as? Inet6Address ?: continue
                if (ip == target) exact += label
                else if (target.globalUnicast && ip.globalUnicast && entry.prefixLength in 1..127 &&
                    IpPrefix(ip, entry.prefixLength).contains(target)) prefixes += "$label /${entry.prefixLength}"
            }
            return when {
                exact.isNotEmpty() -> {
                    val note = if (target.globalUnicast)
                        "该 IPv6 与本机接口的全局地址完全一致。若来自网页，说明它获得了这个地址。"
                    else "与本机地址完全一致。这类地址不在通常使用的公网 IPv6 范围内。"
                    AddressMatch("与 ${exact.joinToString("、")} 一致", note, true)
                }
                prefixes.isNotEmpty() -> AddressMatch("仅前缀相同",
                    "与 ${prefixes.joinToString("、")} 同网段。可能来自其他设备或已轮换的临时地址，不能确认属于本机。")
                else -> AddressMatch("未匹配当前接口",
                    "检查范围为 ${links.map { it.first }.distinct().joinToString("、")}。地址可能已变化或来自其他出口，不能据此排除暴露。")
            }
        }
    }
}

internal fun MainActivity.showAddressCheck() {
    val panel = column()
    paragraph(panel, "将浏览器 WebRTC 候选中的单个 IPv6 粘贴到这里，核对它是否来自当前 Wi-Fi、移动网络或默认网络。")
    val input = EditText(this).apply {
        inputStyle(this)
        isSingleLine = true
        isSaveEnabled = false
        importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        importantForContentCapture = View.IMPORTANT_FOR_CONTENT_CAPTURE_NO
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        imeOptions = imeOptions or EditorInfo.IME_ACTION_DONE
        hint = "例如 2001:db8::1"
        contentDescription = "要核对的 IPv6 地址"
    }
    panel.addView(input, fill(top = 8))
    val result = column()
    val heading = bold("", 17)
    result.addView(heading)
    val detail = paragraph(result, "")
    result.visibility = View.GONE
    val compare = button("在本机核对", true) {}
    compare.isEnabled = false
    compare.setOnClickListener {
        val value = input.text.toString().trim().removeSurrounding("[", "]")
        val address = if ('%' in value) null else try {
            InetAddresses.parseNumericAddress(value) as? Inet6Address
        } catch (_: IllegalArgumentException) { null }
        if (address == null || address.isMulticastAddress || address.isLoopbackAddress || address.isAnyLocalAddress) {
            input.error = "请输入单个 IPv6 单播地址，不含网址、端口或前缀长度。"
            return@setOnClickListener
        }
        input.windowInsetsController?.hide(WindowInsets.Type.ime())
        input.text.clear()
        input.isEnabled = false
        compare.text = "正在核对…"
        network.compare(address) { match ->
            if (!input.isAttachedToWindow) return@compare
            input.isEnabled = true
            compare.text = "在本机核对"
            result.visibility = View.VISIBLE
            heading.text = match?.title ?: "暂时无法核对"
            heading.setTextColor(if (match?.exact == true && address.globalUnicast) WARN else INK)
            detail.text = match?.explanation ?: "可见网络发生了变化，或系统未提供接口信息。连接稳定后再试。"
        }
    }
    input.onTextChanged {
        result.visibility = View.GONE
        compare.isEnabled = it.isNotBlank()
    }
    input.setOnEditorActionListener { _, action, _ ->
        action == EditorInfo.IME_ACTION_DONE && compare.isEnabled && compare.performClick()
    }
    addFull(panel, compare)
    panel.addView(result, fill(top = 18))
    paragraph(panel, "只在点击时比对，随后清空输入。不访问检测网站，不查询域名，也不记录地址。")
    if (tab != Screen.IPV6) listRow(panel, R.drawable.ic_wifi, "Wi-Fi IPv6", "查看控制方式") { open(Screen.IPV6) }
    showPanel("核对 WebRTC 地址", panel)
}
