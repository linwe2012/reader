use std::collections::HashMap;
use std::path::Path;
use std::sync::OnceLock;

use encoding_rs::WINDOWS_1252;
use crate::{
    BookFormatKind, BookManifest, ChapterIr, ChapterLayoutExt, ChapterRef, EmbeddedFontFace,
    FallbackReason, RendererCapabilities, TocNode, WritingDirection,
};

use super::css::{parse_stylesheet, CssStyleRule, MAX_RULES_PER_CHAPTER};
use super::html::{
    parse_html_to_chapter_with_caps, parse_html_to_chapter_with_layout, HtmlLayoutContext,
    HtmlLinkContext,
};
use super::txt::decode_bytes_to_utf8;
pub use super::build_semantic_outline_from_chapters;
use super::{
    html_has_heading_tag, should_replace_toc_with_semantic, toc_needs_semantic_scan,
    MAX_OUTLINE_SCAN_BYTES, MAX_OUTLINE_SCAN_CHAPTERS,
};

/// Maximum raw file size mapped/read from a single MOBI/AZW3 file (512 MiB).
pub const MAX_MOBI_FILE_BYTES: u64 = 512 * 1024 * 1024;
/// Maximum total decompressed text/flow bytes accepted from a single MOBI/AZW3 file.
pub const MAX_MOBI_DECOMPRESSED_BYTES: usize = 64 * 1024 * 1024;
/// Maximum number of EXTH metadata records parsed from a MOBI/KF8 header.
const MAX_EXTH_RECORDS: usize = 4_096;
/// Maximum number of dictionary phrases loaded from CDIC records.
const MAX_CDIC_PHRASES: usize = 1_048_576;
/// Maximum recursion depth for HUFF/CDIC phrase expansion.
const MAX_HUFF_RECURSION_DEPTH: u8 = 32;

pub struct MobiBook {
    pub manifest: BookManifest,
    raw_chapters: Vec<String>,
    parsed_chapters: Vec<OnceLock<ChapterIr>>,
    chapter_titles: Vec<String>,
    filepos_chapters: Vec<(usize, i32)>,
    css_rules: Vec<CssStyleRule>,
    images: HashMap<String, Vec<u8>>,
    font_faces: Vec<EmbeddedFontFace>,
    caps: RendererCapabilities,
}

impl MobiBook {
    pub fn open(path: &Path, format_hint: BookFormatKind) -> Result<Self, String> {
        Self::open_with_caps(path, format_hint, RendererCapabilities::default())
    }

    pub fn open_with_caps(
        path: &Path,
        format_hint: BookFormatKind,
        caps: RendererCapabilities,
    ) -> Result<Self, String> {
        let data = crate::FileBytes::open_with_cap(path, Some(MAX_MOBI_FILE_BYTES))
            .map_err(|e| format!("Failed to read MOBI/AZW3: {e}"))?;
        let fallback_title = path
            .file_stem()
            .and_then(|s| s.to_str())
            .unwrap_or("Untitled")
            .to_string();
        Self::from_bytes_with_caps(&data, &fallback_title, format_hint, caps)
    }

    pub fn from_bytes(
        data: &[u8],
        fallback_title: &str,
        format_hint: BookFormatKind,
    ) -> Result<Self, String> {
        Self::from_bytes_with_caps(
            data,
            fallback_title,
            format_hint,
            RendererCapabilities::default(),
        )
    }

