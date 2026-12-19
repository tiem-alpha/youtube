<#
.SYNOPSIS
    Complete build script for PureRust Tube Android APK (Rust Core JNI + Kotlin/Jetpack Compose One UI).

.DESCRIPTION
    1. Detects Android SDK & NDK (defaults to NDK 28.2.13676358 on this machine).
    2. Runs Rust unit tests (`cargo test`) to verify InnerTube, Extractor, DASH MPD, and SAPISIDHASH.
    3. Installs missing Rust Android targets (`rustup target add`) and cross-compiles `libpurerust_core.so`.
    4. Copies compiled `.so` binaries into `android/app/src/main/jniLibs/<abi>/`.
    5. Runs Gradle (`assembleDebug` or `assembleRelease`) and outputs the final APK to `dist/`.
    6. Optionally installs directly onto a connected Android device via `adb install -r`.

.EXAMPLE
    .\build_apk.ps1
    .\build_apk.ps1 -BuildType release -Abis @("arm64-v8a", "armeabi-v7a")
    .\build_apk.ps1 -BuildType debug -InstallToDevice
#>

[CmdletBinding()]
param(
    [ValidateSet("debug", "release")]
    [string]$BuildType = "debug",

    [string[]]$Abis = @("arm64-v8a"),

    [string]$AndroidHome = $(if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { "$env:LOCALAPPDATA\Android\sdk" }),

    [string]$NdkVersion = "28.2.13676358",

    [switch]$SkipRustTests,

    [switch]$InstallToDevice
)

$ErrorActionPreference = "Stop"

$RootDir     = Split-Path -Parent $MyInvocation.MyCommand.Path
$RustCoreDir = Join-Path $RootDir "rust-core"
$AndroidDir  = Join-Path $RootDir "android"
$JniLibsDir  = Join-Path $AndroidDir "app\src\main\jniLibs"
$DistDir     = Join-Path $RootDir "dist"

$AbiToRustTarget = @{
    "arm64-v8a"   = "aarch64-linux-android"
    "armeabi-v7a" = "armv7-linux-androideabi"
    "x86_64"      = "x86_64-linux-android"
}

$AbiToClangPrefix = @{
    "arm64-v8a"   = "aarch64-linux-android26-clang.cmd"
    "armeabi-v7a" = "armv7a-linux-androideabi26-clang.cmd"
    "x86_64"      = "x86_64-linux-android26-clang.cmd"
}

function Write-Step([string]$Message) {
    Write-Host ""
    Write-Host "==> $Message" -ForegroundColor Cyan
}

function Write-Ok([string]$Message) {
    Write-Host "    [OK] $Message" -ForegroundColor Green
}

# -----------------------------------------------------------------------------
# Step 1: Validate Android SDK, NDK & Rust toolchain
# -----------------------------------------------------------------------------
Write-Step "1/6 Checking Android SDK, NDK, Java, and Rust toolchains..."

if (-not (Test-Path $AndroidHome)) {
    throw "ANDROID_HOME not found at '$AndroidHome'. Pass -AndroidHome <path>."
}

$NdkDir = Join-Path $AndroidHome "ndk\$NdkVersion"
if (-not (Test-Path $NdkDir)) {
    $NdkRoot = Join-Path $AndroidHome "ndk"
    $LatestNdk = Get-ChildItem $NdkRoot -Directory -ErrorAction SilentlyContinue | Sort-Object Name -Descending | Select-Object -First 1
    if ($null -eq $LatestNdk) {
        throw "No Android NDK found under '$NdkRoot'."
    }
    $NdkDir = $LatestNdk.FullName
    $NdkVersion = $LatestNdk.Name
}

$LlvmBin = Join-Path $NdkDir "toolchains\llvm\prebuilt\windows-x86_64\bin"
if (-not (Test-Path $LlvmBin)) {
    throw "NDK LLVM toolchain bin not found at '$LlvmBin'."
}

$env:ANDROID_HOME     = $AndroidHome
$env:ANDROID_SDK_ROOT = $AndroidHome
$env:ANDROID_NDK_HOME = $NdkDir

$StudioJbr = "C:\Program Files\Android\Android Studio\jbr"
if (Test-Path (Join-Path $StudioJbr "bin\java.exe")) {
    $env:JAVA_HOME = $StudioJbr
}

Write-Ok "ANDROID_HOME     = $AndroidHome"
Write-Ok "ANDROID_NDK_HOME = $NdkDir"
Write-Ok "JAVA_HOME        = $env:JAVA_HOME"
Write-Ok "Rust             = $(rustc --version)"

