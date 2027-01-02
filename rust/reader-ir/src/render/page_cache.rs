//! Persistent binary book page-count cache (`RBPC` v1).
//!
//! Stores `(layout_signature_hash, chapter_page_counts, total_pages)` with an
//! IEEE 802.3 CRC-32 trailer so books can reopen with instant global page counts
//! and progress bars whenever viewport/typography settings are unchanged.
//!
//! Wire format (little-endian):
//! - Header (28 bytes):
//!   - `magic: [u8; 4]` = `b"RBPC"`
//!   - `version: u16` = `1`
//!   - `flags: u16` = `0` (reserved)
//!   - `layout_signature_hash: u64`
//!   - `total_pages: u64`
//!   - `chapter_count: u32`
//! - Payload (`chapter_count * 4` bytes):
//!   - `chapter_page_counts: [u32; chapter_count]`
//! - Trailer (4 bytes):
//!   - `crc32: u32` (IEEE CRC-32 over all preceding header + payload bytes)

pub const PAGE_CACHE_MAGIC: &[u8; 4] = b"RBPC";
pub const PAGE_CACHE_VERSION: u16 = 1;
pub const HEADER_LEN: usize = 28;
pub const TRAILER_LEN: usize = 4;
pub const MAX_CHAPTER_COUNT: usize = 1_000_000;
/// Maximum raw byte size allowed when loading an `RBPC` page-count cache file (16 MiB).
pub const MAX_RBPC_FILE_BYTES: u64 = 16 * 1024 * 1024;

/// Cached per-chapter page counts bound to a specific layout configuration signature.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct PageCountCache {
    pub layout_signature_hash: u64,
    pub chapter_page_counts: Vec<u32>,
    pub total_pages: u64,
}

impl PageCountCache {
    /// Builds a [`PageCountCache`] computing `total_pages` as the exact sum of chapter counts.
    pub fn new(layout_signature_hash: u64, chapter_page_counts: Vec<u32>) -> Self {
        let total_pages = chapter_page_counts.iter().map(|&c| c as u64).sum();
        Self {
            layout_signature_hash,
            chapter_page_counts,
            total_pages,
        }
    }
}

/// Computes a deterministic 64-bit signature hash over all pagination-affecting layout settings.
///
/// Uses a domain-separated FNV-1a 64-bit stream followed by a SplitMix64 avalanche finalizer.
/// Normalizes `-0.0` to `+0.0` and canonicalizes `NaN` bit patterns.
#[allow(clippy::too_many_arguments)]
pub fn compute_layout_signature(
    width_px: u32,
    height_px: u32,
    pad_l: f32,
    pad_t: f32,
    pad_r: f32,
    pad_b: f32,
    font_size_px: f32,
    line_height_mult: f32,
    paragraph_gap_px: f32,
    heading_scale: f32,
    first_line_indent_cjk: bool,
    chapter_page_break: bool,
    vertical_mode: bool,
) -> u64 {
    let mut h: u64 = 0xcbf2_9ce4_8422_2325;
    fnv_update(&mut h, b"RBPC-SIG-V1\0");
    fnv_update(&mut h, &width_px.to_le_bytes());
    fnv_update(&mut h, &height_px.to_le_bytes());
    fnv_update(&mut h, &canonical_f32_bits(pad_l).to_le_bytes());
    fnv_update(&mut h, &canonical_f32_bits(pad_t).to_le_bytes());
    fnv_update(&mut h, &canonical_f32_bits(pad_r).to_le_bytes());
    fnv_update(&mut h, &canonical_f32_bits(pad_b).to_le_bytes());
    fnv_update(&mut h, &canonical_f32_bits(font_size_px).to_le_bytes());
    fnv_update(&mut h, &canonical_f32_bits(line_height_mult).to_le_bytes());
    fnv_update(&mut h, &canonical_f32_bits(paragraph_gap_px).to_le_bytes());
    fnv_update(&mut h, &canonical_f32_bits(heading_scale).to_le_bytes());
    let bool_bits: u8 = (first_line_indent_cjk as u8)
        | ((chapter_page_break as u8) << 1)
        | ((vertical_mode as u8) << 2);
    fnv_update(&mut h, &[bool_bits]);

    // SplitMix64 finalizer for strong bit avalanche across single-bit input changes.
    let mut z = h.wrapping_add(0x9e37_79b9_7f4a_7c15);
    z = (z ^ (z >> 30)).wrapping_mul(0xbf58_476d_1ce4_e5b9);
    z = (z ^ (z >> 27)).wrapping_mul(0x94d0_49bb_1331_11eb);
    z ^ (z >> 31)
}

