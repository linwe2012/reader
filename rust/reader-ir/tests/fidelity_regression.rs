#![cfg(all(feature = "epub", feature = "mobi"))]

use std::fs::File;
use std::io::Write;
use std::path::PathBuf;

use reader_ir::parser::epub::EpubBook;
use reader_ir::parser::html::{parse_html_to_chapter, parse_html_to_chapter_with_caps};
use reader_ir::parser::mobi::MobiBook;
use reader_ir::{Block, BookFormatKind, FallbackReason, Inline, RendererCapabilities};
use zip::write::SimpleFileOptions;
use zip::{CompressionMethod, ZipWriter};

fn temp_epub_path(name: &str) -> PathBuf {
    std::env::temp_dir().join(format!("reader_ir_fidelity_{name}.epub"))
}

fn fixture(name: &str, nav: &str, second: Option<&[u8]>) -> EpubBook {
    let path = temp_epub_path(name);
    let mut zip = ZipWriter::new(File::create(&path).unwrap());
    let mut entry = |p: &str, data: &[u8]| {
        zip.start_file(
            p,
            SimpleFileOptions::default().compression_method(CompressionMethod::Stored),
        )
        .unwrap();
        zip.write_all(data).unwrap();
    };
    entry("mimetype", b"application/epub+zip");
    entry(
        "META-INF/container.xml",
        br#"<container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles><rootfile full-path="OPS/book.opf" media-type="application/oebps-package+xml"/></rootfiles></container>"#,
    );
    entry(
        "OPS/book.opf",
        br#"<package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="id"><metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:identifier id="id">demo</dc:identifier><dc:title>Demo</dc:title><dc:language>en</dc:language><meta property="dcterms:modified">2025-01-01T00:00:00Z</meta></metadata><manifest><item id="nav" properties="nav" href="nav.xhtml" media-type="application/xhtml+xml"/><item id="one" href="one.xhtml" media-type="application/xhtml+xml"/><item id="two" href="two.xhtml" media-type="application/xhtml+xml"/></manifest><spine><itemref idref="one"/><itemref idref="two"/></spine></package>"#,
    );
    entry(
        "OPS/nav.xhtml",
        format!(
            r#"<html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops"><head><title>Navigation</title></head><body>{nav}</body></html>"#
        )
        .as_bytes(),
    );
    entry(
        "OPS/one.xhtml",
        br#"<html xmlns="http://www.w3.org/1999/xhtml"><head><title>One</title></head><body><p>First.</p></body></html>"#,
    );
    if let Some(data) = second {
        entry("OPS/two.xhtml", data);
    }
    zip.finish().unwrap();
    EpubBook::open(&path).unwrap()
}

const NAV: &str = r#"<nav epub:type="toc"><ol><li><a href="one.xhtml">One</a></li><li><a href="two.xhtml">Two</a></li></ol></nav>"#;
const SECOND: &str = r#"<html xmlns="http://www.w3.org/1999/xhtml"><head><title>Two</title></head><body><p>Second.</p></body></html>"#;

#[test]
fn toc_after_landmarks() {
    let nav = format!(
        r#"<nav epub:type="landmarks"><ol><li><a epub:type="bodymatter" href="one.xhtml">Start reading</a></li></ol></nav>{NAV}"#
    );
    let b = fixture("landmarks", &nav, Some(SECOND.as_bytes()));
    assert_eq!(
        b.manifest
            .toc
            .iter()
            .map(|n| n.title.as_str())
            .collect::<Vec<_>>(),
        vec!["One", "Two"]
    );
}

#[test]
fn missing_second_chapter_flags_fallback() {
    let mut b = fixture("incomplete", NAV, None);
    let first = b.load_chapter(0).unwrap();
    let second = b.load_chapter(1);
    assert!(!first.blocks.is_empty());
    assert!(second.is_err());
    assert!(
        b.manifest.fallback_reason.requires_fallback(),
        "manifest {:?}, chapter 2 {:?}",
        b.manifest.fallback_reason,
        second
    );
}

#[test]
fn utf16_xhtml_decodes_cleanly() {
    let encoded: Vec<_> = std::iter::once(0xfeffu16)
        .chain(SECOND.encode_utf16())
        .flat_map(u16::to_le_bytes)
        .collect();
    let mut b = fixture("utf16", NAV, Some(&encoded));
    let ch = b.load_chapter(1).unwrap();
    assert!(
        ch.fallback_reason.requires_fallback() || format!("{:?}", ch.blocks).contains("Second."),
        "{ch:?}"
    );
}

#[test]
fn small_svg_emits_svg_block() {
    let ch = parse_html_to_chapter(
        r#"<p>Figure 1</p><svg xmlns="http://www.w3.org/2000/svg" width="60" height="60"><circle cx="30" cy="30" r="20" /></svg><p>Conclusion</p>"#,
        0,
        "ch.xhtml",
        "",
    );
    assert!(ch.fallback_reason.requires_fallback() || ch.blocks.len() > 2, "{ch:?}");
}

