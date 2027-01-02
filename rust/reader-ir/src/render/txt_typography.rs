//! Pure, zero-dependency TXT typography cleanup and inline footnote detection.
//!
//! Mirrors the Kotlin `TxtTypographyTransformer` semantics without adding any
//! external Cargo dependencies, and also detects inline parenthetical notes
//! (`（注：…）`, `[注：…]`, `【注：…】`) and numbered/circled footnote markers
//! (`[1]`, `【1】`, `①`..`⑳`).

use crate::{Block, ChapterIr, Inline};

const CJK_INDENT: &str = "\u{3000}\u{3000}";
const MAX_CJK_SAMPLE_CHARS: usize = 500;
const MAX_INLINE_NOTE_BODY_CHARS: usize = 400;

/// Per-book or global pure-text typography options for TXT reading.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct TxtTypographyOptions {
    pub auto_reflow_hard_wraps: bool,
    pub first_line_indent_cjk: bool,
    pub full_width_punctuation: bool,
    pub smart_quotes: bool,
    pub cjk_latin_spacing: bool,
    pub footnote_peek_enabled: bool,
}

impl Default for TxtTypographyOptions {
    fn default() -> Self {
        Self {
            auto_reflow_hard_wraps: true,
            first_line_indent_cjk: false,
            full_width_punctuation: false,
            smart_quotes: false,
            cjk_latin_spacing: false,
            footnote_peek_enabled: true,
        }
    }
}

/// Kind of inline footnote detected in plain text.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum InlineFootnoteKind {
    /// Inline parenthetical note such as `（注：…）`, `[注：…]`, `【注：…】`.
    Inline,
    /// Numbered or circled reference such as `[1]`, `【1】`, `①`..`⑳`.
    Numbered,
}

/// A detected inline footnote span using Unicode scalar (`char`) offsets.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct DetectedInlineFootnote {
    /// Start Unicode scalar offset, inclusive.
    pub start_char: usize,
    /// End Unicode scalar offset, exclusive.
    pub end_char: usize,
    pub kind: InlineFootnoteKind,
    /// Exact matched text (e.g. `（注：说明）`, `[1]`, `①`).
    pub marker: String,
    /// Trimmed note body for [`InlineFootnoteKind::Inline`], or number/symbol for
    /// [`InlineFootnoteKind::Numbered`].
    pub note_body: String,
    /// Link URI (`"txtnote:inline:<note>"` or `"txtnote:num:<marker>"`).
    pub link_href: String,
}

/// Converts ASCII `, . ! ? : ; ( )` adjacent to CJK characters into full-width
/// equivalents without altering numbers (e.g. `3.14`, `1,000`, `12:30`), URLs,
/// or pure English sentences.
pub fn normalize_full_width_punctuation(text: &str) -> String {
    if text.is_empty() {
        return String::new();
    }
    let chars: Vec<char> = text.chars().collect();
    let url_ranges = find_url_ranges(&chars);
    let mut out = String::with_capacity(text.len());
    let mut paren_stack: Vec<bool> = Vec::new();

    for i in 0..chars.len() {
        let ch = chars[i];
        if is_in_ranges(i, &url_ranges) {
            out.push(ch);
            continue;
        }

        let prev = if i > 0 { Some(chars[i - 1]) } else { None };
        let next = chars.get(i + 1).copied();
        let near_cjk = is_cjk_or_full_width_punct(prev) || is_cjk_or_full_width_punct(next);

        match ch {
            '(' => {
                paren_stack.push(near_cjk);
                out.push(if near_cjk { '（' } else { '(' });
            }
            ')' => {
                let matched_open_converted = paren_stack.pop().unwrap_or(false);
                out.push(if matched_open_converted || near_cjk {
                    '）'
                } else {
                    ')'
                });
            }
            ',' => {
                let inside_number = prev.is_some_and(|c| c.is_ascii_digit())
                    && next.is_some_and(|c| c.is_ascii_digit());
                out.push(if near_cjk && !inside_number { '，' } else { ch });
            }
            '.' => {
                let inside_number = prev.is_some_and(|c| c.is_ascii_digit())
                    && next.is_some_and(|c| c.is_ascii_digit());
                let inside_ascii_token = is_ascii_alnum(prev) && is_ascii_alnum(next);
                let is_ellipsis = prev == Some('.') || next == Some('.');
                out.push(
                    if near_cjk && !inside_number && !inside_ascii_token && !is_ellipsis {
                        '。'
                    } else {
                        ch
                    },
                );
            }
            '!' => out.push(if near_cjk { '！' } else { ch }),
            '?' => out.push(if near_cjk { '？' } else { ch }),
            ':' => {
                let inside_time = prev.is_some_and(|c| c.is_ascii_digit())
                    && next.is_some_and(|c| c.is_ascii_digit());
                out.push(if near_cjk && !inside_time { '：' } else { ch });
            }
            ';' => out.push(if near_cjk { '；' } else { ch }),
            _ => out.push(ch),
        }
    }

    out
}

