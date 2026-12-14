package io.github.yeaminuli7.ulinkplus;

import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.util.Locale;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/** UI/lifecycle tests use host fakes; these do not run Android or a Bluetooth radio. */
public final class MainActivitySmokeTest {
    private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
    private static View find(View root, Class<?> kind, String text) {
        if (kind.isInstance(root) && (text == null || (root instanceof TextView
                && ((TextView) root).getText().toString().equals(text)))) return root;
        if (root instanceof ViewGroup) for (View child : ((ViewGroup) root).children) {
            View result = find(child, kind, text);
            if (result != null) return result;
        }
        return null;
    }
    private static Button button(Activity a, String text) {
        View v = find(a.content, Button.class, text);
        check(v != null, "missing button " + text);
        return (Button) v;
    }
    private static View tagged(Activity app, String tag) {
        View result = app.content.findViewWithTag(tag);
        check(result != null, "missing view " + tag);
        return result;
    }
    private static void tap(Activity app, String tag) {
        check(tagged(app, tag).performClick(), "view not clickable " + tag);
    }
    private static void collectTags(View view, List<String> tags) {
        if (view.getTag() instanceof String) tags.add((String) view.getTag());
        if (view instanceof ViewGroup) for (View child : ((ViewGroup) view).children) collectTags(child, tags);
    }
    private static int languageIndex(String code) {
        String[] codes = AppText.codes();
        for (int i = 0; i < codes.length; i++) if (codes[i].equals(code)) return i;
        throw new AssertionError("missing language " + code);
    }
    private static void drainUntil(BooleanCheck condition, String message) throws Exception {
        long end = System.currentTimeMillis() + 5000;
        while (System.currentTimeMillis() < end) {
            Looper.drain();
            if (condition.get()) return;
            Thread.sleep(10);
        }
        Looper.drain();
        check(condition.get(), message);
    }
    interface BooleanCheck { boolean get(); }

    public static void main(String[] args) throws Exception {
        testLanguageSelectionAndRtl();
        testSettingsHistoryDiscoveryAndChat();
        testFailedConnectionHasNoHistory();
        testLegacyScanPairAndLifecycle();
        testPermissionSystemActivityLifecycle();
        testDiscoverabilitySystemActivityLifecycle();
        System.out.println("MainActivitySmokeTest: PASS (host UI fakes, not Android)");
    }

