#!/usr/bin/env bash
set -euo pipefail

# SWI Universal Dashboard (org.swi.universal) - Linux/macOS Rebuild & Hostinger Stage Script
# Usage:
#   ./rebuild.sh              -> builds debug APK, stages public_html/downloads/, refreshes WebCrypto manifest + SHA256SUMS
#   ./rebuild.sh --with-tests -> also runs JVM + Robolectric unit test suite
#   SWI_BUILD_TYPE=release ./rebuild.sh -> builds release APK (requires KEYSTORE_PATH, STORE_PASSWORD, KEY_PASSWORD env vars)

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$ROOT_DIR"

BUILD_TYPE="${SWI_BUILD_TYPE:-debug}"
RUN_TESTS=0
for arg in "$@"; do
  case "$arg" in
    --with-tests) RUN_TESTS=1 ;;
    --release) BUILD_TYPE="release" ;;
  esac
done

echo "[1/4] Building Android APK ($BUILD_TYPE)..."
if [[ "$BUILD_TYPE" == "release" ]]; then
  ./gradlew :app:assembleRelease
  SOURCE_APK="app/build/outputs/apk/release/app-release.apk"
  if [[ ! -f "$SOURCE_APK" ]]; then
    SOURCE_APK="app/build/outputs/apk/release/app-release-unsigned.apk"
  fi
else
  ./gradlew :app:assembleDebug
  SOURCE_APK="app/build/outputs/apk/debug/app-debug.apk"
fi

if [[ ! -f "$SOURCE_APK" ]]; then
  echo "ERROR: Built APK not found at $SOURCE_APK" >&2
  exit 1
fi

if [[ "$RUN_TESTS" -eq 1 ]]; then
  echo "[2/4] Running Android JVM + Robolectric unit tests..."
  ./gradlew :app:testDebugUnitTest
else
  echo "[2/4] Skipping unit tests (pass --with-tests to run)."
fi

echo "[3/4] Staging APK into .build-outputs/ and public_html/downloads/..."
mkdir -p .build-outputs public_html/downloads
cp -f "$SOURCE_APK" .build-outputs/app-debug.apk
cp -f "$SOURCE_APK" public_html/downloads/swi-universal-latest.apk

echo "[4/4] Computing SHA-256 / SHA-512 manifest, checking BAN list, and syncing package-lock.json..."
SWI_BUILD_TYPE="$BUILD_TYPE" node ./scripts/verify-apk-package.mjs --refresh
if command -v npm >/dev/null 2>&1; then
  npm install --package-lock-only --ignore-scripts >/dev/null 2>&1 || true
fi

echo "DONE: Hostinger folder public_html/ is rebuilt and cryptographically verified."
