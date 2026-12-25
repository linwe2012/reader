# Offline dictionaries for Reader

**Proposed implementation plan · Local baseline `4ef4595`, v0.2.37**

A reader imports a dictionary once, selects a word in a book, taps **Define** and sees an offline explanation. Closing the result returns to the same passage. Replacing a dictionary must never leave the reader without the last working copy.

This document describes work to implement. Phase numbers are local to this plan, which expands [roadmap phase 11](../../ROADMAP.md#phase-11-language-and-lookup-tools). Follow [AGENTS.md](../../AGENTS.md) and the [build instructions](../../README.md). Pick one phase, read its dependencies and stop at its acceptance check unless assigned more.

## Delivery order

| Phase | Depends on | Deliverable | Completion signal |
| --- | --- | --- | --- |
| [0](#phase-0) | Current checkout | MDict feasibility decision and reference fixtures | A real Android lookup, or a documented blocker and fallback path |
| [1](#phase-1) | Current checkout | Shared lookup contract with the existing Go pack | Built-in lookup and playback still work after the refactor |
| [2](#phase-2) | 1 | Persistent catalog, import pipeline and disk indexes | Restart, cancellation and replacement tests pass |
| [3](#phase-3) | 2 | Manager, combined results and Reader JSON imports | A second dictionary survives restart and can be removed |
| [4](#phase-4) | 0 approved, 3 | MDict MDX definitions | A real bilingual dictionary works in airplane mode |
| [5](#phase-5) | 4 | MDD images and limited rich text | Bundled image displays offline, missing media leaves usable text |
| [6](#phase-6) | 3 | CSV and TSV | An exported vocabulary list works, including quoted fields |
| [7](#phase-7) | 3 | StarDict | Uncompressed and dictzip fixtures agree |
| [8](#phase-8) | 3 | Yomitan | A Japanese term resolves by written form and reading |
| [9](#phase-9) | 3 | Lingvo DSL | Headwords and aliases reach the correct article |
| [10](#phase-10) | Each candidate release | Reliability, accessibility and compatibility report | Only verified capabilities appear in the picker and documentation |

**Recommended first release** — Complete 0–4 and run 10 on that subset. Add phase 5 if images are essential for the first dictionaries. If MDict fails evaluation, ship 3 plus 6 or 7 after their checks. Phases 6–9 are independent once the shared pipeline works.

**Planning checkpoints** — Budget one to two engineering days for the compatibility experiment and re-estimate from its evidence. The first MDict release also needs the shared catalog, import UI, query state, failure recovery and release checks. Treat the earlier parser integration estimate as covering only a subset of that work. Track those items separately from each later adapter.

Here MDict means `.mdx` definitions and optional `.mdd` resources. Microsoft Access `.mdb` databases are outside this project. Defer cloud catalogs, arbitrary HTML execution, external dictionary scripting, protected files, OCR, inflection engines and fuzzy matching. An imported definition is never sent to a translation service automatically.

## Baseline and boundaries

| Where to start | What exists | Change to make |
| --- | --- | --- |
| [CustomDictionary.kt](../../core/model/src/main/kotlin/com/linleon/reader/model/CustomDictionary.kt) | Domain objects, registry, normalized aliases and Go snapshots | Preserve small-pack behavior. Separate query results from a fully materialized pack. |
| [CustomDictionaryStore](../../feature/reader/src/main/kotlin/com/linleon/reader/feature/reader/lookup/custom/CustomDictionaryStore.kt) and [parser](../../feature/reader/src/main/kotlin/com/linleon/reader/feature/reader/lookup/custom/DictionaryPackParser.kt) | Bundled asset discovery, in-memory registration, plain or gzip JSON and a 4 MiB decoded limit | Move reusable parsing and loading behind a shared repository. In-memory registration alone cannot restore imports. |
| [Lookup dialog](../../feature/reader/src/main/kotlin/com/linleon/reader/feature/reader/lookup/TextLookupDialogs.kt) and [native card](../../feature/reader/src/main/kotlin/com/linleon/reader/feature/reader/lookup/custom/DictionaryEntryCard.kt) | Definition, Go suggestions, card, external dictionary, offline and opt-in online translation | Keep one dialog. Add ranked results, source selection and safe generic definitions. |
| [SettingsScreen](../../feature/library/src/main/kotlin/com/linleon/reader/feature/library/SettingsScreen.kt) and [MainActivity](../../app/src/main/java/com/linleon/reader/MainActivity.kt) | Settings entry points, navigation and document launchers | Add one manager destination reachable from both Settings render paths. |
| [ReaderDatabase](../../core/database/src/main/kotlin/com/linleon/reader/core/database/ReaderDatabase.kt), [AppModule](../../app/src/main/java/com/linleon/reader/di/AppModule.kt) and [backup manager](../../core/database/src/main/kotlin/com/linleon/reader/core/database/backup/RoomAppDataBackupManager.kt) | Room v4, dependency bindings and explicit portable backup | Add catalog and job metadata, wire migration and define dictionary exclusions. |

The [Go source pack](go_dictionary.json) has 116 entries at this revision, including 88 boards and 28 text entries. The introductory count in the [authoring guide](GO_TERMINOLOGY_GUIDE.md) describes its earlier starter set. Check the actual asset, source and checklist together. Avoid hard-coding this count in production or tests.

## Architecture decisions

1. **Share the import pipeline and result format.** Each adapter recognizes one source format, validates it, enumerates searchable forms and supplies a way to read one article. A second format must not require another screen or query implementation.
2. **Keep the catalog small.** Room stores identity, ordering, status and the active generation. Large word indexes and article data live in app-private files per dictionary. An index can be rebuilt without migrating millions of rows in the book database.
3. **Use native rendering.** Convert definitions to a limited block model. Retain interactive Go boards in the existing Compose renderer. A format adapter never supplies executable content, CSS, Android intents, renderer code or navigation destinations.
4. **Use a private snapshot.** Import through the Android document picker, copy only the chosen components, then complete lookup from private storage. Moving or deleting the original file cannot break a completed import. The tradeoff is additional device storage. Show the estimated and actual size.
5. **Keep supported formats explicit.** Each format declares its tested variants, media support, required companions and limits. Unsupported content produces an actionable message. Never present an empty definition as successful compatibility.

### Ownership within the nine-module project

| Module | Proposed responsibility |
| --- | --- |
| `:core:model` | Plain Kotlin IDs, catalog summaries, query and result values, import progress, typed errors and repository contracts. Leave Android URI, Room, stream handles and parser library objects outside this module. |
| `:core:database` | Room catalog and DAOs, private file staging, format adapters, import coordinator, index builder, article and resource readers, bounded caches. Place shared JSON parsing here after moving its tests. Use separate packages for adapters and storage. |
| `:feature:library` | Dictionary manager screen and ViewModel, source selection, companion review, progress, ordering, replacement and deletion. Follow the [existing picker patterns](../../feature/library/src/main/kotlin/com/linleon/reader/feature/library/importer/SafBookImporter.kt) without registering dictionary files as books. |
| `:feature:reader` | Query state, results, playback, internal links and return to the book. Collect immutable state with lifecycle awareness. No DAO or file access in composables. |
| `:app` | Navigation and launcher coordination, Hilt bindings, persistent work registration, asset packaging and migration registration. |
| `:core:ui` | Only genuinely shared, themed controls. Use existing tokens and touch targets. |

Keep existing dependency directions. A separate parser module is optional future work if isolation warrants revisiting the module graph. Avoid introducing a feature-to-feature dependency or adding a runtime dependency for an unselected parser.

### Proposed contracts

| Contract | Information and behavior |
| --- | --- |
| `DictionarySummary` | App-generated ID, display name, origin, format, language hints, enabled flag, sort order, active generation, entry count, local bytes and availability. |
| `DictionaryCatalog` | Observe summaries, enable, reorder atomically, remove or replace by stable ID. A built-in pack may be disabled and reordered, never deleted. |
| `DictionaryImporter` | Inspect selected components, return a preview and warnings, start a job, observe progress, cancel, retry or discard. Use a private staging ID across layers. |
| `DictionaryAdapter` | Probe bounded headers, declare required companions, validate, stream entries to an index sink, resolve one article and optionally open a local resource. Keep this interface internal to the implementation. |
| `DictionaryLookup` | Query enabled dictionaries by selected text and optional language hint. Return ranked groups, match kind, count and opaque article references. Fetch bodies only for displayed entries. |
| `ArticleRef` | Dictionary ID, generation ID and local entry ID. A reference is valid only for that generation. |
| `DefinitionBlock` | Paragraph, emphasis, list, reading, example, local image reference, internal headword link or native Reader visual. Include plain text fallback and source attribution where supplied. |
| `DictionaryProblem` | Machine-readable category plus safe context such as a component type or row number. Localize messages at the UI boundary. Never include selection text or raw file paths in logs. |

<a id="phase-0"></a>
## Phase 0 — Prove MDict compatibility first

**Goal** — Decide which parser Reader can actually ship. Keep the experiment in a disposable branch or scratch copy. Production stays free of candidate dependencies until the decision is supported.

| Candidate | Reason to evaluate | Decision risk |
| --- | --- | --- |
| [KnIfER/mdict-java](https://github.com/KnIfER/mdict-java) | Java, MDX and MDD, [Android usage](https://github.com/KnIfER/PlainDictionaryAPP) | The [README](https://github.com/KnIfER/mdict-java#readme) describes a package-specific Apache 2.0 scope and the [repository license](https://github.com/KnIfER/mdict-java/blob/master/License.txt) is GPLv3. Verify every required file, bundled library and transitive import before adopting. |
| [mdict4j](https://central.sonatype.com/artifact/io.github.eb4j/mdict4j) | Published Java artifact, convenient comparison | Maven metadata lists GPLv3. Establish Android compatibility, distribution suitability and actual MDD coverage separately. |
| [dictlab/mdict-cpp](https://github.com/dictlab/mdict-cpp) | BSD-3-Clause project with resource support | Requires an Android NDK build, JNI, native memory checks and coverage of packaged ABIs. Evaluate only if the Java options fail. |

1. Record the exact candidate revision, artifact source, license and notices, dependencies, supported variants and minimum Android constraints. Check whether Reader can distribute the proposed combination. Escalate unclear licensing for review. A published artifact or working desktop demo alone is insufficient.
2. Build a fixture manifest with origin, distribution permission, size, expected headwords, senses, alias target and one known image. Include a small synthetic bilingual dictionary, a legally available real dictionary, a missing companion, a truncated file and a larger corpus. Keep personal and nonredistributable files outside Git and CI.
3. Run a minimal open → lookup → read one definition → close cycle from app-private storage. Compare first, middle and last headwords, Chinese characters, duplicate forms, punctuation, missing entries and local image bytes. Test both a cold open and repeated queries. Identify any path that materializes the complete dictionary.
4. Test an API 26 emulator and a recent Android version where available, debug and minified release. Record binary size delta, startup, peak memory, random access, file closure and any desktop-only APIs. If using JNI, exercise each shipped ABI with an appropriate device or emulator.
5. Choose one storage strategy for MDX. Prefer an adapter-owned random-access reference if the candidate provides stable, bounded reads. Otherwise stream entries once into private article storage if the parser permits it. Reject a backend that requires the whole large dictionary in memory or cannot satisfy read and resource limits.

**Fixture recipe** — If no sample is available, use a pinned desktop writer such as [mdict-utils](https://github.com/liuyug/mdict-utils) outside the app to package original text into an unprotected v2 MDX and an accompanying MDD. Include `atari` → `one liberty`, `气` → `liberty`, `ひかり` → `light`, two senses of `bank`, one redirect and an original tiny PNG with known dimensions. Record any changes the writer makes to ordering or duplicate keys. Compare the output in an independent reader before treating it as a reference. A generated fixture proves the wiring. If no permitted real dictionary is available, record that gap and keep real-world compatibility provisional.

**Evaluation budgets** — Use the [phase 10 measurements](#phase-10) on a named reference device. As provisional single-provider targets, use a 100k-entry synthetic corpus, cold open plus first text under 750 ms, warm p95 under 150 ms and less than 32 MiB of additional retained heap after closing the dictionary and clearing its cache. Measure peak Java and native memory separately. Record results for API 26 and the recent API as separate rows. A missed target requires a measured explanation and an optimization or explicit revision of the target before acceptance.

**Deliverable** — Write `docs/dictionaries/MDICT_EVALUATION.md` with the comparison, fixture results, exact dependency decision, notices, limitations and a proceed/defer verdict. For production, pin the chosen dependency in the version catalog or document the reviewed source subset and update process. Do not bundle multiple competing parsers.

**Pass** — A selected backend returns the expected Unicode definitions offline on Android with documented licensing and acceptable resource use. If none qualifies, explicitly defer 4–5, retain the comparison, and proceed with the other formats.

<a id="phase-1"></a>
## Phase 1 — Keep the existing reader working behind one interface

**Goal** — Establish the same observable behavior before introducing any new file type.

1. Add characterization tests for [the registry](../../core/model/src/test/kotlin/com/linleon/reader/model/CustomDictionaryTest.kt), [parser](../../feature/reader/src/test/kotlin/com/linleon/reader/feature/reader/lookup/custom/DictionaryPackParserTest.kt), [dialog](../../feature/reader/src/test/kotlin/com/linleon/reader/feature/reader/lookup/TextLookupDialogTest.kt) and [card](../../feature/reader/src/test/kotlin/com/linleon/reader/feature/reader/lookup/custom/DictionaryEntryCardTest.kt). Record actual outputs for Liberty, Capture, Komi, a one-character Chinese alias, a sentence suggestion and an unknown query.
2. Introduce the contracts above. Bind a single application-scoped implementation through Hilt. Pass it through the existing manual [ReaderViewModel](../../feature/reader/src/main/kotlin/com/linleon/reader/feature/reader/ReaderViewModel.kt) construction in MainActivity and update test factories. Move parsing and asset access out of the reader feature so that Settings and the reader consult the same source. Retain the existing asset path, support both packaged JSON and gzip, and migrate tests with the parser. Verify the asset in the assembled APK.
3. Replace static store access inside the dialog and board renderer with observable ViewModel state and injected lookup. Keep the registry as a small built-in provider. Have it return all relevant matches or query it per source. Its original first-alias winner cannot represent two dictionaries defining the same word.
4. Preserve the built-in Go heuristic for short passages. Keep it separate from exact matches. Generate board snapshots away from composition and scope the cache by dictionary, generation and entry. Replacing a pack with the same local entry IDs must never reuse stale diagrams.
5. Report failure per pack. A missing or corrupt Go asset leaves imported dictionaries, external lookup and translation usable. Expose a retry or diagnostic state instead of presenting a broken loader as “no definition”.

**Pass** — Exact lookup still renders an animated board or a text-only definition as appropriate. “Capture follows atari.” offers a suggestion without changing the selection until tapped. “天气很好” does not open Liberty. A failed provider leaves other results visible. Switching text while a previous lookup is pending never displays the older result.

<a id="phase-2"></a>
## Phase 2 — Build durable import and fast lookup

### 2.1 Catalog and index

Add Room entities, DAOs and an explicit migration from schema 4 to 5 if 4 remains current. Recheck the version immediately before implementation. Register the migration in `AppModule`, export the schema beside [the current schemas](../../core/database/schemas/com.linleon.reader.core.database.ReaderDatabase/) and verify the exact upgrade with [MigrationTestHelper](https://developer.android.com/reference/androidx/room/testing/MigrationTestHelper). A destructive fallback must never be needed for this upgrade.

| Store | Proposed records and constraints |
| --- | --- |
| Room `dictionaries` | Stable local ID as primary key, origin, format, display name, optional publisher ID, language hints, enabled, position, active generation, digest, format/index version, counts and installed bytes. Reserve a stable built-in ID. Ignore embedded pack priority for imported sources. |
| Room `dictionary_imports` | Job ID, target ID, previous generation, staging token, phase, progress, error code, timestamps and cancellation state. One active writer per target. Store opaque references only. |
| Generation `index.sqlite` | Entry table with local ID, display headword, reading, ordinal and bounded article locator. Form table with normalized key, form kind, entry ID and original spelling. Index by key, kind and entry ID. Permit multiple senses per key. |
| Private generation files | Validated source components required for on-demand reads, optional compact article data, resource directory/index and a manifest containing schema, component digests and counts. Remove redundant staging copies after activation. |

Use app-generated paths such as `dictionaries/<local-id>/<generation>/` beneath private storage. Open finalized indexes read-only. Keep the small Room catalog as the sole authority on which generation is active. Do not attach all dictionaries to the book database.

Tag each article locator with its kind and schema version. A stored article uses a component ID, 64-bit byte offset and length. A parser-backed article uses a component ID, adapter version and stable record ordinal or documented opaque key. Reopen the same record after process death. Rebuild on adapter version mismatch. Never serialize a live parser handle.

Use the [SQLite query planner](https://www.sqlite.org/queryplanner.html) to verify indexed exact lookup. Build indexes in batches, close them cleanly and ensure no required content remains in temporary journal files before publication. Keep a bounded pool of open readers. Cache small decoded articles by generation and evict them on disable, replacement, memory pressure or removal.

### 2.2 Import lifecycle

1. **Select.** Use the [Android Storage Access Framework](https://developer.android.com/training/data-storage/shared/documents-files) with multiple document selection for sibling files. Offer folder selection for paired formats when useful. Accept providers reporting generic MIME types. Check actual headers and component relationships before deciding the format. Avoid broad storage permissions and automatic scanning of the book library.
2. **Inspect.** Show name, format, included parts, known size and missing companions. Treat provider names, lengths and seekability as hints. A provider may return a pipe. For ambiguous sets ask the user to select the intended dictionary. Never guess between mismatched resource banks.
3. **Stage.** Copy in bounded chunks to a private job directory on IO. Request persistent URI access only when needed and supported. If unavailable, finish the copy during the active session or ask for reselection after interruption. Release grants no longer needed. Compute a stable digest over the ordered component roles, lengths and bytes. A second import of identical data should offer to enable or open the existing entry.
4. **Validate.** Enforce the shared safety rules below. If the external pack ID matches a built-in, generate a distinct local ID. For a changed edition show **Replace** and **Keep both**. A replacement keeps the original local identity, enabled state and priority.
5. **Index.** Use cancellable persistent work after staging. Put only a job ID into the work request. Publish real byte or entry progress when totals are known, otherwise show the current stage. Save retryable staging metadata. On cancellation stop reading and close streams. Rebuild an interrupted partial index from a verified staged source rather than appending unverified rows. Follow [Android background work guidance](https://developer.android.com/develop/background-work/background-tasks/persistent) for long jobs.
6. **Verify.** Check that there is at least one usable entry, all locators are valid, and sampled first, middle and last terms resolve. Compare source and imported counts where defined. Reject truncated required components. Report skipped optional media and unsupported markup separately.
7. **Publish.** Close files, finalize the generation in the same private filesystem, then switch the Room pointer and finish the job in one transaction. Confirm the expected prior generation and cancellation state before switching. A late worker cannot resurrect a removed dictionary. Keep the previous generation available to existing read handles until they close.
8. **Recover.** On startup reconcile jobs, active pointers and private directories. Remove abandoned files only when no active pointer, staged job or reader references them. A missing index triggers rebuild if the retained source is available, otherwise offer reimport. A failed replacement leaves the old pointer unchanged.

Use states `selected → copying → validating → indexing → verifying → ready`. A background failure or cancellation is a job outcome. Keep the visibility of a previously ready dictionary independent of that outcome.

Implement the worker in `:app` following [DownloadBookWorker](../../app/src/main/java/com/linleon/reader/download/DownloadBookWorker.kt). Resolve the coordinator through the app entry point and invoke the model contract. The persistence implementation has no dependency on the worker. Use unique work per target and check the stored job ID before publication even when cancellation has been requested.

### 2.3 Safety and initial budgets

Treat all imported data as untrusted, even when the extension and manifest look familiar. These are proposed initial budgets. Calibrate them with the phase 0 fixtures and record changes before broadening support.

| Boundary | Starting policy | Failure behavior |
| --- | --- | --- |
| Reader JSON | Preserve 4 MiB decoded per pack. Validate required fields, ID uniqueness, alias conflicts, board bounds, move counts and caption lengths. | Reject a malformed pack before activation. |
| Large file sets | Start with 2 GiB source bytes and 4 GiB cumulative expanded bytes per job. Use checked 64-bit offsets. Account for the old copy, staging, new index and a free-space reserve. | Explain the limit or extra space needed. Stop on actual overrun even if headers claim less. |
| Archives | Limit to 20,000 members per import. Reject nested general archives, absolute or escaping names, links and duplicate normalized names. Stream validated members. | Fail safely and discard only this job’s staging data. |
| Articles | Start with 1 MiB per decoded definition, 1,024 characters per indexed form, 32 markup levels and 8 internal redirects. Bound each compressed block before allocating. | Reject invalid structure. Report an oversized optional article explicitly. Never allocate based only on file claims. |
| Images | Start with 8 MiB encoded and 12 megapixels per file. Read dimensions first and downsample to display size. Cache by decoded bytes. | Use alt text or a small unavailable-image indication. Preserve the rest of the article. |

Apply [Android archive path guidance](https://developer.android.com/privacy-and-security/risks/zip-path-traversal) and [OWASP size guidance](https://cheatsheetseries.owasp.org/cheatsheets/File_Upload_Cheat_Sheet.html) to actual extracted bytes. The Reader JSON limit is independent of the streaming dictionary limits. Test limits with small injected budgets instead of giant committed fixtures.

**Pass** — Upgrade a populated v4 database without losing a book, locator or annotation. Stop the process during copy, indexing, after filesystem finalization and after the pointer change. For each interruption verify either the complete previous edition or the complete next edition is visible, never a mixture. Test unavailable space, provider revocation, duplicate files, cancel/retry and two overlapping replacements.

<a id="phase-3"></a>
## Phase 3 — Deliver the manager and the first complete import

### 3.1 Settings → Dictionaries

- Add one row to Settings. Route both [Settings entry points](../../app/src/main/java/com/linleon/reader/MainActivity.kt) to the same destination. Back restores the original Settings tab.
- Use a one-line title and one **Import** action. Each row shows the name, a concise count or active progress and an enable switch. Use overflow for details, replace, remove and accessible move-up/down actions. Support drag reorder without requiring a drag. Explain ordering through the order itself.
- In details show format, languages, source type, stored size and optional media status. Confirm deletion of the private copy and index. Leave the original file untouched. Disabling is immediate and reversible. Removing the last imported dictionary leaves built-ins and external lookup available.
- Use app-localized controls in English, Simplified Chinese, Spanish, Japanese and French. Dictionary content keeps its own language. Check long names, dark surfaces, 48 dp targets, large type and TalkBack.

### 3.2 Reader JSON as the first adapter

Reuse the existing v1 parser for `.json` and `.json.gz`. Validate schema, required localized content and nonempty usable forms. Reject duplicate entry IDs and conflicting normalized aliases within one pack. Support `none` and validated native `go_board` entries. Use the text summary with a warning for known unsupported `svg_frames` artwork. Never execute or embed imported SVG. Report unknown schema versions with a specific reason.

Use a tiny non-Go test pack with a word also defined in the Go pack, one unique word and a second edition with an altered definition. Include a collision with an existing pack ID. Confirm stable local IDs, independent priorities and snapshot isolation.

### 3.3 Query and presentation rules

1. Keep the selected string separate from the editable query. Normalize a copy using Unicode NFC, trimmed/collapsed whitespace and locale-independent case handling where appropriate. Retain original spelling, scripts, diacritics and meaningful punctuation. Test `C++`, `co-op` and `O’Neill`. Preserve the existing Go normalization only within that provider.
2. Look up the complete selected expression first. Rank exact headwords, explicit aliases and readings, then optional suggestions. Within a match class apply the user’s dictionary order, then stable entry order. Never discard a distinct sense because it shares a headword. Deduplicate repeated references to the same article.
3. Cancel obsolete work on edit or dismissal and check a query token plus catalog generation before publishing results. Start the selected lookup immediately. Debounce typing only. Keep the first result visible as other providers finish. A slow provider must not reorder the passage while someone reads a result.
4. Expand the best definition and show compact, source-labelled alternatives. Fetch more senses in bounded pages. Keep a language control only when it affects content. Show a loading state, genuine no-match state, unavailable-provider state and a usable retry. Never turn a failed import into an empty result silently.
5. Retain manual **External dictionary** and translation. Keep translation consent bound to the exact text being sent. Editing text or choosing a suggestion clears consent. No network request, clipboard export or handoff to another app on an automatic lookup.

### 3.4 Selection and return

For TXT and Markdown trace [TextBookReaderView](../../feature/reader/src/main/kotlin/com/linleon/reader/feature/reader/text/TextBookReaderView.kt) and [NativeSelectionToolbar](../../feature/reader/src/main/kotlin/com/linleon/reader/feature/reader/text/NativeSelectionToolbar.kt) through [ReaderScreen](../../feature/reader/src/main/kotlin/com/linleon/reader/feature/reader/ReaderScreen.kt), `ReaderViewModel.openLookup` and `TextLookupDialog`. Preserve Highlight and Underline. Check that a lookup does not alter the system clipboard.

For reflowable EPUB and selectable PDF, inspect the pinned Readium version and [ReaderNavigatorHost](../../feature/reader/src/main/kotlin/com/linleon/reader/feature/reader/ReaderNavigatorHost.kt). The baseline has no confirmed equivalent bridge. Wire supported selection callbacks into the same reader event. Keep publication objects in the reader layer. Preserve the locator, zoom and scroll on close. If a navigator cannot supply selected text, document that gap and retain manual entry. Never infer OCR support from an image-only page.

**Pass** — On an offline emulator import from the real picker, define a shared term, reorder and disable providers, restart, replace, remove and inspect the original document. Check the same passage before and after dismissal. Repeat for each supported book path. Verify a slow result for query A cannot overwrite B and changing a query clears prior translation consent.

<a id="phase-4"></a>
## Phase 4 — MDict definitions

**First supported path** — A user chooses an unprotected `.mdx` file, sees its detected edition and languages, imports it, selects a word and reads a native definition offline. Treat compatible versions as the output of phase 0. Do not advertise generic MDX support for untested versions.

1. Isolate the selected parser behind `MdictAdapter`. Configure it with a staged local file, cancellation checks, resource limits and explicit closure. Keep parser objects out of Compose, Room entities and saved state.
2. Validate the file header, version, encoding, block tables and record bounds before committing. Record every supported compression and encoding combination in the fixture matrix. Reject protected or unsupported variants with a readable error and preserve other imports.
3. Enumerate keys into the shared form index. Keep distinct records with the same spelling. Capture the parser’s article locator and use its own decoding for records spanning blocks. For a streaming backend write bounded, length-delimited article records once. Avoid retaining both a converted corpus and an unnecessary full source copy.
4. Resolve local headword redirects such as `@@@LINK=` within this generation with a visited set and hop limit. A cycle or missing target becomes a recoverable entry error. Never follow a redirect as a URL.
5. Parse common article structure to native blocks. Preserve paragraphs, line breaks, bold/italic emphasis, lists, readings and examples. Decode entities once, preserve meaningful whitespace and offer a plain text fallback. A page of raw HTML tags fails acceptance.
6. When a dictionary references media that has not been selected, allow the text import to finish with a warning. Offer **Add resources** in details after phase 5. A media-only dictionary should be marked unsupported until its content can be displayed.

**Pass** — Test a real bilingual file, a mixed Latin/CJK fixture, two records for the same key, a redirect chain, an absent redirect target, a cyclic redirect, a truncated block and a provider that cannot seek. Compare expected definitions before and after restart. Verify there is no large allocation on first lookup and a failed replacement preserves the working edition.

<a id="phase-5"></a>
## Phase 5 — MDD resources and rich definitions

1. Recognize a selected MDX and explicitly selected matching `.mdd` companions, including numbered parts when verified by the parser. Match the dictionary stem, sort part numbers numerically and preview missing or ambiguous parts. Do not silently search unrelated folders.
2. Index resource keys independently of article headwords. Keep the dictionary and generation in every key. Normalize slash direction and dot segments to a virtual namespace. Reject paths escaping that namespace, filesystem paths, external schemes and ambiguous normalized collisions. An MDD alone is a companion, never a searchable dictionary.
3. Use a non-executing markup parser with an allowlist that outputs native blocks. Discard scripts, embedded documents, event handlers, forms, remote styles, external requests and arbitrary URI actions. Permit only explicitly handled same-dictionary links and verified local media references. Never reuse the book’s WebView or JavaScript bridge. See [Android’s WebView guidance](https://developer.android.com/privacy-and-security/risks/insecure-webview-native-bridges).
4. Decode supported raster images only on demand. Check type and dimensions before decoding. Use a constrained display size, alt text, theme-aware foreground colors and a bounded memory cache. Preserve text on decode failure. Leave sound playback, video, remote fonts, active SVG and publisher CSS outside this phase.
5. Treat attaching, replacing or removing a resource set as a generation update. Preserve dictionary ordering. Put unchanged immutable MDX components in a per-dictionary component directory keyed by digest. Let both manifests reference them while the new MDD is staged. Delete a component only after no active generation, job or open reader references it. Ensure identical resource names in two dictionaries always resolve to the selected source. Keep an internal link history so Back returns to the previous definition before closing the dialog.

**Pass** — Open text with a local image in airplane mode, link to a second article and return. Repeat without the bank, with an unsupported image, missing numbered part and disabled source. Confirm no network traffic or launches from embedded content, even when a resource fails. Inspect light and dark screenshots at normal and enlarged text sizes.

<a id="phase-6"></a>
## Phase 6 — CSV and TSV vocabulary lists

**Why this phase matters** — This is the smallest independently testable, general-purpose import. It can run before phase 4 when MDict evaluation is blocked.

- Start with UTF-8, optional BOM, comma or tab delimiters. Use a streaming, quoted-field parser following [RFC 4180](https://www.rfc-editor.org/rfc/rfc4180) for CSV. Specify the equivalent quoting behavior for TSV. Support doubled quotes, embedded newlines, CRLF and LF. Never split records on raw line endings.
- Preview the first few logical records. Offer delimiter, header presence and column mapping only when inference is uncertain or the user selects **Edit mapping**. Require headword and definition. Allow reading, example, language and aliases. For aliases accept a documented separator chosen in the mapping. Treat all values as text.
- Save the mapping with the dictionary for replacement. Preserve distinct senses. Ignore wholly empty rows, show counts and row numbers for invalid records, and require a choice before importing only valid rows. Stop on a broken quoted record when row boundaries are unknowable.
- Use this synthetic fixture as a starting point. The comma and escaped quotes belong to definitions.

```csv
term,reading,definition
橋,はし,bridge
箸,はし,chopsticks
bank,,"edge of a river, lake or canal"
bank,,"a financial institution, as in ""central bank"""
```

**Pass** — Four entries import. Searching `はし` returns both kanji forms, and `bank` returns two senses from the same file. Repeat with tabs, no header, a quoted newline, a BOM, invalid UTF-8 and an empty required field. A cancelled partial import creates no visible dictionary.

<a id="phase-7"></a>
## Phase 7 — StarDict

Use the [StarDict file format](https://github.com/huzheng001/stardict-3/blob/master/dict/doc/StarDictFileFormat). Deliver plain text first. Enable compressed files and synonyms only when the corresponding fixtures pass.

1. Group one `.ifo` with exactly one `.idx` or `.idx.gz` and one `.dict` or `.dict.dz`. Accept optional `.syn`. Require matching base names. Explain which companion is missing. If the folder contains multiple sets, list them separately.
2. Parse metadata, declared counts, offset width, index byte size and `sametypesequence`. Stream null-terminated headwords and big-endian offsets and lengths. Use checked 64-bit arithmetic, validate ranges against the logical data stream and preserve original index ordinals.
3. For `.dict.dz` use a tested random-access dictzip reader or perform one bounded decompression to a private data file and index logical offsets. Never decompress the entire dictionary per lookup. Validate compressed index handling independently.
4. Resolve `.syn` references using original headword ordinals before sorting. Validate dangling references. Decode textual fields using their declared types. When unsupported binary fields occur, consume them according to the format only if their bounds are known. Route supported markup through the same safe renderer as phase 5 or use plain text.
5. Reject a dictionary if it contains no usable definitions. Show a fidelity warning for skipped media. Optional `res` folders and compressed resource bundles can follow after the base driver.

**Pass** — Use equivalent plain and compressed fixtures, a synonym, duplicate entries, both offset widths and an index pointing past the last record. Confirm identical valid definitions, correct alias resolution and no partial registration on bad data.

<a id="phase-8"></a>
## Phase 8 — Yomitan dictionaries

Use the [official authoring documentation and schema links](https://github.com/yomidevs/yomitan/blob/master/docs/making-yomitan-dictionaries.md). Start with a declared, tested term-bank schema such as v3.

1. Inspect a ZIP for its root `index.json` and numbered `term_bank_N.json` members. Check title, revision and format. Reject ambiguous manifests, encrypted archives and unsupported versions. Explain when a ZIP contains only frequency, pitch or kanji metadata.
2. Stream banks in numeric order and validate tuples against the supported schema. Index expression and reading separately, retaining tags, sequence and source ordering. An empty reading is valid where the schema permits it. Never replace a headword with its reading.
3. Convert strings and supported structured content into the shared native blocks. Bound nested content. Preserve ruby or show the reading alongside the expression. Route valid local images through phase 5 if available. Ignore dictionary CSS and external links. Avoid executing archive content.
4. Keep dictionary-specific rules and frequency data available for later work only where needed. Do not advertise automatic Japanese deinflection. Exact written and reading forms are the first milestone.

**Pass** — Test `食べる` and `たべる` reaching the same article, two words sharing a reading, numbered banks 2 and 10, a missing image, a malformed tuple, a metadata-only ZIP and a duplicate archive member. State clearly that an inflected form is unsupported unless explicitly indexed.

<a id="phase-9"></a>
## Phase 9 — Lingvo DSL

Use [PyGlossary’s DSL documentation](https://github.com/ilius/pyglossary/blob/master/doc/p/dsl.md) and [GoldenDict-ng’s format notes](https://github.com/xiaoyifang/goldendict-ng/blob/staged/website/docs/dictformats.md) as interoperability references. Define and test a supported subset before expanding markup coverage.

1. Detect `.dsl`, then add `.dsl.dz` using the shared bounded decompression path. Honor a BOM and supported encoding declarations. Start with UTF-8 and UTF-16 fixtures. Offer a supported encoding choice or reject undecodable content. Never silently index replacement characters.
2. Parse header directives, unindented headwords, additional aliases and indented article lines with a streaming state machine. Preserve escaped brackets and literal punctuation. Handle multiline content and flush the final article at end of file.
3. Support common emphasis, examples and cross-references through native blocks. Limit optional headword expansions. Warn on unsupported constructs when text remains usable. Keep abbreviation files, sound banks and companion resource archives separate until fixtures establish support.
4. Resolve references within the active generation and reuse the redirect limits. A broken reference must not discard otherwise readable definitions.

**Pass** — Compare UTF-8, UTF-16 and compressed versions of one fixture. Check two headwords for one article, escaped markup, a multiline example, the final article without trailing newline and an invalid encoding declaration.

<a id="phase-10"></a>
## Phase 10 — Verify a release candidate and hand off

Apply this phase to each set of adapters proposed for release. A pending format should not delay a verified subset. Do not expose an import option until a user can both install it and read an entry.

### 10.1 Storage, privacy and recovery

- Keep the initial portable backup independent of dictionary content. Exclude source data, generated indexes, lookup history, jobs, file grants and per-install IDs. Explain in backup settings that imported dictionaries require reimport on another device. Preserve installed dictionaries during an unrelated book backup restore. Test the existing restore path for blanket table deletion.
- Review Android backup and data-extraction rules for the catalog and files together. If metadata can be restored without files, reconcile missing generations before enabling lookup. Never open a stale path from a restored backup. Built-ins must always be recoverable from app assets.
- Make removal idempotent. Cancel active work, remove the catalog entry transactionally, evict caches, wait for open readers and delete only the corresponding private generations. Test a second removal and process death during cleanup.
- Do not record selected passages, definitions, private URIs or dictionary filenames in analytics, worker diagnostics or crash reports. Recheck [privacy policy](../privacy-policy.md) and [data safety disclosures](../data-safety.md) when behavior ships. Document offline storage, deletion, use of external apps and the existing translation opt-in accurately.
- Record component versions, applicable notices and verified format variants. Keep user dictionaries out of source control, screenshots, sample APKs and public test artifacts. Ship only content with established distribution permission.

### 10.2 Focused verification

Submit one command per request through the queues in [AGENTS.md](../../AGENTS.md#dev-executor). The first two commands exercise existing tests at the baseline. Update paths after moving tests. Use the other examples only once the corresponding test packages exist. Check the matching XML and expected case count. An empty filter or skipped test is not a pass.

| Change | Example sequential request |
| --- | --- |
| Registry behavior | `./gradlew :core:model:test --tests com.linleon.reader.model.CustomDictionaryTest --warning-mode fail` |
| Current dialog, card and parser | `./gradlew :feature:reader:testDebugUnitTest --tests com.linleon.reader.feature.reader.lookup.* --warning-mode fail` |
| Proposed persistence and adapter tests | `./gradlew :core:database:testDebugUnitTest --tests com.linleon.reader.core.database.dictionary.* --warning-mode fail` |
| Proposed manager tests | `./gradlew :feature:library:testDebugUnitTest --tests com.linleon.reader.feature.library.dictionary.* --warning-mode fail` |
| Device build when needed | `./gradlew :app:assembleDebug --warning-mode fail` |

Choose a migration test setup that can run a real SQLite database. Add the needed Room testing dependency and test runner if absent. For instrumentation, target only a disposable emulator and the migration test class. Never run connected tests indiscriminately with personal devices attached. Use a minified build for parser dependency and resource-loading checks. Follow the project build-cache check when changing Gradle configuration.

| Scenario | Setup and action | Failure signal |
| --- | --- | --- |
| Reader regression | Play Capture, step backward and forward, switch language, then look up Komi. | Marker mismatch, stale note, missing definition or board shown for Komi. |
| Offline independence | Import through the picker, move the original, reboot or force-stop, reopen in airplane mode. | Lookup prompts for access or contacts a server. |
| Priority and homographs | Import two dictionaries for `bank`. Swap priority, disable one, then remove it. | An entry disappears prematurely, a duplicate source appears or hidden results reappear after restart. |
| Reimport | Cancel midway, retry, import identical files, then replace with a changed copy while a definition is open. | Duplicate rows, mixed versions, stale image or loss of the previous working edition. |
| Failure isolation | Import a malformed optional pack alongside two valid sources. Retry with insufficient space. | Application crash, broken built-in lookup, partial dictionary or leaked staging data. |
| Query race | Delay source A, edit the selection and close the dialog before it returns. | A previous result overwrites the current selection or a closed dialog reopens. |
| Consent | Enable online translation for a sentence, choose a suggested word, edit it again and dismiss. | Consent carries to another query or any automatic request is sent. |
| Navigation | Select a distinctive word in numbered paragraphs, open an internal link, press Back twice and compare the locator. | Wrong article, page jump, lost selection where the navigator supports restoration, changed zoom or accidental highlight. |
| Backup | Export and restore app data with an installed dictionary, then restore on a clean test device. | Private files in the export, local imports removed unexpectedly, or ghost entries on the new device. |
| Presentation | Inspect manager, progress, linked definition, long headword, empty state and missing-media fallback in both themes and large type. | Clipped controls, hidden dismiss action, unreadable text, accessible names missing or content obscured by system bars. |

Open screenshots of the relevant rendered states. Confirm pause, previous, next, replay and move-number controls have meaningful accessible names. Check native dark-mode appearance without trusting publisher colors. Keep the selected word visible while the user scrolls through a long article.

### 10.3 Performance criteria

These are starting targets for the evaluation, not measured claims. Record the device, API, RAM, ABI, build type, dictionary sizes, provider count and whether the process was cold. Compare on the same device.

- Generate reproducible 10k and 100k entry fixtures plus a 1M-entry stress case where space permits. Measure import time, added disk bytes, peak heap, post-import heap and cancellation time. Generate locally or in CI without committing large data. Respect the project’s [build storage guidance](../../AGENTS.md#build-storage).
- Run at least 100 shuffled hits and misses after warm-up against three enabled sources. Target p95 under 150 ms from query dispatch to the first usable text result on the agreed reference device. Separately record cold first lookup with a target under 750 ms. Keep image decoding off the text critical path.
- Compare 10k and 100k imports. Investigate heap growth proportional to the entire corpus, unbounded FD growth or a full index scan. After 100 lookups, replacement and removal, confirm the file handles and cache sizes return to their configured bounds.
- During import, turn pages and start a lookup in another source. Fail on main-thread disk reads, ANRs, loss of reading position or blocked cancellation. Include the measured bottleneck and revise proposed budgets only with evidence.

### 10.4 Record a handoff

For each completed phase update the row below or append a new one. Link the tested revision, actual fixture manifest and evidence. Keep proposed, partial and verified support distinct in [FEATURES.md](../../FEATURES.md) and [ROADMAP.md](../../ROADMAP.md). Do not mark a format complete because a library can open its header.

| Phase | State | Evidence or open decision | Next action |
| --- | --- | --- | --- |
| 0 | Completed | Evaluated `KnIfER/mdict-java` (`c3bc4e4`), `mdict4j:0.5.4` (`eed1a78`), and `dictlab/mdict-cpp` (`eb18382`) in an isolated Android harness against synthetic MDict v2.0 fixtures (11-entry bilingual MDX+MDD, missing companion, truncated, and 100k-entry corpus). All three third-party options failed GPLv3/GPLv2+ licensing and/or Android runtime/heap checks. Approved a zero-dependency clean-room pure-Kotlin MDict v2.0 random-access reader (0.54–1.10 ms cold, 0.18 ms warm p95, ~0 MiB heap delta on API 26 & 35). Real-world dictionary and emulator/R8 verification remain provisional. See [MDICT_EVALUATION.md](MDICT_EVALUATION.md). | Begin Phase 1: add characterization tests and introduce shared lookup contracts while keeping production free of third-party MDict deps. |
| 1–3 | Planned | Existing Go lookup is the baseline | Record characterization tests and implement the shared repository. |
| 4–9 | Planned | No foreign adapter has passed its phase yet | Use the dependency table and deliver one adapter at a time. |
| 10 | Planned | No implementation release is implied by this document | Run applicable checks per release candidate. |

### Suggested first assignment

> Implement phase 0 of `docs/dictionaries/DICTIONARY_IMPLEMENTATION_PLAN.md` in isolation. Start with KnIfER/mdict-java. Verify the exact source and dependency licensing, run one Android lookup with a redistributable or locally authorized unprotected MDX/MDD pair, and report memory, lookup, resource and minification results. Write the evaluation with a clear recommendation and any blockers. Leave production dependencies unchanged until the evaluation passes. Stop before phase 1.
