#[cfg(any(feature = "epub", feature = "mobi"))]
pub mod css;
#[cfg(feature = "epub")]
pub mod epub;
#[cfg(any(feature = "epub", feature = "mobi"))]
pub mod html;
#[cfg(feature = "markdown")]
pub mod markdown;
#[cfg(feature = "mobi")]
pub mod mobi;
#[cfg(feature = "epub")]
pub mod smil;
#[cfg(feature = "txt")]
pub mod txt;

use std::path::Path;

use crate::{
    Block, BookFormatKind, BookManifest, ChapterIr, ChapterLayoutExt, EmbeddedFontFace,
    RendererCapabilities, SmilSyncPoint, TocNode,
};

/// Maximum number of outline entries produced by [`build_semantic_outline_from_chapters`].
pub const MAX_OUTLINE_NODES: usize = 5_000;
/// Maximum number of chapters scanned during eager semantic outline fallback on open.
#[cfg(any(feature = "epub", feature = "mobi"))]
pub(crate) const MAX_OUTLINE_SCAN_CHAPTERS: usize = 256;
/// Maximum total raw HTML bytes scanned during eager semantic outline fallback on open.
#[cfg(any(feature = "epub", feature = "mobi"))]
pub(crate) const MAX_OUTLINE_SCAN_BYTES: usize = 16 * 1024 * 1024;

/// Builds a normalized hierarchical `TocNode` outline (0-based levels `0..=2`) from
/// explicit `h1`–`h3` heading blocks across `chapters`, falling back to each chapter's
/// non-empty title when a chapter contains no `h1`–`h3` headings.
pub fn build_semantic_outline_from_chapters(chapters: &[ChapterIr]) -> Vec<TocNode> {
    let mut out = Vec::new();
    let mut level_stack: Vec<u8> = Vec::with_capacity(3);

    for ch in chapters {
        if out.len() >= MAX_OUTLINE_NODES {
            break;
        }
        let mut emitted_heading = false;
        for block in &ch.blocks {
            if out.len() >= MAX_OUTLINE_NODES {
                break;
            }
            if let Block::Heading {
                level, id, inlines, ..
            } = block
            {
                if !(1..=3).contains(level) {
                    continue;
                }
                let mut raw_title = String::new();
                for inl in inlines {
                    inl.plain_text_into(&mut raw_title);
                }
                let title = normalize_outline_title(&raw_title);
                if title.is_empty() {
                    continue;
                }
                while level_stack.last().copied().is_some_and(|top| top >= *level) {
                    level_stack.pop();
                }
                let normalized_level = level_stack.len().min(2) as u8;
                level_stack.push(*level);
                out.push(TocNode {
                    title,
                    href: ch.href.clone(),
                    chapter_index: ch.chapter_index as i32,
                    anchor_id: id.clone(),
                    level: normalized_level,
                });
                emitted_heading = true;
            }
        }
        if !emitted_heading && out.len() < MAX_OUTLINE_NODES {
            let title = normalize_outline_title(&ch.title);
            if !title.is_empty() {
                while level_stack.last().copied().is_some_and(|top| top >= 1) {
                    level_stack.pop();
                }
                let normalized_level = level_stack.len().min(2) as u8;
                level_stack.push(1);
                out.push(TocNode {
                    title,
                    href: ch.href.clone(),
                    chapter_index: ch.chapter_index as i32,
                    anchor_id: String::new(),
                    level: normalized_level,
                });
            }
        }
    }

    out
}

/// Returns true if an existing TOC should be replaced by `semantic` while preserving
/// publisher TOCs that are already meaningful and hierarchical.
pub fn should_replace_toc_with_semantic(
    toc: &[TocNode],
    chapter_count: usize,
    semantic: &[TocNode],
) -> bool {
    if semantic.is_empty() {
        return false;
    }
    if toc.is_empty() {
        return true;
    }
    let semantic_has_hierarchy = semantic.iter().any(|n| n.level > 0);
    if toc.len() <= 1 && chapter_count > 1 {
        return semantic.len() > toc.len() || semantic_has_hierarchy;
    }
    // Flat multi-entry TOC in a multi-section book: only upgrade if explicit headings add hierarchy.
    chapter_count > 1 && toc.iter().all(|n| n.level == 0) && semantic_has_hierarchy
}

