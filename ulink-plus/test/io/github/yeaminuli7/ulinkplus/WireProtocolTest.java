package io.github.yeaminuli7.ulinkplus;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

public final class WireProtocolTest {
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
    private static void expectFailure(byte[] bytes) throws Exception {
        try { WireProtocol.readFrame(new ByteArrayInputStream(bytes)); throw new AssertionError("expected failure"); }
        catch (IOException expected) { }
    }
    private static byte[] concat(byte[]... pieces) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] p : pieces) out.write(p);
        return out.toByteArray();
    }
    private static byte[] utf8(String s) { return s.getBytes(StandardCharsets.UTF_8); }

    public static void main(String[] args) throws Exception {
        check(WireProtocol.AWAIT_UUID.toString().equals("682ede1c-ed3e-3959-b614-7ba71700e024"), "await UUID");
        check(WireProtocol.DATA_UUID.toString().equals("a65c79d7-0ef1-3384-b42b-45a29fe94ae9"), "data UUID");
        byte[] request = WireProtocol.requestPacket();
        check((request[0] & 255) == 0xC1, "request marker");
        check(new String(request, 1, request.length - 1, StandardCharsets.UTF_8).equals("Ulink+"), "request name");
        byte[] namedRequest = WireProtocol.requestPacket("  Alex  ");
        check(new String(namedRequest, 1, namedRequest.length - 1, StandardCharsets.UTF_8).equals("Alex"), "custom request name");
        String namedText = new String(WireProtocol.textPacket("hello", "Alex"), StandardCharsets.UTF_8);
        check(namedText.contains("deviceName\\\":\\\"Alex"), "custom name in text user: " + namedText);
        try { WireProtocol.requestPacket("Bad\nName"); throw new AssertionError("control character in name"); }
        catch (IllegalArgumentException expected) { }
        try { WireProtocol.textPacket("hello", " "); throw new AssertionError("empty name"); }
        catch (IllegalArgumentException expected) { }

        byte[] packet = WireProtocol.textPacket("বাংলা \"{test}\" \\ line\n\u0001 🙂");
        String json = new String(packet, 1, packet.length - 1, StandardCharsets.UTF_8);
        check((packet[0] & 255) == 0xA1, "text marker");
        check(json.equals("{\"text\":\"বাংলা \\\"{test}\\\" \\\\ line\\n\\u0001 🙂\","
                + "\"user\":\"{\\\"deviceName\\\":\\\"Ulink+\\\",\\\"macAddress\\\":\\\"\\\"}\"}"), "JSON encoding: " + json);
        int overhead = WireProtocol.textPacket("x").length - 2;
        char[] chars = new char[WireProtocol.MAX_TEXT_BYTES - overhead];
        Arrays.fill(chars, 'x');
        check(WireProtocol.textPacket(new String(chars)).length == 1001, "1000-byte limit inclusive");
        try { WireProtocol.textPacket(new String(chars) + "x"); throw new AssertionError("length limit"); }
        catch (IllegalArgumentException expected) { }
        try { WireProtocol.textPacket(" \n"); throw new AssertionError("empty message"); }
        catch (IllegalArgumentException expected) { }
        String multibyte = new String(chars).replace('x', 'ক');
        try { WireProtocol.textPacket(multibyte); throw new AssertionError("UTF-8 length limit"); }
        catch (IllegalArgumentException expected) { }

        byte[] version = concat(new byte[]{(byte) WireProtocol.VERSION, 3}, utf8("2.0"));
        byte[] second = WireProtocol.textPacket("second [ ] { } \\\" end");
        byte[] sequence = concat(version, packet, second, new byte[]{(byte) WireProtocol.DISCONNECT});
        final ByteArrayInputStream original = new ByteArrayInputStream(sequence);
        InputStream fragmented = new InputStream() {
            public int read() { return original.read(); }
            @Override public int read(byte[] b, int off, int len) { return original.read(b, off, Math.min(len, 1)); }
        };
        WireProtocol.Frame f = WireProtocol.readFrame(fragmented);
        check(f.type == WireProtocol.VERSION && f.payload.equals("2.0"), "fragmented version");
        f = WireProtocol.readFrame(fragmented);
        check(f.type == WireProtocol.TEXT && f.payload.equals(json), "fragmented Unicode JSON");
        f = WireProtocol.readFrame(fragmented);
        check(f.type == WireProtocol.TEXT && f.payload.equals(new String(second, 1, second.length - 1, StandardCharsets.UTF_8)), "coalesced second frame");
        check(WireProtocol.readFrame(fragmented).type == WireProtocol.DISCONNECT, "coalesced control marker");
        check(WireProtocol.readFrame(fragmented) == null, "EOF");
        expectFailure(concat(new byte[]{(byte) WireProtocol.TEXT}, utf8("{\"text\":\"unterminated")));
        expectFailure(concat(new byte[]{(byte) WireProtocol.TEXT}, utf8("{[}")));
        expectFailure(new byte[]{(byte) WireProtocol.VERSION, 3, 'x'});
        expectFailure(new byte[]{(byte) 0xB6, 1, 5}); // do not desynchronise unsupported image frames
        byte[] tooBig = new byte[1002];
        Arrays.fill(tooBig, (byte) 'a');
        tooBig[0] = (byte) WireProtocol.TEXT;
        tooBig[1] = '{';
        expectFailure(tooBig);
        System.out.println("WireProtocolTest: PASS");
    }
}
