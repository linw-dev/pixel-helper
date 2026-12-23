package cn.lin.wificalling;

import java.util.Arrays;
import java.util.List;

public final class RadioSelectionTest {
    public static void main(String[] args) {
        List<RadioSelection.Entry> entries = RadioSelection.parse("B3，1,3", "1300 1300", "n78", "640000");
        if (entries.size() != 2 || entries.get(0).accessNetwork != 3 || entries.get(1).accessNetwork != 6)
            throw new AssertionError("LTE and NR must remain separate");
        equal(new int[]{1,3}, entries.get(0).bands);
        equal(new int[]{1300}, entries.get(0).channels);
        equal(new int[]{78}, entries.get(1).bands);
        if (entries.get(1).mismatch() != null || entries.get(0).mismatch() != null)
            throw new AssertionError("Valid overlapping NR and LTE channels must be accepted");
        if (RadioSelection.parse("1","1300","","").get(0).mismatch() == null
                || RadioSelection.parse("","","41","640000").get(0).mismatch() == null)
            throw new AssertionError("Show a warning when channel and band disagree");
        equal(new int[]{640000}, entries.get(1).channels);
        entries = RadioSelection.parse("1", "0", "", "");
        if (entries.size() != 1) throw new AssertionError("Empty RAT must be omitted");
        equal(new int[]{1}, entries.get(0).bands);
        equal(new int[]{0}, entries.get(0).channels);
        equal(new int[0], RadioSelection.parse("3", "", "", "").get(0).channels);
        equal(new int[]{3279165}, RadioSelection.parse("", "", "261", "3279165").get(0).channels);
        reject("", "", "", "");
        reject("", "1300", "", "");
        reject("", "", "", "640000");
        reject("n78", "", "", "");
        reject("3", "-1", "", "");
        reject("3", "262144", "", "");
        reject("", "", "78", "3279166");
        reject("15", "", "", "");
        reject("1-3", "", "", "");
        reject("3;reboot", "", "", "");
        reject("3", "2147483648", "", "");
        reject(",,,", "", "", "");
        System.out.println("RadioSelection: parsing, RAT separation, ranges and invalid inputs passed");
    }

    private static void equal(int[] expected, int[] actual) {
        if (!Arrays.equals(expected, actual)) throw new AssertionError(Arrays.toString(actual));
    }
    private static void reject(String a, String b, String c, String d) {
        try { RadioSelection.parse(a, b, c, d); }
        catch (IllegalArgumentException expected) { return; }
        throw new AssertionError("Invalid selection accepted: " + a + "/" + b + "/" + c + "/" + d);
    }
}
