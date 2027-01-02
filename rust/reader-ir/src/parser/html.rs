use std::collections::HashMap;

use crate::{
    compute_chapter_baseline_fingerprint, layout_features, typography_flags,
    unsupported_layout_flags, Block, BlockStyle, BorderStyleKind, ChapterIr, ChapterLayoutExt,
    CssLength, CssLengthUnit, FallbackReason, GroupRecord, ImageAspectPolicy, ImageSizeRecord,
    Inline, InlineStyle, LayoutGroupKind, MathFormat, RendererCapabilities, TableCell,
    TableCellHeaderMeta, TableHeaderRecord, TableHeaderScope, TableRow, TextAlign,
    TypographyRecord, WritingDirection,
};

use super::css::{
    parse_css_color, parse_css_length, parse_stylesheet, ComputedStyle, CssRuleIndex,
    CssStyleRule, ElementNode, MAX_RULES_PER_CHAPTER,
};

/// Optional context passed by format frontends (EPUB, MOBI/KF8) so the HTML parser can
/// resolve internal cross-chapter links and `filepos=` offsets into `Inline::InternalLink`.
pub struct HtmlLinkContext<'a> {
    pub href_to_chapter: Option<&'a HashMap<String, i32>>,
    pub filepos_chapters: Option<&'a [(usize, i32)]>,
}

impl<'a> Default for HtmlLinkContext<'a> {
    fn default() -> Self {
        Self {
            href_to_chapter: None,
            filepos_chapters: None,
        }
    }
}

/// Extended context carrying pre-loaded local linked stylesheets and requested layout features.
pub struct HtmlLayoutContext<'a> {
    pub link_ctx: HtmlLinkContext<'a>,
    pub linked_stylesheets: &'a [CssStyleRule],
    pub saw_remote_stylesheet: bool,
    pub feature_mask: u32,
}

impl<'a> Default for HtmlLayoutContext<'a> {
    fn default() -> Self {
        Self {
            link_ctx: HtmlLinkContext::default(),
            linked_stylesheets: &[],
            saw_remote_stylesheet: false,
            feature_mask: 0,
        }
    }
}

/// Maximum byte length of a single HTML/XHTML tag header `<...>` parsed for attributes.
const MAX_TAG_BYTES: usize = 64 * 1024;
/// Maximum number of attributes retained on a single HTML/XHTML tag.
const MAX_ATTRS_PER_TAG: usize = 64;
/// Maximum byte length retained for a single HTML/XHTML attribute value.
const MAX_ATTR_VALUE_BYTES: usize = 16 * 1024;
/// Maximum nesting depth tracked on the HTML DOM stack to guard against unclosed-tag bombs.
const MAX_DOM_DEPTH: usize = 256;

/// Extract `<link rel="stylesheet" href="...">` hrefs from an HTML/XHTML document in document order.
pub fn extract_stylesheet_links(html: &str) -> Vec<String> {
    let mut out = Vec::new();
    let bytes = html.as_bytes();
    let len = bytes.len();
    let mut pos = 0;
    while pos < len && out.len() < 32 {
        let Some(rel_lt) = html[pos..].find('<') else {
            break;
        };
        pos += rel_lt;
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
                pos += 9 + end + 3;
                continue;
            } else {
                break;
            }
        }
        let Some(close_rel) = html[pos + 1..].find('>') else {
            break;
        };
        if close_rel > MAX_TAG_BYTES {
            pos += close_rel + 2;
            continue;
        }
        let raw_tag = &html[pos + 1..pos + 1 + close_rel];
        pos += close_rel + 2;
        let trimmed = raw_tag.trim();
        if trimmed.is_empty() || trimmed.starts_with('/') || trimmed.starts_with('!') {
            continue;
        }
        let tag_inner = trimmed.trim_end_matches('/').trim();
        let (tag_name, attrs) = parse_tag_attrs(tag_inner);
        if tag_name == "body" {
            break;
        }
        if tag_name == "link" {
            let rel = attrs
                .get("rel")
                .map(|s| s.to_ascii_lowercase())
                .unwrap_or_default();
            let is_sheet = rel.split_whitespace().any(|r| r == "stylesheet");
            if is_sheet {
                if let Some(href) = attrs.get("href") {
                    let h = href.trim();
                    if !h.is_empty() {
                        out.push(h.to_string());
                    }
                }
            }
        }
    }
    out
}

/// Resolve a relative href/src path against a base chapter path inside an archive.
pub(crate) fn normalize_kindle_embed_uri(raw: &str) -> Option<String> {
    let clean = raw
        .trim()
        .split('#')
        .next()
        .unwrap_or("")
        .split('?')
        .next()
        .unwrap_or("");
    let rest = clean
        .strip_prefix("kindle:embed:")
        .or_else(|| clean.strip_prefix("KINDLE:EMBED:"))?;
    let id_token = rest.trim();
    if id_token.is_empty() {
        return None;
    }
    let idx = u32::from_str_radix(id_token, 32)
        .or_else(|_| u32::from_str_radix(id_token, 16))
        .or_else(|_| id_token.parse::<u32>())
        .ok()?;
    Some(format!("mobi-img:{idx}"))
}

/// Returns `true` if `path` starts with a Windows drive prefix (e.g. `C:` or `c:/`).
pub(crate) fn has_windows_drive_prefix(path: &str) -> bool {
    let bytes = path.as_bytes();
    bytes.len() >= 2 && bytes[0].is_ascii_alphabetic() && bytes[1] == b':'
}

/// Returns `true` if `href` uses a dangerous executable or HTML data URI scheme.
/// ASCII whitespace and control characters are ignored before checking the scheme prefix.
pub(crate) fn is_dangerous_link_scheme(href: &str) -> bool {
    let normalized: String = href
        .chars()
        .filter(|c| !c.is_ascii_whitespace() && !c.is_ascii_control())
        .map(|c| c.to_ascii_lowercase())
        .take(32)
        .collect();
    normalized.starts_with("javascript:")
        || normalized.starts_with("vbscript:")
        || normalized.starts_with("data:text/html")
}

/// Lightweight percent-decoder used strictly for archive path safety checks.
pub(crate) fn percent_decode_path(input: &str) -> String {
    let mut out = Vec::with_capacity(input.len());
    let bytes = input.as_bytes();
    let mut i = 0;
    while i < bytes.len() {
        if bytes[i] == b'%' && i + 2 < bytes.len() {
            if let Ok(hex) = std::str::from_utf8(&bytes[i + 1..i + 3]) {
                if let Ok(val) = u8::from_str_radix(hex, 16) {
                    out.push(val);
                    i += 3;
                    continue;
                }
            }
        }
        out.push(bytes[i]);
        i += 1;
    }
    String::from_utf8_lossy(&out).into_owned()
}

/// Checks whether a single relative/archive path string is free of NUL bytes, backslashes,
/// Windows drive letters, and `..` traversal escaping the archive root.
pub(crate) fn is_safe_archive_entry_path(raw: &str) -> bool {
    let check_one = |s: &str| -> bool {
        if s.is_empty() || s.contains('\0') || s.contains('\\') {
            return false;
        }
        let trimmed = s.trim_start_matches('/');
        if trimmed.is_empty() || has_windows_drive_prefix(trimmed) {
            return false;
        }
        let mut depth: usize = 0;
        for seg in trimmed.split('/') {
            if has_windows_drive_prefix(seg) {
                return false;
            }
            match seg {
                "" | "." => {}
                ".." => {
                    if depth == 0 {
                        return false;
                    }
                    depth -= 1;
                }
                _ => depth += 1,
            }
        }
        depth > 0
    };
    if !check_one(raw) {
        return false;
    }
    let decoded = percent_decode_path(raw);
    decoded == raw || check_one(&decoded)
}

