package com.oce.outflash.cos17;
public final class FullRawPolicyTest {
    public static void main(String[] args){
        int[] modes={3,3,3,3,6};
        for(int i=0;i<=6;i++)if(FullRawPolicy.freshFrame(i,modes)!=(i==5))throw new AssertionError("frame "+i);
        if(FullRawPolicy.freshFrame(1,null)||FullRawPolicy.freshFrame(1,new int[0]))throw new AssertionError("missing mode");
        System.out.println("PASS 9 full RAW frame scope checks");
    }
}
