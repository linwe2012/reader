#![cfg(feature = "render")]

// Integration tests for `reader_ir::render::{display_list, page_cache}`.
// Requires `pub mod display_list; pub mod page_cache;` to be exposed in `src/render/mod.rs`
// during Phase 6 integration.

use reader_ir::render::display_list::{
    decode_display_list, encode_display_list, text_style_flags, DisplayCommand, DisplayListEncoder,
    PageDisplayList, DISPLAY_LIST_MAGIC, DISPLAY_LIST_VERSION, HEADER_LEN as DL_HEADER_LEN,
};
use reader_ir::render::page_cache::{
    compute_layout_signature, crc32_ieee, decode_page_count_cache, encode_page_count_cache,
    PageCountCache, HEADER_LEN as PC_HEADER_LEN, TRAILER_LEN as PC_TRAILER_LEN,
};

#[test]
fn display_list_full_round_trip_with_nested_clips() {
    let mut enc = DisplayListEncoder::new(1440.0, 2560.0, 0xFFF7_F3EA);
    enc.fill_rect(0.0, 0.0, 1440.0, 96.0, 0.0, 0xFFEDE6D6)
        .stroke_line(64.0, 96.0, 1376.0, 96.0, 2.0, 0xFFB0A899)
        .push_clip_rect(64.0, 128.0, 1312.0, 2300.0)
        .push_clip_rect(80.0, 144.0, 1280.0, 600.0)
        .fill_rect(80.0, 144.0, 1280.0, 600.0, 12.5, 0xFFFFFFFF)
        .draw_image_ref(96.0, 160.0, 1248.0, 568.0, "OPS/images/fig1.webp")
        .pop_clip()
        .draw_text_run(
            64.0,
            820.0,
            42.0,
            980.0,
            0xFF222222,
            text_style_flags::BOLD | text_style_flags::ITALIC | text_style_flags::LINK,
            "Source Han Serif",
            "《红楼梦》第一回 —甄士隐梦幻识通灵",
        )
        .draw_text_run(
            64.0,
            900.0,
            34.0,
            300.0,
            0xFF444444,
            text_style_flags::STRIKE | text_style_flags::MONOSPACE,
            "JetBrains Mono",
            "let x = 42;",
        )
        .pop_clip();

    let encoded = enc.try_finish().expect("display list encode failed");
    assert_eq!(&encoded[..4], DISPLAY_LIST_MAGIC);

    let decoded = decode_display_list(&encoded).expect("display list decode failed");
    assert_eq!(decoded.version, DISPLAY_LIST_VERSION);
    assert_eq!(decoded.width_px, 1440.0);
    assert_eq!(decoded.height_px, 2560.0);
    assert_eq!(decoded.bg_argb, 0xFFF7_F3EA);
    assert_eq!(decoded.commands.len(), 10);

    // Re-encoding the decoded structure must be byte-for-byte identical.
    let reencoded = encode_display_list(&decoded).expect("re-encode failed");
    assert_eq!(reencoded, encoded);

    // Construct explicitly and verify equality.
    let manual = PageDisplayList {
        version: DISPLAY_LIST_VERSION,
        flags: 0,
        width_px: 1440.0,
        height_px: 2560.0,
        bg_argb: 0xFFF7_F3EA,
        commands: decoded.commands.clone(),
    };
    assert_eq!(encode_display_list(&manual).unwrap(), encoded);
}

