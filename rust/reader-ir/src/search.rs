//! Full-text and structured search engine for `reader-ir`.
//!
//! Supports literal substring search, whole-word matching, regular expressions,
//! block-kind scope filtering (e.g. titles/headings only, body text, tables, footnotes,
//! code blocks, captions), chapter-range filtering, and caller-selected response fields
//! (`search_fields` bitmask) so callers only pay for the metadata they need.

use std::collections::HashMap;

use regex::{Regex, RegexBuilder};

use crate::{Block, BookManifest, ChapterIr, Inline};

#[cfg(any(
    feature = "epub",
    feature = "mobi",
    feature = "markdown",
    feature = "txt"
))]
use crate::OpenedBook;

/// Query matching mode.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
#[repr(u8)]
pub enum SearchMode {
    /// Literal substring match (SIMD-accelerated via `regex` literal prefilter).
    #[default]
    Literal = 0,
    /// Regular expression match using Rust `regex` syntax.
    Regex = 1,
}

impl SearchMode {
    pub fn from_u8(v: u8) -> Self {
        match v {
            1 => Self::Regex,
            _ => Self::Literal,
        }
    }
}

/// Bitmask controlling which IR block types are searched.
pub mod search_scope {
    /// Chapter titles (when synthesized) and `Block::Heading` blocks.
    pub const TITLES: u32 = 1 << 0;
    /// `Block::Paragraph` blocks.
    pub const PARAGRAPHS: u32 = 1 << 1;
    /// `Block::BlockQuote` blocks.
    pub const QUOTES: u32 = 1 << 2;
    /// `Block::ListItem` blocks.
    pub const LISTS: u32 = 1 << 3;
    /// `Block::Table` cell text.
    pub const TABLES: u32 = 1 << 4;
    /// `Block::CodeBlock` source code.
    pub const CODE: u32 = 1 << 5;
    /// `Block::Footnote` blocks.
    pub const FOOTNOTES: u32 = 1 << 6;
    /// Image/SVG alt text and captions.
    pub const CAPTIONS: u32 = 1 << 7;

    /// Convenience alias for searching only chapter & section titles.
    pub const TITLES_ONLY: u32 = TITLES;
    /// All standard readable body text (matches default reader search).
    pub const ALL_TEXT: u32 = TITLES | PARAGRAPHS | QUOTES | LISTS | TABLES | CODE | FOOTNOTES;
    /// Everything including image/SVG captions and alt text.
    pub const ALL: u32 = ALL_TEXT | CAPTIONS;
}

/// Bitmask controlling which optional fields are computed and populated in each [`SearchHit`].
pub mod search_fields {
    /// Populate `chapter_title`.
    pub const CHAPTER_TITLE: u32 = 1 << 0;
    /// Populate `section_heading` (nearest preceding heading inside the chapter).
    pub const SECTION_HEADING: u32 = 1 << 1;
    /// Populate `snippet`, `match_start_utf16`, and `match_end_utf16`.
    pub const SNIPPET: u32 = 1 << 2;
    /// Populate `block_kind`.
    pub const BLOCK_KIND: u32 = 1 << 3;
    /// Populate `virtual_page`, `progression`, and `SearchResult::total_virtual_pages`.
    pub const PAGE_ESTIMATE: u32 = 1 << 4;

    /// Minimal location-only response (fastest).
    pub const LOCATION_ONLY: u32 = 0;
    /// Default fields needed by the reader search UI.
    pub const DEFAULT_UI: u32 = CHAPTER_TITLE | SNIPPET | PAGE_ESTIMATE;
    /// All available metadata fields.
    pub const ALL: u32 = CHAPTER_TITLE | SECTION_HEADING | SNIPPET | BLOCK_KIND | PAGE_ESTIMATE;
}

/// Block kind classification for a search match.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
#[repr(u8)]
pub enum SearchBlockKind {
    #[default]
    Unknown = 0,
    Title = 1,
    Heading = 2,
    Paragraph = 3,
    BlockQuote = 4,
    ListItem = 5,
    Table = 6,
    CodeBlock = 7,
    Footnote = 8,
    Caption = 9,
}

impl SearchBlockKind {
    pub fn as_str(self) -> &'static str {
        match self {
            Self::Unknown => "unknown",
            Self::Title => "title",
            Self::Heading => "heading",
            Self::Paragraph => "paragraph",
            Self::BlockQuote => "blockquote",
            Self::ListItem => "list_item",
            Self::Table => "table",
            Self::CodeBlock => "code",
            Self::Footnote => "footnote",
            Self::Caption => "caption",
        }
    }

    fn scope_bit(self) -> u32 {
        match self {
            Self::Title | Self::Heading => search_scope::TITLES,
            Self::Paragraph => search_scope::PARAGRAPHS,
            Self::BlockQuote => search_scope::QUOTES,
            Self::ListItem => search_scope::LISTS,
            Self::Table => search_scope::TABLES,
            Self::CodeBlock => search_scope::CODE,
            Self::Footnote => search_scope::FOOTNOTES,
            Self::Caption => search_scope::CAPTIONS,
            Self::Unknown => 0,
        }
    }
}

/// Customizable search request for [`OpenedBook::search`] and [`search_chapter`].
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct SearchQuery {
    pub query: String,
    pub mode: SearchMode,
    pub case_sensitive: bool,
    pub whole_word: bool,
    /// Bitmask from [`search_scope`]. Zero defaults to [`search_scope::ALL_TEXT`].
    pub scope_mask: u32,
    /// Bitmask from [`search_fields`].
    pub include_fields: u32,
    /// Optional inclusive start chapter index (0-based).
    pub chapter_start: Option<u32>,
    /// Optional inclusive end chapter index (0-based).
    pub chapter_end: Option<u32>,
    /// Maximum number of hits to return.
    pub max_results: usize,
    /// Number of Unicode scalar values before/after a match in `snippet`.
    pub snippet_radius: usize,
    /// Logical characters per virtual page (used when `search_fields::PAGE_ESTIMATE` is set).
    pub chars_per_page: u32,
}

impl SearchQuery {
    pub const DEFAULT_MAX_RESULTS: usize = 200;
    pub const DEFAULT_SNIPPET_RADIUS: usize = 36;
    pub const DEFAULT_CHARS_PER_PAGE: u32 = 1024;

