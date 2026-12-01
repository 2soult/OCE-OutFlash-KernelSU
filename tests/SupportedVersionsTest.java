package com.oce.outflash.cos17;

public final class SupportedVersionsTest {
    public static void main(String[] args) {
        String camera = "com.oplus.camera";
        String devices = "com.heytap.mydevices";
        check(camera, "7.006.123", 60000L, true);
        check(camera, "7.006.352", 60000L, true);
        check(devices, "17.25.10", 1725010L, true);
        check(devices, "17.25.20", 1725020L, true);
        check(camera, "7.012.108", 60000L, false);
        check(camera, "7.006.352", 60001L, false);
        check(devices, "17.25.15", 1725015L, false);
        check(devices, "17.25.20", 1725010L, false);
        check("com.other.camera", "7.006.352", 60000L, false);
        check(camera, null, 60000L, false);

        if (CameraProfile.forVersion("7.006.123") == null
                || CameraProfile.forVersion("7.006.352") == null
                || CameraProfile.forVersion("7.012.108") != null) {
            throw new AssertionError("Unexpected camera mapping support");
        }
        System.out.println("SupportedVersionsTest passed");
    }

    private static void check(String packageName, String versionName, long versionCode, boolean expected) {
        if (SupportedVersions.contains(packageName, versionName, versionCode) != expected) {
            throw new AssertionError(packageName + " " + versionName + " " + versionCode);
        }
    }
}
