#!/usr/bin/env bash
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$REPO_ROOT"

MODEL=""
SUMMARY=""
VERSION=""
LOCAL_ONLY=false
FIX_CI=false
EXPEDITE=false
NOW_MODE=false
NO_COMPACT=false
FILES=()

usage() {
  cat <<'EOF'
Usage: scripts/release.sh [options] [version]

Options:
  --model <name <email>>   Co-authored-by model attribution for commits
  -m, --message <summary>  Commit / release summary
  --files <path...>        Stage and commit only the listed paths before releasing
  --local                  Run local verification and build only (no push or GitHub release)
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
./gradlew --no-daemon --build-cache --configuration-cache \
  ktlintCheck \
  detekt \
  lintDebug \
  :core:model:test \
  testDebugUnitTest \
  :app:assembleDebug

# Build AAB separately with ABI APK splits disabled (AGP restriction with resource shrinking)
./gradlew --no-daemon --build-cache --configuration-cache \
  -PenableAbiSplits=false \
  :app:bundleRelease

APK_ARM64="app/build/outputs/apk/debug/app-arm64-v8a-debug.apk"
APK_ARMV7="app/build/outputs/apk/debug/app-armeabi-v7a-debug.apk"
APK_UNIVERSAL="app/build/outputs/apk/debug/app-universal-debug.apk"
AAB_RELEASE="app/build/outputs/bundle/release/app-release.aab"

test -s "$APK_ARM64"
test -s "$APK_ARMV7"
test -s "$APK_UNIVERSAL"
test -s "$AAB_RELEASE"

echo "Release verification complete."
ls -lh "$APK_ARM64" "$APK_ARMV7" "$APK_UNIVERSAL" "$AAB_RELEASE"

if [[ "$LOCAL_ONLY" == true ]]; then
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
  RELEASE_TAG="v${VERSION}"
  if git rev-parse -q --verify "refs/tags/${RELEASE_TAG}" >/dev/null; then
    echo "Tag ${RELEASE_TAG} already exists locally; pushing tag to ensure remote is synced."
  else
    git tag -a "$RELEASE_TAG" -m "Reader ${RELEASE_TAG}${SUMMARY:+ - ${SUMMARY}}"
  fi
  git push origin "$RELEASE_TAG"
  echo "Pushed signed release tag ${RELEASE_TAG}; GitHub Actions release.yml will sign and publish reader-${RELEASE_TAG}.apk and reader-${RELEASE_TAG}.aab."
else
  RELEASE_TAG="preview-v${VERSION}"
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

# 5. Record release metadata for dev-executor CI tracking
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
