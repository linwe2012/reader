//! Pure-Rust Vertical-RL (`writing-mode: vertical-rl`) CJK Column Layout & RGBA8888 Renderer.
//!
//! Paginates any unified [`ChapterIr`] into viewport-sized pages where:
//! - Columns progress **right-to-left** across the viewport.
//! - Characters inside each column flow **top-to-bottom**.
//! - CJK ideographs, Kana, Hangul, and full-width symbols stay upright.
//! - Contiguous ASCII/Latin and digit runs rotate **90° clockwise** so English reads naturally downward.
//! - Horizontal CJK brackets, quotes, dashes, and ellipses map to vertical Unicode presentation forms,
//!   and `。` / `、` are nudged toward the top-right corner of their em-box.
//! - Kinsoku (禁則処理) rules avoid forbidden leading punctuation at the top of a new column.
//! - Overlays draw highlights/TTS/search behind glyphs and vertical underlines along the **right**
//!   edge of each column.
//!
//! Zero new dependencies: reuses `usvg`/`resvg`/`tiny-skia` and [`super::font_metrics`].

use std::fmt::Write as _;

use resvg::tiny_skia::{Pixmap, Transform};
use resvg::usvg;

use crate::{Block, ChapterIr, FontFamilyKind, Inline, InlineStyle, TableRow, TextAlign, TextTransform};

use super::font_metrics::{measure_char_advance, FontStyleKey};
use super::page_engine::{HitTestResult, PageOverlaySpan, PageViewportConfig, SelectionResult};
use super::{argb_to_hex_rgb, font_database};

// ---------------------------------------------------------------------------
// Public API types (mirrors page_engine.rs)
// ---------------------------------------------------------------------------

/// Laid-out vertical-rl chapter ready for RGBA rasterization, hit-testing, and text selection.
#[derive(Debug, Clone)]
pub struct VerticalChapterLayout {
    config: PageViewportConfig,
    pages: Vec<LaidOutVerticalPage>,
}

impl VerticalChapterLayout {
    pub fn page_count(&self) -> usize {
        self.pages.len()
    }

    pub fn render_page_rgba(
        &self,
        page_index: usize,
        overlays: &[PageOverlaySpan],
    ) -> Option<Vec<u8>> {
        let page = self.pages.get(page_index)?;
        let svg = build_vertical_page_svg(&self.config, page, overlays);
        let mut opts = usvg::Options::default();
        opts.fontdb = font_database();
        let tree = usvg::Tree::from_str(&svg, &opts).ok()?;
        let mut pixmap = Pixmap::new(self.config.width_px, self.config.height_px)?;
        resvg::render(&tree, Transform::identity(), &mut pixmap.as_mut());
        // tiny_skia::Pixmap stores premultiplied RGBA8888, matching Android ARGB_8888 buffers.
        Some(pixmap.data().to_vec())
    }

    pub fn hit_test(&self, page_index: usize, x: f32, y: f32) -> HitTestResult {
        let Some(page) = self.pages.get(page_index) else {
            return hit_not_found();
        };
        if page.glyphs.is_empty() || !x.is_finite() || !y.is_finite() {
            return hit_not_found();
        }

        // Exact containment first; small 2px epsilon avoids missing glyph edges.
        let mut hit_idx: Option<usize> = None;
        for (idx, g) in page.glyphs.iter().enumerate() {
            if x >= g.left && x <= g.right && y >= g.top && y <= g.bottom {
                hit_idx = Some(idx);
                break;
            }
        }
        if hit_idx.is_none() {
            let eps = 2.0f32;
            let mut best_dist = f32::MAX;
            for (idx, g) in page.glyphs.iter().enumerate() {
                if x >= g.left - eps
                    && x <= g.right + eps
                    && y >= g.top - eps
                    && y <= g.bottom + eps
                {
                    let cx = (g.left + g.right) * 0.5;
                    let cy = (g.top + g.bottom) * 0.5;
                    let d = (x - cx).powi(2) + (y - cy).powi(2);
                    if d < best_dist {
                        best_dist = d;
                        hit_idx = Some(idx);
                    }
                }
            }
        }

        let Some(idx) = hit_idx else {
            return hit_not_found();
        };
        let g = &page.glyphs[idx];
        let text = extract_hit_text(&page.glyphs, idx);
        HitTestResult {
            found: true,
            block_index: g.block_index as i32,
            char_offset: g.char_offset as i32,
            text,
            link_href: g.link_href.clone(),
            is_footnote: g.is_footnote,
            rect_left: g.left,
            rect_top: g.top,
            rect_right: g.right,
            rect_bottom: g.bottom,
        }
    }

    pub fn select_range(
        &self,
        page_index: usize,
        x1: f32,
        y1: f32,
        x2: f32,
        y2: f32,
    ) -> SelectionResult {
        let Some(page) = self.pages.get(page_index) else {
            return selection_empty();
        };
        if page.glyphs.is_empty()
            || !x1.is_finite()
            || !y1.is_finite()
            || !x2.is_finite()
            || !y2.is_finite()
        {
            return selection_empty();
        }

        let i1 = nearest_glyph_index_vertical(&page.glyphs, x1, y1);
        let i2 = nearest_glyph_index_vertical(&page.glyphs, x2, y2);
        let lo = i1.min(i2);
        let hi = i1.max(i2);

        let slice = &page.glyphs[lo..=hi];
        if slice.is_empty() {
            return selection_empty();
        }

        let mut text = String::with_capacity(slice.len() * 2);
        let mut rects: Vec<[f32; 4]> = Vec::new();
        let mut prev: Option<&VerticalGlyphBox> = None;

        for g in slice {
            if let Some(p) = prev {
                append_glyph_separator(&mut text, p, g, false);
            }
            text.push(g.ch);

            // Merge selection rects per column.
            if let (Some(p), Some(last_rect)) = (prev, rects.last_mut()) {
                if g.col_index == p.col_index {
                    last_rect[0] = last_rect[0].min(g.left);
                    last_rect[1] = last_rect[1].min(g.top);
                    last_rect[2] = last_rect[2].max(g.right);
                    last_rect[3] = last_rect[3].max(g.bottom);
                } else {
                    rects.push([g.left, g.top, g.right, g.bottom]);
                }
            } else {
                rects.push([g.left, g.top, g.right, g.bottom]);
            }

            prev = Some(g);
        }

        let first = &slice[0];
        let last = &slice[slice.len() - 1];
        SelectionResult {
            text,
            rects,
            start_block: first.block_index as i32,
            start_char: first.char_offset as i32,
            end_block: last.block_index as i32,
            end_char: last.char_offset.saturating_add(1) as i32,
        }
    }

    pub fn page_plain_text(&self, page_index: usize) -> String {
        let Some(page) = self.pages.get(page_index) else {
            return String::new();
        };
        if page.glyphs.is_empty() {
            return String::new();
        }

        let mut text = String::with_capacity(page.glyphs.len() * 2);
        let mut prev: Option<&VerticalGlyphBox> = None;
        for g in &page.glyphs {
            if let Some(p) = prev {
                append_glyph_separator(&mut text, p, g, true);
            }
            text.push(g.ch);
            prev = Some(g);
        }
        text.trim().to_string()
    }
}

pub fn layout_vertical_chapter(
    chapter: &ChapterIr,
    config: PageViewportConfig,
) -> VerticalChapterLayout {
    let cfg = normalize_config(config);
    let mut builder = VerticalPageBuilder::new(cfg, false);
    for (block_idx, block) in chapter.blocks.iter().enumerate() {
        builder.layout_block(block_idx as u32, block);
    }
    let pages = builder.finish();
    VerticalChapterLayout { config: cfg, pages }
}

/// Counts exact vertical-rl pages for `chapter` using the exact same pagination math
/// as [`layout_vertical_chapter`] without storing glyphs, SVG items, or decorative boxes.
///
/// Guarantee: `count_vertical_chapter_pages(ch, cfg) == layout_vertical_chapter(ch, cfg).page_count()`.
pub fn count_vertical_chapter_pages(chapter: &ChapterIr, config: PageViewportConfig) -> usize {
    let cfg = normalize_config(config);
    let mut builder = VerticalPageBuilder::new(cfg, true);
    for (block_idx, block) in chapter.blocks.iter().enumerate() {
        builder.layout_block(block_idx as u32, block);
    }
    builder.finish_count()
}

// ---------------------------------------------------------------------------
// Internal page model
// ---------------------------------------------------------------------------

#[derive(Debug, Clone, PartialEq)]
struct RunStyle {
    font_size_px: f32,
    bold: bool,
    italic: bool,
    underline: bool,
    strike: bool,
    is_link: bool,
    color_argb: u32,
    font_family: String,
    cross_axis_shift_px: f32,
}

#[derive(Debug, Clone)]
enum VerticalDrawItem {
    UprightGlyph {
        ch: char,
        nudge_top_right: bool,
        col_cx: f32,
        col_right: f32,
        top_y: f32,
        advance: f32,
        style: RunStyle,
    },
    RotatedRun {
        text: String,
        col_cx: f32,
        col_right: f32,
        top_y: f32,
        advance: f32,
        style: RunStyle,
    },
}

#[derive(Debug, Clone)]
struct DecorativeRect {
    x: f32,
    y: f32,
    w: f32,
    h: f32,
    rx: f32,
    fill_argb: u32,
    stroke_argb: u32,
    stroke_width: f32,
}

