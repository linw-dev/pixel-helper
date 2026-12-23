package cn.lin.wificalling;

import java.net.InetAddress;
import java.util.Collections;

public final class PrivacyFindingsTest {
    public static void main(String[] args) throws Exception {
        InetAddress wifi = InetAddress.getByName("2001:db8:10::12");
        InetAddress exit = InetAddress.getByName("2001:db8:20::34");
        PrivacyFindings rules = PrivacyFindings.INSTANCE;
        Finding exact = rules.webRtc(Collections.singletonList(wifi), Collections.singletonMap(wifi, "Wi-Fi"),
                Collections.singletonList(exit), 1, false);
        if (!exact.getAttention() || !exact.getExplanation().contains("Wi-Fi IPv6")
                || exact.toString().contains("2001:")) throw new AssertionError("Local match or report privacy");
        Finding unknown = rules.webRtc(Collections.singletonList(wifi), Collections.emptyMap(),
                Collections.emptyList(), 0, false);
        if (!unknown.getAttention() || !unknown.getValue().contains("缺少")) throw new AssertionError("Missing baseline");
        Finding local = rules.localIce(Collections.singletonList(wifi), Collections.singletonMap(wifi, "Wi-Fi"), 0, false);
        if (!local.getAttention() || !local.getExplanation().contains("Wi-Fi IPv6") ||
                local.toString().contains("2001:") || local.getKey().equals(exact.getKey()))
            throw new AssertionError("Local-only check must identify interface without disclosing IPs or conflating STUN");
        if (rules.localIce(Collections.emptyList(), Collections.emptyMap(), 1, false).getAttention())
            throw new AssertionError("An mDNS name alone is not an exposed address");
        Finding empty = rules.webRtc(Collections.emptyList(), Collections.emptyMap(), Collections.emptyList(), 0, true);
        if (!empty.getExplanation().contains("无法排除")) throw new AssertionError("A timeout cannot prove privacy");
        if (rules.publicV4(InetAddress.getByName("100.64.10.12"))) throw new AssertionError("CGNAT");
        System.out.println("WebRTC: exact local IPv6, missing reference, timeout and CGNAT passed");
    }
}
