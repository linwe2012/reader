//! Helpers for safely embedding SVG, math, and raster images into rendered pages.
//!
//! Zero extra Cargo dependencies: reuses `quick-xml`, `resvg`/`tiny-skia`, and the
//! existing `render_math_to_rgba_blob` pipeline in [`super`].

use std::borrow::Cow;
use std::fmt::Write as _;
use std::io::Cursor;

use quick_xml::events::attributes::Attribute;
use quick_xml::events::{BytesStart, Event};
use quick_xml::{Reader as XmlReader, Writer as XmlWriter};
use resvg::tiny_skia::{IntSize, Pixmap};

use crate::MathFormat;

use super::{argb_to_hex_rgb, render_math_to_rgba_blob, svg_uses_current_color};

const BASE64_TABLE: &[u8; 64] = b"ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
const PNG_MAGIC: &[u8; 8] = b"\x89PNG\r\n\x1a\n";
const MAX_EMBEDDED_SVG_BYTES: usize = 512 * 1024;
const MAX_SVG_DIMENSION: f32 = 16_384.0;

/// Standard RFC 4648 base64 encoder with `=` padding.
pub fn base64_encode(input: &[u8]) -> String {
    let mut out = String::with_capacity(input.len().div_ceil(3) * 4);
    let mut chunks = input.chunks_exact(3);
    for chunk in &mut chunks {
        let n = ((chunk[0] as u32) << 16) | ((chunk[1] as u32) << 8) | (chunk[2] as u32);
        out.push(BASE64_TABLE[((n >> 18) & 0x3F) as usize] as char);
        out.push(BASE64_TABLE[((n >> 12) & 0x3F) as usize] as char);
        out.push(BASE64_TABLE[((n >> 6) & 0x3F) as usize] as char);
        out.push(BASE64_TABLE[(n & 0x3F) as usize] as char);
    }
    match chunks.remainder() {
        [a] => {
            let n = (*a as u32) << 16;
            out.push(BASE64_TABLE[((n >> 18) & 0x3F) as usize] as char);
            out.push(BASE64_TABLE[((n >> 12) & 0x3F) as usize] as char);
            out.push('=');
            out.push('=');
        }
        [a, b] => {
            let n = ((*a as u32) << 16) | ((*b as u32) << 8);
            out.push(BASE64_TABLE[((n >> 18) & 0x3F) as usize] as char);
            out.push(BASE64_TABLE[((n >> 12) & 0x3F) as usize] as char);
            out.push(BASE64_TABLE[((n >> 6) & 0x3F) as usize] as char);
            out.push('=');
        }
        _ => {}
    }
    out
}

/// Encodes raw RGBA8888 (premultiplied) pixel data into a `data:image/png;base64,...` URI
/// using `tiny_skia::Pixmap::encode_png`.
pub fn encode_png_data_uri(rgba: &[u8], w: u32, h: u32) -> Option<String> {
    if w == 0 || h == 0 {
        return None;
    }
    let expected = (w as usize).checked_mul(h as usize)?.checked_mul(4)?;
    if rgba.len() != expected {
        return None;
    }
    let size = IntSize::from_wh(w, h)?;
    let pixmap = Pixmap::from_vec(rgba.to_vec(), size)?;
    let png_bytes = pixmap.encode_png().ok()?;
    Some(format!("data:image/png;base64,{}", base64_encode(&png_bytes)))
}

/// Encodes already-encoded image bytes (PNG, JPEG, WebP, GIF, SVG) into a `data:<mime>;base64,...` URI.
pub fn encode_bytes_data_uri(bytes: &[u8], mime: &str) -> Option<String> {
    if bytes.is_empty() {
        return None;
    }
    let normalized_mime = normalize_image_mime(mime)?;
    Some(format!(
        "data:{normalized_mime};base64,{}",
        base64_encode(bytes)
    ))
}

fn normalize_image_mime(mime: &str) -> Option<&'static str> {
    match mime.trim().to_ascii_lowercase().as_str() {
        "image/png" => Some("image/png"),
        "image/jpeg" | "image/jpg" => Some("image/jpeg"),
        "image/webp" => Some("image/webp"),
        "image/gif" => Some("image/gif"),
        "image/svg+xml" => Some("image/svg+xml"),
        _ => None,
    }
}

