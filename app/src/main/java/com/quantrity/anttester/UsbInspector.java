package com.quantrity.anttester;

import android.annotation.TargetApi;
import android.content.Context;
import android.content.pm.PackageManager;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.os.Build;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

final class UsbInspector {
    enum HostSupport { SUPPORTED, UNSUPPORTED, UNKNOWN }

    enum ScanStatus {
        COMPLETE, NOT_SUPPORTED, UNAVAILABLE, ACCESS_DENIED, FAILED;

        boolean failed() {
            return this != COMPLETE && this != NOT_SUPPORTED;
        }
    }

    interface HostCheck {
        boolean isSupported() throws IOException;
    }

    interface DeviceList<T> {
        Map<String, T> read();
    }

    interface DeviceReader<T> {
        UsbDeviceSnapshot read(T device);
    }

    static final class Scan<T> {
        final ScanStatus status;
        final List<UsbDeviceSnapshot> devices;
        final Map<String, T> antAdapters;
        final UsbManager manager;

        Scan(ScanStatus status, List<UsbDeviceSnapshot> devices, Map<String, T> antAdapters,
             UsbManager manager) {
            this.status = status;
            this.devices = devices;
            this.antAdapters = antAdapters;
            this.manager = manager;
        }
    }

    private final Context context;

    UsbInspector(Context context) {
        this.context = context.getApplicationContext();
    }

    HostSupport inspectHostSupport() {
        if (Build.VERSION.SDK_INT >= 12) {
            return readHostSupport(() ->
                    context.getPackageManager().hasSystemFeature(PackageManager.FEATURE_USB_HOST));
        }
        return readHostSupport(UsbInspector::hasLegacyHostFeature);
    }

    static HostSupport readHostSupport(HostCheck check) {
        try {
            return check.isSupported() ? HostSupport.SUPPORTED : HostSupport.UNSUPPORTED;
        } catch (IOException | RuntimeException e) {
            return HostSupport.UNKNOWN;
        }
    }

    private static boolean hasLegacyHostFeature() throws IOException {
        File featureFile = new File("/system/etc/permissions/android.hardware.usb.host.xml");
        if (!featureFile.isFile()) return false;
        BufferedReader reader = null;
        try {
            reader = new BufferedReader(new FileReader(featureFile));
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.contains("<feature name=\"android.hardware.usb.host\"")) return true;
            }
        } finally {
            if (reader != null) try { reader.close(); } catch (IOException ignored) { }
        }
        return false;
    }

    Scan<UsbDevice> inspectDevices(HostSupport hostSupport) {
        if (Build.VERSION.SDK_INT < 12) {
            return emptyScan(hostSupport == HostSupport.UNSUPPORTED
                    ? ScanStatus.NOT_SUPPORTED : ScanStatus.UNAVAILABLE);
        }
        try {
            return readDevices((UsbManager) context.getSystemService(Context.USB_SERVICE));
        } catch (SecurityException e) {
            return emptyScan(ScanStatus.ACCESS_DENIED);
        } catch (RuntimeException e) {
            return emptyScan(ScanStatus.FAILED);
        }
    }

    @TargetApi(12)
    static Scan<UsbDevice> readDevices(UsbManager manager) {
        if (manager == null) return emptyScan(ScanStatus.UNAVAILABLE);
        return readDevices(manager, manager::getDeviceList, UsbDeviceSnapshot::from);
    }

    private static <T> Scan<T> emptyScan(ScanStatus status) {
        return new Scan<T>(status, Collections.<UsbDeviceSnapshot>emptyList(),
                Collections.<String, T>emptyMap(), null);
    }

    static <T> Scan<T> readDevices(UsbManager manager, DeviceList<T> source, DeviceReader<T> reader) {
        Map<String, T> devices;
        try {
            devices = source.read();
        } catch (SecurityException e) {
            return emptyScan(ScanStatus.ACCESS_DENIED);
        } catch (RuntimeException e) {
            return emptyScan(ScanStatus.FAILED);
        }
        if (devices == null) return emptyScan(ScanStatus.UNAVAILABLE);

        ArrayList<UsbDeviceSnapshot> result = new ArrayList<UsbDeviceSnapshot>();
        Map<String, T> antAdapters = new TreeMap<String, T>();
        for (Map.Entry<String, T> entry : devices.entrySet()) {
            try {
                UsbDeviceSnapshot snapshot = reader.read(entry.getValue());
                result.add(snapshot);
                if (AntUsbFirmwareReader.isSupported(snapshot.vendorId, snapshot.productId)) {
                    antAdapters.put(entry.getKey(), entry.getValue());
                }
            } catch (RuntimeException e) {
                result.add(new UsbDeviceSnapshot(-1, -1, -1, null, null, null, null,
                        "device inspection failed"));
            }
        }
        return new Scan<T>(ScanStatus.COMPLETE, sortDevices(result), antAdapters, manager);
    }

    static List<UsbDeviceSnapshot> sortDevices(List<UsbDeviceSnapshot> input) {
        ArrayList<UsbDeviceSnapshot> result = new ArrayList<UsbDeviceSnapshot>(input == null
                ? Collections.<UsbDeviceSnapshot>emptyList() : input);
        Collections.sort(result, new Comparator<UsbDeviceSnapshot>() {
            @Override public int compare(UsbDeviceSnapshot left, UsbDeviceSnapshot right) {
                int value = compareInt(left.vendorId, right.vendorId);
                if (value != 0) return value;
                value = compareInt(left.productId, right.productId);
                if (value != 0) return value;
                value = left.productName.compareToIgnoreCase(right.productName);
                if (value != 0) return value;
                value = compareInt(left.deviceId, right.deviceId);
                if (value != 0) return value;
                return left.deviceName.compareToIgnoreCase(right.deviceName);
            }
        });
        return result;
    }

    private static int compareInt(int left, int right) {
        return left < right ? -1 : left == right ? 0 : 1;
    }
}