#[derive(Debug, Clone)]
struct DecorativeLine {
    x1: f32,
    y1: f32,
    x2: f32,
    y2: f32,
    stroke_argb: u32,
    stroke_width: f32,
}

#[derive(Debug, Clone)]
struct VerticalGlyphBox {
    block_index: u32,
    char_offset: u32,
    col_index: u32,
    ch: char,
    left: f32,
    top: f32,
    right: f32,
    bottom: f32,
    link_href: String,
    is_footnote: bool,
}

#[derive(Debug, Clone, Default)]
struct LaidOutVerticalPage {
    decor_rects: Vec<DecorativeRect>,
    decor_lines: Vec<DecorativeLine>,
    items: Vec<VerticalDrawItem>,
    glyphs: Vec<VerticalGlyphBox>,
}

#[derive(Debug, Clone)]
struct StyledChar {
    ch: char,
    block_index: u32,
    char_offset: u32,
    style: RunStyle,
    advance: f32,
    upright: bool,
    link_href: String,
    is_footnote: bool,
    is_synthetic: bool,
}

#[derive(Debug, Clone)]
struct WrappedColumn {
    chars: Vec<StyledChar>,
    length: f32,
    max_font_size: f32,
    col_stride: f32,
    top_offset: f32,
    align: TextAlign,
}

// ---------------------------------------------------------------------------
// Vertical typography helpers
// ---------------------------------------------------------------------------

/// Maps horizontal CJK punctuation characters to their Unicode vertical presentation forms.
fn vertical_punct_form(ch: char) -> char {
    match ch {
        '「' => '﹁',
        '」' => '﹂',
        '『' => '﹃',
        '』' => '﹄',
        '（' => '︵',
        '）' => '︶',
        '《' => '︽',
        '》' => '︾',
        '【' => '︻',
        '】' => '︼',
        '—' => '︱',
        '…' => '⋮',
        '〈' => '︿',
        '〉' => '﹀',
        '〔' => '︹',
        '〕' => '︺',
        '｛' => '︷',
        '｝' => '︸',
        other => other,
    }
}

/// Returns `true` for punctuation that must be nudged toward the top-right corner
/// of its em-box in vertical-rl CJK layout.
fn is_vertical_corner_punct(ch: char) -> bool {
    matches!(ch, '。' | '、')
}

/// Returns `true` for CJK ideographs, kana, Hangul, CJK symbols, full-width forms,
/// vertical presentation forms, and punctuation that stay upright in vertical-rl mode.
fn is_upright_in_vertical(ch: char) -> bool {
    let cp = ch as u32;
    matches!(
        cp,
        0x2E80..=0x2EFF // CJK Radicals Supplement
            | 0x2F00..=0x2FDF // Kangxi Radicals
            | 0x3000..=0x303F // CJK Symbols and Punctuation (。、、「」『』《》【】)
            | 0x3040..=0x309F // Hiragana
            | 0x30A0..=0x30FF // Katakana
            | 0x3100..=0x312F // Bopomofo
            | 0x3130..=0x318F // Hangul Compatibility Jamo
            | 0x31C0..=0x31EF // CJK Strokes
            | 0x3200..=0x32FF // Enclosed CJK Letters and Months
            | 0x3300..=0x33FF // CJK Compatibility
            | 0x3400..=0x4DBF // CJK Unified Ideographs Extension A
            | 0x4E00..=0x9FFF // CJK Unified Ideographs
            | 0xAC00..=0xD7AF // Hangul Syllables
            | 0xF900..=0xFAFF // CJK Compatibility Ideographs
            | 0xFE10..=0xFE19 // Vertical Forms
            | 0xFE30..=0xFE4F // CJK Compatibility Forms (﹁﹂﹃﹄︵︶︽︾︻︼︱)
            | 0xFF00..=0xFFEF // Halfwidth and Fullwidth Forms (full-width digits/symbols)
            | 0x20000..=0x2CEAF // CJK Unified Ideographs Extensions B–E
            | 0x2026 // … (mapped to ⋮)
            | 0x2014 // — (mapped to ︱)
            | 0x2015 // ―
            | 0x22EE // ⋮
            | 0x2022 // •
            | 0x00B7 // ·
    ) || matches!(ch, '“' | '”' | '‘' | '’' | '～' | '〜')
}

fn is_cjk_char(ch: char) -> bool {
    let cp = ch as u32;
    matches!(
        cp,
        0x2E80..=0x2EFF
            | 0x3000..=0x303F
            | 0x3040..=0x30FF
            | 0x31C0..=0x31EF
            | 0x3200..=0x32FF
            | 0x3400..=0x4DBF
            | 0x4E00..=0x9FFF
            | 0xAC00..=0xD7AF
            | 0xF900..=0xFAFF
            | 0xFE30..=0xFE4F
            | 0xFF00..=0xFFEF
            | 0x20000..=0x2CEAF
    )
}

/// Characters forbidden at the top of a new column (避頭点).
fn is_kinsoku_no_start(ch: char) -> bool {
    matches!(
        ch,
        '。' | '，'
            | '、'
            | '！'
            | '？'
            | '；'
            | '：'
            | '”'
            | '’'
            | '）'
            | ']'
            | '】'
            | '》'
            | '〉'
            | '』'
            | '」'
            | '〕'
            | '｝'
            | '·'
            | '…'
            | '—'
            | '～'
            | '〜'
            | '﹂'
            | '﹄'
            | '︶'
            | '︾'
            | '︼'
            | '﹀'
            | '︺'
            | '︸'
            | '︱'
            | '⋮'
            | '.'
            | ','
            | '!'
            | '?'
            | ';'
            | ':'
            | ')'
            | '}'
    )
}

/// Characters forbidden at the bottom of a column (避尾点).
fn is_kinsoku_no_end(ch: char) -> bool {
    matches!(
        ch,
        '“' | '‘'
            | '（'
            | '['
            | '【'
            | '《'
            | '〈'
            | '『'
            | '「'
            | '〔'
            | '｛'
            | '﹁'
            | '﹃'
            | '︵'
            | '︽'
            | '︻'
            | '︿'
            | '︹'
            | '︷'
            | '('
            | '{'
    )
}

fn measure_vertical_advance(ch: char, style: &RunStyle) -> (f32, bool) {
    if ch == '\n' {
        return (0.0, false);
    }
    let upright = is_upright_in_vertical(ch);
    let advance = if upright {
        style.font_size_px
    } else {
        measure_char_advance(
            ch,
            style.font_size_px,
            FontStyleKey {
                bold: style.bold,
                italic: style.italic,
                monospace: style.font_family == "monospace",
            },
        )
    };
    (advance, upright)
}

fn is_word_char(ch: char) -> bool {
    ch.is_ascii_alphanumeric() || ch == '_' || ch == '\'' || ch == '-'
}

// ---------------------------------------------------------------------------
// Config normalization
// ---------------------------------------------------------------------------

fn sanitize_f32(v: f32, default: f32, min: f32, max: f32) -> f32 {
    if v.is_finite() {
        v.clamp(min, max)
    } else {
        default
    }
}

fn normalize_config(raw: PageViewportConfig) -> PageViewportConfig {
    let width_px = raw.width_px.clamp(64, 4096);
    let height_px = raw.height_px.clamp(64, 4096);
    let w = width_px as f32;
    let h = height_px as f32;

    let mut pad_left_px = sanitize_f32(raw.pad_left_px, 0.0, 0.0, w * 0.45);
    let mut pad_right_px = sanitize_f32(raw.pad_right_px, 0.0, 0.0, w * 0.45);
    if w - pad_left_px - pad_right_px < 32.0 {
        let half = ((w - 32.0) * 0.5).max(0.0);
        pad_left_px = pad_left_px.min(half);
        pad_right_px = pad_right_px.min(half);
    }

    let mut pad_top_px = sanitize_f32(raw.pad_top_px, 0.0, 0.0, h * 0.45);
    let mut pad_bottom_px = sanitize_f32(raw.pad_bottom_px, 0.0, 0.0, h * 0.45);
    if h - pad_top_px - pad_bottom_px < 32.0 {
        let half = ((h - 32.0) * 0.5).max(0.0);
        pad_top_px = pad_top_px.min(half);
        pad_bottom_px = pad_bottom_px.min(half);
    }

    let font_size_px = sanitize_f32(raw.font_size_px, 24.0, 8.0, 128.0);
    let line_height_mult = sanitize_f32(raw.line_height_mult, 1.5, 1.0, 3.0);
    let paragraph_gap_px = sanitize_f32(raw.paragraph_gap_px, font_size_px * 0.5, 0.0, 200.0);
    let heading_scale = sanitize_f32(raw.heading_scale, 1.3, 0.8, 3.0);
    let accent_argb = if raw.accent_argb == 0 {
        raw.ink_argb
    } else {
        raw.accent_argb
    };

    PageViewportConfig {
        width_px,
        height_px,
        pad_left_px,
        pad_top_px,
        pad_right_px,
        pad_bottom_px,
        font_size_px,
        line_height_mult,
        paragraph_gap_px,
        heading_scale,
        bg_argb: raw.bg_argb,
        ink_argb: raw.ink_argb,
        accent_argb,
        first_line_indent_cjk: raw.first_line_indent_cjk,
        chapter_page_break: raw.chapter_page_break,
        is_dark: raw.is_dark,
    }
}

// ---------------------------------------------------------------------------
// Hit-test / selection helpers
// ---------------------------------------------------------------------------