/// Returns `true` when `bytes` begins with the 8-byte PNG signature.
pub fn is_png_bytes(bytes: &[u8]) -> bool {
    bytes.len() >= PNG_MAGIC.len() && &bytes[..PNG_MAGIC.len()] == PNG_MAGIC
}

/// Probes natural `(width_px, height_px)` directly from PNG, GIF, JPEG, or WebP header bytes
/// without performing a full image decode. Returns `None` on unknown or truncated data.
pub fn probe_image_dimensions(bytes: &[u8]) -> Option<(u32, u32)> {
    if bytes.len() >= 24 && is_png_bytes(bytes) && &bytes[12..16] == b"IHDR" {
        let w = u32::from_be_bytes([bytes[16], bytes[17], bytes[18], bytes[19]]);
        let h = u32::from_be_bytes([bytes[20], bytes[21], bytes[22], bytes[23]]);
        return (w > 0 && h > 0).then_some((w, h));
    }
    if bytes.len() >= 10 && (&bytes[0..6] == b"GIF87a" || &bytes[0..6] == b"GIF89a") {
        let w = u16::from_le_bytes([bytes[6], bytes[7]]) as u32;
        let h = u16::from_le_bytes([bytes[8], bytes[9]]) as u32;
        return (w > 0 && h > 0).then_some((w, h));
    }
    if bytes.len() >= 30 && &bytes[0..4] == b"RIFF" && &bytes[8..12] == b"WEBP" {
        match &bytes[12..16] {
            b"VP8X" => {
                let w = 1 + (bytes[24] as u32 | ((bytes[25] as u32) << 8) | ((bytes[26] as u32) << 16));
                let h = 1 + (bytes[27] as u32 | ((bytes[28] as u32) << 8) | ((bytes[29] as u32) << 16));
                return (w > 0 && h > 0).then_some((w, h));
            }
            b"VP8L" if bytes.len() >= 25 && bytes[20] == 0x2F => {
                let b1 = bytes[21] as u32;
                let b2 = bytes[22] as u32;
                let b3 = bytes[23] as u32;
                let b4 = bytes[24] as u32;
                let w = 1 + (b1 | ((b2 & 0x3F) << 8));
                let h = 1 + (((b2 >> 6) | (b3 << 2) | ((b4 & 0x0F) << 10)));
                return (w > 0 && h > 0).then_some((w, h));
            }
            b"VP8 " if bytes.len() >= 30 && bytes[23..26] == [0x9D, 0x01, 0x2A] => {
                let w = (u16::from_le_bytes([bytes[26], bytes[27]]) & 0x3FFF) as u32;
                let h = (u16::from_le_bytes([bytes[28], bytes[29]]) & 0x3FFF) as u32;
                return (w > 0 && h > 0).then_some((w, h));
            }
            _ => return None,
        }
    }
    if bytes.len() >= 4 && bytes[0] == 0xFF && bytes[1] == 0xD8 {
        let mut i = 2usize;
        while i + 3 < bytes.len() {
            if bytes[i] != 0xFF {
                i += 1;
                continue;
            }
            while i < bytes.len() && bytes[i] == 0xFF {
                i += 1;
            }
            if i >= bytes.len() {
                break;
            }
            let marker = bytes[i];
            i += 1;
            if marker == 0xD9 || marker == 0xDA {
                break;
            }
            if marker == 0x01 || (0xD0..=0xD7).contains(&marker) {
                continue;
            }
            if i + 2 > bytes.len() {
                break;
            }
            let seg_len = u16::from_be_bytes([bytes[i], bytes[i + 1]]) as usize;
            if seg_len < 2 || i + seg_len > bytes.len() {
                break;
            }
            if (0xC0..=0xCF).contains(&marker) && !matches!(marker, 0xC4 | 0xC8 | 0xCC) && seg_len >= 7 {
                let h = u16::from_be_bytes([bytes[i + 3], bytes[i + 4]]) as u32;
                let w = u16::from_be_bytes([bytes[i + 5], bytes[i + 6]]) as u32;
                return (w > 0 && h > 0).then_some((w, h));
            }
            i += seg_len;
        }
    }
    None
}