/// Converts straight `"` and `'` quotes into context-aware curly `“”` and `‘’`
/// quotes, keeping apostrophes inside English contractions and plural
/// possessives as `’`.
pub fn convert_smart_quotes(text: &str) -> String {
    if text.is_empty() || (!text.contains('"') && !text.contains('\'')) {
        return text.to_string();
    }
    let chars: Vec<char> = text.chars().collect();
    let mut out = String::with_capacity(text.len());
    let mut double_open = false;
    let mut single_open = false;

    for i in 0..chars.len() {
        let ch = chars[i];
        let prev = if i > 0 { Some(chars[i - 1]) } else { None };
        let next = chars.get(i + 1).copied();

        match ch {
            '"' => {
                if should_force_open_quote(prev) {
                    double_open = false;
                }
                if !double_open {
                    out.push('“');
                    double_open = true;
                } else {
                    out.push('”');
                    double_open = false;
                }
            }
            '\'' => {
                let is_contraction = is_ascii_alnum(prev) && is_ascii_alnum(next);
                let is_trailing_possessive = !single_open
                    && matches!(prev, Some('s' | 'S'))
                    && match next {
                        None => true,
                        Some(n) => n.is_whitespace() || !is_ascii_alnum(Some(n)),
                    };
                if is_contraction || is_trailing_possessive {
                    out.push('’');
                } else {
                    if should_force_open_quote(prev) {
                        single_open = false;
                    }
                    if !single_open {
                        out.push('‘');
                        single_open = true;
                    } else {
                        out.push('’');
                        single_open = false;
                    }
                }
            }
            _ => out.push(ch),
        }
    }

    out
}

/// Inserts a single ASCII space between CJK ideographs/kana/hangul and ASCII
/// letters or digits (Pangu spacing). Idempotent and skips URL spans.
pub fn apply_cjk_latin_spacing(text: &str) -> String {
    if text.len() < 2 {
        return text.to_string();
    }
    let chars: Vec<char> = text.chars().collect();
    if chars.len() < 2 {
        return text.to_string();
    }
    let url_ranges = find_url_ranges(&chars);
    let mut out = String::with_capacity(text.len() + 8);

    for i in 0..chars.len() {
        let ch = chars[i];
        if i > 0 && !is_in_ranges(i, &url_ranges) && !is_in_ranges(i - 1, &url_ranges) {
            let prev = chars[i - 1];
            let needs_space = (is_cjk_letter(prev) && ch.is_ascii_alphanumeric())
                || (prev.is_ascii_alphanumeric() && is_cjk_letter(ch));
            if needs_space {
                out.push(' ');
            }
        }
        out.push(ch);
    }

    out
}

