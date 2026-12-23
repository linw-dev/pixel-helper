package cn.lin.wificalling;

import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONObject;
import java.lang.reflect.Proxy;

/** Offline tests: use an Android-compatible org.json implementation before android.jar. */
public final class ConfigHistoryTest {
    public static void main(String[] args) throws Exception {
        repeatedChangesKeepOriginal();
        unchangedSettingsDoNotWrite();
        partialSecondWriteCanRestore();
        unknownValuesPreventWriting();
        persistentWriteIsRemembered();
        changedIdentityOrValuesPreventRestore();
        mixedExternalValuesPreventRestore();
        failedBackupPreventsWriting();
        unconfirmedWriteKeepsBackup();
        emptyCarrierNameCanRestore();
        repeatedCarrierNameChangesKeepOriginal();
        invalidCarrierNameValuesPreventWriting();
        carrierNamesStayWithTheirSim();
        globalRetentionOverridesCarrierPersistence();
        keepAppliedPromotesTemporaryAndKeepsOriginal();
        keepAppliedContinuesAfterFailure();
        keepAppliedRejectsExternalChangesAndWrongSim();
        confirmAgainstDisplayedSimAndValues();
        System.out.println("ConfigHistory: 18 tests passed");
    }

    private static void confirmAgainstDisplayedSimAndValues() throws Exception {
        Fixture fixture = new Fixture();
        JSONObject displayed = new JSONObject(fixture.radio.sim.toString());
        String operator = displayed.getString("operatorNumeric");
        fixture.radio.sim.put("operatorNumeric", "00199");
        reject(() -> fixture.history.applyChecked(displayed, "set-wfc-mode", "0", "0"), "运营商已变化");
        fixture.radio.sim.put("operatorNumeric", operator);
        fixture.radio.wfc().put("roamingMode", (displayed.getJSONObject("wfc").getInt("roamingMode") + 1) % 3);
        reject(() -> fixture.history.applyChecked(displayed, "set-wfc-mode", "0", "0"), "已在其他地方改变");
        equal(0, fixture.radio.writes);
        equal(true, fixture.history.history().isEmpty());
        JSONObject latest = new JSONObject(fixture.radio.sim.toString());
        fixture.history.applyChecked(latest, "set-wfc-enabled", "true");
        equal(1, fixture.radio.writes);
    }

    private static void repeatedChangesKeepOriginal() throws Exception {
        Fixture fixture = new Fixture();
        fixture.history.apply("set-wfc-enabled", "7", "true");
        long savedAt = fixture.record().savedAt;
        fixture.history.apply("set-wfc-enabled", "7", "false");
        equal(savedAt, fixture.record().savedAt);
        equal("关闭", fixture.record().originalText);
        fixture.history.apply("set-wfc-enabled", "7", "true");
        fixture.history.restore(fixture.record());
        equal(false, fixture.radio.wfc().getBoolean("enabled"));
        equal(false, fixture.record().active);
        equal("已恢复原值", fixture.record().status);
    }

    private static void partialSecondWriteCanRestore() throws Exception {
        Fixture fixture = new Fixture();
        fixture.history.apply("set-wfc-mode", "7", "2", "2");
        fixture.radio.failAfterFirstMode = true;
        reject(() -> fixture.history.apply("set-wfc-mode", "7", "1", "1"), "未确认");
        equal(1, fixture.radio.wfc().getInt("mode"));
        equal(2, fixture.radio.wfc().getInt("roamingMode"));
        fixture.radio.failAfterFirstMode = false;
        fixture.history.restore(fixture.record());
        equal(0, fixture.radio.wfc().getInt("mode"));
        equal(0, fixture.radio.wfc().getInt("roamingMode"));
    }

