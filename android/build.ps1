$ErrorActionPreference = "Stop"
Push-Location $PSScriptRoot
try {
    & .\gradlew.bat assembleDebug
    if ($LASTEXITCODE) { throw "Gradle failed ($LASTEXITCODE)" }
    Copy-Item build/outputs/apk/debug/Voyager-debug.apk build/Voyager.apk -Force
} finally {
    Pop-Location
}
