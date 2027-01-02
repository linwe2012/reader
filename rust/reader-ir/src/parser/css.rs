//! Bounded CSS parser and cascade resolver for EPUB/HTML chapters.
//!
//! Supports a documented, deterministic subset:
//! - Selectors: `*`, element, `.class`, `#id`, compound (`p.subhead#s1`), descendant (`div.box p`),
//!   and direct child (`figure > img`) combinators up to `MAX_SELECTOR_PARTS`.
//! - Specificity `(ids, classes, tags)`, document source order, `!important`, and inline declarations.
//! - Inheritance (`font-size` multiplicative resolution, `line-height`, `font-weight`, `font-style`,
//!   `text-align`, `text-indent`, `direction`, `visibility`) with explicit resets (`normal`, `0`, `none`).
//! - Shorthand expansion for `margin`, `padding`, `border`, and `background`.
//! - Logical alignment resolution (`left`/`right`/`start`/`end`) aware of `direction`.
//! - Strict memory/time bounds and path traversal / remote-fetch rejection.

use std::collections::HashMap;

use crate::{
    unsupported_layout_flags, BorderStyleKind, CssLength, CssLengthUnit, FontFamilyKind,
    TextAlign, TextTransform, WritingDirection,
};

pub const MAX_STYLESHEET_BYTES: usize = 1024 * 1024;
pub const MAX_TOTAL_CSS_BYTES_PER_BOOK: usize = 4 * 1024 * 1024;
pub const MAX_RULES_PER_SHEET: usize = 8192;
pub const MAX_RULES_PER_CHAPTER: usize = 16384;
pub const MAX_IMPORT_DEPTH: usize = 5;
pub const MAX_SELECTOR_PARTS: usize = 16;

