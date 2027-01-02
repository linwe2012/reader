pub mod display_list;
pub mod font_metrics;
pub mod media_embed;
pub mod page_cache;
pub mod page_engine;
pub mod txt_typography;
pub mod vertical_layout;

use std::borrow::Cow;
use std::collections::{HashMap, VecDeque};
use std::fmt::Write as _;
use std::path::Path;
use std::sync::{Arc, Mutex, OnceLock};

use quick_xml::events::Event;
use quick_xml::Reader as XmlReader;
use crate::MathFormat;
use resvg::tiny_skia::{Pixmap, Transform};
use resvg::usvg::{self, fontdb};

static FONT_DB: OnceLock<Arc<fontdb::Database>> = OnceLock::new();
static SMALL_SVG_CACHE: OnceLock<Mutex<SmallSvgCache>> = OnceLock::new();

const MAX_SMALL_SVG_XML_BYTES: usize = 16 * 1024;
const MAX_SMALL_SVG_BLOB_BYTES: usize = 256 * 1024;
const MAX_SMALL_SVG_CACHE_ENTRIES: usize = 128;
const MAX_SMALL_SVG_CACHE_BYTES: usize = 8 * 1024 * 1024;

#[derive(Debug, Clone, PartialEq, Eq, Hash)]
struct SmallSvgCacheKey {
    svg_xml: String,
    max_width_px: u32,
    /// `0` when the SVG does not reference `currentColor`, allowing theme-independent reuse.
    effective_ink_argb: u32,
}

#[derive(Default)]
struct SmallSvgCache {
    entries: HashMap<SmallSvgCacheKey, Vec<u8>>,
    order: VecDeque<SmallSvgCacheKey>,
    total_bytes: usize,
}

impl SmallSvgCache {
    fn get(&mut self, key: &SmallSvgCacheKey) -> Option<Vec<u8>> {
        self.entries.get(key).cloned()
    }

    fn insert(&mut self, key: SmallSvgCacheKey, blob: Vec<u8>) {
        if blob.len() > MAX_SMALL_SVG_BLOB_BYTES {
            return;
        }
        if let Some(prev) = self.entries.remove(&key) {
            self.total_bytes = self.total_bytes.saturating_sub(prev.len());
            self.order.retain(|k| k != &key);
        }
        while !self.order.is_empty()
            && (self.entries.len() >= MAX_SMALL_SVG_CACHE_ENTRIES
                || self.total_bytes.saturating_add(blob.len()) > MAX_SMALL_SVG_CACHE_BYTES)
        {
            if let Some(oldest) = self.order.pop_front() {
                if let Some(removed) = self.entries.remove(&oldest) {
                    self.total_bytes = self.total_bytes.saturating_sub(removed.len());
                }
            }
        }
        self.total_bytes = self.total_bytes.saturating_add(blob.len());
        self.order.push_back(key.clone());
        self.entries.insert(key, blob);
    }
}

fn svg_uses_current_color(svg_xml: &str) -> bool {
    let bytes = svg_xml.as_bytes();
    const NEEDLE: &[u8] = b"currentcolor";
    if bytes.len() < NEEDLE.len() {
        return false;
    }
    bytes
        .windows(NEEDLE.len())
        .any(|w| w.eq_ignore_ascii_case(NEEDLE))
}

fn small_svg_cache_key(svg_xml: &str, max_width_px: u32, ink_color_argb: u32) -> SmallSvgCacheKey {
    let trimmed = svg_xml.trim();
    let effective_ink_argb = if svg_uses_current_color(trimmed) {
        ink_color_argb
    } else {
        0
    };
    SmallSvgCacheKey {
        svg_xml: trimmed.to_string(),
        max_width_px: max_width_px.clamp(32, 2048),
        effective_ink_argb,
    }
}

fn small_svg_cache() -> &'static Mutex<SmallSvgCache> {
    SMALL_SVG_CACHE.get_or_init(|| Mutex::new(SmallSvgCache::default()))
}

const ANDROID_TARGET_FONTS: &[&str] = &[
    "/system/fonts/NotoSerif-Regular.ttf",
    "/system/fonts/NotoSerif-Italic.ttf",
    "/system/fonts/NotoSerif-Bold.ttf",
    "/system/fonts/NotoSerif-BoldItalic.ttf",
    "/system/fonts/Roboto-Regular.ttf",
    "/system/fonts/Roboto-Italic.ttf",
    "/system/fonts/Roboto-Bold.ttf",
    "/system/fonts/Roboto-BoldItalic.ttf",
    "/system/fonts/RobotoStatic-Regular.ttf",
    "/system/fonts/DroidSansMono.ttf",
    "/system/fonts/CutiveMono.ttf",
    "/system/fonts/NotoSansMath-Regular.ttf",
    "/system/fonts/NotoSansSymbols-Regular-Subsetted.ttf",
    "/system/fonts/NotoSansSymbols-Regular-Subsetted2.ttf",
    "/system/fonts/NotoSansSymbols2-Regular.ttf",
    "/product/fonts/NotoSerif-Regular.ttf",
    "/product/fonts/NotoSerif-Italic.ttf",
    "/product/fonts/NotoSerif-Bold.ttf",
    "/product/fonts/NotoSansMath-Regular.ttf",
    "/product/fonts/NotoSansSymbols-Regular-Subsetted.ttf",
    "/product/fonts/NotoSansSymbols2-Regular.ttf",
];

pub(crate) fn font_database() -> Arc<fontdb::Database> {
    FONT_DB
        .get_or_init(|| {
            let mut db = fontdb::Database::new();
            let mut loaded_targeted = 0usize;
            for font_path in ANDROID_TARGET_FONTS {
                let p = Path::new(font_path);
                if p.is_file() && db.load_font_file(p).is_ok() {
                    loaded_targeted += 1;
                }
            }
            if loaded_targeted == 0 {
                // Non-Android host (macOS/Linux tests) or custom ROM without standard font names.
                let android_dirs = ["/system/fonts", "/product/fonts"];
                let mut loaded_android = false;
                for dir in android_dirs {
                    let p = Path::new(dir);
                    if p.is_dir() {
                        db.load_fonts_dir(p);
                        loaded_android = true;
                    }
                }
                if !loaded_android {
                    db.load_system_fonts();
                }
            }
            db.set_serif_family("Noto Serif");
            db.set_sans_serif_family("Roboto");
            db.set_monospace_family("Droid Sans Mono");
            Arc::new(db)
        })
        .clone()
}

pub(crate) fn argb_to_hex_rgb(argb: u32) -> String {
    let r = (argb >> 16) & 0xFF;
    let g = (argb >> 8) & 0xFF;
    let b = argb & 0xFF;
    format!("#{r:02X}{g:02X}{b:02X}")
}

