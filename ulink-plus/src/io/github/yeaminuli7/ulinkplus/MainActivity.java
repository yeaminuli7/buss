package io.github.yeaminuli7.ulinkplus;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** A foreground-only, independent and experimental Bluetooth text client. */
public final class MainActivity extends Activity implements BluetoothSession.Listener, RepeatEngine.Observer {
    private static final int ACTION_POWER_ON = 1;
    private static final int ACTION_SCAN = 2;
    private static final int ACTION_PAIRED = 3;
    private static final int ACTION_CONNECT = 4;
    private static final int ACTION_DISCOVERABLE = 5;
    private static final int ACTION_PAIR = 6;
    private static final int ACTION_DISCOVERABLE_READY = 7;
    private static final int REQUEST_PERMISSIONS = 100;
    private static final int REQUEST_ENABLE = 101;
    private static final int REQUEST_DISCOVERABLE = 102;
    private static final int PAGE_HOME = 0, PAGE_SETTINGS = 1, PAGE_HISTORY = 2, PAGE_CHAT = 3;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Map<String, BluetoothDevice> found = new LinkedHashMap<String, BluetoothDevice>();
    private final StringBuilder transcriptText = new StringBuilder();
    private AppPreferences preferences;
    private AppText strings;
    private BluetoothAdapter adapter;
    private BluetoothSession session;
    private RepeatEngine sender;
    private BluetoothDevice selected;
    private BluetoothDevice pendingConnect;
    private Runnable connectFallback;
    private boolean receiverRegistered;
    private boolean started;
    private boolean powered;
    private boolean scanning;
    private boolean dataConnected;
    private int page = PAGE_HOME;
    private int pendingPermissionAction;
    private int pendingEnableAction;
    private int deferredAction;
    private boolean pendingPermissionRestore;
    private boolean pendingEnableRestore;
    private boolean pendingDiscoverable;
    private boolean deferredRestore;
    private long activeRun;
    private String statusMessage = "Turn on Ulink+ to get started.";
    private String progressKey;
    private int progressDone, progressTotal;
    private String progressError;
    private String conversationAddress = "";
    private String conversationName = "";
    private String messageDraft = "";
    private AlertDialog invitationDialog;

    private int background, surface, soft, ink, muted, accent, onAccent, border, heroStart, heroEnd;
    private ScrollView screen;
    private ImageButton powerButton;
    private Button discoverableButton, listenButton, searchButton;
    private TextView outgoingValue, incomingValue;
    private TextView powerTitle, powerHint, homeStatus, chatStatus, transcript, progress;
    private LinearLayout recentList, nearbyList;
    private ScrollView transcriptScroll;
    private EditText message;
    private Button sendButton, repeatButton, stopRepeatButton;

