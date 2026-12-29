package cn.lin.wificalling;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** Use local fixtures without opening a socket or reading device credentials. */
public final class NetProxyApiTest {
    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory("netproxy-config");
        Path legacy = root.resolve("modules/netproxy/config/api.json");
        Path modern = root.resolve("netproxy/config/netproxy.json");
        try {
            expectFailure(root, NetProxyStatus.NO_CONFIG);

            write(legacy, "{listen:'127.0.0.1:9090',secret:'old'}");
            expectLayout(root, legacy);
            write(modern, "{api:{listen:'0.0.0.0:9091',secret:'new'}}");
            expectLayout(root, modern);
            write(modern, "{api:{listen:'[::1]:9090'}}");
            expectLayout(root, modern);

            // An invalid v9 file must not cause the valid legacy credentials to be used.
            for (String invalid : new String[] {
                    "{listen:'127.0.0.1:9090'}",
                    "{api:{listen:'192.0.2.1:9090'}}",
                    "{api:{listen:'127.0.0.1:65536'}}",
                    "{api:{listen:'127.0.0.1:9090',secret:'bad\\nheader'}}",
                    "{api:{listen:'127.0.0.1:9090',secret:null}}"}) {
                write(modern, invalid);
                expectFailure(root, NetProxyStatus.INVALID_CONFIG);
            }
        } finally {
            for (Path config : new Path[]{legacy, modern}) {
                Files.deleteIfExists(config);
                for (Path dir = config.getParent(); !dir.equals(root); dir = dir.getParent())
                    Files.deleteIfExists(dir);
            }
            Files.delete(root);
        }
        System.out.println("NetProxy v8/v9 configuration and loopback checks passed");
    }

    private static void write(Path config, String fixture) throws Exception {
        Files.createDirectories(config.getParent());
        Files.write(config, fixture.getBytes(StandardCharsets.UTF_8));
    }

    private static void expectLayout(Path root, Path config) {
        NetProxyApi api = NetProxyApi.Companion.connect(root.toFile());
        if (!config.resolveSibling("singbox").toFile().equals(api.getSingBoxDirectory()))
            throw new AssertionError("Mixed configuration layouts");
    }

    private static void expectFailure(Path root, NetProxyStatus status) throws Exception {
        try {
            NetProxyApi.Companion.connect(root.toFile());
            throw new AssertionError("Accepted a missing or invalid config");
        } catch (Exception failure) {
            if (!(failure instanceof NetProxyApi.Failure) || ((NetProxyApi.Failure) failure).getStatus() != status)
                throw failure;
        }
    }
}
