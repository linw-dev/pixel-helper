package cn.lin.wificalling;

import java.io.File;
import java.nio.file.Files;
import java.util.HashMap;
import org.json.JSONArray;
import org.json.JSONObject;

public final class WatchLogTest {
    private static WatchPoint point(long offset, boolean ims, boolean voice, int cell, String band) throws Exception {
        JSONObject data = new JSONObject().put("ms", offset).put("imsRegistered", ims)
            .put("iwlanVoiceAvailable", voice).put("crossVoice", !voice)
            .put("x", 2).put("y", -3).put("carriers",2).put("combination","B3 + n78");
        data.put("radio", new JSONArray().put(new JSONObject().put("rat","LTE").put("band",band)
            .put("cell", cell).put("rsrp",-100)));
        return new WatchPoint(data);
    }
    public static void main(String[] args) throws Exception {
        WatchLog log = new WatchLog(new WatchConfig(1700000000000L,1,5,5,true,true));
        log.add(point(0,true,true,1,"B3"));
        log.add(point(5000,true,false,2,"B8"));
        log.add(point(15000,false,false,2,"B8"));
        log.add(point(65000,true,true,3,"B1"));
        if (log.locate(19000).getGap().getFirst()!=15000 || log.locate(60000).getGap().getLast()!=65000 ||
            log.locate(15000).getGap()!=null || log.locate(65000).getGap()!=null || log.locate(5000).getIndex()!=1)
            throw new AssertionError("The missing interval must not be shown as either endpoint");
        WatchEvent gap = log.getEvents().get(log.getEvents().size()-1);
        WatchEvent change = log.getEvents().get(0);
        if (!change.getKinds().contains(WatchChange.CALL) || !change.getKinds().contains(WatchChange.CELL) ||
            !gap.getKinds().equals(java.util.Collections.singleton(WatchChange.GAP)))
            throw new AssertionError("Simultaneous changes share a timestamp, while gaps never infer a handover");
        if (log.locate(4999).getIndex()!=0 || gap.getAt()!=15000 || log.locate(gap.getTarget()).getGap()==null)
            throw new AssertionError("Replay and event navigation must match the displayed intervals");
        if (log.getWifi().getPositive()!=5000 || log.getCross().getPositive()!=10000 ||
            log.getIms().getKnown()!=15000 || log.getUnknownGap()!=50000) throw new AssertionError("Gap inflated availability");
        if (log.getIms().getLongestUnavailable()!=0 || log.getWifi().getLongestUnavailable()!=10000 ||
            log.getWifi().getLongestStart()!=5000) throw new AssertionError("An unregistered reading before a gap has no duration");
        if (log.getHandovers()!=1 || log.getBands().get("B3")!=5000 || log.getBands().get("B8")!=10000 ||
            log.getMultiple().getPositive()!=15000) throw new AssertionError("Incorrect radio durations");
        if (log.heat("LTE").size()!=1 || !log.heat("NR").isEmpty()) throw new AssertionError("Radio mixup");
        if (log.csv().contains(",-3,") || log.csv().contains("latitude")) throw new AssertionError("Grid leaked to export");
        String stats = log.feedbackStats();
        if (!stats.contains("33.3%") || !stats.contains("50 秒") || stats.contains("SIM 2") ||
            stats.contains("B3") || stats.contains("小区") || stats.matches("(?s).*\\d{2}:\\d{2}:\\d{2}.*"))
            throw new AssertionError("Feedback must only contain aggregate measurements");
        JSONArray cells = new JSONArray("[{rat:'NR',source:'cellInfo',connectionStatus:'primary',timestampMs:9000,"
            + "alias:2,pci:234,rsrp:-97,bands:[78]}]");
        HashMap<String,Long> timestamps = new HashMap<>();
        JSONArray first = WatchBridge.INSTANCE.primary(cells,10000,timestamps);
        if (first.length()!=1 || first.toString().contains("pci") ||
            WatchBridge.INSTANCE.primary(cells,11000,timestamps).length()!=0) throw new AssertionError("Cached or identifying measurement");
        interruptedRuns();
        inconsistentBand();
        defaultNetworks();
        networkOnly();
        changesBetweenReadings();
        reviewIntervals();
        archiveRotation();
        localMarks();
        fiveMinuteWindows();
        findTime();
        validationMix();
        wifiVoiceReturns();
        missingTimeComparison();
        System.out.println("WatchLog: time weighting, gaps, cross SIM, handovers, map isolation and privacy passed");
    }