/// Applies enabled inline typography transforms from `opts` to a single line.
pub fn transform_line(text: &str, opts: TxtTypographyOptions) -> String {
    if text.is_empty() {
        return String::new();
    }
    let mut result = if opts.full_width_punctuation {
        normalize_full_width_punctuation(text)
    } else {
        text.to_string()
    };
    if opts.smart_quotes {
        result = convert_smart_quotes(&result);
    }
    if opts.cjk_latin_spacing {
        result = apply_cjk_latin_spacing(&result);
    }
    if opts.first_line_indent_cjk && should_indent_cjk_line(&result) {
        let mut indented = String::with_capacity(CJK_INDENT.len() + result.len());
        indented.push_str(CJK_INDENT);
        indented.push_str(&result);
        result = indented;
    }
    result
}

/// Returns true when the first 500 characters of `text` contain at least 5 CJK
/// ideographs or at least 10% CJK non-whitespace characters.
pub fn looks_like_cjk(text: &str) -> bool {
    if text.is_empty() {
        return false;
    }
    let mut cjk_count = 0usize;
    let mut non_ws_count = 0usize;
    for ch in text.chars().take(MAX_CJK_SAMPLE_CHARS) {
        if !ch.is_whitespace() {
            non_ws_count += 1;
            if is_cjk_ideograph(ch) {
                cjk_count += 1;
                if cjk_count >= 5 {
                    return true;
                }
            }
        }
    }
    non_ws_count > 0 && (cjk_count as f64) / (non_ws_count as f64) >= 0.10
}

/// Detects non-overlapping inline parenthetical notes (`（注：…）`, `[注：…]`,
/// `【注：…】`) and numbered/circled footnote markers (`[1]`, `【1】`, `①`..`⑳`).
pub fn detect_inline_footnotes(text: &str) -> Vec<DetectedInlineFootnote> {
    if text.is_empty() {
        return Vec::new();
    }
    let chars: Vec<char> = text.chars().collect();
    let mut out = Vec::new();
    let mut i = 0usize;

    while i < chars.len() {
        let ch = chars[i];

        // 1. Inline parenthetical note: [（\[【]注[：:]([^）\]】]{1,400})[）\]】]
        if matches!(ch, '（' | '[' | '【') {
            if let Some((end, body_start, body_end)) = match_inline_note(&chars, i) {
                let raw_body: String = chars[body_start..body_end].iter().collect();
                let trimmed_body = raw_body.trim();
                if !trimmed_body.is_empty() {
                    let marker: String = chars[i..end].iter().collect();
                    let note_body = trimmed_body.to_string();
                    let link_href = format!("txtnote:inline:{note_body}");
                    out.push(DetectedInlineFootnote {
                        start_char: i,
                        end_char: end,
                        kind: InlineFootnoteKind::Inline,
                        marker,
                        note_body,
                        link_href,
                    });
                    i = end;
                    continue;
                }
            }
        }

        // 2. Bracketed numeric marker: \[(\d{1,3})\] or 【(\d{1,3})】
        if matches!(ch, '[' | '【') {
            if let Some((end, digits_start, digits_end)) = match_numbered_bracket(&chars, i) {
                let marker: String = chars[i..end].iter().collect();
                let note_body: String = chars[digits_start..digits_end].iter().collect();
                let link_href = format!("txtnote:num:{marker}");
                out.push(DetectedInlineFootnote {
                    start_char: i,
                    end_char: end,
                    kind: InlineFootnoteKind::Numbered,
                    marker,
                    note_body,
                    link_href,
                });
                i = end;
                continue;
            }
        }

        // 3. Circled number ①..⑳ (U+2460..=U+2473)
        if is_circled_footnote_number(ch) {
            let marker = ch.to_string();
            let link_href = format!("txtnote:num:{marker}");
            out.push(DetectedInlineFootnote {
                start_char: i,
                end_char: i + 1,
                kind: InlineFootnoteKind::Numbered,
                note_body: marker.clone(),
                marker,
                link_href,
            });
        }

        i += 1;
    }

    out
}