/// Safely resolves a relative archive path against `base_href`.
/// Rejects NUL bytes, backslashes, Windows drive letters, remote/data/script schemes,
/// and `..` traversal above the archive root (including percent-encoded forms).
pub(crate) fn resolve_safe_archive_path(base_href: &str, rel: &str) -> Option<String> {
    let clean = rel
        .trim()
        .split('#')
        .next()
        .unwrap_or("")
        .split('?')
        .next()
        .unwrap_or("")
        .trim();
    if clean.is_empty()
        || clean.contains('\0')
        || clean.contains('\\')
        || has_windows_drive_prefix(clean)
        || is_dangerous_link_scheme(clean)
    {
        return None;
    }
    let lower = clean.to_ascii_lowercase();
    if lower.starts_with("http://")
        || lower.starts_with("https://")
        || lower.starts_with("data:")
        || lower.starts_with("file:")
        || lower.starts_with("mailto:")
        || lower.starts_with("tel:")
        || lower.starts_with("//")
    {
        return None;
    }
    let decoded_clean = percent_decode_path(clean);
    if decoded_clean.contains('\0')
        || decoded_clean.contains('\\')
        || has_windows_drive_prefix(decoded_clean.trim_start_matches('/'))
        || is_dangerous_link_scheme(&decoded_clean)
    {
        return None;
    }
    // Check traversal on decoded path against base_href too so `%2e%2e%2f` cannot escape root.
    let base_dir = match base_href.rfind('/') {
        Some(idx) => &base_href[..idx],
        None => "",
    };
    let check_resolve = |target: &str| -> Option<String> {
        let stripped = target.trim_start_matches('/');
        if stripped.is_empty() || has_windows_drive_prefix(stripped) {
            return None;
        }
        let mut parts: Vec<&str> = if base_dir.is_empty() {
            Vec::new()
        } else {
            base_dir.split('/').filter(|p| !p.is_empty()).collect()
        };
        for seg in stripped.split('/') {
            if has_windows_drive_prefix(seg) {
                return None;
            }
            match seg {
                "" | "." => {}
                ".." => {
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
    };
    let _ = check_resolve(&decoded_clean)?;
    check_resolve(clean)
}

pub fn resolve_relative_path(base_href: &str, rel: &str) -> String {
    let clean = rel
        .trim()
        .split('#')
        .next()
        .unwrap_or("")
        .split('?')
        .next()
        .unwrap_or("");
    if clean.is_empty() || clean.contains('\0') || clean.contains('\\') {
        return String::new();
    }
    if let Some(mobi_img) = normalize_kindle_embed_uri(clean) {
        return mobi_img;
    }
    if has_windows_drive_prefix(clean.trim_start_matches('/')) || is_dangerous_link_scheme(clean) {
        return String::new();
    }
    let lower = clean.to_ascii_lowercase();
    if lower.starts_with("http://")
        || lower.starts_with("https://")
        || lower.starts_with("data:")
        || lower.starts_with("mobi-img:")
    {
        return clean.to_string();
    }
    resolve_safe_archive_path(base_href, clean).unwrap_or_default()
}

/// Decode common HTML/XML named and numeric character entities.
pub fn decode_html_entities(input: &str) -> String {
    if !input.contains('&') {
        return input.to_string();
    }
    let mut out = String::with_capacity(input.len());
    let bytes = input.as_bytes();
    let len = bytes.len();
    let mut i = 0;
    while i < len {
        if bytes[i] == b'&' {
            // Scan at most 13 bytes ahead for `;` (avoids O(n^2) on malformed '&' runs).
            let search_end = len.min(i + 1 + 13);
            if let Some(semi_rel) = bytes[i + 1..search_end].iter().position(|&b| b == b';') {
                if semi_rel > 0 && semi_rel <= 12 {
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
        if code == 0 {
            return None;
        }
        return char::from_u32(code).map(|c| c.to_string());
    }
    if let Some(dec) = entity.strip_prefix('#') {
        let code = dec.parse::<u32>().ok()?;
        if code == 0 {
            return None;
        }
        return char::from_u32(code).map(|c| c.to_string());
    }
    let s = match entity {
        // XML core
        "amp" => "&",
        "lt" => "<",
        "gt" => ">",
        "quot" => "\"",
        "apos" => "'",
        // Spaces & punctuation
        "nbsp" => "\u{00A0}",
        "ensp" => "\u{2002}",
        "emsp" => "\u{2003}",
        "thinsp" => "\u{2009}",
        "shy" => "\u{00AD}",
        "mdash" => "—",
        "ndash" => "–",
        "hellip" => "…",
        "lsquo" => "‘",
        "rsquo" => "’",
        "sbquo" => "‚",
        "ldquo" => "“",
        "rdquo" => "”",
        "bdquo" => "„",
        "laquo" => "«",
        "raquo" => "»",
        "lsaquo" => "‹",
        "rsaquo" => "›",
        "dagger" => "†",
        "Dagger" => "‡",
        "permil" => "‰",
        "prime" => "′",
        "Prime" => "″",
        "middot" => "·",
        "bull" => "•",
        "sect" => "§",
        "para" => "¶",
        "iexcl" => "¡",
        "iquest" => "¿",
        // Legal & currency
        "copy" => "©",
        "reg" => "®",
        "trade" => "™",
        "cent" => "¢",
        "pound" => "£",
        "yen" => "¥",
        "euro" => "€",
        "curren" => "¤",
        // Math & arrows
        "plusmn" => "±",
        "times" => "×",
        "divide" => "÷",
        "minus" => "−",
        "deg" => "°",
        "micro" => "µ",
        "frac14" => "¼",
        "frac12" => "½",
        "frac34" => "¾",
        "sup1" => "¹",
        "sup2" => "²",
        "sup3" => "³",
        "ne" => "≠",
        "le" => "≤",
        "ge" => "≥",
        "asymp" => "≈",
        "equiv" => "≡",
        "infin" => "∞",
        "radic" => "√",
        "sum" => "∑",
        "prod" => "∏",
        "int" => "∫",
        "part" => "∂",
        "nabla" => "∇",
        "forall" => "∀",
        "exist" => "∃",
        "isin" => "∈",
        "notin" => "∉",
        "sub" => "⊂",
        "sup" => "⊃",
        "cap" => "∩",
        "cup" => "∪",
        "and" => "∧",
        "or" => "∨",
        "not" => "¬",
        "there4" => "∴",
        "larr" => "←",
        "uarr" => "↑",
        "rarr" => "→",
        "darr" => "↓",
        "harr" => "↔",
        "lArr" => "⇐",
        "rArr" => "⇒",
        "hArr" => "⇔",
        // Greek
        "Alpha" => "Α",
        "Beta" => "Β",
        "Gamma" => "Γ",
        "Delta" => "Δ",
        "Epsilon" => "Ε",
        "Theta" => "Θ",
        "Lambda" => "Λ",
        "Pi" => "Π",
        "Sigma" => "Σ",
        "Phi" => "Φ",
        "Psi" => "Ψ",
        "Omega" => "Ω",
        "alpha" => "α",
        "beta" => "β",
        "gamma" => "γ",
        "delta" => "δ",
        "epsilon" => "ε",
        "zeta" => "ζ",
        "eta" => "η",
        "theta" => "θ",
        "iota" => "ι",
        "kappa" => "κ",
        "lambda" => "λ",
        "mu" => "μ",
        "nu" => "ν",
        "xi" => "ξ",
        "pi" => "π",
        "rho" => "ρ",
        "sigma" => "σ",
        "tau" => "τ",
        "upsilon" => "υ",
        "phi" => "φ",
        "chi" => "χ",
        "psi" => "ψ",
        "omega" => "ω",
        // Common Latin-1 accented letters
        "Agrave" => "À",
        "Aacute" => "Á",
        "Acirc" => "Â",
        "Atilde" => "Ã",
        "Auml" => "Ä",
        "Aring" => "Å",
        "AElig" => "Æ",
        "Ccedil" => "Ç",
        "Egrave" => "È",
        "Eacute" => "É",
        "Ecirc" => "Ê",
        "Euml" => "Ë",
        "Igrave" => "Ì",
        "Iacute" => "Í",
        "Icirc" => "Î",
        "Iuml" => "Ï",
        "Ntilde" => "Ñ",
        "Ograve" => "Ò",
        "Oacute" => "Ó",
        "Ocirc" => "Ô",
        "Otilde" => "Õ",
        "Ouml" => "Ö",
        "Oslash" => "Ø",
        "Ugrave" => "Ù",
        "Uacute" => "Ú",
        "Ucirc" => "Û",
        "Uuml" => "Ü",
        "Yacute" => "Ý",
        "szlig" => "ß",
        "agrave" => "à",
        "aacute" => "á",
        "acirc" => "â",
        "atilde" => "ã",
        "auml" => "ä",
        "aring" => "å",
        "aelig" => "æ",
        "ccedil" => "ç",
        "egrave" => "è",
        "eacute" => "é",
        "ecirc" => "ê",
        "euml" => "ë",
        "igrave" => "ì",
        "iacute" => "í",
        "icirc" => "î",
        "iuml" => "ï",
        "ntilde" => "ñ",
        "ograve" => "ò",
        "oacute" => "ó",
        "ocirc" => "ô",
        "otilde" => "õ",
        "ouml" => "ö",
        "oslash" => "ø",
        "ugrave" => "ù",
        "uacute" => "ú",
        "ucirc" => "û",
        "uuml" => "ü",
        "yacute" => "ý",
        "yuml" => "ÿ",
        "OElig" => "Œ",
        "oelig" => "œ",
        _ => return None,
    };
    Some(s.to_string())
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
        if attrs.len() >= MAX_ATTRS_PER_TAG {
            break;
        }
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
                    let raw_val = clamp_str_len(&tag_body[v_start..v_end], MAX_ATTR_VALUE_BYTES);
                    val = decode_html_entities(raw_val);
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
                    let raw_val = clamp_str_len(&tag_body[v_start..v_end], MAX_ATTR_VALUE_BYTES);
                    val = decode_html_entities(raw_val);
                }
            }
        }
        if !key.is_empty() && key.len() <= 256 {
            attrs.insert(key, val);
        }
    }
    (name, attrs)
}

fn clamp_str_len(s: &str, max_bytes: usize) -> &str {
    if s.len() <= max_bytes {
        return s;
    }
    let mut end = max_bytes;
    while end > 0 && !s.is_char_boundary(end) {
        end -= 1;
    }
    &s[..end]
}

fn is_void_html_tag(tag: &str) -> bool {
    matches!(
        tag,
        "area"
            | "base"
            | "br"
            | "col"
            | "embed"
            | "hr"
            | "img"
            | "input"
            | "link"
            | "meta"
            | "param"
            | "source"
            | "track"
            | "wbr"
            | "mbp:pagebreak"
    )
}

fn parse_px_attr(val: Option<&String>) -> u32 {
    let Some(s) = val else {
        return 0;
    };
    let num: String = s
        .trim()
        .chars()
        .take_while(|c| c.is_ascii_digit() || *c == '.')
        .collect();
    num.parse::<f32>()
        .ok()
        .map(|f| f.round().max(0.0) as u32)
        .unwrap_or(0)
}

fn parse_attr_css_length(val: Option<&String>) -> CssLength {
    let Some(s) = val else {
        return CssLength::absent();
    };
    let trimmed = s.trim();
    if let Some(len) = parse_css_length(&trimmed.to_ascii_lowercase(), false) {
        return len;
    }
    if let Ok(px) = trimmed.parse::<f32>() {
        if px > 0.0 {
            return CssLength::new(CssLengthUnit::Px, (px * 100.0).round() as i32);
        }
    }
    CssLength::absent()
}

fn parse_span_attr(val: Option<&String>) -> u16 {
    val.and_then(|s| s.trim().parse::<u16>().ok())
        .unwrap_or(1)
        .max(1)
}

fn parse_dir_attr(val: Option<&String>) -> Option<WritingDirection> {
    match val?.trim().to_ascii_lowercase().as_str() {
        "rtl" => Some(WritingDirection::Rtl),
        "ltr" => Some(WritingDirection::Ltr),
        _ => None,
    }
}

fn parse_lang_rtl_direction(attrs: &HashMap<String, String>) -> Option<WritingDirection> {
    let lang = attrs
        .get("xml:lang")
        .or_else(|| attrs.get("lang"))?
        .trim();
    let primary = lang
        .split(['-', '_'])
        .next()
        .unwrap_or("")
        .to_ascii_lowercase();
    if matches!(primary.as_str(), "ar" | "he" | "iw" | "fa" | "ur" | "ps" | "yi") {
        Some(WritingDirection::Rtl)
    } else {
        None
    }
}

fn parse_align_attr(val: Option<&String>) -> Option<TextAlign> {
    match val?.trim().to_ascii_lowercase().as_str() {
        "center" => Some(TextAlign::Center),
        "right" | "end" => Some(TextAlign::End),
        "left" | "start" => Some(TextAlign::Start),
        "justify" => Some(TextAlign::Justify),
        _ => None,
    }
}

fn parse_table_scope(val: Option<&String>) -> TableHeaderScope {
    match val.map(|s| s.trim().to_ascii_lowercase()).as_deref() {
        Some("col") => TableHeaderScope::Col,
        Some("row") => TableHeaderScope::Row,
        Some("colgroup") => TableHeaderScope::ColGroup,
        Some("rowgroup") => TableHeaderScope::RowGroup,
        _ => TableHeaderScope::None,
    }
}

#[derive(Debug, Clone)]
enum ActiveLink {
    External(String),
    Internal {
        chapter_index: i32,
        anchor_id: String,
        is_footnote: bool,
    },
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
enum ContainerKind {
    Paragraph,
    Heading(u8),
    BlockQuote,
    ListItem,
    Footnote,
    FigCaption,
}

#[derive(Debug, Clone)]
struct DomFrame {
    node: ElementNode,
    style: ComputedStyle,
    pushed_inline_style: bool,
    opened_wrapper_id: Option<u32>,
}

#[derive(Debug, Clone)]
struct OpenWrapper {
    group_id: u32,
    parent_group_id: u32,
    kind: LayoutGroupKind,
    start_block: u32,
    caption_block_index: i32,
    style: ComputedStyle,
    dir: WritingDirection,
    figure_image_count: u32,
}

fn build_typography_record(
    block_index: u32,
    style: &ComputedStyle,
    doc_direction: WritingDirection,
) -> Option<TypographyRecord> {
    let dir = if style.direction != WritingDirection::Inherit {
        style.direction
    } else {
        doc_direction
    };
    let mut rec = TypographyRecord {
        block_index,
        ..TypographyRecord::default()
    };
    if let Some(fw) = style.font_weight {
        rec.present_flags |= typography_flags::FONT_WEIGHT;
        rec.font_weight = fw;
    }
    if let Some(italic) = style.font_style_italic {
        rec.present_flags |= typography_flags::FONT_STYLE;
        rec.font_style = if italic { 1 } else { 0 };
    }
    if style.font_size_explicit {
        rec.present_flags |= typography_flags::FONT_SIZE;
        rec.font_size_x100 = style.font_size_x100;
    }
    if style.line_height.is_present() {
        rec.present_flags |= typography_flags::LINE_HEIGHT;
        rec.line_height = style.line_height;
    }
    if let Some(align) = style.text_align {
        rec.present_flags |= typography_flags::TEXT_ALIGN;
        rec.text_align = align;
    }
    if style.direction_explicit {
        rec.present_flags |= typography_flags::DIRECTION;
        rec.direction = style.direction;
    }
    if style.text_indent.is_present() {
        rec.present_flags |= typography_flags::TEXT_INDENT;
        rec.text_indent = style.text_indent;
    }
    if style.margin_top.is_present() {
        rec.present_flags |= typography_flags::MARGIN_TOP;
        rec.margin_top = style.margin_top;
    }
    if style.margin_bottom.is_present() {
        rec.present_flags |= typography_flags::MARGIN_BOTTOM;
        rec.margin_bottom = style.margin_bottom;
    }
    let ms = style.effective_margin_start(dir);
    if ms.is_present() {
        rec.present_flags |= typography_flags::MARGIN_START;
        rec.margin_start = ms;
    }
    let me = style.effective_margin_end(dir);
    if me.is_present() {
        rec.present_flags |= typography_flags::MARGIN_END;
        rec.margin_end = me;
    }
    if let Some(deco) = style.text_decoration {
        rec.present_flags |= typography_flags::TEXT_DECORATION;
        rec.text_decoration = deco;
    }
    if style.font_family_explicit
        && (style.font_family_kind != crate::FontFamilyKind::Inherit
            || style.font_family_name.is_some())
    {
        rec.present_flags |= typography_flags::FONT_FAMILY;
        rec.font_family_kind = style.font_family_kind;
        rec.font_family_name = style.font_family_name.clone().unwrap_or_default();
    }
    if rec.present_flags != 0 {
        Some(rec)
    } else {
        None
    }
}

fn compute_reducible_image_width(
    wrappers: &[OpenWrapper],
    img_width: CssLength,
    img_max_width: CssLength,
) -> (bool, CssLength) {
    let mut current_pct: i32 = 10_000; // 100.00%
    let mut current_px: Option<i32> = None;

    for w in wrappers {
        // Horizontal padding or border makes inner % depend on subtracted px -> non-reducible.
        if w.style.has_nonzero_horizontal_padding()
            || (w.style.border_width_px_x100 > 0 && w.style.border_style != BorderStyleKind::None)
        {
            return (false, CssLength::absent());
        }
        let constraint = if w.style.width.is_present() && w.style.width.unit != CssLengthUnit::Auto
        {
            w.style.width
        } else if w.style.max_width.is_present() && w.style.max_width.unit != CssLengthUnit::Auto {
            w.style.max_width
        } else {
            CssLength::absent()
        };
        match constraint.unit {
            CssLengthUnit::Absent | CssLengthUnit::Auto => {}
            CssLengthUnit::Percent => {
                if constraint.value_x100 <= 0 {
                    return (false, CssLength::absent());
                }
                if let Some(px) = current_px {
                    current_px = Some(((px as i64 * constraint.value_x100 as i64) / 10_000) as i32);
                } else {
                    current_pct =
                        ((current_pct as i64 * constraint.value_x100 as i64) / 10_000) as i32;
                }
            }
            CssLengthUnit::Px => {
                if constraint.value_x100 <= 0 {
                    return (false, CssLength::absent());
                }
                if let Some(px) = current_px {
                    current_px = Some(px.min(constraint.value_x100));
                } else if current_pct == 10_000 {
                    current_px = Some(constraint.value_x100);
                } else {
                    return (false, CssLength::absent());
                }
            }
            _ => return (false, CssLength::absent()),
        }
    }

    let img_constraint = if img_width.is_present() && img_width.unit != CssLengthUnit::Auto {
        img_width
    } else if img_max_width.is_present() && img_max_width.unit != CssLengthUnit::Auto {
        img_max_width
    } else {
        CssLength::absent()
    };

    match img_constraint.unit {
        CssLengthUnit::Percent => {
            if img_constraint.value_x100 <= 0 {
                return (false, CssLength::absent());
            }
            if let Some(px) = current_px {
                let eff = ((px as i64 * img_constraint.value_x100 as i64) / 10_000) as i32;
                (true, CssLength::new(CssLengthUnit::Px, eff))
            } else {
                let eff = ((current_pct as i64 * img_constraint.value_x100 as i64) / 10_000) as i32;
                (true, CssLength::new(CssLengthUnit::Percent, eff))
            }
        }
        CssLengthUnit::Px => {
            if img_constraint.value_x100 <= 0 {
                return (false, CssLength::absent());
            }
            if let Some(px) = current_px {
                (
                    true,
                    CssLength::new(CssLengthUnit::Px, px.min(img_constraint.value_x100)),
                )
            } else if current_pct == 10_000 {
                (true, img_constraint)
            } else {
                (false, CssLength::absent())
            }
        }
        CssLengthUnit::Em | CssLengthUnit::Rem => {
            if current_px.is_none() && current_pct == 10_000 {
                (true, img_constraint)
            } else {
                (false, CssLength::absent())
            }
        }
        CssLengthUnit::Absent | CssLengthUnit::Auto => {
            if let Some(px) = current_px {
                (true, CssLength::new(CssLengthUnit::Px, px))
            } else if current_pct < 10_000 {
                (true, CssLength::new(CssLengthUnit::Percent, current_pct))
            } else {
                (false, CssLength::absent())
            }
        }
        _ => (false, CssLength::absent()),
    }
}

fn build_image_size_record(
    block_index: u32,
    img_style: &ComputedStyle,
    attrs: &HashMap<String, String>,
    wrappers: &[OpenWrapper],
    emit_groups: bool,
) -> Option<ImageSizeRecord> {
    let width = if img_style.width.is_present() {
        img_style.width
    } else {
        parse_attr_css_length(attrs.get("width"))
    };
    let height = if img_style.height.is_present() {
        img_style.height
    } else {
        parse_attr_css_length(attrs.get("height"))
    };
    let max_width = img_style.max_width;
    let max_height = img_style.max_height;

    let containing_group_id = if emit_groups {
        wrappers.last().map(|w| w.group_id).unwrap_or(0)
    } else {
        0
    };
    let (has_reducible, reducible_width) =
        compute_reducible_image_width(wrappers, width, max_width);

    if !width.is_present()
        && !max_width.is_present()
        && !height.is_present()
        && !max_height.is_present()
        && containing_group_id == 0
        && !has_reducible
    {
        return None;
    }

    let aspect_policy = if width.is_present() && height.unit == CssLengthUnit::Auto {
        ImageAspectPolicy::PreserveWidth
    } else if height.is_present() && width.unit == CssLengthUnit::Auto {
        ImageAspectPolicy::PreserveHeight
    } else if (width.is_present() || max_width.is_present())
        && (height.is_present() || max_height.is_present())
    {
        ImageAspectPolicy::Contain
    } else {
        ImageAspectPolicy::Intrinsic
    };

    Some(ImageSizeRecord {
        block_index,
        containing_group_id,
        width,
        max_width,
        height,
        max_height,
        aspect_policy,
        has_reducible_content_width: has_reducible,
        reducible_content_width: reducible_width,
    })
}

fn resolve_link(
    attrs: &HashMap<String, String>,
    chapter_index: u32,
    chapter_href: &str,
    link_ctx: &HtmlLinkContext<'_>,
) -> Option<ActiveLink> {
    let epub_type = attrs
        .get("epub:type")
        .or_else(|| attrs.get("type"))
        .map(|s| s.to_ascii_lowercase())
        .unwrap_or_default();
    let role = attrs
        .get("role")
        .map(|s| s.to_ascii_lowercase())
        .unwrap_or_default();
    let class_lower = attrs
        .get("class")
        .map(|s| s.to_ascii_lowercase())
        .unwrap_or_default();
    let mut is_footnote = epub_type.split_whitespace().any(|t| t == "noteref")
        || role.split_whitespace().any(|r| r == "doc-noteref")
        || class_lower.contains("noteref")
        || class_lower.contains("footnote");

    // MOBI filepos="000012345" attribute
    if let Some(fp_str) = attrs.get("filepos") {
        if let Ok(fp) = fp_str.trim().parse::<usize>() {
            if let Some(ranges) = link_ctx.filepos_chapters {
                let target_ch = resolve_filepos_chapter(ranges, fp);
                return Some(ActiveLink::Internal {
                    chapter_index: target_ch,
                    anchor_id: format!("filepos-{fp}"),
                    is_footnote,
                });
            }
        }
    }

    let raw_href = attrs.get("href")?.trim();
    if raw_href.is_empty() || is_dangerous_link_scheme(raw_href) {
        return None;
    }
    let lower = raw_href.to_ascii_lowercase();
    if lower.starts_with("http://")
        || lower.starts_with("https://")
        || lower.starts_with("mailto:")
        || lower.starts_with("tel:")
    {
        return Some(ActiveLink::External(raw_href.to_string()));
    }

    // Same-chapter fragment link `#anchor`
    if let Some(anchor) = raw_href.strip_prefix('#') {
        if looks_like_footnote_target(chapter_href, anchor) {
            is_footnote = true;
        }
        return Some(ActiveLink::Internal {
            chapter_index: chapter_index as i32,
            anchor_id: anchor.to_string(),
            is_footnote,
        });
    }

    // Cross-chapter link (e.g. `ch02.xhtml#sec1` or `../text/notes.xhtml#fn3`)
    if let Some(href_map) = link_ctx.href_to_chapter {
        let (file_part, anchor_id) = match raw_href.split_once('#') {
            Some((f, a)) => (f, a.to_string()),
            None => (raw_href, String::new()),
        };
        let resolved = resolve_relative_path(chapter_href, file_part);
        if let Some(&target_ch) = href_map
            .get(&resolved)
            .or_else(|| href_map.get(&percent_decode_path(&resolved)))
        {
            if looks_like_footnote_target(&resolved, &anchor_id) {
                is_footnote = true;
            }
            return Some(ActiveLink::Internal {
                chapter_index: target_ch,
                anchor_id,
                is_footnote,
            });
        }
    }

    Some(ActiveLink::External(raw_href.to_string()))
}

fn looks_like_footnote_target(resolved_href: &str, anchor: &str) -> bool {
    if anchor.trim().is_empty() {
        return false;
    }
    let a = anchor.to_ascii_lowercase();
    if a.starts_with("fn")
        || a.starts_with("note")
        || a.starts_with("endnote")
        || a.starts_with("footnote")
        || a.starts_with("nts")
        || a.contains("-nts")
        || a.contains("_nts")
        || a.contains("-fn")
        || a.contains("_fn")
        || a.contains("-note")
        || a.contains("_note")
        || a.contains("-fig")
        || a.contains("_fig")
    {
        return true;
    }
    let h = resolved_href.to_ascii_lowercase();
    h.contains("_nts")
        || h.contains("_ils")
        || h.contains("notes.")
        || h.contains("endnotes.")
        || h.contains("footnotes.")
        || h.contains("credits.")
}

fn resolve_filepos_chapter(ranges: &[(usize, i32)], filepos: usize) -> i32 {
    if ranges.is_empty() {
        return 0;
    }
    let mut best = ranges[0].1;
    for &(start_off, ch_idx) in ranges {
        if start_off <= filepos {
            best = ch_idx;
        } else {
            break;
        }
    }
    best
}

/// Parse an XHTML / HTML5 chapter into a portable `ChapterIr` using default capabilities.
pub fn parse_html_to_chapter(
    html: &str,
    chapter_index: u32,
    href: &str,
    fallback_title: &str,
) -> ChapterIr {
    parse_html_to_chapter_with_caps(
        html,
        chapter_index,
        href,
        fallback_title,
        RendererCapabilities::default(),
    )
}

/// Parse an XHTML / HTML5 chapter into a portable `ChapterIr` with capability negotiation.
pub fn parse_html_to_chapter_with_caps(
    html: &str,
    chapter_index: u32,
    href: &str,
    fallback_title: &str,
    caps: RendererCapabilities,
) -> ChapterIr {
    parse_html_to_chapter_with_links(
        html,
        chapter_index,
        href,
        fallback_title,
        caps,
        &HtmlLinkContext::default(),
    )
}

/// Parse an XHTML / HTML5 chapter into a portable `ChapterIr` with capability negotiation
/// and internal link resolution context.
pub fn parse_html_to_chapter_with_links(
    html: &str,
    chapter_index: u32,
    href: &str,
    fallback_title: &str,
    caps: RendererCapabilities,
    link_ctx: &HtmlLinkContext<'_>,
) -> ChapterIr {
    let layout_ctx = HtmlLayoutContext {
        link_ctx: HtmlLinkContext {
            href_to_chapter: link_ctx.href_to_chapter,
            filepos_chapters: link_ctx.filepos_chapters,
        },
        linked_stylesheets: &[],
        saw_remote_stylesheet: false,
        feature_mask: 0,
    };
    let (chapter, _) = parse_html_to_chapter_with_layout(
        html,
        chapter_index,
        href,
        fallback_title,
        caps,
        &layout_ctx,
    );
    chapter
}

/// Parse an XHTML / HTML5 chapter into a canonical `ChapterIr` and optional `ChapterLayoutExt`
/// governed by `layout_ctx.feature_mask`.
///
/// The returned `ChapterIr` is strictly independent of `feature_mask` (except that linked CSS
/// visibility rules are evaluated consistently for all masks).
pub fn parse_html_to_chapter_with_layout(
    html: &str,
    chapter_index: u32,
    href: &str,
    fallback_title: &str,
    caps: RendererCapabilities,
    layout_ctx: &HtmlLayoutContext<'_>,
) -> (ChapterIr, Option<ChapterLayoutExt>) {
    let feature_mask = layout_ctx.feature_mask & layout_features::ALL;
    let emit_typography = (feature_mask & layout_features::TYPOGRAPHY) != 0;
    let emit_groups = (feature_mask & layout_features::GROUPS) != 0;
    let emit_image_size = (feature_mask & layout_features::IMAGE_SIZE) != 0;
    let emit_table_headers = (feature_mask & layout_features::TABLE_HEADERS) != 0;

    // Seed chapter CSS rules with pre-loaded linked stylesheets (capped at MAX_RULES_PER_CHAPTER).
    let mut rules = CssRuleIndex::with_capacity(
        layout_ctx.linked_stylesheets.len().min(MAX_RULES_PER_CHAPTER),
    );
    for r in layout_ctx
        .linked_stylesheets
        .iter()
        .take(MAX_RULES_PER_CHAPTER)
        .cloned()
    {
        rules.push(r);
    }
    let mut css_order: u32 = rules.next_order();

    let mut blocks: Vec<Block> = Vec::new();
    // Insert before assigning subsequent layout indices. Adjacent requests share a boundary.
    let mut last_css_break = None;
    let mut force_page_break = |blocks: &mut Vec<Block>| {
        if !blocks.is_empty() && !matches!(blocks.last(), Some(Block::PageBreak)) {
            blocks.push(Block::PageBreak);
            last_css_break = Some(blocks.len());
        }
    };
    let mut chapter_title = fallback_title.to_string();
    let mut fallback_reason = FallbackReason::None;
    let mut fallback_detail = String::new();
    let mut doc_direction = WritingDirection::Inherit;

    let mut typography_records: Vec<TypographyRecord> = Vec::new();
    let mut finished_groups: Vec<GroupRecord> = Vec::new();
    let mut image_size_records: Vec<ImageSizeRecord> = Vec::new();
    let mut table_header_records: Vec<TableHeaderRecord> = Vec::new();
    let mut chapter_unsupported_flags: u32 = if layout_ctx.saw_remote_stylesheet {
        unsupported_layout_flags::REMOTE_STYLESHEET
    } else {
        0
    };

    let mut cur_kind = ContainerKind::Paragraph;
    let mut cur_id = String::new();
    let mut cur_marker = String::new();
    let mut cur_depth: u8 = 0;
    let mut cur_block_style = BlockStyle::default();
    let mut cur_computed_style: Option<ComputedStyle> = None;
    struct PendingBlockImage {
        id: String,
        resource_path: String,
        alt: String,
        caption: String,
        width_px: u32,
        height_px: u32,
        size_record: Option<ImageSizeRecord>,
    }
    let mut cur_inlines: Vec<Inline> = Vec::new();
    let mut pending_block_image: Option<PendingBlockImage> = None;

    let mut dom_stack: Vec<DomFrame> = Vec::new();
    let mut wrapper_stack: Vec<OpenWrapper> = Vec::new();
    let mut next_group_id: u32 = 1;

    let mut style_stack: Vec<InlineStyle> = vec![InlineStyle::default()];
    let mut link_stack: Vec<Option<ActiveLink>> = vec![None];
    let mut list_stack: Vec<(bool, u32)> = Vec::new(); // (is_ordered, counter)
    let mut skip_depth: usize = 0;
    let mut hidden_depth: usize = 0;
    let mut in_style = false;
    let mut style_buf = String::new();
    let mut in_title = false;
    let mut title_buf = String::new();
    let mut in_pre = false;
    let mut pre_buf = String::new();
    let mut pre_id = String::new();
    let mut in_blockquote: usize = 0;
    let mut in_footnote_aside: usize = 0;
    let mut footnote_id = String::new();
    let mut in_figure = false;
    let mut figure_image_block_idx: Option<usize> = None;
    let mut figure_image_count: u32 = 0;

    // Rich table state
    let mut in_table = false;
    let mut in_thead = false;
    let mut table_id = String::new();
    let mut table_rows: Vec<TableRow> = Vec::new();
    let mut table_header_cells: Vec<TableCellHeaderMeta> = Vec::new();
    let mut table_has_any_header = false;
    let mut cur_row_cells: Vec<TableCell> = Vec::new();
    let mut cur_row_is_header = false;
    let mut in_cell = false;
    let mut cur_cell_inlines: Vec<Inline> = Vec::new();
    let mut cur_cell_col_span: u16 = 1;
    let mut cur_cell_row_span: u16 = 1;
    let mut cur_cell_align = TextAlign::Inherit;

    // Ruby state
    let mut in_ruby = false;
    let mut in_rt = false;
    let mut in_rp = false;
    let mut ruby_base = String::new();
    let mut ruby_rt = String::new();

    // SVG capture state
    let mut svg_depth: usize = 0;
    let mut svg_start_pos: usize = 0;
    let mut svg_id = String::new();
    let mut svg_alt = String::new();
    let mut svg_width_px: u32 = 0;
    let mut svg_height_px: u32 = 0;
    let mut svg_shape_count: usize = 0;
    let mut svg_image_block: Option<Block> = None;

    // MathML capture state
    let mut math_depth: usize = 0;
    let mut math_start_pos: usize = 0;
    let mut math_id = String::new();
    let mut math_display = false;

    // Embedded <audio> / <video> capture state (emits backward-compatible Inline::Link)
    let mut active_media: Option<ActiveMedia> = None;

    let flush_current = |blocks: &mut Vec<Block>,
                         typography_records: &mut Vec<TypographyRecord>,
                         wrapper_stack: &mut Vec<OpenWrapper>,
                         cur_kind: &mut ContainerKind,
                         cur_id: &mut String,
                         cur_marker: &mut String,
                         cur_depth: &mut u8,
                         cur_block_style: &mut BlockStyle,
                         cur_computed_style: &mut Option<ComputedStyle>,
                         cur_inlines: &mut Vec<Inline>,
                         chapter_title: &mut String,
                         in_blockquote: usize,
                         in_footnote_aside: usize,
                         footnote_id: &mut String,
                         figure_image_block_idx: Option<usize>,
                         figure_image_count: u32,
                         doc_direction: WritingDirection,
                         emit_typography: bool,
                         image_size_records: &mut Vec<ImageSizeRecord>,
                         pending_block_image: &mut Option<PendingBlockImage>| {
        trim_inlines(cur_inlines);
        if cur_inlines.is_empty() {
            cur_id.clear();
            *cur_block_style = BlockStyle::default();
            *cur_computed_style = None;
            *pending_block_image = None;
            return;
        }
        if cur_inlines.len() == 1 {
            if let Some(pending) = pending_block_image.take() {
                if let Inline::InlineImage { resource_path, .. } = &cur_inlines[0] {
                    if *resource_path == pending.resource_path {
                        let img_idx = blocks.len() as u32;
                        blocks.push(Block::Image {
                            id: pending.id,
                            resource_path: pending.resource_path,
                            alt: pending.alt,
                            caption: pending.caption,
                            width_px: pending.width_px,
                            height_px: pending.height_px,
                        });
                        if let Some(mut rec) = pending.size_record {
                            rec.block_index = img_idx;
                            image_size_records.push(rec);
                        }
                        cur_inlines.clear();
                        cur_id.clear();
                        *cur_block_style = BlockStyle::default();
                        *cur_computed_style = None;
                        return;
                    }
                }
            }
        }
        *pending_block_image = None;
        let inlines = std::mem::take(cur_inlines);
        let id = std::mem::take(cur_id);
        let mut style = *cur_block_style;
        if style.direction == WritingDirection::Inherit && doc_direction != WritingDirection::Inherit
        {
            style.direction = doc_direction;
        }
        *cur_block_style = BlockStyle::default();
        let computed = cur_computed_style.take();

        if *cur_kind == ContainerKind::FigCaption {
            // Single-image figure: fold caption onto Block::Image.caption (matches v3 baseline, rendered once).
            if figure_image_count == 1 {
                if let Some(img_idx) = figure_image_block_idx {
                    if let Some(Block::Image { caption, .. }) = blocks.get_mut(img_idx) {
                        let mut cap_text = String::new();
                        for inl in &inlines {
                            inl.plain_text_into(&mut cap_text);
                        }
                        let cap_trimmed = cap_text.trim();
                        if !cap_trimmed.is_empty() {
                            *caption = cap_trimmed.to_string();
                            return;
                        }
                    }
                }
            }
            let block_idx = blocks.len() as u32;
            blocks.push(Block::Paragraph { id, style, inlines });
            if let Some(fig_wrapper) = wrapper_stack
                .iter_mut()
                .rev()
                .find(|w| w.kind == LayoutGroupKind::Figure)
            {
                if fig_wrapper.caption_block_index < 0 {
                    fig_wrapper.caption_block_index = block_idx as i32;
                }
            }
            if emit_typography {
                if let Some(ref comp) = computed {
                    if let Some(rec) = build_typography_record(block_idx, comp, doc_direction) {
                        typography_records.push(rec);
                    }
                }
            }
            return;
        }

        let effective_kind = if in_footnote_aside > 0 && *cur_kind == ContainerKind::Paragraph {
            ContainerKind::Footnote
        } else if in_blockquote > 0 && *cur_kind == ContainerKind::Paragraph {
            ContainerKind::BlockQuote
        } else {
            *cur_kind
        };

        let block_idx = blocks.len() as u32;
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
                let marker = std::mem::take(cur_marker);
                blocks.push(Block::ListItem {
                    id,
                    marker,
                    depth: *cur_depth,
                    style,
                    inlines,
                });
            }
            ContainerKind::Footnote => {
                let fn_id = if !id.is_empty() {
                    id
                } else {
                    std::mem::take(footnote_id)
                };
                let label = fn_id.clone();
                blocks.push(Block::Footnote {
                    id: fn_id,
                    label,
                    inlines,
                });
            }
            ContainerKind::FigCaption => {
                blocks.push(Block::Paragraph { id, style, inlines });
            }
        }

        if emit_typography {
            if let Some(ref comp) = computed {
                if let Some(rec) = build_typography_record(block_idx, comp, doc_direction) {
                    typography_records.push(rec);
                }
            }
        }
    };

    let close_wrapper_if_id = |wrapper_id: u32,
                               wrapper_stack: &mut Vec<OpenWrapper>,
                               finished_groups: &mut Vec<GroupRecord>,
                               block_len: usize,
                               emit_groups: bool| {
        if let Some(pos) = wrapper_stack
            .iter()
            .rposition(|w| w.group_id == wrapper_id)
        {
            // Close this wrapper and any unclosed nested wrappers above it to guarantee non-crossing ranges.
            while wrapper_stack.len() > pos {
                let w = wrapper_stack.pop().unwrap();
                let end_block = block_len as u32;
                if emit_groups && end_block > w.start_block {
                    let align = if w.style.is_horizontally_centered_by_margin() {
                        TextAlign::Center
                    } else {
                        w.style.text_align.unwrap_or(TextAlign::Inherit)
                    };
                    finished_groups.push(GroupRecord {
                        group_id: w.group_id,
                        parent_group_id: w.parent_group_id,
                        kind: w.kind,
                        start_block: w.start_block,
                        end_block_exclusive: end_block,
                        caption_block_index: w.caption_block_index,
                        align,
                        width: w.style.width,
                        max_width: w.style.max_width,
                        padding_top: w.style.padding_top,
                        padding_bottom: w.style.padding_bottom,
                        padding_start: w.style.effective_padding_start(w.dir),
                        padding_end: w.style.effective_padding_end(w.dir),
                        margin_top: w.style.margin_top,
                        margin_bottom: w.style.margin_bottom,
                        border_width_px_x100: w.style.border_width_px_x100,
                        border_style: w.style.border_style,
                        border_color_argb: w.style.border_color_argb,
                        background_color_argb: w.style.background_color_argb,
                    });
                }
            }
        }
    };

    let bytes = html.as_bytes();
    let len = bytes.len();
    let mut pos = 0;

    while pos < len {
        if bytes[pos] == b'<' {
            let tag_start_pos = pos;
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
                    if svg_depth == 0 && math_depth == 0 {
                        if in_pre {
                            pre_buf.push_str(text);
                        } else if skip_depth == 0 {
                            let target = if in_table && in_cell {
                                &mut cur_cell_inlines
                            } else {
                                &mut cur_inlines
                            };
                            let mut eff_style = style_stack.last().unwrap().clone();
                            if eff_style.color_argb == 0 {
                                eff_style.color_argb =
                                    dom_stack.last().map(|f| f.style.color_argb).unwrap_or(0);
                            }
                            push_inline_text(
                                target,
                                text,
                                eff_style,
                                link_stack.last().and_then(|l| l.as_ref()),
                            );
                        }
                    }
                    pos += 9 + end + 3;
                    continue;
                } else {
                    break;
                }
            }
            let Some(close_rel) = html[pos + 1..].find('>') else {
                break;
            };
            if close_rel > MAX_TAG_BYTES {
                pos += close_rel + 2;
                continue;
            }
            let raw_tag = &html[pos + 1..pos + 1 + close_rel];
            pos += close_rel + 2;

            let trimmed = raw_tag.trim();
            if trimmed.is_empty() || trimmed.starts_with('!') || trimmed.starts_with('?') {
                continue;
            }
            let is_closing = trimmed.starts_with('/');
            let is_self_closing_syntax = !is_closing && trimmed.ends_with('/');
            let tag_inner = trimmed
                .trim_start_matches('/')
                .trim_end_matches('/')
                .trim();
            let (tag_name, attrs) = parse_tag_attrs(tag_inner);
            if tag_name.is_empty() {
                continue;
            }
            let local_tag = tag_name.rsplit(':').next().unwrap_or(tag_name.as_str());
            let is_self_closing = is_self_closing_syntax || (!is_closing && is_void_html_tag(&tag_name));

            // Inside hidden subtree (display:none / visibility:hidden / hidden attr)
            if hidden_depth > 0 {
                if is_closing {
                    hidden_depth -= 1;
                } else if !is_self_closing {
                    hidden_depth += 1;
                }
                continue;
            }

            // Inside <math> capture
            if math_depth > 0 {
                if local_tag == "math" {
                    if is_closing {
                        math_depth -= 1;
                        if math_depth == 0 {
                            let math_xml = html[math_start_pos..pos].trim().to_string();
                            if caps.supports_math && !math_xml.is_empty() {
                                if math_display && !in_cell {
                                    flush_current(
                                        &mut blocks,
                                        &mut typography_records,
                                        &mut wrapper_stack,
                                        &mut cur_kind,
                                        &mut cur_id,
                                        &mut cur_marker,
                                        &mut cur_depth,
                                        &mut cur_block_style,
                                        &mut cur_computed_style,
                                        &mut cur_inlines,
                                        &mut chapter_title,
                                        in_blockquote,
                                        in_footnote_aside,
                                        &mut footnote_id,
                                        figure_image_block_idx,
                                        figure_image_count,
                                        doc_direction,
                                        emit_typography,
                                        &mut image_size_records,
                                        &mut pending_block_image,
                                    );
                                    blocks.push(Block::Math {
                                        id: std::mem::take(&mut math_id),
                                        format: MathFormat::MathMl,
                                        display: true,
                                        source: math_xml,
                                    });
                                } else {
                                    let target = if in_table && in_cell {
                                        &mut cur_cell_inlines
                                    } else {
                                        &mut cur_inlines
                                    };
                                    target.push(Inline::Math {
                                        format: MathFormat::MathMl,
                                        source: math_xml,
                                    });
                                }
                            } else if !caps.supports_math && fallback_reason == FallbackReason::None {
                                fallback_reason = FallbackReason::MathMl;
                                fallback_detail = "Chapter contains MathML equations".to_string();
                            }
                            math_id.clear();
                        }
                    } else if !is_self_closing {
                        math_depth += 1;
                    }
                }
                continue;
            }

            // Inside <svg> capture
            if svg_depth > 0 {
                if local_tag == "svg" {
                    if is_closing {
                        svg_depth -= 1;
                        if svg_depth == 0 {
                            if svg_shape_count == 0 {
                                if let Some(img_blk) = svg_image_block.take() {
                                    flush_current(
                                        &mut blocks,
                                        &mut typography_records,
                                        &mut wrapper_stack,
                                        &mut cur_kind,
                                        &mut cur_id,
                                        &mut cur_marker,
                                        &mut cur_depth,
                                        &mut cur_block_style,
                                        &mut cur_computed_style,
                                        &mut cur_inlines,
                                        &mut chapter_title,
                                        in_blockquote,
                                        in_footnote_aside,
                                        &mut footnote_id,
                                        figure_image_block_idx,
                                        figure_image_count,
                                        doc_direction,
                                        emit_typography,
                                        &mut image_size_records,
                                        &mut pending_block_image,
                                    );
                                    if in_figure {
                                        figure_image_block_idx = Some(blocks.len());
                                        figure_image_count += 1;
                                    }
                                    blocks.push(img_blk);
                                }
                            } else if caps.supports_svg {
                                let svg_xml = html[svg_start_pos..pos].trim().to_string();
                                flush_current(
                                    &mut blocks,
                                    &mut typography_records,
                                    &mut wrapper_stack,
                                    &mut cur_kind,
                                    &mut cur_id,
                                    &mut cur_marker,
                                    &mut cur_depth,
                                    &mut cur_block_style,
                                    &mut cur_computed_style,
                                    &mut cur_inlines,
                                    &mut chapter_title,
                                    in_blockquote,
                                    in_footnote_aside,
                                    &mut footnote_id,
                                    figure_image_block_idx,
                                    figure_image_count,
                                    doc_direction,
                                    emit_typography,
                                    &mut image_size_records,
                                    &mut pending_block_image,
                                );
                                blocks.push(Block::Svg {
                                    id: std::mem::take(&mut svg_id),
                                    svg_xml,
                                    width_px: svg_width_px,
                                    height_px: svg_height_px,
                                    alt: std::mem::take(&mut svg_alt),
                                });
                            } else if fallback_reason == FallbackReason::None {
                                fallback_reason = FallbackReason::ComplexSvg;
                                fallback_detail = format!(
                                    "Inline SVG diagram with {svg_shape_count} vector elements (SVG support disabled)"
                                );
                            }
                            svg_id.clear();
                            svg_alt.clear();
                            svg_image_block = None;
                            svg_shape_count = 0;
                        }
                    } else if !is_self_closing {
                        svg_depth += 1;
                    }
                } else if !is_closing {
                    if local_tag == "image" {
                        let src = attrs
                            .get("xlink:href")
                            .or_else(|| attrs.get("href"))
                            .cloned()
                            .unwrap_or_default();
                        let resolved = resolve_relative_path(href, &src);
                        if !resolved.is_empty() && svg_image_block.is_none() {
                            svg_image_block = Some(Block::Image {
                                id: attrs.get("id").cloned().unwrap_or_default(),
                                resource_path: resolved,
                                alt: svg_alt.clone(),
                                caption: String::new(),
                                width_px: parse_px_attr(attrs.get("width")),
                                height_px: parse_px_attr(attrs.get("height")),
                            });
                        }
                    } else if matches!(
                        local_tag,
                        "path"
                            | "circle"
                            | "rect"
                            | "polygon"
                            | "polyline"
                            | "ellipse"
                            | "line"
                            | "text"
                            | "use"
                    ) {
                        svg_shape_count += 1;
                    }
                }
                continue;
            }

            // Inside <audio> / <video> capture
            if active_media.is_some() {
                if !is_closing && local_tag == "source" {
                    if let Some(ref mut media) = active_media {
                        if media.src.is_empty() {
                            if let Some(raw_src) = attrs.get("src") {
                                let resolved = resolve_relative_path(href, raw_src);
                                if !resolved.is_empty() {
                                    media.src = resolved;
                                }
                            }
                        }
                    }
                    continue;
                }
                let matches_close = is_closing
                    && matches!(
                        (active_media.as_ref().map(|m| m.is_video), local_tag),
                        (Some(true), "video") | (Some(false), "audio")
                    );
                if matches_close {
                    let media = active_media.take().unwrap();
                    let style = style_stack.last().unwrap().clone();
                    let emitted_block_start = media.was_block_start
                        && !media.in_table_cell
                        && !media.src.is_empty();
                    emit_media_node(
                        media,
                        style,
                        link_stack.last().and_then(|l| l.as_ref()),
                        &mut cur_id,
                        &mut cur_inlines,
                        &mut cur_cell_inlines,
                    );
                    if emitted_block_start {
                        flush_current(
                            &mut blocks,
                            &mut typography_records,
                            &mut wrapper_stack,
                            &mut cur_kind,
                            &mut cur_id,
                            &mut cur_marker,
                            &mut cur_depth,
                            &mut cur_block_style,
                            &mut cur_computed_style,
                            &mut cur_inlines,
                            &mut chapter_title,
                            in_blockquote,
                            in_footnote_aside,
                            &mut footnote_id,
                            figure_image_block_idx,
                            figure_image_count,
                            doc_direction,
                            emit_typography,
                            &mut image_size_records,
                            &mut pending_block_image,
                        );
                    }
                }
                continue;
            }

            if in_style {
                if is_closing && tag_name == "style" {
                    let parsed = parse_stylesheet(&style_buf, &mut css_order);
                    if parsed.saw_remote_import {
                        chapter_unsupported_flags |= unsupported_layout_flags::REMOTE_STYLESHEET;
                    }
                    for r in parsed.rules {
                        if rules.len() >= MAX_RULES_PER_CHAPTER {
                            break;
                        }
                        rules.push(r);
                    }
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
                    "figure" => {
                        flush_current(
                            &mut blocks,
                            &mut typography_records,
                            &mut wrapper_stack,
                            &mut cur_kind,
                            &mut cur_id,
                            &mut cur_marker,
                            &mut cur_depth,
                            &mut cur_block_style,
                            &mut cur_computed_style,
                            &mut cur_inlines,
                            &mut chapter_title,
                            in_blockquote,
                            in_footnote_aside,
                            &mut footnote_id,
                            figure_image_block_idx,
                            figure_image_count,
                            doc_direction,
                            emit_typography,
                            &mut image_size_records,
                            &mut pending_block_image,
                        );
                        in_figure = false;
                        figure_image_block_idx = None;
                        figure_image_count = 0;
                        cur_kind = ContainerKind::Paragraph;
                    }
                    "aside" => {
                        flush_current(
                            &mut blocks,
                            &mut typography_records,
                            &mut wrapper_stack,
                            &mut cur_kind,
                            &mut cur_id,
                            &mut cur_marker,
                            &mut cur_depth,
                            &mut cur_block_style,
                            &mut cur_computed_style,
                            &mut cur_inlines,
                            &mut chapter_title,
                            in_blockquote,
                            in_footnote_aside,
                            &mut footnote_id,
                            figure_image_block_idx,
                            figure_image_count,
                            doc_direction,
                            emit_typography,
                            &mut image_size_records,
                            &mut pending_block_image,
                        );
                        if in_footnote_aside > 0 {
                            in_footnote_aside -= 1;
                            if in_footnote_aside == 0 {
                                footnote_id.clear();
                            }
                        }
                        cur_kind = ContainerKind::Paragraph;
                    }
                    "h1" | "h2" | "h3" | "h4" | "h5" | "h6" | "p" | "div" | "section"
                    | "article" | "header" | "footer" | "figcaption" | "li" | "dt" | "dd" => {
                        if !in_table {
                            flush_current(
                                &mut blocks,
                                &mut typography_records,
                                &mut wrapper_stack,
                                &mut cur_kind,
                                &mut cur_id,
                                &mut cur_marker,
                                &mut cur_depth,
                                &mut cur_block_style,
                                &mut cur_computed_style,
                                &mut cur_inlines,
                                &mut chapter_title,
                                in_blockquote,
                                in_footnote_aside,
                                &mut footnote_id,
                                figure_image_block_idx,
                                figure_image_count,
                                doc_direction,
                                emit_typography,
                                &mut image_size_records,
                                &mut pending_block_image,
                            );
                            cur_kind = ContainerKind::Paragraph;
                        }
                    }
                    "blockquote" => {
                        flush_current(
                            &mut blocks,
                            &mut typography_records,
                            &mut wrapper_stack,
                            &mut cur_kind,
                            &mut cur_id,
                            &mut cur_marker,
                            &mut cur_depth,
                            &mut cur_block_style,
                            &mut cur_computed_style,
                            &mut cur_inlines,
                            &mut chapter_title,
                            in_blockquote,
                            in_footnote_aside,
                            &mut footnote_id,
                            figure_image_block_idx,
                            figure_image_count,
                            doc_direction,
                            emit_typography,
                            &mut image_size_records,
                            &mut pending_block_image,
                        );
                        in_blockquote = in_blockquote.saturating_sub(1);
                        cur_kind = ContainerKind::Paragraph;
                    }
                    "ul" | "ol" => {
                        flush_current(
                            &mut blocks,
                            &mut typography_records,
                            &mut wrapper_stack,
                            &mut cur_kind,
                            &mut cur_id,
                            &mut cur_marker,
                            &mut cur_depth,
                            &mut cur_block_style,
                            &mut cur_computed_style,
                            &mut cur_inlines,
                            &mut chapter_title,
                            in_blockquote,
                            in_footnote_aside,
                            &mut footnote_id,
                            figure_image_block_idx,
                            figure_image_count,
                            doc_direction,
                            emit_typography,
                            &mut image_size_records,
                            &mut pending_block_image,
                        );
                        list_stack.pop();
                        cur_kind = ContainerKind::Paragraph;
                    }
                    "thead" => {
                        in_thead = false;
                    }
                    "table" => {
                        if in_table {
                            if in_cell {
                                trim_inlines(&mut cur_cell_inlines);
                                cur_row_cells.push(TableCell {
                                    inlines: std::mem::take(&mut cur_cell_inlines),
                                    col_span: cur_cell_col_span,
                                    row_span: cur_cell_row_span,
                                    align: cur_cell_align,
                                });
                            }
                            if !cur_row_cells.is_empty() {
                                table_rows.push(TableRow {
                                    is_header: cur_row_is_header || in_thead,
                                    cells: std::mem::take(&mut cur_row_cells),
                                });
                                cur_row_is_header = false;
                            }
                            let max_cols = table_rows
                                .iter()
                                .map(|r| r.cells.iter().map(|c| c.col_span as usize).sum::<usize>())
                                .max()
                                .unwrap_or(0);
                            if caps.max_table_columns > 0
                                && max_cols > caps.max_table_columns as usize
                                && fallback_reason == FallbackReason::None
                            {
                                fallback_reason = FallbackReason::ComplexTable;
                                fallback_detail = format!("Wide table with {max_cols} columns");
                            }
                            if !table_rows.is_empty() {
                                let tbl_block_idx = blocks.len() as u32;
                                blocks.push(Block::Table {
                                    id: std::mem::take(&mut table_id),
                                    rows: std::mem::take(&mut table_rows),
                                });
                                if emit_table_headers {
                                    table_header_records.push(TableHeaderRecord {
                                        block_index: tbl_block_idx,
                                        has_any_header: table_has_any_header,
                                        cells: std::mem::take(&mut table_header_cells),
                                    });
                                }
                            }
                            table_header_cells.clear();
                            table_has_any_header = false;
                            in_table = false;
                            in_thead = false;
                            in_cell = false;
                        }
                    }
                    "tr" => {
                        if in_table {
                            if in_cell {
                                trim_inlines(&mut cur_cell_inlines);
                                cur_row_cells.push(TableCell {
                                    inlines: std::mem::take(&mut cur_cell_inlines),
                                    col_span: cur_cell_col_span,
                                    row_span: cur_cell_row_span,
                                    align: cur_cell_align,
                                });
                                in_cell = false;
                            }
                            if !cur_row_cells.is_empty() {
                                table_rows.push(TableRow {
                                    is_header: cur_row_is_header || in_thead,
                                    cells: std::mem::take(&mut cur_row_cells),
                                });
                            }
                            cur_row_is_header = false;
                        }
                    }
                    "td" | "th" => {
                        if in_table && in_cell {
                            trim_inlines(&mut cur_cell_inlines);
                            cur_row_cells.push(TableCell {
                                inlines: std::mem::take(&mut cur_cell_inlines),
                                col_span: cur_cell_col_span,
                                row_span: cur_cell_row_span,
                                align: cur_cell_align,
                            });
                            in_cell = false;
                        }
                    }
                    "rp" => {
                        in_rp = false;
                    }
                    "rt" => {
                        if in_ruby && in_rt {
                            let base = ruby_base.trim().to_string();
                            let ann = ruby_rt.trim().to_string();
                            if !base.is_empty() {
                                let target = if in_table && in_cell {
                                    &mut cur_cell_inlines
                                } else {
                                    &mut cur_inlines
                                };
                                target.push(Inline::Ruby {
                                    base,
                                    annotation: ann,
                                });
                            }
                            ruby_base.clear();
                            ruby_rt.clear();
                            in_rt = false;
                        }
                    }
                    "ruby" => {
                        if in_ruby {
                            let base = ruby_base.trim().to_string();
                            let ann = ruby_rt.trim().to_string();
                            if !base.is_empty() {
                                let target = if in_table && in_cell {
                                    &mut cur_cell_inlines
                                } else {
                                    &mut cur_inlines
                                };
                                target.push(Inline::Ruby {
                                    base,
                                    annotation: ann,
                                });
                            }
                            ruby_base.clear();
                            ruby_rt.clear();
                            in_ruby = false;
                            in_rt = false;
                            in_rp = false;
                        }
                    }
                    "a" => {
                        if link_stack.len() > 1 {
                            link_stack.pop();
                        }
                    }
                    _ => {}
                }

                // Pop matching DOM frame(s) and close any wrappers / inline styles they opened.
                if let Some(match_idx) = dom_stack.iter().rposition(|f| f.node.tag == tag_name) {
                    while dom_stack.len() > match_idx {
                        let frame = dom_stack.pop().unwrap();
                        if frame.pushed_inline_style && style_stack.len() > 1 {
                            style_stack.pop();
                        }
                        if let Some(wid) = frame.opened_wrapper_id {
                            close_wrapper_if_id(
                                wid,
                                &mut wrapper_stack,
                                &mut finished_groups,
                                blocks.len(),
                                emit_groups,
                            );
                        }
                        if frame.style.force_break_after {
                            force_page_break(&mut blocks);
                        }
                    }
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
            if local_tag == "script" {
                let script_type = attrs
                    .get("type")
                    .map(|v| v.trim().to_ascii_lowercase())
                    .unwrap_or_default();
                let is_data_script = script_type.contains("json") || script_type == "text/template";
                if !is_data_script && fallback_reason == FallbackReason::None {
                    fallback_reason = FallbackReason::ScriptRequired;
                    fallback_detail = "Chapter contains executable <script> content".to_string();
                }
                if !is_self_closing {
                    skip_depth += 1;
                }
                continue;
            }
            if matches!(local_tag, "head" | "noscript") {
                if !is_self_closing {
                    skip_depth += 1;
                }
                continue;
            }
            if skip_depth > 0 {
                continue;
            }

            // Build ElementNode and resolve bounded CSS cascade against element stack
            let el_node = ElementNode {
                tag: tag_name.clone(),
                id: attrs.get("id").filter(|s| !s.is_empty()).cloned(),
                classes: attrs
                    .get("class")
                    .map(|c| c.split_whitespace().map(|s| s.to_string()).collect())
                    .unwrap_or_default(),
            };
            let parent_style = dom_stack
                .last()
                .map(|f| f.style.clone())
                .unwrap_or_else(ComputedStyle::default);
            let mut el_style = rules.resolve_element_style_with(
                &dom_stack,
                &el_node,
                |f| &f.node,
                attrs.get("style").map(|s| s.as_str()),
                &parent_style,
                doc_direction,
            );

            // Honor HTML `dir` attribute as explicit direction override
            if let Some(attr_dir) = parse_dir_attr(attrs.get("dir")) {
                el_style.direction = attr_dir;
                el_style.direction_explicit = true;
            } else if !el_style.direction_explicit
                && el_style.direction == WritingDirection::Inherit
            {
                // Infer RTL direction from `xml:lang` / `lang` when neither `dir` nor CSS specifies it
                if let Some(lang_dir) = parse_lang_rtl_direction(&attrs) {
                    el_style.direction = lang_dir;
                    el_style.direction_explicit = true;
                }
            }
            // Honor legacy HTML `<font color="...">` attribute when CSS did not override color
            if tag_name == "font" && el_style.color_argb == parent_style.color_argb {
                if let Some(raw_color) = attrs.get("color") {
                    if let Some(parsed) = parse_css_color(&raw_color.trim().to_ascii_lowercase()) {
                        el_style.color_argb = parsed;
                    }
                }
            }

            if matches!(tag_name.as_str(), "html" | "body") {
                if el_style.direction != WritingDirection::Inherit {
                    doc_direction = el_style.direction;
                }
                if !is_self_closing {
                    dom_stack.push(DomFrame {
                        node: el_node,
                        style: el_style,
                        pushed_inline_style: false,
                        opened_wrapper_id: None,
                    });
                }
                continue;
            }

            // Content-affecting visibility (evaluated identically regardless of feature_mask)
            if el_style.display_none || el_style.visibility_hidden || attrs.contains_key("hidden") {
                if !is_self_closing {
                    hidden_depth = 1;
                }
                continue;
            }

            // Record unsupported layout flags on rendered elements without forcing WebView fallback.
            // The host UI surfaces a non-blocking notice with a one-tap switch to Compatibility mode.
            if el_style.unsupported_flags != 0 {
                chapter_unsupported_flags |= el_style.unsupported_flags;
            }

            if local_tag == "math" {
                if is_self_closing {
                    if !caps.supports_math && fallback_reason == FallbackReason::None {
                        fallback_reason = FallbackReason::MathMl;
                        fallback_detail = "Chapter contains MathML equations".to_string();
                    }
                } else {
                    math_depth = 1;
                    math_start_pos = tag_start_pos;
                    math_id = attrs.get("id").cloned().unwrap_or_default();
                    math_display = attrs
                        .get("display")
                        .map(|v| v.trim().eq_ignore_ascii_case("block"))
                        .unwrap_or(false);
                }
                continue;
            }

            if local_tag == "svg" {
                if !is_self_closing {
                    svg_depth = 1;
                    svg_start_pos = tag_start_pos;
                    svg_id = attrs.get("id").cloned().unwrap_or_default();
                    svg_alt = attrs
                        .get("aria-label")
                        .or_else(|| attrs.get("title"))
                        .cloned()
                        .unwrap_or_default();
                    svg_width_px = parse_px_attr(attrs.get("width"));
                    svg_height_px = parse_px_attr(attrs.get("height"));
                    svg_shape_count = 0;
                    svg_image_block = None;
                }
                continue;
            }

            if local_tag == "audio" || local_tag == "video" {
                let in_table_cell = in_table && in_cell;
                if in_table && !in_cell {
                    continue;
                }
                let src = attrs
                    .get("src")
                    .map(|raw| resolve_relative_path(href, raw))
                    .unwrap_or_default();
                let media = ActiveMedia {
                    is_video: local_tag == "video",
                    id: attrs.get("id").cloned().unwrap_or_default(),
                    src,
                    title: attrs
                        .get("title")
                        .or_else(|| attrs.get("aria-label"))
                        .map(|s| s.trim().to_string())
                        .unwrap_or_default(),
                    fallback_text: String::new(),
                    in_table_cell,
                    was_block_start: !in_table_cell && cur_inlines.is_empty(),
                };
                if is_self_closing {
                    let style = style_stack.last().unwrap().clone();
                    let emitted_block_start = media.was_block_start
                        && !media.in_table_cell
                        && !media.src.is_empty();
                    emit_media_node(
                        media,
                        style,
                        link_stack.last().and_then(|l| l.as_ref()),
                        &mut cur_id,
                        &mut cur_inlines,
                        &mut cur_cell_inlines,
                    );
                    if emitted_block_start {
                        flush_current(
                            &mut blocks,
                            &mut typography_records,
                            &mut wrapper_stack,
                            &mut cur_kind,
                            &mut cur_id,
                            &mut cur_marker,
                            &mut cur_depth,
                            &mut cur_block_style,
                            &mut cur_computed_style,
                            &mut cur_inlines,
                            &mut chapter_title,
                            in_blockquote,
                            in_footnote_aside,
                            &mut footnote_id,
                            figure_image_block_idx,
                            figure_image_count,
                            doc_direction,
                            emit_typography,
                            &mut image_size_records,
                            &mut pending_block_image,
                        );
                    }
                } else {
                    active_media = Some(media);
                }
                continue;
            }

            // Only block containers participate. Keep table cells and figure contents together.
            let can_break = !in_table && !in_figure && !in_pre && matches!(
                tag_name.as_str(),
                "figure" | "aside" | "h1" | "h2" | "h3" | "h4" | "h5" | "h6"
                    | "p" | "div" | "section" | "article" | "header" | "footer"
                    | "dt" | "dd" | "blockquote" | "ul" | "ol" | "li" | "pre" | "table"
            );
            el_style.force_break_after &= can_break;
            if can_break && el_style.force_break_before {
                flush_current(
                    &mut blocks,
                    &mut typography_records,
                    &mut wrapper_stack,
                    &mut cur_kind,
                    &mut cur_id,
                    &mut cur_marker,
                    &mut cur_depth,
                    &mut cur_block_style,
                    &mut cur_computed_style,
                    &mut cur_inlines,
                    &mut chapter_title,
                    in_blockquote,
                    in_footnote_aside,
                    &mut footnote_id,
                    figure_image_block_idx,
                    figure_image_count,
                    doc_direction,
                    emit_typography,
                    &mut image_size_records,
                    &mut pending_block_image,
                );
                force_page_break(&mut blocks);
            }

            let mut pushed_inline_style = false;
            let mut opened_wrapper_id: Option<u32> = None;

            let attr_dir = if el_style.direction_explicit {
                Some(el_style.direction)
            } else {
                parse_dir_attr(attrs.get("dir"))
            };
            let resolved_align = el_style
                .text_align
                .or_else(|| parse_align_attr(attrs.get("align")));

            match tag_name.as_str() {
                "figure" => {
                    flush_current(
                        &mut blocks,
                        &mut typography_records,
                        &mut wrapper_stack,
                        &mut cur_kind,
                        &mut cur_id,
                        &mut cur_marker,
                        &mut cur_depth,
                        &mut cur_block_style,
                        &mut cur_computed_style,
                        &mut cur_inlines,
                        &mut chapter_title,
                        in_blockquote,
                        in_footnote_aside,
                        &mut footnote_id,
                        figure_image_block_idx,
                        figure_image_count,
                        doc_direction,
                        emit_typography,
                        &mut image_size_records,
                        &mut pending_block_image,
                    );
                    in_figure = true;
                    figure_image_block_idx = None;
                    figure_image_count = 0;
                    if !is_self_closing {
                        let gid = next_group_id;
                        next_group_id = next_group_id.saturating_add(1);
                        let parent_gid = wrapper_stack.last().map(|w| w.group_id).unwrap_or(0);
                        wrapper_stack.push(OpenWrapper {
                            group_id: gid,
                            parent_group_id: parent_gid,
                            kind: LayoutGroupKind::Figure,
                            start_block: blocks.len() as u32,
                            caption_block_index: -1,
                            style: el_style.clone(),
                            dir: if el_style.direction != WritingDirection::Inherit {
                                el_style.direction
                            } else {
                                doc_direction
                            },
                            figure_image_count: 0,
                        });
                        opened_wrapper_id = Some(gid);
                    }
                }
                "figcaption" => {
                    flush_current(
                        &mut blocks,
                        &mut typography_records,
                        &mut wrapper_stack,
                        &mut cur_kind,
                        &mut cur_id,
                        &mut cur_marker,
                        &mut cur_depth,
                        &mut cur_block_style,
                        &mut cur_computed_style,
                        &mut cur_inlines,
                        &mut chapter_title,
                        in_blockquote,
                        in_footnote_aside,
                        &mut footnote_id,
                        figure_image_block_idx,
                        figure_image_count,
                        doc_direction,
                        emit_typography,
                        &mut image_size_records,
                        &mut pending_block_image,
                    );
                    cur_kind = ContainerKind::FigCaption;
                    cur_id = attrs.get("id").cloned().unwrap_or_default();
                    cur_computed_style = Some(el_style.clone());
                    if let Some(align) = resolved_align {
                        cur_block_style.align = align;
                    }
                }
                "aside" => {
                    flush_current(
                        &mut blocks,
                        &mut typography_records,
                        &mut wrapper_stack,
                        &mut cur_kind,
                        &mut cur_id,
                        &mut cur_marker,
                        &mut cur_depth,
                        &mut cur_block_style,
                        &mut cur_computed_style,
                        &mut cur_inlines,
                        &mut chapter_title,
                        in_blockquote,
                        in_footnote_aside,
                        &mut footnote_id,
                        figure_image_block_idx,
                        figure_image_count,
                        doc_direction,
                        emit_typography,
                        &mut image_size_records,
                        &mut pending_block_image,
                    );
                    let epub_type = attrs
                        .get("epub:type")
                        .or_else(|| attrs.get("type"))
                        .map(|s| s.to_ascii_lowercase())
                        .unwrap_or_default();
                    let role = attrs
                        .get("role")
                        .map(|s| s.to_ascii_lowercase())
                        .unwrap_or_default();
                    let is_fn = epub_type
                        .split_whitespace()
                        .any(|t| matches!(t, "footnote" | "endnote" | "rearnote"))
                        || role
                            .split_whitespace()
                            .any(|r| matches!(r, "doc-footnote" | "doc-endnote"));
                    if is_fn && !is_self_closing {
                        in_footnote_aside += 1;
                        if let Some(id) = attrs.get("id") {
                            footnote_id = id.clone();
                        }
                        cur_kind = ContainerKind::Footnote;
                        cur_computed_style = Some(el_style.clone());
                    } else if !is_self_closing && el_style.has_box_cues() {
                        let gid = next_group_id;
                        next_group_id = next_group_id.saturating_add(1);
                        let parent_gid = wrapper_stack.last().map(|w| w.group_id).unwrap_or(0);
                        wrapper_stack.push(OpenWrapper {
                            group_id: gid,
                            parent_group_id: parent_gid,
                            kind: LayoutGroupKind::Callout,
                            start_block: blocks.len() as u32,
                            caption_block_index: -1,
                            style: el_style.clone(),
                            dir: if el_style.direction != WritingDirection::Inherit {
                                el_style.direction
                            } else {
                                doc_direction
                            },
                            figure_image_count: 0,
                        });
                        opened_wrapper_id = Some(gid);
                    }
                }
                "h1" | "h2" | "h3" | "h4" | "h5" | "h6" => {
                    flush_current(
                        &mut blocks,
                        &mut typography_records,
                        &mut wrapper_stack,
                        &mut cur_kind,
                        &mut cur_id,
                        &mut cur_marker,
                        &mut cur_depth,
                        &mut cur_block_style,
                        &mut cur_computed_style,
                        &mut cur_inlines,
                        &mut chapter_title,
                        in_blockquote,
                        in_footnote_aside,
                        &mut footnote_id,
                        figure_image_block_idx,
                        figure_image_count,
                        doc_direction,
                        emit_typography,
                        &mut image_size_records,
                        &mut pending_block_image,
                    );
                    let level = tag_name.as_bytes()[1].saturating_sub(b'0').clamp(1, 6);
                    cur_kind = ContainerKind::Heading(level);
                    cur_id = attrs.get("id").cloned().unwrap_or_default();
                    cur_computed_style = Some(el_style.clone());
                    if let Some(align) = resolved_align {
                        cur_block_style.align = align;
                    }
                    if let Some(d) = attr_dir {
                        cur_block_style.direction = d;
                    }
                }
                "p" | "div" | "section" | "article" | "header" | "footer" => {
                    if !in_table {
                        flush_current(
                            &mut blocks,
                            &mut typography_records,
                            &mut wrapper_stack,
                            &mut cur_kind,
                            &mut cur_id,
                            &mut cur_marker,
                            &mut cur_depth,
                            &mut cur_block_style,
                            &mut cur_computed_style,
                            &mut cur_inlines,
                            &mut chapter_title,
                            in_blockquote,
                            in_footnote_aside,
                            &mut footnote_id,
                            figure_image_block_idx,
                            figure_image_count,
                            doc_direction,
                            emit_typography,
                            &mut image_size_records,
                            &mut pending_block_image,
                        );
                        if !is_self_closing
                            && matches!(
                                tag_name.as_str(),
                                "div" | "section" | "article" | "header" | "footer"
                            )
                            && el_style.has_box_cues()
                        {
                            let gid = next_group_id;
                            next_group_id = next_group_id.saturating_add(1);
                            let parent_gid = wrapper_stack.last().map(|w| w.group_id).unwrap_or(0);
                            wrapper_stack.push(OpenWrapper {
                                group_id: gid,
                                parent_group_id: parent_gid,
                                kind: LayoutGroupKind::Box,
                                start_block: blocks.len() as u32,
                                caption_block_index: -1,
                                style: el_style.clone(),
                                dir: if el_style.direction != WritingDirection::Inherit {
                                    el_style.direction
                                } else {
                                    doc_direction
                                },
                                figure_image_count: 0,
                            });
                            opened_wrapper_id = Some(gid);
                        }
                        cur_kind = ContainerKind::Paragraph;
                        cur_computed_style = Some(el_style.clone());
                        if let Some(id) = attrs.get("id") {
                            cur_id = id.clone();
                        }
                        if let Some(align) = resolved_align {
                            cur_block_style.align = align;
                        }
                        if let Some(d) = attr_dir {
                            cur_block_style.direction = d;
                        }
                    }
                }
                "dt" => {
                    flush_current(
                        &mut blocks,
                        &mut typography_records,
                        &mut wrapper_stack,
                        &mut cur_kind,
                        &mut cur_id,
                        &mut cur_marker,
                        &mut cur_depth,
                        &mut cur_block_style,
                        &mut cur_computed_style,
                        &mut cur_inlines,
                        &mut chapter_title,
                        in_blockquote,
                        in_footnote_aside,
                        &mut footnote_id,
                        figure_image_block_idx,
                        figure_image_count,
                        doc_direction,
                        emit_typography,
                        &mut image_size_records,
                        &mut pending_block_image,
                    );
                    cur_kind = ContainerKind::Paragraph;
                    cur_computed_style = Some(el_style.clone());
                    if let Some(id) = attrs.get("id") {
                        cur_id = id.clone();
                    }
                    if !is_self_closing {
                        let next = style_stack.last().unwrap().clone().with_flag(InlineStyle::BOLD);
                        style_stack.push(next);
                        pushed_inline_style = true;
                    }
                }
                "dd" => {
                    flush_current(
                        &mut blocks,
                        &mut typography_records,
                        &mut wrapper_stack,
                        &mut cur_kind,
                        &mut cur_id,
                        &mut cur_marker,
                        &mut cur_depth,
                        &mut cur_block_style,
                        &mut cur_computed_style,
                        &mut cur_inlines,
                        &mut chapter_title,
                        in_blockquote,
                        in_footnote_aside,
                        &mut footnote_id,
                        figure_image_block_idx,
                        figure_image_count,
                        doc_direction,
                        emit_typography,
                        &mut image_size_records,
                        &mut pending_block_image,
                    );
                    cur_kind = ContainerKind::ListItem;
                    cur_computed_style = Some(el_style.clone());
                    cur_marker.clear();
                    cur_depth = 1;
                    if let Some(id) = attrs.get("id") {
                        cur_id = id.clone();
                    }
                }
                "blockquote" => {
                    flush_current(
                        &mut blocks,
                        &mut typography_records,
                        &mut wrapper_stack,
                        &mut cur_kind,
                        &mut cur_id,
                        &mut cur_marker,
                        &mut cur_depth,
                        &mut cur_block_style,
                        &mut cur_computed_style,
                        &mut cur_inlines,
                        &mut chapter_title,
                        in_blockquote,
                        in_footnote_aside,
                        &mut footnote_id,
                        figure_image_block_idx,
                        figure_image_count,
                        doc_direction,
                        emit_typography,
                        &mut image_size_records,
                        &mut pending_block_image,
                    );
                    if !is_self_closing && el_style.has_box_cues() {
                        let gid = next_group_id;
                        next_group_id = next_group_id.saturating_add(1);
                        let parent_gid = wrapper_stack.last().map(|w| w.group_id).unwrap_or(0);
                        wrapper_stack.push(OpenWrapper {
                            group_id: gid,
                            parent_group_id: parent_gid,
                            kind: LayoutGroupKind::Callout,
                            start_block: blocks.len() as u32,
                            caption_block_index: -1,
                            style: el_style.clone(),
                            dir: if el_style.direction != WritingDirection::Inherit {
                                el_style.direction
                            } else {
                                doc_direction
                            },
                            figure_image_count: 0,
                        });
                        opened_wrapper_id = Some(gid);
                    }
                    in_blockquote += 1;
                    cur_kind = ContainerKind::BlockQuote;
                    cur_computed_style = Some(el_style.clone());
                    if let Some(id) = attrs.get("id") {
                        cur_id = id.clone();
                    }
                    if let Some(d) = attr_dir {
                        cur_block_style.direction = d;
                    }
                }
                "ul" => {
                    flush_current(
                        &mut blocks,
                        &mut typography_records,
                        &mut wrapper_stack,
                        &mut cur_kind,
                        &mut cur_id,
                        &mut cur_marker,
                        &mut cur_depth,
                        &mut cur_block_style,
                        &mut cur_computed_style,
                        &mut cur_inlines,
                        &mut chapter_title,
                        in_blockquote,
                        in_footnote_aside,
                        &mut footnote_id,
                        figure_image_block_idx,
                        figure_image_count,
                        doc_direction,
                        emit_typography,
                        &mut image_size_records,
                        &mut pending_block_image,
                    );
                    if !is_self_closing && el_style.has_box_cues() {
                        let gid = next_group_id;
                        next_group_id = next_group_id.saturating_add(1);
                        let parent_gid = wrapper_stack.last().map(|w| w.group_id).unwrap_or(0);
                        wrapper_stack.push(OpenWrapper {
                            group_id: gid,
                            parent_group_id: parent_gid,
                            kind: LayoutGroupKind::ListGroup,
                            start_block: blocks.len() as u32,
                            caption_block_index: -1,
                            style: el_style.clone(),
                            dir: if el_style.direction != WritingDirection::Inherit {
                                el_style.direction
                            } else {
                                doc_direction
                            },
                            figure_image_count: 0,
                        });
                        opened_wrapper_id = Some(gid);
                    }
                    list_stack.push((false, 0));
                }
                "ol" => {
                    flush_current(
                        &mut blocks,
                        &mut typography_records,
                        &mut wrapper_stack,
                        &mut cur_kind,
                        &mut cur_id,
                        &mut cur_marker,
                        &mut cur_depth,
                        &mut cur_block_style,
                        &mut cur_computed_style,
                        &mut cur_inlines,
                        &mut chapter_title,
                        in_blockquote,
                        in_footnote_aside,
                        &mut footnote_id,
                        figure_image_block_idx,
                        figure_image_count,
                        doc_direction,
                        emit_typography,
                        &mut image_size_records,
                        &mut pending_block_image,
                    );
                    if !is_self_closing && el_style.has_box_cues() {
                        let gid = next_group_id;
                        next_group_id = next_group_id.saturating_add(1);
                        let parent_gid = wrapper_stack.last().map(|w| w.group_id).unwrap_or(0);
                        wrapper_stack.push(OpenWrapper {
                            group_id: gid,
                            parent_group_id: parent_gid,
                            kind: LayoutGroupKind::ListGroup,
                            start_block: blocks.len() as u32,
                            caption_block_index: -1,
                            style: el_style.clone(),
                            dir: if el_style.direction != WritingDirection::Inherit {
                                el_style.direction
                            } else {
                                doc_direction
                            },
                            figure_image_count: 0,
                        });
                        opened_wrapper_id = Some(gid);
                    }
                    list_stack.push((true, 0));
                }
                "li" => {
                    flush_current(
                        &mut blocks,
                        &mut typography_records,
                        &mut wrapper_stack,
                        &mut cur_kind,
                        &mut cur_id,
                        &mut cur_marker,
                        &mut cur_depth,
                        &mut cur_block_style,
                        &mut cur_computed_style,
                        &mut cur_inlines,
                        &mut chapter_title,
                        in_blockquote,
                        in_footnote_aside,
                        &mut footnote_id,
                        figure_image_block_idx,
                        figure_image_count,
                        doc_direction,
                        emit_typography,
                        &mut image_size_records,
                        &mut pending_block_image,
                    );
                    cur_kind = ContainerKind::ListItem;
                    cur_computed_style = Some(el_style.clone());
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
                    if let Some(d) = attr_dir {
                        cur_block_style.direction = d;
                    }
                }
                "pre" => {
                    flush_current(
                        &mut blocks,
                        &mut typography_records,
                        &mut wrapper_stack,
                        &mut cur_kind,
                        &mut cur_id,
                        &mut cur_marker,
                        &mut cur_depth,
                        &mut cur_block_style,
                        &mut cur_computed_style,
                        &mut cur_inlines,
                        &mut chapter_title,
                        in_blockquote,
                        in_footnote_aside,
                        &mut footnote_id,
                        figure_image_block_idx,
                        figure_image_count,
                        doc_direction,
                        emit_typography,
                        &mut image_size_records,
                        &mut pending_block_image,
                    );
                    in_pre = true;
                    pre_buf.clear();
                    pre_id = attrs.get("id").cloned().unwrap_or_default();
                }
                "hr" => {
                    flush_current(
                        &mut blocks,
                        &mut typography_records,
                        &mut wrapper_stack,
                        &mut cur_kind,
                        &mut cur_id,
                        &mut cur_marker,
                        &mut cur_depth,
                        &mut cur_block_style,
                        &mut cur_computed_style,
                        &mut cur_inlines,
                        &mut chapter_title,
                        in_blockquote,
                        in_footnote_aside,
                        &mut footnote_id,
                        figure_image_block_idx,
                        figure_image_count,
                        doc_direction,
                        emit_typography,
                        &mut image_size_records,
                        &mut pending_block_image,
                    );
                    blocks.push(Block::ThematicBreak);
                }
                "mbp:pagebreak" => {
                    flush_current(
                        &mut blocks,
                        &mut typography_records,
                        &mut wrapper_stack,
                        &mut cur_kind,
                        &mut cur_id,
                        &mut cur_marker,
                        &mut cur_depth,
                        &mut cur_block_style,
                        &mut cur_computed_style,
                        &mut cur_inlines,
                        &mut chapter_title,
                        in_blockquote,
                        in_footnote_aside,
                        &mut footnote_id,
                        figure_image_block_idx,
                        figure_image_count,
                        doc_direction,
                        emit_typography,
                        &mut image_size_records,
                        &mut pending_block_image,
                    );
                    blocks.push(Block::PageBreak);
                }
                "br" => {
                    if in_pre {
                        pre_buf.push('\n');
                    } else if in_table && in_cell {
                        if !cur_cell_inlines.is_empty() {
                            cur_cell_inlines.push(Inline::LineBreak);
                        }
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
                        if in_table && in_cell {
                            cur_cell_inlines.push(Inline::InlineImage {
                                resource_path: resolved,
                                alt,
                            });
                        } else if in_figure && cur_inlines.is_empty() {
                            let img_idx = blocks.len();
                            figure_image_block_idx = Some(img_idx);
                            figure_image_count += 1;
                            if let Some(fig_w) = wrapper_stack
                                .iter_mut()
                                .rev()
                                .find(|w| w.kind == LayoutGroupKind::Figure)
                            {
                                fig_w.figure_image_count += 1;
                            }
                            blocks.push(Block::Image {
                                id: attrs.get("id").cloned().unwrap_or_default(),
                                resource_path: resolved,
                                alt,
                                caption: attrs.get("title").cloned().unwrap_or_default(),
                                width_px: parse_px_attr(attrs.get("width")),
                                height_px: parse_px_attr(attrs.get("height")),
                            });
                            if emit_image_size {
                                if let Some(rec) = build_image_size_record(
                                    img_idx as u32,
                                    &el_style,
                                    &attrs,
                                    &wrapper_stack,
                                    emit_groups,
                                ) {
                                    image_size_records.push(rec);
                                }
                            }
                        } else if cur_inlines.is_empty() {
                            let size_record = if emit_image_size {
                                build_image_size_record(
                                    blocks.len() as u32,
                                    &el_style,
                                    &attrs,
                                    &wrapper_stack,
                                    emit_groups,
                                )
                            } else {
                                None
                            };
                            pending_block_image = Some(PendingBlockImage {
                                id: attrs.get("id").cloned().unwrap_or_default(),
                                resource_path: resolved.clone(),
                                alt: alt.clone(),
                                caption: attrs.get("title").cloned().unwrap_or_default(),
                                width_px: parse_px_attr(attrs.get("width")),
                                height_px: parse_px_attr(attrs.get("height")),
                                size_record,
                            });
                            cur_inlines.push(Inline::InlineImage {
                                resource_path: resolved,
                                alt,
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
                        &mut typography_records,
                        &mut wrapper_stack,
                        &mut cur_kind,
                        &mut cur_id,
                        &mut cur_marker,
                        &mut cur_depth,
                        &mut cur_block_style,
                        &mut cur_computed_style,
                        &mut cur_inlines,
                        &mut chapter_title,
                        in_blockquote,
                        in_footnote_aside,
                        &mut footnote_id,
                        figure_image_block_idx,
                        figure_image_count,
                        doc_direction,
                        emit_typography,
                        &mut image_size_records,
                        &mut pending_block_image,
                    );
                    in_table = true;
                    in_thead = false;
                    table_id = attrs.get("id").cloned().unwrap_or_default();
                    table_rows.clear();
                    table_header_cells.clear();
                    table_has_any_header = false;
                    cur_row_cells.clear();
                    cur_row_is_header = false;
                    cur_cell_inlines.clear();
                    in_cell = false;
                }
                "thead" => {
                    if in_table && !is_self_closing {
                        in_thead = true;
                    }
                }
                "td" | "th" => {
                    if in_table {
                        if in_cell {
                            trim_inlines(&mut cur_cell_inlines);
                            cur_row_cells.push(TableCell {
                                inlines: std::mem::take(&mut cur_cell_inlines),
                                col_span: cur_cell_col_span,
                                row_span: cur_cell_row_span,
                                align: cur_cell_align,
                            });
                        }
                        let is_th = tag_name == "th";
                        let is_hdr_cell = is_th || in_thead;
                        if is_th {
                            cur_row_is_header = true;
                        }
                        if is_hdr_cell {
                            table_has_any_header = true;
                            if emit_table_headers {
                                let row_idx = table_rows.len() as u16;
                                let col_idx = cur_row_cells.len() as u16;
                                let scope = parse_table_scope(attrs.get("scope"));
                                table_header_cells.push(TableCellHeaderMeta {
                                    row_index: row_idx,
                                    col_index: col_idx,
                                    is_header: true,
                                    scope,
                                });
                            }
                        }
                        cur_cell_inlines.clear();
                        cur_cell_col_span = parse_span_attr(attrs.get("colspan"));
                        cur_cell_row_span = parse_span_attr(attrs.get("rowspan"));
                        cur_cell_align = resolved_align.unwrap_or(TextAlign::Inherit);
                        in_cell = true;
                    }
                }
                "ruby" => {
                    if !is_self_closing {
                        in_ruby = true;
                        in_rt = false;
                        in_rp = false;
                        ruby_base.clear();
                        ruby_rt.clear();
                    }
                }
                "rt" => {
                    if in_ruby && !is_self_closing {
                        in_rt = true;
                    }
                }
                "rp" => {
                    if in_ruby && !is_self_closing {
                        in_rp = true;
                    }
                }
                "a" => {
                    if !is_self_closing {
                        link_stack.push(resolve_link(
                            &attrs,
                            chapter_index,
                            href,
                            &layout_ctx.link_ctx,
                        ));
                    }
                    if cur_id.is_empty() {
                        if let Some(id) = attrs.get("id").or_else(|| attrs.get("name")) {
                            if !id.is_empty() {
                                cur_id = id.clone();
                            }
                        }
                    }
                }
                "b" | "strong" | "i" | "em" | "cite" | "u" | "ins" | "s" | "del" | "strike"
                | "code" | "tt" | "kbd" | "sup" | "sub" | "span" | "small" | "font" => {
                    if !is_self_closing {
                        let mut next = style_stack.last().unwrap().clone();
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
                        // Apply resolved CSS inline style, honoring explicit resets (`normal`, `none`)
                        if let Some(fw) = el_style.font_weight {
                            if fw >= 600 {
                                next.flags |= InlineStyle::BOLD;
                            } else {
                                next.flags &= !InlineStyle::BOLD;
                            }
                        }
                        if let Some(italic) = el_style.font_style_italic {
                            if italic {
                                next.flags |= InlineStyle::ITALIC;
                            } else {
                                next.flags &= !InlineStyle::ITALIC;
                            }
                        }
                        if let Some(deco) = el_style.text_decoration {
                            if deco == 0 {
                                next.flags &= !(InlineStyle::UNDERLINE | InlineStyle::STRIKE);
                            } else {
                                if (deco & 1) != 0 {
                                    next.flags |= InlineStyle::UNDERLINE;
                                }
                                if (deco & 2) != 0 {
                                    next.flags |= InlineStyle::STRIKE;
                                }
                            }
                        }
                        if el_style.font_family_explicit
                            && (el_style.font_family_kind != crate::FontFamilyKind::Inherit
                                || el_style.font_family_name.is_some())
                        {
                            next.font_family_kind = el_style.font_family_kind;
                            next.font_family_name =
                                el_style.font_family_name.clone().unwrap_or_default();
                        }
                        if el_style.color_argb != 0 {
                            next.color_argb = el_style.color_argb;
                        }
                        if let Some(sc) = el_style.small_caps {
                            if sc {
                                next.flags |= InlineStyle::SMALL_CAPS;
                            } else {
                                next.flags &= !InlineStyle::SMALL_CAPS;
                            }
                        }
                        if let Some(tt) = el_style.text_transform {
                            next.set_text_transform(tt);
                        }
                        style_stack.push(next);
                        pushed_inline_style = true;
                    }
                }
                _ => {}
            }

            if !pushed_inline_style && !is_self_closing {
                let top = style_stack.last().unwrap();
                let mut next = top.clone();
                if let Some(sc) = el_style.small_caps {
                    if sc {
                        next.flags |= InlineStyle::SMALL_CAPS;
                    } else {
                        next.flags &= !InlineStyle::SMALL_CAPS;
                    }
                }
                if let Some(tt) = el_style.text_transform {
                    next.set_text_transform(tt);
                }
                if next.flags != top.flags {
                    style_stack.push(next);
                    pushed_inline_style = true;
                }
            }
            if is_self_closing && el_style.force_break_after {
                force_page_break(&mut blocks);
            }
            if !is_self_closing && dom_stack.len() < MAX_DOM_DEPTH {
                dom_stack.push(DomFrame {
                    node: el_node,
                    style: el_style,
                    pushed_inline_style,
                    opened_wrapper_id,
                });
            }
        } else {
            let next_tag = html[pos..].find('<').map(|rel| pos + rel).unwrap_or(len);
            let raw_text = &html[pos..next_tag];
            pos = next_tag;

            if math_depth > 0 || svg_depth > 0 || hidden_depth > 0 {
                continue;
            }
            if in_style {
                style_buf.push_str(raw_text);
                continue;
            }
            if in_title {
                title_buf.push_str(raw_text);
                continue;
            }
            if skip_depth > 0 {
                continue;
            }
            if in_pre {
                pre_buf.push_str(raw_text);
                continue;
            }
            if let Some(ref mut media) = active_media {
                if media.fallback_text.len() < 512 {
                    let decoded = decode_html_entities(raw_text);
                    let collapsed = collapse_ws(&decoded);
                    if !collapsed.is_empty() {
                        media.fallback_text.push_str(&collapsed);
                        if media.fallback_text.len() > 512 {
                            let mut cut = 512;
                            while cut > 0 && !media.fallback_text.is_char_boundary(cut) {
                                cut -= 1;
                            }
                            media.fallback_text.truncate(cut);
                        }
                    }
                }
                continue;
            }
            let decoded = decode_html_entities(raw_text);
            if in_ruby {
                if in_rp {
                    continue;
                }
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
            let mut eff_style = style_stack.last().unwrap().clone();
            if eff_style.color_argb == 0 {
                eff_style.color_argb = dom_stack.last().map(|f| f.style.color_argb).unwrap_or(0);
            }
            if in_table {
                if in_cell {
                    push_inline_text(
                        &mut cur_cell_inlines,
                        &collapsed,
                        eff_style,
                        link_stack.last().and_then(|l| l.as_ref()),
                    );
                }
                continue;
            }
            push_inline_text(
                &mut cur_inlines,
                &collapsed,
                eff_style,
                link_stack.last().and_then(|l| l.as_ref()),
            );
        }
    }

    if let Some(media) = active_media.take() {
        let style = style_stack.last().unwrap().clone();
        emit_media_node(
            media,
            style,
            link_stack.last().and_then(|l| l.as_ref()),
            &mut cur_id,
            &mut cur_inlines,
            &mut cur_cell_inlines,
        );
    }

    flush_current(
        &mut blocks,
        &mut typography_records,
        &mut wrapper_stack,
        &mut cur_kind,
        &mut cur_id,
        &mut cur_marker,
        &mut cur_depth,
        &mut cur_block_style,
        &mut cur_computed_style,
        &mut cur_inlines,
        &mut chapter_title,
        in_blockquote,
        in_footnote_aside,
        &mut footnote_id,
        figure_image_block_idx,
        figure_image_count,
        doc_direction,
        emit_typography,
        &mut image_size_records,
        &mut pending_block_image,
    );

    // Chapter transitions already supply a boundary. Never leave a trailing empty page.
    if last_css_break == Some(blocks.len()) {
        blocks.pop();
        for group in &mut finished_groups {
            group.end_block_exclusive = group.end_block_exclusive.min(blocks.len() as u32);
        }
    }

    // Close any unclosed wrappers cleanly at chapter end
    while let Some(w) = wrapper_stack.pop() {
        let end_block = blocks.len() as u32;
        if emit_groups && end_block > w.start_block {
            let align = if w.style.is_horizontally_centered_by_margin() {
                TextAlign::Center
            } else {
                w.style.text_align.unwrap_or(TextAlign::Inherit)
            };
            finished_groups.push(GroupRecord {
                group_id: w.group_id,
                parent_group_id: w.parent_group_id,
                kind: w.kind,
                start_block: w.start_block,
                end_block_exclusive: end_block,
                caption_block_index: w.caption_block_index,
                align,
                width: w.style.width,
                max_width: w.style.max_width,
                padding_top: w.style.padding_top,
                padding_bottom: w.style.padding_bottom,
                padding_start: w.style.effective_padding_start(w.dir),
                padding_end: w.style.effective_padding_end(w.dir),
                margin_top: w.style.margin_top,
                margin_bottom: w.style.margin_bottom,
                border_width_px_x100: w.style.border_width_px_x100,
                border_style: w.style.border_style,
                border_color_argb: w.style.border_color_argb,
                background_color_argb: w.style.background_color_argb,
            });
        }
    }

    // Sort groups deterministically: outer/earlier groups before inner/later groups.
    finished_groups.sort_by(|a, b| {
        a.start_block
            .cmp(&b.start_block)
            .then_with(|| b.end_block_exclusive.cmp(&a.end_block_exclusive))
            .then_with(|| a.group_id.cmp(&b.group_id))
    });

    let chapter = ChapterIr {
        chapter_index,
        href: href.to_string(),
        title: chapter_title,
        fallback_reason,
        fallback_detail,
        blocks,
    };

    if feature_mask == 0 {
        return (chapter, None);
    }

    let baseline_fingerprint = compute_chapter_baseline_fingerprint(&chapter);
    let mut emitted_features = 0u32;
    if !typography_records.is_empty() {
        emitted_features |= layout_features::TYPOGRAPHY;
    }
    if !finished_groups.is_empty() {
        emitted_features |= layout_features::GROUPS;
    }
    if !image_size_records.is_empty() {
        emitted_features |= layout_features::IMAGE_SIZE;
    }
    if !table_header_records.is_empty() {
        emitted_features |= layout_features::TABLE_HEADERS;
    }

    let ext = ChapterLayoutExt {
        chapter_index,
        block_count: chapter.blocks.len() as u32,
        baseline_fingerprint,
        emitted_features,
        unsupported_layout_flags: chapter_unsupported_flags,
        typography: typography_records,
        groups: finished_groups,
        image_sizes: image_size_records,
        table_headers: table_header_records,
    };

    if ext.is_empty() {
        (chapter, None)
    } else {
        (chapter, Some(ext))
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
    active_link: Option<&ActiveLink>,
) {
    if text.is_empty() {
        return;
    }
    if text == " " && inlines.is_empty() {
        return;
    }
    match active_link {
        Some(ActiveLink::External(href)) => {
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
                href: href.clone(),
                style,
            });
        }
        Some(ActiveLink::Internal {
            chapter_index,
            anchor_id,
            is_footnote,
        }) => {
            if let Some(Inline::InternalLink {
                text: prev,
                chapter_index: prev_ch,
                anchor_id: prev_anchor,
                is_footnote: prev_fn,
                style: prev_style,
            }) = inlines.last_mut()
            {
                if *prev_ch == *chapter_index
                    && prev_anchor == anchor_id
                    && *prev_fn == *is_footnote
                    && *prev_style == style
                {
                    prev.push_str(text);
                    return;
                }
            }
            inlines.push(Inline::InternalLink {
                text: text.to_string(),
                chapter_index: *chapter_index,
                anchor_id: anchor_id.clone(),
                is_footnote: *is_footnote,
                style,
            });
        }
        None => {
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
}

fn trim_inlines(inlines: &mut Vec<Inline>) {
    while let Some(first) = inlines.first_mut() {
        match first {
            Inline::Text { text, .. }
            | Inline::Link { text, .. }
            | Inline::InternalLink { text, .. } => {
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
            Inline::Text { text, .. }
            | Inline::Link { text, .. }
            | Inline::InternalLink { text, .. } => {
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

struct ActiveMedia {
    is_video: bool,
    id: String,
    src: String,
    title: String,
    fallback_text: String,
    in_table_cell: bool,
    was_block_start: bool,
}

fn format_media_link(media: &ActiveMedia) -> Option<(String, String)> {
    let src = media.src.trim();
    if src.is_empty() {
        return None;
    }
    let (scheme_kind, label_kind) = if media.is_video {
        ("video", "Video")
    } else {
        ("audio", "Audio")
    };
    let display_name = if !media.title.is_empty() {
        media.title.as_str()
    } else {
        let cleaned = src.split('?').next().unwrap_or(src);
        cleaned
            .rsplit('/')
            .next()
            .filter(|s| !s.is_empty())
            .unwrap_or(cleaned)
    };
    Some((
        format!("[{label_kind}: {display_name}]"),
        format!("media:{scheme_kind}:{src}"),
    ))
}

fn emit_media_node(
    media: ActiveMedia,
    style: InlineStyle,
    active_link: Option<&ActiveLink>,
    cur_id: &mut String,
    cur_inlines: &mut Vec<Inline>,
    cur_cell_inlines: &mut Vec<Inline>,
) {
    if let Some((label, href)) = format_media_link(&media) {
        if media.in_table_cell {
            cur_cell_inlines.push(Inline::Link {
                text: label,
                href,
                style,
            });
        } else {
            if media.was_block_start && cur_id.is_empty() && !media.id.is_empty() {
                *cur_id = media.id;
            }
            cur_inlines.push(Inline::Link {
                text: label,
                href,
                style,
            });
        }
    } else {
        let fallback = media.fallback_text.trim();
        if !fallback.is_empty() {
            let target = if media.in_table_cell {
                cur_cell_inlines
            } else {
                cur_inlines
            };
            push_inline_text(target, fallback, style, active_link);
        }
    }
}

#[cfg(test)]
mod inline_font_tests {
    use super::*;
    use crate::codec::{decode_chapter_with_layout, encode_chapter_with_layout};
    use crate::{layout_features, Block, Inline};

    #[test]
    fn span_custom_font_family_propagates_to_inline_style_and_round_trips() {
        let css = r#"
            @font-face {
                font-family: "DK Eyewitness Travelfont";
                src: url(../fonts/DK_Eyewitness_Travelfont.otf);
            }
            span.TravelFont {
                font-family: "DK Eyewitness Travelfont";
            }
        "#;
        let html = r#"<html><body><p class="CaptionText"><span class="TravelFont">n</span> Double-tap image to read the labels</p></body></html>"#;
        let mut order = 0u32;
        let sheet = crate::parser::css::parse_stylesheet(css, &mut order);
        let layout_ctx = HtmlLayoutContext {
            feature_mask: layout_features::ALL,
            linked_stylesheets: &sheet.rules,
            saw_remote_stylesheet: false,
            link_ctx: HtmlLinkContext::default(),
        };
        let (chapter, layout) = parse_html_to_chapter_with_layout(
            html,
            0,
            "xhtml/ch.xhtml",
            "",
            RendererCapabilities::default(),
            &layout_ctx,
        );
        let Block::Paragraph { inlines, .. } = &chapter.blocks[0] else {
            panic!("expected paragraph block");
        };
        assert_eq!(inlines.len(), 2);
        let Inline::Text { text, style } = &inlines[0] else {
            panic!("expected first inline to be Text");
        };
        assert_eq!(text, "n");
        assert_eq!(style.font_family_name, "DK Eyewitness Travelfont");
        assert!(!style.is_plain());

        let encoded = encode_chapter_with_layout(&chapter, layout.as_ref());
        let (decoded, _) = decode_chapter_with_layout(&encoded, layout_features::ALL).unwrap();
        assert_eq!(decoded, chapter);
    }

    #[test]
    fn css_and_font_tag_colors_propagate_to_inline_styles() {
        let css = r#"
            p.accent { color: #1a5276; }
            span.red { color: #cc2200; }
        "#;
        let html = r##"<html><body>
            <p class="accent">Block <span class="red">inline</span> <font color="#008000">legacy</font></p>
        </body></html>"##;
        let mut order = 0u32;
        let sheet = crate::parser::css::parse_stylesheet(css, &mut order);
        let layout_ctx = HtmlLayoutContext {
            feature_mask: layout_features::ALL,
            linked_stylesheets: &sheet.rules,
            saw_remote_stylesheet: false,
            link_ctx: HtmlLinkContext::default(),
        };
        let (chapter, layout) = parse_html_to_chapter_with_layout(
            html,
            0,
            "xhtml/ch.xhtml",
            "",
            RendererCapabilities::default(),
            &layout_ctx,
        );
        let Block::Paragraph { inlines, .. } = &chapter.blocks[0] else {
            panic!("expected paragraph block");
        };
        let colors: Vec<(&str, u32)> = inlines
            .iter()
            .filter_map(|i| match i {
                Inline::Text { text, style } => Some((text.as_str(), style.color_argb)),
                _ => None,
            })
            .collect();
        assert!(colors.iter().any(|(t, c)| t.contains("Block") && *c == 0xFF1A5276), "got {colors:?}");
        assert!(colors.iter().any(|(t, c)| t.contains("inline") && *c == 0xFFCC2200), "got {colors:?}");
        assert!(colors.iter().any(|(t, c)| t.contains("legacy") && *c == 0xFF008000), "got {colors:?}");

        let encoded = encode_chapter_with_layout(&chapter, layout.as_ref());
        let (decoded, _) = decode_chapter_with_layout(&encoded, layout_features::ALL).unwrap();
        assert_eq!(decoded, chapter);
    }

    #[test]
    fn audio_and_video_emit_backward_compatible_media_links_and_round_trip() {
        let html = r#"<html><body>
            <p>Intro</p>
            <audio id="a1" controls title="Pronunciation">
                <source src="../audio/word.mp3" type="audio/mpeg" />
                <source src="../audio/word.ogg" type="audio/ogg" />
                Your reader does not support audio.
            </audio>
            <video id="v1" controls>
                <source src="../video/demo.mp4" type="video/mp4" />
                <p>Fallback video paragraph should not leak.</p>
            </video>
            <p>Listen: <audio src="../audio/inline.mp3" /> now.</p>
            <audio controls>Audio fallback only</audio>
            <audio src="../audio/unclosed.mp3">
        </body></html>"#;

        let ch = parse_html_to_chapter(html, 0, "OEBPS/Text/ch1.xhtml", "");
        assert_eq!(ch.fallback_reason, FallbackReason::None);

        let encoded = encode_chapter_with_layout(&ch, None);
        let (decoded, _) = decode_chapter_with_layout(&encoded, 0).unwrap();
        assert_eq!(decoded, ch);

        let all_links: Vec<(&str, &str)> = ch
            .blocks
            .iter()
            .filter_map(|b| match b {
                Block::Paragraph { inlines, .. } => Some(inlines),
                _ => None,
            })
            .flatten()
            .filter_map(|i| match i {
                Inline::Link { text, href, .. } => Some((text.as_str(), href.as_str())),
                _ => None,
            })
            .collect();

        assert_eq!(
            all_links,
            vec![
                ("[Audio: Pronunciation]", "media:audio:OEBPS/audio/word.mp3"),
                ("[Video: demo.mp4]", "media:video:OEBPS/video/demo.mp4"),
                ("[Audio: inline.mp3]", "media:audio:OEBPS/audio/inline.mp3"),
                ("[Audio: unclosed.mp3]", "media:audio:OEBPS/audio/unclosed.mp3"),
            ]
        );

        assert!(
            ch.blocks
                .iter()
                .any(|b| matches!(b, Block::Paragraph { id, .. } if id == "a1")),
            "expected standalone audio block to keep id"
        );
        assert!(
            ch.blocks
                .iter()
                .any(|b| matches!(b, Block::Paragraph { id, .. } if id == "v1")),
            "expected standalone video block to keep id"
        );

        let full_text: String = ch
            .blocks
            .iter()
            .filter_map(|b| match b {
                Block::Paragraph { inlines, .. } => Some(inlines),
                _ => None,
            })
            .flatten()
            .map(|i| match i {
                Inline::Text { text, .. } | Inline::Link { text, .. } => text.as_str(),
                _ => "",
            })
            .collect::<Vec<_>>()
            .join("|");

        assert!(
            !full_text.contains("Your reader does not support audio"),
            "fallback text should be suppressed when <source> exists: {full_text}"
        );
        assert!(
            !full_text.contains("Fallback video paragraph should not leak"),
            "fallback child block should be suppressed when <source> exists: {full_text}"
        );
        assert!(
            full_text.contains("Audio fallback only"),
            "fallback text should be preserved when no source exists: {full_text}"
        );
    }

    #[test]
    fn media_inside_table_cell_emits_into_cell_inlines() {
        let html = r#"<table><tr><td><video src="../video/cell.mp4" title="Clip"></video></td></tr></table>"#;
        let ch = parse_html_to_chapter(html, 0, "OEBPS/Text/ch1.xhtml", "");
        let Block::Table { rows, .. } = &ch.blocks[0] else {
            panic!("expected table block, got {:?}", ch.blocks);
        };
        assert_eq!(rows.len(), 1);
        assert!(rows[0].cells[0].inlines.iter().any(|i| matches!(
            i,
            Inline::Link { text, href, .. }
                if text == "[Video: Clip]" && href == "media:video:OEBPS/video/cell.mp4"
        )));
    }
}
