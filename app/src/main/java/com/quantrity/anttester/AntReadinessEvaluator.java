package com.quantrity.anttester;

import com.quantrity.anttester.AntSupportSnapshot.ServiceState;

/** Derives the message and remedy from the same readiness facts. */
final class AntReadinessEvaluator {
    private AntReadinessEvaluator() { }

    static AntReadinessResult evaluate(AntSupportSnapshot snapshot) {
        if (snapshot == null || snapshot.probeStatus == AntSupportSnapshot.ProbeStatus.CHECKING) {
            return new AntReadinessResult(AntReadiness.CHECKING, R.string.checking);
        }
        if (snapshot.serviceState == ServiceState.AVAILABLE) {
            if (snapshot.hasAdapter(AntAdapterSnapshot.Kind.BUILT_IN)) {
                return new AntReadinessResult(AntReadiness.READY_BUILT_IN, R.string.ready_built_in);
            }
            if (snapshot.maySupportUsbHost() && snapshot.hasAdapter(AntAdapterSnapshot.Kind.EXTERNAL)
                    && (installed(snapshot.usbService) || snapshot.antAddOnSupported)) {
                return new AntReadinessResult(AntReadiness.READY_EXTERNAL_USB, R.string.ready_external_usb);
            }
        }
        if (snapshot.firmware.builtInVersion != null) {
            return new AntReadinessResult(AntReadiness.VERIFIED_BUILT_IN, R.string.verified_built_in);
        }
        if (snapshot.firmware.hasVerifiedUsb()) {
            return new AntReadinessResult(AntReadiness.VERIFIED_EXTERNAL_USB, R.string.verified_external_usb);
        }
        if (snapshot.firmware.builtInState == AntFirmwareFacts.BuiltInState.CHECKING
                || snapshot.firmware.usbChecking || snapshot.serviceState == ServiceState.QUERYING) {
            return new AntReadinessResult(AntReadiness.CHECKING, R.string.checking);
        }
        if (snapshot.firmware.builtInState == AntFirmwareFacts.BuiltInState.PERMISSION_REQUIRED) {
            return withAction(AntReadiness.BLOCKED_PERMISSION, R.string.ant_tester_permission_required,
                    DiagnosticAction.Kind.HAL_PERMISSION, null);
        }
        if (!snapshot.firmware.usbVersions.isEmpty()) {
            return new AntReadinessResult(AntReadiness.DETECTED_EXTERNAL_USB, R.string.detected_via_usb);
        }
        if (snapshot.probeStatus == AntSupportSnapshot.ProbeStatus.UNKNOWN_ERROR) {
            return retry(R.string.unknown_error);
        }
        PackageState radio = snapshot.radioPackageStatus();
        if (radio != null && radio.isLookupInconclusive()) {
            return withAction(AntReadiness.UNKNOWN_ERROR, R.string.radio_package_unknown,
                    DiagnosticAction.Kind.RETRY_PACKAGE, AntPackages.RADIO_SERVICE);
        }
        if (radio != null && radio.kind == PackageState.Kind.VERSION_TOO_OLD) {
            return packageSetup(radio, R.string.update_ant_radio_service);
        }
        if (snapshot.hasAntPermissionWarning()) {
            return withAction(AntReadiness.BLOCKED_PERMISSION, R.string.radio_service_permission_required,
                    DiagnosticAction.Kind.RADIO_PERMISSION, AntPackages.RADIO_SERVICE);
        }
        if (snapshot.serviceState == ServiceState.PERMISSION_BLOCKED) {
            return withAction(AntReadiness.BLOCKED_PERMISSION, R.string.radio_service_access_denied,
                    DiagnosticAction.Kind.RETRY, null);
        }
        if (snapshot.serviceState == ServiceState.TIMED_OUT) {
            return retry(R.string.radio_service_timeout);
        }
        if (snapshot.serviceState == ServiceState.BIND_FAILED || snapshot.serviceState == ServiceState.QUERY_ERROR) {
            return retry(R.string.radio_service_query_failed);
        }
        if (!snapshot.builtInFeatureDeclared && snapshot.adapters.isEmpty()) {
            if (!snapshot.maySupportUsbHost()) {
                return new AntReadinessResult(AntReadiness.UNSUPPORTED, R.string.unsupported);
            }
            if (snapshot.usbHostSupport == UsbInspector.HostSupport.UNKNOWN) {
                return retry(R.string.usb_host_support_unknown);
            }
        }
        if (radio == null) return retry(R.string.radio_package_unknown);
        if (radio.kind == PackageState.Kind.MISSING) {
            return packageSetup(radio, R.string.install_ant_radio_service);
        }
        if (radio.kind == PackageState.Kind.INSTALLED_DISABLED) {
            return packageSetup(radio, R.string.enable_ant_radio_service);
        }
        if (snapshot.maySupportUsbHost() && snapshot.hasAdapter(AntAdapterSnapshot.Kind.EXTERNAL)) {
            PackageState usb = snapshot.usbService;
            if (usb == null || usb.isLookupInconclusive()) {
                return withAction(AntReadiness.UNKNOWN_ERROR, R.string.usb_package_unknown,
                        DiagnosticAction.Kind.RETRY_PACKAGE, AntPackages.USB_SERVICE);
            }
            if (usb.kind == PackageState.Kind.INSTALLED_DISABLED) {
                return packageSetup(usb, R.string.enable_ant_usb_service);
            }
            if (usb.kind == PackageState.Kind.MISSING) {
                return packageSetup(usb, R.string.install_ant_usb_service);
            }
        }
        if (snapshot.firmware.builtInState == AntFirmwareFacts.BuiltInState.FAILED) {
            return retry(R.string.firmware_unreadable);
        }
        if (snapshot.serviceState == ServiceState.NO_ADAPTER || snapshot.serviceState == ServiceState.NOT_QUERIED
                || snapshot.adapters.isEmpty()) {
            if (snapshot.usbScanStatus.failed()) {
                return retry(snapshot.usbScanStatus == UsbInspector.ScanStatus.ACCESS_DENIED
                        ? R.string.usb_scan_access_denied : R.string.usb_scan_failed);
            }
            return new AntReadinessResult(AntReadiness.SETUP_REQUIRED_ADAPTER, R.string.setup_required_adapter);
        }
        return retry(R.string.unknown_error);
    }

    private static AntReadinessResult packageSetup(PackageState state, int message) {
        return new AntReadinessResult(AntReadiness.SETUP_REQUIRED_SERVICE, message, DiagnosticAction.forPackage(state));
    }

    private static AntReadinessResult retry(int message) {
        return withAction(AntReadiness.UNKNOWN_ERROR, message, DiagnosticAction.Kind.RETRY, null);
    }

    private static AntReadinessResult withAction(AntReadiness readiness, int message, DiagnosticAction.Kind kind,
                                                 String packageName) {
        return new AntReadinessResult(readiness, message, new DiagnosticAction(kind, packageName));
    }

    private static boolean installed(PackageState state) {
        return state != null && state.isInstalledEnabled();
    }
}
