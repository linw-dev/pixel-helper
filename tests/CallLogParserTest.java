package cn.lin.wificalling;

import java.util.List;

/** Run with javac + java; deliberately independent of Android and test libraries. */
public final class CallLogParserTest {
    public static void main(String[] args) {
        creditLimitAndCallbackDuplicate();
        busyAndNewestFirst();
        noFailureIsNotSuccess();
        privacy();
        duplicateRecordsAreNotCalls();
        fallbackDoesNotInventCreditOrWifi();
        historyBoundaryAndLimit();
        System.out.println("CallLogParser: 7 tests passed");
    }

    private static void creditLimitAndCallbackDuplicate() {
        String raw = "ImsCall History:\n" + release("2026-09-18T14:11:04.397888", 403,
                "Credit limit reached", "true") + "\n"
                + "2026-09-18T14:11:04.414597 - 3632 [IMPL] Listening callSessionStartFailed with reason[ImsReasonInfo :: {332 : CODE_SIP_FORBIDDEN, 79, ERROR_CODE_SIP_FORBIDDEN}] [SLID:0 CID:0 CURI:*** WFC:true]\n"
                + " at old.callReleaseReason=FAILED sip-error-code : 500\n";
        List<CallLogParser.Event> events = CallLogParser.parse(raw);
        equal(1, events.size());
        CallLogParser.Event event = events.get(0);
        equal(403, event.sipCode);
        equal(0, event.slotIndex);
        equal(399, event.warningCode);
        equal("Credit limit reached", event.reason);
        equal(Boolean.TRUE, event.wifiCalling);
        equal("TERMINATED_SERVICE_NOT_IMPLEMENTED", event.releaseReason);
        equal("2026-09-18T14:11:04.397888", event.timestamp);
        equal(1, event.occurrenceCount);
        contains(CallLogParser.summarize(events), "不能认定欠费");
        notContains(event.sanitizedLine, "CURI");
        notContains(event.sanitizedLine, "number=888");
    }

    private static void busyAndNewestFirst() {
        String raw = release("2026-09-18T15:01:00.000", 486, "Busy Here", "false") + "\n"
                + release("2026-09-18T14:11:04.397", 403, "Credit limit reached", "true");
        List<CallLogParser.Event> events = CallLogParser.parse(raw);
        equal(2, events.size());
        equal(486, events.get(0).sipCode);
        equal("Busy Here", events.get(0).reason);
        equal(Boolean.FALSE, events.get(0).wifiCalling);
        notContains(CallLogParser.summarize(events), "网络返回额度限制");
    }

    private static void noFailureIsNotSuccess() {
        equal(0, CallLogParser.parse(release("2026-09-18T14:11:04", 200, "OK", "true")).size());
        equal(0, CallLogParser.parse("IMS registered: true, WFC:true; ERROR in unrelated registration").size());
        contains(CallLogParser.summarize(CallLogParser.parse(null)), "不等于通话成功");
    }

    private static void privacy() {
        String secret = "2026-09-18T14:11:04.397888 sip-error-code : 403 causeCode : 399 WFC:true "
                + "number=888 CURI:sip:+447700900123@ims.example.test IMSI=234150123456789 "
                + "ICCID=8944101234567890123 NAI=012345678901234@realm.example "
                + "tel:+447700900123 alice@example.test 192.168.1.8:4500 2001:db8::1 "
                + "020 7946 0958 +44 (7700) 900123";
        String clean = CallLogParser.sanitize(secret);
        for (String value : new String[] {"number=888", "447700900123", "234150123456789", "8944101234567890123", "realm.example", "alice@", "192.168", "2001:db8", "7946", "7700"}) {
            notContains(clean, value);
        }
        contains(clean, "2026-09-18T14:11:04.397888");
        contains(clean, "403");
        contains(clean, "399");
        contains(clean, "WFC:true");
        String sensitive = CallLogParser.sanitize("SSID=\"Blue Office\" APN=work.example BSSID=52:54:00:12:34:56 "
                + "alice@example.test +1 (202) 555-0112 tel:456 userName=demoKey password=x42");
        for (String part : new String[]{"Blue", "Office", "work.example", "52:54", "alice", "555", "0112", "456", "demoKey", "x42"})
            notContains(sensitive, part);
        String structured = CallLogParser.sanitize("2026-09-18T14:11:04 SIP 403 "
                + "{\"ssid\":\"Demo \\\"Lab\\\" 2026-01-02T03:04:05 North\",\"subId\":27,"
                + "\"displayName\":\"Work SIM\",\"secret\":\"test-only\",\"token\":\"fake-token\"}");
        for (String part : new String[]{"Demo", "Lab", "2026-01-02", "North", "27", "Work SIM", "test-only", "fake-token"})
            notContains(structured, part);
        contains(structured, "2026-09-18T14:11:04 SIP 403");
        CallLogParser.Event event = CallLogParser.parse(release("2026-09-18T14:11:04", 403,
                "Rejected number=888 sip:+447700900123@ims.example.test", "true")).get(0);
        notContains(event.reason, "888");
        notContains(event.sanitizedLine, "447700900123");
    }