    pub fn literal(query: impl Into<String>) -> Self {
        Self {
            query: query.into(),
            mode: SearchMode::Literal,
            case_sensitive: false,
            whole_word: false,
            scope_mask: search_scope::ALL_TEXT,
            include_fields: search_fields::ALL,
            chapter_start: None,
            chapter_end: None,
            max_results: Self::DEFAULT_MAX_RESULTS,
            snippet_radius: Self::DEFAULT_SNIPPET_RADIUS,
            chars_per_page: Self::DEFAULT_CHARS_PER_PAGE,
        }
    }

    pub fn regex(pattern: impl Into<String>) -> Self {
        Self {
            mode: SearchMode::Regex,
            ..Self::literal(pattern)
        }
    }

    pub fn titles_only(query: impl Into<String>) -> Self {
        Self {
            scope_mask: search_scope::TITLES_ONLY,
            ..Self::literal(query)
        }
    }
}

/// A single search hit returned by the Rust IR engine.
#[derive(Debug, Clone, PartialEq)]
pub struct SearchHit {
    /// 0-based chapter index in `manifest.chapters`.
    pub chapter_index: u32,
    /// 0-based visible block slot index inside the chapter (aligned with Kotlin `TextBookWindow`).
    pub slot_index: u32,
    /// Total visible block slots in the chapter (used to map `slot_index` to virtual `lineIndex`).
    pub slot_count: u32,
    /// UTF-16 code unit offset of the match within the matched slot's text.
    pub char_offset_utf16: u32,
    /// UTF-16 code unit length of the matched text.
    pub match_len_utf16: u32,
    /// Populated when `search_fields::CHAPTER_TITLE` is requested.
    pub chapter_title: String,
    /// Nearest preceding heading text inside the chapter when `search_fields::SECTION_HEADING` is requested.
    pub section_heading: String,
    /// Surrounding context snippet when `search_fields::SNIPPET` is requested.
    pub snippet: String,
    /// UTF-16 start offset of the match inside `snippet` (`0` if snippet not requested).
    pub match_start_utf16: u32,
    /// UTF-16 end offset of the match inside `snippet` (`0` if snippet not requested).
    pub match_end_utf16: u32,
    /// Block kind when `search_fields::BLOCK_KIND` is requested (`Unknown` otherwise).
    pub block_kind: SearchBlockKind,
    /// 1-based deterministic virtual page estimate when `search_fields::PAGE_ESTIMATE` is requested (`0` otherwise).
    pub virtual_page: u32,
    /// Book-wide progression in `0.0..=1.0` when `search_fields::PAGE_ESTIMATE` is requested (`0.0` otherwise).
    pub progression: f64,
}

/// Aggregated search response returned by [`OpenedBook::search`] and [`BookSearchIndex::search`].
#[derive(Debug, Clone, PartialEq)]
pub struct SearchResult {
    pub hits: Vec<SearchHit>,
    /// True if at least one additional match existed beyond `query.max_results`.
    pub has_more: bool,
    /// Total deterministic virtual pages across the book (when `PAGE_ESTIMATE` is requested, else `0`).
    pub total_virtual_pages: u32,
    /// Number of chapters scanned during this query.
    pub chapters_searched: u32,
}

/// Incremental batch response returned by [`SearchCursor::next_batch`].
#[derive(Debug, Clone, PartialEq)]
pub struct SearchBatchResult {
    /// Newly discovered hits in this batch (up to `batch_size`).
    pub hits: Vec<SearchHit>,
    /// Cumulative number of hits emitted by this cursor so far.
    pub total_found: usize,
    /// True once the entire requested chapter range has been scanned.
    pub is_complete: bool,
    /// True if at least one more match exists beyond the hits emitted so far.
    pub has_more: bool,
    /// Total deterministic virtual pages across the book (when `PAGE_ESTIMATE` is requested, else `0`).
    pub total_virtual_pages: u32,
    /// Cumulative number of chapters scanned by this cursor so far.
    pub chapters_searched: u32,
}

/// Stateful streaming search cursor that yields hits in bounded batches without
/// rescanning earlier chapters or slots.
pub struct SearchCursor {
    regex: Regex,
    query: SearchQuery,
    scope_mask: u32,
    manifest: BookManifest,
    virtual_starts: Vec<u64>,
    total_virtual_lines: u64,
    char_starts: Vec<u64>,
    total_virtual_pages: u32,
    end_ch: usize,
    next_ch: usize,
    next_slot_pos: usize,
    next_byte_offset: usize,
    total_found: usize,
    chapters_searched: u32,
    chapter_counted: bool,
    finished: bool,
}

impl SearchCursor {
    /// Constructs a new streaming cursor over `manifest` for `query`.
    /// Returns `Ok(None)` when the query is blank or the chapter range is empty.
    pub fn new(manifest: BookManifest, query: SearchQuery) -> Result<Option<Self>, String> {
        let Some(regex) = compile_query_regex(&query)? else {
            return Ok(None);
        };
        let chapter_count = manifest.chapters.len();
        if chapter_count == 0 {
            return Ok(None);
        }
        let start_ch = (query.chapter_start.unwrap_or(0) as usize).min(chapter_count - 1);
        let end_ch = (query
            .chapter_end
            .unwrap_or((chapter_count - 1) as u32) as usize)
            .min(chapter_count - 1);
        if start_ch > end_ch {
            return Ok(None);
        }
        let scope_mask = if query.scope_mask == 0 {
            search_scope::ALL_TEXT
        } else {
            query.scope_mask
        };
        let (virtual_starts, total_virtual_lines, char_starts, total_c) =
            compute_chapter_weights(&manifest);
        let cpp = query.chars_per_page.max(1);
        let total_virtual_pages = if (query.include_fields & search_fields::PAGE_ESTIMATE) != 0 {
            ((total_c.saturating_sub(1) / cpp as u64) + 1).min(u32::MAX as u64) as u32
        } else {
            0
        };
        Ok(Some(Self {
            regex,
            query,
            scope_mask,
            manifest,
            virtual_starts,
            total_virtual_lines,
            char_starts,
            total_virtual_pages,
            end_ch,
            next_ch: start_ch,
            next_slot_pos: 0,
            next_byte_offset: 0,
            total_found: 0,
            chapters_searched: 0,
            chapter_counted: false,
            finished: false,
        }))
    }

    pub fn include_fields(&self) -> u32 {
        self.query.include_fields
    }

    pub fn is_finished(&self) -> bool {
        self.finished
    }

