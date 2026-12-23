package cn.lin.wificalling;

import org.json.JSONObject;

public final class AppPolicyTest {
    public static void main(String[] args) throws Exception {
        JSONObject app = new JSONObject("{enabled:false,mode:'blacklist',proxy_apps:['0:org.keep'],"
            + "bypass_apps:['10:org.example']}");
        JSONObject change = new JSONObject("{kind:'app',mode:'blacklist',id:'0:org.example',add:true}");
        ProxyBridge.INSTANCE.updateApp$main(app, change);
        if (app.getBoolean("enabled") || app.getJSONArray("bypass_apps").length() != 2 ||
            !"0:org.keep".equals(app.getJSONArray("proxy_apps").getString(0))) throw new AssertionError("Other fields changed");
        try {
            ProxyBridge.INSTANCE.updateApp$main(app, change);
            throw new AssertionError("Stale operation accepted");
        } catch (IllegalArgumentException expected) {}
        ProxyBridge.INSTANCE.updateApp$main(app, change.put("add",false));
        if (!"10:org.example".equals(app.getJSONArray("bypass_apps").getString(0))) throw new AssertionError("Other profile changed");
        try {
            ProxyBridge.INSTANCE.updateApp$main(new JSONObject("{enabled:false,mode:'whitelist',proxy_apps:[]}"),
                new JSONObject("{kind:'policy',mode:'whitelist',enable:true}"));
            throw new AssertionError("Empty whitelist enabled");
        } catch (IllegalArgumentException expected) {}
        JSONObject flip = new JSONObject("{kind:'list',mode:'blacklist'}");
        app.put("enabled",true);
        JSONObject edit = new JSONObject("{kind:'app',mode:'blacklist',target:'whitelist',id:'0:org.sample',add:true}");
        ProxyBridge.INSTANCE.updateApp$main(app,edit);
        if (!"blacklist".equals(app.getString("mode")) || app.getJSONArray("proxy_apps").length()!=2 ||
            app.getJSONArray("bypass_apps").length()!=1) throw new AssertionError("Editing other list switched strategy");
        ProxyBridge.INSTANCE.updateApp$main(app,flip);
        if (!"whitelist".equals(app.getString("mode")) || !app.getBoolean("enabled")) throw new AssertionError("Switch lost enabled flag");
        edit.put("mode","whitelist").put("add",false);
        ProxyBridge.INSTANCE.updateApp$main(app,edit);
        try {
            ProxyBridge.INSTANCE.updateApp$main(app,edit.put("id","0:org.keep"));
            throw new AssertionError("Last active proxy removed");
        } catch (IllegalArgumentException expected) {}
        ProxyBridge.INSTANCE.updateApp$main(app,flip.put("mode","whitelist"));
        if (!"blacklist".equals(app.getString("mode")) || !"0:org.keep".equals(app.getJSONArray("proxy_apps").getString(0)))
            throw new AssertionError("Cannot return to original list");
        java.util.List<ClientApp> group = java.util.Arrays.asList(
            new ClientApp("org.same","Shared",10001), new ClientApp("org.reader","Reader",10001));
        JSONObject policy = new JSONObject("{mode:'blacklist',entries:['0:org.reader']}");
        if (new AppListScope(policy).includes(group)) throw new AssertionError("Shared UID bypass");
        if (!new AppListScope(policy.put("mode","whitelist")).includes(group))
            throw new AssertionError("Shared UID inclusion");
        if (new AppListScope(policy).includes(java.util.Collections.singletonList(new ClientApp("org.reader","Reader",1010001))))
            throw new AssertionError("Profile match must include Android user");
        System.out.println("NetProxy app list: profile isolation, reversibility, stale change and empty list passed");
    }
}
