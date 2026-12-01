# Analysis inputs

- Camera 6.070.228 SHA256 0f46fe79a899c9ee2f0db5e64e706b02dae6468a70b0cd9e1ed23d311c92a1f9
- Camera 7.006.123 SHA256 19668faeef936e6f8f8593310051292c3a37cfe1a4e1b598a2d471d31a7491b7
- Camera 7.006.352 SHA256 e8be6d3fb97afb85f03586135ae042786ede0851492a24a9d0b60ae8af6b002f
- OCE-OutFlashSync v1.5 SHA256 21f20e979f2397072eef4bf63d6597658206089d9c19cd569fa79301936b1281
- OPlusCameraEnhance 0.3.11 SHA256 6c6d0c4e3485390f5612c4c2269fb7b4d9d733a87663c4deee8cde834de1de41
- Device Space 17.25.10 SHA256 d9cb014fc6ee52f947fa35f327e807c89cac77e299e36205813e4f25b9d9c68a
- Device Space 17.25.20 SHA256 d7483c291c347bf1a9632faad59f8ddbbe31bfd6d0b86c1dc6e18887a6b87251

In Camera 7.006.352, presenter `flash.t1.H1` reads the same capture event and
fields from `db.f`. Connection is checked through `L4()` and UI status through
`z5(e3())`. The command 05 dispatch is `gd.c.e(gd.e,int,int,int,int,int,long)`
and retains `OutFlashPreAndMainCtrlCmd.setFlashAtTime(long)`. The Device Space
17.25.20 capability check and its five direct call sites match 17.25.10.

User-supplied reference pages were read through the browser:

- https://www.coolapk.com/feed/74871842
- https://github.com/daxiaamu/OPlusCameraEnhance/releases
- https://github.com/daxiaamu/OPlusCameraEnhance/tree/v0.3.11

The reference source archive was not downloaded. Feature behavior was examined
using the supplied reference APK and the readable repository documentation.
The reference post reports successful synchronization on X8 Ultra; that claim
does not constitute testing of this newly written adaptation.

Confirmed mappings, not redistributed proprietary sources:

- Camera data bb.g, factory v6(CameraPreviewCallback$CameraPreviewResult,boolean), fields U0:int / V0:int[] / W0:long[].
- Presenter com.oplus.camera.feature.basic.flash.x1.C1(EventMessageCaptureRequestStage), stage w=5, decision x, connection K4(), UI A5(b3()).
- Native BLE head H=elapsedRealtimeNanos()+200000000; native h1 transformation externalFlashTime[i]=H+W0[i]*1000000.
- UI CameraMenuContainerExpandTopSingle G/F, l0/m0/k0, field P.
- Reconnect f9.d0.d(int,Activity,String,boolean) + td.p.d(String,String), type argument 2.
- Device Space com.heytap.mydevices.common.utils.APPFeatureUtils.y(Context):boolean static.

On 2026-11-15, Find X8 Ultra running the target versions was tested through ADB.
test12 produced 15 saved photographs in one camera process. The last eight
photographs all reported an actual 600 ms main segment through lamp phase3/4.
Four full-size 8192x6144 RAW inputs were confirmed for master JPG MAX at 1x.
The final release uses the same capture implementation and makes the tested
600 ms property override the compiled default. See README.md and VALIDATION.md.

The dynamic main pulse uses the factory fd.b.e(fd.c,int,int,int,int,int,long)
command05 queue after the original metering waveform completes. The standalone
command04 was rejected after its observed behavior on this lamp differed from
its apparent API parameters; it is not used by the final implementation.