#[test]
fn display_list_empty_and_error_cases() {
    // Empty input & short slices
    assert!(decode_display_list(&[]).is_err());
    for len in 1..DL_HEADER_LEN {
        assert!(decode_display_list(&vec![0u8; len]).is_err());
    }

    // Valid empty display list
    let empty_bytes = DisplayListEncoder::new(800.0, 600.0, 0xFFFF_FFFF)
        .try_finish()
        .unwrap();
    assert_eq!(empty_bytes.len(), DL_HEADER_LEN);
    let empty = decode_display_list(&empty_bytes).unwrap();
    assert!(empty.commands.is_empty());

    // Corrupt magic
    let mut bad_magic = empty_bytes.clone();
    bad_magic[0..4].copy_from_slice(b"NOPE");
    assert!(decode_display_list(&bad_magic).is_err());

    // Truncated command payload
    let mut enc = DisplayListEncoder::new(800.0, 600.0, 0xFF00_0000);
    enc.fill_rect(1.0, 2.0, 3.0, 4.0, 0.0, 0xFF11_2233)
        .draw_image_ref(0.0, 0.0, 100.0, 100.0, "img/ch1.png")
        .draw_text_run(5.0, 20.0, 18.0, 80.0, 0xFFFF_FFFF, 0, "Serif", "Sample");
    let full = enc.try_finish().unwrap();
    for cut in 0..full.len() {
        assert!(
            decode_display_list(&full[..cut]).is_err(),
            "truncation at {} should fail",
            cut
        );
    }

    // Bogus huge cmd_count
    let mut bogus_count = empty_bytes.clone();
    bogus_count[20..24].copy_from_slice(&500_000u32.to_le_bytes());
    assert!(decode_display_list(&bogus_count).is_err());

    // Trailing garbage
    let mut trailing = empty_bytes.clone();
    trailing.extend_from_slice(&[1, 2, 3]);
    assert!(decode_display_list(&trailing).is_err());

    // Unbalanced clip stack & underflow
    let mut unclosed = DisplayListEncoder::new(100.0, 100.0, 0);
    unclosed.encode_command(&DisplayCommand::PushClipRect {
        x: 0.0,
        y: 0.0,
        w: 10.0,
        h: 10.0,
    });
    assert!(unclosed.clone().try_finish().is_err());
    assert!(decode_display_list(&unclosed.finish()).is_err());

    let mut underflow = DisplayListEncoder::new(100.0, 100.0, 0);
    underflow.encode_command(&DisplayCommand::PopClip);
    assert!(underflow.clone().try_finish().is_err());
    assert!(decode_display_list(&underflow.finish()).is_err());
}

#[test]
fn page_cache_empty_corrupt_truncated_and_checksum() {
    assert!(decode_page_count_cache(&[]).is_err());
    assert_eq!(crc32_ieee(b"123456789"), 0xCBF4_3926);

    let sig = compute_layout_signature(
        1080, 1920, 48.0, 64.0, 48.0, 64.0, 36.0, 1.5, 16.0, 1.35, true, true, false,
    );

    // Empty chapter list
    let empty = PageCountCache::new(sig, Vec::new());
    let empty_bytes = encode_page_count_cache(&empty);
    assert_eq!(empty_bytes.len(), PC_HEADER_LEN + PC_TRAILER_LEN);
    assert_eq!(decode_page_count_cache(&empty_bytes).unwrap(), empty);

    // Normal cache
    let cache = PageCountCache::new(sig, vec![1, 14, 0, 27, 9]);
    assert_eq!(cache.total_pages, 51);
    let encoded = encode_page_count_cache(&cache);
    assert_eq!(decode_page_count_cache(&encoded).unwrap(), cache);

    // Corrupt magic
    let mut bad_magic = encoded.clone();
    bad_magic[0] = b'X';
    assert!(decode_page_count_cache(&bad_magic).is_err());

    // Truncated at every prefix length
    for cut in 0..encoded.len() {
        assert!(
            decode_page_count_cache(&encoded[..cut]).is_err(),
            "truncation at {} should fail",
            cut
        );
    }

    // Trailing byte
    let mut trailing = encoded.clone();
    trailing.push(0xAA);
    assert!(decode_page_count_cache(&trailing).is_err());

    // Bit flip in header, payload, and CRC trailer
    for idx in 0..encoded.len() {
        let mut flipped = encoded.clone();
        flipped[idx] ^= 0x80;
        assert!(
            decode_page_count_cache(&flipped).is_err(),
            "bit flip at {} should fail",
            idx
        );
    }

    // Mismatched total_pages even with recomputed valid CRC
    let bad_total = PageCountCache {
        layout_signature_hash: sig,
        chapter_page_counts: vec![3, 4, 5],
        total_pages: 13,
    };
    assert!(decode_page_count_cache(&encode_page_count_cache(&bad_total)).is_err());
}

