package cn.lin.wificalling;

import java.util.List;

/** Run with javac + java; deliberately independent of Android and test libraries. */
public final class WfcLogParserTest {
    public static void main(String[] args) throws Exception {
        tunnelLogWithRelatedLines();
        timeoutAndOtherErrors();
        slotAndApnBoundaries();
        privacyAndDuplicateRecords();
        newestFirstAndLimit();
        retainedLatestErrorIsNotHistory();
        System.out.println("WfcLogParser: 6 tests passed");
    }

    private static void tunnelLogWithRelatedLines() {
        // The selector, tunnel, service and callback can all mention the same failure.
        StringBuilder lines = new StringBuilder();
        for (String at : new String[]{"04-06 08:10:12.003", "04-06 08:20:16.001"}) {
            String prefix = at + "  1200  1300 D ";
            lines.append(prefix).append("EpdgSelector: gateway.example: [/192.0.2.19, /192.0.2.21]\n");
            lines.append(prefix).append("EpdgTunnelManager[1]: Bringing up tunnel for apn: ims ePDG: 192.0.2.19\n");
            lines.append(prefix).append("EpdgTunnelManager[1]: Closing tunnel: error: TYPE: IWLAN_IKE_PROTOCOL_EXCEPTION ERR: 9000\n");
            lines.append(prefix).append("EpdgTunnelManager[1]: Tunnel Closed: TYPE: IWLAN_IKE_PROTOCOL_EXCEPTION ERR: 9000\n");
            lines.append(line(at, "[1]", "IWLAN_IKE_PROTOCOL_EXCEPTION ERR: 9000")).append('\n');
            lines.append(prefix).append("IwlanDataService[1]: Delivering callbackType:1 result:0 rsp:DataCallResponse: { cause=IWLAN_NON_3GPP_ACCESS_TO_EPC_NOT_ALLOWED }\n");
        }
        String raw = lines.toString();
        List<WfcLogParser.Event> events = WfcLogParser.parse(raw);
        equal(2, events.size());
        WfcLogParser.Event latest = events.get(0);
        equal("04-06 08:20:16.001", latest.timestamp);
        equal(1, latest.slotIndex);
        equal(9000, latest.errorCode);
        equal("IWLAN_IKE_PROTOCOL_EXCEPTION", latest.errorType);
        equal("网络不允许 Wi-Fi 接入（非 3GPP）", latest.reason);
        equal(1, latest.occurrenceCount);
        equal("连接日志", latest.source);
        notContains(WfcLogParser.summarize(events), "192.0.2.");
    }

    private static void timeoutAndOtherErrors() {
        WfcLogParser.Event timeout = WfcLogParser.parse(line("10-11 09:34:53.092", "[1]",
                "IKE_INIT_TIMEOUT")).get(0);
        equal(0, timeout.errorCode);
        equal("Wi-Fi 通话连接超时", timeout.reason);
        notContains(timeout.reason, "不允许");
        WfcLogParser.Event other = WfcLogParser.parse(line("10-11 09:34:53.092", "[1]",
                "IWLAN_IKE_PROTOCOL_EXCEPTION ERR: 24")).get(0);
        equal(24, other.errorCode);
        equal("网关返回 IKE 协议错误", other.reason);
        notContains(other.reason, "非 3GPP");
        WfcLogParser.Event io = WfcLogParser.parse(line("10-11 09:34:53.092", "[1]",
                "IWLAN_IKE_INTERNAL_IO_EXCEPTION ERR: 9000")).get(0);
        equal(0, io.errorCode);
        notContains(io.reason, "非 3GPP");
        equal(0, WfcLogParser.parse(line("10-11 09:34:53.092", "[1]", "IWLAN_NO_ERROR")).size());
    }

    private static void slotAndApnBoundaries() {
        String raw = line("10-11 09:34:53.092", "[0]", "IKE_INIT_TIMEOUT") + "\n"
                + line("10-11 09:35:53.092", "[1]", "IWLAN_IKE_PROTOCOL_EXCEPTION ERR: 9000");
        List<WfcLogParser.Event> events = WfcLogParser.parse(raw);
        equal(1, events.get(0).slotIndex);
        equal(0, events.get(1).slotIndex);
        WfcLogParser.Event unknown = WfcLogParser.parse(line("", "", "IKE_INIT_TIMEOUT")).get(0);
        equal(-1, unknown.slotIndex);
        equal("", unknown.timestamp);
        contains(unknown.sanitizedLine, "时间未知");
        contains(unknown.sanitizedLine, "SIM 槽位:未知");
        equal(0, WfcLogParser.parse(raw.replace("APN: ims,", "APN: internet,")).size());
        equal(0, WfcLogParser.parse(raw.replace("APN: ims,", "APN: ims2,")).size());
        equal(0, WfcLogParser.parse("Error: TYPE: IWLAN_IKE_PROTOCOL_EXCEPTION ERR: 9000").size());
        contains(WfcLogParser.summarize(WfcLogParser.parse(null)), "不代表 WLAN 语音已可用");
    }