    pub fn from_bytes_with_caps(
        data: &[u8],
        fallback_title: &str,
        format_hint: BookFormatKind,
        caps: RendererCapabilities,
    ) -> Result<Self, String> {
        if data.len() < 78 {
            return Err("File too small to be a PalmDB MOBI/AZW3 book".to_string());
        }
        let num_records = read_u16_be(data, 76) as usize;
        let table_end = match num_records
            .checked_mul(8)
            .and_then(|n| 78usize.checked_add(n))
        {
            Some(end) if num_records > 0 && end <= data.len() => end,
            _ => return Err("Invalid PalmDB record table".to_string()),
        };

        let mut offsets = Vec::with_capacity(num_records);
        let mut prev_off = table_end;
        for i in 0..num_records {
            let off = read_u32_be(data, 78 + i * 8) as usize;
            if off < prev_off || off > data.len() {
                return Err(format!(
                    "Corrupt or non-monotonic PalmDB record offset at index {i}"
                ));
            }
            offsets.push(off);
            prev_off = off;
        }

        let record_slice = |idx: usize| -> Result<&[u8], String> {
            let start = *offsets
                .get(idx)
                .ok_or_else(|| format!("Record index {idx} out of bounds"))?;
            let end = offsets.get(idx + 1).copied().unwrap_or(data.len());
            if start > end || end > data.len() {
                return Err(format!("Corrupt PalmDB record {idx} range"));
            }
            Ok(&data[start..end])
        };

        let header0 = record_slice(0)?;
        if header0.len() < 16 {
            return Err("PalmDOC header truncated".to_string());
        }

        let mut header_record_idx = 0usize;
        let mut active_header = header0;

        // Parse EXTH in record 0 first to see if this is a dual MOBI/KF8 combo file (EXTH 121)
        let exth0 = parse_exth(header0);
        if let Some(kf8_boundary) = exth0.kf8_boundary {
            let boundary_idx = kf8_boundary as usize;
            if boundary_idx > 0 && boundary_idx < num_records {
                if let Ok(kf8_rec) = record_slice(boundary_idx) {
                    if kf8_rec.len() >= 24 && &kf8_rec[16..20] == b"MOBI" {
                        header_record_idx = boundary_idx;
                        active_header = kf8_rec;
                    }
                }
            }
        }

        let compression = read_u16_be(active_header, 0);
        let text_record_count = read_u16_be(active_header, 8) as usize;
        let encryption = read_u16_be(active_header, 12);

        let mut mobi_version = 0u32;
        if active_header.len() >= 40 && &active_header[16..20] == b"MOBI" {
            mobi_version = read_u32_be(active_header, 36);
        }

        let is_kf8 = mobi_version >= 8 || header_record_idx > 0;
        let format = if format_hint == BookFormatKind::Azw3 || is_kf8 {
            BookFormatKind::Azw3
        } else {
            BookFormatKind::Mobi
        };

        if encryption != 0 {
            return Ok(Self::fallback_book(
                format,
                fallback_title,
                FallbackReason::DrmEncrypted,
                "Kindle/MOBI file is DRM-encrypted",
            ));
        }

        let mut encoding_id = 65001u32; // UTF-8 default
        let mut title = String::new();
        let mut author = String::new();
        let mut language = String::new();
        let mut first_image_index = 0xFFFF_FFFFu32;
        let mut huff_record_offset = 0xFFFF_FFFFu32;
        let mut huff_record_count = 0u32;
        let mut extra_data_flags = 0u32;
        let mut fdst_index = 0xFFFF_FFFFu32;
        let mut ncx_index = 0xFFFF_FFFFu32;
        let mut frag_index = 0xFFFF_FFFFu32;
        let mut skel_index = 0xFFFF_FFFFu32;

        if active_header.len() >= 132 && &active_header[16..20] == b"MOBI" {
            encoding_id = read_u32_be(active_header, 28);
            let full_name_offset = read_u32_be(active_header, 84) as usize;
            let full_name_len = read_u32_be(active_header, 88) as usize;
            if full_name_len > 0 {
                if let Some(full_name_end) = full_name_offset.checked_add(full_name_len) {
                    if full_name_end <= active_header.len() {
                        title = decode_mobi_text(
                            &active_header[full_name_offset..full_name_end],
                            encoding_id,
                        );
                    }
                }
            }
            first_image_index = read_u32_be(active_header, 108);
            huff_record_offset = read_u32_be(active_header, 112);
            huff_record_count = read_u32_be(active_header, 116);
            if is_kf8 && active_header.len() >= 196 {
                fdst_index = read_u32_be(active_header, 192);
            }
            if active_header.len() >= 244 {
                extra_data_flags = read_u32_be(active_header, 240);
            }
            if active_header.len() >= 248 {
                ncx_index = read_u32_be(active_header, 244);
            }
            if is_kf8 && active_header.len() >= 256 {
                frag_index = read_u32_be(active_header, 248);
                skel_index = read_u32_be(active_header, 252);
            }
        }

        let exth = parse_exth(active_header);
        if !exth.title.is_empty() {
            title = exth.title;
        } else if !exth0.title.is_empty() && title.is_empty() {
            title = exth0.title;
        }
        if !exth.author.is_empty() {
            author = exth.author;
        } else if !exth0.author.is_empty() {
            author = exth0.author;
        }
        if !exth.language.is_empty() {
            language = exth.language;
        } else if !exth0.language.is_empty() {
            language = exth0.language;
        }
        let writing_direction = exth
            .writing_direction
            .or(exth0.writing_direction)
            .unwrap_or(WritingDirection::Inherit);
        if title.is_empty() {
            title = fallback_title.to_string();
        }

        let huff_decoder = if compression == 17480 {
            if huff_record_offset == 0xFFFF_FFFF || huff_record_count < 2 {
                return Ok(Self::fallback_book(
                    format,
                    &title,
                    FallbackReason::ParseError,
                    "MOBI HUFF/CDIC header is missing dictionary records",
                ));
            }
            let start = resolve_mobi_record_idx(header_record_idx, huff_record_offset, b"HUFF", &record_slice)
                .unwrap_or(huff_record_offset as usize);
            let count = huff_record_count as usize;
            let huff_end = match start.checked_add(count) {
                Some(end) if end <= num_records => end,
                _ => {
                    return Ok(Self::fallback_book(
                        format,
                        &title,
                        FallbackReason::ParseError,
                        "MOBI HUFF/CDIC record range exceeds archive bounds",
                    ));
                }
            };
            let _ = huff_end;
            let huff_rec = record_slice(start)?;
            let mut cdic_recs = Vec::with_capacity(count - 1);
            for i in 1..count {
                cdic_recs.push(record_slice(start + i)?);
            }
            match HuffCdicDecoder::new(huff_rec, &cdic_recs) {
                Ok(dec) => Some(dec),
                Err(e) => {
                    return Ok(Self::fallback_book(
                        format,
                        &title,
                        FallbackReason::ParseError,
                        &format!("HUFF/CDIC decode init failed: {e}"),
                    ));
                }
            }
        } else if compression == 1 || compression == 2 {
            None
        } else {
            return Ok(Self::fallback_book(
                format,
                &title,
                FallbackReason::UnsupportedLayout,
                &format!("Unsupported PalmDOC compression type {compression}"),
            ));
        };

        // Decompress text records (bounded to prevent decompression bombs / forged counts)
        let first_text_rec = header_record_idx.saturating_add(1);
        let last_text_rec = first_text_rec
            .saturating_add(text_record_count)
            .min(num_records);
        let expected_recs = last_text_rec.saturating_sub(first_text_rec);
        let mut raw_html_bytes: Vec<u8> = Vec::with_capacity(
            expected_recs
                .saturating_mul(4096)
                .min(1024 * 1024),
        );
        for idx in first_text_rec..last_text_rec {
            let rec = record_slice(idx)?;
            let trimmed = strip_trailing_entries(rec, extra_data_flags);
            if compression == 1 {
                if raw_html_bytes.len().saturating_add(trimmed.len()) > MAX_MOBI_DECOMPRESSED_BYTES
                {
                    return Ok(Self::fallback_book(
                        format,
                        &title,
                        FallbackReason::ParseError,
                        "MOBI/AZW3 text exceeds maximum decompressed size limit",
                    ));
                }
                raw_html_bytes.extend_from_slice(trimmed);
            } else if compression == 2 {
                if !palmdoc_decompress_bounded(
                    trimmed,
                    &mut raw_html_bytes,
                    MAX_MOBI_DECOMPRESSED_BYTES,
                ) {
                    return Ok(Self::fallback_book(
                        format,
                        &title,
                        FallbackReason::ParseError,
                        "MOBI/AZW3 PalmDOC decompression exceeded safety limit",
                    ));
                }
            } else if let Some(ref dec) = huff_decoder {
                if !dec.decompress_bounded(trimmed, &mut raw_html_bytes, MAX_MOBI_DECOMPRESSED_BYTES)
                {
                    return Ok(Self::fallback_book(
                        format,
                        &title,
                        FallbackReason::ParseError,
                        "MOBI/AZW3 HUFF/CDIC decompression exceeded safety limit",
                    ));
                }
            }
        }

        // For KF8, parse ALL FDST flows: Flow 0 is HTML, Flows 1..N are CSS/SVG/font resources
        let fdst_ranges = if is_kf8 && fdst_index != 0xFFFF_FFFF {
            resolve_mobi_record_idx(header_record_idx, fdst_index, b"FDST", &record_slice)
                .and_then(|idx| record_slice(idx).ok())
                .map(|rec| parse_fdst_flow_ranges(rec, raw_html_bytes.len()))
                .unwrap_or_default()
        } else {
            Vec::new()
        };

        let flow0_bytes: &[u8] = if let Some(&(start, end)) = fdst_ranges.first() {
            &raw_html_bytes[start..end]
        } else {
            &raw_html_bytes
        };

        // Extract embedded image records
        let mut images = HashMap::new();
        let mut cover_resource = String::new();
        if first_image_index != 0xFFFF_FFFF {
            let img_start = (first_image_index as usize).min(num_records);
            let mut img_num = 1u32;
            for rec_idx in img_start..num_records {
                if let Ok(rec) = record_slice(rec_idx) {
                    if is_image_magic(rec) {
                        let key = format!("mobi-img:{img_num}");
                        if cover_resource.is_empty() {
                            if let Some(cov_off) = exth.cover_offset.or(exth0.cover_offset) {
                                if cov_off + 1 == img_num {
                                    cover_resource = key.clone();
                                }
                            }
                        }
                        images.insert(key, rec.to_vec());
                        img_num += 1;
                    }
                }
            }
        }

        // Extract secondary KF8 FDST flows (1..N): CSS stylesheets, SVG flows, and font flows
        let mut css_rules: Vec<CssStyleRule> = Vec::new();
        let mut css_order = 0u32;
        let mut raw_font_faces: Vec<super::css::CssFontFace> = Vec::new();
        if fdst_ranges.len() > 1 {
            for (flow_idx, &(start, end)) in fdst_ranges.iter().enumerate().skip(1) {
                let flow_bytes = &raw_html_bytes[start..end];
                if flow_bytes.is_empty() {
                    continue;
                }
                let flow_key_upper = format!("kindle:flow:{flow_idx:04X}");
                let flow_key_lower = format!("kindle:flow:{flow_idx:04x}");
                if is_font_magic(flow_bytes) || is_svg_flow(flow_bytes) {
                    let owned = flow_bytes.to_vec();
                    images.insert(flow_key_lower, owned.clone());
                    images.insert(flow_key_upper, owned);
                } else {
                    let flow_text = decode_mobi_text(flow_bytes, encoding_id);
                    if looks_like_css_flow(&flow_text) {
                        let sheet = parse_stylesheet(&flow_text, &mut css_order);
                        raw_font_faces.extend(sheet.font_faces);
                        if css_rules.len() < MAX_RULES_PER_CHAPTER {
                            let remaining = MAX_RULES_PER_CHAPTER - css_rules.len();
                            css_rules.extend(sheet.rules.into_iter().take(remaining));
                        }
                    }
                }
            }
        }

        // Resolve @font-face declarations referencing KF8 flow keys (`kindle:flow:...`)
        let mut font_faces = Vec::new();
        for ff in raw_font_faces {
            if font_faces.len() >= 64 {
                break;
            }
            let src = ff.src_href.trim();
            let key = src
                .split('?')
                .next()
                .unwrap_or(src)
                .trim()
                .to_ascii_lowercase();
            let resolved = if images.contains_key(&key) {
                Some(key)
            } else if let Some(norm) = super::html::normalize_kindle_embed_uri(src) {
                images.contains_key(&norm).then_some(norm)
            } else {
                None
            };
            if let Some(resource_path) = resolved {
                font_faces.push(EmbeddedFontFace {
                    family: ff.family,
                    resource_path,
                    weight: ff.weight,
                    italic: ff.italic,
                });
            }
        }

        // Build chapter segments: try KF8 SKEL/FRAG first, else fall back to <mbp:pagebreak>
        let raw_segments: Vec<(usize, String)> = if is_kf8
            && skel_index != 0xFFFF_FFFF
            && frag_index != 0xFFFF_FFFF
        {
            let kf8_segs = reconstruct_kf8_chapters(
                flow0_bytes,
                encoding_id,
                header_record_idx,
                skel_index,
                frag_index,
                &record_slice,
                num_records,
            );
            if !kf8_segs.is_empty() {
                kf8_segs
            } else {
                let html_str = decode_mobi_text(flow0_bytes, encoding_id);
                split_mobi_chapters_with_offsets(&html_str)
            }
        } else {
            let html_str = decode_mobi_text(flow0_bytes, encoding_id);
            split_mobi_chapters_with_offsets(&html_str)
        };

        // Lightweight HTML prescan: defer full DOM/IR parsing per chapter to OnceLock on demand.
        let mut raw_chapters = Vec::with_capacity(raw_segments.len());
        let mut parsed_chapters = Vec::with_capacity(raw_segments.len());
        let mut chapter_titles = Vec::with_capacity(raw_segments.len());
        let mut chapter_refs = Vec::with_capacity(raw_segments.len());
        let mut final_filepos_chapters: Vec<(usize, i32)> = Vec::with_capacity(raw_segments.len());
        let mut fallback_toc = Vec::new();
        let mut overall_fallback = FallbackReason::None;
        let mut overall_fallback_detail = String::new();

        for (idx, (byte_off, seg)) in raw_segments.into_iter().enumerate() {
            if overall_fallback == FallbackReason::None {
                let seg_lower = seg.to_ascii_lowercase();
                if !caps.supports_math && seg_lower.contains("<math") {
                    overall_fallback = FallbackReason::MathMl;
                    overall_fallback_detail = "Chapter contains MathML equations".to_string();
                } else if seg_lower.contains("<script")
                    && !seg_lower.contains("type=\"application/")
                    && !seg_lower.contains("type='application/")
                {
                    overall_fallback = FallbackReason::ScriptRequired;
                    overall_fallback_detail = "Chapter contains executable script tags".to_string();
                }
            }
            if !has_mobi_visible_content(&seg) {
                continue;
            }
            let real_idx = raw_chapters.len() as u32;
            let href = format!("mobi:ch{real_idx}");
            let ch_title = extract_mobi_chapter_title_fast(&seg).unwrap_or_else(|| {
                if idx == 0 {
                    title.clone()
                } else {
                    format!("Section {}", real_idx + 1)
                }
            });
            let est = estimate_mobi_html_chars(&seg);
            final_filepos_chapters.push((byte_off, real_idx as i32));
            chapter_refs.push(ChapterRef {
                index: real_idx,
                href: href.clone(),
                title: ch_title.clone(),
                estimated_chars: est,
            });
            fallback_toc.push(TocNode {
                title: ch_title.clone(),
                href,
                chapter_index: real_idx as i32,
                anchor_id: String::new(),
                level: 0,
            });
            raw_chapters.push(seg);
            parsed_chapters.push(OnceLock::new());
            chapter_titles.push(ch_title);
        }

        if raw_chapters.is_empty() {
            return Ok(Self::fallback_book(
                format,
                &title,
                FallbackReason::ParseError,
                "No readable text blocks extracted from MOBI/AZW3",
            ));
        }

        // Parse native MOBI/KF8 INDX/CNCX hierarchical TOC if available
        let mut toc = if ncx_index != 0xFFFF_FFFF {
            let parsed_ncx = parse_mobi_ncx_toc(
                header_record_idx,
                ncx_index,
                encoding_id,
                &final_filepos_chapters,
                &record_slice,
                num_records,
            );
            if !parsed_ncx.is_empty() {
                parsed_ncx
            } else {
                fallback_toc
            }
        } else {
            fallback_toc
        };

        // Semantic outline fallback when TOC is missing, single-entry, or flat
        // despite explicit h1–h3 heading hierarchy inside chapters.
        if toc_needs_semantic_scan(&toc, raw_chapters.len()) {
            let mut outline_chapters: Vec<ChapterIr> = Vec::with_capacity(raw_chapters.len());
            let mut scanned_bytes = 0usize;
            for (i, seg) in raw_chapters.iter().enumerate().take(MAX_OUTLINE_SCAN_CHAPTERS) {
                if scanned_bytes >= MAX_OUTLINE_SCAN_BYTES {
                    break;
                }
                scanned_bytes = scanned_bytes.saturating_add(seg.len());
                let ch_ref = &chapter_refs[i];
                if html_has_heading_tag(seg) {
                    outline_chapters.push(parse_html_to_chapter_with_caps(
                        seg,
                        ch_ref.index,
                        &ch_ref.href,
                        &ch_ref.title,
                        caps,
                    ));
                } else {
                    outline_chapters.push(ChapterIr {
                        chapter_index: ch_ref.index,
                        href: ch_ref.href.clone(),
                        title: ch_ref.title.clone(),
                        fallback_reason: FallbackReason::None,
                        fallback_detail: String::new(),
                        blocks: Vec::new(),
                    });
                }
            }
            let semantic = build_semantic_outline_from_chapters(&outline_chapters);
            if should_replace_toc_with_semantic(&toc, raw_chapters.len(), &semantic) {
                toc = semantic;
            }
        }

        let manifest = BookManifest {
            format,
            title,
            author,
            language,
            cover_resource,
            fallback_reason: overall_fallback,
            fallback_detail: overall_fallback_detail,
            chapters: chapter_refs,
            toc,
            writing_direction,
        };

        Ok(Self {
            manifest,
            raw_chapters,
            parsed_chapters,
            chapter_titles,
            filepos_chapters: final_filepos_chapters,
            css_rules,
            images,
            font_faces,
            caps,
        })
    }

