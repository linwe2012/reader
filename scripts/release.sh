#!/usr/bin/env bash
set -euo pipefail

if [[ -z "${JAVA_HOME:-}" ]]; then
  for candidate in \
    /opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home \
    /opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home \
    /Applications/Android\ Studio.app/Contents/jbr/Contents/Home; do
    if [[ -d "$candidate" ]]; then
      export JAVA_HOME="$candidate"
      export PATH="$JAVA_HOME/bin:$PATH"
      break
    fi
  done
fi

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$REPO_ROOT"

MODEL=""
SUMMARY=""
VERSION=""
RELEASE_CHANNEL="beta"
LOCAL_ONLY=false
FIX_CI=false
EXPEDITE=false
NOW_MODE=false
NO_COMPACT=false
ADB_INSTALL=false
ADB_SERIAL=""
DEBUG_KEY=false
FILES=()

usage() {
  cat <<'EOF'
Usage: scripts/release.sh [options] [version]

Options:
  --model <name <email>>   Co-authored-by model attribution for commits
  -m, --message <summary>  Commit / release summary
  --files <path...>        Stage and commit only the listed paths before releasing
  --beta                   Publish as a beta pre-release tag v<version>-beta (default)
  --official, --stable     Publish as an official stable release tag v<version>
  --local                  Run local verification and build only (no push or GitHub release)
  --adb-install            After release/push, build local R8 arm64-v8a release APK, sign, and install via ADB
  --adb-serial <serial>    Target ADB device serial (optional; defaults to first physical device)
  --debug-key              Sign local ADB release APK with debug.keystore instead of the release keystore
  --fix-ci                 Mark release as a CI fix (expedited)
  --expedite               Expedited release flag (from dev-executor)
  --now                    Immediate release flag (from dev-executor)
  --no-compact             Skip compaction flag (from dev-executor)
  --relaunch               Ignored (compatibility with dev-executor)
  --install-dev-apps       Ignored (compatibility with dev-executor)
  -h, --help               Show this help
EOF
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    --model)
      MODEL="${2:-}"
      shift 2
      ;;
    -m|--message)
      SUMMARY="${2:-}"
      shift 2
      ;;
    --beta)
      RELEASE_CHANNEL="beta"
      shift
      ;;
    --official|--stable)
      RELEASE_CHANNEL="official"
      shift
      ;;
    --local)
      LOCAL_ONLY=true
      shift
      ;;
    --fix-ci)
      FIX_CI=true
      EXPEDITE=true
      shift
      ;;
    --expedite)
      EXPEDITE=true
      shift
      ;;
    --now)
      NOW_MODE=true
      shift
      ;;
    --no-compact)
      NO_COMPACT=true
      shift
      ;;
    --adb-install)
      ADB_INSTALL=true
      shift
      ;;
    --adb-serial)
      ADB_SERIAL="${2:-}"
      ADB_INSTALL=true
      shift 2
      ;;
    --debug-key)
      DEBUG_KEY=true
      shift
      ;;
    --relaunch|--install-dev-apps)
      shift
      ;;
    --files)
      shift
      while [[ $# -gt 0 && "$1" != --* && "$1" != -* ]]; do
        FILES+=("$1")
        shift
      done
      ;;
    -h|--help)
      usage
      exit 0
      ;;
    -*)
      echo "Unknown option: $1" >&2
      usage >&2
      exit 2
      ;;
    *)
      if [[ -z "$VERSION" ]]; then
        VERSION="${1#v}"
        shift
      else
        echo "Unexpected positional argument: $1" >&2
        exit 2
      fi
      ;;
  esac
done

read_gradle_version() {
  sed -nE 's/^[[:space:]]*versionName[[:space:]]*=[[:space:]]*"([^"]+)".*/\1/p' app/build.gradle.kts | head -n 1
}

if [[ -z "$VERSION" ]]; then
  VERSION="$(read_gradle_version)"
fi
if [[ -z "$VERSION" ]]; then
  VERSION="0.1.0"
fi