    private static void missingTimeComparison() throws Exception {
        // 9 measured minutes out of 10. All observed readings are up.
        WatchRate partial = new WatchRate(540000,540000,600000);
        WatchRate baseline = new WatchRate(570000,600000,600000);
        WatchRate lower = new WatchRate(480000,600000,600000);
        WatchRate unknown = new WatchRate(0,0,600000);
        if (!"90.0%–100.0%".equals(partial.getRangeLabel()) || baseline.getRangeLabel()!=null ||
            Math.abs(partial.changeFrom(baseline)-5.0)>0.0001 || !partial.overlaps(baseline) ||
            partial.overlaps(lower) || unknown.changeFrom(partial)!=null || partial.changeFrom(unknown)!=null)
            throw new AssertionError("Known-time gains need context when unobserved time could reverse the result");
        // 1/3 and 2/3 bracketed outwards at one decimal place.
        if (!"33.3%–66.7%".equals(new WatchRate(5000,10000,15000).getRangeLabel()))
            throw new AssertionError("Rounding cannot narrow the possible range");
    }

    private static void networkOnly() throws Exception {
        WatchConfig config = new WatchConfig(1700000000000L, WatchConfig.NETWORK_ONLY, 5,5,false,false);
        // On Android a reading scheduled for 295 s arrived at 295.335 s. Keep the 300 s end.
        if (config.nextDelay(5006L)!=4994L || config.nextDelay(21150L)!=3850L || config.nextDelay(295335L)!=4665L)
            throw new AssertionError("Late sampling must not shift the next tick or replay missed ticks");
        WatchLog log = new WatchLog(WatchConfig.Companion.parse(config.json()));
        Object[][] samples = {
            {0,"无默认网络","OFFLINE"}, {5,"Wi-Fi","PORTAL"}, {10,"Wi-Fi","VALID"},
            {20,"未知","PENDING"}, {25,"VPN","WAITING"}, {30,"VPN","VALID"}, {50,"VPN","VALID"}
        };
        for (Object[] row : samples) log.add(new WatchPoint(new JSONObject().put("ms",1000L*(int)row[0])
            .put("network",row[1]).put("validation",row[2])));
        // Exclude a 5s handoff with missing capabilities and a 20s sampling gap.
        if (!log.getConfig().getNetworkOnly() || log.getConnected().getKnown()!=25000 ||
            log.getConnected().getPositive()!=20000 || log.getValidated().getPositive()!=10000 ||
            log.getValidated().getLongestUnavailable()!=10000 ||
            log.getNetworks().get("Wi-Fi").getValidated().getKnown()!=15000 ||
            log.getNetworks().get("Wi-Fi").getUnvalidated().get(Connection.PORTAL)!=5000 ||
            !log.getEvents().get(1).getKinds().contains(WatchChange.VALIDATION))
            throw new AssertionError("A default route and Android validation are separate signals");
        NetworkOverview overview = new NetworkOverview(log);
        if (overview.getPeriods()!=2 || overview.getLongest()!=10000 || overview.getReviewCount()!=null)
            throw new AssertionError("The two scheduled periods last 10 s and 5 s. A disabled log has no review count");
        WifiTransitions transitions = log.getReturns();
        if (transitions.getTotal()!=1 || transitions.getDelayed()!=1 ||
            transitions.getLongestStart()!=5000 || transitions.getLongest()!=5000)
            throw new AssertionError("Measure from Wi-Fi joining at 5 s to first validation at 10 s");
        if (!log.csv().startsWith("elapsed_ms,network,validation\n0,无默认网络,OFFLINE\n5000,Wi-Fi,PORTAL\n") ||
            log.report().contains("IMS") || log.feedbackStats().contains("WLAN") || !log.feedbackStats().contains("40.0%"))
            throw new AssertionError("A network-only session must not report telephony measurements");
        WatchLog english = new WatchLog(config, WatchText.EN);
        for (WatchPoint point : log.getPoints()) english.add(point);
        // Pending validation at 20 s isn't a missed reading. Only 30 to 50 s exceeds 2.5 intervals.
        String timing = english.samplingSummary();
        if (english.getGapCount()!=1 || english.getLongestInterval()!=20000 || !english.getEndsEarly() ||
            !timing.contains("Full run target 61") || !timing.contains("20.000 s") ||
            timing.contains("VPN") || timing.contains("Wi-Fi") ||
            timing.contains("1700000000") || timing.contains("40.0%"))
            throw new AssertionError("Device feedback needs timing without network or clock data");
        if (!log.csv().equals(english.csv()) || !english.report().contains("Sign-in needed → Validated") ||
            !english.feedbackStats().contains("40.0%") || english.feedbackStats().contains("VPN"))
            throw new AssertionError("Translate display and report labels, keep stable CSV values and aggregate-only feedback");
    }