    private static void duplicateRecordsAreNotCalls() {
        String line = release("2026-09-18T14:11:04.397888", 403, "Credit limit reached", "true");
        List<CallLogParser.Event> events = CallLogParser.parse(line + "\n" + line + "\n" + line);
        equal(1, events.size());
        equal(3, events.get(0).occurrenceCount);
        contains(events.get(0).sanitizedLine, "相同日志记录 ×3");
        contains(CallLogParser.summarize(events), "不等于拨打次数");
    }

    private static void fallbackDoesNotInventCreditOrWifi() {
        String line = "2026-09-18T14:11:04.414597 [IMPL] Listening callSessionStartFailed "
                + "reason[ImsReasonInfo :: {332 : CODE_SIP_FORBIDDEN, 79, ERROR_CODE_SIP_FORBIDDEN}]";
        List<CallLogParser.Event> events = CallLogParser.parse(line);
        equal(1, events.size());
        equal(403, events.get(0).sipCode);
        equal(null, events.get(0).wifiCalling);
        equal(-1, events.get(0).slotIndex);
        notContains(events.get(0).reason, "Credit");
        contains(events.get(0).reason, "具体原因未提供");
        equal(0, CallLogParser.parse("random CODE_SIP_FORBIDDEN from stale stack").size());
        equal(0, CallLogParser.parse("callSessionStartFailed ImsReasonInfo {332,79}").size());
    }

    private static void historyBoundaryAndLimit() {
        String raw = release("2026-09-18T18:11:04", 500, "old outside history", "true")
                + "\nImsCall History:\n" + release("2026-09-18T14:11:04", 403, "Credit limit reached", "true")
                + "\nImsRegistration History:\n" + release("2026-09-18T19:11:04", 503, "not a call history", "true");
        equal(1, CallLogParser.parse(raw).size());
        equal(403, CallLogParser.parse(raw).get(0).sipCode);
        String otherSlot = "\nImsCall History:\n"
                + release("2026-09-18T15:11:04", 486, "Busy Here", "true").replace("SLID:0", "SLID:1");
        List<CallLogParser.Event> bothSlots = CallLogParser.parse(raw + otherSlot);
        equal(2, bothSlots.size());
        equal(1, bothSlots.get(0).slotIndex);
        equal(0, bothSlots.get(1).slotIndex);
        StringBuilder many = new StringBuilder();
        for (int i = 0; i < 60; i++) {
            many.append(release(String.format(java.util.Locale.ROOT, "2026-09-18T14:%02d:04", i), 486, "Busy Here", "true")).append('\n');
        }
        List<CallLogParser.Event> events = CallLogParser.parse(many.toString());
        equal(50, events.size());
        equal("2026-09-18T14:59:04", events.get(0).timestamp);
        List<CallLogParser.Event> quiet = CallLogParser.parse(
                many.toString().replace("SLID:0", "SLID:1") + release("2026-09-18T13:00:00", 503, "Retry", "true"), 0);
        equal(1, quiet.size());
        equal(503, quiet.get(0).sipCode);
    }

    private static String release(String time, int code, String reason, String wfc) {
        return time + " - 3609 [CALL] listening callSessionTerminated : "
                + "callReleaseReason=TERMINATED_SERVICE_NOT_IMPLEMENTED, emergencyUrn=, ecbm=0, "
                + "reasonHeaderInfo=end-cause : 79 sip-error-code : " + code
                + " [protocolLen : 7 protocol : WARNING causeCode : 399 reasonTextLen : " + reason.length()
                + " reasonText : " + reason + "] [SLID:0 CID:0 CURI:*** MLT:false "
                + "ICP:{ serviceType=1, callType=2 }CST:NEGOTIATING HRS:IDLE IC:false ECC:NONE WFC:"
                + wfc + " VCC:false OIR:2] (ImsCall$Listener%callSessionTerminated:2810)";
    }

    private static void equal(Object expected, Object actual) {
        if (expected == null ? actual != null : !expected.equals(actual)) {
            throw new AssertionError("Expected " + expected + ", got " + actual);
        }
    }

    private static void contains(String text, String expected) {
        if (!text.contains(expected)) throw new AssertionError("Missing: " + expected + " in " + text);
    }

    private static void notContains(String text, String forbidden) {
        if (text.contains(forbidden)) throw new AssertionError("Unexpected: " + forbidden + " in " + text);
    }
}
