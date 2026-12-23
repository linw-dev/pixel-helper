package cn.lin.wificalling;

import java.io.ByteArrayOutputStream;

/** Reads a device dump from stdin, emits only the redacted parser summary. */
public final class RealLogCheck {
    public static void main(String[] args) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int count;
        while ((count = System.in.read(buffer)) != -1) bytes.write(buffer, 0, count);
        System.out.println(CallLogParser.summarize(CallLogParser.parse(bytes.toString("UTF-8"))));
    }
}
