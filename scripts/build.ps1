param(
    [string]$Task = ":app:assembleDebug"
)

$ErrorActionPreference = "Stop"
& (Join-Path $PSScriptRoot "gradle.ps1") $Task
exit $LASTEXITCODE
