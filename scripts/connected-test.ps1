$ErrorActionPreference = "Stop"
& (Join-Path $PSScriptRoot "gradle.ps1") ":app:connectedDebugAndroidTest"
exit $LASTEXITCODE
