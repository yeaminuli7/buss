package io.github.yeaminuli7.ulinkplus;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothServerSocket;
import android.bluetooth.BluetoothSocket;

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/** User-initiated, foreground-only experimental classic RFCOMM session. */
public final class BluetoothSession {
    private static final int STAGE_CONTROL = 1, STAGE_SEND = 2, STAGE_RESPONSE = 3,
            STAGE_REQUEST = 4, STAGE_USER = 5, STAGE_DATA = 6;
    public interface Listener {
        void state(long sessionId, String text, boolean connected);
        void dataConnected(long sessionId, String deviceAddress, String deviceName);
        void invitation(long sessionId, String requestName, String deviceAddress);
        void received(long sessionId, String json);
        void notice(long sessionId, String text);
    }

    private final Object lock = new Object();
    private final Object dataWriteLock = new Object();
    private final Object controlWriteLock = new Object();
    // A cancelled worker must finish registering/closing its server before a
    // newer session tries to register the same UUID.
    private final Object serverCreateLock = new Object();
    private final BluetoothAdapter adapter;
    private final Listener listener;
    private final long outgoingTimeoutMs;
    private final long incomingTimeoutMs;
    private long generation;
    private int stage;
    private boolean active;
    private boolean outgoing;
    private boolean accepted;
    private boolean invitationPending;
    private boolean connected;
    private boolean pairedOnly;
    private String displayName = WireProtocol.DISPLAY_NAME;
    private String invitationName;
    private BluetoothDevice peer;
    private String peerAddress;
    private BluetoothSocket pendingSocket;
    private BluetoothSocket control;
    private BluetoothSocket data;
    private BluetoothServerSocket controlServer;
    private BluetoothServerSocket dataServer;

    public BluetoothSession(BluetoothAdapter adapter, Listener listener) {
        this(adapter, listener, 60000, 45000);
    }

    // Short timeouts are injectable only by host tests.
    BluetoothSession(BluetoothAdapter adapter, Listener listener, long outgoingMs, long incomingMs) {
        if (adapter == null || listener == null || outgoingMs < 1 || incomingMs < 1) throw new IllegalArgumentException();
        this.adapter = adapter;
        this.listener = listener;
        this.outgoingTimeoutMs = outgoingMs;
        this.incomingTimeoutMs = incomingMs;
    }

    public boolean isCurrent(long id) {
        synchronized (lock) { return generation == id; }
    }

    public long connectedId() {
        synchronized (lock) { return active && connected && data != null ? generation : 0; }
    }

    public boolean hasActiveSession() {
        synchronized (lock) { return active; }
    }

    public boolean requiresPairedPeer(String address) {
        synchronized (lock) {
            return active && pairedOnly && peerAddress != null && peerAddress.equalsIgnoreCase(address);
        }
    }

    public long connect(final BluetoothDevice device) {
        return connect(device, WireProtocol.DISPLAY_NAME, false);
    }

    public long connect(final BluetoothDevice device, String name, boolean requirePaired) {
        if (device == null) throw new IllegalArgumentException("Choose a device first.");
        final String normalizedName = WireProtocol.normalizeName(name);
        if (requirePaired && !isPaired(device)) throw new IllegalArgumentException("Pair this device first, or change outgoing access.");
        final String address = device.getAddress();
        stop();
        final long id;
        synchronized (lock) {
            id = ++generation;
            active = true;
            outgoing = true;
            stage = STAGE_CONTROL;
            pairedOnly = requirePaired;
            displayName = normalizedName;
            peer = device;
            peerAddress = address;
        }
        listener.state(id, "Opening the control connection…", false);
        timeout(id, outgoingTimeoutMs);
        thread("UlinkControlConnect", new Runnable() {
            public void run() { connectControl(id, device); }
        });
        return id;
    }

    public long listen() { return listen(false); }

    /** Listens until stopped; the Activity closes it whenever it leaves the foreground. */
    public long listen(boolean requirePaired) {
        stop();
        final long id;
        synchronized (lock) {
            id = ++generation;
            active = true;
            outgoing = false;
            pairedOnly = requirePaired;
        }
        listener.state(id, "Opening the invitation listener…", false);
        thread("UlinkControlListen", new Runnable() {
            public void run() { acceptControl(id); }
        });
        return id;
    }

    /** Invalidate before closing, so an old worker can never attach to a new session. */
    public void stop() {
        Closeable[] closing;
        synchronized (lock) {
            ++generation;
            closing = drainLocked();
        }
        closeAll(closing);
    }

