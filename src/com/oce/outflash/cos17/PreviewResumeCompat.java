package com.oce.outflash.cos17;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/** Give full RAW completion one handler turn before the factory AE reset restarts preview streaming. */
final class PreviewResumeCompat {
    private static final Map<Object,Object> pending=new WeakHashMap<Object,Object>();
    static void install(ClassLoader loader){
        final int delay=Hook.propInt("preview_resume_ms",150);
        if(delay<=0)return;
        try{
            Class<?> device=XposedHelpers.findClass("com.oplus.ocs.camera.producer.device.Camera2Impl",loader);
            final Method reset=device.getDeclaredMethod("resetParamsForFlash",Boolean.TYPE);
            final Field tag=device.getDeclaredField("mTakePictureRequestTag"),handler=device.getDeclaredField("mTakePictureCallbackHandler");
            final Field session=device.getDeclaredField("mCaptureSession"),lock=device.getDeclaredField("mSessionLock"),preview=device.getDeclaredField("mbIsPreviewing");
            final Field waiting=device.getDeclaredField("mbWaitingAeAfConverge");
            for(Field f:new Field[]{tag,handler,session,lock,preview,waiting})f.setAccessible(true);
            XposedBridge.hookMethod(reset,new XC_MethodHook(){
                @Override protected void beforeHookedMethod(MethodHookParam p){
                    try{
                        final Object owner=p.thisObject,shotTag=tag.get(owner),currentSession=session.get(owner);
                        FullRawShot.Plan plan=FullRawShot.active();
                        if(!FullRawShot.matches(plan,shotTag,false))return;
                        // Only the sequence-completion reset is delayed, never an error/cancel cleanup.
                        boolean completion=false;
                        for(StackTraceElement e:Thread.currentThread().getStackTrace())
                            if(e.getClassName().endsWith("Camera2Impl$CaptureCallback")&&e.getMethodName().equals("onCaptureSequenceCompleted")){completion=true;break;}
                        if(!completion)return;
                        Object callbackHandler=handler.get(owner);
                        if(callbackHandler==null||currentSession==null)return;
                        synchronized(pending){if(pending.get(owner)==shotTag){p.setResult(null);return;}pending.put(owner,shotTag);}
                        final Object[] args=p.args.clone();
                        Runnable task=new Runnable(){public void run(){
                            try{
                                synchronized(lock.get(owner)){
                                    if(tag.get(owner)!=shotTag||session.get(owner)!=currentSession||!((AtomicBoolean)preview.get(owner)).get()
                                            ||waiting.getBoolean(owner)){
                                        Hook.log("full RAW preview resume cancelled: camera/session changed");return;
                                    }
                                    XposedBridge.invokeOriginalMethod(reset,owner,args);
                                    Hook.log("full RAW preview reset returned after delay; verify HAL result in camera log");
                                }
                            }catch(Throwable error){Hook.log("full RAW preview resume failed: "+error);}
                            finally{clear(owner,shotTag);}
                        }};
                        boolean posted=false;
                        try{
                            posted=Boolean.TRUE.equals(XposedHelpers.callMethod(callbackHandler,"postDelayed",task,Long.valueOf(Math.min(delay,500))));
                            if(posted){Hook.log("full RAW preview resume deferred(ms)="+Math.min(delay,500));p.setResult(null);}
                        }finally{if(!posted)clear(owner,shotTag);}
                    }catch(Throwable error){Hook.log("full RAW preview resume unavailable: "+error);}
                }
            });
            Hook.log("full RAW preview resume hook installed; delay(ms)="+Math.min(delay,500));
        }catch(Throwable error){Hook.log("full RAW preview resume hook unavailable: "+error);}
    }
    private static void clear(Object owner,Object shotTag){synchronized(pending){if(pending.get(owner)==shotTag)pending.remove(owner);}}
}
