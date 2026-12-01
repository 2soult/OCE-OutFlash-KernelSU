package com.oce.outflash.cos17;
final class FullRawPolicy {
    static boolean freshFrame(int index,int[] modes){
        return modes!=null && index>=1 && index<=modes.length && modes[index-1]==6;
    }
}
