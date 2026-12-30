//! RBIR v4 binary wire format encoder and bounded decoder.
//!
//! Breaking v4 format:
//! - 16-byte little-endian header: `magic = b"RBIR"`, `version = 4`, `kind` (`1` = manifest,
//!   `2` = chapter), `flags` (bit 0 = overflow omission), `total_length: u32`,
//!   `directory_count: u16`, `reserved: u16 = 0`.
//! - `directory_count` 16-byte directory entries: `section_type: u16`, `section_flags: u16`,
//!   `offset: u32` (4-byte aligned), `length: u32`, `record_count: u32`.
//! - All counts, offsets, alignments, non-overlap, UTF-8 slices, and nesting depths are
//!   validated before allocation.
//! - Presentation sections (5..=9) are selectively skipped by `read_feature_mask`, omitted
//!   cleanly with `HEADER_FLAG_OVERFLOW_OMISSION` if they exceed limits, and safely discarded
//!   if malformed when optional.

use std::collections::{HashMap, HashSet};

use crate::{
    compute_chapter_baseline_fingerprint, layout_features, Block, BlockStyle, BookFormatKind,
    BookManifest, BorderStyleKind, ChapterIr, ChapterLayoutExt, ChapterRef, CssLength,
    CssLengthUnit, FallbackReason, FontFamilyKind, GroupRecord, ImageAspectPolicy,
    ImageSizeRecord, Inline, InlineStyle, LayoutGroupKind, MathFormat, TableCell,
    TableCellHeaderMeta, TableHeaderRecord, TableHeaderScope, TableRow, TextAlign, TocNode,
    TypographyRecord, WritingDirection,
};

pub const MAGIC: &[u8; 4] = b"RBIR";
pub const FORMAT_VERSION: u16 = 4;

pub const KIND_MANIFEST: u8 = 1;
pub const KIND_CHAPTER: u8 = 2;

/// Header flag bit 0: one or more optional presentation sections were omitted due to limits.
pub const HEADER_FLAG_OVERFLOW_OMISSION: u8 = 1 << 0;

/// Directory entry section flags.
pub const SECTION_FLAG_REQUIRED: u16 = 1 << 0;
pub const SECTION_FLAG_PRESENTATION: u16 = 1 << 1;
const KNOWN_SECTION_FLAGS: u16 = SECTION_FLAG_REQUIRED | SECTION_FLAG_PRESENTATION;

/// Manifest section types (kind = 1).
pub const SECTION_MANIFEST_IDENTITY: u16 = 1;
pub const SECTION_STRING_POOL: u16 = 2;
pub const SECTION_MANIFEST_CHAPTERS: u16 = 3;
pub const SECTION_MANIFEST_TOC: u16 = 4;

/// Chapter section types (kind = 2).
pub const SECTION_CHAPTER_IDENTITY: u16 = 1;
// Section 2 is SECTION_STRING_POOL
pub const SECTION_CHAPTER_BLOCKS: u16 = 3;
pub const SECTION_CHAPTER_INLINES_AND_TABLES: u16 = 4;
pub const SECTION_STYLE_DICTIONARY: u16 = 5;
pub const SECTION_BLOCK_STYLES: u16 = 6;
pub const SECTION_GROUPS: u16 = 7;
pub const SECTION_IMAGE_SIZES: u16 = 8;
pub const SECTION_TABLE_HEADERS: u16 = 9;

/// Checked limits validated before allocation.
pub const HEADER_SIZE: usize = 16;
pub const DIRECTORY_ENTRY_SIZE: usize = 16;
pub const MAX_CHAPTER_BYTES: usize = 128 * 1024 * 1024;
pub const MAX_SECTIONS: usize = 64;
pub const MAX_RECORDS_PER_SECTION: u32 = 1_000_000;
pub const MAX_GROUP_NESTING_DEPTH: usize = 32;
pub const MAX_STRING_BYTES: usize = 16 * 1024 * 1024;
pub const MAX_TABLE_HEADER_CELLS: usize = 4_096;
pub const ABSENT_INDEX: u32 = u32::MAX;

/// Decoded chapter together with optional layout extension and diagnostic flags.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct DecodedChapterV4 {
    pub chapter: ChapterIr,
    pub layout: Option<ChapterLayoutExt>,
    pub header_flags: u8,
    pub discarded_presentation_sections: u32,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
struct DirectoryEntry {
    section_type: u16,
    section_flags: u16,
    offset: u32,
    length: u32,
    record_count: u32,
}

#[derive(Debug, Clone, PartialEq, Eq, Hash)]
struct StyleDictEntry {
    present_flags: u16,
    font_weight: u16,
    font_style: u8,
    font_size_x100: u16,
    line_height_unit: u8,
    line_height_val: i32,
    text_align: u8,
    direction: u8,
    text_indent_unit: u8,
    text_indent_val: i32,
    margin_top_unit: u8,
    margin_top_val: i32,
    margin_bottom_unit: u8,
    margin_bottom_val: i32,
    margin_start_unit: u8,
    margin_start_val: i32,
    margin_end_unit: u8,
    margin_end_val: i32,
    text_decoration: u8,
    font_family_kind: u8,
    font_family_name_ref: (u32, u32),
}

impl StyleDictEntry {
    fn from_record(rec: &TypographyRecord, pool: &mut StringPoolBuilder) -> Self {
        let font_family_name_ref = if rec.font_family_name.is_empty() {
            (0, 0)
        } else {
            pool.intern(&rec.font_family_name)
        };
        Self {
            present_flags: rec.present_flags,
            font_weight: rec.font_weight,
            font_style: rec.font_style,
            font_size_x100: rec.font_size_x100,
            line_height_unit: rec.line_height.unit as u8,
            line_height_val: rec.line_height.value_x100,
            text_align: rec.text_align as u8,
            direction: rec.direction as u8,
            text_indent_unit: rec.text_indent.unit as u8,
            text_indent_val: rec.text_indent.value_x100,
            margin_top_unit: rec.margin_top.unit as u8,
            margin_top_val: rec.margin_top.value_x100,
            margin_bottom_unit: rec.margin_bottom.unit as u8,
            margin_bottom_val: rec.margin_bottom.value_x100,
            margin_start_unit: rec.margin_start.unit as u8,
            margin_start_val: rec.margin_start.value_x100,
            margin_end_unit: rec.margin_end.unit as u8,
            margin_end_val: rec.margin_end.value_x100,
            text_decoration: rec.text_decoration,
            font_family_kind: rec.font_family_kind as u8,
            font_family_name_ref,
        }
    }

    fn to_record(&self, block_index: u32, font_family_name: String) -> TypographyRecord {
        TypographyRecord {
            block_index,
            present_flags: self.present_flags,
            font_weight: self.font_weight,
            font_style: self.font_style,
            font_size_x100: self.font_size_x100,
            line_height: CssLength::new(
                CssLengthUnit::from_u8(self.line_height_unit).unwrap_or(CssLengthUnit::Absent),
                self.line_height_val,
            ),
            text_align: TextAlign::from_u8(self.text_align),
            direction: WritingDirection::from_u8(self.direction),
            text_indent: CssLength::new(
                CssLengthUnit::from_u8(self.text_indent_unit).unwrap_or(CssLengthUnit::Absent),
                self.text_indent_val,
            ),
            margin_top: CssLength::new(
                CssLengthUnit::from_u8(self.margin_top_unit).unwrap_or(CssLengthUnit::Absent),
                self.margin_top_val,
            ),
            margin_bottom: CssLength::new(
                CssLengthUnit::from_u8(self.margin_bottom_unit).unwrap_or(CssLengthUnit::Absent),
                self.margin_bottom_val,
            ),
            margin_start: CssLength::new(
                CssLengthUnit::from_u8(self.margin_start_unit).unwrap_or(CssLengthUnit::Absent),
                self.margin_start_val,
            ),
            margin_end: CssLength::new(
                CssLengthUnit::from_u8(self.margin_end_unit).unwrap_or(CssLengthUnit::Absent),
                self.margin_end_val,
            ),
            text_decoration: self.text_decoration,
            font_family_kind: FontFamilyKind::from_u8(self.font_family_kind),
            font_family_name,
        }
    }
}

struct StringPoolBuilder {
    bytes: Vec<u8>,
    intern: HashMap<String, (u32, u32)>,
    count: u32,
}

impl StringPoolBuilder {
    fn new() -> Self {
        Self {
            bytes: Vec::with_capacity(512),
            intern: HashMap::new(),
            count: 0,
        }
    }

    fn intern(&mut self, s: &str) -> (u32, u32) {
        if s.is_empty() {
            return (0, 0);
        }
        if let Some(&span) = self.intern.get(s) {
            return span;
        }
        let raw = s.as_bytes();
        let len = raw.len().min(MAX_STRING_BYTES);
        let offset = self.bytes.len() as u32;
        self.bytes.extend_from_slice(&raw[..len]);
        let span = (offset, len as u32);
        self.intern.insert(s[..len].to_string(), span);
        self.count = self.count.saturating_add(1);
        span
    }
}

struct RawSection {
    section_type: u16,
    section_flags: u16,
    record_count: u32,
    payload: Vec<u8>,
}

fn assemble_container(kind: u8, header_flags: u8, sections: Vec<RawSection>) -> Vec<u8> {
    let dir_count = sections.len();
    let dir_end = HEADER_SIZE + dir_count * DIRECTORY_ENTRY_SIZE;
    let mut offsets = Vec::with_capacity(dir_count);
    let mut cursor = align4(dir_end);
    for sec in &sections {
        offsets.push(cursor);
        cursor = align4(cursor + sec.payload.len());
    }
    let total_length = cursor;

    let mut out = Vec::with_capacity(total_length);
    // 16-byte header
    out.extend_from_slice(MAGIC);
    write_u16(&mut out, FORMAT_VERSION);
    out.push(kind);
    out.push(header_flags);
    write_u32(&mut out, total_length as u32);
    write_u16(&mut out, dir_count as u16);
    write_u16(&mut out, 0); // reserved

    // 16-byte directory entries
    for (sec, &off) in sections.iter().zip(offsets.iter()) {
        write_u16(&mut out, sec.section_type);
        write_u16(&mut out, sec.section_flags);
        write_u32(&mut out, off as u32);
        write_u32(&mut out, sec.payload.len() as u32);
        write_u32(&mut out, sec.record_count);
    }

    // Sections padded to 4-byte alignment
    for (sec, &off) in sections.iter().zip(offsets.iter()) {
        while out.len() < off {
            out.push(0);
        }
        out.extend_from_slice(&sec.payload);
    }
    while out.len() < total_length {
        out.push(0);
    }
    out
}

