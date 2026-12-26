#!/usr/bin/env bash
set -euo pipefail

tasks=(
  ktlintCheck
  detekt
  checkTranslations
  lintDebug
  testDebugUnitTest
  :core:model:test
  :app:assembleDebug
)
gradle_args=(--no-daemon --build-cache --configuration-cache)
first_log="${RUNNER_TEMP:-/tmp}/gradle-ci-first.log"
warm_log="${RUNNER_TEMP:-/tmp}/gradle-ci-warm.log"

./gradlew "${gradle_args[@]}" "${tasks[@]}" 2>&1 | tee "$first_log"
# Removing task outputs keeps the Gradle user-home build cache intact, so a
# repeated equivalent graph must reuse the configuration entry and cached outputs.
./gradlew "${gradle_args[@]}" clean
./gradlew "${gradle_args[@]}" "${tasks[@]}" 2>&1 | tee "$warm_log"

if ! grep -Eq 'Reusing configuration cache\.' "$warm_log"; then
  echo 'Expected the warm invocation to reuse the configuration cache.' >&2
  exit 1
fi
if ! grep -q 'FROM-CACHE' "$warm_log"; then
  echo 'Expected the warm invocation to restore at least one task FROM-CACHE.' >&2
  exit 1
fi
