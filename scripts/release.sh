#!/usr/bin/env bash
set -euo pipefail

./gradlew --no-daemon --build-cache --configuration-cache \
  ktlintCheck \
  detekt \
  lintDebug \
  :core:model:test \
  testDebugUnitTest \
  :app:assembleDebug \
  :app:bundleRelease

echo "Release verification complete."
ls -lh app/build/outputs/apk/debug/app-debug.apk app/build/outputs/bundle/release/app-release.aab
