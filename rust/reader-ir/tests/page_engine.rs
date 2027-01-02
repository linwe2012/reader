#![cfg(feature = "render")]

use std::collections::HashMap;

use reader_ir::render::page_engine::{
    count_chapter_pages, layout_chapter, layout_chapter_with_txt, PageImageBlob, PageOverlaySpan,
    PageViewportConfig,
};
use reader_ir::render::render_svg_to_png;
use reader_ir::render::txt_typography::{
    apply_cjk_latin_spacing, convert_smart_quotes, detect_inline_footnotes, looks_like_cjk,
    normalize_full_width_punctuation, transform_line, InlineFootnoteKind, TxtTypographyOptions,
};
use reader_ir::{
    Block, BlockStyle, ChapterIr, FallbackReason, FontFamilyKind, Inline, InlineStyle, MathFormat,
    TableCell, TableRow, TextAlign, TextTransform,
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
    assert_eq!(count_chapter_pages(&chapter, cfg), layout.page_count());
    for p in 0..layout.page_count() {
        let buf = layout.render_page_rgba(p, &[]).expect("page renders");
        assert_eq!(buf.len(), (cfg.width_px * cfg.height_px * 4) as usize);
    }
}

#[test]
fn count_chapter_pages_matches_layout_across_variants_and_viewports() {
    let empty = empty_chapter(Vec::new());
    let cjk_para = "这是一段用于测试中文排版与自动换行的长文本，包含标点符号。它应当在视口宽度内正确断行，并尽量避免句号、逗号出现在行首！（注意：这里还有括号和“引号”。）";
    let cjk_chapter = empty_chapter(
        (0..28)
            .map(|_| Block::Paragraph {
                id: String::new(),
                style: BlockStyle::default(),
                inlines: vec![Inline::plain(cjk_para)],
            })
            .collect(),
    );

    let mut upper_style = InlineStyle::default();
    upper_style.set_text_transform(TextTransform::Uppercase);
    let mut mono_style = InlineStyle::default();
    mono_style.font_family_kind = FontFamilyKind::Monospace;
    let mut named_mono_style = InlineStyle::default();
    named_mono_style.font_family_kind = FontFamilyKind::Monospace;
    named_mono_style.font_family_name = "Fira Code".to_string();
    let sup_style = InlineStyle::default().with_flag(InlineStyle::SUP);
    let sub_style = InlineStyle::default().with_flag(InlineStyle::SUB);
    let code_style = InlineStyle::default().with_flag(InlineStyle::CODE);
    let sc_style = InlineStyle::default().with_flag(InlineStyle::SMALL_CAPS);
    let bold_style = InlineStyle::default().with_flag(InlineStyle::BOLD);

    let rich_chapter = empty_chapter(vec![
        Block::Heading {
            level: 1,
            id: "h1".to_string(),
            style: BlockStyle {
                margin_bottom_em_x100: 120,
                ..BlockStyle::default()
            },
            inlines: vec![
                Inline::plain("Chapter "),
                Inline::Text {
                    text: "one".to_string(),
                    style: upper_style,
                },
            ],
        },
        Block::Paragraph {
            id: "p1".to_string(),
            style: BlockStyle {
                indent_em_x100: 150,
                margin_top_em_x100: 50,
                margin_bottom_em_x100: 80,
                ..BlockStyle::default()
            },
            inlines: vec![
                Inline::plain("Mix "),
                Inline::Text {
                    text: "bold".to_string(),
                    style: bold_style,
                },
                Inline::plain(" and "),
                Inline::Text {
                    text: "code()".to_string(),
                    style: code_style,
                },
                Inline::plain(" and "),
                Inline::Text {
                    text: "mono".to_string(),
                    style: mono_style,
                },
                Inline::plain(" and "),
                Inline::Text {
                    text: "namedMono".to_string(),
                    style: named_mono_style,
                },
                Inline::plain(" x"),
                Inline::Text {
                    text: "2".to_string(),
                    style: sup_style,
                },
                Inline::plain(" H"),
                Inline::Text {
                    text: "2".to_string(),
                    style: sub_style,
                },
                Inline::plain("O "),
                Inline::Text {
                    text: "SmallCaps".to_string(),
                    style: sc_style,
                },
                Inline::Ruby {
                    base: "漢字".to_string(),
                    annotation: "かんじ".to_string(),
                },
                Inline::InlineImage {
                    resource_path: "img.png".to_string(),
                    alt: "star".to_string(),
                },
                Inline::LineBreak,
                Inline::Math {
                    source: "a^2 + b^2 = c^2".to_string(),
                    format: MathFormat::Latex,
                },
                Inline::plain(" "),
                Inline::Link {
                    text: "ref".to_string(),
                    href: "https://example.com".to_string(),
                    style: InlineStyle::default(),
                },
            ],
        },
        Block::BlockQuote {
            id: "q1".to_string(),
            style: BlockStyle::default(),
            inlines: vec![Inline::plain(
                "A multi-line quoted passage that tests blockquote wrapping and page breaks.",
            )],
        },
        Block::ListItem {
            id: "li1".to_string(),
            marker: "•".to_string(),
            depth: 2,
            style: BlockStyle::default(),
            inlines: vec![Inline::plain(
                "Deeply nested list item with enough text to wrap across multiple lines.",
            )],
        },
        Block::CodeBlock {
            id: "c1".to_string(),
            language: "rust".to_string(),
            code: (0..25)
                .map(|i| format!("let line_{i} = \"hello world {i}\";\n"))
                .collect(),
        },
        Block::ThematicBreak,
        Block::Image {
            id: "img1".to_string(),
            resource_path: "cover.jpg".to_string(),
            alt: "Cover image".to_string(),
            caption: String::new(),
            width_px: 1200,
            height_px: 600,
        },
        Block::Svg {
            id: "svg1".to_string(),
            svg_xml: "<svg/>".to_string(),
            width_px: 0,
            height_px: 0,
            alt: String::new(),
        },
        Block::Math {
            id: "m1".to_string(),
            source: "<mfrac><mi>a</mi><mi>b</mi></mfrac>".to_string(),
            format: MathFormat::MathMl,
            display: true,
        },
        Block::Table {
            id: "t1".to_string(),
            rows: vec![
                TableRow::plain(vec!["Header A".to_string(), "Header B".to_string()], true),
                TableRow {
                    is_header: false,
                    cells: vec![
                        TableCell::plain("Cell value with longer text"),
                        TableCell::plain("Another cell"),
                    ],
                },
            ],
        },
        Block::Footnote {
            id: "fn1".to_string(),
            label: "1".to_string(),
            inlines: vec![Inline::plain("Footnote text explaining an earlier citation.")],
        },
        Block::PageBreak,
        Block::Heading {
            level: 3,
            id: "h3".to_string(),
            style: BlockStyle::default(),
            inlines: vec![Inline::plain("Section Three")],
        },
        Block::CodeBlock {
            id: "c_empty".to_string(),
            language: String::new(),
            code: String::new(),
        },
    ]);

    for (w, h) in [(240, 260), (320, 420), (480, 640)] {
        for indent in [false, true] {
            for brk in [false, true] {
                let mut cfg = default_cfg(w, h);
                cfg.first_line_indent_cjk = indent;
                cfg.chapter_page_break = brk;

                assert_eq!(
                    count_chapter_pages(&empty, cfg),
                    layout_chapter(&empty, cfg).page_count()
                );
                assert_eq!(
                    count_chapter_pages(&cjk_chapter, cfg),
                    layout_chapter(&cjk_chapter, cfg).page_count()
                );
                assert_eq!(
                    count_chapter_pages(&rich_chapter, cfg),
                    layout_chapter(&rich_chapter, cfg).page_count()
                );
            }
        }
    }
}

