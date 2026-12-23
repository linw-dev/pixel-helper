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

        equal(ProxyState.IPV4_ONLY, NetProxyStatus.IPV4_ONLY.getPolicy());
        equal(ProxyState.OTHER, NetProxyStatus.OTHER.getPolicy());
        equal(ProxyState.STOPPED, NetProxyStatus.STOPPED.getPolicy());
        for (NetProxyStatus status : new NetProxyStatus[]{NetProxyStatus.RELOADING, NetProxyStatus.UNKNOWN_MODE,
                NetProxyStatus.NO_CONFIG, NetProxyStatus.DENIED, NetProxyStatus.INVALID_CONFIG,
                NetProxyStatus.UNREACHABLE, NetProxyStatus.INVALID_REPLY}) equal(ProxyState.UNAVAILABLE, status.getPolicy());

        WifiIpv6Policy controls = new WifiIpv6Policy();
        for (ProxyState state : ProxyState.values()) {
            equal(true, controls.decide(WifiIpv6Mode.ON, state, true, 0).getEnabled());
            equal(false, controls.decide(WifiIpv6Mode.OFF, state, false, 0).getEnabled());
        }
        equal(null, controls.decide(WifiIpv6Mode.SYSTEM, null, true, 0).getEnabled());
        WifiIpv6Mode link = WifiIpv6Mode.LINKED;
        equal(false, controls.decide(link, ProxyState.IPV4_ONLY, false, 0).getEnabled());
        equal(false, controls.decide(link, ProxyState.UNAVAILABLE, false, 100).getEnabled());
        equal(false, controls.decide(link, ProxyState.UNAVAILABLE, false, 120).getEnabled());
        equal(false, controls.decide(link, ProxyState.UNAVAILABLE, false, 160).getEnabled());
        equal(false, controls.decide(link, ProxyState.UNAVAILABLE, false, 4100).getEnabled());
        equal(null, controls.decide(link, ProxyState.UNAVAILABLE, false, 8100).getEnabled());
        equal(null, controls.decide(link, ProxyState.OTHER, true, 0).getEnabled());
        equal(false, controls.decide(link, ProxyState.UNAVAILABLE, true, 0).getEnabled());
        equal(null, controls.decide(link, ProxyState.STOPPED, true, 0).getEnabled());
        System.out.println("Wi-Fi IPv6 policy: manual persistence, NetProxy reload, timeout and confirmed stop passed");
    }

    private static void equal(Object expected, Object actual) {
        if (!Objects.equals(expected, actual)) throw new AssertionError("Expected " + expected + ", got " + actual);
    }
}
