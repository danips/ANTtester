package com.quantrity.anttester;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class DiagnosticActionTest {
    private static final String RADIO = AntPackages.RADIO_SERVICE;
    private static final String USB = AntPackages.USB_SERVICE;

    @Test public void packageActionsFollowSuccessiveRefreshes() {
        assertAction(DiagnosticAction.forPackage(packageState(RADIO, PackageState.Kind.MISSING)),
                DiagnosticAction.Kind.INSTALL, DiagnosticAction.Destination.LISTING, R.string.install_package, RADIO);
        assertAction(DiagnosticAction.forPackage(packageState(RADIO, PackageState.Kind.INSTALLED_ENABLED)),
                DiagnosticAction.Kind.APP_INFO, DiagnosticAction.Destination.SETTINGS, R.string.open_package_settings, RADIO);
        assertAction(DiagnosticAction.forPackage(packageState(RADIO, PackageState.Kind.INSTALLED_DISABLED)),
                DiagnosticAction.Kind.ENABLE, DiagnosticAction.Destination.SETTINGS, R.string.enable_package, RADIO);
        assertAction(DiagnosticAction.forPackage(packageState(RADIO, PackageState.Kind.NOT_VISIBLE)),
                DiagnosticAction.Kind.RETRY_PACKAGE, DiagnosticAction.Destination.REFRESH, R.string.retry_package_check, RADIO);
        assertAction(DiagnosticAction.forPackage(packageState(RADIO, PackageState.Kind.QUERY_ERROR)),
                DiagnosticAction.Kind.RETRY_PACKAGE, DiagnosticAction.Destination.REFRESH, R.string.retry_package_check, RADIO);
        assertAction(DiagnosticAction.forPackage(packageState(RADIO, PackageState.Kind.VERSION_TOO_OLD)),
                DiagnosticAction.Kind.UPDATE, DiagnosticAction.Destination.LISTING, R.string.update_package, RADIO);
        assertNull(DiagnosticAction.forPackage(null));
    }

    @Test public void radioHeadlineKeepsTheMessageAndActionInSyncAcrossRefreshes() {
        AntReadinessResult missing = AntReadinessEvaluator.evaluate(radioSnapshot(PackageState.Kind.MISSING,
                AntSupportSnapshot.ServiceState.SERVICE_MISSING, PermissionState.Kind.NOT_DECLARED));
        assertEquals(R.string.install_ant_radio_service, missing.message);
        assertAction(missing.action, DiagnosticAction.Kind.INSTALL, DiagnosticAction.Destination.LISTING,
                R.string.install_package, RADIO);

        AntSupportSnapshot installed = radioSnapshot(PackageState.Kind.INSTALLED_ENABLED,
                AntSupportSnapshot.ServiceState.AVAILABLE, PermissionState.Kind.GRANTED);
        AntReadinessResult ready = AntReadinessEvaluator.evaluate(installed.withService(
                AntSupportSnapshot.ServiceState.AVAILABLE, Collections.singletonList(
                        new AntAdapterSnapshot(AntAdapterSnapshot.Kind.BUILT_IN, "1", "built-in")), null));
        assertEquals(R.string.ready_built_in, ready.message);
        assertNull(ready.action);

        AntSupportSnapshot disabled = radioSnapshot(PackageState.Kind.INSTALLED_DISABLED,
                AntSupportSnapshot.ServiceState.SERVICE_DISABLED, PermissionState.Kind.NOT_DECLARED);
        AntReadinessResult blocked = AntReadinessEvaluator.evaluate(disabled.withFirmware(
                disabled.firmware.withBuiltIn(AntFirmwareFacts.BuiltInState.FAILED, null)));
        assertEquals(R.string.enable_ant_radio_service, blocked.message);
        assertAction(blocked.action, DiagnosticAction.Kind.ENABLE, DiagnosticAction.Destination.SETTINGS,
                R.string.enable_package, RADIO);

        AntReadinessResult inaccessible = AntReadinessEvaluator.evaluate(radioSnapshot(PackageState.Kind.NOT_VISIBLE,
                AntSupportSnapshot.ServiceState.QUERY_ERROR, PermissionState.Kind.UNKNOWN));
        assertEquals(R.string.radio_package_unknown, inaccessible.message);
        assertAction(inaccessible.action, DiagnosticAction.Kind.RETRY_PACKAGE, DiagnosticAction.Destination.REFRESH,
                R.string.retry_package_check, RADIO);
    }

    @Test public void runtimeUnsupportedApiOffersAnUpdateInHeadlineAndPackageRow() {
        AntSupportSnapshot snapshot = radioSnapshot(PackageState.Kind.INSTALLED_ENABLED,
                AntSupportSnapshot.ServiceState.SERVICE_TOO_OLD, PermissionState.Kind.GRANTED);
        AntReadinessResult result = AntReadinessEvaluator.evaluate(snapshot);
        assertEquals(R.string.update_ant_radio_service, result.message);
        assertAction(result.action, DiagnosticAction.Kind.UPDATE, DiagnosticAction.Destination.LISTING,
                R.string.update_package, RADIO);
        assertAction(DiagnosticAction.forPackage(snapshot.radioPackageStatus()),
                DiagnosticAction.Kind.UPDATE, DiagnosticAction.Destination.LISTING, R.string.update_package, RADIO);
        assertEquals("1", snapshot.radioPackageStatus().versionName);
    }

    @Test public void externalAdapterIdentifiesTheMissingOrDisabledUsbService() {
        assertUsbAction(PackageState.Kind.MISSING, R.string.install_ant_usb_service, DiagnosticAction.Kind.INSTALL);
        assertUsbAction(PackageState.Kind.INSTALLED_DISABLED, R.string.enable_ant_usb_service,
                DiagnosticAction.Kind.ENABLE);
        assertUsbAction(PackageState.Kind.NOT_VISIBLE, R.string.usb_package_unknown,
                DiagnosticAction.Kind.RETRY_PACKAGE);
    }

    @Test public void permissionRemedyUsesTheAppWithAConfirmedDenial() {
        AntSupportSnapshot denied = radioSnapshot(PackageState.Kind.INSTALLED_ENABLED,
                AntSupportSnapshot.ServiceState.PERMISSION_BLOCKED, PermissionState.Kind.DENIED);
        assertTrue(denied.hasAntPermissionWarning());
        AntReadinessResult radioPermission = AntReadinessEvaluator.evaluate(denied);
        assertEquals(R.string.radio_service_permission_required, radioPermission.message);
        assertAction(radioPermission.action, DiagnosticAction.Kind.RADIO_PERMISSION,
                DiagnosticAction.Destination.RADIO_PERMISSION, R.string.review_ant_radio_service_permission, RADIO);

        AntSupportSnapshot direct = radioSnapshot(PackageState.Kind.MISSING,
                AntSupportSnapshot.ServiceState.SERVICE_MISSING, PermissionState.Kind.UNKNOWN);
        AntReadinessResult halPermission = AntReadinessEvaluator.evaluate(direct.withFirmware(
                direct.firmware.withBuiltIn(AntFirmwareFacts.BuiltInState.PERMISSION_REQUIRED, null)));
        assertEquals(R.string.ant_tester_permission_required, halPermission.message);
        assertAction(halPermission.action, DiagnosticAction.Kind.HAL_PERMISSION,
                DiagnosticAction.Destination.HAL_PERMISSION, R.string.allow_ant_tester_access, null);
    }

    @Test public void accessDeniedWithUnknownPermissionMetadataOffersARetry() {
        AntSupportSnapshot snapshot = radioSnapshot(PackageState.Kind.INSTALLED_ENABLED,
                AntSupportSnapshot.ServiceState.PERMISSION_BLOCKED, PermissionState.Kind.UNKNOWN);
        assertFalse(snapshot.hasAntPermissionWarning());
        AntReadinessResult result = AntReadinessEvaluator.evaluate(snapshot);
        assertEquals(R.string.radio_service_access_denied, result.message);
        assertAction(result.action, DiagnosticAction.Kind.RETRY, DiagnosticAction.Destination.REFRESH,
                R.string.retry_diagnosis, null);
    }

    @Test public void timedOutServiceOffersARetryWithATimeoutMessage() {
        AntReadinessResult result = AntReadinessEvaluator.evaluate(radioSnapshot(PackageState.Kind.INSTALLED_ENABLED,
                AntSupportSnapshot.ServiceState.TIMED_OUT, PermissionState.Kind.GRANTED));
        assertEquals(R.string.radio_service_timeout, result.message);
        assertAction(result.action, DiagnosticAction.Kind.RETRY, DiagnosticAction.Destination.REFRESH,
                R.string.retry_diagnosis, null);
    }

    @Test public void listingTriesStoreThenBrowserForTheSamePackage() {
        DiagnosticAction action = DiagnosticAction.forPackage(packageState(USB, PackageState.Kind.MISSING));
        String marketUri = "market://details?id=" + USB;
        String browserUri = "https://play.google.com/store/apps/details?id=" + USB;
        List<String> attempted = new ArrayList<String>();

        assertTrue(action.openListing(uri -> {
            attempted.add(uri);
            return true;
        }));
        assertEquals(Collections.singletonList(marketUri), attempted);

        attempted.clear();
        assertTrue(action.openListing(uri -> {
            attempted.add(uri);
            return browserUri.equals(uri);
        }));
        assertEquals(Arrays.asList(marketUri, browserUri), attempted);

        attempted.clear();
        assertFalse(action.openListing(uri -> {
            attempted.add(uri);
            return false;
        }));
        assertEquals(Arrays.asList(marketUri, browserUri), attempted);
        assertEquals(USB, action.packageName);
    }

    private static void assertUsbAction(PackageState.Kind usbKind, int message, DiagnosticAction.Kind action) {
        AntSupportSnapshot snapshot = new AntSupportSnapshot(AntSupportSnapshot.ProbeStatus.COMPLETE,
                false, UsbInspector.HostSupport.SUPPORTED, false, packageState(RADIO, PackageState.Kind.INSTALLED_ENABLED),
                packageState(USB, usbKind), null, null,
                new PermissionState(PermissionState.Kind.UNKNOWN, PermissionInspector.ANT_HARDWARE_PERMISSION),
                AntSupportSnapshot.ServiceState.AVAILABLE, Collections.singletonList(
                        new AntAdapterSnapshot(AntAdapterSnapshot.Kind.EXTERNAL, "1", "stick")),
                Collections.<UsbDeviceSnapshot>emptyList(), UsbInspector.ScanStatus.COMPLETE,
                Collections.<String>emptyList());
        AntReadinessResult result = AntReadinessEvaluator.evaluate(snapshot);
        assertEquals(message, result.message);
        assertEquals(action, result.action.kind);
        assertEquals(USB, result.action.packageName);
    }

    private static void assertAction(DiagnosticAction action, DiagnosticAction.Kind kind,
                                     DiagnosticAction.Destination destination, int label, String packageName) {
        assertEquals(kind, action.kind);
        assertEquals(destination, action.kind.destination);
        assertEquals(label, action.kind.label);
        assertEquals(packageName, action.packageName);
    }

    private static AntSupportSnapshot radioSnapshot(PackageState.Kind kind, AntSupportSnapshot.ServiceState service,
                                                    PermissionState.Kind permission) {
        return new AntSupportSnapshot(AntSupportSnapshot.ProbeStatus.COMPLETE, true,
                UsbInspector.HostSupport.UNSUPPORTED, false, packageState(RADIO, kind), null, null, null,
                new PermissionState(permission, PermissionInspector.ANT_HARDWARE_PERMISSION), service,
                Collections.<AntAdapterSnapshot>emptyList(), Collections.<UsbDeviceSnapshot>emptyList(),
                UsbInspector.ScanStatus.COMPLETE, Collections.<String>emptyList());
    }

    private static PackageState packageState(String packageName, PackageState.Kind kind) {
        return new PackageState(packageName, kind, "1", 50000, null);
    }
}
