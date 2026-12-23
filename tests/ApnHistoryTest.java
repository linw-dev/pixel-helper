package cn.lin.wificalling;

/** Checks recovery decisions without writing an APN or Android preferences. */
public final class ApnHistoryTest {
    public static void main(String[] args) throws Exception {
        check("default,supl,ims".equals(ApnStore.normalizeTypes(" Default， supl , IMS,ims  ")),
                "mixed delimiters and repeated tokens");
        boolean joined = false;
        try { ApnStore.normalizeTypes("default ims"); }
        catch (Exception expected) { joined = true; }
        check(joined, "an omitted comma must never concatenate two APN types");
        ApnStore.requireSupportedTypes("");
        ApnStore.requireSupportedTypes("default,supl");
        boolean nullRejected = false;
        try { ApnStore.requireSupportedTypes("NULL"); }
        catch (Exception expected) { nullRejected = expected.getMessage().contains("数据库 NULL"); }
        check(nullRejected, "SQL NULL marker is rejected separately from an empty string");
        ApnHistory.Record first = new ApnHistory.Record("record-1", "23415", 7, "internet", "Carrier",
                "", "default", 123L, ApnHistory.WRITING, "");
        check(first.active && first.accepts("") && first.accepts("default"), "empty original remains recoverable");
        check(!first.accepts("ims"), "unrelated external type is not recoverable");
        check(first.matches(new ApnStore.Entry(7, "Carrier", "internet", "default")), "original identity");
        check(!first.matches(new ApnStore.Entry(8, "Carrier", "internet", "default")), "different row");
        check(!first.matches(new ApnStore.Entry(7, "Other", "internet", "default")), "renamed row");
        check(!first.matches(new ApnStore.Entry(7, "Carrier", "other", "default")), "different APN");
        check(!first.matches(null), "deleted row");

        ApnHistory.Record pending = first.next(ApnHistory.WRITING, "default,supl", "default");
        check(pending.originalTypes.isEmpty() && pending.savedAt == 123L && pending.id.equals("record-1"),
                "subsequent edits preserve the first original and record identity");
        check(pending.accepts("default"), "a failed second write can restore its previous value");
        check(pending.accepts("default,supl"), "an unconfirmed successful write can restore its desired value");
        ApnHistory.Record applied = pending.next(ApnHistory.APPLIED, "default,supl", "default,supl");
        check(!applied.accepts("default"), "an external change after confirmed write is rejected");
        ApnHistory.Record restoring = pending.next(ApnHistory.RESTORING, "default,supl", "default");
        check(restoring.active && restoring.accepts("default") && restoring.accepts(""),
                "uncertain restoration is retryable before and after the actual write");
        ApnHistory.Record restored = restoring.next(ApnHistory.RESTORED, "default,supl", "");
        check(!restored.active && restored.originalTypes.isEmpty(), "verified restore completes the record");
        System.out.println("PASS: APN identity, first original, empty string versus SQL NULL, uncertain writes/restores, external edit rejection");
    }

    private static void check(boolean passed, String message) {
        if (!passed) throw new AssertionError(message);
    }
}
