package cn.lin.wificalling

import org.json.JSONObject

/** Read-only root session. No dumps, package names, SSIDs or addresses leave this process. */
internal object GoogleVpnBridge {
    private const val GOOGLE = "com.google.android.apps.privacy.wildlife"

    // Restrict the scope to the primary user. All commands are fixed, never built from messages.
    private val sample = """
        set -eo pipefail
        [ "$(cmd activity get-current-user)" = 0 ]
        cmd package list packages -U --user 0 $GOOGLE
        echo always=$(settings --user 0 get secure always_on_vpn_app)
        echo lockdown=$(settings --user 0 get secure always_on_vpn_lockdown)
        echo airplane=$(settings get global airplane_mode_on)
        dumpsys -t 2 telephony.registry | grep -E '^[[:space:]]*mCallState='
        dumpsys -t 2 vpn_management | grep -E '^[[:space:]]*Active (package name|vpn type):'
        dumpsys -t 2 connectivity | grep -E '^[[:space:]]*(Active default network:|Current Networks:|NetworkAgentInfo)'
    """.trimIndent()

    private val agentId = Regex("""^NetworkAgentInfo\{network\{(\d+)\}""")
    private val transports = Regex("""\bTransports: ([A-Z0-9_|]+)""")
    private val capabilities = Regex("""\bCapabilities: ([A-Z0-9_&]+)""")
    private val owner = Regex("""\bOwnerUid: (\d+)\b""")
    private val underlying = Regex("""\bUnderlyingNetworks: \[(\d+)\]""")

    private data class Agent(val id: Int, val vpn: Boolean, val ready: Boolean, val uid: Int?,
                             val base: Int?, val wifi: Boolean, val hasInterface: Boolean)

    private fun agent(line: String): Agent? {
        val id = agentId.find(line)?.groupValues?.get(1)?.toIntOrNull() ?: return null
        val kinds = transports.find(line)?.groupValues?.get(1)?.split('|') ?: return null
        val caps = capabilities.find(line)?.groupValues?.get(1)?.split('&') ?: return null
        val vpn = "VPN" in kinds
        if (vpn != line.contains("ni{VPN ") || vpn == ("NOT_VPN" in caps)) return null
        val ready = line.substringAfter("ni{", "").substringBefore('}').contains(" CONNECTED ") &&
            "INTERNET" in caps && "VALIDATED" in caps && "NOT_SUSPENDED" in caps &&
            "CAPTIVE_PORTAL" !in caps && "PARTIAL_CONNECTIVITY" !in caps
        return Agent(id, vpn, ready, owner.find(line)?.groupValues?.get(1)?.toIntOrNull(),
            underlying.find(line)?.groupValues?.get(1)?.toIntOrNull(), "WIFI" in kinds,
            Regex("""\bInterfaceName: (?!null\b)[A-Za-z0-9_.-]+""").containsMatchIn(line))
    }

    private fun unknown() = JSONObject().put("vpn", "UNKNOWN").put("usable", false).put("network", 0)
        .put("alwaysOn", false).put("lockdown", true).put("callIdle", false)

    @JvmStatic fun parse(text: String): JSONObject {
        val lines = text.lineSequence().map { it.trim() }.toList()
        fun value(prefix: String) = lines.singleOrNull { it.startsWith(prefix) }?.removePrefix(prefix)?.trim()
        val uid = value("package:$GOOGLE uid:")?.toIntOrNull() ?: return unknown()
        val always = value("always=")?.takeIf { it.isNotBlank() } ?: return unknown()
        val lockdown = value("lockdown=")
        val airplane = value("airplane=")
        val calls = lines.filter { it.startsWith("mCallState=") }
        if (uid !in 10000..99999 || lockdown !in setOf("0", "1", "null") || airplane !in setOf("0", "1"))
            return unknown()
        val activeId = value("Active default network:")?.toIntOrNull() ?: return unknown()
        val types = lines.filter { it.startsWith("Active vpn type:") }
            .map { it.substringAfter(':').trim().toIntOrNull() ?: return unknown() }
        if ("Current Networks:" !in lines || types.isEmpty() || types.any { it != -1 && it !in 1..3 }) return unknown()
        val activeCount = types.count { it != -1 }
        val agents = lines.filter { it.startsWith("NetworkAgentInfo") }.map { agent(it) ?: return unknown() }
        val base = agents.singleOrNull { it.id == activeId && !it.vpn } ?: return unknown()
        val tunnels = agents.filter { it.vpn }
        val google = tunnels.singleOrNull()
        val vpn = when {
            tunnels.size > 1 || activeCount > 1 -> "OTHER"
            google != null && google.uid == null -> "UNKNOWN"
            google != null && google.uid != uid -> "OTHER"
            google == null && activeCount == 0 -> "ABSENT"
            lines.none { it == "Active package name: $GOOGLE" } -> "OTHER"
            // An IKE retry may leave a platform VPN without any tunnel for many minutes.
            google == null && 2 in types -> "RETRYING"
            google == null || !google.hasInterface || !google.ready ||
                activeCount == 0 || google.base != base.id -> "CONNECTING"
            else -> "CONNECTED"
        }
        return JSONObject().put("vpn", vpn).put("network", base.id)
            .put("usable", base.ready && (airplane == "0" || base.wifi))
            .put("airplaneWifi", airplane == "1" && base.wifi)
            .put("alwaysOn", always == GOOGLE).put("lockdown", lockdown == "1")
            .put("callIdle", calls.isNotEmpty() && calls.all { it == "mCallState=0" })
    }

    @JvmStatic fun main(args: Array<String>) {
        check(android.os.Process.myUid() == 0)
        val input = System.`in`.bufferedReader()
        while (input.readLine() == "inspect") {
            val result = try {
                parse(RootRunner.runProcess(ProcessBuilder("/system/bin/sh", "-c", sample), 8))
            } catch (_: Exception) { unknown() }
            println(result)
            if (System.out.checkError()) break
        }
    }
}
