# Reader features

Reader opens **EPUB, PDF, Markdown and TXT** books on Android.

## Library and discovery

| Task | What you can do |
| --- | --- |
| Import | Pick a file (`.epub`, `.pdf`, `.txt`, `.md`, `.markdown`) or a folder through Android’s file picker. |
| Folder scan rules | Save per-folder rules for subfolders, enabled formats, TXT discovery with optional minimum size, hidden files/folders (off by default), excluded paths and glob patterns (`*.draft.txt`). Preview matched and skipped files with reasons before scanning. |
| Find a book | Search by title or author, switch between grid and list, and sort by last opened, recently added, title or author. |
| Organize | Create collections, assign books and filter by collection. Long-press a book to edit metadata, refresh or remove it while keeping the source file intact. |
| Settings & updates | Choose an app interface language (System, English, 中文, Español, 日本語, Français) and check GitHub Releases for updates (manual or optional startup check). |

## Reading and display

Tap the center of the page to show the reading controls. Open **Display settings** to adjust typography and navigation.

| Tab | Controls |
| --- | --- |
| **Theme** | Light, Sepia, Dark and OLED presets, brightness, and a Custom theme with six-digit hex values. |
| **Font** | Font size (0.6×–2.5×), weight, searchable device and imported fonts (TTF/OTF/WOFF2), live sample preview from the open book, and safe fallback if a font file disappears. |
| **Layout** | Line, paragraph and letter spacing, horizontal and vertical margins, alignment, hyphenation, landscape columns and publisher style controls. |
| **Navigation** | Horizontal pages or continuous scroll, animated turns, volume-key turns, and **Keep screen on +10 min** with remaining countdown and cancel control (independent of the speech sleep timer). |

## TXT, Markdown and automatic structure

- Plain-text paragraphs and Markdown headings, lists, bold/italic/code, links, blockquotes and fenced code blocks render without changing the original file.
- **Titles & headings** offers separate switches for suggesting a library title (never overwrites manual edits) and detecting chapter headings via presets (`333.`, `333. Return`, `Chapter 12`, `第十二章`), custom regex with inline validation, context preview, Undo/Rescan and an opt-in on-device LLM review hook (uses offline pattern matching when no local model is installed).

## Language, lookup and speech

- **Dictionary & translate** supports offline dictionary/translator apps via `ACTION_PROCESS_TEXT` and requires explicit consent before opening an online translator for the selected text only.
- **Remote sources** — Add, edit or delete SMB, OPDS and Calibre profiles, browse catalogs and download books for offline reading.
- **Read aloud** — Uses Android system TextToSpeech (offline device voices, speed, pitch and sleep timer) with zero bundled neural TTS runtime bloat.

## Packaging

- Builds emit split APKs for **`arm64-v8a`**, **`armeabi-v7a`**, and **`universal`** (including emulators), plus a Play Store **AAB** bundle.
- Signed release builds require the four GitHub signing secrets (`ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, `ANDROID_KEY_PASSWORD`); without them, `scripts/release.sh` publishes debug-signed preview APKs.

[Build and run Reader](README.md) · [Roadmap](ROADMAP.md)
