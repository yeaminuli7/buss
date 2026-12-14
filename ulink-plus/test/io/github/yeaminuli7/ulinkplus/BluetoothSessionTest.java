package io.github.yeaminuli7.ulinkplus;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;

import java.io.IOException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/** Exercises session logic against host pipe fakes, not an actual Android Bluetooth stack. */
public final class BluetoothSessionTest {
    private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
    private static void waitFor(CountDownLatch latch, String message) throws Exception {
        check(latch.await(5, TimeUnit.SECONDS), message);
    }
    static final class Recorder implements BluetoothSession.Listener {
        final CountDownLatch listening = new CountDownLatch(1);
        final CountDownLatch invited = new CountDownLatch(1);
        final CountDownLatch connected = new CountDownLatch(1);
        final CountDownLatch received = new CountDownLatch(1);
        final CountDownLatch declined = new CountDownLatch(1);
        final CountDownLatch blocked = new CountDownLatch(1);
        final AtomicLong inviteId = new AtomicLong();
        final AtomicReference<String> payload = new AtomicReference<String>();
        final AtomicReference<String> last = new AtomicReference<String>();
        final String expectedName, expectedAddress;
        Recorder() { this("Ulink+", "BB"); }
        Recorder(String name, String address) { expectedName = name; expectedAddress = address; }
        public void state(long id, String text, boolean ready) {
            last.set(text);
            if (text.startsWith("Listening for")) listening.countDown();
            if (text.contains("declined")) declined.countDown();
            if (ready) connected.countDown();
        }
        public void dataConnected(long id, String address, String name) { }
        public void invitation(long id, String name, String address) {
            check(name.equals(expectedName), "invitation name: " + name);
            check(address.equals(expectedAddress), "invitation peer address: " + address);
            inviteId.set(id); invited.countDown();
        }
        public void received(long id, String json) { payload.set(json); received.countDown(); }
        public void notice(long id, String text) { if (text.contains("Blocked")) blocked.countDown(); }
    }
    public static void main(String[] args) throws Exception {
        testExchangeAndSamePeerGuard();
        testRefusal();
        testPairingPolicyAndCustomName();
        testRapidListenerRestart();
        testStageDiagnostics();
        testTimeoutDiagnostics();
        System.out.println("BluetoothSessionTest: PASS (host fakes, not physical devices)");
    }
    private static void testExchangeAndSamePeerGuard() throws Exception {
        BluetoothAdapter a = new BluetoothAdapter("AA");
        BluetoothAdapter b = new BluetoothAdapter("BB");
        BluetoothAdapter stranger = new BluetoothAdapter("CC");
        Recorder ra = new Recorder();
        Recorder rb = new Recorder();
        BluetoothSession left = new BluetoothSession(a, ra);
        BluetoothSession right = new BluetoothSession(b, rb);
        CountDownLatch gateEntered = new CountDownLatch(1);
        CountDownLatch gateRelease = new CountDownLatch(1);
        BluetoothSocket.gate("BB", WireProtocol.DATA_UUID, gateEntered, gateRelease);
        left.listen();
        waitFor(ra.listening, "control server did not start: " + ra.last.get());
        right.connect(b.getDevice("AA"));
        waitFor(ra.invited, "invitation not received: " + rb.last.get());
        left.acceptInvitation(ra.inviteId.get());
        waitFor(gateEntered, "data client did not start");
        BluetoothDevice attackerView = stranger.getDevice("AA");
        BluetoothSocket wrongPeer = attackerView.createInsecureRfcommSocketToServiceRecord(WireProtocol.DATA_UUID);
        wrongPeer.connect();
        // The first data socket belongs to CC, not the inviting BB. It must not
        // produce a connected event; only the matching peer may open chat.
        Thread.sleep(150);
        check(left.connectedId() == 0, "accepted a different peer's data socket");
        wrongPeer.close();
        gateRelease.countDown();
        BluetoothSocket.clearGate();
        waitFor(ra.connected, "receiver did not connect: " + ra.last.get());
        waitFor(rb.connected, "initiator did not connect: " + rb.last.get());
        long leftId = left.connectedId();
        long rightId = right.connectedId();
        check(leftId > 0 && rightId > 0, "both sides have active data channels");
        right.write(WireProtocol.textPacket("hello বাংলা"), rightId);
        waitFor(ra.received, "receiver did not obtain text");
        check(ra.payload.get().contains("hello বাংলা"), "received text body");
        left.write(WireProtocol.textPacket("reply"), leftId);
        waitFor(rb.received, "initiator did not obtain reply");
        check(rb.payload.get().contains("reply"), "reply body");
        // Original closes the await socket after acceptance. Both EOF and
        // IOException from that close must leave the independent data socket.
        BluetoothSocket.closeLinks(WireProtocol.AWAIT_UUID);
        Thread.sleep(150);
        check(left.connectedId() == leftId && right.connectedId() == rightId,
                "closing accepted control channel must not close data");
        right.write(WireProtocol.textPacket("still here"), rightId);
        right.stop();
        try { right.write(WireProtocol.textPacket("stale"), rightId); throw new AssertionError("stale session wrote"); }
        catch (IOException expected) { }
        left.stop();
    }
    private static void testRefusal() throws Exception {
        BluetoothAdapter a = new BluetoothAdapter("AA");
        BluetoothAdapter b = new BluetoothAdapter("BB");
        Recorder ra = new Recorder();
        Recorder rb = new Recorder();
        BluetoothSession left = new BluetoothSession(a, ra);
        BluetoothSession right = new BluetoothSession(b, rb);
        left.listen();
        waitFor(ra.listening, "second server did not listen");
        right.connect(b.getDevice("AA"));
        waitFor(ra.invited, "second invitation missing");
        left.rejectInvitation(ra.inviteId.get());
        waitFor(rb.declined, "decline was not reported: " + rb.last.get());
        check(right.connectedId() == 0, "refused session connected");
        left.stop(); right.stop();
    }