pub(crate) fn toc_needs_semantic_scan(toc: &[TocNode], chapter_count: usize) -> bool {
    toc.is_empty()
        || (toc.len() <= 1 && chapter_count > 1)
        || (chapter_count > 1 && toc.iter().all(|n| n.level == 0))
}

fn normalize_outline_title(raw: &str) -> String {
    raw.split_whitespace().collect::<Vec<_>>().join(" ")
}

/// Fast zero-allocation check for `<h1` / `<h2` / `<h3` start tags in raw HTML/XHTML.
#[cfg(any(feature = "epub", feature = "mobi"))]
pub(crate) fn html_has_heading_tag(html: &str) -> bool {
    let bytes = html.as_bytes();
    let mut i = 0usize;
    while i + 3 < bytes.len() {
        if bytes[i] == b'<'
            && (bytes[i + 1] == b'h' || bytes[i + 1] == b'H')
            && matches!(bytes[i + 2], b'1' | b'2' | b'3')
        {
            let next = bytes[i + 3];
            if next == b'>' || next == b'/' || next.is_ascii_whitespace() {
                return true;
            }
        }
        i += 1;
    }
    false
}

#[cfg(feature = "epub")]
use self::epub::EpubBook;
#[cfg(feature = "markdown")]
use self::markdown::parse_markdown_with_caps;
#[cfg(feature = "mobi")]
use self::mobi::MobiBook;
#[cfg(feature = "txt")]
use self::txt::{parse_txt, ParsedTextBook};

/// Unified handle to an opened e-book across all enabled format frontends.
pub enum OpenedBook {
    #[cfg(feature = "epub")]
    Epub(EpubBook),
    #[cfg(feature = "mobi")]
    Mobi(MobiBook),
    #[cfg(feature = "txt")]
    Text(ParsedTextBook),
}

impl OpenedBook {
    /// Opens a book using the default [`RendererCapabilities`].
    pub fn open(path: &Path, format_hint: Option<BookFormatKind>) -> Result<Self, String> {
        Self::open_with_caps(path, format_hint, RendererCapabilities::default())
    }

    /// Opens a book and negotiates emitted IR blocks against `caps`.
    pub fn open_with_caps(
        path: &Path,
        format_hint: Option<BookFormatKind>,
        caps: RendererCapabilities,
    ) -> Result<Self, String> {
        let format = format_hint.unwrap_or_else(|| detect_format_from_path(path));
        match format {
            BookFormatKind::Epub => {
                #[cfg(feature = "epub")]
                {
                    Ok(Self::Epub(EpubBook::open_with_caps(path, caps)?))
                }
                #[cfg(not(feature = "epub"))]
                {
                    let _ = (path, caps);
                    Err("EPUB support is disabled (enable the `epub` Cargo feature)".to_string())
                }
            }
            BookFormatKind::Azw3 | BookFormatKind::Mobi => {
                #[cfg(feature = "mobi")]
                {
                    Ok(Self::Mobi(MobiBook::open_with_caps(path, format, caps)?))
                }
                #[cfg(not(feature = "mobi"))]
                {
                    let _ = (path, caps);
                    Err("MOBI/AZW3 support is disabled (enable the `mobi` Cargo feature)".to_string())
                }
            }
            BookFormatKind::Markdown => {
                #[cfg(feature = "markdown")]
                {
                    Ok(Self::Text(parse_markdown_with_caps(path, caps)?))
                }
                #[cfg(not(feature = "markdown"))]
                {
                    let _ = (path, caps);
                    Err("Markdown support is disabled (enable the `markdown` Cargo feature)".to_string())
                }
            }
            BookFormatKind::Txt => {
                #[cfg(feature = "txt")]
                {
                    Ok(Self::Text(parse_txt(path)?))
                }
                #[cfg(not(feature = "txt"))]
                {
                    let _ = path;
                    Err("TXT support is disabled (enable the `txt` Cargo feature)".to_string())
                }
            }
            BookFormatKind::Unknown => {
                if let Ok(header) = std::fs::read(path) {
                    #[cfg(feature = "epub")]
                    if header.starts_with(b"PK\x03\x04") {
                        return Ok(Self::Epub(EpubBook::open_with_caps(path, caps)?));
                    }
                    #[cfg(feature = "mobi")]
                    if header.len() >= 68 && &header[60..68] == b"BOOKMOBI" {
                        return Ok(Self::Mobi(MobiBook::open_with_caps(
                            path,
                            BookFormatKind::Mobi,
                            caps,
                        )?));
                    }
                }
                #[cfg(feature = "txt")]
                {
                    Ok(Self::Text(parse_txt(path)?))
                }
                #[cfg(not(feature = "txt"))]
                {
                    let _ = (path, caps);
                    Err("Unable to detect format and `txt` fallback feature is disabled".to_string())
                }
            }
        }
    }

