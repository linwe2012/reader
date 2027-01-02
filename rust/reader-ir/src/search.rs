//! Full-text and structured search engine for `reader-ir`.
//!
//! Supports literal substring search (with regex-free fast paths), whole-word matching,
//! regular expressions, block-kind scope filtering, chapter-range filtering, caller-selected
//! response fields (`search_fields` bitmask), lightweight EPUB XHTML text stripping, and
//! compact binary sidecar persistence (`RBSX` v1).

use std::collections::HashMap;
use std::time::Instant;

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
    /// Literal substring match (fast-pathed without regex when `!whole_word`).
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
    pub fn from_u8(v: u8) -> Self {
        match v {
            1 => Self::Title,
            2 => Self::Heading,
            3 => Self::Paragraph,
            4 => Self::BlockQuote,
            5 => Self::ListItem,
            6 => Self::Table,
            7 => Self::CodeBlock,
            8 => Self::Footnote,
            9 => Self::Caption,
            _ => Self::Unknown,
        }
    }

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
    /// Milliseconds spent decompressing/extracting uncached chapters during this batch.
    pub load_ms: u64,
    /// Milliseconds spent scanning text and building snippets during this batch.
    pub scan_ms: u64,
}

/// Fast-path matcher avoiding regex compilation & automata overhead for literal queries.
enum QueryMatcher {
    ExactLiteral(String),
    AsciiInsensitiveLiteral { lower: Vec<u8>, first_upper: u8 },
    Regex(Regex),
}

impl QueryMatcher {
    fn compile(query: &SearchQuery) -> Result<Option<Self>, String> {
        let raw = query.query.trim();
        if raw.is_empty() {
            return Ok(None);
        }
        if query.mode == SearchMode::Literal && !query.whole_word {
            if query.case_sensitive {
                return Ok(Some(Self::ExactLiteral(raw.to_string())));
            }
            if raw.is_ascii() {
                let lower: Vec<u8> = raw.bytes().map(|b| b.to_ascii_lowercase()).collect();
                let first_upper = lower[0].to_ascii_uppercase();
                return Ok(Some(Self::AsciiInsensitiveLiteral { lower, first_upper }));
            }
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
            .map(|r| Some(Self::Regex(r)))
            .map_err(|e| format!("Invalid search pattern: {e}"))
    }

    #[inline]
    fn find_at(&self, text: &str, start: usize) -> Option<(usize, usize)> {
        if start > text.len() {
            return None;
        }
        match self {
            Self::ExactLiteral(needle) => text[start..]
                .find(needle.as_str())
                .map(|off| (start + off, start + off + needle.len())),
            Self::AsciiInsensitiveLiteral { lower, first_upper } => {
                let hay = text.as_bytes();
                let nlen = lower.len();
                if nlen == 0 || start + nlen > hay.len() {
                    return None;
                }
                let first_lower = lower[0];
                let limit = hay.len() - nlen;
                let mut i = start;
                while i <= limit {
                    let b = hay[i];
                    if b == first_lower || b == *first_upper {
                        let mut matched = true;
                        for j in 1..nlen {
                            if hay[i + j].to_ascii_lowercase() != lower[j] {
                                matched = false;
                                break;
                            }
                        }
                        if matched {
                            return Some((i, i + nlen));
                        }
                    }
                    i += 1;
                }
                None
            }
            Self::Regex(re) => re.find_at(text, start).map(|m| (m.start(), m.end())),
        }
    }
}

/// Stateful streaming search cursor that yields hits in bounded batches without
/// rescanning earlier chapters or slots.
pub struct SearchCursor {
    matcher: QueryMatcher,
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
        let Some(matcher) = QueryMatcher::compile(&query)? else {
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
            matcher,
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
        self.next_batch_internal(index, batch_size, |manifest, ch_idx| {
            let ref_index = manifest.chapters[ch_idx].index;
            load_chapter(ref_index).map(|ch| build_indexed_chapter(manifest, ch_idx, &ch))
        })
    }

