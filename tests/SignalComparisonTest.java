package cn.lin.wificalling;

import org.json.JSONArray;
import org.json.JSONObject;

/** Freshness, main-serving scope, bounded collection and same-SIM comparisons. */
public final class SignalComparisonTest {
    public static void main(String[] args) throws Exception {
        primaryFreshnessAndCacheFiltering();
        perRatMetricsAndFrequencyChanges();
        baselineAndSimIsolation();
        timeAndSampleLimits();
        timelineBreaksAndExpiry();
        channelFilterAndCsv();
        sameChannelPci();
        System.out.println("SignalComparison: 7 tests passed");
    }

    private static void primaryFreshnessAndCacheFiltering() throws Exception {
        SignalComparison series = new SignalComparison();
        series.start(5, 10000);
        JSONObject primary = cell("LTE", "primary", 11000, 499, -100, -12, 8);
        equal(false, series.add(snapshot(7, primary), 11000));
        equal(false, series.add(snapshot(5, cell("LTE", "primary", 9000, 499, -100, -12, 8)), 11000));
        equal(false, series.add(snapshot(5, cell("LTE", "primary", 11000, 499, -100, -12, 8)), 16001));
        equal(false, series.add(snapshot(5, cell("LTE", "primary", 18000, 499, -100, -12, 8)), 17000));
        equal(false, series.add(snapshot(5, cell("LTE", "primary", 17000, 499, -100, -12, 8)
                .put("timestampMs", JSONObject.NULL)), 17000));
        JSONObject noSource = cell("LTE", "primary", 17000, 499, -100, -12, 8);
        noSource.remove("source");
        equal(false, series.add(snapshot(5, noSource), 17000));
        equal(true, series.add(snapshot(5,
                cell("LTE", "primary", 17000, 499, -100, -12, 8),
                cell("LTE", "secondary", 17000, 1450, -60, -4, 25),
                cell("NR", "none", 17000, 640000, -50, -3, 30),
                cell("NR", "unknown", 17000, 630000, -55, -3, 25).put("registered", true)), 17000));
        // Same CellInfo timestamp is cached even if a later callback repeats different fields.
        equal(false, series.add(snapshot(5, cell("LTE", "primary", 17000, 499, -90, -10, 10)), 18000));
        equal(false, series.add(snapshot(5, cell("LTE", "primary", 17500, 499, -90, -10, 10),
                cell("LTE", "primary", 17500, 1450, -80, -10, 10)), 18000));
        String report = series.report();
        contains(report, "有效观测：1 条");
        contains(report, "LTE 主服务：1 条观测");
        contains(report, "NR 主服务：0 条观测");
        contains(report, "RSRP：-100 ～ -100；均值 -100.0 dBm");
        notContains(report, "1450"); notContains(report, "640000");
    }

    private static void perRatMetricsAndFrequencyChanges() throws Exception {
        SignalComparison series = new SignalComparison();
        series.start(5, 10000);
        series.add(snapshot(5, cell("LTE", "primary", 11000, 499, -100, -12, 8),
                cell("NR", "primary", 11000, 640000, -80, -8, 15)), 11000);
        series.add(snapshot(5, cell("LTE", "primary", 12000, 1450, -90, -10, 12),
                cell("NR", "primary", 12000, 640000, -70, -6, 17)), 12000);
        series.add(snapshot(5, cell("LTE", "primary", 13000, null, null, null, null)), 13000);
        series.add(snapshot(5, cell("LTE", "primary", 14000, 499, null, null, null)), 14000);
        series.stop(14500);
        String report = series.report();
        contains(report, "采集时长：4.5 秒");
        contains(report, "有效观测：6 条");
        contains(report, "499 × 2，1450 × 1（另有 1 条频点未知）");
        contains(report, "观测到主频点变化：1 次");
        contains(report, "RSRP：-100 ～ -90；均值 -95.0 dBm（2 条有效值）");
        contains(report, "RSRQ：-12 ～ -10；均值 -11.0 dB");
        contains(report, "SINR：8 ～ 12；均值 10.0 dB");
        contains(report, "RSRP：-80 ～ -70；均值 -75.0 dBm");
        contains(report, "观测到主频点变化：0 次");
        contains(report, "+3.0s LTE 频点 未知 | RSRP 未知");
        contains(report, "强度和质量不代表网速");
        contains(report, "CA 辅载波与邻区不纳入统计");
    }

