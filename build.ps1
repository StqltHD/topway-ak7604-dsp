param(
    [string]$SdkDir = "",
    [string]$JavaHome = "",
    [string]$BuildTools = "",
    [string]$Platform = "",
    [string]$Keystore = $env:AK7604DSP_KEYSTORE,
    [string]$KeyAlias = $env:AK7604DSP_KEY_ALIAS,
    [string]$StorePass = $env:AK7604DSP_STORE_PASS,
    [string]$KeyPass = $env:AK7604DSP_KEY_PASS,
    [string]$OutApk = ""
)

$ErrorActionPreference = "Stop"
$root = $PSScriptRoot

# 1. Resolve Android SDK
if (-not $SdkDir) {
    if ($env:ANDROID_HOME) { $SdkDir = $env:ANDROID_HOME }
    elseif ($env:ANDROID_SDK_ROOT) { $SdkDir = $env:ANDROID_SDK_ROOT }
    elseif ($env:LOCALAPPDATA) { $SdkDir = Join-Path $env:LOCALAPPDATA "Android\Sdk" }
}
if (-not $SdkDir -or -not (Test-Path $SdkDir)) {
    throw "Android SDK not found. Set ANDROID_HOME or pass -SdkDir."
}

# 2. Resolve JDK (javac, jar, keytool)
if (-not $JavaHome) {
    if ($env:JAVA_HOME) { $JavaHome = $env:JAVA_HOME }
    else {
        $jdkDirs = Get-ChildItem "C:\Program Files\Java\jdk-*" -Directory -ErrorAction SilentlyContinue | Sort-Object Name -Descending
        if ($jdkDirs) {
            $JavaHome = $jdkDirs[0].FullName
        } else {
            $javacCmd = Get-Command javac -ErrorAction SilentlyContinue
            if ($javacCmd) {
                $JavaHome = Split-Path (Split-Path $javacCmd.Source -Parent) -Parent
            }
        }
    }
}
if (-not $JavaHome -or -not (Test-Path (Join-Path $JavaHome "bin\javac.exe"))) {
    throw "JDK not found. Set JAVA_HOME or pass -JavaHome."
}
$jdkBin = Join-Path $JavaHome "bin"
$env:JAVA_HOME = $JavaHome

# 3. Resolve build-tools & platform android.jar
if (-not $BuildTools) {
    $btDir = Get-ChildItem (Join-Path $SdkDir "build-tools") -Directory | Sort-Object Name -Descending | Select-Object -First 1
    if (-not $btDir) { throw "No Android build-tools found under $SdkDir\build-tools" }
    $BuildTools = $btDir.Name
}
$bt = Join-Path $SdkDir "build-tools\$BuildTools"

if (-not $Platform) {
    $plDir = Get-ChildItem (Join-Path $SdkDir "platforms") -Directory -Filter "android-*" | Sort-Object Name -Descending | Select-Object -First 1
    if (-not $plDir) { throw "No Android platform found under $SdkDir\platforms" }
    $Platform = $plDir.Name
}
$jar = Join-Path $SdkDir "platforms\$Platform\android.jar"
if (-not (Test-Path $jar)) { throw "android.jar not found at $jar" }

# 4. Compile & package
$out = Join-Path $root "build"
if (-not $OutApk) { $OutApk = Join-Path $root "ak7604dsp.apk" }

Remove-Item $out -Recurse -Force -ErrorAction SilentlyContinue
New-Item -ItemType Directory (Join-Path $out "classes"), (Join-Path $out "dex") | Out-Null

& (Join-Path $bt "aapt2.exe") link -o (Join-Path $out "base.apk") -I $jar `
    --manifest (Join-Path $root "app\src\main\AndroidManifest.xml") `
    --min-sdk-version 26 --target-sdk-version 33
if ($LASTEXITCODE) { throw "aapt2 link failed" }

$javaFiles = (Get-ChildItem (Join-Path $root "app\src\main\java") -Recurse -Filter *.java).FullName
& (Join-Path $jdkBin "javac.exe") -encoding UTF-8 --release 8 -Xlint:-options -cp $jar -d (Join-Path $out "classes") $javaFiles
if ($LASTEXITCODE) { throw "javac failed" }

$cls = (Get-ChildItem (Join-Path $out "classes") -Recurse -Filter *.class).FullName
& (Join-Path $bt "d8.bat") --lib $jar --min-api 26 --output (Join-Path $out "dex") $cls
if ($LASTEXITCODE) { throw "d8 failed" }

Copy-Item (Join-Path $out "base.apk") (Join-Path $out "unsigned.apk")
Push-Location (Join-Path $out "dex")
& (Join-Path $jdkBin "jar.exe") uf (Join-Path $out "unsigned.apk") classes.dex
Pop-Location

& (Join-Path $bt "zipalign.exe") -f 4 (Join-Path $out "unsigned.apk") (Join-Path $out "aligned.apk")
if ($LASTEXITCODE) { throw "zipalign failed" }

# 5. Sign APK (uses env vars / params, or creates a local gitignored debug keystore)
if (-not $Keystore) { $Keystore = Join-Path $root "debug.keystore" }
if (-not $KeyAlias) { $KeyAlias = "ak7604dsp-debug" }
if (-not $StorePass) { $StorePass = "localdebug" }
if (-not $KeyPass) { $KeyPass = $StorePass }

if (-not (Test-Path $Keystore)) {
    & (Join-Path $jdkBin "keytool.exe") -genkeypair -keystore $Keystore `
        -storepass $StorePass -keypass $KeyPass -alias $KeyAlias `
        -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=ak7604dsp Local Debug"
    if ($LASTEXITCODE) { throw "keytool failed" }
}

& (Join-Path $bt "apksigner.bat") sign --ks $Keystore --ks-key-alias $KeyAlias `
    --ks-pass "pass:$StorePass" --key-pass "pass:$KeyPass" `
    --out $OutApk (Join-Path $out "aligned.apk")
if ($LASTEXITCODE) { throw "apksigner failed" }

Write-Output "OK: $OutApk"
