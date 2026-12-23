package cn.lin.wificalling;

import java.util.Arrays;
import java.util.Map;
import java.util.Objects;

public final class RadioSpectrumTest {
    public static void main(String[] args) {
        equal(1815000, RadioSpectrum.lte(1300).frequency(1300));
        equal(29, RadioSpectrum.lte(9660).getNumber());
        equal(null, CellRadioInfo.inferredBand("LTE", 9660));
        Map<Integer, Integer> overlapping = RadioSpectrum.lteAt(2110000);
        equal(0, overlapping.get(1));
        equal(1950, overlapping.get(4));
        equal(66436, overlapping.get(66));
        equal(true, RadioSpectrum.lteAt(2110001).isEmpty());

        // 3GPP TS 38.104, table 5.4.2.1-1. Check the two discontinuities in the global raster.
        equal(2999995, RadioSpectrum.nrFrequency(599999));
        equal(600000, RadioSpectrum.nrChannel(3000000));
        equal(null, RadioSpectrum.nrChannel(3000005));
        equal(24249990, RadioSpectrum.nrFrequency(2016666));
        equal(null, RadioSpectrum.nrChannel(24250000));
        equal(2016667, RadioSpectrum.nrChannel(24250080));
        equal(99999960, RadioSpectrum.nrFrequency(3279165));
        equal(null, RadioSpectrum.nrFrequency(3279166));
        equal(3600000, RadioSpectrum.nrFrequency(640000));
        equal(true, RadioSpectrum.nrCandidates(640000).containsAll(Arrays.asList(48, 77, 78)));
        equal(null, CellRadioInfo.inferredBand("NR", 640000));
        equal(24250080, RadioSpectrum.parseMhz("24250.08"));
        equal("24250.08", RadioSpectrum.formatMhz(24250080));
        equal(null, RadioSpectrum.parseMhz("2110.0001"));
        equal(null, RadioSpectrum.parseMhz("21.1.2"));

        // Global synchronization raster boundaries, TS 38.104 table 5.4.3.1-1.
        equal(1250, RadioSpectrum.syncKhz(2));
        equal(3, RadioSpectrum.gscn(1350));
        equal(4, RadioSpectrum.gscn(1450));
        equal(null, RadioSpectrum.gscn(1500));
        equal(7498, RadioSpectrum.gscn(2999050));
        equal(3000000, RadioSpectrum.syncKhz(7499));
        equal(7811, RadioSpectrum.gscn(3449280));
        equal(null, RadioSpectrum.gscn(3600000)); // 640000 is on the NR raster but not here.
        equal(24248640, RadioSpectrum.syncKhz(22255));
        equal(22256, RadioSpectrum.gscn(24250080));
        equal(99988320, RadioSpectrum.syncKhz(26639));
        equal(null, RadioSpectrum.syncKhz(26640));
        // Search must not round decimal frequencies or silently pick a meaning for a bare number.
        SpectrumSearch search = SpectrumSearch.INSTANCE;
        equal("1815", search.find("1815 MHz").get(0).getInput());
        equal(3, search.find("GSCN 7811").get(0).getMode());
        equal(1, search.find("NR-ARFCN 640000").get(0).getMode());
        equal(78, search.find("n78").get(0).getBand());
        equal(1805000, RadioSpectrum.INSTANCE.downlink(true, 3).getLowKhz());
        equal(3300000, RadioSpectrum.INSTANCE.downlink(false, 78).getLowKhz());
        equal(true, search.find("1300").size() > 1);
        equal(true, search.find("-1300").isEmpty());
        equal(true, search.find("3.14159 MHz").isEmpty());
        System.out.println("RadioSpectrum: channel plans, overlap, precise reverse lookup and display-only scope passed");
    }

    private static void equal(Object expected, Object actual) {
        if (!Objects.equals(expected, actual)) throw new AssertionError("Expected " + expected + ", got " + actual);
    }
}