    private static void unchangedSettingsDoNotWrite() throws Exception {
        Fixture fixture = new Fixture();
        JSONObject result = fixture.history.apply("set-wfc-enabled", "7", "false");
        equal(7, result.getJSONArray("subscriptions").getJSONObject(0).getInt("subId"));
        fixture.history.apply("set-wfc-mode", "7", "0", "0");
        equal(0, fixture.radio.writes);
        equal(0, fixture.history.history().size());
        // Equal effective CarrierConfig values still need their requested persistence applied.
        fixture.history.apply("set-wfc-support", "7", "false", "true");
        equal(1, fixture.radio.writes);
        equal(1, fixture.history.history().size());
        equal(true, fixture.record().persistent);
    }

    private static void unknownValuesPreventWriting() throws Exception {
        Fixture fixture = new Fixture();
        fixture.radio.wfc().put("enabled", JSONObject.NULL);
        reject(() -> fixture.history.apply("set-wfc-enabled", "7", "true"), "无法确认");
        equal(0, fixture.radio.writes);
        equal(0, fixture.history.history().size());
        fixture.radio.wfc().put("enabled", false);
        fixture.radio.sim.put("operatorNumeric", "");
        reject(() -> fixture.history.apply("set-wfc-enabled", "7", "true"), "运营商身份");
        equal(0, fixture.radio.writes);
    }

    private static void persistentWriteIsRemembered() throws Exception {
        Fixture fixture = new Fixture();
        fixture.history.apply("set-wfc-support", "7", "true", "false");
        equal(false, fixture.record().persistent);
        fixture.history.apply("set-wfc-support", "7", "false", "true");
        fixture.history.apply("set-wfc-support", "7", "true", "false");
        equal(true, fixture.record().persistent);
        fixture.history.restore(fixture.record());
        equal("set-wfc-support,7,false,true", String.join(",", fixture.radio.lastWrite));
        equal(true, fixture.radio.config().getBoolean(RootBridge.BLOCK_WITHOUT_WWAN));
        equal(false, fixture.radio.config().getBoolean(RootBridge.DEFAULT_ROAMING));

        Fixture temporary = new Fixture();
        temporary.history.apply("set-config", "7", "false", "true", "false");
        temporary.history.restore(temporary.record());
        equal("set-config,7,true,false,false", String.join(",", temporary.radio.lastWrite));
        if (!temporary.record().note.contains("不会删除已有持久覆盖"))
            throw new AssertionError("Temporary override limitations must remain visible");
    }

    private static void changedIdentityOrValuesPreventRestore() throws Exception {
        Fixture fixture = new Fixture();
        fixture.history.apply("set-wfc-mode", "7", "2", "2");
        fixture.radio.sim.put("slot", 1);
        reject(() -> fixture.history.restore(fixture.record()), "SIM 槽位或运营商");
        fixture.radio.sim.put("slot", 0).put("operatorNumeric", "23420");
        reject(() -> fixture.history.restore(fixture.record()), "SIM 槽位或运营商");
        fixture.radio.sim.put("operatorNumeric", "23415").put("subId", 8);
        reject(() -> fixture.history.restore(fixture.record()), "SIM 当前未启用");
        fixture.radio.sim.put("subId", 7);
        fixture.radio.wfc().put("mode", 1);
        reject(() -> fixture.history.restore(fixture.record()), "本记录之外变化");
        equal(1, fixture.radio.writes);
        fixture.radio.wfc().put("mode", 0).put("roamingMode", 0);
        fixture.history.restore(fixture.record());
        equal(2, fixture.radio.writes);
    }

    private static void mixedExternalValuesPreventRestore() throws Exception {
        Fixture fixture = new Fixture();
        fixture.radio.wfc().put("mode", 2).put("roamingMode", 1);
        fixture.history.apply("set-wfc-mode", "7", "0", "0");
        fixture.radio.wfc().put("mode", 2);
        reject(() -> fixture.history.restore(fixture.record()), "本记录之外变化");
        reject(() -> fixture.history.apply("set-wfc-mode", "7", "1", "1"), "本记录之外变化");
        equal(1, fixture.radio.writes);
        fixture.radio.wfc().put("mode", 0);
        fixture.history.restore(fixture.record());
        equal(2, fixture.radio.wfc().getInt("mode"));
        equal(1, fixture.radio.wfc().getInt("roamingMode"));
    }