fn hit_not_found() -> HitTestResult {
    HitTestResult {
        found: false,
        block_index: -1,
        char_offset: -1,
        text: String::new(),
        link_href: String::new(),
        is_footnote: false,
        rect_left: 0.0,
        rect_top: 0.0,
        rect_right: 0.0,
        rect_bottom: 0.0,
    }
}

fn selection_empty() -> SelectionResult {
    SelectionResult {
        text: String::new(),
        rects: Vec::new(),
        start_block: -1,
        start_char: -1,
        end_block: -1,
        end_char: -1,
    }
}

fn needs_soft_wrap_space(prev: &VerticalGlyphBox, cur: &VerticalGlyphBox) -> bool {
    !prev.ch.is_whitespace()
        && !cur.ch.is_whitespace()
        && prev.char_offset.saturating_add(1) < cur.char_offset
}

fn append_glyph_separator(
    text: &mut String,
    prev: &VerticalGlyphBox,
    cur: &VerticalGlyphBox,
    trim_before_newline: bool,
) {
    if cur.block_index != prev.block_index {
        if trim_before_newline {
            while text.ends_with([' ', '\t']) {
                text.pop();
            }
            if !text.is_empty() && !text.ends_with('\n') {
                text.push('\n');
            }
        } else if !text.ends_with('\n') {
            text.push('\n');
        }
    } else if cur.col_index != prev.col_index && needs_soft_wrap_space(prev, cur) {
        text.push(' ');
    }
}

/// Primary axis in vertical-rl is **X (column)**, secondary axis is **Y (top-to-bottom)**.
fn nearest_glyph_index_vertical(glyphs: &[VerticalGlyphBox], x: f32, y: f32) -> usize {
    let mut best_idx = 0usize;
    let mut best_x_dist = f32::MAX;
    let mut best_y_dist = f32::MAX;

    for (idx, g) in glyphs.iter().enumerate() {
        let x_dist = if x < g.left {
            g.left - x
        } else if x > g.right {
            x - g.right
        } else {
            0.0
        };
        let y_dist = if y < g.top {
            g.top - y
        } else if y > g.bottom {
            y - g.bottom
        } else {
            0.0
        };

        let is_better = x_dist + 0.01 < best_x_dist
            || ((x_dist - best_x_dist).abs() <= 0.01 && y_dist < best_y_dist);
        if is_better {
            best_x_dist = x_dist;
            best_y_dist = y_dist;
            best_idx = idx;
        }
    }
    best_idx
}

fn extract_hit_text(glyphs: &[VerticalGlyphBox], idx: usize) -> String {
    let target = &glyphs[idx];

    if !target.link_href.is_empty() {
        let mut start = idx;
        while start > 0
            && glyphs[start - 1].block_index == target.block_index
            && glyphs[start - 1].link_href == target.link_href
        {
            start -= 1;
        }
        let mut end = idx + 1;
        while end < glyphs.len()
            && glyphs[end].block_index == target.block_index
            && glyphs[end].link_href == target.link_href
        {
            end += 1;
        }
        let mut out = String::new();
        for i in start..end {
            if i > start
                && glyphs[i - 1].col_index != glyphs[i].col_index
                && needs_soft_wrap_space(&glyphs[i - 1], &glyphs[i])
            {
                out.push(' ');
            }
            out.push(glyphs[i].ch);
        }
        return out;
    }

    if is_word_char(target.ch) {
        let mut start = idx;
        while start > 0
            && glyphs[start - 1].block_index == target.block_index
            && glyphs[start - 1].char_offset + 1 == glyphs[start].char_offset
            && is_word_char(glyphs[start - 1].ch)
        {
            start -= 1;
        }
        let mut end = idx + 1;
        while end < glyphs.len()
            && glyphs[end].block_index == target.block_index
            && glyphs[end - 1].char_offset + 1 == glyphs[end].char_offset
            && is_word_char(glyphs[end].ch)
        {
            end += 1;
        }
        let mut out = String::new();
        for i in start..end {
            if i > start
                && glyphs[i - 1].col_index != glyphs[i].col_index
                && needs_soft_wrap_space(&glyphs[i - 1], &glyphs[i])
            {
                out.push(' ');
            }
            out.push(glyphs[i].ch);
        }
        return out;
    }

    target.ch.to_string()
}

// ---------------------------------------------------------------------------
// Vertical-RL page builder (shared exact path for layout & counting)
// ---------------------------------------------------------------------------

struct VerticalPageBuilder {
    cfg: PageViewportConfig,
    count_only: bool,
    page_count: usize,
    pages: Vec<LaidOutVerticalPage>,
    cur: LaidOutVerticalPage,
    cur_has_content: bool,
    /// Current column's right edge `x`. Starts at `width_px - pad_right_px` and moves left.
    cursor_right: f32,
    next_col_index: u32,
}

impl VerticalPageBuilder {
    fn new(cfg: PageViewportConfig, count_only: bool) -> Self {
        let start_right = cfg.width_px as f32 - cfg.pad_right_px;
        Self {
            cfg,
            count_only,
            page_count: 0,
            pages: Vec::new(),
            cur: LaidOutVerticalPage::default(),
            cur_has_content: false,
            cursor_right: start_right,
            next_col_index: 0,
        }
    }

    fn content_left(&self) -> f32 {
        self.cfg.pad_left_px
    }

    fn content_right(&self) -> f32 {
        self.cfg.width_px as f32 - self.cfg.pad_right_px
    }

    fn content_top(&self) -> f32 {
        self.cfg.pad_top_px
    }

    fn content_height(&self) -> f32 {
        (self.cfg.height_px as f32 - self.cfg.pad_top_px - self.cfg.pad_bottom_px).max(32.0)
    }

    fn content_bottom(&self) -> f32 {
        self.cfg.height_px as f32 - self.cfg.pad_bottom_px
    }

    fn new_page(&mut self) {
        if self.count_only {
            self.page_count += 1;
        } else {
            let finished = std::mem::take(&mut self.cur);
            self.pages.push(finished);
        }
        self.cur_has_content = false;
        self.cursor_right = self.content_right();
        self.next_col_index = 0;
    }

    fn ensure_col_space(&mut self, col_width: f32) {
        if self.cur_has_content && self.cursor_right - col_width < self.content_left() {
            self.new_page();
        }
    }

    fn add_gap(&mut self, gap: f32) {
        if gap > 0.0 && self.cur_has_content {
            self.cursor_right -= gap;
        }
    }

    fn subtle_ink(&self, alpha: u8) -> u32 {
        ((alpha as u32) << 24) | (self.cfg.ink_argb & 0x00FF_FFFF)
    }

    fn tint_bg(&self) -> u32 {
        if self.cfg.is_dark {
            0x1AFFFFFF
        } else {
            0x0F000000
        }
    }

    fn body_style(&self) -> RunStyle {
        RunStyle {
            font_size_px: self.cfg.font_size_px,
            bold: false,
            italic: false,
            underline: false,
            strike: false,
            is_link: false,
            color_argb: self.cfg.ink_argb,
            font_family: "serif".to_string(),
            cross_axis_shift_px: 0.0,
        }
    }