    private static void testLanguageSelectionAndRtl() {
        Locale previous = Locale.getDefault();
        try {
            Locale.setDefault(Locale.FRENCH);
            Context.clearPreferences(); Looper.reset(); Build.VERSION.SDK_INT = 35;
            BluetoothAdapter.setDefaultAdapter(new BluetoothAdapter("LANG"));
            MainActivity app = new MainActivity(); app.onCreate(null); app.onStart();
            check(find(app.content, TextView.class, "Off") != null, "English default must ignore system locale");
            check(tagged(app, "power").contentDescription.toString().equals("Turn Ulink+ on"), "accessible power description");
            check(tagged(app, "power").getLayoutParams().width >= 120, "large home power control");
            List<String> order = new ArrayList<String>(); collectTags(app.content, order);
            check(order.indexOf("settings") < order.indexOf("power")
                    && order.indexOf("power") < order.indexOf("outgoing")
                    && order.indexOf("outgoing") < order.indexOf("incoming")
                    && order.indexOf("incoming") < order.indexOf("history")
                    && order.indexOf("history") < order.indexOf("search"), "requested simple home layout order");
            tap(app, "settings"); tap(app, "settings_language");
            check(AlertDialog.latest.items.length >= 10, "many languages available");
            AlertDialog.latest.choose(languageIndex("bn"));
            check(find(app.content, TextView.class, "ভাষা") != null, "settings changes to Bengali immediately");
            tap(app, "back");
            check(find(app.content, TextView.class, "কাছাকাছি ডিভাইস") != null, "home is translated");
            check(tagged(app, "power").contentDescription.toString().equals("Ulink+ চালু করুন"), "translated accessibility");
            check(app.content.getLayoutDirection() == View.LAYOUT_DIRECTION_LTR, "Bengali uses LTR");
            tap(app, "settings"); tap(app, "settings_language"); AlertDialog.latest.choose(languageIndex("ar"));
            check(app.content.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL, "Arabic layout direction");
            check(find(app.content, TextView.class, "اللغة") != null, "Arabic settings");
            tap(app, "settings_theme");
            check(AlertDialog.latest.getWindow().getDecorView().getLayoutDirection() == View.LAYOUT_DIRECTION_RTL, "RTL dialogs");
            AlertDialog.latest.choose(1);
            app.onStop(); app.onDestroy();
            MainActivity reopened = new MainActivity(); reopened.onCreate(null); reopened.onStart();
            check(reopened.content.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL, "RTL restored");
            check(find(reopened.content, TextView.class, "متوقف") != null, "language persisted after restart");
            check(new AppPreferences(reopened.getSharedPreferences("ulink_plus", 0)).dark(), "theme survives language change");
            tap(reopened, "incoming");
            check(AlertDialog.latest.getWindow().getDecorView().getLayoutDirection() == View.LAYOUT_DIRECTION_RTL, "RTL access dialog");
            AlertDialog.latest.choose(2);
            check(new AppPreferences(reopened.getSharedPreferences("ulink_plus", 0)).incoming() == AppPreferences.IN_NOBODY, "translated access control works");
            tap(reopened, "settings"); tap(reopened, "settings_language"); AlertDialog.latest.choose(languageIndex("en"));
            check(reopened.content.getLayoutDirection() == View.LAYOUT_DIRECTION_LTR, "switch back to LTR");
            tap(reopened, "back");
            check(find(reopened.content, TextView.class, "Off") != null, "English restored");
            reopened.onStop(); reopened.onDestroy();
        } finally { Locale.setDefault(previous); }
    }

