//! Pure-Rust Phase 1 Page Layout & Direct RGBA Raster Engine.
//!
//! Paginates any unified [`ChapterIr`] (EPUB, AZW3/MOBI, Markdown, or TXT) into
//! viewport-sized pages with CJK-aware wrapping and basic kinsoku rules, supports
//! exact per-glyph hit-testing and drag selection, and rasterizes each page directly
//! to a premultiplied RGBA8888 pixel buffer via `usvg`/`resvg`/`tiny-skia`.

use std::collections::hash_map::DefaultHasher;
use std::collections::{HashMap, HashSet};
use std::hash::{Hash, Hasher};
use std::sync::{Mutex, OnceLock};
use std::fmt::Write as _;

use resvg::tiny_skia::{FilterQuality, Pixmap, PixmapPaint, Transform};
use resvg::usvg;

use crate::{
    Block, ChapterIr, FontFamilyKind, Inline, InlineStyle, MathFormat, TableRow, TextAlign,
    TextTransform,
};

use super::display_list::{text_style_flags, DisplayListEncoder};
use super::media_embed;
use super::txt_typography::{self, TxtTypographyOptions};
use super::{argb_to_hex_rgb, font_database, svg_uses_current_color};

// ---------------------------------------------------------------------------
// Public API types (stable contract consumed by reader-jni)
// ---------------------------------------------------------------------------

#[derive(Debug, Clone, Copy)]
pub struct PageViewportConfig {
    pub width_px: u32,
    pub height_px: u32,
    pub pad_left_px: f32,
    pub pad_top_px: f32,
    pub pad_right_px: f32,
    pub pad_bottom_px: f32,
    pub font_size_px: f32,
    pub line_height_mult: f32,
    pub paragraph_gap_px: f32,
    pub heading_scale: f32,
    pub bg_argb: u32,
    pub ink_argb: u32,
    pub accent_argb: u32,
    pub first_line_indent_cjk: bool,
    pub chapter_page_break: bool,
    pub is_dark: bool,
}

/// Optional image asset supplied by the host for embedding into [`Block::Image`] blocks.
#[derive(Debug, Clone)]
pub struct PageImageBlob {
    pub width_px: u32,
    pub height_px: u32,
    pub png_or_jpeg_bytes: Vec<u8>,
    pub mime: String,
}

#[derive(Debug, Clone, Copy)]
pub struct PageOverlaySpan {
    pub block_index: u32,
    pub start_char: u32,
    pub end_char: u32,
    pub argb: u32,
    /// 0 = highlight, 1 = underline, 2 = tts, 3 = search
    pub kind: u8,
}

#[derive(Debug, Clone)]
pub struct HitTestResult {
    pub found: bool,
    pub block_index: i32,
    pub char_offset: i32,
    pub text: String,
    pub link_href: String,
    pub is_footnote: bool,
    pub rect_left: f32,
    pub rect_top: f32,
    pub rect_right: f32,
    pub rect_bottom: f32,
}

impl HitTestResult {
    fn not_found() -> Self {
        Self {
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
}

#[derive(Debug, Clone)]
pub struct SelectionResult {
    pub text: String,
    pub rects: Vec<[f32; 4]>, // [left, top, right, bottom]
    pub start_block: i32,
    pub start_char: i32,
    pub end_block: i32,
    pub end_char: i32,
}

impl SelectionResult {
    fn empty() -> Self {
        Self {
            text: String::new(),
            rects: Vec::new(),
            start_block: -1,
            start_char: -1,
            end_block: -1,
            end_char: -1,
        }
    }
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
    baseline_shift_px: f32,
}

#[derive(Debug, Clone)]
struct StyledSegment {
    text: String,
    x: f32,
    baseline_y: f32,
    width: f32,
    style: RunStyle,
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
struct GlyphBox {
    block_index: u32,
    char_offset: u32,
    line_index: u32,
    ch: char,
    left: f32,
    top: f32,
    right: f32,
    bottom: f32,
    link_href: String,
    is_footnote: bool,
}

#[derive(Debug, Clone)]
enum MediaKind {
    Image {
        resource_path: String,
        fallback_segments: Vec<StyledSegment>,
    },
    Svg {
        sanitized_svg: String,
        nat_w: f32,
        nat_h: f32,
        has_current_color: bool,
        fallback_segments: Vec<StyledSegment>,
    },
    Math {
        source: String,
        format: MathFormat,
        display: bool,
        font_size_px: f32,
        fallback_segments: Vec<StyledSegment>,
    },
}

#[derive(Debug, Clone)]
struct MediaItem {
    x: f32,
    y: f32,
    w: f32,
    h: f32,
    frame_rect: DecorativeRect,
    draw_frame_always: bool,
    kind: MediaKind,
}

#[derive(Debug, Clone)]
struct RubyRun {
    x: f32,
    baseline_y: f32,
    width: f32,
    style: RunStyle,
    base_text: String,
    annotation: String,
    ruby_font_size_px: f32,
}

#[derive(Debug, Clone)]
struct MediaCardItem {
    x: f32,
    y: f32,
    w: f32,
    h: f32,
    is_video: bool,
    resource_path: String,
    label: String,
}

#[derive(Debug, Clone, Default)]
struct LaidOutPage {
    decor_rects: Vec<DecorativeRect>,
    decor_lines: Vec<DecorativeLine>,
    media_items: Vec<MediaItem>,
    media_cards: Vec<MediaCardItem>,
    ruby_runs: Vec<RubyRun>,
    segments: Vec<StyledSegment>,
    glyphs: Vec<GlyphBox>,
    has_content: bool,
}

#[derive(Debug, Clone)]
pub struct ChapterPageLayout {
    config: PageViewportConfig,
    pages: Vec<LaidOutPage>,
}

// ---------------------------------------------------------------------------
// Public ChapterPageLayout methods
// ---------------------------------------------------------------------------

impl ChapterPageLayout {
    pub fn page_count(&self) -> usize {
        self.pages.len()
    }

    pub fn render_page_rgba(
        &self,
        page_index: usize,
        overlays: &[PageOverlaySpan],
    ) -> Option<Vec<u8>> {
        self.render_page_rgba_internal(page_index, overlays, None)
    }

    /// Encodes a page into a compact `RBDL` v1 binary display list for direct hardware-accelerated
    /// rendering on Android `Canvas` / Skia without CPU SVG rasterization.
    ///
    /// Returns `None` if `page_index` is out of bounds or if the page contains inline vector media
    /// (`MediaKind::Svg` or `MediaKind::Math`) that should fall back to `render_page_rgba_with_images`.
    pub fn render_page_display_list(
        &self,
        page_index: usize,
        overlays: &[PageOverlaySpan],
    ) -> Option<Vec<u8>> {
        let page = self.pages.get(page_index)?;

        let mut enc = DisplayListEncoder::with_capacity(
            self.config.width_px as f32,
            self.config.height_px as f32,
            self.config.bg_argb,
            1024 + page.segments.len() * 64,
        );

        let emit_decor_rect = |enc: &mut DisplayListEncoder, r: &DecorativeRect| {
            if ((r.fill_argb >> 24) & 0xFF) > 0 && r.w > 0.0 && r.h > 0.0 {
                enc.fill_rect(r.x, r.y, r.w, r.h, r.rx, r.fill_argb);
            }
            if ((r.stroke_argb >> 24) & 0xFF) > 0 && r.stroke_width > 0.0 && r.w > 0.0 && r.h > 0.0
            {
                let x2 = r.x + r.w;
                let y2 = r.y + r.h;
                enc.stroke_line(r.x, r.y, x2, r.y, r.stroke_width, r.stroke_argb);
                enc.stroke_line(r.x, y2, x2, y2, r.stroke_width, r.stroke_argb);
                enc.stroke_line(r.x, r.y, r.x, y2, r.stroke_width, r.stroke_argb);
                enc.stroke_line(x2, r.y, x2, y2, r.stroke_width, r.stroke_argb);
            }
        };

        let emit_text_seg = |enc: &mut DisplayListEncoder, seg: &StyledSegment| {
            if seg.text.is_empty() {
                return;
            }
            let mut flags = 0u8;
            if seg.style.bold {
                flags |= text_style_flags::BOLD;
            }
            if seg.style.italic {
                flags |= text_style_flags::ITALIC;
            }
            if seg.style.underline {
                flags |= text_style_flags::UNDERLINE;
            }
            if seg.style.strike {
                flags |= text_style_flags::STRIKE;
            }
            if seg.style.is_link {
                flags |= text_style_flags::LINK;
            }
            if seg
                .style
                .font_family
                .to_ascii_lowercase()
                .contains("mono")
            {
                flags |= text_style_flags::MONOSPACE;
            }
            enc.draw_text_run(
                seg.x,
                seg.baseline_y + seg.style.baseline_shift_px,
                seg.style.font_size_px,
                seg.width,
                seg.style.color_argb,
                flags,
                &seg.style.font_family,
                &seg.text,
            );
        };

        // 1. Block decorative boxes (code blocks, blockquote bars, tables).
        for r in &page.decor_rects {
            emit_decor_rect(&mut enc, r);
        }

        // 1b. Embedded raster images, inline/block SVGs, and inline/block Math formulas.
        for item in &page.media_items {
            match &item.kind {
                MediaKind::Image {
                    resource_path,
                    fallback_segments,
                } => {
                    if item.draw_frame_always {
                        emit_decor_rect(&mut enc, &item.frame_rect);
                    }
                    if !resource_path.is_empty() {
                        enc.draw_image_ref(item.x, item.y, item.w, item.h, resource_path);
                    } else {
                        emit_decor_rect(&mut enc, &item.frame_rect);
                        for seg in fallback_segments {
                            emit_text_seg(&mut enc, seg);
                        }
                    }
                }
                MediaKind::Svg {
                    sanitized_svg,
                    nat_w,
                    nat_h,
                    has_current_color,
                    fallback_segments,
                } => {
                    if item.draw_frame_always {
                        emit_decor_rect(&mut enc, &item.frame_rect);
                    }
                    if let Some((pw, ph, rgba)) = rasterize_svg_cached(
                        sanitized_svg,
                        *nat_w,
                        *nat_h,
                        *has_current_color,
                        item.w,
                        item.h,
                        self.config.ink_argb,
                    ) {
                        let (draw_x, draw_y, scale) = fit_aspect_rect(
                            item.x,
                            item.y,
                            item.w,
                            item.h,
                            pw as f32,
                            ph as f32,
                            1.0,
                        );
                        enc.draw_inline_bitmap(
                            draw_x,
                            draw_y,
                            pw as f32 * scale,
                            ph as f32 * scale,
                            pw,
                            ph,
                            &rgba,
                        );
                    } else {
                        emit_decor_rect(&mut enc, &item.frame_rect);
                        for seg in fallback_segments {
                            emit_text_seg(&mut enc, seg);
                        }
                    }
                }
                MediaKind::Math {
                    source,
                    format,
                    display,
                    font_size_px,
                    fallback_segments,
                } => {
                    if item.draw_frame_always {
                        emit_decor_rect(&mut enc, &item.frame_rect);
                    }
                    let max_w = item.w.ceil().clamp(32.0, 2048.0) as u32;
                    if let Some((pw, ph, rgba)) = rasterize_math_cached(
                        source,
                        *format,
                        *display,
                        *font_size_px,
                        max_w,
                        self.config.ink_argb,
                    ) {
                        let (draw_x, draw_y, scale) = fit_aspect_rect(
                            item.x,
                            item.y,
                            item.w,
                            item.h,
                            pw as f32,
                            ph as f32,
                            1.0,
                        );
                        enc.draw_inline_bitmap(
                            draw_x,
                            draw_y,
                            pw as f32 * scale,
                            ph as f32 * scale,
                            pw,
                            ph,
                            &rgba,
                        );
                    } else {
                        if item.draw_frame_always {
                            emit_decor_rect(&mut enc, &item.frame_rect);
                        }
                        for seg in fallback_segments {
                            emit_text_seg(&mut enc, seg);
                        }
                    }
                }
            }
        }

        // 1c. Embedded audio/video media cards.
        for card in &page.media_cards {
            enc.draw_media_card(
                card.x,
                card.y,
                card.w,
                card.h,
                if card.is_video { 1 } else { 0 },
                &card.resource_path,
                &card.label,
            );
        }

        // 2. Background overlays (0 = highlight, 2 = tts, 3 = search) drawn behind text.
        for ov in overlays {
            if ov.kind == 1 {
                continue;
            }
            let alpha = (effective_overlay_opacity(ov.argb, ov.kind) * 255.0)
                .round()
                .clamp(0.0, 255.0) as u32;
            let argb = (alpha << 24) | (ov.argb & 0x00FF_FFFF);
            for rect in collect_overlay_rects(page, ov) {
                let rw = (rect[2] - rect[0]).max(0.0);
                let rh = (rect[3] - rect[1]).max(0.0);
                if rw > 0.0 && rh > 0.0 {
                    enc.fill_rect(rect[0], rect[1], rw, rh, 2.0, argb);
                }
            }
        }

        // 3. Decorative lines (thematic breaks).
        for l in &page.decor_lines {
            if ((l.stroke_argb >> 24) & 0xFF) > 0 && l.stroke_width > 0.0 {
                enc.stroke_line(l.x1, l.y1, l.x2, l.y2, l.stroke_width, l.stroke_argb);
            }
        }

        // 4. Text runs and ruby runs.
        for seg in &page.segments {
            emit_text_seg(&mut enc, seg);
        }
        for rr in &page.ruby_runs {
            if rr.base_text.is_empty() {
                continue;
            }
            let mut flags = 0u8;
            if rr.style.bold {
                flags |= text_style_flags::BOLD;
            }
            if rr.style.italic {
                flags |= text_style_flags::ITALIC;
            }
            if rr.style.underline {
                flags |= text_style_flags::UNDERLINE;
            }
            if rr.style.strike {
                flags |= text_style_flags::STRIKE;
            }
            if rr.style.is_link {
                flags |= text_style_flags::LINK;
            }
            if rr.style.font_family.to_ascii_lowercase().contains("mono") {
                flags |= text_style_flags::MONOSPACE;
            }
            enc.draw_ruby(
                rr.x,
                rr.baseline_y + rr.style.baseline_shift_px,
                rr.style.font_size_px,
                rr.width,
                rr.style.color_argb,
                flags,
                rr.ruby_font_size_px,
                &rr.style.font_family,
                &rr.base_text,
                &rr.annotation,
            );
        }

        // 5. Underline overlays (kind == 1) drawn beneath line text.
        for ov in overlays {
            if ov.kind != 1 {
                continue;
            }
            let alpha = (effective_overlay_opacity(ov.argb, ov.kind) * 255.0)
                .round()
                .clamp(0.0, 255.0) as u32;
            let argb = (alpha << 24) | (ov.argb & 0x00FF_FFFF);
            let stroke_h = (self.config.font_size_px * 0.09).clamp(2.0, 5.0);
            for rect in collect_overlay_rects(page, ov) {
                let rw = (rect[2] - rect[0]).max(0.0);
                if rw > 0.0 {
                    let uy = rect[3] - stroke_h - 1.0;
                    enc.fill_rect(rect[0], uy, rw, stroke_h, 0.0, argb);
                }
            }
        }

        enc.try_finish().ok()
    }

    /// Renders a page to premultiplied RGBA8888 while embedding any supplied [`PageImageBlob`]
    /// assets for [`Block::Image`] blocks (matching by `resource_path`).
    pub fn render_page_rgba_with_images(
        &self,
        page_index: usize,
        overlays: &[PageOverlaySpan],
        images: &HashMap<String, PageImageBlob>,
    ) -> Option<Vec<u8>> {
        self.render_page_rgba_internal(page_index, overlays, Some(images))
    }

    fn render_page_rgba_internal(
        &self,
        page_index: usize,
        overlays: &[PageOverlaySpan],
        images: Option<&HashMap<String, PageImageBlob>>,
    ) -> Option<Vec<u8>> {
        let page = self.pages.get(page_index)?;
        let resolved = resolve_page_media(&self.config, page, images);
        let svg = build_page_svg_with_media(&self.config, page, overlays, &resolved);
        let mut opts = usvg::Options::default();
        opts.fontdb = font_database();
        let tree = usvg::Tree::from_str(&svg, &opts).ok()?;
        let mut pixmap = Pixmap::new(self.config.width_px, self.config.height_px)?;
        resvg::render(&tree, Transform::identity(), &mut pixmap.as_mut());

        // Composite decoded raster images & math pixmaps directly via tiny-skia so PNG/RGBA
        // embeds work even when resvg's optional `raster-images` feature is disabled.
        let paint = PixmapPaint {
            quality: FilterQuality::Bilinear,
            ..PixmapPaint::default()
        };
        for item in &resolved {
            if let ResolvedMedia::RasterComposite {
                pixmap: src,
                draw_x,
                draw_y,
                scale,
            } = item
            {
                let transform = Transform::from_scale(*scale, *scale).post_translate(*draw_x, *draw_y);
                pixmap.draw_pixmap(0, 0, src.as_ref(), &paint, transform, None);
            }
        }

        // tiny_skia::Pixmap stores premultiplied RGBA8888, matching Android ARGB_8888 copyPixelsFromBuffer.
        Some(pixmap.data().to_vec())
    }

    pub fn hit_test(&self, page_index: usize, x: f32, y: f32) -> HitTestResult {
        let Some(page) = self.pages.get(page_index) else {
            return HitTestResult::not_found();
        };
        if page.glyphs.is_empty() || !x.is_finite() || !y.is_finite() {
            return HitTestResult::not_found();
        }

        // Exact containment first; small 2px epsilon avoids missing glyph borders.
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
            return HitTestResult::not_found();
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
            return SelectionResult::empty();
        };
        if page.glyphs.is_empty()
            || !x1.is_finite()
            || !y1.is_finite()
            || !x2.is_finite()
            || !y2.is_finite()
        {
            return SelectionResult::empty();
        }

        let i1 = nearest_glyph_index(&page.glyphs, x1, y1);
        let i2 = nearest_glyph_index(&page.glyphs, x2, y2);
        let lo = i1.min(i2);
        let hi = i1.max(i2);

        let slice = &page.glyphs[lo..=hi];
        if slice.is_empty() {
            return SelectionResult::empty();
        }

        let mut text = String::with_capacity(slice.len() * 2);
        let mut rects: Vec<[f32; 4]> = Vec::new();
        let mut prev: Option<&GlyphBox> = None;

        for g in slice {
            if let Some(p) = prev {
                append_glyph_separator(&mut text, p, g, false);
            }
            text.push(g.ch);

            if let (Some(p), Some(last_rect)) = (prev, rects.last_mut()) {
                if g.line_index == p.line_index {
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

    /// Returns the readable plain text of `page_index` for accessibility / screen readers,
    /// reusing the same soft-wrap space restoration logic as [`Self::select_range`] and
    /// [`extract_hit_text`], separating distinct blocks cleanly with `\n`.
    pub fn page_plain_text(&self, page_index: usize) -> String {
        let Some(page) = self.pages.get(page_index) else {
            return String::new();
        };
        if page.glyphs.is_empty() {
            return String::new();
        }

        let mut text = String::with_capacity(page.glyphs.len() * 2);
        let mut prev: Option<&GlyphBox> = None;
        for g in &page.glyphs {
            if let Some(p) = prev {
                append_glyph_separator(&mut text, p, g, true);
            }
            text.push(g.ch);
            prev = Some(g);
        }
        text.trim().to_string()
    }

    /// Returns `(start_glyph_rect, end_glyph_rect)` (`[left, top, right, bottom]`) for the
    /// first and last glyph in the normalized half-open range
    /// `[(start_block, start_char), (end_block, end_char))` on `page_index`.
    ///
    /// Returns `None` for out-of-range pages, negative indices, empty or reversed ranges,
    /// or when no glyphs on `page_index` fall within the range.
    pub fn selection_handle_rects(
        &self,
        page_index: usize,
        start_block: i32,
        start_char: i32,
        end_block: i32,
        end_char: i32,
    ) -> Option<([f32; 4], [f32; 4])> {
        let page = self.pages.get(page_index)?;
        if start_block < 0 || start_char < 0 || end_block < 0 || end_char < 0 {
            return None;
        }
        let start = (start_block as u32, start_char as u32);
        let end = (end_block as u32, end_char as u32);
        if start >= end {
            return None;
        }

        let mut first: Option<&GlyphBox> = None;
        let mut last: Option<&GlyphBox> = None;
        for g in &page.glyphs {
            let pos = (g.block_index, g.char_offset);
            if pos >= start && pos < end {
                if first.is_none() {
                    first = Some(g);
                }
                last = Some(g);
            }
        }

        let f = first?;
        let l = last?;
        Some((
            [f.left, f.top, f.right, f.bottom],
            [l.left, l.top, l.right, l.bottom],
        ))
    }

    /// Returns the deduplicated list of [`Block::Image`] resource hrefs referenced on
    /// `page_index`, preserving first-seen order so hosts can lazily load only the images
    /// needed for that page.
    pub fn page_image_hrefs(&self, page_index: usize) -> Vec<String> {
        let Some(page) = self.pages.get(page_index) else {
            return Vec::new();
        };
        let mut seen = HashSet::new();
        let mut hrefs = Vec::new();
        for item in &page.media_items {
            if let MediaKind::Image { resource_path, .. } = &item.kind {
                if !resource_path.trim().is_empty() && seen.insert(resource_path.as_str()) {
                    hrefs.push(resource_path.clone());
                }
            }
        }
        hrefs
    }
}

fn needs_soft_wrap_space(prev: &GlyphBox, cur: &GlyphBox) -> bool {
    !prev.ch.is_whitespace()
        && !cur.ch.is_whitespace()
        && prev.char_offset.saturating_add(1) < cur.char_offset
}

fn append_glyph_separator(
    text: &mut String,
    prev: &GlyphBox,
    cur: &GlyphBox,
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
    } else if cur.line_index != prev.line_index && needs_soft_wrap_space(prev, cur) {
        text.push(' ');
    }
}

fn nearest_glyph_index(glyphs: &[GlyphBox], x: f32, y: f32) -> usize {
    let mut best_idx = 0usize;
    let mut best_y_dist = f32::MAX;
    let mut best_x_dist = f32::MAX;

    for (idx, g) in glyphs.iter().enumerate() {
        let y_dist = if y < g.top {
            g.top - y
        } else if y > g.bottom {
            y - g.bottom
        } else {
            0.0
        };
        let x_dist = if x < g.left {
            g.left - x
        } else if x > g.right {
            x - g.right
        } else {
            0.0
        };

        let is_better = y_dist + 0.01 < best_y_dist
            || ((y_dist - best_y_dist).abs() <= 0.01 && x_dist < best_x_dist);
        if is_better {
            best_y_dist = y_dist;
            best_x_dist = x_dist;
            best_idx = idx;
        }
    }
    best_idx
}

fn extract_hit_text(glyphs: &[GlyphBox], idx: usize) -> String {
    let target = &glyphs[idx];

    // If inside a link, return the full contiguous link text on this block.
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
                && glyphs[i - 1].line_index != glyphs[i].line_index
                && needs_soft_wrap_space(&glyphs[i - 1], &glyphs[i])
            {
                out.push(' ');
            }
            out.push(glyphs[i].ch);
        }
        return out;
    }

    // For ASCII/Latin word characters, expand to the contiguous word.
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
                && glyphs[i - 1].line_index != glyphs[i].line_index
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

fn is_word_char(ch: char) -> bool {
    ch.is_ascii_alphanumeric() || ch == '_' || ch == '\'' || ch == '-'
}

// ---------------------------------------------------------------------------
// Config normalization & layout entry point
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

pub fn layout_chapter(chapter: &ChapterIr, config: PageViewportConfig) -> ChapterPageLayout {
    let cfg = normalize_config(config);
    let mut builder = PageBuilder::new(cfg);

    for (block_idx, block) in chapter.blocks.iter().enumerate() {
        builder.layout_block(block_idx as u32, block);
    }

    let pages = builder.finish();
    ChapterPageLayout { config: cfg, pages }
}

/// Paginates a chapter with optional TXT smart cleanup and inline footnote
/// annotation. When `txt_opts` is `None`, this delegates directly to
/// [`layout_chapter`].
pub fn layout_chapter_with_txt(
    chapter: &ChapterIr,
    config: PageViewportConfig,
    txt_opts: Option<TxtTypographyOptions>,
) -> ChapterPageLayout {
    let Some(opts) = txt_opts else {
        return layout_chapter(chapter, config);
    };
    let mut cfg = normalize_config(config);
    let transformed = txt_typography::transform_chapter_for_txt(chapter, opts);
    if opts.first_line_indent_cjk {
        // First-line indentation is applied selectively by `transform_line`
        // (skipping headings, dividers, lists, and pure-English lines).
        cfg.first_line_indent_cjk = false;
    }
    let mut builder = PageBuilder::new(cfg);
    builder.txt_footnote_peek = opts.footnote_peek_enabled;

    for (block_idx, block) in transformed.blocks.iter().enumerate() {
        builder.layout_block(block_idx as u32, block);
    }

    let pages = builder.finish();
    ChapterPageLayout { config: cfg, pages }
}

/// Counts exact pages for a single chapter using the same pagination math as
/// [`layout_chapter`] without storing SVG strings, `GlyphBox`es, segments, or
/// decorative vectors.
///
/// Guarantee: `count_chapter_pages(ch, cfg) == layout_chapter(ch, cfg).page_count()`.
pub fn count_chapter_pages(chapter: &ChapterIr, config: PageViewportConfig) -> usize {
    let cfg = normalize_config(config);
    let mut counter = PageCounter::new(cfg);
    counter.count_chapter(chapter)
}

/// Counts exact pages for every chapter in an [`crate::OpenedBook`], reusing
/// scratch buffers across chapters and borrowing in-memory chapters without
/// cloning when supported.
#[cfg(any(
    feature = "epub",
    feature = "mobi",
    feature = "markdown",
    feature = "txt"
))]
pub fn count_book_pages(book: &mut crate::OpenedBook, config: PageViewportConfig) -> Vec<usize> {
    let cfg = normalize_config(config);
    let chapter_count = book.manifest().chapters.len();
    let mut counts = Vec::with_capacity(chapter_count);
    let mut counter = PageCounter::new(cfg);

    for idx in 0..chapter_count {
        let idx_u32 = idx as u32;
        if let Some(ch) = book.chapter_ir_ref(idx_u32) {
            counts.push(counter.count_chapter(ch));
        } else if let Ok(ch) = book.load_chapter(idx_u32) {
            counts.push(counter.count_chapter(&ch));
        } else {
            counts.push(1);
        }
    }
    counts
}

// ---------------------------------------------------------------------------
// Styled character stream & line wrapping
// ---------------------------------------------------------------------------

#[derive(Debug, Clone)]
enum InlinePayload {
    Ruby {
        annotation: String,
        group_id: u32,
    },
    InlineImage {
        resource_path: String,
        alt: String,
    },
    InlineMath {
        source: String,
        format: MathFormat,
    },
}

#[derive(Debug, Clone)]
struct StyledChar {
    ch: char,
    block_index: u32,
    char_offset: u32,
    style: RunStyle,
    width: f32,
    link_href: String,
    is_footnote: bool,
    is_synthetic: bool,
    inline_payload: Option<InlinePayload>,
}

#[derive(Debug, Clone)]
struct WrappedLine {
    chars: Vec<StyledChar>,
    width: f32,
    max_font_size: f32,
    line_height: f32,
    left_offset: f32,
    align: TextAlign,
}

struct PageBuilder {
    cfg: PageViewportConfig,
    pages: Vec<LaidOutPage>,
    cur: LaidOutPage,
    cursor_y: f32,
    next_line_index: u32,
    next_ruby_group_id: u32,
    txt_footnote_peek: bool,
}

impl PageBuilder {
    fn new(cfg: PageViewportConfig) -> Self {
        Self {
            cfg,
            pages: Vec::new(),
            cur: LaidOutPage::default(),
            cursor_y: cfg.pad_top_px,
            next_line_index: 0,
            next_ruby_group_id: 1,
            txt_footnote_peek: false,
        }
    }

