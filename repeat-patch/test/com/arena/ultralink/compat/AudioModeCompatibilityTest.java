package com.arena.ultralink.compat;

public final class AudioModeCompatibilityTest {
    public static void main(String[] args) {
        String reported = "No direct method <init>()V in class "
                + "Lcom/transsion/os/audio/IAudioModeChangeListener$Stub; or its super classes "
                + "(declaration appears in the vendor framework)";
        check(AudioModeCompatibility.isReportedMissingConstructor(new NoSuchMethodError(reported)),
                "reported constructor failure must be recognized");
        check(!AudioModeCompatibility.isReportedMissingConstructor(null), "null error must not be suppressed");
        check(!AudioModeCompatibility.isReportedMissingConstructor(new NoSuchMethodError()),
                "missing message must not be suppressed");
        check(!AudioModeCompatibility.isReportedMissingConstructor(new NoSuchMethodError("<init>()V")),
                "unrelated missing constructor must not be suppressed");
        check(!AudioModeCompatibility.isReportedMissingConstructor(new NoSuchMethodError(
                "No direct method <init>(I)V in class Lcom/transsion/os/audio/IAudioModeChangeListener$Stub;")),
                "a different constructor must not be suppressed");
        check(!AudioModeCompatibility.isReportedMissingConstructor(new NoSuchMethodError(
                "No direct method other()V in class Lcom/transsion/os/audio/IAudioModeChangeListener$Stub;")),
                "a different method must not be suppressed");
        check(!AudioModeCompatibility.isReportedMissingConstructor(new NoSuchMethodError(
                "No direct method <init>()V in class Lcom/other/IAudioModeChangeListener$Stub;")),
                "a different class must not be suppressed");
        System.out.println("AudioModeCompatibilityTest passed");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