#[inline]
fn align4(n: usize) -> usize {
    (n + 3) & !3
}

// ============================================================================
// Manifest Encode / Decode
// ============================================================================

pub fn encode_manifest(manifest: &BookManifest) -> Vec<u8> {
    let mut pool = StringPoolBuilder::new();

    // Section 1: Manifest identity
    let mut identity = Vec::with_capacity(44);
    identity.push(manifest.format as u8);
    identity.push(manifest.fallback_reason as u8);
    identity.push(manifest.writing_direction as u8);
    identity.push(0);
    write_str_ref(&mut identity, pool.intern(&manifest.title));
    write_str_ref(&mut identity, pool.intern(&manifest.author));
    write_str_ref(&mut identity, pool.intern(&manifest.language));
    write_str_ref(&mut identity, pool.intern(&manifest.cover_resource));
    write_str_ref(&mut identity, pool.intern(&manifest.fallback_detail));

    // Section 3: Spine / Chapters
    let mut chapters_buf = Vec::with_capacity(manifest.chapters.len() * 24);
    for ch in &manifest.chapters {
        write_u32(&mut chapters_buf, ch.index);
        write_str_ref(&mut chapters_buf, pool.intern(&ch.href));
        write_str_ref(&mut chapters_buf, pool.intern(&ch.title));
        write_u32(&mut chapters_buf, ch.estimated_chars);
    }

    // Section 4: TOC
    let mut toc_buf = Vec::with_capacity(manifest.toc.len() * 32);
    for node in &manifest.toc {
        write_str_ref(&mut toc_buf, pool.intern(&node.title));
        write_str_ref(&mut toc_buf, pool.intern(&node.href));
        write_i32(&mut toc_buf, node.chapter_index);
        write_str_ref(&mut toc_buf, pool.intern(&node.anchor_id));
        toc_buf.push(node.level);
        toc_buf.extend_from_slice(&[0u8; 3]);
    }

    let sections = vec![
        RawSection {
            section_type: SECTION_MANIFEST_IDENTITY,
            section_flags: SECTION_FLAG_REQUIRED,
            record_count: 1,
            payload: identity,
        },
        RawSection {
            section_type: SECTION_STRING_POOL,
            section_flags: SECTION_FLAG_REQUIRED,
            record_count: pool.count,
            payload: pool.bytes,
        },
        RawSection {
            section_type: SECTION_MANIFEST_CHAPTERS,
            section_flags: SECTION_FLAG_REQUIRED,
            record_count: manifest.chapters.len() as u32,
            payload: chapters_buf,
        },
        RawSection {
            section_type: SECTION_MANIFEST_TOC,
            section_flags: SECTION_FLAG_REQUIRED,
            record_count: manifest.toc.len() as u32,
            payload: toc_buf,
        },
    ];

    assemble_container(KIND_MANIFEST, 0, sections)
}

pub fn decode_manifest(bytes: &[u8]) -> Result<BookManifest, String> {
    let (_flags, directory) = parse_and_validate_directory(bytes, KIND_MANIFEST)?;

    // Reject unknown required sections
    for entry in &directory {
        let is_known = matches!(
            entry.section_type,
            SECTION_MANIFEST_IDENTITY
                | SECTION_STRING_POOL
                | SECTION_MANIFEST_CHAPTERS
                | SECTION_MANIFEST_TOC
        );
        if !is_known && (entry.section_flags & SECTION_FLAG_REQUIRED) != 0 {
            return Err(format!(
                "Unknown required RBIR v4 manifest section: {}",
                entry.section_type
            ));
        }
    }

    let pool_entry = find_required_section(&directory, SECTION_STRING_POOL)?;
    let pool_bytes = section_slice(bytes, pool_entry);

    let id_entry = find_required_section(&directory, SECTION_MANIFEST_IDENTITY)?;
    let mut id_r = Reader::new(section_slice(bytes, id_entry));
    let format = BookFormatKind::from_u8(id_r.read_u8()?);
    let fallback_reason = FallbackReason::from_u8(id_r.read_u8()?);
    let writing_direction = WritingDirection::from_u8(id_r.read_u8()?);
    let _reserved = id_r.read_u8()?;
    let title = read_pool_str(&mut id_r, pool_bytes)?;
    let author = read_pool_str(&mut id_r, pool_bytes)?;
    let language = read_pool_str(&mut id_r, pool_bytes)?;
    let cover_resource = read_pool_str(&mut id_r, pool_bytes)?;
    let fallback_detail = read_pool_str(&mut id_r, pool_bytes)?;

    let ch_entry = find_required_section(&directory, SECTION_MANIFEST_CHAPTERS)?;
    let ch_count = ch_entry.record_count as usize;
    let mut ch_r = Reader::new(section_slice(bytes, ch_entry));
    let mut chapters = Vec::with_capacity(ch_count.min(16_384));
    for _ in 0..ch_count {
        chapters.push(ChapterRef {
            index: ch_r.read_u32()?,
            href: read_pool_str(&mut ch_r, pool_bytes)?,
            title: read_pool_str(&mut ch_r, pool_bytes)?,
            estimated_chars: ch_r.read_u32()?,
        });
    }

    let toc_entry = find_required_section(&directory, SECTION_MANIFEST_TOC)?;
    let toc_count = toc_entry.record_count as usize;
    let mut toc_r = Reader::new(section_slice(bytes, toc_entry));
    let mut toc = Vec::with_capacity(toc_count.min(16_384));
    for _ in 0..toc_count {
        let node_title = read_pool_str(&mut toc_r, pool_bytes)?;
        let node_href = read_pool_str(&mut toc_r, pool_bytes)?;
        let chapter_index = toc_r.read_i32()?;
        let anchor_id = read_pool_str(&mut toc_r, pool_bytes)?;
        let level = toc_r.read_u8()?;
        let _pad = toc_r.read_bytes(3)?;
        toc.push(TocNode {
            title: node_title,
            href: node_href,
            chapter_index,
            anchor_id,
            level,
        });
    }

    Ok(BookManifest {
        format,
        title,
        author,
        language,
        cover_resource,
        fallback_reason,
        fallback_detail,
        chapters,
        toc,
        writing_direction,
    })
}

// ============================================================================
// Chapter Encode / Decode (RBIR v4 with integrated optional presentation sections)
// ============================================================================

pub fn encode_chapter(chapter: &ChapterIr) -> Vec<u8> {
    encode_chapter_with_layout(chapter, None)
}

pub fn encode_chapter_with_layout(
    chapter: &ChapterIr,
    layout: Option<&ChapterLayoutExt>,
) -> Vec<u8> {
    encode_chapter_with_layout_and_limits(
        chapter,
        layout,
        MAX_RECORDS_PER_SECTION,
        MAX_CHAPTER_BYTES,
    )
}