    fn content_left(&self) -> f32 {
        self.cfg.pad_left_px
    }

    fn content_width(&self) -> f32 {
        (self.cfg.width_px as f32 - self.cfg.pad_left_px - self.cfg.pad_right_px).max(32.0)
    }

    fn content_bottom(&self) -> f32 {
        self.cfg.height_px as f32 - self.cfg.pad_bottom_px
    }

    fn new_page(&mut self) {
        let finished = std::mem::take(&mut self.cur);
        self.pages.push(finished);
        self.cursor_y = self.cfg.pad_top_px;
        self.next_line_index = 0;
    }

    fn ensure_space(&mut self, height: f32) {
        if self.cur.has_content && self.cursor_y + height > self.content_bottom() {
            self.new_page();
        }
    }

    fn add_gap(&mut self, gap: f32) {
        if gap > 0.0 && self.cur.has_content {
            self.cursor_y += gap;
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

    fn layout_block(&mut self, block_index: u32, block: &Block) {
        match block {
            Block::Heading {
                level,
                id: _,
                style,
                inlines,
            } => {
                if self.cfg.chapter_page_break && self.cur.has_content {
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
                    baseline_shift_px: 0.0,
                };
                let chars = self.flatten_inlines(block_index, inlines, &base_style);
                let line_mult = (self.cfg.line_height_mult * 0.92).max(1.15);
                self.emit_flow_lines(
                    &chars,
                    self.content_left(),
                    self.content_width(),
                    0.0,
                    line_mult,
                    style.align,
                    None,
                    None,
                );
                let bottom_gap = block_margin_px(style.margin_bottom_em_x100, base_fs)
                    .max(self.cfg.paragraph_gap_px * 0.75);
                self.add_gap(bottom_gap);
            }
            Block::Paragraph {
                id: _,
                style,
                inlines,
            } => {
                let top_gap = block_margin_px(style.margin_top_em_x100, self.cfg.font_size_px);
                self.add_gap(top_gap);
                let base_style = self.body_style();
                let mut chars = self.flatten_inlines(block_index, inlines, &base_style);
                if self.txt_footnote_peek {
                    apply_txt_inline_footnotes(&mut chars, self.cfg.accent_argb);
                }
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
                        .clamp(0.0, self.content_width() * 0.35)
                };
                self.emit_flow_lines(
                    &chars,
                    self.content_left(),
                    self.content_width(),
                    first_indent,
                    self.cfg.line_height_mult,
                    style.align,
                    None,
                    None,
                );
                self.emit_embedded_media_cards(inlines, self.content_left(), self.content_width());
                let bottom_gap = block_margin_px(style.margin_bottom_em_x100, self.cfg.font_size_px)
                    .max(self.cfg.paragraph_gap_px);
                self.add_gap(bottom_gap);
            }
            Block::BlockQuote {
                id: _,
                style,
                inlines,
            } => {
                let indent = (self.cfg.font_size_px * 0.95).min(self.content_width() * 0.25);
                let inner_left = self.content_left() + indent;
                let inner_w = (self.content_width() - indent).max(32.0);
                let mut base_style = self.body_style();
                base_style.italic = true;
                base_style.color_argb = self.subtle_ink(0xCC);
                let mut chars = self.flatten_inlines(block_index, inlines, &base_style);
                if self.txt_footnote_peek {
                    apply_txt_inline_footnotes(&mut chars, self.cfg.accent_argb);
                }
                let bar_color = if (self.cfg.accent_argb >> 24) == 0 {
                    self.cfg.accent_argb | 0xFF00_0000
                } else {
                    self.cfg.accent_argb
                };
                let bar_x = self.content_left() + self.cfg.font_size_px * 0.22;
                let bar_w = (self.cfg.font_size_px * 0.14).clamp(2.5, 6.0);
                self.emit_flow_lines(
                    &chars,
                    inner_left,
                    inner_w,
                    0.0,
                    self.cfg.line_height_mult,
                    style.align,
                    Some((bar_x, bar_w, bar_color)),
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
                let marker_w = (self.cfg.font_size_px * 1.15).min(self.content_width() * 0.3);
                let total_indent = ((depth_f + 1.0) * marker_w).min(self.content_width() * 0.45);
                let inner_left = self.content_left() + total_indent;
                let inner_w = (self.content_width() - total_indent).max(32.0);

                let base_style = self.body_style();
                let mut chars = self.flatten_inlines(block_index, inlines, &base_style);
                if self.txt_footnote_peek {
                    apply_txt_inline_footnotes(&mut chars, self.cfg.accent_argb);
                }
                let marker_text = if marker.trim().is_empty() {
                    "•".to_string()
                } else {
                    marker.trim().to_string()
                };
                let marker_x = (inner_left - marker_w).max(self.content_left());
                let marker_draw = Some((marker_text, marker_x, base_style));

                self.emit_flow_lines(
                    &chars,
                    inner_left,
                    inner_w,
                    0.0,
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
                let inner_left = self.content_left() + pad;
                let inner_w = (self.content_width() - pad * 2.0).max(24.0);
                let line_mult = (self.cfg.line_height_mult * 0.90).max(1.2);
                let style = RunStyle {
                    font_size_px: code_fs,
                    bold: false,
                    italic: false,
                    underline: false,
                    strike: false,
                    is_link: false,
                    color_argb: self.cfg.ink_argb,
                    font_family: "monospace".to_string(),
                    baseline_shift_px: 0.0,
                };

                let mut chars = Vec::with_capacity(code.chars().count());
                for (offset, ch) in code.chars().enumerate() {
                    let width = estimate_char_width(ch, &style);
                    chars.push(StyledChar {
                        ch,
                        block_index,
                        char_offset: offset as u32,
                        style: style.clone(),
                        width,
                        link_href: String::new(),
                        is_footnote: false,
                        is_synthetic: false,
                inline_payload: None,
                    });
                }

                // Ensure optional language badge fits on top line if present.
                let lines = wrap_styled_chars(&chars, inner_w, 0.0, code_fs, line_mult, TextAlign::Start);
                let lines = if lines.is_empty() {
                    vec![WrappedLine {
                        chars: Vec::new(),
                        width: 0.0,
                        max_font_size: code_fs,
                        line_height: code_fs * line_mult,
                        left_offset: 0.0,
                        align: TextAlign::Start,
                    }]
                } else {
                    lines
                };

                let lang_header_h = if language.trim().is_empty() {
                    0.0
                } else {
                    code_fs * 1.15
                };
                let bg_fill = self.tint_bg();
                let border_color = self.subtle_ink(0x2A);

                let mut idx = 0usize;
                let mut first_slice = true;
                while idx < lines.len() {
                    let top_pad = if first_slice { pad + lang_header_h } else { pad * 0.7 };
                    let first_h = top_pad + lines[idx].line_height;
                    self.ensure_space(first_h + pad * 0.6);

                    let start_y = self.cursor_y;
                    let mut slice_end = idx;
                    let mut cur_h = top_pad;
                    while slice_end < lines.len() {
                        let lh = lines[slice_end].line_height;
                        if slice_end > idx && cur_h + lh + pad > self.content_bottom() - start_y {
                            break;
                        }
                        cur_h += lh;
                        slice_end += 1;
                    }
                    let box_h = cur_h + pad;

                    self.cur.decor_rects.push(DecorativeRect {
                        x: self.content_left(),
                        y: start_y,
                        w: self.content_width(),
                        h: box_h,
                        rx: 6.0,
                        fill_argb: bg_fill,
                        stroke_argb: border_color,
                        stroke_width: 1.0,
                    });

                    if first_slice && !language.trim().is_empty() {
                        let badge_fs = (code_fs * 0.78).max(8.0);
                        let badge_style = RunStyle {
                            font_size_px: badge_fs,
                            bold: true,
                            italic: false,
                            underline: false,
                            strike: false,
                            is_link: false,
                            color_argb: self.subtle_ink(0x99),
                            font_family: "sans-serif".to_string(),
                            baseline_shift_px: 0.0,
                        };
                        self.cur.segments.push(StyledSegment {
                            text: language.trim().to_string(),
                            x: inner_left,
                            baseline_y: start_y + pad * 0.5 + badge_fs * 0.82,
                            width: 0.0,
                            style: badge_style,
                        });
                    }

                    self.cursor_y = start_y + top_pad;
                    for line in &lines[idx..slice_end] {
                        self.commit_line(line, inner_left, inner_w);
                    }
                    self.cursor_y = start_y + box_h;
                    self.cur.has_content = true;

                    idx = slice_end;
                    first_slice = false;
                    if idx < lines.len() {
                        self.new_page();
                    }
                }
                self.add_gap(self.cfg.paragraph_gap_px);
            }
            Block::ThematicBreak => {
                let h = (self.cfg.font_size_px * 1.1).max(16.0);
                self.ensure_space(h);
                let mid_y = self.cursor_y + h * 0.5;
                let inset = self.content_width() * 0.1;
                self.cur.decor_lines.push(DecorativeLine {
                    x1: self.content_left() + inset,
                    y1: mid_y,
                    x2: self.content_left() + self.content_width() - inset,
                    y2: mid_y,
                    stroke_argb: self.subtle_ink(0x40),
                    stroke_width: 1.5,
                });
                self.cursor_y += h;
                self.cur.has_content = true;
                self.add_gap(self.cfg.paragraph_gap_px * 0.5);
            }
            Block::PageBreak => {
                if self.cur.has_content {
                    self.new_page();
                }
            }
            Block::Image {
                id: _,
                resource_path,
                alt,
                caption,
                width_px,
                height_px,
            } => {
                let label = image_placeholder_label(resource_path, alt, caption);
                let content_w = self.content_width();
                let content_h = (self.content_bottom() - self.cfg.pad_top_px).max(32.0);
                let (box_w, box_h) = image_box_size(
                    &self.cfg,
                    content_w,
                    content_h,
                    *width_px,
                    *height_px,
                    resource_path.is_empty(),
                    &label,
                );
                let remaining_h = self.content_bottom() - self.cursor_y;
                let at_page_top = !self.cur.has_content && self.cursor_y <= self.cfg.pad_top_px + 0.5;
                if !at_page_top && box_h > remaining_h {
                    self.new_page();
                }
                let start_y = self.cursor_y.max(self.cfg.pad_top_px);
                let avail_h = (self.content_bottom() - start_y).max(1.0).min(content_h);
                let final_h = box_h.min(avail_h);
                let final_w = if *width_px > 0 && *height_px > 0 && final_h < box_h {
                    (final_h * (*width_px as f32 / *height_px as f32))
                        .min(content_w)
                        .max(1.0)
                } else {
                    box_w.min(content_w).max(1.0)
                };
                let box_x = self.content_left() + ((content_w - final_w) * 0.5).max(0.0);
                let frame_rect = DecorativeRect {
                    x: box_x,
                    y: start_y,
                    w: final_w,
                    h: final_h,
                    rx: 6.0,
                    fill_argb: self.tint_bg(),
                    stroke_argb: self.subtle_ink(0x3A),
                    stroke_width: 1.0,
                };
                let fallback_segments = self.layout_placeholder_segments(&label, start_y, final_h);
                self.cur.media_items.push(MediaItem {
                    x: box_x,
                    y: start_y,
                    w: final_w,
                    h: final_h,
                    frame_rect,
                    draw_frame_always: false,
                    kind: MediaKind::Image {
                        resource_path: resource_path.clone(),
                        fallback_segments,
                    },
                });
                self.cursor_y = start_y + final_h;
                self.cur.has_content = true;
                self.add_gap(self.cfg.paragraph_gap_px);
            }
            Block::Svg {
                id: _,
                svg_xml,
                width_px,
                height_px,
                alt,
            } => {
                let label = svg_placeholder_label(alt);
                let max_page_h = (self.content_bottom() - self.cfg.pad_top_px).max(32.0);
                let (sanitized, box_h) = svg_box_plan(
                    &self.cfg,
                    self.content_width(),
                    max_page_h,
                    svg_xml,
                    *width_px,
                    *height_px,
                    &label,
                );
                self.ensure_space(box_h);
                let start_y = self.cursor_y;
                if let Some((clean_svg, nat_w, nat_h)) = sanitized {
                    let has_current_color = svg_uses_current_color(&clean_svg);
                    let frame_rect = DecorativeRect {
                        x: self.content_left(),
                        y: start_y,
                        w: self.content_width(),
                        h: box_h,
                        rx: 6.0,
                        fill_argb: self.tint_bg(),
                        stroke_argb: self.subtle_ink(0x3A),
                        stroke_width: 1.0,
                    };
                    let fallback_segments = self.layout_placeholder_segments(&label, start_y, box_h);
                    self.cur.media_items.push(MediaItem {
                        x: self.content_left(),
                        y: start_y,
                        w: self.content_width(),
                        h: box_h,
                        frame_rect,
                        draw_frame_always: false,
                        kind: MediaKind::Svg {
                            sanitized_svg: clean_svg,
                            nat_w,
                            nat_h,
                            has_current_color,
                            fallback_segments,
                        },
                    });
                    self.cursor_y = start_y + box_h;
                    self.cur.has_content = true;
                    self.add_gap(self.cfg.paragraph_gap_px);
                } else {
                    self.emit_placeholder_box(block_index, &label, box_h);
                }
            }
            Block::Math {
                id: _,
                source,
                format,
                display,
            } => {
                let label = math_placeholder_label(source, *format);
                let max_page_h = (self.content_bottom() - self.cfg.pad_top_px).max(32.0);
                let (box_h, math_fs) = math_box_plan(
                    &self.cfg,
                    self.content_width(),
                    max_page_h,
                    source,
                    *format,
                    *display,
                    &label,
                );
                if source.trim().is_empty() {
                    self.emit_placeholder_box(block_index, &label, box_h);
                } else {
                    self.ensure_space(box_h);
                    let start_y = self.cursor_y;
                    let pad = (self.cfg.font_size_px * 0.35).max(4.0).min(box_h * 0.15);
                    let frame_rect = DecorativeRect {
                        x: self.content_left(),
                        y: start_y,
                        w: self.content_width(),
                        h: box_h,
                        rx: 6.0,
                        fill_argb: if *display { self.tint_bg() } else { 0 },
                        stroke_argb: if *display { self.subtle_ink(0x28) } else { 0 },
                        stroke_width: if *display { 0.75 } else { 0.0 },
                    };
                    let fallback_segments = self.layout_placeholder_segments(&label, start_y, box_h);
                    self.cur.media_items.push(MediaItem {
                        x: self.content_left() + pad,
                        y: start_y + pad,
                        w: (self.content_width() - pad * 2.0).max(16.0),
                        h: (box_h - pad * 2.0).max(12.0),
                        frame_rect,
                        draw_frame_always: *display,
                        kind: MediaKind::Math {
                            source: source.clone(),
                            format: *format,
                            display: *display,
                            font_size_px: math_fs,
                            fallback_segments,
                        },
                    });
                    self.cursor_y = start_y + box_h;
                    self.cur.has_content = true;
                    self.add_gap(self.cfg.paragraph_gap_px);
                }
            }
            Block::Table { id: _, rows } => {
                self.layout_table(block_index, rows);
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
                    baseline_shift_px: 0.0,
                };
                let chars = self.flatten_inlines(block_index, inlines, &base_style);
                let marker_w = (fn_fs * 2.0).min(self.content_width() * 0.25);
                let marker_text = if label.trim().is_empty() {
                    "*".to_string()
                } else {
                    format!("[{}]", label.trim())
                };
                let marker_draw = Some((marker_text, self.content_left(), base_style));
                self.emit_flow_lines(
                    &chars,
                    self.content_left() + marker_w,
                    (self.content_width() - marker_w).max(32.0),
                    0.0,
                    self.cfg.line_height_mult,
                    TextAlign::Start,
                    None,
                    marker_draw,
                );
                self.add_gap(self.cfg.paragraph_gap_px * 0.5);
            }
        }
    }

    fn layout_placeholder_segments(
        &self,
        label: &str,
        box_y: f32,
        box_h: f32,
    ) -> Vec<StyledSegment> {
        let fs = (self.cfg.font_size_px * 0.88).max(8.0);
        let pad_x = (fs * 0.65).max(6.0);
        let pad_y = (fs * 0.55).max(6.0);
        let inner_w = (self.content_width() - pad_x * 2.0).max(24.0);
        let style = RunStyle {
            font_size_px: fs,
            bold: false,
            italic: true,
            underline: false,
            strike: false,
            is_link: false,
            color_argb: self.subtle_ink(0xBB),
            font_family: "sans-serif".to_string(),
            baseline_shift_px: 0.0,
        };
        let mut chars = Vec::with_capacity(label.chars().count());
        for (offset, ch) in label.chars().enumerate() {
            let width = estimate_char_width(ch, &style);
            chars.push(StyledChar {
                ch,
                block_index: 0,
                char_offset: offset as u32,
                style: style.clone(),
                width,
                link_href: String::new(),
                is_footnote: false,
                is_synthetic: true,
                inline_payload: None,
            });
        }
        let line_mult = (self.cfg.line_height_mult * 0.90).max(1.2);
        let lines = wrap_styled_chars(&chars, inner_w, 0.0, fs, line_mult, TextAlign::Center);
        let text_h: f32 = if lines.is_empty() {
            fs * line_mult
        } else {
            lines.iter().map(|l| l.line_height).sum()
        };
        let mut y = box_y + ((box_h - text_h) * 0.5).max(pad_y * 0.5);
        let mut segs = Vec::new();
        for line in &lines {
            if y + line.line_height > box_y + box_h {
                break;
            }
            let baseline_y = compute_baseline_y(y, line.line_height, line.max_font_size);
            let align_shift = ((inner_w - line.left_offset - line.width) * 0.5).max(0.0);
            let text: String = line.chars.iter().map(|c| c.ch).collect();
            if !text.is_empty() {
                segs.push(StyledSegment {
                    text,
                    x: self.content_left() + pad_x + line.left_offset + align_shift,
                    baseline_y,
                    width: line.width,
                    style: style.clone(),
                });
            }
            y += line.line_height;
        }
        segs
    }

    fn layout_table(&mut self, block_index: u32, rows: &[TableRow]) {
        let grid = resolve_table_grid(rows);
        if grid.num_rows == 0 || grid.num_cols == 0 {
            return;
        }
        let cell_fs = (self.cfg.font_size_px * 0.88).max(8.0);
        let pad_x = (cell_fs * 0.45).max(4.0);
        let pad_y = (cell_fs * 0.35).max(4.0);
        let line_mult = (self.cfg.line_height_mult * 0.90).max(1.15);
        let border = self.subtle_ink(0x3A);
        let header_bg = if self.cfg.is_dark { 0x26FFFFFF } else { 0x14000000 };
        let table_left = self.content_left();
        let table_w = self.content_width();

        let col_x = compute_table_col_x(&grid, rows, table_w, cell_fs, pad_x);
        let row_h = compute_table_row_heights(&grid, rows, &col_x, cell_fs, pad_x, pad_y, line_mult);
        let bands = compute_table_bands(&grid);
        let max_page_h = (self.content_bottom() - self.cfg.pad_top_px).max(32.0);

        let mut char_offsets: Vec<u32> = Vec::with_capacity(grid.cells.len());
        let mut cursor = 0u32;
        for pc in &grid.cells {
            char_offsets.push(cursor);
            let txt = rows[pc.row].cells[pc.cell_idx].plain_text();
            cursor = cursor.saturating_add(txt.chars().count() as u32 + 1);
        }

        for (b_start, b_end) in bands {
            let band_h: f32 = row_h[b_start..b_end].iter().sum();
            if band_h <= max_page_h {
                self.ensure_space(band_h);
                let slice_top = self.cursor_y;
                self.emit_table_slice(
                    block_index,
                    &grid,
                    rows,
                    &col_x,
                    &row_h,
                    &char_offsets,
                    b_start,
                    b_end,
                    table_left,
                    slice_top,
                    cell_fs,
                    pad_x,
                    pad_y,
                    line_mult,
                    border,
                    header_bg,
                );
                self.cursor_y = slice_top + band_h;
                self.cur.has_content = true;
            } else {
                let mut cur_r = b_start;
                while cur_r < b_end {
                    self.ensure_space(row_h[cur_r]);
                    let slice_top = self.cursor_y;
                    let avail = (self.content_bottom() - slice_top).max(0.0);
                    let mut slice_end = cur_r;
                    let mut slice_h = 0.0f32;
                    while slice_end < b_end {
                        let rh = row_h[slice_end];
                        if slice_end > cur_r && slice_h + rh > avail {
                            break;
                        }
                        slice_h += rh;
                        slice_end += 1;
                    }
                    self.emit_table_slice(
                        block_index,
                        &grid,
                        rows,
                        &col_x,
                        &row_h,
                        &char_offsets,
                        cur_r,
                        slice_end,
                        table_left,
                        slice_top,
                        cell_fs,
                        pad_x,
                        pad_y,
                        line_mult,
                        border,
                        header_bg,
                    );
                    self.cursor_y = slice_top + slice_h;
                    self.cur.has_content = true;
                    cur_r = slice_end;
                    if cur_r < b_end {
                        self.new_page();
                    }
                }
            }
        }
        self.add_gap(self.cfg.paragraph_gap_px);
    }

    #[allow(clippy::too_many_arguments)]
    fn emit_table_slice(
        &mut self,
        block_index: u32,
        grid: &TableGrid,
        rows: &[TableRow],
        col_x: &[f32],
        row_h: &[f32],
        char_offsets: &[u32],
        slice_start: usize,
        slice_end: usize,
        table_left: f32,
        slice_top: f32,
        cell_fs: f32,
        pad_x: f32,
        pad_y: f32,
        line_mult: f32,
        border: u32,
        header_bg: u32,
    ) {
        let mut row_y = Vec::with_capacity(slice_end - slice_start + 1);
        let mut acc = slice_top;
        row_y.push(acc);
        for &rh in &row_h[slice_start..slice_end] {
            acc += rh;
            row_y.push(acc);
        }

        for (idx, pc) in grid.cells.iter().enumerate() {
            let cell_r_end = pc.row + pc.row_span;
            if cell_r_end <= slice_start || pc.row >= slice_end {
                continue;
            }
            let vis_start = pc.row.max(slice_start);
            let vis_end = cell_r_end.min(slice_end);
            let cell_x = table_left + col_x[pc.col];
            let cell_w = (col_x[pc.col + pc.col_span] - col_x[pc.col]).max(1.0);
            let cell_y = row_y[vis_start - slice_start];
            let cell_h = (row_y[vis_end - slice_start] - cell_y).max(1.0);

            self.cur.decor_rects.push(DecorativeRect {
                x: cell_x,
                y: cell_y,
                w: cell_w,
                h: cell_h,
                rx: 0.0,
                fill_argb: if pc.is_header { header_bg } else { 0 },
                stroke_argb: border,
                stroke_width: 0.75,
            });

            // Draw cell text only on the slice where the cell begins (prevents duplicate text on split rowSpans).
            if pc.row < slice_start {
                continue;
            }
            let cell = &rows[pc.row].cells[pc.cell_idx];
            let text = cell.plain_text();
            if text.is_empty() {
                continue;
            }
            let style = RunStyle {
                font_size_px: cell_fs,
                bold: pc.is_header,
                italic: false,
                underline: false,
                strike: false,
                is_link: false,
                color_argb: self.cfg.ink_argb,
                font_family: "sans-serif".to_string(),
                baseline_shift_px: 0.0,
            };
            let base_offset = char_offsets[idx];
            let mut chars = Vec::with_capacity(text.chars().count());
            for (i, ch) in text.chars().enumerate() {
                let width = estimate_char_width(ch, &style);
                chars.push(StyledChar {
                    ch,
                    block_index,
                    char_offset: base_offset.saturating_add(i as u32),
                    style: style.clone(),
                    width,
                    link_href: String::new(),
                    is_footnote: false,
                    is_synthetic: false,
                inline_payload: None,
                });
            }
            let inner_w = (cell_w - pad_x * 2.0).max(16.0);
            let align = match pc.align {
                TextAlign::Inherit => TextAlign::Start,
                other => other,
            };
            let lines = wrap_styled_chars(&chars, inner_w, 0.0, cell_fs, line_mult, align);
            let text_h: f32 = if lines.is_empty() {
                cell_fs * line_mult
            } else {
                lines.iter().map(|l| l.line_height).sum()
            };
            let saved_y = self.cursor_y;
            self.cursor_y = cell_y + ((cell_h - text_h) * 0.5).max(pad_y * 0.5);
            for line in &lines {
                if self.cursor_y + line.line_height > cell_y + cell_h + 0.5 {
                    break;
                }
                self.commit_line(line, cell_x + pad_x, inner_w);
            }
            self.cursor_y = saved_y;
        }
    }

    fn emit_placeholder_box(&mut self, block_index: u32, label: &str, min_h: f32) {
        let fs = (self.cfg.font_size_px * 0.88).max(8.0);
        let pad_x = (fs * 0.65).max(6.0);
        let pad_y = (fs * 0.55).max(6.0);
        let inner_w = (self.content_width() - pad_x * 2.0).max(24.0);
        let style = RunStyle {
            font_size_px: fs,
            bold: false,
            italic: true,
            underline: false,
            strike: false,
            is_link: false,
            color_argb: self.subtle_ink(0xBB),
            font_family: "sans-serif".to_string(),
            baseline_shift_px: 0.0,
        };
        let mut chars = Vec::with_capacity(label.chars().count());
        for (offset, ch) in label.chars().enumerate() {
            let width = estimate_char_width(ch, &style);
            chars.push(StyledChar {
                ch,
                block_index,
                char_offset: offset as u32,
                style: style.clone(),
                width,
                link_href: String::new(),
                is_footnote: false,
                is_synthetic: false,
                inline_payload: None,
            });
        }
        let line_mult = (self.cfg.line_height_mult * 0.90).max(1.2);
        let lines = wrap_styled_chars(&chars, inner_w, 0.0, fs, line_mult, TextAlign::Center);
        let text_h: f32 = if lines.is_empty() {
            fs * line_mult
        } else {
            lines.iter().map(|l| l.line_height).sum()
        };
        let box_h = (text_h + pad_y * 2.0)
            .max(min_h)
            .min((self.content_bottom() - self.cfg.pad_top_px).max(32.0));

        self.ensure_space(box_h);
        let start_y = self.cursor_y;
        self.cur.decor_rects.push(DecorativeRect {
            x: self.content_left(),
            y: start_y,
            w: self.content_width(),
            h: box_h,
            rx: 6.0,
            fill_argb: self.tint_bg(),
            stroke_argb: self.subtle_ink(0x3A),
            stroke_width: 1.0,
        });

        let text_start_y = start_y + ((box_h - text_h) * 0.5).max(pad_y * 0.5);
        self.cursor_y = text_start_y;
        for line in &lines {
            if self.cursor_y + line.line_height > start_y + box_h {
                break;
            }
            self.commit_line(line, self.content_left() + pad_x, inner_w);
        }
        self.cursor_y = start_y + box_h;
        self.cur.has_content = true;
        self.add_gap(self.cfg.paragraph_gap_px);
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
            baseline_shift_px: 0.0,
        }
    }

    fn emit_embedded_media_cards(&mut self, inlines: &[Inline], area_left: f32, area_width: f32) {
        let scale = (self.cfg.font_size_px / 18.0).clamp(0.85, 1.35);
        for inl in inlines {
            if let Inline::Link { text, href, .. } = inl {
                let (is_video, res_path) = if let Some(rest) = href.strip_prefix("media:audio:") {
                    (false, rest.trim())
                } else if let Some(rest) = href.strip_prefix("media:video:") {
                    (true, rest.trim())
                } else {
                    continue;
                };
                if res_path.is_empty() {
                    continue;
                }
                let card_h = (if is_video { 76.0 } else { 62.0 }) * scale;
                self.ensure_space(card_h);
                let y = self.cursor_y;
                self.cur.media_cards.push(MediaCardItem {
                    x: area_left,
                    y,
                    w: area_width,
                    h: card_h,
                    is_video,
                    resource_path: res_path.to_string(),
                    label: text.trim().to_string(),
                });
                self.cursor_y = y + card_h + self.cfg.font_size_px * 0.35;
                self.cur.has_content = true;
            }
        }
    }

    fn flatten_inlines(
        &mut self,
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
                    push_styled_text(
                        &mut out,
                        text,
                        block_index,
                        &mut char_offset,
                        &rs,
                        style,
                        "",
                        false,
                    );
                }
                Inline::Link { text, href, style } => {
                    if href.starts_with("media:audio:") || href.starts_with("media:video:") {
                        char_offset = char_offset.saturating_add(text.chars().count() as u32);
                        continue;
                    }
                    let rs = apply_inline_style(base, style, true, self.cfg.accent_argb);
                    push_styled_text(
                        &mut out,
                        text,
                        block_index,
                        &mut char_offset,
                        &rs,
                        style,
                        href,
                        false,
                    );
                }
                Inline::InternalLink {
                    text,
                    chapter_index,
                    anchor_id,
                    is_footnote,
                    style,
                } => {
                    let rs = apply_inline_style(base, style, true, self.cfg.accent_argb);
                    let href = if anchor_id.is_empty() {
                        format!("reader://chapter/{chapter_index}")
                    } else {
                        format!("reader://chapter/{chapter_index}#{anchor_id}")
                    };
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
                Inline::Ruby { base: ruby_base, annotation } => {
                    let plain = InlineStyle::default();
                    let start_idx = out.len();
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
                    let ann = annotation.trim();
                    if !ann.is_empty() && out.len() > start_idx {
                        let group_id = self.next_ruby_group_id;
                        self.next_ruby_group_id = self.next_ruby_group_id.wrapping_add(1).max(1);
                        for sc in &mut out[start_idx..] {
                            sc.inline_payload = Some(InlinePayload::Ruby {
                                annotation: ann.to_string(),
                                group_id,
                            });
                        }
                    }
                }
                Inline::InlineImage {
                    resource_path,
                    alt,
                } => {
                    let trimmed_path = resource_path.trim();
                    if !trimmed_path.is_empty() {
                        let side = (base.font_size_px * 1.2).clamp(14.0, 56.0);
                        out.push(StyledChar {
                            ch: '\u{FFFC}',
                            block_index,
                            char_offset,
                            style: base.clone(),
                            width: side,
                            link_href: String::new(),
                            is_footnote: false,
                            is_synthetic: true,
                            inline_payload: Some(InlinePayload::InlineImage {
                                resource_path: trimmed_path.to_string(),
                                alt: alt.trim().to_string(),
                            }),
                        });
                        char_offset += 1;
                    } else {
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
                }
                Inline::LineBreak => {
                    out.push(StyledChar {
                        ch: '\n',
                        block_index,
                        char_offset,
                        style: base.clone(),
                        width: 0.0,
                        link_href: String::new(),
                        is_footnote: false,
                        is_synthetic: false,
                        inline_payload: None,
                    });
                    char_offset += 1;
                }
                Inline::Math { source, format } => {
                    let trimmed = source.trim();
                    if !trimmed.is_empty() {
                        let est_w = (trimmed.chars().count().clamp(2, 28) as f32
                            * base.font_size_px
                            * 0.54)
                            .clamp(base.font_size_px * 1.2, 260.0);
                        out.push(StyledChar {
                            ch: '\u{FFFC}',
                            block_index,
                            char_offset,
                            style: base.clone(),
                            width: est_w,
                            link_href: String::new(),
                            is_footnote: false,
                            is_synthetic: false,
                            inline_payload: Some(InlinePayload::InlineMath {
                                source: trimmed.to_string(),
                                format: *format,
                            }),
                        });
                        char_offset = char_offset.saturating_add(source.chars().count().max(1) as u32);
                    }
                }
            }
        }
        out
    }

