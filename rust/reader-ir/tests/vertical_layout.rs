#![cfg(feature = "render")]

use reader_ir::render::page_engine::{PageOverlaySpan, PageViewportConfig};
use reader_ir::render::vertical_layout::{
    count_vertical_chapter_pages, layout_vertical_chapter,
};
use reader_ir::{Block, BlockStyle, ChapterIr, FallbackReason, Inline, InlineStyle, MathFormat, TableRow};

fn base_cfg() -> PageViewportConfig {
    PageViewportConfig {
        width_px: 360,
        height_px: 260,
        pad_left_px: 20.0,
        pad_top_px: 20.0,
        pad_right_px: 20.0,
        pad_bottom_px: 20.0,
        font_size_px: 24.0,
        line_height_mult: 1.5,
        paragraph_gap_px: 12.0,
        heading_scale: 1.25,
        bg_argb: 0xFFFFFFFF,
        ink_argb: 0xFF111111,
        accent_argb: 0xFF0055AA,
        first_line_indent_cjk: false,
        chapter_page_break: false,
        is_dark: false,
    }
}

fn make_chapter(blocks: Vec<Block>) -> ChapterIr {
    ChapterIr {
        chapter_index: 0,
        href: "ch0.xhtml".to_string(),
        title: "Vertical Test".to_string(),
        fallback_reason: FallbackReason::None,
        fallback_detail: String::new(),
        blocks,
    }
}

#[test]
fn columns_progress_right_to_left_and_chars_top_to_bottom() {
    let cfg = base_cfg();
    // Content height = 260 - 40 = 220px -> 9 CJK chars per column at 24px.
    let ch = make_chapter(vec![Block::Paragraph {
        id: String::new(),
        style: BlockStyle::default(),
        inlines: vec![Inline::plain("一二三四五六七八九十甲乙丙")],
    }]);
    let layout = layout_vertical_chapter(&ch, cfg);
    assert_eq!(layout.page_count(), 1);
    assert_eq!(count_vertical_chapter_pages(&ch, cfg), 1);

    let first = layout.hit_test(0, 360.0 - 20.0 - 12.0, 20.0 + 12.0);
    assert!(first.found, "first char should hit top-right column");
    assert_eq!(first.text, "一");
    assert!((first.rect_left - (360.0 - 20.0 - 24.0)).abs() < 0.1);
    assert!((first.rect_right - (360.0 - 20.0)).abs() < 0.1);
    assert!((first.rect_top - 20.0).abs() < 0.1);

    let second = layout.hit_test(0, 360.0 - 20.0 - 12.0, 20.0 + 24.0 + 12.0);
    assert!(second.found);
    assert_eq!(second.text, "二");
    assert!(second.rect_top > first.rect_top, "characters flow top-to-bottom");

    // Second column sits left of the first column by column_stride = 24 * 1.5 = 36px.
    let col2_x = 360.0 - 20.0 - 36.0 - 12.0;
    let col2_first = layout.hit_test(0, col2_x, 20.0 + 12.0);
    assert!(col2_first.found, "second column should exist to the left");
    assert_eq!(col2_first.text, "十");
    assert!(col2_first.rect_right < first.rect_right, "columns progress right-to-left");
    assert!((first.rect_left - col2_first.rect_left - 36.0).abs() < 0.1);
}

#[test]
fn first_line_indent_cjk_indents_downward_by_two_em() {
    let mut cfg = base_cfg();
    cfg.first_line_indent_cjk = true;
    let ch = make_chapter(vec![Block::Paragraph {
        id: String::new(),
        style: BlockStyle::default(),
        inlines: vec![Inline::plain("日本語の縦書き段落です。")],
    }]);
    let layout = layout_vertical_chapter(&ch, cfg);
    let expected_top = cfg.pad_top_px + cfg.font_size_px * 2.0;
    let hit = layout.hit_test(0, 360.0 - 20.0 - 12.0, expected_top + 12.0);
    assert!(hit.found);
    assert_eq!(hit.text, "日");
    assert!((hit.rect_top - expected_top).abs() < 0.5);
    assert_eq!(count_vertical_chapter_pages(&ch, cfg), layout.page_count());
}

#[test]
fn kinsoku_prevents_leading_period_at_top_of_new_column() {
    // Content height = 100px -> 4 chars at 24px fit exactly; 5th char is '。'.
    let mut cfg = base_cfg();
    cfg.height_px = 140;
    let ch = make_chapter(vec![Block::Paragraph {
        id: String::new(),
        style: BlockStyle::default(),
        inlines: vec![Inline::plain("一二三四。五六")],
    }]);
    let layout = layout_vertical_chapter(&ch, cfg);
    let col2_x = 360.0 - 20.0 - 36.0 - 12.0;
    let col2_top = layout.hit_test(0, col2_x, 20.0 + 12.0);
    assert!(col2_top.found);
    assert_ne!(
        col2_top.text, "。",
        "period must not start a new column under kinsoku rules"
    );
    assert_eq!(count_vertical_chapter_pages(&ch, cfg), layout.page_count());
}

