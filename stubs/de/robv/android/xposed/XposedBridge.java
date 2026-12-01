package de.robv.android.xposed;
import java.lang.reflect.Member;
public final class XposedBridge {
    public static XC_MethodHook.Unhook hookMethod(Member method, XC_MethodHook callback) { return null; }
    public static Object invokeOriginalMethod(Member method,Object owner,Object[] args) throws Throwable { return null; }
    public static void log(String text) {}
}