/// Internal helper allowing tests to verify overflow omission at small limits without allocating 128 MiB.
pub fn encode_chapter_with_layout_and_limits(
    chapter: &ChapterIr,
    layout: Option<&ChapterLayoutExt>,
    max_records: u32,
    max_chapter_bytes: usize,
) -> Vec<u8> {
    let mut pool = StringPoolBuilder::new();
    let mut header_flags: u8 = 0;

    // Flat Section 4 buffers: inlines, table cells, table rows
    let mut flat_inlines: Vec<u8> = Vec::with_capacity(chapter.blocks.len() * 32);
    let mut flat_inline_count: u32 = 0;
    let mut flat_cells: Vec<u8> = Vec::new();
    let mut flat_cell_count: u32 = 0;
    let mut flat_rows: Vec<u8> = Vec::new();
    let mut flat_row_count: u32 = 0;

    // Section 3: Ordered blocks
    let mut blocks_buf: Vec<u8> = Vec::with_capacity(chapter.blocks.len() * 24);
    for block in &chapter.blocks {
        match block {
            Block::Heading {
                level,
                id,
                style,
                inlines,
            } => {
                blocks_buf.push(0);
                blocks_buf.push(*level);
                write_str_ref(&mut blocks_buf, pool.intern(id));
                write_block_style(&mut blocks_buf, *style);
                let start = flat_inline_count;
                let count = append_flat_inlines(&mut flat_inlines, &mut pool, inlines);
                flat_inline_count += count;
                write_u32(&mut blocks_buf, start);
                write_u32(&mut blocks_buf, count);
            }
            Block::Paragraph { id, style, inlines } => {
                blocks_buf.push(1);
                write_str_ref(&mut blocks_buf, pool.intern(id));
                write_block_style(&mut blocks_buf, *style);
                let start = flat_inline_count;
                let count = append_flat_inlines(&mut flat_inlines, &mut pool, inlines);
                flat_inline_count += count;
                write_u32(&mut blocks_buf, start);
                write_u32(&mut blocks_buf, count);
            }
            Block::BlockQuote { id, style, inlines } => {
                blocks_buf.push(2);
                write_str_ref(&mut blocks_buf, pool.intern(id));
                write_block_style(&mut blocks_buf, *style);
                let start = flat_inline_count;
                let count = append_flat_inlines(&mut flat_inlines, &mut pool, inlines);
                flat_inline_count += count;
                write_u32(&mut blocks_buf, start);
                write_u32(&mut blocks_buf, count);
            }
            Block::ListItem {
                id,
                marker,
                depth,
                style,
                inlines,
            } => {
                blocks_buf.push(3);
                write_str_ref(&mut blocks_buf, pool.intern(id));
                write_str_ref(&mut blocks_buf, pool.intern(marker));
                blocks_buf.push(*depth);
                write_block_style(&mut blocks_buf, *style);
                let start = flat_inline_count;
                let count = append_flat_inlines(&mut flat_inlines, &mut pool, inlines);
                flat_inline_count += count;
                write_u32(&mut blocks_buf, start);
                write_u32(&mut blocks_buf, count);
            }
            Block::CodeBlock { id, language, code } => {
                blocks_buf.push(4);
                write_str_ref(&mut blocks_buf, pool.intern(id));
                write_str_ref(&mut blocks_buf, pool.intern(language));
                write_str_ref(&mut blocks_buf, pool.intern(code));
            }
            Block::Image {
                id,
                resource_path,
                alt,
                caption,
                width_px,
                height_px,
            } => {
                blocks_buf.push(5);
                write_str_ref(&mut blocks_buf, pool.intern(id));
                write_str_ref(&mut blocks_buf, pool.intern(resource_path));
                write_str_ref(&mut blocks_buf, pool.intern(alt));
                write_str_ref(&mut blocks_buf, pool.intern(caption));
                write_u32(&mut blocks_buf, *width_px);
                write_u32(&mut blocks_buf, *height_px);
            }
            Block::Table { id, rows } => {
                blocks_buf.push(6);
                write_str_ref(&mut blocks_buf, pool.intern(id));
                let row_start = flat_row_count;
                for row in rows {
                    let cell_start = flat_cell_count;
                    for cell in &row.cells {
                        let inl_start = flat_inline_count;
                        let inl_count =
                            append_flat_inlines(&mut flat_inlines, &mut pool, &cell.inlines);
                        flat_inline_count += inl_count;
                        write_u16(&mut flat_cells, cell.col_span.max(1));
                        write_u16(&mut flat_cells, cell.row_span.max(1));
                        flat_cells.push(cell.align as u8);
                        write_u32(&mut flat_cells, inl_start);
                        write_u32(&mut flat_cells, inl_count);
                        flat_cell_count += 1;
                    }
                    flat_rows.push(u8::from(row.is_header));
                    write_u32(&mut flat_rows, cell_start);
                    write_u32(&mut flat_rows, row.cells.len() as u32);
                    flat_row_count += 1;
                }
                write_u32(&mut blocks_buf, row_start);
                write_u32(&mut blocks_buf, rows.len() as u32);
            }
            Block::ThematicBreak => blocks_buf.push(7),
            Block::PageBreak => blocks_buf.push(8),
            Block::Svg {
                id,
                svg_xml,
                width_px,
                height_px,
                alt,
            } => {
                blocks_buf.push(9);
                write_str_ref(&mut blocks_buf, pool.intern(id));
                write_str_ref(&mut blocks_buf, pool.intern(svg_xml));
                write_u32(&mut blocks_buf, *width_px);
                write_u32(&mut blocks_buf, *height_px);
                write_str_ref(&mut blocks_buf, pool.intern(alt));
            }
            Block::Math {
                id,
                source,
                format,
                display,
            } => {
                blocks_buf.push(10);
                write_str_ref(&mut blocks_buf, pool.intern(id));
                blocks_buf.push(*format as u8);
                blocks_buf.push(u8::from(*display));
                write_str_ref(&mut blocks_buf, pool.intern(source));
            }
            Block::Footnote { id, label, inlines } => {
                blocks_buf.push(11);
                write_str_ref(&mut blocks_buf, pool.intern(id));
                write_str_ref(&mut blocks_buf, pool.intern(label));
                let start = flat_inline_count;
                let count = append_flat_inlines(&mut flat_inlines, &mut pool, inlines);
                flat_inline_count += count;
                write_u32(&mut blocks_buf, start);
                write_u32(&mut blocks_buf, count);
            }
        }
    }

    // Assemble Section 4 payload
    let mut sec4_buf = Vec::with_capacity(12 + flat_inlines.len() + flat_cells.len() + flat_rows.len());
    write_u32(&mut sec4_buf, flat_inline_count);
    sec4_buf.extend_from_slice(&flat_inlines);
    write_u32(&mut sec4_buf, flat_cell_count);
    sec4_buf.extend_from_slice(&flat_cells);
    write_u32(&mut sec4_buf, flat_row_count);
    sec4_buf.extend_from_slice(&flat_rows);
    let sec4_records = flat_inline_count
        .saturating_add(flat_cell_count)
        .saturating_add(flat_row_count);

    // Prepare identity string refs before finalizing string pool
    let href_ref = pool.intern(&chapter.href);
    let title_ref = pool.intern(&chapter.title);
    let fallback_ref = pool.intern(&chapter.fallback_detail);

    let baseline_fingerprint = layout
        .map(|l| l.baseline_fingerprint)
        .unwrap_or_else(|| compute_chapter_baseline_fingerprint(chapter));
    let mut emitted_features = layout.map(|l| l.emitted_features).unwrap_or(0);
    let unsupported_layout_flags = layout.map(|l| l.unsupported_layout_flags).unwrap_or(0);

    // Compute baseline container size so we can check optional presentation sections against limits
    let base_sections_overhead = HEADER_SIZE + 4 * DIRECTORY_ENTRY_SIZE;
    let base_size = align4(base_sections_overhead)
        + align4(48)
        + align4(pool.bytes.len())
        + align4(blocks_buf.len())
        + align4(sec4_buf.len());
    let mut running_size = base_size;

    let mut optional_sections: Vec<RawSection> = Vec::new();

    if let Some(ext) = layout {
        // Sections 5 & 6: Style dictionary + Block style indices
        if (emitted_features & layout_features::TYPOGRAPHY) != 0 && !ext.typography.is_empty() {
            if ext.typography.len() as u32 > max_records {
                header_flags |= HEADER_FLAG_OVERFLOW_OMISSION;
                emitted_features &= !layout_features::TYPOGRAPHY;
            } else {
                let mut dict_entries: Vec<StyleDictEntry> = Vec::new();
                let mut dict_map: HashMap<StyleDictEntry, u32> = HashMap::new();
                let mut block_style_buf = Vec::with_capacity(ext.typography.len() * 8);
                let pool_bytes_before_typo = pool.bytes.len();

                for rec in &ext.typography {
                    let key = StyleDictEntry::from_record(rec, &mut pool);
                    let style_idx = match dict_map.get(&key) {
                        Some(&idx) => idx,
                        None => {
                            let idx = dict_entries.len() as u32;
                            dict_entries.push(key.clone());
                            dict_map.insert(key, idx);
                            idx
                        }
                    };
                    write_u32(&mut block_style_buf, rec.block_index);
                    write_u32(&mut block_style_buf, style_idx);
                }

                let mut dict_buf = Vec::with_capacity(dict_entries.len() * 52);
                for entry in &dict_entries {
                    write_style_dict_entry(&mut dict_buf, entry);
                }
                let pool_growth = align4(pool.bytes.len()).saturating_sub(align4(pool_bytes_before_typo));

                let added_bytes = 2 * DIRECTORY_ENTRY_SIZE
                    + align4(dict_buf.len())
                    + align4(block_style_buf.len())
                    + pool_growth;
                if dict_entries.len() as u32 > max_records
                    || running_size.saturating_add(added_bytes) > max_chapter_bytes
                {
                    header_flags |= HEADER_FLAG_OVERFLOW_OMISSION;
                    emitted_features &= !layout_features::TYPOGRAPHY;
                } else {
                    running_size += added_bytes;
                    optional_sections.push(RawSection {
                        section_type: SECTION_STYLE_DICTIONARY,
                        section_flags: SECTION_FLAG_PRESENTATION,
                        record_count: dict_entries.len() as u32,
                        payload: dict_buf,
                    });
                    optional_sections.push(RawSection {
                        section_type: SECTION_BLOCK_STYLES,
                        section_flags: SECTION_FLAG_PRESENTATION,
                        record_count: ext.typography.len() as u32,
                        payload: block_style_buf,
                    });
                }
            }
        }

        // Section 7: Groups
        if (emitted_features & layout_features::GROUPS) != 0 && !ext.groups.is_empty() {
            if ext.groups.len() as u32 > max_records {
                header_flags |= HEADER_FLAG_OVERFLOW_OMISSION;
                emitted_features &= !layout_features::GROUPS;
            } else {
                let mut grp_buf = Vec::with_capacity(ext.groups.len() * 84);
                for rec in &ext.groups {
                    write_group_record(&mut grp_buf, rec);
                }
                let added_bytes = DIRECTORY_ENTRY_SIZE + align4(grp_buf.len());
                if running_size.saturating_add(added_bytes) > max_chapter_bytes {
                    header_flags |= HEADER_FLAG_OVERFLOW_OMISSION;
                    emitted_features &= !layout_features::GROUPS;
                } else {
                    running_size += added_bytes;
                    optional_sections.push(RawSection {
                        section_type: SECTION_GROUPS,
                        section_flags: SECTION_FLAG_PRESENTATION,
                        record_count: ext.groups.len() as u32,
                        payload: grp_buf,
                    });
                }
            }
        }

        // Section 8: Image sizing constraints
        if (emitted_features & layout_features::IMAGE_SIZE) != 0 && !ext.image_sizes.is_empty() {
            if ext.image_sizes.len() as u32 > max_records {
                header_flags |= HEADER_FLAG_OVERFLOW_OMISSION;
                emitted_features &= !layout_features::IMAGE_SIZE;
            } else {
                let mut img_buf = Vec::with_capacity(ext.image_sizes.len() * 35);
                for rec in &ext.image_sizes {
                    write_image_size_record(&mut img_buf, rec);
                }
                let added_bytes = DIRECTORY_ENTRY_SIZE + align4(img_buf.len());
                if running_size.saturating_add(added_bytes) > max_chapter_bytes {
                    header_flags |= HEADER_FLAG_OVERFLOW_OMISSION;
                    emitted_features &= !layout_features::IMAGE_SIZE;
                } else {
                    running_size += added_bytes;
                    optional_sections.push(RawSection {
                        section_type: SECTION_IMAGE_SIZES,
                        section_flags: SECTION_FLAG_PRESENTATION,
                        record_count: ext.image_sizes.len() as u32,
                        payload: img_buf,
                    });
                }
            }
        }

        // Section 9: Table cell header roles and scope
        if (emitted_features & layout_features::TABLE_HEADERS) != 0 && !ext.table_headers.is_empty() {
            let overflow_cells = ext
                .table_headers
                .iter()
                .any(|r| r.cells.len() > MAX_TABLE_HEADER_CELLS);
            if ext.table_headers.len() as u32 > max_records || overflow_cells {
                header_flags |= HEADER_FLAG_OVERFLOW_OMISSION;
                emitted_features &= !layout_features::TABLE_HEADERS;
            } else {
                let mut tbl_buf = Vec::with_capacity(ext.table_headers.len() * 32);
                for rec in &ext.table_headers {
                    write_table_header_record(&mut tbl_buf, rec);
                }
                let added_bytes = DIRECTORY_ENTRY_SIZE + align4(tbl_buf.len());
                if running_size.saturating_add(added_bytes) > max_chapter_bytes {
                    header_flags |= HEADER_FLAG_OVERFLOW_OMISSION;
                    emitted_features &= !layout_features::TABLE_HEADERS;
                } else {
                    optional_sections.push(RawSection {
                        section_type: SECTION_TABLE_HEADERS,
                        section_flags: SECTION_FLAG_PRESENTATION,
                        record_count: ext.table_headers.len() as u32,
                        payload: tbl_buf,
                    });
                }
            }
        }
    }

    // Section 1: Chapter identity (written after optional overflow adjustments to emitted_features)
    let mut identity = Vec::with_capacity(48);
    write_u32(&mut identity, chapter.chapter_index);
    identity.push(chapter.fallback_reason as u8);
    identity.extend_from_slice(&[0u8; 3]);
    write_str_ref(&mut identity, href_ref);
    write_str_ref(&mut identity, title_ref);
    write_str_ref(&mut identity, fallback_ref);
    write_u64(&mut identity, baseline_fingerprint);
    write_u32(&mut identity, emitted_features);
    write_u32(&mut identity, unsupported_layout_flags);

    let mut sections = Vec::with_capacity(4 + optional_sections.len());
    sections.push(RawSection {
        section_type: SECTION_CHAPTER_IDENTITY,
        section_flags: SECTION_FLAG_REQUIRED,
        record_count: 1,
        payload: identity,
    });
    sections.push(RawSection {
        section_type: SECTION_STRING_POOL,
        section_flags: SECTION_FLAG_REQUIRED,
        record_count: pool.count,
        payload: pool.bytes,
    });
    sections.push(RawSection {
        section_type: SECTION_CHAPTER_BLOCKS,
        section_flags: SECTION_FLAG_REQUIRED,
        record_count: chapter.blocks.len() as u32,
        payload: blocks_buf,
    });
    sections.push(RawSection {
        section_type: SECTION_CHAPTER_INLINES_AND_TABLES,
        section_flags: SECTION_FLAG_REQUIRED,
        record_count: sec4_records,
        payload: sec4_buf,
    });
    sections.extend(optional_sections);

    assemble_container(KIND_CHAPTER, header_flags, sections)
}

