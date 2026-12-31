# Reader roadmap

These proposed milestones continue [Phases 0–6](IMPLEMENTATION_PLAN.md). See the [feature list](FEATURES.md) for what works today. The order reflects dependencies, with no release dates assigned.

## Phase 7. System fonts and screen timeout

| Change | Check |
| --- | --- |
| Expand the Font tab with a searchable list of font families the device makes available to Reader. Show a sample from the open book, keep imported fonts available and fall back gracefully when a font disappears. | Switch between serif, sans-serif and monospace in the same passage. Confirm the rendered text changes, the choice survives restart and missing glyphs remain readable. |
| Add **Keep screen on for 10 more minutes** to the reader. Show remaining time and let the reader extend or cancel it. Apply it only while the book is visible, independently of the speech sleep timer. | With a short system timeout, leave a book untouched. The display stays awake during the interval. Expiry, cancellation or leaving the reader restores normal screen behavior without changing system settings. |

## Phase 8. TXT and Markdown books

Open `.txt`, `.md` and `.markdown` through the existing file picker. Preserve plain-text paragraphs and render Markdown headings, lists, emphasis, links and code blocks. Reuse the existing reading settings, bookmarks and progress. Keep the original files unchanged.

**Check** — Import a plain-text novel and a Markdown document. Resize the text, bookmark a passage and reopen both after a restart. Verify the same passages and compare each source file with its original.

## Phase 9. Automatic titles and chapter headings

Build on Phase 8. Give users separate switches for suggesting a **library title** and finding **chapter headings**. Prefer an explicit title or first Markdown H1 for the book. Otherwise suggest a plausible opening title or use the filename. Never overwrite a manually edited title.

Start with offline pattern matching. Users can turn detection off, pick a preset or save a custom regular expression. Preview matches with surrounding lines before applying a rule to the book.

| Example line | Expected treatment |
| --- | --- |
| `333.` | A chapter heading under the numbered-line preset |
| `333. The Return` | A heading under the number-and-title preset |
| `Chapter 12` or `第十二章` | A heading under the matching language preset |
| `333.5 miles` or `He counted 333.` | Body text |
| `## The Return` | An explicit Markdown heading, added once |

For the numbered-line preset, match each line against `^[ \t]*[0-9]+\.[ \t]*$`. In Markdown, preserve explicit headings and skip code blocks and lists. Allow an isolated `333.` between blank lines as a candidate when this preset is enabled. Explain invalid patterns in the preview and let users undo or rescan.

Render accepted headings with a distinct size, weight and spacing. Keep a heading with the following paragraph where possible and add it to the table of contents. Save the structure separately so changing a rule preserves the source, bookmarks and reading position.

**Check** — Run the examples above with detection on and off. Try a custom rule and an invalid one. Confirm the preview, formatted headings and contents links agree. Reapply the rule without duplicating entries.

### Optional on-device language model (LLM)

If a compatible local model is available, offer it as an opt-in second pass for ambiguous lines or a missing book title. Show its suggestions for review. Keep book text on the device and retain the pattern-based path when the model is absent, disabled or fails.

**Check** — In airplane mode, try the same book with and without a model. Reject a suggestion and verify the original title and chapter list are preserved.

## Phase 10. Local discovery and exclusions

Extend folder import with saved scan settings for each user-selected folder. Folder rules can ship independently. TXT and Markdown discovery requires Phase 8.

- Choose folders, include or skip subfolders, and exclude specific files, folders or filename patterns. Explicit exclusions take priority.
- Let users choose formats. Give TXT its own discovery switch and optional minimum size so short notes can be skipped while still allowing manual import.
- Offer separate switches for hidden files and hidden folders, both off by default for new scans. Explain when a file provider does not expose hidden entries.
- Preview matched and skipped files with reasons. Rescan without duplicating books or losing metadata edits. Changing scan rules must leave existing books and source files intact.

