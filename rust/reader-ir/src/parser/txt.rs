use std::path::{Path, PathBuf};

use encoding_rs::{BIG5, GB18030, SHIFT_JIS, UTF_16BE, UTF_16LE, WINDOWS_1252};
use crate::{
    Block, BlockStyle, BookFormatKind, BookManifest, ChapterIr, ChapterRef, FallbackReason,
    Inline, TocNode, WritingDirection,
};
pub use super::build_semantic_outline_from_chapters;
use super::should_replace_toc_with_semantic;

pub struct ParsedTextBook {
    pub manifest: BookManifest,
    pub chapters: Vec<ChapterIr>,
    /// Optional base directory for resolving local relative assets (e.g. Markdown images).
    pub base_dir: Option<PathBuf>,
}

/// Detect text encoding (UTF-8, UTF-16, GB18030, Shift-JIS, Big5, Windows-1252) and decode to UTF-8.
pub fn decode_bytes_to_utf8(bytes: &[u8]) -> String {
    if bytes.starts_with(&[0xEF, 0xBB, 0xBF]) {
        return String::from_utf8_lossy(&bytes[3..]).into_owned();
    }
    if bytes.starts_with(&[0xFF, 0xFE]) {
        let (cow, _, _) = UTF_16LE.decode(&bytes[2..]);
        return cow.into_owned();
    }
    if bytes.starts_with(&[0xFE, 0xFF]) {
        let (cow, _, _) = UTF_16BE.decode(&bytes[2..]);
        return cow.into_owned();
    }
    if let Ok(s) = std::str::from_utf8(bytes) {
        return s.to_string();
    }
    // Try GB18030 (very common for Chinese TXT files), then Shift-JIS, Big5, Windows-1252
    let sample = &bytes[..bytes.len().min(65536)];
    let (gb_text, _, gb_err) = GB18030.decode(sample);
    if !gb_err && looks_cjk_heavy(&gb_text) {
        return GB18030.decode(bytes).0.into_owned();
    }
    let (sjis_text, _, sjis_err) = SHIFT_JIS.decode(sample);
    if !sjis_err && looks_cjk_heavy(&sjis_text) {
        return SHIFT_JIS.decode(bytes).0.into_owned();
    }
    let (big5_text, _, big5_err) = BIG5.decode(sample);
    if !big5_err && looks_cjk_heavy(&big5_text) {
        return BIG5.decode(bytes).0.into_owned();
    }
    if !gb_err {
        return GB18030.decode(bytes).0.into_owned();
    }
    WINDOWS_1252.decode(bytes).0.into_owned()
}

fn looks_cjk_heavy(s: &str) -> bool {
    let mut cjk = 0usize;
    let mut total = 0usize;
    for ch in s.chars().take(2000) {
        if !ch.is_whitespace() {
            total += 1;
            let c = ch as u32;
            if (0x4E00..=0x9FFF).contains(&c) || (0x3040..=0x30FF).contains(&c) {
                cjk += 1;
            }
        }
    }
    total > 0 && cjk * 5 >= total
}

fn is_chapter_heading(line: &str) -> bool {
    let t = line.trim();
    let char_count = t.chars().count();
    if char_count == 0 || char_count > 80 {
        return false;
    }
    if t.starts_with(['“', '”', '"', '「', '『', '‘', '\'', '《'])
        || t.ends_with(['。', '；', '，', ',', ';'])
    {
        return false;
    }
    // Strip optional leading 正文 or bracket decoration for Chinese chapter checks
    let core = t
        .strip_prefix("正文")
        .map(str::trim_start)
        .unwrap_or(t)
        .trim_start_matches(['【', '[', '（', '(']);
    // Chinese chapter headings: 第一章, 第12节, 卷一, etc.
    if let Some(rest) = core.strip_prefix('第') {
        let mut has_num = false;
        for ch in rest.trim_start().chars() {
            if ch.is_ascii_digit()
                || "一二三四五六七八九十百千万零〇两壹贰叁肆伍陆柒捌玖拾佰仟".contains(ch)
            {
                has_num = true;
            } else {
                return has_num && "章节回卷部篇集幕话".contains(ch);
            }
        }
    }
    // Companion Chinese structural/extra headings: 序章, 楔子, 尾声, 后记, 番外三, 外传, etc.
    for prefix in [
        "序章",
        "序言",
        "前言",
        "自序",
        "引子",
        "楔子",
        "终章",
        "尾声",
        "大结局",
        "后记",
        "后话",
        "完本感言",
        "上架感言",
        "番外",
        "外传",
        "特别篇",
        "间章",
    ] {
        if let Some(rest) = core.strip_prefix(prefix) {
            let rest = rest.trim_end_matches(['】', ']', '）', ')']).trim();
            if rest.is_empty()
                || rest.starts_with(|c: char| {
                    c.is_ascii_digit()
                        || "〇零一二两三四五六七八九十百千万:：、.-—·篇集回章节之".contains(c)
                })
            {
                return true;
            }
        }
    }
    if t == "序" {
        return true;
    }
    // Numbered chapter with title: e.g. 468.后记, 123、标题, 1. The Beginning (skip decimals like 333.5)
    let digit_len = t.bytes().take_while(|b| b.is_ascii_digit()).count();
    if (1..=5).contains(&digit_len) {
        let after_digits = &t[digit_len..];
        let mut chars = after_digits.chars();
        if let Some(sep) = chars.next() {
            if matches!(sep, '.' | '．' | '、' | ':' | '：' | '-' | '—' | '·') {
                let title_rest = chars.as_str().trim_start();
                if !title_rest.is_empty()
                    && !title_rest.starts_with(|c: char| c.is_ascii_digit())
                    && !t.ends_with(['！', '？', '!', '?'])
                {
                    return true;
                }
            }
        }
    }
    let lower = t.to_ascii_lowercase();
    for prefix in [
        "chapter ",
        "part ",
        "book ",
        "volume ",
        "vol.",
        "section ",
        "prologue",
        "epilogue",
        "interlude",
        "afterword",
        "appendix",
    ] {
        if lower.starts_with(prefix) {
            return true;
        }
    }
    false
}