/// Replaces `currentColor` / `currentcolor` occurrences with `#RRGGBB` derived from `ink_argb`.
pub fn apply_svg_ink_color(svg_xml: &str, ink_argb: u32) -> Cow<'_, str> {
    if svg_uses_current_color(svg_xml) {
        let hex = argb_to_hex_rgb(ink_argb);
        Cow::Owned(
            svg_xml
                .replace("currentColor", &hex)
                .replace("currentcolor", &hex),
        )
    } else {
        Cow::Borrowed(svg_xml)
    }
}

/// Unpacks a `"RGBA" + w(le) + h(le) + pixels` blob produced by [`render_math_to_rgba_blob`]
/// into a `tiny_skia::Pixmap`.
pub fn unpack_rgba_blob_to_pixmap(blob: &[u8]) -> Option<Pixmap> {
    if blob.len() < 12 || &blob[0..4] != b"RGBA" {
        return None;
    }
    let w = u32::from_le_bytes([blob[4], blob[5], blob[6], blob[7]]);
    let h = u32::from_le_bytes([blob[8], blob[9], blob[10], blob[11]]);
    let expected = (w as usize).checked_mul(h as usize)?.checked_mul(4)?;
    if blob.len() != 12 + expected {
        return None;
    }
    let size = IntSize::from_wh(w, h)?;
    Pixmap::from_vec(blob[12..].to_vec(), size)
}

/// Renders a MathML or LaTeX expression into a premultiplied RGBA `Pixmap` by reusing
/// [`render_math_to_rgba_blob`].
pub fn render_math_to_pixmap(
    source: &str,
    format: MathFormat,
    display: bool,
    font_size_px: f32,
    max_width_px: u32,
    ink_argb: u32,
) -> Option<Pixmap> {
    let trimmed = source.trim();
    if trimmed.is_empty() {
        return None;
    }
    let blob = std::panic::catch_unwind(|| {
        render_math_to_rgba_blob(
            trimmed,
            format,
            display,
            font_size_px,
            max_width_px,
            ink_argb,
        )
    })
    .ok()?
    .ok()?;
    unpack_rgba_blob_to_pixmap(&blob)
}

/// Renders a MathML or LaTeX expression into a PNG data URI `<image .../>` SVG fragment and
/// returns `(svg_fragment, width_px, height_px)`.
pub fn render_math_svg_fragment(
    source: &str,
    format: MathFormat,
    display: bool,
    font_size_px: f32,
    ink_argb: u32,
) -> Option<(String, f32, f32)> {
    let max_width_px = (font_size_px.max(12.0) * 32.0).round().clamp(128.0, 2048.0) as u32;
    let pixmap = render_math_to_pixmap(source, format, display, font_size_px, max_width_px, ink_argb)?;
    let w = pixmap.width();
    let h = pixmap.height();
    let data_uri = encode_png_data_uri(pixmap.data(), w, h)?;
    let wf = w as f32;
    let hf = h as f32;
    let mut frag = String::with_capacity(data_uri.len() + 96);
    let _ = write!(
        frag,
        r#"<image x="0" y="0" width="{wf:.2}" height="{hf:.2}" href="{data_uri}" preserveAspectRatio="xMidYMid meet"/>"#
    );
    Some((frag, wf, hf))
}