fn render_svg_to_pixmap(
    svg_xml: &str,
    max_width_px: u32,
    ink_color_argb: u32,
    allow_upscale: bool,
) -> Result<Pixmap, String> {
    let trimmed = svg_xml.trim();
    if trimmed.is_empty() {
        return Err("Empty SVG payload".to_string());
    }
    let normalized: Cow<'_, str> = if svg_uses_current_color(trimmed) {
        let hex_color = argb_to_hex_rgb(ink_color_argb);
        Cow::Owned(
            trimmed
                .replace("currentColor", &hex_color)
                .replace("currentcolor", &hex_color),
        )
    } else {
        Cow::Borrowed(trimmed)
    };

    let mut opts = usvg::Options::default();
    opts.fontdb = font_database();

    let tree = usvg::Tree::from_str(&normalized, &opts)
        .map_err(|e| format!("Failed to parse SVG: {e}"))?;

    let src_w = tree.size().width().max(1.0);
    let src_h = tree.size().height().max(1.0);

    let target_max_w = max_width_px.clamp(32, 2048) as f32;
    let max_h = 2048.0f32;

    let mut scale = if src_w > target_max_w {
        target_max_w / src_w
    } else if allow_upscale {
        (target_max_w / src_w).min(2.5)
    } else {
        1.0
    };
    if src_h * scale > max_h {
        scale = max_h / src_h;
    }
    if scale <= 0.0 || !scale.is_finite() {
        scale = 1.0;
    }

    let out_w = (src_w * scale).ceil().clamp(1.0, 2048.0) as u32;
    let out_h = (src_h * scale).ceil().clamp(1.0, 2048.0) as u32;

    let mut pixmap =
        Pixmap::new(out_w, out_h).ok_or_else(|| format!("Invalid pixmap size {out_w}x{out_h}"))?;

    resvg::render(
        &tree,
        Transform::from_scale(scale, scale),
        &mut pixmap.as_mut(),
    );
    Ok(pixmap)
}

fn pack_pixmap_rgba_blob(pixmap: &Pixmap) -> Vec<u8> {
    let w = pixmap.width();
    let h = pixmap.height();
    let pixels = pixmap.data();
    let mut out = Vec::with_capacity(12 + pixels.len());
    out.extend_from_slice(b"RGBA");
    out.extend_from_slice(&w.to_le_bytes());
    out.extend_from_slice(&h.to_le_bytes());
    out.extend_from_slice(pixels);
    out
}

/// Rasterize an SVG XML string into a self-describing premultiplied RGBA8888 blob (`"RGBA" + w + h + pixels`).
///
/// Repeated small SVG icons and ornaments are served from a bounded in-memory cache; SVGs that
/// do not reference `currentColor` share cached blobs across theme ink colors.
pub fn render_svg_to_rgba_blob(
    svg_xml: &str,
    max_width_px: u32,
    ink_color_argb: u32,
) -> Result<Vec<u8>, String> {
    let trimmed = svg_xml.trim();
    if trimmed.is_empty() {
        return Err("Empty SVG payload".to_string());
    }
    let cache_key = if trimmed.len() <= MAX_SMALL_SVG_XML_BYTES {
        let key = small_svg_cache_key(trimmed, max_width_px, ink_color_argb);
        if let Ok(mut cache) = small_svg_cache().lock() {
            if let Some(hit) = cache.get(&key) {
                return Ok(hit);
            }
        }
        Some(key)
    } else {
        None
    };

    let pixmap = render_svg_to_pixmap(trimmed, max_width_px, ink_color_argb, true)?;
    let blob = pack_pixmap_rgba_blob(&pixmap);
    if let Some(key) = cache_key {
        if let Ok(mut cache) = small_svg_cache().lock() {
            cache.insert(key, blob.clone());
        }
    }
    Ok(blob)
}

/// Render a Presentation MathML or LaTeX expression into a themed premultiplied RGBA8888 blob.
///
/// The output pixmap is rendered at 1:1 physical pixels matching `font_size_px` (clamped only if
/// wider than `max_width_px`), so callers can map `bitmap.width` / `bitmap.height` directly to
/// screen pixels without heuristic scale-factor division.
pub fn render_math_to_rgba_blob(
    source: &str,
    format: MathFormat,
    display: bool,
    font_size_px: f32,
    max_width_px: u32,
    ink_color_argb: u32,
) -> Result<Vec<u8>, String> {
    let svg = math_to_svg(source, format, display, font_size_px, ink_color_argb);
    let pixmap = render_svg_to_pixmap(&svg, max_width_px, ink_color_argb, false)?;
    Ok(pack_pixmap_rgba_blob(&pixmap))
}

/// Rasterize an SVG XML string into a PNG byte buffer using `resvg`.
pub fn render_svg_to_png(
    svg_xml: &str,
    max_width_px: u32,
    ink_color_argb: u32,
) -> Result<Vec<u8>, String> {
    let pixmap = render_svg_to_pixmap(svg_xml, max_width_px, ink_color_argb, true)?;
    pixmap
        .encode_png()
        .map_err(|e| format!("Failed to encode SVG PNG: {e}"))
}

/// Render a Presentation MathML or LaTeX expression into a themed PNG via SVG + `resvg`.
pub fn render_math_to_png(
    source: &str,
    format: MathFormat,
    display: bool,
    font_size_px: f32,
    max_width_px: u32,
    ink_color_argb: u32,
) -> Result<Vec<u8>, String> {
    let svg = math_to_svg(source, format, display, font_size_px, ink_color_argb);
    let pixmap = render_svg_to_pixmap(&svg, max_width_px, ink_color_argb, false)?;
    pixmap
        .encode_png()
        .map_err(|e| format!("Failed to encode math PNG: {e}"))
}

fn render_latex_with_ratex(
    source: &str,
    display: bool,
    font_size_px: f32,
    ink_color_argb: u32,
) -> Result<String, String> {
    use ratex_layout::{layout, to_display_list, LayoutOptions};
    use ratex_svg::{render_to_svg, SvgOptions};
    use ratex_types::color::Color;
    use ratex_types::math_style::MathStyle;

    let ast = ratex_parser::parse(source).map_err(|e| format!("RaTeX parse error: {e:?}"))?;
    let a = ((ink_color_argb >> 24) & 0xFF) as f32 / 255.0;
    let r = ((ink_color_argb >> 16) & 0xFF) as f32 / 255.0;
    let g = ((ink_color_argb >> 8) & 0xFF) as f32 / 255.0;
    let b = (ink_color_argb & 0xFF) as f32 / 255.0;
    let color = Color::new(r, g, b, if a > 0.0 { a } else { 1.0 });

    let layout_opts = LayoutOptions {
        style: if display {
            MathStyle::Display
        } else {
            MathStyle::Text
        },
        ..LayoutOptions::default()
    }
    .with_color(color);

    let boxed = layout(&ast, &layout_opts);
    let display_list = to_display_list(&boxed);

    let fs = font_size_px.clamp(12.0, 144.0) as f64;
    let pad = if display { fs * 0.22 } else { fs * 0.06 };
    let svg_opts = SvgOptions {
        font_size: fs,
        padding: pad,
        stroke_width: (fs / 40.0 * 1.5).max(0.8),
        embed_glyphs: true,
        ..SvgOptions::default()
    };

    let raw_svg = render_to_svg(&display_list, &svg_opts);
    if display {
        return Ok(raw_svg);
    }

    // Center the TeX math axis vertically in the viewBox so Compose's
    // PlaceholderVerticalAlign.TextCenter aligns inline equations cleanly with
    // the surrounding text baseline, and add light horizontal breathing room.
    let dl_w = (display_list.width as f64) * fs + 2.0 * pad;
    let dl_h = ((display_list.height + display_list.depth) as f64) * fs + 2.0 * pad;
    let y_base = pad + (display_list.height as f64) * fs;
    let y_axis = y_base - 0.26 * fs;
    let above = y_axis.max(0.0);
    let below = (dl_h - y_axis).max(0.0);
    let half = above.max(below).max(fs * 0.58);
    let h_pad = fs * 0.14;
    let vb_x = -h_pad;
    let vb_y = y_axis - half;
    let vb_w = (dl_w + 2.0 * h_pad).max(fs * 0.6);
    let vb_h = (half * 2.0).max(fs * 1.16);

    if let (Some(open_end), Some(close_start)) = (raw_svg.find('>'), raw_svg.rfind("</svg>")) {
        let inner = &raw_svg[open_end + 1..close_start];
        Ok(format!(
            r#"<svg xmlns="http://www.w3.org/2000/svg" width="{vb_w:.2}" height="{vb_h:.2}" viewBox="{vb_x:.2} {vb_y:.2} {vb_w:.2} {vb_h:.2}">{inner}</svg>"#
        ))
    } else {
        Ok(raw_svg)
    }
}

