package com.quantrity.anttester;

/** Main-thread scheduling and terminal state for one radio-service connection. */
final class RadioSession {
    interface Scheduler {
        void postDelayed(Runnable task, long delayMillis);
        void remove(Runnable task);
    }

    interface Listener {
        void query();
        void timedOut();
    }

    private final Scheduler scheduler;
    private final Listener listener;
    private final int maxAttempts;
    private final long retryDelay;
    private final Runnable timeout;
    private Runnable retry;
    private int attempts;
    private boolean closed;

    RadioSession(Scheduler scheduler, Listener listener, int maxAttempts, long retryDelay) {
        this.scheduler = scheduler;
        this.listener = listener;
        this.maxAttempts = maxAttempts;
        this.retryDelay = retryDelay;
        timeout = new Runnable() {
            @Override public void run() {
                if (!closed) listener.timedOut();
            }
        };
    }

    void start(long timeoutMillis) {
        if (!closed) scheduler.postDelayed(timeout, timeoutMillis);
    }

    boolean retry() {
        if (closed || ++attempts >= maxAttempts) return false;
        if (retry != null) scheduler.remove(retry);
        retry = new Runnable() {
            @Override public void run() {
                if (!closed) listener.query();
            }
        };
        scheduler.postDelayed(retry, retryDelay);
        return true;
    }

    void close() {
        if (closed) return;
        closed = true;
        scheduler.remove(timeout);
        if (retry != null) scheduler.remove(retry);
    }
}