    private static void changesBetweenReadings() throws Exception {
        JSONObject header = new JSONObject("{at:0,slot:-1,interval:60,minutes:5,radio:false,grid:false}");
        WatchConfig old = WatchConfig.Companion.parse(header);
        if (old.getChanges() || old.getRecordedWith()!=null) throw new AssertionError("Old sessions have no change log or version");
        WatchConfig config = WatchConfig.Companion.parse(header.put("changes",true).put("recordedWith","4.5.0"));
        WatchLog log = new WatchLog(config, WatchText.EN), scheduled = new WatchLog(old, WatchText.EN);
        JSONObject row = new JSONObject("{network:'Wi-Fi',validation:'VALID'}");
        for (int ms : new int[]{0,60000,240005}) {
            log.readRecord(row.put("ms",ms));
            scheduled.readRecord(row);
        }
        NetworkUpdates input = new NetworkUpdates(log.getPoints().get(0));
        if (input.receive(20,"Wi-Fi",Connection.VALID)!=null) throw new AssertionError("Initial capabilities repeated the first reading");
        log.readRecord(input.receive(15000,"无默认网络",Connection.OFFLINE).json());
        if (input.receive(16000,"无默认网络",Connection.OFFLINE)!=null) throw new AssertionError("Duplicate state");
        log.readRecord(input.receive(50000,"Wi-Fi",Connection.VALID).json());
        // A change during the 180-second gap and one after the final timed reading do not fill either interval.
        log.readRecord(input.receive(165000,"Wi-Fi",Connection.PORTAL).json());
        log.readRecord(input.receive(265000,"移动网络",Connection.VALID).json());
        java.util.List<ChangeWindow> windows = WatchChangesKt.changeWindows(log);
        if (windows.size()!=3 || !windows.get(0).getBetweenValidations() || windows.get(0).getUpdates().size()!=2 ||
            !windows.get(1).getGap() || windows.get(1).getBetweenValidations() || windows.get(2).getAfter()!=null)
            throw new AssertionError("Only the first pair of validated readings encloses an observed interruption without a gap");
        if (!log.getEndsEarly() || log.getUnknownGap()!=180005 || log.getDuration()!=240005 ||
            !log.getNetworks().get("Wi-Fi").getUnvalidated().isEmpty() || !log.getEvents().equals(scheduled.getEvents()) ||
            !log.csv().equals(scheduled.csv()) || !log.samplingSummary().equals(scheduled.samplingSummary()) ||
            !log.feedbackStats().equals(scheduled.feedbackStats()) || !log.report().contains("+00:00:15.000  No default network visible"))
            throw new AssertionError("Only the full report may include extra network observations");
        log.readRecord(row.put("ms",300003));
        if (log.getEndsEarly()) throw new AssertionError("The scheduled endpoint was reached");
    }