    #[allow(clippy::too_many_arguments)]
    fn emit_flow_lines(
        &mut self,
        chars: &[StyledChar],
        area_left: f32,
        area_width: f32,
        first_line_indent: f32,
        line_height_mult: f32,
        align: TextAlign,
        quote_bar: Option<(f32, f32, u32)>,
        marker_draw: Option<(String, f32, RunStyle)>,
    ) {
        if chars.is_empty() {
            return;
        }
        let lines = wrap_styled_chars(
            chars,
            area_width,
            first_line_indent,
            self.cfg.font_size_px,
            line_height_mult,
            align,
        );
        let mut marker_pending = marker_draw;
        for line in &lines {
            self.ensure_space(line.line_height);
            let line_top = self.cursor_y;

            if let Some((bar_x, bar_w, bar_color)) = quote_bar {
                self.cur.decor_rects.push(DecorativeRect {
                    x: bar_x,
                    y: line_top,
                    w: bar_w,
                    h: line.line_height,
                    rx: bar_w * 0.5,
                    fill_argb: bar_color,
                    stroke_argb: 0,
                    stroke_width: 0.0,
                });
            }

            if let Some((marker_text, marker_x, marker_style)) = marker_pending.take() {
                let baseline_y = compute_baseline_y(line_top, line.line_height, line.max_font_size);
                self.cur.segments.push(StyledSegment {
                    text: marker_text,
                    x: marker_x,
                    baseline_y,
                    width: 0.0,
                    style: marker_style,
                });
            }

            self.commit_line(line, area_left, area_width);
        }
    }

