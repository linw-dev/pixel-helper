package cn.lin.wificalling;

import java.util.Collections;
import org.json.JSONObject;

/** A shared summary must not identify a subscription or conflate two SIMs in one slot. */
public final class ConnectionPointTest {
    private static ConnectionPoint capture(int sub, boolean registered, NetProxyStatus proxy) throws Exception {
        VoicePoint card = new VoicePoint(new JSONObject().put("subId",sub).put("slot",0)
                .put("operatorNumeric","999886").put("displayName","EXAMPLE_PRIVATE_NAME")
                .put("wfc",new JSONObject().put("imsRegistered",registered)));
        NetworkStatus network = new NetworkStatus(Transport.WIFI,Connection.VALID,
                new LinkFacts(true,Ipv6Scope.LOCAL,2,0,false,false,1500,true,true,false,false),
                false,false,Ipv6Scope.LOCAL,null);
        return new ConnectionPoint("09:12",network,WifiIpv6Mode.SYSTEM,true,"09:09",
                Collections.singletonList(card),"09:10",proxy);
    }

    public static void main(String[] args) throws Exception {
        ConnectionPoint original = capture(77123,false,NetProxyStatus.STOPPED);
        String joined = capture(77123,true,NetProxyStatus.IPV4_ONLY).report(original);
        if (!joined.contains("未注册 → 已注册") || !joined.contains("服务已停止 → 代理（仅 IPv4）"))
            throw new AssertionError("Missing matched observation changes");
        String replaced = capture(99234,true,null).report(original);
        if (replaced.contains("未注册 → 已注册") || !replaced.contains("未对比出站模式"))
            throw new AssertionError("Compared different subscriptions or stale proxy information");
        for (String marker : new String[]{"77123","99234","999886","EXAMPLE_PRIVATE_NAME"})
            if ((joined + replaced).contains(marker)) throw new AssertionError("Unexpected identifying field");
        System.out.println("ConnectionPoint: SIM matching, proxy comparison and report privacy passed");
    }
}
