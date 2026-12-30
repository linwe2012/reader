use reader_ir::codec::{
    decode_chapter_full, decode_chapter_with_layout, decode_manifest, encode_chapter_with_layout,
    encode_chapter_with_layout_and_limits, encode_manifest, DIRECTORY_ENTRY_SIZE, FORMAT_VERSION,
    HEADER_FLAG_OVERFLOW_OMISSION, HEADER_SIZE, KIND_CHAPTER, KIND_MANIFEST,
    MAX_GROUP_NESTING_DEPTH, SECTION_FLAG_PRESENTATION, SECTION_FLAG_REQUIRED,
    SECTION_STYLE_DICTIONARY,
};
use reader_ir::parser::html::{parse_html_to_chapter_with_layout, HtmlLayoutContext};
use reader_ir::{
    compute_chapter_baseline_fingerprint, layout_features, typography_flags, Block, BlockStyle,
    BookFormatKind, BookManifest, ChapterIr, ChapterLayoutExt, ChapterRef, CssLength,
    CssLengthUnit, FallbackReason, FontFamilyKind, GroupRecord, ImageAspectPolicy,
    ImageSizeRecord, Inline, InlineStyle, LayoutGroupKind, RendererCapabilities, TableCell,
    TableCellHeaderMeta, TableHeaderRecord, TableHeaderScope, TableRow, TextAlign, TocNode,
    TypographyRecord, WritingDirection,
};

fn sample_manifest() -> BookManifest {
    BookManifest {
        format: BookFormatKind::Epub,
        title: "Golden Book".to_string(),
        author: "Ada Lovelace".to_string(),
        language: "en".to_string(),
        cover_resource: "images/cover.png".to_string(),
        fallback_reason: FallbackReason::None,
        fallback_detail: String::new(),
        chapters: vec![ChapterRef {
            index: 0,
            href: "text/ch01.xhtml".to_string(),
            title: "Chapter 1".to_string(),
            estimated_chars: 420,
        }],
        toc: vec![TocNode {
            title: "Chapter 1".to_string(),
            href: "text/ch01.xhtml".to_string(),
            chapter_index: 0,
            anchor_id: "ch1".to_string(),
            level: 0,
        }],
        writing_direction: WritingDirection::Ltr,
    }
}