    pub fn manifest(&self) -> &BookManifest {
        match self {
            #[cfg(feature = "epub")]
            Self::Epub(b) => &b.manifest,
            #[cfg(feature = "mobi")]
            Self::Mobi(b) => &b.manifest,
            #[cfg(feature = "txt")]
            Self::Text(b) => &b.manifest,
        }
    }

    pub fn load_chapter(&mut self, chapter_index: u32) -> Result<ChapterIr, String> {
        match self {
            #[cfg(feature = "epub")]
            Self::Epub(b) => b.load_chapter(chapter_index),
            #[cfg(feature = "mobi")]
            Self::Mobi(b) => b.load_chapter(chapter_index),
            #[cfg(feature = "txt")]
            Self::Text(b) => b
                .chapters
                .get(chapter_index as usize)
                .cloned()
                .ok_or_else(|| format!("Chapter {chapter_index} out of bounds")),
        }
    }

    /// Fast path for EPUB search indexing: returns raw `(html, fallback_title)`
    /// without resolving CSS stylesheets or building a full `ChapterIr`.
    #[cfg(feature = "epub")]
    pub fn read_epub_chapter_html(&mut self, chapter_index: u32) -> Option<(String, String)> {
        match self {
            Self::Epub(b) => b.read_chapter_html(chapter_index).ok(),
            _ => None,
        }
    }

    /// Borrows an already-parsed `ChapterIr` without deep-cloning (fast path for
    /// MOBI/AZW3/Markdown/TXT search indexing).
    pub fn chapter_ir_ref(&self, chapter_index: u32) -> Option<&ChapterIr> {
        match self {
            #[cfg(feature = "epub")]
            Self::Epub(_) => None,
            #[cfg(feature = "mobi")]
            Self::Mobi(b) => b.chapter_ref(chapter_index),
            #[cfg(feature = "txt")]
            Self::Text(b) => b.chapters.get(chapter_index as usize),
        }
    }

    /// Loads a resource and passes its borrowed bytes to `f`, avoiding an extra
    /// `Vec<u8>` clone for in-memory backends such as MOBI/AZW3 images.
    pub fn load_resource_with<R>(
        &mut self,
        resource_path: &str,
        f: impl FnOnce(&[u8]) -> R,
    ) -> Result<R, String> {
        match self {
            #[cfg(feature = "mobi")]
            Self::Mobi(b) => b
                .load_resource_ref(resource_path)
                .map(f)
                .ok_or_else(|| format!("MOBI image not found: {resource_path}")),
            _ => self.load_resource(resource_path).map(|data| f(&data)),
        }
    }