/// Convert Presentation MathML or LaTeX into a self-contained SVG string.
pub fn math_to_svg(
    source: &str,
    format: MathFormat,
    display: bool,
    font_size_px: f32,
    ink_color_argb: u32,
) -> String {
    if matches!(format, MathFormat::Latex) {
        if let Ok(svg) = std::panic::catch_unwind(|| {
            render_latex_with_ratex(source, display, font_size_px, ink_color_argb)
        })
        .unwrap_or_else(|_| Err("RaTeX panic".to_string()))
        {
            return svg;
        }
    }
    let base_fs = font_size_px.clamp(12.0, 144.0);
    let node = match format {
        MathFormat::MathMl => parse_mathml(source),
        MathFormat::Latex => parse_latex(source),
    };
    let color = argb_to_hex_rgb(ink_color_argb);
    let m = measure(&node, base_fs);
    let pad_x = if display { base_fs * 0.45 } else { base_fs * 0.18 };
    let pad_y = if display { base_fs * 0.35 } else { base_fs * 0.16 };
    let total_w = (m.width + pad_x * 2.0).max(base_fs * 0.8);
    let total_h = (m.ascent + m.descent + pad_y * 2.0).max(base_fs * 1.1);

    let mut body = String::with_capacity(512);
    emit_node(&node, pad_x, pad_y + m.ascent, base_fs, &color, &mut body);

    format!(
        r#"<svg xmlns="http://www.w3.org/2000/svg" width="{w:.1}" height="{h:.1}" viewBox="0 0 {w:.1} {h:.1}">{body}</svg>"#,
        w = total_w,
        h = total_h,
        body = body,
    )
}

#[derive(Debug, Clone)]
enum MathNode {
    Text {
        text: String,
        italic: bool,
        bold: bool,
    },
    Space(f32), // in em units
    Row(Vec<MathNode>),
    Frac {
        num: Box<MathNode>,
        den: Box<MathNode>,
    },
    Sqrt {
        index: Option<Box<MathNode>>,
        body: Box<MathNode>,
    },
    SubSup {
        base: Box<MathNode>,
        sub: Option<Box<MathNode>>,
        sup: Option<Box<MathNode>>,
    },
    UnderOver {
        base: Box<MathNode>,
        under: Option<Box<MathNode>>,
        over: Option<Box<MathNode>>,
    },
    Fenced {
        open: String,
        close: String,
        inner: Box<MathNode>,
    },
    Matrix(Vec<Vec<MathNode>>),
}

#[derive(Debug, Clone, Copy)]
struct Metrics {
    width: f32,
    ascent: f32,
    descent: f32,
}

impl Metrics {
    fn height(self) -> f32 {
        self.ascent + self.descent
    }
}

fn char_width_factor(ch: char) -> f32 {
    if ch.is_ascii_whitespace() {
        0.28
    } else if matches!(ch, 'i' | 'l' | 'j' | '!' | '|' | '.' | ',' | ':' | ';') {
        0.34
    } else if matches!(ch, '(' | ')' | '[' | ']' | '{' | '}' | '\'' | '/') {
        0.38
    } else if matches!(ch, 'm' | 'w' | 'M' | 'W' | '∑' | '∏' | '∫' | '∞') {
        0.86
    } else if ch.is_ascii_uppercase() {
        0.68
    } else if ch.is_ascii_digit() || ch.is_ascii_lowercase() {
        0.56
    } else if ch as u32 > 0x2E80 {
        0.95
    } else {
        0.64
    }
}

fn estimate_text_width(text: &str, fs: f32) -> f32 {
    text.chars().map(char_width_factor).sum::<f32>() * fs
}