    fn fallback_book(
        format: BookFormatKind,
        title: &str,
        reason: FallbackReason,
        detail: &str,
    ) -> Self {
        Self {
            manifest: BookManifest {
                format,
                title: title.to_string(),
                author: String::new(),
                language: String::new(),
                cover_resource: String::new(),
                fallback_reason: reason,
                fallback_detail: detail.to_string(),
                chapters: Vec::new(),
                toc: Vec::new(),
                writing_direction: WritingDirection::Inherit,
            },
            raw_chapters: Vec::new(),
            parsed_chapters: Vec::new(),
            chapter_titles: Vec::new(),
            filepos_chapters: Vec::new(),
            css_rules: Vec::new(),
            images: HashMap::new(),
            font_faces: Vec::new(),
            caps: RendererCapabilities::default(),
        }
    }

    fn parse_chapter_inner(&self, chapter_index: u32, feature_mask: u32) -> Result<(ChapterIr, Option<ChapterLayoutExt>), String> {
        let seg = self
            .raw_chapters
            .get(chapter_index as usize)
            .ok_or_else(|| format!("MOBI chapter {chapter_index} out of bounds"))?;
        let href = format!("mobi:ch{chapter_index}");
        let fallback_title = self
            .chapter_titles
            .get(chapter_index as usize)
            .map(String::as_str)
            .unwrap_or("");
        let layout_ctx = HtmlLayoutContext {
            link_ctx: HtmlLinkContext {
                href_to_chapter: None,
                filepos_chapters: Some(&self.filepos_chapters),
            },
            linked_stylesheets: &self.css_rules,
            saw_remote_stylesheet: false,
            feature_mask,
        };
        let (mut ch, ext) = parse_html_to_chapter_with_layout(
            seg,
            chapter_index,
            &href,
            fallback_title,
            self.caps,
            &layout_ctx,
        );
        if ch.title.is_empty() && !fallback_title.is_empty() {
            ch.title = fallback_title.to_string();
        }
        Ok((ch, ext))
    }

    pub fn load_chapter(&self, chapter_index: u32) -> Result<ChapterIr, String> {
        self.chapter_ref(chapter_index)
            .cloned()
            .ok_or_else(|| format!("MOBI chapter {chapter_index} out of bounds"))
    }

    pub fn load_chapter_with_layout(
        &self,
        chapter_index: u32,
        feature_mask: u32,
    ) -> Result<(ChapterIr, Option<ChapterLayoutExt>), String> {
        if feature_mask == 0 {
            return Ok((self.load_chapter(chapter_index)?, None));
        }
        self.parse_chapter_inner(chapter_index, feature_mask)
    }

    /// Lazily parses (once) and borrows a chapter IR without cloning (used by search indexing fast path).
    pub fn chapter_ref(&self, chapter_index: u32) -> Option<&ChapterIr> {
        let cell = self.parsed_chapters.get(chapter_index as usize)?;
        Some(cell.get_or_init(|| {
            self.parse_chapter_inner(chapter_index, 0)
                .map(|(ch, _)| ch)
                .unwrap_or_else(|_| ChapterIr {
                    chapter_index,
                    href: format!("mobi:ch{chapter_index}"),
                    title: String::new(),
                    fallback_reason: FallbackReason::ParseError,
                    fallback_detail: "MOBI chapter parse failed".to_string(),
                    blocks: Vec::new(),
                })
        }))
    }

    pub fn list_font_faces(&self) -> Vec<EmbeddedFontFace> {
        self.font_faces.clone()
    }

    /// Borrows an embedded image/SVG/font resource without cloning (used by JNI byte array copy).
    pub fn load_resource_ref(&self, resource_path: &str) -> Option<&[u8]> {
        if let Some(bytes) = self.images.get(resource_path) {
            return Some(bytes.as_slice());
        }
        let lower = resource_path.split('?').next().unwrap_or(resource_path).trim().to_ascii_lowercase();
        if let Some(bytes) = self.images.get(&lower) {
            return Some(bytes.as_slice());
        }
        let normalized = super::html::normalize_kindle_embed_uri(resource_path)?;
        self.images.get(&normalized).map(Vec::as_slice)
    }

    pub fn load_resource(&self, resource_path: &str) -> Result<Vec<u8>, String> {
        self.load_resource_ref(resource_path)
            .map(|bytes| bytes.to_vec())
            .ok_or_else(|| format!("MOBI resource not found: {resource_path}"))
    }
}

