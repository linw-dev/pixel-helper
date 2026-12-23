package cn.lin.wificalling;

import java.util.Arrays;
import java.util.Objects;
import org.json.JSONArray;
import org.json.JSONObject;

/** No Android services or hardware. Exercise the boundary between a reviewed draft and a command. */
public final class ModemTargetTest {
    public static void main(String[] args) throws Exception {
        ModemTarget device = new ModemTarget(ModemKind.LTE, -1, "");
        ModemTarget nsa = new ModemTarget(ModemKind.NSA, 1, "");
        ModemTarget ssb = new ModemTarget(ModemKind.SSB, 1, "7:1:00101");
        equal("[restore-lte-bands]", Arrays.toString(device.restoreArgs()));
        equal("[nr-nsa-status, 1]", Arrays.toString(nsa.readArgs()));
        equal("[frequency-status, nr, 1]", Arrays.toString(ssb.readArgs()));

        JSONObject read = new JSONObject().put("ok", true).put("known", true).put("readComplete", true)
            .put("manualEnabled", false).put("current", new JSONObject().put("enable", "00"))
            .put("technology", "nr-nsa").put("stack", 1).put("bands", new JSONArray("[41,77,78]"))
            .put("supportedBands", new JSONArray("[41,77,78]"));
        String[] set = nsa.setArgs(read, "n78, n41", "GR83Y");
        equal("set-nr-nsa-bands", set[0]);
        equal("1", set[1]);
        equal("41,78", set[2]);
        equal("00", new JSONObject(set[3]).getString("enable"));
        equal("41,77,78", set[4]);

        equal(false, device.known(read));
        equal(false, new ModemTarget(ModemKind.SA, 1, "").known(read));
        equal(false, new ModemTarget(ModemKind.NSA, 0, "").known(read));
        read.put("active", true).put("verified", false);
        blocked(nsa, read, "78");

        JSONObject frequency = new JSONObject().put("ok", true).put("known", true).put("readComplete", true)
            .put("manualEnabled", false).put("current", new JSONObject().put("arfcn", "00,00,00,00"))
            .put("technology", "nr-frequency").put("stack", 1).put("channels", new JSONArray());
        equal("set-frequency", ssb.setArgs(frequency, "629952", "GR83Y")[0]);
        frequency.put("restorePendingReload", true);
        blocked(ssb, frequency, "629952");
        System.out.println("ModemTarget: device, RAT, stack, reviewed state and incomplete recovery safeguards passed");
    }

    private static void blocked(ModemTarget target, JSONObject value, String draft) {
        try { target.setArgs(value, draft, "GR83Y"); }
        catch (IllegalStateException expected) { return; }
        throw new AssertionError("A write was offered before recovery");
    }

    private static void equal(Object expected, Object actual) {
        if (!Objects.equals(expected, actual)) throw new AssertionError("Expected " + expected + ", got " + actual);
    }
}
