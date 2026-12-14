package io.github.yeaminuli7.ulinkplus;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

public final class RepeatEngineTest {
    private static void check(boolean b, String message) { if (!b) throw new AssertionError(message); }
    private static void waitFor(CountDownLatch latch, String message) throws Exception {
        check(latch.await(3, TimeUnit.SECONDS), message);
    }
    public static void main(String[] args) throws Exception {
        testPacingAndCount();
        testCancellationAndSnapshot();
        testErrorAndValidation();
        System.out.println("RepeatEngineTest: PASS");
    }
    private static void testPacingAndCount() throws Exception {
        final List<Long> times = new ArrayList<Long>();
        final CountDownLatch finished = new CountDownLatch(1);
        final AtomicInteger observed = new AtomicInteger();
        RepeatEngine e = new RepeatEngine(new RepeatEngine.Writer() {
            public void write(byte[] p, long connection) {
                check(connection == 17, "connection id pinned");
                synchronized (times) { times.add(System.nanoTime()); }
            }
        }, new RepeatEngine.Observer() {
            public void progress(long id, int writes, int total) { observed.set(writes); }
            public void finished(long id, int writes, int total, boolean stopped, String error) {
                check(!stopped && error == null && writes == 3 && total == 3, "normal finish");
                finished.countDown();
            }
        }, 30);
        e.start(new byte[]{1, 2}, 3, 17);
        waitFor(finished, "three writes did not finish");
        synchronized (times) {
            check(times.size() == 3 && observed.get() == 3, "exact write count");
            check(times.get(1) - times.get(0) >= TimeUnit.MILLISECONDS.toNanos(20), "first pacing");
            check(times.get(2) - times.get(1) >= TimeUnit.MILLISECONDS.toNanos(20), "second pacing");
        }
        e.shutdown();
    }
    private static void testCancellationAndSnapshot() throws Exception {
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final CountDownLatch stopped = new CountDownLatch(1);
        final AtomicInteger writes = new AtomicInteger();
        final AtomicInteger byteSeen = new AtomicInteger();
        RepeatEngine e = new RepeatEngine(new RepeatEngine.Writer() {
            public void write(byte[] p, long connection) throws IOException {
                writes.incrementAndGet();
                entered.countDown();
                try { if (!release.await(3, TimeUnit.SECONDS)) throw new IOException("test timeout"); }
                catch (InterruptedException ex) { throw new IOException(ex); }
                byteSeen.set(p[0]);
            }
        }, new RepeatEngine.Observer() {
            public void progress(long id, int done, int total) { }
            public void finished(long id, int done, int total, boolean cancelled, String error) {
                check(cancelled && done == 0, "stop while write in flight");
                stopped.countDown();
            }
        }, 10);
        byte[] p = new byte[]{5};
        e.start(p, 100, 7);
        p[0] = 9;
        waitFor(entered, "writer did not enter");
        e.stop();
        waitFor(stopped, "stop callback");
        release.countDown();
        Thread.sleep(120);
        check(writes.get() == 1, "no subsequent write after stop");
        check(byteSeen.get() == 5, "packet snapshot");
        check(!e.isActive(), "inactive after stop");
        e.shutdown();
    }
    private static void testErrorAndValidation() throws Exception {
        final CountDownLatch done = new CountDownLatch(1);
        final AtomicInteger writes = new AtomicInteger();
        final AtomicReference<String> failure = new AtomicReference<String>();
        RepeatEngine e = new RepeatEngine(new RepeatEngine.Writer() {
            public void write(byte[] p, long connection) throws IOException {
                writes.incrementAndGet();
                throw new IOException("fake failure");
            }
        }, new RepeatEngine.Observer() {
            public void progress(long id, int writes, int total) { throw new AssertionError("failed write counted"); }
            public void finished(long id, int writes, int total, boolean stopped, String error) {
                check(writes == 0 && !stopped, "failed write completion");
                failure.set(error);
                done.countDown();
            }
        }, 10);
        try { e.start(new byte[]{1}, 4001, 1); throw new AssertionError("maximum count"); }
        catch (IllegalArgumentException expected) { }
        try { e.start(new byte[]{1}, 0, 1); throw new AssertionError("minimum count"); }
        catch (IllegalArgumentException expected) { }
        try { e.start(new byte[]{1}, 1, 0); throw new AssertionError("connection id"); }
        catch (IllegalArgumentException expected) { }
        e.start(new byte[]{1}, 100, 1);
        waitFor(done, "error completion");
        Thread.sleep(80);
        check(writes.get() == 1 && "fake failure".equals(failure.get()), "failure stops queue");
        e.shutdown();
    }
}
