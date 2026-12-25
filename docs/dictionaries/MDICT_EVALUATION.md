# MDict Phase 0 Compatibility & Licensing Evaluation

**Evaluated against baseline:** `e7892a88a3a6a37e803a1adebf9e387eb0b59b3f` (`minSdk = 26`, `compileSdk = 37`, `targetSdk = 37`, AGP `9.3.1`, Kotlin `2.4.10`, Java 21, `isMinifyEnabled = true`, ABI splits `armeabi-v7a` / `arm64-v8a` / universal)  
**Experiment workspace:** Disposable scratch harness outside the repository (`/tmp/mdict-phase0`); production dependencies and source files remain unchanged.

## Verdict: Proceed with Clean-Room Pure-Kotlin MDict v2.0 Reader

- **Reject all three third-party candidates** (`KnIfER/mdict-java`, `tokyo.northside:mdict4j`, and `dictlab/mdict-cpp`) as production dependencies due to **GPLv3 / GPLv2+ licensing contamination**, Android runtime incompatibilities, and/or excessive memory and binary size overhead.
- **Proceed to Phases 4–5** using a **first-party, clean-room pure-Kotlin MDict v2.0 random-access reader** (`~260` lines validated in the Phase 0 Android harness) backed by Android API 1+ standard library primitives (`RandomAccessFile`, `java.util.zip.Inflater`, `Adler32`, `ByteBuffer`).
- **Real-world compatibility remains provisional**: No legally redistributable real-world `.mdx`/`.mdd` corpus was available locally. Phase 0 verifies format wiring, Unicode/CJK lookup, MDD binary extraction, truncation rejection, and 100k-entry random-access performance against original synthetic MDict v2.0 fixtures; real-world compatibility (publisher HTML quirks, v1.2 headers, GBK/GB18030, LZO prevalence) must be verified with a user-authorized real dictionary during Phase 4.

## 1. Candidate Comparison