    private static void failedBackupPreventsWriting() throws Exception {
        Fixture fixture = new Fixture();
        fixture.storage.failCommit = true;
        reject(() -> fixture.history.apply("set-wfc-enabled", "7", "true"), "无法保存");
        equal(0, fixture.radio.writes);
    }

    private static void unconfirmedWriteKeepsBackup() throws Exception {
        Fixture fixture = new Fixture();
        fixture.radio.failReadAfterWrite = true;
        reject(() -> fixture.history.apply("set-wfc-enabled", "7", "true"), "原值记录已保留");
        // Reopen from storage to verify recovery does not depend on an in-memory record.
        fixture.history = new ConfigHistory(fixture.storage.preferences, fixture.radio);
        equal(true, fixture.record().active);
        fixture.radio.failReadAfterWrite = false;
        fixture.history.restore(fixture.record());
        equal(false, fixture.radio.wfc().getBoolean("enabled"));
    }

    private static void emptyCarrierNameCanRestore() throws Exception {
        Fixture fixture = new Fixture();
        fixture.history.apply("set-wfc-name", "7", "3", "3", "-1", "true", "主卡通话", "false");
        equal("WLAN 通话名称", fixture.record().title);
        fixture.history.restore(fixture.record());
        equal("set-wfc-name,7,0,0,-1,false,,false", String.join(",", fixture.radio.lastWrite));
        equal("", fixture.radio.config().getString(RootBridge.CARRIER_NAME));
        equal(-1, fixture.radio.config().getInt(RootBridge.WFC_FLIGHT_NAME_FORMAT));
        equal(false, fixture.record().active);
    }

    private static void repeatedCarrierNameChangesKeepOriginal() throws Exception {
        Fixture fixture = new Fixture();
        String original = "  主卡 \"家用\" '主号'  ";
        fixture.radio.config().put(RootBridge.CARRIER_NAME, original)
                .put(RootBridge.CARRIER_NAME_OVERRIDE, true);
        fixture.history.apply("set-wfc-name", "7", "3", "3", "-1", "true", " 工作卡 ", "false");
        long savedAt = fixture.record().savedAt;
        equal(" 工作卡 ", fixture.radio.config().getString(RootBridge.CARRIER_NAME));
        fixture.history.apply("set-wfc-name", "7", "2", "2", "2", "false", "", "true");
        fixture.history.apply("set-wfc-name", "7", "0", "0", "-1", "true", "副卡", "false");
        equal(savedAt, fixture.record().savedAt);
        equal(true, fixture.record().persistent);
        if (!fixture.record().originalText.contains(original))
            throw new AssertionError("Original name must preserve quotes and surrounding spaces");
        fixture.history.restore(fixture.record());
        equal(original, fixture.radio.lastWrite[6]);
        equal("true", fixture.radio.lastWrite[7]);
        equal(original, fixture.radio.config().getString(RootBridge.CARRIER_NAME));
        equal(true, fixture.radio.config().getBoolean(RootBridge.CARRIER_NAME_OVERRIDE));
        equal(false, fixture.radio.config().getBoolean(RootBridge.WFC_AVAILABLE));
        equal(true, fixture.radio.config().getBoolean(RootBridge.BLOCK_WITHOUT_WWAN));
        equal(false, fixture.radio.config().getBoolean(RootBridge.DEFAULT_ROAMING));
        equal(false, fixture.radio.wfc().getBoolean("enabled"));
    }

