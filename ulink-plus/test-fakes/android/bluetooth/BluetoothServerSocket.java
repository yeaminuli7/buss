package android.bluetooth;

import java.io.Closeable;
import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;

/** Host-test fake only. */
public final class BluetoothServerSocket implements Closeable {
    final BluetoothAdapter adapter;
    final UUID uuid;
    private final BlockingQueue<Object> queue = new LinkedBlockingQueue<Object>();
    private volatile boolean closed;
    BluetoothServerSocket(BluetoothAdapter adapter, UUID uuid) { this.adapter = adapter; this.uuid = uuid; }
    void offer(BluetoothSocket socket) throws IOException {
        if (closed) throw new IOException("server closed");
        queue.offer(socket);
    }
    public BluetoothSocket accept() throws IOException {
        if (closed) throw new IOException("server closed");
        try {
            Object item = queue.take();
            if (item == this) throw new IOException("server closed");
            return (BluetoothSocket) item;
        } catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new IOException(e); }
    }
    public void close() {
        closed = true;
        BluetoothAdapter.unregister(adapter.address(), uuid, this);
        queue.offer(this);
    }
}
