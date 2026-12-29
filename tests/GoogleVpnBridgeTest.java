package cn.lin.wificalling;

import org.json.JSONObject;

public final class GoogleVpnBridgeTest {
    private static final String PKG = "com.google.android.apps.privacy.wildlife";
    private static final String BASE = "package:" + PKG + " uid:12345\nalways=" + PKG +
        "\nlockdown=0\nairplane=0\n    mCallState=0\n    mCallState=0\n" +
        "    Active package name: " + PKG + "\n    Active vpn type: 2\n" +
        "Active default network: 701\nCurrent Networks:\n" +
        "  NetworkAgentInfo{network{701} handle{0} ni{WIFI CONNECTED extra: HIDDEN} " +
        "Transports: WIFI Capabilities: INTERNET&TRUSTED&NOT_VPN&VALIDATED&NOT_SUSPENDED OwnerUid: 1000}\n";
    private static final String VPN = "  NetworkAgentInfo{network{702} ni{VPN CONNECTED extra: NEVER_SHARE} " +
        "InterfaceName: ipsec7 Transports: WIFI|VPN Capabilities: INTERNET&TRUSTED&VALIDATED&NOT_SUSPENDED " +
        "OwnerUid: 12345 UnderlyingNetworks: [701]}\n";

    public static void main(String[] args) throws Exception {
        String connected = BASE + VPN;
        String absent = BASE.replace("vpn type: 2", "vpn type: -1");
        JSONObject ok = check(connected, "CONNECTED");
        if (!ok.getBoolean("usable") || !ok.getBoolean("alwaysOn") || !ok.getBoolean("callIdle") ||
            ok.getBoolean("lockdown") || ok.getInt("network") != 701) throw new AssertionError("Unexpected flags");
        check(connected.replace("12345", "10999"), "CONNECTED");
        check(BASE, "RETRYING");
        check(BASE.replace("vpn type: 2","vpn type: 0"), "UNKNOWN");
        check(connected.replace("InterfaceName: ipsec7", "InterfaceName: null"), "CONNECTING");
        check(connected.replace("InterfaceName: ipsec7", ""), "CONNECTING");
        check(BASE + VPN.replace("VPN CONNECTED", "VPN CONNECTING"), "CONNECTING");
        check(BASE + VPN.replace("VALIDATED", "PARTIAL_CONNECTIVITY"), "CONNECTING");
        check(BASE + VPN.replace("[701]", "[709]"), "CONNECTING");
        check(BASE + VPN.replace("OwnerUid: 12345", "OwnerUid: 12346"), "OTHER");
        check(connected.replace("package name: " + PKG, "package name: com.example.other"), "OTHER");
        check(connected + VPN.replace("12345", "12346"), "OTHER");
        check(BASE + VPN.replace("OwnerUid: 12345", ""), "UNKNOWN");
        check(connected.replace("Current Networks:", ""), "UNKNOWN");
        check(connected.replace("Transports: WIFI|VPN", "changed-format"), "UNKNOWN");
        check(absent.replace("package:" + PKG, "package:com.example"), "UNKNOWN");
        check("Permission Denial", "UNKNOWN");
        check(absent, "ABSENT");
        if (check(absent.replace("always=" + PKG, "always=null"), "ABSENT").getBoolean("alwaysOn") ||
            !check(absent.replace("lockdown=0", "lockdown=1"), "ABSENT").getBoolean("lockdown") ||
            !check(absent.replace("airplane=0", "airplane=1"), "ABSENT").getBoolean("airplaneWifi") ||
            check(absent.replace("airplane=0", "airplane=1").replace("WIFI", "CELLULAR"), "ABSENT").getBoolean("usable") ||
            check(absent.replace("VALIDATED", "CAPTIVE_PORTAL"), "ABSENT").getBoolean("usable") ||
            check(absent.replaceFirst("mCallState=0", "mCallState=2"), "ABSENT").getBoolean("callIdle") ||
            check(absent.replace("mCallState=0", ""), "ABSENT").getBoolean("callIdle"))
            throw new AssertionError("Unsafe to switch");
        System.out.println("Google VPN: owner, underlying network, transition, competing VPN and safety guards passed");
    }

    private static JSONObject check(String sample, String expected) throws Exception {
        JSONObject result = GoogleVpnBridge.parse(sample);
        if (!expected.equals(result.getString("vpn"))) throw new AssertionError(expected + " vs " + result);
        if (result.length() > 7 || result.toString().contains(PKG) || result.toString().contains("HIDDEN")
            || result.toString().contains("NEVER_SHARE")) throw new AssertionError("Private fields crossed the pipe");
        return result;
    }
}
