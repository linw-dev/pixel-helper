package cn.lin.wificalling;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class SceneRuleTest {
    public static void main(String[] args) throws Exception {
        SceneRule rule = new SceneRule("Night", "wifi", "Home", true, 1320, 360, "Proxy", "Office", "Two");
        SceneRule restored = SceneRule.Companion.parse(rule.json());
        if (!rule.equals(restored) || !restored.getSummary().contains("仅手动") || restored.getSummary().contains("Home"))
            throw new AssertionError("Legacy scenes retain their data without exposing or applying triggers");
        SceneRule manual = new SceneRule("Manual", "manual", "", false, 0, 0, "Proxy", "Office", "Two");
        Map<String,String> original = new HashMap<>();
        original.put("", "Direct");
        original.put("Office", "One");
        List<ProxyDelta> expected = Arrays.asList(new ProxyDelta("Office", "One", "Two"), new ProxyDelta("", "Direct", "Proxy"));
        if (!manual.plan(original).equals(expected) || !restored.plan(original).equals(expected))
            throw new AssertionError("Only requested changes, group before mode");
        if (!manual.plan(manual.getTargets()).isEmpty()) throw new AssertionError("Should skip unchanged selections");
        original.put("Office", "Two");
        if (!restored.plan(original).equals(Collections.singletonList(expected.get(1))))
            throw new AssertionError("Recalculate from current selections");
        original.remove("Office");
        try {
            manual.plan(original);
            throw new AssertionError("Missing group must prevent partial changes");
        } catch (IllegalStateException missingGroup) {}
        System.out.println("Manual scenes: legacy data, preview order, unchanged selections and missing groups passed");
    }
}
