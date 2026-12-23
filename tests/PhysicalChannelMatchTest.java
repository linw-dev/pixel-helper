package cn.lin.wificalling;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public final class PhysicalChannelMatchTest {
    public static void main(String[] args) {
        List<PhysicalChannelMatch.Channel> one = Collections.singletonList(
                new PhysicalChannelMatch.Channel("LTE", 9558, 12, 28));
        equal(28, PhysicalChannelMatch.band("LTE", 9558, 12, 1000, one));
        equal(0, PhysicalChannelMatch.band("NR", 9558, 12, 1000, one));
        equal(0, PhysicalChannelMatch.band("LTE", 9559, 12, 1000, one));
        equal(0, PhysicalChannelMatch.band("LTE", 9558, 13, 1000, one));
        equal(0, PhysicalChannelMatch.band("LTE", 9558, -1, 1000, one));
        equal(0, PhysicalChannelMatch.band("LTE", 9558, 12, -1, one));
        equal(0, PhysicalChannelMatch.band("LTE", 9558, 12, 30001, one));
        equal(0, PhysicalChannelMatch.band("LTE", 9558, 12, 1000, Arrays.asList(one.get(0), one.get(0))));
        equal(0, PhysicalChannelMatch.band("LTE", 9558, 12, 1000,
                Collections.singletonList(new PhysicalChannelMatch.Channel("LTE", 9558, -1, 28))));
        equal(0, PhysicalChannelMatch.band("NR", 630000, 10, 1000,
                Collections.singletonList(new PhysicalChannelMatch.Channel("NR", 630000, 10, 0))));
        System.out.println("PhysicalChannelMatch: exact identity, missing PCI, freshness and ambiguity passed");
    }

    private static void equal(int expected, int actual) {
        if (expected != actual) throw new AssertionError("Expected " + expected + ", got " + actual);
    }
}