#[derive(Debug, Clone, Copy, PartialEq, Eq, PartialOrd, Ord, Default)]
pub struct Specificity {
    pub ids: u16,
    pub classes: u16,
    pub tags: u16,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct SimpleSelector {
    pub tag: Option<String>,
    pub id: Option<String>,
    pub classes: Vec<String>,
    /// True if this segment is joined to the previous segment with `>` (direct child).
    pub direct_child_of_prev: bool,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Selector {
    pub parts: Vec<SimpleSelector>,
    pub specificity: Specificity,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Declaration {
    pub property: String,
    pub value: String,
    pub important: bool,
}

#[derive(Debug, Clone)]
pub struct CssStyleRule {
    pub selector: Selector,
    pub declarations: Vec<Declaration>,
    pub order: u32,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct CssFontFace {
    pub family: String,
    pub src_href: String,
    pub weight: u16,
    pub italic: bool,
}

#[derive(Debug, Clone, Default)]
pub struct ParsedStylesheet {
    pub rules: Vec<CssStyleRule>,
    pub imports: Vec<String>,
    pub font_faces: Vec<CssFontFace>,
    pub saw_remote_import: bool,
}

/// Element ancestor node tracked on the HTML parser's element stack for selector matching.
#[derive(Debug, Clone)]
pub struct ElementNode {
    pub tag: String,
    pub id: Option<String>,
    pub classes: Vec<String>,
}

impl ElementNode {
    pub fn matches_simple(&self, sel: &SimpleSelector) -> bool {
        if let Some(ref tag) = sel.tag {
            if tag != "*" && self.tag != *tag {
                return false;
            }
        }
        if let Some(ref id) = sel.id {
            if self.id.as_deref() != Some(id.as_str()) {
                return false;
            }
        }
        for cls in &sel.classes {
            if !self.classes.iter().any(|c| c == cls) {
                return false;
            }
        }
        true
    }
}

/// Check if a CSS or link href is a remote URL (never fetched).
pub fn is_remote_href(href: &str) -> bool {
    let lower = href.trim().to_ascii_lowercase();
    lower.starts_with("http://") || lower.starts_with("https://") || lower.starts_with("//")
}

/// Safely normalize a relative stylesheet path inside an EPUB ZIP archive.
/// Rejects remote URLs, NUL bytes, backslashes, and `..` traversal above archive root.
pub fn normalize_archive_css_path(base_href: &str, rel_href: &str) -> Option<String> {
    let raw = rel_href
        .trim()
        .split('#')
        .next()
        .unwrap_or("")
        .split('?')
        .next()
        .unwrap_or("")
        .trim();
    if raw.is_empty()
        || raw.contains('\0')
        || raw.contains('\\')
        || is_remote_href(raw)
        || raw.to_ascii_lowercase().starts_with("data:")
        || raw.starts_with('/')
    {
        return None;
    }
    let base_dir = match base_href.rfind('/') {
        Some(idx) => &base_href[..idx],
        None => "",
    };
    let mut parts: Vec<&str> = if base_dir.is_empty() {
        Vec::new()
    } else {
        base_dir.split('/').filter(|p| !p.is_empty()).collect()
    };
    for seg in raw.split('/') {
        match seg {
            "" | "." => {}
            ".." => {
                // Reject path traversal escaping archive root!
                parts.pop()?;
            }
            other => parts.push(other),
        }
    }
    if parts.is_empty() {
        None
    } else {
        Some(parts.join("/"))
    }
}

/// Parse a CSS stylesheet string with strict byte and rule bounds.
pub fn parse_stylesheet(css: &str, order_offset: &mut u32) -> ParsedStylesheet {
    let mut sheet = ParsedStylesheet::default();
    let bounded = if css.len() > MAX_STYLESHEET_BYTES {
        let mut end = MAX_STYLESHEET_BYTES;
        while end > 0 && !css.is_char_boundary(end) {
            end -= 1;
        }
        &css[..end]
    } else {
        css
    };

    let stripped = strip_css_comments(bounded);
    let bytes = stripped.as_bytes();
    let len = bytes.len();
    let mut pos = 0;

    while pos < len && sheet.rules.len() < MAX_RULES_PER_SHEET {
        skip_ws(bytes, &mut pos);
        if pos >= len {
            break;
        }

        // At-rules (@import, @media, @font-face, @page, @charset, etc.)
        if bytes[pos] == b'@' {
            let start = pos;
            while pos < len && bytes[pos] != b';' && bytes[pos] != b'{' {
                pos += 1;
            }
            let header = stripped[start..pos].trim();
            let header_lower = header.to_ascii_lowercase();
            if header_lower.starts_with("@import") {
                if let Some(url) = extract_import_url(header) {
                    if is_remote_href(&url) {
                        sheet.saw_remote_import = true;
                    } else {
                        sheet.imports.push(url);
                    }
                }
                if pos < len && bytes[pos] == b';' {
                    pos += 1;
                }
                continue;
            }
            if pos < len && bytes[pos] == b';' {
                pos += 1;
                continue;
            }
            if pos < len && bytes[pos] == b'{' {
                // Parse @font-face and simple @media blocks; skip @page, @keyframes, etc.
                let block_start = pos + 1;
                let block_end = skip_balanced_braces(bytes, &mut pos);
                if header_lower.starts_with("@font-face") && block_end > block_start {
                    if sheet.font_faces.len() < 128 {
                        if let Some(ff) = parse_font_face_block(&stripped[block_start..block_end]) {
                            sheet.font_faces.push(ff);
                        }
                    }
                } else if header_lower.starts_with("@media")
                    && !header_lower.contains("print")
                    && !header_lower.contains("speech")
                    && block_end > block_start
                {
                    let inner = &stripped[block_start..block_end];
                    let sub = parse_stylesheet(inner, order_offset);
                    for r in sub.rules {
                        if sheet.rules.len() >= MAX_RULES_PER_SHEET {
                            break;
                        }
                        sheet.rules.push(r);
                    }
                    for ff in sub.font_faces {
                        if sheet.font_faces.len() >= 128 {
                            break;
                        }
                        sheet.font_faces.push(ff);
                    }
                }
                continue;
            }
            continue;
        }

        // Regular rule: selector_list { declarations }
        let sel_start = pos;
        while pos < len && bytes[pos] != b'{' {
            pos += 1;
        }
        if pos >= len {
            break;
        }
        let sel_raw = stripped[sel_start..pos].trim();
        let body_start = pos + 1;
        let body_end = skip_balanced_braces(bytes, &mut pos);
        if body_end <= body_start {
            continue;
        }
        let decls = parse_declaration_list(&stripped[body_start..body_end]);
        if decls.is_empty() {
            continue;
        }

        for single_sel in sel_raw.split(',') {
            if sheet.rules.len() >= MAX_RULES_PER_SHEET {
                break;
            }
            if let Some(parsed_sel) = parse_selector(single_sel.trim()) {
                let order = *order_offset;
                *order_offset = order_offset.saturating_add(1);
                sheet.rules.push(CssStyleRule {
                    selector: parsed_sel,
                    declarations: decls.clone(),
                    order,
                });
            }
        }
    }

    sheet
}

fn strip_css_comments(input: &str) -> String {
    if !input.contains("/*") {
        return input.to_string();
    }
    let mut out = String::with_capacity(input.len());
    let mut rest = input;
    while let Some(start) = rest.find("/*") {
        out.push_str(&rest[..start]);
        let after = &rest[start + 2..];
        if let Some(end) = after.find("*/") {
            rest = &after[end + 2..];
        } else {
            return out;
        }
    }
    out.push_str(rest);
    out
}

fn skip_ws(bytes: &[u8], pos: &mut usize) {
    while *pos < bytes.len() && bytes[*pos].is_ascii_whitespace() {
        *pos += 1;
    }
}

fn skip_balanced_braces(bytes: &[u8], pos: &mut usize) -> usize {
    if *pos >= bytes.len() || bytes[*pos] != b'{' {
        return *pos;
    }
    let mut depth = 0usize;
    let mut in_quote: Option<u8> = None;
    let len = bytes.len();
    while *pos < len {
        let b = bytes[*pos];
        if let Some(q) = in_quote {
            if b == b'\\' && *pos + 1 < len {
                *pos += 2;
                continue;
            }
            if b == q {
                in_quote = None;
            }
        } else {
            match b {
                b'"' | b'\'' => in_quote = Some(b),
                b'{' => depth += 1,
                b'}' => {
                    depth = depth.saturating_sub(1);
                    if depth == 0 {
                        let end = *pos;
                        *pos += 1;
                        return end;
                    }
                }
                _ => {}
            }
        }
        *pos += 1;
    }
    len
}

fn parse_font_face_block(body: &str) -> Option<CssFontFace> {
    let decls = parse_declaration_list(body);
    let mut family: Option<String> = None;
    let mut weight: u16 = 400;
    let mut italic = false;
    let mut best_src: Option<(u8, String)> = None;

    for d in &decls {
        match d.property.as_str() {
            "font-family" => {
                let clean = d
                    .value
                    .trim()
                    .trim_matches('"')
                    .trim_matches('\'')
                    .trim();
                if !clean.is_empty() {
                    family = Some(clean.to_string());
                }
            }
            "font-weight" => {
                let lower = d.value.trim().to_ascii_lowercase();
                if let Some(tok) = lower.split_whitespace().next() {
                    if let Some(w) = parse_font_weight(tok, 400) {
                        weight = w;
                    }
                }
            }
            "font-style" => {
                let lower = d.value.trim().to_ascii_lowercase();
                italic = lower.starts_with("italic") || lower.starts_with("oblique");
            }
            "src" => {
                for url in extract_css_urls(&d.value) {
                    if is_remote_href(&url) || url.to_ascii_lowercase().starts_with("data:") {
                        continue;
                    }
                    let stripped = url
                        .split('#')
                        .next()
                        .unwrap_or("")
                        .split('?')
                        .next()
                        .unwrap_or("")
                        .trim();
                    if stripped.is_empty() {
                        continue;
                    }
                    let lower = stripped.to_ascii_lowercase();
                    // Prefer native SFNT (.ttf/.otf/.ttc), then .woff (unwrapped in Rust), skip unsupported .eot/.svg/.woff2.
                    let rank = if lower.ends_with(".ttf")
                        || lower.ends_with(".otf")
                        || lower.ends_with(".ttc")
                    {
                        0u8
                    } else if lower.ends_with(".woff") {
                        1u8
                    } else if lower.ends_with(".woff2")
                        || lower.ends_with(".eot")
                        || lower.ends_with(".svg")
                    {
                        continue;
                    } else {
                        2u8
                    };
                    if best_src.as_ref().map(|(r, _)| rank < *r).unwrap_or(true) {
                        best_src = Some((rank, stripped.to_string()));
                    }
                }
            }
            _ => {}
        }
    }

    let family = family?;
    let (_, src_href) = best_src?;
    Some(CssFontFace {
        family,
        src_href,
        weight,
        italic,
    })
}

fn extract_css_urls(raw: &str) -> Vec<String> {
    let mut out = Vec::new();
    let bytes = raw.as_bytes();
    let len = bytes.len();
    let mut i = 0;
    while i + 4 <= len {
        if bytes[i].eq_ignore_ascii_case(&b'u')
            && bytes[i + 1].eq_ignore_ascii_case(&b'r')
            && bytes[i + 2].eq_ignore_ascii_case(&b'l')
            && bytes[i + 3] == b'('
        {
            i += 4;
            skip_ws(bytes, &mut i);
            if i >= len {
                break;
            }
            let quote = if bytes[i] == b'"' || bytes[i] == b'\'' {
                let q = bytes[i];
                i += 1;
                Some(q)
            } else {
                None
            };
            let start = i;
            while i < len {
                let b = bytes[i];
                if let Some(q) = quote {
                    if b == q {
                        break;
                    }
                } else if b == b')' {
                    break;
                }
                i += 1;
            }
            let candidate = raw[start..i].trim();
            if !candidate.is_empty() {
                out.push(candidate.to_string());
            }
            while i < len && bytes[i] != b')' {
                i += 1;
            }
            if i < len {
                i += 1;
            }
            continue;
        }
        i += 1;
    }
    out
}

fn extract_import_url(at_rule: &str) -> Option<String> {
    let rest = at_rule[7..].trim();
    if let Some(after_url) = rest
        .strip_prefix("url(")
        .or_else(|| rest.strip_prefix("URL("))
    {
        let end = after_url.find(')')?;
        let inner = after_url[..end].trim().trim_matches('"').trim_matches('\'');
        return (!inner.is_empty()).then(|| inner.to_string());
    }
    let quote = rest.as_bytes().first().copied()?;
    if quote == b'"' || quote == b'\'' {
        let after = &rest[1..];
        let end = after.find(quote as char)?;
        let inner = after[..end].trim();
        return (!inner.is_empty()).then(|| inner.to_string());
    }
    None
}

pub fn parse_selector(raw: &str) -> Option<Selector> {
    let trimmed = raw.trim();
    if trimmed.is_empty() {
        return None;
    }
    // Map CSS `:root` pseudo-class onto `html` so `:root { --var: ...; }` custom properties work.
    let normalized_root;
    let trimmed = if trimmed.eq_ignore_ascii_case(":root") {
        "html"
    } else if trimmed.len() > 5
        && trimmed[..5].eq_ignore_ascii_case(":root")
        && matches!(trimmed.as_bytes()[5], b' ' | b'\t' | b'>' | b'.' | b'#')
    {
        normalized_root = format!("html{}", &trimmed[5..]);
        normalized_root.as_str()
    } else {
        trimmed
    };

    // Reject pseudo-elements/classes and attribute/sibling combinators that aren't in our supported subset
    if trimmed.contains(':')
        || trimmed.contains('[')
        || trimmed.contains('+')
        || trimmed.contains('~')
    {
        return None;
    }

    // Tokenize by whitespace and `>`
    let mut parts = Vec::new();
    let mut specificity = Specificity::default();
    let mut next_direct_child = false;

    let mut cur = String::new();
    let mut tokens: Vec<(String, bool)> = Vec::new();

    for ch in trimmed.chars() {
        if ch == '>' {
            if !cur.is_empty() {
                tokens.push((std::mem::take(&mut cur), next_direct_child));
            }
            next_direct_child = true;
        } else if ch.is_whitespace() {
            if !cur.is_empty() {
                tokens.push((std::mem::take(&mut cur), next_direct_child));
                next_direct_child = false;
            }
        } else {
            cur.push(ch);
        }
    }
    if !cur.is_empty() {
        tokens.push((cur, next_direct_child));
    }
    if tokens.is_empty() || tokens.len() > MAX_SELECTOR_PARTS {
        return None;
    }

    for (tok, direct_child) in tokens {
        let simple = parse_simple_selector(&tok, direct_child, &mut specificity)?;
        parts.push(simple);
    }

    Some(Selector { parts, specificity })
}

fn parse_simple_selector(
    token: &str,
    direct_child_of_prev: bool,
    spec: &mut Specificity,
) -> Option<SimpleSelector> {
    let mut tag: Option<String> = None;
    let mut id: Option<String> = None;
    let mut classes: Vec<String> = Vec::new();

    let mut chars = token.char_indices().peekable();
    let mut mode = 0u8; // 0=tag, 1=class, 2=id
    let mut start = 0usize;

    let flush = |mode: u8,
                 seg: &str,
                 tag: &mut Option<String>,
                 id: &mut Option<String>,
                 classes: &mut Vec<String>,
                 spec: &mut Specificity|
     -> bool {
        if seg.is_empty() {
            return mode == 0;
        }
        match mode {
            0 => {
                if seg == "*" {
                    *tag = Some("*".to_string());
                } else {
                    *tag = Some(seg.to_ascii_lowercase());
                    spec.tags = spec.tags.saturating_add(1);
                }
            }
            1 => {
                classes.push(seg.to_string());
                spec.classes = spec.classes.saturating_add(1);
            }
            2 => {
                *id = Some(seg.to_string());
                spec.ids = spec.ids.saturating_add(1);
            }
            _ => return false,
        }
        true
    };

    while let Some((idx, ch)) = chars.next() {
        if ch == '.' || ch == '#' {
            if !flush(mode, &token[start..idx], &mut tag, &mut id, &mut classes, spec) {
                return None;
            }
            mode = if ch == '.' { 1 } else { 2 };
            start = idx + 1;
        }
    }
    if !flush(mode, &token[start..], &mut tag, &mut id, &mut classes, spec) {
        return None;
    }

    if tag.is_none() && id.is_none() && classes.is_empty() {
        return None;
    }

    Some(SimpleSelector {
        tag,
        id,
        classes,
        direct_child_of_prev,
    })
}

/// Match a parsed selector against an element stack (last element = target element).
pub fn selector_matches(selector: &Selector, stack: &[ElementNode]) -> bool {
    if stack.is_empty() {
        return false;
    }
    let last = stack.len() - 1;
    selector_matches_with(selector, &stack[..last], &stack[last], |n| n)
}

/// Match a parsed selector against `ancestors` + `target` without cloning the ancestor stack.
pub fn selector_matches_with<T>(
    selector: &Selector,
    ancestors: &[T],
    target: &ElementNode,
    node_of: impl Fn(&T) -> &ElementNode,
) -> bool {
    if selector.parts.is_empty() {
        return false;
    }
    let last_part = selector.parts.len() - 1;
    if !target.matches_simple(&selector.parts[last_part]) {
        return false;
    }
    if last_part == 0 {
        return true;
    }
    match_ancestors_with(&selector.parts, last_part, ancestors, ancestors.len(), &node_of)
}

fn match_ancestors_with<T>(
    parts: &[SimpleSelector],
    part_idx: usize,
    ancestors: &[T],
    ancestor_len: usize,
    node_of: &impl Fn(&T) -> &ElementNode,
) -> bool {
    if part_idx == 0 {
        return true;
    }
    if ancestor_len == 0 {
        return false;
    }
    let prev_part_idx = part_idx - 1;
    let require_direct_child = parts[part_idx].direct_child_of_prev;
    if require_direct_child {
        let parent_idx = ancestor_len - 1;
        node_of(&ancestors[parent_idx]).matches_simple(&parts[prev_part_idx])
            && match_ancestors_with(parts, prev_part_idx, ancestors, parent_idx, node_of)
    } else {
        for cand in (0..ancestor_len).rev() {
            if node_of(&ancestors[cand]).matches_simple(&parts[prev_part_idx])
                && match_ancestors_with(parts, prev_part_idx, ancestors, cand, node_of)
            {
                return true;
            }
        }
        false
    }
}

/// Indexed CSS rule collection keyed by right-most simple selector (`#id`, `.class`, `tag`, `*`).
///
/// Preserves exact CSS cascade semantics (specificity, source order, `!important`, inline styles)
/// while reducing per-element matching from O(rules) to O(bucket_size).
#[derive(Debug, Clone, Default)]
pub struct CssRuleIndex {
    rules: Vec<CssStyleRule>,
    by_id: HashMap<String, Vec<usize>>,
    by_class: HashMap<String, Vec<usize>>,
    by_tag: HashMap<String, Vec<usize>>,
    universal: Vec<usize>,
}

impl CssRuleIndex {
    pub fn new() -> Self {
        Self::default()
    }

    pub fn with_capacity(cap: usize) -> Self {
        Self {
            rules: Vec::with_capacity(cap),
            by_id: HashMap::new(),
            by_class: HashMap::new(),
            by_tag: HashMap::new(),
            universal: Vec::new(),
        }
    }

    #[inline]
    pub fn len(&self) -> usize {
        self.rules.len()
    }

    #[inline]
    pub fn is_empty(&self) -> bool {
        self.rules.is_empty()
    }

    #[inline]
    pub fn next_order(&self) -> u32 {
        self.rules
            .last()
            .map(|r| r.order.saturating_add(1))
            .unwrap_or(0)
    }

    pub fn push(&mut self, rule: CssStyleRule) {
        let idx = self.rules.len();
        if let Some(last) = rule.selector.parts.last() {
            if let Some(ref id) = last.id {
                self.by_id.entry(id.clone()).or_default().push(idx);
            } else if !last.classes.is_empty() {
                // Index under the smallest existing class bucket; lookup checks every class on target.
                let key = last
                    .classes
                    .iter()
                    .min_by_key(|c| self.by_class.get(c.as_str()).map_or(0, Vec::len))
                    .expect("non-empty classes");
                self.by_class.entry(key.clone()).or_default().push(idx);
            } else if let Some(ref tag) = last.tag {
                if tag != "*" {
                    self.by_tag.entry(tag.clone()).or_default().push(idx);
                } else {
                    self.universal.push(idx);
                }
            } else {
                self.universal.push(idx);
            }
        }
        self.rules.push(rule);
    }

    #[inline]
    fn for_each_candidate(&self, target: &ElementNode, mut visit: impl FnMut(&CssStyleRule)) {
        if let Some(ref id) = target.id {
            if let Some(bucket) = self.by_id.get(id.as_str()) {
                for &idx in bucket {
                    visit(&self.rules[idx]);
                }
            }
        }
        for cls in &target.classes {
            if let Some(bucket) = self.by_class.get(cls.as_str()) {
                for &idx in bucket {
                    visit(&self.rules[idx]);
                }
            }
        }
        if let Some(bucket) = self.by_tag.get(target.tag.as_str()) {
            for &idx in bucket {
                visit(&self.rules[idx]);
            }
        }
        for &idx in &self.universal {
            visit(&self.rules[idx]);
        }
    }

    pub fn resolve_element_style(
        &self,
        stack: &[ElementNode],
        inline_style: Option<&str>,
        parent: &ComputedStyle,
        doc_direction: WritingDirection,
    ) -> ComputedStyle {
        let Some((target, ancestors)) = stack.split_last() else {
            return resolve_element_style_candidates(
                inline_style,
                parent,
                doc_direction,
                |_apply| {},
            );
        };
        self.resolve_element_style_with(ancestors, target, |n| n, inline_style, parent, doc_direction)
    }

    pub fn resolve_element_style_with<T>(
        &self,
        ancestors: &[T],
        target: &ElementNode,
        node_of: impl Fn(&T) -> &ElementNode,
        inline_style: Option<&str>,
        parent: &ComputedStyle,
        doc_direction: WritingDirection,
    ) -> ComputedStyle {
        resolve_element_style_candidates(inline_style, parent, doc_direction, |apply| {
            self.for_each_candidate(target, |rule| {
                if selector_matches_with(&rule.selector, ancestors, target, &node_of) {
                    apply(&rule.declarations, false, rule.selector.specificity, rule.order);
                }
            });
        })
    }
}

pub fn parse_declaration_list(raw: &str) -> Vec<Declaration> {
    let mut out = Vec::new();
    for part in raw.split(';') {
        let Some((k, v)) = part.split_once(':') else {
            continue;
        };
        let prop = k.trim().to_ascii_lowercase();
        if prop.is_empty() {
            continue;
        }
        let v_trim = v.trim();
        let (val, important) = strip_important(v_trim);
        if val.is_empty() {
            continue;
        }
        out.push(Declaration {
            property: prop,
            value: val.to_string(),
            important,
        });
    }
    out
}

fn strip_important(v: &str) -> (&str, bool) {
    let lower = v.to_ascii_lowercase();
    if let Some(idx) = lower.rfind("!important") {
        (v[..idx].trim(), true)
    } else {
        (v.trim(), false)
    }
}

/// Priority tuple for CSS cascade resolution: `(important, is_inline, specificity, source_order)`.
#[derive(Debug, Clone, Copy, PartialEq, Eq, PartialOrd, Ord, Default)]
struct CascadePriority {
    important: bool,
    is_inline: bool,
    specificity: Specificity,
    order: u32,
}

#[derive(Debug, Clone)]
struct Cascaded<T> {
    value: Option<T>,
    prio: CascadePriority,
}

impl<T> Default for Cascaded<T> {
    fn default() -> Self {
        Self {
            value: None,
            prio: CascadePriority::default(),
        }
    }
}

impl<T> Cascaded<T> {
    fn set(&mut self, val: T, prio: CascadePriority) {
        if self.value.is_none() || prio >= self.prio {
            self.value = Some(val);
            self.prio = prio;
        }
    }
}

/// Fully resolved computed style for an HTML element node.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct ComputedStyle {
    // Inherited properties
    /// Computed font size relative to root `1.0` * 100 (e.g. `120` = `1.2em` of root).
    pub font_size_x100: u16,
    pub font_size_explicit: bool,
    pub font_weight: Option<u16>,
    pub font_style_italic: Option<bool>,
    pub font_family_kind: FontFamilyKind,
    pub font_family_name: Option<String>,
    pub font_family_explicit: bool,
    pub line_height: CssLength,
    pub text_align: Option<TextAlign>,
    pub text_indent: CssLength,
    pub direction: WritingDirection,
    pub direction_explicit: bool,
    pub color_argb: u32,
    pub text_decoration: Option<u8>, // bit 0 = underline, bit 1 = strike, 0 = explicit none
    pub small_caps: Option<bool>,
    pub text_transform: Option<TextTransform>,
    pub break_inside_avoid: bool,
    pub orphans: Option<u8>,
    pub widows: Option<u8>,
    pub custom_props: Option<Box<HashMap<String, String>>>,

    // Visibility (content-affecting)
    pub display_none: bool,
    pub force_break_before: bool,
    pub force_break_after: bool,
    pub visibility_hidden: bool,

    // Non-inherited box properties
    pub margin_top: CssLength,
    pub margin_bottom: CssLength,
    pub margin_left: CssLength,
    pub margin_right: CssLength,
    pub margin_start: CssLength,
    pub margin_end: CssLength,
    pub padding_top: CssLength,
    pub padding_bottom: CssLength,
    pub padding_left: CssLength,
    pub padding_right: CssLength,
    pub padding_start: CssLength,
    pub padding_end: CssLength,
    pub width: CssLength,
    pub max_width: CssLength,
    pub height: CssLength,
    pub max_height: CssLength,
    pub border_width_px_x100: u16,
    pub border_style: BorderStyleKind,
    pub border_color_argb: u32,
    pub background_color_argb: u32,

    // Unsupported material layout flags matched on THIS element
    pub unsupported_flags: u32,
}

impl Default for ComputedStyle {
    fn default() -> Self {
        Self {
            font_size_x100: 100,
            font_size_explicit: false,
            font_weight: None,
            font_style_italic: None,
            font_family_kind: FontFamilyKind::Inherit,
            font_family_name: None,
            font_family_explicit: false,
            line_height: CssLength::absent(),
            text_align: None,
            text_indent: CssLength::absent(),
            direction: WritingDirection::Inherit,
            direction_explicit: false,
            color_argb: 0,
            text_decoration: None,
            small_caps: None,
            text_transform: None,
            break_inside_avoid: false,
            orphans: None,
            widows: None,
            custom_props: None,
            display_none: false,
            force_break_before: false,
            force_break_after: false,
            visibility_hidden: false,
            margin_top: CssLength::absent(),
            margin_bottom: CssLength::absent(),
            margin_left: CssLength::absent(),
            margin_right: CssLength::absent(),
            margin_start: CssLength::absent(),
            margin_end: CssLength::absent(),
            padding_top: CssLength::absent(),
            padding_bottom: CssLength::absent(),
            padding_left: CssLength::absent(),
            padding_right: CssLength::absent(),
            padding_start: CssLength::absent(),
            padding_end: CssLength::absent(),
            width: CssLength::absent(),
            max_width: CssLength::absent(),
            height: CssLength::absent(),
            max_height: CssLength::absent(),
            border_width_px_x100: 0,
            border_style: BorderStyleKind::None,
            border_color_argb: 0,
            background_color_argb: 0,
            unsupported_flags: 0,
        }
    }
}

impl ComputedStyle {
    /// True if horizontal margins are both `auto` (classic CSS block centering).
    pub fn is_horizontally_centered_by_margin(&self) -> bool {
        (self.margin_left.unit == CssLengthUnit::Auto
            && self.margin_right.unit == CssLengthUnit::Auto)
            || (self.margin_start.unit == CssLengthUnit::Auto
                && self.margin_end.unit == CssLengthUnit::Auto)
    }

    /// Logical start margin resolved against `direction`.
    pub fn effective_margin_start(&self, dir: WritingDirection) -> CssLength {
        if self.margin_start.is_present() {
            self.margin_start
        } else if dir.is_rtl() {
            self.margin_right
        } else {
            self.margin_left
        }
    }

    /// Logical end margin resolved against `direction`.
    pub fn effective_margin_end(&self, dir: WritingDirection) -> CssLength {
        if self.margin_end.is_present() {
            self.margin_end
        } else if dir.is_rtl() {
            self.margin_left
        } else {
            self.margin_right
        }
    }

    /// Logical start padding resolved against `direction`.
    pub fn effective_padding_start(&self, dir: WritingDirection) -> CssLength {
        if self.padding_start.is_present() {
            self.padding_start
        } else if dir.is_rtl() {
            self.padding_right
        } else {
            self.padding_left
        }
    }

    /// Logical end padding resolved against `direction`.
    pub fn effective_padding_end(&self, dir: WritingDirection) -> CssLength {
        if self.padding_end.is_present() {
            self.padding_end
        } else if dir.is_rtl() {
            self.padding_left
        } else {
            self.padding_right
        }
    }

    pub fn has_nonzero_horizontal_padding(&self) -> bool {
        is_nonzero_length(self.padding_left)
            || is_nonzero_length(self.padding_right)
            || is_nonzero_length(self.padding_start)
            || is_nonzero_length(self.padding_end)
    }

    pub fn has_box_cues(&self) -> bool {
        self.width.is_present()
            || self.max_width.is_present()
            || self.border_style != BorderStyleKind::None
            || self.background_color_argb != 0
            || is_nonzero_length(self.padding_top)
            || is_nonzero_length(self.padding_bottom)
            || self.has_nonzero_horizontal_padding()
            || self.is_horizontally_centered_by_margin()
    }
}

fn is_nonzero_length(len: CssLength) -> bool {
    matches!(
        len.unit,
        CssLengthUnit::Px | CssLengthUnit::Em | CssLengthUnit::Rem | CssLengthUnit::Percent
    ) && len.value_x100 > 0
}

#[derive(Debug, Clone, Copy)]
enum RawAlign {
    Left,
    Right,
    Start,
    End,
    Center,
    Justify,
}

#[derive(Debug, Clone, Copy)]
enum RawFontSize {
    ScaleX100(u16), // relative to parent (em, %, keywords)
    RootScaleX100(u16), // relative to root (rem, px/16)
}

/// Resolve the computed style for the top element of `stack` given the chapter's stylesheet rules,
/// optional inline `style` attribute, and the parent's `ComputedStyle`.
pub fn resolve_element_style(
    rules: &[CssStyleRule],
    stack: &[ElementNode],
    inline_style: Option<&str>,
    parent: &ComputedStyle,
    doc_direction: WritingDirection,
) -> ComputedStyle {
    resolve_element_style_candidates(inline_style, parent, doc_direction, |apply| {
        for rule in rules {
            if selector_matches(&rule.selector, stack) {
                apply(&rule.declarations, false, rule.selector.specificity, rule.order);
            }
        }
    })
}

fn resolve_element_style_candidates(
    inline_style: Option<&str>,
    parent: &ComputedStyle,
    doc_direction: WritingDirection,
    match_rules: impl FnOnce(&mut dyn FnMut(&[Declaration], bool, Specificity, u32)),
) -> ComputedStyle {
    let mut font_size = Cascaded::<RawFontSize>::default();
    let mut font_weight = Cascaded::<u16>::default();
    let mut font_style_italic = Cascaded::<bool>::default();
    let mut font_family = Cascaded::<(FontFamilyKind, Option<String>)>::default();
    let mut line_height = Cascaded::<CssLength>::default();
    let mut raw_align = Cascaded::<RawAlign>::default();
    let mut text_indent = Cascaded::<CssLength>::default();
    let mut direction = Cascaded::<WritingDirection>::default();
    let mut color_argb = Cascaded::<u32>::default();
    let mut text_decoration = Cascaded::<u8>::default();
    let mut small_caps = Cascaded::<bool>::default();
    let mut text_transform = Cascaded::<TextTransform>::default();
    let mut break_inside_avoid = Cascaded::<bool>::default();
    let mut orphans = Cascaded::<u8>::default();
    let mut widows = Cascaded::<u8>::default();
    let mut custom_props_cascaded: Option<HashMap<String, Cascaded<String>>> = None;
    let mut deferred_var_decls: Option<Vec<(String, String, CascadePriority)>> = None;
    let mut display_none = Cascaded::<bool>::default();
    let mut break_before = Cascaded::<bool>::default();
    let mut break_after = Cascaded::<bool>::default();
    let mut visibility_hidden = Cascaded::<bool>::default();

    let mut margin_top = Cascaded::<CssLength>::default();
    let mut margin_bottom = Cascaded::<CssLength>::default();
    let mut margin_left = Cascaded::<CssLength>::default();
    let mut margin_right = Cascaded::<CssLength>::default();
    let mut margin_start = Cascaded::<CssLength>::default();
    let mut margin_end = Cascaded::<CssLength>::default();

    let mut padding_top = Cascaded::<CssLength>::default();
    let mut padding_bottom = Cascaded::<CssLength>::default();
    let mut padding_left = Cascaded::<CssLength>::default();
    let mut padding_right = Cascaded::<CssLength>::default();
    let mut padding_start = Cascaded::<CssLength>::default();
    let mut padding_end = Cascaded::<CssLength>::default();

    let mut width = Cascaded::<CssLength>::default();
    let mut max_width = Cascaded::<CssLength>::default();
    let mut height = Cascaded::<CssLength>::default();
    let mut max_height = Cascaded::<CssLength>::default();

    let mut border_width = Cascaded::<u16>::default();
    let mut border_style = Cascaded::<BorderStyleKind>::default();
    let mut border_color = Cascaded::<u32>::default();
    let mut bg_color = Cascaded::<u32>::default();

    let mut unsupported_flags = 0u32;

    let mut apply_single_decl = |prop: &str, raw_val: &str, prio: CascadePriority| {
        let val_lower = raw_val.trim().to_ascii_lowercase();
        match prop {
                "font-size" => {
                    if let Some(fs) = parse_font_size(&val_lower) {
                        font_size.set(fs, prio);
                    }
                }
                "font-weight" => {
                    if let Some(fw) = parse_font_weight(&val_lower, parent.font_weight.unwrap_or(400)) {
                        font_weight.set(fw, prio);
                    }
                }
                "font-style" => match val_lower.as_str() {
                    "italic" | "oblique" => font_style_italic.set(true, prio),
                    "normal" => font_style_italic.set(false, prio),
                    _ => {}
                },
                "font-family" => {
                    if let Some(parsed_ff) = parse_font_family(raw_val) {
                        font_family.set(parsed_ff, prio);
                    }
                }
                "line-height" => {
                    if let Some(lh) = parse_line_height(&val_lower) {
                        line_height.set(lh, prio);
                    }
                }
                "text-align" => match val_lower.as_str() {
                    "left" => raw_align.set(RawAlign::Left, prio),
                    "right" => raw_align.set(RawAlign::Right, prio),
                    "start" => raw_align.set(RawAlign::Start, prio),
                    "end" => raw_align.set(RawAlign::End, prio),
                    "center" => raw_align.set(RawAlign::Center, prio),
                    "justify" => raw_align.set(RawAlign::Justify, prio),
                    _ => {}
                },
                "text-indent" => {
                    if let Some(len) = parse_css_length(&val_lower, false) {
                        text_indent.set(len, prio);
                    }
                }
                "direction" => match val_lower.as_str() {
                    "rtl" => direction.set(WritingDirection::Rtl, prio),
                    "ltr" => direction.set(WritingDirection::Ltr, prio),
                    _ => {}
                },
                "writing-mode" | "-webkit-writing-mode" | "-epub-writing-mode" => {
                    if val_lower.contains("vertical-rl") || val_lower == "tb-rl" {
                        direction.set(WritingDirection::VerticalRl, prio);
                    } else if val_lower.contains("vertical-lr") || val_lower == "tb-lr" {
                        direction.set(WritingDirection::VerticalLr, prio);
                    }
                }
                "color" => {
                    if let Some(c) = parse_css_color(&val_lower) {
                        color_argb.set(c, prio);
                    }
                }
                "text-decoration" | "text-decoration-line" => {
                    if val_lower == "none" {
                        text_decoration.set(0, prio);
                    } else {
                        let mut bits = 0u8;
                        if val_lower.contains("underline") {
                            bits |= 1;
                        }
                        if val_lower.contains("line-through") {
                            bits |= 2;
                        }
                        if bits != 0 {
                            text_decoration.set(bits, prio);
                        }
                    }
                }
                "break-before" | "page-break-before" | "break-after" | "page-break-after" => {
                    let forced = match val_lower.as_str() {
                        "always" | "page" | "left" | "right" | "recto" | "verso" => true,
                        "auto" | "avoid" | "avoid-page" | "initial" | "unset" => false,
                        _ => return,
                    };
                    if prop.ends_with("before") {
                        break_before.set(forced, prio);
                    } else {
                        break_after.set(forced, prio);
                    }
                }
                "break-inside" | "page-break-inside" => match val_lower.as_str() {
                    "avoid" | "avoid-page" => break_inside_avoid.set(true, prio),
                    "auto" | "initial" | "unset" => break_inside_avoid.set(false, prio),
                    _ => {}
                },
                "orphans" => {
                    if let Ok(n) = val_lower.parse::<u8>() {
                        orphans.set(n.clamp(1, 20), prio);
                    }
                }
                "widows" => {
                    if let Ok(n) = val_lower.parse::<u8>() {
                        widows.set(n.clamp(1, 20), prio);
                    }
                }
                "font-variant" | "font-variant-caps" => {
                    if val_lower.contains("small-caps") {
                        small_caps.set(true, prio);
                    } else if val_lower == "normal" || val_lower == "none" {
                        small_caps.set(false, prio);
                    }
                }
                "text-transform" => match val_lower.as_str() {
                    "uppercase" => text_transform.set(TextTransform::Uppercase, prio),
                    "lowercase" => text_transform.set(TextTransform::Lowercase, prio),
                    "capitalize" => text_transform.set(TextTransform::Capitalize, prio),
                    "none" | "initial" | "unset" => text_transform.set(TextTransform::None, prio),
                    _ => {}
                },
                "display" => {
                    if val_lower == "none" {
                        display_none.set(true, prio);
                    } else {
                        display_none.set(false, prio);
                        if matches!(
                            val_lower.as_str(),
                            "grid" | "inline-grid" | "flex" | "inline-flex"
                        ) {
                            unsupported_flags |= unsupported_layout_flags::GRID_OR_FLEX;
                        }
                    }
                }
                "visibility" => {
                    if val_lower == "hidden" || val_lower == "collapse" {
                        visibility_hidden.set(true, prio);
                    } else if val_lower == "visible" {
                        visibility_hidden.set(false, prio);
                    }
                }
                "position" => {
                    if matches!(val_lower.as_str(), "fixed" | "absolute") {
                        unsupported_flags |= unsupported_layout_flags::POSITION_ABSOLUTE_OR_FIXED;
                    }
                }
                "float" => {
                    if matches!(val_lower.as_str(), "left" | "right") {
                        unsupported_flags |= unsupported_layout_flags::COMPLEX_FLOAT;
                    }
                }
                "column-count" | "columns" | "-webkit-column-count" => {
                    if val_lower != "auto" && val_lower != "1" {
                        unsupported_flags |= unsupported_layout_flags::MULTI_COLUMN;
                    }
                }
                "transform" => {
                    if val_lower != "none" && !val_lower.is_empty() {
                        unsupported_flags |= unsupported_layout_flags::TRANSFORM;
                    }
                }
                "margin" => {
                    if let Some([t, r, b, l]) = parse_four_sided_lengths(&val_lower, true) {
                        margin_top.set(t, prio);
                        margin_right.set(r, prio);
                        margin_bottom.set(b, prio);
                        margin_left.set(l, prio);
                    }
                }
                "margin-top" | "margin-block-start" => {
                    if let Some(len) = parse_css_length(&val_lower, true) {
                        margin_top.set(len, prio);
                    }
                }
                "margin-bottom" | "margin-block-end" => {
                    if let Some(len) = parse_css_length(&val_lower, true) {
                        margin_bottom.set(len, prio);
                    }
                }
                "margin-left" => {
                    if let Some(len) = parse_css_length(&val_lower, true) {
                        margin_left.set(len, prio);
                    }
                }
                "margin-right" => {
                    if let Some(len) = parse_css_length(&val_lower, true) {
                        margin_right.set(len, prio);
                    }
                }
                "margin-inline-start" => {
                    if let Some(len) = parse_css_length(&val_lower, true) {
                        margin_start.set(len, prio);
                    }
                }
                "margin-inline-end" => {
                    if let Some(len) = parse_css_length(&val_lower, true) {
                        margin_end.set(len, prio);
                    }
                }
                "padding" => {
                    if let Some([t, r, b, l]) = parse_four_sided_lengths(&val_lower, false) {
                        padding_top.set(t, prio);
                        padding_right.set(r, prio);
                        padding_bottom.set(b, prio);
                        padding_left.set(l, prio);
                    }
                }
                "padding-top" | "padding-block-start" => {
                    if let Some(len) = parse_css_length(&val_lower, false) {
                        padding_top.set(len, prio);
                    }
                }
                "padding-bottom" | "padding-block-end" => {
                    if let Some(len) = parse_css_length(&val_lower, false) {
                        padding_bottom.set(len, prio);
                    }
                }
                "padding-left" => {
                    if let Some(len) = parse_css_length(&val_lower, false) {
                        padding_left.set(len, prio);
                    }
                }
                "padding-right" => {
                    if let Some(len) = parse_css_length(&val_lower, false) {
                        padding_right.set(len, prio);
                    }
                }
                "padding-inline-start" => {
                    if let Some(len) = parse_css_length(&val_lower, false) {
                        padding_start.set(len, prio);
                    }
                }
                "padding-inline-end" => {
                    if let Some(len) = parse_css_length(&val_lower, false) {
                        padding_end.set(len, prio);
                    }
                }
                "width" => {
                    if let Some(len) = parse_css_length(&val_lower, true) {
                        width.set(len, prio);
                    }
                }
                "max-width" => {
                    if val_lower == "none" {
                        max_width.set(CssLength::absent(), prio);
                    } else if let Some(len) = parse_css_length(&val_lower, true) {
                        max_width.set(len, prio);
                    }
                }
                "height" => {
                    if let Some(len) = parse_css_length(&val_lower, true) {
                        height.set(len, prio);
                    }
                }
                "max-height" => {
                    if val_lower == "none" {
                        max_height.set(CssLength::absent(), prio);
                    } else if let Some(len) = parse_css_length(&val_lower, true) {
                        max_height.set(len, prio);
                    }
                }
                "border" | "border-left" | "border-top" | "border-bottom" | "border-right" => {
                    let (bw, bs, bc) = parse_border_shorthand(&val_lower);
                    if let Some(w) = bw {
                        border_width.set(w, prio);
                    }
                    if let Some(s) = bs {
                        border_style.set(s, prio);
                    }
                    if let Some(c) = bc {
                        border_color.set(c, prio);
                    }
                }
                "border-width" => {
                    if let Some(w) = parse_border_width_px_x100(&val_lower) {
                        border_width.set(w, prio);
                    }
                }
                "border-style" => {
                    if let Some(s) = parse_border_style(&val_lower) {
                        border_style.set(s, prio);
                    }
                }
                "border-color" => {
                    if let Some(c) = parse_css_color(&val_lower) {
                        border_color.set(c, prio);
                    }
                }
                "background-color" | "background" => {
                    if val_lower == "none" || val_lower == "transparent" {
                        bg_color.set(0, prio);
                    } else {
                        for tok in val_lower.split_whitespace() {
                            if let Some(c) = parse_css_color(tok) {
                                bg_color.set(c, prio);
                                break;
                            }
                        }
                    }
                }
                _ => {}
            }
    };

    let mut apply_decls = |decls: &[Declaration], is_inline: bool, spec: Specificity, order: u32| {
        for d in decls {
            let prio = CascadePriority {
                important: d.important,
                is_inline,
                specificity: spec,
                order,
            };
            if d.property.starts_with("--") {
                custom_props_cascaded
                    .get_or_insert_with(HashMap::new)
                    .entry(d.property.clone())
                    .or_default()
                    .set(d.value.trim().to_string(), prio);
            } else if d.value.contains("var(") || d.value.contains("VAR(") {
                deferred_var_decls
                    .get_or_insert_with(Vec::new)
                    .push((d.property.clone(), d.value.clone(), prio));
            } else {
                apply_single_decl(d.property.as_str(), d.value.as_str(), prio);
            }
        }
    };

    match_rules(&mut apply_decls);

    if let Some(inline) = inline_style {
        let inline_decls = parse_declaration_list(inline);
        if !inline_decls.is_empty() {
            apply_decls(&inline_decls, true, Specificity::default(), u32::MAX);
        }
    }

    // Merge inherited custom properties (`--*`) with locally declared ones (if any).
    let merged_custom_props: Option<Box<HashMap<String, String>>> = match custom_props_cascaded {
        Some(local) => {
            let mut map = parent
                .custom_props
                .as_deref()
                .cloned()
                .unwrap_or_default();
            for (k, v) in local {
                if let Some(val) = v.value {
                    if map.len() < 128 || map.contains_key(&k) {
                        map.insert(k, val);
                    }
                }
            }
            if map.is_empty() {
                None
            } else {
                Some(Box::new(map))
            }
        }
        None => parent.custom_props.clone(),
    };

    if let Some(deferred) = deferred_var_decls {
        let lookup = merged_custom_props.as_deref();
        for (prop, raw_val, prio) in deferred {
            let resolved = resolve_css_vars(&raw_val, lookup, 0);
            if !resolved.is_empty() {
                apply_single_decl(prop.as_str(), resolved.as_str(), prio);
            }
        }
    }

    // Resolve inherited direction first so logical alignment (`left`/`right` vs `start`/`end`) is accurate.
    let eff_dir = direction
        .value
        .unwrap_or(if parent.direction != WritingDirection::Inherit {
            parent.direction
        } else {
            doc_direction
        });

    let resolved_align = match raw_align.value {
        Some(RawAlign::Center) => Some(TextAlign::Center),
        Some(RawAlign::Justify) => Some(TextAlign::Justify),
        Some(RawAlign::Start) => Some(TextAlign::Start),
        Some(RawAlign::End) => Some(TextAlign::End),
        Some(RawAlign::Left) => Some(if eff_dir.is_rtl() {
            TextAlign::End
        } else {
            TextAlign::Start
        }),
        Some(RawAlign::Right) => Some(if eff_dir.is_rtl() {
            TextAlign::Start
        } else {
            TextAlign::End
        }),
        None => parent.text_align,
    };

    // Resolve font-size once in Rust multiplicatively against parent (clamped 50..=400 -> 0.5x..4.0x).
    let (resolved_font_size, font_size_explicit) = match font_size.value {
        Some(RawFontSize::ScaleX100(scale)) => {
            let computed = ((parent.font_size_x100 as u32 * scale as u32) + 50) / 100;
            (computed.clamp(50, 400) as u16, true)
        }
        Some(RawFontSize::RootScaleX100(scale)) => (scale.clamp(50, 400), true),
        None => (parent.font_size_x100, parent.font_size_explicit),
    };

    let mut resolved_border_style = border_style.value.unwrap_or(BorderStyleKind::None);
    let mut resolved_border_width = border_width.value.unwrap_or(0);
    if resolved_border_style != BorderStyleKind::None && resolved_border_width == 0 {
        resolved_border_width = 100; // default 1px when style is solid/dashed/dotted
    }
    if resolved_border_width == 0 {
        resolved_border_style = BorderStyleKind::None;
    }

    let (resolved_ff_kind, resolved_ff_name, ff_explicit) = match font_family.value {
        Some((kind, name)) => (kind, name, true),
        None => (
            parent.font_family_kind,
            parent.font_family_name.clone(),
            parent.font_family_explicit,
        ),
    };

    ComputedStyle {
        font_size_x100: resolved_font_size,
        font_size_explicit,
        font_weight: font_weight.value.or(parent.font_weight),
        font_style_italic: font_style_italic.value.or(parent.font_style_italic),
        font_family_kind: resolved_ff_kind,
        font_family_name: resolved_ff_name,
        font_family_explicit: ff_explicit,
        line_height: if line_height.value.is_some() {
            line_height.value.unwrap()
        } else {
            parent.line_height
        },
        text_align: resolved_align,
        text_indent: if text_indent.value.is_some() {
            text_indent.value.unwrap()
        } else {
            parent.text_indent
        },
        direction: eff_dir,
        direction_explicit: direction.value.is_some() || parent.direction_explicit,
        color_argb: color_argb.value.unwrap_or(parent.color_argb),
        text_decoration: text_decoration.value.or(parent.text_decoration),
        small_caps: small_caps.value.or(parent.small_caps),
        text_transform: text_transform.value.or(parent.text_transform),
        break_inside_avoid: break_inside_avoid.value.unwrap_or(false),
        orphans: orphans.value.or(parent.orphans),
        widows: widows.value.or(parent.widows),
        custom_props: merged_custom_props,
        display_none: display_none.value.unwrap_or(false),
        force_break_before: break_before.value.unwrap_or(false),
        force_break_after: break_after.value.unwrap_or(false),
        visibility_hidden: visibility_hidden.value.unwrap_or(parent.visibility_hidden),
        margin_top: margin_top.value.unwrap_or_else(CssLength::absent),
        margin_bottom: margin_bottom.value.unwrap_or_else(CssLength::absent),
        margin_left: margin_left.value.unwrap_or_else(CssLength::absent),
        margin_right: margin_right.value.unwrap_or_else(CssLength::absent),
        margin_start: margin_start.value.unwrap_or_else(CssLength::absent),
        margin_end: margin_end.value.unwrap_or_else(CssLength::absent),
        padding_top: padding_top.value.unwrap_or_else(CssLength::absent),
        padding_bottom: padding_bottom.value.unwrap_or_else(CssLength::absent),
        padding_left: padding_left.value.unwrap_or_else(CssLength::absent),
        padding_right: padding_right.value.unwrap_or_else(CssLength::absent),
        padding_start: padding_start.value.unwrap_or_else(CssLength::absent),
        padding_end: padding_end.value.unwrap_or_else(CssLength::absent),
        width: width.value.unwrap_or_else(CssLength::absent),
        max_width: max_width.value.unwrap_or_else(CssLength::absent),
        height: height.value.unwrap_or_else(CssLength::absent),
        max_height: max_height.value.unwrap_or_else(CssLength::absent),
        border_width_px_x100: resolved_border_width,
        border_style: resolved_border_style,
        border_color_argb: border_color.value.unwrap_or(0),
        background_color_argb: bg_color.value.unwrap_or(0),
        unsupported_flags,
    }
}

fn parse_font_family(raw: &str) -> Option<(FontFamilyKind, Option<String>)> {
    let trimmed = raw.trim();
    if trimmed.is_empty() {
        return None;
    }
    let lower = trimmed.to_ascii_lowercase();
    if matches!(lower.as_str(), "inherit" | "initial" | "unset") {
        return Some((FontFamilyKind::Inherit, None));
    }

    let mut primary_name: Option<String> = None;
    let mut generic_kind = FontFamilyKind::Inherit;

    for part in trimmed.split(',') {
        let clean = part.trim().trim_matches('"').trim_matches('\'').trim();
        if clean.is_empty() {
            continue;
        }
        let clean_lower = clean.to_ascii_lowercase();
        let matched_generic = match clean_lower.as_str() {
            "serif" | "ui-serif" => Some(FontFamilyKind::Serif),
            "sans-serif" | "sans" | "system-ui" | "ui-sans-serif" | "-apple-system"
            | "blinkmacsystemfont" => Some(FontFamilyKind::SansSerif),
            "monospace" | "mono" | "ui-monospace" => Some(FontFamilyKind::Monospace),
            "cursive" => Some(FontFamilyKind::Cursive),
            "fantasy" => Some(FontFamilyKind::Fantasy),
            _ => None,
        };
        if let Some(kind) = matched_generic {
            if generic_kind == FontFamilyKind::Inherit {
                generic_kind = kind;
            }
        } else if primary_name.is_none() {
            primary_name = Some(clean.to_string());
        }
    }

    if generic_kind == FontFamilyKind::Inherit {
        if let Some(ref name) = primary_name {
            generic_kind = infer_generic_font_family(name);
        }
    }

    if generic_kind == FontFamilyKind::Inherit && primary_name.is_none() {
        None
    } else {
        Some((generic_kind, primary_name))
    }
}

fn infer_generic_font_family(name: &str) -> FontFamilyKind {
    let l = name.to_ascii_lowercase();
    if l.contains("mono")
        || l.contains("courier")
        || l.contains("consolas")
        || l.contains("menlo")
        || l.contains("monaco")
        || l.contains("code")
    {
        FontFamilyKind::Monospace
    } else if l.contains("cursive")
        || l.contains("script")
        || l.contains("comic")
        || l.contains("kaiti")
        || l.contains("kai")
    {
        FontFamilyKind::Cursive
    } else if l.contains("sans")
        || l.contains("helvetica")
        || l.contains("arial")
        || l.contains("verdana")
        || l.contains("roboto")
        || l.contains("calibri")
        || l.contains("futura")
        || l.contains("avenir")
        || l.contains("segoe")
        || l.contains("myriad")
        || l.contains("heiti")
        || l.contains("pingfang")
    {
        FontFamilyKind::SansSerif
    } else if l.contains("serif")
        || l.contains("georgia")
        || l.contains("times")
        || l.contains("palatino")
        || l.contains("garamond")
        || l.contains("baskerville")
        || l.contains("charter")
        || l.contains("literata")
        || l.contains("bookerly")
        || l.contains("minion")
        || l.contains("caslon")
        || l.contains("cambria")
        || l.contains("song")
    {
        FontFamilyKind::Serif
    } else {
        FontFamilyKind::Inherit
    }
}

fn parse_font_size(val: &str) -> Option<RawFontSize> {
    if let Some(inner) = strip_calc_wrapper(val) {
        if let Some((num, unit)) = eval_css_calc(inner) {
            if num <= 0.0 {
                return None;
            }
            return match unit {
                CalcUnit::Rem => Some(RawFontSize::RootScaleX100((num * 100.0).round().clamp(50.0, 400.0) as u16)),
                CalcUnit::Em => Some(RawFontSize::ScaleX100((num * 100.0).round().clamp(25.0, 400.0) as u16)),
                CalcUnit::Percent => Some(RawFontSize::ScaleX100(num.round().clamp(25.0, 400.0) as u16)),
                CalcUnit::Px => Some(RawFontSize::RootScaleX100(((num / 16.0) * 100.0).round().clamp(50.0, 400.0) as u16)),
                CalcUnit::None => None,
            };
        }
        return None;
    }
    match val {
        "xx-small" => return Some(RawFontSize::RootScaleX100(60)),
        "x-small" => return Some(RawFontSize::RootScaleX100(75)),
        "small" => return Some(RawFontSize::RootScaleX100(89)),
        "medium" => return Some(RawFontSize::RootScaleX100(100)),
        "large" => return Some(RawFontSize::RootScaleX100(120)),
        "x-large" => return Some(RawFontSize::RootScaleX100(150)),
        "xx-large" => return Some(RawFontSize::RootScaleX100(200)),
        "smaller" => return Some(RawFontSize::ScaleX100(85)),
        "larger" => return Some(RawFontSize::ScaleX100(120)),
        _ => {}
    }
    if let Some(num) = val.strip_suffix("rem") {
        let f = num.trim().parse::<f32>().ok()?;
        if f > 0.0 {
            return Some(RawFontSize::RootScaleX100((f * 100.0).round().clamp(50.0, 400.0) as u16));
        }
    } else if let Some(num) = val.strip_suffix("em") {
        let f = num.trim().parse::<f32>().ok()?;
        if f > 0.0 {
            return Some(RawFontSize::ScaleX100((f * 100.0).round().clamp(25.0, 400.0) as u16));
        }
    } else if let Some(num) = val.strip_suffix('%') {
        let f = num.trim().parse::<f32>().ok()?;
        if f > 0.0 {
            return Some(RawFontSize::ScaleX100(f.round().clamp(25.0, 400.0) as u16));
        }
    } else if let Some(num) = val.strip_suffix("px") {
        let f = num.trim().parse::<f32>().ok()?;
        if f > 0.0 {
            // Standard 16px root body assumption -> relative scale
            return Some(RawFontSize::RootScaleX100(((f / 16.0) * 100.0).round().clamp(50.0, 400.0) as u16));
        }
    } else if let Some(num) = val.strip_suffix("pt") {
        let f = num.trim().parse::<f32>().ok()?;
        if f > 0.0 {
            // 12pt == 16px
            return Some(RawFontSize::RootScaleX100(((f / 12.0) * 100.0).round().clamp(50.0, 400.0) as u16));
        }
    }
    None
}

fn parse_font_weight(val: &str, parent_weight: u16) -> Option<u16> {
    match val {
        "normal" => Some(400),
        "bold" => Some(700),
        "bolder" => Some((parent_weight + 200).min(900)),
        "lighter" => Some(parent_weight.saturating_sub(200).max(100)),
        other => other.parse::<u16>().ok().map(|n| n.clamp(100, 900)),
    }
}

fn parse_line_height(val: &str) -> Option<CssLength> {
    if val == "normal" {
        return Some(CssLength::normal());
    }
    if let Some(len) = parse_css_length(val, false) {
        return Some(len);
    }
    let f = val.parse::<f32>().ok()?;
    if f > 0.0 {
        Some(CssLength::new(
            CssLengthUnit::Unitless,
            (f * 100.0).round().clamp(60.0, 400.0) as i32,
        ))
    } else {
        None
    }
}

pub fn parse_css_length(val: &str, allow_auto: bool) -> Option<CssLength> {
    let v = val.trim();
    if v.is_empty() {
        return None;
    }
    if allow_auto && v == "auto" {
        return Some(CssLength::auto());
    }
    if let Some(inner) = strip_calc_wrapper(v) {
        let (num, unit) = eval_css_calc(inner)?;
        if num == 0.0 {
            return Some(CssLength::zero());
        }
        return match unit {
            CalcUnit::Px => Some(CssLength::new(CssLengthUnit::Px, (num * 100.0).round() as i32)),
            CalcUnit::Em => Some(CssLength::new(CssLengthUnit::Em, (num * 100.0).round() as i32)),
            CalcUnit::Rem => Some(CssLength::new(CssLengthUnit::Rem, (num * 100.0).round() as i32)),
            CalcUnit::Percent => Some(CssLength::new(CssLengthUnit::Percent, (num * 100.0).round() as i32)),
            CalcUnit::None => None,
        };
    }
    if v == "0" || v == "+0" || v == "-0" || v == "0px" || v == "0em" || v == "0rem" || v == "0%" || v == "0pt" {
        return Some(CssLength::zero());
    }
    if let Some(num) = v.strip_suffix("rem") {
        let f = num.trim().parse::<f32>().ok()?;
        if f == 0.0 {
            return Some(CssLength::zero());
        }
        return Some(CssLength::new(CssLengthUnit::Rem, (f * 100.0).round() as i32));
    }
    if let Some(num) = v.strip_suffix("em") {
        let f = num.trim().parse::<f32>().ok()?;
        if f == 0.0 {
            return Some(CssLength::zero());
        }
        return Some(CssLength::new(CssLengthUnit::Em, (f * 100.0).round() as i32));
    }
    if let Some(num) = v.strip_suffix("px") {
        let f = num.trim().parse::<f32>().ok()?;
        if f == 0.0 {
            return Some(CssLength::zero());
        }
        return Some(CssLength::new(CssLengthUnit::Px, (f * 100.0).round() as i32));
    }
    if let Some(num) = v.strip_suffix("pt") {
        let f = num.trim().parse::<f32>().ok()?;
        if f == 0.0 {
            return Some(CssLength::zero());
        }
        // 1pt = 4/3 CSS px
        return Some(CssLength::new(
            CssLengthUnit::Px,
            (f * (4.0 / 3.0) * 100.0).round() as i32,
        ));
    }
    if let Some(num) = v.strip_suffix('%') {
        let f = num.trim().parse::<f32>().ok()?;
        if f == 0.0 {
            return Some(CssLength::zero());
        }
        return Some(CssLength::new(CssLengthUnit::Percent, (f * 100.0).round() as i32));
    }
    None
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
enum CalcUnit {
    None,
    Px,
    Em,
    Rem,
    Percent,
}

fn strip_calc_wrapper(val: &str) -> Option<&str> {
    let trimmed = val.trim();
    if trimmed.len() > 6
        && trimmed[..5].eq_ignore_ascii_case("calc(")
        && trimmed.ends_with(')')
    {
        Some(&trimmed[5..trimmed.len() - 1])
    } else {
        None
    }
}

fn resolve_css_vars(
    input: &str,
    props: Option<&HashMap<String, String>>,
    depth: u8,
) -> String {
    if depth >= 8 || (!input.contains("var(") && !input.contains("VAR(")) {
        return input.to_string();
    }
    let bytes = input.as_bytes();
    let mut out = String::with_capacity(input.len());
    let mut i = 0usize;
    while i < bytes.len() {
        if i + 4 <= bytes.len() && input[i..i + 4].eq_ignore_ascii_case("var(") {
            // Find matching closing paren
            let start = i + 4;
            let mut paren = 1usize;
            let mut j = start;
            while j < bytes.len() && paren > 0 {
                match bytes[j] {
                    b'(' => paren += 1,
                    b')' => paren -= 1,
                    _ => {}
                }
                j += 1;
            }
            if paren == 0 {
                let inner = &input[start..j - 1];
                let (var_name, fallback) = match split_top_level_comma(inner) {
                    Some((name, fb)) => (name.trim(), Some(fb.trim())),
                    None => (inner.trim(), None),
                };
                if let Some(val) = props.and_then(|m| m.get(var_name)) {
                    out.push_str(&resolve_css_vars(val, props, depth + 1));
                } else if let Some(fb) = fallback {
                    out.push_str(&resolve_css_vars(fb, props, depth + 1));
                } else {
                    return String::new();
                }
                i = j;
                continue;
            }
        }
        let ch = input[i..].chars().next().unwrap();
        out.push(ch);
        i += ch.len_utf8();
    }
    out
}

fn split_top_level_comma(s: &str) -> Option<(&str, &str)> {
    let mut depth = 0usize;
    for (idx, b) in s.bytes().enumerate() {
        match b {
            b'(' => depth += 1,
            b')' => depth = depth.saturating_sub(1),
            b',' if depth == 0 => return Some((&s[..idx], &s[idx + 1..])),
            _ => {}
        }
    }
    None
}

struct CalcParser<'a> {
    src: &'a [u8],
    pos: usize,
    depth: u8,
}

impl<'a> CalcParser<'a> {
    fn skip_ws(&mut self) {
        while self.pos < self.src.len() && self.src[self.pos].is_ascii_whitespace() {
            self.pos += 1;
        }
    }

    fn parse_expr(&mut self) -> Option<(f32, CalcUnit)> {
        let mut lhs = self.parse_term()?;
        loop {
            self.skip_ws();
            if self.pos >= self.src.len() {
                break;
            }
            let op = self.src[self.pos];
            if op != b'+' && op != b'-' {
                break;
            }
            self.pos += 1;
            let rhs = self.parse_term()?;
            let unit = if lhs.1 == rhs.1 {
                lhs.1
            } else if lhs.0 == 0.0 {
                rhs.1
            } else if rhs.0 == 0.0 {
                lhs.1
            } else {
                return None;
            };
            let val = if op == b'+' { lhs.0 + rhs.0 } else { lhs.0 - rhs.0 };
            if !val.is_finite() {
                return None;
            }
            lhs = (val, unit);
        }
        Some(lhs)
    }

    fn parse_term(&mut self) -> Option<(f32, CalcUnit)> {
        let mut lhs = self.parse_factor()?;
        loop {
            self.skip_ws();
            if self.pos >= self.src.len() {
                break;
            }
            let op = self.src[self.pos];
            if op != b'*' && op != b'/' {
                break;
            }
            self.pos += 1;
            let rhs = self.parse_factor()?;
            if op == b'*' {
                let unit = match (lhs.1, rhs.1) {
                    (u, CalcUnit::None) | (CalcUnit::None, u) => u,
                    _ => return None,
                };
                let val = lhs.0 * rhs.0;
                if !val.is_finite() {
                    return None;
                }
                lhs = (val, unit);
            } else {
                if rhs.1 != CalcUnit::None || rhs.0 == 0.0 {
                    return None;
                }
                let val = lhs.0 / rhs.0;
                if !val.is_finite() {
                    return None;
                }
                lhs = (val, lhs.1);
            }
        }
        Some(lhs)
    }

    fn parse_factor(&mut self) -> Option<(f32, CalcUnit)> {
        self.skip_ws();
        if self.pos >= self.src.len() || self.depth >= 8 {
            return None;
        }
        if self.src[self.pos] == b'(' {
            self.pos += 1;
            self.depth += 1;
            let val = self.parse_expr()?;
            self.depth -= 1;
            self.skip_ws();
            if self.pos >= self.src.len() || self.src[self.pos] != b')' {
                return None;
            }
            self.pos += 1;
            return Some(val);
        }
        let start = self.pos;
        if self.src[self.pos] == b'+' || self.src[self.pos] == b'-' {
            self.pos += 1;
        }
        let num_start = self.pos;
        while self.pos < self.src.len()
            && (self.src[self.pos].is_ascii_digit() || self.src[self.pos] == b'.')
        {
            self.pos += 1;
        }
        if self.pos == num_start {
            return None;
        }
        let num_str = std::str::from_utf8(&self.src[start..self.pos]).ok()?;
        let mut num = num_str.parse::<f32>().ok()?;
        if !num.is_finite() {
            return None;
        }
        let unit_start = self.pos;
        while self.pos < self.src.len()
            && (self.src[self.pos].is_ascii_alphabetic() || self.src[self.pos] == b'%')
        {
            self.pos += 1;
        }
        let unit_str = std::str::from_utf8(&self.src[unit_start..self.pos])
            .ok()?
            .to_ascii_lowercase();
        let unit = match unit_str.as_str() {
            "" => CalcUnit::None,
            "px" => CalcUnit::Px,
            "pt" => {
                num *= 4.0 / 3.0;
                CalcUnit::Px
            }
            "em" => CalcUnit::Em,
            "rem" => CalcUnit::Rem,
            "%" => CalcUnit::Percent,
            _ => return None,
        };
        Some((num, unit))
    }
}

fn eval_css_calc(expr: &str) -> Option<(f32, CalcUnit)> {
    let mut parser = CalcParser {
        src: expr.as_bytes(),
        pos: 0,
        depth: 0,
    };
    let result = parser.parse_expr()?;
    parser.skip_ws();
    if parser.pos != parser.src.len() {
        return None;
    }
    Some(result)
}

fn parse_four_sided_lengths(val: &str, allow_auto: bool) -> Option<[CssLength; 4]> {
    let mut parsed = Vec::with_capacity(4);
    for tok in val.split_whitespace() {
        parsed.push(parse_css_length(tok, allow_auto)?);
        if parsed.len() > 4 {
            return None;
        }
    }
    match parsed.len() {
        1 => Some([parsed[0], parsed[0], parsed[0], parsed[0]]),
        2 => Some([parsed[0], parsed[1], parsed[0], parsed[1]]),
        3 => Some([parsed[0], parsed[1], parsed[2], parsed[1]]),
        4 => Some([parsed[0], parsed[1], parsed[2], parsed[3]]),
        _ => None,
    }
}

fn parse_border_style(val: &str) -> Option<BorderStyleKind> {
    match val {
        "none" | "hidden" => Some(BorderStyleKind::None),
        "solid" | "double" | "groove" | "ridge" | "inset" | "outset" => Some(BorderStyleKind::Solid),
        "dashed" => Some(BorderStyleKind::Dashed),
        "dotted" => Some(BorderStyleKind::Dotted),
        _ => None,
    }
}

fn parse_border_width_px_x100(val: &str) -> Option<u16> {
    match val {
        "thin" => Some(100),
        "medium" => Some(200),
        "thick" => Some(300),
        other => {
            let len = parse_css_length(other, false)?;
            match len.unit {
                CssLengthUnit::Zero => Some(0),
                CssLengthUnit::Px => Some(len.value_x100.clamp(0, 1200) as u16),
                CssLengthUnit::Em | CssLengthUnit::Rem => {
                    Some((len.value_x100 * 16).clamp(0, 1200) as u16)
                }
                _ => None,
            }
        }
    }
}

fn parse_border_shorthand(val: &str) -> (Option<u16>, Option<BorderStyleKind>, Option<u32>) {
    if val == "none" || val == "0" {
        return (Some(0), Some(BorderStyleKind::None), None);
    }
    let mut w = None;
    let mut s = None;
    let mut c = None;
    for tok in val.split_whitespace() {
        if s.is_none() {
            if let Some(bs) = parse_border_style(tok) {
                s = Some(bs);
                continue;
            }
        }
        if w.is_none() {
            if let Some(bw) = parse_border_width_px_x100(tok) {
                w = Some(bw);
                continue;
            }
        }
        if c.is_none() {
            if let Some(col) = parse_css_color(tok) {
                c = Some(col);
            }
        }
    }
    (w, s, c)
}

pub fn parse_css_color(raw: &str) -> Option<u32> {
    let v = raw.trim();
    if let Some(hex) = v.strip_prefix('#') {
        match hex.len() {
            3 => {
                let r = u8::from_str_radix(&hex[0..1], 16).ok()? * 17;
                let g = u8::from_str_radix(&hex[1..2], 16).ok()? * 17;
                let b = u8::from_str_radix(&hex[2..3], 16).ok()? * 17;
                return Some(0xFF00_0000 | ((r as u32) << 16) | ((g as u32) << 8) | (b as u32));
            }
            6 => {
                let rgb = u32::from_str_radix(hex, 16).ok()?;
                return Some(0xFF00_0000 | rgb);
            }
            _ => return None,
        }
    }
    if let Some(inner) = v.strip_prefix("rgb(").and_then(|s| s.strip_suffix(')')) {
        let parts: Vec<u8> = inner
            .split(',')
            .filter_map(|p| p.trim().parse::<u8>().ok())
            .collect();
        if parts.len() == 3 {
            return Some(
                0xFF00_0000
                    | ((parts[0] as u32) << 16)
                    | ((parts[1] as u32) << 8)
                    | (parts[2] as u32),
            );
        }
    }
    match v {
        "black" => Some(0xFF00_0000),
        "white" => Some(0xFFFF_FFFF),
        "gray" | "grey" => Some(0xFF80_8080),
        "silver" | "lightgray" | "lightgrey" => Some(0xFFD3_D3D3),
        "darkgray" | "darkgrey" => Some(0xFF55_5555),
        "red" => Some(0xFFCC_0000),
        "blue" => Some(0xFF00_44AA),
        "green" => Some(0xFF00_7733),
        "navy" => Some(0xFF00_0080),
        "maroon" => Some(0xFF80_0000),
        "beige" => Some(0xFFF5_F5DC),
        "ivory" => Some(0xFFFF_FFF0),
        _ => None,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn normalizes_and_rejects_traversal_and_remote_css_paths() {
        assert_eq!(
            normalize_archive_css_path("OEBPS/Text/ch1.xhtml", "../Styles/book.css").as_deref(),
            Some("OEBPS/Styles/book.css")
        );
        assert_eq!(
            normalize_archive_css_path("OEBPS/Text/ch1.xhtml", "../../../etc/passwd"),
            None
        );
        assert_eq!(
            normalize_archive_css_path("OEBPS/Text/ch1.xhtml", "https://example.com/a.css"),
            None
        );
        assert_eq!(
            normalize_archive_css_path("OEBPS/Text/ch1.xhtml", "/abs/path.css"),
            None
        );
    }

    #[test]
    fn cascade_specificity_important_inheritance_and_resets() {
        let mut order = 0;
        let sheet = parse_stylesheet(
            r#"
            p { font-size: 1em; text-indent: 2em; font-weight: bold; }
            .subhead { font-size: 1.2em; line-height: 1em; margin-top: 0.4em; text-indent: 0; font-weight: normal; }
            div.box p.subhead { margin-top: 0.8em; }
            .subhead { margin-top: 0.4em !important; }
            "#,
            &mut order,
        );
        let parent_stack = vec![ElementNode {
            tag: "div".to_string(),
            id: None,
            classes: vec!["box".to_string()],
        }];
        let parent_style = resolve_element_style(
            &sheet.rules,
            &parent_stack,
            None,
            &ComputedStyle::default(),
            WritingDirection::Ltr,
        );
        let mut child_stack = parent_stack;
        child_stack.push(ElementNode {
            tag: "p".to_string(),
            id: None,
            classes: vec!["subhead".to_string()],
        });
        let child_style = resolve_element_style(
            &sheet.rules,
            &child_stack,
            None,
            &parent_style,
            WritingDirection::Ltr,
        );
        assert_eq!(child_style.font_size_x100, 120);
        assert_eq!(child_style.line_height, CssLength::new(CssLengthUnit::Em, 100));
        assert_eq!(child_style.margin_top, CssLength::new(CssLengthUnit::Em, 40)); // !important won over div.box p.subhead
        assert_eq!(child_style.text_indent, CssLength::zero()); // explicit 0 reset
        assert_eq!(child_style.font_weight, Some(400)); // explicit normal reset
    }

    #[test]
    fn rule_index_matches_linear_cascade_exactly() {
        let mut order = 0;
        let sheet = parse_stylesheet(
            r#"
            * { color: #111111; }
            p { font-size: 1em; text-indent: 2em; font-weight: bold; }
            .a.b { font-style: italic; margin-bottom: 0.5em; }
            .subhead { font-size: 1.2em; line-height: 1em; margin-top: 0.4em; text-indent: 0; font-weight: normal; }
            div.box p.subhead { margin-top: 0.8em; }
            div.box > p { margin-left: 1em; }
            .subhead { margin-top: 0.4em !important; }
            #hero { font-size: 1.5em; }
            p#hero.subhead { color: #222222; }
            div.box > p#hero.a.b { margin-bottom: 1.2em; }
            "#,
            &mut order,
        );
        let mut index = CssRuleIndex::with_capacity(sheet.rules.len());
        for rule in sheet.rules.iter().cloned() {
            index.push(rule);
        }

        let cases: Vec<(Vec<ElementNode>, Option<&str>)> = vec![
            (
                vec![ElementNode {
                    tag: "div".to_string(),
                    id: None,
                    classes: vec!["box".to_string()],
                }],
                None,
            ),
            (
                vec![
                    ElementNode {
                        tag: "div".to_string(),
                        id: None,
                        classes: vec!["box".to_string()],
                    },
                    ElementNode {
                        tag: "p".to_string(),
                        id: None,
                        classes: vec!["subhead".to_string()],
                    },
                ],
                None,
            ),
            (
                vec![
                    ElementNode {
                        tag: "div".to_string(),
                        id: None,
                        classes: vec!["box".to_string()],
                    },
                    ElementNode {
                        tag: "p".to_string(),
                        id: Some("hero".to_string()),
                        classes: vec!["b".to_string(), "subhead".to_string(), "a".to_string()],
                    },
                ],
                Some("text-indent: 3em; margin-left: 2em !important"),
            ),
            (
                vec![
                    ElementNode {
                        tag: "div".to_string(),
                        id: None,
                        classes: vec!["box".to_string()],
                    },
                    ElementNode {
                        tag: "section".to_string(),
                        id: None,
                        classes: vec![],
                    },
                    ElementNode {
                        tag: "p".to_string(),
                        id: None,
                        classes: vec!["b".to_string(), "a".to_string()],
                    },
                ],
                None,
            ),
        ];

        for (stack, inline) in cases {
            let expected = resolve_element_style(
                &sheet.rules,
                &stack,
                inline,
                &ComputedStyle::default(),
                WritingDirection::Ltr,
            );
            let actual = index.resolve_element_style(
                &stack,
                inline,
                &ComputedStyle::default(),
                WritingDirection::Ltr,
            );
            assert_eq!(actual, expected, "mismatch for stack={stack:?} inline={inline:?}");
            let (target, ancestors) = stack.split_last().unwrap();
            let actual_split = index.resolve_element_style_with(
                ancestors,
                target,
                |n| n,
                inline,
                &ComputedStyle::default(),
                WritingDirection::Ltr,
            );
            assert_eq!(actual_split, expected);
        }
    }

    #[test]
    fn parses_font_face_rules_and_prefers_sfnt_over_woff_and_skips_remote() {
        let mut order = 0;
        let sheet = parse_stylesheet(
            r#"
            @font-face {
                font-family: "Bookerly";
                src: url("../Fonts/Bookerly-Regular.woff2") format("woff2"),
                     url("../Fonts/Bookerly-Regular.ttf") format("truetype"),
                     url("../Fonts/Bookerly-Regular.woff") format("woff");
                font-weight: normal;
                font-style: normal;
            }
            @font-face {
                font-family: 'Bookerly';
                src: url('../Fonts/Bookerly-BoldItalic.woff');
                font-weight: bold;
                font-style: italic;
            }
            @font-face {
                font-family: "RemoteSkip";
                src: url("//cdn.invalid/font.ttf");
            }
            @font-face {
                font-family: "Woff2Only";
                src: url("../Fonts/Only.woff2");
            }
            "#,
            &mut order,
        );
        assert_eq!(sheet.font_faces.len(), 2);
        assert_eq!(sheet.font_faces[0].family, "Bookerly");
        assert_eq!(sheet.font_faces[0].src_href, "../Fonts/Bookerly-Regular.ttf");
        assert_eq!(sheet.font_faces[0].weight, 400);
        assert!(!sheet.font_faces[0].italic);
        assert_eq!(sheet.font_faces[1].family, "Bookerly");
        assert_eq!(sheet.font_faces[1].src_href, "../Fonts/Bookerly-BoldItalic.woff");
        assert_eq!(sheet.font_faces[1].weight, 700);
        assert!(sheet.font_faces[1].italic);
    }

    #[test]
    fn css_var_cycle_terminates_safely_and_resolves_fallbacks() {
        let mut props = HashMap::new();
        props.insert("--self".to_string(), "var(--self)".to_string());
        props.insert("--a".to_string(), "var(--b)".to_string());
        props.insert("--b".to_string(), "var(--a)".to_string());
        props.insert("--leaf".to_string(), "14px".to_string());
        props.insert("--chain".to_string(), "var(--missing, var(--leaf))".to_string());

        // Self and mutual cycles terminate at depth cap without panicking or looping.
        let self_res = resolve_css_vars("var(--self)", Some(&props), 0);
        assert!(self_res.contains("var(--self)"));
        let mutual_res = resolve_css_vars("var(--a)", Some(&props), 0);
        assert!(mutual_res.contains("var(--"));

        // Nested fallback resolves cleanly.
        assert_eq!(resolve_css_vars("var(--chain)", Some(&props), 0), "14px");
        assert_eq!(resolve_css_vars("var(--missing)", Some(&props), 0), "");

        // End-to-end style resolution with cyclic custom property does not hang or crash.
        let rules = Vec::new();
        let node = ElementNode {
            tag: "p".to_string(),
            id: None,
            classes: vec![],
        };
        let style = resolve_element_style(
            &rules,
            &[node],
            Some("--a: var(--b); --b: var(--a); margin-left: var(--a);"),
            &ComputedStyle::default(),
            WritingDirection::Ltr,
        );
        assert_eq!(style.margin_left, CssLength::absent());
    }

    #[test]
    fn css_calc_rejects_div_zero_mismatched_units_and_excessive_nesting() {
        // Division by zero and division by dimensioned values.
        assert!(eval_css_calc("100px / 0").is_none());
        assert!(eval_css_calc("10px / (2 - 2)").is_none());
        assert!(eval_css_calc("100px / 2px").is_none());

        // Mismatched units in +/- and dimensioned * dimensioned.
        assert!(eval_css_calc("10px + 2em").is_none());
        assert!(eval_css_calc("100% - 5px").is_none());
        assert!(eval_css_calc("2px * 3px").is_none());

        // Zero adapts to the other operand's unit.
        assert_eq!(eval_css_calc("0 + 12px"), Some((12.0, CalcUnit::Px)));
        assert_eq!(eval_css_calc("2em - 0"), Some((2.0, CalcUnit::Em)));

        // Valid nested parentheses.
        let nested = eval_css_calc("((10px + 6px) * 2) / 4").unwrap();
        assert_eq!(nested.1, CalcUnit::Px);
        assert!((nested.0 - 8.0).abs() < 0.001);

        // Excessive nesting depth hits the guard cleanly (depth >= 8 inside parse_factor).
        assert_eq!(eval_css_calc("(((((((1px)))))))"), Some((1.0, CalcUnit::Px)));
        assert!(eval_css_calc("((((((((1px))))))))").is_none());

        // Malformed expressions.
        assert!(eval_css_calc("(10px + 2px").is_none());
        assert!(eval_css_calc("10px trailing").is_none());
    }
}
