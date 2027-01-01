# Measured pagination and background page indexing

**Status** — Implementation plan for Reader's native reflowable reader. Baseline `5462e94c`. Implement in phase order. Keep the reading experience usable after each phase.

## Decisions and acceptance criteria

| What readers should experience | Check that would catch a regression |
|---|---|
| Pages use the available area. Text, images and captions stay above the footer. | On an ordinary prose page, the next measured line cannot fit unless a recorded break rule prevents it. No clipped, lost or repeated characters. |
| Reading can start before the rest of the book is laid out. | Block all unrelated chapter work in a fake scheduler. Opening a book, resuming, jumping to another chapter and dragging to 73% must still work. |
| Every chapter starts on a new page. | Paginate the same chapter alone and between different neighbors. Its first page and every boundary match. Consecutive break markers produce no accidental blank pages. |
| The progress slider always represents content position. | Finish pagination, resize the viewport, change fonts and reopen the book. Each operation preserves the same source anchor and slider value without a jump. |
| Page numbers represent real screen pages for the active layout. | On a cold open, no extrapolated totals appear. On completion, compare the displayed count, page jumps and last page with a full sequential layout. |
| Page turns and selection remain responsive. | A new seek interrupts background work. A delayed result cannot replace the visible page, disturb a gesture or move a selection. |

Scope includes IR-backed reflowable books and the native indexed TXT path. Preserve existing fixed-layout, PDF, comic and WebView fallback behavior. Continuous scrolling can reuse measured blocks without acquiring artificial page breaks.

## Where to work

| Existing implementation | Change |
|---|---|
| [TextBookReaderView.kt](../feature/reader/src/main/kotlin/com/linleon/reader/feature/reader/text/TextBookReaderView.kt) — `paginateBlocksForViewport`, `estimateWrappedLines`, `takePrefixForLines`, `RichInlineText`, `pagedTextPageLabel` | Extract the measurement and page packing code. Replace character-weight wrapping and window-based total extrapolation on the measured path. Retain the pager, reader gestures and accessible text. |
| [NativeBookIrSession.kt](../feature/reader/src/main/kotlin/com/linleon/reader/feature/reader/ir/NativeBookIrSession.kt) and [Rust IR](../rust/reader-ir/src/lib.rs) | Reuse chapter access, intrinsic image probes, style hints and hard breaks. Supply durable content addresses and a lightweight chapter manifest without materializing the whole book. |
| [IndexedTextBook.kt](../core/model/src/main/kotlin/com/linleon/reader/model/IndexedTextBook.kt) | Reuse indexed source lines and chunks to resolve positions and load bounded ranges. Keep chapter identity independent of I/O chunk boundaries. |
| [ReaderViewModel.kt](../feature/reader/src/main/kotlin/com/linleon/reader/feature/reader/ReaderViewModel.kt) | Own the active session, navigation requests, cancellation and page-index state. A background chapter read must never change the foreground window. |

Keep Rust responsible for source order, document semantics, resource metadata, publisher styles and break hints. Android resolves fonts, viewport geometry, line layout and page boundaries. Put Android-specific types in `:feature:reader`. Shared persistence contracts belong in `:core:model`, storage adapters in `:core:database` and bindings in `:app`. Keep Compose and database types out of shared contracts.

## Phase 1 — Make navigation independent of pagination

Deliver this first. Opening, seeking and saving a position must work with an empty page cache.

### Establish one stable coordinate system

- Store a source anchor for the active position, bookmarks, search results and restoration. For IR use reading-order item identity, stable source block identity and an offset in the original text. For TXT use an indexed source line and character offset. Give standalone images and other non-text blocks an address as well.
- Define offset units at the Rust–Kotlin boundary. Convert Rust UTF-8 byte offsets to Android UTF-16 offsets explicitly. Keep mappings through replacements, Chinese conversion, inline math and image placeholders. Preserve offsets at valid text boundaries.
- Build an ordered manifest with each chapter's start anchor, title, content weight and cumulative start. Reuse the existing document position index where stable. For TXT use the source index. For IR use a deterministic publication-wide position space based on the source, with an addressable span for image-only sections. If exact block offsets require loading a chapter, resolve them locally on demand. Never derive weights from measured page counts or the currently loaded window.
- Fix the position mapping for the book revision. Keep it stable across font, margin, theme, viewport and cache changes. Avoid quantized virtual line numbers as the only identity. Migrate old locators on first successful resolution and retain a fallback for existing bookmarks.
- For standard chaptered books use the chapter boundary as an independent page start. Preserve explicit breaks inside chapters. A nested table-of-contents entry can point inside a chapter. Navigating to that anchor should not introduce another forced page break.