# 1. Stage & commit scoped files if requested
if [[ ${#FILES[@]} -gt 0 ]]; then
  git add -- "${FILES[@]}"
  if ! git diff --cached --quiet; then
    commit_msg="${SUMMARY:-Release v${VERSION}}"
    if [[ -n "$MODEL" ]]; then
      if [[ "$MODEL" == *"<"*">"* ]]; then
        trailer="$MODEL"
      else
        trailer="$MODEL <agent@users.noreply.github.com>"
      fi
      git commit -m "$commit_msg" -m "Co-authored-by: $trailer"
    else
      git commit -m "$commit_msg"
    fi
  fi
fi

# 2. Run verification suite and assemble downloadable artifacts
./gradlew --build-cache --configuration-cache \
  ktlintCheck \
  detekt \
  lintDebug \
  :core:model:test \
  testDebugUnitTest \
  :app:assembleDebug

# Build AAB separately with ABI APK splits disabled (AGP restriction with resource shrinking)
./gradlew --build-cache --configuration-cache \
  -PenableAbiSplits=false \
  :app:bundleRelease

if [[ -n "${READER_BUILD_DIR:-}" ]]; then
  APP_BUILD_DIR="${READER_BUILD_DIR}/app"
elif [[ "$(uname -s)" == "Darwin" && "${CI:-}" != "true" ]]; then
  APP_BUILD_DIR="${HOME}/Library/Caches/reader/build/app"
else
  APP_BUILD_DIR="app/build"
fi

APK_ARM64="${APP_BUILD_DIR}/outputs/apk/debug/app-arm64-v8a-debug.apk"
APK_ARMV7="${APP_BUILD_DIR}/outputs/apk/debug/app-armeabi-v7a-debug.apk"
APK_UNIVERSAL="${APP_BUILD_DIR}/outputs/apk/debug/app-universal-debug.apk"
AAB_RELEASE="${APP_BUILD_DIR}/outputs/bundle/release/app-release.aab"

test -s "$APK_ARM64"
test -s "$APK_ARMV7"
test -s "$APK_UNIVERSAL"
test -s "$AAB_RELEASE"

echo "Release verification complete."
ls -lh "$APK_ARM64" "$APK_ARMV7" "$APK_UNIVERSAL" "$AAB_RELEASE"

install_local_release_via_adb() {
  echo "Building local R8 arm64-v8a release APK for ADB install..."
  ./gradlew --build-cache --configuration-cache :app:assembleRelease

  local unsigned_apk="${APP_BUILD_DIR}/outputs/apk/release/app-arm64-v8a-release-unsigned.apk"
  test -s "$unsigned_apk"

  local apksigner_bin=""
  if command -v apksigner >/dev/null 2>&1; then
    apksigner_bin="$(command -v apksigner)"
  elif [[ -n "${ANDROID_HOME:-}" && -d "$ANDROID_HOME/build-tools" ]]; then
    apksigner_bin="$(find "$ANDROID_HOME/build-tools" -maxdepth 2 -name apksigner -type f | sort -V | tail -n 1 || true)"
  fi
  if [[ -z "$apksigner_bin" ]]; then
    echo "apksigner not found in PATH or ANDROID_HOME/build-tools." >&2
    return 1
  fi

  local tmp_adb_dir
  tmp_adb_dir="$(mktemp -d)"
  local signed_apk="${tmp_adb_dir}/reader-arm64-release-signed.apk"
  cp "$unsigned_apk" "$signed_apk"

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

  if [[ "$DEBUG_KEY" == true ]]; then
    local debug_ks="${HOME}/.android/debug.keystore"
    if [[ ! -f "$debug_ks" ]]; then
      rm -rf "$tmp_adb_dir"
      echo "Debug keystore not found at $debug_ks; cannot sign local release APK." >&2
      return 1
    fi
    echo "Signing with debug keystore (explicit --debug-key)."
    "$apksigner_bin" sign \
      --ks "$debug_ks" \
      --ks-pass pass:android \
      --key-pass pass:android \
      --ks-key-alias androiddebugkey \
      "$signed_apk"
  elif [[ -n "$ks_path" ]]; then
    ks_path="${ks_path/#\~/$HOME}"
    if [[ ! -f "$ks_path" ]]; then
      rm -rf "$tmp_adb_dir"
      echo "Configured release keystore not found at $ks_path." >&2
      return 1
    fi
    if [[ -z "$ks_alias" || -z "$ks_pass" ]]; then
      rm -rf "$tmp_adb_dir"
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
      "$signed_apk"
  else
    local debug_ks="${HOME}/.android/debug.keystore"
    if [[ ! -f "$debug_ks" ]]; then
      rm -rf "$tmp_adb_dir"
      echo "No release keystore configured and debug keystore not found at $debug_ks." >&2
      return 1
    fi
    echo "WARNING: No release keystore configured; signing with debug.keystore." >&2
    "$apksigner_bin" sign \
      --ks "$debug_ks" \
      --ks-pass pass:android \
      --key-pass pass:android \
      --ks-key-alias androiddebugkey \
      "$signed_apk"
  fi
  "$apksigner_bin" verify --print-certs "$signed_apk" | grep -E "SHA-256|DN:" | head -n 4

  local target_serial="$ADB_SERIAL"
  if [[ -z "$target_serial" ]]; then
    target_serial="$(adb devices | awk 'NR>1 && $2=="device" && $1 !~ /^emulator-/ {print $1; exit}')"
  fi
  if [[ -z "$target_serial" ]]; then
    target_serial="$(adb devices | awk 'NR>1 && $2=="device" {print $1; exit}')"
  fi
  if [[ -z "$target_serial" ]]; then
    rm -rf "$tmp_adb_dir"
    echo "No connected ADB device found." >&2
    return 1
  fi

  echo "Installing signed release APK to ADB device ${target_serial}..."
  adb -s "$target_serial" install -r "$signed_apk"
  adb -s "$target_serial" shell am start -W -n com.linleon.reader/.MainActivity
  rm -rf "$tmp_adb_dir"
  echo "ADB install and launch succeeded on ${target_serial}."
}

if [[ "$LOCAL_ONLY" == true ]]; then
  if [[ "$ADB_INSTALL" == true ]]; then
    install_local_release_via_adb
  fi
  echo "Local-only release completed (skipped git push and GitHub Release)."
  exit 0
fi

# 3. Push current main branch to origin
BRANCH="$(git rev-parse --abbrev-ref HEAD)"
if [[ "$BRANCH" != "main" ]]; then
  echo "Refusing to release from non-main branch '$BRANCH'." >&2
  exit 1
fi

git push origin main
HEAD_SHA="$(git rev-parse HEAD)"

# 4. Check whether all 4 Android signing secrets are configured on GitHub
has_all_signing_secrets() {
  local secrets_out
  secrets_out="$(gh secret list 2>/dev/null || true)"
  for key in ANDROID_KEYSTORE_BASE64 ANDROID_KEYSTORE_PASSWORD ANDROID_KEY_ALIAS ANDROID_KEY_PASSWORD; do
    if ! printf '%s\n' "$secrets_out" | awk '{print $1}' | grep -Fxq "$key"; then
      return 1
    fi
  done
  return 0
}

RELEASE_TAG=""
if has_all_signing_secrets; then
  if [[ "$RELEASE_CHANNEL" == "official" ]]; then
    RELEASE_TAG="v${VERSION}"
  else
    RELEASE_TAG="v${VERSION}-beta"
  fi
  if [[ -n "$(git ls-remote --tags origin "refs/tags/${RELEASE_TAG}" 2>/dev/null)" ]]; then
    echo "Tag ${RELEASE_TAG} already exists on origin. Bump versionName and versionCode in app/build.gradle.kts before cutting a new release." >&2
    exit 1
  fi
  if git rev-parse -q --verify "refs/tags/${RELEASE_TAG}" >/dev/null; then
    LOCAL_TAG_SHA="$(git rev-list -n 1 "$RELEASE_TAG")"
    if [[ "$LOCAL_TAG_SHA" != "$HEAD_SHA" ]]; then
      echo "Tag ${RELEASE_TAG} already exists locally at ${LOCAL_TAG_SHA:0:7}. Bump versionName and versionCode in app/build.gradle.kts before cutting a new release." >&2
      exit 1
    fi
    echo "Tag ${RELEASE_TAG} already exists locally at HEAD; pushing tag to ensure remote is synced."
  else
    git tag -a "$RELEASE_TAG" -m "Reader ${RELEASE_TAG}${SUMMARY:+ - ${SUMMARY}}"
  fi
  git push origin "$RELEASE_TAG"
  echo "Pushed signed ${RELEASE_CHANNEL} release tag ${RELEASE_TAG}; GitHub Actions release.yml will sign and publish reader-${RELEASE_TAG}.apk and reader-${RELEASE_TAG}.aab."
else
  RELEASE_TAG="v${VERSION}-preview"
  TMP_DIR="$(mktemp -d)"
  trap 'rm -rf "$TMP_DIR"' EXIT
  ASSET_ARM64="${TMP_DIR}/reader-v${VERSION}-arm64-v8a-debug.apk"
  ASSET_ARMV7="${TMP_DIR}/reader-v${VERSION}-armeabi-v7a-debug.apk"
  ASSET_UNIVERSAL="${TMP_DIR}/reader-v${VERSION}-universal-debug.apk"
  cp "$APK_ARM64" "$ASSET_ARM64"
  cp "$APK_ARMV7" "$ASSET_ARMV7"
  cp "$APK_UNIVERSAL" "$ASSET_UNIVERSAL"

  NOTES="Installable Android debug APKs for Reader v${VERSION} (commit \`${HEAD_SHA:0:7}\`)."$'\n\n'
  NOTES+="- \`arm64-v8a\`: modern 64-bit Android phones (smallest)"$'\n'
  NOTES+="- \`armeabi-v7a\`: older 32-bit Android devices"$'\n'
  NOTES+="- \`universal\`: unified package for all ABIs including emulators"$'\n\n'
  if [[ -n "$SUMMARY" ]]; then
    NOTES+="${SUMMARY}"$'\n\n'
  fi
  NOTES+="> Note: GitHub signing secrets (\`ANDROID_KEYSTORE_BASE64\`, \`ANDROID_KEYSTORE_PASSWORD\`, \`ANDROID_KEY_ALIAS\`, \`ANDROID_KEY_PASSWORD\`) are not yet configured, so this prerelease attaches directly installable debug-signed APKs. Once those 4 secrets are added, \`scripts/release.sh\` will push a \`v${VERSION}\` tag for signed R8-minified release APKs and AAB via \`.github/workflows/release.yml\`."

  if gh release view "$RELEASE_TAG" >/dev/null 2>&1; then
    gh release upload "$RELEASE_TAG" "$ASSET_ARM64" "$ASSET_ARMV7" "$ASSET_UNIVERSAL" --clobber
    gh release edit "$RELEASE_TAG" --target "$HEAD_SHA" --notes "$NOTES"
  else
    gh release create "$RELEASE_TAG" "$ASSET_ARM64" "$ASSET_ARMV7" "$ASSET_UNIVERSAL" \
      --target "$HEAD_SHA" \
      --title "Reader v${VERSION} (Preview APKs)" \
      --notes "$NOTES" \
      --prerelease
  fi
  echo "Published downloadable preview APK release: ${RELEASE_TAG}"
  gh release view "$RELEASE_TAG" --json url --jq .url
fi

# 5. Optional local R8 build & ADB install after push/release
if [[ "$ADB_INSTALL" == true ]]; then
  install_local_release_via_adb
fi

# 6. Record release metadata for dev-executor CI tracking
if [[ -d ".dev-executor" ]]; then
  NOW_EPOCH="$(date +%s)"
  IS_FIX_JSON="false"
  [[ "$FIX_CI" == true ]] && IS_FIX_JSON="true"
  cat > .dev-executor/last-pushed-release.json <<EOF
{
  "tag": "${RELEASE_TAG}",
  "commit": "${HEAD_SHA}",
  "pushed_at": ${NOW_EPOCH},
  "is_fix_ci": ${IS_FIX_JSON},
  "local_failed": false
}
EOF
fi
