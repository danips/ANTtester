package com.quantrity.anttester;

import static com.quantrity.anttester.AntSupportSnapshot.ServiceState.*;
import static org.junit.Assert.*;

import com.dsi.ant.channel.AdapterInfo;
import com.dsi.ant.channel.ChannelNotAvailableException;
import com.dsi.ant.channel.ChannelNotAvailableReason;
import com.dsi.ant.channel.UnsupportedFeatureException;

import org.junit.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.Executor;

public class RadioSessionTest {
    @Test public void initializingProviderRetriesThenAcceptsExternalInventory() {
        Screen screen = new Screen();
        screen.resumeAndBind();
        screen.binding.session.connected(() -> {
            if (++screen.queries == 1) throw initializing();
            return externalInventory();
        });
        screen.runQuery();
        assertTrue(screen.results.isEmpty());
        screen.advanceTo(249);
        assertTrue(screen.worker.isEmpty());
        screen.advanceTo(250);
        screen.runQuery();

        screen.assertTerminal(AVAILABLE);
        assertEquals(2, screen.queries);
        assertEquals(AntAdapterSnapshot.Kind.EXTERNAL, screen.results.get(0).adapters.get(0).kind);
        assertEquals(250, screen.clock.now);
    }

    @Test public void externalInventoryFinishesWithoutRetry() {
        Screen screen = new Screen();
        screen.resumeAndBind();
        screen.binding.session.connected(RadioSessionTest::externalInventory);
        screen.runQuery();

        screen.assertTerminal(AVAILABLE);
        assertEquals("USB firmware", screen.results.get(0).adapters.get(0).firmwareVersion);
        assertEquals(0, screen.clock.now);
    }

    @Test public void persistentInitializationTimesOutAtRetryLimit() {
        Screen screen = new Screen();
        screen.resumeAndBind();
        screen.binding.session.connected(() -> {
            screen.queries++;
            throw initializing();
        });
        screen.runAllAttempts();

        screen.assertTerminal(TIMED_OUT);
        assertEquals(4, screen.queries);
        assertEquals(750, screen.clock.now);
    }

    @Test public void persistentEmptyInventoryReportsNoAdapter() {
        Screen screen = new Screen();
        screen.resumeAndBind();
        screen.binding.session.connected(() -> {
            screen.queries++;
            if (screen.queries == 1) return Collections.emptyList();
            throw new ChannelNotAvailableException(ChannelNotAvailableReason.NO_ADAPTERS_EXIST);
        });
        screen.runAllAttempts();

        screen.assertTerminal(NO_ADAPTER);
        assertEquals(4, screen.queries);
    }

    @Test public void deadlineCancelsAQueryStillWaitingOnWorker() {
        Screen screen = new Screen();
        screen.resumeAndBind();
        screen.binding.session.connected(() -> {
            screen.queries++;
            return externalInventory();
        });

        screen.advanceTo(2999);
        assertTrue(screen.results.isEmpty());
        screen.advanceTo(3000);
        screen.assertTerminal(TIMED_OUT);
        screen.runQuery();
        assertEquals(0, screen.queries);
        assertEquals(1, screen.results.size());
    }

    @Test public void rejectedBindingReleasesConnectionAndIgnoresLateConnect() {
        Screen screen = new Screen();
        screen.binding.accepted = false;
        screen.resumeAndBind();
        screen.binding.session.connected(RadioSessionTest::externalInventory);

        screen.assertTerminal(BIND_FAILED);
        assertTrue(screen.worker.isEmpty());
    }

    @Test public void bindingPermissionDenialReleasesConnection() {
        Screen screen = new Screen();
        screen.binding.denied = true;
        screen.resumeAndBind();
        screen.assertTerminal(PERMISSION_BLOCKED);
    }

    @Test public void deniedOrPermanentProviderFailureDoesNotRetry() {
        assertProviderFailure(PERMISSION_BLOCKED, () -> { throw new SecurityException(); });
        assertProviderFailure(SERVICE_TOO_OLD, () -> { throw new UnsupportedFeatureException(); });
        assertProviderFailure(QUERY_ERROR, () -> {
            throw new ChannelNotAvailableException(ChannelNotAvailableReason.ANT_NOT_ENABLED);
        });
        assertProviderFailure(QUERY_ERROR, () -> { throw new IllegalStateException(); });
    }

