param(
    [string]$Task = "manual",
    [string]$Serial = "emulator-5554"
)

$ErrorActionPreference = "Stop"
$env:ANDROID_HOME = "C:\Users\khaledose\AppData\Local\Android\Sdk"
$env:ANDROID_SDK_ROOT = $env:ANDROID_HOME
$adb = Join-Path $env:ANDROID_HOME "platform-tools\adb.exe"
$root = Split-Path -Parent $PSScriptRoot
$apk = Join-Path $root "app\build\outputs\apk\debug\app-debug.apk"

if (-not (Test-Path $apk)) {
    throw "Debug APK not found: $apk. Run scripts/build.ps1 first."
}

& $adb -s $Serial wait-for-device | Out-Null
if ($LASTEXITCODE -ne 0) { throw "adb could not reach $Serial" }

# A sleeping AVD can keep the app from becoming the resumed activity, which
# makes the smoke check ambiguous. Keep the device awake for the run.
& $adb -s $Serial shell input keyevent KEYCODE_WAKEUP | Out-Null
& $adb -s $Serial shell svc power stayon true | Out-Null
& $adb -s $Serial shell wm dismiss-keyguard | Out-Null

& $adb -s $Serial install -r $apk | Out-Host
if ($LASTEXITCODE -ne 0) { throw "APK install failed" }

& $adb -s $Serial shell am force-stop com.expensetracker | Out-Null
& $adb -s $Serial logcat -c | Out-Null
& $adb -s $Serial shell am start -W -n com.expensetracker/.MainActivity | Out-Host
if ($LASTEXITCODE -ne 0) { throw "App launch failed" }

Start-Sleep -Seconds 3

$crash = & $adb -s $Serial logcat -d -s AndroidRuntime:E
if ($crash -match "FATAL EXCEPTION") {
    $crash | Out-Host
    throw "FATAL EXCEPTION during emulator smoke"
}

$outDir = Join-Path $root "docs\validation\$Task"
New-Item -ItemType Directory -Force -Path $outDir | Out-Null
$deviceShot = "/sdcard/expense-tracker-smoke.png"
& $adb -s $Serial shell screencap -p $deviceShot | Out-Null
& $adb -s $Serial pull $deviceShot (Join-Path $outDir "smoke.png") | Out-Null
& $adb -s $Serial shell rm $deviceShot | Out-Null

$dumpsys = & $adb -s $Serial shell dumpsys activity activities |
    Select-String "mResumedActivity"
$dumpsys | Out-Host

Write-Output "EMULATOR_SMOKE_PASS task=$Task serial=$Serial screenshot=$outDir\smoke.png"
