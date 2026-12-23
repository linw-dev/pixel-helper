package cn.lin.wificalling

import java.util.regex.Pattern

/** Incremental parser for one GOOGGETNV response. No modem I/O. */
class ModemNvResponse @JvmOverloads constructor(@JvmField val id: String, private val write: Boolean = false) {
    class Entry(@JvmField val index: Int, @JvmField val value: String)

    @JvmField val entries: MutableList<Entry> = ArrayList()
    private val line = StringBuilder()
    @JvmField var terminal = ""
    @JvmField var error = ""

    fun append(bytes: ByteArray, length: Int) {
        for (i in 0 until length) {
            if (done()) break
            val value = bytes[i].toInt() and 0xff
            if (value == '\r'.code || value == '\n'.code) {
                parseLine(line.toString().trim { it <= ' ' })
                line.setLength(0)
            } else if (value >= 32 && value < 127) {
                line.append(value.toChar())
            } else {
                error = "non_text_response"
            }
        }
    }

    fun done(): Boolean = terminal.isNotEmpty()
    fun ok(): Boolean = terminal == "OK" && error.isEmpty() && (write || entries.isNotEmpty())
    fun status(): String {
        if (error.isNotEmpty()) return error
        if (!done()) return "incomplete"
        if (terminal != "OK") return "modem_error"
        if (write) return "accepted"
        return if (entries.isEmpty()) "empty_response" else "read"
    }

    private fun parseLine(text: String) {
        if (text == "OK" || text == "ERROR" || text.startsWith("+CME ERROR:") || text.startsWith("+CMS ERROR:")) {
            terminal = text
            return
        }
        if (!text.startsWith("+GOOGGETNV:")) return
        if (write) { error = "unexpected_readback"; return }
        val match = VALUE.matcher(text)
        if (!match.matches()) { error = "invalid_response"; return }
        if (id != match.group(1)) { error = "unexpected_item"; return }
        val index = try { match.group(2)!!.toInt() }
            catch (invalid: NumberFormatException) { error = "invalid_index"; return }
        for (entry in entries) {
            if (entry.index == index) { error = "duplicate_index"; return }
        }
        entries.add(Entry(index, match.group(3)!!))
    }

    companion object {
        private val VALUE = Pattern.compile("^\\+GOOGGETNV:\\s*\"([^\"]+)\"\\s*,\\s*([0-9]+)\\s*,\\s*\"([^\"]+)\"\\s*$")
    }
}
