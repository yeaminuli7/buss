package io.github.yeaminuli7.ulinkplus;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** User-selected, offline translations. English is the default, regardless of system locale. */
public final class AppText {
    private static final Map<String,Integer> KEY_INDEX = new HashMap<String,Integer>();
    static { for (int i = 0; i < CatalogData.KEYS.length; i++) KEY_INDEX.put(CatalogData.KEYS[i], i); }
    private final int language;

    public AppText(String code) {
        int found = 0;
        for (int i = 0; i < CatalogData.CODES.length; i++) if (CatalogData.CODES[i].equals(code)) found = i;
        language = found;
    }
    public static boolean isSupported(String code) {
        if (code == null) return false;
        for (String value : CatalogData.CODES) if (value.equals(code)) return true;
        return false;
    }
    public static String[] codes() { return CatalogData.CODES.clone(); }
    public static String[] languageNames() { return CatalogData.LABELS.clone(); }
    public static String languageName(String code) {
        for (int i = 0; i < CatalogData.CODES.length; i++) if (CatalogData.CODES[i].equals(code)) return CatalogData.LABELS[i];
        return CatalogData.LABELS[0];
    }
    public boolean rtl() { return "ar".equals(CatalogData.CODES[language]) || "ur".equals(CatalogData.CODES[language]); }
    public Locale locale() { return new Locale(CatalogData.CODES[language]); }
    public String get(String key) {
        Integer index = KEY_INDEX.get(key);
        if (index == null) throw new IllegalArgumentException("Missing text key: " + key);
        return CatalogData.TEXT[language][index.intValue()];
    }
    public String format(String key, Object... args) { return String.format(locale(), get(key), args); }

    /**
     * BluetoothSession deliberately keeps protocol diagnostics independent of
     * Android UI. Map its stable English messages to translated, actionable
     * categories while retaining a parenthesized platform error, if present.
     */
    public String diagnostic(String text) {
        if (text == null || text.isEmpty()) return get("error");
        String key = diagnosticKey(text);
        String detail = "";
        int open = text.indexOf(" (");
        if (open >= 0 && text.endsWith(")")) detail = text.substring(open);
        if (detail.isEmpty() && (text.startsWith("Bluetooth operation failed: ")
                || text.startsWith("Could not check Bluetooth search: "))) {
            String platformDetail = text.substring(text.indexOf(": ") + 2).trim();
            if (!platformDetail.isEmpty()) detail = " (" + platformDetail + ")";
        }
        if (key == null) return get("error") + "\n" + text;
        return get(key) + detail;
    }

    private static boolean starts(String value, String... prefixes) {
        for (String prefix : prefixes) if (value.startsWith(prefix)) return true;
        return false;
    }
    static String diagnosticKey(String v) {
        if (starts(v, "Turn on Ulink+ to get started.", "Ulink+ is off.")) return "off";
        if (starts(v, "Bluetooth is not available", "Bluetooth is unavailable")) return "bluetooth_unavailable";
        if (starts(v, "Bluetooth is off", "Bluetooth was not enabled")) return "bluetooth_off";
        if (starts(v, "Bluetooth permission", "Permission denied")) return "permission_denied";
        if (starts(v, "Turn on Ulink+ first")) return "power_first";
        if (starts(v, "Connect first", "Connection is no longer active", "That connection is no longer active")) return "connection_required";
        if (starts(v, "Choose a device first")) return "choose_device";
        if (starts(v, "Pair this device first", "This device is no longer paired. Pair")) return "pair_required";
        if (starts(v, "Change incoming access")) return "change_access";
        if (starts(v, "Connection stopped because access changed")) return "access_changed";
        if (starts(v, "Search is already running")) return "search_already";
        if (starts(v, "Searching nearby")) return "search_started";
        if (starts(v, "Search complete")) return "search_complete";
        if (starts(v, "No devices found")) return "search_empty";
        if (starts(v, "Search did not start")) return "search_failed";
        if (starts(v, "Stopping Bluetooth search")) return "search_stopping";
        if (starts(v, "Could not stop Bluetooth search", "Bluetooth search is still running", "Could not check Bluetooth search")) return "search_wait";
        if (starts(v, "Paired devices are shown")) return "paired_list";
        if (starts(v, "No paired devices")) return "paired_empty";
        if (starts(v, "Pairing requested")) return "pair_started";
        if (starts(v, "Paired. You can")) return "pair_success";
        if (starts(v, "Pairing is already")) return "pair_progress";
        if (starts(v, "This device is already paired")) return "pair_already";
        if (starts(v, "Pairing could not start")) return "pair_failed";
        if (starts(v, "The device is no longer paired", "Device is no longer paired")) return "pair_lost";
        if (starts(v, "Discoverability was allowed")) return "discover_allowed";
        if (starts(v, "Discoverability was not")) return "discover_denied";
        if (starts(v, "Ready for outgoing")) return "outgoing_ready";
        if (starts(v, "Opening the control")) return "connecting_control";
        if (starts(v, "Opening the invitation listener")) return "opening_listener";
        if (starts(v, "Listening for an invitation")) return "listening";
        if (starts(v, "Control connected. Sending")) return "sending_invite";
        if (starts(v, "Control connected. Waiting")) return "waiting_invite";
        if (starts(v, "Invitation sent")) return "waiting_reply";
        if (starts(v, "Invitation accepted", "Preparing the data listener")) return "connecting_data";
        if (starts(v, "Connected. Check")) return "data_connected";
        if (starts(v, "Could not create a control socket")) return "control_create_failed";
        if (starts(v, "Could not open the control connection")) return "control_failed";
        if (starts(v, "Control connected, but the invitation could not")) return "invite_send_failed";
        if (starts(v, "The invitation response failed")) return "invite_reply_failed";
        if (starts(v, "The other phone declined", "Invitation declined")) return "invite_declined";
        if (starts(v, "The other phone cancelled")) return "invite_cancelled";
        if (starts(v, "Control closed before")) return "control_closed";
        if (starts(v, "Invitation listener stopped")) return "listener_failed";
        if (starts(v, "Data listener failed", "Data connection failed", "Data channel ended", "The peer device is unavailable", "Bluetooth connection failed")) return "data_failed";
        if (starts(v, "The data channel closed", "The other phone disconnected")) return "data_closed";
        if (starts(v, "Blocked a connection", "Invitation blocked")) return "blocked";
        if (starts(v, "Voice calls are not supported", "Voice calling is not supported", "A voice request")) return "unsupported_voice";
        if (starts(v, "Bluetooth write failed", "Injected write failure", "Socket closed")) return "write_failed";
        if (starts(v, "Control connection timed out")) return "control_timeout";
        if (starts(v, "Sending the invitation timed out", "No invitation response", "Control connected, but no invitation", "The invitation timed out")) return "invite_timeout";
        if (starts(v, "Data connection timed out")) return "data_timeout";
        if (starts(v, "Peer sent version")) return "version_notice";
        if (starts(v, "Enter a message first")) return "invalid_message";
        if (starts(v, "Message is too long")) return "message_too_long";
        if (starts(v, "Name must", "Name cannot")) return "invalid_name";
        if (starts(v, "Sender is busy", "Count must")) return "sender_busy";
        if (starts(v, "Peer sent non-text", "Peer sent malformed")) return "peer_invalid";
        if (starts(v, "Unknown device")) return "unknown_device";
        if (starts(v, "Bluetooth operation failed", "Bluetooth settings are unavailable", "This saved Bluetooth device is unavailable")) return "error";
        return null;
    }
}