/// Applies TXT typography transforms and optional hard-wrap paragraph merging
/// to a [`ChapterIr`]. Original block variants and non-plain inline runs are
/// preserved untouched.
pub fn transform_chapter_for_txt(chapter: &ChapterIr, opts: TxtTypographyOptions) -> ChapterIr {
    let is_mostly_cjk = if opts.first_line_indent_cjk {
        let mut sample = String::new();
        for block in &chapter.blocks {
            if let Block::Paragraph { inlines, .. } = block {
                for inl in inlines {
                    inl.plain_text_into(&mut sample);
                }
                sample.push('\n');
                if sample.chars().count() >= MAX_CJK_SAMPLE_CHARS {
                    break;
                }
            }
        }
        looks_like_cjk(&sample)
    } else {
        false
    };

    let line_opts = TxtTypographyOptions {
        first_line_indent_cjk: opts.first_line_indent_cjk && is_mostly_cjk,
        ..opts
    };

    let mut out_blocks: Vec<Block> = Vec::with_capacity(chapter.blocks.len());
    let mut prev_was_mergeable_para = false;

    for block in &chapter.blocks {
        match block {
            Block::Paragraph { id, style, inlines } => {
                let all_plain_text = inlines
                    .iter()
                    .all(|inl| matches!(inl, Inline::Text { style, .. } if style.is_plain()));
                if all_plain_text {
                    let mut raw = String::new();
                    for inl in inlines {
                        if let Inline::Text { text, .. } = inl {
                            raw.push_str(text);
                        }
                    }
                    let transformed = transform_line(&raw, line_opts);
                    let can_merge = opts.auto_reflow_hard_wraps
                        && prev_was_mergeable_para
                        && matches!(out_blocks.last(), Some(Block::Paragraph { .. }));
                    if can_merge {
                        if let Some(Block::Paragraph {
                            inlines: prev_inlines,
                            ..
                        }) = out_blocks.last_mut()
                        {
                            if let Some(Inline::Text {
                                text: prev_text, ..
                            }) = prev_inlines.first_mut()
                            {
                                if should_merge_hard_wrapped_paragraphs(prev_text, &transformed) {
                                    let joined = join_hard_wrapped_lines(prev_text, &transformed);
                                    *prev_text = joined;
                                    continue;
                                }
                            }
                        }
                    }
                    out_blocks.push(Block::Paragraph {
                        id: id.clone(),
                        style: *style,
                        inlines: if transformed.is_empty() {
                            Vec::new()
                        } else {
                            vec![Inline::plain(transformed)]
                        },
                    });
                    prev_was_mergeable_para = true;
                } else {
                    let mut new_inlines = Vec::with_capacity(inlines.len());
                    let per_run_opts = TxtTypographyOptions {
                        first_line_indent_cjk: false,
                        ..line_opts
                    };
                    for inl in inlines {
                        match inl {
                            Inline::Text { text, style } => {
                                let transformed = transform_line(text, per_run_opts);
                                new_inlines.push(Inline::Text {
                                    text: transformed,
                                    style: style.clone(),
                                });
                            }
                            other => new_inlines.push(other.clone()),
                        }
                    }
                    out_blocks.push(Block::Paragraph {
                        id: id.clone(),
                        style: *style,
                        inlines: new_inlines,
                    });
                    prev_was_mergeable_para = false;
                }
            }
            other => {
                out_blocks.push(other.clone());
                prev_was_mergeable_para = false;
            }
        }
    }

    ChapterIr {
        chapter_index: chapter.chapter_index,
        href: chapter.href.clone(),
        title: chapter.title.clone(),
        fallback_reason: chapter.fallback_reason,
        fallback_detail: chapter.fallback_detail.clone(),
        blocks: out_blocks,
    }
}