    fn commit_line(&mut self, line: &WrappedLine, area_left: f32, area_width: f32) {
        let line_top = self.cursor_y;
        let line_bottom = line_top + line.line_height;
        let baseline_y = compute_baseline_y(line_top, line.line_height, line.max_font_size);

        let align_shift = match line.align {
            TextAlign::Center => ((area_width - line.left_offset - line.width) * 0.5).max(0.0),
            TextAlign::End => (area_width - line.left_offset - line.width).max(0.0),
            TextAlign::Inherit | TextAlign::Start | TextAlign::Justify => 0.0,
        };

        let line_index = self.next_line_index;
        self.next_line_index = self.next_line_index.saturating_add(1);

        let mut x = area_left + line.left_offset + align_shift;
        let mut cur_seg: Option<StyledSegment> = None;
        let mut cur_ruby: Option<(u32, RubyRun)> = None;

        for sc in &line.chars {
            let glyph_left = x;
            let glyph_right = x + sc.width;
            if !sc.is_synthetic {
                self.cur.glyphs.push(GlyphBox {
                    block_index: sc.block_index,
                    char_offset: sc.char_offset,
                    line_index,
                    ch: sc.ch,
                    left: glyph_left,
                    top: line_top,
                    right: glyph_right,
                    bottom: line_bottom,
                    link_href: sc.link_href.clone(),
                    is_footnote: sc.is_footnote,
                });
            }

            if sc.ch != '\n' {
                let seg_baseline = baseline_y + sc.style.baseline_shift_px;
                match &sc.inline_payload {
                    Some(InlinePayload::Ruby { annotation, group_id }) => {
                        if let Some(f) = cur_seg.take() {
                            self.cur.segments.push(f);
                        }
                        if let Some((active_gid, rr)) = cur_ruby.as_mut() {
                            if *active_gid == *group_id {
                                rr.base_text.push(sc.ch);
                                rr.width += sc.width;
                            } else {
                                let finished = cur_ruby.replace((
                                    *group_id,
                                    RubyRun {
                                        x: glyph_left,
                                        baseline_y: seg_baseline,
                                        width: sc.width,
                                        style: sc.style.clone(),
                                        base_text: sc.ch.to_string(),
                                        annotation: annotation.clone(),
                                        ruby_font_size_px: (sc.style.font_size_px * 0.5).max(8.0),
                                    },
                                ));
                                if let Some((_, prev_rr)) = finished {
                                    self.cur.ruby_runs.push(prev_rr);
                                }
                            }
                        } else {
                            cur_ruby = Some((
                                *group_id,
                                RubyRun {
                                    x: glyph_left,
                                    baseline_y: seg_baseline,
                                    width: sc.width,
                                    style: sc.style.clone(),
                                    base_text: sc.ch.to_string(),
                                    annotation: annotation.clone(),
                                    ruby_font_size_px: (sc.style.font_size_px * 0.5).max(8.0),
                                },
                            ));
                        }
                    }
                    Some(InlinePayload::InlineImage { resource_path, alt }) => {
                        if let Some(f) = cur_seg.take() {
                            self.cur.segments.push(f);
                        }
                        if let Some((_, rr)) = cur_ruby.take() {
                            self.cur.ruby_runs.push(rr);
                        }
                        let img_h = (sc.style.font_size_px * 1.15).min(line.line_height);
                        let img_y = (seg_baseline - img_h * 0.85).max(line_top);
                        let fallback_label = if alt.is_empty() { "[img]" } else { alt.as_str() };
                        let mut fb_style = sc.style.clone();
                        fb_style.italic = true;
                        self.cur.media_items.push(MediaItem {
                            x: glyph_left,
                            y: img_y,
                            w: sc.width,
                            h: img_h,
                            frame_rect: DecorativeRect {
                                x: glyph_left,
                                y: img_y,
                                w: sc.width,
                                h: img_h,
                                rx: 2.0,
                                fill_argb: 0,
                                stroke_argb: 0,
                                stroke_width: 0.0,
                            },
                            draw_frame_always: false,
                            kind: MediaKind::Image {
                                resource_path: resource_path.clone(),
                                fallback_segments: vec![StyledSegment {
                                    text: fallback_label.to_string(),
                                    x: glyph_left,
                                    baseline_y: seg_baseline,
                                    width: sc.width,
                                    style: fb_style,
                                }],
                            },
                        });
                    }
                    Some(InlinePayload::InlineMath { source, format }) => {
                        if let Some(f) = cur_seg.take() {
                            self.cur.segments.push(f);
                        }
                        if let Some((_, rr)) = cur_ruby.take() {
                            self.cur.ruby_runs.push(rr);
                        }
                        let math_h = (sc.style.font_size_px * 1.35).min(line.line_height);
                        let math_y = line_top + (line.line_height - math_h) * 0.5;
                        let mut fb_style = sc.style.clone();
                        fb_style.italic = true;
                        self.cur.media_items.push(MediaItem {
                            x: glyph_left,
                            y: math_y,
                            w: sc.width,
                            h: math_h,
                            frame_rect: DecorativeRect {
                                x: glyph_left,
                                y: math_y,
                                w: sc.width,
                                h: math_h,
                                rx: 2.0,
                                fill_argb: 0,
                                stroke_argb: 0,
                                stroke_width: 0.0,
                            },
                            draw_frame_always: false,
                            kind: MediaKind::Math {
                                source: source.clone(),
                                format: *format,
                                display: false,
                                font_size_px: sc.style.font_size_px,
                                fallback_segments: vec![StyledSegment {
                                    text: source.clone(),
                                    x: glyph_left,
                                    baseline_y: seg_baseline,
                                    width: sc.width,
                                    style: fb_style,
                                }],
                            },
                        });
                    }
                    None => {
                        if let Some((_, rr)) = cur_ruby.take() {
                            self.cur.ruby_runs.push(rr);
                        }
                        if let Some(seg) = cur_seg.as_mut() {
                            if seg.style == sc.style && (seg.baseline_y - seg_baseline).abs() < 0.01 {
                                seg.text.push(sc.ch);
                                seg.width += sc.width;
                            } else {
                                let finished = cur_seg.replace(StyledSegment {
                                    text: sc.ch.to_string(),
                                    x: glyph_left,
                                    baseline_y: seg_baseline,
                                    width: sc.width,
                                    style: sc.style.clone(),
                                });
                                if let Some(f) = finished {
                                    self.cur.segments.push(f);
                                }
                            }
                        } else {
                            cur_seg = Some(StyledSegment {
                                text: sc.ch.to_string(),
                                x: glyph_left,
                                baseline_y: seg_baseline,
                                width: sc.width,
                                style: sc.style.clone(),
                            });
                        }
                    }
                }
            }
            x = glyph_right;
        }

        if let Some(seg) = cur_seg {
            self.cur.segments.push(seg);
        }
        if let Some((_, rr)) = cur_ruby {
            self.cur.ruby_runs.push(rr);
        }

        self.cursor_y = line_bottom;
        self.cur.has_content = true;
    }

    fn finish(mut self) -> Vec<LaidOutPage> {
        if self.cur.has_content || self.pages.is_empty() {
            self.pages.push(self.cur);
        }
        self.pages
    }
}

fn apply_txt_inline_footnotes(chars: &mut [StyledChar], accent_argb: u32) {
    let mut run_start = 0usize;
    while run_start < chars.len() {
        while run_start < chars.len()
            && (chars[run_start].is_synthetic || !chars[run_start].link_href.is_empty())
        {
            run_start += 1;
        }
        if run_start >= chars.len() {
            break;
        }
        let mut run_end = run_start;
        let mut run_text = String::new();
        while run_end < chars.len()
            && !chars[run_end].is_synthetic
            && chars[run_end].link_href.is_empty()
        {
            run_text.push(chars[run_end].ch);
            run_end += 1;
        }
        let notes = txt_typography::detect_inline_footnotes(&run_text);
        for note in notes {
            let abs_start = run_start + note.start_char;
            let abs_end = (run_start + note.end_char).min(run_end);
            for sc in &mut chars[abs_start..abs_end] {
                sc.is_footnote = true;
                sc.link_href = note.link_href.clone();
                sc.style.is_link = true;
                sc.style.underline = true;
                sc.style.color_argb = accent_argb;
            }
        }
        run_start = run_end;
    }
}

fn block_margin_px(margin_em_x100: u16, font_size_px: f32) -> f32 {
    (margin_em_x100 as f32 / 100.0 * font_size_px).clamp(0.0, font_size_px * 4.0)
}

fn compute_baseline_y(line_top: f32, line_height: f32, max_font_size: f32) -> f32 {
    line_top + (line_height - max_font_size) * 0.5 + max_font_size * 0.80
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
        rs.baseline_shift_px -= base.font_size_px * 0.32;
    } else if style.has_flag(InlineStyle::SUB) {
        scale *= 0.72;
        rs.baseline_shift_px += base.font_size_px * 0.16;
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

        let width = estimate_char_width(ch, rs);
        out.push(StyledChar {
            ch,
            block_index,
            char_offset: *char_offset,
            style: rs.clone(),
            width,
            link_href: link_href.to_string(),
            is_footnote,
            is_synthetic: false,
                inline_payload: None,
        });
        *char_offset += 1;
    }
}