    private static void reviewIntervals() throws Exception {
        WatchLog log = new WatchLog(new WatchConfig(0,-1,60,5,false,false,true));
        JSONObject row = new JSONObject("{network:'Wi-Fi',validation:'VALID'}");
        for (int ms : new int[]{0,60000,120000}) log.readRecord(row.put("ms",ms));
        log.readRecord(new WatchUpdate(0,"Wi-Fi",Connection.WAITING).json());
        log.readRecord(new WatchUpdate(1000,"Wi-Fi",Connection.BLOCKED).json());
        log.readRecord(new WatchUpdate(2000,"未知",Connection.PENDING).json());
        log.readRecord(new WatchUpdate(3000,"移动网络",Connection.VALID).json());
        // Two unvalidated updates on different pages, but just one pair of scheduled readings.
        log.readRecord(new WatchUpdate(60000,"Wi-Fi",Connection.LOCAL).json());
        log.readRecord(new WatchUpdate(61000,"Wi-Fi",Connection.WAITING).json());
        for (int i=1; i<=4; i++) log.readRecord(new WatchUpdate(61000+i*1000,"Wi-Fi",Connection.VALID).json());
        log.readRecord(new WatchUpdate(66000,"Wi-Fi",Connection.PORTAL).json());
        java.util.List<ChangeWindow> windows = WatchChangesKt.changeWindows(log);
        if (windows.get(0).getBetweenValidations() || windows.get(1).getReviewUpdate().getElapsed()!=61000 ||
            new NetworkOverview(log).getReviewCount()!=1)
            throw new AssertionError("Count the interval once and focus the first unvalidated update strictly inside it");
    }

    private static void archiveRotation() throws Exception {
        File dir = Files.createTempDirectory("watch-archive").toFile();
        try {
            WatchArchive archive = new WatchArchive(dir, WatchText.EN);
            JSONObject row = new JSONObject("{ms:23,network:'Wi-Fi',validation:'VALID'}");
            long kept = 1700000000000L;
            for (int i=0; i<8; i++) archive.start(new WatchConfig(kept+i,-1,5,5,false,false),row,null);
            if (archive.nextRemovals(null).get(0).getConfig().getAt()!=kept ||
                archive.nextRemovals(kept).get(0).getConfig().getAt()!=kept+1)
                throw new AssertionError("Preview must skip the pinned baseline");
            try {
                archive.start(new WatchConfig(kept,-1,60,5,false,false),row,kept);
                throw new AssertionError("A duplicate start time overwrote an existing session");
            } catch (Exception failure) {
                if (!(failure instanceof java.nio.file.FileAlreadyExistsException)) throw failure;
            }
            if (archive.sessions(kept).size()!=8 || archive.read(kept).getConfig().getInterval()!=5)
                throw new AssertionError("A failed start must leave all previous sessions intact");
            WatchConfig backdated = new WatchConfig(kept-1000,-1,60,5,false,false);
            archive.start(backdated,row,kept);
            archive.append(backdated,row.put("ms",60000));
            if (archive.read(kept+1)!=null || archive.sessions(kept).size()!=8 ||
                archive.sessions(kept).get(0).getConfig().getAt()!=kept || archive.read(kept-1000).getPoints().size()!=2)
                throw new AssertionError("Keep the baseline, configuration and first reading after a clock rollback");
        } finally {
            for (File file : dir.listFiles()) Files.delete(file.toPath());
            Files.delete(dir.toPath());
        }
    }

