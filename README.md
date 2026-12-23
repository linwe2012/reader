# Reader

An Android reader for EPUB and PDF, currently at Phase 0. The app opens to **Hello Reader**. The library, reading controls, remote sources and audio are planned work.

Read [AGENTS.md](AGENTS.md) for module boundaries and [IMPLEMENTATION_PLAN.md](IMPLEMENTATION_PLAN.md) for Phase 1 and later milestones.

## Build locally

Use JDK 21 and the Android SDK with command-line tools, platform tools, Android platform `platforms;android-37.0` and Build Tools `37.0.0`. Set `JAVA_HOME` and `ANDROID_HOME` to your installations. If you installed OpenJDK and the Android command-line tools through Homebrew on macOS, use the following environment.

```sh
export JAVA_HOME="$(brew --prefix openjdk@21)/libexec/openjdk.jdk/Contents/Home"
export ANDROID_HOME="$(brew --prefix)/share/android-commandlinetools"
export PATH="$JAVA_HOME/bin:$ANDROID_HOME/platform-tools:$ANDROID_HOME/cmdline-tools/latest/bin:$PATH"
```

From the repository root, use the checked-in wrapper. The first build needs network access to download Gradle and dependencies.

```sh
./gradlew :app:assembleDebug
```

The debug-signed APK is at `app/build/outputs/apk/debug/app-debug.apk`. Connect one emulator or test device running Android 8.0 (API 26) or later and launch the app with ADB.

```sh
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -W -n com.linleon.reader/.MainActivity
```

Confirm that **Hello Reader** appears. No accounts, storage permissions or book files are needed.

## Verify Phase 0

```sh
./gradlew ktlintCheck detekt lintDebug testDebugUnitTest :core:model:test :app:assembleDebug
./scripts/verify-gradle-cache.sh
```

The cache script runs the CI tasks, cleans generated build outputs and repeats the same task list. It fails unless Gradle reuses the configuration and restores work from the build cache. Use it for build changes and phase handoff. Use individual tasks for routine edits.

[CI](.github/workflows/ci.yml) runs the checks on GitHub. [Build APK](.github/workflows/build-apk.yml) verifies the debug signature and uploads the APK as a workflow artifact. Debug signing uses the build machine's debug keystore. Release signing and publication belong to Phase 6.