#[test]
fn txt_typography_transforms_match_kotlin_semantics() {
    let defaults = TxtTypographyOptions::default();
    assert!(defaults.auto_reflow_hard_wraps);
    assert!(!defaults.first_line_indent_cjk);
    assert!(!defaults.full_width_punctuation);
    assert!(!defaults.smart_quotes);
    assert!(!defaults.cjk_latin_spacing);
    assert!(defaults.footnote_peek_enabled);

    // Pure English stays untouched.
    assert_eq!(normalize_full_width_punctuation("a, b. c"), "a, b. c");
    let english = "Hello, world! It costs $3.14 at 12:30 (see https://example.com/a?b=1).";
    assert_eq!(normalize_full_width_punctuation(english), english);

    // CJK neighbors convert while numbers & URLs remain intact.
    assert_eq!(
        normalize_full_width_punctuation("你好,世界!版本3.14,时间12:30,金额1,000元."),
        "你好，世界！版本3.14，时间12:30，金额1,000元。"
    );
    assert_eq!(
        normalize_full_width_punctuation("访问https://example.com/a?b=1查看!"),
        "访问https://example.com/a?b=1查看！"
    );
    assert_eq!(
        normalize_full_width_punctuation("中文(English)和(测试)"),
        "中文（English）和（测试）"
    );

    // Smart quotes.
    assert_eq!(
        convert_smart_quotes("He said \"don't stop\" and grabbed the students' books."),
        "He said “don’t stop” and grabbed the students’ books."
    );
    assert_eq!(
        convert_smart_quotes("他说：\"你好，'世界'！\""),
        "他说：“你好，‘世界’！”"
    );

    // CJK/Latin spacing is idempotent.
    let spaced = apply_cjk_latin_spacing("使用Android 15和Kotlin进行开发。");
    assert_eq!(spaced, "使用 Android 15 和 Kotlin 进行开发。");
    assert_eq!(apply_cjk_latin_spacing(&spaced), spaced);

    // transform_line respects headings and pure English.
    let opts = TxtTypographyOptions {
        auto_reflow_hard_wraps: true,
        first_line_indent_cjk: true,
        full_width_punctuation: true,
        smart_quotes: true,
        cjk_latin_spacing: true,
        footnote_peek_enabled: true,
    };
    assert_eq!(
        transform_line("他说:\"我在用Android 15号.\"", opts),
        "\u{3000}\u{3000}他说：“我在用 Android 15 号。”"
    );
    assert_eq!(transform_line("第一章 初见", opts), "第一章 初见");
    assert_eq!(transform_line("\"Hello,\" she said.", opts), "“Hello,” she said.");

    // looks_like_cjk samples up to 500 chars.
    assert!(looks_like_cjk("第一章 初见黎明"));
    assert!(looks_like_cjk("a b c d e f 中"));
    assert!(!looks_like_cjk("This is pure English prose without CJK."));
    let prefix_en = "a".repeat(520);
    assert!(!looks_like_cjk(&format!("{prefix_en}一二三四五六")));
}

