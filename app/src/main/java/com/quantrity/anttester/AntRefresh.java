package com.quantrity.anttester;

import java.util.concurrent.Executor;

/** Main-thread refresh ownership shared by the activity's lifecycle and probe callbacks. */
final class AntRefresh {
    interface Listener {
        void startProbes(long generation, String reason, boolean requestUsbAccess);
        void cancelProbes();
        void onRadioResult(long generation, RadioSession.Result result);
    }

    private final RadioSession.Scheduler scheduler;
    private final Executor worker;
    private final Listener listener;
    private RadioSession radio;
    private long generation;
    private boolean resumed;
    private boolean running;
    private boolean queued;
    private boolean usbAccessQueued;

    AntRefresh(RadioSession.Scheduler scheduler, Executor worker, Listener listener) {
        this.scheduler = scheduler;
        this.worker = worker;
        this.listener = listener;
    }

    void resume() {
        resumed = true;
        request("initial/resume", false);
    }

    void pause() {
        resumed = false;
        running = false;
        queued = false;
        usbAccessQueued = false;
        if (radio != null) {
            radio.close();
            radio = null;
        }
        listener.cancelProbes();
    }

    void request(String reason, boolean requestUsbAccess) {
        if (!resumed) return;
        if (running) {
            queued = true;
            usbAccessQueued |= requestUsbAccess;
            return;
        }
        running = true;
        listener.startProbes(++generation, reason, requestUsbAccess);
    }

    boolean isCurrent(long candidate) {
        return running && generation == candidate;
    }

    void queryRadio(long candidate, RadioSession.Binding binding) {
        if (!isCurrent(candidate) || radio != null) return;
        radio = new RadioSession(binding, scheduler, worker, result -> {
            if (!isCurrent(candidate)) return;
            radio = null;
            listener.onRadioResult(candidate, result);
        });
        radio.start();
    }

    void finish(long candidate, AntSupportSnapshot snapshot) {
        if (!isCurrent(candidate) || snapshot.serviceState == AntSupportSnapshot.ServiceState.QUERYING
                || snapshot.firmware.builtInState == AntFirmwareFacts.BuiltInState.CHECKING
                || snapshot.firmware.usbChecking) return;
        running = false;
        if (queued) {
            boolean requestUsbAccess = usbAccessQueued;
            queued = false;
            usbAccessQueued = false;
            request("coalesced", requestUsbAccess);
        }
    }
}