    fn layout_block(&mut self, block_index: u32, block: &Block) {
        match block {
            Block::Heading {
                level,
                id: _,
                style,
                inlines,
            } => {
                if self.cfg.chapter_page_break && self.cur_has_content {
                    self.new_page();
                } else {
                    self.add_gap(self.cfg.paragraph_gap_px * 1.15);
                }

                let factor = match level {
                    1 => self.cfg.heading_scale * 1.25,
                    2 => self.cfg.heading_scale * 1.08,
                    3 => self.cfg.heading_scale * 0.96,
                    4 => self.cfg.heading_scale * 0.88,
                    _ => self.cfg.heading_scale * 0.82,
                }
                .max(1.0);
                let base_fs = (self.cfg.font_size_px * factor).clamp(10.0, 128.0);
                let base_style = RunStyle {
                    font_size_px: base_fs,
                    bold: true,
                    italic: false,
                    underline: false,
                    strike: false,
                    is_link: false,
                    color_argb: self.cfg.ink_argb,
                    font_family: "sans-serif".to_string(),
                    cross_axis_shift_px: 0.0,
                };
                let chars = self.flatten_inlines(block_index, inlines, &base_style);
                let col_mult = (self.cfg.line_height_mult * 0.92).max(1.15);
                self.emit_flow_columns(
                    &chars,
                    self.content_top(),
                    self.content_height(),
                    0.0,
                    base_fs,
                    col_mult,
                    style.align,
                    None,
                    None,
                );
                let after_gap = block_margin_px(style.margin_bottom_em_x100, base_fs)
                    .max(self.cfg.paragraph_gap_px * 0.75);
                self.add_gap(after_gap);
            }
            Block::Paragraph {
                id: _,
                style,
                inlines,
            } => {
                let before_gap = block_margin_px(style.margin_top_em_x100, self.cfg.font_size_px);
                self.add_gap(before_gap);
                let base_style = self.body_style();
                let chars = self.flatten_inlines(block_index, inlines, &base_style);
                let first_indent = if self.cfg.first_line_indent_cjk
                    && chars
                        .iter()
                        .find(|c| !c.ch.is_whitespace())
                        .map(|c| is_cjk_char(c.ch))
                        .unwrap_or(false)
                {
                    self.cfg.font_size_px * 2.0
                } else {
                    (style.indent_em_x100 as f32 / 100.0 * self.cfg.font_size_px)
                        .clamp(0.0, self.content_height() * 0.35)
                };
                self.emit_flow_columns(
                    &chars,
                    self.content_top(),
                    self.content_height(),
                    first_indent,
                    self.cfg.font_size_px,
                    self.cfg.line_height_mult,
                    style.align,
                    None,
                    None,
                );
                let after_gap = block_margin_px(style.margin_bottom_em_x100, self.cfg.font_size_px)
                    .max(self.cfg.paragraph_gap_px);
                self.add_gap(after_gap);
            }
            Block::BlockQuote {
                id: _,
                style,
                inlines,
            } => {
                let indent = (self.cfg.font_size_px * 0.95).min(self.content_height() * 0.25);
                let inner_top = self.content_top() + indent;
                let inner_h = (self.content_height() - indent).max(32.0);
                let mut base_style = self.body_style();
                base_style.italic = true;
                base_style.color_argb = self.subtle_ink(0xCC);
                let chars = self.flatten_inlines(block_index, inlines, &base_style);
                let bar_color = if (self.cfg.accent_argb >> 24) == 0 {
                    self.cfg.accent_argb | 0xFF00_0000
                } else {
                    self.cfg.accent_argb
                };
                let bar_y = self.content_top() + self.cfg.font_size_px * 0.22;
                let bar_h = (self.cfg.font_size_px * 0.14).clamp(2.5, 6.0);
                self.emit_flow_columns(
                    &chars,
                    inner_top,
                    inner_h,
                    0.0,
                    self.cfg.font_size_px,
                    self.cfg.line_height_mult,
                    style.align,
                    Some((bar_y, bar_h, bar_color)),
                    None,
                );
                self.add_gap(self.cfg.paragraph_gap_px);
            }
            Block::ListItem {
                id: _,
                marker,
                depth,
                style,
                inlines,
            } => {
                let depth_f = (*depth).min(6) as f32;
                let marker_h = (self.cfg.font_size_px * 1.15).min(self.content_height() * 0.3);
                let total_indent = ((depth_f + 1.0) * marker_h).min(self.content_height() * 0.45);
                let inner_top = self.content_top() + total_indent;
                let inner_h = (self.content_height() - total_indent).max(32.0);

                let base_style = self.body_style();
                let chars = self.flatten_inlines(block_index, inlines, &base_style);
                let marker_text = if marker.trim().is_empty() {
                    "•".to_string()
                } else {
                    marker.trim().to_string()
                };
                let marker_y = (inner_top - marker_h).max(self.content_top());
                let marker_draw = Some((marker_text, marker_y, base_style));

                self.emit_flow_columns(
                    &chars,
                    inner_top,
                    inner_h,
                    0.0,
                    self.cfg.font_size_px,
                    self.cfg.line_height_mult,
                    style.align,
                    None,
                    marker_draw,
                );
                self.add_gap(self.cfg.paragraph_gap_px * 0.45);
            }
            Block::CodeBlock {
                id: _,
                language,
                code,
            } => {
                let code_fs = (self.cfg.font_size_px * 0.85).max(8.0);
                let pad = (code_fs * 0.55).max(6.0);
                let inner_top = self.content_top() + pad;
                let inner_h = (self.content_height() - pad * 2.0).max(24.0);
                let col_mult = (self.cfg.line_height_mult * 0.90).max(1.2);
                let style = RunStyle {
                    font_size_px: code_fs,
                    bold: false,
                    italic: false,
                    underline: false,
                    strike: false,
                    is_link: false,
                    color_argb: self.cfg.ink_argb,
                    font_family: "monospace".to_string(),
                    cross_axis_shift_px: 0.0,
                };

                let mut chars = Vec::with_capacity(code.chars().count());
                for (offset, ch) in code.chars().enumerate() {
                    let (advance, upright) = measure_vertical_advance(ch, &style);
                    chars.push(StyledChar {
                        ch,
                        block_index,
                        char_offset: offset as u32,
                        style: style.clone(),
                        advance,
                        upright,
                        link_href: String::new(),
                        is_footnote: false,
                        is_synthetic: false,
                    });
                }

                let cols = wrap_styled_columns(&chars, inner_h, 0.0, code_fs, col_mult, TextAlign::Start);
                let cols = if cols.is_empty() {
                    vec![WrappedColumn {
                        chars: Vec::new(),
                        length: 0.0,
                        max_font_size: code_fs,
                        col_stride: code_fs * col_mult,
                        top_offset: 0.0,
                        align: TextAlign::Start,
                    }]
                } else {
                    cols
                };

                let lang_header_w = if language.trim().is_empty() {
                    0.0
                } else {
                    code_fs * 1.15
                };
                let bg_fill = self.tint_bg();
                let border_color = self.subtle_ink(0x2A);

                let mut idx = 0usize;
                let mut first_slice = true;
                while idx < cols.len() {
                    let right_pad = if first_slice {
                        pad + lang_header_w
                    } else {
                        pad * 0.7
                    };
                    let first_w = right_pad + cols[idx].col_stride;
                    self.ensure_col_space(first_w + pad * 0.6);

                    let start_right = self.cursor_right;
                    let avail_w = start_right - self.content_left();
                    let mut slice_end = idx;
                    let mut cur_w = right_pad;
                    while slice_end < cols.len() {
                        let cw = cols[slice_end].col_stride;
                        if slice_end > idx && cur_w + cw + pad > avail_w {
                            break;
                        }
                        cur_w += cw;
                        slice_end += 1;
                    }
                    let box_w = cur_w + pad;
                    let box_left = start_right - box_w;

                    if !self.count_only {
                        self.cur.decor_rects.push(DecorativeRect {
                            x: box_left,
                            y: self.content_top(),
                            w: box_w,
                            h: self.content_height(),
                            rx: 6.0,
                            fill_argb: bg_fill,
                            stroke_argb: border_color,
                            stroke_width: 1.0,
                        });

                        if first_slice && !language.trim().is_empty() {
                            let badge_fs = (code_fs * 0.78).max(8.0);
                            let badge_cx = start_right - pad * 0.5 - badge_fs * 0.5;
                            let badge_len: f32 = language
                                .trim()
                                .chars()
                                .map(|c| {
                                    measure_char_advance(
                                        c,
                                        badge_fs,
                                        FontStyleKey {
                                            bold: true,
                                            italic: false,
                                            monospace: false,
                                        },
                                    )
                                })
                                .sum();
                            self.cur.items.push(VerticalDrawItem::RotatedRun {
                                text: language.trim().to_string(),
                                col_cx: badge_cx,
                                col_right: badge_cx + badge_fs * 0.5,
                                top_y: inner_top,
                                advance: badge_len,
                                style: RunStyle {
                                    font_size_px: badge_fs,
                                    bold: true,
                                    italic: false,
                                    underline: false,
                                    strike: false,
                                    is_link: false,
                                    color_argb: self.subtle_ink(0x99),
                                    font_family: "sans-serif".to_string(),
                                    cross_axis_shift_px: 0.0,
                                },
                            });
                        }
                    }

                    self.cursor_right = start_right - right_pad;
                    for col in &cols[idx..slice_end] {
                        self.commit_column(col, inner_top, inner_h);
                    }
                    self.cursor_right = box_left;
                    self.cur_has_content = true;

                    idx = slice_end;
                    first_slice = false;
                    if idx < cols.len() {
                        self.new_page();
                    }
                }
                self.add_gap(self.cfg.paragraph_gap_px);
            }
            Block::ThematicBreak => {
                let w = (self.cfg.font_size_px * 1.1).max(16.0);
                self.ensure_col_space(w);
                if !self.count_only {
                    let mid_x = self.cursor_right - w * 0.5;
                    let inset = self.content_height() * 0.1;
                    self.cur.decor_lines.push(DecorativeLine {
                        x1: mid_x,
                        y1: self.content_top() + inset,
                        x2: mid_x,
                        y2: self.content_bottom() - inset,
                        stroke_argb: self.subtle_ink(0x40),
                        stroke_width: 1.5,
                    });
                }
                self.cursor_right -= w;
                self.cur_has_content = true;
                self.add_gap(self.cfg.paragraph_gap_px * 0.5);
            }
            Block::PageBreak => {
                if self.cur_has_content {
                    self.new_page();
                }
            }
            Block::Footnote {
                id: _,
                label,
                inlines,
            } => {
                let fn_fs = (self.cfg.font_size_px * 0.85).max(8.0);
                let base_style = RunStyle {
                    font_size_px: fn_fs,
                    bold: false,
                    italic: false,
                    underline: false,
                    strike: false,
                    is_link: false,
                    color_argb: self.subtle_ink(0xCC),
                    font_family: "serif".to_string(),
                    cross_axis_shift_px: 0.0,
                };
                let chars = self.flatten_inlines(block_index, inlines, &base_style);
                let marker_h = (fn_fs * 2.0).min(self.content_height() * 0.25);
                let marker_text = if label.trim().is_empty() {
                    "*".to_string()
                } else {
                    format!("[{}]", label.trim())
                };
                let marker_draw = Some((marker_text, self.content_top(), base_style));
                self.emit_flow_columns(
                    &chars,
                    self.content_top() + marker_h,
                    (self.content_height() - marker_h).max(32.0),
                    0.0,
                    fn_fs,
                    self.cfg.line_height_mult,
                    TextAlign::Start,
                    None,
                    marker_draw,
                );
                self.add_gap(self.cfg.paragraph_gap_px * 0.5);
            }
            Block::Table { id: _, rows } => {
                self.layout_table_fallback(block_index, rows);
            }
            Block::Image {
                id: _,
                resource_path,
                alt,
                caption,
                ..
            } => {
                let label = if !caption.trim().is_empty() {
                    format!("[图片：{}]", caption.trim())
                } else if !alt.trim().is_empty() {
                    format!("[图片：{}]", alt.trim())
                } else if !resource_path.trim().is_empty() {
                    format!("[图片：{}]", resource_path.trim())
                } else {
                    "[图片]".to_string()
                };
                self.layout_fallback_text_block(block_index, &label);
            }
            Block::Svg { alt, .. } => {
                let label = if !alt.trim().is_empty() {
                    format!("[SVG：{}]", alt.trim())
                } else {
                    "[SVG]".to_string()
                };
                self.layout_fallback_text_block(block_index, &label);
            }
            Block::Math { source, .. } => {
                let label = if !source.trim().is_empty() {
                    format!("[公式：{}]", source.trim())
                } else {
                    "[公式]".to_string()
                };
                self.layout_fallback_text_block(block_index, &label);
            }
        }
    }