/// Returns true when two consecutive paragraph lines look like a hard-wrapped
/// prose continuation rather than distinct paragraphs or dialogue turns.
pub fn should_merge_hard_wrapped_paragraphs(prev: &str, next: &str) -> bool {
    let p = prev.trim_end();
    let n = next.trim_start();
    if p.chars().count() < 40 || n.is_empty() {
        return false;
    }
    if next.starts_with('\u{3000}') || next.starts_with("  ") {
        return false;
    }
    if matches!(n.chars().next(), Some('“' | '"' | '「' | '『')) {
        return false;
    }
    let trimmed_p = p.trim();
    let trimmed_n = n.trim();
    if looks_like_heading(trimmed_p)
        || looks_like_heading(trimmed_n)
        || is_divider_line(trimmed_p)
        || is_divider_line(trimmed_n)
        || is_markdown_list_item(trimmed_p)
        || is_markdown_list_item(trimmed_n)
    {
        return false;
    }
    !matches!(
        p.chars().last(),
        Some('。' | '！' | '？' | '…' | '.' | '!' | '?' | '”' | '」' | '』' | '"' | ':' | '：')
    )
}

fn join_hard_wrapped_lines(prev: &str, next: &str) -> String {
    let needs_space = match (prev.chars().last(), next.chars().next()) {
        (Some(a), Some(b)) => {
            (a as u32) < 128 && (b as u32) < 128 && !a.is_whitespace() && !b.is_whitespace()
        }
        _ => false,
    };
    let mut out = String::with_capacity(prev.len() + next.len() + usize::from(needs_space));
    out.push_str(prev);
    if needs_space {
        out.push(' ');
    }
    out.push_str(next);
    out
}

// ---------------------------------------------------------------------------
// Internal helpers (zero external dependencies, zero panics)
// ---------------------------------------------------------------------------

fn match_inline_note(chars: &[char], start: usize) -> Option<(usize, usize, usize)> {
    // Expect: [（\[【]注[：:]([^）\]】]{1,400})[）\]】]
    if start + 4 >= chars.len() {
        return None;
    }
    if chars[start + 1] != '注' || !matches!(chars[start + 2], '：' | ':') {
        return None;
    }
    let body_start = start + 3;
    let max_end = (body_start + MAX_INLINE_NOTE_BODY_CHARS).min(chars.len());
    for pos in body_start..max_end {
        if matches!(chars[pos], '）' | ']' | '】') {
            if pos == body_start {
                return None;
            }
            return Some((pos + 1, body_start, pos));
        }
    }
    // Check if the 401st char after body_start is the closing delimiter.
    if max_end < chars.len()
        && max_end - body_start == MAX_INLINE_NOTE_BODY_CHARS
        && matches!(chars[max_end], '）' | ']' | '】')
    {
        return Some((max_end + 1, body_start, max_end));
    }
    None
}

fn match_numbered_bracket(chars: &[char], start: usize) -> Option<(usize, usize, usize)> {
    let close = match chars[start] {
        '[' => ']',
        '【' => '】',
        _ => return None,
    };
    let digits_start = start + 1;
    let mut pos = digits_start;
    while pos < chars.len() && pos - digits_start < 3 && chars[pos].is_ascii_digit() {
        pos += 1;
    }
    if pos > digits_start && pos < chars.len() && chars[pos] == close {
        Some((pos + 1, digits_start, pos))
    } else {
        None
    }
}

fn is_circled_footnote_number(ch: char) -> bool {
    matches!(ch as u32, 0x2460..=0x2473)
}

fn should_indent_cjk_line(line: &str) -> bool {
    let Some(first) = line.chars().next() else {
        return false;
    };
    if first.is_whitespace() {
        return false;
    }
    let trimmed = line.trim();
    if trimmed.is_empty()
        || looks_like_heading(trimmed)
        || is_divider_line(trimmed)
        || is_markdown_list_item(trimmed)
    {
        return false;
    }
    looks_like_cjk(trimmed)
}

fn looks_like_heading(trimmed: &str) -> bool {
    let len = trimmed.chars().count();
    if len == 0 || len > 90 {
        return false;
    }
    is_markdown_heading(trimmed)
        || is_chinese_heading(trimmed)
        || is_chinese_special_heading(trimmed)
        || is_english_heading(trimmed)
        || is_numbered_only_heading(trimmed)
}

