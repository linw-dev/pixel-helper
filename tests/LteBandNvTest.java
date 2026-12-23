package cn.lin.wificalling;

import java.util.Arrays;

public final class LteBandNvTest {
    public static void main(String[] args) {
        String[] googleExample = LteBandNv.bitmap(LteBandNv.parseBands("B1,4"));
        equal("09,00,00,00,00,00,00,00", googleExample[0]);
        equal("00,00,00,00,00,00,00,00", googleExample[1]);
        int[] bands = LteBandNv.parseBands("B88,65,3，1 3");
        String[] chunks = LteBandNv.bitmap(bands);
        equal("05,00,00,00,00,00,00,00", chunks[0]);
        equal("01,00,80,00,00,00,00,00", chunks[1]);
        if (!Arrays.equals(bands, LteBandNv.bands(chunks))) throw new AssertionError("Band bitmap round trip");
        equal("AB,01", LteBandNv.normalize("ab, 01", 2));
        reject(() -> LteBandNv.parseBands("15"));
        reject(() -> LteBandNv.parseBands(""));
        reject(() -> LteBandNv.parseBands("3;reboot"));
        reject(() -> LteBandNv.normalize("00,00", 1));
        reject(() -> LteBandNv.normalize("0", 1));
        reject(() -> LteBandNv.normalize("GG", 1));
        reject(() -> LteBandNv.normalize("00,", 1));
        reject(() -> LteBandNv.bands(new String[]{"00,00,00,00,00,00,00,00"}));
        int[] withoutB3 = {1,2,4,5,7,8,12,13,14,17,18,19,20,25,26,28,29,30,38,40,41,48,66,71};
        bandsEqual(withoutB3, LteBandNv.allowedAfterExclusion("GR83Y", "B3"));
        bandsEqual(withoutB3, LteBandNv.bands(LteBandNv.bitmap(withoutB3)));
        bandsEqual(new int[]{3,29,66}, LteBandNv.parseExcludedBands("GR83Y", "b29，B3 66,3"));
        bandsEqual(new int[]{1,2,4,5,7,8,12,13,14,17,18,19,20,25,26,28,30,38,40,41,48,71},
                LteBandNv.allowedAfterExclusion("GR83Y", "b29，B3 66,3"));
        String allButB71 = "1,2,3,4,5,7,8,12,13,14,17,18,19,20,25,26,28,29,30,38,40,41,48,66";
        bandsEqual(new int[]{71}, LteBandNv.allowedAfterExclusion("GR83Y", allButB71));
        equal("40,00,00,00,00,00,00,00", LteBandNv.bitmap(new int[]{71})[1]);
        reject(() -> LteBandNv.allowedAfterExclusion("GR83Y", allButB71 + ",71"));
        reject(() -> LteBandNv.allowedAfterExclusion("GR83Y", allButB71.replace(",29", "") + ",71"));
        reject(() -> LteBandNv.allowedAfterExclusion("GEC77", "3"));
        reject(() -> LteBandNv.parseExcludedBands("unknown", "3"));
        reject(() -> LteBandNv.parseExcludedBands("GR83Y", "6"));
        reject(() -> LteBandNv.parseExcludedBands("GR83Y", "88"));
        reject(() -> LteBandNv.parseExcludedBands("GR83Y", "0"));
        reject(() -> LteBandNv.parseExcludedBands("GR83Y", ""));
        reject(() -> LteBandNv.parseExcludedBands("GR83Y", ",，"));
        reject(() -> LteBandNv.parseExcludedBands("GR83Y", "3;reboot"));
        reject(() -> LteBandNv.parseExcludedBands("GR83Y", "n3"));
        reject(() -> LteBandNv.parseExcludedBands("GR83Y", "999999999999"));
        int[] supported = {1,2,3,4,5,7,8,12,13,14,17,18,19,20,25,26,28,29,30,38,40,41,48,66,71};
        bandsEqual(supported, LteBandNv.supportedBands("GR83Y"));
        int[] candidates = LteBandNv.supportedBands("GR83Y");
        candidates[0] = 88;
        bandsEqual(supported, LteBandNv.supportedBands("GR83Y"));
        bandsEqual(supported, LteBandNv.parseAllowedBands("GR83Y", allButB71 + ",71"));
        bandsEqual(new int[]{3,29}, LteBandNv.parseAllowedBands("GR83Y", "b29，B3 29"));
        bandsEqual(new int[]{3}, LteBandNv.parseAllowedBands("GR83Y", "B3"));
        reject(() -> LteBandNv.supportedBands("unknown"));
        reject(() -> LteBandNv.parseAllowedBands("GEC77", "3"));
        reject(() -> LteBandNv.parseAllowedBands("GR83Y", ""));
        reject(() -> LteBandNv.parseAllowedBands("GR83Y", ",，"));
        reject(() -> LteBandNv.parseAllowedBands("GR83Y", "B29,29"));
        reject(() -> LteBandNv.parseAllowedBands("GR83Y", "3,6"));
        System.out.println("LteBandNv: bitmap encoding, GR83Y allowed bands, exclusion complement and input boundaries passed");
    }

    private static void bandsEqual(int[] expected, int[] actual) {
        if (!Arrays.equals(expected, actual))
            throw new AssertionError(Arrays.toString(actual) + " != " + Arrays.toString(expected));
    }

    private static void equal(String expected, String actual) {
        if (!expected.equals(actual)) throw new AssertionError(actual + " != " + expected);
    }

    private static void reject(Runnable action) {
        try { action.run(); }
        catch (IllegalArgumentException expected) { return; }
        throw new AssertionError("Invalid band/NV data accepted");
    }
}