    /// Fetches up to `batch_size` additional hits, peeking one match ahead so
    /// `has_more` and `is_complete` are always exact.
    pub fn next_batch_with_loader<F>(
        &mut self,
        index: &mut BookSearchIndex,
        batch_size: usize,
        mut load_chapter: F,
    ) -> SearchBatchResult
    where
        F: FnMut(u32) -> Result<ChapterIr, String>,
    {
        if self.finished || batch_size == 0 {
            return SearchBatchResult {
                hits: Vec::new(),
                total_found: self.total_found,
                is_complete: self.finished,
                has_more: !self.finished,
                total_virtual_pages: self.total_virtual_pages,
                chapters_searched: self.chapters_searched,
            };
        }

        let include = self.query.include_fields;
        let want_chapter_title = (include & search_fields::CHAPTER_TITLE) != 0;
        let want_section = (include & search_fields::SECTION_HEADING) != 0;
        let want_snippet = (include & search_fields::SNIPPET) != 0;
        let want_kind = (include & search_fields::BLOCK_KIND) != 0;
        let want_page = (include & search_fields::PAGE_ESTIMATE) != 0;
        let denom = self.total_virtual_lines.saturating_sub(1).max(1) as f64;
        let cpp = self.query.chars_per_page.max(1) as u64;
        let mut hits = Vec::with_capacity(batch_size.min(64));

        while self.next_ch <= self.end_ch {
            let ch_idx = self.next_ch;
            let key = ch_idx as u32;
            if !index.chapters.contains_key(&key) {
                let ref_index = self.manifest.chapters[ch_idx].index;
                match load_chapter(ref_index) {
                    Ok(chapter) => {
                        index.get_or_build_from_chapter(&self.manifest, ch_idx, &chapter);
                    }
                    Err(_) => {
                        self.next_ch += 1;
                        self.next_slot_pos = 0;
                        self.next_byte_offset = 0;
                        self.chapter_counted = false;
                        continue;
                    }
                }
            }
            let Some(indexed) = index.chapters.get(&key) else {
                self.next_ch += 1;
                self.next_slot_pos = 0;
                self.next_byte_offset = 0;
                self.chapter_counted = false;
                continue;
            };
            if !self.chapter_counted {
                self.chapters_searched += 1;
                self.chapter_counted = true;
            }

            let v_start = self.virtual_starts[ch_idx];
            let v_end = self
                .virtual_starts
                .get(ch_idx + 1)
                .copied()
                .unwrap_or(self.total_virtual_lines);
            let v_span = v_end.saturating_sub(v_start).max(1);
            let c_start = self.char_starts[ch_idx];
            let slot_count = indexed.slot_count.max(1);

            while self.next_slot_pos < indexed.slots.len() {
                let slot = &indexed.slots[self.next_slot_pos];
                if (slot.kind.scope_bit() & self.scope_mask) == 0 {
                    self.next_slot_pos += 1;
                    self.next_byte_offset = 0;
                    continue;
                }
                while self.next_byte_offset <= slot.text.len() {
                    let Some(m) = self.regex.find_at(&slot.text, self.next_byte_offset) else {
                        break;
                    };
                    let m_start = m.start();
                    let m_end = m.end();
                    if m_end == m_start {
                        if m_start >= slot.text.len() {
                            break;
                        }
                        let next_char_len = slot.text[m_start..]
                            .chars()
                            .next()
                            .map(|c| c.len_utf8())
                            .unwrap_or(1);
                        self.next_byte_offset = m_start + next_char_len;
                        continue;
                    }

                    // Peek-stop on the (batch_size + 1)-th match without consuming it so
                    // `has_more` is exact even when total hits is a multiple of `batch_size`.
                    if hits.len() >= batch_size {
                        self.next_byte_offset = m_start;
                        return SearchBatchResult {
                            hits,
                            total_found: self.total_found,
                            is_complete: false,
                            has_more: true,
                            total_virtual_pages: self.total_virtual_pages,
                            chapters_searched: self.chapters_searched,
                        };
                    }

                    let char_offset_utf16 = utf16_len(&slot.text[..m_start]);
                    let match_len_utf16 = utf16_len(&slot.text[m_start..m_end]);
                    let (snippet, match_start_utf16, match_end_utf16) = if want_snippet {
                        build_snippet(&slot.text, m_start, m_end, self.query.snippet_radius)
                    } else {
                        (String::new(), 0, 0)
                    };
                    let (virtual_page, progression) = if want_page {
                        let v_line =
                            v_start + ((slot.slot_index as u64) * v_span) / (slot_count as u64);
                        let prog = (v_line as f64 / denom).clamp(0.0, 1.0);
                        let char_in_slot = slot.text[..m_start].chars().count() as u64;
                        let global_char = c_start + slot.chapter_char_offset as u64 + char_in_slot;
                        let v_page = ((global_char / cpp) + 1).min(u32::MAX as u64) as u32;
                        (v_page, prog)
                    } else {
                        (0, 0.0)
                    };

                    hits.push(SearchHit {
                        chapter_index: key,
                        slot_index: slot.slot_index,
                        slot_count,
                        char_offset_utf16,
                        match_len_utf16,
                        chapter_title: if want_chapter_title {
                            indexed.chapter_title.clone()
                        } else {
                            String::new()
                        },
                        section_heading: if want_section {
                            slot.section_heading.clone()
                        } else {
                            String::new()
                        },
                        snippet,
                        match_start_utf16,
                        match_end_utf16,
                        block_kind: if want_kind {
                            slot.kind
                        } else {
                            SearchBlockKind::Unknown
                        },
                        virtual_page,
                        progression,
                    });
                    self.total_found += 1;
                    self.next_byte_offset = m_end;
                }
                self.next_slot_pos += 1;
                self.next_byte_offset = 0;
            }

            self.next_ch += 1;
            self.next_slot_pos = 0;
            self.next_byte_offset = 0;
            self.chapter_counted = false;
        }

        self.finished = true;
        SearchBatchResult {
            hits,
            total_found: self.total_found,
            is_complete: true,
            has_more: false,
            total_virtual_pages: self.total_virtual_pages,
            chapters_searched: self.chapters_searched,
        }
    }