    @Test public void disconnectCancelsPendingRetry() {
        Screen screen = new Screen();
        screen.resumeAndBind();
        screen.binding.session.connected(() -> { throw initializing(); });
        screen.runQuery();
        screen.binding.session.disconnected();
        screen.assertTerminal(QUERY_ERROR);
    }

    @Test public void bindingDeathAndNullBindingAreTerminal() {
        Screen dead = new Screen();
        dead.resumeAndBind();
        dead.binding.session.bindingDied();
        dead.assertTerminal(BIND_FAILED);

        Screen noBinder = new Screen();
        noBinder.resumeAndBind();
        noBinder.binding.session.nullBinding();
        noBinder.assertTerminal(BIND_FAILED);
    }

    @Test public void pausingDuringBindRejectsOldConnectionCallbacksAfterResume() {
        Screen screen = new Screen();
        screen.resumeAndBind();
        FakeBinding old = screen.binding;
        long oldGeneration = screen.generation;
        screen.refresh.pause();
        assertEquals(1, old.releases);

        screen.binding = new FakeBinding();
        screen.resumeAndBind();
        assertFalse(screen.refresh.isCurrent(oldGeneration));
        old.session.connected(RadioSessionTest::externalInventory);
        old.session.disconnected();
        old.session.close();
        assertEquals(1, old.releases);
        assertEquals(0, screen.binding.releases);
        assertTrue(screen.worker.isEmpty());
        assertTrue(screen.results.isEmpty());

        screen.binding.session.connected(RadioSessionTest::externalInventory);
        screen.runQuery();
        screen.assertTerminal(AVAILABLE);
    }

    @Test public void pausingDuringRetryDropsOldRetryAndPostedSuccessAfterResume() {
        Screen screen = new Screen();
        screen.resumeAndBind();
        FakeBinding old = screen.binding;
        old.session.connected(() -> {
            if (++screen.queries == 1) throw initializing();
            return externalInventory();
        });
        screen.runQuery();
        Runnable lateRetry = screen.clock.tasks.get(0).task;
        screen.advanceTo(250);
        // The second provider reply is posted to the main thread but not yet delivered.
        screen.worker.runNext();
        screen.refresh.pause();
        screen.refresh.pause();

        screen.binding = new FakeBinding();
        screen.resumeAndBind();
        lateRetry.run();
        screen.advanceTo(250);
        assertEquals(1, old.releases);
        assertEquals(0, screen.binding.releases);
        assertTrue(screen.worker.isEmpty());
        assertTrue(screen.results.isEmpty());

        screen.binding.session.connected(RadioSessionTest::externalInventory);
        screen.runQuery();
        screen.assertTerminal(AVAILABLE);
    }

    @Test public void detachAndPermissionEventsCoalesceIntoOneFollowUp() {
        Screen screen = new Screen();
        screen.resumeAndBind();
        FakeBinding first = screen.binding;
        long firstGeneration = screen.generation;
        screen.refresh.request("USB broadcast", false);
        screen.refresh.request("manual", true);
        screen.refresh.request("USB permission", false);
        assertEquals(Collections.singletonList(false), screen.requests);
        assertEquals(0, first.releases);

        first.session.connected(RadioSessionTest::externalInventory);
        screen.runQuery();
        assertEquals(1, first.releases);
        assertEquals(2, screen.requests.size());
        assertTrue(screen.requests.get(1));
        assertFalse(screen.refresh.isCurrent(firstGeneration));

        screen.binding = new FakeBinding();
        screen.bind();
        first.session.disconnected();
        assertEquals(0, screen.binding.releases);
        screen.binding.session.connected(Collections::emptyList);
        screen.runAllAttempts();
        assertEquals(2, screen.results.size());
        assertEquals(NO_ADAPTER, screen.results.get(1).state);
        assertEquals(2, screen.requests.size());
        assertEquals(1, screen.binding.releases);
        assertTrue(screen.clock.tasks.isEmpty());
    }

    @Test public void queuedRefreshWaitsForPendingFirmwareAfterRadioCompletion() {
        Screen screen = new Screen();
        screen.resumeAndBind();
        screen.snapshot = screen.snapshot.withFirmware(screen.snapshot.firmware.withUsb(
                Collections.<String, String>singletonMap("stick", null), true));
        screen.refresh.request("USB permission", false);
        screen.binding.session.connected(RadioSessionTest::externalInventory);
        screen.runQuery();
        assertEquals(1, screen.binding.releases);
        assertEquals(1, screen.requests.size());

        screen.snapshot = screen.snapshot.withFirmware(screen.snapshot.firmware.withUsb(
                Collections.singletonMap("stick", "version"), false));
        screen.refresh.finish(screen.generation, screen.snapshot);
        assertEquals(2, screen.requests.size());
    }