    private Closeable[] drainLocked() {
        active = false;
        outgoing = false;
        accepted = false;
        invitationPending = false;
        connected = false;
        stage = 0;
        pairedOnly = false;
        displayName = WireProtocol.DISPLAY_NAME;
        invitationName = null;
        peer = null;
        peerAddress = null;
        Closeable[] closing = { pendingSocket, control, data, controlServer, dataServer };
        pendingSocket = null;
        control = null;
        data = null;
        controlServer = null;
        dataServer = null;
        return closing;
    }

    private void fail(long id, String reason) {
        Closeable[] closing;
        synchronized (lock) {
            if (!active || generation != id) return;
            closing = drainLocked();
        }
        closeAll(closing);
        listener.state(id, reason, false);
    }

    private boolean currentActive(long id) {
        synchronized (lock) { return active && generation == id; }
    }

    private void updateStage(long id, int value) {
        synchronized (lock) { if (active && generation == id) stage = value; }
    }

    private boolean setPending(long id, BluetoothSocket socket) {
        synchronized (lock) {
            if (!active || generation != id) return false;
            pendingSocket = socket;
            return true;
        }
    }

    private boolean setControl(long id, BluetoothSocket socket) {
        synchronized (lock) {
            if (!active || generation != id) return false;
            if (pendingSocket == socket) pendingSocket = null;
            control = socket;
            return true;
        }
    }

    private void connectControl(long id, BluetoothDevice device) {
        BluetoothSocket socket = null;
        int stage = 0; // 0 create, 1 connect, 2 send invitation, 3 read response
        try {
            boolean requirePaired;
            synchronized (lock) {
                if (!active || generation != id) return;
                requirePaired = pairedOnly;
            }
            if (requirePaired && !isPaired(device)) {
                fail(id, "This device is no longer paired. Pair it first, or change outgoing access.");
                return;
            }
            socket = device.createInsecureRfcommSocketToServiceRecord(WireProtocol.AWAIT_UUID);
            if (!setPending(id, socket)) { closeOne(socket); return; }
            stage = 1;
            socket.connect();
            if (!setControl(id, socket)) { closeOne(socket); return; }
            stage = 2;
            updateStage(id, STAGE_SEND);
            String name;
            synchronized (lock) { name = displayName; }
            listener.state(id, "Control connected. Sending invitation…", false);
            writeControl(id, WireProtocol.requestPacket(name));
            updateStage(id, STAGE_RESPONSE);
            listener.state(id, "Invitation sent. Accept it on the other phone.", false);
            stage = 3;
            readControl(id, socket);
        } catch (IOException | RuntimeException e) {
            closeOne(socket);
            String message;
            if (stage == 0) message = "Could not create a control socket. Check Bluetooth permissions.";
            else if (stage == 1) message = "Could not open the control connection. Check the selected phone and keep UltraLink on and open. Pairing may help.";
            else if (stage == 2) message = "Control connected, but the invitation could not be sent. Check UltraLink is on.";
            else message = "The invitation response failed. Check UltraLink is on and ready to accept.";
            fail(id, message + " " + detail(e));
        }
    }

    private void acceptControl(long id) {
        BluetoothServerSocket server = null;
        BluetoothSocket socket = null;
        try {
            synchronized (serverCreateLock) {
                if (!currentActive(id)) return;
                server = adapter.listenUsingInsecureRfcommWithServiceRecord("UlinkPlusAwait", WireProtocol.AWAIT_UUID);
                synchronized (lock) {
                    if (!active || generation != id) { closeOne(server); return; }
                    controlServer = server;
                }
            }
            listener.state(id, "Listening for an invitation. The other phone may not discover this app.", false);
            while (currentActive(id)) {
                socket = server.accept();
                BluetoothDevice remote = socket.getRemoteDevice();
                boolean requirePaired;
                synchronized (lock) {
                    if (!active || generation != id) { closeOne(socket); return; }
                    requirePaired = pairedOnly;
                }
                if (remote == null || (requirePaired && !isPaired(remote))) {
                    closeOne(socket);
                    socket = null;
                    listener.notice(id, "Blocked a connection from an unpaired device.");
                    continue;
                }
                synchronized (lock) {
                    if (!active || generation != id) { closeOne(socket); return; }
                    controlServer = null;
                    peer = remote;
                    peerAddress = remote.getAddress();
                    control = socket;
                    stage = STAGE_REQUEST;
                }
                closeOne(server);
                timeout(id, incomingTimeoutMs);
                listener.state(id, "Control connected. Waiting for an invitation…", false);
                readControl(id, socket);
                return;
            }
        } catch (IOException | RuntimeException e) {
            closeOne(socket);
            closeOne(server);
            fail(id, "Invitation listener stopped. " + detail(e));
        }
    }

