package com.oce.outflash.cos17;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/** PKJ110 full sensor frames must not be copied from the binned external-flash RDI cache. */
public final class CaptureCompat {
    private static final String SDK = "com.oplus.ocs.camera.";
    private static final AtomicInteger logs = new AtomicInteger();
    private static final AtomicInteger errors = new AtomicInteger();
    static volatile boolean freshReady;
    private CaptureCompat() {}
    static final class Snapshot {
        final Object builder;
        final Object[] values;
        boolean changed;
        Snapshot(Object builder, Object[] values) { this.builder=builder; this.values=values; }
    }

    static void install(final ClassLoader loader) {
        FullRawShot.init(loader);
        final boolean freshFull = Hook.propInt("fullraw_fresh", 1) != 0;
        final boolean stripInternal = Hook.propInt("hal_flash_fix", 1) != 0;
        try {
            Class<?> proxy = XposedHelpers.findClass(SDK + "metadata.parameter.CaptureRequestBuilderProxy", loader);
            Class<?> builderClass = XposedHelpers.findClass("android.hardware.camera2.CaptureRequest$Builder", loader);
            final Class<?> tagClass = XposedHelpers.findClass(SDK + "common.util.CameraRequestTag", loader);
            Class<?> request = XposedHelpers.findClass("android.hardware.camera2.CaptureRequest", loader);
            Class<?> keyClass = XposedHelpers.findClass("android.hardware.camera2.CaptureRequest$Key", loader);
            final Field builderField = proxy.getDeclaredField("mBuilder"), requestField = builderClass.getDeclaredField("mRequest");
            builderField.setAccessible(true); requestField.setAccessible(true);
            final Method getTag = request.getDeclaredMethod("getTag"), getMode = tagClass.getDeclaredMethod("getRequestMode");
            requireTagField(tagClass, "mCaptureMode", String.class);
            requireTagField(tagClass, "mCameraType", String.class);
            requireTagField(tagClass, "mbBurstShot", Boolean.TYPE);
            requireTagField(tagClass, "mApsDecisionFeatureType", Integer.TYPE);
            requireTagField(tagClass, "mOutFlashConnected", Integer.TYPE);
            requireTagField(tagClass, "mOutFlashUIStatus", Integer.TYPE);
            requireTagField(tagClass, "mRequestSensorModeList", int[].class);
            final Method get = builderClass.getDeclaredMethod("get", keyClass), set = builderClass.getDeclaredMethod("set", keyClass,Object.class);
            Class<?> metadata = XposedHelpers.findClass(SDK + "producer.device.CameraMetadataKey",loader);
            Class<?> converter = XposedHelpers.findClass(SDK + "metadata.parameter.converter.BaseParameterConverter",loader);
            Class<?> requestKeys = XposedHelpers.findClass(SDK + "producer.device.CameraMetadataKey$Request",loader);
            final Object indexKey = requestKeys.getField("KEY_CAPTURE_REQUEST_IDX").get(null);
            // All are the SDK's existing key objects, so native vendor type metadata is retained.
            final Object[] keys = new Object[]{request.getField("FLASH_MODE").get(null),request.getField("CONTROL_AE_MODE").get(null),
                request.getField("CONTROL_ENABLE_ZSL").get(null),converter.getField("OUT_FLASH_CONNECTED").get(null),
                metadata.getField("KEY_OUTFLASH_FLASH_STATUS").get(null),metadata.getField("KEY_OUTFLASH_FLASH_TIMESTAMP").get(null),
                converter.getField("OUT_FLASH_UI_STATUS").get(null)};
            final ThreadLocal<ArrayDeque<Snapshot>> calls = new ThreadLocal<ArrayDeque<Snapshot>>();
            Method build=proxy.getDeclaredMethod("build");
            if (build.getReturnType()!=request || builderField.getType()!=builderClass || requestField.getType()!=request)
                throw new NoSuchMethodException("Camera Unit builder signature mismatch");
            XposedBridge.hookMethod(build,new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    ArrayDeque<Snapshot> stack=calls.get();
                    if(stack==null){stack=new ArrayDeque<Snapshot>();calls.set(stack);}
                    Snapshot snapshot=new Snapshot(null,null); stack.push(snapshot);
                    try {
                        Object builder=builderField.get(p.thisObject),tag=getTag.invoke(requestField.get(builder));
                        if(!tagClass.isInstance(tag))return;
                        boolean preview="PREVIEW".equals(String.valueOf(getMode.invoke(tag)));
                        FullRawShot.Plan plan=freshFull?FullRawShot.active():null;
                        if(!FullRawShot.matches(plan,tag,preview))plan=null;
                        if(!active(tag) && plan==null)return;
                        if(preview && plan==null)return;
                        if(!preview)LightPulse.bind(tag);
                        Object idx=get.invoke(builder,indexKey);
                        int frame=idx instanceof Number?((Number)idx).intValue():0;
                        int[] modes=(int[])value(tag,"mRequestSensorModeList");
                        boolean full=plan!=null;
                        if(!preview&&!FullRawShot.waitForMain(plan,frame)){
                            p.setThrowable(new IllegalStateException("External main flash scheduling failed or capture was cancelled"));return;
                        }
                        Object[] old=new Object[keys.length];
                        for(int i=0;i<keys.length;i++) old[i]=get.invoke(builder,keys[i]);
                        stack.pop(); snapshot=new Snapshot(builder,old); stack.push(snapshot);
                        snapshot.changed=true;
                        try {
                            if(stripInternal&&!preview){set.invoke(builder,keys[0],Integer.valueOf(0));if(Integer.valueOf(3).equals(old[1]))set.invoke(builder,keys[1],Integer.valueOf(1));}
                            if(full && freshFull){
                                if(!preview)set.invoke(builder,keys[2],Boolean.FALSE);
                                set.invoke(builder,keys[3],Integer.valueOf(0));
                                set.invoke(builder,keys[4],Integer.valueOf(0));
                                set.invoke(builder,keys[5],(Object)null);
                                set.invoke(builder,keys[6],Integer.valueOf(4));
                            }
                        } catch(Throwable failure){restore(snapshot,set,keys);snapshot.changed=false;throw failure;}
                        int n=logs.incrementAndGet();
                        if(n<=200) Hook.log("capture frame#"+n+" preview="+preview+" mode="+value(tag,"mCaptureMode")+" raw="+value(tag,"mRawValue")
                            +" idx="+frame+" feature="+value(tag,"mApsDecisionFeatureType")+" sensorModes="+Arrays.toString(modes)
                            +" freshFull="+(full&&freshFull)+" zsl="+get.invoke(builder,keys[2])+" halConnected="+get.invoke(builder,keys[3])
                            +" halStatus="+get.invoke(builder,keys[4])+" time="+Arrays.toString((long[])get.invoke(builder,keys[5]))
                            +" targets="+value(tag,"mAddTargetSurfaces"));
                    } catch(Throwable failure){error(failure);}
                }
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    ArrayDeque<Snapshot> stack=calls.get();
                    if(stack==null||stack.isEmpty())return;
                    Snapshot snapshot=stack.pop(); if(stack.isEmpty())calls.remove();
                    if(snapshot.changed){try{restore(snapshot,set,keys);}catch(Throwable failure){error(failure);}}
                }
            });
            freshReady=freshFull;
            Hook.log("full RAW transaction fix installed: fullraw_fresh="+freshFull+", all still/repeating requests coherent; saved resolution untouched");
        } catch(Throwable failure){Hook.log("full RAW frame fix unavailable: "+failure);}
    }
    private static void requireTagField(Class<?> tagClass, String name, Class<?> type)
            throws NoSuchFieldException {
        if (tagClass.getField(name).getType() != type) {
            throw new NoSuchFieldException("Camera Unit request tag field type mismatch: " + name);
        }
    }

    private static void restore(Snapshot s,Method set,Object[] keys) throws Exception {
        Exception failure=null;
        for(int i=0;i<keys.length;i++){try{set.invoke(s.builder,keys[i],s.values[i]);}catch(Exception e){failure=e;}}
        if(failure!=null)throw failure;
    }
    private static Object value(Object tag,String name)throws Exception{return tag.getClass().getField(name).get(tag);}
    private static boolean active(Object tag)throws Exception{
        String mode=(String)value(tag,"mCaptureMode");
        return ("photo_mode".equals(mode)||"professional_mode".equals(mode))
            && ((Number)value(tag,"mOutFlashConnected")).intValue()==1
            && (((Number)value(tag,"mOutFlashUIStatus")).intValue()==1||((Number)value(tag,"mOutFlashUIStatus")).intValue()==3)
            && !Boolean.TRUE.equals(value(tag,"mbBurstShot"));
    }
    private static boolean hasFullRaw(Object tag)throws Exception{
        if(fullMap(value(tag,"mAddTargetSurfaces")))return true;
        Object maps=value(tag,"mCaptureTargetSurfacesList");
        if(maps instanceof Object[])for(Object map:(Object[])maps)if(fullMap(map))return true;
        return false;
    }
    private static boolean fullMap(Object object){
        if(!(object instanceof Map))return false;
        for(Object key:((Map<?,?>)object).keySet()){
            if(key==null)continue;
            String usage=(String)XposedHelpers.callMethod(key,"getUsage");
            int format=((Number)XposedHelpers.callMethod(key,"getFormat")).intValue();
            if(CapturePolicy.fullRaw(usage,format))return true;
        }
        return false;
    }
    private static void error(Throwable failure){if(errors.incrementAndGet()<=8)Hook.log("full RAW frame fix failed: "+failure);}
}
