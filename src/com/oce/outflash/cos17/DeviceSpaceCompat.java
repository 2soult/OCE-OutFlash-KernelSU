package com.oce.outflash.cos17;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.concurrent.atomic.AtomicInteger;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/** Enables the shared external-flash capability in Device Space 17.25.10 and 17.25.20. */
public final class DeviceSpaceCompat {
    private static boolean installed;

    private DeviceSpaceCompat() {}

    public static synchronized void install(ClassLoader loader) {
        if (installed) return;
        try {
            Class<?> owner = XposedHelpers.findClass(
                    "com.heytap.mydevices.common.utils.APPFeatureUtils", loader);
            Class<?> context = XposedHelpers.findClass("android.content.Context", loader);
            Method gate = owner.getDeclaredMethod("y", context);
            if (!Modifier.isStatic(gate.getModifiers()) || gate.getReturnType() != Boolean.TYPE) {
                Hook.log("Device Space flash gate skipped: unexpected y(Context) signature");
                return;
            }
            final AtomicInteger hits = new AtomicInteger();
            XposedBridge.hookMethod(gate, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    if (param.args == null || param.args.length != 1 || param.args[0] == null) return;
                    param.setResult(Boolean.TRUE);
                    int hit = hits.incrementAndGet();
                    if (hit <= 3) {
                        Hook.log("Device Space external flash enabled: APPFeatureUtils.y hit " + hit);
                    }
                }
            });
            installed = true;
            Hook.log("Device Space flash gate installed: APPFeatureUtils.y(Context)");
        } catch (Throwable error) {
            Hook.log("Device Space flash gate unavailable: " + error);
        }
    }
}