pub fn decode_chapter(bytes: &[u8]) -> Result<ChapterIr, String> {
    let decoded = decode_chapter_full(bytes, layout_features::NONE)?;
    Ok(decoded.chapter)
}

pub fn decode_chapter_with_layout(
    bytes: &[u8],
    read_feature_mask: u32,
) -> Result<(ChapterIr, Option<ChapterLayoutExt>), String> {
    let decoded = decode_chapter_full(bytes, read_feature_mask)?;
    Ok((decoded.chapter, decoded.layout))
}

pub fn decode_chapter_full(
    bytes: &[u8],
    read_feature_mask: u32,
) -> Result<DecodedChapterV4, String> {
    let (header_flags, directory) = parse_and_validate_directory(bytes, KIND_CHAPTER)?;

    // Reject unknown required sections
    for entry in &directory {
        let is_known = matches!(
            entry.section_type,
            SECTION_CHAPTER_IDENTITY
                | SECTION_STRING_POOL
                | SECTION_CHAPTER_BLOCKS
                | SECTION_CHAPTER_INLINES_AND_TABLES
                | SECTION_STYLE_DICTIONARY
                | SECTION_BLOCK_STYLES
                | SECTION_GROUPS
                | SECTION_IMAGE_SIZES
                | SECTION_TABLE_HEADERS
        );
        if !is_known && (entry.section_flags & SECTION_FLAG_REQUIRED) != 0 {
            return Err(format!(
                "Unknown required RBIR v4 chapter section: {}",
                entry.section_type
            ));
        }
    }

    let pool_entry = find_required_section(&directory, SECTION_STRING_POOL)?;
    let pool_bytes = section_slice(bytes, pool_entry);

    // Section 1: Chapter identity
    let id_entry = find_required_section(&directory, SECTION_CHAPTER_IDENTITY)?;
    let mut id_r = Reader::new(section_slice(bytes, id_entry));
    let chapter_index = id_r.read_u32()?;
    let fallback_reason = FallbackReason::from_u8(id_r.read_u8()?);
    let _pad = id_r.read_bytes(3)?;
    let href = read_pool_str(&mut id_r, pool_bytes)?;
    let title = read_pool_str(&mut id_r, pool_bytes)?;
    let fallback_detail = read_pool_str(&mut id_r, pool_bytes)?;
    let baseline_fingerprint = id_r.read_u64()?;
    let header_emitted_features = id_r.read_u32()?;
    let unsupported_layout_flags = id_r.read_u32()?;

    // Section 4: Flat inlines, table cells, table rows
    let sec4_entry = find_required_section(&directory, SECTION_CHAPTER_INLINES_AND_TABLES)?;
    let (flat_inlines, flat_rows) = decode_flat_inlines_and_tables(section_slice(bytes, sec4_entry), pool_bytes)?;

    // Section 3: Ordered blocks
    let blocks_entry = find_required_section(&directory, SECTION_CHAPTER_BLOCKS)?;
    let block_count = blocks_entry.record_count as usize;
    let blocks = decode_blocks(
        section_slice(bytes, blocks_entry),
        block_count,
        pool_bytes,
        &flat_inlines,
        &flat_rows,
    )?;

    let chapter = ChapterIr {
        chapter_index,
        href,
        title,
        fallback_reason,
        fallback_detail,
        blocks,
    };

    // Selective presentation section decoding
    let mut effective_emitted = header_emitted_features & read_feature_mask;
    let mut discarded_sections: u32 = 0;

    let mut typography: Vec<TypographyRecord> = Vec::new();
    let mut groups: Vec<GroupRecord> = Vec::new();
    let mut image_sizes: Vec<ImageSizeRecord> = Vec::new();
    let mut table_headers: Vec<TableHeaderRecord> = Vec::new();

    // Sections 5 & 6: Typography (only if requested)
    if (read_feature_mask & layout_features::TYPOGRAPHY) != 0 {
        let dict_entry = find_section(&directory, SECTION_STYLE_DICTIONARY);
        let blk_style_entry = find_section(&directory, SECTION_BLOCK_STYLES);
        match (dict_entry, blk_style_entry) {
            (Some(de), Some(be)) => {
                let is_req = ((de.section_flags | be.section_flags) & SECTION_FLAG_REQUIRED) != 0;
                match decode_typography_sections(
                    section_slice(bytes, de),
                    de.record_count as usize,
                    section_slice(bytes, be),
                    be.record_count as usize,
                    chapter.blocks.len() as u32,
                    pool_bytes,
                ) {
                    Ok(recs) => typography = recs,
                    Err(e) if is_req => return Err(e),
                    Err(_) => {
                        discarded_sections += 1;
                        effective_emitted &= !layout_features::TYPOGRAPHY;
                    }
                }
            }
            (Some(de), None) | (None, Some(de)) => {
                if (de.section_flags & SECTION_FLAG_REQUIRED) != 0 {
                    return Err("Missing paired RBIR v4 typography section".to_string());
                }
                discarded_sections += 1;
                effective_emitted &= !layout_features::TYPOGRAPHY;
            }
            (None, None) => {}
        }
    }

    // Section 7: Groups (only if requested)
    if (read_feature_mask & layout_features::GROUPS) != 0 {
        if let Some(ge) = find_section(&directory, SECTION_GROUPS) {
            let is_req = (ge.section_flags & SECTION_FLAG_REQUIRED) != 0;
            match decode_groups_section(
                section_slice(bytes, ge),
                ge.record_count as usize,
                chapter.blocks.len() as u32,
            ) {
                Ok(recs) => groups = recs,
                Err(e) if is_req => return Err(e),
                Err(_) => {
                    discarded_sections += 1;
                    effective_emitted &= !layout_features::GROUPS;
                }
            }
        }
    }

    // Section 8: Image sizing constraints (only if requested)
    if (read_feature_mask & layout_features::IMAGE_SIZE) != 0 {
        if let Some(ie) = find_section(&directory, SECTION_IMAGE_SIZES) {
            let is_req = (ie.section_flags & SECTION_FLAG_REQUIRED) != 0;
            match decode_image_sizes_section(
                section_slice(bytes, ie),
                ie.record_count as usize,
                chapter.blocks.len() as u32,
            ) {
                Ok(recs) => image_sizes = recs,
                Err(e) if is_req => return Err(e),
                Err(_) => {
                    discarded_sections += 1;
                    effective_emitted &= !layout_features::IMAGE_SIZE;
                }
            }
        }
    }

    // Section 9: Table cell header roles & scope (only if requested)
    if (read_feature_mask & layout_features::TABLE_HEADERS) != 0 {
        if let Some(te) = find_section(&directory, SECTION_TABLE_HEADERS) {
            let is_req = (te.section_flags & SECTION_FLAG_REQUIRED) != 0;
            match decode_table_headers_section(
                section_slice(bytes, te),
                te.record_count as usize,
                chapter.blocks.len() as u32,
            ) {
                Ok(recs) => table_headers = recs,
                Err(e) if is_req => return Err(e),
                Err(_) => {
                    discarded_sections += 1;
                    effective_emitted &= !layout_features::TABLE_HEADERS;
                }
            }
        }
    }

    let has_layout_data = effective_emitted != 0
        || unsupported_layout_flags != 0
        || !typography.is_empty()
        || !groups.is_empty()
        || !image_sizes.is_empty()
        || !table_headers.is_empty();

    let layout = if has_layout_data {
        Some(ChapterLayoutExt {
            chapter_index: chapter.chapter_index,
            block_count: chapter.blocks.len() as u32,
            baseline_fingerprint,
            emitted_features: effective_emitted,
            unsupported_layout_flags,
            typography,
            groups,
            image_sizes,
            table_headers,
        })
    } else {
        None
    };

    Ok(DecodedChapterV4 {
        chapter,
        layout,
        header_flags,
        discarded_presentation_sections: discarded_sections,
    })
}

