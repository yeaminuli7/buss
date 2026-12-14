package io.github.yeaminuli7.ulinkplus;

import android.content.Context;
import java.util.List;

/** Settings/history tests use an in-memory fake SharedPreferences, not Android storage. */
public final class AppPreferencesTest {
    private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
    public static void main(String[] args) {
        Context.clearPreferences();
        Context context = new Context();
        AppPreferences prefs = new AppPreferences(context.getSharedPreferences("test", 0));
        check(prefs.name().equals("Ulink+") && !prefs.dark() && prefs.language().equals("en"), "defaults");
        check(prefs.outgoing() == AppPreferences.OUT_ANYONE && prefs.incoming() == AppPreferences.IN_ANYONE, "access defaults");
        prefs.setName("  Alex  ");
        prefs.setDark(true);
        prefs.setLanguage("bn");
        prefs.setOutgoing(AppPreferences.OUT_PAIRED);
        prefs.setIncoming(AppPreferences.IN_NOBODY);
        AppPreferences restored = new AppPreferences(context.getSharedPreferences("test", 0));
        check(restored.name().equals("Alex") && restored.dark() && restored.language().equals("bn"), "saved profile, theme and language");
        try { restored.setLanguage("xx"); throw new AssertionError("unsupported language"); }
        catch (IllegalArgumentException expected) { }
        check(restored.language().equals("bn"), "invalid language must not overwrite");
        context.getSharedPreferences("test", 0).edit().putString("language", "invalid").apply();
        check(restored.language().equals("en"), "unknown saved language falls back to English");
        restored.setLanguage("bn");
        check(restored.outgoing() == AppPreferences.OUT_PAIRED && restored.incoming() == AppPreferences.IN_NOBODY, "saved restrictions");
        try { restored.setName("  "); throw new AssertionError("blank name"); }
        catch (IllegalArgumentException expected) { }
        try { restored.setName("one\ntwo"); throw new AssertionError("control in name"); }
        catch (IllegalArgumentException expected) { }
        check(restored.name().equals("Alex"), "invalid name must not overwrite");
        check(restored.history().isEmpty(), "no invented history");
        restored.recordConnection("AA:01", "First", 10);
        restored.recordConnection("AA:02", "Second", 20);
        restored.recordConnection("aa:01", "Renamed", 30);
        List<AppPreferences.Contact> items = restored.history();
        check(items.size() == 2 && items.get(0).name.equals("Renamed") && items.get(0).connectedAt == 30, "deduplicated recent first");
        for (int i = 0; i < 60; i++) restored.recordConnection("device-" + i, "Name " + i, i);
        items = restored.history();
        check(items.size() == 50 && items.get(0).address.equals("device-59") && items.get(49).address.equals("device-10"), "bounded history");
        restored.clearHistory();
        check(restored.history().isEmpty() && restored.name().equals("Alex") && restored.dark() && restored.language().equals("bn"), "clear only history");
        System.out.println("AppPreferencesTest: PASS (host storage fake)");
    }
}