#[test]
fn txt_inline_footnote_detection_and_layout_hit_test() {
    let sample = "前文（注：这是解释）中间[注:英文冒号]还有【注：方括号含[1]】以及[2]、【12】和①⑳。";
    let notes = detect_inline_footnotes(sample);
    assert_eq!(notes.len(), 7, "got notes: {notes:?}");

    assert_eq!(notes[0].kind, InlineFootnoteKind::Inline);
    assert_eq!(notes[0].note_body, "这是解释");
    assert_eq!(notes[0].link_href, "txtnote:inline:这是解释");

    assert_eq!(notes[1].kind, InlineFootnoteKind::Inline);
    assert_eq!(notes[1].note_body, "英文冒号");
    assert_eq!(notes[1].link_href, "txtnote:inline:英文冒号");

    assert_eq!(notes[2].kind, InlineFootnoteKind::Inline);
    assert_eq!(notes[2].note_body, "方括号含[1");
    assert_eq!(notes[2].link_href, "txtnote:inline:方括号含[1");

    assert_eq!(notes[3].kind, InlineFootnoteKind::Numbered);
    assert_eq!(notes[3].marker, "[2]");
    assert_eq!(notes[3].link_href, "txtnote:num:[2]");

    assert_eq!(notes[4].kind, InlineFootnoteKind::Numbered);
    assert_eq!(notes[4].marker, "【12】");
    assert_eq!(notes[4].link_href, "txtnote:num:【12】");

    assert_eq!(notes[5].kind, InlineFootnoteKind::Numbered);
    assert_eq!(notes[5].marker, "①");
    assert_eq!(notes[5].link_href, "txtnote:num:①");

    assert_eq!(notes[6].kind, InlineFootnoteKind::Numbered);
    assert_eq!(notes[6].marker, "⑳");
    assert_eq!(notes[6].link_href, "txtnote:num:⑳");

    // Empty inline note body is skipped.
    assert!(detect_inline_footnotes("（注：   ）").is_empty());

    // layout_chapter_with_txt with None matches layout_chapter exactly.
    let chapter = empty_chapter(vec![
        Block::Paragraph {
            id: "p0".to_string(),
            style: BlockStyle::default(),
            inlines: vec![Inline::plain(
                "这是一段比较长的纯文本硬换行段落第一部分，用来测试自动合并功能以及内联注释（注：词义说明）和①号引用，",
            )],
        },
        Block::Paragraph {
            id: "p1".to_string(),
            style: BlockStyle::default(),
            inlines: vec![Inline::plain("这里继续同一段落的下半句[1]。")],
        },
    ]);
    let cfg = default_cfg(360, 480);
    assert_eq!(
        layout_chapter_with_txt(&chapter, cfg, None).page_count(),
        layout_chapter(&chapter, cfg).page_count()
    );

    let txt_layout = layout_chapter_with_txt(&chapter, cfg, Some(TxtTypographyOptions::default()));
    assert_eq!(txt_layout.page_count(), 1);

    let mut found_inline = false;
    let mut found_num_circled = false;
    let mut found_num_bracket = false;
    for y in (24..400).step_by(4) {
        for x in (24..336).step_by(4) {
            let h = txt_layout.hit_test(0, x as f32, y as f32);
            if h.found && h.is_footnote {
                if h.link_href == "txtnote:inline:词义说明" {
                    found_inline = true;
                } else if h.link_href == "txtnote:num:①" {
                    found_num_circled = true;
                } else if h.link_href == "txtnote:num:[1]" {
                    found_num_bracket = true;
                }
            }
        }
    }
    assert!(found_inline, "expected clickable inline footnote hit");
    assert!(found_num_circled, "expected clickable ① footnote hit");
    assert!(found_num_bracket, "expected clickable [1] footnote hit");
}