    private static void privacyAndDuplicateRecords() {
        String raw = line("2026-10-11 09:34:53.092", "[1]", "IWLAN_IKE_PROTOCOL_EXCEPTION ERR: 9000")
                + " NAI=520031234567890@realm.example SSID=MY_WIFI IP=192.168.1.8 2001:db8::1";
        List<WfcLogParser.Event> events = WfcLogParser.parse(raw + "\n" + raw);
        equal(1, events.size());
        equal(2, events.get(0).occurrenceCount);
        String clean = events.get(0).sanitizedLine;
        contains(clean, "2026-10-11 09:34:53.092");
        contains(clean, "IKE 9000");
        for (String secret : new String[] {"520031234567890", "realm.example", "MY_WIFI", "192.168", "2001:db8", "NAI", "SSID"}) {
            notContains(clean, secret);
        }
    }

    private static void newestFirstAndLimit() {
        StringBuilder raw = new StringBuilder();
        for (int i = 59; i >= 0; i--) {
            raw.append(line(String.format(java.util.Locale.ROOT, "2026-10-11 09:%02d:00.000", i),
                    "[1]", "IKE_INIT_TIMEOUT")).append('\n');
        }
        List<WfcLogParser.Event> events = WfcLogParser.parse(raw.toString());
        equal(50, events.size());
        equal("2026-10-11 09:59:00.000", events.get(0).timestamp);
        equal("2026-10-11 09:10:00.000", events.get(49).timestamp);
        raw.append(line("2026-10-11 08:05:00.000", "[0]", "IKE_INIT_TIMEOUT"));
        List<WfcLogParser.Event> other = WfcLogParser.parse(raw.toString(), 0);
        equal(1, other.size());
        equal(0, other.get(0).slotIndex);
    }

    private static void retainedLatestErrorIsNotHistory() {
        String raw = "Last RetryAction: error=TYPE: IWLAN_IKE_PROTOCOL_EXCEPTION ERR: 9000\n"
                + "---- IwlanDataServiceProvider[0] ----\n"
                + "---- ErrorPolicyManager ----\nAPN: ims\n"
                + "Last RetryAction: PolicyDerivedRetryAction[error=TYPE: IWLAN_SIM_NOT_READY_EXCEPTION , errorPolicy={...}]\n"
                + "PolicyDerivedRetryAction[error=TYPE: IWLAN_IKE_PROTOCOL_EXCEPTION ERR: 9000\n"
                + "DATA:, lastErrorTime=160762662, errorCountOfSameCause=5]\n"
                + "ErrorStats\nApn: ims\nTYPE: IWLAN_IKE_PROTOCOL_EXCEPTION ERR: 9000\nDATA: : 5\n"
                + "---- IwlanDataServiceProvider[1] ----\n"
                + "---- ErrorPolicyManager ----\nAPN: internet\n"
                + "Last RetryAction: PolicyDerivedRetryAction[error=TYPE: IKE_INIT_TIMEOUT ]\n"
                + "APN: ims\n"
                + "Last RetryAction: PolicyDerivedRetryAction[error=TYPE: IWLAN_IKE_PROTOCOL_EXCEPTION ERR: 9000\n"
                + "DATA:, errorPolicy={...}, lastErrorTime=161559306, errorCountOfSameCause=8]\n"
                + "ErrorStats\nAPN: ims\n"
                + "Last RetryAction: PolicyDerivedRetryAction[error=TYPE: IKE_DPD_TIMEOUT ]\n";
        List<WfcLogParser.Event> events = WfcLogParser.parseLastErrors(raw);
        equal(2, events.size());
        equal(0, events.get(0).slotIndex);
        equal("IWLAN_SIM_NOT_READY_EXCEPTION", events.get(0).errorType);
        WfcLogParser.Event latest = events.get(1);
        equal(1, latest.slotIndex);
        equal(9000, latest.errorCode);
        equal("", latest.timestamp);
        equal("系统最近错误", latest.source);
        equal(1, latest.occurrenceCount);
        notContains(latest.sanitizedLine, "161559306");
        equal(0, WfcLogParser.parseLastErrors(null).size());
    }

    private static String line(String time, String slot, String error) {
        return time + "  3369  3670 D IwlanDataService" + slot
                + ": Tunnel closed! APN: ims, Error: TYPE: " + error;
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
