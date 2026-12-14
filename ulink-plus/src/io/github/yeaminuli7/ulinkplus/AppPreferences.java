package io.github.yeaminuli7.ulinkplus;

import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.List;

/** Local settings and a bounded list of data-channel connections. No messages are persisted. */
public final class AppPreferences {
    public static final int OUT_ANYONE = 0;
    public static final int OUT_PAIRED = 1;
    public static final int IN_ANYONE = 0;
    public static final int IN_PAIRED = 1;
    public static final int IN_NOBODY = 2;
    private static final int HISTORY_LIMIT = 50;
    private final SharedPreferences preferences;

    public AppPreferences(SharedPreferences preferences) {
        if (preferences == null) throw new IllegalArgumentException();
        this.preferences = preferences;
    }

    public String name() {
        try { return WireProtocol.normalizeName(preferences.getString("name", WireProtocol.DISPLAY_NAME)); }
        catch (IllegalArgumentException e) { return WireProtocol.DISPLAY_NAME; }
    }
    public void setName(String name) {
        preferences.edit().putString("name", WireProtocol.normalizeName(name)).apply();
    }
    public boolean dark() { return preferences.getBoolean("dark", false); }
    public void setDark(boolean value) { preferences.edit().putBoolean("dark", value).apply(); }
    public String language() {
        String value = preferences.getString("language", "en");
        return AppText.isSupported(value) ? value : "en";
    }
    public void setLanguage(String value) {
        if (!AppText.isSupported(value)) throw new IllegalArgumentException("Unsupported language");
        preferences.edit().putString("language", value).apply();
    }
    public int outgoing() {
        int value = preferences.getInt("outgoing", OUT_ANYONE);
        return value == OUT_PAIRED ? value : OUT_ANYONE;
    }
    public void setOutgoing(int value) {
        if (value != OUT_ANYONE && value != OUT_PAIRED) throw new IllegalArgumentException();
        preferences.edit().putInt("outgoing", value).apply();
    }
    public int incoming() {
        int value = preferences.getInt("incoming", IN_ANYONE);
        return value >= IN_ANYONE && value <= IN_NOBODY ? value : IN_ANYONE;
    }
    public void setIncoming(int value) {
        if (value < IN_ANYONE || value > IN_NOBODY) throw new IllegalArgumentException();
        preferences.edit().putInt("incoming", value).apply();
    }

    public static final class Contact {
        public final String address;
        public final String name;
        public final long connectedAt;
        Contact(String address, String name, long connectedAt) {
            this.address = address;
            this.name = name;
            this.connectedAt = connectedAt;
        }
    }

    public List<Contact> history() {
        int count = Math.max(0, Math.min(HISTORY_LIMIT, preferences.getInt("history.count", 0)));
        List<Contact> result = new ArrayList<Contact>();
        for (int i = 0; i < count; i++) {
            String prefix = "history." + i + ".";
            String address = preferences.getString(prefix + "address", "");
            String name = preferences.getString(prefix + "name", "");
            if (address == null || address.trim().isEmpty()) continue;
            result.add(new Contact(address, safeName(name, address), preferences.getLong(prefix + "time", 0)));
        }
        return result;
    }

    /** Call only after both data streams have opened; invitations are not history. */
    public void recordConnection(String address, String name, long time) {
        if (address == null || address.trim().isEmpty()) return;
        List<Contact> previous = history();
        List<Contact> updated = new ArrayList<Contact>();
        updated.add(new Contact(address, safeName(name, address), time));
        for (Contact item : previous) {
            if (!address.equalsIgnoreCase(item.address) && updated.size() < HISTORY_LIMIT) updated.add(item);
        }
        writeHistory(updated);
    }

    public void clearHistory() { writeHistory(new ArrayList<Contact>()); }

    private void writeHistory(List<Contact> contacts) {
        SharedPreferences.Editor editor = preferences.edit();
        editor.putInt("history.count", contacts.size());
        for (int i = 0; i < HISTORY_LIMIT; i++) {
            String prefix = "history." + i + ".";
            if (i < contacts.size()) {
                Contact item = contacts.get(i);
                editor.putString(prefix + "address", item.address);
                editor.putString(prefix + "name", item.name);
                editor.putLong(prefix + "time", item.connectedAt);
            } else {
                editor.remove(prefix + "address").remove(prefix + "name").remove(prefix + "time");
            }
        }
        editor.apply();
    }

    private static String safeName(String name, String fallback) {
        if (name == null || name.trim().isEmpty()) return fallback;
        StringBuilder value = new StringBuilder();
        String trimmed = name.trim();
        for (int i = 0; i < trimmed.length() && value.length() < 80; i++) {
            char c = trimmed.charAt(i);
            value.append(Character.isISOControl(c) ? ' ' : c);
        }
        return value.toString();
    }
}