fn measure(node: &MathNode, fs: f32) -> Metrics {
    match node {
        MathNode::Text { text, .. } => Metrics {
            width: estimate_text_width(text, fs),
            ascent: fs * 0.80,
            descent: fs * 0.24,
        },
        MathNode::Space(em) => Metrics {
            width: em * fs,
            ascent: fs * 0.1,
            descent: 0.0,
        },
        MathNode::Row(items) => {
            if items.is_empty() {
                return Metrics {
                    width: 0.0,
                    ascent: fs * 0.75,
                    descent: fs * 0.22,
                };
            }
            let mut width = 0.0f32;
            let mut ascent = fs * 0.75;
            let mut descent = fs * 0.22;
            for item in items {
                let m = measure(item, fs);
                width += m.width;
                ascent = ascent.max(m.ascent);
                descent = descent.max(m.descent);
            }
            Metrics {
                width,
                ascent,
                descent,
            }
        }
        MathNode::Frac { num, den } => {
            let sub_fs = (fs * 0.82).max(10.0);
            let nm = measure(num, sub_fs);
            let dm = measure(den, sub_fs);
            let axis = fs * 0.28;
            let gap = fs * 0.14;
            let width = nm.width.max(dm.width) + fs * 0.28;
            let ascent = axis + gap + nm.height();
            let descent = (dm.height() + gap - axis).max(fs * 0.25);
            Metrics {
                width,
                ascent,
                descent,
            }
        }
        MathNode::Sqrt { index, body } => {
            let bm = measure(body, fs);
            let hook_w = fs * 0.62;
            let idx_extra = index
                .as_ref()
                .map(|ix| (measure(ix, fs * 0.62).width - fs * 0.25).max(0.0))
                .unwrap_or(0.0);
            let over_pad = fs * 0.18;
            Metrics {
                width: idx_extra + hook_w + bm.width + fs * 0.14,
                ascent: bm.ascent + over_pad,
                descent: bm.descent.max(fs * 0.22),
            }
        }
        MathNode::SubSup { base, sub, sup } => {
            let bm = measure(base, fs);
            let sfs = (fs * 0.68).max(9.0);
            let subm = sub.as_ref().map(|n| measure(n, sfs));
            let supm = sup.as_ref().map(|n| measure(n, sfs));
            let script_w = subm
                .map(|m| m.width)
                .unwrap_or(0.0)
                .max(supm.map(|m| m.width).unwrap_or(0.0));
            let ascent = bm
                .ascent
                .max(supm.map(|m| fs * 0.42 + m.ascent).unwrap_or(0.0));
            let descent = bm
                .descent
                .max(subm.map(|m| fs * 0.24 + m.descent).unwrap_or(0.0));
            Metrics {
                width: bm.width + script_w + if script_w > 0.0 { fs * 0.06 } else { 0.0 },
                ascent,
                descent,
            }
        }
        MathNode::UnderOver { base, under, over } => {
            let bm = measure(base, fs);
            let sfs = (fs * 0.68).max(9.0);
            let um = under.as_ref().map(|n| measure(n, sfs));
            let om = over.as_ref().map(|n| measure(n, sfs));
            let width = bm
                .width
                .max(um.map(|m| m.width).unwrap_or(0.0))
                .max(om.map(|m| m.width).unwrap_or(0.0));
            let gap = fs * 0.10;
            let ascent = bm.ascent + om.map(|m| m.height() + gap).unwrap_or(0.0);
            let descent = bm.descent + um.map(|m| m.height() + gap).unwrap_or(0.0);
            Metrics {
                width,
                ascent,
                descent,
            }
        }
        MathNode::Fenced { open, close, inner } => {
            let im = measure(inner, fs);
            let open_w = if open.is_empty() { 0.0 } else { fs * 0.42 };
            let close_w = if close.is_empty() { 0.0 } else { fs * 0.42 };
            Metrics {
                width: open_w + im.width + close_w,
                ascent: im.ascent + fs * 0.06,
                descent: im.descent + fs * 0.06,
            }
        }
        MathNode::Matrix(rows) => {
            if rows.is_empty() {
                return Metrics {
                    width: fs * 0.5,
                    ascent: fs * 0.75,
                    descent: fs * 0.25,
                };
            }
            let num_cols = rows.iter().map(|r| r.len()).max().unwrap_or(0);
            let mut col_w = vec![0.0f32; num_cols];
            let mut total_h = 0.0f32;
            let row_gap = fs * 0.28;
            let col_gap = fs * 0.55;
            for (r_idx, row) in rows.iter().enumerate() {
                let mut rh = fs;
                for (c_idx, cell) in row.iter().enumerate() {
                    let cm = measure(cell, fs * 0.9);
                    col_w[c_idx] = col_w[c_idx].max(cm.width);
                    rh = rh.max(cm.height());
                }
                total_h += rh;
                if r_idx + 1 < rows.len() {
                    total_h += row_gap;
                }
            }
            let width: f32 =
                col_w.iter().sum::<f32>() + col_gap * (num_cols.saturating_sub(1) as f32);
            Metrics {
                width,
                ascent: total_h * 0.5 + fs * 0.25,
                descent: (total_h * 0.5 - fs * 0.25).max(fs * 0.25),
            }
        }
    }
}

fn xml_escape(s: &str) -> String {
    let mut out = String::with_capacity(s.len());
    for c in s.chars() {
        match c {
            '&' => out.push_str("&amp;"),
            '<' => out.push_str("&lt;"),
            '>' => out.push_str("&gt;"),
            '"' => out.push_str("&quot;"),
            '\'' => out.push_str("&apos;"),
            _ => out.push(c),
        }
    }
    out
}