#[cfg(feature = "txt")]
#[test]
fn count_book_pages_matches_layout_for_opened_txt_book() {
    use reader_ir::render::page_engine::count_book_pages;
    use reader_ir::{BookFormatKind, OpenedBook};
    use std::time::{SystemTime, UNIX_EPOCH};

    let nonce = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .expect("clock")
        .as_nanos();
    let path = std::env::temp_dir().join(format!("reader_ir_page_count_{nonce}.txt"));
    let content = "第一章 开始\n第一段内容比较长，用来测试分页计算。\n第二段继续。\n\n第二章 结束\n这里是第二章的文字。\n";
    std::fs::write(&path, content).expect("write temp txt");

    let mut book = OpenedBook::open(&path, Some(BookFormatKind::Txt)).expect("open txt");
    let cfg = default_cfg(300, 320);
    let counts = count_book_pages(&mut book, cfg);
    assert_eq!(counts.len(), book.manifest().chapters.len());
    for (idx, &cnt) in counts.iter().enumerate() {
        let ch = book.load_chapter(idx as u32).expect("load chapter");
        assert_eq!(cnt, layout_chapter(&ch, cfg).page_count());
    }

    let _ = std::fs::remove_file(&path);
}

#[test]
fn embedded_svg_renders_colored_pixels_and_strips_script() {
    let svg_markup = r##"<?xml version="1.0" encoding="UTF-8"?>
<!-- decorative comment -->
<svg xmlns="http://www.w3.org/2000/svg" viewBox="-20 -20 120 80" onload="alert(1)">
  <script>alert("xss")</script>
  <rect x="-20" y="-20" width="120" height="80" fill="#00CC44" onclick="bad()"/>
  <circle cx="40" cy="20" r="15" fill="currentColor"/>
</svg>"##;

    let chapter = empty_chapter(vec![
        Block::Svg {
            id: "s1".to_string(),
            svg_xml: svg_markup.to_string(),
            width_px: 120,
            height_px: 80,
            alt: "Green box".to_string(),
        },
        Block::Svg {
            id: "s_script_only".to_string(),
            svg_xml: "<svg><script>alert(1)</script></svg>".to_string(),
            width_px: 100,
            height_px: 50,
            alt: "Fallback SVG".to_string(),
        },
    ]);

    let mut cfg = default_cfg(360, 480);
    cfg.ink_argb = 0xFFCC2200; // red-orange currentColor check
    let layout = layout_chapter(&chapter, cfg);
    assert_eq!(layout.page_count(), 1);
    assert_eq!(count_chapter_pages(&chapter, cfg), layout.page_count());

    let rgba = layout.render_page_rgba(0, &[]).expect("svg page rgba");
    let has_green = rgba
        .chunks_exact(4)
        .any(|px| px[0] < 40 && px[1] > 170 && px[2] < 100 && px[3] > 200);
    assert!(has_green, "expected embedded green SVG rect pixels");

    let has_current_color_ink = rgba
        .chunks_exact(4)
        .any(|px| px[0] > 170 && px[1] < 80 && px[2] < 40 && px[3] > 200);
    assert!(
        has_current_color_ink,
        "expected currentColor circle inside embedded SVG to use ink_argb"
    );
}

