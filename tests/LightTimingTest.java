package com.oce.outflash.cos17;
import java.util.Arrays;
public final class LightTimingTest {
    public static void main(String[] args){
        int[] original={50,333,900,80,1500};int[] shorter=LightTiming.withDurations(original,1200,33,600);
        if(SyncPlan.mainStartMs(original)!=SyncPlan.mainStartMs(shorter))throw new AssertionError("main start moved");
        if(original[4]!=1500||shorter[4]!=600||shorter[0]!=50||shorter[3]!=80)throw new AssertionError("mutation/strength");
        if(!Arrays.equals(SyncPlan.fallback(shorter,-1),new long[]{1333}))throw new AssertionError("exposure target moved");
        long measuredScanEndNs=366143L*1000L;
        if(shorter[4]*1000000L-measuredScanEndNs<200000000L)throw new AssertionError("observed full RAW scan coverage margin");
        boolean rejected=false;try{LightTiming.withDurations(original,1200,33,0);}catch(IllegalArgumentException e){rejected=true;}
        if(!rejected)throw new AssertionError("zero pulse");
        long head=10000000000L;
        if(LightTiming.mainAtNs(head+1000000000L,head,shorter)!=head+1266000000L)throw new AssertionError("main overlaps preflash completion");
        if(LightTiming.mainAtNs(head+2000000000L,head,shorter)!=head+2200000000L)throw new AssertionError("late readiness not followed");
        for(int feature:new int[]{61,78}){
            int ready=LightTiming.readyOffsetMs(feature);
            if(ready-204<75||ready-175+101+34>600)throw new AssertionError("observed DOL cache outside main pulse");
        }
        if(LightTiming.readyOffsetMs(60)!=75||LightTiming.readyOffsetMs(77)!=75)throw new AssertionError("full RAW wait");
        if(LightTiming.preCompleteNs(head,shorter)!=head+1293000000L)throw new AssertionError("preflash completion guard");
        if(LightTiming.secondMainAtNs(head)!=head+34000000L)throw new AssertionError("second waveform main start");
        checkStrengths(false, new int[]{16, 32, 48, 64, 80});
        checkStrengths(true, new int[]{27, 53, 80});
        if (LightTiming.fallbackMainStrength(65, 4, false) != 65
                || LightTiming.fallbackMainStrength(80, -1, false) != 80
                || LightTiming.fallbackMainStrength(80, 5, false) != 80
                || LightTiming.fallbackMainStrength(80, 3, true) != 80
                || LightTiming.fallbackMainStrength(0, 0, false) != 0
                || LightTiming.fallbackMainStrength(1, 0, false) != 1) {
            throw new AssertionError("fallback flash level range or custom strength");
        }
        System.out.println("PASS flash strength, light duration, scheduling and cache coverage checks");
    }

    private static void checkStrengths(boolean front, int[] expected) {
        for (int level = 0; level < expected.length; ++level) {
            if (LightTiming.fallbackMainStrength(80, level, front) != expected[level]) {
                throw new AssertionError("unexpected strength at flash level " + level);
            }
        }
    }
}
