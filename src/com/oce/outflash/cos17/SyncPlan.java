package com.oce.outflash.cos17;

/** Camera 7.006.123 W0 stores milliseconds relative to the BLE waveform head. */
public final class SyncPlan {
    private SyncPlan() {}
    public static boolean validWave(int[] w) {
        return w != null && w.length >= 5 && w[0] >= 0 && w[0] <= 100
                && w[3] >= 0 && w[3] <= 100 && w[1] >= 0 && w[1] <= 65535
                && w[2] >= 0 && w[2] <= 65535 && w[4] > 0 && w[4] <= 65535;
    }
    public static boolean validOffsets(long[] offsets) {
        if (offsets == null || offsets.length == 0 || offsets.length > 64) return false;
        for (long offset : offsets) if (offset < -200 || offset > 600000) return false;
        return true;
    }
    public static boolean allZero(long[] offsets) {
        if (offsets == null || offsets.length == 0) return true;
        for (long offset : offsets) if (offset != 0) return false;
        return true;
    }
    public static long mainStartMs(int[] w) { return (long) w[1] + w[2]; }
    public static long[] fallback(int[] wave, int leadMs) {
        if (!validWave(wave) || wave[3] <= 0) throw new IllegalArgumentException("No active main flash pulse");
        long lead = leadMs < 0 ? Math.min(100L, wave[4] / 4L) : leadMs;
        if (lead < 0 || lead >= wave[4]) throw new IllegalArgumentException("Lead outside main pulse");
        return new long[] { mainStartMs(wave) + lead };
    }
    public static long absoluteNs(long headNs, long relativeMs) {
        return Math.addExact(headNs, Math.multiplyExact(relativeMs, 1000000L));
    }
}
