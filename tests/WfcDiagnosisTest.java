package cn.lin.wificalling;

import org.json.JSONObject;

/** Run on a JVM with an existing Android-compatible org.json implementation. */
public final class WfcDiagnosisTest {
    public static void main(String[] args) throws Exception {
        unknownIsNotDisabled();
        currentVoiceWinsOverHistoricalErrors();
        disabledSettingsAndRoamingAdvice();
        partialLogsLimitsAndPrivacy();
        filteredReportsExcludeFreeText();
        System.out.println("WfcDiagnosis: 5 tests passed");
    }

    private static void unknownIsNotDisabled() throws Exception {
        JSONObject sim = new JSONObject().put("wfc", new JSONObject().put("enabled", JSONObject.NULL)
                .put("mode", 7).put("readError", new JSONObject().put("iwlanVoiceAvailable", "权限不足")));
        String report = WfcDiagnosis.report(sim, new DiagnosticLogs(), "2026-10-13 12:00:00");
        equal("本次未能确认 WLAN 语音状态。", WfcDiagnosis.summary(sim));
        contains(report, "WLAN 通话用户开关：未知（未能读取）");
        contains(report, "手机侧 WLAN 支持配置：未知（未能读取）");
        contains(report, "普通通话偏好：未知（系统值 7）");
        contains(report, "漫游通话偏好：未知（未能读取）");
        contains(report, "状态读取失败（iwlanVoiceAvailable）：权限不足");
        contains(report, "未知状态不表示已关闭");
        notContains(report, "WLAN 通话用户开关已关闭");
        notContains(report, "WLAN 语音暂不可用");
    }

    private static void currentVoiceWinsOverHistoricalErrors() throws Exception {
        JSONObject sim = sim(true, true, true, true);
        DiagnosticLogs logs = new DiagnosticLogs();
        logs.gateway.addAll(WfcLogParser.parse("2026-10-11 09:34:53.092 IwlanDataService[1]: "
                + "Tunnel closed! APN: ims, Error: TYPE: IWLAN_IKE_PROTOCOL_EXCEPTION ERR: 9000"));
        logs.calls.addAll(CallLogParser.parse("2026-10-11T09:35:00 callReleaseReason=FAILED sip-error-code : 403 "
                + "causeCode : 399 reasonText : Credit limit reached [SLID:1 WFC:true]"));
        equal(1, logs.gateway.size()); equal(1, logs.calls.size());
        String report = WfcDiagnosis.report(sim, logs, "2026-10-13 12:00:00");
        equal("本次读取已确认 WLAN 语音可用。", WfcDiagnosis.summary(sim));
        contains(report, "实际 WLAN 语音能力：可用");
        contains(report, "历史错误说明（不用于判定当前连接）");
        contains(report, "历史 IKE 9000"); contains(report, "历史 SIP 403");
        contains(report, "不能仅据此认定欠费");
        notContains(report, "WLAN 语音暂不可用");
        notContains(report, "当前故障：");
    }

    private static void disabledSettingsAndRoamingAdvice() throws Exception {
        JSONObject sim = sim(false, false, true, false);
        sim.getJSONObject("wfc").put("mode", 0).put("roamingMode", 2).put("roamingEnabled", false);
        sim.getJSONObject("config").put(RootBridge.DEFAULT_ROAMING, false).put(RootBridge.BLOCK_WITHOUT_WWAN, true);
        String report = WfcDiagnosis.report(sim, new DiagnosticLogs(), "2026-10-13 12:00:00");
        contains(report, "WLAN 通话用户开关已关闭");
        contains(report, "手机侧 WLAN 支持配置：关闭");
        contains(report, "普通通话偏好：仅限 WLAN");
        contains(report, "漫游通话偏好：WLAN 优先");
        contains(report, "若正在漫游");
        contains(report, "这些值本身不能证明当前失败由漫游策略造成");
        equal("IMS 已注册，WLAN 语音暂不可用。", WfcDiagnosis.summary(sim(true, true, true, false)));
        JSONObject cellular = sim(true, true, true, false);
        cellular.getJSONObject("wfc").put("technology", 3);
        contains(WfcDiagnosis.summary(cellular), "5G NR");
        cellular.getJSONObject("wfc").put("imsRegistered", false);
        notContains(WfcDiagnosis.summary(cellular), "5G NR");
        contains(WfcDiagnosis.report(cellular, new DiagnosticLogs(), null), "IMS 注册路径  未注册");
        cellular.getJSONObject("wfc").remove("imsRegistered");
        contains(WfcDiagnosis.report(cellular, new DiagnosticLogs(), null), "IMS 注册路径  未知");
    }

