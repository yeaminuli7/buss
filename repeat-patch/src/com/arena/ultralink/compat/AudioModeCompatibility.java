package com.arena.ultralink.compat;

/** Identifies the one framework ABI error observed in the opt-in device report. */
public final class AudioModeCompatibility {
    private static final String MISSING_CONSTRUCTOR =
            "No direct method <init>()V in class "
            + "Lcom/transsion/os/audio/IAudioModeChangeListener$Stub;";

    private AudioModeCompatibility() {}

    /** Do not suppress any other linkage error or an ambiguous/empty message. */
    public static boolean isReportedMissingConstructor(NoSuchMethodError error) {
        if (error == null) return false;
        String message = error.getMessage();
        return message != null && message.contains(MISSING_CONSTRUCTOR);
    }
}