// ---------------------------------------------------------------------------
// Character metrics & CJK kinsoku wrapping
// ---------------------------------------------------------------------------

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

/// Characters forbidden at the beginning of a line (避头点).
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

/// Characters forbidden at the end of a line (避尾点).
fn is_kinsoku_no_end(ch: char) -> bool {
    matches!(
        ch,
        '“' | '‘' | '（' | '[' | '【' | '《' | '〈' | '『' | '「' | '〔' | '｛' | '(' | '{'
    )
}

fn estimate_char_width_fast(ch: char, font_size_px: f32, is_mono: bool, bold: bool) -> f32 {
    super::font_metrics::measure_char_advance(
        ch,
        font_size_px,
        super::font_metrics::FontStyleKey {
            bold,
            italic: false,
            monospace: is_mono,
        },
    )
}

fn estimate_char_width(ch: char, style: &RunStyle) -> f32 {
    estimate_char_width_fast(
        ch,
        style.font_size_px,
        style.font_family == "monospace",
        style.bold,
    )
}

// ---------------------------------------------------------------------------
// Fast allocation-minimal page counter (exact parity with PageBuilder)
// ---------------------------------------------------------------------------

#[derive(Debug, Clone, Copy)]
struct CountStyle {
    font_size_px: f32,
    bold: bool,
    is_mono: bool,
}

#[derive(Debug, Clone, Copy)]
struct CountChar {
    ch: char,
    font_size_px: f32,
    width: f32,
}

fn apply_inline_style_count(base: CountStyle, style: &InlineStyle) -> CountStyle {
    let bold = base.bold || style.has_flag(InlineStyle::BOLD);
    let mut is_mono = base.is_mono;

    let mut scale = if style.scale_x100 != 0 && style.scale_x100 != 100 {
        (style.scale_x100 as f32 / 100.0).clamp(0.5, 2.5)
    } else {
        1.0
    };
    if style.has_flag(InlineStyle::CODE) {
        is_mono = true;
        if style.scale_x100 == 0 || style.scale_x100 == 100 {
            scale *= 0.90;
        }
    }
    if style.has_flag(InlineStyle::SMALL_CAPS) && (style.scale_x100 == 0 || style.scale_x100 == 100) {
        scale *= 0.85;
    }
    if style.has_flag(InlineStyle::SUP) || style.has_flag(InlineStyle::SUB) {
        scale *= 0.72;
    }
    let font_size_px = (base.font_size_px * scale).clamp(8.0, 128.0);

    if !style.has_flag(InlineStyle::CODE) {
        let has_name = style
            .font_family_name
            .chars()
            .any(|c| c.is_alphanumeric() || c == '-' || c == '_');
        if has_name {
            is_mono = false;
        } else if style.font_family_kind != FontFamilyKind::Inherit {
            is_mono = style.font_family_kind == FontFamilyKind::Monospace;
        }
    }

    CountStyle {
        font_size_px,
        bold,
        is_mono,
    }
}

fn push_count_text(out: &mut Vec<CountChar>, text: &str, cs: CountStyle, style: &InlineStyle) {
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

        out.push(CountChar {
            ch,
            font_size_px: cs.font_size_px,
            width: estimate_char_width_fast(ch, cs.font_size_px, cs.is_mono, cs.bold),
        });
    }
}

fn wrap_count_chars(
    chars: &[CountChar],
    area_width: f32,
    first_line_indent: f32,
    default_font_size: f32,
    line_height_mult: f32,
    cur_line: &mut Vec<CountChar>,
    out_heights: &mut Vec<f32>,
) {
    cur_line.clear();
    out_heights.clear();
    let mut cur_width = 0.0f32;
    let mut is_first_line = true;

    let max_width_for = |first: bool| -> f32 {
        let indent = if first { first_line_indent } else { 0.0 };
        (area_width - indent).max(16.0)
    };

    let flush_line = |out: &mut Vec<f32>,
                      line: &mut Vec<CountChar>,
                      width: &mut f32,
                      first: &mut bool| {
        let max_fs = line
            .iter()
            .map(|c| c.font_size_px)
            .fold(default_font_size, f32::max);
        out.push(max_fs * line_height_mult);
        line.clear();
        *width = 0.0;
        *first = false;
    };

    let mut i = 0usize;
    while i < chars.len() {
        if chars[i].ch == '\n' {
            flush_line(out_heights, cur_line, &mut cur_width, &mut is_first_line);
            i += 1;
            continue;
        }

        let tok_start = i;
        if is_cjk_char(chars[i].ch) || chars[i].ch == ' ' || chars[i].ch == '\t' {
            i += 1;
        } else {
            i += 1;
            while i < chars.len()
                && chars[i].ch != '\n'
                && chars[i].ch != ' '
                && chars[i].ch != '\t'
                && !is_cjk_char(chars[i].ch)
            {
                i += 1;
            }
        }
        let token = &chars[tok_start..i];
        let token_width: f32 = token.iter().map(|c| c.width).sum();
        let avail = max_width_for(is_first_line);

        if cur_line.is_empty() && !is_first_line && token.len() == 1 && token[0].ch == ' ' {
            continue;
        }

        if cur_width + token_width <= avail {
            cur_width += token_width;
            cur_line.extend_from_slice(token);
            continue;
        }

        if token.len() == 1 && is_kinsoku_no_start(token[0].ch) && !cur_line.is_empty() {
            if cur_width + token_width <= avail * 1.15 {
                cur_width += token_width;
                cur_line.extend_from_slice(token);
                flush_line(out_heights, cur_line, &mut cur_width, &mut is_first_line);
                continue;
            }
            if cur_line.len() > 1 {
                let pulled = cur_line.pop().unwrap();
                cur_width = (cur_width - pulled.width).max(0.0);
                flush_line(out_heights, cur_line, &mut cur_width, &mut is_first_line);
                cur_width = pulled.width + token_width;
                cur_line.push(pulled);
                cur_line.extend_from_slice(token);
                continue;
            }
        }

        if !cur_line.is_empty() {
            let mut carried: Option<CountChar> = None;
            if cur_line.len() > 1 && is_kinsoku_no_end(cur_line.last().unwrap().ch) {
                let popped = cur_line.pop().unwrap();
                cur_width = (cur_width - popped.width).max(0.0);
                carried = Some(popped);
            }
            while cur_line.last().map(|c| c.ch == ' ').unwrap_or(false) {
                let sp = cur_line.pop().unwrap();
                cur_width = (cur_width - sp.width).max(0.0);
            }
            flush_line(out_heights, cur_line, &mut cur_width, &mut is_first_line);

            if let Some(c) = carried {
                cur_width += c.width;
                cur_line.push(c);
            }
            if token.len() == 1 && token[0].ch == ' ' {
                continue;
            }
        }

        let new_avail = max_width_for(is_first_line);
        if cur_width + token_width <= new_avail {
            cur_width += token_width;
            cur_line.extend_from_slice(token);
        } else {
            for &cc in token {
                let limit = max_width_for(is_first_line);
                if !cur_line.is_empty() && cur_width + cc.width > limit {
                    flush_line(out_heights, cur_line, &mut cur_width, &mut is_first_line);
                }
                cur_width += cc.width;
                cur_line.push(cc);
            }
        }
    }

    if !cur_line.is_empty() {
        flush_line(out_heights, cur_line, &mut cur_width, &mut is_first_line);
    }
}

struct PageCounter {
    cfg: PageViewportConfig,
    page_count: usize,
    cursor_y: f32,
    has_content: bool,
    char_buf: Vec<CountChar>,
    cur_line_buf: Vec<CountChar>,
    line_heights: Vec<f32>,
}

impl PageCounter {
    fn new(cfg: PageViewportConfig) -> Self {
        Self {
            cfg,
            page_count: 0,
            cursor_y: cfg.pad_top_px,
            has_content: false,
            char_buf: Vec::new(),
            cur_line_buf: Vec::new(),
            line_heights: Vec::new(),
        }
    }

    fn content_width(&self) -> f32 {
        (self.cfg.width_px as f32 - self.cfg.pad_left_px - self.cfg.pad_right_px).max(32.0)
    }

    fn content_bottom(&self) -> f32 {
        self.cfg.height_px as f32 - self.cfg.pad_bottom_px
    }

    fn new_page(&mut self) {
        self.page_count += 1;
        self.cursor_y = self.cfg.pad_top_px;
        self.has_content = false;
    }

    fn ensure_space(&mut self, height: f32) {
        if self.has_content && self.cursor_y + height > self.content_bottom() {
            self.new_page();
        }
    }

    fn add_gap(&mut self, gap: f32) {
        if gap > 0.0 && self.has_content {
            self.cursor_y += gap;
        }
    }

    fn body_style(&self) -> CountStyle {
        CountStyle {
            font_size_px: self.cfg.font_size_px,
            bold: false,
            is_mono: false,
        }
    }

    fn count_chapter(&mut self, chapter: &ChapterIr) -> usize {
        self.page_count = 0;
        self.cursor_y = self.cfg.pad_top_px;
        self.has_content = false;
        self.char_buf.clear();
        self.cur_line_buf.clear();
        self.line_heights.clear();

        for block in &chapter.blocks {
            self.count_block(block);
        }

        if self.has_content || self.page_count == 0 {
            self.page_count += 1;
        }
        self.page_count
    }

    fn flatten_inlines(&mut self, inlines: &[Inline], base: CountStyle) {
        self.char_buf.clear();
        let plain = InlineStyle::default();

        for inl in inlines {
            match inl {
                Inline::Text { text, style }
                | Inline::Link { text, style, .. }
                | Inline::InternalLink { text, style, .. } => {
                    let cs = apply_inline_style_count(base, style);
                    push_count_text(&mut self.char_buf, text, cs, style);
                }
                Inline::Ruby {
                    base: ruby_base,
                    annotation,
                } => {
                    push_count_text(&mut self.char_buf, ruby_base, base, &plain);
                    if !annotation.is_empty() {
                        let ann_style = CountStyle {
                            font_size_px: (base.font_size_px * 0.65).max(8.0),
                            bold: base.bold,
                            is_mono: base.is_mono,
                        };
                        self.char_buf.push(CountChar {
                            ch: '(',
                            font_size_px: ann_style.font_size_px,
                            width: estimate_char_width_fast(
                                '(',
                                ann_style.font_size_px,
                                ann_style.is_mono,
                                ann_style.bold,
                            ),
                        });
                        for ch in annotation.chars() {
                            self.char_buf.push(CountChar {
                                ch,
                                font_size_px: ann_style.font_size_px,
                                width: estimate_char_width_fast(
                                    ch,
                                    ann_style.font_size_px,
                                    ann_style.is_mono,
                                    ann_style.bold,
                                ),
                            });
                        }
                        self.char_buf.push(CountChar {
                            ch: ')',
                            font_size_px: ann_style.font_size_px,
                            width: estimate_char_width_fast(
                                ')',
                                ann_style.font_size_px,
                                ann_style.is_mono,
                                ann_style.bold,
                            ),
                        });
                    }
                }
                Inline::InlineImage {
                    resource_path: _,
                    alt,
                } => {
                    let label = if alt.trim().is_empty() {
                        "[img]"
                    } else {
                        alt.trim()
                    };
                    push_count_text(&mut self.char_buf, label, base, &plain);
                }
                Inline::LineBreak => {
                    self.char_buf.push(CountChar {
                        ch: '\n',
                        font_size_px: base.font_size_px,
                        width: 0.0,
                    });
                }
                Inline::Math { source, format: _ } => {
                    push_count_text(&mut self.char_buf, source, base, &plain);
                }
            }
        }
    }

    fn emit_flow_lines(
        &mut self,
        area_width: f32,
        first_line_indent: f32,
        line_height_mult: f32,
    ) {
        if self.char_buf.is_empty() {
            return;
        }
        wrap_count_chars(
            &self.char_buf,
            area_width,
            first_line_indent,
            self.cfg.font_size_px,
            line_height_mult,
            &mut self.cur_line_buf,
            &mut self.line_heights,
        );
        for i in 0..self.line_heights.len() {
            let lh = self.line_heights[i];
            self.ensure_space(lh);
            self.cursor_y += lh;
            self.has_content = true;
        }
    }