    fn next_batch_internal<F>(
        &mut self,
        index: &mut BookSearchIndex,
        batch_size: usize,
        mut load_indexed: F,
    ) -> SearchBatchResult
    where
        F: FnMut(&BookManifest, usize) -> Result<IndexedChapter, String>,
    {
        if self.finished || batch_size == 0 {
            return SearchBatchResult {
                hits: Vec::new(),
                total_found: self.total_found,
                is_complete: self.finished,
                has_more: !self.finished,
                total_virtual_pages: self.total_virtual_pages,
                chapters_searched: self.chapters_searched,
                load_ms: 0,
                scan_ms: 0,
            };
        }

        let batch_start = Instant::now();
        let mut load_ns: u128 = 0;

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
                let t_load = Instant::now();
                let built = load_indexed(&self.manifest, ch_idx);
                load_ns += t_load.elapsed().as_nanos();
                match built {
                    Ok(indexed) => {
                        index.chapters.insert(key, indexed);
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
                    let Some((m_start, m_end)) =
                        self.matcher.find_at(&slot.text, self.next_byte_offset)
                    else {
                        break;
                    };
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
                        let total_ns = batch_start.elapsed().as_nanos();
                        let scan_ms = (total_ns.saturating_sub(load_ns) / 1_000_000) as u64;
                        return SearchBatchResult {
                            hits,
                            total_found: self.total_found,
                            is_complete: false,
                            has_more: true,
                            total_virtual_pages: self.total_virtual_pages,
                            chapters_searched: self.chapters_searched,
                            load_ms: (load_ns / 1_000_000) as u64,
                            scan_ms,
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
                            indexed.section_heading(slot.heading_idx).to_string()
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
        let total_ns = batch_start.elapsed().as_nanos();
        let scan_ms = (total_ns.saturating_sub(load_ns) / 1_000_000) as u64;
        SearchBatchResult {
            hits,
            total_found: self.total_found,
            is_complete: true,
            has_more: false,
            total_virtual_pages: self.total_virtual_pages,
            chapters_searched: self.chapters_searched,
            load_ms: (load_ns / 1_000_000) as u64,
            scan_ms,
        }
    }

    /// Convenience wrapper that loads uncached chapters from an [`OpenedBook`], using the
    /// fast text-only XHTML stripper for EPUBs.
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
        self.next_batch_internal(index, batch_size, |manifest, ch_idx| {
            load_indexed_chapter_from_book(book, manifest, ch_idx)
        })
    }
}

const NO_HEADING: u32 = u32::MAX;

/// Compact per-chapter searchable representation cached by [`BookSearchIndex`].
#[derive(Debug, Clone)]
struct IndexedSlot {
    slot_index: u32,
    kind: SearchBlockKind,
    text: String,
    /// Index into `IndexedChapter::headings`, or `u32::MAX` if no preceding heading.
    heading_idx: u32,
    /// Cumulative char offset within the chapter at the start of this slot.
    chapter_char_offset: u32,
}

#[derive(Debug, Clone)]
struct IndexedChapter {
    chapter_title: String,
    slot_count: u32,
    headings: Vec<String>,
    slots: Vec<IndexedSlot>,
}

impl IndexedChapter {
    #[inline]
    fn section_heading(&self, heading_idx: u32) -> &str {
        if heading_idx == NO_HEADING {
            ""
        } else {
            self.headings
                .get(heading_idx as usize)
                .map(String::as_str)
                .unwrap_or("")
        }
    }
}

const RBSX_MAGIC: &[u8; 4] = b"RBSX";
const RBSX_VERSION: u32 = 1;
/// Maximum raw byte size allowed when loading an `RBSX` sidecar file (256 MiB).
pub const MAX_RBSX_FILE_BYTES: u64 = 256 * 1024 * 1024;

/// Persistent/in-memory plain-text search index for an [`OpenedBook`].
///
/// Supports fast binary sidecar serialization (`RBSX` v1) so a book's text is
/// only extracted from the archive once.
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

    pub fn has_chapter(&self, chapter_idx: u32) -> bool {
        self.chapters.contains_key(&chapter_idx)
    }

    /// Indexes a single chapter if not already cached, returning `Ok(true)` if newly indexed.
    #[cfg(any(
        feature = "epub",
        feature = "mobi",
        feature = "markdown",
        feature = "txt"
    ))]
    pub fn index_book_chapter(
        &mut self,
        book: &mut OpenedBook,
        chapter_idx: usize,
    ) -> Result<bool, String> {
        let key = chapter_idx as u32;
        if self.chapters.contains_key(&key) {
            return Ok(false);
        }
        let manifest = book.manifest().clone();
        if chapter_idx >= manifest.chapters.len() {
            return Err(format!("Chapter index {chapter_idx} out of bounds"));
        }
        let indexed = load_indexed_chapter_from_book(book, &manifest, chapter_idx)?;
        self.chapters.insert(key, indexed);
        Ok(true)
    }

    /// Encodes the entire index into a compact little-endian `RBSX` v1 byte buffer.
    pub fn encode_binary(&self) -> Vec<u8> {
        let mut keys: Vec<u32> = self.chapters.keys().copied().collect();
        keys.sort_unstable();
        let mut out = Vec::with_capacity(keys.len() * 2048 + 16);
        out.extend_from_slice(RBSX_MAGIC);
        out.extend_from_slice(&RBSX_VERSION.to_le_bytes());
        out.extend_from_slice(&(keys.len() as u32).to_le_bytes());
        for key in keys {
            let ch = &self.chapters[&key];
            out.extend_from_slice(&key.to_le_bytes());
            out.extend_from_slice(&ch.slot_count.to_le_bytes());
            write_str(&mut out, &ch.chapter_title);
            out.extend_from_slice(&(ch.headings.len() as u32).to_le_bytes());
            for h in &ch.headings {
                write_str(&mut out, h);
            }
            out.extend_from_slice(&(ch.slots.len() as u32).to_le_bytes());
            for s in &ch.slots {
                out.extend_from_slice(&s.slot_index.to_le_bytes());
                out.push(s.kind as u8);
                out.extend_from_slice(&s.heading_idx.to_le_bytes());
                out.extend_from_slice(&s.chapter_char_offset.to_le_bytes());
                write_str(&mut out, &s.text);
            }
        }
        out
    }

    /// Loads an `RBSX` v1 binary sidecar file from disk (using memory-mapping when the
    /// `mmap` feature is enabled, with automatic fallback to `std::io::Read`).
    pub fn load_from_file(path: &std::path::Path) -> Result<Self, String> {
        let bytes = crate::FileBytes::open_with_cap(path, Some(MAX_RBSX_FILE_BYTES))
            .map_err(|e| format!("Failed to read RBSX sidecar: {e}"))?;
        Self::decode_binary(&bytes)
    }

    /// Decodes an `RBSX` v1 binary sidecar buffer back into a [`BookSearchIndex`].
    pub fn decode_binary(bytes: &[u8]) -> Result<Self, String> {
        let mut pos = 0usize;
        if bytes.len() < 12 || &bytes[0..4] != RBSX_MAGIC {
            return Err("Invalid RBSX magic".to_string());
        }
        pos += 4;
        let version = read_u32(bytes, &mut pos)?;
        if version != RBSX_VERSION {
            return Err(format!("Unsupported RBSX version {version}"));
        }
        let chapter_count = read_u32(bytes, &mut pos)? as usize;
        if chapter_count > 100_000 {
            return Err("RBSX chapter count out of range".to_string());
        }
        let mut chapters = HashMap::with_capacity(chapter_count);
        for _ in 0..chapter_count {
            let key = read_u32(bytes, &mut pos)?;
            let slot_count = read_u32(bytes, &mut pos)?;
            let chapter_title = read_str(bytes, &mut pos)?;
            let heading_count = read_u32(bytes, &mut pos)? as usize;
            if heading_count > 100_000 {
                return Err("RBSX heading count out of range".to_string());
            }
            let mut headings = Vec::with_capacity(heading_count);
            for _ in 0..heading_count {
                headings.push(read_str(bytes, &mut pos)?);
            }
            let slot_len = read_u32(bytes, &mut pos)? as usize;
            if slot_len > 500_000 {
                return Err("RBSX slot count out of range".to_string());
            }
            let mut slots = Vec::with_capacity(slot_len);
            for _ in 0..slot_len {
                let slot_index = read_u32(bytes, &mut pos)?;
                let kind = SearchBlockKind::from_u8(read_u8(bytes, &mut pos)?);
                let heading_idx = read_u32(bytes, &mut pos)?;
                let chapter_char_offset = read_u32(bytes, &mut pos)?;
                let text = read_str(bytes, &mut pos)?;
                slots.push(IndexedSlot {
                    slot_index,
                    kind,
                    text,
                    heading_idx,
                    chapter_char_offset,
                });
            }
            chapters.insert(
                key,
                IndexedChapter {
                    chapter_title,
                    slot_count,
                    headings,
                    slots,
                },
            );
        }
        Ok(Self { chapters })
    }
}

