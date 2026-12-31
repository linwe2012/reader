#!/usr/bin/env bash
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$REPO_ROOT"

SERIAL=""
SKIP_BUILD=false
DEBUG_KEY=false
NO_LAUNCH=true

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
    --debug-key)
      DEBUG_KEY=true
      shift
      ;;
    --no-launch)
      NO_LAUNCH=true
      shift
      ;;
    --launch)
      NO_LAUNCH=false
      shift
      ;;
    *)
      SERIAL="$1"
      shift
      ;;
  esac
done

read_prop() {
  local file="$1"
  local key="$2"
  awk -F= -v k="$key" '
    $0 !~ /^[[:space:]]*#/ && $1 ~ "^[[:space:]]*" k "[[:space:]]*$" {
      sub(/^[^=]*=/, "")
      gsub(/^[[:space:]]+|[[:space:]]+$/, "")
      print
      exit
    }
  ' "$file"
}

sign_apk() {
  local apksigner_bin="$1"
  local apk_path="$2"
  local force_debug="$3"

  local ks_path="${READER_KEYSTORE_PATH:-${KEYSTORE_PATH:-}}"
  local ks_alias="${READER_KEYSTORE_ALIAS:-${READER_KEY_ALIAS:-${KEY_ALIAS:-}}}"
  local ks_pass="${READER_KEYSTORE_PASS:-${KEYSTORE_PASS:-}}"
  local key_pass="${READER_KEY_PASS:-${KEY_PASS:-}}"

  if [[ -z "$ks_path" && -f "${REPO_ROOT}/keystore.properties" ]]; then
    ks_path="$(read_prop "${REPO_ROOT}/keystore.properties" "storeFile")"
    ks_alias="${ks_alias:-$(read_prop "${REPO_ROOT}/keystore.properties" "keyAlias")}"
    ks_pass="${ks_pass:-$(read_prop "${REPO_ROOT}/keystore.properties" "storePassword")}"
    key_pass="${key_pass:-$(read_prop "${REPO_ROOT}/keystore.properties" "keyPassword")}"
  fi

  if [[ "$force_debug" == true ]]; then
    local debug_ks="${HOME}/.android/debug.keystore"
    if [[ ! -f "$debug_ks" ]]; then
      echo "Debug keystore not found at $debug_ks." >&2
      return 1
    fi
    echo "Signing with debug keystore (explicit --debug-key)."
    "$apksigner_bin" sign \
      --ks "$debug_ks" \
      --ks-pass pass:android \
      --key-pass pass:android \
      --ks-key-alias androiddebugkey \
      "$apk_path"
  elif [[ -n "$ks_path" ]]; then
    ks_path="${ks_path/#\~/$HOME}"
    if [[ ! -f "$ks_path" ]]; then
      echo "Configured release keystore not found at $ks_path." >&2
      return 1
    fi
    if [[ -z "$ks_alias" || -z "$ks_pass" ]]; then
      echo "Release keystore is set ($ks_path), but READER_KEYSTORE_ALIAS / READER_KEYSTORE_PASS are empty." >&2
      echo "Fill them in ~/.config/dev-executor/config.toml (and restart dev-executor), or pass --debug-key." >&2
      return 1
    fi
    key_pass="${key_pass:-$ks_pass}"
    local -a sign_args=(--ks "$ks_path" --ks-key-alias "$ks_alias")
    local ks_lower
    ks_lower="$(printf '%s' "$ks_path" | tr '[:upper:]' '[:lower:]')"
    if [[ "$ks_lower" == *.p12 || "$ks_lower" == *.pfx ]]; then
      sign_args+=(--ks-type PKCS12)
    fi
    echo "Signing with release keystore: $(basename "$ks_path") (alias: ${ks_alias})"
    _READER_KS_PASS="$ks_pass" _READER_KEY_PASS="$key_pass" \
      "$apksigner_bin" sign \
      "${sign_args[@]}" \
      --ks-pass env:_READER_KS_PASS \
      --key-pass env:_READER_KEY_PASS \
      "$apk_path"
  else
    local debug_ks="${HOME}/.android/debug.keystore"
    if [[ ! -f "$debug_ks" ]]; then
      echo "No release keystore configured and debug keystore not found at $debug_ks." >&2
      return 1
    fi
    echo "WARNING: No release keystore configured; signing with debug.keystore." >&2
    "$apksigner_bin" sign \
      --ks "$debug_ks" \
      --ks-pass pass:android \
      --key-pass pass:android \
      --ks-key-alias androiddebugkey \
      "$apk_path"
  fi
  "$apksigner_bin" verify --print-certs "$apk_path" | grep -E "SHA-256|DN:" | head -n 4
}

if [[ "$SKIP_BUILD" != true ]]; then
  ./gradlew --build-cache --configuration-cache \
    -PabiSplitIncludes=arm64-v8a \
    -PuniversalApk=false \
    :app:assembleRelease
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
elif command -v apksigner.bat >/dev/null 2>&1; then
  APKSIGNER="$(command -v apksigner.bat)"
elif [[ -n "${ANDROID_HOME:-}" && -d "${ANDROID_HOME}/build-tools" ]]; then
  APKSIGNER="$(find "${ANDROID_HOME}/build-tools" -maxdepth 2 \( -name apksigner -o -name apksigner.bat \) -type f | sort -V | tail -n 1 || true)"
elif [[ -d "${HOME}/Library/Android/sdk/build-tools" ]]; then
  APKSIGNER="$(find "${HOME}/Library/Android/sdk/build-tools" -maxdepth 2 -name apksigner -type f | sort -V | tail -n 1 || true)"
fi

if [[ -z "$APKSIGNER" ]]; then
  echo "apksigner not found in PATH or Android SDK build-tools." >&2
  exit 1
fi

TMP_DIR="$(mktemp -d)"
trap 'rm -rf "$TMP_DIR"' EXIT
SIGNED_APK="${TMP_DIR}/reader-arm64-release-signed.apk"

cp "$UNSIGNED_APK" "$SIGNED_APK"
sign_apk "$APKSIGNER" "$SIGNED_APK" "$DEBUG_KEY"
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
if [[ "$NO_LAUNCH" != true ]]; then
  adb -s "$SERIAL" shell am start -W -n com.linleon.reader/.MainActivity
  # Let ProfileInstaller unpack assets/dexopt/baseline.prof on first launch before compiling.
  sleep 2
  echo "Compiling with speed-profile on ${SERIAL}..."
  adb -s "$SERIAL" shell cmd package compile -m speed-profile -f com.linleon.reader || true
  echo "Signed release APK installed, compiled (speed-profile), and launched on ${SERIAL}."
else
  echo "Compiling with speed-profile on ${SERIAL}..."
  adb -s "$SERIAL" shell cmd package compile -m speed-profile -f com.linleon.reader || true
  echo "Signed release APK installed on ${SERIAL} (launch skipped)."
fi
