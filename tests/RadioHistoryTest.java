package cn.lin.wificalling;

import android.content.SharedPreferences;
import java.lang.reflect.Proxy;
import java.util.LinkedHashMap;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

/** Exercises history decisions with fake preferences and telephony, without device writes. */
public final class RadioHistoryTest {
    public static void main(String[] args) throws Exception {
        originalSurvivesRepeatedChangesAndExternalEditsAreRejected();
        rebootReplayKeepsSimIdentityAndContinuesAfterFailures();
        unconfirmedWritesKeepRecoveryButNeverReplay();
        restoreUsesTheOriginalSelectionOrReset();
        preparedRestoreAllowsOnlyControlledEmptyReads();
        explicitResetStopsReplayAndWriteGuardsRunFirst();
        checkedChangesMatchTheReviewedSnapshot();
        System.out.println("PASS: RadioHistory original values, replay isolation, uncertain writes, controlled reload restore and reset guards");
    }

    private static void originalSurvivesRepeatedChangesAndExternalEditsAreRejected() throws Exception {
        Fixture fixture = new Fixture();
        fixture.radio.selections.put(7, selection(entry(6, new int[]{78}, new int[]{640000}),
                entry(3, new int[]{3, 1}, new int[]{1300, 100})));
        String original = fixture.radio.selections.get(7).toString();
        fixture.history.apply(7, draft("3,1", "1300,100", "78", "640000"));
        RadioHistory.Record first = fixture.record(7);
        // A modem can reorder RATs, bands and channels without changing the restriction.
        fixture.radio.selections.put(7, selection(entry(6, new int[]{78}, new int[]{640000}),
                entry(3, new int[]{3, 1}, new int[]{1300, 100})));
        fixture.history.apply(7, draft("7", "", "", ""));
        equal(first.savedAt, fixture.record(7).savedAt);
        equal(original, fixture.saved(7).getJSONArray("original").toString());
        fixture.radio.selections.put(7, selection(entry(3, new int[]{20}, new int[]{})));
        reject(() -> fixture.history.apply(7, draft("28", "", "", "")), "本记录之外变化");
        reject(() -> fixture.history.restore(fixture.record(7)), "本记录之外变化");
        equal(2, fixture.radio.writes);
        equal(original, fixture.saved(7).getJSONArray("original").toString());
    }

    private static void rebootReplayKeepsSimIdentityAndContinuesAfterFailures() throws Exception {
        Fixture fixture = new Fixture();
        fixture.radio.addSim(8, 1, "52001");
        fixture.history.apply(7, draft("3", "1300", "", ""));
        fixture.history.apply(8, draft("", "", "78", "640000"));
        fixture.radio.selections.put(7, new JSONArray());
        fixture.radio.selections.put(8, new JSONArray());
        fixture.reopen();
        JSONObject replayed = fixture.history.reapply();
        equal(2, replayed.getInt("succeeded"));
        equal(0, replayed.getJSONArray("failures").length());
        equal(3, fixture.radio.selections.get(7).getJSONObject(0).getInt("accessNetwork"));
        equal(6, fixture.radio.selections.get(8).getJSONObject(0).getInt("accessNetwork"));

        fixture.radio.sims.get(7).put("operatorNumeric", "23420");
        fixture.radio.selections.put(8, new JSONArray());
        replayed = fixture.history.reapply();
        equal(1, replayed.getInt("succeeded"));
        equal(1, replayed.getJSONArray("failures").length());
        equal("8", fixture.radio.lastWrite[1]);
        fixture.radio.sims.remove(7);
        fixture.radio.selections.put(8, selection(entry(6, new int[]{41}, new int[]{})));
        int writes = fixture.radio.writes;
        replayed = fixture.history.reapply();
        equal(0, replayed.getInt("succeeded"));
        equal(2, replayed.getJSONArray("failures").length());
        equal(writes, fixture.radio.writes);
    }

