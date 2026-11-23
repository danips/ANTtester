package com.quantrity.anttester;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;

public class RadioSessionTest {
    private static final class FakeScheduler implements RadioSession.Scheduler {
        final List<Runnable> tasks = new ArrayList<Runnable>();
        @Override public void postDelayed(Runnable task, long delayMillis) { tasks.add(task); }
        @Override public void remove(Runnable task) { tasks.remove(task); }
        void runNext() { tasks.remove(0).run(); }
    }

    private static final class Listener implements RadioSession.Listener {
        int queries;
        int timeouts;
        @Override public void query() { queries++; }
        @Override public void timedOut() { timeouts++; }
    }

    @Test public void retriesStopAtBudgetAndSuccessCancelsDeadline() {
        FakeScheduler scheduler = new FakeScheduler();
        Listener listener = new Listener();
        RadioSession session = new RadioSession(scheduler, listener, 3, 10);
        session.start(100);
        assertTrue(session.retry());
        scheduler.tasks.remove(1).run();
        assertTrue(session.retry());
        scheduler.tasks.remove(1).run();
        assertFalse(session.retry());
        assertEquals(2, listener.queries);
        session.close();
        assertTrue(scheduler.tasks.isEmpty());
        assertEquals(0, listener.timeouts);
    }

    @Test public void deadlineAndLateTasksRespectCancellation() {
        FakeScheduler scheduler = new FakeScheduler();
        Listener listener = new Listener();
        RadioSession session = new RadioSession(scheduler, listener, 3, 10);
        session.start(100);
        assertTrue(session.retry());
        Runnable lateRetry = scheduler.tasks.get(1);
        scheduler.runNext();
        assertEquals(1, listener.timeouts);
        session.close();
        session.close();
        lateRetry.run();
        assertEquals(0, listener.queries);
        assertFalse(session.retry());
        assertTrue(scheduler.tasks.isEmpty());
    }

    @Test public void closingOldSessionLeavesNewSessionsTasksIntact() {
        FakeScheduler scheduler = new FakeScheduler();
        Listener oldListener = new Listener();
        Listener newListener = new Listener();
        RadioSession oldSession = new RadioSession(scheduler, oldListener, 3, 10);
        RadioSession newSession = new RadioSession(scheduler, newListener, 3, 10);
        oldSession.start(100);
        oldSession.retry();
        Runnable lateTimeout = scheduler.tasks.get(0);
        newSession.start(100);
        newSession.retry();
        oldSession.close();
        lateTimeout.run();
        assertEquals(0, oldListener.timeouts);
        assertEquals(2, scheduler.tasks.size());
        scheduler.tasks.remove(1).run();
        assertEquals(1, newListener.queries);
        newSession.close();
        assertTrue(scheduler.tasks.isEmpty());
    }
}
