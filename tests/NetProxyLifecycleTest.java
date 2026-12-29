package cn.lin.wificalling;

import org.json.JSONObject;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;

public final class NetProxyLifecycleTest {
    private static final class Fake implements NetProxyControl {
        final File log;
        JSONObject status;
        boolean duplicate, lost, replaced, stale;
        int writes, reads;

        Fake(File log) throws Exception {
            this.log = log;
            status = new JSONObject("{state:'stopped',core_started_at_millis:0,configured_backend:'ebpf',"
                + "configured_outbound_mode:'Rule',available_outbound_modes:['Rule','Direct'],error:'PRIVATE'}");
        }

        @Override public File getLifecycleLog() { return log; }
        @Override public JSONObject service() { reads++; return status; }

        @Override public JSONObject changeService(String kind) {
            writes++;
            try {
                boolean start = kind.equals("start");
                long id = start ? System.currentTimeMillis() - (stale ? 60000 : 0) : 0;
                if (start) {
                    String events = "[service] [service.start] [started] [-] PRIVATE\n"
                        + "[service] [service.start] [success] [-] PRIVATE\n"
                        + (duplicate ? "[service] [service.start] [already-running] [-] PRIVATE\n" : "");
                    Files.write(log.toPath(), events.getBytes(StandardCharsets.UTF_8), StandardOpenOption.APPEND);
                }
                status.put("state", start ? "ready" : "stopped").put("core_started_at_millis", id);
                JSONObject reply = new JSONObject(status.toString());
                if (replaced) status.put("core_started_at_millis", id + 20);
                if (lost) throw new IllegalStateException("PRIVATE");
                return reply;
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        }
    }

    private static JSONObject request(Fake api, String kind, long core) throws Exception {
        JSONObject result = NetProxyLifecycle.INSTANCE.execute(api, new JSONObject().put("kind",kind).put("core",core));
        if (result.toString().contains("PRIVATE")) throw new AssertionError("Leaked control-plane data");
        return result;
    }

    public static void main(String[] args) throws Exception {
        File log = Files.createTempFile("np-test-", ".log").toFile();
        try {
            Fake api = new Fake(log);
            if (!request(api,"status",0).getBoolean("eligible")) throw new AssertionError("Eligible");
            JSONObject started = request(api,"start",0);
            if (!started.getBoolean("owned")) throw new AssertionError("Ownership");
            long core = started.getLong("core");
            request(api,"start",0);
            request(api,"stop",0);
            request(api,"stop",core + 1);
            if (api.writes != 1) throw new AssertionError("Replaced or manual core");
            if (!request(api,"stop",core).getString("state").equals("stopped") || api.writes != 2)
                throw new AssertionError("Stop");

            for (String scenario : new String[]{"legacy","tun","direct","unknown","preparing","bad-id"}) {
                Fake blocked = new Fake(scenario.equals("legacy") ? null : log);
                switch (scenario) {
                    case "tun": blocked.status.put("configured_backend","tun"); break;
                    case "direct": blocked.status.put("configured_outbound_mode","Direct"); break;
                    case "unknown": blocked.status.put("configured_outbound_mode","missing"); break;
                    case "preparing": blocked.status.put("state","preparing"); break;
                    case "bad-id": blocked.status.remove("core_started_at_millis"); break;
                }
                if (request(blocked,"start",0).getBoolean("owned") || blocked.writes != 0)
                    throw new AssertionError("Unexpected start for " + scenario);
            }
            for (String scenario : new String[]{"duplicate","lost","replaced","stale"}) {
                Fake uncertain = new Fake(log);
                uncertain.duplicate = scenario.equals("duplicate");
                uncertain.lost = scenario.equals("lost");
                uncertain.replaced = scenario.equals("replaced");
                uncertain.stale = scenario.equals("stale");
                JSONObject result = request(uncertain,"start",0);
                if (result.getBoolean("owned") || !result.has("problem") ||
                    uncertain.writes != 1 || uncertain.reads != 2)
                    throw new AssertionError("Ambiguous " + scenario);
            }
        } finally {
            Files.delete(log.toPath());
        }
        System.out.println("NetProxy lifecycle: ownership, stale state, manual cores, read-back and privacy passed");
    }
}
