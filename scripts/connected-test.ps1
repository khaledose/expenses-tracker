param(
    [string]$Serial = "emulator-5554"
)

$ErrorActionPreference = "Stop"

# Connected Compose tests need an awake, unlocked device. A sleeping AVD makes
# every activity launch fail with "No compose hierarchies found". Keep the
# display on for the duration of the run and target the emulator explicitly so
# a physically connected phone is never reinstalled by accident.
$env:ANDROID_SERIAL = $Serial
if (-not $env:ANDROID_HOME) {
    $env:ANDROID_HOME = "C:\Users\khaledose\AppData\Local\Android\Sdk"
}
$env:ANDROID_SDK_ROOT = $env:ANDROID_HOME
$adb = Join-Path $env:ANDROID_HOME "platform-tools\adb.exe"
if (-not (Test-Path $adb)) {
    $adb = "C:\Users\khaledose\AppData\Local\Android\Sdk\platform-tools\adb.exe"
}

& $adb -s $Serial wait-for-device | Out-Null
& $adb -s $Serial shell input keyevent KEYCODE_WAKEUP | Out-Null
& $adb -s $Serial shell svc power stayon true | Out-Null
& $adb -s $Serial shell settings put system screen_off_timeout 2147483647 | Out-Null
& $adb -s $Serial shell wm dismiss-keyguard | Out-Null

& (Join-Path $PSScriptRoot "gradle.ps1") ":app:connectedDebugAndroidTest"
exit $LASTEXITCODE
