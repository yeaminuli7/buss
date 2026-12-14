package io.github.yeaminuli7.ulinkplus;

import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * Experimental text-only subset inferred from the supplied UltraLink 2.0.4.11.
 * This is not an official protocol specification or a claim of compatibility.
 */
public final class WireProtocol {
    public static final UUID AWAIT_UUID = UUID.nameUUIDFromBytes(
            "tranchat.bt.await.channel".getBytes(StandardCharsets.UTF_8));
    public static final UUID DATA_UUID = UUID.nameUUIDFromBytes(
            "tranchat.bt.text.channel".getBytes(StandardCharsets.UTF_8));
    public static final int TALK_REQUEST = 0xC1;
    public static final int TALK_ACCEPT = 0xC2;
    public static final int TALK_REFUSE = 0xC3;
    public static final int TALK_TIMEOUT = 0xC4;
    public static final int TALK_CANCEL = 0xC6;
    public static final int CALL_REQUEST = 0xC7;
    public static final int CALL_REFUSE = 0xC9;
    public static final int CLOSE_BT = 0xCC;
    public static final int TEXT = 0xA1;
    public static final int TALK_STOP = 0xA2;
    public static final int END_CALL = 0xA5;
    public static final int DISCONNECT = 0xA9;
    public static final int VERSION = 0xB4;
    public static final int END_CALL_REPLY = 0xB5;
    public static final int MAX_TEXT_BYTES = 1000;
    public static final int MAX_NAME_BYTES = 500;
    public static final String DISPLAY_NAME = "Ulink+";

    private WireProtocol() { }

    public static String normalizeName(String value) {
        String name = value == null ? "" : value.trim();
        if (name.isEmpty() || name.length() > 40 || name.getBytes(StandardCharsets.UTF_8).length > 120) {
            throw new IllegalArgumentException("Name must be 1–40 characters (maximum 120 UTF-8 bytes).");
        }
        for (int i = 0; i < name.length(); i++) {
            if (Character.isISOControl(name.charAt(i))) throw new IllegalArgumentException("Name cannot contain control characters.");
        }
        return name;
    }

    public static byte[] requestPacket() { return requestPacket(DISPLAY_NAME); }

    public static byte[] requestPacket(String displayName) {
        byte[] name = normalizeName(displayName).getBytes(StandardCharsets.UTF_8);
        byte[] packet = new byte[name.length + 1];
        packet[0] = (byte) TALK_REQUEST;
        System.arraycopy(name, 0, packet, 1, name.length);
        return packet;
    }

    /**
     * The original places a JSON-encoded user object inside the outer JSON as a
     * string. Android normally withholds the local Bluetooth MAC, so leave it
     * empty rather than ask for privileged access or pretend to know it.
     */
    public static byte[] textPacket(String text) { return textPacket(text, DISPLAY_NAME); }

    public static byte[] textPacket(String text, String displayName) {
        if (text == null || text.trim().isEmpty()) {
            throw new IllegalArgumentException("Enter a message first.");
        }
        String user = "{\"deviceName\":" + quote(normalizeName(displayName)) + ",\"macAddress\":\"\"}";
        String json = "{\"text\":" + quote(text) + ",\"user\":" + quote(user) + "}";
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_TEXT_BYTES) {
            throw new IllegalArgumentException("Message is too long: encoded payload is "
                    + bytes.length + " bytes; maximum is " + MAX_TEXT_BYTES + ".");
        }
        byte[] packet = new byte[bytes.length + 1];
        packet[0] = (byte) TEXT;
        System.arraycopy(bytes, 0, packet, 1, bytes.length);
        return packet;
    }

    private static String quote(String value) {
        StringBuilder result = new StringBuilder(value.length() + 2);
        result.append('"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"': result.append("\\\""); break;
                case '\\': result.append("\\\\"); break;
                case '\b': result.append("\\b"); break;
                case '\f': result.append("\\f"); break;
                case '\n': result.append("\\n"); break;
                case '\r': result.append("\\r"); break;
                case '\t': result.append("\\t"); break;
                default:
                    if (c < 0x20) {
                        final char[] hex = "0123456789abcdef".toCharArray();
                        result.append("\\u00");
                        result.append(hex[(c >>> 4) & 0xf]);
                        result.append(hex[c & 0xf]);
                    } else {
                        result.append(c);
                    }
            }
        }
        return result.append('"').toString();
    }

    public static final class Frame {
        public final int type;
        public final String payload;
        Frame(int type, String payload) { this.type = type; this.payload = payload; }
    }

    /**
     * Reads one frame without assuming a Bluetooth read is one message. UltraLink
     * does not appear to prefix text with a length, so balance the JSON object,
     * accounting for nested objects and escaped strings. Unknown media frames
     * fail closed because skipping a byte would desynchronise the stream.
     */
    public static Frame readFrame(InputStream input) throws IOException {
        int marker;
        do {
            marker = input.read();
            if (marker < 0) return null;
        } while (marker == ' ' || marker == '\n' || marker == '\r' || marker == '\t');
        if (marker == TEXT) return new Frame(TEXT, readJsonObject(input));
        if (marker == VERSION) {
            int length = input.read();
            if (length < 0) throw new EOFException("Truncated version length");
            byte[] bytes = new byte[length];
            readFully(input, bytes);
            return new Frame(VERSION, new String(bytes, StandardCharsets.UTF_8));
        }
        if (marker == TALK_STOP || marker == END_CALL || marker == DISCONNECT
                || marker == END_CALL_REPLY || marker == CALL_REQUEST) {
            return new Frame(marker, "");
        }
        throw new IOException("Unsupported data frame 0x" + Integer.toHexString(marker));
    }

    private static void readFully(InputStream input, byte[] bytes) throws IOException {
        int offset = 0;
        while (offset < bytes.length) {
            int count = input.read(bytes, offset, bytes.length - offset);
            if (count < 0) throw new EOFException("Truncated frame");
            if (count == 0) {
                int b = input.read();
                if (b < 0) throw new EOFException("Truncated frame");
                bytes[offset++] = (byte) b;
            } else {
                offset += count;
            }
        }
    }

    private static String readJsonObject(InputStream input) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        byte[] stack = new byte[MAX_TEXT_BYTES];
        int depth = 0;
        boolean started = false;
        boolean inString = false;
        boolean escape = false;
        while (true) {
            int b = input.read();
            if (b < 0) throw new EOFException("Truncated text frame");
            bytes.write(b);
            if (bytes.size() > MAX_TEXT_BYTES) throw new IOException("Text frame exceeds 1000 bytes");
            if (!started) {
                if (b == ' ' || b == '\n' || b == '\r' || b == '\t') continue;
                if (b != '{') throw new IOException("Text frame is not a JSON object");
                stack[depth++] = (byte) '{';
                started = true;
                continue;
            }
            if (inString) {
                if (escape) escape = false;
                else if (b == '\\') escape = true;
                else if (b == '"') inString = false;
                continue;
            }
            if (b == '"') {
                inString = true;
            } else if (b == '{' || b == '[') {
                if (depth >= stack.length) throw new IOException("JSON nesting too deep");
                stack[depth++] = (byte) b;
            } else if (b == '}' || b == ']') {
                if (depth == 0 || (b == '}' && stack[depth - 1] != '{')
                        || (b == ']' && stack[depth - 1] != '[')) {
                    throw new IOException("Mismatched JSON delimiters");
                }
                if (--depth == 0) return new String(bytes.toByteArray(), StandardCharsets.UTF_8);
            }
        }
    }
}