fn is_markdown_heading(s: &str) -> bool {
    let mut chars = s.chars();
    let mut hashes = 0usize;
    let mut next = None;
    for ch in &mut chars {
        if ch == '#' {
            hashes += 1;
        } else {
            next = Some(ch);
            break;
        }
    }
    if !(1..=6).contains(&hashes) {
        return false;
    }
    if !matches!(next, Some(' ' | '\t')) {
        return false;
    }
    chars.any(|c| !matches!(c, ' ' | '\t'))
}

fn is_chinese_heading(s: &str) -> bool {
    let mut rest = s;
    if let Some(after) = rest.strip_prefix("正文") {
        rest = after.trim_start_matches([' ', '\t', '\u{3000}']);
    }
    let Some(after_di) = rest.strip_prefix('第') else {
        return false;
    };
    let mut chars = after_di.chars();
    let mut num_count = 0usize;
    let mut unit_ch = None;
    for ch in &mut chars {
        if is_heading_numeral(ch) {
            num_count += 1;
        } else {
            unit_ch = Some(ch);
            break;
        }
    }
    if num_count == 0 {
        return false;
    }
    if !matches!(
        unit_ch,
        Some('章' | '节' | '回' | '卷' | '部' | '篇' | '集' | '幕' | '话')
    ) {
        return false;
    }
    chars.count() <= 60
}

fn is_heading_numeral(ch: char) -> bool {
    ch.is_ascii_digit()
        || matches!(
            ch,
            '一' | '二'
                | '三'
                | '四'
                | '五'
                | '六'
                | '七'
                | '八'
                | '九'
                | '十'
                | '百'
                | '千'
                | '万'
                | '零'
                | '〇'
                | '两'
        )
}

fn is_chinese_special_heading(s: &str) -> bool {
    const PREFIXES: &[&str] = &[
        "序章",
        "序言",
        "前言",
        "引子",
        "楔子",
        "尾声",
        "终章",
        "大结局",
        "后记",
        "番外",
        "外传",
        "特别篇",
    ];
    for p in PREFIXES {
        if let Some(after) = s.strip_prefix(p) {
            if after.is_empty() {
                return true;
            }
            let mut chars = after.chars();
            if matches!(
                chars.next(),
                Some(' ' | '\t' | '\u{3000}' | '：' | ':' | '·' | '—' | '-')
            ) && chars.count() <= 40
            {
                return true;
            }
        }
    }
    false
}

fn is_english_heading(s: &str) -> bool {
    const KEYWORDS: &[&str] = &[
        "chapter", "part", "book", "prologue", "epilogue", "section", "volume",
    ];
    let lower_prefix: String = s.chars().take(10).flat_map(|c| c.to_lowercase()).collect();
    for kw in KEYWORDS {
        if let Some(rest) = lower_prefix.strip_prefix(kw) {
            let boundary = rest
                .chars()
                .next()
                .map(|c| !c.is_ascii_alphanumeric() && c != '_')
                .unwrap_or(true);
            if boundary && s.chars().count() <= kw.len() + 80 {
                return true;
            }
        }
    }
    false
}

fn is_numbered_only_heading(s: &str) -> bool {
    let mut chars = s.chars();
    let mut digits = 0usize;
    let mut sep = None;
    for ch in &mut chars {
        if ch.is_ascii_digit() {
            digits += 1;
        } else {
            sep = Some(ch);
            break;
        }
    }
    digits > 0 && matches!(sep, Some('.' | '、')) && chars.all(|c| matches!(c, ' ' | '\t'))
}

fn is_divider_line(s: &str) -> bool {
    let mut count = 0usize;
    for ch in s.chars() {
        if matches!(
            ch,
            '-' | '=' | '*' | '_' | '~' | '─' | '—' | '·' | '•' | '＊' | '＝' | '－'
        ) {
            count += 1;
        } else if matches!(ch, ' ' | '\t') {
            continue;
        } else {
            return false;
        }
    }
    count >= 3
}

