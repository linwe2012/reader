use std::collections::HashMap;

use reader_ir::{
    Block, BlockStyle, ChapterIr, FallbackReason, Inline, InlineStyle, TextAlign,
};

#[derive(Debug, Clone, Default)]
struct CssRule {
    bold: bool,
    italic: bool,
    underline: bool,
    strike: bool,
    hidden: bool,
    align: Option<TextAlign>,
}

/// Resolve a relative href/src path against a base chapter path inside an archive.
pub fn resolve_relative_path(base_href: &str, rel: &str) -> String {
    let clean = rel.trim().split('#').next().unwrap_or("").split('?').next().unwrap_or("");
    if clean.is_empty() {
        return String::new();
    }
    if clean.starts_with("http://")
        || clean.starts_with("https://")
        || clean.starts_with("data:")
        || clean.starts_with("mobi-img:")
    {
        return clean.to_string();
    }
    let clean = clean.trim_start_matches('/');
    let base_dir = match base_href.rfind('/') {
        Some(idx) => &base_href[..idx],
        None => "",
    };
    let mut parts: Vec<&str> = if base_dir.is_empty() {
        Vec::new()
    } else {
        base_dir.split('/').filter(|p| !p.is_empty()).collect()
    };
    for seg in clean.split('/') {
        match seg {
            "" | "." => {}
            ".." => {
                parts.pop();
            }
            other => parts.push(other),
        }
    }
    parts.join("/")
}

/// Decode common HTML/XML named and numeric character entities.
pub fn decode_html_entities(input: &str) -> String {
    if !input.contains('&') {
        return input.to_string();
    }
    let mut out = String::with_capacity(input.len());
    let bytes = input.as_bytes();
    let mut i = 0;
    while i < bytes.len() {
        if bytes[i] == b'&' {
            if let Some(semi_rel) = input[i + 1..].find(';') {
                if semi_rel <= 12 {
                    let entity = &input[i + 1..i + 1 + semi_rel];
                    if let Some(decoded) = decode_single_entity(entity) {
                        out.push_str(&decoded);
                        i += semi_rel + 2;
                        continue;
                    }
                }
            }
        }
        let ch = input[i..].chars().next().unwrap();
        out.push(ch);
        i += ch.len_utf8();
    }
    out
}

fn decode_single_entity(entity: &str) -> Option<String> {
    if let Some(hex) = entity.strip_prefix("#x").or_else(|| entity.strip_prefix("#X")) {
        let code = u32::from_str_radix(hex, 16).ok()?;
        return char::from_u32(code).map(|c| c.to_string());
    }
    if let Some(dec) = entity.strip_prefix('#') {
        let code = dec.parse::<u32>().ok()?;
        return char::from_u32(code).map(|c| c.to_string());
    }
    let s = match entity {
        "amp" => "&",
        "lt" => "<",
        "gt" => ">",
        "quot" => "\"",
        "apos" => "'",
        "nbsp" => "\u{00A0}",
        "mdash" => "—",
        "ndash" => "–",
        "hellip" => "…",
        "lsquo" => "‘",
        "rsquo" => "’",
        "ldquo" => "“",
        "rdquo" => "”",
        "copy" => "©",
        "reg" => "®",
        "trade" => "™",
        "middot" => "·",
        "bull" => "•",
        "times" => "×",
        "divide" => "÷",
        "ensp" | "emsp" | "thinsp" => " ",
        _ => return None,
    };
    Some(s.to_string())
}

fn parse_css_declarations(decls: &str) -> CssRule {
    let mut rule = CssRule::default();
    for part in decls.split(';') {
        let Some((k, v)) = part.split_once(':') else {
            continue;
        };
        let key = k.trim().to_ascii_lowercase();
        let val = v.trim().to_ascii_lowercase();
        match key.as_str() {
            "font-weight" => {
                if val.contains("bold") || val.parse::<u16>().map(|n| n >= 600).unwrap_or(false) {
                    rule.bold = true;
                }
            }
            "font-style" => {
                if val.contains("italic") || val.contains("oblique") {
                    rule.italic = true;
                }
            }
            "text-decoration" => {
                if val.contains("underline") {
                    rule.underline = true;
                }
                if val.contains("line-through") {
                    rule.strike = true;
                }
            }
            "display" => {
                if val == "none" {
                    rule.hidden = true;
                }
            }
            "text-align" => {
                rule.align = match val.as_str() {
                    "center" => Some(TextAlign::Center),
                    "right" | "end" => Some(TextAlign::End),
                    "left" | "start" => Some(TextAlign::Start),
                    "justify" => Some(TextAlign::Justify),
                    _ => None,
                };
            }
            _ => {}
        }
    }
    rule
}