#[test]
fn count_matches_layout_across_all_block_types_and_pagination() {
    let mut cfg = base_cfg();
    cfg.width_px = 200;
    cfg.height_px = 180;
    cfg.chapter_page_break = true;

    let ch = make_chapter(vec![
        Block::Heading {
            level: 1,
            id: "h1".to_string(),
            style: BlockStyle::default(),
            inlines: vec![Inline::plain("第一章 縦書き")],
        },
        Block::Paragraph {
            id: "p1".to_string(),
            style: BlockStyle::default(),
            inlines: vec![
                Inline::plain("「吾輩は猫である。」"),
                Inline::Text {
                    text: "Hello World 123".to_string(),
                    style: InlineStyle::default().with_flag(InlineStyle::BOLD),
                },
                Inline::plain("『夏目漱石』（明治）《名作》【文庫】—続き…"),
            ],
        },
        Block::BlockQuote {
            id: "q1".to_string(),
            style: BlockStyle::default(),
            inlines: vec![Inline::plain("引用された縦書きテキスト。")],
        },
        Block::ListItem {
            id: "l1".to_string(),
            marker: "1.".to_string(),
            depth: 0,
            style: BlockStyle::default(),
            inlines: vec![Inline::plain("リスト項目一つ目")],
        },
        Block::CodeBlock {
            id: "c1".to_string(),
            language: "rust".to_string(),
            code: "let x = 42;\nprintln!(\"{x}\");".to_string(),
        },
        Block::ThematicBreak,
        Block::Table {
            id: "t1".to_string(),
            rows: vec![
                TableRow::plain(vec!["列A".to_string(), "列B".to_string()], true),
                TableRow::plain(vec!["値1".to_string(), "値2".to_string()], false),
            ],
        },
        Block::Image {
            id: "i1".to_string(),
            resource_path: "img.png".to_string(),
            alt: "挿絵".to_string(),
            caption: String::new(),
            width_px: 100,
            height_px: 80,
        },
        Block::Svg {
            id: "s1".to_string(),
            svg_xml: "<svg/>".to_string(),
            width_px: 50,
            height_px: 50,
            alt: "飾り".to_string(),
        },
        Block::Math {
            id: "m1".to_string(),
            source: "E=mc^2".to_string(),
            format: MathFormat::Latex,
            display: true,
        },
        Block::PageBreak,
        Block::Paragraph {
            id: "p2".to_string(),
            style: BlockStyle::default(),
            inlines: vec![Inline::plain("改ページ後の文章。")],
        },
    ]);

    let layout = layout_vertical_chapter(&ch, cfg);
    let counted = count_vertical_chapter_pages(&ch, cfg);
    assert_eq!(counted, layout.page_count());
    assert!(layout.page_count() >= 3);
}

#[test]
fn select_range_merges_rects_per_column_and_plain_text_preserves_order() {
    let cfg = base_cfg();
    let ch = make_chapter(vec![Block::Paragraph {
        id: String::new(),
        style: BlockStyle::default(),
        inlines: vec![Inline::plain("一二三四五六七八九十甲乙丙")],
    }]);
    let layout = layout_vertical_chapter(&ch, cfg);

    // Select from top of col 1 (right) to top of col 2 (left).
    let sel = layout.select_range(0, 330.0, 30.0, 294.0, 30.0);
    assert_eq!(sel.rects.len(), 2, "selection should merge into one rect per column");
    assert!(sel.rects[0][0] > sel.rects[1][0], "first rect is rightmost column");
    assert!(sel.text.starts_with('一'));
    assert!(sel.text.contains('十'));

    let plain = layout.page_plain_text(0);
    assert_eq!(plain, "一二三四五六七八九十甲乙丙");
}

#[test]
fn render_page_rgba_returns_expected_buffer_size_with_overlays() {
    let cfg = base_cfg();
    let ch = make_chapter(vec![Block::Paragraph {
        id: String::new(),
        style: BlockStyle::default(),
        inlines: vec![Inline::plain("「縦書きテスト」Hello 2027。")],
    }]);
    let layout = layout_vertical_chapter(&ch, cfg);
    let overlays = [
        PageOverlaySpan {
            block_index: 0,
            start_char: 0,
            end_char: 5,
            argb: 0x66FFE066,
            kind: 0,
        },
        PageOverlaySpan {
            block_index: 0,
            start_char: 1,
            end_char: 4,
            argb: 0xFFCC3300,
            kind: 1,
        },
    ];
    let rgba = layout
        .render_page_rgba(0, &overlays)
        .expect("render page 0");
    assert_eq!(rgba.len(), (cfg.width_px * cfg.height_px * 4) as usize);
    assert!(layout.render_page_rgba(99, &[]).is_none());
}

#[test]
fn empty_chapter_has_single_blank_page() {
    let cfg = base_cfg();
    let ch = make_chapter(Vec::new());
    let layout = layout_vertical_chapter(&ch, cfg);
    assert_eq!(layout.page_count(), 1);
    assert_eq!(count_vertical_chapter_pages(&ch, cfg), 1);
    assert_eq!(layout.page_plain_text(0), "");
    assert!(!layout.hit_test(0, 100.0, 100.0).found);
}
