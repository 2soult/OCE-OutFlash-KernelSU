package com.oce.outflash.cos17;

/** Scope of the Camera Unit workaround, independent of Android reflection. */
final class CapturePolicy {
    static boolean externalPhoto(String mode, int connected, int ui, boolean burst) {
        return "photo_mode".equals(mode) && connected == 1 && (ui == 1 || ui == 3) && !burst;
    }
    static boolean fullRaw(String usage, int format) {
        return "surface_key_capture_full_size".equals(usage) && (format == 32 || format == 37);
    }
}
