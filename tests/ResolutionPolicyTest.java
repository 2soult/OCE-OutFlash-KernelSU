package com.oce.outflash.cos17;
public final class ResolutionPolicyTest {
    private static int checks;
    private static void same(Object expected,Object actual) {
        checks++; if (expected != actual && (expected == null || !expected.equals(actual))) throw new AssertionError("check " + checks);
    }
    public static void main(String[] args) {
        String priority="com.oplus.capture.resolution.format", qbc="com.oplus.full.bining.qbc.enable";
        String saved="high";
        same("standard",ResolutionPolicy.effective(priority,saved,true));
        same("high",ResolutionPolicy.effective(priority,saved,false));
        same("high",saved);
        same(Boolean.FALSE,ResolutionPolicy.effective(qbc,Boolean.TRUE,true));
        same(Boolean.TRUE,ResolutionPolicy.effective(qbc,Boolean.TRUE,false));
        same(Boolean.FALSE,ResolutionPolicy.effective(qbc,Boolean.FALSE,true));
        same(null,ResolutionPolicy.effective(qbc,null,true));
        same("standard",ResolutionPolicy.effective(priority,"standard",true));
        same("unknown",ResolutionPolicy.effective(priority,"unknown",true));
        same(Boolean.TRUE,ResolutionPolicy.effective("unrelated",Boolean.TRUE,true));
        same(Integer.valueOf(1),ResolutionPolicy.effective(qbc,Integer.valueOf(1),true));
        same("standard",ResolutionPolicy.effective(priority,ResolutionPolicy.effective(priority,saved,true),true));
        System.out.println("PASS " + checks + " resolution transition checks");
    }
}
