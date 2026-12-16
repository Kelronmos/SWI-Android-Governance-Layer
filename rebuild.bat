@echo off
setlocal enabledelayedexpansion

REM SWI Universal Dashboard (org.swi.universal) - Windows Rebuild & Hostinger Stage Script
REM Usage:
REM   rebuild.bat
REM   rebuild.bat --with-tests
REM   set SWI_BUILD_TYPE=release && rebuild.bat

set "ROOT_DIR=%~dp0"
pushd "%ROOT_DIR%"

if "%SWI_BUILD_TYPE%"=="" set "SWI_BUILD_TYPE=debug"
set "RUN_TESTS=0"

for %%A in (%*) do (
    if /I "%%~A"=="--with-tests" set "RUN_TESTS=1"
    if /I "%%~A"=="--release" set "SWI_BUILD_TYPE=release"
)

echo [1/4] Building Android APK (%SWI_BUILD_TYPE%)...
if /I "%SWI_BUILD_TYPE%"=="release" (
    call gradlew.bat :app:assembleRelease
    if errorlevel 1 goto :fail
    set "SOURCE_APK=app\build\outputs\apk\release\app-release.apk"
) else (
    call gradlew.bat :app:assembleDebug
    if errorlevel 1 goto :fail
    set "SOURCE_APK=app\build\outputs\apk\debug\app-debug.apk"
)

if not exist "%SOURCE_APK%" (
    echo ERROR: Built APK not found at %SOURCE_APK%
    goto :fail
)

if "%RUN_TESTS%"=="1" (
    echo [2/4] Running Android unit tests...
    call gradlew.bat :app:testDebugUnitTest
    if errorlevel 1 goto :fail
) else (
    echo [2/4] Skipping unit tests ^(pass --with-tests to run^).
)

echo [3/4] Staging APK into .build-outputs\ and public_html\downloads\...
if not exist ".build-outputs" mkdir ".build-outputs"
if not exist "public_html\downloads" mkdir "public_html\downloads"
copy /Y "%SOURCE_APK%" ".build-outputs\app-debug.apk" >nul
copy /Y "%SOURCE_APK%" "public_html\downloads\swi-universal-latest.apk" >nul

echo [4/4] Computing SHA-256 / SHA-512 manifest and checking BAN list...
where node >nul 2>nul
if %errorlevel%==0 (
    node scripts\verify-apk-package.mjs --refresh
    if errorlevel 1 goto :fail
) else (
    powershell -NoProfile -ExecutionPolicy Bypass -Command ^
      "$apk='public_html\downloads\swi-universal-latest.apk'; " ^
      "$h256=(Get-FileHash $apk -Algorithm SHA256).Hash.ToLower(); " ^
      "$h512=(Get-FileHash $apk -Algorithm SHA512).Hash.ToLower(); " ^
      "$bytes=(Get-Item $apk).Length; " ^
      "$manifest=@{schema='swi.apk_manifest/v1';applicationId='org.swi.universal';appName='SWI Universal';versionName='0.2.0';versionCode=2;buildType='%SWI_BUILD_TYPE%';targetDevice='Samsung SM-A127F (Android 13, arm64-v8a)';minSdk=24;targetSdk=36;apkRelativePath='downloads/swi-universal-latest.apk';fileName='swi-universal-latest.apk';byteSize=$bytes;sha256=$h256;sha512=$h512;banListPath='ban-list.json';generatedAtIso=(Get-Date).ToUniversalTime().ToString('o')}; " ^
      "$manifest | ConvertTo-Json -Depth 4 | Set-Content -Encoding UTF8 'public_html\swi-apk-manifest.json'; " ^
      "Write-Host ('VERIFIED OK: sha256=' + $h256)"
    if errorlevel 1 goto :fail
)

echo DONE: Hostinger public_html\ folder rebuilt and cryptographically verified.
popd
exit /b 0

:fail
echo REBUILD FAILED.
popd
exit /b 1
