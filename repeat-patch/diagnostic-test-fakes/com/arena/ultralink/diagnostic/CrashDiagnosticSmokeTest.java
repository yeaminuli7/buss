package com.arena.ultralink.diagnostic;

import android.app.Activity;
import android.app.AlertDialog;
import android.widget.Toast;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.Charset;
import java.util.concurrent.atomic.AtomicInteger;

/** JVM-only wiring tests; these Android fakes are never packaged in the APK. */
public final class CrashDiagnosticSmokeTest {
    private static final Charset UTF8 = Charset.forName("UTF-8");

    public static final class TestActivity extends Activity {
        public int launches;
        TestActivity(File cache) { super(cache); }
        public void arenaContinueLaunch() { launches++; }
    }

    public static void main(String[] args) throws Exception {
        File cache = File.createTempFile("ultra-diagnostic-test", "");
        check(cache.delete() && cache.mkdir(), "create isolated test cache");
        File sentinel = new File(cache, "unrelated-app-cache");
        write(sentinel, "do not remove");
        TestActivity activity = new TestActivity(cache);
        File marker = new File(cache, ".arena_ultralink_crash_armed");
        File report = new File(cache, ".arena_ultralink_crash_report.txt");
        final AtomicInteger delegated = new AtomicInteger();
        Thread.UncaughtExceptionHandler old = Thread.getDefaultUncaughtExceptionHandler();
        try {
            Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
                @Override public void uncaughtException(Thread thread, Throwable error) { delegated.incrementAndGet(); }
            });
            CrashDiagnostic.install(activity);
            Thread.UncaughtExceptionHandler handler = Thread.getDefaultUncaughtExceptionHandler();
            check(!CrashDiagnostic.showLauncher(null), "null activity falls back to original launch");
            Throwable error = new IllegalStateException("toggle failed", new SecurityException("requires BLUETOOTH_PRIVILEGED"));
            error.setStackTrace(new StackTraceElement[]{new StackTraceElement("com.transsion.intercom.Main", "toggle", "Main.java", 17)});
            handler.uncaughtException(Thread.currentThread(), error);
            check(delegated.get() == 1 && !report.exists(), "without opt-in no report is written and the old handler runs");

            check(CrashDiagnostic.showLauncher(activity), "initial diagnostic prompt is shown");
            check(AlertDialog.latest.title.toString().contains("Enable"), "prompt asks for consent");
            AlertDialog.latest.clickNegative();
            check(activity.launches == 1 && !marker.exists(), "declining continues original launch without recording");

            CrashDiagnostic.showLauncher(activity);
            AlertDialog.latest.clickPositive();
            check(activity.launches == 2 && marker.isFile(), "explicit opt-in arms recording and launches app");
            check(Toast.last.contains("Recording on"), "opt-in confirmation shown");
            handler.uncaughtException(Thread.currentThread(), error);
            check(delegated.get() == 2 && report.isFile() && !marker.exists(), "first error recorded and original handler called");
            String text = read(report);
            check(text.contains("IllegalStateException: toggle failed"), "exception and message captured");
            check(text.contains("Caused by: java.lang.SecurityException: requires BLUETOOTH_PRIVILEGED"), "cause captured");
            check(text.contains("com.transsion.intercom.Main.toggle(Main.java:17)"), "stack captured");
            check(text.contains("TestCo TestPhone") && text.contains("API 34"), "device model and Android version included");
            check(!text.contains("do not remove"), "other cached data is not collected");
            handler.uncaughtException(Thread.currentThread(), new IllegalArgumentException("second"));
            check(delegated.get() == 3 && text.equals(read(report)), "saved report is not overwritten");

            CrashDiagnostic.showLauncher(activity);
            check(AlertDialog.latest.title.toString().contains("details"), "report is shown before original launch");
            int before = activity.launches;
            AlertDialog.latest.clickPositive();
            check(activity.finished && activity.clipboard.clip != null, "explicit copy places report in clipboard and closes");
            check(text.equals(activity.clipboard.clip.text.toString()), "only report is copied");
            check(report.isFile() && activity.launches == before, "copy retains report and does not auto-start service");

            activity.finished = false;
            CrashDiagnostic.showLauncher(activity);
            AlertDialog.latest.clickNeutral();
            check(activity.finished && !report.exists() && !marker.exists(), "delete removes only diagnostic files");
            check(sentinel.isFile() && "do not remove".equals(read(sentinel)), "unrelated app cache is retained");

            activity.finished = false;
            CrashDiagnostic.showLauncher(activity);
            AlertDialog.latest.clickPositive();
            check(marker.exists(), "can arm for another test");
            CrashDiagnostic.showLauncher(activity);
            check(AlertDialog.latest.title.toString().contains("on"), "armed state is visible");
            AlertDialog.latest.clickNegative();
            check(!marker.exists(), "user can stop recording");

            CrashDiagnostic.showLauncher(activity);
            AlertDialog.latest.clickPositive();
            final Throwable unusual = new RuntimeException() {
                @Override public String getMessage() { throw new IllegalStateException("formatter error"); }
            };
            handler.uncaughtException(Thread.currentThread(), unusual);
            check(delegated.get() == 4 && marker.exists() && !report.exists(), "diagnostic failure never suppresses original handler");
            CrashDiagnostic.showLauncher(activity);
            AlertDialog.latest.clickNegative();
            check(!marker.exists(), "can stop after an unrecordable error");

            StringBuilder longMessage = new StringBuilder();
            for (int i = 0; i < 50000; i++) longMessage.append('x');
            RuntimeException huge = new RuntimeException(longMessage.toString());
            StackTraceElement[] frames = new StackTraceElement[100];
            for (int i = 0; i < frames.length; i++) frames[i] = new StackTraceElement("Test", "method", "File.java", i);
            huge.setStackTrace(frames);
            String bounded = CrashReportFormatter.format("model", "version", "main", huge);
            check(bounded.length() <= CrashReportFormatter.MAX_CHARS && bounded.contains("more frames omitted"), "message, frames, and output are bounded");
            Throwable cycle = new RuntimeException("cycle") {
                @Override public synchronized Throwable getCause() { return this; }
            };
            check(CrashReportFormatter.format("model", "version", "main", cycle).contains("repeated causes omitted"), "cyclic causes terminate");
            System.out.println("CrashDiagnosticSmokeTest passed");
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(old);
            deleteTree(cache);
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
    private static void write(File file, String value) throws IOException {
        FileOutputStream out = new FileOutputStream(file);
        try { out.write(value.getBytes(UTF8)); } finally { out.close(); }
    }
    private static String read(File file) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        FileInputStream in = new FileInputStream(file);
        try {
            byte[] buffer = new byte[1024]; int count;
            while ((count = in.read(buffer)) != -1) out.write(buffer, 0, count);
        } finally { in.close(); }
        return new String(out.toByteArray(), UTF8);
    }
    private static void deleteTree(File file) {
        File[] children = file.listFiles();
        if (children != null) for (File child : children) deleteTree(child);
        file.delete();
    }
}
