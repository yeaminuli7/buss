package com.arena.ultralink.diagnostic;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.os.Build;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.nio.charset.Charset;

/**
 * Optional, local-only diagnostic for one uncaught Java exception in this app.
 * It does not read Android logs, add permissions, or communicate with a server.
 */
public final class CrashDiagnostic {
    private static final String ARMED = ".arena_ultralink_crash_armed";
    private static final String REPORT = ".arena_ultralink_crash_report.txt";
    private static final String TEMP = ".arena_ultralink_crash_report.tmp";
    private static final int MAX_REPORT_BYTES = 64000;
    private static final Charset UTF8 = Charset.forName("UTF-8");
    private static final Object LOCK = new Object();
    private static boolean installed;

    private CrashDiagnostic() {}

    /** Install early, but do not write an exception unless the user explicitly opted in. */
    public static synchronized void install(Context context) {
        if (installed || context == null) return;
        Context application = context.getApplicationContext();
        final Context localContext = application != null ? application : context;
        final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        // Without an Android default handler to delegate to, leave normal behavior unchanged.
        if (previous == null) return;
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            @Override public void uncaughtException(Thread thread, Throwable error) {
                try {
                    recordIfArmed(localContext, thread, error);
                } catch (Throwable ignored) {
                    // Diagnostics must never suppress the original process crash.
                }
                previous.uncaughtException(thread, error);
            }
        });
        installed = true;
    }

    /** Called by the launcher before it starts MainActivity, even after an auto-start crash. */
    public static boolean showLauncher(final Activity activity) {
        if (activity == null) return false;
        final File report = diagnosticFile(activity, REPORT);
        final File armed = diagnosticFile(activity, ARMED);
        if (report.isFile()) {
            final String text;
            try {
                text = readReport(report);
            } catch (IOException error) {
                showUnreadableReport(activity);
                return true;
            }
            new AlertDialog.Builder(activity)
                    .setTitle("UltraLink crash details")
                    .setMessage("Review this report before sharing: it may contain private details. "
                            + "Copy it to send, or delete only this diagnostic report.\n\n" + text)
                    .setPositiveButton("Copy & close", new DialogInterface.OnClickListener() {
                        @Override public void onClick(DialogInterface dialog, int which) {
                            try {
                                ClipboardManager clipboard = (ClipboardManager)
                                        activity.getSystemService(Context.CLIPBOARD_SERVICE);
                                if (clipboard == null) throw new IllegalStateException("No clipboard");
                                clipboard.setPrimaryClip(ClipData.newPlainText("UltraLink crash details", text));
                                toast(activity, "Copied. Remove private details before sharing.");
                                activity.finish();
                            } catch (RuntimeException error) {
                                // Keep the report if copying is blocked; a screenshot may still work.
                                toast(activity, "Copy is unavailable. You can take a screenshot.");
                                showLauncher(activity);
                            }
                        }
                    })
                    .setNeutralButton("Delete report", new DialogInterface.OnClickListener() {
                        @Override public void onClick(DialogInterface dialog, int which) {
                            if (deleteDiagnosticFiles(activity)) {
                                toast(activity, "Diagnostic report deleted.");
                                activity.finish();
                            } else {
                                toast(activity, "Could not delete the diagnostic report.");
                                showLauncher(activity);
                            }
                        }
                    })
                    .setNegativeButton("Close", new DialogInterface.OnClickListener() {
                        @Override public void onClick(DialogInterface dialog, int which) {
                            activity.finish();
                        }
                    })
                    .setCancelable(false)
                    .show();
            return true;
        }
        if (armed.isFile()) {
            new AlertDialog.Builder(activity)
                    .setTitle("Crash recording is on")
                    .setMessage("Tap Continue, reproduce the UltraLink crash, and reopen the app. "
                            + "Some crashes cannot be captured this way.")
                    .setPositiveButton("Continue", new DialogInterface.OnClickListener() {
                        @Override public void onClick(DialogInterface dialog, int which) {
                            continueOriginalLaunch(activity);
                        }
                    })
                    .setNegativeButton("Stop recording", new DialogInterface.OnClickListener() {
                        @Override public void onClick(DialogInterface dialog, int which) {
                            if (!deleteDiagnosticFiles(activity)) {
                                toast(activity, "Could not turn off diagnostic recording.");
                                activity.finish();
                                return;
                            }
                            continueOriginalLaunch(activity);
                        }
                    })
                    .setCancelable(false)
                    .show();
            return true;
        }
        new AlertDialog.Builder(activity)
                .setTitle("Enable crash diagnostic?")
                .setMessage("Record one uncaught UltraLink error on this phone, so you can view it "
                        + "after reopening the app. The report stays in this app's private cache and "
                        + "is not sent automatically. It may contain private details. "
                        + "Use only if your device administrator permits it.")
                .setPositiveButton("Enable", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) {
                        if (arm(activity)) {
                            toast(activity, "Recording on. Reproduce the crash, then reopen UltraLink.");
                        } else {
                            toast(activity, "Could not enable crash recording.");
                        }
                        continueOriginalLaunch(activity);
                    }
                })
                .setNegativeButton("Not now", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) {
                        continueOriginalLaunch(activity);
                    }
                })
                .setCancelable(false)
                .show();
        return true;
    }

    private static void showUnreadableReport(final Activity activity) {
        new AlertDialog.Builder(activity)
                .setTitle("Crash report unavailable")
                .setMessage("The local diagnostic report could not be read. You may delete only "
                        + "the diagnostic files and try again.")
                .setPositiveButton("Delete report", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) {
                        if (deleteDiagnosticFiles(activity)) {
                            activity.finish();
                        } else {
                            toast(activity, "Could not delete the diagnostic report.");
                            showLauncher(activity);
                        }
                    }
                })
                .setNegativeButton("Close", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) {
                        activity.finish();
                    }
                })
                .setCancelable(false)
                .show();
    }

    private static File diagnosticFile(Context context, String name) {
        File cache = context.getCacheDir();
        if (cache == null) throw new IllegalStateException("App cache is unavailable");
        return new File(cache, name);
    }

    private static boolean arm(Context context) {
        synchronized (LOCK) {
            try {
                File marker = diagnosticFile(context, ARMED);
                return marker.createNewFile() || marker.isFile();
            } catch (IOException | RuntimeException error) {
                return false;
            }
        }
    }

    private static void recordIfArmed(Context context, Thread thread, Throwable error) throws IOException {
        synchronized (LOCK) {
            File marker = diagnosticFile(context, ARMED);
            File report = diagnosticFile(context, REPORT);
            if (!marker.isFile() || report.exists()) return;
            String model = Build.MANUFACTURER + " " + Build.MODEL;
            String version = Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")";
            String text = CrashReportFormatter.format(model, version,
                    thread != null ? thread.getName() : "unknown", error);
            byte[] bytes = text.getBytes(UTF8);
            if (bytes.length > MAX_REPORT_BYTES) throw new IOException("Diagnostic report too large");
            File temporary = diagnosticFile(context, TEMP);
            try {
                FileOutputStream out = new FileOutputStream(temporary);
                try {
                    out.write(bytes);
                    out.flush();
                    out.getFD().sync();
                } finally {
                    out.close();
                }
                if (!temporary.renameTo(report)) throw new IOException("Could not save diagnostic report");
                // Disarm after the first saved exception. A saved report is never overwritten.
                marker.delete();
            } finally {
                if (temporary.exists()) temporary.delete();
            }
        }
    }

    private static String readReport(File report) throws IOException {
        if (report.length() > MAX_REPORT_BYTES) throw new IOException("Diagnostic report too large");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        FileInputStream in = new FileInputStream(report);
        try {
            byte[] buffer = new byte[1024];
            int count;
            while ((count = in.read(buffer)) != -1) {
                if (out.size() + count > MAX_REPORT_BYTES) throw new IOException("Diagnostic report too large");
                out.write(buffer, 0, count);
            }
        } finally {
            in.close();
        }
        return new String(out.toByteArray(), UTF8);
    }

    private static boolean deleteDiagnosticFiles(Context context) {
        synchronized (LOCK) {
            try {
                boolean ok = true;
                for (String name : new String[]{REPORT, ARMED, TEMP}) {
                    File file = diagnosticFile(context, name);
                    if (file.exists() && !file.delete()) ok = false;
                }
                return ok;
            } catch (RuntimeException error) {
                return false;
            }
        }
    }

    private static void continueOriginalLaunch(Activity activity) {
        try {
            // Injected into this exact launcher by the diagnostic build; retains its original launch code.
            activity.getClass().getMethod("arenaContinueLaunch").invoke(activity);
        } catch (InvocationTargetException error) {
            Throwable cause = error.getCause();
            if (cause instanceof RuntimeException) throw (RuntimeException) cause;
            if (cause instanceof Error) throw (Error) cause;
            throw new RuntimeException(cause);
        } catch (Exception error) {
            toast(activity, "Could not open UltraLink from the diagnostic screen.");
            activity.finish();
        }
    }

    private static void toast(Context context, String text) {
        Toast.makeText(context, text, Toast.LENGTH_LONG).show();
    }
}
