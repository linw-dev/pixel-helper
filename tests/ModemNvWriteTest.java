package cn.lin.wificalling;

/** Checks the write boundary without opening a modem session. */
public final class ModemNvWriteTest {
    public static void main(String[] args) {
        for (String suffix : new String[]{"", "_DS"}) {
            String list = "!NRRRC.MANUAL_NR_BAND_LIST" + suffix;
            String count = "!NRRRC.NUM_MANUAL_NR_BAND_LIST" + suffix;
            ModemNvBridge.validateWrite(list, 0, "29,00");
            ModemNvBridge.validateWrite(list, 59, "00,00");
            ModemNvBridge.validateWrite(count, 0, "02,00");
            rejects(list, -1, "00,00"); rejects(list, 60, "00,00");
            rejects(list, 0, "29"); rejects(list, 0, "29,00,00");
            rejects(count, 1, "02,00");
            rejects("!NRRRC.SUPPORTED_NR_BAND_LIST" + suffix, 0, "29,00");
            rejects("!NRRRC.NUM_SUPPORTED_NR_BAND_LIST" + suffix, 0, "02,00");
            rejects("!NRRRC_SVC_MENU_NSA_NR_BAND_LIST" + suffix, 0, "29,00");

            String frequencyEnable = "!LTEL3.Use Only Fixed Earfcn List" + suffix;
            String frequencyList = "!LTEL3.Fixed Earfcn List" + suffix;
            String nrArfcn = "!NRRRC.NR_FIXED_ARFCN" + suffix;
            ModemNvBridge.validateWrite(frequencyEnable, 0, "01");
            rejects(frequencyEnable, -1, "01"); rejects(frequencyEnable, 1, "01");
            rejects(frequencyEnable, 0, "01,00");
            ModemNvBridge.validateWrite(frequencyList, 0, "00,00,00,00");
            ModemNvBridge.validateWrite(frequencyList, 9, "FF,FF,00,00");
            rejects(frequencyList, -1, "00,00,00,00"); rejects(frequencyList, 10, "00,00,00,00");
            rejects(frequencyList, 0, "00,00"); rejects(frequencyList, 0, "00,00,00,00,00");
            ModemNvBridge.validateWrite(nrArfcn, 0, "00,C9,09,00");
            rejects(nrArfcn, -1, "00,00,00,00"); rejects(nrArfcn, 1, "00,00,00,00");
            rejects(nrArfcn, 0, "00,00,00"); rejects(nrArfcn, 0, "00,00,00,00,00");
            rejects("!LTEL3.Fixed PCI" + suffix, 0, "FF,FF");
            rejects("!NRRRC.NR_FIXED_SCS" + suffix, 0, "FF");
            rejects("!NRRRM.NR_FIXED_PCID" + suffix, 0, "FF,FF,FF,FF");
            rejects("!NRRRM.NR_FIXED_ARFCN_PCID_SKIP_SCELL_MR" + suffix, 0, "00");
        }
        ModemNvBridge.validateWrite("!LTE.NR Manual Band Enable/Disable", 0, "01");
        ModemNvBridge.validateWrite("!LTE.NR Manual Band Enable/Disable", 1, "00");
        rejects("!LTE.NR Manual Band Enable/Disable", 2, "01");
        ModemNvBridge.validateWrite("!LTE.NR Manual Band List", 0, "29,00");
        ModemNvBridge.validateWrite("!LTE.NR Manual Band List", 87, "00,00");
        rejects("!LTE.NR Manual Band List", 88, "29,00");
        rejects("!LTE.NR Manual Bwc List", 0, "00,00");
        rejects("NR.CONFIG.MODE", 0, "11");
        rejects("unknown", 0, "00");
        ModemNvBridge.validateWrite(ModemNvBridge.BITMAP_ITEM, 3, "00,00,00,00,00,00,00,00");
        rejects(ModemNvBridge.BITMAP_ITEM, 4, "00,00,00,00,00,00,00,00");
        System.out.println("PASS: band/frequency write ranges and widths; default/mode/PCI/SCS fields remain read-only");
    }

    private static void rejects(String id, int index, String value) {
        try { ModemNvBridge.validateWrite(id, index, value); }
        catch (IllegalArgumentException expected) { return; }
        throw new AssertionError("Unexpected writable item: " + id + "[" + index + "]");
    }
}
