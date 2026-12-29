package cn.lin.wificalling;

import org.json.JSONObject;
import java.util.Objects;

public final class WifiIpv6PolicyTest {
    public static void main(String[] args) throws Exception {
        JSONObject api = new JSONObject().put("outbound_mode", "代理（仅 IPv4）");
        equal(NetProxyStatus.RELOADING, WifiIpv6Bridge.proxyStatus(api.put("state", "starting")));
        equal(NetProxyStatus.IPV4_ONLY, WifiIpv6Bridge.proxyStatus(api.put("state", "ready")));
        equal(NetProxyStatus.UNKNOWN_MODE, WifiIpv6Bridge.proxyStatus(api.put("outbound_mode", "unknown")));
        equal(NetProxyStatus.OTHER, WifiIpv6Bridge.proxyStatus(api.put("outbound_mode", "Proxy")));
        equal(NetProxyStatus.STOPPED, WifiIpv6Bridge.proxyStatus(api.put("state", "stopped")));

        WifiIpv6Mode.Companion modes = WifiIpv6Mode.Companion;
        equal(WifiIpv6Mode.SYSTEM, modes.restored(true, null));
        equal(WifiIpv6Mode.SYSTEM, modes.restored(true, false));
        equal(WifiIpv6Mode.SYSTEM, modes.restored(false, null));
        equal(WifiIpv6Mode.ON, modes.restored(false, true));
        equal(WifiIpv6Mode.OFF, modes.restored(false, false));
        equal(null, modes.recorded("LINKED"));
        equal(null, modes.recorded("LINKED_GUARD"));
        equal(null, modes.recorded("SYSTEM").getEnabled());
        equal(true, modes.recorded("ON").getEnabled());
        equal(false, modes.recorded("OFF").getEnabled());
        System.out.println("Wi-Fi IPv6: manual preferences, retired commands and read-only proxy status passed");
    }

    private static void equal(Object expected, Object actual) {
        if (!Objects.equals(expected, actual)) throw new AssertionError("Expected " + expected + ", got " + actual);
    }
}