    private static void unconfirmedWritesKeepRecoveryButNeverReplay() throws Exception {
        Fixture fixture = new Fixture();
        fixture.radio.verified = false;
        JSONObject result = fixture.history.apply(7, draft("3", "", "", ""));
        equal(false, result.getBoolean("verified"));
        fixture.reopen();
        equal(true, fixture.record(7).active);
        equal("unconfirmed", fixture.record(7).stage);
        equal(0, fixture.saved(7).getJSONArray("original").length());
        int writes = fixture.radio.writes;
        equal(0, fixture.history.reapply().getInt("succeeded"));
        equal(writes, fixture.radio.writes);
        fixture.radio.verified = true;
        fixture.history.restore(fixture.record(7));
        equal("reset-radio", fixture.radio.lastWrite[0]);
        equal(false, fixture.record(7).active);

        // A failed second write leaves the first desired value; the exact before image permits recovery.
        Fixture repeated = new Fixture();
        repeated.history.apply(7, draft("3", "", "", ""));
        repeated.radio.failWrite = true;
        reject(() -> repeated.history.apply(7, draft("7", "", "", "")), "原值记录已保留");
        repeated.reopen();
        equal(0, repeated.history.reapply().getInt("succeeded"));
        equal(true, repeated.record(7).active);
        repeated.radio.failWrite = false;
        repeated.history.restore(repeated.record(7));
        equal(0, repeated.radio.selections.get(7).length());
    }

    private static void restoreUsesTheOriginalSelectionOrReset() throws Exception {
        Fixture fixture = new Fixture();
        fixture.radio.selections.put(7, selection(entry(6, new int[]{78}, new int[]{640000}),
                entry(3, new int[]{3, 1}, new int[]{1300, 100})));
        fixture.history.apply(7, draft("7", "", "", ""));
        fixture.history.restore(fixture.record(7));
        equal("set-radio|7|1,3|100,1300|78|640000", String.join("|", fixture.radio.lastWrite));
        equal(false, fixture.record(7).active);
        int writes = fixture.radio.writes;
        equal(0, fixture.history.reapply().getInt("succeeded"));
        equal(writes, fixture.radio.writes);

        Fixture unknown = new Fixture();
        unknown.radio.selections.put(7, selection(entry(2, new int[]{1}, new int[]{})));
        unknown.history.apply(7, draft("3", "", "", ""));
        reject(() -> unknown.history.restore(unknown.record(7)), "不支持恢复的制式 2");
        equal(1, unknown.radio.writes);
        equal(true, unknown.record(7).active);
    }

    private static void explicitResetStopsReplayAndWriteGuardsRunFirst() throws Exception {
        Fixture fixture = new Fixture();
        fixture.history.apply(7, draft("3", "", "", ""));
        fixture.radio.selections.put(7, selection(entry(3, new int[]{20}, new int[]{})));
        fixture.history.reset(7);
        equal("reset-radio", fixture.radio.lastWrite[0]);
        equal(false, fixture.record(7).active);
        equal(0, fixture.history.reapply().getInt("succeeded"));
        Fixture fresh = new Fixture();
        fresh.history.reset(7);
        equal(1, fresh.radio.writes);
        equal(false, fresh.record(7).active);

        Fixture uncertain = new Fixture();
        uncertain.history.apply(7, draft("3", "", "", ""));
        uncertain.radio.verified = false;
        uncertain.history.reset(7);
        equal(true, uncertain.record(7).active);
        equal("unconfirmed", uncertain.record(7).stage);
        int writes = uncertain.radio.writes;
        equal(0, uncertain.history.reapply().getInt("succeeded"));
        equal(writes, uncertain.radio.writes);

        Fixture guarded = new Fixture();
        guarded.radio.readError = true;
        reject(() -> guarded.history.apply(7, draft("3", "", "", "")), "无法读取扫描范围原值");
        equal(0, guarded.history.history().size());
        guarded.radio.readError = false;
        guarded.storage.failCommit = true;
        reject(() -> guarded.history.apply(7, draft("3", "", "", "")), "无法保存");
        reject(() -> guarded.history.reset(7), "无法保存");
        guarded.storage.failCommit = false;
        guarded.radio.inCall = true;
        reject(() -> guarded.history.apply(7, draft("3", "", "", "")), "通话中");
        reject(() -> guarded.history.reset(7), "通话中");
        equal(0, guarded.radio.writes);
        guarded.radio.inCall = false;
        guarded.history.apply(7, draft("3", "", "", ""));
        guarded.radio.inCall = true;
        reject(() -> guarded.history.restore(guarded.record(7)), "通话中");
        equal(1, guarded.radio.writes);
    }