    private static void testPairingPolicyAndCustomName() throws Exception {
        BluetoothAdapter a = new BluetoothAdapter("AX");
        BluetoothAdapter b = new BluetoothAdapter("BX");
        Recorder ra = new Recorder("Alex", "BX");
        Recorder rb = new Recorder();
        BluetoothSession left = new BluetoothSession(a, ra);
        BluetoothSession right = new BluetoothSession(b, rb);
        left.listen(true);
        waitFor(ra.listening, "paired-only listener did not start");
        try { right.connect(b.getDevice("AX"), "Alex", true); throw new AssertionError("unpaired outgoing permitted"); }
        catch (IllegalArgumentException expected) { }
        right.connect(b.getDevice("AX"), "Alex", false);
        waitFor(ra.blocked, "unpaired incoming was not blocked");
        check(ra.invited.getCount() == 1 && left.hasActiveSession(), "blocked request must not invite or stop listener");
        right.stop();
        a.addBonded(a.getDevice("BX"));
        b.addBonded(b.getDevice("AX"));
        right.connect(b.getDevice("AX"), "Alex", true);
        waitFor(ra.invited, "paired invitation missing");
        left.acceptInvitation(ra.inviteId.get());
        waitFor(ra.connected, "paired receiver did not connect: " + ra.last.get());
        waitFor(rb.connected, "paired requester did not connect: " + rb.last.get());
        long id = left.connectedId();
        a.removeBonded(a.getDevice("BX"));
        try { left.write(WireProtocol.textPacket("blocked"), id); throw new AssertionError("write after unpair"); }
        catch (IOException expected) { }
        check(left.connectedId() == 0, "unpair must close paired-only data connection");
        left.stop(); right.stop();
    }

    private static void testRapidListenerRestart() throws Exception {
        BluetoothAdapter adapter = new BluetoothAdapter("RESTART");
        CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
        adapter.gateNextListen(WireProtocol.AWAIT_UUID, entered, release);
        Recorder recorder = new Recorder();
        BluetoothSession session = new BluetoothSession(adapter, recorder);
        session.listen();
        waitFor(entered, "first listener did not enter platform registration");
        long newest = session.listen();
        release.countDown();
        waitFor(recorder.listening, "new listener collided with cancelled registration: " + recorder.last.get());
        check(session.isCurrent(newest) && session.hasActiveSession(), "newest listener active");
        session.stop();
        BluetoothAdapter outsider = new BluetoothAdapter("OUTSIDER");
        try {
            outsider.getDevice("RESTART").createInsecureRfcommSocketToServiceRecord(WireProtocol.AWAIT_UUID).connect();
            throw new AssertionError("stopped listener was left registered");
        } catch (IOException expected) { }
    }

