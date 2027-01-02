#![cfg(all(feature = "epub", feature = "mobi"))]

use std::fs::File;
use std::io::Write;
use std::path::PathBuf;
use std::sync::atomic::{AtomicU64, Ordering};

use flate2::write::ZlibEncoder;
use flate2::Compression;
use reader_ir::parser::epub::EpubBook;
use reader_ir::parser::html::{decode_html_entities, parse_html_to_chapter_with_caps, resolve_relative_path};
use reader_ir::parser::mobi::MobiBook;
use reader_ir::parser::smil::parse_smil;
use reader_ir::{
    Block, BookFormatKind, FallbackReason, Inline, MathFormat, RendererCapabilities,
    SmilSyncPoint, WritingDirection,
};
use zip::write::SimpleFileOptions;
use zip::{CompressionMethod, ZipWriter};

static NEXT_ID: AtomicU64 = AtomicU64::new(1);

fn temp_epub_path(tag: &str) -> PathBuf {
    let id = NEXT_ID.fetch_add(1, Ordering::Relaxed);
    std::env::temp_dir().join(format!(
        "reader_ir_epub3_{tag}_{}_{id}.epub",
        std::process::id()
    ))
}

fn build_epub(tag: &str, files: &[(&str, &[u8])]) -> PathBuf {
    let path = temp_epub_path(tag);
    let file = File::create(&path).unwrap();
    let mut zip = ZipWriter::new(file);
    let opts = SimpleFileOptions::default().compression_method(CompressionMethod::Deflated);
    for (name, data) in files {
        zip.start_file(*name, opts).unwrap();
        zip.write_all(data).unwrap();
    }
    zip.finish().unwrap();
    path
}

const CONTAINER_XML: &[u8] = br#"<?xml version="1.0" encoding="UTF-8"?>
<container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
  <rootfiles>
    <rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/>
  </rootfiles>
</container>"#;

#[test]
fn epub3_nav_toc_and_landmarks_precedence() {
    let opf = br#"<?xml version="1.0" encoding="UTF-8"?>
<package version="3.0" xmlns="http://www.idpf.org/2007/opf" unique-identifier="uid">
  <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
    <dc:identifier id="uid">urn:uuid:11111111-2222-3333-4444-555555555555</dc:identifier>
    <dc:title>EPUB 3 Nav &amp; Landmarks</dc:title>
    <dc:creator>Ada</dc:creator>
    <dc:language>en</dc:language>
  </metadata>
  <manifest>
    <item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>
    <item id="ch1" href="ch1.xhtml" media-type="application/xhtml+xml"/>
    <item id="ch2" href="ch2.xhtml" media-type="application/xhtml+xml"/>
  </manifest>
  <spine>
    <itemref idref="ch1"/>
    <itemref idref="ch2"/>
  </spine>
</package>"#;

    let nav = br#"<html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops">
<body>
  <nav epub:type="landmarks">
    <ol>
      <li><a epub:type="cover" href="ch1.xhtml">Cover Landmark</a></li>
      <li><a epub:type="bodymatter" href="ch2.xhtml">Start Here</a></li>
    </ol>
  </nav>
  <nav epub:type="page-list">
    <ol><li><a href="ch1.xhtml#p1">1</a></li></ol>
  </nav>
  <nav epub:type="toc">
    <ol>
      <li><a href="ch1.xhtml">Part One</a>
        <ol><li><a href="ch2.xhtml#sec1">Chapter 1.1</a></li></ol>
      </li>
    </ol>
  </nav>
</body>
</html>"#;

    let path = build_epub(
        "nav_landmarks",
        &[
            ("META-INF/container.xml", CONTAINER_XML),
            ("OEBPS/content.opf", opf),
            ("OEBPS/nav.xhtml", nav),
            ("OEBPS/ch1.xhtml", b"<html><body><p id='p1'>Intro</p></body></html>"),
            ("OEBPS/ch2.xhtml", b"<html><body><p id='sec1'>Body</p></body></html>"),
        ],
    );
    let book = EpubBook::open(&path).unwrap();
    let _ = std::fs::remove_file(&path);

    assert_eq!(book.manifest.title, "EPUB 3 Nav & Landmarks");
    assert_eq!(book.manifest.toc.len(), 2);
    assert_eq!(book.manifest.toc[0].title, "Part One");
    assert_eq!(book.manifest.toc[0].level, 0);
    assert_eq!(book.manifest.toc[1].title, "Chapter 1.1");
    assert_eq!(book.manifest.toc[1].level, 1);
    assert_eq!(book.manifest.toc[1].chapter_index, 1);
    assert_eq!(book.manifest.toc[1].anchor_id, "sec1");
}

