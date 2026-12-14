package com.arena.ultralink.repeat;

import java.util.ArrayList;
import java.util.List;

/** Plain-Java tests; no Android runtime or external test framework required. */
public final class RepeatQueueTest {
    private static final class Task {
        final Runnable runnable;
        final long when;
        boolean removed;
        Task(Runnable runnable, long when) { this.runnable = runnable; this.when = when; }
    }

    private static final class Harness implements RepeatQueue.Scheduler,
            RepeatQueue.Gateway, RepeatQueue.Observer {
        final List<Task> tasks = new ArrayList<Task>();
        final List<Long> sends = new ArrayList<Long>();
        final RepeatQueue queue = new RepeatQueue(this, this, this);
        long now;
        String currentPeer = "peer-A";
        String lastText;
        boolean rejectPost;
        boolean failAttempt;
        boolean throwAttempt;
        boolean cancelOnProgress;
        boolean failProgress;
        RepeatQueue.EndReason reason;
        int finishedAttempts = -1;
        int finishedTotal = -1;
        int finishCalls;

        @Override public boolean postDelayed(Runnable task, long delay) {
            if (rejectPost) return false;
            tasks.add(new Task(task, now + delay));
            return true;
        }
        @Override public void remove(Runnable task) {
            for (Task t : tasks) if (t.runnable == task) t.removed = true;
        }
        @Override public boolean isReady(String peer, String text) {
            return peer.equals(currentPeer);
        }
        @Override public boolean attempt(String text) {
            sends.add(now);
            lastText = text;
            if (throwAttempt) throw new IllegalStateException("simulated");
            return !failAttempt;
        }
        @Override public void onProgress(int attempts, int total) {
            if (failProgress) throw new IllegalStateException("simulated");
            if (cancelOnProgress) queue.stop(RepeatQueue.EndReason.CANCELLED);
        }
        @Override public void onFinished(RepeatQueue.EndReason end, int attempts, int total) {
            reason = end;
            finishedAttempts = attempts;
            finishedTotal = total;
            finishCalls++;
        }
        int pending() {
            int result = 0;
            for (Task t : tasks) if (!t.removed) result++;
            return result;
        }
        Runnable fireNext() {
            Task next = null;
            for (Task t : tasks) {
                if (!t.removed && (next == null || t.when < next.when)) next = t;
            }
            if (next == null) throw new AssertionError("No pending task");
            next.removed = true;
            now = next.when;
            next.runnable.run();
            return next.runnable;
        }
        void runAll() {
            int guard = 0;
            while (pending() != 0) {
                if (++guard > 5000) throw new AssertionError("Too many callbacks");
                check(pending() == 1, "only one live callback should be scheduled");
                fireNext();
            }
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static void countAndPacing(int count) {
        Harness h = new Harness();
        check(h.queue.start("Hello", count, "peer-A"), "valid start");
        check(h.sends.isEmpty(), "first attempt must be posted, not inline");
        h.runAll();
        check(h.sends.size() == count, "attempt count " + count);
        check(h.reason == RepeatQueue.EndReason.COMPLETE, "completion reason");
        check(h.finishedAttempts == count && h.finishedTotal == count, "reported counts");
        check(!h.queue.isRunning() && h.finishCalls == 1, "finish exactly once");
        for (int i = 1; i < h.sends.size(); i++) {
            check(h.sends.get(i) - h.sends.get(i - 1) >= RepeatQueue.GAP_MS, "minimum gap");
        }
        check("Hello".equals(h.lastText), "same message every time");
    }

    private static void invalidInputs() {
        Harness h = new Harness();
        check(!h.queue.start("text", 0, "peer-A"), "reject zero");
        check(!h.queue.start("text", 4001, "peer-A"), "reject above cap");
        check(!h.queue.start(" ", 1, "peer-A"), "reject blank");
        check(!h.queue.start(null, 1, "peer-A"), "reject null message");
        check(!h.queue.start("text", 1, ""), "reject empty peer");
        check(!h.queue.start("text", 1, null), "reject null peer");
        check(h.pending() == 0 && h.sends.isEmpty(), "invalid requests must not run");
    }

    private static void cancelAndRestart() {
        Harness h = new Harness();
        check(h.queue.start("first", 100, "peer-A"), "start first batch");
        check(!h.queue.start("other", 1, "peer-A"), "reject overlapping batch");
        h.fireNext();
        Runnable stale = null;
        for (Task t : h.tasks) if (!t.removed) stale = t.runnable;
        check(stale != null, "next callback exists");
        h.queue.stop(RepeatQueue.EndReason.CANCELLED);
        check(h.reason == RepeatQueue.EndReason.CANCELLED && h.finishedAttempts == 1, "cancel count");
        check(h.pending() == 0, "cancel removed scheduled callback");
        check(h.queue.start("second", 1, "peer-A"), "restart after cancellation");
        stale.run(); // Even if remove failed, an old callback cannot advance the new batch.
        check(h.sends.size() == 1 && h.pending() == 1, "stale callback ignored");
        h.runAll();
        check(h.sends.size() == 2 && "second".equals(h.lastText), "only new batch sent");
        check(h.finishCalls == 2 && h.finishedAttempts == 1, "restart completed once");
    }

    private static void unavailableAndFailures() {
        Harness h = new Harness();
        h.queue.start("message", 3, "peer-A");
        h.fireNext();
        h.currentPeer = "peer-B";
        h.fireNext();
        check(h.reason == RepeatQueue.EndReason.UNAVAILABLE && h.finishedAttempts == 1,
                "stop when peer changes");
        check(h.sends.size() == 1 && h.pending() == 0, "do not send to changed peer");

        Harness f = new Harness();
        f.failAttempt = true;
        f.queue.start("message", 3, "peer-A");
        f.runAll();
        check(f.reason == RepeatQueue.EndReason.ERROR && f.finishedAttempts == 1,
                "failed send still counts as an attempt");

        Harness e = new Harness();
        e.throwAttempt = true;
        e.queue.start("message", 3, "peer-A");
        e.runAll();
        check(e.reason == RepeatQueue.EndReason.ERROR && e.finishedAttempts == 1,
                "synchronous send exception stops queue");

        Harness p = new Harness();
        p.rejectPost = true;
        check(!p.queue.start("message", 3, "peer-A"), "initial scheduling failure");
        check(p.reason == RepeatQueue.EndReason.ERROR && p.finishedAttempts == 0, "no send on failure");

        Harness q = new Harness();
        q.queue.start("message", 3, "peer-A");
        q.rejectPost = true;
        q.fireNext();
        check(q.reason == RepeatQueue.EndReason.ERROR && q.finishedAttempts == 1,
                "later scheduling failure");
    }

    private static void observerAndBackground() {
        Harness h = new Harness();
        h.cancelOnProgress = true;
        check(!h.queue.start("message", 3, "peer-A"), "reentrant cancellation");
        check(h.pending() == 0 && h.finishedAttempts == 0, "cancel before scheduling");

        Harness b = new Harness();
        b.queue.start("message", 3, "peer-A");
        b.queue.stop(RepeatQueue.EndReason.BACKGROUND);
        check(b.reason == RepeatQueue.EndReason.BACKGROUND && b.pending() == 0, "background stops");
        b.queue.stop(RepeatQueue.EndReason.BACKGROUND);
        check(b.finishCalls == 1, "stop is idempotent");

        Harness e = new Harness();
        e.failProgress = true;
        check(!e.queue.start("message", 3, "peer-A"), "UI progress error stops cleanly");
        check(e.reason == RepeatQueue.EndReason.ERROR && e.pending() == 0, "progress failure");
    }

    public static void main(String[] args) {
        invalidInputs();
        countAndPacing(1);
        countAndPacing(100);
        countAndPacing(4000);
        cancelAndRestart();
        unavailableAndFailures();
        observerAndBackground();
        System.out.println("RepeatQueueTest: all tests passed");
    }
}