// ============================================================================
// Header & Directory Validation
// ============================================================================

fn parse_and_validate_directory(
    bytes: &[u8],
    expected_kind: u8,
) -> Result<(u8, Vec<DirectoryEntry>), String> {
    if bytes.len() < HEADER_SIZE {
        return Err(format!("RBIR payload too short: {} bytes", bytes.len()));
    }
    if bytes.len() > MAX_CHAPTER_BYTES {
        return Err(format!(
            "RBIR payload exceeds MAX_CHAPTER_BYTES ({} > {})",
            bytes.len(),
            MAX_CHAPTER_BYTES
        ));
    }
    let mut r = Reader::new(bytes);
    if r.read_bytes(4)? != MAGIC {
        return Err("Invalid RBIR magic header".to_string());
    }
    let version = r.read_u16()?;
    if version != FORMAT_VERSION {
        return Err(format!(
            "Unsupported RBIR version: {version} (expected {FORMAT_VERSION})"
        ));
    }
    let kind = r.read_u8()?;
    if kind != expected_kind {
        return Err(format!(
            "Unexpected RBIR kind: {kind} (expected {expected_kind})"
        ));
    }
    let header_flags = r.read_u8()?;
    let total_length = r.read_u32()? as usize;
    if total_length != bytes.len() {
        return Err(format!(
            "RBIR total_length mismatch: header={total_length}, actual={}",
            bytes.len()
        ));
    }
    let directory_count = r.read_u16()? as usize;
    if directory_count > MAX_SECTIONS {
        return Err(format!(
            "RBIR directory_count {directory_count} exceeds MAX_SECTIONS ({MAX_SECTIONS})"
        ));
    }
    let reserved = r.read_u16()?;
    if reserved != 0 {
        return Err(format!("Non-zero RBIR v4 header reserved field: {reserved}"));
    }

    let dir_end = HEADER_SIZE
        .checked_add(
            directory_count
                .checked_mul(DIRECTORY_ENTRY_SIZE)
                .ok_or_else(|| "RBIR directory size overflow".to_string())?,
        )
        .ok_or_else(|| "RBIR directory end overflow".to_string())?;
    if dir_end > total_length {
        return Err("RBIR directory extends beyond total_length".to_string());
    }

    let mut seen_types = HashSet::with_capacity(directory_count);
    let mut entries = Vec::with_capacity(directory_count);
    let mut intervals: Vec<(usize, usize)> = Vec::with_capacity(directory_count);

    for _ in 0..directory_count {
        let section_type = r.read_u16()?;
        let section_flags = r.read_u16()?;
        let offset = r.read_u32()?;
        let length = r.read_u32()?;
        let record_count = r.read_u32()?;

        if !seen_types.insert(section_type) {
            return Err(format!("Duplicate RBIR v4 section_type: {section_type}"));
        }
        if (section_flags & SECTION_FLAG_REQUIRED) != 0
            && (section_flags & !KNOWN_SECTION_FLAGS) != 0
        {
            return Err(format!(
                "Unknown section flags 0x{section_flags:04x} on required section {section_type}"
            ));
        }
        if record_count > MAX_RECORDS_PER_SECTION {
            return Err(format!(
                "RBIR section {section_type} record_count {record_count} exceeds limit"
            ));
        }
        let off = offset as usize;
        let len = length as usize;
        if off % 4 != 0 {
            return Err(format!(
                "RBIR section {section_type} offset {off} is not 4-byte aligned"
            ));
        }
        if off < dir_end {
            return Err(format!(
                "RBIR section {section_type} offset {off} overlaps header/directory (dir_end={dir_end})"
            ));
        }
        let end = off
            .checked_add(len)
            .ok_or_else(|| format!("RBIR section {section_type} offset+length overflow"))?;
        if end > total_length {
            return Err(format!(
                "RBIR section {section_type} [{off}..{end}) exceeds total_length {total_length}"
            ));
        }
        if len > 0 {
            intervals.push((off, end));
        }

        entries.push(DirectoryEntry {
            section_type,
            section_flags,
            offset,
            length,
            record_count,
        });
    }

    // Validate non-overlapping section spans
    intervals.sort_unstable_by_key(|&(start, _)| start);
    for pair in intervals.windows(2) {
        if pair[0].1 > pair[1].0 {
            return Err(format!(
                "Overlapping RBIR v4 sections: [{}, {}) and [{}, {})",
                pair[0].0, pair[0].1, pair[1].0, pair[1].1
            ));
        }
    }

    Ok((header_flags, entries))
}

fn find_section(entries: &[DirectoryEntry], section_type: u16) -> Option<&DirectoryEntry> {
    entries.iter().find(|e| e.section_type == section_type)
}

fn find_required_section(
    entries: &[DirectoryEntry],
    section_type: u16,
) -> Result<&DirectoryEntry, String> {
    find_section(entries, section_type)
        .ok_or_else(|| format!("Missing required RBIR v4 section {section_type}"))
}

fn section_slice<'a>(bytes: &'a [u8], entry: &DirectoryEntry) -> &'a [u8] {
    let start = entry.offset as usize;
    let end = start + entry.length as usize;
    &bytes[start..end]
}

// ============================================================================
// Section Encoders & Decoders
// ============================================================================

fn append_flat_inlines(
    out: &mut Vec<u8>,
    pool: &mut StringPoolBuilder,
    inlines: &[Inline],
) -> u32 {
    for inline in inlines {
        match inline {
            Inline::Text { text, style } => {
                out.push(0);
                write_str_ref(out, pool.intern(text));
                write_inline_style(out, pool, style);
            }
            Inline::Link { text, href, style } => {
                out.push(1);
                write_str_ref(out, pool.intern(text));
                write_str_ref(out, pool.intern(href));
                write_inline_style(out, pool, style);
            }
            Inline::Ruby { base, annotation } => {
                out.push(2);
                write_str_ref(out, pool.intern(base));
                write_str_ref(out, pool.intern(annotation));
            }
            Inline::InlineImage { resource_path, alt } => {
                out.push(3);
                write_str_ref(out, pool.intern(resource_path));
                write_str_ref(out, pool.intern(alt));
            }
            Inline::LineBreak => {
                out.push(4);
            }
            Inline::Math { source, format } => {
                out.push(5);
                out.push(*format as u8);
                write_str_ref(out, pool.intern(source));
            }
            Inline::InternalLink {
                text,
                chapter_index,
                anchor_id,
                is_footnote,
                style,
            } => {
                out.push(6);
                write_str_ref(out, pool.intern(text));
                write_i32(out, *chapter_index);
                write_str_ref(out, pool.intern(anchor_id));
                out.push(u8::from(*is_footnote));
                write_inline_style(out, pool, style);
            }
        }
    }
    inlines.len() as u32
}

fn decode_flat_inlines_and_tables(
    sec4: &[u8],
    pool: &[u8],
) -> Result<(Vec<Inline>, Vec<TableRow>), String> {
    let mut r = Reader::new(sec4);

    let inline_count = r.read_u32()?;
    if inline_count > MAX_RECORDS_PER_SECTION {
        return Err(format!("RBIR inline_count {inline_count} exceeds limit"));
    }
    let mut inlines = Vec::with_capacity((inline_count as usize).min(16_384));
    for _ in 0..inline_count {
        let tag = r.read_u8()?;
        let item = match tag {
            0 => Inline::Text {
                text: read_pool_str(&mut r, pool)?,
                style: read_inline_style(&mut r, pool)?,
            },
            1 => Inline::Link {
                text: read_pool_str(&mut r, pool)?,
                href: read_pool_str(&mut r, pool)?,
                style: read_inline_style(&mut r, pool)?,
            },
            2 => Inline::Ruby {
                base: read_pool_str(&mut r, pool)?,
                annotation: read_pool_str(&mut r, pool)?,
            },
            3 => Inline::InlineImage {
                resource_path: read_pool_str(&mut r, pool)?,
                alt: read_pool_str(&mut r, pool)?,
            },
            4 => Inline::LineBreak,
            5 => Inline::Math {
                format: MathFormat::from_u8(r.read_u8()?),
                source: read_pool_str(&mut r, pool)?,
            },
            6 => Inline::InternalLink {
                text: read_pool_str(&mut r, pool)?,
                chapter_index: r.read_i32()?,
                anchor_id: read_pool_str(&mut r, pool)?,
                is_footnote: r.read_u8()? != 0,
                style: read_inline_style(&mut r, pool)?,
            },
            other => return Err(format!("Unknown RBIR v4 inline tag: {other}")),
        };
        inlines.push(item);
    }

    let cell_count = r.read_u32()?;
    if cell_count > MAX_RECORDS_PER_SECTION {
        return Err(format!("RBIR table cell_count {cell_count} exceeds limit"));
    }
    let mut cells = Vec::with_capacity((cell_count as usize).min(4_096));
    for _ in 0..cell_count {
        let col_span = r.read_u16()?.max(1);
        let row_span = r.read_u16()?.max(1);
        let align = TextAlign::from_u8(r.read_u8()?);
        let inl_start = r.read_u32()? as usize;
        let inl_count = r.read_u32()? as usize;
        let cell_inlines = slice_range(&inlines, inl_start, inl_count, "table cell inlines")?;
        cells.push(TableCell {
            inlines: cell_inlines,
            col_span,
            row_span,
            align,
        });
    }

    let row_count = r.read_u32()?;
    if row_count > MAX_RECORDS_PER_SECTION {
        return Err(format!("RBIR table row_count {row_count} exceeds limit"));
    }
    let mut rows = Vec::with_capacity((row_count as usize).min(2_048));
    for _ in 0..row_count {
        let is_header = r.read_u8()? != 0;
        let cell_start = r.read_u32()? as usize;
        let cell_len = r.read_u32()? as usize;
        let row_cells = slice_range(&cells, cell_start, cell_len, "table row cells")?;
        rows.push(TableRow {
            is_header,
            cells: row_cells,
        });
    }

    Ok((inlines, rows))
}

