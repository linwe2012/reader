//! Separately framed, bounded binary codec (`RBEX` v1) for optional chapter layout extensions.
//!
//! Wire format (little-endian):
//! - Magic: `b"RBEX"` (4 bytes)
//! - Major version: `u16` (= 1; unsupported major versions are rejected)
//! - Minor version: `u16` (= 0)
//! - `chapter_index: u32`
//! - `block_count: u32`
//! - `baseline_fingerprint: u64`
//! - `emitted_features: u32`
//! - `unsupported_layout_flags: u32`
//! - `record_count: u32` (<= MAX_RECORDS)
//! - Followed by `record_count` length-prefixed records:
//!   - `record_type: u16`
//!   - `payload_len: u32` (<= MAX_RECORD_PAYLOAD_BYTES and within remaining buffer)
//!   - `payload: [u8; payload_len]`
//!
//! Unknown `record_type` values are skipped safely by advancing `payload_len` bytes.
//! All block indices, group ranges, nesting, and allocation counts are validated before accepting.

use std::collections::HashMap;

use crate::{
    BorderStyleKind, ChapterLayoutExt, CssLength, CssLengthUnit, GroupRecord, ImageAspectPolicy,
    ImageSizeRecord, LayoutGroupKind, TableCellHeaderMeta, TableHeaderRecord, TableHeaderScope,
    TextAlign, TypographyRecord, WritingDirection,
};

pub const LAYOUT_MAGIC: &[u8; 4] = b"RBEX";
pub const LAYOUT_MAJOR_VERSION: u16 = 1;
pub const LAYOUT_MINOR_VERSION: u16 = 0;

pub const RECORD_TYPOGRAPHY: u16 = 1;
pub const RECORD_GROUP: u16 = 2;
pub const RECORD_IMAGE_SIZE: u16 = 3;
pub const RECORD_TABLE_HEADERS: u16 = 4;

pub const MAX_RECORDS: u32 = 65_536;
pub const MAX_RECORD_PAYLOAD_BYTES: usize = 256 * 1024;
pub const MAX_TABLE_HEADER_CELLS: usize = 4_096;

pub fn encode_chapter_layout(ext: &ChapterLayoutExt) -> Vec<u8> {
    let total_records = ext.typography.len()
        + ext.groups.len()
        + ext.image_sizes.len()
        + ext.table_headers.len();
    let mut out = Vec::with_capacity(36 + total_records * 40);
    out.extend_from_slice(LAYOUT_MAGIC);
    write_u16(&mut out, LAYOUT_MAJOR_VERSION);
    write_u16(&mut out, LAYOUT_MINOR_VERSION);
    write_u32(&mut out, ext.chapter_index);
    write_u32(&mut out, ext.block_count);
    write_u64(&mut out, ext.baseline_fingerprint);
    write_u32(&mut out, ext.emitted_features);
    write_u32(&mut out, ext.unsupported_layout_flags);
    write_u32(&mut out, (total_records as u32).min(MAX_RECORDS));

    let mut emitted = 0u32;
    let mut scratch = Vec::with_capacity(96);

    for rec in &ext.typography {
        if emitted >= MAX_RECORDS {
            break;
        }
        scratch.clear();
        write_u32(&mut scratch, rec.block_index);
        write_u16(&mut scratch, rec.present_flags);
        write_u16(&mut scratch, rec.font_weight);
        scratch.push(rec.font_style);
        write_u16(&mut scratch, rec.font_size_x100);
        write_css_length(&mut scratch, rec.line_height);
        scratch.push(rec.text_align as u8);
        scratch.push(rec.direction as u8);
        write_css_length(&mut scratch, rec.text_indent);
        write_css_length(&mut scratch, rec.margin_top);
        write_css_length(&mut scratch, rec.margin_bottom);
        write_css_length(&mut scratch, rec.margin_start);
        write_css_length(&mut scratch, rec.margin_end);
        scratch.push(rec.text_decoration);
        write_framed_record(&mut out, RECORD_TYPOGRAPHY, &scratch);
        emitted += 1;
    }

    for rec in &ext.groups {
        if emitted >= MAX_RECORDS {
            break;
        }
        scratch.clear();
        write_u32(&mut scratch, rec.group_id);
        write_u32(&mut scratch, rec.parent_group_id);
        scratch.push(rec.kind as u8);
        write_u32(&mut scratch, rec.start_block);
        write_u32(&mut scratch, rec.end_block_exclusive);
        write_i32(&mut scratch, rec.caption_block_index);
        scratch.push(rec.align as u8);
        write_css_length(&mut scratch, rec.width);
        write_css_length(&mut scratch, rec.max_width);
        write_css_length(&mut scratch, rec.padding_top);
        write_css_length(&mut scratch, rec.padding_bottom);
        write_css_length(&mut scratch, rec.padding_start);
        write_css_length(&mut scratch, rec.padding_end);
        write_css_length(&mut scratch, rec.margin_top);
        write_css_length(&mut scratch, rec.margin_bottom);
        write_u16(&mut scratch, rec.border_width_px_x100);
        scratch.push(rec.border_style as u8);
        write_u32(&mut scratch, rec.border_color_argb);
        write_u32(&mut scratch, rec.background_color_argb);
        write_framed_record(&mut out, RECORD_GROUP, &scratch);
        emitted += 1;
    }

    for rec in &ext.image_sizes {
        if emitted >= MAX_RECORDS {
            break;
        }
        scratch.clear();
        write_u32(&mut scratch, rec.block_index);
        write_u32(&mut scratch, rec.containing_group_id);
        write_css_length(&mut scratch, rec.width);
        write_css_length(&mut scratch, rec.max_width);
        write_css_length(&mut scratch, rec.height);
        write_css_length(&mut scratch, rec.max_height);
        scratch.push(rec.aspect_policy as u8);
        scratch.push(u8::from(rec.has_reducible_content_width));
        write_css_length(&mut scratch, rec.reducible_content_width);
        write_framed_record(&mut out, RECORD_IMAGE_SIZE, &scratch);
        emitted += 1;
    }

    for rec in &ext.table_headers {
        if emitted >= MAX_RECORDS {
            break;
        }
        scratch.clear();
        write_u32(&mut scratch, rec.block_index);
        scratch.push(u8::from(rec.has_any_header));
        let count = rec.cells.len().min(MAX_TABLE_HEADER_CELLS);
        write_u32(&mut scratch, count as u32);
        for cell in rec.cells.iter().take(count) {
            write_u16(&mut scratch, cell.row_index);
            write_u16(&mut scratch, cell.col_index);
            scratch.push(u8::from(cell.is_header));
            scratch.push(cell.scope as u8);
        }
        write_framed_record(&mut out, RECORD_TABLE_HEADERS, &scratch);
        emitted += 1;
    }

    out
}

