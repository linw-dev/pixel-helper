package cn.lin.wificalling;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class SceneRuleTest {
    public static void main(String[] args) {
        SceneRule rule = new SceneRule("Night", "wifi", "Home", true, 1320, 360, "Proxy","Office","Two");
        if (!rule.matches(new SceneContext("wifi","Home",true,1320)) ||
            !rule.matches(new SceneContext("wifi","Home",true,15)) ||
            rule.matches(new SceneContext("wifi","Home",true,360)) ||
            rule.matches(new SceneContext("wifi","Away",true,5)) ||
            rule.matches(new SceneContext("wifi","Home",null,5))) throw new AssertionError("Rule condition");

        SceneOwnership owner = new SceneOwnership();
        Map<String,String> original = new HashMap<>();
        original.put("", "Direct");
        original.put("Office", "One");
        if (owner.plan(original,rule.getTargets()).size()!=2) throw new AssertionError("Entry");
        owner.accepted(original,rule.getTargets());
        Map<String,String> next = Collections.singletonMap("", "Rule");
        List<ProxyDelta> onSwitch = owner.plan(rule.getTargets(),next);
        if (!onSwitch.contains(new ProxyDelta("Office","Two","One"))) throw new AssertionError("Release old group");
        owner.accepted(rule.getTargets(),next);
        if (!owner.plan(next, Collections.emptyMap()).equals(Collections.singletonList(new ProxyDelta("", "Rule", "Direct"))))
            throw new AssertionError("Cannot restore original mode");
        try {
            owner.plan(Collections.singletonMap("", "Manual"), Collections.emptyMap());
            throw new AssertionError("Manual choice must win");
        } catch (IllegalStateException expected) {}
        System.out.println("Scenes: time range, missing input, release, initial value and manual priority passed");
    }
}
