package com.quantrity.anttester;

import static com.quantrity.anttester.AntSupportSnapshot.ServiceState.*;

import android.os.RemoteException;

import com.dsi.ant.channel.AdapterInfo;
import com.dsi.ant.channel.ChannelNotAvailableException;
import com.dsi.ant.channel.ChannelNotAvailableReason;
import com.dsi.ant.channel.UnsupportedFeatureException;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.FutureTask;

/** Owns one binding and query. Session state and result delivery run on the main thread. */
final class RadioSession {
    private static final int MAX_QUERY_ATTEMPTS = 4;
    private static final long RETRY_DELAY_MS = 250L;
    private static final long TIMEOUT_MS = 3000L;

    interface Scheduler {
        void postDelayed(Runnable task, long delayMillis);
        void remove(Runnable task);
    }

    interface Binding {
        boolean bind(RadioSession session);
        void unbind();
    }

    interface AdapterProvider {
        Collection<AdapterInfo> read()
                throws RemoteException, UnsupportedFeatureException, ChannelNotAvailableException;
    }

    interface Listener {
        void onResult(Result result);
    }

    static final class Result {
        final AntSupportSnapshot.ServiceState state;
        final List<AntAdapterSnapshot> adapters;
        final String issue;
        final RuntimeException failure;

        Result(AntSupportSnapshot.ServiceState state, List<AntAdapterSnapshot> adapters, String issue,
               RuntimeException failure) {
            this.state = state;
            this.adapters = adapters;
            this.issue = issue;
            this.failure = failure;
        }
    }

    private final Binding binding;
    private final Scheduler scheduler;
    private final Executor worker;
    private final Listener listener;
    private final Runnable deadline = this::timeOut;
    private final Runnable retry = this::query;
    private AdapterProvider provider;
    private FutureTask<Void> queryTask;
    private int attempts;
    private boolean started;
    private boolean closed;

    RadioSession(Binding binding, Scheduler scheduler, Executor worker, Listener listener) {
        this.binding = binding;
        this.scheduler = scheduler;
        this.worker = worker;
        this.listener = listener;
    }

    void start() {
        if (started || closed) return;
        started = true;
        boolean accepted;
        try {
            accepted = binding.bind(this);
        } catch (SecurityException e) {
            fail(PERMISSION_BLOCKED, "ANT Radio Service permission denied", e);
            return;
        } catch (RuntimeException e) {
            fail(BIND_FAILED, "ANT Radio Service bind failed", e);
            return;
        }
        if (!accepted) {
            fail(BIND_FAILED, "ANT Radio Service rejected binding", null);
        } else if (!closed) {
            scheduler.postDelayed(deadline, TIMEOUT_MS);
        }
    }

    void connected(AdapterProvider adapterProvider) {
        if (closed || provider != null) return;
        provider = adapterProvider;
        query();
    }

    void disconnected() {
        fail(QUERY_ERROR, "ANT Radio Service disconnected", null);
    }

    void bindingDied() {
        fail(BIND_FAILED, "ANT Radio Service binding died", null);
    }

    void nullBinding() {
        fail(BIND_FAILED, "ANT Radio Service returned no binding", null);
    }

    void invalidBinder(RuntimeException failure) {
        fail(QUERY_ERROR, "Invalid ANT service binder", failure);
    }

    private void query() {
        if (closed || provider == null || queryTask != null) return;
        attempts++;
        AdapterProvider currentProvider = provider;
        queryTask = new FutureTask<Void>(() -> {
            readAdapters(currentProvider);
            return null;
        });
        try {
            worker.execute(queryTask);
        } catch (RuntimeException e) {
            fail(QUERY_ERROR, "ANT adapter query could not start", e);
        }
    }

    private void readAdapters(AdapterProvider currentProvider) {
        try {
            Collection<AdapterInfo> infos = currentProvider.read();
            List<AntAdapterSnapshot> adapters = new ArrayList<AntAdapterSnapshot>();
            if (infos != null) {
                for (AdapterInfo info : infos) if (info != null) adapters.add(AntAdapterSnapshot.from(info));
            }
            postResult(new Result(adapters.isEmpty() ? NO_ADAPTER : AVAILABLE,
                    AntAdapterSorter.sort(adapters), null, null));
        } catch (UnsupportedFeatureException e) {
            postResult(result(SERVICE_TOO_OLD, "ANT adapter API is not supported", null));
        } catch (SecurityException e) {
            postResult(result(PERMISSION_BLOCKED, "ANT service permission blocked", null));
        } catch (RemoteException e) {
            postResult(result(QUERY_ERROR, "ANT service remote query failed", null));
        } catch (ChannelNotAvailableException e) {
            if (e.reasonCode == ChannelNotAvailableReason.SERVICE_INITIALIZING) {
                scheduler.postDelayed(this::onInitializing, 0);
            } else if (e.reasonCode == ChannelNotAvailableReason.NO_ADAPTERS_EXIST) {
                postResult(result(NO_ADAPTER, null, null));
            } else {
                postResult(result(QUERY_ERROR, "ANT adapter is not available", null));
            }
        } catch (RuntimeException e) {
            postResult(result(QUERY_ERROR, "ANT adapter query failed", e));
        }
    }

    private void onInitializing() {
        if (closed) return;
        queryTask = null;
        if (!scheduleRetry()) timeOut();
    }

    private void postResult(Result result) {
        scheduler.postDelayed(() -> {
            if (closed) return;
            queryTask = null;
            if (result.state != NO_ADAPTER || !scheduleRetry()) finish(result);
        }, 0);
    }

    private boolean scheduleRetry() {
        if (attempts >= MAX_QUERY_ATTEMPTS) return false;
        scheduler.postDelayed(retry, RETRY_DELAY_MS);
        return true;
    }

    private void timeOut() {
        fail(TIMED_OUT, "ANT Radio Service query timed out", null);
    }

    private static Result result(AntSupportSnapshot.ServiceState state, String issue, RuntimeException failure) {
        return new Result(state, Collections.<AntAdapterSnapshot>emptyList(), issue, failure);
    }

    private void fail(AntSupportSnapshot.ServiceState state, String issue, RuntimeException failure) {
        finish(result(state, issue, failure));
    }

    private void finish(Result result) {
        if (closed) return;
        close();
        listener.onResult(result);
    }

    void close() {
        if (closed) return;
        closed = true;
        scheduler.remove(deadline);
        scheduler.remove(retry);
        if (queryTask != null) queryTask.cancel(true);
        queryTask = null;
        provider = null;
        // Android may register the connection before rejecting a bind request.
        if (started) binding.unbind();
    }
}
