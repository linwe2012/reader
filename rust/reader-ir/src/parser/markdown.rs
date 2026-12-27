use std::path::Path;

use crate::{
    Block, BlockStyle, BookFormatKind, BookManifest, ChapterIr, ChapterRef, FallbackReason,
    Inline, InlineStyle, MathFormat, RendererCapabilities, TocNode,
};

use super::txt::{decode_bytes_to_utf8, estimate_chapter_chars, ParsedTextBook};

pub fn parse_markdown(path: &Path) -> Result<ParsedTextBook, String> {
    parse_markdown_with_caps(path, RendererCapabilities::default())
}

pub fn parse_markdown_with_caps(
    path: &Path,
    caps: RendererCapabilities,
) -> Result<ParsedTextBook, String> {
    let bytes = std::fs::read(path).map_err(|e| format!("Failed to read Markdown: {e}"))?;
    let fallback_title = path
        .file_stem()
        .and_then(|s| s.to_str())
        .unwrap_or("Untitled")
        .to_string();
    Ok(parse_markdown_str_with_caps(
        &decode_bytes_to_utf8(&bytes),
        &fallback_title,
        caps,
    ))
}

pub fn parse_markdown_str(raw: &str, fallback_title: &str) -> ParsedTextBook {
    parse_markdown_str_with_caps(raw, fallback_title, RendererCapabilities::default())
}