    private static void assertProviderFailure(AntSupportSnapshot.ServiceState state,
                                              RadioSession.AdapterProvider provider) {
        Screen screen = new Screen();
        screen.resumeAndBind();
        screen.binding.session.connected(provider);
        screen.runQuery();
        screen.assertTerminal(state);
    }

    private static List<AdapterInfo> externalInventory() {
        return Collections.singletonList(new AdapterInfo("USB firmware", null, false, false));
    }

    private static ChannelNotAvailableException initializing() {
        return new ChannelNotAvailableException(ChannelNotAvailableReason.SERVICE_INITIALIZING);
    }

    private static final class Screen implements AntRefresh.Listener {
        final FakeClock clock = new FakeClock();
        final ManualWorker worker = new ManualWorker();
        final AntRefresh refresh = new AntRefresh(clock, worker, this);
        final List<RadioSession.Result> results = new ArrayList<RadioSession.Result>();
        final List<Boolean> requests = new ArrayList<Boolean>();
        FakeBinding binding = new FakeBinding();
        AntSupportSnapshot snapshot;
        long generation;
        int queries;

        void resumeAndBind() {
            refresh.resume();
            bind();
        }

        void bind() {
            snapshot = snapshot.withService(QUERYING, Collections.<AntAdapterSnapshot>emptyList(), null);
            refresh.queryRadio(generation, binding);
            refresh.finish(generation, snapshot);
        }

        void runQuery() {
            worker.runNext();
            advanceTo(clock.now);
        }

        void runAllAttempts() {
            long start = clock.now;
            for (int attempt = 0; attempt < 4; attempt++) {
                advanceTo(start + attempt * 250L);
                runQuery();
            }
        }

        void advanceTo(long time) { clock.advanceTo(time); }

        void assertTerminal(AntSupportSnapshot.ServiceState state) {
            assertEquals(1, results.size());
            assertEquals(state, results.get(0).state);
            assertEquals(1, binding.releases);
            assertTrue(clock.tasks.isEmpty());
            assertFalse(refresh.isCurrent(generation));
        }

        @Override public void startProbes(long generation, String reason, boolean requestUsbAccess) {
            this.generation = generation;
            requests.add(requestUsbAccess);
            snapshot = AntSupportSnapshot.checking();
        }

        @Override public void cancelProbes() { }

        @Override public void onRadioResult(long generation, RadioSession.Result result) {
            assertEquals(this.generation, generation);
            results.add(result);
            snapshot = snapshot.withService(result.state, result.adapters, result.issue);
            refresh.finish(generation, snapshot);
        }
    }

    private static final class FakeBinding implements RadioSession.Binding {
        RadioSession session;
        boolean accepted = true;
        boolean denied;
        int releases;

        @Override public boolean bind(RadioSession session) {
            assertNull(this.session);
            this.session = session;
            if (denied) throw new SecurityException();
            return accepted;
        }

        @Override public void unbind() { releases++; }
    }

    private static final class ManualWorker implements Executor {
        private final Queue<Runnable> tasks = new ArrayDeque<Runnable>();

        @Override public void execute(Runnable task) { tasks.add(task); }

        boolean isEmpty() { return tasks.isEmpty(); }

        void runNext() { tasks.remove().run(); }
    }

    private static final class FakeClock implements RadioSession.Scheduler {
        final List<ScheduledTask> tasks = new ArrayList<ScheduledTask>();
        long now;

        @Override public void postDelayed(Runnable task, long delayMillis) {
            long time = now + delayMillis;
            int position = 0;
            while (position < tasks.size() && tasks.get(position).time <= time) position++;
            tasks.add(position, new ScheduledTask(task, time));
        }

        @Override public void remove(Runnable task) { tasks.removeIf(entry -> entry.task == task); }

        void advanceTo(long time) {
            while (!tasks.isEmpty() && tasks.get(0).time <= time) {
                ScheduledTask entry = tasks.remove(0);
                now = entry.time;
                entry.task.run();
            }
            now = time;
        }
    }

    private static final class ScheduledTask {
        final Runnable task;
        final long time;

        ScheduledTask(Runnable task, long time) {
            this.task = task;
            this.time = time;
        }
    }
}