fn emit_node(node: &MathNode, x: f32, baseline_y: f32, fs: f32, color: &str, out: &mut String) {
    match node {
        MathNode::Text { text, italic, bold } => {
            let style = if *italic { "italic" } else { "normal" };
            let weight = if *bold { "bold" } else { "normal" };
            let _ = write!(
                out,
                r#"<text x="{x:.1}" y="{baseline_y:.1}" fill="{color}" font-family="serif" font-size="{fs:.1}" font-style="{style}" font-weight="{weight}">{}</text>"#,
                xml_escape(text),
            );
        }
        MathNode::Space(_) => {}
        MathNode::Row(items) => {
            let mut cur_x = x;
            for item in items {
                let m = measure(item, fs);
                emit_node(item, cur_x, baseline_y, fs, color, out);
                cur_x += m.width;
            }
        }
        MathNode::Frac { num, den } => {
            let sub_fs = (fs * 0.82).max(10.0);
            let nm = measure(num, sub_fs);
            let dm = measure(den, sub_fs);
            let total_w = nm.width.max(dm.width) + fs * 0.28;
            let bar_y = baseline_y - fs * 0.28;
            let gap = fs * 0.14;

            let num_x = x + (total_w - nm.width) * 0.5;
            let num_base = bar_y - gap - nm.descent;
            emit_node(num, num_x, num_base, sub_fs, color, out);

            let stroke_w = (fs * 0.06).max(1.0);
            let _ = write!(
                out,
                r#"<line x1="{:.1}" y1="{bar_y:.1}" x2="{:.1}" y2="{bar_y:.1}" stroke="{color}" stroke-width="{stroke_w:.1}" stroke-linecap="round"/>"#,
                x + fs * 0.06,
                x + total_w - fs * 0.06,
            );

            let den_x = x + (total_w - dm.width) * 0.5;
            let den_base = bar_y + gap + dm.ascent;
            emit_node(den, den_x, den_base, sub_fs, color, out);
        }
        MathNode::Sqrt { index, body } => {
            let bm = measure(body, fs);
            let hook_w = fs * 0.62;
            let idx_extra = index
                .as_ref()
                .map(|ix| (measure(ix, fs * 0.62).width - fs * 0.25).max(0.0))
                .unwrap_or(0.0);
            let over_y = baseline_y - bm.ascent - fs * 0.14;
            let bot_y = baseline_y + bm.descent * 0.7;
            let mid_y = (over_y + bot_y) * 0.55;
            let rx = x + idx_extra;
            let stroke_w = (fs * 0.06).max(1.0);

            if let Some(ix) = index {
                let ix_fs = fs * 0.62;
                emit_node(ix, x, mid_y - fs * 0.12, ix_fs, color, out);
            }

            let _ = write!(
                out,
                r#"<path d="M {:.1} {:.1} L {:.1} {:.1} L {:.1} {:.1} L {:.1} {:.1} L {:.1} {:.1}" fill="none" stroke="{color}" stroke-width="{stroke_w:.1}" stroke-linejoin="round" stroke-linecap="round"/>"#,
                rx + fs * 0.04,
                mid_y,
                rx + fs * 0.18,
                mid_y - fs * 0.04,
                rx + fs * 0.34,
                bot_y,
                rx + hook_w,
                over_y,
                rx + hook_w + bm.width + fs * 0.10,
                over_y,
            );
            emit_node(body, rx + hook_w + fs * 0.04, baseline_y, fs, color, out);
        }
        MathNode::SubSup { base, sub, sup } => {
            let bm = measure(base, fs);
            let sfs = (fs * 0.68).max(9.0);
            emit_node(base, x, baseline_y, fs, color, out);
            let sx = x + bm.width + fs * 0.04;
            if let Some(sup_node) = sup {
                emit_node(sup_node, sx, baseline_y - fs * 0.42, sfs, color, out);
            }
            if let Some(sub_node) = sub {
                emit_node(sub_node, sx, baseline_y + fs * 0.24, sfs, color, out);
            }
        }
        MathNode::UnderOver { base, under, over } => {
            let bm = measure(base, fs);
            let sfs = (fs * 0.68).max(9.0);
            let um = under.as_ref().map(|n| measure(n, sfs));
            let om = over.as_ref().map(|n| measure(n, sfs));
            let total_w = bm
                .width
                .max(um.map(|m| m.width).unwrap_or(0.0))
                .max(om.map(|m| m.width).unwrap_or(0.0));
            let gap = fs * 0.10;

            emit_node(base, x + (total_w - bm.width) * 0.5, baseline_y, fs, color, out);
            if let (Some(on), Some(om)) = (over, om) {
                emit_node(
                    on,
                    x + (total_w - om.width) * 0.5,
                    baseline_y - bm.ascent - gap - om.descent,
                    sfs,
                    color,
                    out,
                );
            }
            if let (Some(un), Some(um)) = (under, um) {
                emit_node(
                    un,
                    x + (total_w - um.width) * 0.5,
                    baseline_y + bm.descent + gap + um.ascent,
                    sfs,
                    color,
                    out,
                );
            }
        }
        MathNode::Fenced { open, close, inner } => {
            let im = measure(inner, fs);
            let open_w = if open.is_empty() { 0.0 } else { fs * 0.42 };
            let delim_h = im.height();
            let scale_y = (delim_h / fs).clamp(1.0, 3.2);
            let mid_y = baseline_y - im.ascent + delim_h * 0.5;
            if !open.is_empty() {
                let _ = write!(
                    out,
                    r#"<text x="{x:.1}" y="{:.1}" fill="{color}" font-family="serif" font-size="{fs:.1}" transform="translate({x:.1},{mid_y:.1}) scale(1,{scale_y:.2}) translate({:.1},{:.1})">{}</text>"#,
                    mid_y + fs * 0.30,
                    -x,
                    -mid_y,
                    xml_escape(open),
                );
            }
            emit_node(inner, x + open_w, baseline_y, fs, color, out);
            if !close.is_empty() {
                let cx = x + open_w + im.width;
                let _ = write!(
                    out,
                    r#"<text x="{cx:.1}" y="{:.1}" fill="{color}" font-family="serif" font-size="{fs:.1}" transform="translate({cx:.1},{mid_y:.1}) scale(1,{scale_y:.2}) translate({:.1},{:.1})">{}</text>"#,
                    mid_y + fs * 0.30,
                    -cx,
                    -mid_y,
                    xml_escape(close),
                );
            }
        }
        MathNode::Matrix(rows) => {
            if rows.is_empty() {
                return;
            }
            let cfs = fs * 0.9;
            let num_cols = rows.iter().map(|r| r.len()).max().unwrap_or(0);
            let mut col_w = vec![0.0f32; num_cols];
            let mut row_metrics = Vec::with_capacity(rows.len());
            let row_gap = fs * 0.28;
            let col_gap = fs * 0.55;
            let mut total_h = 0.0f32;
            for (r_idx, row) in rows.iter().enumerate() {
                let mut max_a = cfs * 0.75;
                let mut max_d = cfs * 0.25;
                for (c_idx, cell) in row.iter().enumerate() {
                    let cm = measure(cell, cfs);
                    col_w[c_idx] = col_w[c_idx].max(cm.width);
                    max_a = max_a.max(cm.ascent);
                    max_d = max_d.max(cm.descent);
                }
                row_metrics.push((max_a, max_d));
                total_h += max_a + max_d;
                if r_idx + 1 < rows.len() {
                    total_h += row_gap;
                }
            }
            let mut cur_y = baseline_y - (total_h * 0.5 + fs * 0.25);
            for (r_idx, row) in rows.iter().enumerate() {
                let (ra, rd) = row_metrics[r_idx];
                let row_base = cur_y + ra;
                let mut cur_x = x;
                for (c_idx, cell) in row.iter().enumerate() {
                    let cm = measure(cell, cfs);
                    emit_node(
                        cell,
                        cur_x + (col_w[c_idx] - cm.width) * 0.5,
                        row_base,
                        cfs,
                        color,
                        out,
                    );
                    cur_x += col_w[c_idx] + col_gap;
                }
                cur_y += ra + rd + row_gap;
            }
        }
    }
}

// =============================================================================
// Presentation MathML Parser (V1)
// =============================================================================

#[derive(Debug)]
struct XmlElem {
    tag: String,
    attrs: Vec<(String, String)>,
    text: String,
    children: Vec<XmlElem>,
}

fn parse_mathml(xml: &str) -> MathNode {
    let mut reader = XmlReader::from_str(xml);
    let mut buf = Vec::new();
    let mut stack: Vec<XmlElem> = Vec::new();
    let mut root: Option<XmlElem> = None;

    loop {
        match reader.read_event_into(&mut buf) {
            Ok(Event::Start(ref e)) => {
                let tag = local_tag(e.name().as_ref());
                let mut attrs = Vec::new();
                for a in e.attributes().flatten() {
                    let k = local_tag(a.key.as_ref());
                    let v = a.unescape_value().map(|c| c.into_owned()).unwrap_or_default();
                    attrs.push((k, v));
                }
                stack.push(XmlElem {
                    tag,
                    attrs,
                    text: String::new(),
                    children: Vec::new(),
                });
            }
            Ok(Event::Empty(ref e)) => {
                let tag = local_tag(e.name().as_ref());
                let elem = XmlElem {
                    tag,
                    attrs: Vec::new(),
                    text: String::new(),
                    children: Vec::new(),
                };
                if let Some(parent) = stack.last_mut() {
                    parent.children.push(elem);
                } else {
                    root = Some(elem);
                }
            }
            Ok(Event::Text(e)) => {
                if let Some(cur) = stack.last_mut() {
                    if let Ok(t) = e.unescape() {
                        cur.text.push_str(&t);
                    }
                }
            }
            Ok(Event::End(_)) => {
                if let Some(done) = stack.pop() {
                    if let Some(parent) = stack.last_mut() {
                        parent.children.push(done);
                    } else {
                        root = Some(done);
                    }
                }
            }
            Ok(Event::Eof) | Err(_) => break,
            _ => {}
        }
        buf.clear();
    }

    match root {
        Some(el) => mathml_elem_to_node(&el),
        None => MathNode::Text {
            text: xml.trim().to_string(),
            italic: false,
            bold: false,
        },
    }
}

