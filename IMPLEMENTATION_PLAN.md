# Reader implementation plan

**Handoff** — Phases 1 through 6 and all emulator/audit findings are implemented and verified across all nine Gradle modules (`:core:model`, `:core:database`, `:core:ui`, `:core:network`, `:feature:library`, `:feature:reader`, `:feature:sources`, `:feature:tts`, `:app`). All automated verification gates pass with zero warnings: `./gradlew ktlintCheck detekt lintDebug :core:model:test testDebugUnitTest :app:assembleDebug :app:bundleRelease` (28/28 unit tests passing, 0 detekt smells, 0 ktlint errors, 0 Android lint errors/warnings across app and all library modules, R8-minified release AAB) and `./scripts/verify-gradle-cache.sh` (configuration cache reuse + 182 `FROM-CACHE` tasks after `clean`). Room schema v1 is exported to `core/database/schemas/com.linleon.reader.core.database.ReaderDatabase/1.json`. Remaining items are manual physical-device / Play Console checks: on-device emulator/device re-verification of startup/EPUB/PDF/TTS playback, installing an offline Sherpa-ONNX Piper/Kokoro voice pack + native runtime for offline neural TTS, configuring upload keystore + `PLAY_SERVICE_ACCOUNT_JSON` secrets in GitHub Actions, GitHub Pages activation for `docs/`, and Play Console Data Safety / closed-testing review.

Follow [AGENTS.md](AGENTS.md) for dependency limits. Each phase produces an installable debug APK through the [build workflow](.github/workflows/build-apk.yml). Add the phase's automated checks to CI as the corresponding code lands. Keep the previous gates passing. Record the tested build and unresolved issues before advancing.

## Phase 0 · Build and guardrails

**Outcome** — A clean checkout can build a signed debug APK that opens to “Hello Reader”.

1. Create the Kotlin DSL build, Gradle wrapper, version catalog and nine modules. Wire only the dependencies needed for the shell. Reserve versions for later libraries in the catalog.
2. Establish the Compose theme, launch screen, project boundaries, formatting and static analysis. Keep feature modules empty.
3. Add cached pull-request checks and a separate debug APK workflow. Keep signing local to the debug build.

**Gate** — Run ktlint, detekt, Android lint, JVM tests and debug assembly with no warnings. Verify the signature, launch the APK and confirm the greeting. Repeat an identical build after removing build outputs and require both configuration reuse and tasks restored from the build cache. See [README.md](README.md) for commands. Confirm the hosted jobs and downloadable artifact on the first GitHub run.

## Phase 1 · Local library and collections

**Outcome** — The APK imports EPUB and PDF files or a folder, shows them after restart and lets the user organize books without altering originals.

1. In `:core:model` define stable book identity, library contracts and download states. In `:core:database` add Room with KSP, exported schemas and DAOs. Include `BookEntity` with source type, URI or remote path, title/author/cover overrides, download state and last-opened time. Add `CollectionEntity`, `BookCollectionCrossRef`, `BookmarkEntity` and `ReadingProgressEntity` with serialized Readium Locator JSON. Wire repositories in `:app` using Hilt.
2. In `:feature:library` support Storage Access Framework file and folder picking. Persist granted URI access, deduplicate reimports and handle revoked access. Use Readium AssetRetriever and PublicationOpener to read metadata and cache covers off the main thread. Preserve overrides on refresh.
3. Replace the greeting with a searchable, sortable library. Add collection chips, grid/list switch, local/remote badges and long-press actions for editing metadata, assigning collections and removing a library entry. Removal must preserve the source file.

**Gate** — Test schema export, override persistence, many-to-many membership, ordering and reimport. Run headless Compose tests for empty, loading, populated, filtered and error states. On a device import one EPUB and one PDF, rename and assign a book, restart and reopen the library. Confirm both originals remain intact.

## Phase 2 · Reading, position and bookmarks

**Requires Phase 1.** The APK opens a local book, switches reading modes and resumes at the same passage.

1. Host Readium EPUB and PDF navigators inside `:feature:reader`. Confirm capabilities against the pinned toolkit for each format. Implement continuous vertical scrolling with adjacent chapter prefetch and horizontal pagination with animated turns, tap zones, swipes and volume keys where supported.
2. Observe locators, debounce ordinary writes and flush the final position on pause. Restore after restart, mode changes and font resizing. Preserve a text anchor for reflowable content and a page position for fixed-layout content.
3. Add a center-tap overlay, contents drawer, scrubber, bookmark toggle and manager, quick collection assignment and image tap-to-zoom.