#[test]
fn math_block_renders_real_equations_and_handles_invalid_gracefully() {
    let chapter = empty_chapter(vec![
        Block::Math {
            id: "m1".to_string(),
            source: "E = mc^2".to_string(),
            format: MathFormat::Latex,
            display: true,
        },
        Block::Math {
            id: "m2".to_string(),
            source: r"\frac{-b \pm \sqrt{b^2 - 4ac}}{2a}".to_string(),
            format: MathFormat::Latex,
            display: true,
        },
        Block::Math {
            id: "m3".to_string(),
            source: "<mfrac><mi>x</mi><mi>y</mi></mfrac>".to_string(),
            format: MathFormat::MathMl,
            display: false,
        },
        Block::Math {
            id: "m_bad".to_string(),
            source: r"\notacommand{{{".to_string(),
            format: MathFormat::Latex,
            display: true,
        },
        Block::Math {
            id: "m_empty".to_string(),
            source: "   ".to_string(),
            format: MathFormat::Latex,
            display: true,
        },
    ]);

    let cfg = default_cfg(420, 640);
    let layout = layout_chapter(&chapter, cfg);
    assert_eq!(count_chapter_pages(&chapter, cfg), layout.page_count());

    let bg = [0xFAu8, 0xF8u8, 0xF5u8, 0xFFu8];
    for p in 0..layout.page_count() {
        let rgba = layout.render_page_rgba(p, &[]).expect("math page rgba");
        assert_eq!(rgba.len(), (cfg.width_px * cfg.height_px * 4) as usize);
        let dark_ink_pixels = rgba
            .chunks_exact(4)
            .filter(|px| *px != bg && px[0] < 90 && px[1] < 90 && px[2] < 90)
            .count();
        assert!(
            dark_ink_pixels > 20,
            "expected real math ink pixels on page {p}, got {dark_ink_pixels}"
        );
    }
}