/// Resolves a MOBI/KF8 record index that may be relative to `header_record_idx` or absolute.
fn resolve_mobi_record_idx<'a>(
    header_record_idx: usize,
    raw_idx: u32,
    expected_magic: &[u8; 4],
    record_slice: &dyn Fn(usize) -> Result<&'a [u8], String>,
) -> Option<usize> {
    if raw_idx == 0xFFFF_FFFF {
        return None;
    }
    let rel = header_record_idx.saturating_add(raw_idx as usize);
    if let Ok(rec) = record_slice(rel) {
        if rec.len() >= 4 && &rec[0..4] == expected_magic {
            return Some(rel);
        }
    }
    let abs = raw_idx as usize;
    if abs != rel {
        if let Ok(rec) = record_slice(abs) {
            if rec.len() >= 4 && &rec[0..4] == expected_magic {
                return Some(abs);
            }
        }
    }
    None
}

/// Parses a KF8 FDST record and returns all flow `(start, end)` byte ranges.
fn parse_fdst_flow_ranges(rec: &[u8], max_len: usize) -> Vec<(usize, usize)> {
    if rec.len() < 12 || &rec[0..4] != b"FDST" {
        return Vec::new();
    }
    let entries_offset = read_u32_be(rec, 4) as usize;
    let num_flows = (read_u32_be(rec, 8) as usize).min(1024);
    let mut out = Vec::with_capacity(num_flows);
    for i in 0..num_flows {
        let off = match i.checked_mul(8).and_then(|d| entries_offset.checked_add(d)) {
            Some(o) => o,
            None => break,
        };
        let end_off = match off.checked_add(8) {
            Some(e) if e <= rec.len() => e,
            _ => break,
        };
        let _ = end_off;
        let start = read_u32_be(rec, off) as usize;
        let end = (read_u32_be(rec, off + 4) as usize).min(max_len);
        if start < end && end <= max_len {
            out.push((start, end));
        } else {
            out.push((0, 0));
        }
    }
    out
}

fn is_font_magic(bytes: &[u8]) -> bool {
    if bytes.len() < 4 {
        return false;
    }
    matches!(
        &bytes[0..4],
        b"\x00\x01\x00\x00" | b"OTTO" | b"true" | b"wOFF" | b"wOF2"
    )
}

fn is_svg_flow(bytes: &[u8]) -> bool {
    let sample = &bytes[..bytes.len().min(256)];
    let lower = String::from_utf8_lossy(sample).to_ascii_lowercase();
    let trimmed = lower.trim_start();
    trimmed.starts_with("<svg") || (trimmed.starts_with("<?xml") && lower.contains("<svg"))
}

fn looks_like_css_flow(text: &str) -> bool {
    let trimmed = text.trim_start();
    if trimmed.is_empty() {
        return false;
    }
    let head_lower = trimmed[..trimmed.len().min(64)].to_ascii_lowercase();
    if head_lower.starts_with("<!doctype")
        || head_lower.starts_with("<html")
        || head_lower.starts_with("<body")
        || head_lower.starts_with("<svg")
    {
        return false;
    }
    trimmed.contains('{') && trimmed.contains('}') && trimmed.contains(':')
}

fn has_mobi_visible_content(html: &str) -> bool {
    let bytes = html.as_bytes();
    let mut i = 0usize;
    let mut in_tag = false;
    while i < bytes.len() {
        let b = bytes[i];
        if b == b'<' {
            let rest = &html[i..html.len().min(i + 12)];
            let rl = rest.to_ascii_lowercase();
            if rl.starts_with("<img") || rl.starts_with("<svg") || rl.starts_with("<image") {
                return true;
            }
            in_tag = true;
        } else if b == b'>' {
            in_tag = false;
        } else if !in_tag && !b.is_ascii_whitespace() {
            return true;
        }
        i += 1;
    }
    false
}

fn extract_mobi_chapter_title_fast(html: &str) -> Option<String> {
    let mut end = html.len().min(8192);
    while end > 0 && !html.is_char_boundary(end) {
        end -= 1;
    }
    let lower = html[..end].to_ascii_lowercase();
    for tag in ["<title", "<h1", "<h2", "<h3"] {
        if let Some(start) = lower.find(tag) {
            let after_open = html[start..].find('>').map(|r| start + r + 1)?;
            let close_pat = format!("</{}", &tag[1..]);
            let close_end = lower.get(after_open..)?.find(&close_pat).map(|r| after_open + r)?;
            let raw = html.get(after_open..close_end)?;
            // Strip inline tags quickly
            let mut plain = String::new();
            let mut in_t = false;
            for ch in raw.chars() {
                match ch {
                    '<' => in_t = true,
                    '>' => in_t = false,
                    _ if !in_t => plain.push(ch),
                    _ => {}
                }
            }
            let trimmed = plain
                .replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&apos;", "'")
                .split_whitespace()
                .collect::<Vec<_>>()
                .join(" ");
            if !trimmed.is_empty() && trimmed.len() <= 160 {
                return Some(trimmed);
            }
        }
    }
    None
}

fn estimate_mobi_html_chars(html: &str) -> u32 {
    let mut count = 0u32;
    let mut in_tag = false;
    for b in html.bytes() {
        match b {
            b'<' => in_tag = true,
            b'>' => in_tag = false,
            _ if !in_tag => count = count.saturating_add(1),
            _ => {}
        }
    }
    count
}

/// Generic Kindle INDX/TAGX/CNCX reader for NCX TOC, KF8 SKEL, and KF8 FRAG tables.
struct IndxEntry {
    #[allow(dead_code)]
    label: String,
    tags: HashMap<u8, Vec<u32>>,
}

struct ParsedIndx {
    entries: Vec<IndxEntry>,
    cncx: Vec<u8>,
}