    /// Convenience wrapper that loads uncached chapters from an [`OpenedBook`].
    #[cfg(any(
        feature = "epub",
        feature = "mobi",
        feature = "markdown",
        feature = "txt"
    ))]
    pub fn next_batch(
        &mut self,
        book: &mut OpenedBook,
        index: &mut BookSearchIndex,
        batch_size: usize,
    ) -> SearchBatchResult {
        self.next_batch_with_loader(index, batch_size, |ch_ref| book.load_chapter(ch_ref))
    }
}

/// Compact per-chapter searchable representation cached lazily by [`BookSearchIndex`].
#[derive(Debug, Clone)]
struct IndexedSlot {
    slot_index: u32,
    kind: SearchBlockKind,
    text: String,
    /// Nearest preceding heading text in this chapter (empty if none).
    section_heading: String,
    /// Cumulative char offset within the chapter at the start of this slot.
    chapter_char_offset: u32,
}

#[derive(Debug, Clone)]
struct IndexedChapter {
    chapter_title: String,
    slot_count: u32,
    slots: Vec<IndexedSlot>,
}

/// Lazily populated in-memory plain-text search cache for an [`OpenedBook`].
///
/// The first search extracts only the searchable text slots from each scanned chapter
/// (skipping layout extensions, RBIR encoding, and Kotlin allocations). Subsequent searches
/// scan directly over cached UTF-8 strings in memory.
#[derive(Debug, Default)]
pub struct BookSearchIndex {
    chapters: HashMap<u32, IndexedChapter>,
}

impl BookSearchIndex {
    pub fn new() -> Self {
        Self {
            chapters: HashMap::new(),
        }
    }

    pub fn clear(&mut self) {
        self.chapters.clear();
    }

    pub fn cached_chapter_count(&self) -> usize {
        self.chapters.len()
    }

    fn get_or_build_from_chapter(
        &mut self,
        manifest: &BookManifest,
        chapter_idx: usize,
        chapter: &ChapterIr,
    ) -> &IndexedChapter {
        let key = chapter_idx as u32;
        self.chapters
            .entry(key)
            .or_insert_with(|| build_indexed_chapter(manifest, chapter_idx, chapter))
    }
}

const REGEX_SIZE_LIMIT_BYTES: usize = 2 * 1024 * 1024;
const MIN_CHAPTER_WEIGHT: u64 = 1_000;

fn compile_query_regex(query: &SearchQuery) -> Result<Option<Regex>, String> {
    let raw = query.query.trim();
    if raw.is_empty() {
        return Ok(None);
    }
    let pattern = match query.mode {
        SearchMode::Literal => {
            let escaped = regex::escape(raw);
            if query.whole_word {
                format!(r"\b(?:{escaped})\b")
            } else {
                escaped
            }
        }
        SearchMode::Regex => {
            if query.whole_word {
                format!(r"\b(?:{raw})\b")
            } else {
                raw.to_string()
            }
        }
    };
    RegexBuilder::new(&pattern)
        .case_insensitive(!query.case_sensitive)
        .size_limit(REGEX_SIZE_LIMIT_BYTES)
        .build()
        .map(Some)
        .map_err(|e| format!("Invalid search pattern: {e}"))
}

fn needs_chapter_heading(manifest: &BookManifest, chapter: &ChapterIr) -> bool {
    if manifest.chapters.len() <= 1
        || chapter.title.trim().is_empty()
        || matches!(chapter.blocks.first(), Some(Block::Heading { .. }))
    {
        return false;
    }
    let prev_idx = chapter.chapter_index.checked_sub(1);
    let prev_title = prev_idx
        .and_then(|idx| manifest.chapters.get(idx as usize))
        .map(|c| c.title.trim());
    match prev_title {
        None => true,
        Some(prev) => prev != chapter.title.trim(),
    }
}

fn flatten_inlines(inlines: &[Inline]) -> String {
    let mut out = String::new();
    for inl in inlines {
        inl.plain_text_into(&mut out);
    }
    out
}

fn flatten_table(rows: &[crate::TableRow]) -> String {
    let mut out = String::new();
    for (r_idx, row) in rows.iter().enumerate() {
        if r_idx > 0 {
            out.push(' ');
        }
        for (c_idx, cell) in row.cells.iter().enumerate() {
            if c_idx > 0 {
                out.push(' ');
            }
            out.push_str(&cell.plain_text());
        }
    }
    out
}

