package com.quantrity.anttester;

import android.annotation.SuppressLint;
import android.annotation.TargetApi;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Insets;
import android.graphics.PorterDuff;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import com.dsi.ant.AntSupportChecker;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** Lifecycle and view boundary for the ANT diagnostic screen. */
public class MainActivity extends Activity {
    private static final String TAG = "ANTtester";
    private static final int ANT_HAL_PERMISSION_REQUEST = 1;

    private ImageView antCapableIv;
    private TextView readinessTv;
    private Button readinessAction;
    private TextView builtinAntDetectedTv;
    private TextView usbHostSupportTv;
    private TextView addonAdapterSupportTv;
    private TextView builtinFirmwareTv;
    private TextView externalAdaptersTv;
    private TextView unknownAdaptersTv;
    private View unknownAdaptersRow;
    private TextView antHalServiceTv;
    private TextView antRadioServiceTv;
    private TextView antUsbServiceTv;
    private View addonAdapterSupportRow;
    private View addonAdapterSupportDivider;
    private View builtinFirmwareRow;
    private View builtinFirmwareDivider;
    private View antHalServiceRow;
    private View antHalServiceDivider;
    private View antUsbServiceRow;
    private View antUsbServiceDivider;
    private TextView antPluginsTv;
    private ImageView builtinAntDetectedIv;
    private ImageView addonAdapterSupportIv;
    private ImageView builtinFirmwareIv;
    private ImageView antRadioServiceIv;
    private ImageView antRadioServiceLockIv;
    private ImageView antRadioServiceLock2Iv;
    private ImageView antUsbServiceIv;
    private ImageView antPluginsIv;
    private TextView usbDevicesTv1;
    private TextView usbDevicesTv2;
    private TextView usbScanStatusTv;
    private int statusErrorColor;
    private int statusSuccessColor;
    private int statusWarningColor;
    private int actionIconColor;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService probeExecutor = Executors.newSingleThreadExecutor();
    private final ExecutorService serviceExecutor = Executors.newSingleThreadExecutor();
    private final ExecutorService usbFirmwareExecutor = Executors.newSingleThreadExecutor();
    private PackageInspector packageInspector;
    private UsbInspector usbInspector;
    private BuiltInAntFirmwareProbe builtInFirmwareProbe;
    private String usbPermissionAction;
    private PendingIntent usbPermissionRequest;
    private boolean usbReceiverRegistered;
    private Future<?> probeFuture;
    private Future<?> usbFirmwareFuture;
    private AntSupportSnapshot activeSnapshot;
    private final AntRefresh refresh = new AntRefresh(new RadioSession.Scheduler() {
        @Override public void postDelayed(Runnable task, long delayMillis) {
            mainHandler.postDelayed(task, delayMillis);
        }

        @Override public void remove(Runnable task) { mainHandler.removeCallbacks(task); }
    }, serviceExecutor, new AntRefresh.Listener() {
        @Override public void startProbes(long generation, String reason, boolean requestUsbAccess) {
            startRefresh(generation, reason, requestUsbAccess);
        }

        @Override public void cancelProbes() { cancelProbeWork(); }

        @Override public void onRadioResult(long generation, RadioSession.Result result) {
            applyServiceResult(generation, result);
        }
    });