fn parse_indx_table<'a>(
    header_rec_idx: usize,
    record_slice: &dyn Fn(usize) -> Result<&'a [u8], String>,
    num_records: usize,
) -> Option<ParsedIndx> {
    let hdr = record_slice(header_rec_idx).ok()?;
    if hdr.len() < 52 || &hdr[0..4] != b"INDX" {
        return None;
    }
    let header_len = read_u32_be(hdr, 4) as usize;
    let num_sub_recs = read_u32_be(hdr, 20) as usize;
    let num_cncx = read_u32_be(hdr, 48) as usize;

    // Parse TAGX schema
    let mut control_byte_count = 0usize;
    let mut tag_defs: Vec<(u8, u8, u8, u8)> = Vec::new();
    if let Some(tagx_hdr_end) = header_len.checked_add(12) {
        if tagx_hdr_end <= hdr.len() && &hdr[header_len..header_len + 4] == b"TAGX" {
            let tagx_len = read_u32_be(hdr, header_len + 4) as usize;
            control_byte_count = read_u32_be(hdr, header_len + 8) as usize;
            let end = header_len
                .checked_add(tagx_len)
                .map(|e| e.min(hdr.len()))
                .unwrap_or(hdr.len());
            let mut p = tagx_hdr_end;
            while let Some(next_p) = p.checked_add(4) {
                if next_p > end {
                    break;
                }
                tag_defs.push((hdr[p], hdr[p + 1], hdr[p + 2], hdr[p + 3]));
                p = next_p;
            }
        }
    }

    // Collect CNCX records (bounded)
    let mut cncx = Vec::new();
    let cncx_start = match header_rec_idx
        .checked_add(1)
        .and_then(|x| x.checked_add(num_sub_recs))
    {
        Some(s) => s,
        None => return None,
    };
    let capped_cncx = num_cncx.min(num_records.saturating_sub(cncx_start));
    for i in 0..capped_cncx {
        if let Some(idx) = cncx_start.checked_add(i) {
            if idx < num_records {
                if let Ok(rec) = record_slice(idx) {
                    if cncx.len().saturating_add(rec.len()) > MAX_MOBI_DECOMPRESSED_BYTES {
                        break;
                    }
                    cncx.extend_from_slice(rec);
                }
            }
        }
    }

    // Read entries from secondary INDX records
    let mut entries = Vec::new();
    let capped_sub_recs = num_sub_recs.min(num_records.saturating_sub(header_rec_idx.saturating_add(1)));
    for s in 0..capped_sub_recs {
        let Some(rec_idx) = header_rec_idx.checked_add(1).and_then(|x| x.checked_add(s)) else {
            break;
        };
        if rec_idx >= num_records {
            break;
        }
        let rec = match record_slice(rec_idx) {
            Ok(r) if r.len() >= 24 && &r[0..4] == b"INDX" => r,
            _ => continue,
        };
        let idxt_start = read_u32_be(rec, 16) as usize;
        let entry_count = read_u32_be(rec, 20) as usize;
        let idxt_end = match entry_count
            .checked_mul(2)
            .and_then(|n| n.checked_add(4))
            .and_then(|n| idxt_start.checked_add(n))
        {
            Some(e) if e <= rec.len() => e,
            _ => continue,
        };
        let _ = idxt_end;
        if &rec[idxt_start..idxt_start + 4] != b"IDXT" {
            continue;
        }
        for e in 0..entry_count {
            let entry_off = read_u16_be(rec, idxt_start + 4 + e * 2) as usize;
            let next_off = if e + 1 < entry_count {
                read_u16_be(rec, idxt_start + 4 + (e + 1) * 2) as usize
            } else {
                idxt_start
            };
            if entry_off >= rec.len() || entry_off >= next_off || next_off > rec.len() {
                continue;
            }
            let slice = &rec[entry_off..next_off];
            if slice.is_empty() {
                continue;
            }
            let label_len = slice[0] as usize;
            let Some(ctrl_start) = 1usize.checked_add(label_len) else {
                continue;
            };
            if ctrl_start > slice.len() {
                continue;
            }
            let label = String::from_utf8_lossy(&slice[1..ctrl_start]).into_owned();
            let mut tags: HashMap<u8, Vec<u32>> = HashMap::new();
            if control_byte_count > 0 {
                if let Some(ctrl_end) = ctrl_start.checked_add(control_byte_count) {
                    if ctrl_end <= slice.len() {
                        let ctrl = &slice[ctrl_start..ctrl_end];
                        let mut vpos = ctrl_end;
                        let mut ctrl_idx = 0usize;
                        for &(tag_id, num_vals, bitmask, eof) in &tag_defs {
                            if eof == 1 {
                                ctrl_idx += 1;
                                continue;
                            }
                            if ctrl_idx >= ctrl.len() || bitmask == 0 {
                                continue;
                            }
                            let masked = ctrl[ctrl_idx] & bitmask;
                            if masked == 0 {
                                continue;
                            }
                            let shift = bitmask.trailing_zeros();
                            let val = (masked >> shift) as usize;
                            let max_val = (bitmask >> shift) as usize;
                            let total_ints = if val == max_val {
                                // Count is stored as a forward VWI before the values
                                if let Some((cnt, used)) = read_forward_vwi(&slice[vpos..]) {
                                    vpos = vpos.saturating_add(used).min(slice.len());
                                    cnt.min(64).saturating_mul(num_vals.max(1) as usize)
                                } else {
                                    0
                                }
                            } else {
                                val.saturating_mul(num_vals.max(1) as usize)
                            };
                            let mut vals = Vec::with_capacity(total_ints.min(16));
                            for _ in 0..total_ints {
                                if let Some((v, used)) = read_forward_vwi(&slice[vpos..]) {
                                    vpos = vpos.saturating_add(used).min(slice.len());
                                    vals.push(v as u32);
                                } else {
                                    break;
                                }
                            }
                            if !vals.is_empty() {
                                tags.insert(tag_id, vals);
                            }
                        }
                    }
                }
            }
            entries.push(IndxEntry { label, tags });
        }
    }

    Some(ParsedIndx { entries, cncx })
}

fn read_forward_vwi(data: &[u8]) -> Option<(usize, usize)> {
    let mut val = 0usize;
    for (idx, &b) in data.iter().take(5).enumerate() {
        val = (val << 7) | ((b & 0x7F) as usize);
        if (b & 0x80) != 0 {
            return Some((val, idx + 1));
        }
    }
    None
}

fn read_cncx_string(cncx: &[u8], offset: usize, encoding_id: u32) -> Option<String> {
    if offset >= cncx.len() {
        return None;
    }
    let (len, used) = read_forward_vwi(&cncx[offset..])?;
    let start = offset.checked_add(used)?;
    let end = start.checked_add(len)?.min(cncx.len());
    if start > end || end > cncx.len() {
        return None;
    }
    Some(decode_mobi_text(&cncx[start..end], encoding_id).trim().to_string())
}

/// Reconstructs KF8 chapters from SKEL + FRAG INDX tables over Flow 0 bytes.
fn reconstruct_kf8_chapters<'a>(
    flow0: &[u8],
    encoding_id: u32,
    header_record_idx: usize,
    skel_index: u32,
    frag_index: u32,
    record_slice: &dyn Fn(usize) -> Result<&'a [u8], String>,
    num_records: usize,
) -> Vec<(usize, String)> {
    let skel_rec = match resolve_mobi_record_idx(header_record_idx, skel_index, b"INDX", record_slice) {
        Some(idx) => idx,
        None => return Vec::new(),
    };
    let frag_rec = match resolve_mobi_record_idx(header_record_idx, frag_index, b"INDX", record_slice) {
        Some(idx) => idx,
        None => return Vec::new(),
    };
    let skel = match parse_indx_table(skel_rec, record_slice, num_records) {
        Some(s) if !s.entries.is_empty() => s,
        _ => return Vec::new(),
    };
    let frag = match parse_indx_table(frag_rec, record_slice, num_records) {
        Some(f) => f,
        None => return Vec::new(),
    };

    let mut chapters: Vec<(usize, String)> = Vec::new();
    let mut frag_cursor = 0usize;
    let mut total_bytes = 0usize;

    for skel_entry in &skel.entries {
        if total_bytes >= MAX_MOBI_DECOMPRESSED_BYTES {
            break;
        }
        let chunk_count = skel_entry
            .tags
            .get(&1)
            .and_then(|v| v.first())
            .copied()
            .unwrap_or(0) as usize;
        let geom = match skel_entry.tags.get(&6) {
            Some(v) if v.len() >= 2 => (v[0] as usize, v[1] as usize),
            _ => {
                frag_cursor = frag_cursor.saturating_add(chunk_count);
                continue;
            }
        };
        let (skel_start, skel_len) = geom;
        let Some(skel_end) = skel_start.checked_add(skel_len) else {
            frag_cursor = frag_cursor.saturating_add(chunk_count);
            continue;
        };
        if skel_end > flow0.len() {
            frag_cursor = frag_cursor.saturating_add(chunk_count);
            continue;
        }
        let mut combined = flow0[skel_start..skel_end].to_vec();
        let mut inserted_bytes = 0usize;

        for _ in 0..chunk_count {
            if frag_cursor >= frag.entries.len() {
                break;
            }
            let f = &frag.entries[frag_cursor];
            frag_cursor += 1;
            let insert_pos = f
                .tags
                .get(&3)
                .and_then(|v| v.first())
                .copied()
                .unwrap_or(0) as usize;
            let (f_off, f_len) = match f.tags.get(&6) {
                Some(v) if v.len() >= 2 => (v[0] as usize, v[1] as usize),
                _ => continue,
            };
            // Fragment offset is either absolute in flow0 or relative to skel_end
            let f_start = if f_off >= skel_end
                && f_off
                    .checked_add(f_len)
                    .map_or(false, |e| e <= flow0.len())
            {
                f_off
            } else {
                match skel_end.checked_add(f_off) {
                    Some(s) => s,
                    None => continue,
                }
            };
            let Some(f_end) = f_start.checked_add(f_len) else {
                continue;
            };
            if f_end > flow0.len() {
                continue;
            }
            let frag_slice = &flow0[f_start..f_end];
            if total_bytes
                .saturating_add(combined.len())
                .saturating_add(frag_slice.len())
                > MAX_MOBI_DECOMPRESSED_BYTES
            {
                break;
            }
            let local_pos = insert_pos
                .saturating_sub(skel_start)
                .saturating_add(inserted_bytes)
                .min(combined.len());
            combined.splice(local_pos..local_pos, frag_slice.iter().copied());
            inserted_bytes = inserted_bytes.saturating_add(frag_slice.len());
        }

        total_bytes = total_bytes.saturating_add(combined.len());
        let html = decode_mobi_text(&combined, encoding_id);
        if !html.trim().is_empty() {
            chapters.push((skel_start, html));
        }
    }

    chapters
}

/// Parses native MOBI/KF8 INDX + CNCX NCX table into hierarchical `TocNode`s.
fn parse_mobi_ncx_toc<'a>(
    header_record_idx: usize,
    ncx_index: u32,
    encoding_id: u32,
    filepos_chapters: &[(usize, i32)],
    record_slice: &dyn Fn(usize) -> Result<&'a [u8], String>,
    num_records: usize,
) -> Vec<TocNode> {
    let ncx_rec = match resolve_mobi_record_idx(header_record_idx, ncx_index, b"INDX", record_slice) {
        Some(idx) => idx,
        None => return Vec::new(),
    };
    let parsed = match parse_indx_table(ncx_rec, record_slice, num_records) {
        Some(p) if !p.entries.is_empty() => p,
        _ => return Vec::new(),
    };

    let mut toc = Vec::new();
    for entry in &parsed.entries {
        let label_off = match entry.tags.get(&3).and_then(|v| v.first()).copied() {
            Some(off) => off as usize,
            None => continue,
        };
        let title = match read_cncx_string(&parsed.cncx, label_off, encoding_id) {
            Some(t) if !t.is_empty() => t,
            _ => continue,
        };
        let pos = entry
            .tags
            .get(&1)
            .and_then(|v| v.first())
            .copied()
            .unwrap_or(0) as usize;
        let depth = entry
            .tags
            .get(&4)
            .and_then(|v| v.first())
            .copied()
            .unwrap_or(0)
            .min(6) as u8;
        let chapter_index = map_filepos_to_chapter(pos, filepos_chapters);
        let href = if chapter_index >= 0 {
            format!("mobi:ch{chapter_index}")
        } else {
            String::new()
        };
        toc.push(TocNode {
            title,
            href,
            chapter_index,
            anchor_id: String::new(),
            level: depth,
        });
    }
    toc
}

