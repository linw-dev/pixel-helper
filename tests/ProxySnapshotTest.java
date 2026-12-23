package cn.lin.wificalling;

import org.json.JSONObject;

public final class ProxySnapshotTest {
    public static void main(String[] args) throws Exception {
        JSONObject service = new JSONObject("{state:'ready',outbound_mode:'Direct',configured_outbound_mode:'Proxy',"
            + "available_outbound_modes:['Direct','Proxy'],core_started_at_millis:2500,secret:'NEVER_SHOW'}");
        JSONObject policy = new JSONObject("{live:true,core_started_at_millis:2500,groups:[{tag:'Proxy',selectable:true,"
            + "selected:'One',items:[{tag:'One',address:'NEVER_SHOW'},{tag:'Two'},{tag:'https://NEVER_SHOW'}]}]}");
        ProxySnapshot proxy = ProxySnapshot.INSTANCE;
        JSONObject view = proxy.extract(service, policy);
        if (!view.getString("saved").equals("Proxy") || !view.getString("active").equals("Direct") ||
            view.toString().contains("NEVER_SHOW")) throw new AssertionError("Incorrect public snapshot");
        JSONObject change = new JSONObject("{kind:'group',core:2500,group:'Proxy',before:'One',after:'Two'}");
        proxy.confirm(view, change);
        try {
            proxy.confirm(view, change.put("core", 2460));
            throw new AssertionError("Replaced core accepted");
        } catch (IllegalArgumentException expected) {}
        try {
            proxy.confirm(view, change.put("core", 2500).put("before","Three"));
            throw new AssertionError("Stale member accepted");
        } catch (IllegalArgumentException expected) {}
        if (proxy.extract(service,policy.put("core_started_at_millis",2450)).has("groups"))
            throw new AssertionError("Groups came from an earlier generation");
        JSONObject dns = proxy.dns(new JSONObject("{dns:{final:'fallback',servers:[{tag:'g',type:'group',servers:['a']},"
            + "{tag:'a',type:'https',detour:'Proxy'}],rules:[{clash_mode:'Proxy',server:'g',strategy:'ipv4_only'}]},"
            + "outbounds:[{tag:'Proxy',type:'selector'}]}"), new JSONObject("{ebpf:{local:{dns_mode:'respect_policy'}}}"), "Proxy","ebpf");
        if (!dns.getString("path").equals("group") || !dns.getString("strategy").equals("ipv4_only")
            || !dns.getString("intercept").equals("respect_policy")) throw new AssertionError("DNS routing");
        System.out.println("NetProxy: runtime override, stale selection, reduced data and DNS intent passed");
    }
}