    private final BroadcastReceiver bluetoothReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if (BluetoothDevice.ACTION_FOUND.equals(action) && scanning) {
                BluetoothDevice device = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
                if (device != null) {
                    try { if (found.size() < 80) found.put(device.getAddress(), device); }
                    catch (RuntimeException ignored) { }
                    updateHome();
                }
            } else if (BluetoothAdapter.ACTION_DISCOVERY_FINISHED.equals(action)) {
                boolean wasScanning = scanning;
                scanning = false;
                if (pendingConnect != null) finishWaitingForDiscovery(false);
                else if (wasScanning) setStatus(found.isEmpty()
                        ? "No devices found. Check Bluetooth and try again."
                        : "Search complete. Choose the other phone below.");
                updateHome();
            } else if (BluetoothDevice.ACTION_BOND_STATE_CHANGED.equals(action)) {
                BluetoothDevice device = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
                int state = intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.ERROR);
                if (device != null) {
                    try {
                        found.put(device.getAddress(), device);
                        if (state == BluetoothDevice.BOND_BONDED) setStatus("Paired. You can try connecting now.");
                        if (state == BluetoothDevice.BOND_NONE && session != null
                                && session.requiresPairedPeer(device.getAddress())) {
                            if (sender != null) sender.stop();
                            session.stop();
                            dataConnected = false;
                            setStatus("The device is no longer paired. Connection closed.");
                        }
                    } catch (RuntimeException ignored) { }
                    updateHome();
                }
            } else if (BluetoothAdapter.ACTION_STATE_CHANGED.equals(action)
                    && intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
                    == BluetoothAdapter.STATE_OFF) {
                stopEverything();
                setStatus("Bluetooth is off. Turn it on to use Ulink+.");
            }
        }
    };

    @Override public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        preferences = new AppPreferences(getSharedPreferences("ulink_plus", MODE_PRIVATE));
        strings = new AppText(preferences.language());
        palette();
        Window window = getWindow();
        window.setStatusBarColor(Color.rgb(20, 31, 57));
        window.setNavigationBarColor(Color.rgb(20, 31, 57));
        adapter = BluetoothAdapter.getDefaultAdapter();
        if (adapter != null) {
            session = new BluetoothSession(adapter, this);
            sender = new RepeatEngine(new RepeatEngine.Writer() {
                public void write(byte[] packet, long connectionId) throws IOException {
                    session.write(packet, connectionId);
                }
            }, this);
        } else {
            statusMessage = "Bluetooth is not available on this phone.";
        }
        showHome();
    }

    @Override protected void onStart() {
        super.onStart();
        started = true;
        if (!receiverRegistered) {
            IntentFilter filter = new IntentFilter();
            filter.addAction(BluetoothDevice.ACTION_FOUND);
            filter.addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED);
            filter.addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED);
            filter.addAction(BluetoothAdapter.ACTION_STATE_CHANGED);
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(bluetoothReceiver, filter, Context.RECEIVER_EXPORTED);
            else registerReceiver(bluetoothReceiver, filter);
            receiverRegistered = true;
        }
        updateHome();
        if (deferredAction != 0) {
            int action = deferredAction;
            boolean restore = deferredRestore;
            deferredAction = 0;
            deferredRestore = false;
            perform(action, restore);
        }
    }

    @Override protected void onStop() {
        started = false;
        if (invitationDialog != null) { invitationDialog.dismiss(); invitationDialog = null; }
        boolean awaitingSystem = pendingPermissionAction != 0 || pendingEnableAction != 0 || pendingDiscoverable;
        stopEverything();
        if (!awaitingSystem) { deferredAction = 0; deferredRestore = false; }
        if (page != PAGE_HOME) showHome();
        if (receiverRegistered) {
            try { unregisterReceiver(bluetoothReceiver); } catch (IllegalArgumentException ignored) { }
            receiverRegistered = false;
        }
        super.onStop();
    }

    @Override protected void onDestroy() {
        if (sender != null) sender.shutdown();
        super.onDestroy();
    }

    @Override public void onBackPressed() {
        if (page != PAGE_HOME) showHome();
        else super.onBackPressed();
    }

    private void stopEverything() {
        powered = false;
        scanning = false;
        cancelPendingConnect();
        cancelDiscoveryIfAllowed();
        if (sender != null) sender.stop();
        if (session != null) session.stop();
        dataConnected = false;
        statusMessage = adapter == null ? "Bluetooth is not available on this phone." : "Ulink+ is off.";
        updateHome();
        updateChat();
    }

    private void activate() {
        powered = true;
        dataConnected = false;
        if (preferences.incoming() == AppPreferences.IN_NOBODY) {
            setStatus("Ready for outgoing connections.");
        } else {
            session.listen(preferences.incoming() == AppPreferences.IN_PAIRED);
            setStatus("Opening the invitation listener…");
        }
        updateHome();
    }

    private void restartAvailability() {
        cancelPendingConnect();
        if (invitationDialog != null) { invitationDialog.dismiss(); invitationDialog = null; }
        if (sender != null) sender.stop();
        if (session != null) session.stop();
        dataConnected = false;
        if (!powered || session == null) { updateHome(); return; }
        if (preferences.incoming() == AppPreferences.IN_NOBODY) setStatus("Ready for outgoing connections.");
        else session.listen(preferences.incoming() == AppPreferences.IN_PAIRED);
        updateHome();
        updateChat();
    }

    private void perform(int action) { perform(action, false); }

    /** restorePower is used only to resume the user's explicit system-dialog action. */
    private void perform(int action, boolean restorePower) {
        if (!started) { deferredAction = action; deferredRestore = restorePower; return; }
        if (adapter == null || session == null) { toast("Bluetooth is not available on this phone."); return; }
        if (action != ACTION_POWER_ON && !powered && !restorePower) {
            toast("Turn on Ulink+ first.");
            return;
        }
        ArrayList<String> missing = new ArrayList<String>();
        if (Build.VERSION.SDK_INT >= 31) {
            addIfMissing(missing, Manifest.permission.BLUETOOTH_CONNECT);
            if (action == ACTION_SCAN || action == ACTION_CONNECT || action == ACTION_PAIR)
                addIfMissing(missing, Manifest.permission.BLUETOOTH_SCAN);
            if (action == ACTION_DISCOVERABLE) addIfMissing(missing, Manifest.permission.BLUETOOTH_ADVERTISE);
        } else if (action == ACTION_SCAN) {
            addIfMissing(missing, Manifest.permission.ACCESS_FINE_LOCATION);
        }
        if (!missing.isEmpty()) {
            pendingPermissionAction = action;
            pendingPermissionRestore = powered || restorePower;
            requestPermissions(missing.toArray(new String[0]), REQUEST_PERMISSIONS);
            return;
        }
        try {
            if (!adapter.isEnabled()) {
                pendingEnableAction = action;
                pendingEnableRestore = powered || restorePower;
                startActivityForResult(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE), REQUEST_ENABLE);
                return;
            }
            if (!powered && (action == ACTION_POWER_ON || restorePower)) activate();
            if (action == ACTION_POWER_ON) {
                updateHome();
            } else if (action == ACTION_SCAN) {
                startScan();
            } else if (action == ACTION_PAIRED) {
                showPaired();
            } else if (action == ACTION_CONNECT) {
                prepareConnection();
            } else if (action == ACTION_PAIR) {
                pairSelected();
            } else if (action == ACTION_DISCOVERABLE) {
                if (preferences.incoming() == AppPreferences.IN_NOBODY) {
                    toast("Change incoming access first.");
                    return;
                }
                pendingDiscoverable = true;
                Intent discoverable = new Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE);
                discoverable.putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 120);
                startActivityForResult(discoverable, REQUEST_DISCOVERABLE);
            } else if (action == ACTION_DISCOVERABLE_READY) {
                setStatus("Discoverability was allowed for a short time. UltraLink may still not show this phone.");
            }
        } catch (SecurityException e) {
            setStatus("Bluetooth permission was denied or revoked. Check app permissions.");
        } catch (RuntimeException e) {
            setStatus("Bluetooth operation failed: " + shortMessage(e));
        }
    }

    private void addIfMissing(List<String> missing, String permission) {
        if (checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) missing.add(permission);
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != REQUEST_PERMISSIONS) return;
        int action = pendingPermissionAction;
        boolean restore = pendingPermissionRestore;
        pendingPermissionAction = 0;
        pendingPermissionRestore = false;
        boolean allGranted = grantResults.length > 0;
        for (int result : grantResults) if (result != PackageManager.PERMISSION_GRANTED) allGranted = false;
        if (allGranted && action != 0) perform(action, restore);
        else setStatus("Permission denied. Allow it in app settings to use this feature.");
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_ENABLE) {
            int action = pendingEnableAction;
            boolean restore = pendingEnableRestore;
            pendingEnableAction = 0;
            pendingEnableRestore = false;
            if (resultCode == RESULT_OK && action != 0) perform(action, restore);
            else setStatus("Bluetooth was not enabled.");
        } else if (requestCode == REQUEST_DISCOVERABLE) {
            boolean requested = pendingDiscoverable;
            pendingDiscoverable = false;
            if (requested && resultCode > 0) perform(ACTION_DISCOVERABLE_READY, true);
            else setStatus("Discoverability was not enabled.");
        }
    }

    private void showPaired() {
        found.clear();
        Set<BluetoothDevice> bonded = adapter.getBondedDevices();
        for (BluetoothDevice device : bonded) found.put(device.getAddress(), device);
        setStatus(found.isEmpty() ? "No paired devices. Search nearby or open Bluetooth settings."
                : "Paired devices are shown below. They may not all be nearby.");
        updateHome();
    }

    private void startScan() {
        if (scanning) { toast("Search is already running."); return; }
        cancelPendingConnect();
        found.clear();
        Set<BluetoothDevice> bonded = adapter.getBondedDevices();
        for (BluetoothDevice device : bonded) found.put(device.getAddress(), device);
        scanning = true;
        if (!adapter.isDiscovering() && !adapter.startDiscovery()) {
            scanning = false;
            setStatus("Search did not start. Check Bluetooth, permissions and Location settings.");
        } else {
            setStatus("Searching nearby. Paired devices may also appear.");
        }
        updateHome();
    }

    /** Android cancels discovery asynchronously; do not race the next RFCOMM connect. */
    private void prepareConnection() {
        if (selected == null) { toast("Choose a device first."); return; }
        if (preferences.outgoing() == AppPreferences.OUT_PAIRED && !isPaired(selected)) {
            toast("Pair this device first, or change outgoing access.");
            return;
        }
        cancelPendingConnect();
        if (!adapter.isDiscovering()) {
            scanning = false;
            connectSelected(selected);
            return;
        }
        pendingConnect = selected;
        scanning = false;
        setStatus("Stopping Bluetooth search before connecting…");
        if (!adapter.cancelDiscovery() && adapter.isDiscovering()) {
            pendingConnect = null;
            setStatus("Could not stop Bluetooth search. Wait a moment and try again.");
            return;
        }
        connectFallback = new Runnable() {
            public void run() { finishWaitingForDiscovery(true); }
        };
        ui.postDelayed(connectFallback, 3000);
    }

    private void finishWaitingForDiscovery(boolean timedOut) {
        if (pendingConnect == null || !powered || !started) return;
        try {
            if (adapter.isDiscovering()) {
                if (timedOut) {
                    cancelPendingConnect();
                    setStatus("Bluetooth search is still running. Wait a moment and try again.");
                }
                return;
            }
            BluetoothDevice target = pendingConnect;
            cancelPendingConnect();
            connectSelected(target);
        } catch (RuntimeException e) {
            cancelPendingConnect();
            setStatus("Could not check Bluetooth search: " + shortMessage(e));
        }
    }

    private void cancelPendingConnect() {
        pendingConnect = null;
        if (connectFallback != null) ui.removeCallbacks(connectFallback);
        connectFallback = null;
    }

    private void connectSelected(BluetoothDevice device) {
        if (!powered || device == null) return;
        try {
            if (preferences.outgoing() == AppPreferences.OUT_PAIRED && !isPaired(device)) {
                setStatus("Pair this device first, or change outgoing access.");
                return;
            }
            if (sender != null) sender.stop();
            String address = device.getAddress();
            if (!address.equalsIgnoreCase(conversationAddress)) {
                transcriptText.setLength(0);
                messageDraft = "";
                progressKey = null;
                progressError = null;
            }
            conversationAddress = address;
            conversationName = deviceName(device);
            dataConnected = false;
            session.connect(device, preferences.name(), preferences.outgoing() == AppPreferences.OUT_PAIRED);
        } catch (IllegalArgumentException e) {
            setStatus(e.getMessage());
        } catch (SecurityException e) {
            setStatus("Bluetooth permission was denied or revoked. Check app permissions.");
        }
        updateHome();
    }

    private void pairSelected() {
        if (selected == null) { toast("Choose a device first."); return; }
        cancelDiscoveryIfAllowed();
        scanning = false;
        int state = selected.getBondState();
        if (state == BluetoothDevice.BOND_BONDED) { toast("This device is already paired."); return; }
        if (state == BluetoothDevice.BOND_BONDING) { toast("Pairing is already in progress."); return; }
        if (selected.createBond()) setStatus("Pairing requested. Confirm the prompts on both phones.");
        else setStatus("Pairing could not start. Try Android Bluetooth settings.");
        updateHome();
    }

    private void cancelDiscoveryIfAllowed() {
        if (adapter == null) return;
        if (Build.VERSION.SDK_INT >= 31
                && checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) != PackageManager.PERMISSION_GRANTED) return;
        try { if (adapter.isDiscovering()) adapter.cancelDiscovery(); }
        catch (RuntimeException ignored) { }
    }

    private boolean isPaired(BluetoothDevice device) {
        try { return device != null && device.getBondState() == BluetoothDevice.BOND_BONDED; }
        catch (RuntimeException e) { return false; }
    }

    private String deviceName(BluetoothDevice device) {
        try { return safePeerName(device.getName()); }
        catch (RuntimeException e) { return t("unknown_device"); }
    }

    private String safePeerName(String name) {
        if (name == null || name.trim().isEmpty()) return t("unknown_device");
        String trimmed = name.trim();
        StringBuilder result = new StringBuilder();
        for (int i = 0; i < trimmed.length() && result.length() < 80; i++) {
            char c = trimmed.charAt(i);
            result.append(Character.isISOControl(c) ? ' ' : c);
        }
        return result.toString();
    }

    private String deviceLabel(BluetoothDevice device) {
        try {
            return deviceName(device) + "\n" + device.getAddress()
                    + "  ·  " + t(isPaired(device) ? "paired" : "not_paired");
        } catch (RuntimeException e) { return t("permission_denied"); }
    }

    private void chooseDevice(final BluetoothDevice device) {
        selected = device;
        final boolean paired = isPaired(device);
        AlertDialog.Builder builder = dialog().setTitle(deviceName(device))
                .setMessage(deviceLabel(device) + "\n\n" + t("pairing_note"))
                .setPositiveButton(t("connect"), new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) { selected = device; perform(ACTION_CONNECT); }
                }).setNegativeButton(t("cancel"), null);
        if (!paired) builder.setNeutralButton(t("pair"), new DialogInterface.OnClickListener() {
            public void onClick(DialogInterface d, int which) { selected = device; perform(ACTION_PAIR); }
        });
        showDialog(builder);
    }

    private void chooseHistory(AppPreferences.Contact item) {
        if (sessionId() != 0 && item.address.equalsIgnoreCase(conversationAddress)) { showChat(); return; }
        try { chooseDevice(adapter.getRemoteDevice(item.address)); }
        catch (RuntimeException e) { toast("This saved Bluetooth device is unavailable."); }
    }

    private long sessionId() { return session == null ? 0 : session.connectedId(); }

    private void askRepeat() {
        final long id = sessionId();
        if (id == 0 || message == null) { toast("Connect first."); return; }
        final String text = message.getText().toString();
        try { WireProtocol.textPacket(text, preferences.name()); }
        catch (IllegalArgumentException e) { toast(e.getMessage()); return; }
        final EditText count = input();
        count.setInputType(InputType.TYPE_CLASS_NUMBER);
        count.setSingleLine(true);
        count.setFilters(new InputFilter[]{new InputFilter.LengthFilter(4)});
        count.setText("2");
        count.selectAll();
        LinearLayout wrapper = new LinearLayout(this);
        wrapper.setPadding(dp(20), 0, dp(20), 0);
        wrapper.addView(count, matchWrap());
        final AlertDialog ask = dialog().setTitle(t("repeat_title"))
                .setMessage(t("repeat_hint"))
                .setView(wrapper).setNegativeButton(t("cancel"), null)
                .setPositiveButton(t("next"), null).create();
        ask.setOnShowListener(new DialogInterface.OnShowListener() {
            public void onShow(DialogInterface ignored) {
                ask.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {
                    public void onClick(View v) {
                        int n;
                        try { n = Integer.parseInt(count.getText().toString().trim()); }
                        catch (NumberFormatException e) { count.setError(t("repeat_invalid")); return; }
                        if (n < 1 || n > RepeatEngine.MAX_COUNT) { count.setError(t("repeat_invalid")); return; }
                        ask.dismiss();
                        confirmRepeat(n, text, id);
                    }
                });
            }
        });
        showDialog(ask);
    }

    private void confirmRepeat(final int count, final String text, final long id) {
        long seconds = ((count - 1L) * RepeatEngine.MIN_INTERVAL_MS + 999L) / 1000L;
        showDialog(dialog().setTitle(t("repeat_confirm_title"))
                .setMessage(fmt("repeat_confirm_body", number(count), number(seconds)))
                .setNegativeButton(t("cancel"), null)
                .setPositiveButton(t("start"), new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) { startSend(count, text, id); }
                }));
    }

    private void startSend(int count, String text, long id) {
        if (sender == null || id == 0 || id != sessionId()) { toast("Connection is no longer active."); return; }
        try {
            byte[] packet = WireProtocol.textPacket(text, preferences.name());
            activeRun = sender.start(packet, count, id);
            appendLog(fmt("log_you", text) + (count > 1 ? "  (" + fmt("log_queued", number(count)) + ")" : ""));
            progressKey = "progress_writes"; progressDone = 0; progressTotal = count; progressError = null;
            updateChat();
        } catch (IllegalArgumentException | IllegalStateException e) { toast(e.getMessage()); }
    }

    @Override public void state(final long id, final String text, final boolean connected) {
        ui.post(new Runnable() { public void run() {
            if (!powered || session == null || !session.isCurrent(id)) return;
            dataConnected = connected && session.connectedId() == id;
            statusMessage = text;
            if (!session.hasActiveSession() && invitationDialog != null) {
                invitationDialog.dismiss();
                invitationDialog = null;
            }
            if (!dataConnected && sender != null) sender.stop();
            updateHome();
            updateChat();
        }});
    }

    @Override public void dataConnected(final long id, final String address, final String name) {
        ui.post(new Runnable() { public void run() {
            if (!powered || session == null || !session.isCurrent(id)
                    || address == null || address.trim().isEmpty()) return;
            String safeName = safePeerName(name);
            // This callback is emitted only after both data streams opened, even
            // if the peer disconnects before the UI thread processes the event.
            preferences.recordConnection(address, safeName, System.currentTimeMillis());
            if (session.connectedId() != id) { updateHome(); return; }
            if (!address.equalsIgnoreCase(conversationAddress)) {
                transcriptText.setLength(0);
                messageDraft = "";
                progressKey = null;
                progressError = null;
            }
            conversationAddress = address;
            conversationName = safeName;
            dataConnected = true;
            statusMessage = "Connected. Check the other phone for delivery.";
            showChat();
        }});
    }

    @Override public void invitation(final long id, final String requestName, final String address) {
        ui.post(new Runnable() { public void run() {
            if (!powered || session == null || !session.isCurrent(id) || isFinishing()) return;
            String name = safePeerName(requestName);
            invitationDialog = showDialog(dialog().setTitle(t("invitation"))
                    .setMessage(fmt("invitation_body", name, address))
                    .setPositiveButton(t("accept"), new DialogInterface.OnClickListener() {
                        public void onClick(DialogInterface d, int which) { invitationDialog = null; session.acceptInvitation(id); }
                    }).setNegativeButton(t("decline"), new DialogInterface.OnClickListener() {
                        public void onClick(DialogInterface d, int which) { invitationDialog = null; session.rejectInvitation(id); }
                    }).setOnCancelListener(new DialogInterface.OnCancelListener() {
                        public void onCancel(DialogInterface d) { invitationDialog = null; session.rejectInvitation(id); }
                    }));
        }});
    }

    @Override public void received(final long id, final String json) {
        ui.post(new Runnable() { public void run() {
            if (!powered || session == null || !session.isCurrent(id)) return;
            try {
                JSONObject object = new JSONObject(json);
                if (!object.has("text") || object.isNull("text")) appendLog(t("peer_invalid"));
                else appendLog(fmt("log_peer", object.getString("text")));
            } catch (JSONException e) { appendLog(t("peer_invalid")); }
        }});
    }

    @Override public void notice(final long id, final String text) {
        ui.post(new Runnable() { public void run() {
            if (!powered || session == null || !session.isCurrent(id)) return;
            if (sessionId() != 0) appendLog(strings.diagnostic(text)); else setStatus(text);
        }});
    }

    @Override public void progress(final long runId, final int writes, final int total) {
        ui.post(new Runnable() { public void run() {
            if (activeRun != runId) return;
            progressKey = "progress_writes"; progressDone = writes; progressTotal = total; progressError = null;
            updateChat();
        }});
    }

    @Override public void finished(final long runId, final int writes, final int total,
                                   final boolean stopped, final String error) {
        ui.post(new Runnable() { public void run() {
            if (activeRun != runId) return;
            progressKey = stopped ? "progress_stopped" : error != null ? "progress_error" : "progress_done";
            progressDone = writes; progressTotal = total; progressError = error;
            activeRun = 0;
            updateChat();
        }});
    }

    private void appendLog(String line) {
        if (transcriptText.length() > 16000) transcriptText.delete(0, transcriptText.length() - 12000);
        if (transcriptText.length() != 0) transcriptText.append("\n\n");
        transcriptText.append(line);
        if (transcript != null) {
            transcript.setText(transcriptText.toString());
            if (transcriptScroll != null) transcriptScroll.post(new Runnable() {
                public void run() { if (transcriptScroll != null) transcriptScroll.fullScroll(View.FOCUS_DOWN); }
            });
        }
    }

    private void setStatus(String value) {
        statusMessage = value == null ? "Bluetooth operation failed." : value;
        updateHome();
        updateChat();
    }

    private void palette() {
        boolean dark = preferences.dark();
        background = dark ? Color.rgb(12, 18, 33) : Color.rgb(245, 247, 252);
        surface = dark ? Color.rgb(24, 34, 54) : Color.WHITE;
        soft = dark ? Color.rgb(37, 52, 78) : Color.rgb(237, 242, 255);
        border = dark ? Color.rgb(48, 64, 91) : Color.rgb(226, 232, 244);
        ink = dark ? Color.rgb(241, 246, 255) : Color.rgb(25, 38, 61);
        muted = dark ? Color.rgb(173, 187, 211) : Color.rgb(102, 117, 140);
        accent = dark ? Color.rgb(160, 185, 255) : Color.rgb(55, 87, 211);
        onAccent = dark ? Color.rgb(15, 28, 53) : Color.WHITE;
        heroStart = dark ? Color.rgb(37, 58, 139) : Color.rgb(39, 82, 212);
        heroEnd = dark ? Color.rgb(69, 56, 151) : Color.rgb(83, 68, 199);
    }

    private void resetPageReferences() {
        powerButton = null; outgoingValue = null; incomingValue = null; discoverableButton = null;
        listenButton = null; searchButton = null; powerTitle = null; powerHint = null; homeStatus = null;
        recentList = null; nearbyList = null;
        chatStatus = null; transcript = null; progress = null; transcriptScroll = null;
        message = null; sendButton = null; repeatButton = null; stopRepeatButton = null;
    }

    private String t(String key) { return strings.get(key); }
    private String fmt(String key, Object... args) { return strings.format(key, args); }
    private String number(long value) { return java.text.NumberFormat.getIntegerInstance(strings.locale()).format(value); }
    private void saveDraft() { if (message != null) messageDraft = message.getText().toString(); }

    private LinearLayout newScreen() {
        screen = new ScrollView(this);
        screen.setFillViewport(true);
        screen.setFitsSystemWindows(true);
        screen.setLayoutDirection(strings.rtl() ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        screen.setBackgroundColor(background);
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(dp(20), dp(16), dp(20), dp(30));
        screen.addView(column);
        screen.setKeepScreenOn(sender != null && sender.isActive());
        setContentView(screen);
        return column;
    }

    private void showHome() {
        saveDraft();
        page = PAGE_HOME;
        resetPageReferences();
        palette();
        LinearLayout column = newScreen();

        // Compact brand bar: the settings action stays at the top edge.
        LinearLayout header = row();
        ImageView brand = icon("ic_app", 0, 42);
        header.addView(brand, new LinearLayout.LayoutParams(dp(42), dp(42)));
        LinearLayout brandText = vertical();
        brandText.addView(label("Ulink+", 22, ink, true));
        brandText.addView(label(t("app_subtitle"), 12, muted, false));
        LinearLayout.LayoutParams brandParams = new LinearLayout.LayoutParams(0, -2, 1);
        brandParams.setMarginStart(dp(12));
        header.addView(brandText, brandParams);
        ImageButton settings = iconButton("ic_settings", ink, surface, t("settings"), new View.OnClickListener() {
            public void onClick(View v) { showSettings(); }
        });
        settings.setTag("settings");
        header.addView(settings, new LinearLayout.LayoutParams(dp(46), dp(46)));
        column.addView(header, matchWrap());

        // One obvious control, visually modelled on a VPN power screen.
        LinearLayout hero = vertical();
        hero.setGravity(Gravity.CENTER_HORIZONTAL);
        hero.setPadding(dp(18), dp(17), dp(18), dp(21));
        GradientDrawable gradient = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{heroStart, heroEnd});
        gradient.setCornerRadius(dp(26));
        hero.setBackground(gradient);
        hero.setElevation(dp(4));
        TextView badge = label(t("experimental"), 10, Color.WHITE, true);
        badge.setGravity(Gravity.CENTER);
        badge.setPadding(dp(11), dp(5), dp(11), dp(5));
        badge.setBackground(box(0x2bffffff, 20));
        hero.addView(badge);
        FrameLayout halo = new FrameLayout(this);
        halo.setBackground(outline(0x18ffffff, 100, 0x35ffffff));
        LinearLayout.LayoutParams haloParams = new LinearLayout.LayoutParams(dp(174), dp(174));
        haloParams.topMargin = dp(15);
        hero.addView(halo, haloParams);
        FrameLayout innerHalo = new FrameLayout(this);
        innerHalo.setBackground(outline(0x1fffffff, 100, 0x43ffffff));
        halo.addView(innerHalo, new FrameLayout.LayoutParams(dp(154), dp(154), Gravity.CENTER));
        powerButton = new ImageButton(this);
        powerButton.setTag("power");
        powerButton.setImageResource(drawableId("ic_power"));
        powerButton.setPadding(dp(37), dp(37), dp(37), dp(37));
        powerButton.setElevation(dp(4));
        powerButton.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { if (powered) stopEverything(); else perform(ACTION_POWER_ON); }
        });
        innerHalo.addView(powerButton, new FrameLayout.LayoutParams(dp(132), dp(132), Gravity.CENTER));
        powerTitle = label(t("off"), 23, Color.WHITE, true);
        powerTitle.setGravity(Gravity.CENTER);
        hero.addView(powerTitle, topMargin(12));
        powerHint = label(t("power_on_hint"), 14, 0xffdce6ff, false);
        powerHint.setGravity(Gravity.CENTER);
        hero.addView(powerHint, topMargin(4));
        TextView openOnly = label(t("power_open_only"), 11, 0xffc2d3ff, false);
        openOnly.setGravity(Gravity.CENTER);
        hero.addView(openOnly, topMargin(8));
        column.addView(hero, topMargin(20));

        homeStatus = label("", 13, ink, false);
        homeStatus.setPadding(dp(14), dp(12), dp(14), dp(12));
        homeStatus.setBackground(outline(surface, 14, border));
        column.addView(homeStatus, topMargin(10));
        listenButton = button(t("resume"), false, new View.OnClickListener() {
            public void onClick(View v) {
                if (powered && preferences.incoming() != AppPreferences.IN_NOBODY) restartAvailability();
            }
        });
        listenButton.setTag("listen");
        column.addView(listenButton, topMargin(8));

        section(column, t("connection_settings"));
        LinearLayout accessCard = card();
        LinearLayout outgoing = actionRow("ic_outgoing", t("you_contact"), "", "outgoing_value", new View.OnClickListener() {
            public void onClick(View v) { chooseOutgoing(); }
        });
        outgoing.setTag("outgoing");
        outgoingValue = (TextView) outgoing.findViewWithTag("outgoing_value");
        accessCard.addView(outgoing, matchWrap());
        accessCard.addView(divider(), insetDivider());
        LinearLayout incoming = actionRow("ic_incoming", t("contact_you"), "", "incoming_value", new View.OnClickListener() {
            public void onClick(View v) { chooseIncoming(); }
        });
        incoming.setTag("incoming");
        incomingValue = (TextView) incoming.findViewWithTag("incoming_value");
        accessCard.addView(incoming, matchWrap());
        column.addView(accessCard, topMargin(10));
        discoverableButton = button(t("discoverable"), false, new View.OnClickListener() {
            public void onClick(View v) { perform(ACTION_DISCOVERABLE); }
        });
        discoverableButton.setTag("discoverable");
        column.addView(discoverableButton, topMargin(8));

        LinearLayout recentHeader = row();
        recentHeader.addView(label(t("recent"), 18, ink, true), new LinearLayout.LayoutParams(0, -2, 1));
        Button all = textButton(t("see_all"), new View.OnClickListener() {
            public void onClick(View v) { showHistory(); }
        });
        all.setTag("history");
        recentHeader.addView(all);
        column.addView(recentHeader, topMargin(23));
        recentList = vertical();
        column.addView(recentList, topMargin(8));

        section(column, t("nearby"));
        column.addView(label(t("nearby_hint"), 13, muted, false), topMargin(3));
        searchButton = button(t("search"), true, new View.OnClickListener() {
            public void onClick(View v) { perform(ACTION_SCAN); }
        });
        searchButton.setTag("search");
        column.addView(searchButton, topMargin(12));
        Button paired = button(t("paired_devices"), false, new View.OnClickListener() {
            public void onClick(View v) { perform(ACTION_PAIRED); }
        });
        paired.setTag("paired");
        column.addView(paired, topMargin(8));
        nearbyList = vertical();
        column.addView(nearbyList, topMargin(8));
        Button help = textButton(t("connection_help"), new View.OnClickListener() {
            public void onClick(View v) { showHelp(); }
        });
        help.setTag("help");
        column.addView(help, topMargin(14));
        TextView footer = label(t("footer"), 12, muted, false);
        footer.setGravity(Gravity.CENTER);
        column.addView(footer, topMargin(10));
        updateHome();
    }

    private void updateHome() {
        if (page != PAGE_HOME || powerButton == null || preferences == null || strings == null) return;
        int powerColor = powered ? 0xffb7f7de : Color.WHITE;
        powerButton.setBackground(ripple(powerColor, 80, powerColor));
        powerButton.setColorFilter(powered ? 0xff146b5b : 0xff3956c6);
        powerButton.setContentDescription(t(powered ? "power_off_accessible" : "power_on_accessible"));
        powerTitle.setText(t(powered ? (dataConnected ? "connected" : "on") : "off"));
        powerHint.setText(t(powered ? "power_off_hint" : "power_on_hint"));
        homeStatus.setText(strings.diagnostic(statusMessage));
        boolean idle = !powered && (statusMessage.equals("Ulink+ is off.") || statusMessage.equals("Turn on Ulink+ to get started."));
        homeStatus.setVisibility(idle ? View.GONE : View.VISIBLE);
        outgoingValue.setText(t(preferences.outgoing() == AppPreferences.OUT_PAIRED ? "paired_only" : "any_device"));
        incomingValue.setText(t(preferences.incoming() == AppPreferences.IN_NOBODY ? "no_one"
                : preferences.incoming() == AppPreferences.IN_PAIRED ? "paired_ask" : "anyone_ask"));
        View outgoing = screen.findViewWithTag("outgoing");
        View incoming = screen.findViewWithTag("incoming");
        if (outgoing != null) outgoing.setContentDescription(t("you_contact") + ". " + outgoingValue.getText());
        if (incoming != null) incoming.setContentDescription(t("contact_you") + ". " + incomingValue.getText());
        discoverableButton.setVisibility(powered && preferences.incoming() != AppPreferences.IN_NOBODY ? View.VISIBLE : View.GONE);
        listenButton.setVisibility(powered && preferences.incoming() != AppPreferences.IN_NOBODY
                && session != null && !session.hasActiveSession() ? View.VISIBLE : View.GONE);
        searchButton.setText(t(scanning ? "searching" : "search"));
        searchButton.setEnabled(!scanning);
        searchButton.setAlpha(scanning ? 0.65f : 1f);

        recentList.removeAllViews();
        List<AppPreferences.Contact> recent = preferences.history();
        if (recent.isEmpty()) recentList.addView(emptyCard("ic_clock", t("empty_history"), t("empty_history_hint")), matchWrap());
        else {
            LinearLayout list = card();
            for (int i = 0; i < recent.size() && i < 3; i++) {
                if (i > 0) list.addView(divider(), insetDivider());
                addHistoryRow(list, recent.get(i));
            }
            recentList.addView(list, matchWrap());
        }
        nearbyList.removeAllViews();
        List<BluetoothDevice> devices = new ArrayList<BluetoothDevice>(found.values());
        Collections.sort(devices, new Comparator<BluetoothDevice>() {
            public int compare(BluetoothDevice a, BluetoothDevice b) { return deviceName(a).compareToIgnoreCase(deviceName(b)); }
        });
        if (devices.isEmpty()) nearbyList.addView(emptyCard("ic_search", t("empty_nearby"),
                scanning ? t("searching") : t("empty_nearby_hint")), matchWrap());
        else {
            LinearLayout list = card();
            for (int i = 0; i < devices.size() && i < 50; i++) {
                if (i > 0) list.addView(divider(), insetDivider());
                final BluetoothDevice device = devices.get(i);
                String address;
                try { address = device.getAddress(); } catch (RuntimeException e) { address = ""; }
                LinearLayout item = actionRow("ic_bluetooth", deviceName(device),
                        address + "  ·  " + t(isPaired(device) ? "paired" : "not_paired"), null, new View.OnClickListener() {
                            public void onClick(View v) { chooseDevice(device); }
                        });
                item.setTag("device:" + address);
                list.addView(item, matchWrap());
            }
            nearbyList.addView(list, matchWrap());
        }
    }

    private void chooseOutgoing() {
        showDialog(dialog().setTitle(t("you_contact"))
                .setItems(new String[]{t("any_device"), t("paired_only")}, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) {
                        if (preferences.outgoing() == which) return;
                        boolean hadConnection = session != null && session.hasActiveSession();
                        preferences.setOutgoing(which);
                        restartAvailability();
                        if (hadConnection) toastKey("access_changed");
                        updateHome();
                    }
                }).setNegativeButton(t("cancel"), null));
    }

    private void chooseIncoming() {
        showDialog(dialog().setTitle(t("contact_you"))
                .setItems(new String[]{t("anyone_ask"), t("paired_ask"), t("no_one")}, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) {
                        if (preferences.incoming() == which) return;
                        boolean hadConnection = session != null && session.hasActiveSession();
                        preferences.setIncoming(which);
                        restartAvailability();
                        if (hadConnection) toastKey("access_changed");
                        updateHome();
                    }
                }).setNegativeButton(t("cancel"), null));
    }

    private void showSettings() {
        saveDraft();
        page = PAGE_SETTINGS;
        resetPageReferences();
        palette();
        LinearLayout column = newScreen();
        addBackHeader(column, t("settings"));
        column.addView(label(t("settings_subtitle"), 14, muted, false), topMargin(5));
        section(column, t("profile"));
        LinearLayout profile = card();
        LinearLayout nameRow = actionRow("ic_user", t("your_name"), preferences.name(), null, new View.OnClickListener() {
            public void onClick(View v) { editName(); }
        });
        nameRow.setTag("settings_name");
        profile.addView(nameRow, matchWrap());
        column.addView(profile, topMargin(10));
        column.addView(label(t("name_hint"), 12, muted, false), topMargin(7));
        section(column, t("appearance"));
        LinearLayout appearance = card();
        LinearLayout themeRow = actionRow("ic_theme", t("select_theme"), t(preferences.dark() ? "dark" : "light"), null, new View.OnClickListener() {
            public void onClick(View v) {
                showDialog(dialog().setTitle(t("select_theme")).setItems(new String[]{t("light"), t("dark")}, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) { preferences.setDark(which == 1); showSettings(); }
                }).setNegativeButton(t("cancel"), null));
            }
        });
        themeRow.setTag("settings_theme");
        appearance.addView(themeRow, matchWrap());
        appearance.addView(divider(), insetDivider());
        LinearLayout languageRow = actionRow("ic_globe", t("language"), AppText.languageName(preferences.language()), null, new View.OnClickListener() {
            public void onClick(View v) {
                showDialog(dialog().setTitle(t("select_language")).setItems(AppText.languageNames(), new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) {
                        String[] codes = AppText.codes();
                        if (which < 0 || which >= codes.length) return;
                        preferences.setLanguage(codes[which]);
                        strings = new AppText(codes[which]);
                        showSettings();
                    }
                }).setNegativeButton(t("cancel"), null));
            }
        });
        languageRow.setTag("settings_language");
        appearance.addView(languageRow, matchWrap());
        column.addView(appearance, topMargin(10));
        section(column, t("about"));
        TextView about = label(t("about_text"), 14, muted, false);
        about.setPadding(dp(16), dp(15), dp(16), dp(15));
        about.setBackground(outline(surface, 18, border));
        column.addView(about, topMargin(10));
        Button bt = button(t("bluetooth_settings"), false, new View.OnClickListener() {
            public void onClick(View v) {
                try { startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS)); }
                catch (RuntimeException e) { toast("Bluetooth settings are unavailable."); }
            }
        });
        bt.setTag("bluetooth_settings");
        column.addView(bt, topMargin(12));
    }

    private void editName() {
        final EditText edit = input();
        edit.setSingleLine(true);
        edit.setFilters(new InputFilter[]{new InputFilter.LengthFilter(40)});
        edit.setText(preferences.name());
        edit.selectAll();
        LinearLayout wrapper = vertical();
        wrapper.setPadding(dp(20), 0, dp(20), 0);
        wrapper.addView(edit, matchWrap());
        final AlertDialog ask = dialog().setTitle(t("your_name")).setView(wrapper)
                .setNegativeButton(t("cancel"), null).setPositiveButton(t("save"), null).create();
        ask.setOnShowListener(new DialogInterface.OnShowListener() {
            public void onShow(DialogInterface ignored) {
                ask.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {
                    public void onClick(View v) {
                        try { preferences.setName(edit.getText().toString()); }
                        catch (IllegalArgumentException e) { edit.setError(strings.diagnostic(e.getMessage())); return; }
                        ask.dismiss();
                        showSettings();
                    }
                });
            }
        });
        showDialog(ask);
    }

    private void showHistory() {
        saveDraft();
        page = PAGE_HISTORY;
        resetPageReferences();
        palette();
        LinearLayout column = newScreen();
        addBackHeader(column, t("recent"));
        column.addView(label(t("history_note"), 13, muted, false), topMargin(14));
        List<AppPreferences.Contact> items = preferences.history();
        if (items.isEmpty()) column.addView(emptyCard("ic_clock", t("empty_history"), t("empty_history_hint")), topMargin(14));
        else {
            LinearLayout list = card();
            for (int i = 0; i < items.size(); i++) {
                if (i > 0) list.addView(divider(), insetDivider());
                addHistoryRow(list, items.get(i));
            }
            column.addView(list, topMargin(14));
            Button clear = button(t("clear_history"), false, new View.OnClickListener() {
                public void onClick(View v) {
                    showDialog(dialog().setTitle(t("clear_history_title")).setMessage(t("clear_history_body"))
                            .setNegativeButton(t("cancel"), null).setPositiveButton(t("clear"), new DialogInterface.OnClickListener() {
                                public void onClick(DialogInterface d, int which) { preferences.clearHistory(); showHistory(); }
                            }));
                }
            });
            clear.setTag("clear_history");
            column.addView(clear, topMargin(16));
        }
    }

    private void addHistoryRow(LinearLayout parent, final AppPreferences.Contact item) {
        String date = item.connectedAt <= 0 ? "" : DateFormat.getDateInstance(DateFormat.MEDIUM, strings.locale()).format(new Date(item.connectedAt));
        String subtitle = date.isEmpty() ? item.address : date + "  ·  " + item.address;
        LinearLayout entry = actionRow("ic_user", item.name, subtitle, null, new View.OnClickListener() {
            public void onClick(View v) { chooseHistory(item); }
        });
        entry.setTag("history:" + item.address);
        parent.addView(entry, matchWrap());
    }

    private void showChat() {
        saveDraft();
        page = PAGE_CHAT;
        resetPageReferences();
        palette();
        LinearLayout column = newScreen();
        addBackHeader(column, conversationName.isEmpty() ? t("chat") : conversationName);
        chatStatus = label(strings.diagnostic(statusMessage), 13, muted, false);
        column.addView(chatStatus, topMargin(12));
        transcriptScroll = new ScrollView(this);
        transcriptScroll.setFillViewport(true);
        transcriptScroll.setBackground(outline(surface, 18, border));
        transcript = label(transcriptText.length() == 0 ? t("empty_messages") : transcriptText.toString(), 15, ink, false);
        transcript.setTextIsSelectable(true);
        transcript.setPadding(dp(16), dp(16), dp(16), dp(16));
        transcriptScroll.addView(transcript);
        LinearLayout.LayoutParams transcriptParams = new LinearLayout.LayoutParams(-1, dp(230));
        transcriptParams.topMargin = dp(14);
        column.addView(transcriptScroll, transcriptParams);
        message = input();
        message.setHint(t("message_hint"));
        message.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        message.setMinLines(2); message.setMaxLines(5); message.setText(messageDraft);
        column.addView(message, topMargin(10));
        LinearLayout controls = row();
        sendButton = button(t("send"), true, new View.OnClickListener() {
            public void onClick(View v) { startSend(1, message.getText().toString(), sessionId()); }
        });
        sendButton.setTag("send");
        repeatButton = button(t("repeat"), false, new View.OnClickListener() {
            public void onClick(View v) { askRepeat(); }
        });
        repeatButton.setTag("repeat");
        stopRepeatButton = button(t("stop"), false, new View.OnClickListener() {
            public void onClick(View v) { if (sender != null) sender.stop(); }
        });
        stopRepeatButton.setTag("stop");
        controls.addView(sendButton, weighted());
        LinearLayout.LayoutParams middle = weighted(); middle.setMargins(dp(6), 0, dp(6), 0);
        controls.addView(repeatButton, middle);
        controls.addView(stopRepeatButton, weighted());
        column.addView(controls, topMargin(10));
        progress = label(progressText(), 12, muted, false);
        column.addView(progress, topMargin(8));
        Button disconnect = button(t("disconnect"), false, new View.OnClickListener() {
            public void onClick(View v) { restartAvailability(); showHome(); }
        });
        disconnect.setTag("disconnect");
        column.addView(disconnect, topMargin(14));
        column.addView(label(t("chat_footer"), 12, muted, false), topMargin(12));
        updateChat();
    }

    private void updateChat() {
        if (screen != null) screen.setKeepScreenOn(sender != null && sender.isActive());
        if (page != PAGE_CHAT || sendButton == null) return;
        boolean busy = sender != null && sender.isActive();
        boolean connected = dataConnected && sessionId() != 0;
        sendButton.setEnabled(connected && !busy);
        repeatButton.setEnabled(connected && !busy);
        stopRepeatButton.setEnabled(busy);
        sendButton.setAlpha(connected && !busy ? 1f : .45f);
        repeatButton.setAlpha(connected && !busy ? 1f : .45f);
        stopRepeatButton.setAlpha(busy ? 1f : .45f);
        chatStatus.setText(strings.diagnostic(statusMessage));
        progress.setText(progressText());
    }

    private String progressText() {
        if (progressKey == null) return "";
        if ("progress_error".equals(progressKey))
            return fmt(progressKey, number(progressDone), number(progressTotal), strings.diagnostic(progressError));
        return fmt(progressKey, number(progressDone), number(progressTotal));
    }

    private void showHelp() {
        showDialog(dialog().setTitle(t("connection_help")).setMessage(t("help_body"))
                .setPositiveButton(t("ok"), null));
    }

    private void addBackHeader(LinearLayout column, String title) {
        LinearLayout header = row();
        ImageButton back = iconButton("ic_back", ink, surface, t("back"), new View.OnClickListener() {
            public void onClick(View v) { showHome(); }
        });
        back.setTag("back");
        if (strings.rtl()) back.setScaleX(-1f);
        header.addView(back, new LinearLayout.LayoutParams(dp(46), dp(46)));
        TextView heading = label(title, 23, ink, true);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1);
        p.setMarginStart(dp(13));
        header.addView(heading, p);
        column.addView(header, matchWrap());
    }

    private AlertDialog.Builder dialog() {
        return new AlertDialog.Builder(this, preferences.dark()
                ? android.R.style.Theme_Material_Dialog_Alert : android.R.style.Theme_Material_Light_Dialog_Alert);
    }
    private AlertDialog showDialog(AlertDialog.Builder builder) {
        AlertDialog result = builder.create();
        showDialog(result);
        return result;
    }
    private void showDialog(AlertDialog dialog) {
        dialog.show();
        Window window = dialog.getWindow();
        if (window != null) window.getDecorView().setLayoutDirection(
                strings.rtl() ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
    }
    private void toast(String text) { Toast.makeText(this, strings.diagnostic(text), Toast.LENGTH_LONG).show(); }
    private void toastKey(String key) { Toast.makeText(this, t(key), Toast.LENGTH_LONG).show(); }
    private String shortMessage(Throwable value) {
        String text = value.getMessage();
        if (text == null) return "";
        text = text.replace('\n', ' ').replace('\r', ' ');
        return text.length() > 120 ? text.substring(0, 120) : text;
    }
    private int dp(int value) { return (int) (value * getResources().getDisplayMetrics().density + 0.5f); }
    private int drawableId(String name) { return getResources().getIdentifier(name, "drawable", getPackageName()); }
    private GradientDrawable box(int color, int radius) {
        GradientDrawable result = new GradientDrawable(); result.setColor(color); result.setCornerRadius(dp(radius)); return result;
    }
    private GradientDrawable outline(int color, int radius, int stroke) {
        GradientDrawable result = box(color, radius); result.setStroke(dp(1), stroke); return result;
    }
    private RippleDrawable ripple(int color, int radius, int stroke) {
        int touch = preferences.dark() ? 0x339fb9ff : 0x263759d3;
        return new RippleDrawable(ColorStateList.valueOf(touch), outline(color, radius, stroke), box(Color.WHITE, radius));
    }
    private TextView label(String value, int size, int color, boolean bold) {
        TextView result = new TextView(this);
        result.setText(value); result.setTextSize(size); result.setTextColor(color);
        if (bold) result.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return result;
    }
    private ImageView icon(String name, int color, int size) {
        ImageView result = new ImageView(this);
        result.setImageResource(drawableId(name));
        if (color != 0) result.setColorFilter(color);
        result.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return result;
    }
    private ImageButton iconButton(String name, int tint, int bg, String description, View.OnClickListener click) {
        ImageButton result = new ImageButton(this);
        result.setImageResource(drawableId(name)); result.setColorFilter(tint);
        result.setBackground(ripple(bg, 15, border)); result.setPadding(dp(12), dp(12), dp(12), dp(12));
        result.setContentDescription(description); result.setOnClickListener(click);
        return result;
    }
    private LinearLayout card() {
        LinearLayout result = vertical(); result.setBackground(outline(surface, 18, border)); return result;
    }
    private View divider() { View line = new View(this); line.setBackgroundColor(border); return line; }
    private LinearLayout.LayoutParams insetDivider() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, dp(1));
        p.setMarginStart(dp(70)); p.setMarginEnd(dp(15)); return p;
    }
    private LinearLayout actionRow(String iconName, String title, String subtitle, String valueTag, View.OnClickListener click) {
        LinearLayout item = row();
        item.setPadding(dp(14), dp(13), dp(14), dp(13));
        item.setMinimumHeight(dp(70));
        item.setBackground(ripple(0x00000000, 14, 0x00000000));
        item.setOnClickListener(click); item.setFocusable(true);
        FrameLayout badge = new FrameLayout(this); badge.setBackground(box(soft, 14));
        badge.addView(icon(iconName, accent, 22), new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER));
        item.addView(badge, new LinearLayout.LayoutParams(dp(42), dp(42)));
        LinearLayout text = vertical();
        TextView primary = label(title, 14, ink, true);
        TextView secondary = label(subtitle, 13, muted, false);
        if (valueTag != null) secondary.setTag(valueTag);
        text.addView(primary, matchWrap()); text.addView(secondary, topMargin(3));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1); p.setMarginStart(dp(12));
        item.addView(text, p);
        ImageView arrow = icon("ic_chevron", muted, 19);
        if (strings.rtl()) arrow.setScaleX(-1f);
        item.addView(arrow, new LinearLayout.LayoutParams(dp(19), dp(19)));
        item.setContentDescription(title + ". " + subtitle);
        return item;
    }
    private LinearLayout emptyCard(String iconName, String title, String subtitle) {
        LinearLayout item = row();
        item.setPadding(dp(15), dp(15), dp(15), dp(15)); item.setBackground(outline(surface, 18, border));
        FrameLayout badge = new FrameLayout(this); badge.setBackground(box(soft, 14));
        badge.addView(icon(iconName, accent, 22), new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER));
        item.addView(badge, new LinearLayout.LayoutParams(dp(42), dp(42)));
        LinearLayout text = vertical();
        text.addView(label(title, 14, ink, true), matchWrap()); text.addView(label(subtitle, 12, muted, false), topMargin(3));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1); p.setMarginStart(dp(12));
        item.addView(text, p); return item;
    }
    private EditText input() {
        EditText result = new EditText(this);
        result.setTextColor(ink); result.setHintTextColor(muted);
        result.setBackground(outline(surface, 16, border)); result.setPadding(dp(14), dp(10), dp(14), dp(10));
        return result;
    }
    private void section(LinearLayout column, String text) { column.addView(label(text, 18, ink, true), topMargin(23)); }
    private LinearLayout vertical() { LinearLayout result = new LinearLayout(this); result.setOrientation(LinearLayout.VERTICAL); return result; }
    private LinearLayout row() { LinearLayout result = new LinearLayout(this); result.setOrientation(LinearLayout.HORIZONTAL); result.setGravity(Gravity.CENTER_VERTICAL); return result; }
    private Button button(String text, boolean primary, View.OnClickListener listener) {
        Button result = new Button(this);
        result.setText(text); result.setAllCaps(false); result.setTextSize(14); result.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        result.setTextColor(primary ? onAccent : ink); result.setBackground(ripple(primary ? accent : surface, 15, primary ? accent : border));
        result.setPadding(dp(10), dp(11), dp(10), dp(11)); result.setMinHeight(dp(50)); result.setOnClickListener(listener); return result;
    }
    private Button textButton(String text, View.OnClickListener listener) {
        Button result = new Button(this); result.setText(text); result.setAllCaps(false); result.setTextSize(13);
        result.setTypeface(Typeface.DEFAULT, Typeface.BOLD); result.setTextColor(accent); result.setBackground(ripple(0x00000000, 10, 0x00000000));
        result.setMinHeight(dp(42)); result.setMinWidth(0); result.setPadding(dp(8), 0, dp(8), 0); result.setOnClickListener(listener); return result;
    }
    private LinearLayout.LayoutParams weighted() { return new LinearLayout.LayoutParams(0, -2, 1); }
    private LinearLayout.LayoutParams matchWrap() { return new LinearLayout.LayoutParams(-1, -2); }
    private LinearLayout.LayoutParams topMargin(int value) { LinearLayout.LayoutParams p = matchWrap(); p.topMargin = dp(value); return p; }
}