    fn count_block(&mut self, block: &Block) {
        match block {
            Block::Heading {
                level,
                id: _,
                style,
                inlines,
            } => {
                if self.cfg.chapter_page_break && self.has_content {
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
                let base_style = CountStyle {
                    font_size_px: base_fs,
                    bold: true,
                    is_mono: false,
                };
                self.flatten_inlines(inlines, base_style);
                let line_mult = (self.cfg.line_height_mult * 0.92).max(1.15);
                self.emit_flow_lines(self.content_width(), 0.0, line_mult);
                let bottom_gap = block_margin_px(style.margin_bottom_em_x100, base_fs)
                    .max(self.cfg.paragraph_gap_px * 0.75);
                self.add_gap(bottom_gap);
            }
            Block::Paragraph {
                id: _,
                style,
                inlines,
            } => {
                let top_gap = block_margin_px(style.margin_top_em_x100, self.cfg.font_size_px);
                self.add_gap(top_gap);
                let base_style = self.body_style();
                self.flatten_inlines(inlines, base_style);
                let first_indent = if self.cfg.first_line_indent_cjk
                    && self
                        .char_buf
                        .iter()
                        .find(|c| !c.ch.is_whitespace())
                        .map(|c| is_cjk_char(c.ch))
                        .unwrap_or(false)
                {
                    self.cfg.font_size_px * 2.0
                } else {
                    (style.indent_em_x100 as f32 / 100.0 * self.cfg.font_size_px)
                        .clamp(0.0, self.content_width() * 0.35)
                };
                self.emit_flow_lines(self.content_width(), first_indent, self.cfg.line_height_mult);
                let bottom_gap = block_margin_px(style.margin_bottom_em_x100, self.cfg.font_size_px)
                    .max(self.cfg.paragraph_gap_px);
                self.add_gap(bottom_gap);
            }
            Block::BlockQuote {
                id: _,
                style: _,
                inlines,
            } => {
                let indent = (self.cfg.font_size_px * 0.95).min(self.content_width() * 0.25);
                let inner_w = (self.content_width() - indent).max(32.0);
                let base_style = self.body_style();
                self.flatten_inlines(inlines, base_style);
                self.emit_flow_lines(inner_w, 0.0, self.cfg.line_height_mult);
                self.add_gap(self.cfg.paragraph_gap_px);
            }
            Block::ListItem {
                id: _,
                marker: _,
                depth,
                style: _,
                inlines,
            } => {
                let depth_f = (*depth).min(6) as f32;
                let marker_w = (self.cfg.font_size_px * 1.15).min(self.content_width() * 0.3);
                let total_indent = ((depth_f + 1.0) * marker_w).min(self.content_width() * 0.45);
                let inner_w = (self.content_width() - total_indent).max(32.0);
                let base_style = self.body_style();
                self.flatten_inlines(inlines, base_style);
                self.emit_flow_lines(inner_w, 0.0, self.cfg.line_height_mult);
                self.add_gap(self.cfg.paragraph_gap_px * 0.45);
            }
            Block::CodeBlock {
                id: _,
                language,
                code,
            } => {
                let code_fs = (self.cfg.font_size_px * 0.85).max(8.0);
                let pad = (code_fs * 0.55).max(6.0);
                let inner_w = (self.content_width() - pad * 2.0).max(24.0);
                let line_mult = (self.cfg.line_height_mult * 0.90).max(1.2);
                self.char_buf.clear();
                for ch in code.chars() {
                    self.char_buf.push(CountChar {
                        ch,
                        font_size_px: code_fs,
                        width: estimate_char_width_fast(ch, code_fs, true, false),
                    });
                }
                wrap_count_chars(
                    &self.char_buf,
                    inner_w,
                    0.0,
                    code_fs,
                    line_mult,
                    &mut self.cur_line_buf,
                    &mut self.line_heights,
                );
                if self.line_heights.is_empty() {
                    self.line_heights.push(code_fs * line_mult);
                }

                let lang_header_h = if language.trim().is_empty() {
                    0.0
                } else {
                    code_fs * 1.15
                };

                let mut idx = 0usize;
                let mut first_slice = true;
                let total_lines = self.line_heights.len();
                while idx < total_lines {
                    let top_pad = if first_slice {
                        pad + lang_header_h
                    } else {
                        pad * 0.7
                    };
                    let first_h = top_pad + self.line_heights[idx];
                    self.ensure_space(first_h + pad * 0.6);

                    let start_y = self.cursor_y;
                    let mut slice_end = idx;
                    let mut cur_h = top_pad;
                    while slice_end < total_lines {
                        let lh = self.line_heights[slice_end];
                        if slice_end > idx && cur_h + lh + pad > self.content_bottom() - start_y {
                            break;
                        }
                        cur_h += lh;
                        slice_end += 1;
                    }
                    let box_h = cur_h + pad;
                    self.cursor_y = start_y + box_h;
                    self.has_content = true;

                    idx = slice_end;
                    first_slice = false;
                    if idx < total_lines {
                        self.new_page();
                    }
                }
                self.add_gap(self.cfg.paragraph_gap_px);
            }
            Block::ThematicBreak => {
                let h = (self.cfg.font_size_px * 1.1).max(16.0);
                self.ensure_space(h);
                self.cursor_y += h;
                self.has_content = true;
                self.add_gap(self.cfg.paragraph_gap_px * 0.5);
            }
            Block::PageBreak => {
                if self.has_content {
                    self.new_page();
                }
            }
            Block::Image {
                id: _,
                resource_path,
                alt,
                caption,
                width_px,
                height_px,
            } => {
                let label = image_placeholder_label(resource_path, alt, caption);
                let content_w = self.content_width();
                let content_h = (self.content_bottom() - self.cfg.pad_top_px).max(32.0);
                let (_box_w, box_h) = image_box_size(
                    &self.cfg,
                    content_w,
                    content_h,
                    *width_px,
                    *height_px,
                    resource_path.is_empty(),
                    &label,
                );
                let remaining_h = self.content_bottom() - self.cursor_y;
                let at_page_top = !self.has_content && self.cursor_y <= self.cfg.pad_top_px + 0.5;
                if !at_page_top && box_h > remaining_h {
                    self.new_page();
                }
                let start_y = self.cursor_y.max(self.cfg.pad_top_px);
                let avail_h = (self.content_bottom() - start_y).max(1.0).min(content_h);
                let final_h = box_h.min(avail_h);
                self.cursor_y = start_y + final_h;
                self.has_content = true;
                self.add_gap(self.cfg.paragraph_gap_px);
            }
            Block::Svg {
                id: _,
                svg_xml,
                width_px,
                height_px,
                alt,
            } => {
                let label = svg_placeholder_label(alt);
                let max_page_h = (self.content_bottom() - self.cfg.pad_top_px).max(32.0);
                let (_sanitized, box_h) = svg_box_plan(
                    &self.cfg,
                    self.content_width(),
                    max_page_h,
                    svg_xml,
                    *width_px,
                    *height_px,
                    &label,
                );
                self.ensure_space(box_h);
                self.cursor_y += box_h;
                self.has_content = true;
                self.add_gap(self.cfg.paragraph_gap_px);
            }
            Block::Math {
                id: _,
                source,
                format,
                display,
            } => {
                let label = math_placeholder_label(source, *format);
                let max_page_h = (self.content_bottom() - self.cfg.pad_top_px).max(32.0);
                let (box_h, _math_fs) = math_box_plan(
                    &self.cfg,
                    self.content_width(),
                    max_page_h,
                    source,
                    *format,
                    *display,
                    &label,
                );
                self.ensure_space(box_h);
                self.cursor_y += box_h;
                self.has_content = true;
                self.add_gap(self.cfg.paragraph_gap_px);
            }
            Block::Table { id: _, rows } => {
                let grid = resolve_table_grid(rows);
                if grid.num_rows == 0 || grid.num_cols == 0 {
                    return;
                }
                let cell_fs = (self.cfg.font_size_px * 0.88).max(8.0);
                let pad_x = (cell_fs * 0.45).max(4.0);
                let pad_y = (cell_fs * 0.35).max(4.0);
                let line_mult = (self.cfg.line_height_mult * 0.90).max(1.15);
                let col_x = compute_table_col_x(&grid, rows, self.content_width(), cell_fs, pad_x);
                let row_h = compute_table_row_heights(
                    &grid,
                    rows,
                    &col_x,
                    cell_fs,
                    pad_x,
                    pad_y,
                    line_mult,
                );
                let bands = compute_table_bands(&grid);
                let max_page_h = (self.content_bottom() - self.cfg.pad_top_px).max(32.0);

                for (b_start, b_end) in bands {
                    let band_h: f32 = row_h[b_start..b_end].iter().sum();
                    if band_h <= max_page_h {
                        self.ensure_space(band_h);
                        self.cursor_y += band_h;
                        self.has_content = true;
                    } else {
                        let mut cur_r = b_start;
                        while cur_r < b_end {
                            self.ensure_space(row_h[cur_r]);
                            let slice_top = self.cursor_y;
                            let avail = (self.content_bottom() - slice_top).max(0.0);
                            let mut slice_end = cur_r;
                            let mut slice_h = 0.0f32;
                            while slice_end < b_end {
                                let rh = row_h[slice_end];
                                if slice_end > cur_r && slice_h + rh > avail {
                                    break;
                                }
                                slice_h += rh;
                                slice_end += 1;
                            }
                            self.cursor_y = slice_top + slice_h;
                            self.has_content = true;
                            cur_r = slice_end;
                            if cur_r < b_end {
                                self.new_page();
                            }
                        }
                    }
                }
                self.add_gap(self.cfg.paragraph_gap_px);
            }
            Block::Footnote {
                id: _,
                label: _,
                inlines,
            } => {
                let fn_fs = (self.cfg.font_size_px * 0.85).max(8.0);
                let base_style = CountStyle {
                    font_size_px: fn_fs,
                    bold: false,
                    is_mono: false,
                };
                self.flatten_inlines(inlines, base_style);
                let marker_w = (fn_fs * 2.0).min(self.content_width() * 0.25);
                self.emit_flow_lines(
                    (self.content_width() - marker_w).max(32.0),
                    0.0,
                    self.cfg.line_height_mult,
                );
                self.add_gap(self.cfg.paragraph_gap_px * 0.5);
            }
        }
    }
}

fn wrap_styled_chars(
    chars: &[StyledChar],
    area_width: f32,
    first_line_indent: f32,
    default_font_size: f32,
    line_height_mult: f32,
    align: TextAlign,
) -> Vec<WrappedLine> {
    let mut result = Vec::new();
    let mut cur_line: Vec<StyledChar> = Vec::new();
    let mut cur_width = 0.0f32;
    let mut is_first_line = true;

    let max_width_for = |first: bool| -> f32 {
        let indent = if first { first_line_indent } else { 0.0 };
        (area_width - indent).max(16.0)
    };

    let flush_line = |out: &mut Vec<WrappedLine>,
                      line: &mut Vec<StyledChar>,
                      width: &mut f32,
                      first: &mut bool| {
        let max_fs = line
            .iter()
            .map(|c| c.style.font_size_px)
            .fold(default_font_size, f32::max);
        let indent = if *first { first_line_indent } else { 0.0 };
        out.push(WrappedLine {
            chars: std::mem::take(line),
            width: *width,
            max_font_size: max_fs,
            line_height: max_fs * line_height_mult,
            left_offset: indent,
            align,
        });
        *width = 0.0;
        *first = false;
    };

    // Split into paragraphs on explicit '\n' while preserving token-level Latin wrapping.
    let mut i = 0usize;
    while i < chars.len() {
        if chars[i].ch == '\n' {
            flush_line(&mut result, &mut cur_line, &mut cur_width, &mut is_first_line);
            i += 1;
            continue;
        }

        // Gather an atomic token: single CJK char, single whitespace char, or contiguous non-CJK word.
        let tok_start = i;
        if is_cjk_char(chars[i].ch) || chars[i].ch == ' ' || chars[i].ch == '\t' {
            i += 1;
        } else {
            i += 1;
            while i < chars.len()
                && chars[i].ch != '\n'
                && chars[i].ch != ' '
                && chars[i].ch != '\t'
                && !is_cjk_char(chars[i].ch)
            {
                i += 1;
            }
        }
        let token = &chars[tok_start..i];
        let token_width: f32 = token.iter().map(|c| c.width).sum();
        let avail = max_width_for(is_first_line);

        // Skip leading ASCII space on wrapped continuation lines (not after explicit newline).
        if cur_line.is_empty() && !is_first_line && token.len() == 1 && token[0].ch == ' ' {
            continue;
        }

        if cur_width + token_width <= avail {
            cur_width += token_width;
            cur_line.extend_from_slice(token);
            continue;
        }

        // Handle kinsoku no-start punctuation: allow slight hang up to 1.15x, else pull previous char down.
        if token.len() == 1 && is_kinsoku_no_start(token[0].ch) && !cur_line.is_empty() {
            if cur_width + token_width <= avail * 1.15 {
                cur_width += token_width;
                cur_line.extend_from_slice(token);
                flush_line(&mut result, &mut cur_line, &mut cur_width, &mut is_first_line);
                continue;
            }
            if cur_line.len() > 1 {
                let pulled = cur_line.pop().unwrap();
                cur_width = (cur_width - pulled.width).max(0.0);
                flush_line(&mut result, &mut cur_line, &mut cur_width, &mut is_first_line);
                cur_width = pulled.width + token_width;
                cur_line.push(pulled);
                cur_line.extend_from_slice(token);
                continue;
            }
        }

        // Normal wrap: if line is non-empty, avoid trailing no-end opening punctuation.
        if !cur_line.is_empty() {
            let mut carried: Option<StyledChar> = None;
            if cur_line.len() > 1 && is_kinsoku_no_end(cur_line.last().unwrap().ch) {
                let popped = cur_line.pop().unwrap();
                cur_width = (cur_width - popped.width).max(0.0);
                carried = Some(popped);
            }
            // Trim trailing ASCII spaces from wrapped line end.
            while cur_line.last().map(|c| c.ch == ' ').unwrap_or(false) {
                let sp = cur_line.pop().unwrap();
                cur_width = (cur_width - sp.width).max(0.0);
            }
            flush_line(&mut result, &mut cur_line, &mut cur_width, &mut is_first_line);

            if let Some(c) = carried {
                cur_width += c.width;
                cur_line.push(c);
            }
            if token.len() == 1 && token[0].ch == ' ' {
                continue;
            }
        }

        // Now cur_line is empty (or has 1 carried opening punct).
        let new_avail = max_width_for(is_first_line);
        if cur_width + token_width <= new_avail {
            cur_width += token_width;
            cur_line.extend_from_slice(token);
        } else {
            // Oversized token: break safely at character granularity (always >= 1 char per line).
            for sc in token {
                let limit = max_width_for(is_first_line);
                if !cur_line.is_empty() && cur_width + sc.width > limit {
                    flush_line(&mut result, &mut cur_line, &mut cur_width, &mut is_first_line);
                }
                cur_width += sc.width;
                cur_line.push(sc.clone());
            }
        }
    }

    if !cur_line.is_empty() {
        flush_line(&mut result, &mut cur_line, &mut cur_width, &mut is_first_line);
    }
    result
}

// ---------------------------------------------------------------------------
// Shared media & table geometry helpers (exact parity: PageBuilder & PageCounter)
// ---------------------------------------------------------------------------

fn image_placeholder_label(resource_path: &str, alt: &str, caption: &str) -> String {
    if !caption.trim().is_empty() {
        format!("[Image] {}", caption.trim())
    } else if !alt.trim().is_empty() {
        format!("[Image] {}", alt.trim())
    } else if !resource_path.trim().is_empty() {
        format!("[Image] {}", resource_path.trim())
    } else {
        "[Image]".to_string()
    }
}

fn svg_placeholder_label(alt: &str) -> String {
    if !alt.trim().is_empty() {
        format!("[SVG] {}", alt.trim())
    } else {
        "[SVG Graphic]".to_string()
    }
}

fn math_placeholder_label(source: &str, format: MathFormat) -> String {
    let tag = match format {
        MathFormat::MathMl => "[MathML]",
        MathFormat::Latex => "[Math]",
    };
    let trimmed = source.trim();
    if trimmed.is_empty() {
        tag.to_string()
    } else {
        format!("{tag} {trimmed}")
    }
}

fn placeholder_box_natural_height(cfg: &PageViewportConfig, content_w: f32, label: &str) -> f32 {
    let fs = (cfg.font_size_px * 0.88).max(8.0);
    let pad_x = (fs * 0.65).max(6.0);
    let pad_y = (fs * 0.55).max(6.0);
    let inner_w = (content_w - pad_x * 2.0).max(24.0);
    let line_mult = (cfg.line_height_mult * 0.90).max(1.2);
    let chars: Vec<CountChar> = label
        .chars()
        .map(|ch| CountChar {
            ch,
            font_size_px: fs,
            width: estimate_char_width_fast(ch, fs, false, false),
        })
        .collect();
    let mut cur_line = Vec::new();
    let mut line_heights = Vec::new();
    wrap_count_chars(&chars, inner_w, 0.0, fs, line_mult, &mut cur_line, &mut line_heights);
    let text_h: f32 = if line_heights.is_empty() {
        fs * line_mult
    } else {
        line_heights.iter().sum()
    };
    text_h + pad_y * 2.0
}

fn image_box_size(
    cfg: &PageViewportConfig,
    content_w: f32,
    content_h: f32,
    width_px: u32,
    height_px: u32,
    is_placeholder_only: bool,
    label: &str,
) -> (f32, f32) {
    let safe_w = content_w.max(1.0);
    let safe_h = content_h.max(32.0);
    if !is_placeholder_only && width_px > 0 && height_px > 0 {
        let nat_w = width_px as f32;
        let nat_h = height_px as f32;
        let scaled_h = safe_w * (nat_h / nat_w);
        if scaled_h > safe_h {
            // Height-constrained: clamp height to content_h and scale width proportionally.
            let clamped_h = safe_h;
            let clamped_w = (clamped_h * (nat_w / nat_h)).min(safe_w).max(1.0);
            return (clamped_w, clamped_h);
        }
        return (safe_w, scaled_h.max(1.0).min(safe_h));
    }
    let label_h = placeholder_box_natural_height(cfg, safe_w, label);
    let max_media_h = (safe_h * 0.72).max(cfg.font_size_px * 4.0).min(safe_h);
    let min_h = (safe_w * 0.65)
        .max(safe_h * 0.42)
        .min(max_media_h)
        .max(cfg.font_size_px * 4.0)
        .min(safe_h);
    (safe_w, label_h.max(min_h).min(safe_h))
}

fn svg_box_plan(
    cfg: &PageViewportConfig,
    content_w: f32,
    max_page_h: f32,
    svg_xml: &str,
    width_px: u32,
    height_px: u32,
    label: &str,
) -> (Option<(String, f32, f32)>, f32) {
    if let Some((clean, nat_w, nat_h)) = media_embed::sanitize_embedded_svg(svg_xml) {
        let ratio = (nat_h / nat_w).clamp(0.15, 2.0);
        let max_media_h = (max_page_h * 0.72).max(cfg.font_size_px * 3.0);
        let target_w = content_w.min((nat_w * 4.0).max(content_w * 0.75));
        let fit_h = (target_w * ratio)
            .min(max_media_h)
            .max(cfg.font_size_px * 2.2)
            .min(max_page_h);
        (Some((clean, nat_w, nat_h)), fit_h)
    } else {
        let label_h = placeholder_box_natural_height(cfg, content_w, label);
        let min_h = if width_px > 0 && height_px > 0 {
            let ratio = (height_px as f32 / width_px as f32).clamp(0.2, 1.2);
            (content_w * ratio).min(cfg.font_size_px * 4.0)
        } else {
            cfg.font_size_px * 2.2
        };
        (None, label_h.max(min_h).min(max_page_h))
    }
}

fn math_has_tall_construct(source: &str) -> bool {
    const TALL_TOKENS: &[&str] = &[
        "\\frac",
        "\\dfrac",
        "\\tfrac",
        "\\cfrac",
        "\\sum",
        "\\prod",
        "\\int",
        "\\lim",
        "\\begin",
        "\\sqrt",
        "<mfrac",
        "<mtable",
        "<munderover",
        "<mover",
        "<munder",
        "<msqrt",
    ];
    TALL_TOKENS.iter().any(|t| source.contains(t))
}

fn math_box_plan(
    cfg: &PageViewportConfig,
    content_w: f32,
    max_page_h: f32,
    source: &str,
    _format: MathFormat,
    display: bool,
    label: &str,
) -> (f32, f32) {
    let math_fs = (cfg.font_size_px * if display { 1.15 } else { 1.0 }).clamp(12.0, 96.0);
    let label_h = placeholder_box_natural_height(cfg, content_w, label);
    let trimmed = source.trim();
    if trimmed.is_empty() {
        return (label_h.max(cfg.font_size_px * 2.0).min(max_page_h), math_fs);
    }
    let tall = math_has_tall_construct(trimmed);
    let est_h = match (display, tall) {
        (true, true) => math_fs * 3.6,
        (true, false) => math_fs * 2.5,
        (false, true) => math_fs * 2.6,
        (false, false) => math_fs * 1.9,
    };
    (est_h.max(label_h).min(max_page_h), math_fs)
}

#[derive(Debug, Clone, Copy)]
struct PlacedTableCell {
    row: usize,
    col: usize,
    col_span: usize,
    row_span: usize,
    is_header: bool,
    align: TextAlign,
    cell_idx: usize,
}

struct TableGrid {
    num_rows: usize,
    num_cols: usize,
    cells: Vec<PlacedTableCell>,
}

fn resolve_table_grid(rows: &[TableRow]) -> TableGrid {
    const MAX_SPAN: usize = 64;
    let num_rows = rows.len();
    if num_rows == 0 {
        return TableGrid {
            num_rows: 0,
            num_cols: 0,
            cells: Vec::new(),
        };
    }

    let mut occupied: Vec<Vec<bool>> = (0..num_rows).map(|_| Vec::new()).collect();
    let mut cells = Vec::new();
    let mut num_cols = 0usize;

    for (r, row) in rows.iter().enumerate() {
        let mut c = 0usize;
        for (cell_idx, cell) in row.cells.iter().enumerate() {
            while c < occupied[r].len() && occupied[r][c] {
                c += 1;
            }
            let col_span = (cell.col_span.max(1) as usize).min(MAX_SPAN);
            let row_span = (cell.row_span.max(1) as usize).min(num_rows - r).min(MAX_SPAN);

            // Prevent overflowing into an already-occupied cell on the same row.
            let mut effective_col_span = 0usize;
            for offset in 0..col_span {
                let cc = c + offset;
                if cc < occupied[r].len() && occupied[r][cc] {
                    break;
                }
                effective_col_span += 1;
            }
            let effective_col_span = effective_col_span.max(1);

            for occ_row in occupied.iter_mut().skip(r).take(row_span) {
                let needed = c + effective_col_span;
                if occ_row.len() < needed {
                    occ_row.resize(needed, false);
                }
                for slot in occ_row.iter_mut().skip(c).take(effective_col_span) {
                    *slot = true;
                }
            }

            cells.push(PlacedTableCell {
                row: r,
                col: c,
                col_span: effective_col_span,
                row_span,
                is_header: row.is_header,
                align: cell.align,
                cell_idx,
            });
            c += effective_col_span;
            num_cols = num_cols.max(c);
        }
    }

    TableGrid {
        num_rows,
        num_cols,
        cells,
    }
}

fn compute_table_col_x(
    grid: &TableGrid,
    rows: &[TableRow],
    table_w: f32,
    cell_fs: f32,
    pad_x: f32,
) -> Vec<f32> {
    let n = grid.num_cols;
    let mut col_x = vec![0.0f32; n + 1];
    if n == 0 {
        return col_x;
    }

    let min_col_w = (cell_fs * 2.2).max(pad_x * 2.0 + cell_fs);
    let mut preferred = vec![min_col_w; n];

    // Pass 1: single-column cells determine natural preferred column widths.
    for pc in &grid.cells {
        if pc.col_span != 1 {
            continue;
        }
        let text = rows[pc.row].cells[pc.cell_idx].plain_text();
        let text_w: f32 = text
            .chars()
            .map(|ch| estimate_char_width_fast(ch, cell_fs, false, pc.is_header))
            .sum();
        let nat = (text_w + pad_x * 2.0).clamp(min_col_w, table_w * 2.0);
        preferred[pc.col] = preferred[pc.col].max(nat);
    }

    // Pass 2: distribute extra demand from multi-column spanned cells evenly.
    for pc in &grid.cells {
        if pc.col_span <= 1 {
            continue;
        }
        let text = rows[pc.row].cells[pc.cell_idx].plain_text();
        let text_w: f32 = text
            .chars()
            .map(|ch| estimate_char_width_fast(ch, cell_fs, false, pc.is_header))
            .sum();
        let nat = (text_w + pad_x * 2.0).clamp(min_col_w, table_w * 2.0);
        let span_sum: f32 = preferred[pc.col..pc.col + pc.col_span].iter().sum();
        if nat > span_sum {
            let extra = (nat - span_sum) / pc.col_span as f32;
            for w in &mut preferred[pc.col..pc.col + pc.col_span] {
                *w += extra;
            }
        }
    }

    let total_min = min_col_w * n as f32;
    let pref_sum: f32 = preferred.iter().sum();
    let widths: Vec<f32> = if total_min >= table_w || pref_sum <= 0.0 {
        vec![table_w / n as f32; n]
    } else if pref_sum <= table_w {
        let extra = table_w - pref_sum;
        preferred
            .iter()
            .map(|&p| p + extra * (p / pref_sum))
            .collect()
    } else {
        let excess_sum: f32 = preferred.iter().map(|&p| (p - min_col_w).max(0.0)).sum();
        let avail_excess = (table_w - total_min).max(0.0);
        if excess_sum > 0.0 {
            preferred
                .iter()
                .map(|&p| min_col_w + avail_excess * ((p - min_col_w).max(0.0) / excess_sum))
                .collect()
        } else {
            vec![table_w / n as f32; n]
        }
    };

    for (i, w) in widths.into_iter().enumerate() {
        col_x[i + 1] = col_x[i] + w;
    }
    // Snap exact right edge to avoid float drift.
    col_x[n] = table_w;
    col_x
}

fn compute_table_row_heights(
    grid: &TableGrid,
    rows: &[TableRow],
    col_x: &[f32],
    cell_fs: f32,
    pad_x: f32,
    pad_y: f32,
    line_mult: f32,
) -> Vec<f32> {
    let min_row_h = cell_fs * line_mult + pad_y * 2.0;
    let mut row_h = vec![min_row_h; grid.num_rows];
    let mut char_buf = Vec::new();
    let mut cur_line = Vec::new();
    let mut line_heights = Vec::new();

    let mut cell_needed = Vec::with_capacity(grid.cells.len());
    for pc in &grid.cells {
        let text = rows[pc.row].cells[pc.cell_idx].plain_text();
        let cell_w = (col_x[pc.col + pc.col_span] - col_x[pc.col]).max(1.0);
        let inner_w = (cell_w - pad_x * 2.0).max(16.0);
        char_buf.clear();
        for ch in text.chars() {
            char_buf.push(CountChar {
                ch,
                font_size_px: cell_fs,
                width: estimate_char_width_fast(ch, cell_fs, false, pc.is_header),
            });
        }
        wrap_count_chars(
            &char_buf,
            inner_w,
            0.0,
            cell_fs,
            line_mult,
            &mut cur_line,
            &mut line_heights,
        );
        let text_h: f32 = if line_heights.is_empty() {
            cell_fs * line_mult
        } else {
            line_heights.iter().sum()
        };
        cell_needed.push(text_h + pad_y * 2.0);
    }

    // Pass 1: single-row cells.
    for (pc, &needed) in grid.cells.iter().zip(&cell_needed) {
        if pc.row_span == 1 {
            row_h[pc.row] = row_h[pc.row].max(needed);
        }
    }

    // Pass 2: multi-row spanned cells distribute any height deficit across spanned rows.
    for (pc, &needed) in grid.cells.iter().zip(&cell_needed) {
        if pc.row_span > 1 {
            let span_h: f32 = row_h[pc.row..pc.row + pc.row_span].iter().sum();
            if needed > span_h {
                let extra = (needed - span_h) / pc.row_span as f32;
                for h in &mut row_h[pc.row..pc.row + pc.row_span] {
                    *h += extra;
                }
            }
        }
    }

    row_h
}

/// Groups table rows into minimal contiguous `(start, end_exclusive)` bands that never bisect
/// a `row_span > 1` cell when a band fits within a single page.
fn compute_table_bands(grid: &TableGrid) -> Vec<(usize, usize)> {
    let mut bands = Vec::new();
    let mut start = 0usize;
    while start < grid.num_rows {
        let mut end = start + 1;
        loop {
            let mut next_end = end;
            for pc in &grid.cells {
                if pc.row >= start && pc.row < end {
                    next_end = next_end.max(pc.row + pc.row_span);
                }
            }
            if next_end == end {
                break;
            }
            end = next_end.min(grid.num_rows);
        }
        bands.push((start, end));
        start = end;
    }
    bands
}

// ---------------------------------------------------------------------------
// SVG serialization & direct rasterization
// ---------------------------------------------------------------------------

enum ResolvedMedia {
    EmbeddedSvg(String),
    RasterComposite {
        pixmap: Pixmap,
        draw_x: f32,
        draw_y: f32,
        scale: f32,
    },
    Fallback,
}

fn fit_aspect_rect(
    box_x: f32,
    box_y: f32,
    box_w: f32,
    box_h: f32,
    nat_w: f32,
    nat_h: f32,
    max_upscale: f32,
) -> (f32, f32, f32) {
    if nat_w <= 0.0 || nat_h <= 0.0 || box_w <= 0.0 || box_h <= 0.0 {
        return (box_x, box_y, 1.0);
    }
    let scale = (box_w / nat_w)
        .min(box_h / nat_h)
        .min(max_upscale)
        .max(0.01);
    let draw_w = nat_w * scale;
    let draw_h = nat_h * scale;
    let draw_x = box_x + (box_w - draw_w) * 0.5;
    let draw_y = box_y + (box_h - draw_h) * 0.5;
    (draw_x, draw_y, scale)
}

fn lookup_image_blob<'a>(
    images: &'a HashMap<String, PageImageBlob>,
    resource_path: &str,
) -> Option<&'a PageImageBlob> {
    if let Some(blob) = images.get(resource_path) {
        return Some(blob);
    }
    let trimmed = resource_path.trim();
    if let Some(blob) = images.get(trimmed) {
        return Some(blob);
    }
    let stripped = trimmed.trim_start_matches("./").trim_start_matches('/');
    images.get(stripped)
}

