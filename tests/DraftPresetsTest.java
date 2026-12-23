package cn.lin.wificalling;

import android.content.SharedPreferences;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.lang.reflect.Proxy;
import java.util.List;

/** Offline tests: use an Android-compatible org.json implementation before android.jar. */
public final class DraftPresetsTest {
    public static void main(String[] args) throws Exception {
        newestRecordsFirst();
        sameNameUpdatesOnlyItsKind();
        removeOnlySelectedPreset();
        rejectFailedStorageAndInvalidInput();
        portableArchiveAndConflicts();
        System.out.println("DraftPresets: 5 tests passed");
    }

    private static void newestRecordsFirst() throws Exception {
        Storage storage = new Storage();
        storage.saved = "{\"old\":{\"name\":\"家里\",\"kind\":\"lte-bands\",\"value\":\"1,3\",\"savedAt\":100},"
                + "\"new\":{\"name\":\"公司\",\"kind\":\"lte-bands\",\"value\":\"3,7\",\"savedAt\":300},"
                + "\"middle\":{\"name\":\"路上\",\"kind\":\"lte-bands\",\"value\":\"8\",\"savedAt\":200}}";
        List<DraftPresets.Record> records = new DraftPresets(storage.preferences).list("lte-bands");
        equal(3, records.size());
        equal("new", records.get(0).id);
        equal("middle", records.get(1).id);
        equal("old", records.get(2).id);
    }

    private static void sameNameUpdatesOnlyItsKind() throws Exception {
        Storage storage = new Storage();
        DraftPresets presets = new DraftPresets(storage.preferences);
        presets.save("lte-bands", " 家里 ", " 1,3 ");
        DraftPresets.Record first = presets.list("lte-bands").get(0);
        equal("家里", first.name);
        equal("1,3", first.value);
        presets.save("lte-bands", "家里", "3,7");
        List<DraftPresets.Record> records = presets.list("lte-bands");
        equal(1, records.size());
        equal(first.id, records.get(0).id);
        equal("3,7", records.get(0).value);
        for (String kind : new String[]{"nr-sa-bands", "nr-nsa-bands", "lte-frequency", "nr-frequency", "android-scan"}) {
            presets.save(kind, "家里", "123");
            equal(kind, presets.list(kind).get(0).kind);
            equal("123", presets.list(kind).get(0).value);
        }
        equal("3,7", new DraftPresets(storage.preferences).list("lte-bands").get(0).value);
    }

    private static void removeOnlySelectedPreset() throws Exception {
        Storage storage = new Storage();
        DraftPresets presets = new DraftPresets(storage.preferences);
        presets.save("lte-bands", "家里", "1,3");
        presets.save("nr-sa-bands", "家里", "78");
        presets.remove(presets.list("lte-bands").get(0));
        equal(0, presets.list("lte-bands").size());
        equal("78", presets.list("nr-sa-bands").get(0).value);
    }

    private static void rejectFailedStorageAndInvalidInput() throws Exception {
        Storage storage = new Storage();
        DraftPresets presets = new DraftPresets(storage.preferences);
        reject(() -> presets.list("unknown"), "不支持");
        reject(() -> presets.save("unknown", "家里", "3"), "不支持");
        reject(() -> presets.save("lte-bands", "  ", "3"), "名称");
        String longName = String.join("", java.util.Collections.nCopies(41, "字"));
        reject(() -> presets.save("lte-bands", longName, "3"), "名称");
        reject(() -> presets.save("lte-bands", "家里", "  "), "草稿");
        equal(0, presets.list("lte-bands").size());
        storage.failCommit = true;
        reject(() -> presets.save("lte-bands", "家里", "3"), "无法保存");
        storage.failCommit = false;
        presets.save("lte-bands", "家里", "3");
        DraftPresets.Record record = presets.list("lte-bands").get(0);
        storage.failCommit = true;
        reject(() -> presets.remove(record), "无法保存");
    }

    private static void portableArchiveAndConflicts() throws Exception {
        Storage storage = new Storage();
        DraftPresets presets = new DraftPresets(storage.preferences);
        presets.save("lte-bands", "家里", "1,3");
        presets.save("android-scan", "家里", "[\"B3\",\"1300\",\"n78\",\"640000\"]");
        presets.save("nr-sa-bands", "出行", "41,78");
        String output = PresetArchive.encode(presets.all());
        if (output.contains("savedAt") || output.contains(presets.all().get(0).id))
            throw new AssertionError("A device-local key or timestamp left the store");
        List<PresetArchive.Draft> drafts = PresetArchive.read(file(output));
        Storage dest = new Storage();
        DraftPresets imported = new DraftPresets(dest.preferences);
        imported.save("lte-bands", "家里", "8");
        equal(2, imported.addMissing(drafts));
        equal(0, imported.addMissing(drafts));
        equal(3, imported.all().size());
        equal("8", imported.list("lte-bands").get(0).value);
        equal("[\"B3\",\"1300\",\"n78\",\"640000\"]", imported.list("android-scan").get(0).value);
        imported.rename(imported.list("nr-sa-bands").get(0), "机场");
        equal("机场", imported.list("nr-sa-bands").get(0).name);
        String before = dest.saved;
        reject(() -> PresetArchive.read(file(output.replace("n78", "n3000"))), "无效");
        reject(() -> PresetArchive.read(file(output.replace("nr-sa-bands", "call-settings"))), "无效");
        reject(() -> PresetArchive.read(file("{\"format\":\"unrelated\"}")), "JSON");
        equal(before, dest.saved);
    }

    private static ByteArrayInputStream file(String text) {
        return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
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

    private static final class Storage {
        String saved = "{}", pending;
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
}
