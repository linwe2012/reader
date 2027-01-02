#![cfg(feature = "epub")]

use std::fs::File;
use std::io::Write;
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicU64, Ordering};

use reader_ir::codec::{decode_chapter, encode_chapter};
use reader_ir::layout_codec::{decode_chapter_layout, encode_chapter_layout};
use reader_ir::{
    compute_chapter_baseline_fingerprint, layout_features, typography_flags,
    unsupported_layout_flags, Block, BookFormatKind, BorderStyleKind, CssLength, CssLengthUnit,
    FallbackReason, Inline, LayoutGroupKind, OpenedBook, TableHeaderScope, TextAlign,
};

struct TempEpub(PathBuf);

impl TempEpub {
    fn path(&self) -> &Path {
        &self.0
    }
}

impl Drop for TempEpub {
    fn drop(&mut self) {
        let _ = std::fs::remove_file(&self.0);
    }
}

static TMP_SEQ: AtomicU64 = AtomicU64::new(1);

fn build_synthetic_epub(entries: &[(&str, &str)]) -> TempEpub {
    let seq = TMP_SEQ.fetch_add(1, Ordering::Relaxed);
    let pid = std::process::id();
    let path = std::env::temp_dir().join(format!("reader_ir_synth_{pid}_{seq}.epub"));
    {
        let file = File::create(&path).expect("create temp epub");
        let mut zip = zip::ZipWriter::new(file);
        let opts = zip::write::SimpleFileOptions::default()
            .compression_method(zip::CompressionMethod::Stored);
        for (entry_path, content) in entries {
            zip.start_file(*entry_path, opts).expect("start zip entry");
            zip.write_all(content.as_bytes()).expect("write zip entry");
        }
        zip.finish().expect("finish zip");
    }
    TempEpub(path)
}

fn minimal_container_xml() -> &'static str {
    r#"<?xml version="1.0" encoding="UTF-8"?>
<container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
  <rootfiles>
    <rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/>
  </rootfiles>
</container>"#
}