    /// Load a chapter together with its optional separately framed layout extension.
    /// When `feature_mask == 0`, returns `(chapter, None)` with unchanged baseline output.
    pub fn load_chapter_with_layout(
        &mut self,
        chapter_index: u32,
        feature_mask: u32,
    ) -> Result<(ChapterIr, Option<ChapterLayoutExt>), String> {
        match self {
            #[cfg(feature = "epub")]
            Self::Epub(b) => b.load_chapter_with_layout(chapter_index, feature_mask),
            #[cfg(feature = "mobi")]
            Self::Mobi(b) => b.load_chapter_with_layout(chapter_index, feature_mask),
            #[cfg(feature = "txt")]
            Self::Text(b) => {
                let ch = b
                    .chapters
                    .get(chapter_index as usize)
                    .cloned()
                    .ok_or_else(|| format!("Chapter {chapter_index} out of bounds"))?;
                Ok((ch, None))
            }
        }
    }

    pub fn list_font_faces(&mut self) -> Vec<EmbeddedFontFace> {
        match self {
            #[cfg(feature = "epub")]
            Self::Epub(b) => b.list_font_faces(),
            #[cfg(feature = "mobi")]
            Self::Mobi(b) => b.list_font_faces(),
            #[cfg(feature = "txt")]
            Self::Text(_) => Vec::new(),
        }
    }

    /// Loads EPUB 3 Media Overlay (`.smil`) timing sync points in spine/manifest order.
    /// Returns an empty vector for non-EPUB books or books without Media Overlays.
    pub fn load_media_overlays(&mut self) -> Vec<SmilSyncPoint> {
        match self {
            #[cfg(feature = "epub")]
            Self::Epub(b) => b.load_media_overlays(),
            #[cfg(feature = "mobi")]
            Self::Mobi(_) => Vec::new(),
            #[cfg(feature = "txt")]
            Self::Text(_) => Vec::new(),
        }
    }

    pub fn load_resource(&mut self, resource_path: &str) -> Result<Vec<u8>, String> {
        match self {
            #[cfg(feature = "epub")]
            Self::Epub(b) => b.load_resource(resource_path),
            #[cfg(feature = "mobi")]
            Self::Mobi(b) => b.load_resource(resource_path),
            #[cfg(feature = "txt")]
            Self::Text(b) => {
                let Some(ref base_dir) = b.base_dir else {
                    return Err("Text/Markdown book has no base directory for local resources".to_string());
                };
                let rel = resource_path.trim();
                if rel.is_empty()
                    || rel.starts_with("http://")
                    || rel.starts_with("https://")
                    || rel.starts_with('/')
                {
                    return Err(format!("Unsupported local resource path: {resource_path}"));
                }
                let base_canon = base_dir
                    .canonicalize()
                    .map_err(|e| format!("Invalid base directory: {e}"))?;
                let candidate = base_dir
                    .join(rel)
                    .canonicalize()
                    .map_err(|e| format!("Local resource not found ({resource_path}): {e}"))?;
                if !candidate.starts_with(&base_canon) {
                    return Err(format!("Resource path escapes book directory: {resource_path}"));
                }
                std::fs::read(&candidate)
                    .map_err(|e| format!("Failed reading local resource {resource_path}: {e}"))
            }
        }
    }
}

fn detect_format_from_path(path: &Path) -> BookFormatKind {
    let ext = path
        .extension()
        .and_then(|e| e.to_str())
        .unwrap_or("")
        .to_ascii_lowercase();
    match ext.as_str() {
        "epub" => BookFormatKind::Epub,
        "azw3" | "kf8" => BookFormatKind::Azw3,
        "mobi" | "prc" => BookFormatKind::Mobi,
        "md" | "markdown" => BookFormatKind::Markdown,
        "txt" | "text" => BookFormatKind::Txt,
        _ => BookFormatKind::Unknown,
    }
}

#[cfg(test)]
mod tests {
    #[cfg(any(feature = "epub", feature = "mobi", feature = "markdown"))]
    use crate::{Block, Inline, MathFormat, RendererCapabilities};
    #[cfg(any(feature = "epub", feature = "mobi"))]
    use crate::{FallbackReason, InlineStyle};

