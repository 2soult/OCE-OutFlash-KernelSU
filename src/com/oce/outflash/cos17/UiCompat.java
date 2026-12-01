package com.oce.outflash.cos17;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/** Repairs expand and collapse of the external-flash panel. */
public final class UiCompat {
    private static final String CONTAINER =
            "com.oplus.camera.ui.newsetting.container.CameraMenuContainerExpandTopSingle";
    private static boolean installed;
    private static int errorLogs;

    private UiCompat() {}

    static synchronized void install(ClassLoader loader, CameraProfile profile) {
        if (installed) return;
        XC_MethodHook.Unhook expandHook = null;
        try {
            Class<?> container = XposedHelpers.findClass(CONTAINER, loader);
            Class<?> view = XposedHelpers.findClass("android.view.View", loader);
            final Class<?> viewGroup = XposedHelpers.findClass("android.view.ViewGroup", loader);
            final Field checklist = container.getDeclaredField("P");
            if (!view.isAssignableFrom(checklist.getType())) {
                Hook.log("UI fix skipped: P is not a View");
                return;
            }
            checklist.setAccessible(true);
            final Method clickable = method(container, profile.menuClickableMethod, Boolean.TYPE);
            final Method iconAnimation = method(container, profile.menuIconAnimationMethod, Boolean.TYPE);
            final Method checklistTransition = method(container, profile.menuChecklistTransitionMethod,
                    Boolean.TYPE, Boolean.TYPE);
            Method expand = method(container, profile.menuExpandMethod);
            Method collapse = method(container, profile.menuCollapseMethod, Boolean.TYPE, Boolean.TYPE);

            expandHook = XposedBridge.hookMethod(expand, new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    if (!param.hasThrowable()) {
                        repair(param.thisObject, true, viewGroup, checklist,
                                clickable, iconAnimation, checklistTransition);
                    }
                }
            });
            XposedBridge.hookMethod(collapse, new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    if (!param.hasThrowable()) {
                        repair(param.thisObject, false, viewGroup, checklist,
                                clickable, iconAnimation, checklistTransition);
                    }
                }
            });
            installed = true;
            Hook.log("UI fix installed: " + profile.menuExpandMethod + "/" + profile.menuCollapseMethod
                    + ", " + profile.menuClickableMethod + "/" + profile.menuIconAnimationMethod
                    + "/" + profile.menuChecklistTransitionMethod + ", checklist=P");
        } catch (Throwable error) {
            if (expandHook != null) {
                try {
                    expandHook.unhook();
                } catch (Throwable ignored) {}
            }
            logError("UI fix unavailable", error);
        }
    }

    private static Method method(Class<?> owner, String name, Class<?>... parameters)
            throws ReflectiveOperationException {
        Method result = owner.getDeclaredMethod(name, parameters);
        if (result.getReturnType() != Void.TYPE) {
            throw new NoSuchMethodException(name + " does not return void");
        }
        result.setAccessible(true);
        return result;
    }

    private static void repair(Object root, boolean expanded, Class<?> viewGroup,
            Field checklist, Method clickable, Method iconAnimation, Method checklistTransition) {
        try {
            if (root == null || !viewGroup.isInstance(root)) return;
            Object resources = XposedHelpers.callMethod(root, "getResources");
            int modeId = ((Number) XposedHelpers.callMethod(resources, "getIdentifier",
                    "out_flash_mode", "id", "com.oplus.camera")).intValue();
            int panelId = ((Number) XposedHelpers.callMethod(resources, "getIdentifier",
                    "out_flash_view_id", "id", "com.oplus.camera")).intValue();
            if (modeId == 0 || panelId == 0) return;
            if (XposedHelpers.callMethod(root, "findViewById", Integer.valueOf(modeId)) == null) return;
            Object panel = XposedHelpers.callMethod(root, "findViewById", Integer.valueOf(panelId));
            if (panel == null || !viewGroup.isInstance(panel)) return;
            if (((Number) XposedHelpers.callMethod(panel, "getVisibility")).intValue() != 0) return;
            Object bar = checklist.get(root);
            if (bar == null || XposedHelpers.callMethod(bar, "getParent") == null) return;

            clickable.invoke(root, Boolean.valueOf(expanded));
            iconAnimation.invoke(root, Boolean.valueOf(expanded));
            checklistTransition.invoke(root, Boolean.valueOf(expanded), Boolean.FALSE);
            animate(bar, expanded);
            animate(panel, expanded);
        } catch (Throwable error) {
            logError("UI repair skipped for this view", error);
        }
    }

    private static void animate(Object view, boolean expanded) {
        Object animator = XposedHelpers.callMethod(view, "animate");
        XposedHelpers.callMethod(animator, "cancel");
        animator = XposedHelpers.callMethod(view, "animate");
        XposedHelpers.callMethod(animator, "alpha", Float.valueOf(expanded ? 1.0f : 0.0f));
        XposedHelpers.callMethod(animator, "setStartDelay", Long.valueOf(expanded ? 200L : 0L));
        XposedHelpers.callMethod(animator, "setDuration", Long.valueOf(expanded ? 300L : 200L));
        XposedHelpers.callMethod(animator, "start");
    }

    private static synchronized void logError(String message, Throwable error) {
        if (errorLogs++ < 3) {
            Throwable cause = error.getCause();
            Hook.log(message + ": " + (cause != null ? cause : error));
        }
    }
}
