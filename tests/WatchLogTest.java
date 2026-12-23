package cn.lin.wificalling;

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
        if (log.nearest(19000)!=2 || log.nearest(60000)!=3 || log.nearest(5000)!=1 || log.nearest(0)!=0)
            throw new AssertionError("Cursor must follow elapsed time across gaps");
        if (log.getWifi().getPositive()!=5000 || log.getCross().getPositive()!=10000 ||
            log.getIms().getKnown()!=15000 || log.getUnknownGap()!=50000) throw new AssertionError("Gap inflated availability");
        if (log.getHandovers()!=1 || log.getBands().get("B3")!=5000 || log.getBands().get("B8")!=10000 ||
            log.getMultiple().getPositive()!=15000) throw new AssertionError("Incorrect radio durations");
        if (log.heat("LTE").size()!=1 || !log.heat("NR").isEmpty()) throw new AssertionError("Radio mixup");
        if (log.csv().contains(",-3,") || log.csv().contains("latitude")) throw new AssertionError("Grid leaked to export");
        JSONArray cells = new JSONArray("[{rat:'NR',source:'cellInfo',connectionStatus:'primary',timestampMs:9000,"
            + "alias:2,pci:234,rsrp:-97,bands:[78]}]");
        HashMap<String,Long> timestamps = new HashMap<>();
        JSONArray first = WatchBridge.INSTANCE.primary(cells,10000,timestamps);
        if (first.length()!=1 || first.toString().contains("pci") ||
            WatchBridge.INSTANCE.primary(cells,11000,timestamps).length()!=0) throw new AssertionError("Cached or identifying measurement");
        System.out.println("WatchLog: time weighting, gaps, cross SIM, handovers, map isolation and privacy passed");
    }
}
