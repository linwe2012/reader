# Reader agent guide

> **Mandatory execution rule:** Always read `AGENTS.md` before starting any task. Treat every user request as an immediate implementation order—never stop to ask questions, ask for permission, or make suggestions instead of fixing bugs immediately. Do not stop until every requested bug and task is completely fixed and verified (unless the user explicitly asks for a second opinion). **Once you finish a task, always commit and push your changes to GitHub.**

Reader is an Android EPUB and PDF reader. Start with [the phased plan](IMPLEMENTATION_PLAN.md) and [the build instructions](README.md). Work on the requested phase only. If asked to pick up after the initial scaffold, start with Phase 1. A catalog entry or an empty module does not mean a feature exists.

## Module boundaries

The table lists **allowed direct project dependencies**. Add an edge only when used. The same limits apply to imports, including classes available through transitive dependencies.

| Module | May depend on | Owns |
| --- | --- | --- |
| `:app` | All four core and four feature modules | Application, entry activity, navigation, DI bindings, worker registration and integration |
| `:core:model` | None | Plain Kotlin values, repository interfaces and cross-feature contracts |
| `:core:database` | `:core:model` | Room entities, DAOs, migrations, local storage and persistence adapters |
| `:core:network` | `:core:model` | SMB, OPDS, HTTP, credentials and remote transfer adapters |
| `:core:ui` | `:core:model` | Compose theme, tokens and reusable components |
| `:feature:library` | `:core:model`, `:core:ui` | Import flow, library and collections |
| `:feature:reader` | `:core:model`, `:core:ui` | Publication navigation, reading position, bookmarks and reading settings |
| `:feature:sources` | `:core:model`, `:core:ui` | Source profiles, browsing and download actions |
| `:feature:tts` | `:core:model`, `:core:ui` | Speech engines, playback service and listening controls |

- Features never import one another, `:app`, Room or network implementations. Put shared interfaces in `:core:model` and bind implementations in `:app`. Pass book IDs and locator data across boundaries. Keep Android, Compose, Readium, Room and transport types out of model contracts.
- Use MVVM with immutable `UiState`. ViewModels expose read-only state and accept events. Collect state with lifecycle awareness. Keep platform launchers and fragment lifecycles at the UI boundary. A composable must never open a book or query a database while rendering.
- Keep file, publication, database, network and speech work off the main thread. Make long work cancellable. Persist user overrides separately from publisher content. Never change an imported book to store edits. Never log credentials, private URIs or book text.

## UI rules

- Use a flat, single-line top bar. Keep the title on one line with ellipsis and move excess actions to overflow. No stacked subtitles or repeated section descriptions.
- Use compact type and spacing from `:core:ui`. Keep touch targets at least 48 dp, label icon actions for accessibility and check large text. Preserve reading space when controls appear.
- Use semantic light and dark theme tokens for surfaces, content, accents and status. No hardcoded colors in screens, widgets or CSS generators. Resolve reader presets and user-selected colors through the theme layer.
- Never hardcode user-facing UI strings in Compose screens or components. Define every user-facing string in all 5 locales (`values`, `values-zh-rCN`, `values-ja`, `values-fr`, `values-es`) under `core/ui/src/main/res/` with matching format specifiers, load them via `stringResource(...)`, and verify with `./gradlew checkTranslations`. Use `// i18n-ignore` only for genuinely non-translatable symbols or internal debug labels.
- **Segmented controls vs. tabs vs. filter chips:** `QuietSegmentedControl` / `SegmentedButton` is **only** for mutually exclusive setting/form **choices** (e.g., picking a mode or backend value). **Never** use it for **tabbing** between sections/pages or for **filtering** lists. Use `QuietUnderlineTabs` for switching tabs/views and `QuietChoicePill` for filter chips/tags (e.g., All / Translation).
- **Semantic material schema (mandatory for all new/edited surfaces & overlays):** never hand-pick blur radii, refraction caps, window hosts, or raw Material overlays in `feature/` or `app/`. Always choose a semantic `QuietMaterialRole` via `QuietSurface(role, ...)`, `QuietModalDialog(role = ...)`, `QuietModalSheet(role = ...)`, or `QuietPopupMenu(...)` from `core/ui/components/QuietMaterial.kt` / `QuietPopupMenu.kt` (no raw `Dialog(`, `ModalBottomSheet(`, `DropdownMenu(`, or `quietGlassContainerColor(` outside `core/ui`). Never stack Liquid Glass modals over the reader HUD — hide the HUD while a modal sheet/dialog is open and restore it automatically on close (see `effectiveShowHud` in `ReaderScreen.kt`). Run `./scripts/check-material-schema.sh` before committing UI changes.

