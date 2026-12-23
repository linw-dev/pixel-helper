package cn.lin.wificalling;

import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Offline orchestration tests; all privileged operations are captured by the bridge. */
public final class ConfigurationRestoreTest {
    public static void main(String[] args) throws Exception {
        frequencyWritesShareOneReloadAndConfirmBeforeScanRestore();
        failedItemDoesNotStopOtherRecords();
        failedReloadKeepsFrequenciesPending();
        changedBackupIsNotRestored();
        corruptRecordIsReportedWithoutGuessing();
        emptyPlanDoesNotInterruptRadio();
        activeCallPreventsAllWrites();
        selectedRestoreLeavesOtherRecordsUntouched();
        newCallSkipsLaterWritesAndReconnect();
        newCallKeepsFrequencyRestorePending();
        failedScanPreparationDoesNotAuthorizeRestore();
        System.out.println("ConfigurationRestore: 11 tests passed");
    }

    private static void frequencyWritesShareOneReloadAndConfirmBeforeScanRestore() throws Exception {
        Fixture fixture = new Fixture();
        fixture.add("lte", -1);
        fixture.add("frequency-lte", 0);
        fixture.add("frequency-nr", 1);
        fixture.scanRecords.add(scanRecord());
        ConfigurationRestore.Plan plan = fixture.restore.preview();
        equal(4, plan.count);
        if (!plan.description.contains("扫描范围") || !plan.description.contains("频点"))
            throw new AssertionError("Preview must describe the exact restore scope");
        JSONObject result = fixture.restore.restore(plan);
        equal(4, result.getInt("succeeded"));
        equal(0, result.getJSONArray("failures").length());
        equal(Arrays.asList("check-no-call", "check-no-call", "restore-lte-bands", "check-no-call", "restore-frequency lte 0",
                "check-no-call", "restore-frequency nr 1", "prepare-scan 7", "check-no-call", "reload-modem", "confirm-frequency-restore lte 0",
                "confirm-frequency-restore nr 1", "restore-scan 7 prepared"), fixture.actions);
        equal(false, fixture.records.get("frequency-lte:0").getBoolean("active"));
        equal(false, fixture.records.get("frequency-nr:1").getBoolean("restorePendingReload"));
    }

    private static void failedItemDoesNotStopOtherRecords() throws Exception {
        Fixture fixture = new Fixture();
        fixture.add("lte", -1);
        fixture.add("sa", 0);
        fixture.add("nsa", 1);
        fixture.replies.put("restore-lte-bands", new JSONObject().put("ok", false).put("restored", false)
                .put("verified", false).put("error", "LTE 写回未确认"));
        fixture.replies.put("restore-nr-sa-bands 0", new JSONObject().put("ok", false).put("restored", true)
                .put("verified", true).put("error", "默认频段未读全"));
        JSONObject result = fixture.restore.restore(fixture.restore.preview());
        equal(2, result.getInt("succeeded"));
        equal(1, result.getJSONArray("failures").length());
        equal(1, result.getJSONArray("warnings").length());
        equal(Arrays.asList("check-no-call", "check-no-call", "restore-lte-bands", "check-no-call", "restore-nr-sa-bands 0",
                "check-no-call", "restore-nr-nsa-bands 1", "check-no-call", "reconnect-radio"), fixture.actions);
        equal(true, fixture.records.get("lte:-1").getBoolean("active"));
    }

    private static void failedReloadKeepsFrequenciesPending() throws Exception {
        Fixture fixture = new Fixture();
        fixture.add("frequency-lte", 0);
        fixture.add("frequency-nr", 1);
        fixture.scanRecords.add(scanRecord());
        fixture.reloadOk = false;
        JSONObject result = fixture.restore.restore(fixture.restore.preview());
        equal(1, result.getInt("succeeded")); // The scan original can still be restored through the strict path.
        equal(1, result.getJSONArray("failures").length());
        equal(Arrays.asList("check-no-call", "check-no-call", "restore-frequency lte 0", "check-no-call", "restore-frequency nr 1",
                "prepare-scan 7", "check-no-call", "reload-modem", "restore-scan 7 strict"), fixture.actions);
        for (JSONObject record : fixture.records.values()) {
            equal(true, record.getBoolean("active"));
            equal(true, record.getBoolean("restorePendingReload"));
        }
    }