#[derive(Clone)]
struct CachedInlineRaster {
    width: u32,
    height: u32,
    rgba: Vec<u8>,
}

const MAX_INLINE_RASTER_CACHE_ENTRIES: usize = 64;

fn inline_raster_cache() -> &'static Mutex<HashMap<u64, CachedInlineRaster>> {
    static CACHE: OnceLock<Mutex<HashMap<u64, CachedInlineRaster>>> = OnceLock::new();
    CACHE.get_or_init(|| Mutex::new(HashMap::new()))
}

fn rasterize_svg_cached(
    sanitized_svg: &str,
    nat_w: f32,
    nat_h: f32,
    has_current_color: bool,
    target_w: f32,
    target_h: f32,
    ink_argb: u32,
) -> Option<(u32, u32, Vec<u8>)> {
    let aspect = (nat_w / nat_h.max(1.0)).clamp(0.05, 20.0);
    let max_w = target_w.ceil().clamp(16.0, 1536.0);
    let max_h = target_h.ceil().clamp(16.0, 1536.0);
    let (pw, ph) = if max_w / max_h > aspect {
        let h = max_h;
        ((h * aspect).round().clamp(16.0, 1536.0) as u32, h as u32)
    } else {
        let w = max_w;
        (w as u32, (w / aspect).round().clamp(16.0, 1536.0) as u32)
    };
    let mut hasher = DefaultHasher::new();
    0u8.hash(&mut hasher);
    sanitized_svg.hash(&mut hasher);
    pw.hash(&mut hasher);
    ph.hash(&mut hasher);
    if has_current_color {
        ink_argb.hash(&mut hasher);
    }
    let key = hasher.finish();
    if let Ok(guard) = inline_raster_cache().lock() {
        if let Some(hit) = guard.get(&key) {
            return Some((hit.width, hit.height, hit.rgba.clone()));
        }
    }
    let colored = if has_current_color {
        media_embed::apply_svg_ink_color(sanitized_svg, ink_argb)
    } else {
        std::borrow::Cow::Borrowed(sanitized_svg)
    };
    let wrapped = format!(
        r#"<svg xmlns="http://www.w3.org/2000/svg" width="{pw}" height="{ph}" viewBox="0 0 {nat_w:.2} {nat_h:.2}" preserveAspectRatio="xMidYMid meet">{colored}</svg>"#
    );
    let opts = usvg::Options::default();
    let tree = usvg::Tree::from_str(&wrapped, &opts).ok()?;
    let mut pixmap = Pixmap::new(pw, ph)?;
    resvg::render(&tree, Transform::identity(), &mut pixmap.as_mut());
    let rgba = pixmap.data().to_vec();
    if let Ok(mut guard) = inline_raster_cache().lock() {
        if guard.len() >= MAX_INLINE_RASTER_CACHE_ENTRIES {
            guard.clear();
        }
        guard.insert(
            key,
            CachedInlineRaster {
                width: pw,
                height: ph,
                rgba: rgba.clone(),
            },
        );
    }
    Some((pw, ph, rgba))
}

fn rasterize_math_cached(
    source: &str,
    format: MathFormat,
    display: bool,
    font_size_px: f32,
    max_w: u32,
    ink_argb: u32,
) -> Option<(u32, u32, Vec<u8>)> {
    let mut hasher = DefaultHasher::new();
    1u8.hash(&mut hasher);
    source.hash(&mut hasher);
    (format as u8).hash(&mut hasher);
    display.hash(&mut hasher);
    (font_size_px.round() as u32).hash(&mut hasher);
    max_w.hash(&mut hasher);
    ink_argb.hash(&mut hasher);
    let key = hasher.finish();
    if let Ok(guard) = inline_raster_cache().lock() {
        if let Some(hit) = guard.get(&key) {
            return Some((hit.width, hit.height, hit.rgba.clone()));
        }
    }
    let pixmap =
        media_embed::render_math_to_pixmap(source, format, display, font_size_px, max_w, ink_argb)?;
    let pw = pixmap.width();
    let ph = pixmap.height();
    let rgba = pixmap.data().to_vec();
    if let Ok(mut guard) = inline_raster_cache().lock() {
        if guard.len() >= MAX_INLINE_RASTER_CACHE_ENTRIES {
            guard.clear();
        }
        guard.insert(
            key,
            CachedInlineRaster {
                width: pw,
                height: ph,
                rgba: rgba.clone(),
            },
        );
    }
    Some((pw, ph, rgba))
}

fn validate_svg_for_usvg(svg_xml: &str) -> bool {
    let mut opts = usvg::Options::default();
    opts.fontdb = font_database();
    usvg::Tree::from_str(svg_xml, &opts).is_ok()
}

fn resolve_page_media(
    cfg: &PageViewportConfig,
    page: &LaidOutPage,
    images: Option<&HashMap<String, PageImageBlob>>,
) -> Vec<ResolvedMedia> {
    page.media_items
        .iter()
        .map(|item| match &item.kind {
            MediaKind::Svg {
                sanitized_svg,
                nat_w,
                nat_h,
                has_current_color,
                fallback_segments: _,
            } => {
                let colored = if *has_current_color {
                    media_embed::apply_svg_ink_color(sanitized_svg, cfg.ink_argb)
                } else {
                    std::borrow::Cow::Borrowed(sanitized_svg.as_str())
                };
                if validate_svg_for_usvg(&colored) {
                    let wrapped = format!(
                        r#"<svg x="{:.2}" y="{:.2}" width="{:.2}" height="{:.2}" viewBox="0 0 {nat_w:.2} {nat_h:.2}" preserveAspectRatio="xMidYMid meet">{colored}</svg>"#,
                        item.x, item.y, item.w, item.h
                    );
                    ResolvedMedia::EmbeddedSvg(wrapped)
                } else {
                    ResolvedMedia::Fallback
                }
            }
            MediaKind::Math {
                source,
                format,
                display,
                font_size_px,
                fallback_segments: _,
            } => {
                let max_w = item.w.ceil().clamp(32.0, 2048.0) as u32;
                if let Some(pixmap) = media_embed::render_math_to_pixmap(
                    source,
                    *format,
                    *display,
                    *font_size_px,
                    max_w,
                    cfg.ink_argb,
                ) {
                    let (draw_x, draw_y, scale) = fit_aspect_rect(
                        item.x,
                        item.y,
                        item.w,
                        item.h,
                        pixmap.width() as f32,
                        pixmap.height() as f32,
                        1.0,
                    );
                    ResolvedMedia::RasterComposite {
                        pixmap,
                        draw_x,
                        draw_y,
                        scale,
                    }
                } else {
                    ResolvedMedia::Fallback
                }
            }
            MediaKind::Image {
                resource_path,
                fallback_segments: _,
            } => {
                let Some(map) = images else {
                    return ResolvedMedia::Fallback;
                };
                let Some(blob) = lookup_image_blob(map, resource_path) else {
                    return ResolvedMedia::Fallback;
                };
                let mime_lower = blob.mime.trim().to_ascii_lowercase();
                if mime_lower == "image/svg+xml" {
                    if let Ok(svg_str) = std::str::from_utf8(&blob.png_or_jpeg_bytes) {
                        if let Some((clean, nat_w, nat_h)) =
                            media_embed::sanitize_embedded_svg(svg_str)
                        {
                            let colored = media_embed::apply_svg_ink_color(&clean, cfg.ink_argb);
                            if validate_svg_for_usvg(&colored) {
                                let wrapped = format!(
                                    r#"<svg x="{:.2}" y="{:.2}" width="{:.2}" height="{:.2}" viewBox="0 0 {nat_w:.2} {nat_h:.2}" preserveAspectRatio="xMidYMid meet">{colored}</svg>"#,
                                    item.x, item.y, item.w, item.h
                                );
                                return ResolvedMedia::EmbeddedSvg(wrapped);
                            }
                        }
                    }
                    return ResolvedMedia::Fallback;
                }
                if media_embed::is_png_bytes(&blob.png_or_jpeg_bytes) {
                    if let Some(pixmap) = Pixmap::decode_png(&blob.png_or_jpeg_bytes).ok() {
                        let (draw_x, draw_y, scale) = fit_aspect_rect(
                            item.x,
                            item.y,
                            item.w,
                            item.h,
                            pixmap.width() as f32,
                            pixmap.height() as f32,
                            f32::INFINITY,
                        );
                        return ResolvedMedia::RasterComposite {
                            pixmap,
                            draw_x,
                            draw_y,
                            scale,
                        };
                    }
                }
                ResolvedMedia::Fallback
            }
        })
        .collect()
}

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