fn local_tag(raw: &[u8]) -> String {
    let s = std::str::from_utf8(raw).unwrap_or("");
    let local = match s.rfind(':') {
        Some(idx) => &s[idx + 1..],
        None => s,
    };
    local.to_ascii_lowercase()
}

fn mathml_elem_to_node(el: &XmlElem) -> MathNode {
    let attr = |name: &str| -> Option<&str> {
        el.attrs
            .iter()
            .find(|(k, _)| k == name)
            .map(|(_, v)| v.as_str())
    };
    match el.tag.as_str() {
        "mi" => {
            let t = el.text.trim().to_string();
            let italic = t.chars().count() == 1 && attr("mathvariant") != Some("normal");
            MathNode::Text {
                text: t,
                italic,
                bold: attr("mathvariant") == Some("bold"),
            }
        }
        "mn" | "mtext" => MathNode::Text {
            text: el.text.trim().to_string(),
            italic: false,
            bold: attr("mathvariant") == Some("bold"),
        },
        "mo" => {
            let t = el.text.trim();
            let spaced = if matches!(t, "+" | "-" | "−" | "=" | "<" | ">" | "≤" | "≥" | "≠" | "≈" | "×" | "÷" | "±" | "→" | "⇒") {
                format!(" {t} ")
            } else {
                t.to_string()
            };
            MathNode::Text {
                text: spaced,
                italic: false,
                bold: false,
            }
        }
        "mspace" => MathNode::Space(0.35),
        "mfrac" if el.children.len() >= 2 => MathNode::Frac {
            num: Box::new(mathml_elem_to_node(&el.children[0])),
            den: Box::new(mathml_elem_to_node(&el.children[1])),
        },
        "msqrt" => MathNode::Sqrt {
            index: None,
            body: Box::new(MathNode::Row(
                el.children.iter().map(mathml_elem_to_node).collect(),
            )),
        },
        "mroot" if el.children.len() >= 2 => MathNode::Sqrt {
            body: Box::new(mathml_elem_to_node(&el.children[0])),
            index: Some(Box::new(mathml_elem_to_node(&el.children[1]))),
        },
        "msub" if el.children.len() >= 2 => MathNode::SubSup {
            base: Box::new(mathml_elem_to_node(&el.children[0])),
            sub: Some(Box::new(mathml_elem_to_node(&el.children[1]))),
            sup: None,
        },
        "msup" if el.children.len() >= 2 => MathNode::SubSup {
            base: Box::new(mathml_elem_to_node(&el.children[0])),
            sub: None,
            sup: Some(Box::new(mathml_elem_to_node(&el.children[1]))),
        },
        "msubsup" if el.children.len() >= 3 => MathNode::SubSup {
            base: Box::new(mathml_elem_to_node(&el.children[0])),
            sub: Some(Box::new(mathml_elem_to_node(&el.children[1]))),
            sup: Some(Box::new(mathml_elem_to_node(&el.children[2]))),
        },
        "munder" if el.children.len() >= 2 => MathNode::UnderOver {
            base: Box::new(mathml_elem_to_node(&el.children[0])),
            under: Some(Box::new(mathml_elem_to_node(&el.children[1]))),
            over: None,
        },
        "mover" if el.children.len() >= 2 => MathNode::UnderOver {
            base: Box::new(mathml_elem_to_node(&el.children[0])),
            under: None,
            over: Some(Box::new(mathml_elem_to_node(&el.children[1]))),
        },
        "munderover" if el.children.len() >= 3 => MathNode::UnderOver {
            base: Box::new(mathml_elem_to_node(&el.children[0])),
            under: Some(Box::new(mathml_elem_to_node(&el.children[1]))),
            over: Some(Box::new(mathml_elem_to_node(&el.children[2]))),
        },
        "mfenced" => {
            let open = attr("open").unwrap_or("(").to_string();
            let close = attr("close").unwrap_or(")").to_string();
            let inner = MathNode::Row(el.children.iter().map(mathml_elem_to_node).collect());
            MathNode::Fenced {
                open,
                close,
                inner: Box::new(inner),
            }
        }
        "mtable" => {
            let mut rows = Vec::new();
            for tr in &el.children {
                if tr.tag == "mtr" || tr.tag == "mlabeledtr" {
                    let cells = tr
                        .children
                        .iter()
                        .filter(|c| c.tag == "mtd")
                        .map(mathml_elem_to_node)
                        .collect();
                    rows.push(cells);
                }
            }
            MathNode::Matrix(rows)
        }
        "semantics" => el
            .children
            .first()
            .map(mathml_elem_to_node)
            .unwrap_or_else(|| MathNode::Row(Vec::new())),
        "annotation" | "annotation-xml" => MathNode::Space(0.0),
        _ => {
            if el.children.is_empty() && !el.text.trim().is_empty() {
                MathNode::Text {
                    text: el.text.trim().to_string(),
                    italic: false,
                    bold: false,
                }
            } else {
                MathNode::Row(el.children.iter().map(mathml_elem_to_node).collect())
            }
        }
    }
}

// =============================================================================
// LaTeX Math Parser (V1)
// =============================================================================

struct LatexParser<'a> {
    src: &'a str,
    pos: usize,
}

fn parse_latex(src: &str) -> MathNode {
    let mut p = LatexParser { src, pos: 0 };
    p.parse_seq(None)
}

impl<'a> LatexParser<'a> {
    fn peek(&self) -> Option<char> {
        self.src[self.pos..].chars().next()
    }

    fn next_char(&mut self) -> Option<char> {
        let c = self.peek()?;
        self.pos += c.len_utf8();
        Some(c)
    }

    fn skip_ws(&mut self) {
        while let Some(c) = self.peek() {
            if c.is_whitespace() {
                self.pos += c.len_utf8();
            } else {
                break;
            }
        }
    }

    fn parse_seq(&mut self, stop_char: Option<char>) -> MathNode {
        let mut items: Vec<MathNode> = Vec::new();
        while let Some(c) = self.peek() {
            if Some(c) == stop_char {
                self.next_char();
                break;
            }
            if c.is_whitespace() {
                self.skip_ws();
                continue;
            }
            if self.src[self.pos..].starts_with("\\right") {
                break;
            }
            if self.src[self.pos..].starts_with("\\end{") {
                break;
            }
            if let Some(mut atom) = self.parse_atom() {
                // Attach scripts ^ and _
                let mut sub: Option<Box<MathNode>> = None;
                let mut sup: Option<Box<MathNode>> = None;
                loop {
                    self.skip_ws();
                    match self.peek() {
                        Some('_') => {
                            self.next_char();
                            sub = Some(Box::new(self.parse_group_or_atom()));
                        }
                        Some('^') => {
                            self.next_char();
                            sup = Some(Box::new(self.parse_group_or_atom()));
                        }
                        _ => break,
                    }
                }
                if sub.is_some() || sup.is_some() {
                    let is_big_op = matches!(
                        &atom,
                        MathNode::Text { text, .. }
                        if matches!(text.trim(), "∑" | "∏" | "lim" | "⋃" | "⋂")
                    );
                    atom = if is_big_op {
                        MathNode::UnderOver {
                            base: Box::new(atom),
                            under: sub,
                            over: sup,
                        }
                    } else {
                        MathNode::SubSup {
                            base: Box::new(atom),
                            sub,
                            sup,
                        }
                    };
                }
                items.push(atom);
            }
        }
        if items.len() == 1 {
            items.pop().unwrap()
        } else {
            MathNode::Row(items)
        }
    }

