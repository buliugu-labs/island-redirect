# island-redirect quick deploy: install APK + enable module + lock Vector scope + reset aicr.
# ASCII-only on purpose (PS 5.1 ANSI). Requires: adb + a rooted device + Vector (zygisk_vector) installed.
param(
    [string]$Serial    = 'e81dc0d0',
    [string]$Apk       = (Join-Path $PSScriptRoot 'islandredirect.apk'),
    [string]$VectorCli = '/data/adb/modules/zygisk_vector/cli',
    [string]$Module    = 'dev.buliugu.islandredirect',
    [string]$Target    = 'com.xiaomi.aicr/0'
)
$ErrorActionPreference = 'Stop'

# sanity: vector cli present?
$hasCli = adb -s $Serial shell "su -c 'test -x $VectorCli && echo yes || echo no'"
if ($hasCli -notmatch 'yes') { throw 'Vector (zygisk_vector) cli not found on device. Install Vector first.' }

if (-not (Test-Path $Apk)) { throw ("APK not found: " + $Apk + " (run build.ps1 first)") }

adb -s $Serial install -r $Apk
if ($LASTEXITCODE -ne 0) { throw 'adb install failed' }

adb -s $Serial shell "su -c '$VectorCli modules enable $Module'"
adb -s $Serial shell "su -c '$VectorCli scope add $Module $Target'"
adb -s $Serial shell 'am force-stop com.xiaomi.aicr'

Write-Output '--- scope now ---'
adb -s $Serial shell "su -c '$VectorCli scope ls $Module'"
Write-Output '--- module now ---'
adb -s $Serial shell "su -c '$VectorCli modules ls'"
Write-Output 'DEPLOY OK: installed + enabled + scoped to com.xiaomi.aicr + aicr reset. Copy a URL to test.'