pub fn decode_chapter_layout(data: &[u8]) -> Result<ChapterLayoutExt, String> {
    let mut r = Reader::new(data);
    let magic = r.read_bytes(4)?;
    if magic != LAYOUT_MAGIC {
        return Err("Invalid RBEX magic".to_string());
    }
    let major = r.read_u16()?;
    let _minor = r.read_u16()?;
    if major != LAYOUT_MAJOR_VERSION {
        return Err(format!("Unsupported RBEX major version: {major}"));
    }
    let chapter_index = r.read_u32()?;
    let block_count = r.read_u32()?;
    let baseline_fingerprint = r.read_u64()?;
    let emitted_features = r.read_u32()?;
    let unsupported_layout_flags = r.read_u32()?;
    let record_count = r.read_u32()?;
    if record_count > MAX_RECORDS {
        return Err(format!("RBEX record_count {record_count} exceeds limit"));
    }

    let mut typography = Vec::new();
    let mut groups = Vec::new();
    let mut image_sizes = Vec::new();
    let mut table_headers = Vec::new();
    let mut group_ranges: HashMap<u32, (u32, u32)> = HashMap::new();

    for _ in 0..record_count {
        let rec_type = r.read_u16()?;
        let payload_len = r.read_u32()? as usize;
        if payload_len > MAX_RECORD_PAYLOAD_BYTES {
            return Err(format!(
                "RBEX record payload_len {payload_len} exceeds limit"
            ));
        }
        let payload = r.read_bytes(payload_len)?;
        let mut pr = Reader::new(payload);
        match rec_type {
            RECORD_TYPOGRAPHY => {
                let block_index = pr.read_u32()?;
                if block_index >= block_count {
                    return Err(format!(
                        "RBEX typography block_index {block_index} >= block_count {block_count}"
                    ));
                }
                let present_flags = pr.read_u16()?;
                let font_weight = pr.read_u16()?;
                let font_style = pr.read_u8()?;
                let font_size_x100 = pr.read_u16()?;
                let line_height = read_css_length(&mut pr)?;
                let text_align = TextAlign::from_u8(pr.read_u8()?);
                let direction = WritingDirection::from_u8(pr.read_u8()?);
                let text_indent = read_css_length(&mut pr)?;
                let margin_top = read_css_length(&mut pr)?;
                let margin_bottom = read_css_length(&mut pr)?;
                let margin_start = read_css_length(&mut pr)?;
                let margin_end = read_css_length(&mut pr)?;
                let text_decoration = pr.read_u8()?;
                typography.push(TypographyRecord {
                    block_index,
                    present_flags,
                    font_weight,
                    font_style,
                    font_size_x100,
                    line_height,
                    text_align,
                    direction,
                    text_indent,
                    margin_top,
                    margin_bottom,
                    margin_start,
                    margin_end,
                    text_decoration,
                    ..TypographyRecord::default()
                });
            }
            RECORD_GROUP => {
                let group_id = pr.read_u32()?;
                let parent_group_id = pr.read_u32()?;
                let kind = LayoutGroupKind::from_u8(pr.read_u8()?)
                    .ok_or_else(|| "Invalid RBEX group kind".to_string())?;
                let start_block = pr.read_u32()?;
                let end_block_exclusive = pr.read_u32()?;
                let caption_block_index = pr.read_i32()?;
                if group_id == 0 || group_ranges.contains_key(&group_id) {
                    return Err(format!("Invalid or duplicate RBEX group_id {group_id}"));
                }
                if start_block >= end_block_exclusive || end_block_exclusive > block_count {
                    return Err(format!(
                        "Invalid RBEX group range [{start_block}, {end_block_exclusive}) for block_count {block_count}"
                    ));
                }
                if caption_block_index >= 0 {
                    let cap = caption_block_index as u32;
                    if cap < start_block || cap >= end_block_exclusive {
                        return Err(format!(
                            "Invalid RBEX caption_block_index {caption_block_index} outside group range"
                        ));
                    }
                }
                if parent_group_id != 0 {
                    let Some(&(p_start, p_end)) = group_ranges.get(&parent_group_id) else {
                        return Err(format!(
                            "RBEX group {group_id} references unknown/later parent {parent_group_id}"
                        ));
                    };
                    if start_block < p_start || end_block_exclusive > p_end {
                        return Err(format!(
                            "RBEX group {group_id} range crosses parent {parent_group_id} range"
                        ));
                    }
                } else {
                    // Validate no crossing with any earlier root group
                    for &(other_start, other_end) in group_ranges.values() {
                        let overlaps = start_block < other_end && other_start < end_block_exclusive;
                        let nested = (start_block >= other_start && end_block_exclusive <= other_end)
                            || (other_start >= start_block && other_end <= end_block_exclusive);
                        if overlaps && !nested {
                            return Err(format!("RBEX group {group_id} crosses an existing group range"));
                        }
                    }
                }
                let align = TextAlign::from_u8(pr.read_u8()?);
                let width = read_css_length(&mut pr)?;
                let max_width = read_css_length(&mut pr)?;
                let padding_top = read_css_length(&mut pr)?;
                let padding_bottom = read_css_length(&mut pr)?;
                let padding_start = read_css_length(&mut pr)?;
                let padding_end = read_css_length(&mut pr)?;
                let margin_top = read_css_length(&mut pr)?;
                let margin_bottom = read_css_length(&mut pr)?;
                let border_width_px_x100 = pr.read_u16()?;
                let border_style = BorderStyleKind::from_u8(pr.read_u8()?)
                    .ok_or_else(|| "Invalid RBEX border style".to_string())?;
                let border_color_argb = pr.read_u32()?;
                let background_color_argb = pr.read_u32()?;

                group_ranges.insert(group_id, (start_block, end_block_exclusive));
                groups.push(GroupRecord {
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
            RECORD_IMAGE_SIZE => {
                let block_index = pr.read_u32()?;
                if block_index >= block_count {
                    return Err(format!(
                        "RBEX image block_index {block_index} >= block_count {block_count}"
                    ));
                }
                let containing_group_id = pr.read_u32()?;
                let width = read_css_length(&mut pr)?;
                let max_width = read_css_length(&mut pr)?;
                let height = read_css_length(&mut pr)?;
                let max_height = read_css_length(&mut pr)?;
                let aspect_policy = ImageAspectPolicy::from_u8(pr.read_u8()?)
                    .ok_or_else(|| "Invalid RBEX image aspect policy".to_string())?;
                let has_reducible_content_width = pr.read_u8()? != 0;
                let reducible_content_width = read_css_length(&mut pr)?;
                image_sizes.push(ImageSizeRecord {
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
            RECORD_TABLE_HEADERS => {
                let block_index = pr.read_u32()?;
                if block_index >= block_count {
                    return Err(format!(
                        "RBEX table block_index {block_index} >= block_count {block_count}"
                    ));
                }
                let has_any_header = pr.read_u8()? != 0;
                let cell_count = pr.read_u32()? as usize;
                if cell_count > MAX_TABLE_HEADER_CELLS {
                    return Err(format!(
                        "RBEX table header cell_count {cell_count} exceeds limit"
                    ));
                }
                let mut cells = Vec::with_capacity(cell_count);
                for _ in 0..cell_count {
                    let row_index = pr.read_u16()?;
                    let col_index = pr.read_u16()?;
                    let is_header = pr.read_u8()? != 0;
                    let scope = TableHeaderScope::from_u8(pr.read_u8()?)
                        .ok_or_else(|| "Invalid RBEX table header scope".to_string())?;
                    cells.push(TableCellHeaderMeta {
                        row_index,
                        col_index,
                        is_header,
                        scope,
                    });
                }
                table_headers.push(TableHeaderRecord {
                    block_index,
                    has_any_header,
                    cells,
                });
            }
            _ => {
                // Unknown optional record type: safely skipped because payload is length-prefixed.
            }
        }
    }

    Ok(ChapterLayoutExt {
        chapter_index,
        block_count,
        baseline_fingerprint,
        emitted_features,
        unsupported_layout_flags,
        typography,
        groups,
        image_sizes,
        table_headers,
    })
}

fn write_framed_record(out: &mut Vec<u8>, rec_type: u16, payload: &[u8]) {
    write_u16(out, rec_type);
    write_u32(out, payload.len() as u32);
    out.extend_from_slice(payload);
}

fn write_css_length(out: &mut Vec<u8>, len: CssLength) {
    out.push(len.unit as u8);
    write_i32(out, len.value_x100);
}

fn read_css_length(r: &mut Reader<'_>) -> Result<CssLength, String> {
    let unit_raw = r.read_u8()?;
    let unit = CssLengthUnit::from_u8(unit_raw)
        .ok_or_else(|| format!("Invalid RBEX CssLengthUnit: {unit_raw}"))?;
    let val = r.read_i32()?;
    Ok(CssLength::new(unit, val))
}

fn write_u16(out: &mut Vec<u8>, v: u16) {
    out.extend_from_slice(&v.to_le_bytes());
}

fn write_u32(out: &mut Vec<u8>, v: u32) {
    out.extend_from_slice(&v.to_le_bytes());
}

fn write_i32(out: &mut Vec<u8>, v: i32) {
    out.extend_from_slice(&v.to_le_bytes());
}

fn write_u64(out: &mut Vec<u8>, v: u64) {
    out.extend_from_slice(&v.to_le_bytes());
}

struct Reader<'a> {
    data: &'a [u8],
    pos: usize,
}

impl<'a> Reader<'a> {
    fn new(data: &'a [u8]) -> Self {
        Self { data, pos: 0 }
    }

    fn read_bytes(&mut self, n: usize) -> Result<&'a [u8], String> {
        let end = self
            .pos
            .checked_add(n)
            .ok_or_else(|| "RBEX integer overflow".to_string())?;
        if end > self.data.len() {
            return Err("Unexpected EOF in RBEX stream".to_string());
        }
        let slice = &self.data[self.pos..end];
        self.pos = end;
        Ok(slice)
    }

    fn read_u8(&mut self) -> Result<u8, String> {
        Ok(self.read_bytes(1)?[0])
    }

    fn read_u16(&mut self) -> Result<u16, String> {
        let b = self.read_bytes(2)?;
        Ok(u16::from_le_bytes([b[0], b[1]]))
    }

    fn read_u32(&mut self) -> Result<u32, String> {
        let b = self.read_bytes(4)?;
        Ok(u32::from_le_bytes([b[0], b[1], b[2], b[3]]))
    }

    fn read_i32(&mut self) -> Result<i32, String> {
        let b = self.read_bytes(4)?;
        Ok(i32::from_le_bytes([b[0], b[1], b[2], b[3]]))
    }

    fn read_u64(&mut self) -> Result<u64, String> {
        let b = self.read_bytes(8)?;
        Ok(u64::from_le_bytes([
            b[0], b[1], b[2], b[3], b[4], b[5], b[6], b[7],
        ]))
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::{layout_features, typography_flags};

    #[test]
    fn roundtrip_full_layout_extension_and_skip_unknown_record() {
        let ext = ChapterLayoutExt {
            chapter_index: 2,
            block_count: 10,
            baseline_fingerprint: 0x1234_5678_9abc_def0,
            emitted_features: layout_features::ALL,
            unsupported_layout_flags: 0,
            typography: vec![TypographyRecord {
                block_index: 3,
                present_flags: typography_flags::FONT_SIZE
                    | typography_flags::LINE_HEIGHT
                    | typography_flags::MARGIN_TOP
                    | typography_flags::TEXT_INDENT,
                font_weight: 700,
                font_style: 0,
                font_size_x100: 120,
                line_height: CssLength::new(CssLengthUnit::Em, 100),
                text_align: TextAlign::Start,
                direction: WritingDirection::Ltr,
                text_indent: CssLength::zero(),
                margin_top: CssLength::new(CssLengthUnit::Em, 40),
                margin_bottom: CssLength::absent(),
                margin_start: CssLength::absent(),
                margin_end: CssLength::absent(),
                text_decoration: 0,
                ..TypographyRecord::default()
            }],
            groups: vec![GroupRecord {
                group_id: 1,
                parent_group_id: 0,
                kind: LayoutGroupKind::Figure,
                start_block: 1,
                end_block_exclusive: 3,
                caption_block_index: 2,
                align: TextAlign::Center,
                width: CssLength::new(CssLengthUnit::Percent, 5000),
                max_width: CssLength::absent(),
                padding_top: CssLength::zero(),
                padding_bottom: CssLength::zero(),
                padding_start: CssLength::zero(),
                padding_end: CssLength::zero(),
                margin_top: CssLength::new(CssLengthUnit::Em, 50),
                margin_bottom: CssLength::new(CssLengthUnit::Em, 50),
                border_width_px_x100: 100,
                border_style: BorderStyleKind::Solid,
                border_color_argb: 0xFF888888,
                background_color_argb: 0,
            }],
            image_sizes: vec![ImageSizeRecord {
                block_index: 1,
                containing_group_id: 1,
                width: CssLength::new(CssLengthUnit::Percent, 10000),
                max_width: CssLength::absent(),
                height: CssLength::auto(),
                max_height: CssLength::absent(),
                aspect_policy: ImageAspectPolicy::Intrinsic,
                has_reducible_content_width: true,
                reducible_content_width: CssLength::new(CssLengthUnit::Percent, 5000),
            }],
            table_headers: vec![TableHeaderRecord {
                block_index: 5,
                has_any_header: true,
                cells: vec![TableCellHeaderMeta {
                    row_index: 0,
                    col_index: 1,
                    is_header: true,
                    scope: TableHeaderScope::Col,
                }],
            }],
        };

        let mut bytes = encode_chapter_layout(&ext);
        let decoded = decode_chapter_layout(&bytes).expect("decode roundtrip");
        assert_eq!(decoded, ext);

        // Append an unknown record type 999 and increment record_count in header (offset 32..36).
        let old_count = u32::from_le_bytes(bytes[32..36].try_into().unwrap());
        bytes[32..36].copy_from_slice(&(old_count + 1).to_le_bytes());
        write_framed_record(&mut bytes, 999, &[1, 2, 3, 4, 5, 6, 7]);
        let decoded_with_unknown = decode_chapter_layout(&bytes).expect("skip unknown record");
        assert_eq!(decoded_with_unknown, ext);
    }

    #[test]
    fn rejects_unsupported_major_version_and_crossing_groups_and_truncated() {
        let ext = ChapterLayoutExt {
            chapter_index: 0,
            block_count: 5,
            baseline_fingerprint: 1,
            emitted_features: layout_features::GROUPS,
            unsupported_layout_flags: 0,
            groups: vec![
                GroupRecord {
                    group_id: 1,
                    parent_group_id: 0,
                    kind: LayoutGroupKind::Box,
                    start_block: 0,
                    end_block_exclusive: 3,
                    caption_block_index: -1,
                    ..GroupRecord::default()
                },
                GroupRecord {
                    group_id: 2,
                    parent_group_id: 0,
                    kind: LayoutGroupKind::Box,
                    start_block: 2,
                    end_block_exclusive: 5,
                    caption_block_index: -1,
                    ..GroupRecord::default()
                },
            ],
            ..ChapterLayoutExt::default()
        };
        let crossing = encode_chapter_layout(&ext);
        assert!(decode_chapter_layout(&crossing).is_err());

        let mut bad_ver = encode_chapter_layout(&ChapterLayoutExt::default());
        bad_ver[4..6].copy_from_slice(&2u16.to_le_bytes());
        assert!(decode_chapter_layout(&bad_ver).is_err());

        // Truncated
        assert!(decode_chapter_layout(&bad_ver[..10]).is_err());
    }
}