**Gate** — Test Locator serialization, lifecycle flushes, tap-zone boundaries and bookmark CRUD with in-memory Room. Switch modes, resize text and cold-start at a known passage. Verify page restoration separately for PDF.

## Phase 3 · Typography, themes and layout

**Requires Phase 2.** The APK previews settings on the open book and retains them across restarts.

1. Store typed settings with DataStore. Map to Readium EPUB preferences and use scoped CSS for unsupported settings. Respect publisher styling unless the user enables overrides. Keep fixed-layout controls appropriate to the format.
2. Add Light, Warm Sepia, Dark Gray and OLED True Black, custom text/background hex values and left-edge brightness gestures. Import TTF, OTF and WOFF2 through SAF into private font storage. Escape font references and support size, variable weight 100–900 and static fallbacks.
3. Add line, paragraph and letter spacing, independent horizontal/vertical margins, left/justified/center/right alignment, hyphenation and two-column landscape layout. Keep the book visible behind a compact translucent sheet with Theme, Font, Layout and Navigation tabs.

**Gate** — Parameterize preference and CSS tests over supported settings and combinations, including escaping, override precedence and fallbacks. Use Roborazzi snapshots for the sheet in light, dark, portrait and landscape states. Check that live adjustment keeps the current passage visible.

## Phase 4 · NAS, Calibre and resumable downloads

**Requires the Phase 1 library and Phase 2 reader.** The APK browses remote catalogs and downloads a verified local copy that opens offline.

1. In `:core:network` add editable SMB2/3 profiles, lazy share browsing and chunked reads. Protect passwords with Android Keystore-backed encryption. Support OPDS 1.2 Atom and 2.0 JSON, pagination, authentication, author/tag/series browsing and Calibre Content Server search.
2. Introduce a WorkManager `DownloadBookWorker` with foreground progress, pause/resume, retries and partial-file handling. Persist `REMOTE_ONLY → QUEUED → DOWNLOADING → LOCAL`. Verify size and available checksums before promoting the file. Handle changed sources and servers without range support safely.
3. In `:feature:sources` expose profiles, browsing and download state. Route library and in-reader download actions for remote books and series through the same contract.

**Gate** — Exercise XML/JSON, pagination, auth and interrupted downloads with MockWebServer. Mock SMB reconnects and test worker retries, cleanup and state transitions. Interrupt a transfer, resume it and open the result in airplane mode.

## Phase 5 · Speech and offline listening

**Requires the Phase 2 locator contract.** The APK speaks a book, highlights the current sentence and keeps playing with the screen locked.

1. In `:feature:tts` start with Readium media TTS and Android TextToSpeech. Map sentences to locators, follow speech in both reading modes and add voice, speed, pitch and sleep timer controls.
2. Add a Media3 MediaSessionService with audio focus, notification, lock-screen and Bluetooth play/pause/skip controls. Verify interruption and resume before adding another engine.
3. Add swappable offline Sherpa-ONNX synthesis and downloadable Piper or Kokoro-82M packs in private storage. Keep weights out of the base APK. Treat chaptered M4B export through a background worker as optional follow-up work.

**Gate** — Test utterance chunking, sentence-to-locator mapping, timer expiry and playback transitions. Verify system speech, lock-screen playback and offline speech with an installed pack. If export is included, check chapter order and playback in a separate player.

## Phase 6 · Release and Play readiness

**Requires completed shipping features.** Produce a smoke-tested minified build and a signed Android App Bundle for an approved release.

1. Enable R8 and resource shrinking. Add narrow rules for Readium, Room, the selected SMB client and Sherpa-ONNX JNI. Compare artifact sizes and smoke-test all shipping paths on a release build.
2. Add `.github/workflows/release.yml` for `v*` tags. Load the upload key from GitHub Secrets, sign and verify the AAB, and keep optional Google Play internal-track submission behind explicit release approval.
3. Audit actual data handling and third-party SDKs before drafting the privacy policy and Data Safety answers. Prepare GitHub Pages hosting. Check the account's current Play Console eligibility and closed-testing requirements before scheduling testers or publishing.

**Gate** — Validate the release bundle and signature, test an install generated from it and exercise the workflow without publishing. Record the Play Console checks and approvals separately. Do not claim zero third-party collection without confirming it.
