package com.oce.outflash.cos17;

/** Camera APK symbols that vary between the supported versions. */
final class CameraProfile {
    private static final String FLASH_PACKAGE = "com.oplus.camera.feature.basic.flash.";
    private static final CameraProfile CAMERA_7_006_123 = new CameraProfile(
            "x1", "bb.g", "C1", "K4", "b3", "A5", "z1", "i", "B1", "o1",
            "x1", "A1", "fd.b", "fd.c", "gd.j",
            "f9.d0", "td.p", "G", "F", "l0", "m0", "k0");
    private static final CameraProfile CAMERA_7_006_352 = new CameraProfile(
            "t1", "db.f", "H1", "L4", "e3", "z5", "A1", "k", "C1", "t1",
            "y1", "B1", "gd.c", "gd.e", "hd.j",
            "h9.d0", "ud.p", "F", "E", "k0", "l0", "j0");

    final String presenterClass;
    final String decisionClass;
    final String captureStageMethod;
    final String connectedMethod;
    final String settingMethod;
    final String uiStatusMethod;
    final String schedulerHeadField;
    final String cameraModeMethod;
    final String flashUiDataField;
    final String frontCameraMethod;
    final String lampDeviceField;
    final String lightingEndField;
    final String lampQueueClass;
    final String lampDeviceClass;
    final String lampRepositoryClass;
    final String discoveryListenerClass;
    final String discoveryDatabaseClass;
    final String menuExpandMethod;
    final String menuCollapseMethod;
    final String menuClickableMethod;
    final String menuIconAnimationMethod;
    final String menuChecklistTransitionMethod;

    private CameraProfile(String presenterName, String decisionClass, String captureStageMethod,
            String connectedMethod, String settingMethod, String uiStatusMethod,
            String schedulerHeadField, String cameraModeMethod, String flashUiDataField,
            String frontCameraMethod, String lampDeviceField, String lightingEndField,
            String lampQueueClass, String lampDeviceClass,
            String lampRepositoryClass, String discoveryListenerClass, String discoveryDatabaseClass,
            String menuExpandMethod, String menuCollapseMethod, String menuClickableMethod,
            String menuIconAnimationMethod, String menuChecklistTransitionMethod) {
        this.presenterClass = FLASH_PACKAGE + presenterName;
        this.decisionClass = decisionClass;
        this.captureStageMethod = captureStageMethod;
        this.connectedMethod = connectedMethod;
        this.settingMethod = settingMethod;
        this.uiStatusMethod = uiStatusMethod;
        this.schedulerHeadField = schedulerHeadField;
        this.cameraModeMethod = cameraModeMethod;
        this.flashUiDataField = flashUiDataField;
        this.frontCameraMethod = frontCameraMethod;
        this.lampDeviceField = lampDeviceField;
        this.lightingEndField = lightingEndField;
        this.lampQueueClass = lampQueueClass;
        this.lampDeviceClass = lampDeviceClass;
        this.lampRepositoryClass = lampRepositoryClass;
        this.discoveryListenerClass = discoveryListenerClass;
        this.discoveryDatabaseClass = discoveryDatabaseClass;
        this.menuExpandMethod = menuExpandMethod;
        this.menuCollapseMethod = menuCollapseMethod;
        this.menuClickableMethod = menuClickableMethod;
        this.menuIconAnimationMethod = menuIconAnimationMethod;
        this.menuChecklistTransitionMethod = menuChecklistTransitionMethod;
    }

    static CameraProfile forVersion(String versionName) {
        if ("7.006.123".equals(versionName)) return CAMERA_7_006_123;
        if ("7.006.352".equals(versionName)) return CAMERA_7_006_352;
        return null;
    }
}