fn decode_blocks(
    sec3: &[u8],
    block_count: usize,
    pool: &[u8],
    flat_inlines: &[Inline],
    flat_rows: &[TableRow],
) -> Result<Vec<Block>, String> {
    let mut r = Reader::new(sec3);
    let mut blocks = Vec::with_capacity(block_count.min(16_384));
    for _ in 0..block_count {
        let tag = r.read_u8()?;
        let block = match tag {
            0 => {
                let level = r.read_u8()?;
                let id = read_pool_str(&mut r, pool)?;
                let style = read_block_style(&mut r)?;
                let start = r.read_u32()? as usize;
                let count = r.read_u32()? as usize;
                Block::Heading {
                    level,
                    id,
                    style,
                    inlines: slice_range(flat_inlines, start, count, "heading inlines")?,
                }
            }
            1 => {
                let id = read_pool_str(&mut r, pool)?;
                let style = read_block_style(&mut r)?;
                let start = r.read_u32()? as usize;
                let count = r.read_u32()? as usize;
                Block::Paragraph {
                    id,
                    style,
                    inlines: slice_range(flat_inlines, start, count, "paragraph inlines")?,
                }
            }
            2 => {
                let id = read_pool_str(&mut r, pool)?;
                let style = read_block_style(&mut r)?;
                let start = r.read_u32()? as usize;
                let count = r.read_u32()? as usize;
                Block::BlockQuote {
                    id,
                    style,
                    inlines: slice_range(flat_inlines, start, count, "blockquote inlines")?,
                }
            }
            3 => {
                let id = read_pool_str(&mut r, pool)?;
                let marker = read_pool_str(&mut r, pool)?;
                let depth = r.read_u8()?;
                let style = read_block_style(&mut r)?;
                let start = r.read_u32()? as usize;
                let count = r.read_u32()? as usize;
                Block::ListItem {
                    id,
                    marker,
                    depth,
                    style,
                    inlines: slice_range(flat_inlines, start, count, "list item inlines")?,
                }
            }
            4 => Block::CodeBlock {
                id: read_pool_str(&mut r, pool)?,
                language: read_pool_str(&mut r, pool)?,
                code: read_pool_str(&mut r, pool)?,
            },
            5 => Block::Image {
                id: read_pool_str(&mut r, pool)?,
                resource_path: read_pool_str(&mut r, pool)?,
                alt: read_pool_str(&mut r, pool)?,
                caption: read_pool_str(&mut r, pool)?,
                width_px: r.read_u32()?,
                height_px: r.read_u32()?,
            },
            6 => {
                let id = read_pool_str(&mut r, pool)?;
                let row_start = r.read_u32()? as usize;
                let row_count = r.read_u32()? as usize;
                Block::Table {
                    id,
                    rows: slice_range(flat_rows, row_start, row_count, "table rows")?,
                }
            }
            7 => Block::ThematicBreak,
            8 => Block::PageBreak,
            9 => Block::Svg {
                id: read_pool_str(&mut r, pool)?,
                svg_xml: read_pool_str(&mut r, pool)?,
                width_px: r.read_u32()?,
                height_px: r.read_u32()?,
                alt: read_pool_str(&mut r, pool)?,
            },
            10 => Block::Math {
                id: read_pool_str(&mut r, pool)?,
                format: MathFormat::from_u8(r.read_u8()?),
                display: r.read_u8()? != 0,
                source: read_pool_str(&mut r, pool)?,
            },
            11 => {
                let id = read_pool_str(&mut r, pool)?;
                let label = read_pool_str(&mut r, pool)?;
                let start = r.read_u32()? as usize;
                let count = r.read_u32()? as usize;
                Block::Footnote {
                    id,
                    label,
                    inlines: slice_range(flat_inlines, start, count, "footnote inlines")?,
                }
            }
            other => return Err(format!("Unknown RBIR v4 block tag: {other}")),
        };
        blocks.push(block);
    }
    Ok(blocks)
}

fn write_style_dict_entry(out: &mut Vec<u8>, e: &StyleDictEntry) {
    write_u16(out, e.present_flags);
    write_u16(out, e.font_weight);
    out.push(e.font_style);
    write_u16(out, e.font_size_x100);
    out.push(e.line_height_unit);
    write_i32(out, e.line_height_val);
    out.push(e.text_align);
    out.push(e.direction);
    out.push(e.text_indent_unit);
    write_i32(out, e.text_indent_val);
    out.push(e.margin_top_unit);
    write_i32(out, e.margin_top_val);
    out.push(e.margin_bottom_unit);
    write_i32(out, e.margin_bottom_val);
    out.push(e.margin_start_unit);
    write_i32(out, e.margin_start_val);
    out.push(e.margin_end_unit);
    write_i32(out, e.margin_end_val);
    out.push(e.text_decoration);
    out.push(e.font_family_kind);
    write_str_ref(out, e.font_family_name_ref);
}

fn decode_typography_sections(
    dict_bytes: &[u8],
    dict_count: usize,
    block_style_bytes: &[u8],
    block_style_count: usize,
    block_count: u32,
    pool: &[u8],
) -> Result<Vec<TypographyRecord>, String> {
    let mut dr = Reader::new(dict_bytes);
    let mut dict: Vec<(StyleDictEntry, String)> = Vec::with_capacity(dict_count.min(4_096));
    for _ in 0..dict_count {
        let present_flags = dr.read_u16()?;
        let font_weight = dr.read_u16()?;
        let font_style = dr.read_u8()?;
        let font_size_x100 = dr.read_u16()?;
        let line_height = read_css_length(&mut dr)?;
        let text_align = dr.read_u8()?;
        let direction = dr.read_u8()?;
        let text_indent = read_css_length(&mut dr)?;
        let margin_top = read_css_length(&mut dr)?;
        let margin_bottom = read_css_length(&mut dr)?;
        let margin_start = read_css_length(&mut dr)?;
        let margin_end = read_css_length(&mut dr)?;
        let text_decoration = dr.read_u8()?;
        let font_family_kind = dr.read_u8()?;
        let font_family_name = read_pool_str(&mut dr, pool)?;
        dict.push((
            StyleDictEntry {
                present_flags,
                font_weight,
                font_style,
                font_size_x100,
                line_height_unit: line_height.unit as u8,
                line_height_val: line_height.value_x100,
                text_align,
                direction,
                text_indent_unit: text_indent.unit as u8,
                text_indent_val: text_indent.value_x100,
                margin_top_unit: margin_top.unit as u8,
                margin_top_val: margin_top.value_x100,
                margin_bottom_unit: margin_bottom.unit as u8,
                margin_bottom_val: margin_bottom.value_x100,
                margin_start_unit: margin_start.unit as u8,
                margin_start_val: margin_start.value_x100,
                margin_end_unit: margin_end.unit as u8,
                margin_end_val: margin_end.value_x100,
                text_decoration,
                font_family_kind,
                font_family_name_ref: (0, 0),
            },
            font_family_name,
        ));
    }

    let mut br = Reader::new(block_style_bytes);
    let mut out = Vec::with_capacity(block_style_count.min(16_384));
    for _ in 0..block_style_count {
        let block_index = br.read_u32()?;
        let style_index = br.read_u32()? as usize;
        if block_index >= block_count {
            return Err(format!(
                "RBIR v4 typography block_index {block_index} >= block_count {block_count}"
            ));
        }
        let (entry, ff_name) = dict.get(style_index).ok_or_else(|| {
            format!(
                "RBIR v4 typography style_index {style_index} >= dict_len {}",
                dict.len()
            )
        })?;
        out.push(entry.to_record(block_index, ff_name.clone()));
    }
    Ok(out)
}

fn write_group_record(out: &mut Vec<u8>, rec: &GroupRecord) {
    write_u32(out, rec.group_id);
    write_u32(out, rec.parent_group_id);
    out.push(rec.kind as u8);
    out.push(rec.align as u8);
    out.push(rec.border_style as u8);
    out.push(0);
    write_u32(out, rec.start_block);
    write_u32(out, rec.end_block_exclusive);
    let cap = if rec.caption_block_index < 0 {
        ABSENT_INDEX
    } else {
        rec.caption_block_index as u32
    };
    write_u32(out, cap);
    write_css_length(out, rec.width);
    write_css_length(out, rec.max_width);
    write_css_length(out, rec.padding_top);
    write_css_length(out, rec.padding_bottom);
    write_css_length(out, rec.padding_start);
    write_css_length(out, rec.padding_end);
    write_css_length(out, rec.margin_top);
    write_css_length(out, rec.margin_bottom);
    write_u16(out, rec.border_width_px_x100);
    write_u16(out, 0);
    write_u32(out, rec.border_color_argb);
    write_u32(out, rec.background_color_argb);
}

