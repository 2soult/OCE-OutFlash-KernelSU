package com.oce.outflash.cos17;
import java.util.Arrays;
public final class SyncPlanTest {
    private static int checks;
    private static void check(boolean ok,String why) { checks++; if (!ok) throw new AssertionError(why); }
    public static void main(String[] args) {
        int[] w={50,333,900,80,1500};
        long[] r=SyncPlan.fallback(w,-1);
        check(Arrays.equals(r,new long[]{1333}), "Fallback exposure lies 100ms into main flash");
        long head=234567890123456L;
        long actual=SyncPlan.absoluteNs(head,r[0]);
        long start=SyncPlan.absoluteNs(head,1233), end=SyncPlan.absoluteNs(head,2733);
        check(actual>start && actual<end,"HAL and BLE have same epoch, exposure within main pulse");
        check(actual-head==1333000000L,"Exactly one conversion from ms to ns");
        check(!SyncPlan.validOffsets(new long[]{head}),"Absolute ns must never enter relative time array");
        check(SyncPlan.validOffsets(new long[]{0,20,50}),"Native multiframe schedule is valid");
        check(SyncPlan.validOffsets(new long[]{0}) && SyncPlan.allZero(new long[]{0}),"Zero offset is valid at waveform head");
        check(!SyncPlan.validWave(new int[]{50,333,900,80,0}),"Zero-duration main pulse invalid");
        check(!SyncPlan.validWave(new int[]{101,333,900,80,1500}),"Protocol strength range enforced");
        boolean rejected=false;
        try {SyncPlan.fallback(w,1500);} catch(IllegalArgumentException e){rejected=true;}
        check(rejected,"Exposure lead cannot reach or exceed pulse end");
        rejected=false;
        try {SyncPlan.fallback(new int[]{50,333,900,0,1500},-1);} catch(IllegalArgumentException e){rejected=true;}
        check(rejected,"No-light main pulse cannot supply fallback exposure plan");
        check(Arrays.equals(SyncPlan.fallback(new int[]{50,0,0,80,3},-1),new long[]{0}),"Short pulse arithmetic remains in bounds");
        System.out.println("PASS " + checks + " timing invariant checks; physical HAL/BLE validation still required.");
    }
}
