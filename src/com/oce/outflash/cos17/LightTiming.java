package com.oce.outflash.cos17;

final class LightTiming {
    static int fallbackMainStrength(int strongest, int level, boolean front) {
        int levels = front ? 3 : 5;
        if (strongest == 0 || level < 0 || level >= levels) return strongest;
        return Math.max(1, Math.round((float) strongest * (level + 1) / levels));
    }

    static long mainAtNs(long now,long head,int[] wave){
        return Math.max(SyncPlan.absoluteNs(now,200),SyncPlan.absoluteNs(head,SyncPlan.mainStartMs(wave)+33));
    }
    static long preCompleteNs(long head,int[] wave){return SyncPlan.absoluteNs(head,SyncPlan.mainStartMs(wave)+60);}
    static long secondMainAtNs(long head){return SyncPlan.absoluteNs(head,34);}
    static int readyOffsetMs(int feature){return feature==61||feature==78?300:75;}
    static int[] withDurations(int[] wave,int pre,int gap,int main){
        int[] result=wave.clone();result[1]=pre;result[2]=gap;result[4]=main;
        if(!SyncPlan.validWave(result))throw new IllegalArgumentException("Invalid flash durations");
        return result;
    }
}