    private static void invalidCarrierNameValuesPreventWriting() throws Exception {
        Fixture fixture = new Fixture();
        reject(() -> fixture.history.apply("set-wfc-name", "7", "-1", "0", "-1", "true", "主卡", "false"),
                "无效 WLAN 通话名称格式");
        reject(() -> fixture.history.apply("set-wfc-name", "7", "0", "0", "-2", "true", "主卡", "false"),
                "无效 WLAN 通话名称格式");
        for (String name : new String[]{"主\0卡", "主\n卡", "主\r卡", "主\t卡"}) {
            reject(() -> fixture.history.apply("set-wfc-name", "7", "0", "0", "-1", "true", name, "false"),
                    "控制字符");
        }
        fixture.radio.config().put(RootBridge.CARRIER_NAME, JSONObject.NULL);
        reject(() -> fixture.history.apply("set-wfc-name", "7", "0", "0", "-1", "true", "主卡", "false"),
                "无法确认设置原值");
        equal(0, fixture.radio.writes);
        equal(0, fixture.history.history().size());
    }

    private static void carrierNamesStayWithTheirSim() throws Exception {
        Fixture fixture = new Fixture();
        fixture.radio.secondSim = new JSONObject(fixture.radio.sim.toString()).put("subId", 8).put("slot", 1);
        fixture.history.apply("set-wfc-name", "7", "3", "3", "-1", "true", "主卡", "false");
        ConfigHistory.Record firstRecord = fixture.record();
        fixture.history.apply("set-wfc-name", "8", "0", "0", "-1", "true", "工作卡", "false");
        equal(2, fixture.history.history().size());
        fixture.history.restore(firstRecord);
        equal("", fixture.radio.config().getString(RootBridge.CARRIER_NAME));
        equal("工作卡", fixture.radio.secondSim.getJSONObject("config").getString(RootBridge.CARRIER_NAME));
    }

    private static void globalRetentionOverridesCarrierPersistence() throws Exception {
        Fixture fixture = new Fixture();
        boolean[] retain = {true};
        fixture.history = new ConfigHistory(fixture.storage.preferences, fixture.radio, () -> retain[0]);
        String[] request = {"set-wfc-name", "7", "3", "3", "-1", "true", "主卡", "false"};
        fixture.history.apply(request);
        equal("false", request[7]);
        equal("true", fixture.radio.lastWrite[7]);
        equal(true, fixture.record().persistent);
        // Turning off the global preference affects future requests, not already-persistent values.
        retain[0] = false;
        fixture.history.apply("set-wfc-name", "7", "0", "0", "-1", "true", "工作卡", "false");
        equal("false", fixture.radio.lastWrite[7]);
        equal(true, fixture.record().persistent);
        fixture.history.restore(fixture.record());
        equal("set-wfc-name,7,0,0,-1,false,,true", String.join(",", fixture.radio.lastWrite));
    }

    private static void keepAppliedPromotesTemporaryAndKeepsOriginal() throws Exception {
        Fixture fixture = new Fixture();
        JSONObject originalConfig = new JSONObject(fixture.radio.config().toString());
        fixture.history.apply("set-wfc-name", "7", "3", "3", "-1", "true", "主卡", "false");
        ConfigHistory.Record original = fixture.record();
        fixture.history.apply("set-wfc-enabled", "7", "true");
        fixture.history.apply("set-wfc-support", "7", "true", "false");
        fixture.history.restore(fixture.record("set-wfc-support"));
        // A restart can remove a temporary override while keeping native WFC settings.
        fixture.radio.sim.put("config", originalConfig);
        fixture.history = new ConfigHistory(fixture.storage.preferences, fixture.radio);
        int before = fixture.radio.writes;
        JSONObject result = fixture.history.keepApplied();
        equal(1, result.getInt("succeeded"));
        equal(0, result.getJSONArray("failures").length());
        equal(before + 1, fixture.radio.writes);
        equal("set-wfc-name,7,3,3,-1,true,主卡,true", String.join(",", fixture.radio.lastWrite));
        ConfigHistory.Record retained = fixture.record("set-wfc-name");
        equal(original.savedAt, retained.savedAt);
        equal(original.originalText, retained.originalText);
        equal(true, retained.persistent);
        equal(true, fixture.radio.wfc().getBoolean("enabled"));
        equal(false, fixture.record("set-wfc-support").active);
        fixture.history.restore(retained);
        equal("set-wfc-name,7,0,0,-1,false,,true", String.join(",", fixture.radio.lastWrite));
    }