    fn parse_group_or_atom(&mut self) -> MathNode {
        self.skip_ws();
        if self.peek() == Some('{') {
            self.next_char();
            self.parse_seq(Some('}'))
        } else {
            self.parse_atom().unwrap_or(MathNode::Space(0.0))
        }
    }

    fn parse_bracket_arg(&mut self) -> Option<MathNode> {
        self.skip_ws();
        if self.peek() == Some('[') {
            self.next_char();
            Some(self.parse_seq(Some(']')))
        } else {
            None
        }
    }

    fn parse_raw_group(&mut self) -> String {
        self.skip_ws();
        if self.peek() != Some('{') {
            return String::new();
        }
        self.next_char();
        let start = self.pos;
        let mut depth = 1usize;
        while let Some(c) = self.next_char() {
            if c == '{' {
                depth += 1;
            } else if c == '}' {
                depth -= 1;
                if depth == 0 {
                    return self.src[start..self.pos - 1].to_string();
                }
            }
        }
        self.src[start..].to_string()
    }

    fn parse_command_name(&mut self) -> String {
        let start = self.pos;
        if let Some(c) = self.peek() {
            if !c.is_ascii_alphabetic() {
                self.next_char();
                return self.src[start..self.pos].to_string();
            }
        }
        while let Some(c) = self.peek() {
            if c.is_ascii_alphabetic() {
                self.next_char();
            } else {
                break;
            }
        }
        self.src[start..self.pos].to_string()
    }

    fn parse_delim(&mut self) -> String {
        self.skip_ws();
        match self.peek() {
            Some('.') => {
                self.next_char();
                String::new()
            }
            Some('\\') => {
                self.next_char();
                let cmd = self.parse_command_name();
                match cmd.as_str() {
                    "{" => "{".to_string(),
                    "}" => "}".to_string(),
                    "|" => "‖".to_string(),
                    "langle" => "⟨".to_string(),
                    "rangle" => "⟩".to_string(),
                    "lfloor" => "⌊".to_string(),
                    "rfloor" => "⌋".to_string(),
                    "lceil" => "⌈".to_string(),
                    "rceil" => "⌉".to_string(),
                    other => other.to_string(),
                }
            }
            Some(c) => {
                self.next_char();
                c.to_string()
            }
            None => String::new(),
        }
    }

    fn parse_atom(&mut self) -> Option<MathNode> {
        self.skip_ws();
        let c = self.peek()?;
        match c {
            '{' => {
                self.next_char();
                Some(self.parse_seq(Some('}')))
            }
            '\\' => {
                self.next_char();
                let cmd = self.parse_command_name();
                Some(self.handle_command(&cmd))
            }
            '+' | '-' | '=' | '<' | '>' => {
                self.next_char();
                let sym = if c == '-' { "−" } else { &self.src[self.pos - 1..self.pos] };
                Some(MathNode::Text {
                    text: format!(" {sym} "),
                    italic: false,
                    bold: false,
                })
            }
            c if c.is_ascii_digit() => {
                let start = self.pos;
                while let Some(d) = self.peek() {
                    if d.is_ascii_digit() || d == '.' {
                        self.next_char();
                    } else {
                        break;
                    }
                }
                Some(MathNode::Text {
                    text: self.src[start..self.pos].to_string(),
                    italic: false,
                    bold: false,
                })
            }
            c if c.is_ascii_alphabetic() => {
                self.next_char();
                Some(MathNode::Text {
                    text: c.to_string(),
                    italic: true,
                    bold: false,
                })
            }
            _ => {
                self.next_char();
                Some(MathNode::Text {
                    text: c.to_string(),
                    italic: false,
                    bold: false,
                })
            }
        }
    }

    fn handle_command(&mut self, cmd: &str) -> MathNode {
        match cmd {
            "frac" | "dfrac" | "tfrac" => {
                let num = self.parse_group_or_atom();
                let den = self.parse_group_or_atom();
                MathNode::Frac {
                    num: Box::new(num),
                    den: Box::new(den),
                }
            }
            "sqrt" => {
                let index = self.parse_bracket_arg().map(Box::new);
                let body = self.parse_group_or_atom();
                MathNode::Sqrt {
                    index,
                    body: Box::new(body),
                }
            }
            "left" => {
                let open = self.parse_delim();
                let inner = self.parse_seq(None);
                let close = if self.src[self.pos..].starts_with("\\right") {
                    self.pos += "\\right".len();
                    self.parse_delim()
                } else {
                    String::new()
                };
                MathNode::Fenced {
                    open,
                    close,
                    inner: Box::new(inner),
                }
            }
            "text" | "mathrm" | "operatorname" => MathNode::Text {
                text: self.parse_raw_group(),
                italic: false,
                bold: false,
            },
            "mathbf" | "boldsymbol" | "mathbb" => MathNode::Text {
                text: self.parse_raw_group(),
                italic: false,
                bold: true,
            },
            "mathit" => MathNode::Text {
                text: self.parse_raw_group(),
                italic: true,
                bold: false,
            },
            "begin" => {
                let env = self.parse_raw_group();
                let (open, close) = match env.as_str() {
                    "pmatrix" => ("(", ")"),
                    "bmatrix" => ("[", "]"),
                    "Bmatrix" => ("{", "}"),
                    "vmatrix" => ("|", "|"),
                    "cases" => ("{", ""),
                    _ => ("", ""),
                };
                let end_marker = format!("\\end{{{env}}}");
                let body_start = self.pos;
                let body_end = self.src[self.pos..]
                    .find(&end_marker)
                    .map(|rel| self.pos + rel)
                    .unwrap_or(self.src.len());
                let raw_body = &self.src[body_start..body_end];
                self.pos = (body_end + end_marker.len()).min(self.src.len());
                let rows: Vec<Vec<MathNode>> = raw_body
                    .split("\\\\")
                    .map(|r| r.trim())
                    .filter(|r| !r.is_empty())
                    .map(|r| r.split('&').map(|c| parse_latex(c.trim())).collect())
                    .collect();
                let mat = MathNode::Matrix(rows);
                if open.is_empty() && close.is_empty() {
                    mat
                } else {
                    MathNode::Fenced {
                        open: open.to_string(),
                        close: close.to_string(),
                        inner: Box::new(mat),
                    }
                }
            }
            "," | "thinspace" => MathNode::Space(0.2),
            ";" | "medspace" => MathNode::Space(0.35),
            "quad" => MathNode::Space(0.8),
            "qquad" => MathNode::Space(1.4),
            " " => MathNode::Space(0.3),
            _ => {
                if let Some((sym, spaced, italic)) = latex_symbol(cmd) {
                    MathNode::Text {
                        text: if spaced {
                            format!(" {sym} ")
                        } else {
                            sym.to_string()
                        },
                        italic,
                        bold: false,
                    }
                } else {
                    MathNode::Text {
                        text: cmd.to_string(),
                        italic: false,
                        bold: false,
                    }
                }
            }
        }
    }
}