#[test]
fn page_cache_signature_sensitive_to_every_field() {
    let base = compute_layout_signature(
        1080, 2400, 48.0, 60.0, 48.0, 60.0, 38.0, 1.55, 14.0, 1.4, true, true, false,
    );
    let mutated: [(&str, u64); 13] = [
        (
            "width_px",
            compute_layout_signature(
                1079, 2400, 48.0, 60.0, 48.0, 60.0, 38.0, 1.55, 14.0, 1.4, true, true, false,
            ),
        ),
        (
            "height_px",
            compute_layout_signature(
                1080, 2401, 48.0, 60.0, 48.0, 60.0, 38.0, 1.55, 14.0, 1.4, true, true, false,
            ),
        ),
        (
            "pad_l",
            compute_layout_signature(
                1080, 2400, 48.25, 60.0, 48.0, 60.0, 38.0, 1.55, 14.0, 1.4, true, true, false,
            ),
        ),
        (
            "pad_t",
            compute_layout_signature(
                1080, 2400, 48.0, 60.25, 48.0, 60.0, 38.0, 1.55, 14.0, 1.4, true, true, false,
            ),
        ),
        (
            "pad_r",
            compute_layout_signature(
                1080, 2400, 48.0, 60.0, 48.25, 60.0, 38.0, 1.55, 14.0, 1.4, true, true, false,
            ),
        ),
        (
            "pad_b",
            compute_layout_signature(
                1080, 2400, 48.0, 60.0, 48.0, 60.25, 38.0, 1.55, 14.0, 1.4, true, true, false,
            ),
        ),
        (
            "font_size_px",
            compute_layout_signature(
                1080, 2400, 48.0, 60.0, 48.0, 60.0, 38.1, 1.55, 14.0, 1.4, true, true, false,
            ),
        ),
        (
            "line_height_mult",
            compute_layout_signature(
                1080, 2400, 48.0, 60.0, 48.0, 60.0, 38.0, 1.56, 14.0, 1.4, true, true, false,
            ),
        ),
        (
            "paragraph_gap_px",
            compute_layout_signature(
                1080, 2400, 48.0, 60.0, 48.0, 60.0, 38.0, 1.55, 14.1, 1.4, true, true, false,
            ),
        ),
        (
            "heading_scale",
            compute_layout_signature(
                1080, 2400, 48.0, 60.0, 48.0, 60.0, 38.0, 1.55, 14.0, 1.41, true, true, false,
            ),
        ),
        (
            "first_line_indent_cjk",
            compute_layout_signature(
                1080, 2400, 48.0, 60.0, 48.0, 60.0, 38.0, 1.55, 14.0, 1.4, false, true, false,
            ),
        ),
        (
            "chapter_page_break",
            compute_layout_signature(
                1080, 2400, 48.0, 60.0, 48.0, 60.0, 38.0, 1.55, 14.0, 1.4, true, false, false,
            ),
        ),
        (
            "vertical_mode",
            compute_layout_signature(
                1080, 2400, 48.0, 60.0, 48.0, 60.0, 38.0, 1.55, 14.0, 1.4, true, true, true,
            ),
        ),
    ];

    for (name, hash) in mutated {
        assert_ne!(hash, base, "signature ignored change to `{}`", name);
    }

    // All 14 signatures (base + 13 mutations) should be pairwise distinct.
    let mut all: Vec<u64> = mutated.iter().map(|(_, h)| *h).collect();
    all.push(base);
    all.sort_unstable();
    all.dedup();
    assert_eq!(all.len(), 14);
}

#[test]
fn page_cache_large_chapter_table_round_trip() {
    let sig = compute_layout_signature(
        1200, 1920, 36.0, 48.0, 36.0, 48.0, 32.0, 1.45, 10.0, 1.25, true, false, false,
    );
    let counts: Vec<u32> = (0..1_200u32).map(|i| (i % 73) + 1).collect();
    let expected_total: u64 = counts.iter().map(|&c| c as u64).sum();

    let cache = PageCountCache::new(sig, counts.clone());
    assert_eq!(cache.total_pages, expected_total);

    let encoded = encode_page_count_cache(&cache);
    assert_eq!(encoded.len(), PC_HEADER_LEN + 1_200 * 4 + PC_TRAILER_LEN);

    let decoded = decode_page_count_cache(&encoded).expect("large table decode failed");
    assert_eq!(decoded.layout_signature_hash, sig);
    assert_eq!(decoded.total_pages, expected_total);
    assert_eq!(decoded.chapter_page_counts, counts);
}
