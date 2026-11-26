param(
    [string]$Sender = "CIB",
    [string]$Body,
    [string]$Fixture,
    [string]$Serial = "emulator-5554"
)

$ErrorActionPreference = "Stop"
$env:ANDROID_HOME = "C:\Users\khaledose\AppData\Local\Android\Sdk"
$env:ANDROID_SDK_ROOT = $env:ANDROID_HOME
$adb = Join-Path $env:ANDROID_HOME "platform-tools\adb.exe"
$root = Split-Path -Parent $PSScriptRoot

# The emulator console receives UTF-8; Windows PowerShell's default console
# encoding would mangle Arabic fixture bodies.
$OutputEncoding = [System.Text.Encoding]::UTF8
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8

if ($Fixture) {
    $fixtureRoot = Join-Path $root "app\src\test\resources\fixtures"
    $metadataPath = Join-Path $fixtureRoot "fixture-metadata.json"
    $file = if ($Fixture.EndsWith(".txt")) { $Fixture } else { "$Fixture.txt" }
    $path = Join-Path $fixtureRoot $file
    if (-not (Test-Path $path)) { throw "Fixture not found: $path" }

    $metadata = Get-Content $metadataPath -Raw | ConvertFrom-Json
    $entry = $metadata.fixtures | Where-Object { $_.file -eq $file } | Select-Object -First 1
    if ($entry) { $Sender = $entry.sender }
    $Body = [System.IO.File]::ReadAllText($path, [System.Text.Encoding]::UTF8).TrimEnd()
}

if ([string]::IsNullOrWhiteSpace($Body)) {
    throw "Provide -Body or -Fixture."
}

& $adb -s $Serial emu sms send $Sender $Body
if ($LASTEXITCODE -ne 0) { throw "SMS injection failed" }
Write-Output "SMS_SENT sender=$Sender bytes=$($Body.Length)"