fn build_indexed_chapter(
    manifest: &BookManifest,
    chapter_idx: usize,
    chapter: &ChapterIr,
) -> IndexedChapter {
    let chapter_title = if !chapter.title.trim().is_empty() {
        chapter.title.trim().to_string()
    } else {
        manifest
            .chapters
            .get(chapter_idx)
            .map(|c| c.title.trim().to_string())
            .unwrap_or_default()
    };

    let mut slots = Vec::new();
    let mut slot_count: u32 = 0;
    let mut chapter_chars: u32 = 0;
    let mut current_heading = String::new();

    if needs_chapter_heading(manifest, chapter) {
        let title_text = chapter.title.trim().to_string();
        current_heading = title_text.clone();
        let len = title_text.chars().count() as u32;
        slots.push(IndexedSlot {
            slot_index: slot_count,
            kind: SearchBlockKind::Title,
            text: title_text,
            section_heading: current_heading.clone(),
            chapter_char_offset: chapter_chars,
        });
        chapter_chars = chapter_chars.saturating_add(len);
        slot_count += 1;
    }

    for block in &chapter.blocks {
        match block {
            Block::Heading { inlines, .. } => {
                let text = flatten_inlines(inlines).trim().to_string();
                if text.is_empty() {
                    continue;
                }
                current_heading = text.clone();
                let len = text.chars().count() as u32;
                slots.push(IndexedSlot {
                    slot_index: slot_count,
                    kind: SearchBlockKind::Heading,
                    text,
                    section_heading: current_heading.clone(),
                    chapter_char_offset: chapter_chars,
                });
                chapter_chars = chapter_chars.saturating_add(len);
                slot_count += 1;
            }
            Block::Paragraph { inlines, .. } => {
                let text = flatten_inlines(inlines);
                if text.trim().is_empty() {
                    continue;
                }
                let len = text.chars().count() as u32;
                slots.push(IndexedSlot {
                    slot_index: slot_count,
                    kind: SearchBlockKind::Paragraph,
                    text,
                    section_heading: current_heading.clone(),
                    chapter_char_offset: chapter_chars,
                });
                chapter_chars = chapter_chars.saturating_add(len);
                slot_count += 1;
            }
            Block::BlockQuote { inlines, .. } => {
                let text = flatten_inlines(inlines);
                if text.trim().is_empty() {
                    continue;
                }
                let len = text.chars().count() as u32;
                slots.push(IndexedSlot {
                    slot_index: slot_count,
                    kind: SearchBlockKind::BlockQuote,
                    text,
                    section_heading: current_heading.clone(),
                    chapter_char_offset: chapter_chars,
                });
                chapter_chars = chapter_chars.saturating_add(len);
                slot_count += 1;
            }
            Block::ListItem { inlines, .. } => {
                let text = flatten_inlines(inlines);
                if text.trim().is_empty() {
                    continue;
                }
                let len = text.chars().count() as u32;
                slots.push(IndexedSlot {
                    slot_index: slot_count,
                    kind: SearchBlockKind::ListItem,
                    text,
                    section_heading: current_heading.clone(),
                    chapter_char_offset: chapter_chars,
                });
                chapter_chars = chapter_chars.saturating_add(len);
                slot_count += 1;
            }
            Block::Footnote { inlines, .. } => {
                let text = flatten_inlines(inlines);
                if text.trim().is_empty() {
                    continue;
                }
                let len = text.chars().count() as u32;
                slots.push(IndexedSlot {
                    slot_index: slot_count,
                    kind: SearchBlockKind::Footnote,
                    text,
                    section_heading: current_heading.clone(),
                    chapter_char_offset: chapter_chars,
                });
                chapter_chars = chapter_chars.saturating_add(len);
                slot_count += 1;
            }
            Block::CodeBlock { code, .. } => {
                if code.trim().is_empty() {
                    continue;
                }
                let len = code.chars().count() as u32;
                slots.push(IndexedSlot {
                    slot_index: slot_count,
                    kind: SearchBlockKind::CodeBlock,
                    text: code.clone(),
                    section_heading: current_heading.clone(),
                    chapter_char_offset: chapter_chars,
                });
                chapter_chars = chapter_chars.saturating_add(len);
                slot_count += 1;
            }
            Block::Table { rows, .. } => {
                if rows.is_empty() {
                    continue;
                }
                let text = flatten_table(rows);
                let len = text.chars().count() as u32;
                if !text.trim().is_empty() {
                    slots.push(IndexedSlot {
                        slot_index: slot_count,
                        kind: SearchBlockKind::Table,
                        text,
                        section_heading: current_heading.clone(),
                        chapter_char_offset: chapter_chars,
                    });
                    chapter_chars = chapter_chars.saturating_add(len);
                }
                slot_count += 1;
            }
            Block::Image {
                resource_path,
                alt,
                caption,
                ..
            } => {
                if resource_path.trim().is_empty() {
                    continue;
                }
                let combined = match (caption.trim().is_empty(), alt.trim().is_empty()) {
                    (false, false) if caption.trim() != alt.trim() => {
                        format!("{} — {}", caption.trim(), alt.trim())
                    }
                    (false, _) => caption.trim().to_string(),
                    (true, false) => alt.trim().to_string(),
                    (true, true) => String::new(),
                };
                if !combined.is_empty() {
                    let len = combined.chars().count() as u32;
                    slots.push(IndexedSlot {
                        slot_index: slot_count,
                        kind: SearchBlockKind::Caption,
                        text: combined,
                        section_heading: current_heading.clone(),
                        chapter_char_offset: chapter_chars,
                    });
                    chapter_chars = chapter_chars.saturating_add(len);
                }
                slot_count += 1;
            }
            Block::Svg { svg_xml, alt, .. } => {
                if svg_xml.trim().is_empty() {
                    continue;
                }
                if !alt.trim().is_empty() {
                    let text = alt.trim().to_string();
                    let len = text.chars().count() as u32;
                    slots.push(IndexedSlot {
                        slot_index: slot_count,
                        kind: SearchBlockKind::Caption,
                        text,
                        section_heading: current_heading.clone(),
                        chapter_char_offset: chapter_chars,
                    });
                    chapter_chars = chapter_chars.saturating_add(len);
                }
                slot_count += 1;
            }
            Block::Math { source, .. } => {
                if source.trim().is_empty() {
                    continue;
                }
                slot_count += 1;
            }
            Block::ThematicBreak | Block::PageBreak => {
                slot_count += 1;
            }
        }
    }

    IndexedChapter {
        chapter_title,
        slot_count: slot_count.max(1),
        slots,
    }
}

fn utf16_len(s: &str) -> u32 {
    s.encode_utf16().count() as u32
}

fn build_snippet(text: &str, match_start_byte: usize, match_end_byte: usize, radius: usize) -> (String, u32, u32) {
    // Walk backward `radius` chars from `match_start_byte`.
    let start_byte = text[..match_start_byte]
        .char_indices()
        .rev()
        .nth(radius.saturating_sub(1))
        .map(|(idx, _)| idx)
        .unwrap_or(if radius == 0 { match_start_byte } else { 0 });

    // Walk forward `radius` chars from `match_end_byte`.
    let end_byte = if radius == 0 {
        match_end_byte
    } else {
        text[match_end_byte..]
            .char_indices()
            .nth(radius)
            .map(|(off, _)| match_end_byte + off)
            .unwrap_or(text.len())
    };

    let prefix = if start_byte > 0 { "…" } else { "" };
    let suffix = if end_byte < text.len() { "…" } else { "" };

    let raw_slice = text[start_byte..end_byte].replace('\n', " ");
    let leading_ws_bytes = raw_slice.len() - raw_slice.trim_start().len();
    let trimmed_body = raw_slice.trim();

    let mut snippet = String::with_capacity(prefix.len() + trimmed_body.len() + suffix.len());
    snippet.push_str(prefix);
    snippet.push_str(trimmed_body);
    snippet.push_str(suffix);

    let before_match_in_raw = &raw_slice[..match_start_byte.saturating_sub(start_byte).min(raw_slice.len())];
    let trimmed_before = if before_match_in_raw.len() > leading_ws_bytes {
        &before_match_in_raw[leading_ws_bytes..]
    } else {
        ""
    };
    let match_slice = &text[match_start_byte..match_end_byte].replace('\n', " ");
    let snippet_utf16_len = utf16_len(&snippet);
    let m_start = (utf16_len(prefix) + utf16_len(trimmed_before)).min(snippet_utf16_len);
    let m_end = (m_start + utf16_len(match_slice)).min(snippet_utf16_len);
    (snippet, m_start, m_end)
}

