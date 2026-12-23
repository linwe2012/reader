# Reader agent guide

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

## Build storage

Small local builds are fine when their generated outputs stay well below 5 GB and the Mac has enough free space. Check free space with `df -h .` and measure module build directories before large changes. If outputs could approach 5 GB or space is tight, use GitHub Actions for builds and debugging. Keep existing local outputs and shared SDK and Gradle caches unless the user requests cleanup.

## Before handing off

1. Identify the requested observable result and the smallest check that would catch a failure. Review the current diff and preserve unrelated edits.
2. Use the wrapper, Kotlin DSL and `gradle/libs.versions.toml`. Avoid dynamic versions, unused runtime dependencies and machine-specific paths. Keep configuration and build caches enabled. Avoid task actions that capture Gradle project objects or read undeclared inputs.
3. Run focused checks for the changed modules and the phase gate when completing a phase. For build changes, repeat the cache check in the README. Fix warnings and cache problems at the source. Do not weaken checks, add blanket suppressions or commit generated outputs, keys, credentials or local SDK settings.
4. For UI work, launch the changed state and inspect a screenshot in relevant themes and sizes. For instruction changes, try the documented workflow. Report the artifact, checks run, any unverified result and the next unfinished step. Update the plan's handoff when a phase closes. Stop before the next phase unless asked to continue.