| Candidate | Source & Exact Revision | License & Notices | Required Dependencies & Binary Impact | Android (API 26–35) & R8 / Minification | MDD Support | Decision |
| --- | --- | --- | --- | --- | --- | --- |
| **KnIfER/mdict-java** | [GitHub](https://github.com/KnIfER/mdict-java) · commit `c3bc4e4fd71fc507e5b56b99394d1a5d1f941a2d` (2020-10-18, unmaintained 6+ yrs; no Maven Central release) | **BLOCKER (Mixed / GPLv3)**. Root `License.txt` is GPLv3. README claims Apache 2.0 *only* for `com.knziha.plod.dictionary.*` and GPLv3 for all other packages. However, `com.knziha.plod.dictionary.*` **cannot compile** without importing GPLv3 classes outside that package (`com.knziha.rbtree.RBTree`, `RBTree_additive`, `test.CMN` → `dictionaryBuilder.ArrayListTree`) plus `lzo-core` (see below). | `lzo-core-1.0.6.jar` (51 KiB; POM claims Apache-2.0, README admits C-to-Java port of GPLv2+ `liblzo2`, GitHub flags GPL-3.0), `fastjson-1.2.58.jar` (625 KiB, legacy CVE-affected), `commons-text-1.8.jar` (202 KiB), `commons-lang3-3.9.jar` (492 KiB), `commons-io` (incompatible with `2.16.1` without patching `AutoCloseFileStream.afterRead(int)`), `jcodings:1.0.45`, vendored `org.joni.*` (~636 KiB classes) + `com.knziha.*` (~324 KiB classes). **> 2.3 MiB** pre-R8 bytecode. | Compiles on Android only after stubbing `ArrayListTree` and patching `commons-io`. Does not implement `Closeable` (relies on per-call `FileInputStream` / GC). Heavy reflection in legacy `fastjson` requires non-trivial R8 keep rules. | Supported via `mdictRes` (`\sample.png` verified). | **Reject** |
| **mdict4j** | [Codeberg](https://codeberg.org/miurahr/mdict4j) · commit `eed1a78b51081684720f1fa50beddfec5f5dd4b6` (2023-11-10); Maven Central `tokyo.northside:mdict4j:0.5.4` (2023-09-09). (`github.com/eb4j/mdict4j` is a redirect stub.) | **BLOCKER (Pure GPLv3)**. Both repository `LICENSE` and Maven POM specify GPL-3.0-or-later. Incompatible with non-GPLv3 app distribution. | `jackson-dataformat-xml`, `jackson-databind`, `bcprov` (~6 MiB BouncyCastle), `trie4j:0.9.8`, `org.anarres.lzo:lzo-core:1.0.6`. **> 7 MiB** transitive JAR footprint. | **Runtime blocker on Android ART/Dalvik**: `XmlMapper` requires StAX (`javax.xml.stream.XMLInputFactory`), which is absent on Android (passes in Robolectric only because the host JDK provides StAX; throws `NoClassDefFoundError` on device unless Woodstox + StAX-API are also bundled). Materializes **all keys in RAM** (`MapPatriciaTrie` → `MapDoubleArray`) on open. | Supported via `loadDictionaryData(mdxPath)` (appends `.mdd` internally; requires `/` prefix, e.g. `/sample.png`). | **Reject** |
| **dictlab/mdict-cpp** | [GitHub](https://github.com/dictlab/mdict-cpp) · commit `eb183821a2548b427edd1bc515d4c0e34ea59a2f` (2026-09-30) | **BLOCKER (GPLv2+ bundled dep)**. Top-level `LICENSE` is BSD-3-Clause, but bundles `deps/minilzo/minilzo.h` (**GPLv2+**) and `deps/hunspell` (MPL/GPL/LGPL) alongside `deps/miniz` (MIT) and `deps/turbobase64`. | Android NDK + CMake build, custom JNI bridge, per-ABI `.so` binaries (`armeabi-v7a`, `arm64-v8a`), `libc++_shared.so`. | Adds NDK build complexity, JNI marshaling overhead, per-ABI binary bloat, and native memory-safety surface without solving a problem Kotlin cannot solve faster. | Supported in C++. | **Reject** |
| **Clean-Room Pure-Kotlin Reader** (Recommended) | First-party implementation in `:core:database` (prototype verified in `/tmp/mdict-phase0/harness`) | **First-party (Reader repo license)**. Zero third-party code, zero GPL/LGPL exposure, zero extra attribution notices. | **0 B** third-party dependencies. Uses only `RandomAccessFile`, `Inflater`, `Adler32`, `ByteBuffer`. | Full API 26–37 compatibility. Implements `Closeable` for deterministic FD release. Zero reflection, zero XML/StAX, zero JNI — trivial R8/ProGuard compatibility. | Supported (same MDict v2.0 block format as `.mdx`, returning raw `ByteArray`). | **Approve** |

## 2. Fixture Manifest & Functional Verification

All Phase 0 fixtures are original, freely distributable synthetic MDict v2.0 files generated outside Git in `/tmp/mdict-phase0/fixtures/`.

| Fixture | Origin & Distribution | Size (bytes) | Contents & Purpose |
| --- | --- | ---: | --- |
| `synthetic_bilingual.mdx` | Original synthetic v2.0 (UTF-8, zlib blocks) · Freely distributable | 1,169 | 11 entries: `aaa_first`, `atari` (`one liberty`), 2 distinct senses of `bank`, `C++`, `co-op`, `O’Neill`, `redirect_atari` (`@@@LINK=atari`), `zzz_last`, `气` (`liberty`), `ひかり` (`light`). |
| `synthetic_bilingual.mdd` | Original synthetic v2.0 (UTF-16LE keys, zlib block) · Freely distributable | 866 | 1 resource: `\sample.png` containing an original 4×4 RGBA PNG (`75` bytes). |
| `missing_companion.mdx` | Original synthetic v2.0 · Freely distributable | 841 | References `missing.png` with no `.mdd` companion present. |
| `truncated.mdx` | First 50% of `synthetic_bilingual.mdx` · Freely distributable | 584 | Malformed/truncated file validation. |
| `synthetic_100k.mdx` | Original synthetic v2.0 (UTF-8, zlib blocks) · Freely distributable | 1,103,585 | 100,000 entries (`term_000000`..`term_099999`) with mixed Latin, CJK, and Japanese text for latency and heap benchmarks. |
| *Real-world `.mdx`/`.mdd`* | **Not available locally** | — | **Recorded gap**: No legally redistributable real dictionary was available locally. Real-world format quirks remain provisional until Phase 4 testing with a user-authorized dictionary. |

### Functional Check Matrix

| Check | `KnIfER/mdict-java` | `mdict4j 0.5.4` | Clean-Room Kotlin | Notes |
| --- | :---: | :---: | :---: | --- |
| First / middle / last (`aaa_first`, `atari`, `zzz_last`) | Pass | Pass | Pass | `KnIfER` leaves a trailing `\u0000` NUL byte on decoded strings. |
| Unicode CJK & Japanese (`气`, `ひかり`) | Pass | Pass | Pass | UTF-8 round-trip exact. |
| Punctuation (`C++`, `co-op`, `O’Neill`) | Pass | Pass | Pass | Exact punctuation preserved. |
| Duplicate headwords (`bank` × 2 senses) | Pass | Pass | Pass | Both distinct senses preserved. |
| Redirect (`redirect_atari` → `@@@LINK=atari`) | Pass (auto-followed) | Pass (raw string) | Pass (raw string) | Returning raw `@@@LINK=` lets Phase 4 enforce hop limits and cycle detection uniformly. |
| Missing key lookup | Pass (`< 0`) | Pass (`empty`) | Pass (`null`) | No crash or false match. |
| Companion MDD (`\sample.png`, 75 B PNG) | Pass (`\sample.png`) | Pass (`/sample.png` only) | Pass (`\sample.png`) | `mdict4j` returns `null` for `\sample.png` and `sample.png` unless normalized to `/sample.png`. |
| Missing companion (`missing_companion.mdx`) | Pass (text readable) | Pass (text readable) | Pass (text readable) | Text remains usable without `.mdd`. |
| Truncated file (`truncated.mdx`) | Pass (throws) | Pass (throws) | Pass (throws) | Cleanly rejected before activation. |

## 3. Performance & Memory Benchmarks (`synthetic_100k.mdx`)

**Environment:** macOS host JVM (OpenJDK 21.0.12.1), Android Gradle library harness (AGP `9.3.1`, `minSdk 26`, `compileSdk 37`), Robolectric `4.16` executing on **API 26** and **API 35** (`./gradlew -p /tmp/mdict-phase0/harness testDebugUnitTest --info`, 6/6 tests passed).  
**Workload:** Open `synthetic_100k.mdx` (100,000 entries, 1,103,585 B), perform cold first lookup, run 100+ shuffled warm hits and misses, then close and GC.  
**Phase 0 Budgets:** Cold open + 1st text `< 750 ms` · Warm p95 `< 150 ms` · Retained heap after close/GC `< 32 MiB`.

| Backend | Android API | Cold Open + 1st Lookup (ms) | Warm p50 (ms) | Warm p95 (ms) | Peak Heap Delta (MiB) | Retained Heap After GC (MiB) | Budget Verdict |
| --- | :---: | ---: | ---: | ---: | ---: | ---: | :---: |
| `KnIfER/mdict-java` | API 26 | 1.51 | 0.097 | 0.179 | 0.50 | 0.02 | Perf Pass / **License Fail** |
| `KnIfER/mdict-java` | API 35 | 1.29 | 0.085 | 0.125 | 0.50 | 0.02 | Perf Pass / **License Fail** |
| `mdict4j 0.5.4` | API 26 | 72.90 | 0.102 | 0.240 | 23.95 | 0.02 | **Heap/StAX/License Fail** |
| `mdict4j 0.5.4` | API 35 | 63.46 | 0.080 | 0.120 | 53.29 | 0.02 | **Heap/StAX/License Fail** |
| **Clean-Room Kotlin** | **API 26** | **1.10** | **0.086** | **0.176** | **0.00** | **0.00** | **Pass** |
| **Clean-Room Kotlin** | **API 35** | **0.54** | **0.081** | **0.181** | **0.00** | **0.00** | **Pass** |

**Key observations:**
- `mdict4j` builds an in-memory trie over all keys on open (`23.95–53.29 MiB` peak heap delta for just 100k short keys). On a real 500k–1M entry dictionary, this scales linearly and risks `OutOfMemoryError` on mobile devices.
- The Clean-Room Kotlin reader reads only the compact header and block offset tables (~KiB scale) and decompresses **only the single target record block** on lookup, achieving sub-millisecond warm lookups and ~0 MiB heap delta on both API 26 and API 35.
- **Measurement caveat:** Benchmarks ran under Robolectric on host JVM rather than a booted Android emulator (no disposable emulator was booted; personal ADB devices were not targeted). Native heap (`Debug.getNativeHeapAllocatedSize()`), real ART GC behavior, and minified R8 release APK delta must be re-verified on a disposable Android emulator during Phase 4 / Phase 10.

## 4. Storage Strategy Decision

Adopt **Adapter-Owned Random-Access Reference** paired with Phase 2's per-generation `index.sqlite`:

1. During import (Phase 2/4), copy the validated `.mdx` (and optional `.mdd` companions) into private generation storage (`dictionaries/<local-id>/<generation>/`).
2. Stream the MDict key blocks once into `index.sqlite`, storing each entry's headword, normalized forms, and a compact bounded article locator: `(componentId, adapterVersion, recordBlockIndex, localStart, localEnd)` (or decompressed stream offset + length).
3. On lookup, query `index.sqlite` for the locator, seek directly to the single target compressed record block in the retained `.mdx` via `RandomAccessFile`, inflate that single block under the Phase 2.3 byte budget, and slice the exact article bytes.
4. **Why this wins:** Avoids duplicating hundreds of megabytes of uncompressed article text on disk, avoids materializing full key tries in RAM, supports deterministic `Closeable` handle pooling, and survives process death without serializing live parser handles.

## 5. Production Dependency Decision, Supported Scope & Limitations

- **Version catalog (`gradle/libs.versions.toml`):** **No new third-party dependency required.** Do not add `KnIfER/mdict-java`, `mdict4j`, `lzo-core`, `fastjson`, `bcprov`, or NDK/JNI dependencies.
- **Third-party notices:** None added for MDict parsing.
- **Explicit v1 supported scope (Phases 4–5):**
  - Unprotected MDict **v2.0** `.mdx` (definitions) and `.mdd` (resources).
  - Block compression: **uncompressed (type `0`)** and **zlib (type `2`)**.
  - Text encodings: **UTF-8** and **UTF-16LE**.
  - `@@@LINK=` internal headword redirects (resolved by `MdictAdapter` with a visited set and hop limit of 8).
- **Explicitly rejected / deferred in v1 (surface typed `DictionaryProblem` errors rather than silent failure):**
  - **Encrypted / protected files** (`Encrypted != 0`).
  - **LZO-compressed blocks (type `1`)**: Explicitly rejected in v1 to avoid GPLv2+ `liblzo2`/`minilzo` licensing contamination. A clean-room pure-Kotlin LZO1X decompressor can be added later if real-world user dictionaries require it.
  - **MDict v1.2 headers** and legacy encodings (**GBK/GB18030**, **Big5**): Deferred until verified against real-world fixtures; header validation must detect and report them clearly.
  - **Multi-part `.mdd` (`.1.mdd`, `.2.mdd`)**: Deferred to Phase 5 after base single-`.mdd` support is verified.