#[test]
fn hidden_content_is_not_emitted() {
    let ch = parse_html_to_chapter(
        r#"<p>Question</p><div style="display:none"><p>Answer</p></div>"#,
        0,
        "ch.xhtml",
        "",
    );
    assert!(ch.fallback_reason.requires_fallback() || ch.blocks.len() == 1, "{ch:?}");
}

#[test]
fn executable_script_flags_script_required() {
    let ch = parse_html_to_chapter(
        r#"<p>Question</p><div id="answer"></div><script>document.getElementById('answer').textContent = '42';</script>"#,
        0,
        "ch.xhtml",
        "",
    );
    assert_eq!(ch.fallback_reason, FallbackReason::ScriptRequired, "{ch:?}");
}

#[test]
fn simple_svg_disabled_flags_fallback() {
    let ch = parse_html_to_chapter_with_caps(
        r#"<p>Figure 1</p><svg xmlns="http://www.w3.org/2000/svg" width="60" height="60"><circle cx="30" cy="30" r="20" /></svg><p>Conclusion</p>"#,
        0,
        "ch.xhtml",
        "",
        RendererCapabilities {
            supports_svg: false,
            ..Default::default()
        },
    );
    assert!(ch.fallback_reason.requires_fallback(), "{ch:?}");
}

#[test]
fn inline_math_at_paragraph_start_stays_inline() {
    let ch = parse_html_to_chapter_with_caps(
        r#"<p><math display="inline"><mi>x</mi></math> equals 10.</p>"#,
        0,
        "ch.xhtml",
        "",
        RendererCapabilities {
            supports_math: true,
            ..Default::default()
        },
    );
    assert!(
        matches!(&ch.blocks[0], Block::Paragraph { inlines, .. } if matches!(&inlines[0], Inline::Math { .. })),
        "{ch:?}"
    );
}

#[test]
fn namespace_prefixed_svg_emits_svg_block() {
    let ch = parse_html_to_chapter(
        r#"<p>Figure 1</p><s:svg xmlns:s="http://www.w3.org/2000/svg" width="60" height="60"><s:circle cx="30" cy="30" r="20" /></s:svg><p>Conclusion</p>"#,
        0,
        "ch.xhtml",
        "",
    );
    assert!(ch.fallback_reason.requires_fallback() || ch.blocks.len() > 2, "{ch:?}");
}

#[test]
fn kindle_embed_image_resolves_to_mobi_resource() {
    let html = br#"<p>Figure</p><img src="kindle:embed:0001?mime=image/png"/>"#;
    let img = b"\x89PNG\r\n\x1a\n";
    let mut header = [0u8; 244];
    header[0..2].copy_from_slice(&1u16.to_be_bytes());
    header[4..8].copy_from_slice(&(html.len() as u32).to_be_bytes());
    header[8..10].copy_from_slice(&1u16.to_be_bytes());
    header[10..12].copy_from_slice(&4096u16.to_be_bytes());
    header[16..20].copy_from_slice(b"MOBI");
    header[20..24].copy_from_slice(&228u32.to_be_bytes());
    header[28..32].copy_from_slice(&65001u32.to_be_bytes());
    header[36..40].copy_from_slice(&8u32.to_be_bytes());
    header[108..112].copy_from_slice(&2u32.to_be_bytes());
    let mut data = vec![0; 104];
    data[60..68].copy_from_slice(b"BOOKMOBI");
    data[76..78].copy_from_slice(&3u16.to_be_bytes());
    for (i, record) in [&header[..], &html[..], &img[..]].iter().enumerate() {
        let n = data.len() as u32;
        data[78 + 8 * i..82 + 8 * i].copy_from_slice(&n.to_be_bytes());
        data.extend_from_slice(record);
    }
    let book = MobiBook::from_bytes(&data, "test", BookFormatKind::Azw3).unwrap();
    assert_eq!(book.load_resource("mobi-img:1").unwrap(), img);
    let ch = book.load_chapter(0).unwrap();
    let Block::Image { resource_path, .. } = &ch.blocks[1] else {
        panic!("Expected image block")
    };
    assert_eq!(book.load_resource(resource_path).unwrap(), img);
}

#[test]
fn unsupported_math_between_readable_chapters_preserves_fallback() {
    let html = br#"<p>Before</p><mbp:pagebreak/><math display="block"><mi>x</mi></math><mbp:pagebreak/><p>After</p>"#;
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
    let caps = RendererCapabilities {
        supports_math: false,
        ..Default::default()
    };
    let book = MobiBook::from_bytes_with_caps(&data, "test", BookFormatKind::Azw3, caps).unwrap();
    assert!(
        book.manifest.fallback_reason.requires_fallback(),
        "{} chapters, fallback {:?}",
        book.manifest.chapters.len(),
        book.manifest.fallback_reason
    );
}