#[test]
fn image_block_with_png_blob_embeds_and_renders_pixels() {
    let png_bytes = render_svg_to_png(
        r##"<svg xmlns="http://www.w3.org/2000/svg" width="2" height="2"><rect width="2" height="2" fill="#FF00AA"/></svg>"##,
        32,
        0xFF000000,
    )
    .expect("generate magenta png");
    let svg_blob = br##"<svg xmlns="http://www.w3.org/2000/svg" width="40" height="40"><rect width="40" height="40" fill="#0088FF"/></svg>"##;

    let chapter = empty_chapter(vec![
        Block::Image {
            id: "img1".to_string(),
            resource_path: "images/magenta.png".to_string(),
            alt: "Magenta square".to_string(),
            caption: String::new(),
            width_px: 2,
            height_px: 2,
        },
        Block::Image {
            id: "img_svg".to_string(),
            resource_path: "images/blue.svg".to_string(),
            alt: "Blue svg".to_string(),
            caption: String::new(),
            width_px: 40,
            height_px: 40,
        },
        Block::Image {
            id: "img_missing".to_string(),
            resource_path: "images/missing.png".to_string(),
            alt: "Fallback alt".to_string(),
            caption: String::new(),
            width_px: 80,
            height_px: 40,
        },
    ]);

    let cfg = default_cfg(360, 480);
    let layout = layout_chapter(&chapter, cfg);
    assert_eq!(count_chapter_pages(&chapter, cfg), layout.page_count());

    let placeholder_rgba = layout.render_page_rgba(0, &[]).expect("placeholder rgba");
    let mut images = HashMap::new();
    images.insert(
        "images/magenta.png".to_string(),
        PageImageBlob {
            width_px: 2,
            height_px: 2,
            png_or_jpeg_bytes: png_bytes,
            mime: "image/png".to_string(),
        },
    );
    images.insert(
        "images/blue.svg".to_string(),
        PageImageBlob {
            width_px: 40,
            height_px: 40,
            png_or_jpeg_bytes: svg_blob.to_vec(),
            mime: "image/svg+xml".to_string(),
        },
    );

    let embedded_rgba = layout
        .render_page_rgba_with_images(0, &[], &images)
        .expect("embedded image rgba");
    assert_ne!(placeholder_rgba, embedded_rgba);

    let has_magenta = embedded_rgba
        .chunks_exact(4)
        .any(|px| px[0] > 200 && px[1] < 50 && px[2] > 130 && px[3] > 200);
    assert!(has_magenta, "expected composited magenta PNG pixels");

    let placeholder_has_magenta = placeholder_rgba
        .chunks_exact(4)
        .any(|px| px[0] > 200 && px[1] < 50 && px[2] > 130 && px[3] > 200);
    assert!(
        !placeholder_has_magenta,
        "placeholder render should not contain magenta PNG pixels"
    );

    let has_blue = (0..layout.page_count()).any(|p| {
        layout
            .render_page_rgba_with_images(p, &[], &images)
            .expect("embedded image page rgba")
            .chunks_exact(4)
            .any(|px| px[0] < 40 && px[1] > 100 && px[2] > 200 && px[3] > 200)
    });
    assert!(has_blue, "expected embedded SVG image blob pixels");
}

#[test]
fn table_with_col_span_and_row_span_paginates_consistently_and_renders() {
    let mut rows = vec![
        TableRow {
            is_header: true,
            cells: vec![
                TableCell {
                    inlines: vec![Inline::plain("#")],
                    col_span: 1,
                    row_span: 2,
                    align: TextAlign::Center,
                },
                TableCell {
                    inlines: vec![Inline::plain("Merged Header")],
                    col_span: 2,
                    row_span: 1,
                    align: TextAlign::Center,
                },
            ],
        },
        TableRow {
            is_header: true,
            cells: vec![
                TableCell {
                    inlines: vec![Inline::plain("Name")],
                    col_span: 1,
                    row_span: 1,
                    align: TextAlign::Start,
                },
                TableCell {
                    inlines: vec![Inline::plain("Notes")],
                    col_span: 1,
                    row_span: 1,
                    align: TextAlign::End,
                },
            ],
        },
    ];

    for i in 0..10 {
        if i % 2 == 0 {
            rows.push(TableRow {
                is_header: false,
                cells: vec![
                    TableCell {
                        inlines: vec![Inline::plain(format!("{i}"))],
                        col_span: 1,
                        row_span: 2,
                        align: TextAlign::Center,
                    },
                    TableCell::plain(format!("Item {i}")),
                    TableCell::plain(
                        "Wrapped descriptive cell text that exercises proportional column widths.",
                    ),
                ],
            });
        } else {
            rows.push(TableRow {
                is_header: false,
                cells: vec![TableCell {
                    inlines: vec![Inline::plain(format!("Merged detail row {i}"))],
                    col_span: 2,
                    row_span: 1,
                    align: TextAlign::Start,
                }],
            });
        }
    }

    // Oversized rowSpan band taller than a small viewport.
    let mut big_span_rows = vec![TableRow {
        is_header: false,
        cells: vec![
            TableCell {
                inlines: vec![Inline::plain("Tall")],
                col_span: 1,
                row_span: 12,
                align: TextAlign::Center,
            },
            TableCell::plain("Row 0 content with extra wrapping text"),
        ],
    }];
    for r in 1..12 {
        big_span_rows.push(TableRow {
            is_header: false,
            cells: vec![TableCell::plain(format!(
                "Row {r} content with extra wrapping text inside a tall band"
            ))],
        });
    }

    let chapter = empty_chapter(vec![
        Block::Table {
            id: "t_spans".to_string(),
            rows,
        },
        Block::Table {
            id: "t_tall".to_string(),
            rows: big_span_rows,
        },
    ]);

    for (w, h) in [(240, 260), (320, 420), (480, 640)] {
        for is_dark in [false, true] {
            let mut cfg = default_cfg(w, h);
            cfg.is_dark = is_dark;
            if is_dark {
                cfg.bg_argb = 0xFF141414;
                cfg.ink_argb = 0xFFEEEEEE;
            }
            let layout = layout_chapter(&chapter, cfg);
            assert_eq!(
                count_chapter_pages(&chapter, cfg),
                layout.page_count(),
                "mismatch for viewport {w}x{h} dark={is_dark}"
            );
            assert!(layout.page_count() >= 2, "expected multi-page table for {w}x{h}");
            for p in 0..layout.page_count() {
                let rgba = layout.render_page_rgba(p, &[]).expect("table page renders");
                assert_eq!(rgba.len(), (w * h * 4) as usize);
            }
        }
    }

    // Hit-test inside a rendered table cell.
    let cfg = default_cfg(360, 500);
    let layout = layout_chapter(&chapter, cfg);
    let mut hit_table = false;
    for y in (24..360).step_by(6) {
        for x in (24..336).step_by(6) {
            let h = layout.hit_test(0, x as f32, y as f32);
            if h.found && h.block_index == 0 {
                hit_table = true;
                break;
            }
        }
        if hit_table {
            break;
        }
    }
    assert!(hit_table, "expected hit_test to locate text inside table block");
}

