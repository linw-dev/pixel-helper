package cn.lin.wificalling;

import java.nio.charset.StandardCharsets;

public final class ModemNvResponseTest {
    public static void main(String[] args) {
        String id = "!SAEL3.Manual.Enabled.RFBands.BitMap";
        ModemNvResponse response = new ModemNvResponse(id);
        feed(response, "AT+GOOGGETNV=\"" + id + "\"\r\n+GOOGGET");
        feed(response, "NV: \"" + id + "\",0,\"09,00,00,00,00,00,00,00\"\r\n");
        feed(response, "+GOOGGETNV: \"" + id + "\",1,\"00,00\"\r\nO");
        if (response.done()) throw new AssertionError("Partial terminal accepted");
        feed(response, "K\r\n");
        if (!response.ok() || response.entries.size() != 2
                || !"09,00,00,00,00,00,00,00".equals(response.entries.get(0).value))
            throw new AssertionError("Fragmented array response lost");
        check(id, "OK\r\n", "empty_response");
        check(id, "ERROR\r\n", "modem_error");
        check(id, "+CME ERROR: 4\r\n", "modem_error");
        check(id, "+GOOGGETNV: \"other\",0,\"01\"\r\nOK\r\n", "unexpected_item");
        check(id, "+GOOGGETNV: \"" + id + "\",0,\"\"\r\nOK\r\n", "invalid_response");
        check(id, "+GOOGGETNV: \"" + id + "\",999999999999,\"01\"\r\nOK\r\n", "invalid_index");
        check(id, "+GOOGGETNV: \"" + id + "\",0,\"01\"\r\n", "incomplete");
        check(id, "+GOOGGETNV: \"" + id + "\",0,\"01\"\r\n"
                + "+GOOGGETNV: \"" + id + "\",0,\"01\"\r\nOK\r\n", "duplicate_index");
        ModemNvResponse accepted = new ModemNvResponse(id, true);
        feed(accepted, "OK\r\n");
        if (!accepted.ok() || !"accepted".equals(accepted.status()) || !accepted.entries.isEmpty())
            throw new AssertionError("SET acceptance must not fabricate readback");
        ModemNvResponse staleRead = new ModemNvResponse(id, true);
        feed(staleRead, "+GOOGGETNV: \"" + id + "\",0,\"01\"\r\nOK\r\n");
        if (staleRead.ok() || !"unexpected_readback".equals(staleRead.status()))
            throw new AssertionError("Stale GET was accepted as SET acknowledgement");
        System.out.println("ModemNvResponse: framing, item matching, byte arrays and incomplete/error cases passed");
    }

    private static void feed(ModemNvResponse response, String text) {
        byte[] bytes = text.getBytes(StandardCharsets.US_ASCII);
        response.append(bytes, bytes.length);
    }

    private static void check(String id, String text, String status) {
        ModemNvResponse response = new ModemNvResponse(id);
        feed(response, text);
        if (response.ok() || !status.equals(response.status()))
            throw new AssertionError("Expected " + status + ", got " + response.status());
    }
}
