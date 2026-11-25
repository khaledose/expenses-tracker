$ErrorActionPreference = "Stop"
& (Join-Path $PSScriptRoot "gradle.ps1") ":app:testDebugUnitTest"
exit $LASTEXITCODE