fn compute_chapter_weights(manifest: &BookManifest) -> (Vec<u64>, u64, Vec<u64>, u64) {
    let mut virtual_starts = Vec::with_capacity(manifest.chapters.len());
    let mut char_starts = Vec::with_capacity(manifest.chapters.len());
    let mut v_cursor = 0u64;
    let mut c_cursor = 0u64;
    for ch in &manifest.chapters {
        virtual_starts.push(v_cursor);
        char_starts.push(c_cursor);
        let est = ch.estimated_chars as u64;
        v_cursor = v_cursor.saturating_add(est.max(MIN_CHAPTER_WEIGHT));
        c_cursor = c_cursor.saturating_add(est.max(1));
    }
    (virtual_starts, v_cursor.max(1), char_starts, c_cursor.max(1))
}

fn scan_indexed_chapter(
    indexed: &IndexedChapter,
    chapter_idx: u32,
    regex: &Regex,
    query: &SearchQuery,
    scope_mask: u32,
    virtual_start: u64,
    virtual_span: u64,
    total_virtual_lines: u64,
    char_start: u64,
    chars_per_page: u32,
    hits: &mut Vec<SearchHit>,
) -> bool {
    let include = query.include_fields;
    let want_chapter_title = (include & search_fields::CHAPTER_TITLE) != 0;
    let want_section = (include & search_fields::SECTION_HEADING) != 0;
    let want_snippet = (include & search_fields::SNIPPET) != 0;
    let want_kind = (include & search_fields::BLOCK_KIND) != 0;
    let want_page = (include & search_fields::PAGE_ESTIMATE) != 0;
    let denom = total_virtual_lines.saturating_sub(1).max(1) as f64;
    let slot_count = indexed.slot_count.max(1);
    let cpp = chars_per_page.max(1) as u64;

    for slot in &indexed.slots {
        if (slot.kind.scope_bit() & scope_mask) == 0 {
            continue;
        }
        let mut search_from = 0usize;
        while search_from <= slot.text.len() {
            let Some(m) = regex.find_at(&slot.text, search_from) else {
                break;
            };
            let m_start = m.start();
            let m_end = m.end();

            // Guard against zero-length matches (e.g. `^`, `$`, `a*`) causing infinite loops.
            if m_end == m_start {
                if m_start >= slot.text.len() {
                    break;
                }
                let next_char_len = slot.text[m_start..]
                    .chars()
                    .next()
                    .map(|c| c.len_utf8())
                    .unwrap_or(1);
                search_from = m_start + next_char_len;
                continue;
            }

            if hits.len() >= query.max_results {
                return true; // has_more = true
            }

            let char_offset_utf16 = utf16_len(&slot.text[..m_start]);
            let match_len_utf16 = utf16_len(&slot.text[m_start..m_end]);

            let (snippet, match_start_utf16, match_end_utf16) = if want_snippet {
                build_snippet(&slot.text, m_start, m_end, query.snippet_radius)
            } else {
                (String::new(), 0, 0)
            };

            let (virtual_page, progression) = if want_page {
                let v_line =
                    virtual_start + ((slot.slot_index as u64) * virtual_span) / (slot_count as u64);
                let prog = (v_line as f64 / denom).clamp(0.0, 1.0);
                let char_in_slot = slot.text[..m_start].chars().count() as u64;
                let global_char = char_start + slot.chapter_char_offset as u64 + char_in_slot;
                let v_page = ((global_char / cpp) + 1).min(u32::MAX as u64) as u32;
                (v_page, prog)
            } else {
                (0, 0.0)
            };

            hits.push(SearchHit {
                chapter_index: chapter_idx,
                slot_index: slot.slot_index,
                slot_count,
                char_offset_utf16,
                match_len_utf16,
                chapter_title: if want_chapter_title {
                    indexed.chapter_title.clone()
                } else {
                    String::new()
                },
                section_heading: if want_section {
                    slot.section_heading.clone()
                } else {
                    String::new()
                },
                snippet,
                match_start_utf16,
                match_end_utf16,
                block_kind: if want_kind {
                    slot.kind
                } else {
                    SearchBlockKind::Unknown
                },
                virtual_page,
                progression,
            });

            search_from = m_end;
        }
    }
    false
}

/// Search a single already-loaded [`ChapterIr`] without needing an [`OpenedBook`].
pub fn search_chapter(
    manifest: &BookManifest,
    chapter: &ChapterIr,
    query: &SearchQuery,
) -> Result<SearchResult, String> {
    if query.max_results == 0 {
        return Ok(SearchResult {
            hits: Vec::new(),
            has_more: false,
            total_virtual_pages: 0,
            chapters_searched: 0,
        });
    }
    let Some(regex) = compile_query_regex(query)? else {
        return Ok(SearchResult {
            hits: Vec::new(),
            has_more: false,
            total_virtual_pages: 0,
            chapters_searched: 0,
        });
    };

    let scope_mask = if query.scope_mask == 0 {
        search_scope::ALL_TEXT
    } else {
        query.scope_mask
    };
    let (v_starts, total_v, c_starts, total_c) = compute_chapter_weights(manifest);
    let ch_idx = chapter.chapter_index as usize;
    let v_start = v_starts.get(ch_idx).copied().unwrap_or(0);
    let v_end = v_starts.get(ch_idx + 1).copied().unwrap_or(total_v);
    let c_start = c_starts.get(ch_idx).copied().unwrap_or(0);
    let cpp = query.chars_per_page.max(1);

    let indexed = build_indexed_chapter(manifest, ch_idx, chapter);
    let mut hits = Vec::new();
    let has_more = scan_indexed_chapter(
        &indexed,
        chapter.chapter_index,
        &regex,
        query,
        scope_mask,
        v_start,
        v_end.saturating_sub(v_start).max(1),
        total_v,
        c_start,
        cpp,
        &mut hits,
    );
    let total_virtual_pages = if (query.include_fields & search_fields::PAGE_ESTIMATE) != 0 {
        ((total_c.saturating_sub(1) / cpp as u64) + 1).min(u32::MAX as u64) as u32
    } else {
        0
    };
    Ok(SearchResult {
        hits,
        has_more,
        total_virtual_pages,
        chapters_searched: 1,
    })
}