    private static void baselineAndSimIsolation() throws Exception {
        SignalComparison series = new SignalComparison();
        series.start(5, 10000);
        series.add(snapshot(5, cell("LTE", "primary", 11000, 499, -100, -12, 8)), 11000);
        series.add(snapshot(5, cell("LTE", "primary", 12000, 499, -90, -10, 12)), 12000);
        series.saveBaseline();
        equal(true, series.hasBaseline()); equal(false, series.recording());
        contains(series.report(), "本次已保存为基准");
        series.start(5, 20000);
        equal(true, series.hasBaseline()); equal(false, series.hasSamples());
        series.add(snapshot(5, cell("LTE", "primary", 21000, 1450, -85, -9, 14)), 21000);
        String report = series.report();
        contains(report, "LTE：RSRP 均值变化 +10.0 dB；RSRQ 均值变化 +2.0 dB；SINR 均值变化 +4.0 dB");
        contains(report, "NR：RSRP 均值变化 未知");
        series.start(7, 30000);
        equal(7, series.subId()); equal(false, series.hasBaseline());
        equal(false, series.add(snapshot(5, cell("LTE", "primary", 31000, 499, -50, -5, 25)), 31000));
        series.clear();
        equal(false, series.recording()); equal(false, series.hasSamples());
        equal(false, series.hasBaseline()); equal(-1, series.subId());
    }

    private static void channelFilterAndCsv() throws Exception {
        SignalComparison data = new SignalComparison();
        data.start(5, 10000);
        data.add(snapshot(5, cell("LTE", "primary", 11020, 1300, -99, -13, null)), 11100);
        data.add(snapshot(5, cell("LTE", "primary", 12000, 6300, -90, -12, 8)), 12000);
        data.saveBaseline();
        notContains(data.csv(null), "baseline,"); // do not duplicate a newly saved baseline
        data.start(5, 20000);
        JSONObject privateCell = cell("LTE", "primary", 21500, 1300, -95, null, 12)
            .put("pci", 557).put("label", "PRIVATE_EXAMPLE");
        data.add(snapshot(5, privateCell), 21530);
        data.add(snapshot(5, cell("NR", "primary", 22000, 640000, -81, -10, 17)), 22000);
        data.stop(23000);
        SignalComparison.Channel channel = new SignalComparison.Channel("LTE", 1300);
        equal(1, data.scopes().get(1).getPrevious());
        equal(0, data.scopes().get(2).getPrevious());
        contains(data.report(channel), "RSRP 均值变化 +4.0 dB");
        notContains(data.report(channel), "6300");
        String csv = data.csv(channel);
        equal(3, csv.split("\\r\\n").length);
        contains(csv, "baseline,LTE,1020,1300,-99,-13,\r\n");
        contains(csv, "current,LTE,1500,1300,-95,,12\r\n");
        notContains(csv, "PRIVATE_EXAMPLE");
        notContains(csv, "557");
        notContains(csv, "640000");
        notContains(csv, "6300");
        equal(1, data.csv(new SignalComparison.Channel("NR", 1300)).split("\\r\\n").length);
    }

    private static void sameChannelPci() throws Exception {
        SignalComparison data = new SignalComparison();
        data.start(5, 10000);
        data.add(snapshot(5, cell("LTE", "primary", 11000, 1300, -87, -9, 17).put("pci", 433)), 11000);
        data.add(snapshot(5, cell("LTE", "primary", 12000, 1300, -112, -15, 1).put("pci", 201)), 12000);
        data.add(snapshot(5, cell("LTE", "primary", 13000, 6300, -103, -12, 7).put("pci", 433)), 13000);
        data.saveBaseline();
        data.start(5, 20000);
        JSONObject match = snapshot(5, cell("LTE", "primary", 21000, 1300, -92, -12, 13).put("pci", 433));
        data.add(match, 21000);
        data.add(match, 22000);
        data.add(snapshot(5), 23000);
        data.add(snapshot(5, cell("LTE", "primary", 24000, 1300, -70, -5, 24)), 24000);
        data.stop(25000);
        contains(data.getReadSummary(), "读取 4 次，2 次有新测量，1 次重复缓存，1 次无可用主服务测量");
        equal(0, data.scopes().get(2).getCurrent()); // the old frequency remains reviewable
        java.util.List<SignalComparison.Scope> pci = data.pciScopes(new SignalComparison.Channel("LTE", 1300));
        equal(2, pci.get(0).getCurrent()); // includes the report without a PCI
        equal(1, pci.get(1).getCurrent());
        equal(1, pci.get(1).getPrevious());
        SignalComparison.Channel shared = pci.get(1).getChannel();
        equal(Integer.valueOf(433), shared.getPci());
        contains(data.report(shared), "RSRP 均值变化 -5.0 dB");
        notContains(data.report(shared), "433");
        notContains(data.report(shared), "观测到主频点变化");
        String csv = data.csv(shared);
        equal(3, csv.split("\\r\\n").length);
        notContains(csv, "433");
        notContains(csv, "-70");
        notContains(csv, "-112");
    }

