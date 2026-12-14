package com.arena.ultralink.diagnostic;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

/** Formats only the supplied exception; it does not read system logs or app data. */
final class CrashReportFormatter {
    static final int MAX_CHARS = 16000;
    private static final int MAX_CAUSES = 8;
    private static final int MAX_FRAMES = 30;

    private CrashReportFormatter() {}

    static String format(String model, String androidVersion, String thread, Throwable error) {
        StringBuilder out = new StringBuilder();
        append(out, "UltraLink diagnostic (one uncaught Java exception)\n");
        append(out, "Device: ");
        append(out, clean(model, 150));
        append(out, "\nAndroid: ");
        append(out, clean(androidVersion, 100));
        append(out, "\nThread: ");
        append(out, clean(thread, 150));
        append(out, "\n\n");

        Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<Throwable, Boolean>());
        Throwable current = error;
        int causeCount = 0;
        while (current != null && causeCount < MAX_CAUSES && seen.add(current)
                && out.length() < MAX_CHARS) {
            if (causeCount > 0) append(out, "Caused by: ");
            append(out, current.getClass().getName());
            String message = current.getMessage();
            if (message != null && !message.isEmpty()) {
                append(out, ": ");
                append(out, clean(message, 1200));
            }
            append(out, "\n");
            StackTraceElement[] frames = current.getStackTrace();
            int count = Math.min(frames.length, MAX_FRAMES);
            for (int i = 0; i < count && out.length() < MAX_CHARS; i++) {
                append(out, "    at ");
                append(out, clean(frames[i].toString(), 500));
                append(out, "\n");
            }
            if (frames.length > count) append(out, "    ... more frames omitted\n");
            current = current.getCause();
            causeCount++;
        }
        if (current != null && out.length() < MAX_CHARS) {
            append(out, "Additional or repeated causes omitted.\n");
        }
        return out.toString();
    }

    private static String clean(String value, int max) {
        if (value == null) return "unknown";
        // Keep a single report line per value, and bound any exception message.
        String result = value.replace('\r', ' ').replace('\n', ' ');
        if (result.length() > max) return result.substring(0, max) + "...";
        return result;
    }

    private static void append(StringBuilder out, String text) {
        int room = MAX_CHARS - out.length();
        if (room > 0) out.append(text, 0, Math.min(room, text.length()));
    }
}