fn opf_for_chapters(chapters: &[(&str, &str)]) -> String {
    let mut manifest = String::new();
    let mut spine = String::new();
    for (id, href) in chapters {
        manifest.push_str(&format!(
            r#"    <item id="{id}" href="{href}" media-type="application/xhtml+xml"/>"#
        ));
        manifest.push('\n');
        spine.push_str(&format!(r#"    <itemref idref="{id}"/>"#));
        spine.push('\n');
    }
    format!(
        r#"<?xml version="1.0" encoding="UTF-8"?>
<package xmlns="http://www.idpf.org/2007/opf" version="3.0">
  <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
    <dc:title>Synthetic IR Test Book</dc:title>
    <dc:creator>Test Author</dc:creator>
    <dc:language>en</dc:language>
  </metadata>
  <manifest>
{manifest}  </manifest>
  <spine>
{spine}  </spine>
</package>"#
    )
}

#[test]
fn synthetic_epub_linked_css_resets_inheritance_figures_boxes_tables_and_v3_stability() {
    let css_base = r#"
@import "imported.css";
p { font-size: 1em; text-indent: 2em; font-weight: bold; }
.subhead { font-size: 1.2em; line-height: 1.1; margin-top: 0.4em; text-indent: 0; font-weight: normal; text-align: center; }
div.outer { font-size: 1.2em; }
div.outer p.nested { font-size: 1.2em; font-style: normal; }
.callout { width: 85%; margin: 1em auto; padding: 12px; border: 1px solid #336699; background: #f5f5dc; }
.narrow-clean { width: 50%; margin: 0 auto; }
.narrow-padded { width: 50%; padding: 12px; margin: 0 auto; }
.narrow-clean > img, .narrow-padded > img { width: 100%; height: auto; }
.hidden-note { display: none; }
"#;
    let css_imported = r#"
.imported-italic { font-style: italic; }
"#;
    let ch0 = r#"<?xml version="1.0" encoding="UTF-8"?>
<html xmlns="http://www.w3.org/1999/xhtml">
<head>
  <title>Chapter One</title>
  <link rel="stylesheet" href="../Styles/book.css"/>
  <link rel="stylesheet" href="../../etc/passwd"/>
  <link rel="stylesheet" href="https://example.invalid/remote.css"/>
</head>
<body>
  <h1 id="top">Chapter One</h1>
  <p class="hidden-note">This must never appear in baseline or layout</p>
  <p class="subhead">Section Subhead</p>
  <div class="outer"><p class="nested imported-italic">Nested paragraph</p></div>
  <figure class="fig">
    <img src="../Images/fig1.png" alt="Diagram 1" width="400" height="200"/>
    <figcaption>Figure 1 caption</figcaption>
  </figure>
  <div class="callout"><p>Callout body text</p></div>
  <div class="narrow-clean"><img src="../Images/clean.png" alt="Clean"/></div>
  <div class="narrow-padded"><img src="../Images/padded.png" alt="Padded"/></div>
  <table id="tbl-mixed">
    <tr><th scope="row">Key</th><td><a href="ch2.xhtml#target">Jump to Ch2</a></td></tr>
  </table>
  <table id="tbl-headerless">
    <tr><td>Alpha</td><td>Beta</td></tr>
    <tr><td>Gamma</td><td>Delta</td></tr>
  </table>
</body>
</html>"#;
    let ch1 = r#"<?xml version="1.0" encoding="UTF-8"?>
<html xmlns="http://www.w3.org/1999/xhtml">
<head><title>Chapter Two</title></head>
<body>
  <h1 id="target">Chapter Two</h1>
  <div style="display: grid; width: 100%;"><p>Grid content</p></div>
</body>
</html>"#;

    let opf = opf_for_chapters(&[("ch0", "Text/ch1.xhtml"), ("ch1", "Text/ch2.xhtml")]);
    let epub = build_synthetic_epub(&[
        ("META-INF/container.xml", minimal_container_xml()),
        ("OEBPS/content.opf", &opf),
        ("OEBPS/Styles/book.css", css_base),
        ("OEBPS/Styles/imported.css", css_imported),
        ("OEBPS/Text/ch1.xhtml", ch0),
        ("OEBPS/Text/ch2.xhtml", ch1),
    ]);

    let mut book = OpenedBook::open(epub.path(), Some(BookFormatKind::Epub)).expect("open epub");

    // 1. Baseline v3 stability across feature masks (0 vs ALL)
    let (ch0_mask0, ext0) = book
        .load_chapter_with_layout(0, layout_features::NONE)
        .expect("load mask 0");
    assert!(ext0.is_none());
    let (ch0_mask_all, ext_all_opt) = book
        .load_chapter_with_layout(0, layout_features::ALL)
        .expect("load mask all");
    let ext_all = ext_all_opt.expect("layout ext expected");

    let bytes_mask0 = encode_chapter(&ch0_mask0);
    let bytes_mask_all = encode_chapter(&ch0_mask_all);
    assert_eq!(bytes_mask0, bytes_mask_all, "RBIR v3 bytes must be identical across feature masks");
    let decoded_v3 = decode_chapter(&bytes_mask0).expect("decode v3");
    assert_eq!(decoded_v3, ch0_mask0);

    // Hidden paragraph excluded in both
    assert!(
        !ch0_mask0.blocks.iter().any(|b| match b {
            Block::Paragraph { inlines, .. } => format!("{inlines:?}").contains("must never appear"),
            _ => false,
        }),
        "display:none content must be excluded"
    );

    // Remote stylesheet flagged without failing
    assert_ne!(
        ext_all.unsupported_layout_flags & unsupported_layout_flags::REMOTE_STYLESHEET,
        0
    );

    // 2. Typography: explicit resets & nested multiplicative font-size
    let subhead_idx = ch0_mask_all
        .blocks
        .iter()
        .position(|b| matches!(b, Block::Paragraph { inlines, .. } if format!("{inlines:?}").contains("Section Subhead")))
        .expect("subhead block");
    let subhead_typo = ext_all
        .typography
        .iter()
        .find(|t| t.block_index == subhead_idx as u32)
        .expect("subhead typography");
    assert_ne!(subhead_typo.present_flags & typography_flags::FONT_SIZE, 0);
    assert_eq!(subhead_typo.font_size_x100, 120);
    assert_eq!(subhead_typo.font_weight, 400); // explicit normal reset
    assert_eq!(subhead_typo.text_indent, CssLength::zero()); // explicit 0 reset
    assert_eq!(subhead_typo.text_align, TextAlign::Center);
    assert_eq!(subhead_typo.margin_top, CssLength::new(CssLengthUnit::Em, 40));

    let nested_idx = ch0_mask_all
        .blocks
        .iter()
        .position(|b| matches!(b, Block::Paragraph { inlines, .. } if format!("{inlines:?}").contains("Nested paragraph")))
        .expect("nested block");
    let nested_typo = ext_all
        .typography
        .iter()
        .find(|t| t.block_index == nested_idx as u32)
        .expect("nested typography");
    assert_eq!(nested_typo.font_size_x100, 144, "1.2em inside 1.2em resolves once to 1.44x");
    assert_eq!(nested_typo.font_style, 0, "explicit font-style: normal overrides imported italic");

    // 3. Single-image figure folds caption onto Image block (no duplicate caption paragraph)
    let fig_img_idx = ch0_mask_all
        .blocks
        .iter()
        .position(|b| matches!(b, Block::Image { resource_path, caption, .. } if resource_path.ends_with("fig1.png") && caption == "Figure 1 caption"))
        .expect("figure image with folded caption");
    let fig_group = ext_all
        .groups
        .iter()
        .find(|g| g.kind == LayoutGroupKind::Figure)
        .expect("figure group");
    assert_eq!(fig_group.start_block, fig_img_idx as u32);
    assert_eq!(fig_group.caption_block_index, -1, "folded caption must not duplicate");

    // 4. Callout box group
    let callout_group = ext_all
        .groups
        .iter()
        .find(|g| g.kind == LayoutGroupKind::Box && g.border_style == BorderStyleKind::Solid)
        .expect("callout box group");
    assert_eq!(callout_group.width, CssLength::new(CssLengthUnit::Percent, 8500));
    assert_eq!(callout_group.align, TextAlign::Center);
    assert_eq!(callout_group.border_width_px_x100, 100);
    assert_eq!(callout_group.padding_start, CssLength::new(CssLengthUnit::Px, 1200));

    // 5. Image size reducibility: clean wrapper reduces to 50%, padded wrapper is non-reducible
    let clean_img_idx = ch0_mask_all
        .blocks
        .iter()
        .position(|b| matches!(b, Block::Image { resource_path, .. } if resource_path.ends_with("clean.png")))
        .expect("clean image");
    let padded_img_idx = ch0_mask_all
        .blocks
        .iter()
        .position(|b| matches!(b, Block::Image { resource_path, .. } if resource_path.ends_with("padded.png")))
        .expect("padded image");

    let clean_size = ext_all
        .image_sizes
        .iter()
        .find(|s| s.block_index == clean_img_idx as u32)
        .expect("clean image size");
    assert!(clean_size.has_reducible_content_width);
    assert_eq!(
        clean_size.reducible_content_width,
        CssLength::new(CssLengthUnit::Percent, 5000)
    );
    assert_ne!(clean_size.containing_group_id, 0);

    let padded_size = ext_all
        .image_sizes
        .iter()
        .find(|s| s.block_index == padded_img_idx as u32)
        .expect("padded image size");
    assert!(
        !padded_size.has_reducible_content_width,
        "padded wrapper must NOT be marked reducible"
    );

    // Mask IMAGE_SIZE only (no GROUPS): clean still reduces, padded still non-reducible, groups empty
    let (_, ext_img_only) = book
        .load_chapter_with_layout(0, layout_features::IMAGE_SIZE)
        .expect("load image size only");
    let ext_img_only = ext_img_only.expect("image size ext");
    assert!(ext_img_only.groups.is_empty());
    let clean_only = ext_img_only
        .image_sizes
        .iter()
        .find(|s| s.block_index == clean_img_idx as u32)
        .expect("clean image size only");
    assert_eq!(clean_only.containing_group_id, 0);
    assert!(clean_only.has_reducible_content_width);
    assert_eq!(
        clean_only.reducible_content_width,
        CssLength::new(CssLengthUnit::Percent, 5000)
    );

    // 6. Tables: mixed header metadata + cross-document internal link + headerless table
    let mixed_tbl_idx = ch0_mask_all
        .blocks
        .iter()
        .position(|b| matches!(b, Block::Table { id, .. } if id == "tbl-mixed"))
        .expect("mixed table");
    if let Block::Table { rows, .. } = &ch0_mask_all.blocks[mixed_tbl_idx] {
        let link_cell = &rows[0].cells[1];
        assert!(
            link_cell.inlines.iter().any(|inl| matches!(
                inl,
                Inline::InternalLink {
                    chapter_index: 1,
                    anchor_id,
                    ..
                } if anchor_id == "target"
            )),
            "cross-document link inside table cell must resolve to chapter 1 #target"
        );
    }
    let mixed_hdr = ext_all
        .table_headers
        .iter()
        .find(|h| h.block_index == mixed_tbl_idx as u32)
        .expect("mixed table header record");
    assert!(mixed_hdr.has_any_header);
    assert_eq!(mixed_hdr.cells.len(), 1);
    assert_eq!(mixed_hdr.cells[0].row_index, 0);
    assert_eq!(mixed_hdr.cells[0].col_index, 0);
    assert_eq!(mixed_hdr.cells[0].scope, TableHeaderScope::Row);

    let hdrless_tbl_idx = ch0_mask_all
        .blocks
        .iter()
        .position(|b| matches!(b, Block::Table { id, .. } if id == "tbl-headerless"))
        .expect("headerless table");
    let hdrless_rec = ext_all
        .table_headers
        .iter()
        .find(|h| h.block_index == hdrless_tbl_idx as u32)
        .expect("headerless table record");
    assert!(!hdrless_rec.has_any_header);
    assert!(hdrless_rec.cells.is_empty());

    // 7. RBEX wire roundtrip & fingerprint verification
    let rbex_bytes = encode_chapter_layout(&ext_all);
    let decoded_ext = decode_chapter_layout(&rbex_bytes).expect("decode rbex");
    assert_eq!(decoded_ext, ext_all);
    assert_eq!(
        decoded_ext.baseline_fingerprint,
        compute_chapter_baseline_fingerprint(&ch0_mask_all)
    );

    // 8. Late-chapter unsupported layout detection (Ch 1 has display: grid)
    let (ch1_ir, ch1_ext) = book
        .load_chapter_with_layout(1, layout_features::ALL)
        .expect("load ch1");
    assert_eq!(ch1_ir.fallback_reason, FallbackReason::UnsupportedLayout);
    let ch1_ext = ch1_ext.expect("ch1 ext");
    assert_ne!(
        ch1_ext.unsupported_layout_flags & unsupported_layout_flags::GRID_OR_FLEX,
        0
    );
}

#[test]
fn css_import_cycle_terminates_safely() {
    let opf = opf_for_chapters(&[("ch0", "ch1.xhtml")]);
    let epub = build_synthetic_epub(&[
        ("META-INF/container.xml", minimal_container_xml()),
        ("OEBPS/content.opf", &opf),
        ("OEBPS/a.css", "@import \"b.css\"; p { text-align: center; }"),
        ("OEBPS/b.css", "@import \"a.css\"; p { font-size: 1.5em; }"),
        (
            "OEBPS/ch1.xhtml",
            r#"<html><head><link rel="stylesheet" href="a.css"/></head><body><p>Safe</p></body></html>"#,
        ),
    ]);
    let mut book = OpenedBook::open(epub.path(), Some(BookFormatKind::Epub)).expect("open epub");
    let (ch, ext) = book
        .load_chapter_with_layout(0, layout_features::TYPOGRAPHY)
        .expect("load chapter with cyclic css");
    assert_eq!(ch.blocks.len(), 1);
    let ext = ext.expect("typography ext");
    assert_eq!(ext.typography[0].font_size_x100, 150);
    assert_eq!(ext.typography[0].text_align, TextAlign::Center);
}

#[test]
fn rbex_decoder_rejects_malformed_and_truncated_payloads() {
    assert!(decode_chapter_layout(b"").is_err());
    assert!(decode_chapter_layout(b"RBIR\x03\x00").is_err());
    // Wrong major version
    let mut bad_ver = vec![0u8; 36];
    bad_ver[0..4].copy_from_slice(b"RBEX");
    bad_ver[4..6].copy_from_slice(&2u16.to_le_bytes());
    assert!(decode_chapter_layout(&bad_ver).is_err());
}

#[test]
fn publisher_page_breaks_preserve_figure_and_source_order() {
    let opf = opf_for_chapters(&[("a", "a.xhtml"), ("b", "b.xhtml")]);
    let xhtml = r#"<html><head><link rel="stylesheet" href="book.css"/></head><body>
        <p style="break-before:page">Before</p>
        <figure><img src="map.png" width="400" height="300"/><figcaption>Map</figcaption></figure>
        <p style="page-break-before:always">After</p>
        <p style="display:none;break-after:page">Hidden</p>
        <p class="reset" style="break-before:auto">Together</p>
        <div style="break-after:page"><p>Last</p></div>
        <p style="page-break-after:always">End</p>
    </body></html>"#;
    let epub = build_synthetic_epub(&[
        ("META-INF/container.xml", minimal_container_xml()),
        ("OEBPS/content.opf", &opf),
        ("OEBPS/book.css", "figure { page-break-before: always; break-after: page } .reset { page-break-before: always }"),
        ("OEBPS/a.xhtml", xhtml),
        ("OEBPS/b.xhtml", "<html><body><p>Next</p></body></html>"),
    ]);
    let mut book = OpenedBook::open(epub.path(), Some(BookFormatKind::Epub)).unwrap();
    let (chapter, layout) = book
        .load_chapter_with_layout(0, layout_features::ALL)
        .unwrap();
    let (base, _) = book
        .load_chapter_with_layout(0, layout_features::NONE)
        .unwrap();
    assert_eq!(encode_chapter(&chapter), encode_chapter(&base));
    let spans: Vec<_> = chapter
        .blocks
        .iter()
        .map(|block| match block {
            Block::Paragraph { inlines, .. } => match inlines.as_slice() {
                [Inline::Text { text, .. }] => text.as_str(),
                _ => panic!("unexpected text {inlines:?}"),
            },
            Block::Image { caption, .. } => caption.as_str(),
            Block::PageBreak => "|",
            _ => panic!("unexpected block {block:?}"),
        })
        .collect();
    assert_eq!(
        spans,
        ["Before", "|", "Map", "|", "After", "Together", "Last", "|", "End"]
    );
    assert_eq!(layout.unwrap().image_sizes[0].block_index, 2);
    let (next, _) = book
        .load_chapter_with_layout(1, layout_features::ALL)
        .unwrap();
    assert!(matches!(next.blocks.as_slice(), [Block::Paragraph { .. }]));
}