    #[cfg(any(feature = "epub", feature = "mobi"))]
    #[test]
    fn html_parses_rich_inlines_and_blocks() {
        let html = r##"
            <html><head><title>Ch 1</title><style>.emph { font-style: italic; font-weight: bold; }</style></head>
            <body>
                <h1 id="c1">Chapter One</h1>
                <p>Hello <b>world</b> and <span class="emph">both</span> &mdash; <a href="#n1">note</a>.</p>
                <blockquote>A wise quote.</blockquote>
                <ul><li>First item</li><li>Second item</li></ul>
                <img src="../images/pic.jpg" alt="Cover" />
            </body></html>
        "##;
        let ch = super::html::parse_html_to_chapter(html, 0, "OEBPS/Text/ch1.xhtml", "");
        assert_eq!(ch.fallback_reason, FallbackReason::None);
        assert_eq!(ch.title, "Ch 1");
        assert!(ch.blocks.len() >= 6);
        match &ch.blocks[1] {
            Block::Paragraph { inlines, .. } => {
                assert!(inlines.iter().any(|i| matches!(
                    i,
                    Inline::Text { text, style } if text == "world" && style.has_flag(InlineStyle::BOLD)
                )));
                assert!(inlines.iter().any(|i| matches!(
                    i,
                    Inline::Text { text, style } if text == "both" && style.has_flag(InlineStyle::BOLD) && style.has_flag(InlineStyle::ITALIC)
                )));
                assert!(inlines.iter().any(|i| matches!(
                    i,
                    Inline::InternalLink { chapter_index: 0, anchor_id, .. } if anchor_id == "n1"
                )));
            }
            other => panic!("Expected paragraph, got {other:?}"),
        }
        assert!(ch.blocks.iter().any(|b| matches!(
            b,
            Block::Image { resource_path, .. } if resource_path == "OEBPS/images/pic.jpg"
        )));
    }

    #[cfg(any(feature = "epub", feature = "mobi"))]
    #[test]
    fn html_detects_mathml_fallback_when_disabled_and_emits_math_when_enabled() {
        let html = r#"<html><body>
            <p>Inline <math><mi>x</mi><mo>+</mo><mn>1</mn></math> end.</p>
            <math display="block"><mfrac><mi>a</mi><mi>b</mi></mfrac></math>
        </body></html>"#;

        let ch_off = super::html::parse_html_to_chapter_with_caps(
            html,
            0,
            "ch.xhtml",
            "Math",
            RendererCapabilities {
                supports_svg: true,
                supports_math: false,
                max_table_columns: 5,
            },
        );
        assert_eq!(ch_off.fallback_reason, FallbackReason::MathMl);

        let ch_on = super::html::parse_html_to_chapter_with_caps(
            html,
            0,
            "ch.xhtml",
            "Math",
            RendererCapabilities {
                supports_svg: true,
                supports_math: true,
                max_table_columns: 5,
            },
        );
        assert_eq!(ch_on.fallback_reason, FallbackReason::None);
        assert!(ch_on.blocks.iter().any(|b| matches!(
            b,
            Block::Math { format: MathFormat::MathMl, display: true, source, .. }
            if source.contains("<mfrac>")
        )));
        assert!(ch_on.blocks.iter().any(|b| matches!(
            b,
            Block::Paragraph { inlines, .. }
            if inlines.iter().any(|i| matches!(i, Inline::Math { format: MathFormat::MathMl, .. }))
        )));
    }

    #[cfg(any(feature = "epub", feature = "mobi"))]
    #[test]
    fn html_emits_svg_block_when_enabled() {
        let html = r#"<html><body>
            <svg width="200" height="100" viewBox="0 0 200 100"><circle cx="50" cy="50" r="40" /></svg>
        </body></html>"#;
        let ch = super::html::parse_html_to_chapter_with_caps(
            html,
            0,
            "ch.xhtml",
            "Diag",
            RendererCapabilities {
                supports_svg: true,
                supports_math: false,
                max_table_columns: 5,
            },
        );
        assert_eq!(ch.fallback_reason, FallbackReason::None);
        assert!(ch.blocks.iter().any(|b| matches!(
            b,
            Block::Svg { width_px: 200, height_px: 100, svg_xml, .. }
            if svg_xml.contains("<circle")
        )));
    }