    private static void changedBackupIsNotRestored() throws Exception {
        Fixture fixture = new Fixture();
        fixture.add("lte", -1);
        fixture.add("nsa", 1);
        ConfigurationRestore.Plan plan = fixture.restore.preview();
        fixture.records.get("lte:-1").put("savedAt", 9000L);
        JSONObject result = fixture.restore.restore(plan);
        equal(1, result.getInt("succeeded"));
        equal(1, result.getJSONArray("failures").length());
        equal(Arrays.asList("check-no-call", "check-no-call", "restore-nr-nsa-bands 1", "check-no-call", "reconnect-radio"), fixture.actions);
    }

    private static void corruptRecordIsReportedWithoutGuessing() throws Exception {
        Fixture fixture = new Fixture();
        fixture.add("lte", -1);
        fixture.records.get("lte:-1").put("error", "原值记录损坏");
        fixture.add("sa", 0);
        ConfigurationRestore.Plan plan = fixture.restore.preview();
        equal(1, plan.count);
        equal(1, plan.issues.size());
        JSONObject result = fixture.restore.restore(plan);
        equal(1, result.getInt("succeeded"));
        equal(1, result.getJSONArray("failures").length());
        equal(Arrays.asList("check-no-call", "check-no-call", "restore-nr-sa-bands 0", "check-no-call", "reconnect-radio"), fixture.actions);
    }

    private static void emptyPlanDoesNotInterruptRadio() throws Exception {
        Fixture fixture = new Fixture();
        fixture.add("lte", -1);
        fixture.records.get("lte:-1").put("active", false);
        JSONObject result = fixture.restore.restore(fixture.restore.preview());
        equal(0, result.getInt("succeeded"));
        equal(0, result.getJSONArray("failures").length());
        equal(Collections.emptyList(), fixture.actions);
    }

    private static void activeCallPreventsAllWrites() throws Exception {
        Fixture fixture = new Fixture();
        fixture.add("lte", -1);
        fixture.noCall = false;
        JSONObject result = fixture.restore.restore(fixture.restore.preview(), () -> fixture.actions.add("disable-retention"));
        equal(false, result.getBoolean("started"));
        equal(0, result.getInt("succeeded"));
        equal(1, result.getJSONArray("failures").length());
        equal(Collections.singletonList("check-no-call"), fixture.actions);
    }

    private static void selectedRestoreLeavesOtherRecordsUntouched() throws Exception {
        Fixture fixture = new Fixture();
        fixture.add("lte", -1);
        fixture.add("frequency-nr", 1);
        ConfigurationRestore.Plan all = fixture.restore.preview();
        ConfigurationRestore.Plan selected = new ConfigurationRestore.Plan(Collections.singletonList(all.nvRecords.get(0)));
        JSONObject result = fixture.restore.restore(selected);
        equal(1, result.getInt("succeeded"));
        equal(true, fixture.records.get("frequency-nr:1").getBoolean("active"));
        equal(Arrays.asList("check-no-call", "check-no-call", "restore-lte-bands", "check-no-call", "reconnect-radio"),
                fixture.actions);
    }

    private static void newCallSkipsLaterWritesAndReconnect() throws Exception {
        Fixture fixture = new Fixture();
        fixture.add("lte", -1);
        fixture.add("sa", 0);
        fixture.startCallAfter = "restore-lte-bands";
        JSONObject result = fixture.restore.restore(fixture.restore.preview());
        equal(1, result.getInt("succeeded"));
        equal(2, result.getJSONArray("failures").length());
        equal(Arrays.asList("check-no-call", "check-no-call", "restore-lte-bands", "check-no-call", "check-no-call"), fixture.actions);
        equal(true, fixture.records.get("sa:0").getBoolean("active"));
    }

    private static void newCallKeepsFrequencyRestorePending() throws Exception {
        Fixture fixture = new Fixture();
        fixture.add("frequency-lte", 0);
        fixture.startCallAfter = "restore-frequency lte 0";
        JSONObject result = fixture.restore.restore(fixture.restore.preview());
        equal(0, result.getInt("succeeded"));
        equal(1, result.getJSONArray("failures").length());
        equal(Arrays.asList("check-no-call", "check-no-call", "restore-frequency lte 0", "check-no-call"), fixture.actions);
        equal(true, fixture.records.get("frequency-lte:0").getBoolean("active"));
        equal(true, fixture.records.get("frequency-lte:0").getBoolean("restorePendingReload"));
    }