fn is_markdown_list_item(s: &str) -> bool {
    let mut chars = s.chars();
    let Some(first) = chars.next() else {
        return false;
    };
    let rest_after_marker = if matches!(first, '-' | '*' | '+' | '•') {
        chars.as_str()
    } else if first.is_ascii_digit() {
        let mut r = chars.as_str();
        while let Some(c) = r.chars().next() {
            if c.is_ascii_digit() {
                r = &r[c.len_utf8()..];
            } else {
                break;
            }
        }
        let Some(punct) = r.chars().next() else {
            return false;
        };
        if !matches!(punct, '.' | ')') {
            return false;
        }
        &r[punct.len_utf8()..]
    } else {
        return false;
    };

    let trimmed_ws = rest_after_marker.trim_start_matches([' ', '\t']);
    trimmed_ws.len() < rest_after_marker.len() && !trimmed_ws.is_empty()
}

fn should_force_open_quote(prev: Option<char>) -> bool {
    match prev {
        None => true,
        Some(c) => {
            c.is_whitespace()
                || matches!(
                    c,
                    '(' | '['
                        | '{'
                        | '（'
                        | '【'
                        | '「'
                        | '『'
                        | '《'
                        | '“'
                        | '‘'
                        | '-'
                        | '—'
                        | '–'
                        | '：'
                        | ':'
                )
        }
    }
}

fn is_cjk_ideograph(ch: char) -> bool {
    let code = ch as u32;
    matches!(code, 0x4E00..=0x9FFF | 0x3400..=0x4DBF | 0xF900..=0xFAFF)
}

fn is_cjk_letter(ch: char) -> bool {
    let code = ch as u32;
    is_cjk_ideograph(ch) || matches!(code, 0x3040..=0x30FF | 0xAC00..=0xD7AF)
}

fn is_cjk_or_full_width_punct(ch: Option<char>) -> bool {
    let Some(c) = ch else {
        return false;
    };
    let code = c as u32;
    is_cjk_letter(c)
        || matches!(code, 0x3000..=0x303F | 0xFF00..=0xFFEF)
        || matches!(c, '“' | '”' | '‘' | '’' | '—' | '…')
}

fn is_ascii_alnum(ch: Option<char>) -> bool {
    ch.is_some_and(|c| c.is_ascii_alphanumeric())
}

fn starts_with_ascii_ignore_case(chars: &[char], start: usize, needle: &[u8]) -> bool {
    if start + needle.len() > chars.len() {
        return false;
    }
    for (offset, &b) in needle.iter().enumerate() {
        let ch = chars[start + offset];
        if !ch.is_ascii() || !(ch as u8).eq_ignore_ascii_case(&b) {
            return false;
        }
    }
    true
}

fn find_url_ranges(chars: &[char]) -> Vec<(usize, usize)> {
    let mut ranges = Vec::new();
    let mut i = 0usize;
    while i < chars.len() {
        let is_scheme = starts_with_ascii_ignore_case(chars, i, b"https://")
            || starts_with_ascii_ignore_case(chars, i, b"http://")
            || starts_with_ascii_ignore_case(chars, i, b"ftp://")
            || starts_with_ascii_ignore_case(chars, i, b"www.");
        if is_scheme {
            let mut end = i;
            while end < chars.len() && !is_url_terminator(chars[end]) {
                end += 1;
            }
            while end > i && matches!(chars[end - 1], '.' | ',' | '!' | '?' | ':' | ';') {
                end -= 1;
            }
            if end > i {
                ranges.push((i, end));
                i = end;
                continue;
            }
        }
        i += 1;
    }
    ranges
}

fn is_url_terminator(ch: char) -> bool {
    ch.is_whitespace()
        || is_cjk_or_full_width_punct(Some(ch))
        || matches!(ch, '"' | '\'' | '<' | '>')
}

fn is_in_ranges(index: usize, ranges: &[(usize, usize)]) -> bool {
    ranges.iter().any(|&(start, end)| index >= start && index < end)
}