    private static void testSettingsHistoryDiscoveryAndChat() throws Exception {
        Context.clearPreferences(); Looper.reset(); Build.VERSION.SDK_INT = 35;
        BluetoothAdapter peerAdapter = new BluetoothAdapter("AA");
        final AtomicInteger received = new AtomicInteger();
        final AtomicReference<String> body = new AtomicReference<String>();
        final AtomicReference<String> invitationName = new AtomicReference<String>();
        final CountDownLatch listening = new CountDownLatch(1);
        final BluetoothSession[] peer = new BluetoothSession[1];
        peer[0] = new BluetoothSession(peerAdapter, new BluetoothSession.Listener() {
            public void state(long id, String text, boolean connected) { if (text.startsWith("Listening for")) listening.countDown(); }
            public void dataConnected(long id, String address, String name) { }
            public void invitation(long id, String name, String address) { invitationName.set(name); peer[0].acceptInvitation(id); }
            public void received(long id, String json) { body.set(json); received.incrementAndGet(); }
            public void notice(long id, String text) { }
        });
        peer[0].listen();
        check(listening.await(5, TimeUnit.SECONDS), "peer listener");

        BluetoothAdapter local = new BluetoothAdapter("BB");
        BluetoothDevice device = local.getDevice("AA");
        device.setName("Infinix");
        local.addBonded(device);
        BluetoothAdapter.setDefaultAdapter(local);
        final MainActivity app = new MainActivity();
        app.onCreate(null); app.onStart();
        check(app.receiverFlags == 2, "modern receiver must specify export policy");
        check(find(app.content, TextView.class, "No recent contacts yet") != null, "initial history empty");
        tap(app, "settings");
        tap(app, "settings_name");
        AlertDialog nameDialog = AlertDialog.latest;
        EditText name = (EditText) find(nameDialog.view, EditText.class, null);
        name.setText("Alex");
        nameDialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        tap(app, "settings_theme");
        AlertDialog.latest.choose(1);
        check(find(app.content, TextView.class, "Dark") != null, "theme choice");
        tap(app, "back");
        tap(app, "outgoing"); AlertDialog.latest.choose(1);
        tap(app, "incoming"); AlertDialog.latest.choose(2);
        AppPreferences stored = new AppPreferences(app.getSharedPreferences("ulink_plus", 0));
        check(stored.name().equals("Alex") && stored.dark(), "name and theme persisted");
        check(stored.outgoing() == AppPreferences.OUT_PAIRED && stored.incoming() == AppPreferences.IN_NOBODY, "access persisted");

        tap(app, "power");
        check(app.requestedPermissions.length == 1 && app.requestedPermissions[0].equals("android.permission.BLUETOOTH_CONNECT"), "power requests connect permission");
        app.grant("android.permission.BLUETOOTH_CONNECT");
        app.onRequestPermissionsResult(app.permissionRequest, app.requestedPermissions, new int[]{0});
        Looper.drain();
        try {
            BluetoothSocket unwanted = peerAdapter.getDevice("BB").createInsecureRfcommSocketToServiceRecord(WireProtocol.AWAIT_UUID);
            unwanted.connect(); throw new AssertionError("No one must not open an invitation listener");
        } catch (IOException expected) { }
        button(app, "Show paired devices").performClick();
        check(tagged(app, "device:AA") != null, "paired list");
        tap(app, "device:AA");
        AlertDialog.latest.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        check(app.requestedPermissions.length == 1 && app.requestedPermissions[0].equals("android.permission.BLUETOOTH_SCAN"), "connecting asks for permission to stop discovery");
        app.grant("android.permission.BLUETOOTH_SCAN");
        local.startDiscovery();
        final CountDownLatch gateEntered = new CountDownLatch(1), gateRelease = new CountDownLatch(1);
        BluetoothSocket.gate("BB", WireProtocol.DATA_UUID, gateEntered, gateRelease);
        app.onRequestPermissionsResult(app.permissionRequest, app.requestedPermissions, new int[]{0});
        Thread.sleep(120);
        check(invitationName.get() == null, "must wait for discovery-finished before connecting");
        app.broadcast(new Intent(BluetoothAdapter.ACTION_DISCOVERY_FINISHED));
        check(gateEntered.await(5, TimeUnit.SECONDS), "data connection did not begin");
        check(stored.history().isEmpty(), "invitation alone must not add history");
        check("Alex".equals(invitationName.get()), "configured name sent in invitation");
        gateRelease.countDown(); BluetoothSocket.clearGate();
        drainUntil(new BooleanCheck() { public boolean get(){return find(app.content, Button.class, "Send") != null && button(app,"Send").isEnabled();} }, "chat did not open");
        check(stored.history().size() == 1 && stored.history().get(0).address.equals("AA"), "only data connection adds contact");
        EditText message = (EditText) find(app.content, EditText.class, null);
        message.setText("hello");
        button(app, "Send").performClick();
        drainUntil(new BooleanCheck() { public boolean get(){return received.get() >= 1;} }, "single send");
        check(body.get().contains("hello") && body.get().contains("Alex"), "message contains text and configured name");
        drainUntil(new BooleanCheck() { public boolean get(){return button(app,"Repeat").isEnabled();} }, "sender idle");
        message.setText("draft survives");
        tap(app, "back"); tap(app, "settings"); tap(app, "settings_language");
        AlertDialog.latest.choose(languageIndex("bn"));
        tap(app, "back"); tap(app, "history:AA");
        message = (EditText) find(app.content, EditText.class, null);
        check(message.getText().toString().equals("draft survives"), "language switch preserves draft");
        check(button(app, "পাঠান").isEnabled(), "language switch preserves active session");
        button(app, "পুনরাবৃত্তি").performClick();
        AlertDialog countDialog = AlertDialog.latest;
        EditText count = (EditText) find(countDialog.view, EditText.class, null);
        count.setText("4001"); countDialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        check(count.error != null && AlertDialog.latest == countDialog, "repeat bound");
        count.setText("২"); countDialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        AlertDialog confirmation = AlertDialog.latest;
        check(confirmation != countDialog && confirmation.message.toString().contains("বার"), "translated repeat confirmation");
        confirmation.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        drainUntil(new BooleanCheck() { public boolean get(){return received.get() >= 2;} }, "first repeated write");
        button(app, "থামান").performClick(); Looper.drain();
        Thread.sleep(1700); Looper.drain();
        check(received.get() == 2, "stop must prevent future repeats");
        tap(app, "back"); tap(app, "settings"); tap(app, "settings_language");
        AlertDialog.latest.choose(languageIndex("en")); tap(app, "back");
        tap(app, "history");
        View history = tagged(app, "history:AA");
        check(history != null, "history view contains actual peer");
        history.performClick();
        check(button(app, "Send").isEnabled(), "tapping active history returns to chat");
        app.onStop();
        check(app.receiver == null && find(app.content, TextView.class, "Off") != null, "onStop closes session and returns home");
        app.onDestroy(); peer[0].stop();
        Looper.reset();
        MainActivity reopened = new MainActivity(); reopened.onCreate(null); reopened.onStart();
        AppPreferences restored = new AppPreferences(reopened.getSharedPreferences("ulink_plus", 0));
        check(restored.dark() && restored.name().equals("Alex") && restored.history().size() == 1, "settings/history survive activity recreation");
        reopened.onStop(); reopened.onDestroy();
    }

