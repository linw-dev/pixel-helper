package cn.lin.wificalling;

public final class CellRadioInfoTest {
    public static void main(String[] args) {
        equal(1, CellRadioInfo.inferredBand("LTE", 0));
        equal(1, CellRadioInfo.inferredBand("LTE", 599));
        equal(2, CellRadioInfo.inferredBand("LTE", 600));
        equal(3, CellRadioInfo.inferredBand("LTE", 1300));
        equal(20, CellRadioInfo.inferredBand("LTE", 6300));
        equal(28, CellRadioInfo.inferredBand("LTE", 9558));
        equal(41, CellRadioInfo.inferredBand("LTE", 40540));
        equal(66, CellRadioInfo.inferredBand("LTE", 67335));
        equal(88, CellRadioInfo.inferredBand("LTE", 70645));
        // Reserved ranges and uplink channels must not become a selectable inferred band.
        for (int channel : new int[]{-1, 4950, 5009, 5380, 5729, 7400, 7499,
                9660, 9920, 18000, 60255, 65535, 67336, 67535, 67836, 70365,
                70646, Integer.MAX_VALUE}) {
            equal(null, CellRadioInfo.inferredBand("LTE", channel));
        }
        equal(null, CellRadioInfo.inferredBand("LTE", null));
        // 640000 may belong to n77 or n78; guessing either would misconfigure a scan.
        equal(null, CellRadioInfo.inferredBand("NR", 640000));
        equal(null, CellRadioInfo.inferredBand("GSM", 600));

        equal(-1, CellRadioInfo.strengthLevel("LTE", null));
        equal(-1, CellRadioInfo.strengthLevel("LTE", Integer.MAX_VALUE));
        equal(0, CellRadioInfo.strengthLevel("LTE", -140));
        equal(1, CellRadioInfo.strengthLevel("LTE", -128));
        equal(4, CellRadioInfo.strengthLevel("LTE", -98));
        equal(1, CellRadioInfo.strengthLevel("NR", -98));
        equal(-1, CellRadioInfo.strengthLevel("LTE", 0));
        equal(-1, CellRadioInfo.qualityLevel("LTE", null, null));
        equal(-1, CellRadioInfo.qualityLevel("GSM", -10, 20));
        // Zero SINR is a measurement. Missing RSRQ does not mask it.
        equal(1, CellRadioInfo.qualityLevel("LTE", null, 0));
        equal(3, CellRadioInfo.qualityLevel("LTE", -14, null));
        equal(1, CellRadioInfo.qualityLevel("LTE", -20, 30));
        equal(0, CellRadioInfo.qualityLevel("LTE", -10, -20));
        equal(2, CellRadioInfo.qualityLevel("NR", -19, 30));
        equal(4, CellRadioInfo.qualityLevel("NR", 6, 30));
        equal(-1, CellRadioInfo.qualityLevel("NR", Integer.MAX_VALUE, 41));
        equal("未上报", CellRadioInfo.qualityLabel(-1));
        equal("很弱", CellRadioInfo.strengthLabel(0));
        equal("优秀", CellRadioInfo.qualityLabel(4));
        System.out.println("CellRadioInfo: LTE downlink ranges, missing values and reference signal levels passed");
    }

    private static void equal(Object expected, Object actual) {
        if (expected == null ? actual != null : !expected.equals(actual))
            throw new AssertionError("Expected " + expected + ", got " + actual);
    }
}