#[test]
fn epub3_direction_vertical_rl_and_fixed_layout_metadata() {
    // 1. RTL via page-progression-direction="rtl" on non-CJK book
    let opf_rtl = br#"<?xml version="1.0" encoding="UTF-8"?>
<package version="3.0" xmlns="http://www.idpf.org/2007/opf">
  <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
    <dc:title>RTL Book</dc:title>
    <dc:language>en</dc:language>
  </metadata>
  <manifest><item id="ch1" href="ch1.xhtml" media-type="application/xhtml+xml"/></manifest>
  <spine page-progression-direction="rtl"><itemref idref="ch1"/></spine>
</package>"#;
    let p_rtl = build_epub(
        "rtl",
        &[
            ("META-INF/container.xml", CONTAINER_XML),
            ("OEBPS/content.opf", opf_rtl),
            ("OEBPS/ch1.xhtml", b"<html><body><p>RTL text</p></body></html>"),
        ],
    );
    let b_rtl = EpubBook::open(&p_rtl).unwrap();
    let _ = std::fs::remove_file(&p_rtl);
    assert_eq!(b_rtl.manifest.writing_direction, WritingDirection::Rtl);

    // 2. Vertical-RL via primary-writing-mode / CJK RTL progression
    let opf_vrl = br#"<?xml version="1.0" encoding="UTF-8"?>
<package version="3.0" xmlns="http://www.idpf.org/2007/opf">
  <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
    <dc:title>Vertical Novel</dc:title>
    <dc:language>ja</dc:language>
    <meta name="primary-writing-mode" content="vertical-rl"/>
  </metadata>
  <manifest><item id="ch1" href="ch1.xhtml" media-type="application/xhtml+xml"/></manifest>
  <spine page-progression-direction="rtl"><itemref idref="ch1"/></spine>
</package>"#;
    let p_vrl = build_epub(
        "vrl",
        &[
            ("META-INF/container.xml", CONTAINER_XML),
            ("OEBPS/content.opf", opf_vrl),
            ("OEBPS/ch1.xhtml", "<html><body><p>縦書き</p></body></html>".as_bytes()),
        ],
    );
    let b_vrl = EpubBook::open(&p_vrl).unwrap();
    let _ = std::fs::remove_file(&p_vrl);
    assert_eq!(b_vrl.manifest.writing_direction, WritingDirection::VerticalRl);

    // 3. rendition:layout="pre-paginated" triggers FallbackReason::FixedLayout
    let opf_fxl = br#"<?xml version="1.0" encoding="UTF-8"?>
<package version="3.0" xmlns="http://www.idpf.org/2007/opf">
  <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
    <dc:title>Fixed Layout</dc:title>
    <meta property="rendition:layout">pre-paginated</meta>
  </metadata>
  <manifest><item id="ch1" href="ch1.xhtml" media-type="application/xhtml+xml"/></manifest>
  <spine><itemref idref="ch1"/></spine>
</package>"#;
    let p_fxl = build_epub(
        "fxl",
        &[
            ("META-INF/container.xml", CONTAINER_XML),
            ("OEBPS/content.opf", opf_fxl),
            ("OEBPS/ch1.xhtml", b"<html><body><p>Page 1</p></body></html>"),
        ],
    );
    let b_fxl = EpubBook::open(&p_fxl).unwrap();
    let _ = std::fs::remove_file(&p_fxl);
    assert_eq!(b_fxl.manifest.fallback_reason, FallbackReason::FixedLayout);
}

#[test]
fn epub3_woff1_unwrap_and_obfuscated_fonts_with_dc_identifier() {
    // Construct a minimal valid WOFF1 container wrapping a single fake 'head' table.
    let raw_table = b"0123456789abcdef0123456789abcdef";
    let mut enc = ZlibEncoder::new(Vec::new(), Compression::default());
    enc.write_all(raw_table).unwrap();
    let comp = enc.finish().unwrap();

    let table_offset = 44u32 + 20;
    let mut woff = Vec::new();
    woff.extend_from_slice(b"wOFF");
    woff.extend_from_slice(&0x0001_0000u32.to_be_bytes()); // flavor TTF
    woff.extend_from_slice(&((table_offset as usize + comp.len()) as u32).to_be_bytes());
    woff.extend_from_slice(&1u16.to_be_bytes()); // numTables
    woff.extend_from_slice(&0u16.to_be_bytes()); // reserved
    woff.extend_from_slice(&((12 + 16 + raw_table.len()) as u32).to_be_bytes()); // totalSfntSize
    woff.extend_from_slice(&1u16.to_be_bytes()); // majorVersion
    woff.extend_from_slice(&0u16.to_be_bytes()); // minorVersion
    woff.extend_from_slice(&[0u8; 20]); // meta/priv offsets
    // Table directory entry
    woff.extend_from_slice(b"head");
    woff.extend_from_slice(&table_offset.to_be_bytes());
    woff.extend_from_slice(&(comp.len() as u32).to_be_bytes());
    woff.extend_from_slice(&(raw_table.len() as u32).to_be_bytes());
    woff.extend_from_slice(&0xDEAD_BEEFu32.to_be_bytes());
    woff.extend_from_slice(&comp);

    // Adobe obfuscate a 1080-byte pseudo-TTF with the dc:identifier UUID.
    let uid = "urn:uuid:01020304-0506-0708-090a-0b0c0d0e0f10";
    let adobe_key: [u8; 16] = [
        0x01, 0x02, 0x03, 0x04, 0x05, 0x06, 0x07, 0x08, 0x09, 0x0a, 0x0b, 0x0c, 0x0d, 0x0e, 0x0f,
        0x10,
    ];
    let mut raw_ttf = vec![0x42u8; 1080];
    raw_ttf[0..4].copy_from_slice(&[0x00, 0x01, 0x00, 0x00]);
    let mut obf_adobe = raw_ttf.clone();
    for (i, b) in obf_adobe[..1024].iter_mut().enumerate() {
        *b ^= adobe_key[i % 16];
    }

    let opf = format!(
        r#"<?xml version="1.0" encoding="UTF-8"?>
<package version="3.0" xmlns="http://www.idpf.org/2007/opf" unique-identifier="pub-id">
  <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
    <dc:identifier id="other">isbn:9780000000000</dc:identifier>
    <dc:identifier id="pub-id">{uid}</dc:identifier>
    <dc:title>Fonts</dc:title>
  </metadata>
  <manifest>
    <item id="ch1" href="ch1.xhtml" media-type="application/xhtml+xml"/>
    <item id="f1" href="fonts/test.woff" media-type="font/woff"/>
    <item id="f2" href="fonts/adobe.ttf" media-type="font/ttf"/>
  </manifest>
  <spine><itemref idref="ch1"/></spine>
</package>"#
    );
    let encryption = br#"<?xml version="1.0"?>
<encryption xmlns="urn:oasis:names:tc:opendocument:xmlns:container" xmlns:enc="http://www.w3.org/2001/04/xmlenc#">
  <enc:EncryptedData>
    <enc:EncryptionMethod Algorithm="http://ns.adobe.com/pdf/encryption#RC"/>
    <enc:CipherData><enc:CipherReference URI="OEBPS/fonts/adobe.ttf"/></enc:CipherData>
  </enc:EncryptedData>
</encryption>"#;

    let path = build_epub(
        "fonts",
        &[
            ("META-INF/container.xml", CONTAINER_XML),
            ("META-INF/encryption.xml", encryption),
            ("OEBPS/content.opf", opf.as_bytes()),
            ("OEBPS/ch1.xhtml", b"<html><body><p>Fonts</p></body></html>"),
            ("OEBPS/fonts/test.woff", &woff),
            ("OEBPS/fonts/adobe.ttf", &obf_adobe),
        ],
    );
    let mut book = EpubBook::open(&path).unwrap();
    let _ = std::fs::remove_file(&path);

    let sfnt = book.load_resource("OEBPS/fonts/test.woff").unwrap();
    assert_eq!(&sfnt[0..4], &[0x00, 0x01, 0x00, 0x00]);
    assert!(sfnt.windows(raw_table.len()).any(|w| w == raw_table));
    assert_eq!(book.load_resource("OEBPS/fonts/adobe.ttf").unwrap(), raw_ttf);
}