    private static void testFailedConnectionHasNoHistory() throws Exception {
        Context.clearPreferences(); Looper.reset(); Build.VERSION.SDK_INT = 35;
        BluetoothAdapter local = new BluetoothAdapter("FAIL");
        BluetoothDevice other = local.getDevice("NO-SERVICE"); other.setName("Wrong phone"); local.addBonded(other);
        BluetoothAdapter.setDefaultAdapter(local);
        final MainActivity app = new MainActivity();
        app.grant("android.permission.BLUETOOTH_CONNECT"); app.grant("android.permission.BLUETOOTH_SCAN");
        app.onCreate(null); app.onStart();
        tap(app, "incoming"); AlertDialog.latest.choose(2);
        tap(app, "power"); button(app, "Show paired devices").performClick();
        tap(app, "device:NO-SERVICE");
        AlertDialog.latest.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        drainUntil(new BooleanCheck() { public boolean get(){
            return containsTextStarting(app.content, "Could not open the control connection");
        }}, "stage-specific failure missing from home");
        AppPreferences prefs = new AppPreferences(app.getSharedPreferences("ulink_plus", 0));
        check(prefs.history().isEmpty(), "failed connection must not create history");
        app.onStop(); app.onDestroy();
    }

    private static boolean containsTextStarting(View root, String prefix) {
        if (root instanceof TextView && ((TextView)root).getText().toString().startsWith(prefix)) return true;
        if (root instanceof ViewGroup) for (View child : ((ViewGroup)root).children)
            if (containsTextStarting(child, prefix)) return true;
        return false;
    }