# Sync android/local.properties
$EscapedSdk = $AndroidHome.Replace("\", "\\").Replace(":", "\:")
@(
    "sdk.dir=$EscapedSdk"
) | Set-Content -Path (Join-Path $AndroidDir "local.properties") -Encoding ASCII

# -----------------------------------------------------------------------------
# Step 2: Run Host Rust Unit Tests
# -----------------------------------------------------------------------------
if (-not $SkipRustTests) {
    Write-Step "2/6 Running Rust Core unit tests (cargo test)..."
    Push-Location $RustCoreDir
    try {
        cargo test --offline
        if ($LASTEXITCODE -ne 0) {
            cargo test
        }
        if ($LASTEXITCODE -ne 0) {
            throw "Rust unit tests failed."
        }
    } finally {
        Pop-Location
    }
    Write-Ok "All Rust unit tests passed."
} else {
    Write-Step "2/6 Skipping Rust unit tests (-SkipRustTests)."
}

# -----------------------------------------------------------------------------
# Step 3: Ensure Rust Android Targets Are Installed
# -----------------------------------------------------------------------------
Write-Step "3/6 Verifying Rust Android cross-compilation targets..."
$InstalledTargets = (rustup target list --installed) -join "`n"

foreach ($abi in $Abis) {
    if (-not $AbiToRustTarget.ContainsKey($abi)) {
        throw "Unsupported ABI '$abi'. Valid values: arm64-v8a, armeabi-v7a, x86_64."
    }
    $target = $AbiToRustTarget[$abi]
    if ($InstalledTargets -notmatch [regex]::Escape($target)) {
        Write-Host "    Installing Rust target '$target'..." -ForegroundColor Yellow
        rustup target add $target
        if ($LASTEXITCODE -ne 0) {
            throw "Failed to install Rust target '$target'. Ensure internet access for first-time rustup target download."
        }
    }
    Write-Ok "Target ready: $target ($abi)"
}

# -----------------------------------------------------------------------------
# Step 4: Cross-Compile Rust Core -> libpurerust_core.so
# -----------------------------------------------------------------------------
Write-Step "4/6 Cross-compiling purerust_core to Android JNI shared libraries (.so)..."
Push-Location $RustCoreDir
try {
    foreach ($abi in $Abis) {
        $target      = $AbiToRustTarget[$abi]
        $clangCmd    = Join-Path $LlvmBin $AbiToClangPrefix[$abi]
        $arExe       = Join-Path $LlvmBin "llvm-ar.exe"
        $cargoTarget = $target.ToUpper().Replace("-", "_")

        Set-Item -Path "Env:CARGO_TARGET_${cargoTarget}_LINKER" -Value $clangCmd
        Set-Item -Path "Env:CARGO_TARGET_${cargoTarget}_AR"     -Value $arExe
        Set-Item -Path "Env:CC_${target}"                       -Value $clangCmd
        Set-Item -Path "Env:AR_${target}"                       -Value $arExe

        Write-Host "    Building libpurerust_core.so for $abi ($target)..." -ForegroundColor Yellow
        cargo build --release --target $target
        if ($LASTEXITCODE -ne 0) {
            throw "Cargo cross-compile failed for target '$target'."
        }

        $SoSource = Join-Path $RustCoreDir "target\$target\release\libpurerust_core.so"
        if (-not (Test-Path $SoSource)) {
            throw "Expected shared library not found: $SoSource"
        }

        $AbiDestDir = Join-Path $JniLibsDir $abi
        New-Item -ItemType Directory -Force -Path $AbiDestDir | Out-Null
        Copy-Item -Path $SoSource -Destination (Join-Path $AbiDestDir "libpurerust_core.so") -Force

        $sizeKb = [math]::Round((Get-Item $SoSource).Length / 1KB, 1)
        Write-Ok "Copied $abi/libpurerust_core.so ($sizeKb KB)"
    }
} finally {
    Pop-Location
}

# -----------------------------------------------------------------------------
# Step 5: Build Android APK via Gradle
# -----------------------------------------------------------------------------
Write-Step "5/6 Building Android APK ($BuildType) via Gradle..."

$GradleTask = if ($BuildType -eq "release") { ":app:assembleRelease" } else { ":app:assembleDebug" }
$GradleExe  = $null

$WrapperBat = Join-Path $AndroidDir "gradlew.bat"
if (Test-Path $WrapperBat) {
    $GradleExe = $WrapperBat
} elseif (Get-Command gradle -ErrorAction SilentlyContinue) {
    $GradleExe = "gradle"
} else {
    $CachedGradle = Get-ChildItem "$env:USERPROFILE\.gradle\wrapper\dists" -Recurse -Filter "gradle.bat" -ErrorAction SilentlyContinue |
        Sort-Object FullName -Descending | Select-Object -First 1
    if ($null -ne $CachedGradle) {
        $GradleExe = $CachedGradle.FullName
    }
}

if (-not $GradleExe) {
    throw "Neither gradlew.bat nor gradle.bat was found. Open '$AndroidDir' in Android Studio or install Gradle."
}

Write-Ok "Using Gradle: $GradleExe"
Push-Location $AndroidDir
try {
    & $GradleExe $GradleTask --no-daemon
    if ($LASTEXITCODE -ne 0) {
        throw "Gradle task '$GradleTask' failed."
    }
} finally {
    Pop-Location
}

# -----------------------------------------------------------------------------
# Step 6: Collect Output APK to dist/ & Optional ADB Install
# -----------------------------------------------------------------------------
Write-Step "6/6 Collecting final APK artifact..."

$ApkSearchDir = Join-Path $AndroidDir "app\build\outputs\apk\$BuildType"
$BuiltApk = Get-ChildItem $ApkSearchDir -Filter "*.apk" -ErrorAction SilentlyContinue |
    Sort-Object LastWriteTime -Descending | Select-Object -First 1

if (-not $BuiltApk) {
    throw "Build succeeded but no .apk file found in '$ApkSearchDir'."
}

New-Item -ItemType Directory -Force -Path $DistDir | Out-Null
$FinalApkPath = Join-Path $DistDir "PureRustTube-$BuildType.apk"
Copy-Item -Path $BuiltApk.FullName -Destination $FinalApkPath -Force

$apkMb = [math]::Round((Get-Item $FinalApkPath).Length / 1MB, 2)
Write-Ok "APK ready: $FinalApkPath ($apkMb MB)"

if ($InstallToDevice) {
    Write-Step "Installing APK to connected Android device via ADB..."
    $AdbExe = Join-Path $AndroidHome "platform-tools\adb.exe"
    & $AdbExe install -r $FinalApkPath
    if ($LASTEXITCODE -ne 0) {
        throw "ADB install failed. Ensure USB debugging is enabled and device is authorized."
    }
    Write-Ok "Installed PureRust Tube onto device successfully!"
}

Write-Host ""
Write-Host "Build completed successfully!" -ForegroundColor Green
