use std::collections::HashMap;
use std::path::Path;

use encoding_rs::WINDOWS_1252;
use crate::{
    BookFormatKind, BookManifest, ChapterIr, ChapterRef, FallbackReason, RendererCapabilities,
    TocNode,
};

use super::html::parse_html_to_chapter_with_caps;
use super::txt::estimate_chapter_chars;

pub struct MobiBook {
    pub manifest: BookManifest,
    chapters: Vec<ChapterIr>,
    images: HashMap<String, Vec<u8>>,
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
        let data = std::fs::read(path).map_err(|e| format!("Failed to read MOBI/AZW3: {e}"))?;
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
        if num_records == 0 || 78 + num_records * 8 > data.len() {
            return Err("Invalid PalmDB record table".to_string());
        }

        let mut offsets = Vec::with_capacity(num_records);
        for i in 0..num_records {
            let off = read_u32_be(data, 78 + i * 8) as usize;
            offsets.push(off);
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

        let format = if format_hint == BookFormatKind::Azw3 || header_record_idx > 0 {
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
        let mut first_image_index = 0xFFFF_FFFFu32;
        let mut huff_record_offset = 0xFFFF_FFFFu32;
        let mut huff_record_count = 0u32;
        let mut extra_data_flags = 0u32;

        if active_header.len() >= 132 && &active_header[16..20] == b"MOBI" {
            encoding_id = read_u32_be(active_header, 28);
            let full_name_offset = read_u32_be(active_header, 84) as usize;
            let full_name_len = read_u32_be(active_header, 88) as usize;
            if full_name_len > 0 && full_name_offset + full_name_len <= active_header.len() {
                title = decode_mobi_text(
                    &active_header[full_name_offset..full_name_offset + full_name_len],
                    encoding_id,
                );
            }
            first_image_index = read_u32_be(active_header, 108);
            huff_record_offset = read_u32_be(active_header, 112);
            huff_record_count = read_u32_be(active_header, 116);
            if active_header.len() >= 244 {
                extra_data_flags = read_u32_be(active_header, 240);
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
            let start = huff_record_offset as usize;
            let count = huff_record_count as usize;
            if start + count > num_records {
                return Ok(Self::fallback_book(
                    format,
                    &title,
                    FallbackReason::ParseError,
                    "MOBI HUFF/CDIC record range exceeds archive bounds",
                ));
            }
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

        // Decompress text records
        let mut raw_html_bytes: Vec<u8> = Vec::with_capacity(text_record_count * 4096);
        let first_text_rec = header_record_idx + 1;
        let last_text_rec = (first_text_rec + text_record_count).min(num_records);
        for idx in first_text_rec..last_text_rec {
            let rec = record_slice(idx)?;
            let trimmed = strip_trailing_entries(rec, extra_data_flags);
            if compression == 1 {
                raw_html_bytes.extend_from_slice(trimmed);
            } else if compression == 2 {
                palmdoc_decompress(trimmed, &mut raw_html_bytes);
            } else if let Some(ref dec) = huff_decoder {
                dec.decompress(trimmed, &mut raw_html_bytes);
            }
        }

        let html_str = decode_mobi_text(&raw_html_bytes, encoding_id);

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

        // Split HTML into chapters on <mbp:pagebreak/> (case-insensitive)
        let segments = split_mobi_chapters(&html_str);
        let mut chapters = Vec::with_capacity(segments.len());
        let mut chapter_refs = Vec::with_capacity(segments.len());
        let mut toc = Vec::new();
        let mut overall_fallback = FallbackReason::None;
        let mut overall_fallback_detail = String::new();

        for (idx, seg) in segments.into_iter().enumerate() {
            let href = format!("mobi:ch{idx}");
            let mut ch = parse_html_to_chapter_with_caps(&seg, idx as u32, &href, "", caps);
            if ch.fallback_reason.requires_fallback() && overall_fallback == FallbackReason::None {
                overall_fallback = ch.fallback_reason;
                overall_fallback_detail = ch.fallback_detail.clone();
            }
            if ch.blocks.is_empty() {
                continue;
            }
            if ch.title.is_empty() {
                ch.title = if idx == 0 {
                    title.clone()
                } else {
                    format!("Section {}", chapters.len() + 1)
                };
            }
            let real_idx = chapters.len() as u32;
            ch.chapter_index = real_idx;
            ch.href = format!("mobi:ch{real_idx}");
            let est = estimate_chapter_chars(&ch.blocks);
            chapter_refs.push(ChapterRef {
                index: real_idx,
                href: ch.href.clone(),
                title: ch.title.clone(),
                estimated_chars: est,
            });
            toc.push(TocNode {
                title: ch.title.clone(),
                href: ch.href.clone(),
                chapter_index: real_idx as i32,
                anchor_id: String::new(),
                level: 0,
            });
            chapters.push(ch);
        }

        if chapters.is_empty() {
            return Ok(Self::fallback_book(
                format,
                &title,
                FallbackReason::ParseError,
                "No readable text blocks extracted from MOBI/AZW3",
            ));
        }

        let manifest = BookManifest {
            format,
            title,
            author,
            language: String::new(),
            cover_resource,
            fallback_reason: overall_fallback,
            fallback_detail: overall_fallback_detail,
            chapters: chapter_refs,
            toc,
        };

        Ok(Self {
            manifest,
            chapters,
            images,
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
            },
            chapters: Vec::new(),
            images: HashMap::new(),
        }
    }

    pub fn load_chapter(&self, chapter_index: u32) -> Result<ChapterIr, String> {
        self.chapters
            .get(chapter_index as usize)
            .cloned()
            .ok_or_else(|| format!("MOBI chapter {chapter_index} out of bounds"))
    }

    pub fn load_resource(&self, resource_path: &str) -> Result<Vec<u8>, String> {
        if let Some(bytes) = self.images.get(resource_path) {
            return Ok(bytes.clone());
        }
        if let Some(normalized) = super::html::normalize_kindle_embed_uri(resource_path) {
            if let Some(bytes) = self.images.get(&normalized) {
                return Ok(bytes.clone());
            }
        }
        Err(format!("MOBI image not found: {resource_path}"))
    }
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
        if offset1 + 256 * 4 > huff.len() || offset2 + 64 * 4 > huff.len() {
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
            maxcode[codelen] = ((max_raw + 1) << shift).saturating_sub(1);
        }

        let mut phrases: Vec<(bool, Vec<u8>)> = Vec::new();
        for &cdic in cdics {
            if cdic.len() < 16 || &cdic[0..4] != b"CDIC" {
                return Err("Invalid CDIC record magic".to_string());
            }
            let header_len = read_u32_be(cdic, 4) as usize;
            let total_phrases = read_u32_be(cdic, 8) as usize;
            let code_length = read_u32_be(cdic, 12) as usize;
            if code_length == 0 || code_length > 20 || header_len > cdic.len() {
                return Err("Invalid CDIC header parameters".to_string());
            }
            let max_in_this = 1usize << code_length;
            let remaining = total_phrases.saturating_sub(phrases.len());
            let count = max_in_this.min(remaining);
            for i in 0..count {
                let off_pos = header_len + i * 2;
                if off_pos + 2 > cdic.len() {
                    break;
                }
                let rel_off = read_u16_be(cdic, off_pos) as usize;
                let entry_pos = header_len + rel_off;
                if entry_pos + 2 > cdic.len() {
                    phrases.push((true, Vec::new()));
                    continue;
                }
                let blen = read_u16_be(cdic, entry_pos);
                let is_terminal = (blen & 0x8000) != 0;
                let slice_len = (blen & 0x7FFF) as usize;
                let end = (entry_pos + 2 + slice_len).min(cdic.len());
                phrases.push((is_terminal, cdic[entry_pos + 2..end].to_vec()));
            }
        }

        Ok(Self {
            dict1,
            mincode,
            maxcode,
            phrases,
        })
    }

    pub(crate) fn decompress(&self, data: &[u8], out: &mut Vec<u8>) {
        self.unpack(data, out, 0);
    }

    fn unpack(&self, data: &[u8], out: &mut Vec<u8>, depth: u8) {
        if depth > 32 || data.is_empty() {
            return;
        }
        let total_bits = data.len() * 8;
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
            if cl == 0 || cl > 32 || bit_pos + cl > total_bits {
                break;
            }
            bit_pos += cl;

            let shift = 32 - (cl as u32);
            let r = (maxc.saturating_sub(dw) >> shift) as usize;
            if let Some((is_terminal, bytes)) = self.phrases.get(r) {
                if *is_terminal {
                    out.extend_from_slice(bytes);
                } else {
                    self.unpack(bytes, out, depth + 1);
                }
            }
        }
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
    cover_offset: Option<u32>,
    kf8_boundary: Option<u32>,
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
    let exth_start = 16 + mobi_header_len;
    if exth_start + 12 > header.len() || &header[exth_start..exth_start + 4] != b"EXTH" {
        return meta;
    }
    let count = read_u32_be(header, exth_start + 8) as usize;
    let mut pos = exth_start + 12;
    for _ in 0..count {
        if pos + 8 > header.len() {
            break;
        }
        let rec_type = read_u32_be(header, pos);
        let rec_len = read_u32_be(header, pos + 4) as usize;
        if rec_len < 8 || pos + rec_len > header.len() {
            break;
        }
        let payload = &header[pos + 8..pos + rec_len];
        match rec_type {
            100 if meta.author.is_empty() => {
                meta.author = String::from_utf8_lossy(payload).trim().to_string();
            }
            503 if meta.title.is_empty() => {
                meta.title = String::from_utf8_lossy(payload).trim().to_string();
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
        pos += rec_len;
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

fn palmdoc_decompress(input: &[u8], out: &mut Vec<u8>) {
    let mut i = 0;
    while i < input.len() {
        let byte = input[i];
        i += 1;
        match byte {
            0x00 => out.push(0x00),
            0x01..=0x08 => {
                let count = (byte as usize).min(input.len() - i);
                out.extend_from_slice(&input[i..i + count]);
                i += count;
            }
            0x09..=0x7F => out.push(byte),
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
                    for _ in 0..len {
                        let src_idx = out.len() - dist;
                        let copied = out[src_idx];
                        out.push(copied);
                    }
                }
            }
            0xC0..=0xFF => {
                out.push(b' ');
                out.push(byte ^ 0x80);
            }
        }
    }
}

fn decode_mobi_text(bytes: &[u8], encoding_id: u32) -> String {
    if encoding_id == 1252 {
        WINDOWS_1252.decode(bytes).0.into_owned()
    } else {
        String::from_utf8_lossy(bytes).into_owned()
    }
}

fn split_mobi_chapters(html: &str) -> Vec<String> {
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
            out.push(seg.to_string());
        }
        start = tag_end;
        search_from = tag_end;
    }
    let tail = html[start..].trim();
    if !tail.is_empty() {
        out.push(tail.to_string());
    }
    if out.is_empty() {
        out.push(html.to_string());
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
