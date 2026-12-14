package android.bluetooth;

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Host-test in-memory pipe; not an Android Bluetooth implementation. */
public final class BluetoothSocket implements Closeable {
    private static final List<BluetoothSocket> LINKS = new ArrayList<BluetoothSocket>();
    private static volatile String gatedAddress;
    private static volatile UUID gatedUuid;
    private static volatile CountDownLatch entered;
    private static volatile CountDownLatch release;
    private static volatile String failOutputAddress, failInputAddress;
    private static volatile UUID failOutputUuid, failInputUuid;
    public static void failNextOutput(String address, UUID uuid){failOutputAddress=address;failOutputUuid=uuid;}
    public static void failNextInput(String address, UUID uuid){failInputAddress=address;failInputUuid=uuid;}
    public static void clearFailures(){failOutputAddress=null;failInputAddress=null;failOutputUuid=null;failInputUuid=null;}
    public static void gate(String address, UUID uuid, CountDownLatch onEnter, CountDownLatch onRelease) {
        gatedAddress = address; gatedUuid = uuid; entered = onEnter; release = onRelease;
    }
    public static void clearGate() { gatedAddress = null; gatedUuid = null; entered = null; release = null; }
    private final BluetoothAdapter local;
    private final BluetoothDevice remote;
    private final UUID uuid;
    private volatile boolean closed;
    private InputStream input;
    private OutputStream output;
    BluetoothSocket(BluetoothAdapter local, BluetoothDevice remote, UUID uuid) {
        this.local = local; this.remote = remote; this.uuid = uuid;
    }
    public void connect() throws IOException {
        if (local.address().equals(gatedAddress) && uuid.equals(gatedUuid)) {
            CountDownLatch signal = entered;
            CountDownLatch wait = release;
            if (signal != null) signal.countDown();
            try {
                if (wait != null && !wait.await(5, TimeUnit.SECONDS)) throw new IOException("gate timeout");
            } catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new IOException(e); }
        }
        BluetoothServerSocket server = BluetoothAdapter.find(remote.address, uuid);
        if (server == null) throw new IOException("no service");
        PipedInputStream localInput = new PipedInputStream(65536);
        PipedInputStream remoteInput = new PipedInputStream(65536);
        PipedOutputStream localOutput = new PipedOutputStream(remoteInput);
        PipedOutputStream remoteOutput = new PipedOutputStream(localInput);
        synchronized (this) {
            if (closed) throw new IOException("socket closed");
            input = localInput; output = localOutput;
        }
        BluetoothSocket other = new BluetoothSocket(server.adapter, server.adapter.getDevice(local.address()), uuid);
        other.input = remoteInput;
        other.output = remoteOutput;
        synchronized (LINKS) { LINKS.add(this); LINKS.add(other); }
        server.offer(other);
    }
    public InputStream getInputStream() throws IOException {
        if (local.address().equals(failInputAddress) && uuid.equals(failInputUuid)) {
            failInputAddress=null; failInputUuid=null; throw new IOException("simulated input failure");
        }
        if (closed || input == null) throw new IOException("socket closed");
        return input;
    }
    public OutputStream getOutputStream() throws IOException {
        if (local.address().equals(failOutputAddress) && uuid.equals(failOutputUuid)) {
            failOutputAddress=null; failOutputUuid=null; throw new IOException("simulated output failure");
        }
        if (closed || output == null) throw new IOException("socket closed");
        return output;
    }
    public BluetoothDevice getRemoteDevice() { return remote; }
    public void close() throws IOException {
        closed = true;
        if (output != null) output.close();
        if (input != null) input.close();
    }
    public static void closeLinks(UUID uuid) throws IOException {
        synchronized (LINKS) {
            for (BluetoothSocket socket : LINKS) if (uuid.equals(socket.uuid)) socket.close();
        }
    }
}