fn decode_groups_section(
    bytes: &[u8],
    count: usize,
    block_count: u32,
) -> Result<Vec<GroupRecord>, String> {
    let mut r = Reader::new(bytes);
    let mut out = Vec::with_capacity(count.min(4_096));
    // group_id -> (start_block, end_block_exclusive, depth)
    let mut group_meta: HashMap<u32, (u32, u32, usize)> = HashMap::with_capacity(count.min(4_096));

    for _ in 0..count {
        let group_id = r.read_u32()?;
        let parent_group_id = r.read_u32()?;
        let kind = LayoutGroupKind::from_u8(r.read_u8()?)
            .ok_or_else(|| "Invalid RBIR v4 group kind".to_string())?;
        let align = TextAlign::from_u8(r.read_u8()?);
        let border_style = BorderStyleKind::from_u8(r.read_u8()?)
            .ok_or_else(|| "Invalid RBIR v4 border style".to_string())?;
        let _pad = r.read_u8()?;
        let start_block = r.read_u32()?;
        let end_block_exclusive = r.read_u32()?;
        let caption_raw = r.read_u32()?;

        if group_id == 0 || group_meta.contains_key(&group_id) {
            return Err(format!("Invalid or duplicate RBIR v4 group_id {group_id}"));
        }
        if start_block >= end_block_exclusive || end_block_exclusive > block_count {
            return Err(format!(
                "Invalid RBIR v4 group range [{start_block}, {end_block_exclusive}) for block_count {block_count}"
            ));
        }
        let caption_block_index = if caption_raw == ABSENT_INDEX {
            -1
        } else {
            if caption_raw < start_block || caption_raw >= end_block_exclusive {
                return Err(format!(
                    "Invalid RBIR v4 caption_block_index {caption_raw} outside group range"
                ));
            }
            caption_raw as i32
        };

        let depth = if parent_group_id != 0 {
            let &(p_start, p_end, p_depth) = group_meta.get(&parent_group_id).ok_or_else(|| {
                format!("RBIR v4 group {group_id} references unknown/later parent {parent_group_id}")
            })?;
            if start_block < p_start || end_block_exclusive > p_end {
                return Err(format!(
                    "RBIR v4 group {group_id} crosses parent {parent_group_id}"
                ));
            }
            let next_depth = p_depth + 1;
            if next_depth > MAX_GROUP_NESTING_DEPTH {
                return Err(format!(
                    "RBIR v4 group nesting depth {next_depth} exceeds MAX_GROUP_NESTING_DEPTH ({MAX_GROUP_NESTING_DEPTH})"
                ));
            }
            next_depth
        } else {
            for &(other_start, other_end, _) in group_meta.values() {
                let overlaps = start_block < other_end && other_start < end_block_exclusive;
                let nested = (start_block >= other_start && end_block_exclusive <= other_end)
                    || (other_start >= start_block && other_end <= end_block_exclusive);
                if overlaps && !nested {
                    return Err(format!(
                        "RBIR v4 group {group_id} crosses an existing group range"
                    ));
                }
            }
            1
        };

        let width = read_css_length(&mut r)?;
        let max_width = read_css_length(&mut r)?;
        let padding_top = read_css_length(&mut r)?;
        let padding_bottom = read_css_length(&mut r)?;
        let padding_start = read_css_length(&mut r)?;
        let padding_end = read_css_length(&mut r)?;
        let margin_top = read_css_length(&mut r)?;
        let margin_bottom = read_css_length(&mut r)?;
        let border_width_px_x100 = r.read_u16()?;
        let _pad2 = r.read_u16()?;
        let border_color_argb = r.read_u32()?;
        let background_color_argb = r.read_u32()?;

        group_meta.insert(group_id, (start_block, end_block_exclusive, depth));
        out.push(GroupRecord {
            group_id,
            parent_group_id,
            kind,
            start_block,
            end_block_exclusive,
            caption_block_index,
            align,
            width,
            max_width,
            padding_top,
            padding_bottom,
            padding_start,
            padding_end,
            margin_top,
            margin_bottom,
            border_width_px_x100,
            border_style,
            border_color_argb,
            background_color_argb,
        });
    }
    Ok(out)
}

fn write_image_size_record(out: &mut Vec<u8>, rec: &ImageSizeRecord) {
    write_u32(out, rec.block_index);
    write_u32(out, rec.containing_group_id);
    write_css_length(out, rec.width);
    write_css_length(out, rec.max_width);
    write_css_length(out, rec.height);
    write_css_length(out, rec.max_height);
    out.push(rec.aspect_policy as u8);
    out.push(u8::from(rec.has_reducible_content_width));
    write_css_length(out, rec.reducible_content_width);
}

fn decode_image_sizes_section(
    bytes: &[u8],
    count: usize,
    block_count: u32,
) -> Result<Vec<ImageSizeRecord>, String> {
    let mut r = Reader::new(bytes);
    let mut out = Vec::with_capacity(count.min(4_096));
    for _ in 0..count {
        let block_index = r.read_u32()?;
        if block_index >= block_count {
            return Err(format!(
                "RBIR v4 image block_index {block_index} >= block_count {block_count}"
            ));
        }
        let containing_group_id = r.read_u32()?;
        let width = read_css_length(&mut r)?;
        let max_width = read_css_length(&mut r)?;
        let height = read_css_length(&mut r)?;
        let max_height = read_css_length(&mut r)?;
        let aspect_policy = ImageAspectPolicy::from_u8(r.read_u8()?)
            .ok_or_else(|| "Invalid RBIR v4 image aspect policy".to_string())?;
        let has_reducible_content_width = r.read_u8()? != 0;
        let reducible_content_width = read_css_length(&mut r)?;
        out.push(ImageSizeRecord {
            block_index,
            containing_group_id,
            width,
            max_width,
            height,
            max_height,
            aspect_policy,
            has_reducible_content_width,
            reducible_content_width,
        });
    }
    Ok(out)
}

fn write_table_header_record(out: &mut Vec<u8>, rec: &TableHeaderRecord) {
    write_u32(out, rec.block_index);
    out.push(u8::from(rec.has_any_header));
    write_u32(out, rec.cells.len() as u32);
    for cell in &rec.cells {
        write_u16(out, cell.row_index);
        write_u16(out, cell.col_index);
        out.push(u8::from(cell.is_header));
        out.push(cell.scope as u8);
    }
}

fn decode_table_headers_section(
    bytes: &[u8],
    count: usize,
    block_count: u32,
) -> Result<Vec<TableHeaderRecord>, String> {
    let mut r = Reader::new(bytes);
    let mut out = Vec::with_capacity(count.min(1_024));
    for _ in 0..count {
        let block_index = r.read_u32()?;
        if block_index >= block_count {
            return Err(format!(
                "RBIR v4 table block_index {block_index} >= block_count {block_count}"
            ));
        }
        let has_any_header = r.read_u8()? != 0;
        let cell_count = r.read_u32()? as usize;
        if cell_count > MAX_TABLE_HEADER_CELLS {
            return Err(format!(
                "RBIR v4 table header cell_count {cell_count} exceeds limit"
            ));
        }
        let mut cells = Vec::with_capacity(cell_count);
        for _ in 0..cell_count {
            let row_index = r.read_u16()?;
            let col_index = r.read_u16()?;
            let is_header = r.read_u8()? != 0;
            let scope = TableHeaderScope::from_u8(r.read_u8()?)
                .ok_or_else(|| "Invalid RBIR v4 table header scope".to_string())?;
            cells.push(TableCellHeaderMeta {
                row_index,
                col_index,
                is_header,
                scope,
            });
        }
        out.push(TableHeaderRecord {
            block_index,
            has_any_header,
            cells,
        });
    }
    Ok(out)
}

// ============================================================================
// Primitive Helpers
// ============================================================================

fn slice_range<T: Clone>(
    src: &[T],
    start: usize,
    count: usize,
    label: &str,
) -> Result<Vec<T>, String> {
    let end = start
        .checked_add(count)
        .ok_or_else(|| format!("RBIR v4 {label} range overflow"))?;
    if end > src.len() {
        return Err(format!(
            "RBIR v4 {label} range [{start}..{end}) out of bounds (len={})",
            src.len()
        ));
    }
    Ok(src[start..end].to_vec())
}

fn read_pool_str(r: &mut Reader<'_>, pool: &[u8]) -> Result<String, String> {
    let offset = r.read_u32()? as usize;
    let length = r.read_u32()? as usize;
    if length == 0 {
        return Ok(String::new());
    }
    if length > MAX_STRING_BYTES {
        return Err(format!("RBIR v4 string length {length} exceeds MAX_STRING_BYTES"));
    }
    let end = offset
        .checked_add(length)
        .ok_or_else(|| "RBIR v4 string pool offset overflow".to_string())?;
    if end > pool.len() {
        return Err(format!(
            "RBIR v4 string slice [{offset}..{end}) exceeds string pool len {}",
            pool.len()
        ));
    }
    std::str::from_utf8(&pool[offset..end])
        .map(|s| s.to_string())
        .map_err(|e| format!("Invalid UTF-8 in RBIR v4 string pool: {e}"))
}

fn write_str_ref(out: &mut Vec<u8>, span: (u32, u32)) {
    write_u32(out, span.0);
    write_u32(out, span.1);
}

fn write_inline_style(out: &mut Vec<u8>, pool: &mut StringPoolBuilder, style: &InlineStyle) {
    write_u16(out, style.flags);
    write_u32(out, style.color_argb);
    write_u16(out, style.scale_x100);
    out.push(style.font_family_kind as u8);
    write_str_ref(out, pool.intern(&style.font_family_name));
}

fn read_inline_style(r: &mut Reader<'_>, pool: &[u8]) -> Result<InlineStyle, String> {
    Ok(InlineStyle {
        flags: r.read_u16()?,
        color_argb: r.read_u32()?,
        scale_x100: r.read_u16()?,
        font_family_kind: FontFamilyKind::from_u8(r.read_u8()?),
        font_family_name: read_pool_str(r, pool)?,
    })
}

fn write_block_style(out: &mut Vec<u8>, style: BlockStyle) {
    out.push(style.align as u8);
    write_i16(out, style.indent_em_x100);
    write_u16(out, style.margin_top_em_x100);
    write_u16(out, style.margin_bottom_em_x100);
    out.push(style.direction as u8);
}

fn read_block_style(r: &mut Reader<'_>) -> Result<BlockStyle, String> {
    Ok(BlockStyle {
        align: TextAlign::from_u8(r.read_u8()?),
        indent_em_x100: r.read_i16()?,
        margin_top_em_x100: r.read_u16()?,
        margin_bottom_em_x100: r.read_u16()?,
        direction: WritingDirection::from_u8(r.read_u8()?),
    })
}

fn write_css_length(out: &mut Vec<u8>, len: CssLength) {
    out.push(len.unit as u8);
    write_i32(out, len.value_x100);
}

fn read_css_length(r: &mut Reader<'_>) -> Result<CssLength, String> {
    let unit_raw = r.read_u8()?;
    let unit = CssLengthUnit::from_u8(unit_raw)
        .ok_or_else(|| format!("Invalid RBIR v4 CssLengthUnit: {unit_raw}"))?;
    let val = r.read_i32()?;
    Ok(CssLength::new(unit, val))
}