fn write_str(out: &mut Vec<u8>, s: &str) {
    out.extend_from_slice(&(s.len() as u32).to_le_bytes());
    out.extend_from_slice(s.as_bytes());
}

fn read_u8(bytes: &[u8], pos: &mut usize) -> Result<u8, String> {
    let b = *bytes.get(*pos).ok_or_else(|| "Unexpected EOF reading u8".to_string())?;
    *pos += 1;
    Ok(b)
}

fn read_u32(bytes: &[u8], pos: &mut usize) -> Result<u32, String> {
    let end = pos
        .checked_add(4)
        .ok_or_else(|| "Overflow reading u32".to_string())?;
    if end > bytes.len() {
        return Err("Unexpected EOF reading u32".to_string());
    }
    let arr = [bytes[*pos], bytes[*pos + 1], bytes[*pos + 2], bytes[*pos + 3]];
    *pos = end;
    Ok(u32::from_le_bytes(arr))
}

fn read_str(bytes: &[u8], pos: &mut usize) -> Result<String, String> {
    let len = read_u32(bytes, pos)? as usize;
    let end = pos
        .checked_add(len)
        .ok_or_else(|| "Overflow reading string".to_string())?;
    if end > bytes.len() {
        return Err("Unexpected EOF reading string".to_string());
    }
    let s = std::str::from_utf8(&bytes[*pos..end])
        .map_err(|_| "Invalid UTF-8 in RBSX string".to_string())?;
    *pos = end;
    Ok(s.to_string())
}

#[cfg(any(
    feature = "epub",
    feature = "mobi",
    feature = "markdown",
    feature = "txt"
))]
fn load_indexed_chapter_from_book(
    book: &mut OpenedBook,
    manifest: &BookManifest,
    ch_idx: usize,
) -> Result<IndexedChapter, String> {
    let ref_index = manifest.chapters[ch_idx].index;
    #[cfg(feature = "epub")]
    if let Some((html, fallback_title)) = book.read_epub_chapter_html(ref_index) {
        return Ok(build_indexed_chapter_from_html(
            manifest,
            ch_idx,
            &html,
            &fallback_title,
        ));
    }
    if let Some(chapter) = book.chapter_ir_ref(ref_index) {
        return Ok(build_indexed_chapter(manifest, ch_idx, chapter));
    }
    let chapter = book.load_chapter(ref_index)?;
    Ok(build_indexed_chapter(manifest, ch_idx, &chapter))
}

const REGEX_SIZE_LIMIT_BYTES: usize = 2 * 1024 * 1024;
const MIN_CHAPTER_WEIGHT: u64 = 1_000;