    private static void timeAndSampleLimits() throws Exception {
        SignalComparison series = new SignalComparison();
        series.start(5, 10000);
        equal(true, series.add(snapshot(5, cell("LTE", "primary", 69999, 499, -100, -12, 8)), 69999));
        equal(false, series.add(snapshot(5, cell("LTE", "primary", 70000, 499, -100, -12, 8)), 70000));
        equal(false, series.recording());
        contains(series.report(), "采集时长：60.0 秒");
        series.start(5, 75000, 15);
        equal(5000L, series.remainingMs(85000));
        equal(true, series.add(snapshot(5, cell("LTE", "primary", 89950, 499, -105, -15, 4)), 89990));
        equal(false, series.add(snapshot(5, cell("LTE", "primary", 90000, 499, -96, -11, 9)), 90000));
        equal(15, series.getDurationSeconds());
        equal(false, series.recording());
        contains(series.report(), "本次上限 15 秒");

        series.start(5, 100000);
        for (int i = 1; i <= 60; i++) {
            long now = 100000 + i * 500;
            equal(true, series.add(snapshot(5, cell("LTE", "primary", now, 499, -100, -12, 8),
                    cell("NR", "primary", now, 640000, -85, -9, 12)), now));
        }
        equal(false, series.recording());
        contains(series.report(), "有效观测：120 条");
        equal(false, series.add(snapshot(5, cell("LTE", "primary", 131000, 499, -70, -4, 25)), 131000));
        notContains(series.report(), "-70");
    }

    private static void timelineBreaksAndExpiry() throws Exception {
        SignalTimeline timeline = new SignalTimeline();
        SignalTimeline.Track track = timeline.getTracks().get(0);
        JSONObject first = cell("LTE", "primary", 10000, 900, -98, null, null);
        timeline.add(snapshot(5, first), 10000, 1000);
        timeline.add(snapshot(5, first), 11000, 1000);
        equal(1, track.getPoints().size());
        equal(true, track.getCached());
        timeline.add(snapshot(5, cell("LTE", "primary", 12000, 900, -99, null, null)), 12000, 1000);
        equal(false, track.getPoints().get(1).getJoined()); // a repeated cache response is a gap
        timeline.add(snapshot(5, cell("LTE", "primary", 13000, 900, -99, null, null)), 13000, 1000);
        equal(true, track.getPoints().get(2).getJoined());
        timeline.add(snapshot(5, cell("LTE", "primary", 14000, 1300, -90, null, null)), 14000, 1000);
        equal(false, track.getPoints().get(3).getJoined());
        equal(true, track.getPoints().get(3).getChanged());
        timeline.split();
        timeline.add(snapshot(5, cell("LTE", "primary", 15000, 1300, -89, null, null)), 15000, 1000);
        equal(false, track.getPoints().get(4).getJoined());
        timeline.add(snapshot(5, cell("LTE", "primary", 78000, 1300, -89, null, null)), 78000, 1000);
        equal(1, track.getPoints().size());
        timeline.add(snapshot(5, cell("LTE", "primary", 79100, 1300, -85, null, null)), 79000, 1000);
        equal(true, track.getCurrent() == null);
        equal(1, track.getPoints().size());
        timeline.add(snapshot(7, cell("NR", "primary", 79000, 636660, -87, null, null)), 79000, 1000);
        equal(0, track.getPoints().size()); // no lingering LTE trace from another SIM
        equal(1, timeline.getTracks().get(1).getPoints().size());
    }

    private static JSONObject cell(String rat, String connection, long timestamp, Integer channel,
            Integer rsrp, Integer rsrq, Integer sinr) throws Exception {
        return new JSONObject().put("rat", rat).put("source", "cellInfo").put("connectionStatus", connection)
                .put("timestampMs", timestamp).put("channel", channel == null ? JSONObject.NULL : channel)
                .put("rsrp", rsrp == null ? JSONObject.NULL : rsrp)
                .put("rsrq", rsrq == null ? JSONObject.NULL : rsrq)
                .put("sinr", sinr == null ? JSONObject.NULL : sinr);
    }

    private static JSONObject snapshot(int sub, JSONObject... cells) throws Exception {
        JSONArray entries = new JSONArray();
        for (JSONObject cell : cells) entries.put(cell);
        return new JSONObject().put("subId", sub).put("cells", entries);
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
