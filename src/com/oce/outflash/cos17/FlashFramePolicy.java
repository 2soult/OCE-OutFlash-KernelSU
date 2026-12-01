package com.oce.outflash.cos17;

/** Known full RAW and binned 2x branches that must expose during the scheduled main pulse. */
final class FlashFramePolicy {
    static boolean freshFeature(int feature){
        return feature==56||feature==60||feature==61||feature==73||feature==75||feature==77
            ||feature==78||feature==88||feature==93||feature==94||feature==97;
    }
}