/// Encodes a [`PageCountCache`] into `RBPC` v1 bytes with a trailing IEEE CRC-32 checksum.
pub fn encode_page_count_cache(cache: &PageCountCache) -> Vec<u8> {
    let chapter_count = cache.chapter_page_counts.len();
    let total_len = HEADER_LEN + chapter_count * 4 + TRAILER_LEN;
    let mut out = Vec::with_capacity(total_len);
    out.extend_from_slice(PAGE_CACHE_MAGIC);
    out.extend_from_slice(&PAGE_CACHE_VERSION.to_le_bytes());
    out.extend_from_slice(&0u16.to_le_bytes()); // reserved flags
    out.extend_from_slice(&cache.layout_signature_hash.to_le_bytes());
    out.extend_from_slice(&cache.total_pages.to_le_bytes());
    out.extend_from_slice(&(chapter_count as u32).to_le_bytes());
    for &count in &cache.chapter_page_counts {
        out.extend_from_slice(&count.to_le_bytes());
    }
    let crc = crc32_ieee(&out);
    out.extend_from_slice(&crc.to_le_bytes());
    out
}

/// Loads and checksum-validates an `RBPC` v1 sidecar file from disk (using memory-mapping
/// when the `mmap` feature is enabled, with automatic fallback to `std::io::Read`).
pub fn load_page_count_cache_from_file(path: &std::path::Path) -> Result<PageCountCache, String> {
    let bytes = crate::FileBytes::open_with_cap(path, Some(MAX_RBPC_FILE_BYTES))
        .map_err(|e| format!("Failed to read RBPC cache: {e}"))?;
    decode_page_count_cache(&bytes)
}

/// Decodes and checksum-validates an `RBPC` v1 byte slice. Never panics on corrupt input.
pub fn decode_page_count_cache(bytes: &[u8]) -> Result<PageCountCache, String> {
    if bytes.len() < HEADER_LEN + TRAILER_LEN {
        return Err(format!(
            "truncated RBPC buffer: got {} bytes, need at least {}",
            bytes.len(),
            HEADER_LEN + TRAILER_LEN
        ));
    }
    if &bytes[0..4] != PAGE_CACHE_MAGIC {
        return Err(format!("invalid RBPC magic: {:?}", &bytes[0..4]));
    }
    let version = u16::from_le_bytes([bytes[4], bytes[5]]);
    if version != PAGE_CACHE_VERSION {
        return Err(format!(
            "unsupported RBPC version {} (expected {})",
            version, PAGE_CACHE_VERSION
        ));
    }
    let _flags = u16::from_le_bytes([bytes[6], bytes[7]]);

    let crc_offset = bytes.len() - TRAILER_LEN;
    let expected_crc = u32::from_le_bytes([
        bytes[crc_offset],
        bytes[crc_offset + 1],
        bytes[crc_offset + 2],
        bytes[crc_offset + 3],
    ]);
    let actual_crc = crc32_ieee(&bytes[..crc_offset]);
    if actual_crc != expected_crc {
        return Err(format!(
            "RBPC CRC-32 mismatch: expected {:#010x}, got {:#010x}",
            expected_crc, actual_crc
        ));
    }

    let layout_signature_hash = u64::from_le_bytes([
        bytes[8], bytes[9], bytes[10], bytes[11], bytes[12], bytes[13], bytes[14], bytes[15],
    ]);
    let total_pages = u64::from_le_bytes([
        bytes[16], bytes[17], bytes[18], bytes[19], bytes[20], bytes[21], bytes[22], bytes[23],
    ]);
    let chapter_count =
        u32::from_le_bytes([bytes[24], bytes[25], bytes[26], bytes[27]]) as usize;

    if chapter_count > MAX_CHAPTER_COUNT {
        return Err(format!(
            "RBPC chapter_count {} exceeds max {}",
            chapter_count, MAX_CHAPTER_COUNT
        ));
    }
    let payload_bytes = chapter_count
        .checked_mul(4)
        .ok_or_else(|| "RBPC chapter_count byte size overflow".to_string())?;
    let expected_len = HEADER_LEN
        .checked_add(payload_bytes)
        .and_then(|v| v.checked_add(TRAILER_LEN))
        .ok_or_else(|| "RBPC frame size overflow".to_string())?;
    if bytes.len() != expected_len {
        return Err(format!(
            "RBPC length mismatch: got {} bytes, expected {}",
            bytes.len(),
            expected_len
        ));
    }

    let mut chapter_page_counts = Vec::with_capacity(chapter_count);
    let mut sum_pages: u64 = 0;
    let mut pos = HEADER_LEN;
    for _ in 0..chapter_count {
        let count = u32::from_le_bytes([
            bytes[pos],
            bytes[pos + 1],
            bytes[pos + 2],
            bytes[pos + 3],
        ]);
        chapter_page_counts.push(count);
        sum_pages = sum_pages
            .checked_add(count as u64)
            .ok_or_else(|| "RBPC total_pages sum overflow".to_string())?;
        pos += 4;
    }

    if sum_pages != total_pages {
        return Err(format!(
            "RBPC total_pages mismatch: header says {}, sum of chapters is {}",
            total_pages, sum_pages
        ));
    }

    Ok(PageCountCache {
        layout_signature_hash,
        chapter_page_counts,
        total_pages,
    })
}

