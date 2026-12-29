package cn.lin.wificalling;

import org.json.JSONObject;
import cn.lin.wificalling.VpnFallbackPolicy.Action;
import static cn.lin.wificalling.VpnFallbackPolicy.Action.*;

/** Deterministic elapsed times, with no real network, timers or phone state. */
public final class VpnFallbackPolicyTest {
    private static final long CORE = 42_000L;

    private static JSONObject network(String vpn) throws Exception {
        return new JSONObject().put("vpn", vpn).put("network", 701).put("usable", true)
            .put("alwaysOn", true).put("lockdown", false).put("callIdle", true);
    }

    private static JSONObject service(long core) throws Exception {
        return new JSONObject().put("state", core == 0 ? "stopped" : "ready")
            .put("core", core).put("eligible", core == 0);
    }

    private static FallbackSample sample(String vpn, long core) throws Exception {
        return new FallbackSample(network(vpn), service(core));
    }

    private static void expect(VpnFallbackPolicy policy, long at, FallbackSample sample, long owned, Action expected) {
        VpnFallbackPolicy.Decision decision = policy.decide(sample, owned, at);
        if (decision.getAction() != expected)
            throw new AssertionError("At " + at + " expected " + expected + ", got " + decision);
    }

    private static void interrupted(FallbackSample interruption, long owned) throws Exception {
        VpnFallbackPolicy policy = new VpnFallbackPolicy();
        FallbackSample normal = sample(owned == 0 ? "ABSENT" : "CONNECTED", owned);
        long delay = owned == 0 ? 15_000 : 10_000;
        expect(policy, 0, normal, owned, WAIT);
        expect(policy, delay, interruption, owned, WAIT);
        expect(policy, delay + 1, normal, owned, WAIT);
        expect(policy, 2 * delay, normal, owned, WAIT);
        expect(policy, 2 * delay + 1, normal, owned, owned == 0 ? START : STOP);
    }

    public static void main(String[] args) throws Exception {
        FallbackSample absent = sample("ABSENT", 0);
        FallbackSample restored = sample("CONNECTED", CORE);
        VpnFallbackPolicy policy = new VpnFallbackPolicy();
        expect(policy, 0, sample("CONNECTED", 0), 0, WAIT);
        expect(policy, 100, absent, 0, WAIT);
        expect(policy, 15_099, absent, 0, WAIT);
        expect(policy, 15_100, absent, 0, START);
        expect(policy, 16_000, sample("ABSENT", CORE), CORE, WAIT);
        expect(policy, 20_000, restored, CORE, WAIT);
        expect(policy, 29_999, restored, CORE, WAIT);
        expect(policy, 30_000, restored, CORE, STOP);

        for (long core : new long[] {0, CORE}) {
            String vpn = core == 0 ? "ABSENT" : "CONNECTED";
            for (String state : new String[]{"OTHER", "CONNECTING", "UNKNOWN"})
                interrupted(sample(state, core), core);
            interrupted(new FallbackSample(network(vpn).put("network", 703), service(core)), core);
            interrupted(new FallbackSample(network(vpn).put("network", 0), service(core)), core);
            interrupted(new FallbackSample(network(vpn).put("usable", false), service(core)), core);
            interrupted(new FallbackSample(network(vpn).put("callIdle", false), service(core)), core);
            interrupted(new FallbackSample(network(vpn), service(core).put("state", "reloading")), core);
            interrupted(new FallbackSample(network(vpn), new JSONObject()), core);
        }
        interrupted(new FallbackSample(network("ABSENT").put("lockdown", true), service(0)), 0);
        interrupted(new FallbackSample(network("ABSENT"), service(0).put("eligible", false)), 0);

        JSONObject wifi = network("ABSENT").put("airplaneWifi", true);
        interrupted(new FallbackSample(wifi, service(0)), 0);
        FallbackSample allowed = new FallbackSample(wifi.put("allowAirplaneWifi", true), service(0));
        policy = new VpnFallbackPolicy();
        expect(policy, 0, allowed, 0, WAIT);
        expect(policy, 15_000, allowed, 0, START);

        // Respect external starts, manual stops and core replacement during the recovery delay.
        expect(new VpnFallbackPolicy(), 0, restored, 0, PAUSE);
        expect(new VpnFallbackPolicy(), 0, absent, CORE, PAUSE);
        policy = new VpnFallbackPolicy();
        expect(policy, 0, restored, CORE, WAIT);
        expect(policy, 10_000, sample("CONNECTED", CORE + 1), CORE, PAUSE);
        expect(new VpnFallbackPolicy(), 0,
            new FallbackSample(network("ABSENT"), service(0).put("state", "failed")), 0, PAUSE);

        policy = new VpnFallbackPolicy();
        FallbackSample retry = sample("RETRYING", 0);
        expect(policy, 0, retry, 0, WAIT);
        expect(policy, 59_999, retry, 0, WAIT);
        expect(policy, 60_000, retry, 0, START);
        expect(policy, 60_500, sample("RETRYING", CORE), CORE, WAIT);
        interrupted(retry, 0);
        interrupted(sample("RETRYING", CORE), CORE);

        // A fifth switch in three minutes pauses the policy. Old transitions age out.
        policy = new VpnFallbackPolicy();
        for (long start : new long[]{0, 30_000}) {
            expect(policy, start, absent, 0, WAIT);
            expect(policy, start + 15_000, absent, 0, START);
            expect(policy, start + 16_000, restored, CORE, WAIT);
            expect(policy, start + 26_000, restored, CORE, STOP);
        }
        expect(policy, 60_000, absent, 0, WAIT);
        expect(policy, 75_000, absent, 0, PAUSE);
        expect(policy, 180_000, absent, 0, WAIT);
        expect(policy, 195_000, absent, 0, START);
        System.out.println("VPN fallback: delays, interruption, ownership, call and VPN guards, rate limiting passed");
    }
}
