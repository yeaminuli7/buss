package io.github.yeaminuli7.ulinkplus;

import java.io.IOException;
import java.util.Arrays;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;

/** One cancellable, paced sender. A successful write is not a delivery receipt. */
public final class RepeatEngine {
    public static final int MAX_COUNT = 4000;
    public static final long MIN_INTERVAL_MS = 1500;

    public interface Writer {
        void write(byte[] packet, long connectionId) throws IOException;
    }
    public interface Observer {
        void progress(long runId, int writes, int total);
        void finished(long runId, int writes, int total, boolean stopped, String error);
    }

    private final Object lock = new Object();
    private final Writer writer;
    private final Observer observer;
    private final ScheduledThreadPoolExecutor executor;
    private final long delayMs;
    private long generation;
    private boolean active;
    private int written;
    private int total;
    private ScheduledFuture<?> next;

    public RepeatEngine(Writer writer, Observer observer) {
        this(writer, observer, MIN_INTERVAL_MS);
    }

    // Shorter delay is injectable only by host tests.
    RepeatEngine(Writer writer, Observer observer, long delayMs) {
        if (writer == null || observer == null || delayMs < 1) throw new IllegalArgumentException();
        this.writer = writer;
        this.observer = observer;
        this.delayMs = delayMs;
        this.executor = new ScheduledThreadPoolExecutor(1, new ThreadFactory() {
            public Thread newThread(Runnable r) {
                Thread t = new Thread(r, "UlinkPlusSender");
                t.setDaemon(true);
                return t;
            }
        });
        this.executor.setRemoveOnCancelPolicy(true);
    }

    /** Returns a monotonically increasing run id; only one run may be active. */
    public long start(byte[] packet, int count, long connectionId) {
        if (packet == null || packet.length == 0 || count < 1 || count > MAX_COUNT || connectionId <= 0) {
            throw new IllegalArgumentException("Count must be 1–4000 and a connection must be active.");
        }
        synchronized (lock) {
            if (active || executor.isShutdown()) throw new IllegalStateException("Sender is busy or closed.");
            final byte[] snapshot = Arrays.copyOf(packet, packet.length);
            final long run = ++generation;
            active = true;
            written = 0;
            total = count;
            schedule(run, snapshot, connectionId, 0);
            return run;
        }
    }

    private void schedule(final long run, final byte[] packet, final long connectionId, long delay) {
        next = executor.schedule(new Runnable() {
            public void run() { tick(run, packet, connectionId); }
        }, delay, TimeUnit.MILLISECONDS);
    }

    private void tick(long run, byte[] packet, long connectionId) {
        synchronized (lock) {
            if (!active || generation != run) return;
        }
        IOException failure = null;
        try {
            writer.write(packet, connectionId);
        } catch (IOException e) {
            failure = e;
        } catch (RuntimeException e) {
            failure = new IOException("Bluetooth write failed", e);
        }
        int done;
        int expected;
        boolean finished;
        synchronized (lock) {
            // Stop can race one in-flight socket write. Do not schedule another.
            if (!active || generation != run) return;
            expected = total;
            if (failure == null) written++;
            done = written;
            finished = failure != null || written >= total;
            if (finished) {
                active = false;
                next = null;
            } else {
                schedule(run, packet, connectionId, delayMs);
            }
        }
        if (failure == null) observer.progress(run, done, expected);
        if (finished) observer.finished(run, done, expected, false,
                failure == null ? null : failure.getMessage());
    }

    public void stop() {
        long run;
        int done;
        int expected;
        synchronized (lock) {
            if (!active) return;
            run = generation;
            active = false;
            generation++;
            done = written;
            expected = total;
            if (next != null) next.cancel(false);
            next = null;
        }
        observer.finished(run, done, expected, true, null);
    }

    public boolean isActive() {
        synchronized (lock) { return active; }
    }

    public void shutdown() {
        stop();
        executor.shutdownNow();
    }
}
