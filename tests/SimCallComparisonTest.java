package cn.lin.wificalling;

import org.json.JSONObject;

public final class SimCallComparisonTest {
    public static void main(String[] args) throws Exception {
        JSONObject a = new JSONObject("{slot:1,wfc:{enabled:true,imsRegistered:true,technology:1,mode:2}}");
        JSONObject b = new JSONObject("{slot:0,wfc:{imsRegistered:true,technology:99,mode:1}}");
        SimCallComparison compare = new SimCallComparison(a, b);
        if (compare.getLeftSlot() != 2 || compare.getRightSlot() != 1 ||
                compare.getDifferent().size() != 1 || !"普通偏好".equals(compare.getDifferent().get(0).getTitle()) ||
                compare.getMatching().size() != 1)
            throw new AssertionError("Missing switches and unknown IMS paths must stay outside both groups");

        JSONObject wfc = b.getJSONObject("wfc").put("mode", 2).put("technology", 0);
        compare = new SimCallComparison(a, b);
        if (compare.getDifferent().size() != 1 || !"WLAN".equals(compare.getDifferent().get(0).getLeft()) ||
                !"LTE".equals(compare.getDifferent().get(0).getRight()))
            throw new AssertionError("Both registered paths should follow the displayed slots");

        wfc.put("imsRegistered", false);
        compare = new SimCallComparison(a, b);
        if (compare.getDifferent().size() != 1 || !"IMS 注册".equals(compare.getDifferent().get(0).getTitle()))
            throw new AssertionError("A stale path after deregistration cannot add a second difference");
    }
}
