pub mod epub;
pub mod html;
pub mod markdown;
pub mod mobi;
pub mod txt;

use std::path::Path;

use reader_ir::{BookFormatKind, BookManifest, ChapterIr};

use crate::epub::EpubBook;
use crate::markdown::parse_markdown;
use crate::mobi::MobiBook;
use crate::txt::{parse_txt, ParsedTextBook};

pub enum OpenedBook {
    Epub(EpubBook),
    Mobi(MobiBook),
    Text(ParsedTextBook),
}

impl OpenedBook {
    pub fn open(path: &Path, format_hint: Option<BookFormatKind>) -> Result<Self, String> {
        let format = format_hint.unwrap_or_else(|| detect_format_from_path(path));
        match format {
            BookFormatKind::Epub => Ok(Self::Epub(EpubBook::open(path)?)),
            BookFormatKind::Azw3 | BookFormatKind::Mobi => {
                Ok(Self::Mobi(MobiBook::open(path, format)?))
            }
            BookFormatKind::Markdown => Ok(Self::Text(parse_markdown(path)?)),
            BookFormatKind::Txt => Ok(Self::Text(parse_txt(path)?)),
            BookFormatKind::Unknown => {
                // Fallback sniff: ZIP magic -> EPUB, else TXT
                if let Ok(header) = std::fs::read(path) {
                    if header.starts_with(b"PK\x03\x04") {
                        return Ok(Self::Epub(EpubBook::open(path)?));
                    }
                    if header.len() >= 68 && &header[60..68] == b"BOOKMOBI" {
                        return Ok(Self::Mobi(MobiBook::open(path, BookFormatKind::Mobi)?));
                    }
                }
                Ok(Self::Text(parse_txt(path)?))
            }
        }
    }

    pub fn manifest(&self) -> &BookManifest {
        match self {
            Self::Epub(b) => &b.manifest,
            Self::Mobi(b) => &b.manifest,
            Self::Text(b) => &b.manifest,
        }
    }

    pub fn load_chapter(&mut self, chapter_index: u32) -> Result<ChapterIr, String> {
        match self {
            Self::Epub(b) => b.load_chapter(chapter_index),
            Self::Mobi(b) => b.load_chapter(chapter_index),
            Self::Text(b) => b
                .chapters
                .get(chapter_index as usize)
                .cloned()
                .ok_or_else(|| format!("Chapter {chapter_index} out of bounds")),
        }
    }

    pub fn load_resource(&mut self, resource_path: &str) -> Result<Vec<u8>, String> {
        match self {
            Self::Epub(b) => b.load_resource(resource_path),
            Self::Mobi(b) => b.load_resource(resource_path),
            Self::Text(_) => Err("Text/Markdown books have no embedded binary resources".to_string()),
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
    use super::*;
    use reader_ir::{Block, FallbackReason, Inline, InlineStyle};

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
        let ch = html::parse_html_to_chapter(html, 0, "OEBPS/Text/ch1.xhtml", "");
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
                assert!(inlines.iter().any(|i| matches!(i, Inline::Link { href, .. } if href == "#n1")));
            }
            other => panic!("Expected paragraph, got {other:?}"),
        }
        assert!(ch.blocks.iter().any(|b| matches!(
            b,
            Block::Image { resource_path, .. } if resource_path == "OEBPS/images/pic.jpg"
        )));
    }

    #[test]
    fn html_detects_mathml_fallback() {
        let html = "<html><body><p>Formula: <math><mi>x</mi></math></p></body></html>";
        let ch = html::parse_html_to_chapter(html, 0, "ch.xhtml", "Math");
        assert_eq!(ch.fallback_reason, FallbackReason::MathMl);
    }

    #[test]
    fn markdown_parses_headings_code_and_inlines() {
        let md = "# My Book\n\nHello **bold** and `code`.\n\n```rust\nfn main() {}\n```\n";
        let parsed = markdown::parse_markdown_str(md, "fallback");
        assert_eq!(parsed.manifest.title, "My Book");
        assert_eq!(parsed.manifest.toc.len(), 1);
        assert_eq!(parsed.chapters[0].blocks.len(), 3);
    }

    #[test]
    fn txt_detects_chinese_chapters() {
        let raw = "序章\n这是序章的内容。\n\n第一章 开始\n第一段文字。\n第二段文字。";
        let parsed = txt::parse_txt_str(raw, "小说");
        assert_eq!(parsed.chapters.len(), 2);
        assert_eq!(parsed.manifest.toc[0].title, "序章");
        assert_eq!(parsed.manifest.toc[1].title, "第一章 开始");
    }
}