    private static void localMarks() throws Exception {
        WatchLog log = new WatchLog(new WatchConfig(0, -1, 60, 5, false, false, true), WatchText.EN);
        JSONObject row = new JSONObject("{network:'Wi-Fi',validation:'VALID'}");
        for (int ms : new int[]{0,60000,240000}) log.readRecord(row.put("ms",ms));
        log.readRecord(new JSONObject("{observed_ms:15000,network:'无默认网络',validation:'OFFLINE'}"));
        log.readRecord(new JSONObject("{observed_ms:50000,network:'Wi-Fi',validation:'VALID'}"));
        String report = log.report(), stats = log.feedbackStats(), csv = log.csv(), timing = log.samplingSummary();
        String replay = log.networkReplay();
        JSONObject file = new JSONObject(replay);
        if (file.has("at") || file.getInt("interval_s")!=60 || file.getJSONArray("readings").length()!=3 ||
            file.getJSONArray("updates").getJSONObject(0).getLong("observed_ms")!=15000)
            throw new AssertionError("Portable replay separates scheduled readings and callback times without a clock");
        for (int ms : new int[]{18000,60000,75000,249000}) log.readRecord(new JSONObject().put("marked_ms",ms));
        NetworkOverview overview = new NetworkOverview(log);
        if (overview.getRate().getKnown()!=60000 || overview.getRate().getPositive()!=60000 || overview.getPeriods()!=0 ||
            overview.getGaps()!=1 || overview.getMarks()!=4 || !overview.getEarly() || overview.getUpdates()==null)
            throw new AssertionError("History must separate 60 validated seconds from a gap, two updates and four marks");
        WatchWindow insideWindow = WatchChangesKt.windowStats(log,new kotlin.ranges.IntRange(15000,50000));
        WatchWindow edge = WatchChangesKt.windowStats(log,new kotlin.ranges.IntRange(55000,65000));
        if (insideWindow.getEstimateFrom()!=0L || insideWindow.getRate().getPositive()!=35000 ||
            edge.getGap()!=5000 || edge.getRate().getKnown()!=5000 || edge.getEstimateFrom()!=null)
            throw new AssertionError("Distinguish an estimate between readings from a short overlap with a long gap");
        WatchMoment inside = WatchChangesKt.moment(log,log.getMarks().get(0));
        if (inside.getBefore().getElapsed()!=0 || inside.getAfter().getElapsed()!=60000 ||
            inside.getPreviousUpdate().getState()!=Connection.OFFLINE || inside.getNextUpdate().getState()!=Connection.VALID)
            throw new AssertionError("Bracket the tap with nearby scheduled readings and Android updates");
        WatchMoment exact = WatchChangesKt.moment(log,60000), gap = WatchChangesKt.moment(log,75000);
        if (exact.getBefore()!=exact.getAfter() || exact.getGap() || !gap.getGap() || gap.getPreviousUpdate()!=null ||
            WatchChangesKt.moment(log,249000).getAfter()!=null)
            throw new AssertionError("A mark cannot bridge a gap, borrow earlier updates or invent a later reading");
        if (log.getMarks().size()!=4 || log.getDuration()!=240000 || !replay.equals(log.networkReplay()) || !report.equals(log.report()) ||
            !stats.equals(log.feedbackStats()) || !csv.equals(log.csv()) || !timing.equals(log.samplingSummary()))
            throw new AssertionError("Marks are local and separate from all report and feedback data");
    }

    private static void fiveMinuteWindows() throws Exception {
        // Three 20 s interruptions across a five-minute boundary outweigh a single 45 s one.
        WatchPeak peak = WatchChangesKt.peakTime(java.util.Arrays.asList(new WatchPeriod(120000,165000),
            new WatchPeriod(560000,580000), new WatchPeriod(605000,625000), new WatchPeriod(670000,690000)));
        if (peak.getDuration()!=60000 || peak.getCenter()-150000>560000 || peak.getCenter()+150000<690000 ||
            WatchChangesKt.peakTime(java.util.Arrays.asList(new WatchPeriod(0,60000),new WatchPeriod(120000,390000))).getDuration()!=270000)
            throw new AssertionError("Count only time inside the rolling five-minute window");
        WatchLog log = new WatchLog(new WatchConfig(0, -1, 60, 30, false, false));
        log.add(new WatchPoint(new JSONObject().put("ms",900000)));
        java.util.List<Long> times = java.util.Arrays.asList(0L,400000L,555000L,700000L,901000L,902000L,903000L);
        if (!WatchChangesKt.busiestTimes(log,times).equals(java.util.Arrays.asList(400000L,555000L,700000L)))
            throw new AssertionError("Both edges of the replay are visible. Later entries stay off the timeline");
    }

