#!/usr/bin/env bash
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$REPO_ROOT"

SERIAL=""
SKIP_BUILD=false

while [[ $# -gt 0 ]]; do
  case "$1" in
    --serial)
      SERIAL="${2:-}"
      shift 2
      ;;
    --skip-build)
      SKIP_BUILD=true
      shift
      ;;
    *)
      SERIAL="$1"
      shift
      ;;
  esac
done

if [[ "$SKIP_BUILD" != true ]]; then
  ./gradlew --no-daemon --build-cache --configuration-cache :app:assembleRelease
fi

if [[ -n "${READER_BUILD_DIR:-}" ]]; then
  APP_BUILD_DIR="${READER_BUILD_DIR}/app"
elif [[ "$(uname -s)" == "Darwin" && "${CI:-}" != "true" ]]; then
  APP_BUILD_DIR="${HOME}/Library/Caches/reader/build/app"
else
  APP_BUILD_DIR="app/build"
fi
UNSIGNED_APK="${APP_BUILD_DIR}/outputs/apk/release/app-arm64-v8a-release-unsigned.apk"
test -s "$UNSIGNED_APK"

APKSIGNER=""
if command -v apksigner >/dev/null 2>&1; then
  APKSIGNER="$(command -v apksigner)"
elif [[ -n "${ANDROID_HOME:-}" && -d "${ANDROID_HOME}/build-tools" ]]; then
  APKSIGNER="$(find "${ANDROID_HOME}/build-tools" -maxdepth 2 -name apksigner -type f | sort -V | tail -n 1 || true)"
elif [[ -d "${HOME}/Library/Android/sdk/build-tools" ]]; then
  APKSIGNER="$(find "${HOME}/Library/Android/sdk/build-tools" -maxdepth 2 -name apksigner -type f | sort -V | tail -n 1 || true)"
fi

if [[ -z "$APKSIGNER" ]]; then
  echo "apksigner not found in PATH or Android SDK build-tools." >&2
  exit 1
fi

KEYSTORE="${HOME}/.android/debug.keystore"
if [[ ! -f "$KEYSTORE" ]]; then
  echo "Debug keystore not found at $KEYSTORE." >&2
  exit 1
fi

TMP_DIR="$(mktemp -d)"
trap 'rm -rf "$TMP_DIR"' EXIT
SIGNED_APK="${TMP_DIR}/reader-arm64-release-signed.apk"

cp "$UNSIGNED_APK" "$SIGNED_APK"
"$APKSIGNER" sign \
  --ks "$KEYSTORE" \
  --ks-pass pass:android \
  --key-pass pass:android \
  --ks-key-alias androiddebugkey \
  "$SIGNED_APK"
"$APKSIGNER" verify "$SIGNED_APK"
ls -lh "$SIGNED_APK"

if [[ -z "$SERIAL" ]]; then
  SERIAL="$(adb devices | awk 'NR>1 && $2=="device" && $1 !~ /^emulator-/ {print $1; exit}')"
fi
if [[ -z "$SERIAL" ]]; then
  SERIAL="$(adb devices | awk 'NR>1 && $2=="device" {print $1; exit}')"
fi
if [[ -z "$SERIAL" ]]; then
  echo "No connected ADB device found." >&2
  exit 1
fi

adb -s "$SERIAL" install -r "$SIGNED_APK"
adb -s "$SERIAL" shell am start -W -n com.linleon.reader/.MainActivity
echo "Signed release APK installed and launched on ${SERIAL}."