    private static void preparedRestoreAllowsOnlyControlledEmptyReads() throws Exception {
        Fixture fixture = nonemptyOriginal();
        RadioHistory.PreparedRestore prepared = fixture.history.prepareRestore(fixture.record(7));
        equal(1, fixture.radio.writes);
        fixture.radio.selections.put(7, new JSONArray()); // A successful controlled reload cleared the scan range.
        reject(() -> fixture.history.restore(fixture.record(7)), "本记录之外变化");
        fixture.history.restorePrepared(prepared);
        equal("set-radio|7|1||78|640000", String.join("|", fixture.radio.lastWrite));
        equal(false, fixture.record(7).active);
        reject(() -> fixture.history.restorePrepared(prepared), "恢复准备已失效");
        equal(2, fixture.radio.writes);

        Fixture external = nonemptyOriginal();
        external.radio.selections.put(7, selection(entry(3, new int[]{20}, new int[]{})));
        reject(() -> external.history.prepareRestore(external.record(7)), "本记录之外变化");
        external.radio.selections.put(7, selection(entry(3, new int[]{3}, new int[]{})));
        RadioHistory.PreparedRestore beforeExternal = external.history.prepareRestore(external.record(7));
        external.radio.selections.put(7, selection(entry(3, new int[]{20}, new int[]{})));
        reject(() -> external.history.restorePrepared(beforeExternal), "本记录之外变化");
        equal(1, external.radio.writes);

        Fixture changed = nonemptyOriginal();
        RadioHistory.PreparedRestore beforeChange = changed.history.prepareRestore(changed.record(7));
        changed.history.apply(7, draft("7", "", "", "")); // Same first-original savedAt, different desired range.
        changed.radio.selections.put(7, new JSONArray());
        reject(() -> changed.history.restorePrepared(beforeChange), "记录已变化");
        equal(2, changed.radio.writes);

        Fixture identity = nonemptyOriginal();
        RadioHistory.PreparedRestore beforeIdentity = identity.history.prepareRestore(identity.record(7));
        identity.radio.sims.get(7).put("operatorNumeric", "23420");
        identity.radio.selections.put(7, new JSONArray());
        reject(() -> identity.history.restorePrepared(beforeIdentity), "SIM 槽位或运营商");
        equal(1, identity.radio.writes);
    }

    private static Fixture nonemptyOriginal() throws Exception {
        Fixture fixture = new Fixture();
        fixture.radio.selections.put(7, selection(entry(3, new int[]{1}, new int[]{}),
                entry(6, new int[]{78}, new int[]{640000})));
        fixture.history.apply(7, draft("3", "", "", ""));
        return fixture;
    }

    private static void checkedChangesMatchTheReviewedSnapshot() throws Exception {
        Fixture fixture = new Fixture();
        JSONObject selected = new JSONObject(fixture.radio.sims.get(7).toString());
        JSONArray original = selection(entry(3, new int[]{3}, new int[]{1300}));
        fixture.radio.selections.put(7, original);
        String[] proposal = draft("1", "100", "", "");
        fixture.radio.sims.get(7).put("slot", 1);
        reject(() -> fixture.history.applyChecked(selected, original, proposal), "SIM 槽位");
        fixture.radio.sims.get(7).put("slot", 0);
        reject(() -> fixture.history.applyChecked(selected, new JSONArray(), null), "其他地方变化");
        equal(0, fixture.radio.writes);
        equal(0, fixture.history.history().size());
        fixture.history.applyChecked(selected, original, proposal);
        equal(1, fixture.radio.writes);
        equal("3|1300||", String.join("|", RadioHistory.draftFor(original)));
    }