/// Computes the standard IEEE 802.3 CRC-32 checksum.
pub fn crc32_ieee(data: &[u8]) -> u32 {
    let mut crc: u32 = 0xFFFF_FFFF;
    for &b in data {
        let idx = ((crc ^ (b as u32)) & 0xFF) as usize;
        crc = CRC32_TABLE[idx] ^ (crc >> 8);
    }
    !crc
}

// ---------------------------------------------------------------------------
// Internal helpers
// ---------------------------------------------------------------------------

const CRC32_TABLE: [u32; 256] = {
    let mut table = [0u32; 256];
    let mut i = 0;
    while i < 256 {
        let mut c = i as u32;
        let mut j = 0;
        while j < 8 {
            if (c & 1) != 0 {
                c = 0xEDB8_8320 ^ (c >> 1);
            } else {
                c >>= 1;
            }
            j += 1;
        }
        table[i] = c;
        i += 1;
    }
    table
};

#[inline]
fn fnv_update(hash: &mut u64, bytes: &[u8]) {
    for &b in bytes {
        *hash ^= b as u64;
        *hash = hash.wrapping_mul(0x0000_0100_0000_01b3);
    }
}

#[inline]
fn canonical_f32_bits(v: f32) -> u32 {
    if v.is_nan() {
        f32::NAN.to_bits()
    } else if v == 0.0 {
        0.0f32.to_bits()
    } else {
        v.to_bits()
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn round_trip_and_crc_validation() {
        let sig = compute_layout_signature(
            1080, 1920, 48.0, 64.0, 48.0, 64.0, 38.0, 1.5, 16.0, 1.35, true, true, false,
        );
        let cache = PageCountCache::new(sig, vec![12, 0, 34, 7, 108]);
        assert_eq!(cache.total_pages, 161);

        let bytes = encode_page_count_cache(&cache);
        let decoded = decode_page_count_cache(&bytes).expect("decode ok");
        assert_eq!(decoded, cache);

        // Any single flipped byte must fail CRC validation (or magic/version check).
        for idx in 0..bytes.len() {
            let mut corrupted = bytes.clone();
            corrupted[idx] ^= 0x01;
            assert!(
                decode_page_count_cache(&corrupted).is_err(),
                "expected corruption error at byte {}",
                idx
            );
        }

        // Every strict prefix must fail cleanly.
        for cut in 0..bytes.len() {
            assert!(decode_page_count_cache(&bytes[..cut]).is_err());
        }
    }

    #[test]
    fn signature_sensitivity_and_empty_cache() {
        let base = compute_layout_signature(
            1080, 1920, 40.0, 50.0, 40.0, 50.0, 36.0, 1.5, 12.0, 1.3, true, true, false,
        );
        let variants = [
            compute_layout_signature(
                1081, 1920, 40.0, 50.0, 40.0, 50.0, 36.0, 1.5, 12.0, 1.3, true, true, false,
            ),
            compute_layout_signature(
                1080, 1921, 40.0, 50.0, 40.0, 50.0, 36.0, 1.5, 12.0, 1.3, true, true, false,
            ),
            compute_layout_signature(
                1080, 1920, 40.5, 50.0, 40.0, 50.0, 36.0, 1.5, 12.0, 1.3, true, true, false,
            ),
            compute_layout_signature(
                1080, 1920, 40.0, 50.5, 40.0, 50.0, 36.0, 1.5, 12.0, 1.3, true, true, false,
            ),
            compute_layout_signature(
                1080, 1920, 40.0, 50.0, 40.5, 50.0, 36.0, 1.5, 12.0, 1.3, true, true, false,
            ),
            compute_layout_signature(
                1080, 1920, 40.0, 50.0, 40.0, 50.5, 36.0, 1.5, 12.0, 1.3, true, true, false,
            ),
            compute_layout_signature(
                1080, 1920, 40.0, 50.0, 40.0, 50.0, 36.5, 1.5, 12.0, 1.3, true, true, false,
            ),
            compute_layout_signature(
                1080, 1920, 40.0, 50.0, 40.0, 50.0, 36.0, 1.55, 12.0, 1.3, true, true, false,
            ),
            compute_layout_signature(
                1080, 1920, 40.0, 50.0, 40.0, 50.0, 36.0, 1.5, 12.5, 1.3, true, true, false,
            ),
            compute_layout_signature(
                1080, 1920, 40.0, 50.0, 40.0, 50.0, 36.0, 1.5, 12.0, 1.35, true, true, false,
            ),
            compute_layout_signature(
                1080, 1920, 40.0, 50.0, 40.0, 50.0, 36.0, 1.5, 12.0, 1.3, false, true, false,
            ),
            compute_layout_signature(
                1080, 1920, 40.0, 50.0, 40.0, 50.0, 36.0, 1.5, 12.0, 1.3, true, false, false,
            ),
            compute_layout_signature(
                1080, 1920, 40.0, 50.0, 40.0, 50.0, 36.0, 1.5, 12.0, 1.3, true, true, true,
            ),
        ];
        for (i, v) in variants.iter().enumerate() {
            assert_ne!(*v, base, "variant {} collided with base signature", i);
        }

        // Canonical -0.0 == +0.0
        assert_eq!(
            compute_layout_signature(
                1080, 1920, -0.0, 0.0, -0.0, 0.0, 36.0, 1.5, -0.0, 1.3, false, false, false,
            ),
            compute_layout_signature(
                1080, 1920, 0.0, -0.0, 0.0, -0.0, 36.0, 1.5, 0.0, 1.3, false, false, false,
            ),
        );

        let empty = PageCountCache::new(base, Vec::new());
        let bytes = encode_page_count_cache(&empty);
        assert_eq!(bytes.len(), HEADER_LEN + TRAILER_LEN);
        assert_eq!(decode_page_count_cache(&bytes).unwrap(), empty);
    }

    #[test]
    fn known_crc32_vector_and_total_mismatch() {
        assert_eq!(crc32_ieee(b"123456789"), 0xCBF4_3926);

        let bad_total = PageCountCache {
            layout_signature_hash: 42,
            chapter_page_counts: vec![5, 6, 7],
            total_pages: 99,
        };
        let bytes = encode_page_count_cache(&bad_total);
        assert!(decode_page_count_cache(&bytes).is_err());
    }

    #[test]
    fn load_from_file_via_mmap_and_errors() {
        let sig = compute_layout_signature(
            1080, 1920, 40.0, 50.0, 40.0, 50.0, 36.0, 1.5, 12.0, 1.3, true, true, false,
        );
        let cache = PageCountCache::new(sig, vec![3, 14, 15, 92]);
        let bytes = encode_page_count_cache(&cache);

        let dir = std::env::temp_dir();
        let pid = std::process::id();
        let path = dir.join(format!("reader_ir_rbpc_mmap_{pid}.rbpc"));
        let empty_path = dir.join(format!("reader_ir_rbpc_empty_{pid}.rbpc"));
        let missing_path = dir.join(format!("reader_ir_rbpc_missing_{pid}.rbpc"));

        std::fs::write(&path, &bytes).unwrap();
        std::fs::write(&empty_path, b"").unwrap();
        let _ = std::fs::remove_file(&missing_path);

        let view = crate::FileBytes::open_with_cap(&path, Some(MAX_RBPC_FILE_BYTES)).unwrap();
        assert_eq!(view.is_mapped(), cfg!(feature = "mmap"));
        drop(view);

        assert_eq!(load_page_count_cache_from_file(&path).unwrap(), cache);
        assert!(load_page_count_cache_from_file(&empty_path).is_err());
        assert!(load_page_count_cache_from_file(&missing_path).is_err());

        let _ = std::fs::remove_file(&path);
        let _ = std::fs::remove_file(&empty_path);
    }
}