    private void readControl(long id, BluetoothSocket socket) throws IOException {
        InputStream input = socket.getInputStream();
        try {
        while (currentActive(id)) {
            int marker = input.read();
            if (marker < 0) break;
            if (marker == WireProtocol.TALK_REQUEST) {
                String name = readUnframedName(input);
                String address;
                synchronized (lock) {
                    if (!active || generation != id) return;
                    if (outgoing || accepted || invitationPending) {
                        throw new IOException("Unexpected invitation");
                    }
                    invitationPending = true;
                    invitationName = name;
                    stage = STAGE_USER;
                    address = peerAddress;
                }
                listener.invitation(id, name, address == null ? "unknown" : address);
            } else if (marker == WireProtocol.TALK_ACCEPT) {
                BluetoothDevice remote;
                synchronized (lock) {
                    if (!active || generation != id) return;
                    if (!outgoing || accepted) throw new IOException("Unexpected accept");
                    accepted = true;
                    stage = STAGE_DATA;
                    remote = peer;
                }
                listener.state(id, "Invitation accepted. Connecting the data channel…", false);
                final BluetoothDevice target = remote;
                thread("UlinkDataConnect", new Runnable() {
                    public void run() { connectData(id, target); }
                });
            } else if (marker == WireProtocol.TALK_REFUSE) {
                fail(id, "The other phone declined the invitation.");
                return;
            } else if (marker == WireProtocol.TALK_CANCEL || marker == WireProtocol.TALK_TIMEOUT
                    || marker == WireProtocol.CLOSE_BT) {
                fail(id, "The other phone cancelled or closed the invitation.");
                return;
            } else if (marker == WireProtocol.CALL_REQUEST) {
                readUnframedName(input);
                writeControl(id, new byte[]{(byte) WireProtocol.CALL_REFUSE});
                fail(id, "Voice calls are not supported in this experimental build.");
                return;
            } else {
                throw new IOException("Unknown control marker 0x" + Integer.toHexString(marker));
            }
        }
        } catch (IOException e) {
            // A peer closing RFCOMM often reports IOException instead of EOF.
            // After acceptance, the await socket is no longer the data socket.
            synchronized (lock) {
                if (!active || generation != id) return;
                if (!accepted) throw e;
            }
        }
        // The original may close its await channel after accepting. That alone
        // must not tear down an already-negotiating or connected data channel.
        boolean acceptedHere;
        synchronized (lock) {
            if (!active || generation != id) return;
            acceptedHere = accepted;
            if (control == socket) control = null;
        }
        closeOne(socket);
        if (!acceptedHere) fail(id, "Control closed before acceptance. Keep UltraLink on and check for an invitation.");
    }

