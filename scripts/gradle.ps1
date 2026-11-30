param(
    [Parameter(Position = 0)]
    [string]$Task = ":app:assembleDebug",
    [Parameter(ValueFromRemainingArguments = $true)]
    [string[]]$ExtraArgs
)

$ErrorActionPreference = "Stop"
$legacyJdk = "C:\Users\khaledose\AppData\Local\jdk17\jdk-17.0.21.1+2"
$legacySdk = "C:\Users\khaledose\AppData\Local\Android\Sdk"
if (Test-Path $legacyJdk) { $env:JAVA_HOME = $legacyJdk }
if (Test-Path $legacySdk) {
    $env:ANDROID_HOME = $legacySdk
    $env:ANDROID_SDK_ROOT = $env:ANDROID_HOME
}

$root = Split-Path -Parent $PSScriptRoot
$localGradle = "C:\Users\khaledose\AppData\Local\gradle-8.14.3\bin\gradle.bat"
$wrapper = Join-Path $root "gradlew.bat"
$gradle = if (Test-Path $wrapper) { $wrapper } else { $localGradle }

Push-Location $root
try {
    & $gradle $Task @ExtraArgs
    exit $LASTEXITCODE
}
finally {
    Pop-Location
}
