# island-redirect build pipeline.
# ASCII-only on purpose: Windows PowerShell 5.1 reads .ps1 as ANSI; keep Chinese in README.md.
# Produces a signed Xposed/Vector module APK: javac -> d8 -> aapt2 -> dex-insert -> apksigner.
param(
    [string]$BuildTools = 'D:\dev\android-sdk\build-tools\37.0.0',
    [string]$AndroidJar = 'D:\dev\android-sdk\platforms\android-34\android.jar',
    [string]$JdkBin     = 'C:\Program Files\Java\jdk-21.0.11\bin',
    [string]$ApkName    = 'islandredirect.apk'
)
$ErrorActionPreference = 'Stop'
$root = $PSScriptRoot
if (-not $root) { $root = Split-Path -Parent $MyInvocation.MyCommand.Path }

$bin      = Join-Path $root 'bin'
$stubsbin = Join-Path $root 'stubsbin'
$dexout   = Join-Path $root 'dexout'
Remove-Item $bin, $stubsbin, $dexout -Recurse -Force -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force -Path $bin, $stubsbin, $dexout | Out-Null

$javac = Join-Path $JdkBin 'javac.exe'

# 1) compile-only Xposed stubs (never shipped; runtime classes come from Vector legacy bridge)
$stubs = Get-ChildItem -Recurse (Join-Path $root 'stubs') -Filter *.java | ForEach-Object { $_.FullName }
& $javac -d $stubsbin $stubs
if ($LASTEXITCODE -ne 0) { throw 'stubs javac failed' }

# 2) compile module sources against stubs + android.jar
$src = Get-ChildItem -Recurse (Join-Path $root 'src') -Filter *.java | ForEach-Object { $_.FullName }
& $javac --release 11 -cp "$stubsbin;$AndroidJar" -d $bin $src
if ($LASTEXITCODE -ne 0) { throw 'src javac failed' }

# 3) dex
$classes = Get-ChildItem -Recurse $bin -Filter *.class | ForEach-Object { $_.FullName }
& (Join-Path $BuildTools 'd8.bat') --release --min-api 26 --output $dexout $classes
if ($LASTEXITCODE -ne 0) { throw 'd8 failed' }

# 4) resource/manifest link.
# NOTE: aapt2 is native C++ and chokes on non-ASCII (Chinese) paths; stage inputs/outputs
# in an ASCII temp dir, then copy the final APK back into the (Chinese) project dir.
$stage = Join-Path $env:TEMP 'islandredirect-aapt2'
Remove-Item $stage -Recurse -Force -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force -Path (Join-Path $stage 'assets') | Out-Null
Copy-Item (Join-Path $root 'AndroidManifest.xml') (Join-Path $stage 'AndroidManifest.xml')
Copy-Item (Join-Path $root 'assets\*') (Join-Path $stage 'assets') -Recurse
$base = Join-Path $stage 'base.apk'
& (Join-Path $BuildTools 'aapt2.exe') link -o $base -I $AndroidJar --manifest (Join-Path $stage 'AndroidManifest.xml') -A (Join-Path $stage 'assets')
if ($LASTEXITCODE -ne 0) { throw 'aapt2 link failed' }

# 5) inject classes.dex (forward-slash entry via ZipArchive; Compress-Archive writes backslashes and breaks Android)
Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip = [IO.Compression.ZipFile]::Open($base, [IO.Compression.ZipArchiveMode]::Update)
$entry = $zip.CreateEntry('classes.dex')
$s = $entry.Open(); $f = [IO.File]::OpenRead((Join-Path $dexout 'classes.dex')); $f.CopyTo($s); $f.Close(); $s.Close()
$zip.Dispose()

# 6) sign with the debug keystore shipped in-repo (sign in ASCII staging, then copy back)
$signed = Join-Path $stage 'signed.apk'
Remove-Item $signed -Force -ErrorAction SilentlyContinue
& (Join-Path $BuildTools 'apksigner.bat') sign --ks (Join-Path $root 'debug.keystore') --ks-pass pass:android --key-pass pass:android --ks-key-alias androiddebugkey --out $signed $base
if ($LASTEXITCODE -ne 0) { throw 'apksigner failed' }
$out = Join-Path $root $ApkName
Remove-Item $out -Force -ErrorAction SilentlyContinue
Copy-Item $signed $out

Write-Output ("BUILD OK -> " + $out + " (" + (Get-Item $out).Length + " bytes)")