    private static void findTime() throws Exception {
        // The clock starts at 23:59:50.750. The next scheduled reading shows as 00:00:05.
        WatchLog log = new WatchLog(new WatchConfig(86390750L, -1, 15, 5, false, false));
        log.add(new WatchPoint(new JSONObject().put("ms",30)));
        log.add(new WatchPoint(new JSONObject().put("ms",15015)));
        java.time.ZoneId zone = java.time.ZoneOffset.UTC;
        if (WatchChangesKt.findTime(log,"00:00:02",zone)!=11250L || WatchChangesKt.findTime(log,"０００００５",zone)!=15015L ||
            WatchChangesKt.findTime(log,"23:59:49",zone)!=null || WatchChangesKt.findTime(log,"24:00:00",zone)!=null)
            throw new AssertionError("Match the displayed second across midnight and reject out-of-range times");
        kotlin.ranges.IntRange range = WatchChangesKt.findRange(log,"235955","00:00:05",zone);
        if (range.getFirst()!=4250 || range.getLast()!=14250 ||
            WatchChangesKt.findRange(log,"00:00:02","23:59:55",zone)!=null)
            throw new AssertionError("Keep exact range boundaries across midnight instead of snapping to nearby readings");
    }

    private static void validationMix() throws Exception {
        WatchConfig config = new WatchConfig(0, WatchConfig.NETWORK_ONLY, 5, 5, false, false);
        WatchLog before = new WatchLog(config), current = new WatchLog(config);
        // Equal totals, different time on Wi-Fi. Only the first two of four intervals validate.
        for (int i=0; i<=4; i++) {
            JSONObject sample = new JSONObject().put("ms", i * 5000).put("validation", i < 2 ? "VALID" : "WAITING");
            before.add(new WatchPoint(sample.put("network", i < 3 ? "Wi-Fi" : "移动网络")));
            current.add(new WatchPoint(sample.put("network", i < 1 ? "Wi-Fi" : "移动网络")));
        }
        // Use the baseline's 15 s and 5 s at the current rates of 100% and one third.
        if (!"50.0%".equals(current.validationMix().getObserved()) ||
            !"83.3%".equals(current.validationMix().atTimesOf(before.validationMix())))
            throw new AssertionError("Keep the observed rate separate from the estimate at baseline times");
        for (int ms : new int[]{25000,30000})
            current.add(new WatchPoint(new JSONObject().put("ms",ms).put("network","无默认网络").put("validation","OFFLINE")));
        if (current.validationMix()!=null) throw new AssertionError("Never exclude a third network state to estimate a rate");
    }

    private static void defaultNetworks() throws Exception {
        WatchLog log = new WatchLog(new WatchConfig(1700000000000L,0,5,5,false,false));
        // Wi-Fi with LTE registration, a VPN with a stale WLAN path, then Wi-Fi again.
        JSONObject sample = new JSONObject("{network:'Wi-Fi',imsRegistered:true,technology:0,iwlanVoiceAvailable:false}");
        log.add(new WatchPoint(sample.put("ms",0)));
        log.add(new WatchPoint(sample.put("ms",5000).put("network","VPN").put("imsRegistered",false).put("technology",1)));
        log.add(new WatchPoint(sample.put("ms",10000).put("network","Wi-Fi").put("imsRegistered",true)));
        log.add(new WatchPoint(sample.put("ms",15000).put("iwlanVoiceAvailable",true)));
        log.add(new WatchPoint(sample.put("ms",25000)));
        log.add(new WatchPoint(sample.put("ms",50000)));
        WatchNetwork wifi = log.getNetworks().get("Wi-Fi"), vpn = log.getNetworks().get("VPN");
        if (wifi.getDuration()!=20000 || wifi.getWifi().getPositive()!=10000 || wifi.getWifi().getLongestUnavailable()!=5000 ||
            wifi.getPaths().get("LTE")!=5000 || wifi.getPaths().get("WLAN")!=15000 ||
            vpn.getDuration()!=5000 || !vpn.getPaths().isEmpty() || !log.csv().contains(",未注册,VPN,") ||
            log.getReturns().getTotal()!=0)
            throw new AssertionError("Group by default network without conflating it with a confirmed IMS path");
        if (!">99.9%".equals(WatchLogKt.percentage(28795,28800)) || !"<0.1%".equals(WatchLogKt.percentage(5,28800)))
            throw new AssertionError("One 5-second interval must not round to all or nothing");
    }