fn map_filepos_to_chapter(pos: usize, filepos_chapters: &[(usize, i32)]) -> i32 {
    if filepos_chapters.is_empty() {
        return 0;
    }
    let mut best = filepos_chapters[0].1;
    for &(start_off, ch_idx) in filepos_chapters {
        if start_off <= pos {
            best = ch_idx;
        } else {
            break;
        }
    }
    best
}

/// Pure-Rust Kindle MOBI/AZW3 HUFF/CDIC decompressor.
pub(crate) struct HuffCdicDecoder {
    dict1: [(u8, bool, u64); 256], // (codelen, term, shifted_maxcode)
    mincode: [u64; 33],
    maxcode: [u64; 33],
    phrases: Vec<(bool, Vec<u8>)>, // (is_terminal, bytes)
}

impl HuffCdicDecoder {
    pub(crate) fn new(huff: &[u8], cdics: &[&[u8]]) -> Result<Self, String> {
        if huff.len() < 24 || &huff[0..4] != b"HUFF" {
            return Err("Invalid HUFF record magic".to_string());
        }
        let offset1 = read_u32_be(huff, 16) as usize;
        let offset2 = read_u32_be(huff, 20) as usize;
        let ok1 = offset1
            .checked_add(256 * 4)
            .map_or(false, |e| e <= huff.len());
        let ok2 = offset2
            .checked_add(64 * 4)
            .map_or(false, |e| e <= huff.len());
        if !ok1 || !ok2 {
            return Err("HUFF record tables truncated".to_string());
        }

        let mut dict1 = [(0u8, false, 0u64); 256];
        for i in 0..256 {
            let v = read_u32_le(huff, offset1 + i * 4);
            let codelen = (v & 0x1F) as u8;
            let term = (v & 0x80) != 0;
            let raw_max = (v >> 8) as u64;
            let shifted_max = if codelen == 0 || codelen > 32 {
                0
            } else {
                let shift = 32 - (codelen as u32);
                ((raw_max + 1) << shift).saturating_sub(1)
            };
            dict1[i] = (codelen, term, shifted_max);
        }

        let mut mincode = [0u64; 33];
        let mut maxcode = [0u64; 33];
        for codelen in 1..=32usize {
            let base = offset2 + (codelen - 1) * 8;
            let min_raw = read_u32_le(huff, base) as u64;
            let max_raw = read_u32_le(huff, base + 4) as u64;
            let shift = 32 - (codelen as u32);
            mincode[codelen] = min_raw << shift;
            maxcode[codelen] = max_raw
                .saturating_add(1)
                .checked_shl(shift)
                .unwrap_or(u64::MAX)
                .saturating_sub(1);
        }

        let mut phrases: Vec<(bool, Vec<u8>)> = Vec::new();
        for &cdic in cdics {
            if cdic.len() < 16 || &cdic[0..4] != b"CDIC" {
                return Err("Invalid CDIC record magic".to_string());
            }
            let header_len = read_u32_be(cdic, 4) as usize;
            let total_phrases = (read_u32_be(cdic, 8) as usize).min(MAX_CDIC_PHRASES);
            let code_length = read_u32_be(cdic, 12) as usize;
            if code_length == 0 || code_length > 20 || header_len > cdic.len() {
                return Err("Invalid CDIC header parameters".to_string());
            }
            let max_in_this = 1usize << code_length;
            let remaining = total_phrases.saturating_sub(phrases.len());
            let count = max_in_this.min(remaining);
            for i in 0..count {
                let off_pos = match i.checked_mul(2).and_then(|d| header_len.checked_add(d)) {
                    Some(p) => p,
                    None => break,
                };
                if off_pos.checked_add(2).map_or(true, |e| e > cdic.len()) {
                    break;
                }
                let rel_off = read_u16_be(cdic, off_pos) as usize;
                let entry_pos = match header_len.checked_add(rel_off) {
                    Some(p) if p.checked_add(2).map_or(false, |e| e <= cdic.len()) => p,
                    _ => {
                        phrases.push((true, Vec::new()));
                        continue;
                    }
                };
                let blen = read_u16_be(cdic, entry_pos);
                let is_terminal = (blen & 0x8000) != 0;
                let slice_len = (blen & 0x7FFF) as usize;
                let data_start = entry_pos + 2;
                let end = data_start
                    .checked_add(slice_len)
                    .map(|e| e.min(cdic.len()))
                    .unwrap_or(cdic.len());
                phrases.push((is_terminal, cdic[data_start..end].to_vec()));
            }
        }

        Ok(Self {
            dict1,
            mincode,
            maxcode,
            phrases,
        })
    }

    /// Decompresses `data` into `out`, returning `false` if `max_total_bytes` or recursion limits
    /// would be exceeded.
    pub(crate) fn decompress_bounded(
        &self,
        data: &[u8],
        out: &mut Vec<u8>,
        max_total_bytes: usize,
    ) -> bool {
        self.unpack(data, out, 0, max_total_bytes)
    }

    #[cfg(test)]
    pub(crate) fn decompress(&self, data: &[u8], out: &mut Vec<u8>) {
        let _ = self.unpack(data, out, 0, MAX_MOBI_DECOMPRESSED_BYTES);
    }

    fn unpack(
        &self,
        data: &[u8],
        out: &mut Vec<u8>,
        depth: u8,
        max_total_bytes: usize,
    ) -> bool {
        if depth > MAX_HUFF_RECURSION_DEPTH || data.is_empty() {
            return depth <= MAX_HUFF_RECURSION_DEPTH;
        }
        if out.len() >= max_total_bytes {
            return false;
        }
        let total_bits = data.len().saturating_mul(8);
        let mut bit_pos = 0usize;

        while bit_pos < total_bits {
            let dw = peek_u32_be(data, bit_pos) as u64;
            let (mut codelen, term, mut maxc) = self.dict1[(dw >> 24) as usize];
            if !term {
                let mut cl = (codelen as usize).max(1);
                while cl < 32 && dw < self.mincode[cl] {
                    cl += 1;
                }
                codelen = cl as u8;
                maxc = self.maxcode[cl];
            }
            let cl = codelen as usize;
            if cl == 0 || cl > 32 || bit_pos.checked_add(cl).map_or(true, |b| b > total_bits) {
                break;
            }
            bit_pos += cl;

            let shift = 32 - (cl as u32);
            let r = (maxc.saturating_sub(dw) >> shift) as usize;
            if let Some((is_terminal, bytes)) = self.phrases.get(r) {
                if *is_terminal {
                    if out.len().saturating_add(bytes.len()) > max_total_bytes {
                        return false;
                    }
                    out.extend_from_slice(bytes);
                } else if !self.unpack(bytes, out, depth + 1, max_total_bytes) {
                    return false;
                }
            }
        }
        true
    }
}

fn peek_u32_be(data: &[u8], bit_pos: usize) -> u32 {
    let byte_idx = bit_pos >> 3;
    let bit_off = bit_pos & 7;
    let mut buf = [0u8; 8];
    for k in 0..5 {
        if byte_idx + k < data.len() {
            buf[k] = data[byte_idx + k];
        }
    }
    let val = u64::from_be_bytes(buf);
    ((val << bit_off) >> 32) as u32
}

#[derive(Default)]
struct ExthMeta {
    title: String,
    author: String,
    language: String,
    cover_offset: Option<u32>,
    kf8_boundary: Option<u32>,
    writing_direction: Option<WritingDirection>,
}

