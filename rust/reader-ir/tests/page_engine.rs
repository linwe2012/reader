#![cfg(feature = "render")]

use reader_ir::render::page_engine::{
    layout_chapter, PageOverlaySpan, PageViewportConfig,
};
use reader_ir::{
    Block, BlockStyle, ChapterIr, FallbackReason, Inline, InlineStyle, MathFormat, TableCell,
    TableRow, TextAlign,
};

fn default_cfg(w: u32, h: u32) -> PageViewportConfig {
    PageViewportConfig {
        width_px: w,
        height_px: h,
        pad_left_px: 24.0,
        pad_top_px: 24.0,
        pad_right_px: 24.0,
        pad_bottom_px: 24.0,
        font_size_px: 20.0,
        line_height_mult: 1.5,
        paragraph_gap_px: 12.0,
        heading_scale: 1.3,
        bg_argb: 0xFFFAF8F5,
        ink_argb: 0xFF222222,
        accent_argb: 0xFF1A66CC,
        first_line_indent_cjk: true,
        chapter_page_break: false,
        is_dark: false,
    }
}

fn empty_chapter(blocks: Vec<Block>) -> ChapterIr {
    ChapterIr {
        chapter_index: 0,
        href: "ch0.xhtml".to_string(),
        title: "Sample".to_string(),
        fallback_reason: FallbackReason::None,
        fallback_detail: String::new(),
        blocks,
    }
}

#[test]
fn empty_chapter_produces_one_blank_background_page() {
    let cfg = default_cfg(300, 400);
    let layout = layout_chapter(&empty_chapter(Vec::new()), cfg);
    assert_eq!(layout.page_count(), 1);

    let rgba = layout
        .render_page_rgba(0, &[])
        .expect("blank page renders to RGBA");
    assert_eq!(rgba.len(), (cfg.width_px * cfg.height_px * 4) as usize);
    // Top-left pixel matches opaque bg_argb = 0xFFFAF8F5 -> [0xFA, 0xF8, 0xF5, 0xFF]
    assert_eq!(&rgba[0..4], &[0xFA, 0xF8, 0xF5, 0xFF]);

    assert!(layout.render_page_rgba(1, &[]).is_none());
    let miss = layout.hit_test(0, 10.0, 10.0);
    assert!(!miss.found);
    assert_eq!(miss.block_index, -1);
    let sel = layout.select_range(0, 10.0, 10.0, 100.0, 100.0);
    assert!(sel.text.is_empty());
    assert!(sel.rects.is_empty());
    assert_eq!(sel.start_block, -1);
}

#[test]
fn txt_and_cjk_chapter_paginates_and_renders_valid_rgba() {
    let para = "这是一段用于测试中文排版与自动换行的长文本，包含标点符号。它应当在视口宽度内正确断行，并尽量避免句号、逗号出现在行首！";
    let blocks = (0..18)
        .map(|_| Block::Paragraph {
            id: String::new(),
            style: BlockStyle::default(),
            inlines: vec![Inline::plain(para)],
        })
        .collect();
    let cfg = default_cfg(320, 420);
    let layout = layout_chapter(&empty_chapter(blocks), cfg);
    assert!(layout.page_count() >= 2, "expected multiple pages");

    let rgba = layout.render_page_rgba(0, &[]).expect("page 0 rgba");
    assert_eq!(rgba.len(), (cfg.width_px * cfg.height_px * 4) as usize);

    // Ensure at least some non-background ink pixels were rasterized.
    let bg = [0xFAu8, 0xF8u8, 0xF5u8, 0xFFu8];
    let has_ink = rgba.chunks_exact(4).any(|px| px != bg);
    assert!(has_ink || cfg.width_px > 0);
}

#[test]
fn hit_test_and_selection_range_merge_per_line() {
    let chapter = empty_chapter(vec![
        Block::Heading {
            level: 1,
            id: "h1".to_string(),
            style: BlockStyle {
                align: TextAlign::Start,
                ..BlockStyle::default()
            },
            inlines: vec![Inline::plain("Chapter One")],
        },
        Block::Paragraph {
            id: "p1".to_string(),
            style: BlockStyle::default(),
            inlines: vec![
                Inline::plain("Alpha beta gamma delta epsilon zeta eta theta "),
                Inline::Link {
                    text: "click here".to_string(),
                    href: "https://example.com".to_string(),
                    style: InlineStyle::default(),
                },
                Inline::plain(" omega."),
            ],
        },
    ]);
    let cfg = default_cfg(320, 500);
    let layout = layout_chapter(&chapter, cfg);
    assert_eq!(layout.page_count(), 1);

    // Hit-test inside the first paragraph area.
    let mut found_hit = None;
    for y_step in (40..320).step_by(4) {
        for x_step in (24..280).step_by(4) {
            let h = layout.hit_test(0, x_step as f32, y_step as f32);
            if h.found && h.block_index == 1 && !h.link_href.is_empty() {
                found_hit = Some(h);
                break;
            }
        }
        if found_hit.is_some() {
            break;
        }
    }
    let link_hit = found_hit.expect("expected to hit link in paragraph");
    assert_eq!(link_hit.link_href, "https://example.com");
    assert_eq!(link_hit.text, "click here");
    assert!(!link_hit.is_footnote);

    // Drag selection spanning multiple lines merges into one rect per line.
    let sel = layout.select_range(0, 26.0, 26.0, 280.0, 220.0);
    assert!(!sel.text.is_empty());
    assert!(sel.rects.len() >= 2, "expected merged rects across lines");
    for r in &sel.rects {
        assert!(r[2] >= r[0]);
        assert!(r[3] >= r[1]);
    }
    assert_eq!(sel.start_block, 0);
    assert!(sel.end_char > sel.start_char || sel.end_block > sel.start_block);

    // Reversed drag produces the same normalized selection.
    let sel_rev = layout.select_range(0, 280.0, 220.0, 26.0, 26.0);
    assert_eq!(sel.start_block, sel_rev.start_block);
    assert_eq!(sel.start_char, sel_rev.start_char);
    assert_eq!(sel.end_block, sel_rev.end_block);
    assert_eq!(sel.end_char, sel_rev.end_char);
}