    private static void wifiVoiceReturns() throws Exception {
        WatchLog log = new WatchLog(new WatchConfig(1700000000000L,0,5,5,false,false));
        // One immediate, one delayed, then unresolved after a gap, missing state, switch and end.
        Object[][] samples = {
            {0,"移动网络",false}, {5,"Wi-Fi",true},
            {10,"无默认网络",false}, {15,"Wi-Fi",false}, {20,"Wi-Fi",false}, {25,"Wi-Fi",true},
            {30,"移动网络",false}, {35,"Wi-Fi",false}, {55,"Wi-Fi",true},
            {60,"移动网络",false}, {65,"Wi-Fi",false}, {70,"Wi-Fi",null}, {75,"Wi-Fi",true},
            {80,"移动网络",false}, {85,"Wi-Fi",false}, {90,"移动网络",false}, {95,"Wi-Fi",false}
        };
        for (Object[] row : samples) log.add(new WatchPoint(new JSONObject().put("ms",1000L*(int)row[0])
            .put("network",row[1]).put("iwlanVoiceAvailable",row[2])));
        WifiTransitions result = log.getReturns();
        if (result.getImmediate()!=1 || result.getDelayed()!=1 || result.getUnresolved()!=4 ||
            result.getLongestStart()!=15000 || result.getLongest()!=10000)
            throw new AssertionError("Only continuously observed Wi-Fi transitions have a measurable wait");
    }

    private static void inconsistentBand() throws Exception {
        WatchLog log = new WatchLog(new WatchConfig(1700000000000L,0,15,30,true,false));
        // Android 16 AOSP reports n41 with NR-ARFCN 9000 (45 MHz). Keep the reading for inspection.
        JSONObject row = new JSONObject("{radio:[{rat:'NR',band:'n41',channel:9000,rsrp:-83}]}");
        log.add(new WatchPoint(row.put("ms",0)));
        row.getJSONArray("radio").getJSONObject(0).put("channel",520000);
        log.add(new WatchPoint(row.put("ms",15000)));
        log.add(new WatchPoint(row.put("ms",30000)));
        if (log.getBands().get("n41")!=15000 || log.getBandNotice()==null || !log.csv().contains(",n41,9000,"))
            throw new AssertionError("Contradictory evidence must remain visible without inflating band dwell");
        if (CellRadioInfo.conflictingRange("NR",78,640000)!=null ||
            CellRadioInfo.conflictingRange("NR",999,640000)!=null ||
            CellRadioInfo.conflictingRange("LTE",3,600)==null)
            throw new AssertionError("Only flag a conflict for a known range");
    }

    private static void interruptedRuns() throws Exception {
        WatchLog log = new WatchLog(new WatchConfig(1700000000000L,0,5,5,false,false));
        for (int ms : new int[]{1000,6000,11000,16000,21000,41000,46000,53500}) {
            JSONObject sample = new JSONObject().put("ms",ms);
            if (ms!=11000) sample.put("imsRegistered",ms==53500);
            log.add(new WatchPoint(sample));
        }
        // 10 s down, 5 s unknown, 5 s down, 20 s gap, 12.5 s down.
        if (log.getIms().getKnown()!=27500 || log.getIms().getLongestStart()!=41000 ||
            log.getIms().getLongestUnavailable()!=12500 || log.getWifi().getKnown()!=0)
            throw new AssertionError("Do not join unavailable periods across missing evidence");
        java.util.List<WatchPeriod> interruptions = log.getIms().getInterruptions();
        if (interruptions.size()!=3 || interruptions.get(0).getDuration()!=10000 ||
            interruptions.get(1).getStart()!=16000 || interruptions.get(1).getEnd()!=21000 ||
            log.getGaps().size()!=1 || log.getGaps().get(0).getDuration()!=20000)
            throw new AssertionError("Show every separate interruption and list the sampling gap independently");
        if (log.locate(0).getGap().getLast()!=1000 || log.locate(1000).getGap()!=null)
            throw new AssertionError("Time waiting for the first reading is unknown");
        if (log.report().contains("多载波")) throw new AssertionError("Radio recording was off");
    }
}
