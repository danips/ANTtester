package com.quantrity.anttester;

import android.annotation.TargetApi;
import android.content.ComponentName;
import android.content.Context;
import android.content.ServiceConnection;
import android.os.IBinder;
import android.util.Log;

import com.dsi.ant.AntService;

/** Android and ANTLib binding for one diagnostic query. */
final class AntRadioBinding implements RadioSession.Binding, ServiceConnection {
    private final Context context;
    private RadioSession session;

    AntRadioBinding(Context context) {
        this.context = context;
    }

    @Override public boolean bind(RadioSession session) {
        this.session = session;
        return AntService.bindService(context, this);
    }

    @Override public void unbind() {
        session = null;
        try {
            context.unbindService(this);
        } catch (IllegalArgumentException e) {
            Log.d("ANTtester", "ANT Radio Service connection was not registered", e);
        }
    }

    @Override public void onServiceConnected(ComponentName name, IBinder binder) {
        RadioSession current = session;
        if (current == null) return;
        AntService service;
        try {
            service = new AntService(binder);
        } catch (RuntimeException e) {
            current.invalidBinder(e);
            return;
        }
        current.connected(() -> service.getAdapterProvider().getAdaptersInfo(context.getApplicationContext()));
    }

    @Override public void onServiceDisconnected(ComponentName name) {
        if (session != null) session.disconnected();
    }

    @TargetApi(26)
    @Override public void onBindingDied(ComponentName name) {
        if (session != null) session.bindingDied();
    }

    @TargetApi(26)
    @Override public void onNullBinding(ComponentName name) {
        if (session != null) session.nullBinding();
    }
}
