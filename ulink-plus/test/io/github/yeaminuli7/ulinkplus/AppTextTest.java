package io.github.yeaminuli7.ulinkplus;

import java.util.HashSet;
import java.util.Set;

/** Translation catalog, formatting and diagnostic mapping; host JVM only. */
public final class AppTextTest {
    private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
    public static void main(String[] args) {
        String[] codes = AppText.codes();
        check(codes.length >= 10 && codes[0].equals("en"), "English first, many languages");
        check(codes.length == AppText.languageNames().length, "labels match languages");
        Set<String> unique = new HashSet<String>();
        for (String code : codes) {
            check(unique.add(code) && AppText.isSupported(code), "unique supported " + code);
            AppText text = new AppText(code);
            for (String key : CatalogData.KEYS) check(!text.get(key).trim().isEmpty(), code + "/" + key);
            check(text.rtl() == (code.equals("ar") || code.equals("ur")), "RTL " + code);
            String confirmation = text.format("repeat_confirm_body", "COUNT", "SECONDS");
            check(confirmation.contains("COUNT") && confirmation.contains("SECONDS"), "format " + code);
            check(text.format("progress_error", "A", "B", "C").contains("C"), "progress format " + code);
            if (!code.equals("en")) check(!text.get("off").equals("Off"), "translated state " + code);
        }
        check(new AppText("invalid").get("off").equals("Off") && !AppText.isSupported(null), "fallback");
        codes[0] = "changed";
        check(AppText.codes()[0].equals("en"), "defensive copy");
        String[][] cases = {
            {"Turn on Ulink+ to get started.", "off"},
            {"Bluetooth is not available on this phone.", "bluetooth_unavailable"},
            {"Bluetooth was not enabled.", "bluetooth_off"},
            {"Permission denied. Allow it in app settings.", "permission_denied"},
            {"Turn on Ulink+ first.", "power_first"},
            {"Connect first.", "connection_required"},
            {"Choose a device first.", "choose_device"},
            {"Pair this device first, or change outgoing access.", "pair_required"},
            {"Change incoming access first.", "change_access"},
            {"Connection stopped because access changed.", "access_changed"},
            {"Search is already running.", "search_already"},
            {"Searching nearby. Paired devices may also appear.", "search_started"},
            {"Search complete. Choose the other phone below.", "search_complete"},
            {"No devices found. Check Bluetooth and try again.", "search_empty"},
            {"Search did not start. Check Bluetooth, permissions and Location settings.", "search_failed"},
            {"Stopping Bluetooth search before connecting…", "search_stopping"},
            {"Bluetooth search is still running. Wait a moment and try again.", "search_wait"},
            {"Paired devices are shown below.", "paired_list"},
            {"No paired devices. Search nearby.", "paired_empty"},
            {"Pairing requested. Confirm the prompts on both phones.", "pair_started"},
            {"Paired. You can try connecting now.", "pair_success"},
            {"Pairing is already in progress.", "pair_progress"},
            {"This device is already paired.", "pair_already"},
            {"Pairing could not start. Try Android Bluetooth settings.", "pair_failed"},
            {"The device is no longer paired; the connection was closed.", "pair_lost"},
            {"Discoverability was allowed for a short time.", "discover_allowed"},
            {"Discoverability was not enabled.", "discover_denied"},
            {"Ready for outgoing connections.", "outgoing_ready"},
            {"Opening the control connection…", "connecting_control"},
            {"Opening the invitation listener…", "opening_listener"},
            {"Listening for an invitation.", "listening"},
            {"Control connected. Sending invitation…", "sending_invite"},
            {"Control connected. Waiting for an invitation…", "waiting_invite"},
            {"Invitation sent. Accept it on the other phone.", "waiting_reply"},
            {"Invitation accepted. Connecting the data channel…", "connecting_data"},
            {"Connected. Check the other phone for delivery.", "data_connected"},
            {"Could not create a control socket.", "control_create_failed"},
            {"Could not open the control connection. (ret: -1)", "control_failed"},
            {"Control connected, but the invitation could not be sent.", "invite_send_failed"},
            {"The invitation response failed.", "invite_reply_failed"},
            {"The other phone declined the invitation.", "invite_declined"},
            {"The other phone cancelled or closed the invitation.", "invite_cancelled"},
            {"Control closed before acceptance.", "control_closed"},
            {"Invitation listener stopped.", "listener_failed"},
            {"Bluetooth connection failed or permission was revoked.", "data_failed"},
            {"Data connection failed. UltraLink compatibility is not confirmed.", "data_failed"},
            {"The data channel closed.", "data_closed"},
            {"Blocked a connection from an unpaired device.", "blocked"},
            {"A voice request was declined.", "unsupported_voice"},
            {"Bluetooth write failed.", "write_failed"},
            {"Control connection timed out.", "control_timeout"},
            {"No invitation response.", "invite_timeout"},
            {"Data connection timed out.", "data_timeout"},
            {"Peer sent version information.", "version_notice"},
            {"Enter a message first.", "invalid_message"},
            {"Message is too long.", "message_too_long"},
            {"Name cannot contain control characters.", "invalid_name"},
            {"Sender is busy or closed.", "sender_busy"},
        };
        AppText bn = new AppText("bn");
        for (String[] pair : cases) {
            check(pair[1].equals(AppText.diagnosticKey(pair[0])), "diagnostic key: " + pair[0]);
            check(bn.diagnostic(pair[0]).startsWith(bn.get(pair[1])), "localized diagnostic " + pair[1]);
        }
        check(bn.diagnostic("Could not open the control connection. (ret: -1)").contains("ret: -1"), "keep platform detail");
        check(bn.diagnostic("Bluetooth operation failed: stack problem").contains("stack problem"), "keep operation detail");
        check(bn.diagnostic("Unknown platform failure").contains("Unknown platform failure"), "unknown details preserved");
        System.out.println("AppTextTest: PASS (offline catalog and host locale)");
    }
}