### Handle every navigation path

| Action | Behavior before the page index exists | Behavior after completion |
|---|---|---|
| Open or resume | Resolve the saved anchor. Load only its chapter and measure through the target page. | Reuse the nearest matching page boundary and measure the visible content. |
| Tap a chapter or section | Jump directly to its start or fragment. A chapter start needs no preceding chapter layout. | Use the same source anchor with cached page lookup. |
| Drag the progress slider | Update the percentage and available chapter title immediately. Keep the current page onscreen. Do no layout, chapter decoding or image loading for intermediate thumb positions. | Keep the identical preview and percentage mapping. |
| Release the slider | Resolve one target, promote its layout and show the page containing it. | Resolve the same target through the index. |
| Jump by absolute page number | Enable destinations whose global page address is known. Leave chapter and percentage navigation available. | Resolve the requested page through the cumulative chapter counts. |

**The slider stays content-based permanently.** Map a percentage to the ordered source position space, binary-search the chapter starts, then resolve the local offset. Clamp 0% to the first readable position and 100% to the last. At a chapter boundary choose the new chapter. Use the inverse mapping to display progress. The percentage and the ratio of current page to total pages can legitimately differ.

For example, on a cold open the user drags to 73%. Preview the destination title. On release, locate the chapter containing that source position and promote it immediately. Paginate from that chapter's start or a verified earlier checkpoint until the target fits. Retain the requested anchor even when the page begins a few lines earlier. On the next intentional page turn, update the anchor to the first readable position on the new page.

A cancelled drag restores the previous position. If a second jump arrives, the newest request wins. Keep the old page visible until its replacement is ready. Save the new location only after a successful handoff. A failed load must leave the old position usable. With just a partial document index, enable known destinations and prioritize the missing source index separately. Never wait for whole-book pagination to unlock navigation.

**Exit check** — Start with no page data, open chapter 47, drag across 100 intermediate values and release at 73%, then immediately jump to chapter 12. Assert one committed seek per release, no work per drag tick and chapter 12 still visible after older requests finish. Repeat with a warm index and compare source anchors.

## Phase 2 — Measure what Android will draw

1. **Resolve the page rectangle once.** Record content width and height in pixels after permanent insets, margins and the measured footer. Deduct each exactly once. Audit the existing extra-line footer reserve against actual last-line bounds before removing it. Transient toolbars, sheets and glass should overlay the page without triggering reflow.
2. **Prepare the exact styled paragraph.** Extract the transformations and span construction from `RichInlineText`. Use the same text, resolved fonts and fallback, language, direction, spacing, indentation, inline placeholders, line-breaking and hyphenation options as the visible reader. Wait for required font metrics or mark the result provisional.
3. **Measure at the final width.** Start with Compose `TextMeasurer` and `TextLayoutResult`. Record each line's start, logical end, top, baseline and bottom. Measure the entire paragraph at its real width without ellipsis. Keep prepared layouts bounded to the current working set. Validate the worker path with an isolated measurer and immutable layout inputs. Never share a mutable measurer across concurrent jobs.
4. **Render the same lines.** A page fragment references a measured paragraph and a line range. Place it using its original line coordinates and clip to the selected lines. Avoid rewrapping an arbitrary substring with a new first-line indent. Keep selection, links, highlighting, speech and accessibility mapped to the visible range. If retaining a separate Compose text node, compare its actual line offsets and bounds against the measured plan. Resolve mismatches before marking the layout exact.
5. **Resolve images before packing.** Reuse existing metadata probes. Resolve publisher sizing, available width, intrinsic aspect ratio and page-height cap once. Reuse that rectangle during decode and display. Include actual caption lines, padding and gaps. If metadata is unavailable, retry a bounded probe or use a stable error placeholder. Never certify an estimate that can change when a bitmap arrives.

