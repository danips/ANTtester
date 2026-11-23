package com.quantrity.anttester;

/** A remedy and its exact target, shared by status messages and controls. */
final class DiagnosticAction {
    enum Destination { LISTING, SETTINGS, REFRESH, RADIO_PERMISSION, HAL_PERMISSION }

    enum Kind {
        INSTALL(Destination.LISTING, R.string.install_package, R.drawable.ic_file_download_black_24dp),
        UPDATE(Destination.LISTING, R.string.update_package, R.drawable.ic_update_white_24dp),
        ENABLE(Destination.SETTINGS, R.string.enable_package, R.drawable.ic_settings_black_24dp),
        APP_INFO(Destination.SETTINGS, R.string.open_package_settings, R.drawable.ic_info_outline_white_24dp),
        RETRY(Destination.REFRESH, R.string.retry_diagnosis, R.drawable.ic_update_white_24dp),
        RETRY_PACKAGE(Destination.REFRESH, R.string.retry_package_check, R.drawable.ic_update_white_24dp),
        RADIO_PERMISSION(Destination.RADIO_PERMISSION, R.string.review_ant_radio_service_permission,
                R.drawable.ic_lock_red_24dp),
        HAL_PERMISSION(Destination.HAL_PERMISSION, R.string.allow_ant_tester_access, R.drawable.ic_lock_red_24dp);

        final Destination destination;
        final int label;
        final int icon;

        Kind(Destination destination, int label, int icon) {
            this.destination = destination;
            this.label = label;
            this.icon = icon;
        }
    }

    interface ListingLauncher {
        boolean open(String uri);
    }

    final Kind kind;
    final String packageName;

    DiagnosticAction(Kind kind, String packageName) {
        this.kind = kind;
        this.packageName = packageName;
    }

    static DiagnosticAction forPackage(PackageState state) {
        if (state == null) return null;
        Kind kind;
        switch (state.kind) {
            case MISSING: kind = Kind.INSTALL; break;
            case VERSION_TOO_OLD: kind = Kind.UPDATE; break;
            case INSTALLED_DISABLED: kind = Kind.ENABLE; break;
            case INSTALLED_ENABLED: kind = Kind.APP_INFO; break;
            default: kind = Kind.RETRY_PACKAGE; break;
        }
        return new DiagnosticAction(kind, state.packageName);
    }

    boolean openListing(ListingLauncher launcher) {
        return launcher.open("market://details?id=" + packageName)
                || launcher.open("https://play.google.com/store/apps/details?id=" + packageName);
    }
}