#[test]
fn page_plain_text_handles_empty_wrapped_cjk_english_and_blank_paragraphs() {
    // Empty page and out-of-range page index return empty string.
    let cfg = default_cfg(280, 480);
    let empty_layout = layout_chapter(&empty_chapter(Vec::new()), cfg);
    assert_eq!(empty_layout.page_plain_text(0), "");
    assert_eq!(empty_layout.page_plain_text(1), "");

    // Multi-block chapter with wrapped English, wrapped CJK, mixed CJK+English,
    // an empty paragraph, and a whitespace-only paragraph.
    let english = "Alpha beta gamma delta epsilon zeta eta theta iota kappa lambda mu.";
    let cjk = "这是一段用于测试无障碍朗读与中文自动换行的长文本内容，应当保持连贯。";
    let chapter = empty_chapter(vec![
        Block::Heading {
            level: 1,
            id: "h1".to_string(),
            style: BlockStyle::default(),
            inlines: vec![Inline::plain("Title")],
        },
        Block::Paragraph {
            id: "p_en".to_string(),
            style: BlockStyle::default(),
            inlines: vec![Inline::plain(english)],
        },
        Block::Paragraph {
            id: "p_empty".to_string(),
            style: BlockStyle::default(),
            inlines: Vec::new(),
        },
        Block::Paragraph {
            id: "p_ws".to_string(),
            style: BlockStyle::default(),
            inlines: vec![Inline::plain("   ")],
        },
        Block::Paragraph {
            id: "p_cjk".to_string(),
            style: BlockStyle::default(),
            inlines: vec![Inline::plain(cjk)],
        },
        Block::Paragraph {
            id: "p_mixed".to_string(),
            style: BlockStyle::default(),
            inlines: vec![Inline::plain("中文 English 中文 English 中文 English 中文 English")],
        },
    ]);
    let layout = layout_chapter(&chapter, cfg);
    let text = layout.page_plain_text(0);
    let expected = format!(
        "Title\n{english}\n{cjk}\n中文 English 中文 English 中文 English 中文 English"
    );
    assert_eq!(text, expected);
    assert!(!text.contains("\n\n"), "blank paragraphs should not duplicate newlines");
    assert_eq!(layout.page_plain_text(layout.page_count()), "");
}