/// Strips XML prolog, DOCTYPE, comments, processing instructions, `<script>`, `<foreignObject>`,
/// inline event handlers (`on*`), and unsafe `javascript:`/`vbscript:`/`data:text/html` links.
///
/// Parses `viewBox` / `width` / `height` from the root `<svg>` element and returns
/// `(sanitized_svg_xml, natural_width, natural_height)`.
///
/// Returns `None` if the input is empty, malformed XML, missing a root `<svg>`, or has no
/// drawable children remaining after sanitization.
pub fn sanitize_embedded_svg(svg_xml: &str) -> Option<(String, f32, f32)> {
    let trimmed = svg_xml.trim();
    if trimmed.is_empty() || trimmed.len() > MAX_EMBEDDED_SVG_BYTES {
        return None;
    }

    let mut reader = XmlReader::from_str(trimmed);
    reader.config_mut().trim_text(false);

    let mut writer = XmlWriter::new(Cursor::new(Vec::<u8>::with_capacity(trimmed.len())));
    let mut buf = Vec::new();

    let mut found_root_svg = false;
    let mut root_closed = false;
    let mut svg_depth = 0usize;
    let mut skip_depth = 0usize;
    let mut has_drawable_child = false;

    let mut root_view_box: Option<[f32; 4]> = None;
    let mut root_w: Option<f32> = None;
    let mut root_h: Option<f32> = None;
    let mut root_has_xmlns = false;
    let mut root_attrs: Vec<(Vec<u8>, Vec<u8>)> = Vec::new();
    let mut inner_buf = Vec::<u8>::with_capacity(trimmed.len());
    let mut inner_writer = XmlWriter::new(Cursor::new(&mut inner_buf));

    loop {
        buf.clear();
        match reader.read_event_into(&mut buf) {
            Ok(Event::Eof) => break,
            Ok(Event::Decl(_))
            | Ok(Event::DocType(_))
            | Ok(Event::Comment(_))
            | Ok(Event::PI(_)) => continue,
            Ok(Event::Start(e)) => {
                let raw_name = e.name();
                let local = local_tag_name(raw_name.as_ref());

                if skip_depth > 0 {
                    skip_depth += 1;
                    continue;
                }
                if is_forbidden_svg_tag(local) {
                    skip_depth = 1;
                    continue;
                }

                if !found_root_svg {
                    if !local.eq_ignore_ascii_case(b"svg") {
                        return None;
                    }
                    found_root_svg = true;
                    svg_depth = 1;
                    collect_root_svg_attrs(
                        &e,
                        &mut root_view_box,
                        &mut root_w,
                        &mut root_h,
                        &mut root_has_xmlns,
                        &mut root_attrs,
                    )?;
                    continue;
                }

                if local.eq_ignore_ascii_case(b"svg") {
                    svg_depth += 1;
                }
                has_drawable_child = true;
                let cleaned = sanitize_element_attrs(&e)?;
                inner_writer.write_event(Event::Start(cleaned)).ok()?;
            }
            Ok(Event::Empty(e)) => {
                let raw_name = e.name();
                let local = local_tag_name(raw_name.as_ref());

                if skip_depth > 0 || is_forbidden_svg_tag(local) {
                    continue;
                }
                if !found_root_svg {
                    // Self-closing `<svg/>` has no drawable children.
                    return None;
                }
                has_drawable_child = true;
                let cleaned = sanitize_element_attrs(&e)?;
                inner_writer.write_event(Event::Empty(cleaned)).ok()?;
            }
            Ok(Event::End(e)) => {
                if skip_depth > 0 {
                    skip_depth -= 1;
                    continue;
                }
                if !found_root_svg || root_closed {
                    return None;
                }
                let end_name = e.name();
                let local = local_tag_name(end_name.as_ref());
                if local.eq_ignore_ascii_case(b"svg") {
                    svg_depth = svg_depth.saturating_sub(1);
                    if svg_depth == 0 {
                        root_closed = true;
                        continue;
                    }
                }
                inner_writer.write_event(Event::End(e.into_owned())).ok()?;
            }
            Ok(Event::Text(e)) => {
                if skip_depth > 0 || !found_root_svg || root_closed {
                    continue;
                }
                inner_writer.write_event(Event::Text(e.into_owned())).ok()?;
            }
            Ok(Event::CData(e)) => {
                if skip_depth > 0 || !found_root_svg || root_closed {
                    continue;
                }
                inner_writer.write_event(Event::CData(e.into_owned())).ok()?;
            }
            Err(_) => return None,
        }
    }

    if !found_root_svg || !root_closed || !has_drawable_child || skip_depth > 0 {
        return None;
    }

    let (nat_w, nat_h) = resolve_svg_dimensions(root_view_box, root_w, root_h);

    let mut root_start = BytesStart::new("svg");
    if !root_has_xmlns {
        root_start.push_attribute(("xmlns", "http://www.w3.org/2000/svg"));
    }
    let mut saw_view_box = false;
    for (k, v) in &root_attrs {
        if k.eq_ignore_ascii_case(b"viewBox") {
            saw_view_box = true;
        }
        root_start.push_attribute(Attribute::from((k.as_slice(), v.as_slice())));
    }
    let w_str = format!("{nat_w:.2}");
    let h_str = format!("{nat_h:.2}");
    root_start.push_attribute(("width", w_str.as_str()));
    root_start.push_attribute(("height", h_str.as_str()));
    if !saw_view_box {
        let vb = format!("0 0 {nat_w:.2} {nat_h:.2}");
        root_start.push_attribute(("viewBox", vb.as_str()));
    }

    writer.write_event(Event::Start(root_start)).ok()?;
    drop(inner_writer);
    let mut out_bytes = writer.into_inner().into_inner();
    out_bytes.extend_from_slice(&inner_buf);
    out_bytes.extend_from_slice(b"</svg>");
    let sanitized = String::from_utf8(out_bytes).ok()?;
    Some((sanitized, nat_w, nat_h))
}

