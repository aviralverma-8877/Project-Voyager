param(
    [string]$Platform = "$env:ANDROID_HOME\platforms\android-35",
    [string]$Tools = "$env:ANDROID_HOME\build-tools\35.0.0"
)
$ErrorActionPreference = "Stop"
function Invoke-BuildTool($exe) {
    & $exe @args
    if ($LASTEXITCODE) { throw "$exe failed ($LASTEXITCODE)" }
}
Push-Location $PSScriptRoot
try {
    $jar = "$Platform\android.jar"
    $jdk = "$env:JAVA_HOME\bin"
    $env:Path = "$jdk;$env:Path"
    $zxing = "build/zxing-core-3.5.3.jar"
    if (!(Test-Path $zxing)) {
        New-Item -ItemType Directory -Force build | Out-Null
        Invoke-WebRequest -UseBasicParsing -Uri "https://repo.maven.apache.org/maven2/com/google/zxing/core/3.5.3/core-3.5.3.jar" -OutFile $zxing
    }
    if ((Get-FileHash $zxing -Algorithm SHA256).Hash -ne "8D8064C1636FDAEF7189DD9055C7D59950A8940A12F2293956446EC3C109FD82") {
        throw "Unexpected ZXing checksum. Remove $zxing and rebuild."
    }
    $key = "$HOME\.android\debug.keystore"
    New-Item -ItemType Directory -Force build/classes,"$HOME\.android" | Out-Null
    if (!(Test-Path $key)) {
        Invoke-BuildTool "$jdk\keytool.exe" -genkeypair -keystore $key -alias androiddebugkey -storepass android -keypass android -keyalg RSA -validity 10000 -dname "CN=Android Debug"
    }
    New-Item -ItemType Directory -Force build/generated | Out-Null
    Invoke-BuildTool "$Tools\aapt.exe" package -f -A assets -S res -M AndroidManifest.xml -I $jar -F build/app.apk -J build/generated -m
    Invoke-BuildTool "$jdk\javac.exe" -encoding UTF-8 -source 8 -target 8 -bootclasspath "$jar;$Tools\core-lambda-stubs.jar" -classpath $zxing -d build/classes src/PairDialog.java src/PairQr.java src/Pairing.java src/PairCamera.java src/MainActivity.java src/Transfer.java src/TransferService.java src/Sharing.java src/VoyagerTheme.java src/ChatBook.java src/PrivateChat.java src/VoiceNotes.java build/generated/org/voyager/radio/R.java
    Invoke-BuildTool "$jdk\jar.exe" cf build/classes.jar -C build/classes .
    Invoke-BuildTool "$Tools\d8.bat" --lib $jar --min-api 26 --output build build/classes.jar $zxing
    Invoke-BuildTool "$jdk\jar.exe" uf build/app.apk -C build classes.dex
    Invoke-BuildTool "$Tools\zipalign.exe" -f 4 build/app.apk build/aligned.apk
    Invoke-BuildTool "$Tools\apksigner.bat" sign --ks $key --ks-pass pass:android --key-pass pass:android --out build/Voyager.apk build/aligned.apk
    Invoke-BuildTool "$Tools\apksigner.bat" verify --verbose build/Voyager.apk
} finally {
    Pop-Location
}