    #[cfg(feature = "markdown")]
    #[test]
    fn markdown_parses_headings_code_inlines_and_math() {
        let md = "# My Book\n\nHello **bold**, `code`, and $E=mc^2$.\n\n$$\n\\frac{a}{b}\n$$\n\n```rust\nfn main() {}\n```\n";
        let parsed = super::markdown::parse_markdown_str_with_caps(
            md,
            "fallback",
            RendererCapabilities {
                supports_svg: true,
                supports_math: true,
                max_table_columns: 5,
            },
        );
        assert_eq!(parsed.manifest.title, "My Book");
        assert_eq!(parsed.manifest.toc.len(), 1);
        assert!(parsed.chapters[0].blocks.iter().any(|b| matches!(
            b,
            Block::Math { format: MathFormat::Latex, display: true, source, .. }
            if source == "\\frac{a}{b}"
        )));
        assert!(parsed.chapters[0].blocks.iter().any(|b| matches!(
            b,
            Block::Paragraph { inlines, .. }
            if inlines.iter().any(|i| matches!(i, Inline::Math { format: MathFormat::Latex, source } if source == "E=mc^2"))
        )));
    }

    #[cfg(feature = "mobi")]
    #[test]
    fn mobi_huff_cdic_decompresses_terminal_and_recursive_phrases() {
        let mut huff = Vec::new();
        huff.extend_from_slice(b"HUFF");
        huff.extend_from_slice(&24u32.to_be_bytes());
        huff.extend_from_slice(&0u32.to_be_bytes());
        huff.extend_from_slice(&0u32.to_be_bytes());
        let offset1 = 24u32;
        let offset2 = offset1 + 256 * 4;
        huff.extend_from_slice(&offset1.to_be_bytes());
        huff.extend_from_slice(&offset2.to_be_bytes());
        let entry_val: u32 = (2u32 << 8) | 0x80 | 8;
        for _ in 0..256 {
            huff.extend_from_slice(&entry_val.to_le_bytes());
        }
        for _ in 0..64 {
            huff.extend_from_slice(&0u32.to_le_bytes());
        }

        let mut cdic = Vec::new();
        cdic.extend_from_slice(b"CDIC");
        cdic.extend_from_slice(&16u32.to_be_bytes());
        cdic.extend_from_slice(&3u32.to_be_bytes());
        cdic.extend_from_slice(&4u32.to_be_bytes());

        let p0: &[u8] = b"Hello";
        let p1: &[u8] = b" World";
        let p2: &[u8] = &[0x02, 0x01];
        let off0 = 6u16;
        let off1 = off0 + 2 + p0.len() as u16;
        let off2 = off1 + 2 + p1.len() as u16;
        cdic.extend_from_slice(&off0.to_be_bytes());
        cdic.extend_from_slice(&off1.to_be_bytes());
        cdic.extend_from_slice(&off2.to_be_bytes());

        cdic.extend_from_slice(&((0x8000 | p0.len() as u16)).to_be_bytes());
        cdic.extend_from_slice(p0);
        cdic.extend_from_slice(&((0x8000 | p1.len() as u16)).to_be_bytes());
        cdic.extend_from_slice(p1);
        cdic.extend_from_slice(&(p2.len() as u16).to_be_bytes());
        cdic.extend_from_slice(p2);

        let dec = super::mobi::HuffCdicDecoder::new(&huff, &[cdic.as_slice()]).expect("valid huff/cdic");
        let mut out = Vec::new();
        dec.decompress(&[0x00], &mut out);
        assert_eq!(out, b"Hello World");
    }

    #[cfg(feature = "txt")]
    #[test]
    fn txt_detects_chinese_chapters() {
        let raw = "序章\n这是序章的内容。\n\n第一章 开始\n第一段文字。\n第二段文字。";
        let parsed = super::txt::parse_txt_str(raw, "小说");
        assert_eq!(parsed.chapters.len(), 2);
        assert_eq!(parsed.manifest.toc[0].title, "序章");
        assert_eq!(parsed.manifest.toc[1].title, "第一章 开始");
    }
}
