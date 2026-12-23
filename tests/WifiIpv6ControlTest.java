package cn.lin.wificalling;

import java.nio.file.Files;
import java.nio.file.Path;

public final class WifiIpv6ControlTest {
    public static void main(String[] args) throws Exception {
        Path dir = Files.createTempDirectory("wifi-ipv6");
        Path flag = dir.resolve("disable_ipv6"), index = dir.resolve("ifindex");
        WifiIpv6Control wifi = new WifiIpv6Control(flag.toFile(), index.toFile());
        try {
            Files.write(index, new byte[]{'7'});
            Files.write(flag, new byte[]{'0'});
            wifi.apply(false);
            expect(flag, '1');
            Files.write(flag, new byte[]{'0'}); // Android re-enables IPv6 on reconnect.
            wifi.apply(false);
            expect(flag, '1');
            wifi.apply(null);
            expect(flag, '0');

            Files.write(flag, new byte[]{'1'});
            wifi.apply(false);
            wifi.apply(null);
            expect(flag, '1'); // Already disabled before entry.
            wifi.apply(true);
            expect(flag, '0');
            wifi.apply(null);
            expect(flag, '1'); // Restore a previously disabled interface after manual enable.

            Files.write(flag, new byte[]{'0'});
            wifi.apply(false);
            wifi.apply(true);
            expect(flag, '0');
            wifi.apply(false);
            wifi.apply(null);
            expect(flag, '0'); // Returning to normal proxy releases the manual override.

            wifi.apply(false);
            Files.write(index, new byte[]{'8'});
            wifi.apply(null);
            expect(flag, '1'); // Never restore a value from a different wlan0.

            wifi.apply(true);
            Files.delete(index);
            if (wifi.available()) throw new AssertionError("Removed wlan0 still present");
            Files.write(index, new byte[]{'8'});
            wifi.apply(null);
            expect(flag, '0'); // An interface index may be reused after removal.
        } finally {
            Files.deleteIfExists(flag);
            Files.deleteIfExists(index);
            Files.delete(dir);
        }
        System.out.println("Wi-Fi IPv6 control passed");
    }

    private static void expect(Path flag, char value) throws Exception {
        if (Files.readAllBytes(flag)[0] != value) throw new AssertionError("Expected disable_ipv6=" + value);
    }
}
