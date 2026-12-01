package com.oce.outflash.cos17;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Repairs the discovery path when a previously paired flash has a
 * database marker but Bluetooth reports it disconnected. The marker itself
 * stays untouched: only the matching query inside one connect call is masked.
 */
public final class DiscoveryCompat {
    private static final ThreadLocal<String> RECONNECT_MAC = new ThreadLocal<String>();
    private static final AtomicBoolean CHECK_WARNING = new AtomicBoolean();
    private static final AtomicInteger BYPASS_LOGS = new AtomicInteger();
    private static boolean installed;

    private DiscoveryCompat() {}

    /** The caller checks persist.oce17.outflash.discovery_fix before installing. */
    static synchronized void install(final ClassLoader loader, CameraProfile profile) {
        if (installed) return;
        Object databaseHandle = null;
        try {
            final Class<?> deviceClass = Class.forName("android.bluetooth.BluetoothDevice", false, loader);
            final Method isConnected = deviceClass.getDeclaredMethod("isConnected");
            if (isConnected.getReturnType() != boolean.class) {
                throw new NoSuchMethodException("BluetoothDevice.isConnected() boolean");
            }
            isConnected.setAccessible(true);

            Class<?> activityClass = Class.forName("android.app.Activity", false, loader);
            Class<?> listenerClass = Class.forName(profile.discoveryListenerClass, false, loader);
            final Method connect = listenerClass.getDeclaredMethod(
                    "d", int.class, activityClass, String.class, boolean.class);
            Method database = Class.forName(profile.discoveryDatabaseClass, false, loader).getDeclaredMethod(
                    "d", String.class, String.class);
            if (Modifier.isStatic(connect.getModifiers()) || connect.getReturnType() != void.class
                    || !Modifier.isStatic(database.getModifiers()) || database.getReturnType() != boolean.class) {
                throw new NoSuchMethodException("Discovery signatures changed");
            }
            connect.setAccessible(true);
            database.setAccessible(true);

            // Install the narrow query hook first, before any call can enter a scope.
            databaseHandle = XposedBridge.hookMethod(database, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    String mac = RECONNECT_MAC.get();
                    if (mac != null && param.args != null && param.args.length == 2
                            && "OUT_FLASH".equals(param.args[0]) && mac.equals(param.args[1])) {
                        param.setResult(Boolean.FALSE);
                        if (BYPASS_LOGS.incrementAndGet() <= 3) {
                            Hook.log("discovery: bypassed stale OUT_FLASH marker for a paired, disconnected flash");
                        }
                    }
                }
            });

            XposedBridge.hookMethod(connect, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    String previous = RECONNECT_MAC.get();
                    String eligible = eligibleMac(param.args, loader, deviceClass, isConnected);
                    // Leave unrelated invocations on their normal hook chain. Nested
                    // calls must still clear an outer scope if they are ineligible.
                    if (eligible == null && previous == null) return;
                    try {
                        if (eligible == null) RECONNECT_MAC.remove();
                        else RECONNECT_MAC.set(eligible);
                        try {
                            Object result = XposedBridge.invokeOriginalMethod(
                                    connect, param.thisObject, param.args);
                            param.setResult(result);
                        } catch (Throwable originalFailure) {
                            // Never replay a connect call after it has begun: it may
                            // already have scheduled work or shown a native dialog.
                            param.setThrowable(unwrap(originalFailure));
                        }
                    } finally {
                        if (previous == null) RECONNECT_MAC.remove();
                        else RECONNECT_MAC.set(previous);
                    }
                }
            });
            installed = true;
            Hook.log("discovery: installed " + profile.discoveryListenerClass
                    + ".d(int,Activity,String,boolean) / " + profile.discoveryDatabaseClass + ".d(String,String)");
        } catch (Throwable failure) {
            if (databaseHandle != null) {
                try {
                    XposedHelpers.callMethod(databaseHandle, "unhook");
                } catch (Throwable ignored) {
                    // Without the outer hook no scope is activated, so a residual
                    // query hook would still preserve every original database read.
                }
            }
            Hook.log("discovery: repair skipped; native flow retained: " + failure);
        }
    }

    private static String eligibleMac(Object[] args, ClassLoader loader,
            Class<?> deviceClass, Method isConnected) {
        if (args == null || args.length != 4 || !(args[0] instanceof Integer)
                || ((Integer) args[0]).intValue() != 2 || !(args[2] instanceof String)) {
            return null;
        }
        String mac = (String) args[2];
        if (mac.length() == 0) return null;
        try {
            Object context = args[1];
            if (context == null) {
                // Automatic discovery may have no foreground Activity. The
                // application belongs to this same hooked camera process.
                context = XposedHelpers.callStaticMethod(
                        Class.forName("android.app.ActivityThread", false, loader), "currentApplication");
            }
            if (context == null) return null;
            Object granted = XposedHelpers.callMethod(context, "checkSelfPermission",
                    "android.permission.BLUETOOTH_CONNECT");
            if (!(granted instanceof Integer) || ((Integer) granted).intValue() != 0) return null;

            Object manager = XposedHelpers.callMethod(context, "getSystemService", "bluetooth");
            if (manager == null) return null;
            Object adapter = XposedHelpers.callMethod(manager, "getAdapter");
            if (adapter == null) return null;
            Object bonded = XposedHelpers.callMethod(adapter, "getBondedDevices");
            if (!(bonded instanceof Iterable<?>)) return null;
            for (Object device : (Iterable<?>) bonded) {
                if (!deviceClass.isInstance(device)) continue;
                if (!mac.equals(XposedHelpers.callMethod(device, "getAddress"))) continue;
                Object bondState = XposedHelpers.callMethod(device, "getBondState");
                if (!(bondState instanceof Integer) || ((Integer) bondState).intValue() != 12) return null;
                return Boolean.FALSE.equals(isConnected.invoke(device)) ? mac : null;
            }
        } catch (Throwable failure) {
            if (CHECK_WARNING.compareAndSet(false, true)) {
                Hook.log("discovery: Bluetooth state unavailable; preserving native flow: " + unwrap(failure));
            }
        }
        return null;
    }

    private static Throwable unwrap(Throwable failure) {
        if (failure instanceof InvocationTargetException
                && ((InvocationTargetException) failure).getCause() != null) {
            return ((InvocationTargetException) failure).getCause();
        }
        return failure;
    }
}
