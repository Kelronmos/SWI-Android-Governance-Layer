# SWI Universal Dashboard — Independent Reproduction Guide

**Date:** 16 December 2026 | 12:32 CAT (Botswana)  
**Target Package:** `org.swi.universal` (`versionCode = 2`, `versionName = "0.2.0"`)  
**Target Device:** Samsung SM-A127F (Android 13, `arm64-v8a`)

## 1. Prerequisites
- JDK 17+ and Android SDK (compileSdk 36 / minSdk 24 / targetSdk 36)
- No private API keys, root access, or remote cloud credentials are required to reproduce the build and unit/Robolectric suite.

## 2. Reproduce Build & Verification Tests
Run from repository root:
```bash
./gradlew :app:testDebugUnitTest
./gradlew assembleDebug
```
Expected result for offline reproduction:
- `23` unit, Robolectric, and Jetpack Compose UI tests execute and pass without network dependency.
- Note: Passing unit/Robolectric tests **does not** test physical camera lenses, proximity IR hardware, biometric hardware, or remote JOE servers.

## 3. Verify Evidence Package Integrity
Run inside `nist-evidence/`:
```bash
sha256sum -c SHA256SUMS.txt
```
Every hashed file listed in `SHA256SUMS.txt` must report `OK`.

## 4. On-Device Verification (Samsung SM-A127F)
1. Install `app/build/outputs/apk/debug/app-debug.apk` onto SM-A127F.
2. Open **QR, Camera & 1200 DPI Proof**:
   - Generate a QR challenge, inspect **Cast / Display**, **Share QR** (FileProvider PNG), and **Print** (`PrintHelper`).
   - Grant `CAMERA` runtime permission when prompted; test **Back Cam QR** (`DEFAULT_BACK_CAMERA`) and **Front Cam Face** (`DEFAULT_FRONT_CAMERA` `NOSE_BASE`).
   - Hold the Proximity Touch pad (`Sensor.TYPE_PROXIMITY`), verify **Fingerprint** (`BiometricPrompt`), and generate + verify the `2400x3000 px` `1200x1200 DPI` JFIF JPG.
3. Open **JOE Authority & Governance**: inspect **Device Assistant On-Device API Governor** modes (`STRICT_JOE_GATED`, `READ_ONLY_OBSERVE`, `QUARANTINED_BLOCK_ALL`).
4. Open **NIST Proof & Reproducibility** in-app to regenerate and share the on-device `SHA256SUMS.txt` bundle.