    private static void failedScanPreparationDoesNotAuthorizeRestore() throws Exception {
        Fixture fixture = new Fixture();
        fixture.add("lte", -1);
        fixture.scanRecords.add(scanRecord());
        fixture.prepareOk = false;
        JSONObject result = fixture.restore.restore(fixture.restore.preview());
        equal(1, result.getInt("succeeded"));
        equal(1, result.getJSONArray("failures").length());
        equal(Arrays.asList("check-no-call", "check-no-call", "restore-lte-bands", "prepare-scan 7", "check-no-call", "reconnect-radio"), fixture.actions);
    }

    private static RadioHistory.Record scanRecord() throws Exception {
        return new RadioHistory.Record("radio:7:0:23415", new JSONObject().put("subId", 7)
                .put("slot", 0).put("operator", "23415").put("savedAt", 1000L).put("active", true)
                .put("stage", "applied").put("original", new JSONArray()).put("desired", new JSONArray()));
    }

    private static final class Fixture implements ConfigurationRestore.Bridge {
        final ConfigurationRestore restore = new ConfigurationRestore(this);
        final Map<String, JSONObject> records = new LinkedHashMap<>();
        final Map<String, JSONObject> replies = new LinkedHashMap<>();
        final List<String> actions = new ArrayList<>();
        final List<RadioHistory.Record> scanRecords = new ArrayList<>();
        boolean reloadOk = true;
        boolean noCall = true;
        boolean prepareOk = true;
        String startCallAfter = "";

        void add(String kind, int stack) throws Exception {
            records.put(kind + ":" + stack, new JSONObject().put("kind", kind).put("stack", stack)
                    .put("savedAt", 1000L).put("title", kind.startsWith("frequency-") ? "频点" : "频段")
                    .put("original", "自动选择").put("desired", "已限定").put("active", true)
                    .put("restorePendingReload", false));
        }

        @Override public List<ConfigHistory.Record> configs() { return Collections.emptyList(); }
        @Override public List<ApnHistory.Record> apns() { return Collections.emptyList(); }
        @Override public List<RadioHistory.Record> radios() { return scanRecords; }
        @Override public JSONObject restoreConfig(ConfigHistory.Record record) { throw new AssertionError("No config records in fixture"); }
        @Override public void restoreApn(ApnHistory.Record record) { throw new AssertionError("No APN records in fixture"); }
        @Override public void prepareRadio(RadioHistory.Record record) throws Exception {
            actions.add("prepare-scan " + record.subId);
            if (!prepareOk) throw new Exception("扫描范围已被其他工具修改");
        }
        @Override public JSONObject restoreRadio(RadioHistory.Record record, boolean afterReload) throws Exception {
            actions.add("restore-scan " + record.subId + (afterReload ? " prepared" : " strict"));
            return new JSONObject().put("ok", true).put("verified", true);
        }
        @Override public JSONObject system(String... args) throws Exception {
            actions.add(String.join(" ", args));
            return new JSONObject().put("ok", noCall).put("error", "有通话");
        }
        @Override public JSONObject reloadModem() throws Exception {
            actions.add("reload-modem");
            return new JSONObject().put("ok", reloadOk).put("error", "重载未确认");
        }
        @Override public JSONObject reconnectRadio() throws Exception {
            actions.add("reconnect-radio");
            return new JSONObject().put("ok", true);
        }
        @Override public JSONObject modem(String... args) throws Exception {
            if (args[0].equals("recovery-records")) {
                JSONArray values = new JSONArray();
                for (JSONObject record : records.values()) values.put(new JSONObject(record.toString()));
                return new JSONObject().put("ok", true).put("records", values);
            }
            String command = String.join(" ", args);
            actions.add(command);
            JSONObject response = replies.get(command);
            if (response == null) response = new JSONObject().put("ok", true).put("restored", true).put("verified", true);
            String key;
            if (args[0].equals("restore-lte-bands")) key = "lte:-1";
            else if (args[0].equals("restore-nr-sa-bands")) key = "sa:" + args[1];
            else if (args[0].equals("restore-nr-nsa-bands")) key = "nsa:" + args[1];
            else key = "frequency-" + args[1] + ":" + args[2];
            if (response.optBoolean("restored") && response.optBoolean("verified")) {
                boolean pending = args[0].equals("restore-frequency");
                records.get(key).put("active", pending).put("restorePendingReload", pending);
                response.put("active", pending).put("restorePendingReload", pending);
            }
            if (command.equals(startCallAfter)) noCall = false;
            return response;
        }
    }

    private static void equal(Object expected, Object actual) {
        if (!expected.equals(actual)) throw new AssertionError("Expected " + expected + ", got " + actual);
    }
}