## Build storage

Small local builds are fine when their generated outputs stay well below 5 GB and the Mac has enough free space. Check free space with `df -h .` and measure module build directories before large changes. If outputs could approach 5 GB or space is tight, use GitHub Actions for builds and debugging. Keep existing local outputs and shared SDK and Gradle caches unless the user requests cleanup.

## Dev executor

`scripts/dev-executor.sh` symlinks to `../../dev-executor/dev-executor.sh`, with defaults in [`.dev-executor.toml`](.dev-executor.toml) and runtime state in gitignored `.dev-executor/`. Check `.dev-executor/capabilities` and `.dev-executor/state` before submitting requests; if missing or `stopped`, ask the user to start `./scripts/dev-executor.sh` from the repository root.

- Use `.dev-executor/readonly/<id>.req` for concurrent read-only checks (`git status/log/diff`, `gh run list/view`, `df`, `du`, `ls`).
- Use `.dev-executor/requests/<id>.req` for sequential commands (`./gradlew`, `verify-gradle-cache.sh`, `adb`, `java`, safe `git` operations) and read results from `.dev-executor/responses/<id>.{state,log}`. Pass `MODEL=<name <email>>` when submitting `git commit`.
- Keep `.req` commands free of shell metacharacters (`;`, `|`, `&`, `` ` ``, `$(`, `>`, `<`). Check live capabilities for release support. Never use `scripts/release.sh` or the release queue for validation. They can push commits, tag and publish.

### Connected test phone & exclusive lock

- Primary debugging/inspection phone: **`redmi-k50`** (`192.168.31.65:46549`, model `22041211AC`, `rubens`, Android 14 / API 34, `arm64-v8a`). Secondary phone: **`redmi-k70`** (`192.168.31.237:41301`, model `23113RKC6C`, `vermeer`). Both aliases are configured in [`.dev-executor.toml`](.dev-executor.toml).
- Before multi-step UI interaction on a shared phone, acquire a timed lease via `.dev-executor/requests/<id>.req` with `OWNER=<your-agent-id>` and `CMD=device-lock redmi-k50 <est_sec> <grace_sec> <reason>` (defaults `300` / `60` s), pass the same `OWNER=` on subsequent `adb -s redmi-k50 ...` requests, and release with `CMD=device-unlock redmi-k50` when done. If another agent or the user holds the lock, `dev-executor` returns `EXIT_CODE=75` with `WAIT_SECONDS`, `EST_UNTIL`, `IN_GRACE`, and `EXPIRES_AT`—sleep for `WAIT_SECONDS` instead of polling every minute. Use `.dev-executor/readonly/` for non-destructive `device-status`, `logcat -d`, and `dumpsys` checks.

## How to validate Reader

### Establish what you are testing

- Record the commit, branch and working changes with `git rev-parse HEAD` and `git status --short --branch`. Include untracked source files in the review. For a published APK, compare its tag and checksum with the build under test. A green run for another commit says nothing about local changes.
- For each requested outcome, name a user action, the expected result and the observation that would reveal a failure. Trace the action from the screen through the ViewModel to storage, the navigator or the service. For a missing format, check the picker MIME filter, `BookFormat`, folder import and parser separately.
- During a review, preserve the checkout. Put diagnostic changes and extra regression tests in a disposable copy of the version under review, including relevant uncommitted changes. Reproduce the original failure first. Label results from a modified copy separately. If asked to fix the issue, rerun the same failing case after the fix.

### Pick the smallest useful automated check

Use one command per executor request with a fresh ID. Wait for the matching response to finish and check its exit code and log. For example, to exercise just the HTTP resume test, submit this line to the sequential queue.

```sh
./gradlew :core:network:testDebugUnitTest --tests com.linleon.reader.core.network.OpdsAndSmbNetworkTest.restartsCleanlyWhenHttp206OmitsContentRangeHeader --rerun
```

- Use `:core:model:test` for plain Kotlin and `:feature:reader:testDebugUnitTest` or the equivalent for an Android module. The wrapper supports `--rerun` after a specific task for a fresh result without rebuilding every dependency.
- To run an extra test in a scratch copy, add `-p /absolute/path/to/copy` immediately after `./gradlew` and supply the new test's fully qualified name after `--tests`. Inspect the reports in that copy.
- Check the matching XML in the module's `build/test-results/<task>/` for failures, errors and skipped tests. Check Android lint reports in each affected module's `build/reports/lint-results-debug.txt`. A successful Gradle exit can still leave warnings or tasks with no tests.

Reserve this wider check for a requested full validation or a change spanning the app, libraries and release packaging. Skip tests if the user requests that.

```sh
./gradlew ktlintCheck detekt lintDebug :core:model:test --rerun testDebugUnitTest --rerun :app:assembleDebug :app:bundleRelease --warning-mode fail
```

### Verify the installed app

Use a disposable emulator and synthetic books. Record the Android API level and build variant. Use `adb devices` to select the target and replace `emulator-5582` below with its serial. Wait for boot completion (`1`). Use `./gradlew :app:assembleDebug` if the current APK is missing or stale.

```sh
adb devices
adb -s emulator-5582 shell getprop sys.boot_completed
adb -s emulator-5582 shell getprop ro.build.version.sdk
adb -s emulator-5582 install -r app/build/outputs/apk/debug/app-debug.apk
adb -s emulator-5582 shell am start -W -n com.linleon.reader/.MainActivity
adb -s emulator-5582 exec-out uiautomator dump /dev/tty
adb -s emulator-5582 logcat -b crash -d -t 80
```

Verify that the library stays visible and responds to input. `Status: ok` can precede a startup crash. Match any crash to the package, timestamp and first relevant app frame.

For a visual check, capture the screen, pull the image into scratch space and open it. Use distinct filenames for before and after. Compare visible text, controls and system bars. A changed screenshot hash alone cannot prove the page moved.

```sh
adb -s emulator-5582 shell screencap -p /sdcard/reader-check.png
adb -s emulator-5582 pull /sdcard/reader-check.png /tmp/reader-check.png
```

### Profiling & frame diagnostics

- Available **on-device** via `adb -s <serial> shell ...` (sequential queue `.dev-executor/requests/`, acquire `device-lock` first for interactive runs): `perfetto`, `simpleperf` (CPU sampling for Kotlin and native Rust `libreader_ir.so`), `atrace`, `dumpsys gfxinfo com.linleon.reader framestats`, `dumpsys meminfo com.linleon.reader`, `dumpsys cpuinfo`, `dumpsys batterystats`, `am start -W`, and `am profile start/stop`.
- Available **on-host** in `dev-executor`'s allowlist: `hprof-conv`, `sqlite3`, `simpleperf` (auto-resolved from `$ANDROID_NDK_HOME/simpleperf/bin/`), plus NDK Python scripts under `$ANDROID_NDK_HOME/simpleperf/` (`app_profiler.py`, `report.py`, `report_html.py`, `inferno.sh`, `pprof_proto_generator.py`). Pulled `.perfetto-trace` files open in https://ui.perfetto.dev.
- Reusable cold-launch & framestats helper: `python3 scripts/profile_cold_launch.py --serial redmi-k50 --runs 2 --wake` (accepts `[devices]` aliases, `ANDROID_SERIAL`, or auto-detect; logs `am start -W`, `ColdLaunchPerf`, `Choreographer`, and `gfxinfo framestats` percentiles). Do not commit one-off scratch scripts with hardcoded IP:ports or mDNS serials—keep those under gitignored `.dev-executor/` or generalize them into `scripts/`.

### Reproduce the relevant behavior

| Area | Procedure and evidence |
| --- | --- |
| Import and resume | Push a multi-chapter EPUB with numbered paragraphs and a multi-page PDF to `/sdcard/Download/`. Import through the actual Android picker. Open each and confirm body text renders. Move to a known passage, press Home, run `adb -s emulator-5582 shell am force-stop com.linleon.reader`, relaunch and reopen. Compare the paragraph or PDF page with the saved location. |
| Gestures and layout | Confirm **Horizontal pages** is selected. Swipe across the middle of the page, then test edge taps separately. Switch to **Continuous scroll** and drag vertically. Compare numbered passages before and after each input. Check that mode and font changes preserve the passage and that system bars do not cover text. |
| Downloads | Use MockWebServer or a fake SMB provider. Interrupt a transfer, retain the partial file, then change the source. Try a missing or incorrect range, changed validator and unknown total. Require a clean restart or safe rejection when completeness cannot be proven. Compare the final bytes to the full reference payload and check that a partial book never becomes local. |
| Speech | Check for an installed TTS service and a compatible voice pack. Verify actual audible output, sentence tracking and background controls. For neural voices, test offline with the real model. A fake engine, class lookup or packaged native library proves only that part of the path. |
| Release build | When relevant, run `./gradlew :app:assembleRelease --warning-mode fail`. Verify the APK signature with `apksigner verify`. If unsigned, sign a separate copy with a local test key and install it on the emulator. Repeat the relevant smoke checks on the minified build. Distinguish test signing from production signing and AAB creation from installation. |

**Example regression** — Start with the first ten bytes of a known 20-byte book. Leave the expected size, checksum and validators unset in the client. Return HTTP 206 with `Content-Range: bytes 10-14/*` and five incorrect bytes. Offer the complete book via HTTP 200 on retry. Fail if Reader accepts the 15-byte result as complete. This case exercises a different path from a missing `Content-Range` header.

### Report the evidence

Lead with reproducible failures and their impact. Give the revision, build variant, device, steps, expected and actual behavior, and relevant file and line. Separate existing test results from extra diagnostic tests, device observations, code-review findings and anything unverified. Link focused logs, screenshots or a regression patch with private data removed. Keep existing build outputs and clean up only temporary resources created for the review.

## Before handing off

1. Identify the requested observable result and the smallest check that would catch a failure. Review the current diff and preserve unrelated edits.
2. Use the wrapper, Kotlin DSL and `gradle/libs.versions.toml`. Avoid dynamic versions, unused runtime dependencies and machine-specific paths. Keep configuration and build caches enabled. Avoid task actions that capture Gradle project objects or read undeclared inputs.
3. Run focused checks for the changed modules and the phase gate when completing a phase. For build changes, repeat the cache check in the README. Fix warnings and cache problems at the source. Do not weaken checks, add blanket suppressions or commit generated outputs, keys, credentials or local SDK settings.
4. For UI work, launch the changed state and inspect a screenshot in relevant themes and sizes. For instruction changes, try the documented workflow. Report the artifact, checks run, any unverified result and the next unfinished step. Update the plan's handoff when a phase closes.
5. **Never stop to wait for confirmation or an ongoing release:** treat every user request as an immediate implementation order—never pause to ask for permission or confirmation before implementing fixes, redesigns, or features unless the user explicitly asks for a second opinion. Do not wait for an in-flight CI/release workflow to finish before starting the next change.
6. **Always commit and push completed work to GitHub:** once a task or fix is finished and verified, always commit the changes and push them to `origin/main` (include `Co-authored-by: Gemini` / `MODEL=` via `.dev-executor`).
7. **Always tag a new release when pushing changes:** bump `versionCode` and `versionName` in `app/build.gradle.kts` and run `./scripts/release.sh` (or push the new tag and GitHub Release directly). When all four Android signing secrets are configured, push `v<version>-beta` (no trailing `.N` suffix; e.g. `v0.2.109-beta`, bumping `versionName` and `versionCode` on every beta release) for beta pre-releases or `v<version>` for stable releases so `.github/workflows/release.yml` signs and publishes the release APKs and AAB; otherwise publish `v<version>-preview` with the split debug APKs (`arm64-v8a`, `armeabi-v7a`, `universal`). Never reuse an existing release tag for new commits.
