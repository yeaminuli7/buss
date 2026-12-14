package com.arena.ultralink.repeat;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

/** Small, local-only diagnostic for an add-on that could not be attached. */
public final class RepeatInstallFailure {
    private static final String TAG = "UltraLinkRepeatPatch";

    private RepeatInstallFailure() { }

    /** Also callable by the smali hook if RepeatPatch itself could not be loaded. */
    public static void showHookFailure(Activity activity, Throwable error) {
        show(activity, "hook", error);
    }

    /** Never include the error message, a stack trace, draft text, or peer data. */
    public static void show(final Activity activity, String stage, Throwable error) {
        try {
            if (activity == null || activity.isFinishing()) {
                return;
            }
            String kind = error == null ? "missing" : error.getClass().getSimpleName();
            final String code = stage + ":" + kind;
            Log.w(TAG, "Repeat install failed (" + code + ")");
            new Handler(Looper.getMainLooper()).post(new Runnable() {
                @Override public void run() {
                    try {
                        if (activity.isFinishing()) {
                            return;
                        }
                        new AlertDialog.Builder(activity)
                                .setTitle("Repeat could not be added")
                                .setMessage("Diagnostic code: " + code
                                        + "\nNo repeat messages were started. You can share this code "
                                        + "to help troubleshoot. No report was sent automatically.")
                                .setPositiveButton("OK", null)
                                .create().show();
                    } catch (Throwable ignored) {
                        // Keep the original chat usable even if a dialog cannot be shown.
                    }
                }
            });
        } catch (Throwable ignored) {
            // Reporting a failure must not cause another one.
        }
    }
}
