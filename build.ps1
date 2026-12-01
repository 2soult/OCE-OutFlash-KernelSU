param(
    [string]$ToolsRoot = "$env:LOCALAPPDATA\Programs\ApkTools",
    [string]$OutputDirectory = "",
    [string]$SigningKeystore = ""
)
$ErrorActionPreference = 'Stop'
$projectRoot = $PSScriptRoot
$taskBuild = Join-Path $projectRoot 'build'
$kernelRoot = Join-Path $projectRoot 'kernelsu'
if (!$OutputDirectory) { $OutputDirectory = Join-Path $taskBuild 'dist' }
$javaBin = Join-Path $ToolsRoot 'jdk-17\bin'
$sdkTools = Join-Path $ToolsRoot 'android-sdk\build-tools\37.0.0'
$apktoolJar = Join-Path $ToolsRoot 'apktool\apktool_3.0.3.jar'
if ([string]::IsNullOrEmpty($env:OCE_SIGNING_PASSWORD)) {
    throw 'Set OCE_SIGNING_PASSWORD for the signing keystore before building.'
}
function Run-Checked([string]$Executable, [string[]]$Arguments) {
    & $Executable @Arguments
    if ($LASTEXITCODE -ne 0) { throw "$Executable failed: $LASTEXITCODE" }
}
foreach ($item in @('stubs','classes','tests','dex','skeleton','generated','dist')) {
    $path = Join-Path $taskBuild $item
    New-Item -ItemType Directory -Force -Path $path | Out-Null
}
New-Item -ItemType Directory -Force -Path $OutputDirectory | Out-Null
$stubSources = @((Get-ChildItem -LiteralPath (Join-Path $projectRoot 'stubs') -Filter '*.java' -Recurse).FullName)
$sources = @((Get-ChildItem -LiteralPath (Join-Path $projectRoot 'src') -Filter '*.java' -Recurse).FullName)
$versions = @(Get-Content -LiteralPath (Join-Path $kernelRoot 'supported-versions.txt') | ForEach-Object {
    if ($_ -notmatch '^(camera|devices)\|([a-z0-9.]+)\|([0-9.]+)\|([0-9]+)$') {
        throw "Invalid supported-versions entry: $_"
    }
    '        if ("{0}".equals(packageName) && "{1}".equals(versionName) && versionCode == {2}L) return true;' -f $Matches[2],$Matches[3],$Matches[4]
})
$versionSource = Join-Path $taskBuild 'generated\SupportedVersions.java'
@(
    'package com.oce.outflash.cos17;'
    'final class SupportedVersions {'
    '    private SupportedVersions() {}'
    '    static boolean contains(String packageName, String versionName, long versionCode) {'
    $versions
    '        return false;'
    '    }'
    '}'
) | Set-Content -LiteralPath $versionSource -Encoding Ascii
$sources += $versionSource
Run-Checked (Join-Path $javaBin 'javac.exe') (@('--release','8','-encoding','UTF-8','-d',(Join-Path $taskBuild 'stubs')) + $stubSources)
Run-Checked (Join-Path $javaBin 'jar.exe') @('cf',(Join-Path $taskBuild 'stubs.jar'),'-C',(Join-Path $taskBuild 'stubs'),'.')
Run-Checked (Join-Path $javaBin 'javac.exe') (@('--release','8','-encoding','UTF-8','-cp',(Join-Path $taskBuild 'stubs.jar'),'-d',(Join-Path $taskBuild 'classes')) + $sources)
$testSources = @((Get-ChildItem -LiteralPath (Join-Path $projectRoot 'tests') -Filter '*.java').FullName)
Run-Checked (Join-Path $javaBin 'javac.exe') (@('--release','8','-encoding','UTF-8','-cp',(Join-Path $taskBuild 'classes'),'-d',(Join-Path $taskBuild 'tests')) + $testSources)
Run-Checked (Join-Path $javaBin 'java.exe') @('-cp',((Join-Path $taskBuild 'classes') + ';' + (Join-Path $taskBuild 'tests')),'com.oce.outflash.cos17.SyncPlanTest')
Run-Checked (Join-Path $javaBin 'java.exe') @('-cp',((Join-Path $taskBuild 'classes') + ';' + (Join-Path $taskBuild 'tests')),'com.oce.outflash.cos17.CapturePolicyTest')
Run-Checked (Join-Path $javaBin 'java.exe') @('-cp',((Join-Path $taskBuild 'classes') + ';' + (Join-Path $taskBuild 'tests')),'com.oce.outflash.cos17.ResolutionPolicyTest')
Run-Checked (Join-Path $javaBin 'java.exe') @('-cp',((Join-Path $taskBuild 'classes') + ';' + (Join-Path $taskBuild 'tests')),'com.oce.outflash.cos17.FullRawPolicyTest')
Run-Checked (Join-Path $javaBin 'java.exe') @('-cp',((Join-Path $taskBuild 'classes') + ';' + (Join-Path $taskBuild 'tests')),'com.oce.outflash.cos17.LightTimingTest')
Run-Checked (Join-Path $javaBin 'java.exe') @('-cp',((Join-Path $taskBuild 'classes') + ';' + (Join-Path $taskBuild 'tests')),'com.oce.outflash.cos17.FlashFramePolicyTest')
Run-Checked (Join-Path $javaBin 'java.exe') @('-cp',((Join-Path $taskBuild 'classes') + ';' + (Join-Path $taskBuild 'tests')),'com.oce.outflash.cos17.SupportedVersionsTest')
Run-Checked (Join-Path $javaBin 'jar.exe') @('cf',(Join-Path $taskBuild 'module.jar'),'-C',(Join-Path $taskBuild 'classes'),'.')
Run-Checked (Join-Path $javaBin 'java.exe') @('-cp',(Join-Path $sdkTools 'lib\d8.jar'),'com.android.tools.r8.D8','--min-api','35','--classpath',(Join-Path $taskBuild 'stubs.jar'),'--output',(Join-Path $taskBuild 'dex'),(Join-Path $taskBuild 'module.jar'))
$skeleton = Join-Path $taskBuild 'skeleton'
Copy-Item -LiteralPath (Join-Path $projectRoot 'AndroidManifest.xml'),(Join-Path $projectRoot 'apktool.yml') -Destination $skeleton -Force
Copy-Item -LiteralPath (Join-Path $projectRoot 'res'),(Join-Path $projectRoot 'assets') -Destination $skeleton -Recurse -Force
Run-Checked (Join-Path $javaBin 'java.exe') @('-jar',$apktoolJar,'b',$skeleton,'-o',(Join-Path $taskBuild 'resource.apk'))
Add-Type -AssemblyName System.IO.Compression.FileSystem
$unsigned = Join-Path $taskBuild 'unsigned.apk'
Copy-Item -LiteralPath (Join-Path $taskBuild 'resource.apk') -Destination $unsigned -Force
$zip = [System.IO.Compression.ZipFile]::Open($unsigned, [System.IO.Compression.ZipArchiveMode]::Update)
try {
    $oldDex = $zip.GetEntry('classes.dex')
    if ($oldDex) { $oldDex.Delete() }
    [System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip,(Join-Path $taskBuild 'dex\classes.dex'),'classes.dex',[System.IO.Compression.CompressionLevel]::Optimal) | Out-Null
} finally { $zip.Dispose() }
Run-Checked (Join-Path $sdkTools 'zipalign.exe') @('-f','4',$unsigned,(Join-Path $taskBuild 'aligned.apk'))
if ($SigningKeystore) {
    $keyStore = (Resolve-Path -LiteralPath $SigningKeystore -ErrorAction Stop).Path
} else {
    $keyStore = Join-Path $taskBuild 'local-test.keystore'
    if (!(Test-Path -LiteralPath $keyStore)) {
        Run-Checked (Join-Path $javaBin 'keytool.exe') @('-genkeypair','-keystore',$keyStore,'-storepass:env','OCE_SIGNING_PASSWORD','-keypass:env','OCE_SIGNING_PASSWORD','-alias','oce17','-keyalg','RSA','-keysize','3072','-validity','3650','-dname','CN=OCE ColorOS17 Local Test','-noprompt')
    }
}
$apk = Join-Path $taskBuild 'oce-outflash.apk'
Run-Checked (Join-Path $javaBin 'java.exe') @('-jar',(Join-Path $sdkTools 'lib\apksigner.jar'),'sign','--v4-signing-enabled','false','--ks',$keyStore,'--ks-key-alias','oce17','--ks-pass','env:OCE_SIGNING_PASSWORD','--key-pass','env:OCE_SIGNING_PASSWORD','--out',$apk,(Join-Path $taskBuild 'aligned.apk'))
Run-Checked (Join-Path $javaBin 'java.exe') @('-jar',(Join-Path $sdkTools 'lib\apksigner.jar'),'verify','--verbose','--print-certs',$apk)
Run-Checked (Join-Path $sdkTools 'zipalign.exe') @('-c','4',$apk)
Write-Output "Built $apk"
$moduleVersion = ((Get-Content -LiteralPath (Join-Path $kernelRoot 'module.prop') |
    Where-Object { $_ -match '^version=[0-9]+\.[0-9]+\.[0-9]+$' }) -replace '^version=', '')