pub fn parse_markdown_str_with_caps(
    raw: &str,
    fallback_title: &str,
    caps: RendererCapabilities,
) -> ParsedTextBook {
    let normalized = raw.replace("\r\n", "\n").replace('\r', "\n");
    let lines: Vec<&str> = normalized.lines().collect();

    let mut blocks: Vec<Block> = Vec::new();
    let mut toc: Vec<TocNode> = Vec::new();
    let mut title = fallback_title.to_string();
    let mut found_h1 = false;
    let mut para_buf: Vec<String> = Vec::new();
    let mut i = 0usize;

    let flush_para = |para_buf: &mut Vec<String>, blocks: &mut Vec<Block>| {
        if para_buf.is_empty() {
            return;
        }
        let joined = para_buf.join(" ");
        para_buf.clear();
        let trimmed = joined.trim();
        if !trimmed.is_empty() {
            blocks.push(Block::Paragraph {
                id: String::new(),
                style: BlockStyle::default(),
                inlines: parse_inline_md(trimmed, caps.supports_math),
            });
        }
    };

    while i < lines.len() {
        let line = lines[i];
        let trimmed = line.trim();

        // Fenced code block
        if trimmed.starts_with("```") || trimmed.starts_with("~~~") {
            flush_para(&mut para_buf, &mut blocks);
            let fence = if trimmed.starts_with("```") { "```" } else { "~~~" };
            let lang = trimmed[3..].trim().to_string();
            let mut code_lines = Vec::new();
            i += 1;
            while i < lines.len() && !lines[i].trim_start().starts_with(fence) {
                code_lines.push(lines[i]);
                i += 1;
            }
            blocks.push(Block::CodeBlock {
                id: String::new(),
                language: lang,
                code: code_lines.join("\n"),
            });
            i += 1;
            continue;
        }

        // Display math block $$...$$
        if caps.supports_math && trimmed.starts_with("$$") {
            flush_para(&mut para_buf, &mut blocks);
            if trimmed.len() >= 4 && trimmed.ends_with("$$") {
                let expr = trimmed[2..trimmed.len() - 2].trim().to_string();
                if !expr.is_empty() {
                    blocks.push(Block::Math {
                        id: String::new(),
                        format: MathFormat::Latex,
                        display: true,
                        source: expr,
                    });
                }
                i += 1;
                continue;
            } else {
                let mut math_lines = Vec::new();
                let first_rest = trimmed[2..].trim();
                if !first_rest.is_empty() {
                    math_lines.push(first_rest.to_string());
                }
                i += 1;
                while i < lines.len() {
                    let cur = lines[i].trim();
                    if let Some(before_end) = cur.strip_suffix("$$") {
                        let before_end = before_end.trim();
                        if !before_end.is_empty() {
                            math_lines.push(before_end.to_string());
                        }
                        i += 1;
                        break;
                    }
                    math_lines.push(cur.to_string());
                    i += 1;
                }
                let expr = math_lines.join("\n").trim().to_string();
                if !expr.is_empty() {
                    blocks.push(Block::Math {
                        id: String::new(),
                        format: MathFormat::Latex,
                        display: true,
                        source: expr,
                    });
                }
                continue;
            }
        }

        if trimmed.is_empty() {
            flush_para(&mut para_buf, &mut blocks);
            i += 1;
            continue;
        }

        // Heading
        if let Some((level, text)) = parse_md_heading(trimmed) {
            flush_para(&mut para_buf, &mut blocks);
            if level == 1 && !found_h1 {
                title = text.to_string();
                found_h1 = true;
            }
            let anchor_id = format!("h-{}", blocks.len());
            toc.push(TocNode {
                title: text.to_string(),
                href: format!("md:ch0#{anchor_id}"),
                chapter_index: 0,
                anchor_id: anchor_id.clone(),
                level: level.saturating_sub(1),
            });
            blocks.push(Block::Heading {
                level,
                id: anchor_id,
                style: BlockStyle::default(),
                inlines: parse_inline_md(text, caps.supports_math),
            });
            i += 1;
            continue;
        }

        // Thematic break
        if is_thematic_break(trimmed) {
            flush_para(&mut para_buf, &mut blocks);
            blocks.push(Block::ThematicBreak);
            i += 1;
            continue;
        }

        // Blockquote
        if let Some(quoted) = trimmed.strip_prefix('>') {
            flush_para(&mut para_buf, &mut blocks);
            blocks.push(Block::BlockQuote {
                id: String::new(),
                style: BlockStyle::default(),
                inlines: parse_inline_md(quoted.trim(), caps.supports_math),
            });
            i += 1;
            continue;
        }

        // Standalone image ![alt](src)
        if let Some((alt, src)) = parse_standalone_image(trimmed) {
            flush_para(&mut para_buf, &mut blocks);
            blocks.push(Block::Image {
                id: String::new(),
                resource_path: src,
                alt,
                caption: String::new(),
                width_px: 0,
                height_px: 0,
            });
            i += 1;
            continue;
        }

        // List item
        if let Some((marker, body)) = parse_list_item(trimmed) {
            flush_para(&mut para_buf, &mut blocks);
            let indent = line.chars().take_while(|c| *c == ' ' || *c == '\t').count();
            blocks.push(Block::ListItem {
                id: String::new(),
                marker,
                depth: (indent / 2).min(6) as u8,
                style: BlockStyle::default(),
                inlines: parse_inline_md(body, caps.supports_math),
            });
            i += 1;
            continue;
        }

        para_buf.push(trimmed.to_string());
        i += 1;
    }
    flush_para(&mut para_buf, &mut blocks);

    let est_chars = estimate_chapter_chars(&blocks);
    let chapter = ChapterIr {
        chapter_index: 0,
        href: "md:ch0".to_string(),
        title: title.clone(),
        fallback_reason: FallbackReason::None,
        fallback_detail: String::new(),
        blocks,
    };

    let manifest = BookManifest {
        format: BookFormatKind::Markdown,
        title: title.clone(),
        author: String::new(),
        language: String::new(),
        cover_resource: String::new(),
        fallback_reason: FallbackReason::None,
        fallback_detail: String::new(),
        chapters: vec![ChapterRef {
            index: 0,
            href: "md:ch0".to_string(),
            title,
            estimated_chars: est_chars,
        }],
        toc,
    };

    ParsedTextBook {
        manifest,
        chapters: vec![chapter],
    }
}

fn parse_md_heading(line: &str) -> Option<(u8, &str)> {
    let hashes = line.bytes().take_while(|&b| b == b'#').count();
    if !(1..=6).contains(&hashes) {
        return None;
    }
    let rest = &line[hashes..];
    if !rest.starts_with(' ') && !rest.starts_with('\t') {
        return None;
    }
    let text = rest.trim().trim_end_matches('#').trim();
    if text.is_empty() {
        return None;
    }
    Some((hashes as u8, text))
}

fn is_thematic_break(trimmed: &str) -> bool {
    if trimmed.len() < 3 {
        return false;
    }
    let mut ch_kind = None;
    let mut count = 0;
    for c in trimmed.chars() {
        if c == ' ' || c == '\t' {
            continue;
        }
        if matches!(c, '-' | '*' | '_') {
            if let Some(prev) = ch_kind {
                if prev != c {
                    return false;
                }
            } else {
                ch_kind = Some(c);
            }
            count += 1;
        } else {
            return false;
        }
    }
    count >= 3
}

fn parse_standalone_image(trimmed: &str) -> Option<(String, String)> {
    let rest = trimmed.strip_prefix("![")?;
    let close_bracket = rest.find("](")?;
    let alt = rest[..close_bracket].to_string();
    let after = &rest[close_bracket + 2..];
    if !after.ends_with(')') {
        return None;
    }
    let src = after[..after.len() - 1].trim().to_string();
    if src.is_empty() {
        return None;
    }
    Some((alt, src))
}

