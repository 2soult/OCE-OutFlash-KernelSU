package com.oce.outflash.cos17;
public final class FlashFramePolicyTest {
    public static void main(String[] args){
        for(int feature:new int[]{56,60,61,73,75,77,78,88,93,94,97})
            if(!FlashFramePolicy.freshFeature(feature))throw new AssertionError("missing branch "+feature);
        for(int feature:new int[]{-1,0,1,3,55,57,63,79,100})
            if(FlashFramePolicy.freshFeature(feature))throw new AssertionError("unexpected branch "+feature);
        System.out.println("PASS 20 fresh flash branch scope checks");
    }
}