if (!$moduleVersion) { throw 'Missing module version in module.prop' }
$moduleName = "OCE-OutFlash-KernelSU-$moduleVersion.zip"
$moduleZip = [IO.Path]::GetFullPath((Join-Path $OutputDirectory $moduleName))
$stream = [IO.File]::Create($moduleZip)
try {
    $archive = [IO.Compression.ZipArchive]::new($stream, [IO.Compression.ZipArchiveMode]::Create)
    try {
        foreach ($file in Get-ChildItem -LiteralPath $kernelRoot -File -Recurse | Sort-Object FullName) {
            $name = $file.FullName.Substring($kernelRoot.Length + 1).Replace('\', '/')
            $entry = [IO.Compression.ZipFileExtensions]::CreateEntryFromFile($archive, $file.FullName, $name)
            if ($file.Extension -eq '.sh') { $entry.ExternalAttributes = (33261 -shl 16) }
        }
        [IO.Compression.ZipFileExtensions]::CreateEntryFromFile($archive, $apk, 'oce-outflash.apk') | Out-Null
        [IO.Compression.ZipFileExtensions]::CreateEntryFromFile($archive, (Join-Path $projectRoot 'COPYING'), 'COPYING') | Out-Null
        [IO.Compression.ZipFileExtensions]::CreateEntryFromFile($archive, (Join-Path $projectRoot 'NOTICE'), 'NOTICE') | Out-Null
        [IO.Compression.ZipFileExtensions]::CreateEntryFromFile($archive, (Join-Path $projectRoot 'README.md'), 'README.md') | Out-Null
    } finally { $archive.Dispose() }
} finally { $stream.Dispose() }
Write-Output "Built $moduleZip"