fn collect_overlay_rects(page: &LaidOutPage, span: &PageOverlaySpan) -> Vec<[f32; 4]> {
    if span.end_char <= span.start_char {
        return Vec::new();
    }
    let mut rects: Vec<[f32; 4]> = Vec::new();
    let mut last_line: Option<u32> = None;

    for g in &page.glyphs {
        if g.block_index == span.block_index
            && g.char_offset >= span.start_char
            && g.char_offset < span.end_char
        {
            if let (Some(prev_line), Some(last_rect)) = (last_line, rects.last_mut()) {
                if prev_line == g.line_index {
                    last_rect[0] = last_rect[0].min(g.left);
                    last_rect[1] = last_rect[1].min(g.top);
                    last_rect[2] = last_rect[2].max(g.right);
                    last_rect[3] = last_rect[3].max(g.bottom);
                    continue;
                }
            }
            rects.push([g.left, g.top, g.right, g.bottom]);
            last_line = Some(g.line_index);
        }
    }
    rects
}

#[cfg(test)]
fn build_page_svg(
    cfg: &PageViewportConfig,
    page: &LaidOutPage,
    overlays: &[PageOverlaySpan],
) -> String {
    let resolved = resolve_page_media(cfg, page, None);
    build_page_svg_with_media(cfg, page, overlays, &resolved)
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

fn push_text_segment(svg: &mut String, seg: &StyledSegment) {
    if seg.text.is_empty() {
        return;
    }
    let fill_hex = argb_to_hex_rgb(seg.style.color_argb);
    let fill_a = argb_alpha(seg.style.color_argb);
    let weight = if seg.style.bold { "bold" } else { "normal" };
    let fstyle = if seg.style.italic { "italic" } else { "normal" };
    let escaped = svg_escape_text(&seg.text);
    let family = svg_escape_text(&seg.style.font_family);
    if fill_a >= 0.999 || fill_a <= 0.001 {
        let _ = write!(
            svg,
            r#"<text x="{:.2}" y="{:.2}" fill="{fill_hex}" font-family="{family}" font-size="{:.2}" font-weight="{weight}" font-style="{fstyle}" xml:space="preserve">{escaped}</text>"#,
            seg.x, seg.baseline_y, seg.style.font_size_px
        );
    } else {
        let _ = write!(
            svg,
            r#"<text x="{:.2}" y="{:.2}" fill="{fill_hex}" fill-opacity="{fill_a:.3}" font-family="{family}" font-size="{:.2}" font-weight="{weight}" font-style="{fstyle}" xml:space="preserve">{escaped}</text>"#,
            seg.x, seg.baseline_y, seg.style.font_size_px
        );
    }

    // Inline underline / strikethrough as crisp lines for reliable usvg rendering.
    if seg.width > 0.0 && seg.style.underline {
        let uy = seg.baseline_y + seg.style.font_size_px * 0.12;
        let uw = (seg.style.font_size_px * 0.055).max(1.0);
        let _ = write!(
            svg,
            r#"<line x1="{:.2}" y1="{uy:.2}" x2="{:.2}" y2="{uy:.2}" stroke="{fill_hex}" stroke-width="{uw:.2}"/>"#,
            seg.x,
            seg.x + seg.width
        );
    }
    if seg.width > 0.0 && seg.style.strike {
        let sy = seg.baseline_y - seg.style.font_size_px * 0.28;
        let sw = (seg.style.font_size_px * 0.055).max(1.0);
        let _ = write!(
            svg,
            r#"<line x1="{:.2}" y1="{sy:.2}" x2="{:.2}" y2="{sy:.2}" stroke="{fill_hex}" stroke-width="{sw:.2}"/>"#,
            seg.x,
            seg.x + seg.width
        );
    }
}

fn build_page_svg_with_media(
    cfg: &PageViewportConfig,
    page: &LaidOutPage,
    overlays: &[PageOverlaySpan],
    resolved_media: &[ResolvedMedia],
) -> String {
    let w = cfg.width_px;
    let h = cfg.height_px;
    let mut svg = String::with_capacity(2048 + page.segments.len() * 160);

    let bg_hex = argb_to_hex_rgb(cfg.bg_argb);
    let bg_a = argb_alpha(cfg.bg_argb);
    let _ = write!(
        svg,
        r#"<svg xmlns="http://www.w3.org/2000/svg" width="{w}" height="{h}" viewBox="0 0 {w} {h}">"#
    );
    if bg_a >= 0.999 {
        let _ = write!(svg, r#"<rect x="0" y="0" width="{w}" height="{h}" fill="{bg_hex}"/>"#);
    } else if bg_a > 0.001 {
        let _ = write!(
            svg,
            r#"<rect x="0" y="0" width="{w}" height="{h}" fill="{bg_hex}" fill-opacity="{bg_a:.3}"/>"#
        );
    }

    // 1. Block decorative boxes (code blocks, blockquote bars, tables, placeholders).
    for r in &page.decor_rects {
        push_decor_rect(&mut svg, r);
    }

    // 1b. Embedded media frames, inline SVGs, and fallback placeholder labels.
    for (item, resolved) in page.media_items.iter().zip(resolved_media.iter()) {
        match resolved {
            ResolvedMedia::EmbeddedSvg(markup) => {
                if item.draw_frame_always {
                    push_decor_rect(&mut svg, &item.frame_rect);
                }
                svg.push_str(markup);
            }
            ResolvedMedia::RasterComposite { .. } => {
                if item.draw_frame_always {
                    push_decor_rect(&mut svg, &item.frame_rect);
                }
            }
            ResolvedMedia::Fallback => {
                push_decor_rect(&mut svg, &item.frame_rect);
                let fallback_segs = match &item.kind {
                    MediaKind::Image {
                        fallback_segments, ..
                    }
                    | MediaKind::Svg {
                        fallback_segments, ..
                    }
                    | MediaKind::Math {
                        fallback_segments, ..
                    } => fallback_segments,
                };
                for seg in fallback_segs {
                    push_text_segment(&mut svg, seg);
                }
            }
        }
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

    // 4. Text runs and ruby runs.
    for seg in &page.segments {
        push_text_segment(&mut svg, seg);
    }
    for rr in &page.ruby_runs {
        let base_seg = StyledSegment {
            text: rr.base_text.clone(),
            x: rr.x,
            baseline_y: rr.baseline_y,
            width: rr.width,
            style: rr.style.clone(),
        };
        push_text_segment(&mut svg, &base_seg);
        if !rr.annotation.is_empty() {
            let mut ann_style = rr.style.clone();
            ann_style.font_size_px = rr.ruby_font_size_px;
            let ann_w = rr.annotation.chars().count() as f32 * rr.ruby_font_size_px * 0.7;
            let ann_x = rr.x + ((rr.width - ann_w) * 0.5).max(0.0);
            let ann_seg = StyledSegment {
                text: rr.annotation.clone(),
                x: ann_x,
                baseline_y: rr.baseline_y - rr.style.font_size_px * 0.92,
                width: ann_w,
                style: ann_style,
            };
            push_text_segment(&mut svg, &ann_seg);
        }
    }

    // 5. Underline overlays (kind == 1) drawn beneath line text.
    for ov in overlays {
        if ov.kind != 1 {
            continue;
        }
        let color_hex = argb_to_hex_rgb(ov.argb);
        let opacity = effective_overlay_opacity(ov.argb, ov.kind);
        for rect in collect_overlay_rects(page, ov) {
            let rw = (rect[2] - rect[0]).max(0.0);
            if rw <= 0.0 {
                continue;
            }
            let stroke_h = (cfg.font_size_px * 0.09).clamp(2.0, 5.0);
            let uy = rect[3] - stroke_h - 1.0;
            let _ = write!(
                svg,
                r#"<rect x="{:.2}" y="{uy:.2}" width="{rw:.2}" height="{stroke_h:.2}" fill="{color_hex}" fill-opacity="{opacity:.3}"/>"#,
                rect[0]
            );
        }
    }

    svg.push_str("</svg>");
    svg
}

// ---------------------------------------------------------------------------
// Unit tests (internal SVG & XML escaping verification)
// ---------------------------------------------------------------------------

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn xml_escape_escapes_special_and_drops_controls() {
        let raw = "a & b < c > \"d\" 'e'\x00\x07\t\nx";
        let esc = svg_escape_text(raw);
        assert_eq!(esc, "a &amp; b &lt; c &gt; &quot;d&quot; &apos;e&apos;     x");
    }

    #[test]
    fn build_page_svg_draws_overlays_behind_text_and_underlines_after() {
        use crate::BlockStyle;
        let cfg = normalize_config(PageViewportConfig {
            width_px: 320,
            height_px: 200,
            pad_left_px: 16.0,
            pad_top_px: 16.0,
            pad_right_px: 16.0,
            pad_bottom_px: 16.0,
            font_size_px: 20.0,
            line_height_mult: 1.5,
            paragraph_gap_px: 12.0,
            heading_scale: 1.3,
            bg_argb: 0xFFFFFFFF,
            ink_argb: 0xFF111111,
            accent_argb: 0xFF0055AA,
            first_line_indent_cjk: false,
            chapter_page_break: false,
            is_dark: false,
        });
        let chapter = ChapterIr {
            chapter_index: 0,
            href: "ch0.txt".to_string(),
            title: "Test".to_string(),
            fallback_reason: crate::FallbackReason::None,
            fallback_detail: String::new(),
            blocks: vec![Block::Paragraph {
                id: String::new(),
                style: BlockStyle::default(),
                inlines: vec![Inline::plain("Hello <world> & \"friends\"")],
            }],
        };
        let layout = layout_chapter(&chapter, cfg);
        let overlays = [
            PageOverlaySpan {
                block_index: 0,
                start_char: 0,
                end_char: 5,
                argb: 0x66FFE066,
                kind: 0,
            },
            PageOverlaySpan {
                block_index: 0,
                start_char: 6,
                end_char: 12,
                argb: 0xFFCC3300,
                kind: 1,
            },
        ];
        let svg = build_page_svg(&layout.config, &layout.pages[0], &overlays);
        assert!(svg.contains("&lt;world&gt; &amp; &quot;friends&quot;"));
        let hl_pos = svg.find("#FFE066").expect("highlight rect");
        let text_pos = svg.find("<text ").expect("text element");
        let ul_pos = svg.find("#CC3300").expect("underline rect");
        assert!(hl_pos < text_pos);
        assert!(ul_pos > text_pos);
    }

    #[test]
    fn render_page_display_list_encodes_text_and_overlays() {
        use super::super::display_list::{decode_display_list, DisplayCommand};
        use crate::{Block, ChapterIr, Inline};

        let chapter = ChapterIr {
            chapter_index: 0,
            title: "Chapter 1".into(),
            href: "ch1.xhtml".into(),
            blocks: vec![Block::Paragraph {
                id: String::new(),
                style: Default::default(),
                inlines: vec![Inline::Text {
                    text: "Hello display list world".into(),
                    style: InlineStyle::default(),
                }],
            }],
            fallback_reason: crate::FallbackReason::None,
            fallback_detail: String::new(),
        };
        let cfg = PageViewportConfig {
            width_px: 400,
            height_px: 600,
            pad_left_px: 20.0,
            pad_top_px: 20.0,
            pad_right_px: 20.0,
            pad_bottom_px: 20.0,
            font_size_px: 18.0,
            line_height_mult: 1.5,
            paragraph_gap_px: 12.0,
            heading_scale: 1.3,
            bg_argb: 0xFFFF_FFFF,
            ink_argb: 0xFF11_1111,
            accent_argb: 0xFF00_66CC,
            first_line_indent_cjk: false,
            chapter_page_break: false,
            is_dark: false,
        };
        let layout = layout_chapter(&chapter, cfg);
        assert!(layout.page_count() >= 1);
        let overlays = [PageOverlaySpan {
            block_index: 0,
            start_char: 0,
            end_char: 5,
            argb: 0xFFFF_D54F,
            kind: 0,
        }];
        let bytes = layout
            .render_page_display_list(0, &overlays)
            .expect("display list should encode");
        let decoded = decode_display_list(&bytes).expect("display list should decode");
        assert_eq!(decoded.width_px, 400.0);
        assert_eq!(decoded.height_px, 600.0);
        assert_eq!(decoded.bg_argb, 0xFFFF_FFFF);
        assert!(decoded
            .commands
            .iter()
            .any(|c| matches!(c, DisplayCommand::FillRect { .. })));
        assert!(decoded
            .commands
            .iter()
            .any(|c| matches!(c, DisplayCommand::DrawTextRun { text, .. } if text.contains("Hello"))));
    }

    #[test]
    fn tall_block_image_clamps_to_content_height_and_scales_width_proportionally() {
        use crate::{Block, ChapterIr};

        let chapter = ChapterIr {
            chapter_index: 0,
            title: "Anatomy".into(),
            href: "ch1.xhtml".into(),
            blocks: vec![Block::Image {
                id: "fig1".into(),
                resource_path: "images/squat_diagram.png".into(),
                alt: "Tall anatomical diagram".into(),
                caption: String::new(),
                width_px: 500,
                height_px: 1500,
            }],
            fallback_reason: crate::FallbackReason::None,
            fallback_detail: String::new(),
        };
        let cfg = PageViewportConfig {
            width_px: 400,
            height_px: 600,
            pad_left_px: 20.0,
            pad_top_px: 40.0,
            pad_right_px: 20.0,
            pad_bottom_px: 40.0,
            font_size_px: 18.0,
            line_height_mult: 1.5,
            paragraph_gap_px: 12.0,
            heading_scale: 1.3,
            bg_argb: 0xFFFF_FFFF,
            ink_argb: 0xFF11_1111,
            accent_argb: 0xFF00_66CC,
            first_line_indent_cjk: false,
            chapter_page_break: false,
            is_dark: false,
        };
        let content_w = 360.0_f32;
        let content_h = 520.0_f32;
        let content_bottom = 560.0_f32;

        let layout = layout_chapter(&chapter, cfg);
        assert_eq!(layout.page_count(), 1);
        assert_eq!(count_chapter_pages(&chapter, cfg), 1);

        let page = &layout.pages[0];
        assert_eq!(page.media_items.len(), 1);
        let item = &page.media_items[0];
        // Clamped to content_h, top edge never bleeds above pad_top_px, bottom never overflows.
        assert!(item.y >= cfg.pad_top_px - 0.01);
        assert!((item.h - content_h).abs() < 0.01, "expected h={content_h}, got {}", item.h);
        assert!(item.y + item.h <= content_bottom + 0.01);
        // Width scaled proportionally to preserve 500:1500 (1:3) aspect ratio and centered.
        let expected_w = content_h * (500.0 / 1500.0);
        assert!((item.w - expected_w).abs() < 0.05, "expected w={expected_w}, got {}", item.w);
        assert!(item.w <= content_w + 0.01);
        let expected_x = cfg.pad_left_px + (content_w - expected_w) * 0.5;
        assert!((item.x - expected_x).abs() < 0.05, "expected x={expected_x}, got {}", item.x);
    }

    #[test]
    fn medium_block_image_pushes_to_next_page_when_remaining_space_insufficient() {
        use crate::{Block, ChapterIr, Inline};

        // Enough paragraphs to occupy > half of page 0, leaving < 360px remaining.
        let mut blocks = Vec::new();
        for i in 0..8 {
            blocks.push(Block::Paragraph {
                id: format!("p{i}"),
                style: Default::default(),
                inlines: vec![Inline::Text {
                    text: "This is a body paragraph before the anatomical diagram on page one.".into(),
                    style: InlineStyle::default(),
                }],
            });
        }
        blocks.push(Block::Image {
            id: "fig2".into(),
            resource_path: "images/muscle_group.png".into(),
            alt: "Medium diagram".into(),
            caption: String::new(),
            width_px: 360,
            height_px: 360,
        });

        let chapter = ChapterIr {
            chapter_index: 0,
            title: "Chapter 2".into(),
            href: "ch2.xhtml".into(),
            blocks,
            fallback_reason: crate::FallbackReason::None,
            fallback_detail: String::new(),
        };
        let cfg = PageViewportConfig {
            width_px: 400,
            height_px: 600,
            pad_left_px: 20.0,
            pad_top_px: 40.0,
            pad_right_px: 20.0,
            pad_bottom_px: 40.0,
            font_size_px: 18.0,
            line_height_mult: 1.5,
            paragraph_gap_px: 12.0,
            heading_scale: 1.3,
            bg_argb: 0xFFFF_FFFF,
            ink_argb: 0xFF11_1111,
            accent_argb: 0xFF00_66CC,
            first_line_indent_cjk: false,
            chapter_page_break: false,
            is_dark: false,
        };
        let content_bottom = 560.0_f32;

        let layout = layout_chapter(&chapter, cfg);
        assert_eq!(layout.page_count(), 2, "medium image should move to page 2");
        assert_eq!(count_chapter_pages(&chapter, cfg), layout.page_count());
        assert!(layout.pages[0].media_items.is_empty(), "page 0 should not contain sliced image");
        assert_eq!(layout.pages[1].media_items.len(), 1);
        let item = &layout.pages[1].media_items[0];
        assert!((item.y - cfg.pad_top_px).abs() < 0.01, "image should start at pad_top on page 2");
        assert!((item.h - 360.0).abs() < 0.01);
        assert!((item.w - 360.0).abs() < 0.01);
        assert!(item.y + item.h <= content_bottom + 0.01);
    }
}