#[cfg(any(
    feature = "epub",
    feature = "mobi",
    feature = "markdown",
    feature = "txt"
))]
impl OpenedBook {
    /// Starts a stateful streaming search cursor for incremental batch fetching.
    pub fn start_search_cursor(&self, query: &SearchQuery) -> Result<Option<SearchCursor>, String> {
        SearchCursor::new(self.manifest().clone(), query.clone())
    }

    /// Searches this book using an ephemeral per-call scan.
    pub fn search(&mut self, query: &SearchQuery) -> Result<SearchResult, String> {
        let mut index = BookSearchIndex::new();
        self.search_with_index(query, &mut index)
    }

    /// Searches this book while reusing a persistent [`BookSearchIndex`] across queries.
    pub fn search_with_index(
        &mut self,
        query: &SearchQuery,
        index: &mut BookSearchIndex,
    ) -> Result<SearchResult, String> {
        if query.max_results == 0 {
            return Ok(SearchResult {
                hits: Vec::new(),
                has_more: false,
                total_virtual_pages: 0,
                chapters_searched: 0,
            });
        }
        let Some(regex) = compile_query_regex(query)? else {
            return Ok(SearchResult {
                hits: Vec::new(),
                has_more: false,
                total_virtual_pages: 0,
                chapters_searched: 0,
            });
        };

        let manifest = self.manifest().clone();
        let chapter_count = manifest.chapters.len();
        if chapter_count == 0 {
            return Ok(SearchResult {
                hits: Vec::new(),
                has_more: false,
                total_virtual_pages: 0,
                chapters_searched: 0,
            });
        }

        let start_ch = (query.chapter_start.unwrap_or(0) as usize).min(chapter_count - 1);
        let end_ch = (query
            .chapter_end
            .unwrap_or((chapter_count - 1) as u32) as usize)
            .min(chapter_count - 1);
        if start_ch > end_ch {
            return Ok(SearchResult {
                hits: Vec::new(),
                has_more: false,
                total_virtual_pages: 0,
                chapters_searched: 0,
            });
        }

        let scope_mask = if query.scope_mask == 0 {
            search_scope::ALL_TEXT
        } else {
            query.scope_mask
        };
        let (v_starts, total_v, c_starts, total_c) = compute_chapter_weights(&manifest);
        let cpp = query.chars_per_page.max(1);
        let mut hits = Vec::new();
        let mut has_more = false;
        let mut chapters_searched = 0u32;

        for ch_idx in start_ch..=end_ch {
            let key = ch_idx as u32;
            if !index.chapters.contains_key(&key) {
                let ref_index = manifest.chapters[ch_idx].index;
                match self.load_chapter(ref_index) {
                    Ok(chapter) => {
                        index.get_or_build_from_chapter(&manifest, ch_idx, &chapter);
                    }
                    Err(_) => continue,
                }
            }
            let Some(indexed) = index.chapters.get(&key) else {
                continue;
            };
            chapters_searched += 1;
            let v_start = v_starts[ch_idx];
            let v_end = v_starts.get(ch_idx + 1).copied().unwrap_or(total_v);
            let c_start = c_starts[ch_idx];
            if scan_indexed_chapter(
                indexed,
                key,
                &regex,
                query,
                scope_mask,
                v_start,
                v_end.saturating_sub(v_start).max(1),
                total_v,
                c_start,
                cpp,
                &mut hits,
            ) {
                has_more = true;
                break;
            }
        }

        let total_virtual_pages = if (query.include_fields & search_fields::PAGE_ESTIMATE) != 0 {
            ((total_c.saturating_sub(1) / cpp as u64) + 1).min(u32::MAX as u64) as u32
        } else {
            0
        };

        Ok(SearchResult {
            hits,
            has_more,
            total_virtual_pages,
            chapters_searched,
        })
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::{BlockStyle, BookFormatKind, ChapterRef, FallbackReason, TableRow, WritingDirection};

    fn sample_manifest() -> BookManifest {
        BookManifest {
            format: BookFormatKind::Epub,
            title: "Sample Book".to_string(),
            author: "Author".to_string(),
            language: "en".to_string(),
            cover_resource: String::new(),
            fallback_reason: FallbackReason::None,
            fallback_detail: String::new(),
            chapters: vec![
                ChapterRef {
                    index: 0,
                    href: "ch1.xhtml".to_string(),
                    title: "Introduction".to_string(),
                    estimated_chars: 2048,
                },
                ChapterRef {
                    index: 1,
                    href: "ch2.xhtml".to_string(),
                    title: "Advanced Strength".to_string(),
                    estimated_chars: 2048,
                },
            ],
            toc: Vec::new(),
            writing_direction: WritingDirection::Ltr,
        }
    }

    fn sample_chapter_0() -> ChapterIr {
        ChapterIr {
            chapter_index: 0,
            href: "ch1.xhtml".to_string(),
            title: "Introduction".to_string(),
            fallback_reason: FallbackReason::None,
            fallback_detail: String::new(),
            blocks: vec![
                Block::Heading {
                    level: 1,
                    id: "h1".to_string(),
                    style: BlockStyle::default(),
                    inlines: vec![Inline::plain("Strength Basics")],
                },
                Block::Paragraph {
                    id: "p1".to_string(),
                    style: BlockStyle::default(),
                    inlines: vec![Inline::plain(
                        "Progressive overload builds muscle strength over 12 weeks.",
                    )],
                },
                Block::Table {
                    id: "t1".to_string(),
                    rows: vec![TableRow::plain(
                        vec!["Exercise".to_string(), "Strength Target".to_string()],
                        true,
                    )],
                },
                Block::Footnote {
                    id: "fn1".to_string(),
                    label: "1".to_string(),
                    inlines: vec![Inline::plain("See strength reference appendix.")],
                },
                Block::Image {
                    id: "img1".to_string(),
                    resource_path: "images/squat.png".to_string(),
                    alt: "Barbell strength diagram".to_string(),
                    caption: "Figure 1: Squat form".to_string(),
                    width_px: 400,
                    height_px: 300,
                },
            ],
        }
    }

    #[test]
    fn literal_and_scope_filtering_work() {
        let manifest = sample_manifest();
        let ch0 = sample_chapter_0();

        // Titles only should match only the Heading block.
        let title_res = search_chapter(&manifest, &ch0, &SearchQuery::titles_only("strength"))
            .expect("title search succeeds");
        assert_eq!(title_res.hits.len(), 1);
        assert_eq!(title_res.hits[0].block_kind, SearchBlockKind::Heading);
        assert_eq!(title_res.hits[0].slot_index, 0);
        assert_eq!(title_res.hits[0].chapter_title, "Introduction");

        // All text matches Heading + Paragraph + Table + Footnote (4 hits), skipping Caption.
        let text_res = search_chapter(&manifest, &ch0, &SearchQuery::literal("strength"))
            .expect("text search succeeds");
        assert_eq!(text_res.hits.len(), 4);
        assert_eq!(text_res.hits[1].section_heading, "Strength Basics");
        assert_eq!(text_res.hits[1].block_kind, SearchBlockKind::Paragraph);
        assert_eq!(text_res.hits[2].block_kind, SearchBlockKind::Table);
        assert_eq!(text_res.hits[3].block_kind, SearchBlockKind::Footnote);

        // Including captions adds the image alt/caption hit (5 hits).
        let mut all_q = SearchQuery::literal("strength");
        all_q.scope_mask = search_scope::ALL;
        let all_res = search_chapter(&manifest, &ch0, &all_q).expect("all scope search");
        assert_eq!(all_res.hits.len(), 5);
        assert_eq!(all_res.hits[4].block_kind, SearchBlockKind::Caption);
    }

    #[test]
    fn regex_and_case_sensitivity_and_whole_word_work() {
        let manifest = sample_manifest();
        let ch0 = sample_chapter_0();

        let regex_res = search_chapter(&manifest, &ch0, &SearchQuery::regex(r"\b\d+\s+weeks\b"))
            .expect("regex search succeeds");
        assert_eq!(regex_res.hits.len(), 1);
        assert!(regex_res.hits[0].snippet.contains("12 weeks"));

        let mut case_q = SearchQuery::literal("Strength");
        case_q.case_sensitive = true;
        let case_res = search_chapter(&manifest, &ch0, &case_q).expect("case sensitive");
        assert_eq!(case_res.hits.len(), 2); // "Strength Basics" and "Strength Target"

        let mut whole_q = SearchQuery::literal("over");
        whole_q.whole_word = true;
        let whole_res = search_chapter(&manifest, &ch0, &whole_q).expect("whole word");
        assert_eq!(whole_res.hits.len(), 1); // matches "over 12 weeks", NOT "overload"

        let bad_regex = search_chapter(&manifest, &ch0, &SearchQuery::regex("[unclosed"));
        assert!(bad_regex.is_err());
    }

    #[test]
    fn customizable_include_fields_omits_unrequested_data() {
        let manifest = sample_manifest();
        let ch0 = sample_chapter_0();

        let mut q = SearchQuery::literal("overload");
        q.include_fields = search_fields::LOCATION_ONLY;
        let res = search_chapter(&manifest, &ch0, &q).expect("location only search");
        assert_eq!(res.hits.len(), 1);
        let hit = &res.hits[0];
        assert_eq!(hit.chapter_index, 0);
        assert_eq!(hit.slot_index, 1);
        assert!(hit.chapter_title.is_empty());
        assert!(hit.section_heading.is_empty());
        assert!(hit.snippet.is_empty());
        assert_eq!(hit.block_kind, SearchBlockKind::Unknown);
        assert_eq!(hit.virtual_page, 0);
        assert_eq!(res.total_virtual_pages, 0);

        q.include_fields = search_fields::CHAPTER_TITLE | search_fields::PAGE_ESTIMATE;
        let res2 = search_chapter(&manifest, &ch0, &q).expect("chapter + page search");
        assert_eq!(res2.hits[0].chapter_title, "Introduction");
        assert!(res2.hits[0].virtual_page >= 1);
        assert!(res2.total_virtual_pages >= 4);
        assert!(res2.hits[0].snippet.is_empty());
    }

    #[test]
    fn max_results_sets_has_more() {
        let manifest = sample_manifest();
        let ch0 = sample_chapter_0();

        let mut q = SearchQuery::literal("strength");
        q.max_results = 2;
        let res = search_chapter(&manifest, &ch0, &q).expect("limited search");
        assert_eq!(res.hits.len(), 2);
        assert!(res.has_more);
    }

    #[test]
    fn cursor_batches_incrementally_and_reports_exact_completion() {
        let manifest = sample_manifest();
        let ch0 = sample_chapter_0();

        // 4 hits in ALL_TEXT on chapter 0 (exact multiple of batch size 2)
        let mut q_exact = SearchQuery::literal("strength");
        q_exact.chapter_end = Some(0);
        let mut cursor = SearchCursor::new(manifest.clone(), q_exact)
            .expect("valid query")
            .expect("non-empty cursor");
        let mut index = BookSearchIndex::new();

        let b1 = cursor.next_batch_with_loader(&mut index, 2, |_| Ok(ch0.clone()));
        assert_eq!(b1.hits.len(), 2);
        assert_eq!(b1.total_found, 2);
        assert!(b1.has_more);
        assert!(!b1.is_complete);

        let b2 = cursor.next_batch_with_loader(&mut index, 2, |_| Ok(ch0.clone()));
        assert_eq!(b2.hits.len(), 2);
        assert_eq!(b2.total_found, 4);
        assert!(!b2.has_more);
        assert!(b2.is_complete);

        // 5 hits in ALL on chapter 0 (non-multiple of batch size 2: 2 + 2 + 1)
        let mut q_all = SearchQuery::literal("strength");
        q_all.chapter_end = Some(0);
        q_all.scope_mask = search_scope::ALL;
        let mut cursor2 = SearchCursor::new(manifest, q_all)
            .expect("valid all query")
            .expect("non-empty cursor");

        let c1 = cursor2.next_batch_with_loader(&mut index, 2, |_| Ok(ch0.clone()));
        assert_eq!(c1.hits.len(), 2);
        assert!(c1.has_more);
        assert!(!c1.is_complete);

        let c2 = cursor2.next_batch_with_loader(&mut index, 2, |_| Ok(ch0.clone()));
        assert_eq!(c2.hits.len(), 2);
        assert!(c2.has_more);
        assert!(!c2.is_complete);

        let c3 = cursor2.next_batch_with_loader(&mut index, 2, |_| Ok(ch0.clone()));
        assert_eq!(c3.hits.len(), 1);
        assert_eq!(c3.total_found, 5);
        assert!(!c3.has_more);
        assert!(c3.is_complete);
    }
}