fn parse_exth(header: &[u8]) -> ExthMeta {
    let mut meta = ExthMeta::default();
    if header.len() < 132 || &header[16..20] != b"MOBI" {
        return meta;
    }
    let mobi_header_len = read_u32_be(header, 20) as usize;
    let exth_flags = read_u32_be(header, 128);
    if (exth_flags & 0x40) == 0 {
        return meta;
    }
    let exth_start = match 16usize.checked_add(mobi_header_len) {
        Some(s) => s,
        None => return meta,
    };
    let exth_hdr_end = match exth_start.checked_add(12) {
        Some(e) if e <= header.len() => e,
        _ => return meta,
    };
    if &header[exth_start..exth_start + 4] != b"EXTH" {
        return meta;
    }
    let raw_count = read_u32_be(header, exth_start + 8) as usize;
    let mut pos = exth_hdr_end;
    let max_possible = (header.len().saturating_sub(pos)) / 8;
    let count = raw_count.min(max_possible).min(MAX_EXTH_RECORDS);
    for _ in 0..count {
        let hdr_end = match pos.checked_add(8) {
            Some(e) if e <= header.len() => e,
            _ => break,
        };
        let rec_type = read_u32_be(header, pos);
        let rec_len = read_u32_be(header, pos + 4) as usize;
        if rec_len < 8 {
            break;
        }
        let rec_end = match pos.checked_add(rec_len) {
            Some(e) if e <= header.len() => e,
            _ => break,
        };
        let payload = &header[hdr_end..rec_end];
        match rec_type {
            100 if meta.author.is_empty() => {
                meta.author = String::from_utf8_lossy(payload).trim().to_string();
            }
            503 if meta.title.is_empty() => {
                meta.title = String::from_utf8_lossy(payload).trim().to_string();
            }
            524 if meta.language.is_empty() => {
                meta.language = String::from_utf8_lossy(payload).trim().to_string();
            }
            525 => {
                let wm = String::from_utf8_lossy(payload).trim().to_ascii_lowercase();
                meta.writing_direction = match wm.as_str() {
                    "horizontal-rl" | "rtl" => Some(WritingDirection::Rtl),
                    "horizontal-lr" | "ltr" => Some(WritingDirection::Ltr),
                    "vertical-rl" => Some(WritingDirection::VerticalRl),
                    "vertical-lr" => Some(WritingDirection::VerticalLr),
                    _ => meta.writing_direction,
                };
            }
            201 if payload.len() >= 4 => {
                meta.cover_offset = Some(read_u32_be(payload, 0));
            }
            121 if payload.len() >= 4 => {
                let v = read_u32_be(payload, 0);
                if v != 0xFFFF_FFFF {
                    meta.kf8_boundary = Some(v);
                }
            }
            _ => {}
        }
        pos = rec_end;
    }
    meta
}

fn strip_trailing_entries(mut data: &[u8], flags: u32) -> &[u8] {
    if flags == 0 || data.is_empty() {
        return data;
    }
    for bit in (1..16).rev() {
        if (flags & (1 << bit)) != 0 {
            let size = read_trailing_vwi(data);
            if size > 0 && size <= data.len() {
                data = &data[..data.len() - size];
            }
        }
    }
    if (flags & 1) != 0 && !data.is_empty() {
        let overlap = ((data[data.len() - 1] & 0x03) as usize) + 1;
        if overlap <= data.len() {
            data = &data[..data.len() - overlap];
        }
    }
    data
}

fn read_trailing_vwi(data: &[u8]) -> usize {
    let mut val = 0usize;
    let mut shift = 0usize;
    for &b in data.iter().rev().take(4) {
        val |= ((b & 0x7F) as usize) << shift;
        shift += 7;
        if (b & 0x80) != 0 {
            break;
        }
    }
    val
}

fn palmdoc_decompress_bounded(input: &[u8], out: &mut Vec<u8>, max_total_bytes: usize) -> bool {
    let mut i = 0;
    while i < input.len() {
        let byte = input[i];
        i += 1;
        match byte {
            0x00 => {
                if out.len() >= max_total_bytes {
                    return false;
                }
                out.push(0x00);
            }
            0x01..=0x08 => {
                let count = (byte as usize).min(input.len() - i);
                if out.len().saturating_add(count) > max_total_bytes {
                    return false;
                }
                out.extend_from_slice(&input[i..i + count]);
                i += count;
            }
            0x09..=0x7F => {
                if out.len() >= max_total_bytes {
                    return false;
                }
                out.push(byte);
            }
            0x80..=0xBF => {
                if i >= input.len() {
                    break;
                }
                let next = input[i];
                i += 1;
                let pair = (((byte as u16) << 8) | (next as u16)) & 0x3FFF;
                let dist = (pair >> 3) as usize;
                let len = ((pair & 0x07) as usize) + 3;
                if dist > 0 && dist <= out.len() {
                    if out.len().saturating_add(len) > max_total_bytes {
                        return false;
                    }
                    for _ in 0..len {
                        let src_idx = out.len() - dist;
                        let copied = out[src_idx];
                        out.push(copied);
                    }
                }
            }
            0xC0..=0xFF => {
                if out.len().saturating_add(2) > max_total_bytes {
                    return false;
                }
                out.push(b' ');
                out.push(byte ^ 0x80);
            }
        }
    }
    true
}

fn decode_mobi_text(bytes: &[u8], encoding_id: u32) -> String {
    match encoding_id {
        65001 => String::from_utf8_lossy(bytes).into_owned(),
        1252 => WINDOWS_1252.decode(bytes).0.into_owned(),
        _ => decode_bytes_to_utf8(bytes),
    }
}

fn split_mobi_chapters_with_offsets(html: &str) -> Vec<(usize, String)> {
    let lower = html.to_ascii_lowercase();
    let needle = "<mbp:pagebreak";
    let mut out = Vec::new();
    let mut start = 0usize;
    let mut search_from = 0usize;
    while let Some(rel) = lower[search_from..].find(needle) {
        let tag_start = search_from + rel;
        let tag_end = lower[tag_start..]
            .find('>')
            .map(|e| tag_start + e + 1)
            .unwrap_or(html.len());
        let seg = html[start..tag_start].trim();
        if !seg.is_empty() {
            out.push((start, seg.to_string()));
        }
        start = tag_end;
        search_from = tag_end;
    }
    let tail = html[start..].trim();
    if !tail.is_empty() {
        out.push((start, tail.to_string()));
    }
    if out.is_empty() {
        out.push((0, html.to_string()));
    }
    out
}

fn is_image_magic(bytes: &[u8]) -> bool {
    bytes.starts_with(&[0xFF, 0xD8, 0xFF]) // JPEG
        || bytes.starts_with(&[0x89, b'P', b'N', b'G']) // PNG
        || bytes.starts_with(b"GIF8") // GIF
        || (bytes.len() >= 12 && &bytes[0..4] == b"RIFF" && &bytes[8..12] == b"WEBP") // WebP
}

fn read_u16_be(data: &[u8], offset: usize) -> u16 {
    u16::from_be_bytes([data[offset], data[offset + 1]])
}

fn read_u32_be(data: &[u8], offset: usize) -> u32 {
    u32::from_be_bytes([
        data[offset],
        data[offset + 1],
        data[offset + 2],
        data[offset + 3],
    ])
}

fn read_u32_le(data: &[u8], offset: usize) -> u32 {
    u32::from_le_bytes([
        data[offset],
        data[offset + 1],
        data[offset + 2],
        data[offset + 3],
    ])
}

#[cfg(test)]
mod tests {
    use super::*;

    fn build_minimal_mobi(html: &[u8]) -> Vec<u8> {
        let mut header = [0u8; 244];
        header[0..2].copy_from_slice(&1u16.to_be_bytes()); // no compression
        header[4..8].copy_from_slice(&(html.len() as u32).to_be_bytes());
        header[8..10].copy_from_slice(&1u16.to_be_bytes()); // 1 text record
        header[10..12].copy_from_slice(&4096u16.to_be_bytes());
        header[16..20].copy_from_slice(b"MOBI");
        header[20..24].copy_from_slice(&228u32.to_be_bytes());
        header[28..32].copy_from_slice(&65001u32.to_be_bytes()); // UTF-8
        header[36..40].copy_from_slice(&8u32.to_be_bytes());
        header[108..112].copy_from_slice(&u32::MAX.to_be_bytes()); // no images

        let mut data = vec![0u8; 96]; // 78 + 2 * 8 + 2 padding
        data[60..68].copy_from_slice(b"BOOKMOBI");
        data[76..78].copy_from_slice(&2u16.to_be_bytes());
        for (i, record) in [&header[..], html].iter().enumerate() {
            let offset = data.len() as u32;
            data[78 + 8 * i..82 + 8 * i].copy_from_slice(&offset.to_be_bytes());
            data.extend_from_slice(record);
        }
        data
    }

