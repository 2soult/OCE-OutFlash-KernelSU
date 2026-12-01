package com.oce.outflash.cos17;
final class ResolutionPolicy {
    static Object effective(String key, Object value, boolean armed) {
        if (!armed) return value;
        if ("com.oplus.capture.resolution.format".equals(key) && "high".equals(value)) return "standard";
        if ("com.oplus.full.bining.qbc.enable".equals(key) && Boolean.TRUE.equals(value)) return Boolean.FALSE;
        return value;
    }
}
