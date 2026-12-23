package cn.lin.wificalling;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

/** File-only recovery summaries; no Root, modem, or Android runtime is used. */
public final class NvRecoveryRecordsTest {
    private static final long SAVED_AT = 1791892800000L;

    public static void main(String[] args) throws Exception {
        missingDirectoryIsNotCreated();
        summariesStateAndReadOnlyFiles();
        badRecordsDoNotHideOtherRecords();
        System.out.println("NvRecoveryRecords: 3 tests passed");
    }

    private static void missingDirectoryIsNotCreated() throws Exception {
        Path directory = Files.createTempDirectory("pixel-nv-records-empty-");
        try {
            File missing = directory.resolve("missing").toFile();
            JSONObject result = NvRecoveryRecords.read(missing);
            equal(true, result.getBoolean("ok"));
            equal(true, result.getBoolean("readOnly"));
            equal(0, result.getJSONArray("records").length());
            equal(false, missing.exists());
        } finally { remove(directory); }
    }

    private static void summariesStateAndReadOnlyFiles() throws Exception {
        Path directory = Files.createTempDirectory("pixel-nv-records-summary-");
        try {
            Map<String, String> files = new LinkedHashMap<>();
            files.put("lte-band-original.json", record(true, false,
                    lte("00", 1, 3), lte("01", 1, 3, 28)).toString());
            files.put("nr-sa-band-original-0.json", record(false, false,
                    sa(41, 78), sa(78)).toString());
            files.put("nr-nsa-band-original-1.json", record(true, false,
                    nsa("00", 1, 3, 78), nsa("01", 1, 3, 78)).toString());
            files.put("frequency-lte-original-0.json", record(true, true,
                    lteFrequency("00", 499), lteFrequency("01", 0, 499)).toString());
            files.put("frequency-nr-original-1.json", record(false, false,
                    nrFrequency(0), nrFrequency(640000)).toString());
            // Only known backup names may contribute entries, including only two stacks.
            files.put("frequency-lte-original-2.json", "not a supported slot");
            files.put("notes.json", "not a recovery record");
            for (Map.Entry<String, String> file : files.entrySet()) write(directory, file.getKey(), file.getValue());

            JSONObject result = NvRecoveryRecords.read(directory.toFile());
            equal(true, result.getBoolean("ok")); equal(true, result.getBoolean("readOnly"));
            JSONArray records = result.getJSONArray("records");
            equal(5, records.length());
            check(records, "lte", -1, "LTE 频段", "自动选择", "B1, B3, B28", true, false);
            check(records, "sa", 0, "5G SA 频段", "n41, n78", "n78", false, false);
            check(records, "nsa", 1, "5G NSA 频段", "自动选择", "n1, n3, n78", true, false);
            check(records, "frequency-lte", 0, "LTE 频点", "未限定", "0, 499", true, true);
            check(records, "frequency-nr", 1, "5G SSB 频点", "未限定", "640000", false, false);

            String[] actualNames = directory.toFile().list();
            String[] expectedNames = files.keySet().toArray(new String[0]);
            Arrays.sort(actualNames); Arrays.sort(expectedNames);
            equal(Arrays.asList(expectedNames), Arrays.asList(actualNames));
            for (Map.Entry<String, String> file : files.entrySet())
                equal(file.getValue(), new String(Files.readAllBytes(directory.resolve(file.getKey())), StandardCharsets.UTF_8));
        } finally { remove(directory); }
    }

    private static void badRecordsDoNotHideOtherRecords() throws Exception {
        Path directory = Files.createTempDirectory("pixel-nv-records-bad-");
        try {
            write(directory, "lte-band-original.json", "{broken JSON");
            JSONObject invalidList = new JSONObject().put("enable", "01").put("list", new JSONArray().put("4E,00"));
            write(directory, "nr-nsa-band-original-0.json", record(true, false, nsa("00", 78), invalidList).toString());
            write(directory, "frequency-nr-original-1.json", record(true, false,
                    nrFrequency(630000), nrFrequency(640000)).toString());
            JSONObject result = NvRecoveryRecords.read(directory.toFile());
            equal(true, result.getBoolean("ok"));
            JSONArray records = result.getJSONArray("records");
            equal(3, records.length());
            equal(true, find(records, "lte", -1).has("error"));
            equal(true, find(records, "nsa", 0).has("error"));
            check(records, "frequency-nr", 1, "5G SSB 频点", "630000", "640000", true, false);
        } finally { remove(directory); }
    }

    private static JSONObject record(boolean active, boolean pending, JSONObject original, JSONObject desired) throws Exception {
        return new JSONObject().put("active", active).put("savedAt", SAVED_AT)
                .put("restorePendingReload", pending).put("original", original).put("desired", desired);
    }

    private static JSONObject lte(String enable, int... bands) throws Exception {
        return new JSONObject().put("enable", enable).put("mode", "14")
                .put("bitmap", array(LteBandNv.bitmap(bands)));
    }

    private static JSONObject sa(int... bands) throws Exception {
        return new JSONObject().put("count", NrBandNv.uint16(bands.length)).put("list", array(NrBandNv.list(bands)));
    }

    private static JSONObject nsa(String enable, int... bands) throws Exception {
        return new JSONObject().put("enable", enable).put("list", array(NrBandNv.list(bands, true)));
    }

    private static JSONObject lteFrequency(String enable, int... channels) throws Exception {
        return new JSONObject().put("enable", enable).put("list", array(FrequencyNv.list(channels)));
    }

    private static JSONObject nrFrequency(int channel) throws Exception {
        return new JSONObject().put("arfcn", FrequencyNv.uint32(channel));
    }

    private static JSONArray array(String[] values) {
        JSONArray array = new JSONArray();
        for (String value : values) array.put(value);
        return array;
    }

    private static void check(JSONArray records, String kind, int stack, String title, String original,
            String desired, boolean active, boolean pending) throws Exception {
        JSONObject entry = find(records, kind, stack);
        equal(false, entry.has("error")); equal(title, entry.getString("title"));
        equal(original, entry.getString("original")); equal(desired, entry.getString("desired"));
        equal(active, entry.getBoolean("active")); equal(pending, entry.getBoolean("restorePendingReload"));
        equal(SAVED_AT, entry.getLong("savedAt"));
    }

    private static JSONObject find(JSONArray entries, String kind, int stack) throws Exception {
        for (int i = 0; i < entries.length(); i++) {
            JSONObject entry = entries.getJSONObject(i);
            if (kind.equals(entry.getString("kind")) && stack == entry.getInt("stack")) return entry;
        }
        throw new AssertionError("Missing " + kind + " stack " + stack);
    }

    private static void write(Path directory, String name, String text) throws Exception {
        Files.write(directory.resolve(name), text.getBytes(StandardCharsets.UTF_8));
    }

    private static void remove(Path directory) throws Exception {
        for (File file : directory.toFile().listFiles()) Files.delete(file.toPath());
        Files.delete(directory);
    }

    private static void equal(Object expected, Object actual) {
        if (!expected.equals(actual)) throw new AssertionError("Expected " + expected + ", got " + actual);
    }
}