fn local_tag_name(raw: &[u8]) -> &[u8] {
    match raw.iter().rposition(|&b| b == b':') {
        Some(pos) if pos + 1 < raw.len() => &raw[pos + 1..],
        _ => raw,
    }
}

fn is_forbidden_svg_tag(local: &[u8]) -> bool {
    local.eq_ignore_ascii_case(b"script") || local.eq_ignore_ascii_case(b"foreignObject")
}

fn is_unsafe_attr(key: &[u8], raw_val: &[u8]) -> bool {
    let local_key = local_tag_name(key);
    // Block inline event handlers like onclick, onload, onmouseover, etc.
    if local_key.len() > 2
        && (local_key[0] == b'o' || local_key[0] == b'O')
        && (local_key[1] == b'n' || local_key[1] == b'N')
        && local_key[2].is_ascii_alphabetic()
    {
        return true;
    }
    if local_key.eq_ignore_ascii_case(b"href") || local_key.eq_ignore_ascii_case(b"src") {
        if let Ok(val) = std::str::from_utf8(raw_val) {
            let trimmed = val.trim_start().to_ascii_lowercase();
            if trimmed.starts_with("javascript:")
                || trimmed.starts_with("vbscript:")
                || trimmed.starts_with("data:text/html")
            {
                return true;
            }
        }
    }
    false
}

fn collect_root_svg_attrs(
    e: &BytesStart<'_>,
    view_box: &mut Option<[f32; 4]>,
    width: &mut Option<f32>,
    height: &mut Option<f32>,
    has_xmlns: &mut bool,
    out_attrs: &mut Vec<(Vec<u8>, Vec<u8>)>,
) -> Option<()> {
    for attr_res in e.attributes() {
        let attr = attr_res.ok()?;
        let key = attr.key.as_ref();
        let val = attr.value.as_ref();
        if is_unsafe_attr(key, val) {
            continue;
        }
        // Skip root positioning & dimensions; we emit clean normalized width/height/viewBox.
        if key.eq_ignore_ascii_case(b"x")
            || key.eq_ignore_ascii_case(b"y")
            || key.eq_ignore_ascii_case(b"width")
            || key.eq_ignore_ascii_case(b"height")
        {
            if key.eq_ignore_ascii_case(b"width") {
                if let Ok(s) = attr.unescape_value() {
                    *width = parse_svg_length(&s);
                }
            } else if key.eq_ignore_ascii_case(b"height") {
                if let Ok(s) = attr.unescape_value() {
                    *height = parse_svg_length(&s);
                }
            }
            continue;
        }
        if key.eq_ignore_ascii_case(b"xmlns") {
            *has_xmlns = true;
        }
        if key.eq_ignore_ascii_case(b"viewBox") {
            if let Ok(s) = attr.unescape_value() {
                *view_box = parse_view_box(&s);
            }
            if view_box.is_none() {
                continue;
            }
        }
        out_attrs.push((key.to_vec(), val.to_vec()));
    }
    Some(())
}

