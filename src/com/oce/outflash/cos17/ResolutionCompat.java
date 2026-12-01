package com.oce.outflash.cos17;

import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/** Reads the live flash presenter, keeping the saved preference separate from its effective value. */
public final class ResolutionCompat {
    private static volatile WeakReference<Object> cameraActivity = new WeakReference<Object>(null);
    private static final ThreadLocal<ArrayDeque<Object>> contexts = new ThreadLocal<ArrayDeque<Object>>();
    private static final ThreadLocal<Boolean> resolving = new ThreadLocal<Boolean>();
    private static final AtomicInteger errors = new AtomicInteger();
    private static volatile boolean reportedStandard;
    private static Class<?> registry;
    private static Method priority;
    private static Object qbcKey;
    private ResolutionCompat() {}

    static void install(final ClassLoader loader) {
        if (Hook.propInt("standard_when_flash", 1) == 0) { Hook.log("external-flash standard path disabled"); return; }
        List<XC_MethodHook.Unhook> hooks = new ArrayList<XC_MethodHook.Unhook>();
        try {
            final Class<?> camera = XposedHelpers.findClass("com.oplus.camera.Camera", loader);
            Class<?> activity = XposedHelpers.findClass("android.app.Activity", loader);
            Class<?> instrumentation = XposedHelpers.findClass("android.app.Instrumentation", loader);
            Class<?> mode = XposedHelpers.findClass("com.oplus.camera.module.BaseMode", loader);
            Class<?> common = XposedHelpers.findClass("dm.w2", loader);
            Class<?> presenter = XposedHelpers.findClass("com.oplus.camera.feature.basic.flash.x1", loader);
            Class<?> configure = XposedHelpers.findClass("com.oplus.camera.th", loader);
            Class<?> appTag = XposedHelpers.findClass("com.oplus.camera.device.CameraRequestTag", loader);
            Class<?> dataKey = XposedHelpers.findClass("com.oplus.camera.data.DataKey", loader);
            registry = XposedHelpers.findClass("gb.c1", loader);
            Class<?> params = XposedHelpers.findClass("com.oplus.ocs.camera.CameraParameter", loader);
            qbcKey = params.getField("KEY_FULL_BINING_QBC_ENABLE").get(null);
            priority = mode.getDeclaredMethod("P8");
            if (priority.getReturnType() != String.class || !java.lang.reflect.Modifier.isStatic(priority.getModifiers()))
                throw new NoSuchMethodException("P8 signature");
            registry.getDeclaredMethod("y", activity);
            registry.getDeclaredMethod("s");
            Method status = presenter.getDeclaredMethod("v3", Boolean.TYPE);
            presenter.getDeclaredField("d1");

            hooks.add(XposedBridge.hookMethod(instrumentation.getDeclaredMethod("callActivityOnResume", activity), new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    if (camera.isInstance(p.args[0])) cameraActivity = new WeakReference<Object>(p.args[0]);
                }
            }));
            hooks.add(XposedBridge.hookMethod(instrumentation.getDeclaredMethod("callActivityOnDestroy", activity), new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    if (cameraActivity.get() == p.args[0]) cameraActivity = new WeakReference<Object>(null);
                }
            }));
            // Configure/size selection can run before onResume and must use the caller's Activity.
            for (Method scoped : new Method[]{mode.getDeclaredMethod("vc"), mode.getDeclaredMethod("T9", appTag, Integer.TYPE),
                    mode.getDeclaredMethod("Y7", configure), common.getDeclaredMethod("Y7", configure),
                    mode.getDeclaredMethod("dg", dataKey), common.getDeclaredMethod("dg", dataKey)}) {
                hooks.add(XposedBridge.hookMethod(scoped, modeScope()));
            }
            hooks.add(XposedBridge.hookMethod(priority, new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    if (p.hasThrowable()) return;
                    boolean armed = flashArmed();
                    String saved = (String) p.getResult();
                    if (armed) p.setResult("standard");
                    report(armed, saved);
                }
            }));

            // Enqueue QBC with factory flash status before its final apply on connection/UI transitions.
            hooks.add(XposedBridge.hookMethod(status, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    Object activity = null;
                    try { activity = XposedHelpers.getObjectField(p.thisObject, "f"); }
                    catch (Throwable failure) { error(failure); }
                    push(activity);
                    try {
                        if (!"common".equals(XposedHelpers.callMethod(p.thisObject, "i"))) return;
                        Object proxy = XposedHelpers.getObjectField(p.thisObject, "d1");
                        Object activeMode = XposedHelpers.getObjectField(p.thisObject, "a");
                        if (proxy == null || activeMode == null) return;
                        boolean armed = armedPresenter(p.thisObject);
                        String saved = (String) XposedBridge.invokeOriginalMethod(priority, null, new Object[0]);
                        boolean factoryQbc = "high".equals(saved) && !Boolean.TRUE.equals(XposedHelpers.callMethod(activeMode, "Mc"));
                        boolean effectiveQbc = factoryQbc && !armed;
                        XposedHelpers.callMethod(proxy, "e", qbcKey, Boolean.valueOf(effectiveQbc));
                        report(armed, saved);
                        Hook.log("resolution transition: connected=" + XposedHelpers.callMethod(p.thisObject, "L4")
                            + " armed=" + armed + " saved=" + saved + " qbc=" + effectiveQbc + " apply=" + p.args[0]);
                    } catch (Throwable error) { error(error); }
                }
                @Override protected void afterHookedMethod(MethodHookParam p) { pop(); }
            }));

            // Cached session config may still hold high. Read it consistently without changing its value.
            Class<?> requestKey = XposedHelpers.findClass("com.oplus.ocs.camera.metadata.RequestKey", loader);
            for (String owner : new String[]{"com.oplus.ocs.camera.metadata.parameter.Parameter",
                    "com.oplus.ocs.camera.metadata.parameter.Parameter$BaseBuilder"}) {
                Class<?> parameter = XposedHelpers.findClass(owner, loader);
                hooks.add(XposedBridge.hookMethod(parameter.getDeclaredMethod("get", requestKey), new XC_MethodHook() {
                    @Override protected void afterHookedMethod(MethodHookParam p) {
                        if (p.hasThrowable() || p.args[0] == null) return;
                        String key = (String) XposedHelpers.callMethod(p.args[0], "getKeyName");
                        if (!"com.oplus.capture.resolution.format".equals(key) && !"com.oplus.full.bining.qbc.enable".equals(key)) return;
                        Object original = p.getResult();
                        if (original == null || !flashArmed()) return;
                        p.setResult(ResolutionPolicy.effective(key, original, true));
                    }
                }));
            }
            Hook.log("external-flash standard path installed: live Activity registry, mode scope, v3 QBC transition, SDK reads");
        } catch (Throwable error) {
            for (XC_MethodHook.Unhook hook : hooks) hook.unhook();
            Hook.log("external-flash standard path unavailable; hooks rolled back: " + error);
        }
    }

    private static XC_MethodHook modeScope() {
        return new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                Object activity = null;
                try { activity = XposedHelpers.callMethod(p.thisObject, "Q0"); }
                catch (Throwable failure) { error(failure); }
                push(activity);
            }
            @Override protected void afterHookedMethod(MethodHookParam p) { pop(); }
        };
    }
    private static void push(Object activity) {
        ArrayDeque<Object> stack = contexts.get();
        if (stack == null) { stack = new ArrayDeque<Object>(); contexts.set(stack); }
        stack.push(activity == null ? ResolutionCompat.class : activity);
    }
    private static void pop() {
        ArrayDeque<Object> stack = contexts.get();
        if (stack != null) { if (!stack.isEmpty()) stack.pop(); if (stack.isEmpty()) contexts.remove(); }
    }
    private static boolean flashArmed() {
        if (Boolean.TRUE.equals(resolving.get())) return false;
        resolving.set(Boolean.TRUE);
        try {
            ArrayDeque<Object> stack = contexts.get();
            Object activity = stack != null && !stack.isEmpty() ? stack.peek() : cameraActivity.get();
            if (activity == null || activity == ResolutionCompat.class) return false;
            Object owner = XposedHelpers.callStaticMethod(registry, "y", activity);
            Object presenter = XposedHelpers.callMethod(owner, "s");
            return armedPresenter(presenter);
        } catch (Throwable error) { error(error); return false; }
        finally { resolving.remove(); }
    }
    private static boolean armedPresenter(Object presenter) {
        if (presenter == null || !"common".equals(XposedHelpers.callMethod(presenter, "i"))) return false;
        if (!Boolean.TRUE.equals(XposedHelpers.callMethod(presenter, "K4"))) return false;
        String setting = (String) XposedHelpers.callMethod(presenter, "b3");
        int ui = ((Number) XposedHelpers.callMethod(presenter, "A5", setting)).intValue();
        return ui == 1 || ui == 3;
    }
    private static void report(boolean armed, String saved) {
        if (armed != reportedStandard) {
            reportedStandard = armed;
            Hook.log("external-flash resolution: saved=" + saved + " effective=" + (armed ? "standard" : saved));
        }
    }
    private static void error(Throwable error) {
        if (errors.incrementAndGet() <= 5) Hook.log("resolution state unavailable: " + error);
    }
}