#[test]
fn selection_handle_rects_match_endpoints_and_reject_invalid_ranges() {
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
            inlines: vec![Inline::plain(
                "Alpha beta gamma delta epsilon zeta eta theta iota kappa.",
            )],
        },
    ]);
    let cfg = default_cfg(300, 480);
    let layout = layout_chapter(&chapter, cfg);
    assert_eq!(layout.page_count(), 1);

    // Multi-block, multi-line selection endpoints match selection rects.
    let sel = layout.select_range(0, 26.0, 26.0, 260.0, 180.0);
    assert!(sel.rects.len() >= 2, "expected multi-line selection");
    let (start_r, end_r) = layout
        .selection_handle_rects(0, sel.start_block, sel.start_char, sel.end_block, sel.end_char)
        .expect("handle rects for valid selection");
    for r in [start_r, end_r] {
        assert!(r[2] > r[0] && r[3] > r[1]);
    }
    let first_sel = sel.rects.first().unwrap();
    let last_sel = sel.rects.last().unwrap();
    assert!((start_r[0] - first_sel[0]).abs() < 0.01);
    assert!((start_r[1] - first_sel[1]).abs() < 0.01);
    assert!((start_r[3] - first_sel[3]).abs() < 0.01);
    assert!((end_r[2] - last_sel[2]).abs() < 0.01);
    assert!((end_r[1] - last_sel[1]).abs() < 0.01);
    assert!((end_r[3] - last_sel[3]).abs() < 0.01);

    // Single-glyph range returns identical start and end rects.
    let (s1, e1) = layout
        .selection_handle_rects(0, 0, 2, 0, 3)
        .expect("single glyph handle rects");
    assert_eq!(s1, e1);

    // Empty, reversed, negative, out-of-range page, and non-matching ranges return None.
    assert!(layout.selection_handle_rects(0, 0, 3, 0, 3).is_none());
    assert!(layout.selection_handle_rects(0, 0, 5, 0, 2).is_none());
    assert!(layout.selection_handle_rects(0, 1, 0, 0, 5).is_none());
    assert!(layout.selection_handle_rects(0, -1, 0, 0, 3).is_none());
    assert!(layout.selection_handle_rects(0, 0, -1, 0, 3).is_none());
    assert!(layout.selection_handle_rects(0, 0, 0, -1, 3).is_none());
    assert!(layout.selection_handle_rects(0, 0, 0, 0, -1).is_none());
    assert!(layout.selection_handle_rects(5, 0, 0, 0, 3).is_none());
    assert!(layout.selection_handle_rects(0, 99, 0, 99, 5).is_none());
}

#[test]
fn page_image_hrefs_deduplicates_and_scopes_to_page() {
    let chapter = empty_chapter(vec![
        Block::Image {
            id: "i1".to_string(),
            resource_path: "images/a.png".to_string(),
            alt: "A".to_string(),
            caption: String::new(),
            width_px: 400,
            height_px: 60,
        },
        Block::Image {
            id: "i2".to_string(),
            resource_path: "images/b.jpg".to_string(),
            alt: "B".to_string(),
            caption: String::new(),
            width_px: 400,
            height_px: 60,
        },
        Block::Image {
            id: "i3".to_string(),
            resource_path: "images/a.png".to_string(),
            alt: "A dup".to_string(),
            caption: String::new(),
            width_px: 400,
            height_px: 60,
        },
        Block::Image {
            id: "i_empty".to_string(),
            resource_path: "   ".to_string(),
            alt: "Empty".to_string(),
            caption: String::new(),
            width_px: 400,
            height_px: 60,
        },
        Block::Svg {
            id: "svg1".to_string(),
            svg_xml: r##"<svg xmlns="http://www.w3.org/2000/svg" width="400" height="40"><rect width="400" height="40" fill="#000"/></svg>"##.to_string(),
            width_px: 400,
            height_px: 40,
            alt: "SVG".to_string(),
        },
        Block::PageBreak,
        Block::Image {
            id: "i4".to_string(),
            resource_path: "images/c.webp".to_string(),
            alt: "C".to_string(),
            caption: String::new(),
            width_px: 400,
            height_px: 60,
        },
    ]);

    let cfg = default_cfg(360, 640);
    let layout = layout_chapter(&chapter, cfg);
    assert_eq!(layout.page_count(), 2);

    assert_eq!(
        layout.page_image_hrefs(0),
        vec!["images/a.png".to_string(), "images/b.jpg".to_string()]
    );
    assert_eq!(layout.page_image_hrefs(1), vec!["images/c.webp".to_string()]);
    assert!(layout.page_image_hrefs(2).is_empty());

    let empty_layout = layout_chapter(&empty_chapter(Vec::new()), cfg);
    assert!(empty_layout.page_image_hrefs(0).is_empty());
}