**Exit check** — Compare measured and displayed line starts, ends and vertical bounds for Chinese punctuation, English words, mixed scripts, inline styles, fallback fonts, transformed text and long paragraphs. Test portrait and landscape images with and without publisher dimensions. Late image pixels must not move text when geometry is already known.

## Phase 3 — Pack pages deterministically

Create a pure page packer accepting measured blocks, available height and break constraints. Emit page start and exclusive end anchors, positioned fragments and a diagnostic break reason. Never persist book text in logs.

- Take the longest legal prefix of measured lines whose bottom fits. Charge spacing only where it is actually drawn. Apply paragraph indentation and before/after spacing only at their true boundaries.
- Preserve headings with following text when possible. Apply orphan and widow limits to split paragraphs. Relax soft constraints in a documented order if they prevent progress. Preserve intentional chapter endings.
- Keep figures with their captions when feasible. Allow proportional downscaling only within agreed readability and publisher bounds. Move an indivisible figure to the next page if needed. Define an oversized-item fallback for an empty page. Split supported tables at row boundaries and code blocks at measured lines.
- Consume each hard break once. Coalesce neighboring structural breaks. Do not insert a blank page at the start of a chapter. Guarantee that each iteration consumes input or emits a nonempty page.
- Store a reason for unused space such as next line too tall, explicit break, chapter end, heading kept with text or indivisible figure. A page that could legally fit another line is a pagination defect.

**Exit check** — Concatenating page fragments reproduces every source range exactly once. Test a paragraph with 230 px remaining and line bottoms at 48, 96, 144, 192 and 240 px. With no competing break rule, four lines fit. Test exact fits, a figure one pixel too tall, a caption spanning lines, a long table and consecutive breaks. A chapter must paginate identically in different loaded windows.

## Phase 4 — Schedule layout in the background

Use a cancellable scheduler scoped to the open reader session. Begin with a single bounded layout worker and serialized session reads. Background work runs while the book is open. Do not schedule an always-on service or precompute every book in the library.

| Priority | Work |
|---|---|
| 0 | Current open, resume, committed seek or requested page turn. Produce the destination page as soon as its end is known. |
| 1 | Previous and next pages, then adjacent chapter boundaries in the direction of travel. |
| 2 | Finish the current chapter and missing earlier chapter counts needed for the absolute page number. |
| 3 | Complete remaining chapters and persist the whole-book index. |

- Deduplicate tasks by book revision, layout generation and chapter or checkpoint. Promote queued work when a user jumps. Check for cancellation and higher-priority work between paragraphs or bounded batches. Yield speculative work during gestures, page-turn animations, 3D opening and sustained scrolling.
- Coordinate native session lifetime with `loadChapterSync` and close. Serialize duplicate chapter loads and cache writes. Never let an old decode publish into a closed or replaced session. Keep I/O and decode off the UI thread.
- Separate the navigation request ID from the layout generation. A new seek supersedes foreground delivery but valid completed chapter results can remain cached. A geometry change invalidates incompatible work. Accept a result only for its matching book revision and layout key.
- Large unchaptered TXT documents need resumable checkpoints at verified page starts. Store enough continuation state to resume inside a paragraph. Never treat arbitrary file chunks as hard page breaks. A distant cold seek may require forward layout from the closest valid preceding boundary. Prefer a provisional source-anchored view with the target passage visible if this is slow. Withhold exact numbering until reconciled and preserve the reading anchor.
- Publish page-index updates independently from the active pager. Do not rebuild the visible page when an unrelated chapter finishes. Freeze the existing source and destination through a turn. Apply pending changes after commit or cancellation. Stop speculative work on close, release session resources and retain completed checkpoints.

**Exit check** — Use controlled worker delays to prove that a blocked unrelated chapter cannot monopolize the queue between batches. Exercise rapid jumps, font changes, rotation, window shifts, page-turn cancellation, session close and reopening another book. No stale result can replace the user's current target.

## Phase 5 — Persist exact boundaries and display trustworthy counts

Maintain three kinds of data. Reuse parsed IR and source metadata. Persist compact page boundaries and chapter summaries. Keep only a bounded set of measured layouts and decoded images in memory.