**Check** — Scan a folder containing an EPUB, a tiny TXT note, a TXT novel, a Markdown file, a hidden file, a hidden folder and an excluded subfolder. Toggle each rule separately, then rescan twice. Only eligible files should appear, once each.

## Phase 11. Language and lookup tools

The [offline dictionary implementation plan](docs/dictionaries/DICTIONARY_IMPLEMENTATION_PLAN.md) covers MDict, Reader JSON, CSV/TSV, StarDict, Yomitan and Lingvo DSL imports, lookup and verification.

| Change | Check |
| --- | --- |
| **Interface language** — Follow the device language by default and allow an app-specific choice. Localize the library, reader, settings, dialogs and accessibility labels. | Switch languages and reopen the app. The interface follows the saved choice while the book text, reading position and speech voice stay unchanged. |
| **Dictionary** — Select a word and open a compact definition without losing the passage. Support an installed or offline dictionary where available. | Look up a known and an unknown word, then try with no dictionary installed. Dismissing the result returns to the selection. |
| **Translation** — Select text, choose a target language and show the translation alongside the original. Prefer offline translation and request explicit consent before sending selected text to an online service. | Translate a sentence, change target language and test offline or declined access. Never send unselected text or change the book. |

Dictionary and translation depend on reliable text selection. Start with reflowable books and offer the actions on PDF pages only when selectable text is available.

## Phase 12. Hybrid Rust IR engine & native math (V1 → V2)

Reflowable books (EPUB 2/3, AZW3/KF8, MOBI) are parsed in a portable Rust workspace (`reader-ir` + `reader-parser`) into a binary Intermediate Representation (`RBIR`) and rendered natively in Kotlin/Compose, with one-tap **Fast (Native IR)** vs. **Compatibility (WebView)** switching.

- **V1 (Current):**
  - Universal Rust parser with PalmDOC + **HUFF/CDIC** decompression for MOBI/AZW3.
  - `RendererCapabilities` negotiation between host frontend and Rust parser (`supports_svg`, `supports_math`, `max_table_columns`).
  - Native SVG rendering (`Block::Svg` and `.svg` resources) rasterized on demand in Rust via `linebender/resvg` (zero Android SVG library dependencies).
  - Semantic `Block::Math` / `Inline::Math` (MathML & LaTeX) with a feature toggle (`irNativeMathEnabled`), rendered to theme-tinted PNG bitmaps in V1 with long-press raw formula copy.
- **V2 (Planned):**
  - **Selectable native math rendering:** Replace V1 bitmap math rendering with a native selectable layout engine (preserving the same semantic `Block::Math` / `Inline::Math` IR nodes) so users can select, highlight, and annotate individual terms and sub-expressions inside equations on both Android Compose and a future desktop GPUI frontend.
  - **Interactive inline links & footnotes:** Jump directly to in-chapter `#id` anchors, footnote popovers, and external links from `IrTextSpan.linkHref`.
  - **Native stacked Ruby/Furigana layout** and full GFM Markdown (pipe tables, task lists, nested inline styles).

## Phase 13. WebDAV backup & sync

Add optional, user-configured WebDAV sync (Nextcloud, Nutstore/坚果云, Synology NAS, or any standard WebDAV endpoint) on top of the existing JSON backup format.

- **Account setup & credentials:** Server URL, username, app password (stored encrypted via Android Keystore), remote folder path, and connection test.
- **Manual & automatic backup:** Upload and restore the full Reader backup bundle (reading progress, bookmarks, highlights, notes, collections, reader settings, and text replacement rules) with timestamped snapshots.
- **Conflict handling:** Compare local vs. remote progress timestamps per book and offer clear "keep newest", "use remote", or "keep local" resolution without silently overwriting highlights or notes.

**Check** — Configure a WebDAV endpoint, back up on device A, restore on device B, verify progress/bookmarks/highlights/rules match, then advance a book on device B and verify conflict-safe sync back to device A.