    private static void partialLogsLimitsAndPrivacy() throws Exception {
        JSONObject sim = sim(true, true, true, false).put("displayName", "+447700900123");
        DiagnosticLogs logs = new DiagnosticLogs();
        logs.readError = "拒呼记录读取失败：NAI=520031234567890@realm.example 192.168.1.8";
        StringBuilder raw = new StringBuilder();
        for (int minute = 0; minute < 7; minute++) {
            raw.append("2026-10-13 09:0").append(minute).append(":00.000 IwlanDataService[1]: "
                    + "Tunnel closed! APN: ims, Error: TYPE: IKE_INIT_TIMEOUT\n");
        }
        logs.gateway.addAll(WfcLogParser.parse(raw.toString()));
        logs.latestGateway.addAll(WfcLogParser.parseLastErrors("---- IwlanDataServiceProvider[1] ----\n"
                + "---- ErrorPolicyManager ----\nAPN: ims\n"
                + "Last RetryAction: PolicyDerivedRetryAction[error=TYPE: IKE_INIT_TIMEOUT ]\n"));
        equal(7, logs.gateway.size()); equal(1, logs.latestGateway.size());
        String report = WfcDiagnosis.report(sim, logs, "2026-10-13 12:00:00");
        contains(report, "拒呼记录读取失败");
        contains(report, "09:06:00.000"); contains(report, "09:02:00.000");
        notContains(report, "09:01:00.000"); notContains(report, "09:00:00.000");
        contains(report, "时间未知"); contains(report, "系统最近错误");
        contains(report, "逻辑卡槽：2");
        contains(report, "2026-10-13 12:00:00");
        notContains(report, "447700900123"); notContains(report, "520031234567890");
        notContains(report, "realm.example"); notContains(report, "192.168.1.8");
    }

    private static void filteredReportsExcludeFreeText() throws Exception {
        JSONObject sim = sim(true, true, true, false).put("displayName", "Family line")
                .put("operatorNumeric", "00101").put("subId", 7);
        sim.getJSONObject("wfc").put("readError", new JSONObject().put("enabled", "secret debug note"));
        DiagnosticLogs logs = new DiagnosticLogs();
        logs.calls.addAll(CallLogParser.parse("2026-10-11 12:00:00 callReleaseReason=PRIVATE_ENTRY "
                + "sip-error-code : 403 reasonText : TenantShortName ] [SLID:1 WFC:true]"));
        logs.gateway.addAll(WfcLogParser.parse("2026-10-11 12:03:00 IwlanDataService: "
                + "Tunnel closed! APN: ims, Error: TYPE: IKE_INIT_TIMEOUT"));
        logs.readError = "网关最近错误读取失败 · private service note";
        DiagnosticLogs roundTrip = DiagnosticLogs.fromJson(logs.toJson());
        DiagnosticSession session = new DiagnosticSession(sim, roundTrip, "2026-10-11 12:05:00");
        equal(2, session.filtered().size());
        equal(1, session.getAmbiguous());
        session.setIncludeUnknown(false);
        equal(1, session.filtered().size());
        session.setQuery("sip TenantShortName");
        equal(1, session.filtered().size());
        String export = session.logReport(session.filtered());
        contains(export, "SIP 403");
        notContains(export, "超时");
        for (String privateText : new String[]{"Family line", "secret debug", "PRIVATE_ENTRY", "TenantShortName", "private service note"}) {
            notContains(export, privateText);
            notContains(session.getReport(), privateText);
        }
        session.setSource(LogSource.CONNECTION);
        equal(0, session.filtered().size());
    }

    private static JSONObject sim(boolean enabled, boolean support, boolean ims, boolean voice) throws Exception {
        return new JSONObject().put("displayName", "测试 SIM").put("slot", 1)
                .put("wfc", new JSONObject().put("enabled", enabled).put("imsRegistered", ims)
                        .put("iwlanVoiceAvailable", voice))
                .put("config", new JSONObject().put(RootBridge.WFC_AVAILABLE, support));
    }

    private static void equal(Object expected, Object actual) {
        if (!expected.equals(actual)) throw new AssertionError("Expected " + expected + ", got " + actual);
    }
    private static void contains(String value, String expected) {
        if (!value.contains(expected)) throw new AssertionError("Missing " + expected + " in " + value);
    }
    private static void notContains(String value, String unexpected) {
        if (value.contains(unexpected)) throw new AssertionError("Unexpected " + unexpected + " in " + value);
    }
}