- Key the index by book revision, source mapping and layout algorithm versions, resolved typography and font revision, locale, density and font scale, effective width and height, paragraph policy, image geometry and publisher layout rules. Include dependencies that affect positions. Exclude purely visual choices.
- Store each chapter's ordered start anchors, continuation information, known covered range, completion flag and count. Commit complete batches atomically. Validate monotonicity, bounds, revision and completeness when reading. Discard only affected cache entries on corruption. A cache miss must never remove books, annotations or saved locations.
- Persist independently completed chapters incrementally. Resume from valid checkpoints after interruption. Bound disk usage by evicting old layout variants. Do not persist rendered pages, bitmaps or Compose objects as the page index.
- Use cumulative counts for global page lookup. With one-based numbering, absolute page equals the sum of all preceding completed chapter counts plus the one-based local page. Never infer a missing count from bytes, virtual lines or sample density.

| Known data | Footer behavior |
|---|---|
| Target position only | Content percentage. |
| Current chapter fully paginated | Exact chapter-local page and count if appropriate, clearly labeled as chapter-relative. |
| All earlier chapters and current page ordinal known | Exact current book page is available. Omit any unknown total. |
| Whole index complete | Exact current page and total alongside the same content-based progress. |

Use existing display preferences and localized resources. Avoid extra loading banners. Completion may change the page label only. It must never move the thumb, rewrite the source anchor or interrupt reading.

| Change | Work to invalidate |
|---|---|
| Width, font metrics, size, line spacing, language or inline styles | Remeasure affected paragraphs and repack their pages. |
| Vertical margins, footer height or block spacing | Repack using existing line geometry when width and text metrics are unchanged. Recompute height-constrained images. |
| Newly resolved image or font dimensions | Recompute from the earliest affected boundary within each dependent chapter and update cumulative counts. |
| Paper texture, text color, brightness or temporary controls | Redraw only, provided geometry is unchanged. |

**Exit check** — Compare sequential and out-of-order results for the same fixture, including every page start. Kill and reopen halfway through indexing, corrupt a single chapter entry, change typography and restore it. Exact totals must match a fresh layout. Warm reopening must reuse valid boundaries. Confirm that changing only paper color schedules no pagination work.

## Phase 6 — Integrate and roll out

Start with plain TXT and simple IR prose, then mixed-script styling and illustrated chapters, then complex blocks. Reuse the measured geometry in continuous mode after the paginated path is stable. Keep continuous scroll anchors independent of page ordinals. Preserve selection, dictionary actions, highlights, speech, annotations, page-turn snapshots and return-to-book behavior.

Use focused host checks via the [project executor](../AGENTS.md). Extend the existing suites where the behavior belongs.

- [TextBookReaderViewTest](../feature/reader/src/test/kotlin/com/linleon/reader/feature/reader/text/TextBookReaderViewTest.kt), [IrViewportFidelityTest](../feature/reader/src/test/kotlin/com/linleon/reader/feature/reader/text/IrViewportFidelityTest.kt) and [WindowPaginationStabilityTest](../feature/reader/src/test/kotlin/com/linleon/reader/feature/reader/text/WindowPaginationStabilityTest.kt) cover packing, bounds, reflow and navigation across windows.
- [TextPagedFooterLabelTest](../feature/reader/src/test/kotlin/com/linleon/reader/feature/reader/text/TextPagedFooterLabelTest.kt), [NativeBookIrSessionLayoutTest](../feature/reader/src/test/kotlin/com/linleon/reader/feature/reader/ir/NativeBookIrSessionLayoutTest.kt) and [IndexedTextBookTest](../core/model/src/test/kotlin/com/linleon/reader/model/IndexedTextBookTest.kt) cover numbering, source mapping and TXT checkpoints.
- Add focused scheduler and persistence tests using deterministic delayed jobs, plus a host rendering fixture comparing planned line ranges with actual Compose output. A connected phone is unnecessary for these checks.

Record time to first readable page, cold seek delay, adjacent turn latency, time to exact total, peak memory, index size and cancellation delay separately. Compare identical inputs before and after each rollout step. Report performance as measured, including the slowest illustrated or unchaptered case. Remove the old estimator from a route once its measured path passes the fixtures. If a fallback remains, keep its results out of the exact index.

**First implementation handoff** — Begin with Phase 1. Demonstrate a cold jump to a chapter and a 73% seek with no complete page index. Preserve that same behavior as later phases replace estimated page layout and add background indexing.
