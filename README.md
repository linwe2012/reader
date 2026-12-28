# Reader

Reader is an Android app for EPUB and PDF. Import a book or folder, organize your library into collections and pick up where you left off.

- [Feature list](FEATURES.md) covers the current library, reader, display settings, remote sources and speech controls.
- [Roadmap](ROADMAP.md) covers upcoming reading controls, TXT and Markdown, chapter detection, local scanning and language tools.
- [Implementation plan](IMPLEMENTATION_PLAN.md) records the original six development phases and project setup. [AGENTS.md](AGENTS.md) describes the module boundaries and contribution workflow.
- [Book cover materials](docs/book-materials/README.md) documents the offline material study and Android integration guidance.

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

On a fresh install, confirm that the library opens. Choose **Import EPUB or PDF**, select a book and open it. Turn a page, close the app and reopen the book to check that Reader remembers the passage.

## Dev executor

For sandboxed agent runs, `scripts/dev-executor.sh` symlinks to the sibling `../dev-executor` checkout and uses [`.dev-executor.toml`](.dev-executor.toml) (`allow_all = false`, `allow_release = false`). Start it from the repository root so relative `./gradlew` resolves:

```sh
./scripts/dev-executor.sh
```

Export `JAVA_HOME`, `ANDROID_HOME`, and `PATH` in the same shell before starting if Gradle or `adb` needs them. Runtime queues and logs live under `.dev-executor/` (gitignored). Pass `-A` only if you want unrestricted shell commands in the sequential and background queues. Automated release manifests (`.dev-executor/releases/`) stay disabled until Phase 6 adds `scripts/release.sh` (and `dev-executor-ci.py` currently polls `build.yml`, whereas this repo uses `ci.yml` and `build-apk.yml`).

## Verify the build

```sh
./gradlew ktlintCheck detekt lintDebug testDebugUnitTest :core:model:test :app:assembleDebug
./scripts/verify-gradle-cache.sh
```

The cache script runs the CI tasks, cleans generated build outputs and repeats the same task list. It fails unless Gradle reuses the configuration and restores work from the build cache. Use it for build changes and phase handoff. Use individual tasks for routine edits.

[CI](.github/workflows/ci.yml) runs the checks on GitHub. [Build APK](.github/workflows/build-apk.yml) verifies the debug signature and uploads the APK as a workflow artifact. Debug signing uses the build machine's debug keystore. The separate [release workflow](.github/workflows/release.yml) handles release signing and publication.

## Releases and versioning

Increment both `versionCode` and `versionName` in `app/build.gradle.kts` before every release, and never reuse an existing release tag for new commits.

- **Beta releases (default):** Tag as `v<version>-beta` with no trailing `.N` suffix (for example, `v0.2.109-beta`, `v0.2.110-beta`), bumping `versionName` and `versionCode` on each beta release:

  ```sh
  ./scripts/release.sh --beta -m "Release summary"
  ```

- **Stable releases:** Tag as `v<version>` (for example, `v0.2.109`):

  ```sh
  ./scripts/release.sh --official -m "Release summary"
  ```

[release.yml](.github/workflows/release.yml) signs and publishes the release APKs and AAB whenever a `v*` tag is pushed, marking `*-beta*` tags as pre-releases.
