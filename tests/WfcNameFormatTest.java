package cn.lin.wificalling;

import java.util.Arrays;
import org.json.JSONObject;

public final class WfcNameFormatTest {
    private static int assertions;

    public static void main(String[] args) throws Exception {
        savedNameOnly();
        explicitFlightFormat();
        explicitChoices();
        mixedFormats();
        otherNameTemplates();
        System.out.println("WfcNameFormat: 5 cases, " + assertions + " assertions passed");
    }

    private static void savedNameOnly() throws Exception {
        JSONObject current = config(0, 0, -1);
        check(WfcNameFormat.selection(current) == WfcNameFormat.NAME_ONLY,
                "Stored name-only format must be selected when reopening");
        equal(new int[]{0, 0, -1}, WfcNameFormat.resolve(WfcNameFormat.KEEP, current));
        equal(new int[]{0, 0, -1}, WfcNameFormat.resolve(WfcNameFormat.NAME_ONLY, current));
        check(WfcNameFormat.includesName(WfcNameFormat.resolve(WfcNameFormat.KEEP, current)),
                "Keeping a name-only format must allow a custom name");
        check(WfcNameFormat.includesName(WfcNameFormat.resolve(WfcNameFormat.NAME_ONLY, current)),
                "Name-only must allow a custom name without adding a WLAN suffix");
    }

    private static void explicitFlightFormat() throws Exception {
        JSONObject current = config(0, 0, 0);
        check(WfcNameFormat.selection(current) == WfcNameFormat.NAME_ONLY,
                "An explicit name-only flight format has the same visible choice");
        equal(new int[]{0, 0, 0}, WfcNameFormat.resolve(WfcNameFormat.NAME_ONLY, current));
    }

    private static void explicitChoices() throws Exception {
        JSONObject current = config(0, 0, -1);
        // AOSP: 3 = "%s WLAN Call", 2 = "WLAN Call"; flight -1 follows voice.
        int[] withWlan = WfcNameFormat.resolve(WfcNameFormat.NAME_AND_WLAN, current);
        int[] wlanOnly = WfcNameFormat.resolve(WfcNameFormat.WLAN_ONLY, current);
        equal(new int[]{3, 3, -1}, withWlan);
        equal(new int[]{2, 2, -1}, wlanOnly);
        check(WfcNameFormat.includesName(withWlan), "Name plus WLAN must include the name");
        check(!WfcNameFormat.includesName(wlanOnly), "WLAN-only has no name placeholder");
    }

    private static void mixedFormats() throws Exception {
        JSONObject current = config(0, 3, 2);
        check(WfcNameFormat.selection(current) == WfcNameFormat.KEEP,
                "Mixed voice, data and flight formats must not become a uniform preset");
        int[] kept = WfcNameFormat.resolve(WfcNameFormat.KEEP, current);
        equal(new int[]{0, 3, 2}, kept);
        check(!WfcNameFormat.includesName(kept),
                "A flight format without a name cannot promise custom names in every mode");
    }

    private static void otherNameTemplates() {
        // These AOSP formats contain %s; they remain usable when keeping existing formats.
        for (int index : new int[]{1, 4, 5, 6, 11}) {
            check(WfcNameFormat.includesName(new int[]{index, index, -1}),
                    "AOSP name template " + index + " must allow a custom name");
        }
    }

    private static JSONObject config(int voice, int data, int flight) throws Exception {
        return new JSONObject().put(RootBridge.WFC_NAME_FORMAT, voice)
                .put(RootBridge.WFC_DATA_NAME_FORMAT, data)
                .put(RootBridge.WFC_FLIGHT_NAME_FORMAT, flight);
    }

    private static void equal(int[] expected, int[] actual) {
        check(Arrays.equals(expected, actual),
                "Expected " + Arrays.toString(expected) + ", got " + Arrays.toString(actual));
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
        assertions++;
    }
}