    /** No length terminator exists on this field in the inspected original. */
    private static String readUnframedName(InputStream input) throws IOException {
        byte[] bytes = new byte[WireProtocol.MAX_NAME_BYTES];
        int size = 0;
        long end = System.currentTimeMillis() + 800;
        long lastByte = 0;
        while (System.currentTimeMillis() < end && size < bytes.length) {
            int available = input.available();
            if (available > 0) {
                int count = input.read(bytes, size, Math.min(available, bytes.length - size));
                if (count < 0) break;
                if (count > 0) { size += count; lastByte = System.currentTimeMillis(); }
            } else {
                if (size > 0 && System.currentTimeMillis() - lastByte >= 180) break;
                try { Thread.sleep(25); }
                catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new IOException("Interrupted", e); }
            }
        }
        return new String(bytes, 0, size, StandardCharsets.UTF_8);
    }

    public void acceptInvitation(final long id) {
        boolean blocked;
        synchronized (lock) {
            if (!active || generation != id || !invitationPending || outgoing) return;
            blocked = pairedOnly && !isPaired(peer);
            if (!blocked) { invitationPending = false; stage = STAGE_DATA; }
        }
        if (blocked) {
            listener.notice(id, "Invitation blocked because the device is no longer paired.");
            rejectInvitation(id);
            return;
        }
        listener.state(id, "Preparing the data listener…", false);
        thread("UlinkDataListen", new Runnable() {
            public void run() { acceptData(id); }
        });
    }

    public void rejectInvitation(final long id) {
        synchronized (lock) {
            if (!active || generation != id || !invitationPending) return;
            invitationPending = false;
        }
        thread("UlinkReject", new Runnable() {
            public void run() {
                try { writeControl(id, new byte[]{(byte) WireProtocol.TALK_REFUSE}); }
                catch (IOException | RuntimeException ignored) { }
                fail(id, "Invitation declined.");
            }
        });
    }

    private void acceptData(long id) {
        BluetoothServerSocket server = null;
        try {
            synchronized (serverCreateLock) {
                if (!currentActive(id)) return;
                server = adapter.listenUsingInsecureRfcommWithServiceRecord("UlinkPlusText", WireProtocol.DATA_UUID);
                synchronized (lock) {
                    if (!active || generation != id) { closeOne(server); return; }
                    dataServer = server;
                    accepted = true;
                }
            }
            // Listener is ready before the original receives its acceptance.
            writeControl(id, new byte[]{(byte) WireProtocol.TALK_ACCEPT});
            listener.state(id, "Invitation accepted. Waiting for the data channel…", false);
            while (currentActive(id)) {
                BluetoothSocket socket = server.accept();
                String address = socket.getRemoteDevice().getAddress();
                boolean same;
                synchronized (lock) {
                    same = active && generation == id && peerAddress != null && peerAddress.equals(address);
                }
                if (!same) { closeOne(socket); continue; }
                // Track the accepted socket even if opening its streams fails.
                if (!setPending(id, socket)) { closeOne(socket); return; }
                synchronized (lock) { if (dataServer == server) dataServer = null; }
                closeOne(server);
                installData(id, socket);
                return;
            }
        } catch (IOException | RuntimeException e) {
            closeOne(server);
            fail(id, "Data listener failed. " + detail(e));
        }
    }

    private void connectData(long id, BluetoothDevice device) {
        if (device == null) { fail(id, "The peer device is unavailable."); return; }
        IOException last = null;
        for (int attempt = 0; attempt < 3 && currentActive(id); attempt++) {
            BluetoothSocket socket = null;
            try {
                socket = device.createInsecureRfcommSocketToServiceRecord(WireProtocol.DATA_UUID);
                if (!setPending(id, socket)) { closeOne(socket); return; }
                socket.connect();
                installData(id, socket);
                return;
            } catch (IOException e) {
                last = e;
                closeOne(socket);
                synchronized (lock) { if (pendingSocket == socket) pendingSocket = null; }
                if (attempt < 2 && currentActive(id)) {
                    try { Thread.sleep(500); }
                    catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); return; }
                }
            } catch (RuntimeException e) {
                closeOne(socket);
                fail(id, "Bluetooth connection failed or permission was revoked. " + detail(e));
                return;
            }
        }
        fail(id, "Data connection failed. UltraLink compatibility is not confirmed. " + detail(last));
    }

    private void installData(long id, BluetoothSocket socket) throws IOException {
        InputStream input = socket.getInputStream();
        // Check output stream availability before declaring the socket connected.
        socket.getOutputStream();
        BluetoothDevice remote;
        String address;
        String requestedName;
        synchronized (lock) {
            if (!active || generation != id) { closeOne(socket); return; }
            if (pairedOnly && !isPaired(peer)) throw new IOException("Device is no longer paired");
            if (pendingSocket == socket) pendingSocket = null;
            data = socket;
            connected = true;
            remote = peer;
            address = peerAddress;
            requestedName = invitationName;
        }
        String name = requestedName;
        if (name == null || name.trim().isEmpty()) {
            try { name = remote == null ? null : remote.getName(); }
            catch (RuntimeException ignored) { name = null; }
        }
        listener.dataConnected(id, address, name);
        listener.state(id, "Connected. Check the other phone for delivery.", true);
        try {
            while (currentActive(id)) {
                WireProtocol.Frame frame = WireProtocol.readFrame(input);
                if (frame == null) { fail(id, "The data channel closed."); return; }
                if (frame.type == WireProtocol.TEXT) {
                    listener.received(id, frame.payload);
                } else if (frame.type == WireProtocol.VERSION) {
                    listener.notice(id, "Peer sent version information.");
                } else if (frame.type == WireProtocol.DISCONNECT) {
                    fail(id, "The other phone disconnected.");
                    return;
                } else if (frame.type == WireProtocol.CALL_REQUEST) {
                    write(new byte[]{(byte) WireProtocol.CALL_REFUSE}, id);
                    listener.notice(id, "A voice request was declined; this build supports text only.");
                } else if (frame.type == WireProtocol.END_CALL) {
                    write(new byte[]{(byte) WireProtocol.END_CALL_REPLY}, id);
                    listener.notice(id, "Voice calling is not supported.");
                }
                // TALK_STOP and END_CALL_REPLY do not carry a payload.
            }
        } catch (IOException | RuntimeException e) {
            fail(id, "Data channel ended or received an unsupported frame. " + detail(e));
        }
    }

    private void writeControl(long id, byte[] bytes) throws IOException {
        synchronized (controlWriteLock) {
            BluetoothSocket socket;
            synchronized (lock) {
                if (!active || generation != id || control == null) throw new IOException("Control channel closed");
                socket = control;
            }
            OutputStream output = socket.getOutputStream();
            output.write(bytes);
            output.flush();
        }
    }

    /** The connection id pins a repeat run to exactly the originally selected peer. */
    public void write(byte[] bytes, long id) throws IOException {
        synchronized (dataWriteLock) {
            BluetoothSocket socket;
            BluetoothDevice remote;
            boolean requirePaired;
            synchronized (lock) {
                if (!active || generation != id || !connected || data == null) {
                    throw new IOException("That connection is no longer active");
                }
                socket = data;
                remote = peer;
                requirePaired = pairedOnly;
            }
            if (requirePaired && !isPaired(remote)) {
                fail(id, "The device is no longer paired; the connection was closed.");
                throw new IOException("Device is no longer paired");
            }
            try {
                OutputStream output = socket.getOutputStream();
                output.write(bytes);
                output.flush();
            } catch (IOException e) {
                fail(id, "Bluetooth write failed. " + detail(e));
                throw e;
            } catch (RuntimeException e) {
                fail(id, "Bluetooth write failed or permission was revoked.");
                throw new IOException("Bluetooth write failed or permission was revoked", e);
            }
        }
    }

    private void timeout(final long id, final long duration) {
        thread("UlinkTimeout", new Runnable() {
            public void run() {
                try { Thread.sleep(duration); }
                catch (InterruptedException ignored) { Thread.currentThread().interrupt(); return; }
                Closeable[] closing;
                int timedOutStage;
                synchronized (lock) {
                    if (!active || generation != id || connected) return;
                    // Check and invalidate atomically; a data connection cannot
                    // slip in between the timeout check and the close.
                    timedOutStage = stage;
                    closing = drainLocked();
                }
                closeAll(closing);
                String reason;
                if (timedOutStage == STAGE_CONTROL) reason = "Control connection timed out. Check the selected phone and keep UltraLink on.";
                else if (timedOutStage == STAGE_SEND) reason = "Sending the invitation timed out. Check Bluetooth and UltraLink.";
                else if (timedOutStage == STAGE_RESPONSE) reason = "No invitation response. Check the other phone and try again.";
                else if (timedOutStage == STAGE_REQUEST) reason = "Control connected, but no invitation arrived in time.";
                else if (timedOutStage == STAGE_USER) reason = "The invitation timed out before it was accepted.";
                else reason = "Data connection timed out after acceptance. UltraLink compatibility is not confirmed.";
                listener.state(id, reason, false);
            }
        });
    }

    /** Pairing is a local access filter, not authentication of an insecure socket. */
    private static boolean isPaired(BluetoothDevice device) {
        try { return device != null && device.getBondState() == BluetoothDevice.BOND_BONDED; }
        catch (RuntimeException e) { return false; }
    }

    private static void thread(String name, Runnable task) {
        Thread t = new Thread(task, name);
        t.setDaemon(true);
        t.start();
    }

    private static void closeAll(Closeable[] resources) {
        for (Closeable c : resources) closeOne(c);
    }
    private static void closeOne(Closeable resource) {
        if (resource == null) return;
        try { resource.close(); } catch (IOException | RuntimeException ignored) { }
    }
    private static String detail(Throwable e) {
        if (e == null || e.getMessage() == null) return "";
        String message = e.getMessage().replace('\n', ' ').replace('\r', ' ');
        if (message.length() > 120) message = message.substring(0, 120);
        return "(" + message + ")";
    }
}
