package com.arena.ultralink.repeat;

/** A single-threaded, foreground-only scheduler. Counts attempts, not deliveries. */
public final class RepeatQueue {
    public static final int MAX_COUNT = 4000;
    public static final long GAP_MS = 1500L;

    public enum EndReason { COMPLETE, CANCELLED, BACKGROUND, UNAVAILABLE, ERROR }

    public interface Scheduler {
        // Must enqueue the task rather than running it inline.
        boolean postDelayed(Runnable task, long delayMs);
        void remove(Runnable task);
    }

    public interface Gateway {
        boolean isReady(String expectedPeer, String message);
        boolean attempt(String message);
    }

    public interface Observer {
        void onProgress(int attempts, int total);
        void onFinished(EndReason reason, int attempts, int total);
    }

    private final Scheduler scheduler;
    private final Gateway gateway;
    private final Observer observer;
    private boolean running;
    private String message;
    private String peer;
    private int attempts;
    private int total;
    private long generation;
    private Runnable pending;

    public RepeatQueue(Scheduler scheduler, Gateway gateway, Observer observer) {
        if (scheduler == null || gateway == null || observer == null) {
            throw new IllegalArgumentException("Queue dependencies must not be null");
        }
        this.scheduler = scheduler;
        this.gateway = gateway;
        this.observer = observer;
    }

    /** Call only from the scheduler's thread. The first attempt is posted, not inline. */
    public boolean start(String text, int count, String expectedPeer) {
        if (running || text == null || text.trim().isEmpty() || expectedPeer == null
                || expectedPeer.isEmpty() || count < 1 || count > MAX_COUNT) {
            return false;
        }
        message = text;
        peer = expectedPeer;
        attempts = 0;
        total = count;
        running = true;
        generation++;
        if (!notifyProgress()) {
            finish(EndReason.ERROR);
            return false;
        }
        if (!running) {
            return false;
        }
        if (!schedule(0L)) {
            finish(EndReason.ERROR);
            return false;
        }
        return true;
    }

    public boolean isRunning() {
        return running;
    }

    public void stop(EndReason reason) {
        if (reason == null) {
            throw new IllegalArgumentException("A stop reason is required");
        }
        finish(reason);
    }

    private void step() {
        if (!running) {
            return;
        }
        try {
            boolean ready = gateway.isReady(peer, message);
            if (!running) {
                return;
            }
            if (!ready) {
                finish(EndReason.UNAVAILABLE);
                return;
            }
            // Count the attempt even if the original send path throws or fails.
            attempts++;
            boolean accepted = gateway.attempt(message);
            if (!running) {
                return;
            }
            if (!accepted) {
                finish(EndReason.ERROR);
                return;
            }
        } catch (RuntimeException e) {
            finish(EndReason.ERROR);
            return;
        }
        if (!notifyProgress()) {
            finish(EndReason.ERROR);
            return;
        }
        if (!running) {
            return;
        }
        if (attempts >= total) {
            finish(EndReason.COMPLETE);
        } else if (!schedule(GAP_MS)) {
            finish(EndReason.ERROR);
        }
    }

    private boolean notifyProgress() {
        try {
            observer.onProgress(attempts, total);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    private boolean schedule(long delayMs) {
        final long scheduledGeneration = generation;
        Runnable task = new Runnable() {
            @Override public void run() {
                if (!running || generation != scheduledGeneration || pending != this) {
                    return;
                }
                pending = null;
                step();
            }
        };
        pending = task;
        try {
            if (scheduler.postDelayed(task, delayMs)) {
                return true;
            }
        } catch (RuntimeException ignored) {
            // The scheduler is shutting down or unavailable.
        }
        pending = null;
        return false;
    }

    private void finish(EndReason reason) {
        if (!running) {
            return;
        }
        running = false;
        generation++;
        Runnable task = pending;
        pending = null;
        if (task != null) {
            try {
                scheduler.remove(task);
            } catch (RuntimeException ignored) {
                // Generation guards prevent stale tasks from affecting a later run.
            }
        }
        message = null;
        peer = null;
        try {
            observer.onFinished(reason, attempts, total);
        } catch (RuntimeException ignored) {
            // Reporting an error should not crash the original app.
        }
    }
}