pub fn parse_txt(path: &Path) -> Result<ParsedTextBook, String> {
    let bytes = std::fs::read(path).map_err(|e| format!("Failed to read TXT: {e}"))?;
    let fallback_title = path
        .file_stem()
        .and_then(|s| s.to_str())
        .unwrap_or("Untitled")
        .to_string();
    let mut book = parse_txt_str(&decode_bytes_to_utf8(&bytes), &fallback_title);
    book.base_dir = path.parent().map(Path::to_path_buf);
    Ok(book)
}

pub fn parse_txt_str(raw: &str, fallback_title: &str) -> ParsedTextBook {
    let mut chapters: Vec<ChapterIr> = Vec::new();
    let mut cur_title = fallback_title.to_string();
    let mut cur_blocks: Vec<Block> = Vec::new();

    for raw_line in raw.replace("\r\n", "\n").replace('\r', "\n").lines() {
        let trimmed = raw_line.trim();
        if trimmed.is_empty() {
            continue;
        }
        if is_chapter_heading(trimmed) {
            if !cur_blocks.is_empty() {
                let idx = chapters.len() as u32;
                chapters.push(ChapterIr {
                    chapter_index: idx,
                    href: format!("txt:ch{idx}"),
                    title: cur_title.clone(),
                    fallback_reason: FallbackReason::None,
                    fallback_detail: String::new(),
                    blocks: std::mem::take(&mut cur_blocks),
                });
            }
            cur_title = trimmed.to_string();
            cur_blocks.push(Block::Heading {
                level: 2,
                id: String::new(),
                style: BlockStyle::default(),
                inlines: vec![Inline::plain(trimmed)],
            });
        } else {
            cur_blocks.push(Block::Paragraph {
                id: String::new(),
                style: BlockStyle::default(),
                inlines: vec![Inline::plain(trimmed)],
            });
        }
    }

    if !cur_blocks.is_empty() || chapters.is_empty() {
        let idx = chapters.len() as u32;
        chapters.push(ChapterIr {
            chapter_index: idx,
            href: format!("txt:ch{idx}"),
            title: cur_title,
            fallback_reason: FallbackReason::None,
            fallback_detail: String::new(),
            blocks: cur_blocks,
        });
    }

    let chapter_refs: Vec<ChapterRef> = chapters
        .iter()
        .map(|ch| ChapterRef {
            index: ch.chapter_index,
            href: ch.href.clone(),
            title: ch.title.clone(),
            estimated_chars: estimate_chapter_chars(&ch.blocks),
        })
        .collect();

    let mut toc: Vec<TocNode> = chapters
        .iter()
        .map(|ch| TocNode {
            title: ch.title.clone(),
            href: ch.href.clone(),
            chapter_index: ch.chapter_index as i32,
            anchor_id: String::new(),
            level: 0,
        })
        .collect();

    let semantic = build_semantic_outline_from_chapters(&chapters);
    if should_replace_toc_with_semantic(&toc, chapters.len(), &semantic) {
        toc = semantic;
    }

    let manifest = BookManifest {
        format: BookFormatKind::Txt,
        title: fallback_title.to_string(),
        author: String::new(),
        language: String::new(),
        cover_resource: String::new(),
        fallback_reason: FallbackReason::None,
        fallback_detail: String::new(),
        chapters: chapter_refs,
        toc,
        writing_direction: WritingDirection::Inherit,
    };

    ParsedTextBook {
        manifest,
        chapters,
        base_dir: None,
    }
}

pub fn estimate_chapter_chars(blocks: &[Block]) -> u32 {
    let mut total = 0u32;
    for b in blocks {
        match b {
            Block::Heading { inlines, .. }
            | Block::Paragraph { inlines, .. }
            | Block::BlockQuote { inlines, .. }
            | Block::ListItem { inlines, .. }
            | Block::Footnote { inlines, .. } => {
                for i in inlines {
                    match i {
                        Inline::Text { text, .. }
                        | Inline::Link { text, .. }
                        | Inline::InternalLink { text, .. } => {
                            total = total.saturating_add(text.chars().count() as u32);
                        }
                        Inline::Ruby { base, .. } => {
                            total = total.saturating_add(base.chars().count() as u32);
                        }
                        _ => {}
                    }
                }
            }
            Block::Table { rows, .. } => {
                for row in rows {
                    for cell in &row.cells {
                        total = total.saturating_add(cell.plain_text().chars().count() as u32);
                    }
                }
            }
            Block::CodeBlock { code, .. } => {
                total = total.saturating_add(code.chars().count() as u32);
            }
            _ => {}
        }
    }
    total
}
