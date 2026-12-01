package com.oce.outflash.cos17;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicInteger;
import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/** Selects the camera mapping for the installed APK and uses its HAL/BLE scheduler. */
public final class Hook implements IXposedHookLoadPackage {
    static final String P = "persist.oce17.outflash.";
    private static final String KERNELSU_ENABLED = "debug.oce.outflash.ksu";
    static final String FLASH = "ro.oplus.camera.out.flash.support";
    static final String CAMERA = "com.oplus.camera";
    static final String DEVICES = "com.heytap.mydevices";
    static final String EVENT = "com.oplus.camera.protocal.event.message.deviceProtocol.deviceControlRequest.EventMessageCaptureRequestStage";
    private static ClassLoader loader;
    private static boolean installed;
    private static boolean trace;
    private static int[] fallbackWave;
    private static long[] configuredOffsets;
    private static int leadMs;
    private static boolean fallbackEnabled;
    private static boolean shortPulse;
    private static int preMs,gapMs,mainMs;
    private static final AtomicLong shots = new AtomicLong();
    private static final ThreadLocal<Shot> activeShot = new ThreadLocal<Shot>();
    private static volatile Shot lastShot;

    static final class Shot {
        final long id;
        final int[] wave;
        final long[] offsets;
        final String origin;
        volatile long headNs;
        volatile boolean commandSeen;
        volatile long[] halNs;
        FullRawShot.Plan fullRawPlan;
        LightPulse.Pulse pulse;
        final AtomicInteger sensorLogs = new AtomicInteger();
        Shot(long id, int[] wave, long[] offsets, String origin) {
            this.id = id; this.wave = wave.clone(); this.offsets = offsets.clone(); this.origin = origin;
        }
    }