fn latex_symbol(cmd: &str) -> Option<(&'static str, bool, bool)> {
    // (unicode, spaced, italic)
    let entry = match cmd {
        // Greek lowercase
        "alpha" => ("α", false, true),
        "beta" => ("β", false, true),
        "gamma" => ("γ", false, true),
        "delta" => ("δ", false, true),
        "epsilon" | "varepsilon" => ("ε", false, true),
        "zeta" => ("ζ", false, true),
        "eta" => ("η", false, true),
        "theta" | "vartheta" => ("θ", false, true),
        "iota" => ("ι", false, true),
        "kappa" => ("κ", false, true),
        "lambda" => ("λ", false, true),
        "mu" => ("μ", false, true),
        "nu" => ("ν", false, true),
        "xi" => ("ξ", false, true),
        "pi" | "varpi" => ("π", false, true),
        "rho" | "varrho" => ("ρ", false, true),
        "sigma" | "varsigma" => ("σ", false, true),
        "tau" => ("τ", false, true),
        "upsilon" => ("υ", false, true),
        "phi" | "varphi" => ("φ", false, true),
        "chi" => ("χ", false, true),
        "psi" => ("ψ", false, true),
        "omega" => ("ω", false, true),
        // Greek uppercase
        "Gamma" => ("Γ", false, false),
        "Delta" => ("Δ", false, false),
        "Theta" => ("Θ", false, false),
        "Lambda" => ("Λ", false, false),
        "Xi" => ("Ξ", false, false),
        "Pi" => ("Π", false, false),
        "Sigma" => ("Σ", false, false),
        "Upsilon" => ("Υ", false, false),
        "Phi" => ("Φ", false, false),
        "Psi" => ("Ψ", false, false),
        "Omega" => ("Ω", false, false),
        // Operators & relations
        "pm" => ("±", true, false),
        "mp" => ("∓", true, false),
        "times" => ("×", true, false),
        "div" => ("÷", true, false),
        "cdot" => ("·", true, false),
        "le" | "leq" => ("≤", true, false),
        "ge" | "geq" => ("≥", true, false),
        "ne" | "neq" => ("≠", true, false),
        "approx" => ("≈", true, false),
        "equiv" => ("≡", true, false),
        "sim" => ("∼", true, false),
        "propto" => ("∝", true, false),
        "to" | "rightarrow" => ("→", true, false),
        "leftarrow" => ("←", true, false),
        "Rightarrow" | "implies" => ("⇒", true, false),
        "Leftrightarrow" | "iff" => ("⇔", true, false),
        "in" => ("∈", true, false),
        "notin" => ("∉", true, false),
        "subset" => ("⊂", true, false),
        "subseteq" => ("⊆", true, false),
        "cup" => ("∪", true, false),
        "cap" => ("∩", true, false),
        "forall" => ("∀", false, false),
        "exists" => ("∃", false, false),
        "infty" => ("∞", false, false),
        "partial" => ("∂", false, false),
        "nabla" => ("∇", false, false),
        "sum" => ("∑", false, false),
        "prod" => ("∏", false, false),
        "int" => ("∫", false, false),
        "oint" => ("∮", false, false),
        "ldots" | "dots" => ("…", false, false),
        "cdots" => ("⋯", false, false),
        "sin" => ("sin", false, false),
        "cos" => ("cos", false, false),
        "tan" => ("tan", false, false),
        "log" => ("log", false, false),
        "ln" => ("ln", false, false),
        "exp" => ("exp", false, false),
        "lim" => ("lim", false, false),
        "max" => ("max", false, false),
        "min" => ("min", false, false),
        "{" => ("{", false, false),
        "}" => ("}", false, false),
        "%" => ("%", false, false),
        _ => return None,
    };
    Some(entry)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn renders_svg_to_valid_png() {
        let svg = r#"<svg xmlns="http://www.w3.org/2000/svg" width="120" height="60" viewBox="0 0 120 60">
            <rect x="4" y="4" width="112" height="52" fill="none" stroke="currentColor" stroke-width="3"/>
            <circle cx="60" cy="30" r="18" fill="currentColor"/>
        </svg>"#;
        let png = render_svg_to_png(svg, 400, 0xFF222222).expect("resvg png");
        assert!(png.starts_with(&[0x89, b'P', b'N', b'G', 0x0D, 0x0A, 0x1A, 0x0A]));
        assert!(png.len() > 100);
    }

    #[test]
    fn small_svg_cache_normalizes_key_without_current_color_and_reuses_blob() {
        let static_svg = r##"<svg xmlns="http://www.w3.org/2000/svg" width="24" height="24"><circle cx="12" cy="12" r="10" fill="#333333"/></svg>"##;
        let k1 = small_svg_cache_key(static_svg, 64, 0xFF111111);
        let k2 = small_svg_cache_key(&format!("  {static_svg}\n"), 64, 0xFFEEEEEE);
        assert_eq!(k1, k2);
        assert_eq!(k1.effective_ink_argb, 0);

        let themed_svg = r#"<svg xmlns="http://www.w3.org/2000/svg" width="24" height="24"><circle cx="12" cy="12" r="10" fill="currentColor"/></svg>"#;
        let tk1 = small_svg_cache_key(themed_svg, 64, 0xFF111111);
        let tk2 = small_svg_cache_key(themed_svg, 64, 0xFFEEEEEE);
        assert_ne!(tk1, tk2);

        let b1 = render_svg_to_rgba_blob(static_svg, 64, 0xFF111111).expect("first render");
        let b2 = render_svg_to_rgba_blob(static_svg, 64, 0xFFEEEEEE).expect("cached render");
        assert_eq!(b1, b2);
        assert!(b1.starts_with(b"RGBA"));
    }

    #[test]
    fn renders_mathml_and_latex_to_valid_png() {
        let mathml = r#"<math display="block"><mfrac><mrow><mo>-</mo><mi>b</mi><mo>±</mo><msqrt><mrow><msup><mi>b</mi><mn>2</mn></msup><mo>-</mo><mn>4</mn><mi>a</mi><mi>c</mi></mrow></msqrt></mrow><mrow><mn>2</mn><mi>a</mi></mrow></mfrac></math>"#;
        let png1 = render_math_to_png(mathml, MathFormat::MathMl, true, 24.0, 600, 0xFF111111)
            .expect("mathml png");
        assert!(png1.starts_with(&[0x89, b'P', b'N', b'G']));

        let latex = r#"\sum_{i=1}^{n} \frac{1}{i^2} = \frac{\pi^2}{6}"#;
        let png2 = render_math_to_png(latex, MathFormat::Latex, true, 24.0, 600, 0xFFEEEEEE)
            .expect("latex png");
        assert!(png2.starts_with(&[0x89, b'P', b'N', b'G']));
    }
}
