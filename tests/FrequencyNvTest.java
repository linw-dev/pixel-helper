package cn.lin.wificalling;

import java.util.Arrays;

public final class FrequencyNvTest {
    public static void main(String[] args) {
        FrequencyNv.requireTechnology("lte");
        FrequencyNv.requireTechnology("nr");
        reject(() -> FrequencyNv.requireTechnology("gsm"));
        equal(FrequencyNv.LTE_ENABLE, FrequencyNv.item(FrequencyNv.LTE_ENABLE, 0));
        equal(FrequencyNv.LTE_LIST + "_DS", FrequencyNv.item(FrequencyNv.LTE_LIST, 1));
        reject(() -> FrequencyNv.item(FrequencyNv.LTE_LIST, 2));
        equal("00,00,00,00", FrequencyNv.uint32(0));
        equal("00,00,01,00", FrequencyNv.uint32(65536));
        equal("FF,FF,FF,FF", FrequencyNv.uint32(0xffffffffL));
        if (FrequencyNv.uint32("ff,ff,ff,ff") != 0xffffffffL) throw new AssertionError("unsigned original value");
        reject(() -> FrequencyNv.uint32(-1));
        reject(() -> FrequencyNv.uint32(0x100000000L));
        reject(() -> FrequencyNv.uint32("FF,FF"));

        channelsEqual(new int[]{0,599,1200,39650,66436},
                FrequencyNv.parseChannels("lte", "GR83Y", "66436,1200，0 599,39650,1200"));
        reject(() -> FrequencyNv.parseChannels("lte", "GEC77", "1200"));
        reject(() -> FrequencyNv.parseChannels("lte", "GR83Y", ""));
        reject(() -> FrequencyNv.parseChannels("lte", "GR83Y", ",，"));
        reject(() -> FrequencyNv.parseChannels("lte", "GR83Y", "0;reboot"));
        reject(() -> FrequencyNv.parseChannels("lte", "GR83Y", "-1"));
        reject(() -> FrequencyNv.parseChannels("lte", "GR83Y", "4950")); // Reserved gap.
        reject(() -> FrequencyNv.parseChannels("lte", "GR83Y", "2650")); // B6 is not in GR83Y profile.
        reject(() -> FrequencyNv.parseChannels("lte", "GR83Y", "65535"));
        reject(() -> FrequencyNv.parseChannels("lte", "GR83Y", "262144"));
        reject(() -> FrequencyNv.parseChannels("lte", "GR83Y", "99999999999999"));
        reject(() -> FrequencyNv.parseChannels("lte", "GR83Y", "0,1,2,3,4,5,6,7,8,9,10"));

        String[] list = FrequencyNv.list(new int[]{0,1200});
        equal("00,00,00,00", list[0]); equal("B0,04,00,00", list[1]);
        equal("FF,FF,00,00", list[2]); equal("FF,FF,00,00", list[9]);
        channelsEqual(new int[]{0,1200}, FrequencyNv.channels("01", list));
        channelsEqual(new int[0], FrequencyNv.channels("00", list));
        list[9] = "FF,FF,FF,FF"; // Raw inactive tail survives; the uint16 sentinel already ended the list.
        channelsEqual(new int[]{0,1200}, FrequencyNv.channels("01", list));
        equal("FF,FF,FF,FF", FrequencyNv.normalizeList(list)[9]);
        String[] unused = new String[10]; Arrays.fill(unused, "FF,FF,FF,FF");
        channelsEqual(new int[0], FrequencyNv.channels("00", unused));
        reject(() -> FrequencyNv.channels("01", unused));
        String[] empty = new String[10]; Arrays.fill(empty, FrequencyNv.LTE_END);
        reject(() -> FrequencyNv.channels("01", empty));
        reject(() -> FrequencyNv.channels("02", list));
        reject(() -> FrequencyNv.channels("00", new String[]{FrequencyNv.LTE_END}));
        reject(() -> FrequencyNv.list(new int[11]));
        reject(() -> FrequencyNv.list(new int[0]));
        reject(() -> FrequencyNv.list(new int[]{65535}));
        int[] full = FrequencyNv.parseChannels("lte", "GR83Y", "0,1,2,3,4,5,6,7,8,9");
        channelsEqual(full, FrequencyNv.channels("01", FrequencyNv.list(full)));

        equal(FrequencyNv.NR_ARFCN + "_DS", FrequencyNv.item(FrequencyNv.NR_ARFCN, 1));
        channelsEqual(new int[]{1}, FrequencyNv.parseChannels("nr", "GR83Y", "1"));
        channelsEqual(new int[]{3279165}, FrequencyNv.parseChannels("nr", "GR83Y", " 3279165 "));
        channelsEqual(new int[]{641280}, FrequencyNv.nrChannels(FrequencyNv.uint32(641280)));
        channelsEqual(new int[0], FrequencyNv.nrChannels("00,00,00,00"));
        reject(() -> FrequencyNv.parseChannels("nr", "GR83Y", "0"));
        reject(() -> FrequencyNv.parseChannels("nr", "GR83Y", "3279166"));
        reject(() -> FrequencyNv.parseChannels("nr", "GR83Y", "641280,641280"));
        reject(() -> FrequencyNv.parseChannels("nr", "GR83Y", "641280 641282"));
        reject(() -> FrequencyNv.parseChannels("nr", "GR83Y", "n78"));
        reject(() -> FrequencyNv.parseChannels("nr", "GR83Y", "641280;reboot"));
        reject(() -> FrequencyNv.nrChannels("FF,FF,FF,FF"));
        System.out.println("FrequencyNv: LTE EARFCN layout/validation and single NR SSB ARFCN boundaries passed");
    }

    private static void equal(String expected, String actual) {
        if (!expected.equals(actual)) throw new AssertionError(actual + " != " + expected);
    }
    private static void channelsEqual(int[] expected, int[] actual) {
        if (!Arrays.equals(expected, actual)) throw new AssertionError(Arrays.toString(actual));
    }
    private static void reject(Runnable action) {
        try { action.run(); }
        catch (IllegalArgumentException expected) { return; }
        throw new AssertionError("Invalid frequency data accepted");
    }
}