#[inline]
fn write_u16(out: &mut Vec<u8>, v: u16) {
    out.extend_from_slice(&v.to_le_bytes());
}

#[inline]
fn write_i16(out: &mut Vec<u8>, v: i16) {
    out.extend_from_slice(&v.to_le_bytes());
}

#[inline]
fn write_u32(out: &mut Vec<u8>, v: u32) {
    out.extend_from_slice(&v.to_le_bytes());
}

#[inline]
fn write_i32(out: &mut Vec<u8>, v: i32) {
    out.extend_from_slice(&v.to_le_bytes());
}

#[inline]
fn write_u64(out: &mut Vec<u8>, v: u64) {
    out.extend_from_slice(&v.to_le_bytes());
}

struct Reader<'a> {
    bytes: &'a [u8],
    pos: usize,
}

impl<'a> Reader<'a> {
    fn new(bytes: &'a [u8]) -> Self {
        Self { bytes, pos: 0 }
    }

    fn read_bytes(&mut self, len: usize) -> Result<&'a [u8], String> {
        let end = self
            .pos
            .checked_add(len)
            .ok_or_else(|| "RBIR integer overflow".to_string())?;
        if end > self.bytes.len() {
            return Err("Unexpected EOF decoding RBIR v4 payload".to_string());
        }
        let slice = &self.bytes[self.pos..end];
        self.pos = end;
        Ok(slice)
    }

    fn read_u8(&mut self) -> Result<u8, String> {
        Ok(self.read_bytes(1)?[0])
    }

    fn read_u16(&mut self) -> Result<u16, String> {
        let s = self.read_bytes(2)?;
        Ok(u16::from_le_bytes([s[0], s[1]]))
    }

    fn read_i16(&mut self) -> Result<i16, String> {
        let s = self.read_bytes(2)?;
        Ok(i16::from_le_bytes([s[0], s[1]]))
    }

    fn read_u32(&mut self) -> Result<u32, String> {
        let s = self.read_bytes(4)?;
        Ok(u32::from_le_bytes([s[0], s[1], s[2], s[3]]))
    }

    fn read_i32(&mut self) -> Result<i32, String> {
        let s = self.read_bytes(4)?;
        Ok(i32::from_le_bytes([s[0], s[1], s[2], s[3]]))
    }

    fn read_u64(&mut self) -> Result<u64, String> {
        let s = self.read_bytes(8)?;
        Ok(u64::from_le_bytes([
            s[0], s[1], s[2], s[3], s[4], s[5], s[6], s[7],
        ]))
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::typography_flags;

    #[test]
    fn manifest_v4_round_trip() {
        let manifest = BookManifest {
            format: BookFormatKind::Epub,
            title: "Three Body".to_string(),
            author: "Liu Cixin".to_string(),
            language: "zh-CN".to_string(),
            cover_resource: "images/cover.jpg".to_string(),
            fallback_reason: FallbackReason::None,
            fallback_detail: String::new(),
            chapters: vec![ChapterRef {
                index: 0,
                href: "text/ch01.xhtml".to_string(),
                title: "Chapter 1".to_string(),
                estimated_chars: 12000,
            }],
            toc: vec![TocNode {
                title: "Chapter 1".to_string(),
                href: "text/ch01.xhtml".to_string(),
                chapter_index: 0,
                anchor_id: "c1".to_string(),
                level: 0,
            }],
            writing_direction: WritingDirection::VerticalRl,
        };
        let encoded = encode_manifest(&manifest);
        assert_eq!(&encoded[0..4], b"RBIR");
        assert_eq!(u16::from_le_bytes([encoded[4], encoded[5]]), 4);
        assert_eq!(encoded[6], KIND_MANIFEST);
        let decoded = decode_manifest(&encoded).expect("decode v4 manifest");
        assert_eq!(manifest, decoded);
    }

    #[test]
    fn chapter_v4_round_trip_with_layout_and_style_dictionary() {
        let chapter = ChapterIr {
            chapter_index: 2,
            href: "text/ch03.xhtml".to_string(),
            title: "Chapter 3".to_string(),
            fallback_reason: FallbackReason::None,
            fallback_detail: String::new(),
            blocks: vec![
                Block::Heading {
                    level: 1,
                    id: "h1".to_string(),
                    style: BlockStyle {
                        align: TextAlign::Center,
                        direction: WritingDirection::Rtl,
                        ..Default::default()
                    },
                    inlines: vec![Inline::Text {
                        text: "Title".to_string(),
                        style: InlineStyle::default().with_flag(InlineStyle::BOLD),
                    }],
                },
                Block::Paragraph {
                    id: "p1".to_string(),
                    style: BlockStyle::default(),
                    inlines: vec![
                        Inline::plain("Hello "),
                        Inline::Link {
                            text: "world".to_string(),
                            href: "https://example.com".to_string(),
                            style: InlineStyle::default().with_flag(InlineStyle::ITALIC),
                        },
                        Inline::InternalLink {
                            text: "[1]".to_string(),
                            chapter_index: 2,
                            anchor_id: "fn1".to_string(),
                            is_footnote: true,
                            style: InlineStyle::default().with_flag(InlineStyle::SUP),
                        },
                        Inline::Ruby {
                            base: "漢".to_string(),
                            annotation: "かん".to_string(),
                        },
                        Inline::Math {
                            source: "x^2".to_string(),
                            format: MathFormat::Latex,
                        },
                    ],
                },
                Block::Image {
                    id: "img1".to_string(),
                    resource_path: "images/fig1.png".to_string(),
                    alt: "Diagram".to_string(),
                    caption: "Figure 1".to_string(),
                    width_px: 800,
                    height_px: 600,
                },
                Block::Table {
                    id: "tbl1".to_string(),
                    rows: vec![
                        TableRow {
                            is_header: true,
                            cells: vec![
                                TableCell {
                                    inlines: vec![Inline::Text {
                                        text: "A".to_string(),
                                        style: InlineStyle::default().with_flag(InlineStyle::BOLD),
                                    }],
                                    col_span: 2,
                                    row_span: 1,
                                    align: TextAlign::Center,
                                },
                                TableCell::plain("B"),
                            ],
                        },
                        TableRow::plain(vec!["1".to_string(), "2".to_string()], false),
                    ],
                },
                Block::Footnote {
                    id: "fn1".to_string(),
                    label: "1".to_string(),
                    inlines: vec![Inline::plain("Footnote body.")],
                },
                Block::Svg {
                    id: "svg1".to_string(),
                    svg_xml: "<svg viewBox=\"0 0 10 10\"><circle cx=\"5\" cy=\"5\" r=\"4\"/></svg>".to_string(),
                    width_px: 100,
                    height_px: 100,
                    alt: "Circle".to_string(),
                },
                Block::Math {
                    id: "m1".to_string(),
                    source: "<math><mfrac><mi>a</mi><mi>b</mi></mfrac></math>".to_string(),
                    format: MathFormat::MathMl,
                    display: true,
                },
                Block::ThematicBreak,
            ],
        };

        let shared_typo = TypographyRecord {
            block_index: 0,
            present_flags: typography_flags::FONT_WEIGHT
                | typography_flags::TEXT_ALIGN
                | typography_flags::FONT_FAMILY,
            font_weight: 700,
            text_align: TextAlign::Center,
            font_family_kind: FontFamilyKind::Serif,
            font_family_name: "Georgia".to_string(),
            ..TypographyRecord::default()
        };
        let ext = ChapterLayoutExt {
            chapter_index: 2,
            block_count: chapter.blocks.len() as u32,
            baseline_fingerprint: compute_chapter_baseline_fingerprint(&chapter),
            emitted_features: layout_features::ALL,
            unsupported_layout_flags: 0,
            typography: vec![
                shared_typo.clone(),
                TypographyRecord {
                    block_index: 1,
                    ..shared_typo
                },
            ],
            groups: vec![GroupRecord {
                group_id: 1,
                parent_group_id: 0,
                kind: LayoutGroupKind::Figure,
                start_block: 2,
                end_block_exclusive: 3,
                caption_block_index: -1,
                align: TextAlign::Center,
                width: CssLength::new(CssLengthUnit::Percent, 8000),
                ..GroupRecord::default()
            }],
            image_sizes: vec![ImageSizeRecord {
                block_index: 2,
                containing_group_id: 1,
                width: CssLength::new(CssLengthUnit::Percent, 5000),
                aspect_policy: ImageAspectPolicy::PreserveWidth,
                has_reducible_content_width: true,
                reducible_content_width: CssLength::new(CssLengthUnit::Percent, 4000),
                ..ImageSizeRecord::default()
            }],
            table_headers: vec![TableHeaderRecord {
                block_index: 3,
                has_any_header: true,
                cells: vec![TableCellHeaderMeta {
                    row_index: 0,
                    col_index: 0,
                    is_header: true,
                    scope: TableHeaderScope::Col,
                }],
            }],
        };

        let encoded = encode_chapter_with_layout(&chapter, Some(&ext));
        // Verify style dictionary deduplicated the 2 identical typography records into 1 entry
        let (_, dir) = parse_and_validate_directory(&encoded, KIND_CHAPTER).unwrap();
        let dict_sec = find_section(&dir, SECTION_STYLE_DICTIONARY).unwrap();
        let blk_sec = find_section(&dir, SECTION_BLOCK_STYLES).unwrap();
        assert_eq!(dict_sec.record_count, 1);
        assert_eq!(blk_sec.record_count, 2);

        let (dec_ch, dec_ext) =
            decode_chapter_with_layout(&encoded, layout_features::ALL).expect("decode v4 chapter");
        assert_eq!(chapter, dec_ch);
        assert_eq!(Some(ext), dec_ext);

        // Baseline-only decode skips all presentation sections
        let (base_ch, base_ext) =
            decode_chapter_with_layout(&encoded, layout_features::NONE).expect("decode baseline");
        assert_eq!(chapter, base_ch);
        assert_eq!(None, base_ext);
    }
}
