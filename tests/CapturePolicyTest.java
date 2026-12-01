package com.oce.outflash.cos17;
public final class CapturePolicyTest {
    private static int checks;
    private static void check(boolean b) { checks++; if (!b) throw new AssertionError("check " + checks); }
    public static void main(String[] args) {
        check(CapturePolicy.externalPhoto("photo_mode",1,3,false));
        check(CapturePolicy.externalPhoto("photo_mode",1,1,false));
        check(!CapturePolicy.externalPhoto("photo_mode",0,3,false));
        check(!CapturePolicy.externalPhoto("photo_mode",1,4,false));
        check(!CapturePolicy.externalPhoto("photo_mode",1,2,false));
        check(!CapturePolicy.externalPhoto("professional_mode",1,3,false));
        check(!CapturePolicy.externalPhoto("photo_mode",1,3,true));
        check(CapturePolicy.fullRaw("surface_key_capture_full_size",37));
        check(CapturePolicy.fullRaw("surface_key_capture_full_size",32));
        check(!CapturePolicy.fullRaw("surface_key_picture",37));
        check(!CapturePolicy.fullRaw("surface_key_capture_full_size",35));
        check(!CapturePolicy.fullRaw(null,37));
        System.out.println("PASS " + checks + " capture guard scope checks");
    }
}