#[test]
fn epub3_ruby_footnotes_mathml_svg_and_css_var_calc() {
    let opf = br#"<?xml version="1.0" encoding="UTF-8"?>
<package version="3.0" xmlns="http://www.idpf.org/2007/opf">
  <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
    <dc:title>Rich EPUB3</dc:title>
  </metadata>
  <manifest>
    <item id="css" href="style.css" media-type="text/css"/>
    <item id="ch1" href="ch1.xhtml" media-type="application/xhtml+xml"/>
  </manifest>
  <spine><itemref idref="ch1"/></spine>
</package>"#;

    let css = br#"
:root { --indent: 16px; --accent: #336699; }
p.var-calc { margin-top: calc(var(--indent) + 8px); color: var(--accent); }
"#;

    let html = r##"<html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops">
<head><link rel="stylesheet" href="style.css"/></head>
<body>
  <p class="var-calc"><ruby>漢字<rt>かんじ</rt></ruby> text <a epub:type="noteref" href="#fn1">1</a></p>
  <math display="block"><mi>E</mi><mo>=</mo><mi>m</mi><msup><mi>c</mi><mn>2</mn></msup></math>
  <svg width="100" height="50"><rect x="0" y="0" width="100" height="50"/></svg>
  <aside epub:type="footnote" id="fn1"><p>Footnote explanation.</p></aside>
</body>
</html>"##;

    let path = build_epub(
        "rich_epub3",
        &[
            ("META-INF/container.xml", CONTAINER_XML),
            ("OEBPS/content.opf", opf),
            ("OEBPS/style.css", css),
            ("OEBPS/ch1.xhtml", html.as_bytes()),
        ],
    );
    let mut book = EpubBook::open_with_caps(
        &path,
        RendererCapabilities {
            supports_svg: true,
            supports_math: true,
            max_table_columns: 0,
        },
    )
    .unwrap();
    let _ = std::fs::remove_file(&path);

    let ch = book.load_chapter(0).unwrap();
    assert_eq!(ch.fallback_reason, FallbackReason::None);

    let has_ruby = ch.blocks.iter().any(|b| match b {
        Block::Paragraph { inlines, .. } => inlines.iter().any(|inl| {
            matches!(inl, Inline::Ruby { base, annotation, .. } if base == "漢字" && annotation == "かんじ")
        }),
        _ => false,
    });
    assert!(has_ruby, "Expected Ruby inline in {:?}", ch.blocks);

    let has_noteref = ch.blocks.iter().any(|b| match b {
        Block::Paragraph { inlines, .. } => inlines.iter().any(|inl| {
            matches!(inl, Inline::InternalLink { anchor_id, is_footnote: true, .. } if anchor_id == "fn1")
        }),
        _ => false,
    });
    assert!(has_noteref, "Expected footnote ref in {:?}", ch.blocks);

    let has_math = ch.blocks.iter().any(|b| {
        matches!(b, Block::Math { format: MathFormat::MathMl, display: true, source, .. } if source.contains("<mi>E</mi>"))
    });
    assert!(has_math, "Expected display MathML block in {:?}", ch.blocks);

    let has_svg = ch
        .blocks
        .iter()
        .any(|b| matches!(b, Block::Svg { svg_xml, .. } if svg_xml.contains("<rect")));
    assert!(has_svg, "Expected inline SVG block in {:?}", ch.blocks);

    let has_footnote = ch
        .blocks
        .iter()
        .any(|b| matches!(b, Block::Footnote { id, .. } if id == "fn1"));
    assert!(has_footnote, "Expected footnote aside block in {:?}", ch.blocks);

    // Check CSS var() + calc() resolved onto paragraph style
    let has_var_calc_style = ch.blocks.iter().any(|b| match b {
        Block::Paragraph { style, inlines, .. } => {
            style.margin_top_em_x100 > 0
                || inlines
                    .iter()
                    .any(|i| matches!(i, Inline::Text { style, .. } if style.color_argb == 0xFF33_6699))
        }
        _ => false,
    });
    assert!(
        has_var_calc_style,
        "Expected CSS var()/calc() styling in {:?}",
        ch.blocks
    );
}

#[test]
fn epub3_smil_media_overlay_and_traversal_rejection() {
    let smil = r#"<smil xmlns="http://www.w3.org/ns/SMIL" version="3.0">
  <body>
    <par><text src="../text/ch1.xhtml#s1"/><audio src="../audio/ch1.mp3" clipBegin="0s" clipEnd="2.5s"/></par>
    <par><text src="../../../etc/passwd"/><audio src="../audio/ch1.mp3" clipBegin="2.5s" clipEnd="4s"/></par>
    <par><text src="../text/ch1.xhtml#s2"/><audio src="C:\Windows\win.ini" clipBegin="4s" clipEnd="5s"/></par>
  </body>
</smil>"#;
    let pts = parse_smil(smil, "OEBPS/smil/ch1.smil", 10);
    assert_eq!(
        pts,
        vec![SmilSyncPoint {
            text_href: "OEBPS/text/ch1.xhtml".to_string(),
            anchor_id: "s1".to_string(),
            audio_href: "OEBPS/audio/ch1.mp3".to_string(),
            clip_begin_ms: 0,
            clip_end_ms: 2_500,
        }]
    );
}

#[test]
fn hostile_path_traversal_and_resource_guards() {
    assert_eq!(resolve_relative_path("OEBPS/ch1.xhtml", "../../../etc/passwd"), "");
    assert_eq!(resolve_relative_path("OEBPS/ch1.xhtml", "%2e%2e/%2e%2e/etc/passwd"), "");
    assert_eq!(resolve_relative_path("OEBPS/ch1.xhtml", "sub\\file.xhtml"), "");
    assert_eq!(resolve_relative_path("OEBPS/ch1.xhtml", "C:/Windows/System32/cmd.exe"), "");
    assert_eq!(resolve_relative_path("OEBPS/ch1.xhtml", "file\0.xhtml"), "");
    assert_eq!(
        resolve_relative_path("OEBPS/text/ch1.xhtml", "../images/ok.png"),
        "OEBPS/images/ok.png"
    );

    let opf = br#"<?xml version="1.0" encoding="UTF-8"?>
<package version="3.0" xmlns="http://www.idpf.org/2007/opf">
  <metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:title>Hostile Paths</dc:title></metadata>
  <manifest>
    <item id="ok" href="ch1.xhtml" media-type="application/xhtml+xml"/>
    <item id="trav" href="../../../etc/passwd" media-type="application/xhtml+xml"/>
    <item id="win" href="C:\secret.xhtml" media-type="application/xhtml+xml"/>
  </manifest>
  <spine>
    <itemref idref="trav"/>
    <itemref idref="win"/>
    <itemref idref="ok"/>
  </spine>
</package>"#;

    let path = build_epub(
        "hostile_paths",
        &[
            ("META-INF/container.xml", CONTAINER_XML),
            ("OEBPS/content.opf", opf),
            ("OEBPS/ch1.xhtml", b"<html><body><p>Safe</p></body></html>"),
        ],
    );
    let mut book = EpubBook::open(&path).unwrap();
    let _ = std::fs::remove_file(&path);

    assert_eq!(book.manifest.fallback_reason, FallbackReason::ParseError);
    assert_eq!(book.manifest.chapters.len(), 1);
    assert_eq!(book.manifest.chapters[0].href, "OEBPS/ch1.xhtml");
    assert!(book.load_resource("../../../etc/passwd").is_err());
    assert!(book.load_resource("OEBPS/../../secret").is_err());
    assert!(book.load_resource("C:\\Windows\\win.ini").is_err());
    assert!(book.load_resource("OEBPS/ch1.xhtml\0.txt").is_err());
}

#[test]
fn hostile_links_malformed_xml_oversized_attrs_and_entities() {
    let html = format!(
        r#"<html><body>
        <p>
          <a href="javascript:alert(1)">js</a>
          <a href="  JaVa&#x09;ScRiPt:alert(2)">js-obf</a>
          <a href="&#106;avascript:alert(3)">js-ent</a>
          <a href="vbscript:msgbox(1)">vb</a>
          <a href="data:text/html,&lt;script&gt;alert(1)&lt;/script&gt;">data-html</a>
          <a href="https://example.com/safe">safe</a>
        </p>
        <p data-big="{}">after-big</p>
        <p>entities: &#0; &#x0; &#9999999999999999999; &#xD800; {}</p>
        <div><span><p>unclosed"#,
        "A".repeat(20_000),
        "&".repeat(5_000)
    );

    let ch = parse_html_to_chapter_with_caps(
        &html,
        0,
        "OEBPS/ch1.xhtml",
        "Fallback",
        RendererCapabilities::default(),
    );

    let mut links = Vec::new();
    for b in &ch.blocks {
        if let Block::Paragraph { inlines, .. } = b {
            for inl in inlines {
                if let Inline::Link { text, href, .. } = inl {
                    links.push((text.clone(), href.clone()));
                }
            }
        }
    }
    assert_eq!(
        links,
        vec![("safe".to_string(), "https://example.com/safe".to_string())],
        "All dangerous link schemes must be stripped"
    );

    // Ensure malformed entities never emit NUL bytes and complete quickly
    let decoded = decode_html_entities(&format!("a&#0;b&#x0;c&#99999999999;d&#xD800;e{}", "&".repeat(20_000)));
    assert!(!decoded.contains('\0'));
}

#[test]
fn hostile_mobi_non_monotonic_offsets_and_decompression_bomb() {
    // 1. Non-monotonic PalmDB record offsets
    let mut bad = vec![0u8; 256];
    bad[60..68].copy_from_slice(b"BOOKMOBI");
    bad[76..78].copy_from_slice(&2u16.to_be_bytes());
    bad[78..82].copy_from_slice(&200u32.to_be_bytes()); // rec 0 at 200
    bad[86..90].copy_from_slice(&150u32.to_be_bytes()); // rec 1 at 150 (< rec 0!)
    assert!(MobiBook::from_bytes(&bad, "BadOffsets", BookFormatKind::Mobi).is_err());

    // 2. Offset pointing into PalmDB header table
    let mut bad_hdr = vec![0u8; 256];
    bad_hdr[60..68].copy_from_slice(b"BOOKMOBI");
    bad_hdr[76..78].copy_from_slice(&1u16.to_be_bytes());
    bad_hdr[78..82].copy_from_slice(&10u32.to_be_bytes());
    assert!(MobiBook::from_bytes(&bad_hdr, "BadHeaderOffset", BookFormatKind::Mobi).is_err());

    // 3. Real PalmDOC decompression bomb (> 64 MiB expanded from ~13.4 MB input)
    // Build 16 records each expanding from ~850 KB to ~4.25 MB (total ~68 MB > 64 MiB cap).
    let num_text_recs = 16usize;
    let mut header = [0u8; 244];
    header[0..2].copy_from_slice(&2u16.to_be_bytes()); // PalmDOC compression
    header[8..10].copy_from_slice(&(num_text_recs as u16).to_be_bytes());
    header[16..20].copy_from_slice(b"MOBI");
    header[20..24].copy_from_slice(&228u32.to_be_bytes());
    header[28..32].copy_from_slice(&65001u32.to_be_bytes());
    header[36..40].copy_from_slice(&6u32.to_be_bytes());
    header[108..112].copy_from_slice(&u32::MAX.to_be_bytes());

    let mut bomb_rec = Vec::with_capacity(1 + 2 * 450_000);
    bomb_rec.push(b'A');
    for _ in 0..450_000 {
        bomb_rec.push(0x80);
        bomb_rec.push(0x0F); // dist=1, len=10
    }

    let total_recs = 1 + num_text_recs;
    let mut data = Vec::with_capacity(78 + total_recs * 8 + header.len() + num_text_recs * bomb_rec.len());
    data.resize(78 + total_recs * 8, 0);
    data[60..68].copy_from_slice(b"BOOKMOBI");
    data[76..78].copy_from_slice(&(total_recs as u16).to_be_bytes());

    let off0 = data.len() as u32;
    data[78..82].copy_from_slice(&off0.to_be_bytes());
    data.extend_from_slice(&header);
    for r in 0..num_text_recs {
        let off = data.len() as u32;
        let slot = 78 + (r + 1) * 8;
        data[slot..slot + 4].copy_from_slice(&off.to_be_bytes());
        data.extend_from_slice(&bomb_rec);
    }

    let bomb_book = MobiBook::from_bytes(&data, "Bomb", BookFormatKind::Mobi).unwrap();
    assert_eq!(bomb_book.manifest.fallback_reason, FallbackReason::ParseError);
}

#[test]
fn epub_chapter_size_guard_rejects_oversized_entry() {
    // 33 MiB of zeros compresses to ~33 KB in DEFLATE, catching deceptive ZIP bomb headers.
    let opf = br#"<?xml version="1.0" encoding="UTF-8"?>
<package version="3.0" xmlns="http://www.idpf.org/2007/opf">
  <metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:title>ZipBomb</dc:title></metadata>
  <manifest><item id="ch1" href="ch1.xhtml" media-type="application/xhtml+xml"/></manifest>
  <spine><itemref idref="ch1"/></spine>
</package>"#;

    let path = temp_epub_path("zipbomb");
    {
        let file = File::create(&path).unwrap();
        let mut zip = ZipWriter::new(file);
        let opts = SimpleFileOptions::default().compression_method(CompressionMethod::Deflated);
        zip.start_file("META-INF/container.xml", opts).unwrap();
        zip.write_all(CONTAINER_XML).unwrap();
        zip.start_file("OEBPS/content.opf", opts).unwrap();
        zip.write_all(opf).unwrap();
        zip.start_file("OEBPS/ch1.xhtml", opts).unwrap();
        let chunk = vec![b' '; 1024 * 1024];
        for _ in 0..33 {
            zip.write_all(&chunk).unwrap();
        }
        zip.finish().unwrap();
    }

    let mut book = EpubBook::open(&path).unwrap();
    let _ = std::fs::remove_file(&path);
    assert!(book.load_chapter(0).is_err());
}

#[test]
fn epub3_absent_nav_falls_back_to_ncx() {
    let opf = br#"<?xml version="1.0" encoding="UTF-8"?>
<package version="3.0" xmlns="http://www.idpf.org/2007/opf">
  <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
    <dc:title>NCX Fallback Book</dc:title>
    <dc:language>en</dc:language>
  </metadata>
  <manifest>
    <item id="ncx" href="toc.ncx" media-type="application/x-dtbncx+xml"/>
    <item id="ch1" href="ch1.xhtml" media-type="application/xhtml+xml"/>
    <item id="ch2" href="ch2.xhtml" media-type="application/xhtml+xml"/>
  </manifest>
  <spine toc="ncx">
    <itemref idref="ch1"/>
    <itemref idref="ch2"/>
  </spine>
</package>"#;

    let ncx = br#"<?xml version="1.0" encoding="UTF-8"?>
<ncx xmlns="http://www.daisy.org/z3986/2005/ncx/" version="2005-1">
  <navMap>
    <navPoint id="np1" playOrder="1">
      <navLabel><text>Opening</text></navLabel>
      <content src="ch1.xhtml"/>
      <navPoint id="np2" playOrder="2">
        <navLabel><text>Details</text></navLabel>
        <content src="ch2.xhtml#sec2"/>
      </navPoint>
    </navPoint>
  </navMap>
</ncx>"#;

    let path = build_epub(
        "ncx_fallback",
        &[
            ("META-INF/container.xml", CONTAINER_XML),
            ("OEBPS/content.opf", opf),
            ("OEBPS/toc.ncx", ncx),
            ("OEBPS/ch1.xhtml", b"<html><body><p>One</p></body></html>"),
            ("OEBPS/ch2.xhtml", b"<html><body><p id='sec2'>Two</p></body></html>"),
        ],
    );
    let book = EpubBook::open(&path).unwrap();
    let _ = std::fs::remove_file(&path);

    assert_eq!(book.manifest.toc.len(), 2);
    assert_eq!(book.manifest.toc[0].title, "Opening");
    assert_eq!(book.manifest.toc[0].chapter_index, 0);
    assert_eq!(book.manifest.toc[0].level, 0);
    assert_eq!(book.manifest.toc[1].title, "Details");
    assert_eq!(book.manifest.toc[1].chapter_index, 1);
    assert_eq!(book.manifest.toc[1].anchor_id, "sec2");
    assert_eq!(book.manifest.toc[1].level, 1);
}

#[test]
fn epub3_broken_malformed_nav_falls_back_cleanly() {
    let opf = br#"<?xml version="1.0" encoding="UTF-8"?>
<package version="3.0" xmlns="http://www.idpf.org/2007/opf">
  <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
    <dc:title>Broken Nav Book</dc:title>
  </metadata>
  <manifest>
    <item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>
    <item id="ncx" href="toc.ncx" media-type="application/x-dtbncx+xml"/>
    <item id="ch1" href="ch1.xhtml" media-type="application/xhtml+xml"/>
    <item id="ch2" href="ch2.xhtml" media-type="application/xhtml+xml"/>
  </manifest>
  <spine toc="ncx">
    <itemref idref="ch1"/>
    <itemref idref="ch2"/>
  </spine>
</package>"#;

    let ncx = br#"<?xml version="1.0" encoding="UTF-8"?>
<ncx xmlns="http://www.daisy.org/z3986/2005/ncx/" version="2005-1">
  <navMap>
    <navPoint id="np1" playOrder="1">
      <navLabel><text>NCX Chapter 1</text></navLabel>
      <content src="ch1.xhtml"/>
    </navPoint>
    <navPoint id="np2" playOrder="2">
      <navLabel><text>NCX Chapter 2</text></navLabel>
      <content src="ch2.xhtml"/>
    </navPoint>
  </navMap>
</ncx>"#;

    // Case A: mismatched/unclosed XML inside nav before any link closes -> falls back to NCX
    let broken_nav = br#"<html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops">
<body><nav epub:type="toc"><ol><li><a href="ch1.xhtml">Unclosed<br>broken</div>"#;

    let path_a = build_epub(
        "broken_nav_ncx",
        &[
            ("META-INF/container.xml", CONTAINER_XML),
            ("OEBPS/content.opf", opf),
            ("OEBPS/nav.xhtml", broken_nav),
            ("OEBPS/toc.ncx", ncx),
            ("OEBPS/ch1.xhtml", b"<html><body><h1>Ch 1</h1><p>A</p></body></html>"),
            ("OEBPS/ch2.xhtml", b"<html><body><h1>Ch 2</h1><p>B</p></body></html>"),
        ],
    );
    let book_a = EpubBook::open(&path_a).unwrap();
    let _ = std::fs::remove_file(&path_a);

    assert_eq!(book_a.manifest.toc.len(), 2);
    assert_eq!(book_a.manifest.toc[0].title, "NCX Chapter 1");
    assert_eq!(book_a.manifest.toc[1].title, "NCX Chapter 2");

    // Case B: completely truncated binary garbage nav.xhtml without panicking
    let path_b = build_epub(
        "garbage_nav",
        &[
            ("META-INF/container.xml", CONTAINER_XML),
            ("OEBPS/content.opf", opf),
            ("OEBPS/nav.xhtml", b"<<<not xml at all\x00\xff"),
            ("OEBPS/toc.ncx", ncx),
            ("OEBPS/ch1.xhtml", b"<html><body><p>A</p></body></html>"),
            ("OEBPS/ch2.xhtml", b"<html><body><p>B</p></body></html>"),
        ],
    );
    let book_b = EpubBook::open(&path_b).unwrap();
    let _ = std::fs::remove_file(&path_b);
    assert_eq!(book_b.manifest.toc.len(), 2);
    assert_eq!(book_b.manifest.toc[0].title, "NCX Chapter 1");
}

#[test]
fn epub3_percent_encoded_utf8_chapter_and_image_hrefs() {
    let opf = r#"<?xml version="1.0" encoding="UTF-8"?>
<package version="3.0" xmlns="http://www.idpf.org/2007/opf">
  <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
    <dc:title>UTF-8 Hrefs</dc:title>
    <dc:language>ja</dc:language>
  </metadata>
  <manifest>
    <item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>
    <item id="ch1" href="ch%201%20%E6%97%A5%E6%9C%AC%E8%AA%9E.xhtml" media-type="application/xhtml+xml"/>
    <item id="ch2" href="ch 2 日本語.xhtml" media-type="application/xhtml+xml"/>
    <item id="img" href="images/fig%20%E5%9B%B3.png" media-type="image/png"/>
  </manifest>
  <spine>
    <itemref idref="ch1"/>
    <itemref idref="ch2"/>
  </spine>
</package>"#.as_bytes();

    let nav = r#"<html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops">
<body><nav epub:type="toc"><ol>
  <li><a href="ch%201%20%E6%97%A5%E6%9C%AC%E8%AA%9E.xhtml">第一章</a></li>
  <li><a href="ch%202%20%E6%97%A5%E6%9C%AC%E8%AA%9E.xhtml#s2">第二章</a></li>
</ol></nav></body></html>"#.as_bytes();

    let ch1 = br#"<html><body>
  <p>Hello <a href="ch%202%20%E6%97%A5%E6%9C%AC%E8%AA%9E.xhtml#s2">Jump to Ch2</a></p>
  <img src="images/fig%20%E5%9B%B3.png" alt="Figure"/>
</body></html>"#;
    let ch2 = b"<html><body><p id='s2'>Second chapter body.</p></body></html>";
    let fake_png: &[u8] = b"\x89PNG\r\n\x1a\nFAKEPNG";

    let path = build_epub(
        "utf8_hrefs",
        &[
            ("META-INF/container.xml", CONTAINER_XML),
            ("OEBPS/content.opf", opf),
            ("OEBPS/nav.xhtml", nav),
            ("OEBPS/ch 1 日本語.xhtml", ch1),
            ("OEBPS/ch 2 日本語.xhtml", ch2),
            ("OEBPS/images/fig 図.png", fake_png),
        ],
    );

    let mut book = EpubBook::open(&path).unwrap();
    let _ = std::fs::remove_file(&path);

    assert_eq!(book.manifest.fallback_reason, FallbackReason::None);
    assert_eq!(book.manifest.chapters.len(), 2);
    assert_eq!(book.manifest.toc.len(), 2);
    assert_eq!(book.manifest.toc[0].chapter_index, 0);
    assert_eq!(book.manifest.toc[1].chapter_index, 1);
    assert_eq!(book.manifest.toc[1].anchor_id, "s2");

    let c1 = book.load_chapter(0).unwrap();
    let has_internal_link = c1.blocks.iter().any(|b| match b {
        Block::Paragraph { inlines, .. } => inlines.iter().any(|inl| {
            matches!(
                inl,
                Inline::InternalLink { chapter_index: 1, anchor_id, .. } if anchor_id == "s2"
            )
        }),
        _ => false,
    });
    assert!(
        has_internal_link,
        "Expected percent-encoded cross-chapter link to resolve to chapter 1#s2: {:?}",
        c1.blocks
    );

    let img_path = c1
        .blocks
        .iter()
        .find_map(|b| match b {
            Block::Image { resource_path, .. } => Some(resource_path.clone()),
            _ => None,
        })
        .expect("Expected image block in chapter 1");
    assert_eq!(book.load_resource(&img_path).unwrap(), fake_png);
}

#[test]
fn epub3_spine_linear_no_is_skipped_without_panic() {
    let opf = br#"<?xml version="1.0" encoding="UTF-8"?>
<package version="3.0" xmlns="http://www.idpf.org/2007/opf">
  <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
    <dc:title>Non-Linear Spine</dc:title>
  </metadata>
  <manifest>
    <item id="ch1" href="ch1.xhtml" media-type="application/xhtml+xml"/>
    <item id="aux" href="aux.xhtml" media-type="application/xhtml+xml"/>
    <item id="ch2" href="ch2.xhtml" media-type="application/xhtml+xml"/>
  </manifest>
  <spine>
    <itemref idref="ch1" linear="yes"/>
    <itemref idref="aux" linear="no"/>
    <itemref idref="ch2"/>
  </spine>
</package>"#;

    let path = build_epub(
        "linear_no",
        &[
            ("META-INF/container.xml", CONTAINER_XML),
            ("OEBPS/content.opf", opf),
            ("OEBPS/ch1.xhtml", b"<html><body><p>First linear</p></body></html>"),
            ("OEBPS/aux.xhtml", b"<html><body><p>Auxiliary note</p></body></html>"),
            ("OEBPS/ch2.xhtml", b"<html><body><p>Second linear</p></body></html>"),
        ],
    );

    let mut book = EpubBook::open(&path).unwrap();
    let _ = std::fs::remove_file(&path);

    assert_eq!(book.manifest.fallback_reason, FallbackReason::None);
    assert_eq!(book.manifest.chapters.len(), 2);
    assert_eq!(book.manifest.chapters[0].href, "OEBPS/ch1.xhtml");
    assert_eq!(book.manifest.chapters[1].href, "OEBPS/ch2.xhtml");
    assert!(!book.load_chapter(0).unwrap().blocks.is_empty());
    assert!(!book.load_chapter(1).unwrap().blocks.is_empty());
    assert!(book.load_chapter(2).is_err());
}

#[test]
fn epub3_multi_stylesheet_import_cascade_inline_override_and_xml_lang() {
    let opf = br#"<?xml version="1.0" encoding="UTF-8"?>
<package version="3.0" xmlns="http://www.idpf.org/2007/opf" xml:lang="ar">
  <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
    <dc:title>Cascade and xml:lang</dc:title>
  </metadata>
  <manifest>
    <item id="base_css" href="css/base.css" media-type="text/css"/>
    <item id="main_css" href="css/main.css" media-type="text/css"/>
    <item id="ch1" href="text/ch1.xhtml" media-type="application/xhtml+xml"/>
  </manifest>
  <spine>
    <itemref idref="ch1"/>
  </spine>
</package>"#;

    let base_css = b"p { color: #111111; }";
    let main_css = br#"
@import "base.css";
p { color: #224466; }
p.local-style { color: #335577; }
p.inline-win { color: #446688; }
"#;
    let ch1 = r#"<html xmlns="http://www.w3.org/1999/xhtml" xml:lang="en">
<head>
  <link rel="stylesheet" href="../css/main.css"/>
  <style>p.local-style { color: #008844; }</style>
</head>
<body>
  <p id="from-main">From main.css overriding @import</p>
  <p id="from-style" class="local-style">From chapter style tag</p>
  <p id="from-inline" class="inline-win" style="color: #cc0000;">Inline wins</p>
  <p id="ar-para" xml:lang="ar">مرحبا</p>
</body>
</html>"#;

    let path = build_epub(
        "cascade_xmllang",
        &[
            ("META-INF/container.xml", CONTAINER_XML),
            ("OEBPS/content.opf", opf),
            ("OEBPS/css/base.css", base_css),
            ("OEBPS/css/main.css", main_css),
            ("OEBPS/text/ch1.xhtml", ch1.as_bytes()),
        ],
    );

    let mut book = EpubBook::open(&path).unwrap();
    let _ = std::fs::remove_file(&path);

    // OPF <package xml:lang="ar"> fallback sets manifest language & RTL direction
    assert_eq!(book.manifest.language, "ar");
    assert_eq!(book.manifest.writing_direction, WritingDirection::Rtl);

    let ch = book.load_chapter(0).unwrap();
    let para_color = |target_id: &str| -> u32 {
        ch.blocks
            .iter()
            .find_map(|b| match b {
                Block::Paragraph { id, inlines, .. } if id == target_id => inlines.iter().find_map(|i| match i {
                    Inline::Text { style, .. } => Some(style.color_argb),
                    _ => None,
                }),
                _ => None,
            })
            .unwrap_or_else(|| panic!("missing paragraph {target_id}"))
    };

    assert_eq!(para_color("from-main"), 0xFF22_4466);
    assert_eq!(para_color("from-style"), 0xFF00_8844);
    assert_eq!(para_color("from-inline"), 0xFFCC_0000);

    // Per-paragraph xml:lang="ar" sets RTL direction without explicit dir="rtl"
    let ar_dir = ch
        .blocks
        .iter()
        .find_map(|b| match b {
            Block::Paragraph { id, style, .. } if id == "ar-para" => Some(style.direction),
            _ => None,
        })
        .expect("missing ar-para");
    assert_eq!(ar_dir, WritingDirection::Rtl);

    // Also verify OPF <package xml:lang="ja"> + page-progression-direction="rtl" -> VerticalRl
    let opf_ja = br#"<?xml version="1.0" encoding="UTF-8"?>
<package version="3.0" xmlns="http://www.idpf.org/2007/opf" xml:lang="ja">
  <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
    <dc:title>CJK xml:lang</dc:title>
  </metadata>
  <manifest><item id="ch1" href="ch1.xhtml" media-type="application/xhtml+xml"/></manifest>
  <spine page-progression-direction="rtl"><itemref idref="ch1"/></spine>
</package>"#;
    let p_ja = build_epub(
        "cjk_xmllang",
        &[
            ("META-INF/container.xml", CONTAINER_XML),
            ("OEBPS/content.opf", opf_ja),
            ("OEBPS/ch1.xhtml", "<html><body><p>縦書き</p></body></html>".as_bytes()),
        ],
    );
    let b_ja = EpubBook::open(&p_ja).unwrap();
    let _ = std::fs::remove_file(&p_ja);
    assert_eq!(b_ja.manifest.language, "ja");
    assert_eq!(b_ja.manifest.writing_direction, WritingDirection::VerticalRl);
}
