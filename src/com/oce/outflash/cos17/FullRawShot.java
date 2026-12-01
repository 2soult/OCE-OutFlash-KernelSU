package com.oce.outflash.cos17;

import java.lang.ref.WeakReference;
import java.util.concurrent.atomic.AtomicBoolean;
import de.robv.android.xposed.XposedHelpers;

/** One full RAW transaction shares native RDI selection state with its repeating requests. */
final class FullRawShot {
    static final class Plan {
        final long expiresNs;
        final long exposureOffsetMs;
        final WeakReference<Object> owner;
        final String mode;
        final int feature;
        final AtomicBoolean waited = new AtomicBoolean();
        volatile long headNs;
        LightPulse.Pulse pulse;
        Plan(Object owner,String mode,int feature,long expiresNs,long offsetMs){
            this.owner=new WeakReference<Object>(owner);this.mode=mode;this.feature=feature;
            this.expiresNs=expiresNs;this.exposureOffsetMs=offsetMs;
        }
    }
    private static volatile Plan current;
    private static Class<?> clock;
    static void init(ClassLoader loader){clock=XposedHelpers.findClass("android.os.SystemClock",loader);}
    static long now(){return ((Number)XposedHelpers.callStaticMethod(clock,"elapsedRealtimeNanos")).longValue();}
    static Plan arm(Object owner,Object decision,long[] offsets,CameraProfile profile){
        finish(owner);
        try {
            int feature=((Number)decision.getClass().getField("q").get(decision)).intValue();
            int format=((Number)decision.getClass().getField("c").get(decision)).intValue();
            String appMode=(String)XposedHelpers.callMethod(owner,profile.cameraModeMethod);
            String mode="common".equals(appMode)?"photo_mode":"professional".equals(appMode)?"professional_mode":null;
            if(mode==null||!FlashFramePolicy.freshFeature(feature)||(format!=32&&format!=37))return null;
            long offset=offsets!=null&&offsets.length>0?offsets[0]:0;
            Plan plan=new Plan(owner,mode,feature,now()+12000000000L,offset);
            current=plan;
            Hook.log("full RAW transaction armed: mode="+mode+", feature="+feature+", exposureOffsetMs="+offset);
            return plan;
        } catch(Throwable error){Hook.log("full RAW transaction unavailable: "+error);return null;}
    }
    static void head(Plan plan,long value){if(plan!=null&&plan==active())plan.headNs=value;}
    static Plan active(){Plan p=current;return p!=null&&now()<p.expiresNs?p:null;}
    static void finish(Object owner){Plan p=current;if(p!=null&&p.owner.get()==owner){Hook.log("full RAW transaction ended");current=null;}}
    static boolean matches(Plan p,Object tag,boolean preview){
        if(p==null)return false;
        try {
            String mode=(String)tag.getClass().getField("mCaptureMode").get(tag);
            String camera=(String)tag.getClass().getField("mCameraType").get(tag);
            boolean burst=Boolean.TRUE.equals(tag.getClass().getField("mbBurstShot").get(tag));
            int feature=((Number)tag.getClass().getField("mApsDecisionFeatureType").get(tag)).intValue();
            return p.mode.equals(mode)&&camera!=null&&camera.startsWith("rear_")&&!burst&&(preview||feature==p.feature);
        }catch(Throwable ignored){return false;}
    }
    static boolean waitForMain(Plan p,int idx){
        if(p!=null&&p.pulse!=null&&p.pulse.dynamic)return LightPulse.waitForMain(p);
        if(p==null||idx!=1||p.headNs<=0||!p.waited.compareAndSet(false,true))return true;
        long delay=SyncPlan.absoluteNs(p.headNs,p.exposureOffsetMs)-now();
        if(delay<=0)return true;
        // Single bounded wait before the first request; native cached-RDI timing is disabled for this transaction.
        long ms=Math.min(500L,(delay+999999L)/1000000L);
        Hook.log("full RAW transaction first request wait(ms)="+ms);
        try{Thread.sleep(ms);}catch(InterruptedException e){Thread.currentThread().interrupt();}
        long remaining=SyncPlan.absoluteNs(p.headNs,p.exposureOffsetMs)-now();
        if(remaining>1000000L)Hook.log("full RAW bounded wait remaining(ms)="+remaining/1000000L);
        return true;
    }
}