    @Override public void handleLoadPackage(final XC_LoadPackage.LoadPackageParam p) throws Throwable {
        if (!CAMERA.equals(p.packageName) && !DEVICES.equals(p.packageName)) return;
        loader = p.classLoader;
        if (!"1".equals(systemProp(KERNELSU_ENABLED, "0")) || propInt("enabled", 1) == 0) return;
        Class<?> application = XposedHelpers.findClass("android.app.Application", null);
        final Class<?> context = XposedHelpers.findClass("android.content.Context", null);
        XposedBridge.hookMethod(application.getDeclaredMethod("attach", context), new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) {
                String version = supportedVersion(p.packageName, context, param.args[0]);
                if (version != null) install(p, version);
            }
        });
    }

    private static synchronized void install(XC_LoadPackage.LoadPackageParam p, String version) {
        if (installed) return;
        installed = true;
        loader = p.classLoader;
        trace = propInt("trace", 1) != 0;
        log("loaded 1.7.0 " + p.packageName + " " + version + "/" + p.processName);
        if (DEVICES.equals(p.packageName)) {
            hookSupport(loader);
            try {
                DeviceSpaceCompat.install(loader);
            } catch (Throwable error) {
                log("device-space compatibility failed: " + error);
            }
            return;
        }
        final CameraProfile profile = CameraProfile.forVersion(version);
        if (profile == null) {
            log("camera mapping unavailable for " + version);
            return;
        }
        try {
            final Class<?> data = XposedHelpers.findClass(profile.decisionClass, loader);
            final Class<?> event = XposedHelpers.findClass(EVENT, loader);
            final Class<?> presenter = XposedHelpers.findClass(profile.presenterClass, loader);
            final Field type = field(data, "U0", Integer.TYPE);
            final Field wave = field(data, "V0", int[].class);
            final Field times = field(data, "W0", long[].class);
            final Field decision = field(event, "x", data);
            final Field stage = field(event, "w", Integer.TYPE);
            final Method capture = presenter.getDeclaredMethod(profile.captureStageMethod, event);
            final Method connected = presenter.getDeclaredMethod(profile.connectedMethod);
            if (capture.getReturnType() != Void.TYPE || connected.getReturnType() != Boolean.TYPE)
                throw new NoSuchMethodException("Presenter signatures differ");
            capture.setAccessible(true); connected.setAccessible(true);
            fallbackWave = parseWave(prop("wave", "50,1200,33,80,600"));
            configuredOffsets = parseOffsets(prop("offsets_ms", ""));
            leadMs = propInt("lead_ms", -1);
            fallbackEnabled = propInt("fallback", 1) != 0;
            shortPulse=propInt("short_pulse",1)!=0;
            preMs=propInt("pre_time_ms",fallbackWave[1]);gapMs=propInt("interval_ms",fallbackWave[2]);mainMs=propInt("main_time_ms",fallbackWave[4]);
            LightTiming.withDurations(fallbackWave,preMs,gapMs,mainMs);
            hookSupport(loader);
            CaptureCompat.install(loader);
            PreviewResumeCompat.install(loader);
            installBleHead(loader);
            LightPulse.install(loader, profile);
            XposedBridge.hookMethod(capture, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    activeShot.remove();
                    try {
                        Object e = p.args[0];
                        if(e==null)return;
                        int currentStage=stage.getInt(e);
                        if(currentStage==9||currentStage==-1)FullRawShot.finish(p.thisObject);
                        if(currentStage!=5)return;
                        FullRawShot.finish(p.thisObject);
                        if (!Boolean.TRUE.equals(connected.invoke(p.thisObject))) return;
                        Object setting = XposedHelpers.callMethod(p.thisObject, profile.settingMethod);
                        int ui = ((Number) XposedHelpers.callMethod(p.thisObject, profile.uiStatusMethod, setting)).intValue();
                        if (ui != 1 && ui != 3) return;
                        Object d = decision.get(e);
                        if (d == null) { log("stage5: no decision data; left unchanged"); return; }
                        int t = type.getInt(d);
                        int[] w = (int[]) wave.get(d);
                        long[] offsets = (long[]) times.get(d);
                        int oldType = t;
                        int[] oldWave = w;
                        long[] oldTimes = offsets;
                        boolean fixedWave = !SyncPlan.validWave(w);
                        if (fixedWave) {
                            w = fallbackWave.clone();
                            w[3] = selectedMainStrength(p.thisObject, profile, w[3]);
                        }
                        if(shortPulse)w=LightTiming.withDurations(w,preMs,gapMs,mainMs);
                        if (t != 1 && t != 2) t = 1;
                        String origin = "native";
                        if (configuredOffsets != null) {
                            offsets = configuredOffsets.clone(); origin = "configured-relative-ms";
                        } else if (!SyncPlan.validOffsets(offsets)
                                || (SyncPlan.allZero(offsets) && SyncPlan.mainStartMs(w) > 0)) {
                            if (!fallbackEnabled) {
                                log("stage5: missing main-flash exposure plan; fallback disabled"); return;
                            }
                            offsets = SyncPlan.fallback(w, leadMs); origin = "waveform-relative-ms";
                        }
                        try {
                            wave.set(d, w); type.setInt(d, t); times.set(d, offsets);
                        } catch (Throwable writeFailure) {
                            try { wave.set(d, oldWave); type.setInt(d, oldType); times.set(d, oldTimes); }
                            catch (Throwable rollbackFailure) { log("decision rollback failed: " + rollbackFailure); }
                            throw writeFailure;
                        }
                        Shot shot = new Shot(shots.incrementAndGet(), w, offsets, origin);
                        shot.fullRawPlan=FullRawShot.arm(p.thisObject,d,offsets,profile);
                        shot.pulse=LightPulse.arm(p.thisObject,w);
                        if(shot.fullRawPlan!=null)shot.fullRawPlan.pulse=shot.pulse;
                        activeShot.set(shot); lastShot = shot;
                        log("shot#" + shot.id + " stage5 connected ui=" + ui + " type=" + type.getInt(d)
                                + " wave=" + Arrays.toString(w) + " W0(ms)=" + Arrays.toString(offsets)
                                + " origin=" + origin + " waveFallback=" + fixedWave);
                    } catch (Throwable error) { FullRawShot.finish(p.thisObject); log("stage adaptation failed: " + error); }
                }
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    Shot shot = activeShot.get();
                    activeShot.remove();
                    if (shot == null) return;
                    if (p.hasThrowable()) { FullRawShot.finish(p.thisObject); log("shot#" + shot.id + " original stage failed: " + p.getThrowable()); return; }
                    try {
                        long presenterHead = XposedHelpers.getLongField(p.thisObject, profile.schedulerHeadField);
                        if (trace) log("shot#" + shot.id + " presenter scheduler head(ns)=" + presenterHead
                                + " BLE command observed=" + shot.commandSeen
                                + (shot.commandSeen ? " expected HAL(ns)=" + Arrays.toString(expected(shot)) : ""));
                    } catch (Throwable error) { log("head diagnostic unavailable: " + error); }
                }
            });
            if (trace) installDiagnostics(loader);
            if (propInt("ui_fix", 1) != 0) UiCompat.install(loader, profile);
            if (propInt("discovery_fix", 1) != 0) DiscoveryCompat.install(loader, profile);
            log("camera hooks installed: " + profile.decisionClass + " U0/V0/W0, "
                    + profile.presenterClass + "." + profile.captureStageMethod + "(stage=5), "
                    + profile.connectedMethod + "; native HAL/BLE scheduler");
        } catch (Throwable error) { log("camera hook setup failed: " + error); }
    }

    private static Field field(Class<?> owner, String name, Class<?> type) throws Exception {
        Field f = owner.getDeclaredField(name);
        if (f.getType() != type) throw new NoSuchFieldException(name + " type mismatch");
        f.setAccessible(true); return f;
    }

    private static int selectedMainStrength(Object presenter, CameraProfile profile, int strongest) {
        try {
            boolean front = (Boolean) XposedHelpers.callMethod(presenter, profile.frontCameraMethod);
            Object data = XposedHelpers.getObjectField(presenter, profile.flashUiDataField);
            int level = (Integer) XposedHelpers.callMethod(data, "a", front);
            int strength = LightTiming.fallbackMainStrength(strongest, level, front);
            if (trace) log("fallback main flash level=" + (level + 1)
                    + "/" + (front ? 3 : 5) + " strength=" + strength);
            return strength;
        } catch (Throwable error) {
            if (trace) log("camera flash level unavailable: " + error);
            return strongest;
        }
    }

    private static void hookSupport(ClassLoader classLoader) {
        for (String name : new String[]{"android.os.SystemProperties", "com.oplus.wrapper.os.SystemProperties"}) {
            try {
                Class<?> cls = XposedHelpers.findClass(name, classLoader);
                int count = 0;
                for (final Method m : cls.getDeclaredMethods()) {
                    Class<?>[] args = m.getParameterTypes();
                    String n = m.getName();
                    if (args.length == 0 || args[0] != String.class
                            || !(n.equals("get") || n.equals("getInt") || n.equals("getLong") || n.equals("getBoolean"))) continue;
                    XposedBridge.hookMethod(m, new XC_MethodHook() {
                        @Override protected void beforeHookedMethod(MethodHookParam p) {
                            if (!FLASH.equals(p.args[0])) return;
                            Class<?> r = m.getReturnType();
                            if (r == String.class) p.setResult("1");
                            else if (r == Integer.TYPE) p.setResult(Integer.valueOf(1));
                            else if (r == Long.TYPE) p.setResult(Long.valueOf(1));
                            else if (r == Boolean.TYPE) p.setResult(Boolean.TRUE);
                        }
                    }); count++;
                }
                log("support flag hooks: " + name + " count=" + count);
            } catch (Throwable error) { log("support hook unavailable: " + name); }
        }
    }

    private static String supportedVersion(String packageName, Class<?> contextClass, Object context) {
        try {
            if (!packageName.equals(contextClass.getMethod("getPackageName").invoke(context))) return null;
            Object pm = contextClass.getMethod("getPackageManager").invoke(context);
            Class<?> pmClass = XposedHelpers.findClass("android.content.pm.PackageManager", null);
            Class<?> infoClass = XposedHelpers.findClass("android.content.pm.PackageInfo", null);
            Object info = pmClass.getMethod("getPackageInfo", String.class, Integer.TYPE)
                    .invoke(pm, packageName, 0);
            String versionName = (String) infoClass.getField("versionName").get(info);
            long versionCode = ((Number) infoClass.getMethod("getLongVersionCode").invoke(info)).longValue();
            if (SupportedVersions.contains(packageName, versionName, versionCode)) return versionName;
            log("unsupported " + packageName + " " + versionName + " (" + versionCode + ")");
        } catch (Throwable error) {
            log("package version check failed for " + packageName + ": " + error);
        }
        return null;
    }

    private static void installDiagnostics(final ClassLoader classLoader) {
        try {
            Class<?> builder = XposedHelpers.findClass("android.hardware.camera2.CaptureRequest$Builder", classLoader);
            Class<?> key = XposedHelpers.findClass("android.hardware.camera2.CaptureRequest$Key", classLoader);
            XposedBridge.hookMethod(builder.getDeclaredMethod("set", key, Object.class), new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    try {
                        if (!"com.oplus.externalFlashTime".equals(XposedHelpers.callMethod(p.args[0], "getName"))) return;
                        if (!(p.args[1] instanceof long[])) return;
                        Shot s = activeShot.get();
                        if (s != null) s.halNs = ((long[]) p.args[1]).clone();
                        log("HAL externalFlashTime write-attempt(ns)=" + Arrays.toString((long[]) p.args[1]) + "; HAL acceptance unverified");
                    } catch (Throwable ignored) {}
                }
            });
        } catch (Throwable error) { log("HAL diagnostic unavailable: " + error); }
        try {
            Class<?> callback = XposedHelpers.findClass("android.hardware.camera2.impl.CameraDeviceImpl$CameraDeviceCallbacks", classLoader);
            for (Method m : callback.getDeclaredMethods()) {
                if (!m.getName().equals("onCaptureStarted")) continue;
                Class<?>[] a = m.getParameterTypes();
                if (a.length < 2 || a[1] != Long.TYPE) continue;
                XposedBridge.hookMethod(m, new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam p) {
                        Shot s = lastShot;
                        if (s == null || s.headNs == 0) return;
                        long sensorNs = ((Number) p.args[1]).longValue();
                        long nowNs;
                        try { nowNs = ((Number) XposedHelpers.callStaticMethod(XposedHelpers.findClass("android.os.SystemClock", classLoader), "elapsedRealtimeNanos")).longValue(); }
                        catch (Throwable ignored) { return; }
                        if (nowNs - s.headNs > 15000000000L || s.sensorLogs.incrementAndGet() > 8) return;
                        log("unmatched sensor event; lastStageShot#" + s.id + " onCaptureStarted sensorTimestamp(ns)=" + sensorNs
                                + " BLE head(ns)=" + s.headNs + " expected HAL(ns)=" + Arrays.toString(expected(s))
                                + "; compare only with SENSOR_INFO_TIMESTAMP_SOURCE=REALTIME");
                    }
                });
            }
        } catch (Throwable error) { log("sensor timestamp diagnostic unavailable: " + error); }
    }

    static long[] expected(Shot s) {
        long[] a = new long[s.offsets.length];
        for (int i = 0; i < a.length; i++) a[i] = SyncPlan.absoluteNs(s.headNs, s.offsets[i]);
        return a;
    }
    private static void installBleHead(final ClassLoader classLoader) {
        try {
            Class<?> command=XposedHelpers.findClass("com.oplus.camera.feature.basic.bluetooth.command.outflashcmd.OutFlashPreAndMainCtrlCmd",classLoader);
            XposedBridge.hookMethod(command.getDeclaredMethod("setFlashAtTime",Long.TYPE),new XC_MethodHook(){
                @Override protected void beforeHookedMethod(MethodHookParam p){
                    Shot s=activeShot.get();
                    if(s!=null){s.headNs=((Number)p.args[0]).longValue();FullRawShot.head(s.fullRawPlan,s.headNs);LightPulse.head(s.pulse,s.headNs);s.commandSeen=true;
                        if(s.fullRawPlan!=null)LightPulse.deferMain(s.pulse,p.thisObject);
                        if(trace)log("shot#"+s.id+" BLE setFlashAtTime argument(ns)="+s.headNs+"; delivery unverified");}
                }
            });
            log("BLE waveform head tracking installed independently of trace");
        }catch(Throwable error){log("BLE waveform head unavailable: "+error);}
    }
    static int[] parseWave(String value) {
        String[] p = value.split(",");
        if (p.length != 5) throw new IllegalArgumentException("wave needs five values");
        int[] w = new int[5];
        for (int i = 0; i < 5; i++) w[i] = Integer.parseInt(p[i].trim());
        if (!SyncPlan.validWave(w)) throw new IllegalArgumentException("Invalid configured wave");
        return w;
    }
    static long[] parseOffsets(String value) {
        if (value == null || value.trim().isEmpty()) return null;
        String[] p = value.split(","); long[] a = new long[p.length];
        for (int i = 0; i < p.length; i++) a[i] = Long.parseLong(p[i].trim());
        if (!SyncPlan.validOffsets(a)) throw new IllegalArgumentException("offsets_ms out of range");
        return a;
    }
    static String prop(String name, String def) {
        return systemProp(P + name, def);
    }
    private static String systemProp(String name, String def) {
        try { return (String) XposedHelpers.callStaticMethod(XposedHelpers.findClass("android.os.SystemProperties", loader), "get", name, def); }
        catch (Throwable ignored) { return def; }
    }
    static int propInt(String name, int def) {
        try { return Integer.parseInt(prop(name, Integer.toString(def))); }
        catch (Throwable ignored) { return def; }
    }
    public static void log(String s) {
        XposedBridge.log("OCEOutFlash17: " + s);
        try { XposedHelpers.callStaticMethod(XposedHelpers.findClass("android.util.Log", loader), "i", "OCEOutFlash17", s); }
        catch (Throwable ignored) {}
    }
}