fn parse_list_item(trimmed: &str) -> Option<(String, &str)> {
    for prefix in ["- ", "* ", "+ "] {
        if let Some(rest) = trimmed.strip_prefix(prefix) {
            return Some(("•".to_string(), rest.trim()));
        }
    }
    let dot_idx = trimmed.find(". ")?;
    if dot_idx > 0 && dot_idx <= 4 && trimmed[..dot_idx].chars().all(|c| c.is_ascii_digit()) {
        return Some((
            format!("{}.", &trimmed[..dot_idx]),
            trimmed[dot_idx + 2..].trim(),
        ));
    }
    None
}

fn parse_inline_md(input: &str, supports_math: bool) -> Vec<Inline> {
    let mut out = Vec::new();
    let mut buf = String::new();
    let bytes = input.as_bytes();
    let len = bytes.len();
    let mut i = 0;

    let flush_buf = |buf: &mut String, out: &mut Vec<Inline>| {
        if !buf.is_empty() {
            out.push(Inline::plain(std::mem::take(buf)));
        }
    };

    while i < len {
        // Inline math $...$ (avoid $$ and currency like "$5 ")
        if supports_math
            && bytes[i] == b'$'
            && !input[i..].starts_with("$$")
            && i + 1 < len
            && !bytes[i + 1].is_ascii_whitespace()
        {
            if let Some(end) = input[i + 1..].find('$') {
                if end > 0 && !bytes[i + end].is_ascii_whitespace() {
                    let expr = &input[i + 1..i + 1 + end];
                    flush_buf(&mut buf, &mut out);
                    out.push(Inline::Math {
                        format: MathFormat::Latex,
                        source: expr.to_string(),
                    });
                    i += 2 + end;
                    continue;
                }
            }
        }
        // Bold **...**
        if input[i..].starts_with("**") {
            if let Some(end) = input[i + 2..].find("**") {
                if end > 0 {
                    flush_buf(&mut buf, &mut out);
                    out.push(Inline::Text {
                        text: input[i + 2..i + 2 + end].to_string(),
                        style: InlineStyle::default().with_flag(InlineStyle::BOLD),
                    });
                    i += 4 + end;
                    continue;
                }
            }
        }
        // Strike ~~...~~
        if input[i..].starts_with("~~") {
            if let Some(end) = input[i + 2..].find("~~") {
                if end > 0 {
                    flush_buf(&mut buf, &mut out);
                    out.push(Inline::Text {
                        text: input[i + 2..i + 2 + end].to_string(),
                        style: InlineStyle::default().with_flag(InlineStyle::STRIKE),
                    });
                    i += 4 + end;
                    continue;
                }
            }
        }
        // Inline code `...`
        if bytes[i] == b'`' {
            if let Some(end) = input[i + 1..].find('`') {
                if end > 0 {
                    flush_buf(&mut buf, &mut out);
                    out.push(Inline::Text {
                        text: input[i + 1..i + 1 + end].to_string(),
                        style: InlineStyle::default().with_flag(InlineStyle::CODE),
                    });
                    i += 2 + end;
                    continue;
                }
            }
        }
        // Italic *...*
        if bytes[i] == b'*' && !input[i..].starts_with("**") {
            if let Some(end) = input[i + 1..].find('*') {
                if end > 0 {
                    flush_buf(&mut buf, &mut out);
                    out.push(Inline::Text {
                        text: input[i + 1..i + 1 + end].to_string(),
                        style: InlineStyle::default().with_flag(InlineStyle::ITALIC),
                    });
                    i += 2 + end;
                    continue;
                }
            }
        }
        // Link [label](url)
        if bytes[i] == b'[' {
            if let Some(mid) = input[i + 1..].find("](") {
                let after = i + 1 + mid + 2;
                if let Some(close) = input[after..].find(')') {
                    flush_buf(&mut buf, &mut out);
                    out.push(Inline::Link {
                        text: input[i + 1..i + 1 + mid].to_string(),
                        href: input[after..after + close].to_string(),
                        style: InlineStyle::default().with_flag(InlineStyle::UNDERLINE),
                    });
                    i = after + close + 1;
                    continue;
                }
            }
        }

        let ch = input[i..].chars().next().unwrap();
        buf.push(ch);
        i += ch.len_utf8();
    }
    flush_buf(&mut buf, &mut out);
    out
}