    fn layout_table_fallback(&mut self, block_index: u32, rows: &[TableRow]) {
        if rows.is_empty() {
            return;
        }
        let mut lines = Vec::new();
        for row in rows {
            let parts: Vec<String> = row
                .cells
                .iter()
                .map(|c| c.plain_text().trim().to_string())
                .filter(|s| !s.is_empty())
                .collect();
            if !parts.is_empty() {
                lines.push(parts.join(" ｜ "));
            }
        }
        if lines.is_empty() {
            return;
        }
        let text = lines.join("\n");
        self.layout_fallback_text_block(block_index, &text);
    }

    fn layout_fallback_text_block(&mut self, block_index: u32, label: &str) {
        let fs = (self.cfg.font_size_px * 0.88).max(8.0);
        let style = RunStyle {
            font_size_px: fs,
            bold: false,
            italic: true,
            underline: false,
            strike: false,
            is_link: false,
            color_argb: self.subtle_ink(0xBB),
            font_family: "sans-serif".to_string(),
            cross_axis_shift_px: 0.0,
        };
        let mut chars = Vec::with_capacity(label.chars().count());
        let mut offset = 0u32;
        for ch in label.chars() {
            if ch == '\r' {
                continue;
            }
            let (advance, upright) = measure_vertical_advance(ch, &style);
            chars.push(StyledChar {
                ch,
                block_index,
                char_offset: offset,
                style: style.clone(),
                advance,
                upright,
                link_href: String::new(),
                is_footnote: false,
                is_synthetic: false,
            });
            offset += 1;
        }
        self.emit_flow_columns(
            &chars,
            self.content_top(),
            self.content_height(),
            0.0,
            fs,
            self.cfg.line_height_mult,
            TextAlign::Start,
            None,
            None,
        );
        self.add_gap(self.cfg.paragraph_gap_px);
    }

    fn flatten_inlines(
        &self,
        block_index: u32,
        inlines: &[Inline],
        base: &RunStyle,
    ) -> Vec<StyledChar> {
        let mut out = Vec::new();
        let mut char_offset = 0u32;
        for inl in inlines {
            match inl {
                Inline::Text { text, style } => {
                    let rs = apply_inline_style(base, style, false, self.cfg.accent_argb);
                    push_styled_text(&mut out, text, block_index, &mut char_offset, &rs, style, "", false);
                }
                Inline::Link { text, href, style } => {
                    let rs = apply_inline_style(base, style, true, self.cfg.accent_argb);
                    push_styled_text(&mut out, text, block_index, &mut char_offset, &rs, style, href, false);
                }
                Inline::InternalLink {
                    text,
                    chapter_index,
                    anchor_id,
                    is_footnote,
                    style,
                } => {
                    let href = if *is_footnote {
                        format!("footnote:{chapter_index}:{anchor_id}")
                    } else if !anchor_id.is_empty() {
                        format!("internal:{chapter_index}#{anchor_id}")
                    } else {
                        format!("internal:{chapter_index}")
                    };
                    let rs = apply_inline_style(base, style, true, self.cfg.accent_argb);
                    push_styled_text(
                        &mut out,
                        text,
                        block_index,
                        &mut char_offset,
                        &rs,
                        style,
                        &href,
                        *is_footnote,
                    );
                }
                Inline::Ruby {
                    base: ruby_base,
                    annotation,
                } => {
                    let plain = InlineStyle::default();
                    push_styled_text(
                        &mut out,
                        ruby_base,
                        block_index,
                        &mut char_offset,
                        base,
                        &plain,
                        "",
                        false,
                    );
                    if !annotation.is_empty() {
                        let mut ann_style = base.clone();
                        ann_style.font_size_px = (base.font_size_px * 0.65).max(8.0);
                        ann_style.color_argb = self.subtle_ink(0xB0);
                        for ch in format!("({annotation})").chars() {
                            let (advance, upright) = measure_vertical_advance(ch, &ann_style);
                            out.push(StyledChar {
                                ch,
                                block_index,
                                char_offset,
                                style: ann_style.clone(),
                                advance,
                                upright,
                                link_href: String::new(),
                                is_footnote: false,
                                is_synthetic: true,
                            });
                        }
                    }
                }
                Inline::InlineImage { alt, .. } => {
                    let label = if alt.trim().is_empty() {
                        "[img]"
                    } else {
                        alt.trim()
                    };
                    let mut img_style = base.clone();
                    img_style.italic = true;
                    img_style.color_argb = self.subtle_ink(0xB0);
                    let plain = InlineStyle::default();
                    push_styled_text(
                        &mut out,
                        label,
                        block_index,
                        &mut char_offset,
                        &img_style,
                        &plain,
                        "",
                        false,
                    );
                }
                Inline::LineBreak => {
                    out.push(StyledChar {
                        ch: '\n',
                        block_index,
                        char_offset,
                        style: base.clone(),
                        advance: 0.0,
                        upright: false,
                        link_href: String::new(),
                        is_footnote: false,
                        is_synthetic: false,
                    });
                    char_offset += 1;
                }
                Inline::Math { source, .. } => {
                    let mut math_style = base.clone();
                    math_style.italic = true;
                    let plain = InlineStyle::default();
                    push_styled_text(
                        &mut out,
                        source,
                        block_index,
                        &mut char_offset,
                        &math_style,
                        &plain,
                        "",
                        false,
                    );
                }
            }
        }
        out
    }

    #[allow(clippy::too_many_arguments)]
    fn emit_flow_columns(
        &mut self,
        chars: &[StyledChar],
        area_top: f32,
        area_height: f32,
        first_col_indent: f32,
        default_font_size: f32,
        line_height_mult: f32,
        align: TextAlign,
        quote_bar: Option<(f32, f32, u32)>,
        marker_draw: Option<(String, f32, RunStyle)>,
    ) {
        if chars.is_empty() {
            return;
        }
        let cols = wrap_styled_columns(
            chars,
            area_height,
            first_col_indent,
            default_font_size,
            line_height_mult,
            align,
        );
        let mut marker_pending = marker_draw;
        for col in &cols {
            self.ensure_col_space(col.max_font_size);
            let col_right = self.cursor_right;
            let col_left = col_right - col.max_font_size;
            let col_cx = (col_left + col_right) * 0.5;

            if !self.count_only {
                if let Some((bar_y, bar_h, bar_color)) = quote_bar {
                    self.cur.decor_rects.push(DecorativeRect {
                        x: col_right - col.col_stride,
                        y: bar_y,
                        w: col.col_stride,
                        h: bar_h,
                        rx: bar_h * 0.5,
                        fill_argb: bar_color,
                        stroke_argb: 0,
                        stroke_width: 0.0,
                    });
                }

                if let Some((marker_text, marker_y, marker_style)) = marker_pending.take() {
                    let marker_len = marker_text.chars().count();
                    let first_ch = marker_text.chars().next();
                    if marker_len == 1 && first_ch.map(is_upright_in_vertical).unwrap_or(false) {
                        let ch = first_ch.unwrap();
                        let mapped = vertical_punct_form(ch);
                        self.cur.items.push(VerticalDrawItem::UprightGlyph {
                            ch: mapped,
                            nudge_top_right: is_vertical_corner_punct(ch),
                            col_cx,
                            col_right,
                            top_y: marker_y,
                            advance: marker_style.font_size_px,
                            style: marker_style,
                        });
                    } else {
                        let adv: f32 = marker_text
                            .chars()
                            .map(|c| measure_vertical_advance(c, &marker_style).0)
                            .sum();
                        self.cur.items.push(VerticalDrawItem::RotatedRun {
                            text: marker_text,
                            col_cx,
                            col_right,
                            top_y: marker_y,
                            advance: adv,
                            style: marker_style,
                        });
                    }
                }
            }

            self.commit_column(col, area_top, area_height);
        }
    }