    #[test]
    fn lazy_oncelock_defers_chapter_parse_and_reuses_same_pointer() {
        let html = br#"<h1>Chapter One</h1><p>First body.</p><mbp:pagebreak/><h1>Chapter Two</h1><p>Second body.</p>"#;
        let data = build_minimal_mobi(html);
        let book = MobiBook::from_bytes(&data, "LazyTest", BookFormatKind::Azw3).unwrap();

        assert_eq!(book.manifest.chapters.len(), 2);
        assert!(book.parsed_chapters[0].get().is_none(), "chapter 0 must start unparsed");
        assert!(book.parsed_chapters[1].get().is_none(), "chapter 1 must start unparsed");

        let ch1_first = book.chapter_ref(1).expect("chapter 1 should load");
        assert!(book.parsed_chapters[0].get().is_none(), "chapter 0 must remain unparsed");
        assert!(book.parsed_chapters[1].get().is_some(), "chapter 1 must now be cached");
        assert_eq!(ch1_first.title, "Chapter Two");

        let ch1_second = book.chapter_ref(1).expect("chapter 1 should return cached ref");
        assert!(
            std::ptr::eq(ch1_first, ch1_second),
            "chapter_ref must return the exact same OnceLock pointer without cloning"
        );

        let ch0_first = book.chapter_ref(0).expect("chapter 0 should load");
        let ch0_second = book.chapter_ref(0).expect("chapter 0 should return cached ref");
        assert!(std::ptr::eq(ch0_first, ch0_second));
        assert!(book.chapter_ref(99).is_none());
    }

    #[test]
    fn palmdoc_decompress_bounded_stops_at_cap() {
        // Seed with 'A', then repeatedly emit (dist=1, len=10) pairs: 0x80 0x0F.
        let mut input = vec![b'A'];
        for _ in 0..100 {
            input.push(0x80);
            input.push(0x0F);
        }
        let mut out = Vec::new();
        assert!(!palmdoc_decompress_bounded(&input, &mut out, 64));
        assert!(out.len() <= 64);

        // Benign small input succeeds within cap.
        let mut ok_out = Vec::new();
        assert!(palmdoc_decompress_bounded(b"Hello", &mut ok_out, 64));
        assert_eq!(ok_out, b"Hello");
    }

    #[test]
    fn huff_cdic_decoder_guards_recursion_and_output_cap() {
        // Minimal HUFF header where all 1-byte codes map to codelen=1, term=true, phrase index 0.
        let mut huff = vec![0u8; 24 + 256 * 4 + 64 * 4];
        huff[0..4].copy_from_slice(b"HUFF");
        huff[16..20].copy_from_slice(&24u32.to_be_bytes()); // offset1
        huff[20..24].copy_from_slice(&(24 + 256 * 4u32).to_be_bytes()); // offset2
        for i in 0..256 {
            // codelen = 1, term = 1 (0x80), maxcode = 1 -> shifted_max covers 0x00..=0xFFFFFFFF
            let entry: u32 = 1 | 0x80 | (1 << 8);
            huff[24 + i * 4..24 + (i + 1) * 4].copy_from_slice(&entry.to_le_bytes());
        }
        // Build CDIC with 2 phrases: phrase 0 is terminal 64 bytes, phrase 1 is self-recursive.
        let make_cdic = |is_terminal: bool, payload: &[u8]| -> Vec<u8> {
            let mut cdic = vec![0u8; 16 + 2 + 2 + payload.len()];
            cdic[0..4].copy_from_slice(b"CDIC");
            cdic[4..8].copy_from_slice(&16u32.to_be_bytes()); // header_len
            cdic[8..12].copy_from_slice(&1u32.to_be_bytes()); // total_phrases
            cdic[12..16].copy_from_slice(&1u32.to_be_bytes()); // code_length
            cdic[16..18].copy_from_slice(&2u16.to_be_bytes()); // rel_off = 2
            let blen = (payload.len() as u16) | if is_terminal { 0x8000 } else { 0 };
            cdic[18..20].copy_from_slice(&blen.to_be_bytes());
            cdic[20..20 + payload.len()].copy_from_slice(payload);
            cdic
        };

        let term_cdic = make_cdic(true, &[b'X'; 64]);
        let dec = HuffCdicDecoder::new(&huff, &[&term_cdic]).unwrap();
        let mut out = Vec::new();
        // 1 byte = 8 bits -> 8 expansions of 64 bytes = 512 bytes; cap at 100 must stop cleanly.
        assert!(!dec.decompress_bounded(&[0xFF], &mut out, 100));
        assert!(out.len() <= 100);

        let rec_cdic = make_cdic(false, &[0xFF]);
        let rec_dec = HuffCdicDecoder::new(&huff, &[&rec_cdic]).unwrap();
        let mut rec_out = Vec::new();
        assert!(!rec_dec.decompress_bounded(&[0xFF], &mut rec_out, 1024));
    }

    #[test]
    fn parse_exth_handles_truncated_and_forged_counts() {
        let mut header = vec![0u8; 160];
        header[16..20].copy_from_slice(b"MOBI");
        header[20..24].copy_from_slice(&128u32.to_be_bytes()); // exth_start = 144
        header[128..132].copy_from_slice(&0x40u32.to_be_bytes()); // has EXTH
        header[144..148].copy_from_slice(b"EXTH");
        header[148..152].copy_from_slice(&16u32.to_be_bytes());
        header[152..156].copy_from_slice(&u32::MAX.to_be_bytes()); // forged count
        header[156..160].copy_from_slice(&503u32.to_be_bytes()); // truncated record
        let meta = parse_exth(&header);
        assert!(meta.title.is_empty());

        // Huge mobi_header_len overflowing checked_add must return empty safely.
        header[20..24].copy_from_slice(&u32::MAX.to_be_bytes());
        let meta2 = parse_exth(&header);
        assert!(meta2.title.is_empty());
    }

    #[test]
    fn kf8_skel_frag_rejects_out_of_bounds_ranges_without_panicking() {
        let mut hdr = vec![0u8; 64];
        hdr[0..4].copy_from_slice(b"INDX");
        hdr[4..8].copy_from_slice(&52u32.to_be_bytes());
        hdr[20..24].copy_from_slice(&1u32.to_be_bytes()); // 1 sub record
        hdr[52..56].copy_from_slice(b"TAGX");
        hdr[56..60].copy_from_slice(&16u32.to_be_bytes());
        hdr[60..64].copy_from_slice(&1u32.to_be_bytes()); // 1 control byte
        // Append 1 tag def for tag 6 (geom) in a properly sized hdr
        hdr.extend_from_slice(&[6, 2, 0x01, 0]);
        hdr.extend_from_slice(&[0, 0, 0, 1]);
        hdr[56..60].copy_from_slice(&20u32.to_be_bytes());

        // Secondary INDX with an entry whose IDXT points wildly out of bounds
        let mut sub = vec![0u8; 32];
        sub[0..4].copy_from_slice(b"INDX");
        sub[16..20].copy_from_slice(&24u32.to_be_bytes());
        sub[20..24].copy_from_slice(&1u32.to_be_bytes());
        sub[24..28].copy_from_slice(b"IDXT");
        sub[28..30].copy_from_slice(&0xFFFFu16.to_be_bytes());

        let recs = vec![hdr.as_slice(), sub.as_slice()];
        let slice_fn = |idx: usize| -> Result<&[u8], String> {
            recs.get(idx).copied().ok_or_else(|| "oob".to_string())
        };
        let segs = reconstruct_kf8_chapters(b"<p>hi</p>", 65001, 0, 0, 0, &slice_fn, recs.len());
        assert!(segs.is_empty());
    }

    #[test]
    fn open_reads_via_mmap_and_handles_empty_or_missing_files() {
        let html = b"<h1>Mapped</h1><p>Hello mmap AZW3</p>";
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

        let dir = std::env::temp_dir();
        let pid = std::process::id();
        let mobi_path = dir.join(format!("reader_ir_mobi_mmap_{pid}.azw3"));
        let empty_path = dir.join(format!("reader_ir_mobi_empty_{pid}.azw3"));
        let missing_path = dir.join(format!("reader_ir_mobi_missing_{pid}.azw3"));

        std::fs::write(&mobi_path, &data).unwrap();
        std::fs::write(&empty_path, b"").unwrap();
        let _ = std::fs::remove_file(&missing_path);

        // Verify FileBytes actually uses mmap when feature is enabled.
        let view = crate::FileBytes::open_with_cap(&mobi_path, Some(MAX_MOBI_FILE_BYTES)).unwrap();
        assert_eq!(view.is_mapped(), cfg!(feature = "mmap"));
        assert_eq!(&*view, data.as_slice());
        drop(view);

        let book = MobiBook::open(&mobi_path, BookFormatKind::Azw3).unwrap();
        assert_eq!(book.manifest.chapters.len(), 1);
        let ch = book.load_chapter(0).unwrap();
        assert!(!ch.blocks.is_empty());

        // Empty and missing files fail gracefully without panicking.
        assert!(MobiBook::open(&empty_path, BookFormatKind::Azw3).is_err());
        assert!(MobiBook::open(&missing_path, BookFormatKind::Azw3).is_err());

        let _ = std::fs::remove_file(&mobi_path);
        let _ = std::fs::remove_file(&empty_path);
    }
}