    private static String[] draft(String lteBands, String lteChannels, String nrBands, String nrChannels) {
        return new String[]{lteBands, lteChannels, nrBands, nrChannels};
    }

    private static JSONArray selection(JSONObject... entries) {
        JSONArray result = new JSONArray();
        for (JSONObject entry : entries) result.put(entry);
        return result;
    }

    private static JSONObject entry(int network, int[] bands, int[] channels) throws Exception {
        JSONArray bandArray = new JSONArray();
        JSONArray channelArray = new JSONArray();
        for (int band : bands) bandArray.put(band);
        for (int channel : channels) channelArray.put(channel);
        return new JSONObject().put("accessNetwork", network).put("bands", bandArray).put("channels", channelArray);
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
        final Radio radio = new Radio(storage);
        RadioHistory history = new RadioHistory(storage.preferences, radio);

        Fixture() throws Exception { radio.addSim(7, 0, "23415"); }
        void reopen() { history = new RadioHistory(storage.preferences, radio); }
        RadioHistory.Record record(int subId) throws Exception {
            for (RadioHistory.Record record : history.history()) if (record.subId == subId) return record;
            throw new AssertionError("Missing record for " + subId);
        }
        JSONObject saved(int subId) throws Exception { return new JSONObject(storage.saved).getJSONObject(record(subId).id); }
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
        final Storage storage;
        final Map<Integer, JSONObject> sims = new LinkedHashMap<>();
        final Map<Integer, JSONArray> selections = new LinkedHashMap<>();
        int writes;
        boolean verified = true, readError, failWrite, inCall;
        String[] lastWrite;

        Radio(Storage storage) { this.storage = storage; }

        void addSim(int subId, int slot, String operator) throws Exception {
            sims.put(subId, new JSONObject().put("subId", subId).put("slot", slot).put("operatorNumeric", operator));
            selections.put(subId, new JSONArray());
        }

        public JSONObject call(String... args) throws Exception {
            if ("snapshot".equals(args[0])) {
                JSONArray subscriptions = new JSONArray();
                for (JSONObject sim : sims.values()) subscriptions.put(new JSONObject(sim.toString()));
                return new JSONObject().put("ok", true).put("subscriptions", subscriptions);
            }
            if ("check-no-call".equals(args[0])) {
                if (inCall) throw new Exception("通话中");
                return new JSONObject().put("ok", true);
            }
            int subId = Integer.parseInt(args[1]);
            if ("radio-status".equals(args[0])) {
                JSONObject result = new JSONObject().put("ok", true).put("subId", subId);
                if (readError) return result.put("readError", "读取失败");
                return result.put("selection", new JSONArray(selections.get(subId).toString()));
            }
            if (!"set-radio".equals(args[0]) && !"reset-radio".equals(args[0])) throw new AssertionError(args[0]);
            JSONObject sim = sims.get(subId);
            String id = "radio:" + subId + ":" + sim.getInt("slot") + ":" + sim.getString("operatorNumeric");
            JSONObject saved = new JSONObject(storage.saved).getJSONObject(id);
            if (!saved.has("original") || !saved.has("before") || "applied".equals(saved.getString("stage")))
                throw new AssertionError("Original and pending state must be committed before every write");
            writes++;
            lastWrite = args.clone();
            if (failWrite) throw new Exception("模拟写入失败");
            JSONArray selected = new JSONArray();
            if ("set-radio".equals(args[0])) {
                for (RadioSelection.Entry entry : RadioSelection.parse(args[2], args[3], args[4], args[5]))
                    selected.put(entry(entry.accessNetwork, entry.bands, entry.channels));
            }
            selections.put(subId, selected);
            return new JSONObject().put("ok", true).put("subId", subId).put("accepted", true)
                    .put("verified", verified).put("selection", selected).put("message", verified ? "已确认" : "未确认");
        }
    }
}