    fn commit_column(&mut self, col: &WrappedColumn, area_top: f32, area_height: f32) {
        let col_right = self.cursor_right;
        let col_width = col.max_font_size;
        let col_left = col_right - col_width;
        let col_cx = (col_left + col_right) * 0.5;

        if !self.count_only {
            let align_shift = match col.align {
                TextAlign::Center => ((area_height - col.top_offset - col.length) * 0.5).max(0.0),
                TextAlign::End => (area_height - col.top_offset - col.length).max(0.0),
                TextAlign::Inherit | TextAlign::Start | TextAlign::Justify => 0.0,
            };

            let col_index = self.next_col_index;
            self.next_col_index = self.next_col_index.saturating_add(1);

            let mut y = area_top + col.top_offset + align_shift;
            let mut pending_rotated: Option<VerticalDrawItem> = None;

            for sc in &col.chars {
                let glyph_top = y;
                let glyph_bottom = y + sc.advance;
                if !sc.is_synthetic {
                    self.cur.glyphs.push(VerticalGlyphBox {
                        block_index: sc.block_index,
                        char_offset: sc.char_offset,
                        col_index,
                        ch: sc.ch,
                        left: col_left,
                        top: glyph_top,
                        right: col_right,
                        bottom: glyph_bottom,
                        link_href: sc.link_href.clone(),
                        is_footnote: sc.is_footnote,
                    });
                }

                if sc.ch != '\n' {
                    let eff_cx = col_cx + sc.style.cross_axis_shift_px;
                    let g_right = eff_cx + sc.style.font_size_px * 0.5;

                    if sc.upright {
                        if let Some(rot) = pending_rotated.take() {
                            self.cur.items.push(rot);
                        }
                        let mapped = vertical_punct_form(sc.ch);
                        self.cur.items.push(VerticalDrawItem::UprightGlyph {
                            ch: mapped,
                            nudge_top_right: is_vertical_corner_punct(sc.ch),
                            col_cx: eff_cx,
                            col_right: g_right,
                            top_y: glyph_top,
                            advance: sc.advance,
                            style: sc.style.clone(),
                        });
                    } else {
                        let merged = if let Some(VerticalDrawItem::RotatedRun {
                            text,
                            advance,
                            style,
                            col_cx: existing_cx,
                            ..
                        }) = pending_rotated.as_mut()
                        {
                            if *style == sc.style && (*existing_cx - eff_cx).abs() < 0.01 {
                                text.push(sc.ch);
                                *advance += sc.advance;
                                true
                            } else {
                                false
                            }
                        } else {
                            false
                        };
                        if !merged {
                            if let Some(rot) = pending_rotated.take() {
                                self.cur.items.push(rot);
                            }
                            pending_rotated = Some(VerticalDrawItem::RotatedRun {
                                text: sc.ch.to_string(),
                                col_cx: eff_cx,
                                col_right: g_right,
                                top_y: glyph_top,
                                advance: sc.advance,
                                style: sc.style.clone(),
                            });
                        }
                    }
                }
                y = glyph_bottom;
            }

            if let Some(rot) = pending_rotated {
                self.cur.items.push(rot);
            }
        }

        self.cursor_right -= col.col_stride;
        self.cur_has_content = true;
    }

    fn finish(mut self) -> Vec<LaidOutVerticalPage> {
        if self.cur_has_content || self.pages.is_empty() {
            self.pages.push(self.cur);
        }
        self.pages
    }

    fn finish_count(mut self) -> usize {
        if self.cur_has_content || self.page_count == 0 {
            self.page_count += 1;
        }
        self.page_count
    }
}

fn block_margin_px(margin_em_x100: u16, font_size_px: f32) -> f32 {
    (margin_em_x100 as f32 / 100.0 * font_size_px).clamp(0.0, font_size_px * 4.0)
}

fn apply_inline_style(
    base: &RunStyle,
    style: &InlineStyle,
    is_link: bool,
    accent_argb: u32,
) -> RunStyle {
    let mut rs = base.clone();
    if style.has_flag(InlineStyle::BOLD) {
        rs.bold = true;
    }
    if style.has_flag(InlineStyle::ITALIC) {
        rs.italic = true;
    }
    if style.has_flag(InlineStyle::UNDERLINE) {
        rs.underline = true;
    }
    if style.has_flag(InlineStyle::STRIKE) {
        rs.strike = true;
    }
    if is_link {
        rs.is_link = true;
        rs.underline = true;
    }

    let mut scale = if style.scale_x100 != 0 && style.scale_x100 != 100 {
        (style.scale_x100 as f32 / 100.0).clamp(0.5, 2.5)
    } else {
        1.0
    };
    if style.has_flag(InlineStyle::CODE) {
        rs.font_family = "monospace".to_string();
        if style.scale_x100 == 0 || style.scale_x100 == 100 {
            scale *= 0.90;
        }
    }
    if style.has_flag(InlineStyle::SMALL_CAPS) && (style.scale_x100 == 0 || style.scale_x100 == 100) {
        scale *= 0.85;
    }
    if style.has_flag(InlineStyle::SUP) {
        scale *= 0.72;
        rs.cross_axis_shift_px += base.font_size_px * 0.25;
    } else if style.has_flag(InlineStyle::SUB) {
        scale *= 0.72;
        rs.cross_axis_shift_px -= base.font_size_px * 0.20;
    }
    rs.font_size_px = (base.font_size_px * scale).clamp(8.0, 128.0);

    if style.color_argb != 0 {
        rs.color_argb = style.color_argb;
    } else if is_link {
        rs.color_argb = accent_argb;
    }

    if !style.has_flag(InlineStyle::CODE) {
        let generic = match style.font_family_kind {
            FontFamilyKind::Serif => Some("serif"),
            FontFamilyKind::SansSerif => Some("sans-serif"),
            FontFamilyKind::Monospace => Some("monospace"),
            FontFamilyKind::Cursive => Some("cursive"),
            FontFamilyKind::Fantasy => Some("fantasy"),
            FontFamilyKind::Inherit => None,
        };
        let sanitized_name = sanitize_font_family(&style.font_family_name);
        if !sanitized_name.is_empty() {
            let fallback = generic.unwrap_or(base.font_family.as_str());
            rs.font_family = format!("{sanitized_name}, {fallback}");
        } else if let Some(g) = generic {
            rs.font_family = g.to_string();
        }
    }

    rs
}

fn sanitize_font_family(name: &str) -> String {
    name.chars()
        .filter(|c| c.is_alphanumeric() || *c == ' ' || *c == '-' || *c == '_')
        .collect::<String>()
        .trim()
        .to_string()
}

#[allow(clippy::too_many_arguments)]
fn push_styled_text(
    out: &mut Vec<StyledChar>,
    text: &str,
    block_index: u32,
    char_offset: &mut u32,
    rs: &RunStyle,
    style: &InlineStyle,
    link_href: &str,
    is_footnote: bool,
) {
    let transform = style.text_transform();
    let small_caps = style.has_flag(InlineStyle::SMALL_CAPS);
    let mut prev_sep = true;

    for raw_ch in text.chars() {
        let ch = if raw_ch == '\r' {
            continue;
        } else if small_caps || matches!(transform, TextTransform::Uppercase) {
            raw_ch.to_uppercase().next().unwrap_or(raw_ch)
        } else if matches!(transform, TextTransform::Lowercase) {
            raw_ch.to_lowercase().next().unwrap_or(raw_ch)
        } else if matches!(transform, TextTransform::Capitalize) && prev_sep {
            raw_ch.to_uppercase().next().unwrap_or(raw_ch)
        } else {
            raw_ch
        };
        prev_sep = !ch.is_alphanumeric();

        let (advance, upright) = measure_vertical_advance(ch, rs);
        out.push(StyledChar {
            ch,
            block_index,
            char_offset: *char_offset,
            style: rs.clone(),
            advance,
            upright,
            link_href: link_href.to_string(),
            is_footnote,
            is_synthetic: false,
        });
        *char_offset += 1;
    }
}

// ---------------------------------------------------------------------------
// Vertical column wrapping with CJK kinsoku
// ---------------------------------------------------------------------------