    private static void keepAppliedContinuesAfterFailure() throws Exception {
        Fixture fixture = new Fixture();
        fixture.history.apply("set-wfc-support", "7", "true", "false");
        fixture.history.apply("set-wfc-name", "7", "3", "3", "-1", "true", "主卡", "false");
        int before = fixture.radio.writes;
        fixture.radio.failNextWrite = true;
        JSONObject result = fixture.history.keepApplied();
        equal(1, result.getInt("succeeded"));
        equal(1, result.getJSONArray("failures").length());
        if (!result.getJSONArray("failures").getString(0).contains("Write failed"))
            throw new AssertionError("The failed entry must remain visible in the batch result");
        equal(before + 2, fixture.radio.writes);
        equal(2, fixture.history.history().size());
        equal(true, fixture.record("set-wfc-support").active);
        equal(true, fixture.record("set-wfc-name").active);
    }

    private static void keepAppliedRejectsExternalChangesAndWrongSim() throws Exception {
        Fixture fixture = new Fixture();
        fixture.history.apply("set-wfc-name", "7", "3", "3", "-1", "true", "主卡", "false");
        ConfigHistory.Record original = fixture.record();
        fixture.history.apply("set-wfc-support", "7", "true", "false");
        fixture.radio.config().put(RootBridge.CARRIER_NAME, "外部修改");
        int before = fixture.radio.writes;
        JSONObject result = fixture.history.keepApplied();
        equal(1, result.getInt("succeeded"));
        equal(1, result.getJSONArray("failures").length());
        if (!result.getJSONArray("failures").getString(0).contains("本记录之外变化"))
            throw new AssertionError("External changes must be rejected");
        equal(before + 1, fixture.radio.writes);
        equal("外部修改", fixture.radio.config().getString(RootBridge.CARRIER_NAME));
        equal(original.originalText, fixture.record("set-wfc-name").originalText);

        Fixture changedSim = new Fixture();
        changedSim.history.apply("set-wfc-name", "7", "3", "3", "-1", "true", "主卡", "false");
        changedSim.radio.sim.put("slot", 1);
        JSONObject rejected = changedSim.history.keepApplied();
        equal(0, rejected.getInt("succeeded"));
        equal(1, rejected.getJSONArray("failures").length());
        equal(1, changedSim.radio.writes);
        equal(1, changedSim.history.history().size());
    }

    private interface Action { void run() throws Exception; }

    private static void reject(Action action, String message) throws Exception {
        try { action.run(); }
        catch (Exception expected) {
            if (!expected.getMessage().contains(message)) throw expected;
            return;
        }
        throw new AssertionError("Expected rejection: " + message);
    }

    private static void equal(Object expected, Object actual) {
        if (!expected.equals(actual)) throw new AssertionError("Expected " + expected + ", got " + actual);
    }

    private static final class Fixture {
        final Storage storage = new Storage();
        final Radio radio = new Radio();
        ConfigHistory history = new ConfigHistory(storage.preferences, radio);

        Fixture() throws Exception { }
        ConfigHistory.Record record() throws Exception { return history.history().get(0); }
        ConfigHistory.Record record(String command) throws Exception {
            for (ConfigHistory.Record record : history.history())
                if (record.id.startsWith(command + ":")) return record;
            throw new AssertionError("Missing record: " + command);
        }
    }