fn parse_style_sheet(css: &str, class_rules: &mut HashMap<String, CssRule>) {
    let mut rest = css;
    while let Some(open) = rest.find('{') {
        let selector_raw = rest[..open].trim();
        let after_open = &rest[open + 1..];
        let Some(close) = after_open.find('}') else {
            break;
        };
        let body = &after_open[..close];
        let rule = parse_css_declarations(body);
        for sel in selector_raw.split(',') {
            let sel = sel.trim();
            if let Some(dot) = sel.rfind('.') {
                let class_name = sel[dot + 1..].trim();
                if !class_name.is_empty() && !class_name.contains(' ') && !class_name.contains(':') {
                    class_rules.insert(class_name.to_string(), rule.clone());
                }
            }
        }
        rest = &after_open[close + 1..];
    }
}

fn parse_tag_attrs(tag_body: &str) -> (String, HashMap<String, String>) {
    let mut attrs = HashMap::new();
    let mut chars = tag_body.char_indices().peekable();
    while let Some(&(_, c)) = chars.peek() {
        if c.is_whitespace() {
            chars.next();
        } else {
            break;
        }
    }
    let name_start = chars.peek().map(|&(i, _)| i).unwrap_or(tag_body.len());
    while let Some(&(_, c)) = chars.peek() {
        if c.is_whitespace() || c == '/' {
            break;
        }
        chars.next();
    }
    let name_end = chars.peek().map(|&(i, _)| i).unwrap_or(tag_body.len());
    let name = tag_body[name_start..name_end].to_ascii_lowercase();

    while let Some(&(i, c)) = chars.peek() {
        if c.is_whitespace() || c == '/' {
            chars.next();
            continue;
        }
        let k_start = i;
        while let Some(&(_, kc)) = chars.peek() {
            if kc.is_whitespace() || kc == '=' || kc == '/' {
                break;
            }
            chars.next();
        }
        let k_end = chars.peek().map(|&(idx, _)| idx).unwrap_or(tag_body.len());
        let key = tag_body[k_start..k_end].to_ascii_lowercase();
        while let Some(&(_, ws)) = chars.peek() {
            if ws.is_whitespace() {
                chars.next();
            } else {
                break;
            }
        }
        let mut val = String::new();
        if let Some(&(_, '=')) = chars.peek() {
            chars.next();
            while let Some(&(_, ws)) = chars.peek() {
                if ws.is_whitespace() {
                    chars.next();
                } else {
                    break;
                }
            }
            if let Some(&(_, quote)) = chars.peek() {
                if quote == '"' || quote == '\'' {
                    chars.next();
                    let v_start = chars.peek().map(|&(idx, _)| idx).unwrap_or(tag_body.len());
                    while let Some(&(_, vc)) = chars.peek() {
                        if vc == quote {
                            break;
                        }
                        chars.next();
                    }
                    let v_end = chars.peek().map(|&(idx, _)| idx).unwrap_or(tag_body.len());
                    val = decode_html_entities(&tag_body[v_start..v_end]);
                    if chars.peek().is_some() {
                        chars.next();
                    }
                } else {
                    let v_start = chars.peek().map(|&(idx, _)| idx).unwrap_or(tag_body.len());
                    while let Some(&(_, vc)) = chars.peek() {
                        if vc.is_whitespace() || vc == '/' {
                            break;
                        }
                        chars.next();
                    }
                    let v_end = chars.peek().map(|&(idx, _)| idx).unwrap_or(tag_body.len());
                    val = decode_html_entities(&tag_body[v_start..v_end]);
                }
            }
        }
        if !key.is_empty() {
            attrs.insert(key, val);
        }
    }
    (name, attrs)
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
enum ContainerKind {
    Paragraph,
    Heading(u8),
    BlockQuote,
    ListItem,
}

/// Parse an XHTML / HTML5 chapter into a portable `ChapterIr` with complexity detection.
pub fn parse_html_to_chapter(
    html: &str,
    chapter_index: u32,
    href: &str,
    fallback_title: &str,
) -> ChapterIr {
    let mut class_rules: HashMap<String, CssRule> = HashMap::new();
    let mut blocks: Vec<Block> = Vec::new();
    let mut chapter_title = fallback_title.to_string();
    let mut fallback_reason = FallbackReason::None;
    let mut fallback_detail = String::new();

    let mut cur_kind = ContainerKind::Paragraph;
    let mut cur_id = String::new();
    let mut cur_marker = String::new();
    let mut cur_depth: u8 = 0;
    let mut cur_block_style = BlockStyle::default();
    let mut cur_inlines: Vec<Inline> = Vec::new();

    let mut style_stack: Vec<InlineStyle> = vec![InlineStyle::default()];
    let mut link_stack: Vec<Option<String>> = vec![None];
    let mut list_stack: Vec<(bool, u32)> = Vec::new(); // (is_ordered, counter)
    let mut skip_depth: usize = 0;
    let mut in_style = false;
    let mut style_buf = String::new();
    let mut in_title = false;
    let mut title_buf = String::new();
    let mut in_pre = false;
    let mut pre_buf = String::new();
    let mut pre_id = String::new();
    let mut in_blockquote: usize = 0;
    let mut in_table = false;
    let mut table_rows: Vec<Vec<String>> = Vec::new();
    let mut cur_row: Vec<String> = Vec::new();
    let mut cur_cell = String::new();
    let mut in_cell = false;
    let mut in_ruby = false;
    let mut in_rt = false;
    let mut ruby_base = String::new();
    let mut ruby_rt = String::new();
    let mut in_svg = false;
    let mut svg_has_complex_shapes = false;
    let mut svg_shape_count: usize = 0;

    let flush_current = |blocks: &mut Vec<Block>,
                         cur_kind: &mut ContainerKind,
                         cur_id: &mut String,
                         cur_marker: &mut String,
                         cur_depth: &mut u8,
                         cur_block_style: &mut BlockStyle,
                         cur_inlines: &mut Vec<Inline>,
                         chapter_title: &mut String,
                         in_blockquote: usize| {
        trim_inlines(cur_inlines);
        if cur_inlines.is_empty() {
            cur_id.clear();
            *cur_block_style = BlockStyle::default();
            return;
        }
        let inlines = std::mem::take(cur_inlines);
        let id = std::mem::take(cur_id);
        let style = *cur_block_style;
        *cur_block_style = BlockStyle::default();
        let effective_kind = if in_blockquote > 0 && *cur_kind == ContainerKind::Paragraph {
            ContainerKind::BlockQuote
        } else {
            *cur_kind
        };
        match effective_kind {
            ContainerKind::Heading(level) => {
                if chapter_title.is_empty() {
                    let mut t = String::new();
                    for inl in &inlines {
                        inl.plain_text_into(&mut t);
                    }
                    let t = t.trim();
                    if !t.is_empty() {
                        *chapter_title = t.to_string();
                    }
                }
                blocks.push(Block::Heading {
                    level,
                    id,
                    style,
                    inlines,
                });
            }
            ContainerKind::Paragraph => {
                blocks.push(Block::Paragraph { id, style, inlines });
            }
            ContainerKind::BlockQuote => {
                blocks.push(Block::BlockQuote { id, style, inlines });
            }
            ContainerKind::ListItem => {
                let marker = if cur_marker.is_empty() {
                    "•".to_string()
                } else {
                    std::mem::take(cur_marker)
                };
                blocks.push(Block::ListItem {
                    id,
                    marker,
                    depth: *cur_depth,
                    style,
                    inlines,
                });
            }
        }
    };

    let bytes = html.as_bytes();
    let len = bytes.len();
    let mut pos = 0;

    while pos < len {
        if bytes[pos] == b'<' {
            // Comment or CDATA or DOCTYPE
            if html[pos..].starts_with("<!--") {
                if let Some(end) = html[pos + 4..].find("-->") {
                    pos += 4 + end + 3;
                    continue;
                } else {
                    break;
                }
            }
            if html[pos..].starts_with("<![CDATA[") {
                if let Some(end) = html[pos + 9..].find("]]>") {
                    let text = &html[pos + 9..pos + 9 + end];
                    if in_pre {
                        pre_buf.push_str(text);
                    } else if skip_depth == 0 {
                        push_inline_text(
                            &mut cur_inlines,
                            text,
                            *style_stack.last().unwrap(),
                            link_stack.last().and_then(|l| l.as_deref()),
                        );
                    }
                    pos += 9 + end + 3;
                    continue;
                }
            }
            let Some(close_rel) = html[pos + 1..].find('>') else {
                break;
            };
            let raw_tag = &html[pos + 1..pos + 1 + close_rel];
            pos += close_rel + 2;

            let trimmed = raw_tag.trim();
            if trimmed.is_empty() || trimmed.starts_with('!') || trimmed.starts_with('?') {
                continue;
            }
            let is_closing = trimmed.starts_with('/');
            let is_self_closing = !is_closing && trimmed.ends_with('/');
            let tag_inner = trimmed
                .trim_start_matches('/')
                .trim_end_matches('/')
                .trim();
            let (tag_name, attrs) = parse_tag_attrs(tag_inner);
            if tag_name.is_empty() {
                continue;
            }

            if in_style {
                if is_closing && tag_name == "style" {
                    parse_style_sheet(&style_buf, &mut class_rules);
                    style_buf.clear();
                    in_style = false;
                }
                continue;
            }
            if in_title {
                if is_closing && tag_name == "title" {
                    let t = decode_html_entities(title_buf.trim());
                    if !t.is_empty() && chapter_title.is_empty() {
                        chapter_title = t;
                    }
                    title_buf.clear();
                    in_title = false;
                }
                continue;
            }

            if is_closing {
                match tag_name.as_str() {
                    "head" | "script" | "noscript" => {
                        skip_depth = skip_depth.saturating_sub(1);
                    }
                    "svg" => {
                        if svg_has_complex_shapes && svg_shape_count >= 12 && fallback_reason == FallbackReason::None {
                            fallback_reason = FallbackReason::ComplexSvg;
                            fallback_detail = format!("Inline SVG diagram with {svg_shape_count} vector elements");
                        }
                        in_svg = false;
                        svg_has_complex_shapes = false;
                        svg_shape_count = 0;
                    }
                    "pre" => {
                        if in_pre {
                            let code = decode_html_entities(pre_buf.trim_end());
                            if !code.is_empty() {
                                blocks.push(Block::CodeBlock {
                                    id: std::mem::take(&mut pre_id),
                                    language: String::new(),
                                    code,
                                });
                            }
                            pre_buf.clear();
                            in_pre = false;
                        }
                    }
                    "h1" | "h2" | "h3" | "h4" | "h5" | "h6" | "p" | "div" | "section"
                    | "article" | "header" | "footer" | "figcaption" | "li" => {
                        flush_current(
                            &mut blocks,
                            &mut cur_kind,
                            &mut cur_id,
                            &mut cur_marker,
                            &mut cur_depth,
                            &mut cur_block_style,
                            &mut cur_inlines,
                            &mut chapter_title,
                            in_blockquote,
                        );
                        cur_kind = ContainerKind::Paragraph;
                    }
                    "blockquote" => {
                        flush_current(
                            &mut blocks,
                            &mut cur_kind,
                            &mut cur_id,
                            &mut cur_marker,
                            &mut cur_depth,
                            &mut cur_block_style,
                            &mut cur_inlines,
                            &mut chapter_title,
                            in_blockquote,
                        );
                        in_blockquote = in_blockquote.saturating_sub(1);
                        cur_kind = ContainerKind::Paragraph;
                    }
                    "ul" | "ol" => {
                        flush_current(
                            &mut blocks,
                            &mut cur_kind,
                            &mut cur_id,
                            &mut cur_marker,
                            &mut cur_depth,
                            &mut cur_block_style,
                            &mut cur_inlines,
                            &mut chapter_title,
                            in_blockquote,
                        );
                        list_stack.pop();
                        cur_kind = ContainerKind::Paragraph;
                    }
                    "table" => {
                        if in_table {
                            if !cur_row.is_empty() {
                                table_rows.push(std::mem::take(&mut cur_row));
                            }
                            let max_cols = table_rows.iter().map(|r| r.len()).max().unwrap_or(0);
                            if max_cols >= 6 && fallback_reason == FallbackReason::None {
                                fallback_reason = FallbackReason::ComplexTable;
                                fallback_detail = format!("Wide table with {max_cols} columns");
                            }
                            if !table_rows.is_empty() {
                                blocks.push(Block::Table {
                                    id: String::new(),
                                    rows: std::mem::take(&mut table_rows),
                                });
                            }
                            in_table = false;
                            in_cell = false;
                        }
                    }
                    "tr" => {
                        if in_table {
                            if in_cell {
                                cur_row.push(cur_cell.trim().to_string());
                                cur_cell.clear();
                                in_cell = false;
                            }
                            if !cur_row.is_empty() {
                                table_rows.push(std::mem::take(&mut cur_row));
                            }
                        }
                    }
                    "td" | "th" => {
                        if in_table && in_cell {
                            cur_row.push(cur_cell.trim().to_string());
                            cur_cell.clear();
                            in_cell = false;
                        }
                    }
                    "ruby" => {
                        if in_ruby {
                            let base = ruby_base.trim().to_string();
                            let ann = ruby_rt.trim().to_string();
                            if !base.is_empty() {
                                cur_inlines.push(Inline::Ruby {
                                    base,
                                    annotation: ann,
                                });
                            }
                            ruby_base.clear();
                            ruby_rt.clear();
                            in_ruby = false;
                            in_rt = false;
                        }
                    }
                    "rt" => {
                        in_rt = false;
                    }
                    "a" => {
                        if link_stack.len() > 1 {
                            link_stack.pop();
                        }
                    }
                    "b" | "strong" | "i" | "em" | "cite" | "u" | "ins" | "s" | "del"
                    | "strike" | "code" | "tt" | "kbd" | "sup" | "sub" | "span" | "small"
                    | "font" => {
                        if style_stack.len() > 1 {
                            style_stack.pop();
                        }
                    }
                    _ => {}
                }
                continue;
            }

            // Opening / self-closing tag
            if tag_name == "style" {
                if !is_self_closing {
                    in_style = true;
                    style_buf.clear();
                }
                continue;
            }
            if tag_name == "title" {
                if !is_self_closing {
                    in_title = true;
                    title_buf.clear();
                }
                continue;
            }
            if matches!(tag_name.as_str(), "head" | "script" | "noscript") {
                if !is_self_closing {
                    skip_depth += 1;
                }
                continue;
            }
            if skip_depth > 0 {
                continue;
            }

            if tag_name == "math" || tag_name.ends_with(":math") {
                if fallback_reason == FallbackReason::None {
                    fallback_reason = FallbackReason::MathMl;
                    fallback_detail = "Chapter contains MathML equations".to_string();
                }
                continue;
            }

            if tag_name == "svg" {
                if !is_self_closing {
                    in_svg = true;
                    svg_has_complex_shapes = false;
                    svg_shape_count = 0;
                }
                continue;
            }
            if in_svg {
                if tag_name == "image" {
                    let src = attrs
                        .get("xlink:href")
                        .or_else(|| attrs.get("href"))
                        .cloned()
                        .unwrap_or_default();
                    let resolved = resolve_relative_path(href, &src);
                    if !resolved.is_empty() {
                        flush_current(
                            &mut blocks,
                            &mut cur_kind,
                            &mut cur_id,
                            &mut cur_marker,
                            &mut cur_depth,
                            &mut cur_block_style,
                            &mut cur_inlines,
                            &mut chapter_title,
                            in_blockquote,
                        );
                        blocks.push(Block::Image {
                            id: attrs.get("id").cloned().unwrap_or_default(),
                            resource_path: resolved,
                            alt: String::new(),
                            caption: String::new(),
                            width_px: attrs.get("width").and_then(|s| s.parse().ok()).unwrap_or(0),
                            height_px: attrs.get("height").and_then(|s| s.parse().ok()).unwrap_or(0),
                        });
                    }
                } else if matches!(
                    tag_name.as_str(),
                    "path" | "circle" | "rect" | "polygon" | "polyline" | "ellipse" | "line"
                ) {
                    svg_has_complex_shapes = true;
                    svg_shape_count += 1;
                }
                continue;
            }

            // Compute CSS rule from class + inline style
            let mut css = CssRule::default();
            if let Some(cls) = attrs.get("class") {
                for name in cls.split_whitespace() {
                    if let Some(r) = class_rules.get(name) {
                        merge_css(&mut css, r);
                    }
                }
            }
            if let Some(st) = attrs.get("style") {
                let r = parse_css_declarations(st);
                merge_css(&mut css, &r);
            }

            match tag_name.as_str() {
                "h1" | "h2" | "h3" | "h4" | "h5" | "h6" => {
                    flush_current(
                        &mut blocks,
                        &mut cur_kind,
                        &mut cur_id,
                        &mut cur_marker,
                        &mut cur_depth,
                        &mut cur_block_style,
                        &mut cur_inlines,
                        &mut chapter_title,
                        in_blockquote,
                    );
                    let level = tag_name.as_bytes()[1].saturating_sub(b'0').clamp(1, 6);
                    cur_kind = ContainerKind::Heading(level);
                    cur_id = attrs.get("id").cloned().unwrap_or_default();
                    if let Some(align) = css.align {
                        cur_block_style.align = align;
                    }
                }
                "p" | "div" | "section" | "article" | "header" | "footer" | "figcaption" => {
                    flush_current(
                        &mut blocks,
                        &mut cur_kind,
                        &mut cur_id,
                        &mut cur_marker,
                        &mut cur_depth,
                        &mut cur_block_style,
                        &mut cur_inlines,
                        &mut chapter_title,
                        in_blockquote,
                    );
                    cur_kind = ContainerKind::Paragraph;
                    if let Some(id) = attrs.get("id") {
                        cur_id = id.clone();
                    }
                    if let Some(align) = css.align {
                        cur_block_style.align = align;
                    }
                }
                "blockquote" => {
                    flush_current(
                        &mut blocks,
                        &mut cur_kind,
                        &mut cur_id,
                        &mut cur_marker,
                        &mut cur_depth,
                        &mut cur_block_style,
                        &mut cur_inlines,
                        &mut chapter_title,
                        in_blockquote,
                    );
                    in_blockquote += 1;
                    cur_kind = ContainerKind::BlockQuote;
                    if let Some(id) = attrs.get("id") {
                        cur_id = id.clone();
                    }
                }
                "ul" => {
                    flush_current(
                        &mut blocks,
                        &mut cur_kind,
                        &mut cur_id,
                        &mut cur_marker,
                        &mut cur_depth,
                        &mut cur_block_style,
                        &mut cur_inlines,
                        &mut chapter_title,
                        in_blockquote,
                    );
                    list_stack.push((false, 0));
                }
                "ol" => {
                    flush_current(
                        &mut blocks,
                        &mut cur_kind,
                        &mut cur_id,
                        &mut cur_marker,
                        &mut cur_depth,
                        &mut cur_block_style,
                        &mut cur_inlines,
                        &mut chapter_title,
                        in_blockquote,
                    );
                    list_stack.push((true, 0));
                }
                "li" => {
                    flush_current(
                        &mut blocks,
                        &mut cur_kind,
                        &mut cur_id,
                        &mut cur_marker,
                        &mut cur_depth,
                        &mut cur_block_style,
                        &mut cur_inlines,
                        &mut chapter_title,
                        in_blockquote,
                    );
                    cur_kind = ContainerKind::ListItem;
                    cur_depth = list_stack.len().saturating_sub(1) as u8;
                    if let Some((is_ordered, counter)) = list_stack.last_mut() {
                        *counter += 1;
                        cur_marker = if *is_ordered {
                            format!("{counter}.")
                        } else {
                            "•".to_string()
                        };
                    } else {
                        cur_marker = "•".to_string();
                    }
                    if let Some(id) = attrs.get("id") {
                        cur_id = id.clone();
                    }
                }
                "pre" => {
                    flush_current(
                        &mut blocks,
                        &mut cur_kind,
                        &mut cur_id,
                        &mut cur_marker,
                        &mut cur_depth,
                        &mut cur_block_style,
                        &mut cur_inlines,
                        &mut chapter_title,
                        in_blockquote,
                    );
                    in_pre = true;
                    pre_buf.clear();
                    pre_id = attrs.get("id").cloned().unwrap_or_default();
                }
                "hr" => {
                    flush_current(
                        &mut blocks,
                        &mut cur_kind,
                        &mut cur_id,
                        &mut cur_marker,
                        &mut cur_depth,
                        &mut cur_block_style,
                        &mut cur_inlines,
                        &mut chapter_title,
                        in_blockquote,
                    );
                    blocks.push(Block::ThematicBreak);
                }
                "mbp:pagebreak" => {
                    flush_current(
                        &mut blocks,
                        &mut cur_kind,
                        &mut cur_id,
                        &mut cur_marker,
                        &mut cur_depth,
                        &mut cur_block_style,
                        &mut cur_inlines,
                        &mut chapter_title,
                        in_blockquote,
                    );
                    blocks.push(Block::PageBreak);
                }
                "br" => {
                    if in_pre {
                        pre_buf.push('\n');
                    } else if in_cell {
                        cur_cell.push(' ');
                    } else if !cur_inlines.is_empty() {
                        cur_inlines.push(Inline::LineBreak);
                    }
                }
                "img" => {
                    let src = attrs
                        .get("src")
                        .or_else(|| attrs.get("data-src"))
                        .cloned()
                        .or_else(|| {
                            attrs
                                .get("recindex")
                                .and_then(|r| r.parse::<u32>().ok())
                                .map(|idx| format!("mobi-img:{idx}"))
                        })
                        .unwrap_or_default();
                    let resolved = resolve_relative_path(href, &src);
                    if !resolved.is_empty() {
                        let alt = attrs.get("alt").cloned().unwrap_or_default();
                        if cur_inlines.is_empty() {
                            blocks.push(Block::Image {
                                id: attrs.get("id").cloned().unwrap_or_default(),
                                resource_path: resolved,
                                alt,
                                caption: attrs.get("title").cloned().unwrap_or_default(),
                                width_px: attrs.get("width").and_then(|s| s.parse().ok()).unwrap_or(0),
                                height_px: attrs.get("height").and_then(|s| s.parse().ok()).unwrap_or(0),
                            });
                        } else {
                            cur_inlines.push(Inline::InlineImage {
                                resource_path: resolved,
                                alt,
                            });
                        }
                    }
                }
                "table" => {
                    flush_current(
                        &mut blocks,
                        &mut cur_kind,
                        &mut cur_id,
                        &mut cur_marker,
                        &mut cur_depth,
                        &mut cur_block_style,
                        &mut cur_inlines,
                        &mut chapter_title,
                        in_blockquote,
                    );
                    in_table = true;
                    table_rows.clear();
                    cur_row.clear();
                    cur_cell.clear();
                    in_cell = false;
                }
                "td" | "th" => {
                    if in_table {
                        cur_cell.clear();
                        in_cell = true;
                    }
                }
                "ruby" => {
                    if !is_self_closing {
                        in_ruby = true;
                        in_rt = false;
                        ruby_base.clear();
                        ruby_rt.clear();
                    }
                }
                "rt" => {
                    if in_ruby && !is_self_closing {
                        in_rt = true;
                    }
                }
                "a" => {
                    if !is_self_closing {
                        link_stack.push(attrs.get("href").cloned());
                    }
                }
                "b" | "strong" | "i" | "em" | "cite" | "u" | "ins" | "s" | "del" | "strike"
                | "code" | "tt" | "kbd" | "sup" | "sub" | "span" | "small" | "font" => {
                    if !is_self_closing {
                        let mut next = *style_stack.last().unwrap();
                        match tag_name.as_str() {
                            "b" | "strong" => next.flags |= InlineStyle::BOLD,
                            "i" | "em" | "cite" => next.flags |= InlineStyle::ITALIC,
                            "u" | "ins" => next.flags |= InlineStyle::UNDERLINE,
                            "s" | "del" | "strike" => next.flags |= InlineStyle::STRIKE,
                            "code" | "tt" | "kbd" => next.flags |= InlineStyle::CODE,
                            "sup" => next.flags |= InlineStyle::SUP,
                            "sub" => next.flags |= InlineStyle::SUB,
                            "small" => next.scale_x100 = 85,
                            _ => {}
                        }
                        if css.bold {
                            next.flags |= InlineStyle::BOLD;
                        }
                        if css.italic {
                            next.flags |= InlineStyle::ITALIC;
                        }
                        if css.underline {
                            next.flags |= InlineStyle::UNDERLINE;
                        }
                        if css.strike {
                            next.flags |= InlineStyle::STRIKE;
                        }
                        style_stack.push(next);
                    }
                }
                _ => {}
            }
        } else {
            let next_tag = html[pos..].find('<').map(|rel| pos + rel).unwrap_or(len);
            let raw_text = &html[pos..next_tag];
            pos = next_tag;

            if in_style {
                style_buf.push_str(raw_text);
                continue;
            }
            if in_title {
                title_buf.push_str(raw_text);
                continue;
            }
            if skip_depth > 0 || in_svg {
                continue;
            }
            if in_pre {
                pre_buf.push_str(raw_text);
                continue;
            }
            let decoded = decode_html_entities(raw_text);
            if in_table {
                if in_cell {
                    let normalized = collapse_ws(&decoded);
                    if !normalized.is_empty() {
                        if !cur_cell.is_empty() {
                            cur_cell.push(' ');
                        }
                        cur_cell.push_str(normalized.trim());
                    }
                }
                continue;
            }
            if in_ruby {
                if in_rt {
                    ruby_rt.push_str(decoded.trim());
                } else {
                    ruby_base.push_str(decoded.trim());
                }
                continue;
            }
            let collapsed = collapse_ws(&decoded);
            if collapsed.is_empty() {
                continue;
            }
            push_inline_text(
                &mut cur_inlines,
                &collapsed,
                *style_stack.last().unwrap(),
                link_stack.last().and_then(|l| l.as_deref()),
            );
        }
    }

    flush_current(
        &mut blocks,
        &mut cur_kind,
        &mut cur_id,
        &mut cur_marker,
        &mut cur_depth,
        &mut cur_block_style,
        &mut cur_inlines,
        &mut chapter_title,
        in_blockquote,
    );

    ChapterIr {
        chapter_index,
        href: href.to_string(),
        title: chapter_title,
        fallback_reason,
        fallback_detail,
        blocks,
    }
}

fn merge_css(dst: &mut CssRule, src: &CssRule) {
    dst.bold |= src.bold;
    dst.italic |= src.italic;
    dst.underline |= src.underline;
    dst.strike |= src.strike;
    dst.hidden |= src.hidden;
    if src.align.is_some() {
        dst.align = src.align;
    }
}

fn collapse_ws(s: &str) -> String {
    let mut out = String::with_capacity(s.len());
    let mut prev_ws = false;
    for ch in s.chars() {
        if ch == '\u{00A0}' {
            out.push(' ');
            prev_ws = false;
        } else if ch.is_whitespace() {
            if !prev_ws {
                out.push(' ');
                prev_ws = true;
            }
        } else {
            out.push(ch);
            prev_ws = false;
        }
    }
    out
}

fn push_inline_text(
    inlines: &mut Vec<Inline>,
    text: &str,
    style: InlineStyle,
    link_href: Option<&str>,
) {
    if text.is_empty() {
        return;
    }
    if text == " " && inlines.is_empty() {
        return;
    }
    if let Some(href) = link_href {
        if let Some(Inline::Link {
            text: prev,
            href: prev_href,
            style: prev_style,
        }) = inlines.last_mut()
        {
            if prev_href == href && *prev_style == style {
                prev.push_str(text);
                return;
            }
        }
        inlines.push(Inline::Link {
            text: text.to_string(),
            href: href.to_string(),
            style,
        });
    } else {
        if let Some(Inline::Text {
            text: prev,
            style: prev_style,
        }) = inlines.last_mut()
        {
            if *prev_style == style {
                prev.push_str(text);
                return;
            }
        }
        inlines.push(Inline::Text {
            text: text.to_string(),
            style,
        });
    }
}

fn trim_inlines(inlines: &mut Vec<Inline>) {
    while let Some(first) = inlines.first_mut() {
        match first {
            Inline::Text { text, .. } | Inline::Link { text, .. } => {
                let trimmed = text.trim_start();
                if trimmed.is_empty() {
                    inlines.remove(0);
                } else {
                    if trimmed.len() != text.len() {
                        *text = trimmed.to_string();
                    }
                    break;
                }
            }
            Inline::LineBreak => {
                inlines.remove(0);
            }
            _ => break,
        }
    }
    while let Some(last) = inlines.last_mut() {
        match last {
            Inline::Text { text, .. } | Inline::Link { text, .. } => {
                let trimmed = text.trim_end();
                if trimmed.is_empty() {
                    inlines.pop();
                } else {
                    if trimmed.len() != text.len() {
                        *text = trimmed.to_string();
                    }
                    break;
                }
            }
            Inline::LineBreak => {
                inlines.pop();
            }
            _ => break,
        }
    }
}