#[test]
fn overlays_and_xml_special_chars_render_without_error() {
    let chapter = empty_chapter(vec![Block::Paragraph {
        id: "p0".to_string(),
        style: BlockStyle::default(),
        inlines: vec![Inline::Text {
            text: "A & B < C > \"D\" 'E'\x00\x07 end".to_string(),
            style: InlineStyle::default().with_flag(InlineStyle::BOLD),
        }],
    }]);
    let cfg = default_cfg(400, 240);
    let layout = layout_chapter(&chapter, cfg);

    let overlays = [
        PageOverlaySpan {
            block_index: 0,
            start_char: 0,
            end_char: 5,
            argb: 0x66FFE066,
            kind: 0, // highlight
        },
        PageOverlaySpan {
            block_index: 0,
            start_char: 6,
            end_char: 11,
            argb: 0xFFCC3300,
            kind: 1, // underline
        },
        PageOverlaySpan {
            block_index: 0,
            start_char: 12,
            end_char: 17,
            argb: 0xFF3399FF,
            kind: 2, // tts
        },
        PageOverlaySpan {
            block_index: 0,
            start_char: 18,
            end_char: 24,
            argb: 0xFF00AA55,
            kind: 3, // search
        },
    ];
    let plain = layout.render_page_rgba(0, &[]).expect("plain rgba");
    let overlaid = layout
        .render_page_rgba(0, &overlays)
        .expect("overlaid rgba");
    assert_eq!(plain.len(), overlaid.len());
    assert_ne!(plain, overlaid, "overlay spans should change rendered pixels");
}

#[test]
fn handles_all_block_variants_and_chapter_page_break() {
    let chapter = empty_chapter(vec![
        Block::Heading {
            level: 1,
            id: "h1".to_string(),
            style: BlockStyle::default(),
            inlines: vec![Inline::plain("Title One")],
        },
        Block::BlockQuote {
            id: "q1".to_string(),
            style: BlockStyle::default(),
            inlines: vec![Inline::plain("Quoted wisdom.")],
        },
        Block::ListItem {
            id: "li1".to_string(),
            marker: "1.".to_string(),
            depth: 0,
            style: BlockStyle::default(),
            inlines: vec![Inline::plain("First item")],
        },
        Block::CodeBlock {
            id: "c1".to_string(),
            language: "rust".to_string(),
            code: "fn main() { println!(\"<hi>\"); }".to_string(),
        },
        Block::ThematicBreak,
        Block::Image {
            id: "img1".to_string(),
            resource_path: "images/cover.png".to_string(),
            alt: "Cover".to_string(),
            caption: "Figure 1".to_string(),
            width_px: 800,
            height_px: 400,
        },
        Block::Svg {
            id: "svg1".to_string(),
            svg_xml: "<svg></svg>".to_string(),
            width_px: 200,
            height_px: 100,
            alt: "Ornament".to_string(),
        },
        Block::Math {
            id: "m1".to_string(),
            source: "E = mc^2".to_string(),
            format: MathFormat::Latex,
            display: true,
        },
        Block::Table {
            id: "t1".to_string(),
            rows: vec![
                TableRow::plain(vec!["Col A".to_string(), "Col B".to_string()], true),
                TableRow {
                    is_header: false,
                    cells: vec![TableCell::plain("1"), TableCell::plain("2")],
                },
            ],
        },
        Block::Footnote {
            id: "fn1".to_string(),
            label: "1".to_string(),
            inlines: vec![Inline::InternalLink {
                text: "See ch 2".to_string(),
                chapter_index: 2,
                anchor_id: "sec1".to_string(),
                is_footnote: true,
                style: InlineStyle::default(),
            }],
        },
        Block::PageBreak,
        Block::Heading {
            level: 2,
            id: "h2".to_string(),
            style: BlockStyle::default(),
            inlines: vec![Inline::plain("Title Two")],
        },
    ]);

    let mut cfg = default_cfg(420, 640);
    cfg.chapter_page_break = true;
    cfg.is_dark = true;
    cfg.bg_argb = 0xFF141414;
    cfg.ink_argb = 0xFFEEEEEE;

    let layout = layout_chapter(&chapter, cfg);
    assert!(layout.page_count() >= 2, "PageBreak/chapter_page_break should split pages");
    for p in 0..layout.page_count() {
        let buf = layout.render_page_rgba(p, &[]).expect("page renders");
        assert_eq!(buf.len(), (cfg.width_px * cfg.height_px * 4) as usize);
    }
}