    private static final class Storage {
        String saved = "{}";
        String pending;
        boolean failCommit;
        final SharedPreferences.Editor editor = (SharedPreferences.Editor) Proxy.newProxyInstance(
                SharedPreferences.Editor.class.getClassLoader(), new Class<?>[]{SharedPreferences.Editor.class},
                (proxy, method, args) -> {
                    if ("putString".equals(method.getName())) { pending = (String) args[1]; return proxy; }
                    if ("commit".equals(method.getName())) {
                        if (failCommit) return false;
                        saved = pending;
                        return true;
                    }
                    throw new AssertionError(method.getName());
                });
        final SharedPreferences preferences = (SharedPreferences) Proxy.newProxyInstance(
                SharedPreferences.class.getClassLoader(), new Class<?>[]{SharedPreferences.class},
                (proxy, method, args) -> {
                    if ("getString".equals(method.getName())) return saved;
                    if ("edit".equals(method.getName())) return editor;
                    throw new AssertionError(method.getName());
                });
    }

    private static final class Radio implements ConfigHistory.Bridge {
        final JSONObject sim = new JSONObject().put("subId", 7).put("slot", 0)
                .put("operatorNumeric", "23415")
                .put("wfc", new JSONObject().put("enabled", false).put("mode", 0).put("roamingMode", 0))
                .put("config", new JSONObject().put(RootBridge.WFC_AVAILABLE, false)
                        .put(RootBridge.BLOCK_WITHOUT_WWAN, true).put(RootBridge.DEFAULT_ROAMING, false)
                        .put(RootBridge.WFC_NAME_FORMAT, 0).put(RootBridge.WFC_DATA_NAME_FORMAT, 0)
                        .put(RootBridge.WFC_FLIGHT_NAME_FORMAT, -1).put(RootBridge.CARRIER_NAME_OVERRIDE, false)
                        .put(RootBridge.CARRIER_NAME, ""));
        JSONObject secondSim;
        int writes;
        boolean failAfterFirstMode, failReadAfterWrite, failNextWrite;
        String[] lastWrite;

        Radio() throws Exception { }
        JSONObject wfc() throws Exception { return sim.getJSONObject("wfc"); }
        JSONObject config() throws Exception { return sim.getJSONObject("config"); }

        public JSONObject call(String... args) throws Exception {
            if ("snapshot".equals(args[0])) {
                if (failReadAfterWrite && writes > 0) throw new Exception("Read failed");
                JSONArray subscriptions = new JSONArray().put(new JSONObject(sim.toString()));
                if (secondSim != null) subscriptions.put(new JSONObject(secondSim.toString()));
                return new JSONObject().put("ok", true).put("subscriptions", subscriptions);
            }
            writes++;
            lastWrite = args.clone();
            if (failNextWrite) { failNextWrite = false; throw new Exception("Write failed"); }
            switch (args[0]) {
                case "set-wfc-enabled": wfc().put("enabled", Boolean.parseBoolean(args[2])); break;
                case "set-wfc-mode":
                    wfc().put("mode", Integer.parseInt(args[2]));
                    if (failAfterFirstMode) throw new Exception("Second field failed");
                    wfc().put("roamingMode", Integer.parseInt(args[3])); break;
                case "set-wfc-support": config().put(RootBridge.WFC_AVAILABLE, Boolean.parseBoolean(args[2])); break;
                case "set-config":
                    config().put(RootBridge.BLOCK_WITHOUT_WWAN, Boolean.parseBoolean(args[2]));
                    config().put(RootBridge.DEFAULT_ROAMING, Boolean.parseBoolean(args[3])); break;
                case "set-wfc-name":
                    JSONObject target = "7".equals(args[1]) ? config() : secondSim.getJSONObject("config");
                    target.put(RootBridge.WFC_NAME_FORMAT, Integer.parseInt(args[2]))
                            .put(RootBridge.WFC_DATA_NAME_FORMAT, Integer.parseInt(args[3]))
                            .put(RootBridge.WFC_FLIGHT_NAME_FORMAT, Integer.parseInt(args[4]))
                            .put(RootBridge.CARRIER_NAME_OVERRIDE, Boolean.parseBoolean(args[5]))
                            .put(RootBridge.CARRIER_NAME, args[6]); break;
                default: throw new AssertionError(args[0]);
            }
            return new JSONObject().put("ok", true);
        }
    }
}