    private final BroadcastReceiver usbReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            requestRefresh("USB broadcast");
        }
    };

    private final BroadcastReceiver usbPermissionReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            usbPermissionRequest = null;
            requestRefresh("USB permission");
        }
    };

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        packageInspector = new PackageInspector(this);
        usbInspector = new UsbInspector(this);
        builtInFirmwareProbe = new BuiltInAntFirmwareProbe(this);
        if (Build.VERSION.SDK_INT >= 35) Api35Insets.apply(findViewById(android.R.id.content));

        statusErrorColor = getResources().getColor(R.color.status_error);
        statusSuccessColor = getResources().getColor(R.color.status_success);
        statusWarningColor = getResources().getColor(R.color.status_warning);
        actionIconColor = getResources().getColor(R.color.action_icon);
        antCapableIv = findViewById(R.id.ant_capable_iv);
        readinessTv = findViewById(R.id.readiness_tv);
        readinessAction = findViewById(R.id.readiness_action);
        builtinAntDetectedTv = findViewById(R.id.builtin_ant_detected_tv);
        usbHostSupportTv = findViewById(R.id.usb_host_support_tv);
        addonAdapterSupportTv = findViewById(R.id.addon_adapter_support_tv);
        builtinFirmwareTv = findViewById(R.id.builtin_firmware_tv);
        externalAdaptersTv = findViewById(R.id.external_adapters_tv);
        unknownAdaptersTv = findViewById(R.id.unknown_adapters_tv);
        unknownAdaptersRow = findViewById(R.id.unknown_adapters_row);
        antHalServiceTv = findViewById(R.id.ant_hal_service_tv);
        antRadioServiceTv = findViewById(R.id.ant_radio_service_tv);
        antUsbServiceTv = findViewById(R.id.ant_usb_service_tv);
        addonAdapterSupportRow = findViewById(R.id.addon_adapter_support_row);
        addonAdapterSupportDivider = findViewById(R.id.addon_adapter_support_divider);
        builtinFirmwareRow = findViewById(R.id.builtin_firmware_row);
        builtinFirmwareDivider = findViewById(R.id.builtin_firmware_divider);
        antHalServiceRow = findViewById(R.id.ant_hal_service_row);
        antHalServiceDivider = findViewById(R.id.ant_hal_service_divider);
        antUsbServiceRow = findViewById(R.id.ant_usb_service_tr);
        antUsbServiceDivider = findViewById(R.id.ant_usb_service_divider);
        antPluginsTv = findViewById(R.id.ant_plugins_tv);
        builtinAntDetectedIv = findViewById(R.id.builtin_ant_detected_iv);
        addonAdapterSupportIv = findViewById(R.id.addon_adapter_support_iv);
        builtinFirmwareIv = findViewById(R.id.builtin_firmware_iv);
        antRadioServiceIv = findViewById(R.id.ant_radio_service_iv);
        antRadioServiceLockIv = findViewById(R.id.ant_radio_service_lock_iv);
        antRadioServiceLock2Iv = findViewById(R.id.ant_radio_service_lock2_iv);
        antUsbServiceIv = findViewById(R.id.ant_usb_service_iv);
        antPluginsIv = findViewById(R.id.ant_plugins_iv);
        usbDevicesTv1 = findViewById(R.id.usb_devices_tv1);
        usbDevicesTv2 = findViewById(R.id.usb_devices_tv2);
        usbScanStatusTv = findViewById(R.id.usb_scan_status_tv);

        builtinAntDetectedIv.setColorFilter(statusErrorColor, PorterDuff.Mode.SRC_IN);
        builtinAntDetectedIv.setOnClickListener(view ->
                Toast.makeText(this, builtinFirmwareTv.getText(), Toast.LENGTH_SHORT).show());
        ImageView refreshButton = findViewById(R.id.refresh_button);
        refreshButton.setOnClickListener(view -> requestRefresh("manual", true));
        tintActionIcon(refreshButton);
        render(AntSupportSnapshot.checking());
    }

    @Override protected void onResume() {
        super.onResume();
        registerUsbReceiver();
        refresh.resume();
    }

    @Override protected void onPause() {
        refresh.pause();
        unregisterUsbReceiver();
        super.onPause();
    }

    @TargetApi(23)
    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grants) {
        super.onRequestPermissionsResult(requestCode, permissions, grants);
        if (requestCode == ANT_HAL_PERMISSION_REQUEST) requestRefresh("HAL permission");
    }

    private void requestRefresh(String reason) {
        requestRefresh(reason, false);
    }

    private void requestRefresh(String reason, boolean requestUsbAccess) {
        refresh.request(reason, requestUsbAccess);
    }

    private void startRefresh(final long generation, String reason, final boolean requestUsbAccess) {
        activeSnapshot = AntSupportSnapshot.checking();
        render(activeSnapshot);
        probeFuture = probeExecutor.submit(() -> collectLocalFacts(generation, requestUsbAccess));
        Log.d(TAG, "refresh started, generation=" + generation + ", reason=" + reason);
    }

    private void collectLocalFacts(final long generation, final boolean requestUsbAccess) {
        boolean builtin = false;
        boolean addon = false;
        ArrayList<String> issues = new ArrayList<String>();
        try { builtin = AntSupportChecker.hasAntFeature(getApplicationContext()); }
        catch (RuntimeException e) { issues.add("Built-in ANT probe failed"); }
        try { addon = AntSupportChecker.hasAntAddOn(getApplicationContext()); }
        catch (RuntimeException e) { issues.add("ANT add-on probe failed"); }
        UsbInspector.HostSupport usbHost = usbInspector.inspectHostSupport();
        PackageState radio = packageInspector.inspect(AntPackages.RADIO_SERVICE);
        PackageState usb = packageInspector.inspect(AntPackages.USB_SERVICE);
        PackageState plugins = packageInspector.inspect(AntPackages.PLUGINS_SERVICE);
        PackageState hal = inspectHalService();
        PermissionState permission = packageInspector.inspectAntPermission();
        final UsbInspector.Scan<UsbDevice> usbScan = usbInspector.inspectDevices(usbHost);
        AntSupportSnapshot.ServiceState serviceState = serviceStateForPackage(radio);
        final AntSupportSnapshot snapshot = new AntSupportSnapshot(
                issues.isEmpty() ? AntSupportSnapshot.ProbeStatus.COMPLETE : AntSupportSnapshot.ProbeStatus.UNKNOWN_ERROR,
                builtin, usbHost, addon, radio, usb, plugins, hal, permission, serviceState,
                Collections.<AntAdapterSnapshot>emptyList(), usbScan.devices, usbScan.status, issues);
        mainHandler.post(new Runnable() {
            @Override public void run() { onLocalFacts(generation, snapshot, usbScan, requestUsbAccess); }
        });
    }

    private PackageState inspectHalService() {
        PackageState primary = packageInspector.inspect(AntPackages.HAL_SERVER);
        return primary.kind == PackageState.Kind.MISSING
                ? packageInspector.inspect(AntPackages.LEGACY_HAL_SERVICE) : primary;
    }

    private static AntSupportSnapshot.ServiceState serviceStateForPackage(PackageState state) {
        if (state == null || state.isLookupInconclusive()) return AntSupportSnapshot.ServiceState.QUERY_ERROR;
        if (state.kind == PackageState.Kind.MISSING) {
            return AntSupportSnapshot.ServiceState.SERVICE_MISSING;
        }
        if (state.kind == PackageState.Kind.INSTALLED_DISABLED) {
            return AntSupportSnapshot.ServiceState.SERVICE_DISABLED;
        }
        if (state.kind == PackageState.Kind.VERSION_TOO_OLD) {
            return AntSupportSnapshot.ServiceState.SERVICE_TOO_OLD;
        }
        return AntSupportSnapshot.ServiceState.NOT_QUERIED;
    }

    private void onLocalFacts(long generation, AntSupportSnapshot snapshot, UsbInspector.Scan<UsbDevice> usbScan,
                              boolean requestUsbAccess) {
        if (!refresh.isCurrent(generation)) return;
        boolean canQuery = snapshot.canQueryRadioService();
        activeSnapshot = canQuery ? snapshot.withService(AntSupportSnapshot.ServiceState.QUERYING,
                snapshot.adapters, null) : snapshot;
        startBuiltInFirmwareProbe(generation);
        if (Build.VERSION.SDK_INT >= 12 && usbScan.manager != null) {
            startUsbFirmwareProbe(generation, usbScan, requestUsbAccess);
        }
        render(activeSnapshot);
        if (canQuery) refresh.queryRadio(generation, new AntRadioBinding(this));
        refresh.finish(generation, activeSnapshot);
    }

    private void startBuiltInFirmwareProbe(final long generation) {
        boolean legacy = activeSnapshot.allowsLegacyBuiltInProbe(Build.VERSION.SDK_INT);
        if (!legacy && !activeSnapshot.allowsDirectBuiltInProbe()) return;
        ComponentName service = legacy ? LegacyAntFirmwareQuery.findService(this)
                : BuiltInAntFirmwareProbe.findHalService(this);
        if (service == null) return;
        if (!legacy && !BuiltInAntFirmwareProbe.hasHalPermission(this)) {
            if (Build.VERSION.SDK_INT >= 23) {
                activeSnapshot = activeSnapshot.withFirmware(activeSnapshot.firmware.withBuiltIn(
                        AntFirmwareFacts.BuiltInState.PERMISSION_REQUIRED, null));
            }
            return;
        }
        activeSnapshot = activeSnapshot.withFirmware(activeSnapshot.firmware.withBuiltIn(
                AntFirmwareFacts.BuiltInState.CHECKING, null));
        BuiltInAntFirmwareProbe.Listener listener = new BuiltInAntFirmwareProbe.Listener() {
            @Override public void onResult(String version) {
                if (!refresh.isCurrent(generation)) return;
                activeSnapshot = activeSnapshot.withFirmware(activeSnapshot.firmware.withBuiltIn(
                        version == null ? AntFirmwareFacts.BuiltInState.FAILED
                                : AntFirmwareFacts.BuiltInState.VERIFIED, version));
                render(activeSnapshot);
                refresh.finish(generation, activeSnapshot);
            }
        };
        if (legacy) builtInFirmwareProbe.startLegacy(service, listener);
        else builtInFirmwareProbe.startHal(service, listener);
    }

    @TargetApi(12)
    private void startUsbFirmwareProbe(final long generation, final UsbInspector.Scan<UsbDevice> scan,
                                       boolean requestUsbAccess) {
        final Map<String, String> versions = new TreeMap<String, String>();
        final Map<String, UsbDevice> readable = new TreeMap<String, UsbDevice>();
        boolean allowDirect = activeSnapshot.radioService == null
                || !activeSnapshot.radioService.isInstalledEnabled() || !activeSnapshot.antAddOnSupported;
        for (Map.Entry<String, UsbDevice> device : scan.antAdapters.entrySet()) {
            versions.put(device.getKey(), null);
            if (!allowDirect) continue;
            try {
                if (scan.manager.hasPermission(device.getValue())) {
                    readable.put(device.getKey(), device.getValue());
                } else if (requestUsbAccess && usbPermissionRequest == null) {
                    requestUsbFirmwarePermission(scan.manager, device.getValue());
                    requestUsbAccess = false;
                }
            } catch (RuntimeException e) {
                Log.d(TAG, "USB adapter is no longer accessible", e);
            }
        }
        activeSnapshot = activeSnapshot.withFirmware(activeSnapshot.firmware.withUsb(versions, !readable.isEmpty()));
        if (readable.isEmpty()) return;

        usbFirmwareFuture = usbFirmwareExecutor.submit(new Runnable() {
            @Override public void run() {
                for (Map.Entry<String, UsbDevice> device : readable.entrySet()) {
                    if (Thread.currentThread().isInterrupted()) return;
                    versions.put(device.getKey(), AntUsbFirmwareReader.readVersion(scan.manager, device.getValue()));
                }
                mainHandler.post(new Runnable() {
                    @Override public void run() {
                        if (!refresh.isCurrent(generation)) return;
                        usbFirmwareFuture = null;
                        activeSnapshot = activeSnapshot.withFirmware(activeSnapshot.firmware.withUsb(versions, false));
                        render(activeSnapshot);
                        refresh.finish(generation, activeSnapshot);
                    }
                });
            }
        });
    }

    @TargetApi(12)
    private void requestUsbFirmwarePermission(UsbManager manager, UsbDevice device) {
        try {
            if (usbPermissionAction == null) {
                String action = getPackageName() + ".USB_PERMISSION." + UUID.randomUUID();
                IntentFilter filter = new IntentFilter(action);
                if (Build.VERSION.SDK_INT >= 33) {
                    registerReceiver(usbPermissionReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
                } else {
                    registerReceiver(usbPermissionReceiver, filter);
                }
                usbPermissionAction = action;
            }
            Intent intent = new Intent(usbPermissionAction).setPackage(getPackageName());
            int flags = PendingIntent.FLAG_ONE_SHOT;
            if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
            usbPermissionRequest = PendingIntent.getBroadcast(this, 0, intent, flags);
            manager.requestPermission(device, usbPermissionRequest);
        } catch (SecurityException | IllegalArgumentException e) {
            Log.d(TAG, "Unable to request access to the ANT USB adapter", e);
            if (usbPermissionRequest != null) usbPermissionRequest.cancel();
            usbPermissionRequest = null;
        }
    }

    private void applyServiceResult(long generation, RadioSession.Result result) {
        if (result.failure != null) {
            Log.w(TAG, result.issue + ", generation=" + generation, result.failure);
        }
        activeSnapshot = activeSnapshot.withService(result.state, result.adapters, result.issue);
        render(activeSnapshot);
        refresh.finish(generation, activeSnapshot);
    }

    private void cancelProbeWork() {
        if (probeFuture != null) probeFuture.cancel(true);
        probeFuture = null;
        if (usbFirmwareFuture != null) usbFirmwareFuture.cancel(true);
        usbFirmwareFuture = null;
        builtInFirmwareProbe.cancel();
    }

    private void registerUsbReceiver() {
        if (Build.VERSION.SDK_INT >= 12 && !usbReceiverRegistered) {
            IntentFilter filter = new IntentFilter(UsbManager.ACTION_USB_DEVICE_DETACHED);
            filter.addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED);
            registerReceiver(usbReceiver, filter);
            usbReceiverRegistered = true;
        }
    }

    private void unregisterUsbReceiver() {
        if (usbReceiverRegistered) {
            try { unregisterReceiver(usbReceiver); }
            catch (IllegalArgumentException e) { Log.w(TAG, "USB receiver state mismatch"); }
            usbReceiverRegistered = false;
        }
    }

    private void render(AntSupportSnapshot snapshot) {
        AntReadinessResult result = AntReadinessEvaluator.evaluate(snapshot);
        readinessTv.setText(result.message);
        readinessAction.setVisibility(result.action == null ? View.GONE : View.VISIBLE);
        readinessAction.setText(result.action == null ? null : actionLabel(result.action));
        bindAction(readinessAction, result.action);
        boolean verified = result.readiness == AntReadiness.READY_BUILT_IN
                || result.readiness == AntReadiness.READY_EXTERNAL_USB
                || result.readiness == AntReadiness.VERIFIED_BUILT_IN
                || result.readiness == AntReadiness.VERIFIED_EXTERNAL_USB;
        int color = verified ? statusSuccessColor
                : result.readiness == AntReadiness.CHECKING
                || result.readiness == AntReadiness.SETUP_REQUIRED_SERVICE
                || result.readiness == AntReadiness.SETUP_REQUIRED_ADAPTER
                || result.readiness == AntReadiness.DETECTED_EXTERNAL_USB ? statusWarningColor : statusErrorColor;
        readinessTv.setTextColor(color);
        int statusIcon = verified ? R.drawable.ic_ok_green_36dp
                : result.action == null ? R.drawable.ic_nok_red_36dp : result.action.kind.icon;
        antCapableIv.setImageResource(statusIcon);
        antCapableIv.setColorFilter(color, PorterDuff.Mode.SRC_IN);

        boolean checking = snapshot.probeStatus == AntSupportSnapshot.ProbeStatus.CHECKING;
        boolean builtIn = snapshot.hasBuiltInAnt();
        setBooleanStatus(builtinAntDetectedTv, checking ? null : builtIn);
        boolean usbHostDeclared = snapshot.usbHostSupport == UsbInspector.HostSupport.SUPPORTED;
        if (!checking && snapshot.usbHostSupport == UsbInspector.HostSupport.UNKNOWN) {
            usbHostSupportTv.setText(R.string.usb_host_support_unknown);
            usbHostSupportTv.setTextColor(statusWarningColor);
        } else {
            setBooleanStatus(usbHostSupportTv, checking ? null : usbHostDeclared);
        }
        setRowVisibility(builtinFirmwareRow, builtinFirmwareDivider, builtIn);
        setRowVisibility(antHalServiceRow, antHalServiceDivider, builtIn
                || snapshot.halService != null && snapshot.halService.isInstalled());
        boolean showUsbRows = usbHostDeclared || !snapshot.usbDevices.isEmpty();
        setRowVisibility(addonAdapterSupportRow, addonAdapterSupportDivider, showUsbRows);
        setPackageStatus(addonAdapterSupportTv, addonAdapterSupportIv, snapshot.usbService, false);
        setPackageStatus(antRadioServiceTv, antRadioServiceIv, snapshot.radioPackageStatus(), true);
        setPackageStatus(antUsbServiceTv, antUsbServiceIv, snapshot.usbService, true);
        setPackageStatus(antPluginsTv, antPluginsIv, snapshot.pluginsService, true);
        setPackageStatus(antHalServiceTv, null, snapshot.halService, true);
        setRowVisibility(antUsbServiceRow, antUsbServiceDivider, showUsbRows);
        boolean showScanIssue = !checking && snapshot.usbScanStatus.failed();
        usbScanStatusTv.setVisibility(showScanIssue ? View.VISIBLE : View.GONE);
        if (showScanIssue) {
            usbScanStatusTv.setText(snapshot.usbScanStatus == UsbInspector.ScanStatus.ACCESS_DENIED
                    ? R.string.usb_scan_access_denied : R.string.usb_scan_failed);
        }
        renderAdapters(snapshot);
        renderUsbDevices(snapshot.usbDevices);
        DiagnosticAction permissionAction = snapshot.hasAntPermissionWarning()
                ? new DiagnosticAction(DiagnosticAction.Kind.RADIO_PERMISSION, AntPackages.RADIO_SERVICE) : null;
        setStatusAction(antRadioServiceLockIv, permissionAction);
        setStatusAction(antRadioServiceLock2Iv, permissionAction);
    }

    private void setRowVisibility(View row, View divider, boolean visible) {
        int visibility = visible ? View.VISIBLE : View.GONE;
        row.setVisibility(visibility);
        divider.setVisibility(visibility);
    }

    private void renderAdapters(AntSupportSnapshot snapshot) {
        ArrayList<AntAdapterSnapshot> builtin = new ArrayList<AntAdapterSnapshot>();
        ArrayList<String> external = new ArrayList<String>();
        ArrayList<AntAdapterSnapshot> unknown = new ArrayList<AntAdapterSnapshot>();
        for (AntAdapterSnapshot adapter : snapshot.adapters) {
            switch (adapter.kind) {
                case BUILT_IN:
                    builtin.add(adapter);
                    break;
                case EXTERNAL:
                    external.add(adapter.knownFirmwareVersion());
                    break;
                case UNKNOWN:
                    unknown.add(adapter);
                    break;
            }
        }
        unknownAdaptersRow.setVisibility(unknown.isEmpty() ? View.GONE : View.VISIBLE);
        unknownAdaptersTv.setText(joinFirmware(unknown));
        builtinAntDetectedIv.setVisibility(View.GONE);
        DiagnosticAction firmwareAction = null;
        PackageState radio = snapshot.radioPackageStatus();
        builtinFirmwareTv.setTextColor(statusWarningColor);
        if (!builtin.isEmpty()) {
            builtinFirmwareTv.setText(joinFirmware(builtin));
            builtinFirmwareTv.setTextColor(statusSuccessColor);
        } else if (snapshot.firmware.builtInVersion != null) {
            builtinFirmwareTv.setText(snapshot.firmware.builtInVersion);
            builtinFirmwareTv.setTextColor(statusSuccessColor);
        } else if (snapshot.firmware.builtInState == AntFirmwareFacts.BuiltInState.PERMISSION_REQUIRED) {
            builtinFirmwareTv.setText(R.string.allow_ant_access);
            firmwareAction = new DiagnosticAction(DiagnosticAction.Kind.HAL_PERMISSION, null);
        } else if (snapshot.firmware.builtInState == AntFirmwareFacts.BuiltInState.CHECKING
                || snapshot.serviceState == AntSupportSnapshot.ServiceState.QUERYING) {
            builtinFirmwareTv.setText(R.string.checking);
        } else if (snapshot.firmware.builtInState == AntFirmwareFacts.BuiltInState.FAILED) {
            builtinFirmwareTv.setText(R.string.firmware_unreadable);
        } else if (snapshot.builtInFeatureDeclared && radio != null) {
            switch (radio.kind) {
                case VERSION_TOO_OLD:
                    builtinFirmwareTv.setText(R.string.update_ars);
                    break;
                case INSTALLED_DISABLED:
                    builtinFirmwareTv.setText(R.string.enable_ars);
                    break;
                case MISSING:
                    builtinFirmwareTv.setText(R.string.requires_ars);
                    break;
                case INSTALLED_ENABLED:
                    builtinFirmwareTv.setText(R.string.firmware_unreadable);
                    builtinAntDetectedIv.setVisibility(View.VISIBLE);
                    break;
                default:
                    builtinFirmwareTv.setText(R.string.package_check_unknown);
                    break;
            }
            firmwareAction = DiagnosticAction.forPackage(radio);
        } else {
            builtinFirmwareTv.setText(R.string.not_available);
            builtinFirmwareTv.setTextColor(statusErrorColor);
        }

        setStatusAction(builtinFirmwareIv, firmwareAction);

        String externalText = ExternalAdapterReadings.format(external, snapshot.firmware.usbVersions.values(),
                getString(R.string.ant_radio_service), getString(R.string.usb_devices),
                getString(R.string.firmware_unknown), getString(R.string.detected_via_usb));
        if (externalText.length() > 0) {
            externalAdaptersTv.setText(externalText);
            externalAdaptersTv.setTextColor(statusSuccessColor);
        } else if (snapshot.probeStatus == AntSupportSnapshot.ProbeStatus.CHECKING
                || snapshot.serviceState == AntSupportSnapshot.ServiceState.QUERYING) {
            externalAdaptersTv.setText(R.string.checking);
            externalAdaptersTv.setTextColor(statusWarningColor);
        } else {
            externalAdaptersTv.setText(snapshot.serviceState == AntSupportSnapshot.ServiceState.AVAILABLE
                    || snapshot.serviceState == AntSupportSnapshot.ServiceState.NO_ADAPTER
                    ? R.string.no : R.string.not_available);
            externalAdaptersTv.setTextColor(statusErrorColor);
        }
    }

    private String joinFirmware(List<AntAdapterSnapshot> adapters) {
        StringBuilder value = new StringBuilder();
        for (AntAdapterSnapshot adapter : adapters) {
            if (value.length() > 0) value.append(", ");
            String version = adapter.knownFirmwareVersion();
            value.append(version != null ? version : getString(R.string.firmware_unknown));
        }
        return value.toString();
    }

    private void renderUsbDevices(List<UsbDeviceSnapshot> devices) {
        if (devices == null || devices.isEmpty()) {
            usbDevicesTv1.setVisibility(View.GONE);
            usbDevicesTv2.setVisibility(View.GONE);
            return;
        }
        StringBuilder text = new StringBuilder();
        for (UsbDeviceSnapshot device : devices) {
            if (text.length() > 0) text.append("\n\n");
            text.append(device.format());
        }
        usbDevicesTv2.setText(text.toString());
        usbDevicesTv1.setVisibility(View.VISIBLE);
        usbDevicesTv2.setVisibility(View.VISIBLE);
    }

    private void setBooleanStatus(TextView view, Boolean value) {
        if (value == null) {
            view.setText(R.string.checking);
            view.setTextColor(statusWarningColor);
        } else {
            view.setText(value ? R.string.yes : R.string.no);
            view.setTextColor(value ? statusSuccessColor : statusErrorColor);
        }
    }

    private void setPackageStatus(TextView text, ImageView icon, PackageState state, boolean showVersion) {
        if (icon != null) setStatusAction(icon, DiagnosticAction.forPackage(state));
        if (state == null) {
            text.setText(R.string.checking);
            text.setTextColor(statusWarningColor);
        } else if (state.isInstalledEnabled()) {
            text.setText(showVersion ? state.versionName : getString(R.string.yes));
            text.setTextColor(statusSuccessColor);
        } else if (state.kind == PackageState.Kind.VERSION_TOO_OLD) {
            text.setText(getString(R.string.package_update_required, state.versionName));
            text.setTextColor(statusWarningColor);
        } else if (state.kind == PackageState.Kind.INSTALLED_DISABLED) {
            text.setText(R.string.disabled);
            text.setTextColor(statusWarningColor);
        } else if (state.isLookupInconclusive()) {
            text.setText(R.string.package_check_unknown);
            text.setTextColor(statusWarningColor);
        } else {
            text.setText(showVersion ? R.string.not_found : R.string.no);
            text.setTextColor(statusErrorColor);
        }
    }

    private void setStatusAction(ImageView icon, DiagnosticAction action) {
        icon.setVisibility(action == null ? View.GONE : View.VISIBLE);
        icon.setContentDescription(action == null ? null : actionLabel(action));
        bindAction(icon, action);
        if (action != null) {
            icon.setImageResource(action.kind.icon);
            int color = action.kind == DiagnosticAction.Kind.RADIO_PERMISSION ? statusErrorColor : actionIconColor;
            icon.setColorFilter(color, PorterDuff.Mode.SRC_IN);
        }
    }

    private void bindAction(View view, DiagnosticAction action) {
        view.setOnClickListener(action == null ? null : clicked -> performAction(action));
        view.setClickable(action != null);
        view.setFocusable(action != null);
    }

    private String actionLabel(DiagnosticAction action) {
        switch (action.kind) {
            case INSTALL:
            case UPDATE:
            case ENABLE:
            case APP_INFO:
            case RETRY_PACKAGE:
                return getString(action.kind.label, packageLabel(action.packageName));
            default:
                return getString(action.kind.label);
        }
    }

    private String packageLabel(String packageName) {
        if (AntPackages.RADIO_SERVICE.equals(packageName)) return getString(R.string.radio_service_name);
        if (AntPackages.USB_SERVICE.equals(packageName)) return getString(R.string.usb_service_name);
        if (AntPackages.PLUGINS_SERVICE.equals(packageName)) return getString(R.string.plugins_name);
        return packageName;
    }

    private void tintActionIcon(ImageView imageView) {
        imageView.setColorFilter(actionIconColor, PorterDuff.Mode.SRC_IN);
    }

    @Override protected void onDestroy() {
        refresh.pause();
        probeExecutor.shutdownNow();
        serviceExecutor.shutdownNow();
        usbFirmwareExecutor.shutdownNow();
        if (usbPermissionRequest != null) usbPermissionRequest.cancel();
        if (usbPermissionAction != null) unregisterReceiver(usbPermissionReceiver);
        super.onDestroy();
    }

    private void performAction(DiagnosticAction action) {
        switch (action.kind.destination) {
            case LISTING:
                if (!action.openListing(uri -> tryOpen(new Intent(Intent.ACTION_VIEW, Uri.parse(uri))))) {
                    new AlertDialog.Builder(this)
                            .setMessage(getString(R.string.package_listing_unavailable,
                                    packageLabel(action.packageName), action.packageName))
                            .setPositiveButton(android.R.string.ok, null)
                            .show();
                }
                break;
            case SETTINGS:
                showInstalledAppDetails(action.packageName);
                break;
            case RADIO_PERMISSION:
                new AlertDialog.Builder(this).setIcon(R.drawable.ic_lock_red_24dp)
                        .setTitle(R.string.radio_service_permission_required)
                        .setMessage(R.string.use_ant_hardware_permission)
                        .setPositiveButton(R.string.open_ant_radio_service_settings,
                                (dialog, which) -> showInstalledAppDetails(action.packageName))
                        .show();
                break;
            case HAL_PERMISSION:
                if (Build.VERSION.SDK_INT >= 23) {
                    requestPermissions(new String[] {BuiltInAntFirmwareProbe.HAL_PERMISSION}, ANT_HAL_PERMISSION_REQUEST);
                }
                break;
            case REFRESH:
                requestRefresh("retry diagnosis");
                break;
        }
    }

    private boolean tryOpen(Intent intent) {
        try {
            startActivity(intent);
            return true;
        } catch (ActivityNotFoundException | SecurityException e) {
            return false;
        }
    }

    private void showInstalledAppDetails(String packageName) {
        Intent intent = new Intent();
        if (Build.VERSION.SDK_INT >= 9) {
            intent.setAction(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
            intent.setData(Uri.fromParts("package", packageName, null));
        } else {
            intent.setAction(Intent.ACTION_VIEW);
            intent.setClassName("com.android.settings", "com.android.settings.InstalledAppDetails");
            intent.putExtra(Build.VERSION.SDK_INT == 8 ? "pkg" : "com.android.settings.ApplicationPkgName", packageName);
        }
        if (!tryOpen(intent)) {
            Toast.makeText(this, R.string.no_app_for_action, Toast.LENGTH_SHORT).show();
        }
    }

    /** Keeps the scrolling viewport clear of system bars and cutouts on Android 15+. */
    @SuppressLint("UseRequiresApi")
    @TargetApi(35)
    private static class Api35Insets {
        static void apply(final View content) {
            final int initialLeft = content.getPaddingLeft();
            final int initialTop = content.getPaddingTop();
            final int initialRight = content.getPaddingRight();
            final int initialBottom = content.getPaddingBottom();
            content.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
                @Override public WindowInsets onApplyWindowInsets(View view, WindowInsets insets) {
                    Insets safeArea = insets.getInsets(
                            WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                    view.setPadding(initialLeft + safeArea.left, initialTop + safeArea.top,
                            initialRight + safeArea.right, initialBottom + safeArea.bottom);
                    return insets;
                }
            });
            content.requestApplyInsets();
        }
    }
}
