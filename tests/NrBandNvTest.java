package cn.lin.wificalling;

import java.util.Arrays;

public final class NrBandNvTest {
    public static void main(String[] args) {
        equal("4E,00", NrBandNv.uint16(78));
        equal("04,01", NrBandNv.uint16(260));
        if (NrBandNv.uint16("04,01") != 260) throw new AssertionError("uint16 endianness");
        equal(NrBandNv.MANUAL_LIST, NrBandNv.item(NrBandNv.MANUAL_LIST, 0));
        equal(NrBandNv.MANUAL_LIST + "_DS", NrBandNv.item(NrBandNv.MANUAL_LIST, 1));
        reject(() -> NrBandNv.item(NrBandNv.MANUAL_LIST, 2));
        reject(() -> NrBandNv.uint16("4E"));
        reject(() -> NrBandNv.uint16(-1));
        reject(() -> NrBandNv.uint16(65536));

        int[] supported = {78,41};
        bandsEqual(new int[]{41,78}, NrBandNv.parseAllowedBands("N78，n41 78", supported));
        bandsEqual(new int[]{78}, NrBandNv.parseAllowedBands("78", supported));
        reject(() -> NrBandNv.parseAllowedBands("", supported));
        reject(() -> NrBandNv.parseAllowedBands("n3", supported));
        reject(() -> NrBandNv.parseAllowedBands("n4", new int[]{4,41,78}));
        reject(() -> NrBandNv.parseAllowedBands("n78;reboot", supported));
        reject(() -> NrBandNv.parseAllowedBands("B78", supported));

        String[] list = NrBandNv.list(new int[]{78,41});
        if (list.length != 60) throw new AssertionError("full NR array");
        equal("4E,00", list[0]); equal("29,00", list[1]); equal("00,00", list[59]);
        bandsEqual(new int[]{41,78}, NrBandNv.bands("02,00", list));
        bandsEqual(new int[0], NrBandNv.bands("00,00", list));
        // Inactive tail entries are preserved, but do not join the counted selection.
        list[59] = "FF,FF";
        bandsEqual(new int[]{78}, NrBandNv.bands("01,00", list));
        equal("FF,FF", NrBandNv.normalizeList(list)[59]);
        reject(() -> NrBandNv.bands("3D,00", list));
        reject(() -> NrBandNv.list(new int[61]));
        reject(() -> NrBandNv.bands("03,00", list));
        reject(() -> NrBandNv.bands("01,00", new String[]{"4E,00"}));
        list[1] = "4E,00";
        reject(() -> NrBandNv.bands("02,00", list));
        list[59] = "XX,00";
        reject(() -> NrBandNv.bands("01,00", list));

        // Two independent NSA instances occupy exactly 0..43 and 44..87.
        if (NrBandNv.nsaIndex(0, 0) != 0 || NrBandNv.nsaIndex(0, 43) != 43
                || NrBandNv.nsaIndex(1, 0) != 44 || NrBandNv.nsaIndex(1, 43) != 87)
            throw new AssertionError("NSA stack mapping");
        for (int i = 0; i < 44; i++) {
            if (NrBandNv.nsaIndex(0, i) >= 44 || NrBandNv.nsaIndex(1, i) < 44)
                throw new AssertionError("NSA stack overlap");
        }
        reject(() -> NrBandNv.nsaIndex(0, 44));
        reject(() -> NrBandNv.nsaIndex(1, -1));
        reject(() -> NrBandNv.nsaIndex(2, 0));
        String[] nsa = NrBandNv.list(new int[]{3,78}, true);
        if (nsa.length != 44) throw new AssertionError("NSA full instance size");
        equal("03,00", nsa[0]); equal("4E,00", nsa[1]); equal("00,00", nsa[43]);
        bandsEqual(new int[]{3,78}, NrBandNv.nsaBands("01", nsa));
        bandsEqual(new int[0], NrBandNv.nsaBands("00", nsa));
        nsa[1] = "00,00"; nsa[43] = "4E,00";
        bandsEqual(new int[]{3,78}, NrBandNv.nsaBands("01", nsa));
        reject(() -> NrBandNv.nsaBands("02", nsa));
        reject(() -> NrBandNv.nsaBands("01", new String[60]));
        reject(() -> NrBandNv.list(new int[45], true));
        reject(() -> NrBandNv.bands("00,00", nsa));
        String[] blank = new String[44]; Arrays.fill(blank, "00,00");
        reject(() -> NrBandNv.nsaBands("01", blank));
        bandsEqual(new int[0], NrBandNv.nsaBands("00", blank));
        System.out.println("NrBandNv: SA/NSA encoding, 60/44 boundaries, disjoint stack indices and supported-band validation passed");
    }

    private static void equal(String expected, String actual) {
        if (!expected.equals(actual)) throw new AssertionError(actual + " != " + expected);
    }
    private static void bandsEqual(int[] expected, int[] actual) {
        if (!Arrays.equals(expected, actual)) throw new AssertionError(Arrays.toString(actual));
    }
    private static void reject(Runnable action) {
        try { action.run(); }
        catch (IllegalArgumentException expected) { return; }
        throw new AssertionError("Invalid NR data accepted");
    }
}