fn sanitize_element_attrs(e: &BytesStart<'_>) -> Option<BytesStart<'static>> {
    let mut cleaned = BytesStart::new(std::str::from_utf8(e.name().as_ref()).ok()?.to_string());
    for attr_res in e.attributes() {
        let attr = attr_res.ok()?;
        let key = attr.key.as_ref();
        let val = attr.value.as_ref();
        if is_unsafe_attr(key, val) {
            continue;
        }
        cleaned.push_attribute(Attribute::from((key, val)));
    }
    Some(cleaned.into_owned())
}

fn parse_view_box(raw: &str) -> Option<[f32; 4]> {
    let mut nums = raw
        .split(|c: char| c.is_ascii_whitespace() || c == ',')
        .filter(|s| !s.is_empty());
    let x: f32 = nums.next()?.parse().ok()?;
    let y: f32 = nums.next()?.parse().ok()?;
    let w: f32 = nums.next()?.parse().ok()?;
    let h: f32 = nums.next()?.parse().ok()?;
    if nums.next().is_some() {
        return None;
    }
    if x.is_finite()
        && y.is_finite()
        && w.is_finite()
        && h.is_finite()
        && w > 0.0
        && h > 0.0
        && w <= MAX_SVG_DIMENSION
        && h <= MAX_SVG_DIMENSION
    {
        Some([x, y, w, h])
    } else {
        None
    }
}

fn parse_svg_length(raw: &str) -> Option<f32> {
    let s = raw.trim();
    if s.is_empty() || s.ends_with('%') {
        return None;
    }
    let split_idx = s
        .find(|c: char| !(c.is_ascii_digit() || c == '.' || c == '+' || c == '-' || c == 'e' || c == 'E'))
        .unwrap_or(s.len());
    if split_idx == 0 {
        return None;
    }
    let num: f32 = s[..split_idx].parse().ok()?;
    let unit = s[split_idx..].trim().to_ascii_lowercase();
    let px = match unit.as_str() {
        "" | "px" => num,
        "pt" => num * (96.0 / 72.0),
        "pc" => num * 16.0,
        "in" => num * 96.0,
        "cm" => num * (96.0 / 2.54),
        "mm" => num * (96.0 / 25.4),
        "em" | "rem" => num * 16.0,
        _ => return None,
    };
    if px.is_finite() && px > 0.0 && px <= MAX_SVG_DIMENSION {
        Some(px)
    } else {
        None
    }
}

fn resolve_svg_dimensions(
    view_box: Option<[f32; 4]>,
    width: Option<f32>,
    height: Option<f32>,
) -> (f32, f32) {
    match (view_box, width, height) {
        (Some([_, _, vb_w, vb_h]), Some(w), Some(h)) => {
            if w > 0.0 && h > 0.0 {
                (w, h)
            } else {
                (vb_w, vb_h)
            }
        }
        (Some([_, _, vb_w, vb_h]), Some(w), None) => (w, (w * vb_h / vb_w).max(1.0)),
        (Some([_, _, vb_w, vb_h]), None, Some(h)) => ((h * vb_w / vb_h).max(1.0), h),
        (Some([_, _, vb_w, vb_h]), None, None) => (vb_w, vb_h),
        (None, Some(w), Some(h)) => (w, h),
        (None, Some(w), None) => (w, w),
        (None, None, Some(h)) => (h, h),
        (None, None, None) => (100.0, 100.0),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn base64_encode_matches_rfc4648_vectors() {
        assert_eq!(base64_encode(b""), "");
        assert_eq!(base64_encode(b"f"), "Zg==");
        assert_eq!(base64_encode(b"fo"), "Zm8=");
        assert_eq!(base64_encode(b"foo"), "Zm9v");
        assert_eq!(base64_encode(b"foobar"), "Zm9vYmFy");
    }

    #[test]
    fn sanitize_embedded_svg_strips_scripts_prolog_and_event_handlers() {
        let dirty = r##"<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE svg PUBLIC "-//W3C//DTD SVG 1.1//EN" "http://www.w3.org/Graphics/SVG/1.1/DTD/svg11.dtd">
<!-- comment -->
<svg viewBox="0 0 120 60" onload="alert(1)">
  <script type="text/javascript">alert("xss")</script>
  <foreignObject width="10" height="10"><div>hi</div></foreignObject>
  <rect x="5" y="5" width="110" height="50" fill="#2288CC" onclick="bad()"/>
  <a href="javascript:alert(2)"><circle cx="60" cy="30" r="10" fill="#FFFFFF"/></a>
</svg>"##;
        let (clean, w, h) = sanitize_embedded_svg(dirty).expect("sanitized svg");
        assert_eq!((w, h), (120.0, 60.0));
        assert!(!clean.contains("<?xml"));
        assert!(!clean.contains("DOCTYPE"));
        assert!(!clean.contains("<!--"));
        assert!(!clean.contains("<script"));
        assert!(!clean.contains("alert("));
        assert!(!clean.contains("foreignObject"));
        assert!(!clean.contains("onload"));
        assert!(!clean.contains("onclick"));
        assert!(!clean.contains("javascript:"));
        assert!(clean.contains("xmlns=\"http://www.w3.org/2000/svg\""));
        assert!(clean.contains("fill=\"#2288CC\""));
    }

    #[test]
    fn sanitize_embedded_svg_rejects_empty_and_invalid() {
        assert!(sanitize_embedded_svg("").is_none());
        assert!(sanitize_embedded_svg("<svg></svg>").is_none());
        assert!(sanitize_embedded_svg("<svg/>").is_none());
        assert!(sanitize_embedded_svg("<svg><script>x()</script></svg>").is_none());
        assert!(sanitize_embedded_svg("<div>not svg</div>").is_none());
        assert!(sanitize_embedded_svg("<svg><rect").is_none());
    }

    #[test]
    fn encode_png_data_uri_produces_valid_uri() {
        let rgba = vec![
            0xFF, 0x00, 0x00, 0xFF, 0x00, 0xFF, 0x00, 0xFF, 0x00, 0x00, 0xFF, 0xFF, 0xFF, 0xFF,
            0x00, 0xFF,
        ];
        let uri = encode_png_data_uri(&rgba, 2, 2).expect("png data uri");
        assert!(uri.starts_with("data:image/png;base64,iVBOR"));
        assert!(encode_png_data_uri(&rgba, 3, 2).is_none());
        assert!(encode_png_data_uri(&[], 0, 0).is_none());
    }

    #[test]
    fn probe_image_dimensions_parses_png_gif_jpeg_and_webp() {
        let mut png = Vec::new();
        png.extend_from_slice(PNG_MAGIC);
        png.extend_from_slice(&13u32.to_be_bytes());
        png.extend_from_slice(b"IHDR");
        png.extend_from_slice(&800u32.to_be_bytes());
        png.extend_from_slice(&1200u32.to_be_bytes());
        assert_eq!(probe_image_dimensions(&png), Some((800, 1200)));

        let mut gif = b"GIF89a".to_vec();
        gif.extend_from_slice(&320u16.to_le_bytes());
        gif.extend_from_slice(&240u16.to_le_bytes());
        assert_eq!(probe_image_dimensions(&gif), Some((320, 240)));

        let mut jpeg = vec![0xFF, 0xD8, 0xFF, 0xE0, 0x00, 0x04, 0x00, 0x00, 0xFF, 0xC0, 0x00, 0x0B, 0x08];
        jpeg.extend_from_slice(&600u16.to_be_bytes());
        jpeg.extend_from_slice(&400u16.to_be_bytes());
        jpeg.extend_from_slice(&[0x03, 0x01, 0x11, 0x00]);
        assert_eq!(probe_image_dimensions(&jpeg), Some((400, 600)));

        let mut webp = b"RIFF\x00\x00\x00\x00WEBPVP8X\x0A\x00\x00\x00\x00\x00\x00\x00".to_vec();
        // 1000-1 = 999 = 0x0003E7; 500-1 = 499 = 0x0001F3
        webp.extend_from_slice(&[0xE7, 0x03, 0x00, 0xF3, 0x01, 0x00]);
        assert_eq!(probe_image_dimensions(&webp), Some((1000, 500)));

        assert_eq!(probe_image_dimensions(&[]), None);
        assert_eq!(probe_image_dimensions(b"not an image"), None);
    }
}