fn needs_chapter_heading_meta(
    manifest: &BookManifest,
    chapter_idx: usize,
    chapter_title: &str,
    first_is_heading: bool,
) -> bool {
    let trimmed = chapter_title.trim();
    if manifest.chapters.len() <= 1 || trimmed.is_empty() || first_is_heading {
        return false;
    }
    let prev_title = chapter_idx
        .checked_sub(1)
        .and_then(|idx| manifest.chapters.get(idx))
        .map(|c| c.title.trim());
    match prev_title {
        None => true,
        Some(prev) => prev != trimmed,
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

fn push_heading(headings: &mut Vec<String>, text: &str) -> u32 {
    let idx = headings.len() as u32;
    headings.push(text.to_string());
    idx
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

    let mut headings = Vec::new();
    let mut slots = Vec::new();
    let mut slot_count: u32 = 0;
    let mut chapter_chars: u32 = 0;
    let mut current_heading_idx = NO_HEADING;

    let first_is_heading = matches!(chapter.blocks.first(), Some(Block::Heading { .. }));
    if needs_chapter_heading_meta(manifest, chapter_idx, &chapter.title, first_is_heading) {
        let title_text = chapter.title.trim().to_string();
        current_heading_idx = push_heading(&mut headings, &title_text);
        let len = title_text.chars().count() as u32;
        slots.push(IndexedSlot {
            slot_index: slot_count,
            kind: SearchBlockKind::Title,
            text: title_text,
            heading_idx: current_heading_idx,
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
                current_heading_idx = push_heading(&mut headings, &text);
                let len = text.chars().count() as u32;
                slots.push(IndexedSlot {
                    slot_index: slot_count,
                    kind: SearchBlockKind::Heading,
                    text,
                    heading_idx: current_heading_idx,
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
                    heading_idx: current_heading_idx,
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
                    heading_idx: current_heading_idx,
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
                    heading_idx: current_heading_idx,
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
                    heading_idx: current_heading_idx,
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
                    heading_idx: current_heading_idx,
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
                        heading_idx: current_heading_idx,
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
                        heading_idx: current_heading_idx,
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
                        heading_idx: current_heading_idx,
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
        headings,
        slots,
    }
}

/// Fast text-only XHTML stripper for EPUB chapters.
/// Skips CSS resolution, selector matching, inline style spans, and full `ChapterIr` allocation.
#[cfg(feature = "epub")]
fn build_indexed_chapter_from_html(
    manifest: &BookManifest,
    chapter_idx: usize,
    html: &str,
    fallback_title: &str,
) -> IndexedChapter {
    use quick_xml::events::Event;
    use quick_xml::Reader as XmlReader;

    let mut reader = XmlReader::from_str(html);
    reader.config_mut().check_end_names = false;
    reader.config_mut().trim_text(false);
    let mut buf = Vec::new();

    let mut headings: Vec<String> = Vec::new();
    let mut slots: Vec<IndexedSlot> = Vec::new();
    let mut slot_count: u32 = 0;
    let mut chapter_chars: u32 = 0;
    let mut current_heading_idx = NO_HEADING;
    let mut doc_title = String::new();
    let mut in_title = false;
    let mut skip_depth: u32 = 0;
    let mut in_pre_depth: u32 = 0;
    let mut in_body = false;
    let mut saw_any_body_tag = false;
    let mut block_kind = SearchBlockKind::Paragraph;
    let mut block_buf = String::new();
    let mut saw_first_slot = false;
    let mut title_inserted = false;

    let push_slot = |kind: SearchBlockKind,
                     raw: &str,
                     preserve_ws: bool,
                     headings: &mut Vec<String>,
                     slots: &mut Vec<IndexedSlot>,
                     slot_count: &mut u32,
                     chapter_chars: &mut u32,
                     current_heading_idx: &mut u32,
                     saw_first_slot: &mut bool,
                     title_inserted: &mut bool,
                     doc_title: &str| {
        let text = if preserve_ws {
            raw.trim_end().to_string()
        } else {
            collapse_ws(raw)
        };
        if text.is_empty() {
            return;
        }
        let eff_title = if !doc_title.trim().is_empty() {
            doc_title.trim()
        } else {
            fallback_title.trim()
        };
        if !*saw_first_slot {
            *saw_first_slot = true;
            if kind != SearchBlockKind::Heading
                && needs_chapter_heading_meta(manifest, chapter_idx, eff_title, false)
            {
                let t = eff_title.to_string();
                let h_idx = push_heading(headings, &t);
                *current_heading_idx = h_idx;
                let tlen = t.chars().count() as u32;
                slots.push(IndexedSlot {
                    slot_index: *slot_count,
                    kind: SearchBlockKind::Title,
                    text: t,
                    heading_idx: h_idx,
                    chapter_char_offset: *chapter_chars,
                });
                *chapter_chars = chapter_chars.saturating_add(tlen);
                *slot_count += 1;
                *title_inserted = true;
            }
        }
        if kind == SearchBlockKind::Heading {
            *current_heading_idx = push_heading(headings, &text);
        }
        let len = text.chars().count() as u32;
        slots.push(IndexedSlot {
            slot_index: *slot_count,
            kind,
            text,
            heading_idx: *current_heading_idx,
            chapter_char_offset: *chapter_chars,
        });
        *chapter_chars = chapter_chars.saturating_add(len);
        *slot_count += 1;
    };

    loop {
        match reader.read_event_into(&mut buf) {
            Ok(Event::Start(ref e)) => {
                let tag = html_local_name(e.name().as_ref());
                match tag.as_str() {
                    "script" | "style" => skip_depth += 1,
                    "title" => {
                        in_title = true;
                        skip_depth += 1;
                    }
                    "head" => skip_depth += 1,
                    "body" => {
                        in_body = true;
                        saw_any_body_tag = true;
                    }
                    _ if skip_depth > 0 => {}
                    "h1" | "h2" | "h3" | "h4" | "h5" | "h6" => {
                        if !block_buf.is_empty() {
                            push_slot(
                                block_kind,
                                &block_buf,
                                in_pre_depth > 0,
                                &mut headings,
                                &mut slots,
                                &mut slot_count,
                                &mut chapter_chars,
                                &mut current_heading_idx,
                                &mut saw_first_slot,
                                &mut title_inserted,
                                &doc_title,
                            );
                            block_buf.clear();
                        }
                        block_kind = SearchBlockKind::Heading;
                    }
                    "p" => {
                        if !block_buf.is_empty() {
                            push_slot(
                                block_kind,
                                &block_buf,
                                in_pre_depth > 0,
                                &mut headings,
                                &mut slots,
                                &mut slot_count,
                                &mut chapter_chars,
                                &mut current_heading_idx,
                                &mut saw_first_slot,
                                &mut title_inserted,
                                &doc_title,
                            );
                            block_buf.clear();
                        }
                        block_kind = SearchBlockKind::Paragraph;
                    }
                    "blockquote" => {
                        if !block_buf.is_empty() {
                            push_slot(
                                block_kind,
                                &block_buf,
                                in_pre_depth > 0,
                                &mut headings,
                                &mut slots,
                                &mut slot_count,
                                &mut chapter_chars,
                                &mut current_heading_idx,
                                &mut saw_first_slot,
                                &mut title_inserted,
                                &doc_title,
                            );
                            block_buf.clear();
                        }
                        block_kind = SearchBlockKind::BlockQuote;
                    }
                    "li" => {
                        if !block_buf.is_empty() {
                            push_slot(
                                block_kind,
                                &block_buf,
                                in_pre_depth > 0,
                                &mut headings,
                                &mut slots,
                                &mut slot_count,
                                &mut chapter_chars,
                                &mut current_heading_idx,
                                &mut saw_first_slot,
                                &mut title_inserted,
                                &doc_title,
                            );
                            block_buf.clear();
                        }
                        block_kind = SearchBlockKind::ListItem;
                    }
                    "pre" => {
                        if !block_buf.is_empty() {
                            push_slot(
                                block_kind,
                                &block_buf,
                                false,
                                &mut headings,
                                &mut slots,
                                &mut slot_count,
                                &mut chapter_chars,
                                &mut current_heading_idx,
                                &mut saw_first_slot,
                                &mut title_inserted,
                                &doc_title,
                            );
                            block_buf.clear();
                        }
                        in_pre_depth += 1;
                        block_kind = SearchBlockKind::CodeBlock;
                    }
                    "tr" => {
                        if !block_buf.is_empty() {
                            push_slot(
                                block_kind,
                                &block_buf,
                                in_pre_depth > 0,
                                &mut headings,
                                &mut slots,
                                &mut slot_count,
                                &mut chapter_chars,
                                &mut current_heading_idx,
                                &mut saw_first_slot,
                                &mut title_inserted,
                                &doc_title,
                            );
                            block_buf.clear();
                        }
                        block_kind = SearchBlockKind::Table;
                    }
                    "td" | "th" => {
                        if !block_buf.is_empty() {
                            block_buf.push(' ');
                        }
                    }
                    "figcaption" => {
                        if !block_buf.is_empty() {
                            push_slot(
                                block_kind,
                                &block_buf,
                                in_pre_depth > 0,
                                &mut headings,
                                &mut slots,
                                &mut slot_count,
                                &mut chapter_chars,
                                &mut current_heading_idx,
                                &mut saw_first_slot,
                                &mut title_inserted,
                                &doc_title,
                            );
                            block_buf.clear();
                        }
                        block_kind = SearchBlockKind::Caption;
                    }
                    "aside" => {
                        if !block_buf.is_empty() {
                            push_slot(
                                block_kind,
                                &block_buf,
                                in_pre_depth > 0,
                                &mut headings,
                                &mut slots,
                                &mut slot_count,
                                &mut chapter_chars,
                                &mut current_heading_idx,
                                &mut saw_first_slot,
                                &mut title_inserted,
                                &doc_title,
                            );
                            block_buf.clear();
                        }
                        block_kind = SearchBlockKind::Footnote;
                    }
                    "br" => block_buf.push(' '),
                    "hr" => {
                        if !block_buf.is_empty() {
                            push_slot(
                                block_kind,
                                &block_buf,
                                in_pre_depth > 0,
                                &mut headings,
                                &mut slots,
                                &mut slot_count,
                                &mut chapter_chars,
                                &mut current_heading_idx,
                                &mut saw_first_slot,
                                &mut title_inserted,
                                &doc_title,
                            );
                            block_buf.clear();
                        }
                        slot_count += 1;
                    }
                    "img" => {
                        for attr in e.attributes().flatten() {
                            if html_local_name(attr.key.as_ref()) == "alt" {
                                if let Ok(v) = attr.unescape_value() {
                                    let alt = v.trim();
                                    if !alt.is_empty() {
                                        push_slot(
                                            SearchBlockKind::Caption,
                                            alt,
                                            false,
                                            &mut headings,
                                            &mut slots,
                                            &mut slot_count,
                                            &mut chapter_chars,
                                            &mut current_heading_idx,
                                            &mut saw_first_slot,
                                            &mut title_inserted,
                                            &doc_title,
                                        );
                                    }
                                }
                            }
                        }
                    }
                    _ => {}
                }
            }
            Ok(Event::Empty(ref e)) => {
                if skip_depth > 0 {
                    buf.clear();
                    continue;
                }
                let tag = html_local_name(e.name().as_ref());
                match tag.as_str() {
                    "br" => block_buf.push(' '),
                    "hr" => {
                        if !block_buf.is_empty() {
                            push_slot(
                                block_kind,
                                &block_buf,
                                in_pre_depth > 0,
                                &mut headings,
                                &mut slots,
                                &mut slot_count,
                                &mut chapter_chars,
                                &mut current_heading_idx,
                                &mut saw_first_slot,
                                &mut title_inserted,
                                &doc_title,
                            );
                            block_buf.clear();
                        }
                        slot_count += 1;
                    }
                    "img" => {
                        for attr in e.attributes().flatten() {
                            if html_local_name(attr.key.as_ref()) == "alt" {
                                if let Ok(v) = attr.unescape_value() {
                                    let alt = v.trim();
                                    if !alt.is_empty() {
                                        push_slot(
                                            SearchBlockKind::Caption,
                                            alt,
                                            false,
                                            &mut headings,
                                            &mut slots,
                                            &mut slot_count,
                                            &mut chapter_chars,
                                            &mut current_heading_idx,
                                            &mut saw_first_slot,
                                            &mut title_inserted,
                                            &doc_title,
                                        );
                                    }
                                }
                            }
                        }
                    }
                    _ => {}
                }
            }
            Ok(Event::Text(e)) => {
                if in_title {
                    if let Ok(t) = e.unescape() {
                        doc_title.push_str(&t);
                    }
                } else if skip_depth == 0 && (in_body || !saw_any_body_tag) {
                    if let Ok(t) = e.unescape() {
                        block_buf.push_str(&t);
                    }
                }
            }
            Ok(Event::End(ref e)) => {
                let tag = html_local_name(e.name().as_ref());
                match tag.as_str() {
                    "script" | "style" | "head" => {
                        skip_depth = skip_depth.saturating_sub(1);
                    }
                    "title" => {
                        in_title = false;
                        skip_depth = skip_depth.saturating_sub(1);
                    }
                    "body" => {
                        if !block_buf.is_empty() {
                            push_slot(
                                block_kind,
                                &block_buf,
                                in_pre_depth > 0,
                                &mut headings,
                                &mut slots,
                                &mut slot_count,
                                &mut chapter_chars,
                                &mut current_heading_idx,
                                &mut saw_first_slot,
                                &mut title_inserted,
                                &doc_title,
                            );
                            block_buf.clear();
                        }
                        in_body = false;
                    }
                    "h1" | "h2" | "h3" | "h4" | "h5" | "h6" | "p" | "blockquote" | "li"
                    | "figcaption" | "aside" | "tr" | "div" => {
                        if skip_depth == 0 && !block_buf.is_empty() {
                            push_slot(
                                block_kind,
                                &block_buf,
                                in_pre_depth > 0,
                                &mut headings,
                                &mut slots,
                                &mut slot_count,
                                &mut chapter_chars,
                                &mut current_heading_idx,
                                &mut saw_first_slot,
                                &mut title_inserted,
                                &doc_title,
                            );
                            block_buf.clear();
                        }
                        if matches!(tag.as_str(), "h1" | "h2" | "h3" | "h4" | "h5" | "h6" | "blockquote" | "li" | "figcaption" | "aside" | "tr") {
                            block_kind = SearchBlockKind::Paragraph;
                        }
                    }
                    "pre" => {
                        if skip_depth == 0 && !block_buf.is_empty() {
                            push_slot(
                                SearchBlockKind::CodeBlock,
                                &block_buf,
                                true,
                                &mut headings,
                                &mut slots,
                                &mut slot_count,
                                &mut chapter_chars,
                                &mut current_heading_idx,
                                &mut saw_first_slot,
                                &mut title_inserted,
                                &doc_title,
                            );
                            block_buf.clear();
                        }
                        in_pre_depth = in_pre_depth.saturating_sub(1);
                        block_kind = SearchBlockKind::Paragraph;
                    }
                    _ => {}
                }
            }
            Ok(Event::Eof) => break,
            Err(_) => break,
            _ => {}
        }
        buf.clear();
    }

    if !block_buf.is_empty() {
        push_slot(
            block_kind,
            &block_buf,
            in_pre_depth > 0,
            &mut headings,
            &mut slots,
            &mut slot_count,
            &mut chapter_chars,
            &mut current_heading_idx,
            &mut saw_first_slot,
            &mut title_inserted,
            &doc_title,
        );
    }

    let chapter_title = if !doc_title.trim().is_empty() {
        doc_title.trim().to_string()
    } else if !fallback_title.trim().is_empty() {
        fallback_title.trim().to_string()
    } else {
        manifest
            .chapters
            .get(chapter_idx)
            .map(|c| c.title.trim().to_string())
            .unwrap_or_default()
    };

    IndexedChapter {
        chapter_title,
        slot_count: slot_count.max(1),
        headings,
        slots,
    }
}

#[cfg(feature = "epub")]
fn html_local_name(raw: &[u8]) -> String {
    let s = std::str::from_utf8(raw).unwrap_or("");
    let local = match s.rfind(':') {
        Some(idx) => &s[idx + 1..],
        None => s,
    };
    local.to_ascii_lowercase()
}

#[cfg(feature = "epub")]
fn collapse_ws(input: &str) -> String {
    let mut out = String::with_capacity(input.len());
    let mut prev_ws = true;
    for ch in input.chars() {
        if ch.is_whitespace() {
            if !prev_ws {
                out.push(' ');
                prev_ws = true;
            }
        } else {
            out.push(ch);
            prev_ws = false;
        }
    }
    if out.ends_with(' ') {
        out.pop();
    }
    out
}

fn utf16_len(s: &str) -> u32 {
    s.encode_utf16().count() as u32
}

fn build_snippet(
    text: &str,
    match_start_byte: usize,
    match_end_byte: usize,
    radius: usize,
) -> (String, u32, u32) {
    let start_byte = text[..match_start_byte]
        .char_indices()
        .rev()
        .nth(radius.saturating_sub(1))
        .map(|(idx, _)| idx)
        .unwrap_or(if radius == 0 { match_start_byte } else { 0 });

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

    let before_match_in_raw =
        &raw_slice[..match_start_byte.saturating_sub(start_byte).min(raw_slice.len())];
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

#[allow(clippy::too_many_arguments)]
fn scan_indexed_chapter(
    indexed: &IndexedChapter,
    chapter_idx: u32,
    matcher: &QueryMatcher,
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
            let Some((m_start, m_end)) = matcher.find_at(&slot.text, search_from) else {
                break;
            };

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
                return true;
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
                    indexed.section_heading(slot.heading_idx).to_string()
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
    let Some(matcher) = QueryMatcher::compile(query)? else {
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
        &matcher,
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
        let Some(matcher) = QueryMatcher::compile(query)? else {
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
                match load_indexed_chapter_from_book(self, &manifest, ch_idx) {
                    Ok(indexed) => {
                        index.chapters.insert(key, indexed);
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
                &matcher,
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
    use crate::{
        BlockStyle, BookFormatKind, ChapterRef, FallbackReason, TableRow, WritingDirection,
    };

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

        let title_res = search_chapter(&manifest, &ch0, &SearchQuery::titles_only("strength"))
            .expect("title search succeeds");
        assert_eq!(title_res.hits.len(), 1);
        assert_eq!(title_res.hits[0].block_kind, SearchBlockKind::Heading);
        assert_eq!(title_res.hits[0].slot_index, 0);
        assert_eq!(title_res.hits[0].chapter_title, "Introduction");

        let text_res = search_chapter(&manifest, &ch0, &SearchQuery::literal("strength"))
            .expect("text search succeeds");
        assert_eq!(text_res.hits.len(), 4);
        assert_eq!(text_res.hits[1].section_heading, "Strength Basics");
        assert_eq!(text_res.hits[1].block_kind, SearchBlockKind::Paragraph);
        assert_eq!(text_res.hits[2].block_kind, SearchBlockKind::Table);
        assert_eq!(text_res.hits[3].block_kind, SearchBlockKind::Footnote);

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
        assert_eq!(case_res.hits.len(), 2);

        let mut whole_q = SearchQuery::literal("over");
        whole_q.whole_word = true;
        let whole_res = search_chapter(&manifest, &ch0, &whole_q).expect("whole word");
        assert_eq!(whole_res.hits.len(), 1);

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

    #[test]
    fn rbsx_binary_sidecar_roundtrips_cleanly() {
        let manifest = sample_manifest();
        let ch0 = sample_chapter_0();
        let mut index = BookSearchIndex::new();
        index
            .chapters
            .insert(0, build_indexed_chapter(&manifest, 0, &ch0));

        let encoded = index.encode_binary();
        let decoded = BookSearchIndex::decode_binary(&encoded).expect("decode succeeds");
        assert_eq!(decoded.cached_chapter_count(), 1);
        let orig = &index.chapters[&0];
        let copy = &decoded.chapters[&0];
        assert_eq!(orig.chapter_title, copy.chapter_title);
        assert_eq!(orig.slot_count, copy.slot_count);
        assert_eq!(orig.headings, copy.headings);
        assert_eq!(orig.slots.len(), copy.slots.len());
        assert_eq!(
            orig.section_heading(orig.slots[1].heading_idx),
            copy.section_heading(copy.slots[1].heading_idx)
        );
    }

    #[cfg(feature = "epub")]
    #[test]
    fn fast_html_stripper_preserves_headings_and_slots() {
        let manifest = sample_manifest();
        let html = r#"<html><head><title>Intro</title><style>p{color:red}</style></head>
            <body><h1>Strength Basics</h1><p>The quick <b>brown</b> fox jumps over the lazy dog.</p>
            <script>var ignored = "the";</script>
            <img src="x.png" alt="The diagram" /></body></html>"#;
        let indexed = build_indexed_chapter_from_html(&manifest, 0, html, "Intro");
        assert_eq!(indexed.chapter_title, "Intro");
        assert_eq!(indexed.slots.len(), 3);
        assert_eq!(indexed.slots[0].kind, SearchBlockKind::Heading);
        assert_eq!(indexed.slots[0].text, "Strength Basics");
        assert_eq!(indexed.slots[1].kind, SearchBlockKind::Paragraph);
        assert_eq!(indexed.slots[1].text, "The quick brown fox jumps over the lazy dog.");
        assert_eq!(indexed.section_heading(indexed.slots[1].heading_idx), "Strength Basics");
        assert_eq!(indexed.slots[2].kind, SearchBlockKind::Caption);
        assert_eq!(indexed.slots[2].text, "The diagram");
    }

    #[cfg(feature = "mobi")]
    #[test]
    fn mobi_fast_search_index_borrows_chapter_ir_without_clone() {
        let html = b"<h1>MOBI Title</h1><p>Unique searchable phrase inside Kindle chapter.</p>";
        let mut header = [0u8; 244];
        header[0..2].copy_from_slice(&1u16.to_be_bytes());
        header[4..8].copy_from_slice(&(html.len() as u32).to_be_bytes());
        header[8..10].copy_from_slice(&1u16.to_be_bytes());
        header[10..12].copy_from_slice(&4096u16.to_be_bytes());
        header[16..20].copy_from_slice(b"MOBI");
        header[20..24].copy_from_slice(&228u32.to_be_bytes());
        header[28..32].copy_from_slice(&65001u32.to_be_bytes());
        header[36..40].copy_from_slice(&8u32.to_be_bytes());
        header[108..112].copy_from_slice(&u32::MAX.to_be_bytes());
        let mut data = vec![0; 96];
        data[60..68].copy_from_slice(b"BOOKMOBI");
        data[76..78].copy_from_slice(&2u16.to_be_bytes());
        for (i, record) in [&header[..], &html[..]].iter().enumerate() {
            let n = data.len() as u32;
            data[78 + 8 * i..82 + 8 * i].copy_from_slice(&n.to_be_bytes());
            data.extend_from_slice(record);
        }

        let mobi = crate::parser::mobi::MobiBook::from_bytes(&data, "mobi-test", crate::BookFormatKind::Azw3)
            .expect("valid mobi");
        assert!(mobi.chapter_ref(0).is_some());
        let mut opened = OpenedBook::Mobi(mobi);
        assert!(opened.chapter_ir_ref(0).is_some());

        let mut index = BookSearchIndex::new();
        let res = opened
            .search_with_index(&SearchQuery::literal("searchable phrase"), &mut index)
            .expect("search succeeds");
        assert_eq!(res.hits.len(), 1);
        assert_eq!(res.hits[0].chapter_index, 0);
        assert_eq!(res.hits[0].chapter_title, "MOBI Title");
    }

    #[test]
    fn rbsx_load_from_file_via_mmap_and_graceful_errors() {
        let manifest = sample_manifest();
        let ch0 = sample_chapter_0();
        let mut index = BookSearchIndex::new();
        index
            .chapters
            .insert(0, build_indexed_chapter(&manifest, 0, &ch0));
        let encoded = index.encode_binary();

        let dir = std::env::temp_dir();
        let pid = std::process::id();
        let path = dir.join(format!("reader_ir_rbsx_mmap_{pid}.rbsx"));
        let empty_path = dir.join(format!("reader_ir_rbsx_empty_{pid}.rbsx"));
        let missing_path = dir.join(format!("reader_ir_rbsx_missing_{pid}.rbsx"));

        std::fs::write(&path, &encoded).unwrap();
        std::fs::write(&empty_path, b"").unwrap();
        let _ = std::fs::remove_file(&missing_path);

        let view = crate::FileBytes::open_with_cap(&path, Some(MAX_RBSX_FILE_BYTES)).unwrap();
        assert_eq!(view.is_mapped(), cfg!(feature = "mmap"));
        assert_eq!(&*view, encoded.as_slice());
        drop(view);

        let loaded = BookSearchIndex::load_from_file(&path).expect("load_from_file ok");
        assert_eq!(loaded.cached_chapter_count(), 1);
        assert_eq!(loaded.chapters[&0].chapter_title, index.chapters[&0].chapter_title);

        assert!(BookSearchIndex::load_from_file(&empty_path).is_err());
        assert!(BookSearchIndex::load_from_file(&missing_path).is_err());

        let _ = std::fs::remove_file(&path);
        let _ = std::fs::remove_file(&empty_path);
    }
}
