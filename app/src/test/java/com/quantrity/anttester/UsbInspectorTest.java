package com.quantrity.anttester;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.IOException;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

public class UsbInspectorTest {
    @Test public void failedHostChecksLeaveSupportUnknown() {
        assertEquals(UsbInspector.HostSupport.SUPPORTED, UsbInspector.readHostSupport(() -> true));
        assertEquals(UsbInspector.HostSupport.UNSUPPORTED, UsbInspector.readHostSupport(() -> false));
        assertEquals(UsbInspector.HostSupport.UNKNOWN, UsbInspector.readHostSupport(() -> {
            throw new SecurityException();
        }));
        assertEquals(UsbInspector.HostSupport.UNKNOWN, UsbInspector.readHostSupport(() -> {
            throw new IOException();
        }));
    }

    @Test public void emptyInventoryAndScanFailuresHaveNoDeviceRows() {
        assertEmptyScan(UsbInspector.ScanStatus.COMPLETE, Collections::emptyMap);
        assertEmptyScan(UsbInspector.ScanStatus.UNAVAILABLE, () -> null);
        assertEmptyScan(UsbInspector.ScanStatus.ACCESS_DENIED, () -> { throw new SecurityException(); });
        assertEmptyScan(UsbInspector.ScanStatus.FAILED, () -> { throw new IllegalStateException(); });
    }

    @Test public void unavailableManagerDoesNotProduceAnEmptyInventory() {
        UsbInspector.Scan<?> scan = UsbInspector.readDevices(null);
        assertEquals(UsbInspector.ScanStatus.UNAVAILABLE, scan.status);
        assertTrue(scan.devices.isEmpty());
        assertTrue(scan.antAdapters.isEmpty());
    }

    @Test public void unreadableDeviceDoesNotHideRecognizedAntStick() {
        Map<String, String> devices = new LinkedHashMap<String, String>();
        devices.put("first", "unreadable");
        devices.put("second", "ANT stick");

        UsbInspector.Scan<String> scan = UsbInspector.readDevices(null, () -> devices, device -> {
            if ("unreadable".equals(device)) throw new SecurityException();
            return new UsbDeviceSnapshot(2, 0x0fcf, 0x1008, null, device, null, null, null);
        });

        assertEquals(UsbInspector.ScanStatus.COMPLETE, scan.status);
        assertEquals(2, scan.devices.size());
        assertEquals("device inspection failed", scan.devices.get(0).issue);
        assertEquals("ANT stick", scan.devices.get(1).productName);
        assertEquals(Collections.singletonMap("second", "ANT stick"), scan.antAdapters);
    }

    private static void assertEmptyScan(UsbInspector.ScanStatus status, UsbInspector.DeviceList<String> source) {
        UsbInspector.Scan<String> scan = UsbInspector.readDevices(null, source, device -> {
            throw new AssertionError("Unexpected device: " + device);
        });
        assertEquals(status, scan.status);
        assertTrue(scan.devices.isEmpty());
        assertTrue(scan.antAdapters.isEmpty());
    }
}