fn wrap_styled_columns(
    chars: &[StyledChar],
    area_height: f32,
    first_col_indent: f32,
    default_font_size: f32,
    line_height_mult: f32,
    align: TextAlign,
) -> Vec<WrappedColumn> {
    let mut cols = Vec::new();
    let mut cur_chars: Vec<StyledChar> = Vec::new();
    let mut cur_len = 0.0f32;
    let mut is_first_col = true;

    let max_len_for = |first: bool| -> f32 {
        let indent = if first { first_col_indent } else { 0.0 };
        (area_height - indent).max(16.0)
    };

    let flush_col = |cols: &mut Vec<WrappedColumn>,
                     buf: &mut Vec<StyledChar>,
                     len: &mut f32,
                     first: &mut bool| {
        let top_offset = if *first { first_col_indent } else { 0.0 };
        let max_fs = buf
            .iter()
            .map(|c| c.style.font_size_px)
            .fold(default_font_size, f32::max);
        cols.push(WrappedColumn {
            chars: std::mem::take(buf),
            length: *len,
            max_font_size: max_fs,
            col_stride: max_fs * line_height_mult,
            top_offset,
            align,
        });
        *len = 0.0;
        *first = false;
    };

    let mut i = 0usize;
    while i < chars.len() {
        if chars[i].ch == '\n' {
            flush_col(&mut cols, &mut cur_chars, &mut cur_len, &mut is_first_col);
            i += 1;
            continue;
        }

        // Tokenize: CJK/upright chars and spaces individually; ASCII/Latin words together.
        let tok_start = i;
        if chars[i].upright || chars[i].ch == ' ' || chars[i].ch == '\t' {
            i += 1;
        } else {
            i += 1;
            while i < chars.len()
                && chars[i].ch != '\n'
                && chars[i].ch != ' '
                && chars[i].ch != '\t'
                && !chars[i].upright
            {
                i += 1;
            }
        }
        let token = &chars[tok_start..i];
        let token_len: f32 = token.iter().map(|c| c.advance).sum();
        let avail = max_len_for(is_first_col);

        // Drop leading space at the top of wrapped continuation columns.
        if cur_chars.is_empty() && !is_first_col && token.len() == 1 && token[0].ch == ' ' {
            continue;
        }

        if cur_len + token_len <= avail {
            cur_len += token_len;
            cur_chars.extend_from_slice(token);
            continue;
        }

        // Kinsoku: avoid leading closing punctuation at the top of a new column.
        if token.len() == 1 && is_kinsoku_no_start(token[0].ch) && !cur_chars.is_empty() {
            if cur_len + token_len <= avail * 1.15 {
                cur_len += token_len;
                cur_chars.extend_from_slice(token);
                flush_col(&mut cols, &mut cur_chars, &mut cur_len, &mut is_first_col);
                continue;
            }
            if cur_chars.len() > 1 {
                let pulled = cur_chars.pop().unwrap();
                cur_len = (cur_len - pulled.advance).max(0.0);
                flush_col(&mut cols, &mut cur_chars, &mut cur_len, &mut is_first_col);
                cur_len = pulled.advance + token_len;
                cur_chars.push(pulled);
                cur_chars.extend_from_slice(token);
                continue;
            }
        }

        if !cur_chars.is_empty() {
            // Kinsoku: avoid leaving opening punctuation orphaned at the bottom of a column.
            let mut carried: Option<StyledChar> = None;
            if cur_chars.len() > 1 && is_kinsoku_no_end(cur_chars.last().unwrap().ch) {
                let popped = cur_chars.pop().unwrap();
                cur_len = (cur_len - popped.advance).max(0.0);
                carried = Some(popped);
            }
            while cur_chars.last().map(|c| c.ch == ' ').unwrap_or(false) {
                let sp = cur_chars.pop().unwrap();
                cur_len = (cur_len - sp.advance).max(0.0);
            }
            flush_col(&mut cols, &mut cur_chars, &mut cur_len, &mut is_first_col);

            if let Some(c) = carried {
                cur_len += c.advance;
                cur_chars.push(c);
            }
            if token.len() == 1 && token[0].ch == ' ' {
                continue;
            }
        }

        let new_avail = max_len_for(is_first_col);
        if cur_len + token_len <= new_avail {
            cur_len += token_len;
            cur_chars.extend_from_slice(token);
        } else {
            // Break overlong token character by character.
            for sc in token {
                let limit = max_len_for(is_first_col);
                if !cur_chars.is_empty() && cur_len + sc.advance > limit {
                    flush_col(&mut cols, &mut cur_chars, &mut cur_len, &mut is_first_col);
                }
                cur_len += sc.advance;
                cur_chars.push(sc.clone());
            }
        }
    }

    if !cur_chars.is_empty() {
        flush_col(&mut cols, &mut cur_chars, &mut cur_len, &mut is_first_col);
    }

    cols
}

// ---------------------------------------------------------------------------
// SVG serialization
// ---------------------------------------------------------------------------

fn argb_alpha(argb: u32) -> f32 {
    ((argb >> 24) & 0xFF) as f32 / 255.0
}

fn effective_overlay_opacity(argb: u32, kind: u8) -> f32 {
    let raw_a = (argb >> 24) & 0xFF;
    if raw_a > 0 && raw_a < 255 {
        raw_a as f32 / 255.0
    } else {
        match kind {
            0 => 0.28, // highlight
            1 => 0.90, // underline
            2 => 0.24, // tts
            3 => 0.35, // search
            _ => 0.28,
        }
    }
}

/// Escape text for SVG XML 1.0, dropping forbidden ASCII control chars.
fn svg_escape_text(s: &str) -> String {
    let mut out = String::with_capacity(s.len());
    for c in s.chars() {
        match c {
            '&' => out.push_str("&amp;"),
            '<' => out.push_str("&lt;"),
            '>' => out.push_str("&gt;"),
            '"' => out.push_str("&quot;"),
            '\'' => out.push_str("&apos;"),
            '\t' => out.push_str("    "),
            '\n' | '\r' => out.push(' '),
            c if (c as u32) < 0x20 => {}
            _ => out.push(c),
        }
    }
    out
}

fn collect_overlay_rects(page: &LaidOutVerticalPage, span: &PageOverlaySpan) -> Vec<[f32; 4]> {
    if span.end_char <= span.start_char {
        return Vec::new();
    }
    let mut rects: Vec<[f32; 4]> = Vec::new();
    let mut last_col: Option<u32> = None;

    for g in &page.glyphs {
        if g.block_index == span.block_index
            && g.char_offset >= span.start_char
            && g.char_offset < span.end_char
        {
            if let (Some(prev_col), Some(last_rect)) = (last_col, rects.last_mut()) {
                if prev_col == g.col_index {
                    last_rect[0] = last_rect[0].min(g.left);
                    last_rect[1] = last_rect[1].min(g.top);
                    last_rect[2] = last_rect[2].max(g.right);
                    last_rect[3] = last_rect[3].max(g.bottom);
                    continue;
                }
            }
            rects.push([g.left, g.top, g.right, g.bottom]);
            last_col = Some(g.col_index);
        }
    }
    rects
}

