package com.oce.outflash.cos17;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.List;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/** Meter with the factory preflash, then schedule the main pulse when still requests are ready. */
final class LightPulse {
    static final class Pulse {
        final WeakReference<Object> owner;
        final String address,mode;
        final int[] wave;
        final AtomicBoolean closed=new AtomicBoolean();
        final AtomicBoolean readyLogged=new AtomicBoolean();
        volatile long head;
        volatile boolean dynamic;
        volatile long mainAtNs,readyAtNs,measuredMainNs,preCompleteHostNs;
        Pulse(Object owner,String address,String mode,int[] wave){this.owner=new WeakReference<Object>(owner);this.address=address;this.mode=mode;this.wave=wave.clone();}
    }
    private static volatile Pulse current;
    private static final Map<Object,Pulse> tags=new WeakHashMap<Object,Pulse>();
    private static CameraProfile profile;
    private static Class<?> helper;
    private static Method mainWave,preMainTime,preMainStrength;
    private static Field preTimeField,preStrengthField,lightingEnd;
    private static boolean dynamicReady;
    private static boolean closeEnabled;
    static Pulse arm(Object owner,int[] wave){
        try {
            Object device=XposedHelpers.getObjectField(owner,profile.lampDeviceField);
            String address=(String)XposedHelpers.getObjectField(device,"a");
            String app=(String)XposedHelpers.callMethod(owner,profile.cameraModeMethod);
            String mode="common".equals(app)?"photo_mode":"professional".equals(app)?"professional_mode":null;
            if(address==null||mode==null)return null;
            Pulse p=new Pulse(owner,address,mode,wave);current=p;return p;
        }catch(Throwable error){Hook.log("light pulse unavailable: "+error);return null;}
    }
    static void head(Pulse p,long head){if(p!=null&&p==current){p.head=head;p.measuredMainNs=0;}}
    static void deferMain(Pulse p,Object command){
        if(p==null||p!=current||!dynamicReady||!CaptureCompat.freshReady)return;
        Object oldTime=null,oldStrength=null;
        try{
            oldTime=preTimeField.get(command);oldStrength=preStrengthField.get(command);
            preMainStrength.invoke(command,Integer.valueOf(0));preMainTime.invoke(command,Integer.valueOf(0));
            p.dynamic=true;
            Hook.log("lamp stage5 preflash only; main deferred until still requests are ready");
        }catch(Throwable error){
            try{if(oldTime!=null)preTimeField.set(command,oldTime);if(oldStrength!=null)preStrengthField.set(command,oldStrength);}
            catch(Throwable rollback){Hook.log("lamp preflash rollback failed: "+rollback);}
            p.dynamic=false;Hook.log("dynamic main unavailable; original waveform retained: "+error);
        }
    }
    private static boolean valid(FullRawShot.Plan plan,Pulse p){
        if(p==null||p!=current||plan!=FullRawShot.active())return false;
        Object owner=p.owner.get();
        if(owner==null||!Boolean.TRUE.equals(XposedHelpers.callMethod(owner,profile.connectedMethod)))return false;
        int ui=((Number)XposedHelpers.callMethod(owner,profile.uiStatusMethod,
                XposedHelpers.callMethod(owner,profile.settingMethod))).intValue();
        return ui==1||ui==3;
    }
    static boolean waitForMain(FullRawShot.Plan plan){
        Pulse p=plan.pulse;
        try{
            if(!valid(plan,p)||!p.dynamic||p.head<=0)return false;
            // This lamp accepts command05 reliably only after the preceding waveform has completed.
            // Do not enqueue the new waveform while the original metering preflash is still active.
            for(;;){
                if(!valid(plan,p))return false;
                long preReady=LightTiming.preCompleteNs(p.head,p.wave);
                if(p.preCompleteHostNs>0)preReady=Math.max(preReady,SyncPlan.absoluteNs(p.preCompleteHostNs,15));
                long preDelay=preReady-FullRawShot.now();
                if(preDelay>1500000000L)throw new IllegalStateException("Still request precedes preflash metering");
                if(preDelay<=0)break;
                Thread.sleep((preDelay+999999L)/1000000L);
            }
            synchronized(p){
                if(!valid(plan,p))return false;
                if(p.mainAtNs==0){
                    Object owner=p.owner.get();
                    long now=FullRawShot.now(),head=SyncPlan.absoluteNs(now,200),at=LightTiming.secondMainAtNs(head);
                    long ready=SyncPlan.absoluteNs(at,LightTiming.readyOffsetMs(plan.feature));
                    Object device=XposedHelpers.getObjectField(owner,profile.lampDeviceField);
                    if(!p.address.equals(XposedHelpers.getObjectField(device,"a")))return false;
                    mainWave.invoke(XposedHelpers.callStaticMethod(helper,"d"),device,Integer.valueOf(1),Integer.valueOf(0),Integer.valueOf(33),
                        Integer.valueOf(p.wave[4]),Integer.valueOf(p.wave[3]),Long.valueOf(head));
                    p.mainAtNs=at;p.readyAtNs=ready;p.measuredMainNs=0;
                    try{lightingEnd.setLong(owner,SyncPlan.absoluteNs(at,p.wave[4]));}catch(Throwable error){Hook.log("dynamic lamp lighting guard unavailable: "+error);}
                    Hook.log("dynamic main queued: feature="+plan.feature+" readyHost(ns)="+now+" mainAt(ns)="+at
                        +" submitNotBefore(ns)="+ready+" mainMs="+p.wave[4]+" strength="+p.wave[3]+" command=05 mainWaveHead(ns)="+head);
                }
            }
            long delay=p.readyAtNs-FullRawShot.now();
            if(delay>0){
                if(plan.waited.compareAndSet(false,true))Hook.log("dynamic main first request wait(ms)="+(delay+999999L)/1000000L);
                // Preview runs on its own builder thread, so its DOL cache can fill while this still builder waits.
                while(delay>0){Thread.sleep((delay+999999L)/1000000L);delay=p.readyAtNs-FullRawShot.now();}
            }
            if(!valid(plan,p))return false;
            if(p.readyLogged.compareAndSet(false,true))Hook.log("dynamic main still builder ready: feature="+plan.feature+" host(ns)="+FullRawShot.now());
            return true;
        }catch(InterruptedException error){Thread.currentThread().interrupt();Hook.log("dynamic main wait interrupted");}
        catch(Throwable error){Hook.log("dynamic main scheduling failed: "+error);}
        return false;
    }
    static void bind(Object tag){
        Pulse p=current;
        try {
            if(p==null||p.head==0||FullRawShot.now()-p.head>10000000000L)return;
            String mode=(String)tag.getClass().getField("mCaptureMode").get(tag);
            String camera=(String)tag.getClass().getField("mCameraType").get(tag);
            if(p.mode.equals(mode)&&camera!=null&&camera.startsWith("rear_"))synchronized(tags){tags.put(tag,p);}
        }catch(Throwable ignored){}
    }
    static void install(ClassLoader loader,CameraProfile cameraProfile){
        profile=cameraProfile;
        closeEnabled=Hook.propInt("close_after_capture",1)!=0;
        try {
            helper=XposedHelpers.findClass(profile.lampQueueClass,loader);
            if(Hook.propInt("dynamic_main",1)!=0){
                try{
                    String prefix="com.oplus.camera.feature.basic.bluetooth.command.outflashcmd.";
                    Class<?> pre=XposedHelpers.findClass(prefix+"OutFlashPreAndMainCtrlCmd",loader);
                    Class<?> device=XposedHelpers.findClass(profile.lampDeviceClass,loader);
                    mainWave=helper.getDeclaredMethod("e",device,Integer.TYPE,Integer.TYPE,Integer.TYPE,Integer.TYPE,Integer.TYPE,Long.TYPE);
                    preMainTime=pre.getDeclaredMethod("setMainFlashTime",Integer.TYPE);preMainStrength=pre.getDeclaredMethod("setMainFlashStrength",Integer.TYPE);
                    preMainTime.setAccessible(true);preMainStrength.setAccessible(true);
                    preTimeField=pre.getDeclaredField("mMainFlashTime");preStrengthField=pre.getDeclaredField("mMainFlashStrength");
                    preTimeField.setAccessible(true);preStrengthField.setAccessible(true);
                    lightingEnd=XposedHelpers.findClass(profile.presenterClass,loader).getDeclaredField(profile.lightingEndField);
                    lightingEnd.setAccessible(true);
                    XposedBridge.hookMethod(pre.getDeclaredMethod("translateCommandToHex"),new XC_MethodHook(){
                        @Override protected void afterHookedMethod(MethodHookParam p){
                            try{
                                Pulse pulse=current;
                                if(pulse==null||!pulse.address.equals(XposedHelpers.callMethod(p.thisObject,"getAddress")))return;
                                Object result=p.getResult();if(!(result instanceof byte[]))return;
                                StringBuilder hex=new StringBuilder();for(byte b:(byte[])result)hex.append(String.format("%02X",b&255));
                                Hook.log("lamp command05 wire="+hex+" host(ns)="+FullRawShot.now());
                            }catch(Throwable error){Hook.log("lamp wire telemetry unavailable: "+error);}
                        }
                    });
                    dynamicReady=true;Hook.log("dynamic main scheduler installed: native timed command05 after preflash completion");
                }catch(Throwable error){Hook.log("dynamic main scheduler preflight failed; original waveform retained: "+error);}
            }
            Class<?> callback=XposedHelpers.findClass("com.oplus.ocs.camera.producer.device.Camera2Impl$CaptureCallback",loader);
            Class<?> session=XposedHelpers.findClass("android.hardware.camera2.CameraCaptureSession",loader);
            final Field requestTag=callback.getDeclaredField("mRequestTag");requestTag.setAccessible(true);
            XposedBridge.hookMethod(callback.getDeclaredMethod("onCaptureSequenceCompleted",session,Integer.TYPE,Long.TYPE),new XC_MethodHook(){
                @Override protected void afterHookedMethod(MethodHookParam p){
                    if(!closeEnabled)return;
                    try {close(requestTag.get(p.thisObject));}catch(Throwable error){Hook.log("light pulse close failed: "+error);}
                }
            });
            Hook.log("capture-end lamp close installed: factory BLE queue, close_after_capture="+closeEnabled);
            Class<?> request=XposedHelpers.findClass("android.hardware.camera2.CaptureRequest",loader);
            Class<?> result=XposedHelpers.findClass("android.hardware.camera2.CaptureResult",loader);
            Class<?> total=XposedHelpers.findClass("android.hardware.camera2.TotalCaptureResult",loader);
            Class<?> resultKey=XposedHelpers.findClass("android.hardware.camera2.CaptureResult$Key",loader);
            Class<?> requestKey=XposedHelpers.findClass("android.hardware.camera2.CaptureRequest$Key",loader);
            final Method get=result.getDeclaredMethod("get",resultKey),getTag=request.getDeclaredMethod("getTag");
            final Object sensor=result.getField("SENSOR_TIMESTAMP").get(null),exposure=result.getField("SENSOR_EXPOSURE_TIME").get(null);
            final Object iso=result.getField("SENSOR_SENSITIVITY").get(null);
            final Object skew=result.getField("SENSOR_ROLLING_SHUTTER_SKEW").get(null);
            final Object index=XposedHelpers.findClass("com.oplus.ocs.camera.producer.device.CameraMetadataKey$Request",loader).getField("KEY_CAPTURE_REQUEST_IDX").get(null);
            final Method requestGet=request.getDeclaredMethod("get",requestKey);
            XposedBridge.hookMethod(callback.getDeclaredMethod("onCaptureCompleted",session,request,total),new XC_MethodHook(){
                @Override protected void beforeHookedMethod(MethodHookParam p){
                    try {
                        Object tag=getTag.invoke(p.args[1]);Pulse pulse;synchronized(tags){pulse=tags.get(tag);}
                        if(pulse==null||pulse!=current)return;
                        Object timestamp=get.invoke(p.args[2],sensor);if(!(timestamp instanceof Number))return;
                        long main=pulse.measuredMainNs>0?pulse.measuredMainNs:pulse.dynamic?pulse.mainAtNs:SyncPlan.absoluteNs(pulse.head,SyncPlan.mainStartMs(pulse.wave));
                        Hook.log("flash exposure idx="+requestGet.invoke(p.args[1],index)+" timestamp(ns)="+timestamp
                            +" mainDeltaMs="+(((Number)timestamp).longValue()-main)/1000000.0
                            +" exposure(ns)="+get.invoke(p.args[2],exposure)+" rollingSkew(ns)="+get.invoke(p.args[2],skew)+" ISO="+get.invoke(p.args[2],iso));
                    }catch(Throwable error){Hook.log("flash exposure telemetry unavailable: "+error);}
                }
            });
            try{
                Class<?> implementation=XposedHelpers.findClass("android.hardware.camera2.impl.CameraCaptureSessionImpl",loader);
                Class<?> frameworkCallback=XposedHelpers.findClass("android.hardware.camera2.CameraCaptureSession$CaptureCallback",loader);
                Class<?> handler=XposedHelpers.findClass("android.os.Handler",loader);
                for(final String name:new String[]{"captureBurst","setRepeatingBurst"}){
                    XposedBridge.hookMethod(implementation.getDeclaredMethod(name,List.class,frameworkCallback,handler),new XC_MethodHook(){
                        @Override protected void beforeHookedMethod(MethodHookParam p){
                            try{
                                List<?> requests=(List<?>)p.args[0];if(requests==null||requests.isEmpty())return;
                                Object tag=getTag.invoke(requests.get(0));Pulse pulse;synchronized(tags){pulse=tags.get(tag);}
                                if(pulse==null||pulse!=current)return;
                                long now=FullRawShot.now();
                                Hook.log("flash "+name+" dispatch: host(ns)="+now+" frames="+requests.size()+" dynamic="+pulse.dynamic
                                    +" scheduledMain(ns)="+pulse.mainAtNs+" mainDeltaMs="+(now-pulse.mainAtNs)/1000000.0);
                            }catch(Throwable error){Hook.log("flash dispatch telemetry unavailable: "+error);}
                        }
                    });
                }
                Hook.log("flash request dispatch telemetry installed");
            }catch(Throwable error){Hook.log("flash request dispatch telemetry unavailable: "+error);}
        }catch(Throwable error){Hook.log("capture-end lamp close unavailable: "+error);}
        try {
            Class<?> repository=XposedHelpers.findClass(profile.lampRepositoryClass,loader);
            XposedBridge.hookMethod(repository.getDeclaredMethod("i",String.class,byte[].class),new XC_MethodHook(){
                @Override protected void beforeHookedMethod(MethodHookParam p){
                    byte[] bytes=(byte[])p.args[1];
                    if(bytes==null||bytes.length<29||(bytes[0]&255)==0x20)return;
                    int stage=bytes[20]&255;
                    if(stage<1||stage>4)return;
                    long timestamp=0;for(int i=21;i<29;i++)timestamp=(timestamp<<8)|(bytes[i]&255L);
                    Pulse pulse=current;
                    if(pulse==null||!pulse.address.equals(p.args[0]))return;
                    long target=pulse.dynamic?pulse.mainAtNs:SyncPlan.absoluteNs(pulse.head,SyncPlan.mainStartMs(pulse.wave));
                    if(stage==4&&pulse.dynamic&&pulse.mainAtNs==0&&timestamp>pulse.head
                        &&Math.abs(timestamp-SyncPlan.absoluteNs(pulse.head,SyncPlan.mainStartMs(pulse.wave)))<100000000L)pulse.preCompleteHostNs=FullRawShot.now();
                    if(stage==3&&target>0&&Math.abs(timestamp-target)<100000000L)pulse.measuredMainNs=timestamp;
                    Hook.log("lamp phase="+stage+" deviceTimestamp(ns)="+timestamp+" host(ns)="+FullRawShot.now()+" dynamic="+pulse.dynamic+" scheduledMain(ns)="+target);
                }
            });
            Hook.log("lamp physical-phase telemetry installed");
        }catch(Throwable error){Hook.log("lamp phase telemetry unavailable: "+error);}
    }
    private static void close(Object tag){
        Pulse pulse;synchronized(tags){pulse=tags.remove(tag);}
        if(pulse==null||pulse!=current||pulse.head<=0)return;
        long now=FullRawShot.now(),start=pulse.dynamic?pulse.mainAtNs:SyncPlan.absoluteNs(pulse.head,SyncPlan.mainStartMs(pulse.wave));
        long end=SyncPlan.absoluteNs(start,pulse.wave[4]);
        Object owner=pulse.owner.get();
        if(owner==null||now<start||now>end+1000000000L)return;
        if(!Boolean.TRUE.equals(XposedHelpers.callMethod(owner,profile.connectedMethod)))return;
        int ui=((Number)XposedHelpers.callMethod(owner,profile.uiStatusMethod,
                XposedHelpers.callMethod(owner,profile.settingMethod))).intValue();
        if((ui!=1&&ui!=3)||!pulse.closed.compareAndSet(false,true))return;
        Object queue=XposedHelpers.callStaticMethod(helper,"d");
        XposedHelpers.callMethod(queue,"a",pulse.address);
        Hook.log("lamp OFF queued at capture sequence end; elapsedFromMainMs="+(now-start)/1000000L);
    }
}