fn sample_chapter_with_layout() -> (ChapterIr, ChapterLayoutExt) {
    let chapter = ChapterIr {
        chapter_index: 0,
        href: "text/ch01.xhtml".to_string(),
        title: "Chapter 1".to_string(),
        fallback_reason: FallbackReason::None,
        fallback_detail: String::new(),
        blocks: vec![
            Block::Heading {
                level: 1,
                id: "ch1".to_string(),
                style: BlockStyle {
                    align: TextAlign::Center,
                    ..BlockStyle::default()
                },
                inlines: vec![Inline::Text {
                    text: "Chapter 1".to_string(),
                    style: InlineStyle::default().with_flag(InlineStyle::BOLD),
                }],
            },
            Block::Paragraph {
                id: "p1".to_string(),
                style: BlockStyle::default(),
                inlines: vec![Inline::plain("Hello world.")],
            },
            Block::Image {
                id: "img1".to_string(),
                resource_path: "images/fig1.png".to_string(),
                alt: "Fig 1".to_string(),
                caption: "Caption 1".to_string(),
                width_px: 640,
                height_px: 480,
            },
            Block::Table {
                id: "tbl1".to_string(),
                rows: vec![
                    TableRow {
                        is_header: true,
                        cells: vec![TableCell::plain("Col A"), TableCell::plain("Col B")],
                    },
                    TableRow::plain(vec!["1".to_string(), "2".to_string()], false),
                ],
            },
        ],
    };

    let ext = ChapterLayoutExt {
        chapter_index: 0,
        block_count: chapter.blocks.len() as u32,
        baseline_fingerprint: compute_chapter_baseline_fingerprint(&chapter),
        emitted_features: layout_features::ALL,
        unsupported_layout_flags: 0,
        typography: vec![
            TypographyRecord {
                block_index: 0,
                present_flags: typography_flags::FONT_WEIGHT
                    | typography_flags::FONT_SIZE
                    | typography_flags::TEXT_ALIGN
                    | typography_flags::FONT_FAMILY,
                font_weight: 700,
                font_size_x100: 140,
                text_align: TextAlign::Center,
                font_family_kind: FontFamilyKind::Serif,
                font_family_name: "Georgia".to_string(),
                ..TypographyRecord::default()
            },
            TypographyRecord {
                block_index: 1,
                present_flags: typography_flags::FONT_FAMILY | typography_flags::LINE_HEIGHT,
                line_height: CssLength::new(CssLengthUnit::Unitless, 150),
                font_family_kind: FontFamilyKind::SansSerif,
                font_family_name: "Helvetica Neue".to_string(),
                ..TypographyRecord::default()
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
    (chapter, ext)
}

#[test]
fn v4_header_version_and_manifest_roundtrip() {
    let m = sample_manifest();
    let bytes = encode_manifest(&m);
    assert_eq!(&bytes[0..4], b"RBIR");
    assert_eq!(u16::from_le_bytes([bytes[4], bytes[5]]), FORMAT_VERSION);
    assert_eq!(bytes[6], KIND_MANIFEST);
    assert_eq!(u32::from_le_bytes(bytes[8..12].try_into().unwrap()) as usize, bytes.len());
    let decoded = decode_manifest(&bytes).expect("manifest roundtrip");
    assert_eq!(decoded, m);

    // Reject v3 and v5
    let mut bad_v3 = bytes.clone();
    bad_v3[4..6].copy_from_slice(&3u16.to_le_bytes());
    assert!(decode_manifest(&bad_v3).is_err());

    let mut bad_v5 = bytes.clone();
    bad_v5[4..6].copy_from_slice(&5u16.to_le_bytes());
    assert!(decode_manifest(&bad_v5).is_err());
}

#[test]
fn v4_selective_feature_mask_skipping_and_html_font_family_cascade() {
    let html = r#"
    <html>
      <head>
        <style>
          body { font-family: "Georgia", serif; font-size: 1em; }
          .sans-note { font-family: "Helvetica Neue", Arial, sans-serif; font-size: 1.15em; }
          .code-box { font-family: "Courier New", monospace; }
          figure { width: 80%; margin: 0 auto; }
          figure > img { width: 50%; height: auto; }
        </style>
      </head>
      <body>
        <p id="p0">Serif paragraph inherited from body.</p>
        <p id="p1" class="sans-note">Sans note paragraph.</p>
        <p id="p2" class="code-box">Monospace paragraph.</p>
        <figure><img src="img.png" alt="pic" /></figure>
      </body>
    </html>
    "#;

    let caps = RendererCapabilities::default();
    let ctx_all = HtmlLayoutContext {
        feature_mask: layout_features::ALL,
        ..HtmlLayoutContext::default()
    };
    let (ch_all, ext_all) =
        parse_html_to_chapter_with_layout(html, 0, "ch0.xhtml", "Ch 0", caps, &ctx_all);
    let ext = ext_all.expect("expected layout ext");
    assert_eq!(ext.typography.len(), 3);
    assert_eq!(ext.typography[0].font_family_kind, FontFamilyKind::Serif);
    assert_eq!(ext.typography[0].font_family_name, "Georgia");
    assert_eq!(ext.typography[1].font_family_kind, FontFamilyKind::SansSerif);
    assert_eq!(ext.typography[1].font_family_name, "Helvetica Neue");
    assert_eq!(ext.typography[1].font_size_x100, 115);
    assert_eq!(ext.typography[2].font_family_kind, FontFamilyKind::Monospace);
    assert_eq!(ext.typography[2].font_family_name, "Courier New");

    // Verify canonical ChapterIr invariance across masks 0, 2, 4, 6, ALL
    for mask in [
        0u32,
        layout_features::GROUPS,
        layout_features::IMAGE_SIZE,
        layout_features::GROUPS | layout_features::IMAGE_SIZE,
        layout_features::ALL,
    ] {
        let ctx = HtmlLayoutContext {
            feature_mask: mask,
            ..HtmlLayoutContext::default()
        };
        let (ch_m, _) =
            parse_html_to_chapter_with_layout(html, 0, "ch0.xhtml", "Ch 0", caps, &ctx);
        assert_eq!(ch_m, ch_all, "baseline chapter must be invariant for mask={mask}");
    }

    // Encode with ALL, then selectively decode with mask 0, TYPOGRAPHY only, IMAGE_SIZE only
    let wire = encode_chapter_with_layout(&ch_all, Some(&ext));
    assert_eq!(wire[6], KIND_CHAPTER);

    let (dec0, lay0) = decode_chapter_with_layout(&wire, 0).expect("decode mask 0");
    assert_eq!(dec0, ch_all);
    assert!(lay0.is_none());

    let (_, lay_typo) =
        decode_chapter_with_layout(&wire, layout_features::TYPOGRAPHY).expect("decode typo only");
    let lay_typo = lay_typo.unwrap();
    assert_eq!(lay_typo.typography, ext.typography);
    assert!(lay_typo.groups.is_empty());
    assert!(lay_typo.image_sizes.is_empty());

    let (_, lay_img) =
        decode_chapter_with_layout(&wire, layout_features::IMAGE_SIZE).expect("decode img only");
    let lay_img = lay_img.unwrap();
    assert!(lay_img.typography.is_empty());
    assert!(lay_img.groups.is_empty());
    assert_eq!(lay_img.image_sizes, ext.image_sizes);
    assert!(lay_img.image_sizes[0].has_reducible_content_width);
    assert_eq!(
        lay_img.image_sizes[0].reducible_content_width,
        CssLength::new(CssLengthUnit::Percent, 4000)
    );
}

#[test]
fn v4_overflow_omission_sets_header_flag_and_keeps_baseline() {
    let (ch, ext) = sample_chapter_with_layout();
    // Set max_records = 1 so typography (2 records) overflows and is omitted with HEADER_FLAG_OVERFLOW_OMISSION
    let wire = encode_chapter_with_layout_and_limits(&ch, Some(&ext), 1, 1024 * 1024);
    let decoded = decode_chapter_full(&wire, layout_features::ALL).expect("decode after overflow");
    assert_eq!(decoded.chapter, ch);
    assert_ne!(decoded.header_flags & HEADER_FLAG_OVERFLOW_OMISSION, 0);
    let lay = decoded.layout.expect("other presentation sections remain");
    assert!(lay.typography.is_empty());
    assert_eq!(lay.emitted_features & layout_features::TYPOGRAPHY, 0);
    assert_eq!(lay.groups, ext.groups);
}

#[test]
fn v4_malformed_optional_section_discarded_vs_required_rejected() {
    let (ch, ext) = sample_chapter_with_layout();
    let wire = encode_chapter_with_layout(&ch, Some(&ext));

    // Locate SECTION_STYLE_DICTIONARY directory entry and corrupt its payload with invalid CssLengthUnit (255)
    let dir_count = u16::from_le_bytes(wire[12..14].try_into().unwrap()) as usize;
    let mut style_dict_entry_idx = None;
    let mut style_dict_offset = 0usize;
    for i in 0..dir_count {
        let base = HEADER_SIZE + i * DIRECTORY_ENTRY_SIZE;
        let sec_type = u16::from_le_bytes(wire[base..base + 2].try_into().unwrap());
        if sec_type == SECTION_STYLE_DICTIONARY {
            style_dict_entry_idx = Some(i);
            style_dict_offset = u32::from_le_bytes(wire[base + 4..base + 8].try_into().unwrap()) as usize;
            break;
        }
    }
    let idx = style_dict_entry_idx.expect("style dict present");

    // 1. Optional presentation section corrupted -> discarded cleanly, baseline still decodes
    let mut corrupted_optional = wire.clone();
    // Byte 7 of StyleDictEntry is line_height_unit
    corrupted_optional[style_dict_offset + 7] = 250;
    let decoded = decode_chapter_full(&corrupted_optional, layout_features::ALL)
        .expect("optional section corruption should discard cleanly");
    assert_eq!(decoded.chapter, ch);
    assert_eq!(decoded.discarded_presentation_sections, 1);
    let lay = decoded.layout.expect("remaining sections still present");
    assert!(lay.typography.is_empty());
    assert_eq!(lay.groups, ext.groups);

    // 2. Same corruption when SECTION_FLAG_REQUIRED is set -> entire decode rejected
    let mut corrupted_required = corrupted_optional;
    let flags_off = HEADER_SIZE + idx * DIRECTORY_ENTRY_SIZE + 2;
    corrupted_required[flags_off..flags_off + 2]
        .copy_from_slice(&(SECTION_FLAG_REQUIRED | SECTION_FLAG_PRESENTATION).to_le_bytes());
    assert!(decode_chapter_full(&corrupted_required, layout_features::ALL).is_err());
}

#[test]
fn v4_rejects_group_nesting_depth_over_limit() {
    let (ch, mut ext) = sample_chapter_with_layout();
    ext.groups.clear();
    for depth in 1..=(MAX_GROUP_NESTING_DEPTH as u32 + 1) {
        ext.groups.push(GroupRecord {
            group_id: depth,
            parent_group_id: depth - 1,
            kind: LayoutGroupKind::Box,
            start_block: 0,
            end_block_exclusive: 2,
            caption_block_index: -1,
            ..GroupRecord::default()
        });
    }
    let wire = encode_chapter_with_layout(&ch, Some(&ext));
    // Optional groups section is discarded when nesting depth > 32
    let decoded = decode_chapter_full(&wire, layout_features::GROUPS).expect("discard deep groups");
    assert_eq!(decoded.discarded_presentation_sections, 1);
    assert!(decoded.layout.map(|l| l.groups.is_empty()).unwrap_or(true));
}

#[test]
fn v4_bounded_decoder_fuzz_never_panics() {
    let (ch, ext) = sample_chapter_with_layout();
    let base = encode_chapter_with_layout(&ch, Some(&ext));

    // Deterministic LCG PRNG for reproducible fuzzing
    let mut seed: u64 = 0x5EED_CAFE_BABE_1234;
    let mut next_u64 = || {
        seed = seed.wrapping_mul(6364136223846793005).wrapping_add(1442695040888963407);
        seed
    };

    // 1. Every truncation length
    for len in 0..base.len() {
        let _ = decode_chapter_full(&base[..len], layout_features::ALL);
    }

    // 2. 500 random bit/byte mutations across header, directory, and payloads
    for _ in 0..500 {
        let mut mutated = base.clone();
        let flips = ((next_u64() % 6) + 1) as usize;
        for _ in 0..flips {
            let pos = (next_u64() as usize) % mutated.len();
            mutated[pos] ^= (next_u64() & 0xFF) as u8;
        }
        let _ = decode_chapter_full(&mutated, layout_features::ALL);
        let _ = decode_manifest(&mutated);
    }
}