fn push_decor_rect(svg: &mut String, r: &DecorativeRect) {
    let fill_a = argb_alpha(r.fill_argb);
    let stroke_a = argb_alpha(r.stroke_argb);
    let _ = write!(
        svg,
        r#"<rect x="{:.2}" y="{:.2}" width="{:.2}" height="{:.2}" rx="{:.2}""#,
        r.x, r.y, r.w, r.h, r.rx
    );
    if fill_a > 0.001 {
        let _ = write!(
            svg,
            r#" fill="{}" fill-opacity="{fill_a:.3}""#,
            argb_to_hex_rgb(r.fill_argb)
        );
    } else {
        svg.push_str(r#" fill="none""#);
    }
    if stroke_a > 0.001 && r.stroke_width > 0.0 {
        let _ = write!(
            svg,
            r#" stroke="{}" stroke-opacity="{stroke_a:.3}" stroke-width="{:.2}""#,
            argb_to_hex_rgb(r.stroke_argb),
            r.stroke_width
        );
    }
    svg.push_str("/>");
}

fn push_draw_item(svg: &mut String, item: &VerticalDrawItem) {
    match item {
        VerticalDrawItem::UprightGlyph {
            ch,
            nudge_top_right,
            col_cx,
            col_right,
            top_y,
            advance,
            style,
        } => {
            let fill_hex = argb_to_hex_rgb(style.color_argb);
            let fill_a = argb_alpha(style.color_argb);
            let weight = if style.bold { "bold" } else { "normal" };
            let fstyle = if style.italic { "italic" } else { "normal" };
            let family = svg_escape_text(&style.font_family);
            let fs = style.font_size_px;

            // Center upright glyph in its em-box; nudge `。`/`、` toward the top-right corner.
            let (draw_x, draw_y) = if *nudge_top_right {
                (*col_cx + fs * 0.45, *top_y + fs * 0.84 - fs * 0.45)
            } else {
                (*col_cx, *top_y + fs * 0.84)
            };

            let mut buf = [0u8; 4];
            let escaped = svg_escape_text(ch.encode_utf8(&mut buf));
            if fill_a >= 0.999 || fill_a <= 0.001 {
                let _ = write!(
                    svg,
                    r#"<text x="{draw_x:.2}" y="{draw_y:.2}" text-anchor="middle" fill="{fill_hex}" font-family="{family}" font-size="{fs:.2}" font-weight="{weight}" font-style="{fstyle}" xml:space="preserve">{escaped}</text>"#
                );
            } else {
                let _ = write!(
                    svg,
                    r#"<text x="{draw_x:.2}" y="{draw_y:.2}" text-anchor="middle" fill="{fill_hex}" fill-opacity="{fill_a:.3}" font-family="{family}" font-size="{fs:.2}" font-weight="{weight}" font-style="{fstyle}" xml:space="preserve">{escaped}</text>"#
                );
            }

            // Inline vertical underline along the RIGHT edge of the column.
            if *advance > 0.0 && style.underline {
                let ux = *col_right + fs * 0.04;
                let uw = (fs * 0.055).max(1.0);
                let _ = write!(
                    svg,
                    r#"<line x1="{ux:.2}" y1="{:.2}" x2="{ux:.2}" y2="{:.2}" stroke="{fill_hex}" stroke-width="{uw:.2}"/>"#,
                    *top_y,
                    *top_y + *advance
                );
            }
            // Inline vertical strikethrough through the column center.
            if *advance > 0.0 && style.strike {
                let sw = (fs * 0.055).max(1.0);
                let _ = write!(
                    svg,
                    r#"<line x1="{:.2}" y1="{:.2}" x2="{:.2}" y2="{:.2}" stroke="{fill_hex}" stroke-width="{sw:.2}"/>"#,
                    *col_cx,
                    *top_y,
                    *col_cx,
                    *top_y + *advance
                );
            }
        }
        VerticalDrawItem::RotatedRun {
            text,
            col_cx,
            col_right,
            top_y,
            advance,
            style,
        } => {
            if text.is_empty() {
                return;
            }
            let fill_hex = argb_to_hex_rgb(style.color_argb);
            let fill_a = argb_alpha(style.color_argb);
            let weight = if style.bold { "bold" } else { "normal" };
            let fstyle = if style.italic { "italic" } else { "normal" };
            let family = svg_escape_text(&style.font_family);
            let fs = style.font_size_px;
            let escaped = svg_escape_text(text);

            let cy = *top_y + *advance * 0.5;
            let baseline_y = cy + fs * 0.33;

            if fill_a >= 0.999 || fill_a <= 0.001 {
                let _ = write!(
                    svg,
                    r#"<text x="{:.2}" y="{baseline_y:.2}" text-anchor="middle" fill="{fill_hex}" font-family="{family}" font-size="{fs:.2}" font-weight="{weight}" font-style="{fstyle}" transform="rotate(90 {:.2} {cy:.2})" xml:space="preserve">{escaped}</text>"#,
                    *col_cx, *col_cx
                );
            } else {
                let _ = write!(
                    svg,
                    r#"<text x="{:.2}" y="{baseline_y:.2}" text-anchor="middle" fill="{fill_hex}" fill-opacity="{fill_a:.3}" font-family="{family}" font-size="{fs:.2}" font-weight="{weight}" font-style="{fstyle}" transform="rotate(90 {:.2} {cy:.2})" xml:space="preserve">{escaped}</text>"#,
                    *col_cx, *col_cx
                );
            }

            if *advance > 0.0 && style.underline {
                let ux = *col_right + fs * 0.04;
                let uw = (fs * 0.055).max(1.0);
                let _ = write!(
                    svg,
                    r#"<line x1="{ux:.2}" y1="{:.2}" x2="{ux:.2}" y2="{:.2}" stroke="{fill_hex}" stroke-width="{uw:.2}"/>"#,
                    *top_y,
                    *top_y + *advance
                );
            }
            if *advance > 0.0 && style.strike {
                let sw = (fs * 0.055).max(1.0);
                let _ = write!(
                    svg,
                    r#"<line x1="{:.2}" y1="{:.2}" x2="{:.2}" y2="{:.2}" stroke="{fill_hex}" stroke-width="{sw:.2}"/>"#,
                    *col_cx,
                    *top_y,
                    *col_cx,
                    *top_y + *advance
                );
            }
        }
    }
}

fn build_vertical_page_svg(
    cfg: &PageViewportConfig,
    page: &LaidOutVerticalPage,
    overlays: &[PageOverlaySpan],
) -> String {
    let w = cfg.width_px;
    let h = cfg.height_px;
    let mut svg = String::with_capacity(2048 + page.items.len() * 180);

    let bg_hex = argb_to_hex_rgb(cfg.bg_argb);
    let bg_a = argb_alpha(cfg.bg_argb);
    let _ = write!(
        svg,
        r#"<svg xmlns="http://www.w3.org/2000/svg" width="{w}" height="{h}" viewBox="0 0 {w} {h}">"#
    );
    if bg_a >= 0.999 {
        let _ = write!(svg, r#"<rect x="0" y="0" width="{w}" height="{h}" fill="{bg_hex}"/>"#);
    } else {
        let _ = write!(
            svg,
            r#"<rect x="0" y="0" width="{w}" height="{h}" fill="{bg_hex}" fill-opacity="{bg_a:.3}"/>"#
        );
    }

    // 1. Block decorative boxes (code blocks, blockquote bars).
    for r in &page.decor_rects {
        push_decor_rect(&mut svg, r);
    }

    // 2. Background overlays (0 = highlight, 2 = tts, 3 = search) drawn BEHIND text.
    for ov in overlays {
        if ov.kind == 1 {
            continue;
        }
        let color_hex = argb_to_hex_rgb(ov.argb);
        let opacity = effective_overlay_opacity(ov.argb, ov.kind);
        for rect in collect_overlay_rects(page, ov) {
            let rw = (rect[2] - rect[0]).max(0.0);
            let rh = (rect[3] - rect[1]).max(0.0);
            if rw <= 0.0 || rh <= 0.0 {
                continue;
            }
            let _ = write!(
                svg,
                r#"<rect x="{:.2}" y="{:.2}" width="{rw:.2}" height="{rh:.2}" rx="2" fill="{color_hex}" fill-opacity="{opacity:.3}"/>"#,
                rect[0], rect[1]
            );
        }
    }

    // 3. Decorative lines (thematic breaks).
    for l in &page.decor_lines {
        let stroke_a = argb_alpha(l.stroke_argb);
        if stroke_a <= 0.001 {
            continue;
        }
        let _ = write!(
            svg,
            r#"<line x1="{:.2}" y1="{:.2}" x2="{:.2}" y2="{:.2}" stroke="{}" stroke-opacity="{stroke_a:.3}" stroke-width="{:.2}" stroke-linecap="round"/>"#,
            l.x1,
            l.y1,
            l.x2,
            l.y2,
            argb_to_hex_rgb(l.stroke_argb),
            l.stroke_width
        );
    }

    // 4. Upright CJK glyphs and 90° clockwise rotated Latin/digit runs.
    for item in &page.items {
        push_draw_item(&mut svg, item);
    }

    // 5. Underline overlays (kind == 1) drawn along the RIGHT side of each vertical column.
    for ov in overlays {
        if ov.kind != 1 {
            continue;
        }
        let color_hex = argb_to_hex_rgb(ov.argb);
        let opacity = effective_overlay_opacity(ov.argb, ov.kind);
        for rect in collect_overlay_rects(page, ov) {
            let rh = (rect[3] - rect[1]).max(0.0);
            if rh <= 0.0 {
                continue;
            }
            let stroke_w = (cfg.font_size_px * 0.09).clamp(2.0, 5.0);
            let ux = rect[2] - stroke_w + 1.0;
            let _ = write!(
                svg,
                r#"<rect x="{ux:.2}" y="{:.2}" width="{stroke_w:.2}" height="{rh:.2}" fill="{color_hex}" fill-opacity="{opacity:.3}"/>"#,
                rect[1]
            );
        }
    }

    svg.push_str("</svg>");
    svg
}

// ---------------------------------------------------------------------------
// Internal unit tests
// ---------------------------------------------------------------------------

#[cfg(test)]
mod tests {
    use super::*;
    use crate::BlockStyle;

    fn sample_cfg() -> PageViewportConfig {
        PageViewportConfig {
            width_px: 400,
            height_px: 300,
            pad_left_px: 20.0,
            pad_top_px: 20.0,
            pad_right_px: 20.0,
            pad_bottom_px: 20.0,
            font_size_px: 24.0,
            line_height_mult: 1.5,
            paragraph_gap_px: 12.0,
            heading_scale: 1.3,
            bg_argb: 0xFFFFFFFF,
            ink_argb: 0xFF111111,
            accent_argb: 0xFF0055AA,
            first_line_indent_cjk: false,
            chapter_page_break: false,
            is_dark: false,
        }
    }

    #[test]
    fn vertical_punctuation_forms_map_correctly() {
        let pairs = [
            ('「', '﹁'),
            ('」', '﹂'),
            ('『', '﹃'),
            ('』', '﹄'),
            ('（', '︵'),
            ('）', '︶'),
            ('《', '︽'),
            ('》', '︾'),
            ('【', '︻'),
            ('】', '︼'),
            ('—', '︱'),
            ('…', '⋮'),
        ];
        for (src, expected) in pairs {
            assert_eq!(vertical_punct_form(src), expected, "mapping for {src}");
            assert!(is_upright_in_vertical(src));
        }
        assert!(is_vertical_corner_punct('。'));
        assert!(is_vertical_corner_punct('、'));
        assert!(!is_vertical_corner_punct('A'));
    }

    #[test]
    fn svg_rotates_ascii_runs_and_nudges_cjk_period() {
        let cfg = normalize_config(sample_cfg());
        let ch = ChapterIr {
            chapter_index: 0,
            href: "ch0.txt".to_string(),
            title: "縦書き".to_string(),
            fallback_reason: crate::FallbackReason::None,
            fallback_detail: String::new(),
            blocks: vec![Block::Paragraph {
                id: String::new(),
                style: BlockStyle::default(),
                inlines: vec![Inline::plain("「Hello」世界。")],
            }],
        };
        let layout = layout_vertical_chapter(&ch, cfg);
        let overlays = [
            PageOverlaySpan {
                block_index: 0,
                start_char: 0,
                end_char: 3,
                argb: 0x66FFE066,
                kind: 0,
            },
            PageOverlaySpan {
                block_index: 0,
                start_char: 7,
                end_char: 9,
                argb: 0xFFCC3300,
                kind: 1,
            },
        ];
        let svg = build_vertical_page_svg(&layout.config, &layout.pages[0], &overlays);
        assert!(svg.contains("﹁"), "opening corner bracket mapped");
        assert!(svg.contains("﹂"), "closing corner bracket mapped");
        assert!(svg.contains("transform=\"rotate(90 "), "ASCII run rotated 90° clockwise");
        assert!(svg.contains(">Hello<"), "contiguous ASCII run kept together");

        // Highlight behind text, underline after text along right edge.
        let hl_pos = svg.find("#FFE066").expect("highlight rect");
        let text_pos = svg.find("<text ").expect("text element");
        let ul_pos = svg.find("#CC3300").expect("underline rect");
        assert!(hl_pos < text_pos);
        assert!(ul_pos > text_pos);

        // Verify period `。` is nudged top-right relative to regular column center.
        let period_item = layout.pages[0]
            .items
            .iter()
            .find(|it| matches!(it, VerticalDrawItem::UprightGlyph { ch: '。', nudge_top_right: true, .. }))
            .expect("period glyph with top-right nudge");
        assert!(matches!(period_item, VerticalDrawItem::UprightGlyph { nudge_top_right: true, .. }));
    }
}