    private static void testLegacyScanPairAndLifecycle() throws Exception {
        Context.clearPreferences(); Looper.reset(); Build.VERSION.SDK_INT = 23;
        BluetoothAdapter local = new BluetoothAdapter("DD"); BluetoothAdapter.setDefaultAdapter(local);
        MainActivity app = new MainActivity(); app.onCreate(null); app.onStart();
        check(app.receiver != null && app.receiverFlags == 0, "legacy receiver registration");
        tap(app, "outgoing"); AlertDialog.latest.choose(1);
        tap(app, "power");
        button(app, "Search nearby").performClick();
        check(app.requestedPermissions.length == 1 && app.requestedPermissions[0].equals("android.permission.ACCESS_FINE_LOCATION"), "legacy scan location permission");
        app.onRequestPermissionsResult(app.permissionRequest, app.requestedPermissions, new int[]{-1});
        check(!local.isDiscovering(), "denial must not start discovery");
        app.grant("android.permission.ACCESS_FINE_LOCATION");
        button(app, "Search nearby").performClick();
        check(local.isDiscovering(), "grant starts discovery");
        BluetoothDevice found = local.getDevice("EE"); found.setName("Nearby phone");
        app.broadcast(new Intent(BluetoothDevice.ACTION_FOUND).putExtra(BluetoothDevice.EXTRA_DEVICE, found));
        View row = tagged(app, "device:EE");
        check(row != null && find(row, TextView.class, "EE  ·  Not paired") != null, "nearby unpaired device");
        row.performClick();
        AlertDialog.latest.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        check(Toast.last != null && Toast.last.contains("Pair this device"), "outgoing paired-only blocks unpaired device");
        row.performClick();
        AlertDialog.latest.getButton(AlertDialog.BUTTON_NEUTRAL).performClick();
        check(found.getBondState() == BluetoothDevice.BOND_BONDING && !local.isDiscovering(), "pair action starts system bonding and stops discovery");
        local.addBonded(found);
        app.broadcast(new Intent(BluetoothDevice.ACTION_BOND_STATE_CHANGED).putExtra(BluetoothDevice.EXTRA_DEVICE, found)
                .putExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.BOND_BONDED));
        check(find(tagged(app, "device:EE"), TextView.class, "EE  ·  Paired") != null, "pair result updates list");
        app.onStop();
        check(app.receiver == null && !local.isDiscovering(), "legacy onStop cleanup");
        app.onDestroy();
    }

    private static void testPermissionSystemActivityLifecycle() {
        Context.clearPreferences(); Looper.reset(); Build.VERSION.SDK_INT = 35;
        BluetoothAdapter local = new BluetoothAdapter("LIFE"); BluetoothAdapter.setDefaultAdapter(local);
        MainActivity app = new MainActivity(); app.onCreate(null); app.onStart();
        tap(app, "power");
        app.onStop(); // permission or Bluetooth-enable UI can temporarily stop the Activity
        app.grant("android.permission.BLUETOOTH_CONNECT");
        app.onRequestPermissionsResult(app.permissionRequest, app.requestedPermissions, new int[]{0});
        app.onStart(); Looper.drain();
        check(find(app.content, TextView.class, "On") != null, "explicit action resumes after system dialog");
        app.onStop();
        check(find(app.content, TextView.class, "Off") != null, "ordinary background always turns off");
        app.onDestroy();
    }

    private static void testDiscoverabilitySystemActivityLifecycle() throws Exception {
        Context.clearPreferences(); Looper.reset(); Build.VERSION.SDK_INT = 35;
        BluetoothAdapter local = new BluetoothAdapter("DISC"); BluetoothAdapter.setDefaultAdapter(local);
        MainActivity app = new MainActivity(); app.grant("android.permission.BLUETOOTH_CONNECT");
        app.grant("android.permission.BLUETOOTH_ADVERTISE");
        app.onCreate(null); app.onStart(); tap(app, "power");
        button(app, "Make this phone discoverable").performClick();
        check(app.lastIntent != null && app.lastIntent.getAction().equals(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE), "discoverability system request");
        int request = app.lastRequest;
        app.onStop();
        app.onActivityResult(request, 120, null);
        app.onStart();
        final MainActivity target = app;
        drainUntil(new BooleanCheck() { public boolean get(){return find(target.content, TextView.class, "On") != null;} }, "discoverability request did not resume power");
        app.onStop(); app.onDestroy();
    }
}