    private static void testStageDiagnostics() throws Exception {
        final CountDownLatch failed = new CountDownLatch(1);
        final AtomicReference<String> message = new AtomicReference<String>();
        BluetoothSession.Listener observer = new BluetoothSession.Listener() {
            public void state(long id, String text, boolean connected) {
                if (text.startsWith("Could not open the control connection")) { message.set(text); failed.countDown(); }
            }
            public void dataConnected(long id, String address, String name) { }
            public void invitation(long id, String name, String address) { }
            public void received(long id, String json) { }
            public void notice(long id, String text) { }
        };
        BluetoothAdapter client = new BluetoothAdapter("D1");
        BluetoothSession session = new BluetoothSession(client, observer);
        session.connect(client.getDevice("NO_SERVER"));
        waitFor(failed, "missing listener was not reported at connect stage");
        check(message.get().contains("UltraLink") && message.get().contains("no service"), "actionable connect details");
        session.stop();
        checkStageFailure(false);
        checkStageFailure(true);
    }

    private static void testTimeoutDiagnostics() throws Exception {
        final CountDownLatch controlTimeout = new CountDownLatch(1);
        BluetoothSession.Listener controlObserver = new BluetoothSession.Listener() {
            public void state(long id, String text, boolean ready) { if (text.startsWith("Control connection timed out")) controlTimeout.countDown(); }
            public void dataConnected(long id, String address, String name) { }
            public void invitation(long id, String name, String address) { }
            public void received(long id, String json) { }
            public void notice(long id, String text) { }
        };
        BluetoothAdapter client = new BluetoothAdapter("TCLIENT");
        CountDownLatch gate = new CountDownLatch(1), release = new CountDownLatch(1);
        BluetoothSocket.gate("TCLIENT", WireProtocol.AWAIT_UUID, gate, release);
        BluetoothSession session = new BluetoothSession(client, controlObserver, 150, 150);
        session.connect(client.getDevice("TSERVER"));
        waitFor(gate, "control timeout gate not entered");
        waitFor(controlTimeout, "control timeout did not identify its stage");
        check(!session.hasActiveSession(), "timeout must close session");
        release.countDown(); BluetoothSocket.clearGate(); session.stop();

        final CountDownLatch responseTimeout = new CountDownLatch(1);
        BluetoothSession.Listener responseObserver = new BluetoothSession.Listener() {
            public void state(long id, String text, boolean ready) { if (text.startsWith("No invitation response")) responseTimeout.countDown(); }
            public void dataConnected(long id, String address, String name) { }
            public void invitation(long id, String name, String address) { }
            public void received(long id, String json) { }
            public void notice(long id, String text) { }
        };
        BluetoothAdapter server = new BluetoothAdapter("TWAIT");
        android.bluetooth.BluetoothServerSocket socket = server.listenUsingInsecureRfcommWithServiceRecord("test", WireProtocol.AWAIT_UUID);
        BluetoothAdapter client2 = new BluetoothAdapter("TCLIENT2");
        BluetoothSession session2 = new BluetoothSession(client2, responseObserver, 300, 300);
        session2.connect(client2.getDevice("TWAIT"));
        BluetoothSocket peer = socket.accept();
        waitFor(responseTimeout, "invitation timeout did not identify its stage");
        session2.stop(); peer.close(); socket.close();
    }

    private static void checkStageFailure(final boolean read) throws Exception {
        final CountDownLatch failed = new CountDownLatch(1);
        final AtomicReference<String> message = new AtomicReference<String>();
        final String prefix = read ? "The invitation response failed" : "Control connected, but the invitation could not be sent";
        BluetoothSession.Listener observer = new BluetoothSession.Listener() {
            public void state(long id, String text, boolean connected) { if (text.startsWith(prefix)) { message.set(text); failed.countDown(); } }
            public void dataConnected(long id, String address, String name) { }
            public void invitation(long id, String name, String address) { }
            public void received(long id, String json) { }
            public void notice(long id, String text) { }
        };
        BluetoothAdapter serverAdapter = new BluetoothAdapter(read ? "SREAD" : "SWRITE");
        BluetoothAdapter client = new BluetoothAdapter(read ? "CREAD" : "CWRITE");
        android.bluetooth.BluetoothServerSocket server = serverAdapter.listenUsingInsecureRfcommWithServiceRecord("test", WireProtocol.AWAIT_UUID);
        if (read) BluetoothSocket.failNextInput("CREAD", WireProtocol.AWAIT_UUID);
        else BluetoothSocket.failNextOutput("CWRITE", WireProtocol.AWAIT_UUID);
        BluetoothSession session = new BluetoothSession(client, observer);
        session.connect(client.getDevice(read ? "SREAD" : "SWRITE"));
        BluetoothSocket peer = server.accept();
        waitFor(failed, "missing stage diagnostic: " + prefix);
        check(message.get().contains("simulated"), "original failure detail retained");
        session.stop(); peer.close(); server.close(); BluetoothSocket.clearFailures();
    }
}
