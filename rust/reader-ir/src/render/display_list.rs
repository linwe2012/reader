//! Compact binary page display-list codec (`RBDL` v1).
//!
//! Encodes a laid-out page's vector and text draw commands into a tightly packed
//! little-endian byte buffer so host renderers (e.g. Android hardware-accelerated
//! `android.graphics.Canvas` / Skia) can draw directly at 120Hz without SVG XML
//! serialization or CPU rasterization.
//!
//! Wire format (little-endian):
//! - Header (24 bytes):
//!   - `magic: [u8; 4]` = `b"RBDL"`
//!   - `version: u16` = `1`
//!   - `flags: u16` = `0` (reserved)
//!   - `width_px: f32`
//!   - `height_px: f32`
//!   - `bg_argb: u32`
//!   - `cmd_count: u32`
//! - Stream of `cmd_count` commands, each starting with `opcode: u8`:
//!   - `1` (`FillRect`): `x: f32, y: f32, w: f32, h: f32, rx: f32, argb: u32`
//!   - `2` (`StrokeLine`): `x1: f32, y1: f32, x2: f32, y2: f32, stroke_width: f32, argb: u32`
//!   - `3` (`DrawTextRun`): `x: f32, baseline_y: f32, font_size_px: f32, width_px: f32,
//!     argb: u32, style_flags: u8, font_family_len: u16, font_family_utf8, text_len: u32, text_utf8`
//!   - `4` (`DrawImageRef`): `x: f32, y: f32, w: f32, h: f32, resource_len: u32, resource_utf8`
//!   - `5` (`PushClipRect`): `x: f32, y: f32, w: f32, h: f32`
//!   - `6` (`PopClip`): (no payload)

pub const DISPLAY_LIST_MAGIC: &[u8; 4] = b"RBDL";
pub const DISPLAY_LIST_VERSION: u16 = 1;
pub const HEADER_LEN: usize = 24;

pub const OP_FILL_RECT: u8 = 1;
pub const OP_STROKE_LINE: u8 = 2;
pub const OP_DRAW_TEXT_RUN: u8 = 3;
pub const OP_DRAW_IMAGE_REF: u8 = 4;
pub const OP_PUSH_CLIP_RECT: u8 = 5;
pub const OP_POP_CLIP: u8 = 6;
pub const OP_DRAW_RUBY: u8 = 7;
pub const OP_DRAW_INLINE_BITMAP: u8 = 8;
pub const OP_DRAW_MEDIA_CARD: u8 = 9;

pub const MAX_COMMANDS: u32 = 1_000_000;
pub const MAX_CLIP_DEPTH: usize = 256;
pub const MAX_FONT_FAMILY_BYTES: usize = 1024;
pub const MAX_TEXT_BYTES: usize = 4 * 1024 * 1024;
pub const MAX_RESOURCE_PATH_BYTES: usize = 64 * 1024;
pub const MAX_INLINE_BITMAP_BYTES: usize = 16 * 1024 * 1024;

/// Bitflag style attributes for [`DisplayCommand::DrawTextRun`].
pub mod text_style_flags {
    pub const BOLD: u8 = 1 << 0;
    pub const ITALIC: u8 = 1 << 1;
    pub const UNDERLINE: u8 = 1 << 2;
    pub const STRIKE: u8 = 1 << 3;
    pub const LINK: u8 = 1 << 4;
    pub const MONOSPACE: u8 = 1 << 5;
    pub const VERTICAL: u8 = 1 << 6;
}

/// A single vector, text, image, or clipping command in a page display list.
#[derive(Debug, Clone, PartialEq)]
pub enum DisplayCommand {
    FillRect {
        x: f32,
        y: f32,
        w: f32,
        h: f32,
        rx: f32,
        argb: u32,
    },
    StrokeLine {
        x1: f32,
        y1: f32,
        x2: f32,
        y2: f32,
        stroke_width: f32,
        argb: u32,
    },
    DrawTextRun {
        x: f32,
        baseline_y: f32,
        font_size_px: f32,
        width_px: f32,
        argb: u32,
        style_flags: u8,
        font_family: String,
        text: String,
    },
    DrawImageRef {
        x: f32,
        y: f32,
        w: f32,
        h: f32,
        resource_path: String,
    },
    PushClipRect {
        x: f32,
        y: f32,
        w: f32,
        h: f32,
    },
    PopClip,
    DrawRuby {
        x: f32,
        baseline_y: f32,
        font_size_px: f32,
        width_px: f32,
        argb: u32,
        style_flags: u8,
        ruby_font_size_px: f32,
        font_family: String,
        base_text: String,
        annotation: String,
    },
    DrawInlineBitmap {
        x: f32,
        y: f32,
        w: f32,
        h: f32,
        pixel_w: u32,
        pixel_h: u32,
        rgba: Vec<u8>,
    },
    DrawMediaCard {
        x: f32,
        y: f32,
        w: f32,
        h: f32,
        media_kind: u8,
        resource_path: String,
        label: String,
    },
}

/// Decoded binary display list for a single laid-out page.
#[derive(Debug, Clone, PartialEq)]
pub struct PageDisplayList {
    pub version: u16,
    pub flags: u16,
    pub width_px: f32,
    pub height_px: f32,
    pub bg_argb: u32,
    pub commands: Vec<DisplayCommand>,
}

/// Streaming binary encoder producing an `RBDL` v1 byte buffer.
#[derive(Debug, Clone)]
pub struct DisplayListEncoder {
    buf: Vec<u8>,
    width_px: f32,
    height_px: f32,
    cmd_count: u32,
    clip_depth: usize,
    max_clip_depth_seen: usize,
    has_non_finite: bool,
    has_clip_underflow: bool,
    has_overflow: bool,
}

impl DisplayListEncoder {
    pub fn new(width_px: f32, height_px: f32, bg_argb: u32) -> Self {
        Self::with_capacity(width_px, height_px, bg_argb, 256)
    }

    pub fn with_capacity(width_px: f32, height_px: f32, bg_argb: u32, capacity: usize) -> Self {
        let mut buf = Vec::with_capacity(HEADER_LEN.saturating_add(capacity));
        buf.extend_from_slice(DISPLAY_LIST_MAGIC);
        write_u16(&mut buf, DISPLAY_LIST_VERSION);
        write_u16(&mut buf, 0); // reserved flags
        write_f32(&mut buf, width_px);
        write_f32(&mut buf, height_px);
        write_u32(&mut buf, bg_argb);
        write_u32(&mut buf, 0); // cmd_count patched in finish()

        Self {
            buf,
            width_px,
            height_px,
            cmd_count: 0,
            clip_depth: 0,
            max_clip_depth_seen: 0,
            has_non_finite: !width_px.is_finite() || !height_px.is_finite(),
            has_clip_underflow: false,
            has_overflow: false,
        }
    }

    #[inline]
    pub fn cmd_count(&self) -> u32 {
        self.cmd_count
    }

    #[inline]
    pub fn byte_len(&self) -> usize {
        self.buf.len()
    }

    #[inline]
    pub fn clip_depth(&self) -> usize {
        self.clip_depth
    }

    pub fn fill_rect(&mut self, x: f32, y: f32, w: f32, h: f32, rx: f32, argb: u32) -> &mut Self {
        if !all_finite(&[x, y, w, h, rx]) {
            self.has_non_finite = true;
        }
        self.bump_cmd_count();
        self.buf.push(OP_FILL_RECT);
        write_f32(&mut self.buf, x);
        write_f32(&mut self.buf, y);
        write_f32(&mut self.buf, w);
        write_f32(&mut self.buf, h);
        write_f32(&mut self.buf, rx);
        write_u32(&mut self.buf, argb);
        self
    }

    pub fn stroke_line(
        &mut self,
        x1: f32,
        y1: f32,
        x2: f32,
        y2: f32,
        stroke_width: f32,
        argb: u32,
    ) -> &mut Self {
        if !all_finite(&[x1, y1, x2, y2, stroke_width]) {
            self.has_non_finite = true;
        }
        self.bump_cmd_count();
        self.buf.push(OP_STROKE_LINE);
        write_f32(&mut self.buf, x1);
        write_f32(&mut self.buf, y1);
        write_f32(&mut self.buf, x2);
        write_f32(&mut self.buf, y2);
        write_f32(&mut self.buf, stroke_width);
        write_u32(&mut self.buf, argb);
        self
    }

    #[allow(clippy::too_many_arguments)]
    pub fn draw_text_run(
        &mut self,
        x: f32,
        baseline_y: f32,
        font_size_px: f32,
        width_px: f32,
        argb: u32,
        style_flags: u8,
        font_family: &str,
        text: &str,
    ) -> &mut Self {
        if !all_finite(&[x, baseline_y, font_size_px, width_px]) {
            self.has_non_finite = true;
        }
        let fam = truncate_utf8(font_family, MAX_FONT_FAMILY_BYTES);
        let txt = truncate_utf8(text, MAX_TEXT_BYTES);
        if fam.len() != font_family.len() || txt.len() != text.len() {
            self.has_overflow = true;
        }

        self.bump_cmd_count();
        self.buf.push(OP_DRAW_TEXT_RUN);
        write_f32(&mut self.buf, x);
        write_f32(&mut self.buf, baseline_y);
        write_f32(&mut self.buf, font_size_px);
        write_f32(&mut self.buf, width_px);
        write_u32(&mut self.buf, argb);
        self.buf.push(style_flags);
        write_u16(&mut self.buf, fam.len() as u16);
        self.buf.extend_from_slice(fam.as_bytes());
        write_u32(&mut self.buf, txt.len() as u32);
        self.buf.extend_from_slice(txt.as_bytes());
        self
    }

    pub fn draw_image_ref(
        &mut self,
        x: f32,
        y: f32,
        w: f32,
        h: f32,
        resource_path: &str,
    ) -> &mut Self {
        if !all_finite(&[x, y, w, h]) {
            self.has_non_finite = true;
        }
        let res = truncate_utf8(resource_path, MAX_RESOURCE_PATH_BYTES);
        if res.len() != resource_path.len() {
            self.has_overflow = true;
        }

        self.bump_cmd_count();
        self.buf.push(OP_DRAW_IMAGE_REF);
        write_f32(&mut self.buf, x);
        write_f32(&mut self.buf, y);
        write_f32(&mut self.buf, w);
        write_f32(&mut self.buf, h);
        write_u32(&mut self.buf, res.len() as u32);
        self.buf.extend_from_slice(res.as_bytes());
        self
    }

    pub fn push_clip_rect(&mut self, x: f32, y: f32, w: f32, h: f32) -> &mut Self {
        if !all_finite(&[x, y, w, h]) {
            self.has_non_finite = true;
        }
        self.clip_depth = self.clip_depth.saturating_add(1);
        if self.clip_depth > self.max_clip_depth_seen {
            self.max_clip_depth_seen = self.clip_depth;
        }
        self.bump_cmd_count();
        self.buf.push(OP_PUSH_CLIP_RECT);
        write_f32(&mut self.buf, x);
        write_f32(&mut self.buf, y);
        write_f32(&mut self.buf, w);
        write_f32(&mut self.buf, h);
        self
    }

    pub fn pop_clip(&mut self) -> &mut Self {
        if self.clip_depth == 0 {
            self.has_clip_underflow = true;
        } else {
            self.clip_depth -= 1;
        }
        self.bump_cmd_count();
        self.buf.push(OP_POP_CLIP);
        self
    }

    #[allow(clippy::too_many_arguments)]
    pub fn draw_ruby(
        &mut self,
        x: f32,
        baseline_y: f32,
        font_size_px: f32,
        width_px: f32,
        argb: u32,
        style_flags: u8,
        ruby_font_size_px: f32,
        font_family: &str,
        base_text: &str,
        annotation: &str,
    ) -> &mut Self {
        if !all_finite(&[x, baseline_y, font_size_px, width_px, ruby_font_size_px]) {
            self.has_non_finite = true;
        }
        let fam = truncate_utf8(font_family, MAX_FONT_FAMILY_BYTES);
        let base = truncate_utf8(base_text, MAX_TEXT_BYTES);
        let ann = truncate_utf8(annotation, MAX_TEXT_BYTES);
        if fam.len() != font_family.len()
            || base.len() != base_text.len()
            || ann.len() != annotation.len()
        {
            self.has_overflow = true;
        }

        self.bump_cmd_count();
        self.buf.push(OP_DRAW_RUBY);
        write_f32(&mut self.buf, x);
        write_f32(&mut self.buf, baseline_y);
        write_f32(&mut self.buf, font_size_px);
        write_f32(&mut self.buf, width_px);
        write_u32(&mut self.buf, argb);
        self.buf.push(style_flags);
        write_f32(&mut self.buf, ruby_font_size_px);
        write_u16(&mut self.buf, fam.len() as u16);
        self.buf.extend_from_slice(fam.as_bytes());
        write_u32(&mut self.buf, base.len() as u32);
        self.buf.extend_from_slice(base.as_bytes());
        write_u32(&mut self.buf, ann.len() as u32);
        self.buf.extend_from_slice(ann.as_bytes());
        self
    }

    #[allow(clippy::too_many_arguments)]
    pub fn draw_inline_bitmap(
        &mut self,
        x: f32,
        y: f32,
        w: f32,
        h: f32,
        pixel_w: u32,
        pixel_h: u32,
        rgba: &[u8],
    ) -> &mut Self {
        if !all_finite(&[x, y, w, h]) {
            self.has_non_finite = true;
        }
        let expected = (pixel_w as usize)
            .checked_mul(pixel_h as usize)
            .and_then(|px| px.checked_mul(4));
        if expected != Some(rgba.len()) || rgba.len() > MAX_INLINE_BITMAP_BYTES {
            self.has_overflow = true;
            return self;
        }

        self.bump_cmd_count();
        self.buf.push(OP_DRAW_INLINE_BITMAP);
        write_f32(&mut self.buf, x);
        write_f32(&mut self.buf, y);
        write_f32(&mut self.buf, w);
        write_f32(&mut self.buf, h);
        write_u32(&mut self.buf, pixel_w);
        write_u32(&mut self.buf, pixel_h);
        write_u32(&mut self.buf, rgba.len() as u32);
        self.buf.extend_from_slice(rgba);
        self
    }

    #[allow(clippy::too_many_arguments)]
    pub fn draw_media_card(
        &mut self,
        x: f32,
        y: f32,
        w: f32,
        h: f32,
        media_kind: u8,
        resource_path: &str,
        label: &str,
    ) -> &mut Self {
        if !all_finite(&[x, y, w, h]) {
            self.has_non_finite = true;
        }
        let res = truncate_utf8(resource_path, MAX_RESOURCE_PATH_BYTES);
        let lbl = truncate_utf8(label, MAX_TEXT_BYTES);
        if res.len() != resource_path.len() || lbl.len() != label.len() {
            self.has_overflow = true;
        }

        self.bump_cmd_count();
        self.buf.push(OP_DRAW_MEDIA_CARD);
        write_f32(&mut self.buf, x);
        write_f32(&mut self.buf, y);
        write_f32(&mut self.buf, w);
        write_f32(&mut self.buf, h);
        self.buf.push(media_kind);
        write_u32(&mut self.buf, res.len() as u32);
        self.buf.extend_from_slice(res.as_bytes());
        write_u32(&mut self.buf, lbl.len() as u32);
        self.buf.extend_from_slice(lbl.as_bytes());
        self
    }

    pub fn encode_command(&mut self, cmd: &DisplayCommand) -> &mut Self {
        match cmd {
            DisplayCommand::FillRect {
                x,
                y,
                w,
                h,
                rx,
                argb,
            } => self.fill_rect(*x, *y, *w, *h, *rx, *argb),
            DisplayCommand::StrokeLine {
                x1,
                y1,
                x2,
                y2,
                stroke_width,
                argb,
            } => self.stroke_line(*x1, *y1, *x2, *y2, *stroke_width, *argb),
            DisplayCommand::DrawTextRun {
                x,
                baseline_y,
                font_size_px,
                width_px,
                argb,
                style_flags,
                font_family,
                text,
            } => self.draw_text_run(
                *x,
                *baseline_y,
                *font_size_px,
                *width_px,
                *argb,
                *style_flags,
                font_family,
                text,
            ),
            DisplayCommand::DrawImageRef {
                x,
                y,
                w,
                h,
                resource_path,
            } => self.draw_image_ref(*x, *y, *w, *h, resource_path),
            DisplayCommand::PushClipRect { x, y, w, h } => self.push_clip_rect(*x, *y, *w, *h),
            DisplayCommand::PopClip => self.pop_clip(),
            DisplayCommand::DrawRuby {
                x,
                baseline_y,
                font_size_px,
                width_px,
                argb,
                style_flags,
                ruby_font_size_px,
                font_family,
                base_text,
                annotation,
            } => self.draw_ruby(
                *x,
                *baseline_y,
                *font_size_px,
                *width_px,
                *argb,
                *style_flags,
                *ruby_font_size_px,
                font_family,
                base_text,
                annotation,
            ),
            DisplayCommand::DrawInlineBitmap {
                x,
                y,
                w,
                h,
                pixel_w,
                pixel_h,
                rgba,
            } => self.draw_inline_bitmap(*x, *y, *w, *h, *pixel_w, *pixel_h, rgba),
            DisplayCommand::DrawMediaCard {
                x,
                y,
                w,
                h,
                media_kind,
                resource_path,
                label,
            } => self.draw_media_card(*x, *y, *w, *h, *media_kind, resource_path, label),
        }
    }

    /// Patches the command count into the header and returns the encoded buffer.
    pub fn finish(mut self) -> Vec<u8> {
        let count_bytes = self.cmd_count.to_le_bytes();
        self.buf[20..24].copy_from_slice(&count_bytes);
        self.buf
    }

    /// Validates invariants (finite coordinates, balanced clip stack, bounds)
    /// before patching the header and returning the encoded buffer.
    pub fn try_finish(self) -> Result<Vec<u8>, String> {
        if self.has_non_finite {
            return Err(format!(
                "display list contains non-finite float (viewport {}x{})",
                self.width_px, self.height_px
            ));
        }
        if self.has_overflow || self.cmd_count > MAX_COMMANDS {
            return Err("display list exceeds encoder limits".to_string());
        }
        if self.has_clip_underflow {
            return Err("PopClip without matching PushClipRect".to_string());
        }
        if self.max_clip_depth_seen > MAX_CLIP_DEPTH {
            return Err(format!(
                "clip depth {} exceeds max {}",
                self.max_clip_depth_seen, MAX_CLIP_DEPTH
            ));
        }
        if self.clip_depth != 0 {
            return Err(format!(
                "unbalanced clip stack at end of display list ({} unclosed)",
                self.clip_depth
            ));
        }
        Ok(self.finish())
    }

    fn bump_cmd_count(&mut self) {
        match self.cmd_count.checked_add(1) {
            Some(next) => self.cmd_count = next,
            None => self.has_overflow = true,
        }
    }
}

/// Encodes a complete [`PageDisplayList`] into `RBDL` v1 bytes.
pub fn encode_display_list(list: &PageDisplayList) -> Result<Vec<u8>, String> {
    if list.version != DISPLAY_LIST_VERSION {
        return Err(format!(
            "unsupported RBDL version {} (expected {})",
            list.version, DISPLAY_LIST_VERSION
        ));
    }
    let mut enc = DisplayListEncoder::with_capacity(
        list.width_px,
        list.height_px,
        list.bg_argb,
        list.commands.len().saturating_mul(24),
    );
    enc.buf[6..8].copy_from_slice(&list.flags.to_le_bytes());
    for cmd in &list.commands {
        enc.encode_command(cmd);
    }
    enc.try_finish()
}

/// Decodes and validates an `RBDL` v1 byte slice. Never panics on truncated or corrupt input.
pub fn decode_display_list(bytes: &[u8]) -> Result<PageDisplayList, String> {
    if bytes.len() < HEADER_LEN {
        return Err(format!(
            "truncated RBDL header: got {} bytes, need {}",
            bytes.len(),
            HEADER_LEN
        ));
    }
    let mut r = Reader::new(bytes);
    let magic = r.read_bytes(4)?;
    if magic != DISPLAY_LIST_MAGIC {
        return Err(format!("invalid RBDL magic: {:?}", magic));
    }
    let version = r.read_u16()?;
    if version != DISPLAY_LIST_VERSION {
        return Err(format!(
            "unsupported RBDL version {} (expected {})",
            version, DISPLAY_LIST_VERSION
        ));
    }
    let flags = r.read_u16()?;
    let width_px = r.read_finite_f32("width_px")?;
    let height_px = r.read_finite_f32("height_px")?;
    let bg_argb = r.read_u32()?;
    let cmd_count = r.read_u32()?;

    if cmd_count > MAX_COMMANDS {
        return Err(format!(
            "RBDL cmd_count {} exceeds max {}",
            cmd_count, MAX_COMMANDS
        ));
    }
    // Every command is at least 1 byte (PopClip), so cmd_count cannot exceed remaining bytes.
    if (cmd_count as usize) > r.remaining() {
        return Err(format!(
            "truncated RBDL stream: cmd_count {} exceeds remaining {} bytes",
            cmd_count,
            r.remaining()
        ));
    }

    let prealloc = (cmd_count as usize).min(4096);
    let mut commands = Vec::with_capacity(prealloc);
    let mut clip_depth: usize = 0;

    for i in 0..cmd_count {
        let opcode = r.read_u8()?;
        let cmd = match opcode {
            OP_FILL_RECT => {
                let x = r.read_finite_f32("fill_rect.x")?;
                let y = r.read_finite_f32("fill_rect.y")?;
                let w = r.read_finite_f32("fill_rect.w")?;
                let h = r.read_finite_f32("fill_rect.h")?;
                let rx = r.read_finite_f32("fill_rect.rx")?;
                let argb = r.read_u32()?;
                DisplayCommand::FillRect {
                    x,
                    y,
                    w,
                    h,
                    rx,
                    argb,
                }
            }
            OP_STROKE_LINE => {
                let x1 = r.read_finite_f32("stroke_line.x1")?;
                let y1 = r.read_finite_f32("stroke_line.y1")?;
                let x2 = r.read_finite_f32("stroke_line.x2")?;
                let y2 = r.read_finite_f32("stroke_line.y2")?;
                let stroke_width = r.read_finite_f32("stroke_line.stroke_width")?;
                let argb = r.read_u32()?;
                DisplayCommand::StrokeLine {
                    x1,
                    y1,
                    x2,
                    y2,
                    stroke_width,
                    argb,
                }
            }
            OP_DRAW_TEXT_RUN => {
                let x = r.read_finite_f32("text.x")?;
                let baseline_y = r.read_finite_f32("text.baseline_y")?;
                let font_size_px = r.read_finite_f32("text.font_size_px")?;
                let width_px = r.read_finite_f32("text.width_px")?;
                let argb = r.read_u32()?;
                let style_flags = r.read_u8()?;
                let family_len = r.read_u16()? as usize;
                if family_len > MAX_FONT_FAMILY_BYTES {
                    return Err(format!(
                        "font_family length {} exceeds max {}",
                        family_len, MAX_FONT_FAMILY_BYTES
                    ));
                }
                let font_family = r.read_utf8(family_len, "font_family")?;
                let text_len = r.read_u32()? as usize;
                if text_len > MAX_TEXT_BYTES {
                    return Err(format!(
                        "text length {} exceeds max {}",
                        text_len, MAX_TEXT_BYTES
                    ));
                }
                let text = r.read_utf8(text_len, "text")?;
                DisplayCommand::DrawTextRun {
                    x,
                    baseline_y,
                    font_size_px,
                    width_px,
                    argb,
                    style_flags,
                    font_family,
                    text,
                }
            }
            OP_DRAW_IMAGE_REF => {
                let x = r.read_finite_f32("image.x")?;
                let y = r.read_finite_f32("image.y")?;
                let w = r.read_finite_f32("image.w")?;
                let h = r.read_finite_f32("image.h")?;
                let res_len = r.read_u32()? as usize;
                if res_len > MAX_RESOURCE_PATH_BYTES {
                    return Err(format!(
                        "resource_path length {} exceeds max {}",
                        res_len, MAX_RESOURCE_PATH_BYTES
                    ));
                }
                let resource_path = r.read_utf8(res_len, "resource_path")?;
                DisplayCommand::DrawImageRef {
                    x,
                    y,
                    w,
                    h,
                    resource_path,
                }
            }
            OP_PUSH_CLIP_RECT => {
                let x = r.read_finite_f32("clip.x")?;
                let y = r.read_finite_f32("clip.y")?;
                let w = r.read_finite_f32("clip.w")?;
                let h = r.read_finite_f32("clip.h")?;
                clip_depth = clip_depth
                    .checked_add(1)
                    .ok_or_else(|| "clip depth overflow".to_string())?;
                if clip_depth > MAX_CLIP_DEPTH {
                    return Err(format!(
                        "clip depth {} exceeds max {}",
                        clip_depth, MAX_CLIP_DEPTH
                    ));
                }
                DisplayCommand::PushClipRect { x, y, w, h }
            }
            OP_POP_CLIP => {
                if clip_depth == 0 {
                    return Err(format!(
                        "PopClip without matching PushClipRect at command {}",
                        i
                    ));
                }
                clip_depth -= 1;
                DisplayCommand::PopClip
            }
            OP_DRAW_RUBY => {
                let x = r.read_finite_f32("ruby.x")?;
                let baseline_y = r.read_finite_f32("ruby.baseline_y")?;
                let font_size_px = r.read_finite_f32("ruby.font_size_px")?;
                let width_px = r.read_finite_f32("ruby.width_px")?;
                let argb = r.read_u32()?;
                let style_flags = r.read_u8()?;
                let ruby_font_size_px = r.read_finite_f32("ruby.ruby_font_size_px")?;
                let family_len = r.read_u16()? as usize;
                if family_len > MAX_FONT_FAMILY_BYTES {
                    return Err(format!(
                        "ruby font_family length {} exceeds max {}",
                        family_len, MAX_FONT_FAMILY_BYTES
                    ));
                }
                let font_family = r.read_utf8(family_len, "ruby.font_family")?;
                let base_len = r.read_u32()? as usize;
                if base_len > MAX_TEXT_BYTES {
                    return Err(format!(
                        "ruby base_text length {} exceeds max {}",
                        base_len, MAX_TEXT_BYTES
                    ));
                }
                let base_text = r.read_utf8(base_len, "ruby.base_text")?;
                let ann_len = r.read_u32()? as usize;
                if ann_len > MAX_TEXT_BYTES {
                    return Err(format!(
                        "ruby annotation length {} exceeds max {}",
                        ann_len, MAX_TEXT_BYTES
                    ));
                }
                let annotation = r.read_utf8(ann_len, "ruby.annotation")?;
                DisplayCommand::DrawRuby {
                    x,
                    baseline_y,
                    font_size_px,
                    width_px,
                    argb,
                    style_flags,
                    ruby_font_size_px,
                    font_family,
                    base_text,
                    annotation,
                }
            }
            OP_DRAW_INLINE_BITMAP => {
                let x = r.read_finite_f32("inline_bitmap.x")?;
                let y = r.read_finite_f32("inline_bitmap.y")?;
                let w = r.read_finite_f32("inline_bitmap.w")?;
                let h = r.read_finite_f32("inline_bitmap.h")?;
                let pixel_w = r.read_u32()?;
                let pixel_h = r.read_u32()?;
                let rgba_len = r.read_u32()? as usize;
                let expected = (pixel_w as usize)
                    .checked_mul(pixel_h as usize)
                    .and_then(|px| px.checked_mul(4));
                if expected != Some(rgba_len) || rgba_len > MAX_INLINE_BITMAP_BYTES {
                    return Err(format!(
                        "inline_bitmap invalid rgba size {} for {}x{}",
                        rgba_len, pixel_w, pixel_h
                    ));
                }
                let rgba = r.read_bytes(rgba_len)?.to_vec();
                DisplayCommand::DrawInlineBitmap {
                    x,
                    y,
                    w,
                    h,
                    pixel_w,
                    pixel_h,
                    rgba,
                }
            }
            OP_DRAW_MEDIA_CARD => {
                let x = r.read_finite_f32("media_card.x")?;
                let y = r.read_finite_f32("media_card.y")?;
                let w = r.read_finite_f32("media_card.w")?;
                let h = r.read_finite_f32("media_card.h")?;
                let media_kind = r.read_u8()?;
                let res_len = r.read_u32()? as usize;
                if res_len > MAX_RESOURCE_PATH_BYTES {
                    return Err(format!(
                        "media_card resource_path length {} exceeds max {}",
                        res_len, MAX_RESOURCE_PATH_BYTES
                    ));
                }
                let resource_path = r.read_utf8(res_len, "media_card.resource_path")?;
                let label_len = r.read_u32()? as usize;
                if label_len > MAX_TEXT_BYTES {
                    return Err(format!(
                        "media_card label length {} exceeds max {}",
                        label_len, MAX_TEXT_BYTES
                    ));
                }
                let label = r.read_utf8(label_len, "media_card.label")?;
                DisplayCommand::DrawMediaCard {
                    x,
                    y,
                    w,
                    h,
                    media_kind,
                    resource_path,
                    label,
                }
            }
            other => {
                return Err(format!(
                    "unknown RBDL opcode {} at command {}",
                    other, i
                ));
            }
        };
        commands.push(cmd);
    }

    if clip_depth != 0 {
        return Err(format!(
            "unbalanced clip stack: {} unclosed PushClipRect command(s)",
            clip_depth
        ));
    }
    if r.remaining() != 0 {
        return Err(format!(
            "trailing bytes in RBDL stream: {} unexpected byte(s)",
            r.remaining()
        ));
    }

    Ok(PageDisplayList {
        version,
        flags,
        width_px,
        height_px,
        bg_argb,
        commands,
    })
}

// ---------------------------------------------------------------------------
// Internal helpers
// ---------------------------------------------------------------------------

#[inline]
fn write_u16(out: &mut Vec<u8>, v: u16) {
    out.extend_from_slice(&v.to_le_bytes());
}

#[inline]
fn write_u32(out: &mut Vec<u8>, v: u32) {
    out.extend_from_slice(&v.to_le_bytes());
}

#[inline]
fn write_f32(out: &mut Vec<u8>, v: f32) {
    out.extend_from_slice(&v.to_le_bytes());
}

#[inline]
fn all_finite(values: &[f32]) -> bool {
    values.iter().all(|v| v.is_finite())
}

fn truncate_utf8(s: &str, max_bytes: usize) -> &str {
    if s.len() <= max_bytes {
        return s;
    }
    let mut end = max_bytes;
    while end > 0 && !s.is_char_boundary(end) {
        end -= 1;
    }
    &s[..end]
}

struct Reader<'a> {
    data: &'a [u8],
    pos: usize,
}

impl<'a> Reader<'a> {
    fn new(data: &'a [u8]) -> Self {
        Self { data, pos: 0 }
    }

    #[inline]
    fn remaining(&self) -> usize {
        self.data.len().saturating_sub(self.pos)
    }

    fn read_bytes(&mut self, len: usize) -> Result<&'a [u8], String> {
        let end = self
            .pos
            .checked_add(len)
            .ok_or_else(|| "RBDL offset overflow".to_string())?;
        if end > self.data.len() {
            return Err(format!(
                "unexpected EOF in RBDL stream at offset {} (need {} bytes, have {})",
                self.pos,
                len,
                self.remaining()
            ));
        }
        let slice = &self.data[self.pos..end];
        self.pos = end;
        Ok(slice)
    }

    fn read_u8(&mut self) -> Result<u8, String> {
        Ok(self.read_bytes(1)?[0])
    }

    fn read_u16(&mut self) -> Result<u16, String> {
        let b = self.read_bytes(2)?;
        Ok(u16::from_le_bytes([b[0], b[1]]))
    }

    fn read_u32(&mut self) -> Result<u32, String> {
        let b = self.read_bytes(4)?;
        Ok(u32::from_le_bytes([b[0], b[1], b[2], b[3]]))
    }

    fn read_finite_f32(&mut self, field: &str) -> Result<f32, String> {
        let b = self.read_bytes(4)?;
        let val = f32::from_le_bytes([b[0], b[1], b[2], b[3]]);
        if !val.is_finite() {
            return Err(format!("non-finite f32 for field `{}`", field));
        }
        Ok(val)
    }

    fn read_utf8(&mut self, len: usize, field: &str) -> Result<String, String> {
        let bytes = self.read_bytes(len)?;
        std::str::from_utf8(bytes)
            .map(|s| s.to_owned())
            .map_err(|_| format!("invalid UTF-8 in field `{}`", field))
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn round_trip_all_commands() {
        let mut enc = DisplayListEncoder::new(1080.0, 1920.0, 0xFFFF_FAF0);
        enc.fill_rect(12.0, 24.0, 300.0, 80.5, 6.0, 0xFFEEE8D5)
            .stroke_line(12.0, 110.0, 1068.0, 110.0, 1.5, 0xFF93A1A1)
            .push_clip_rect(0.0, 120.0, 1080.0, 1600.0)
            .draw_text_run(
                48.0,
                180.0,
                36.0,
                420.25,
                0xFF1A1A1A,
                text_style_flags::BOLD | text_style_flags::UNDERLINE,
                "Noto Serif CJK SC",
                "第一章 · Hello World!",
            )
            .draw_image_ref(48.0, 220.0, 984.0, 500.0, "OEBPS/images/cover.png")
            .pop_clip();

        let bytes = enc.try_finish().expect("encode ok");
        let decoded = decode_display_list(&bytes).expect("decode ok");
        assert_eq!(decoded.version, DISPLAY_LIST_VERSION);
        assert_eq!(decoded.width_px, 1080.0);
        assert_eq!(decoded.height_px, 1920.0);
        assert_eq!(decoded.bg_argb, 0xFFFF_FAF0);
        assert_eq!(decoded.commands.len(), 6);
        assert_eq!(
            decoded.commands[0],
            DisplayCommand::FillRect {
                x: 12.0,
                y: 24.0,
                w: 300.0,
                h: 80.5,
                rx: 6.0,
                argb: 0xFFEEE8D5,
            }
        );
        assert_eq!(
            decoded.commands[1],
            DisplayCommand::StrokeLine {
                x1: 12.0,
                y1: 110.0,
                x2: 1068.0,
                y2: 110.0,
                stroke_width: 1.5,
                argb: 0xFF93A1A1,
            }
        );
        assert_eq!(
            decoded.commands[3],
            DisplayCommand::DrawTextRun {
                x: 48.0,
                baseline_y: 180.0,
                font_size_px: 36.0,
                width_px: 420.25,
                argb: 0xFF1A1A1A,
                style_flags: text_style_flags::BOLD | text_style_flags::UNDERLINE,
                font_family: "Noto Serif CJK SC".to_string(),
                text: "第一章 · Hello World!".to_string(),
            }
        );
        assert_eq!(
            decoded.commands[4],
            DisplayCommand::DrawImageRef {
                x: 48.0,
                y: 220.0,
                w: 984.0,
                h: 500.0,
                resource_path: "OEBPS/images/cover.png".to_string(),
            }
        );
        assert_eq!(decoded.commands[5], DisplayCommand::PopClip);
    }

    #[test]
    fn empty_page_round_trip() {
        let bytes = DisplayListEncoder::new(720.0, 1280.0, 0xFFFF_FFFF)
            .try_finish()
            .expect("empty encode ok");
        assert_eq!(bytes.len(), HEADER_LEN);
        let decoded = decode_display_list(&bytes).expect("empty decode ok");
        assert!(decoded.commands.is_empty());
        assert_eq!(decoded.width_px, 720.0);
        assert_eq!(decoded.height_px, 1280.0);
    }

    #[test]
    fn rejects_corrupt_and_truncated_inputs() {
        assert!(decode_display_list(&[]).is_err());
        assert!(decode_display_list(b"RBDL").is_err());

        let mut enc = DisplayListEncoder::new(400.0, 600.0, 0xFF00_0000);
        enc.push_clip_rect(0.0, 0.0, 400.0, 600.0)
            .draw_text_run(10.0, 20.0, 16.0, 50.0, 0xFFFF_FFFF, 0, "Serif", "abc")
            .pop_clip();
        let valid = enc.finish();

        // Every strict prefix must fail cleanly without panicking.
        for cut in 0..valid.len() {
            assert!(
                decode_display_list(&valid[..cut]).is_err(),
                "expected truncation error at cut={}",
                cut
            );
        }

        // Bad magic
        let mut bad_magic = valid.clone();
        bad_magic[0] = b'X';
        assert!(decode_display_list(&bad_magic).is_err());

        // Bad version
        let mut bad_ver = valid.clone();
        bad_ver[4] = 99;
        assert!(decode_display_list(&bad_ver).is_err());

        // Trailing bytes
        let mut trailing = valid.clone();
        trailing.push(0);
        assert!(decode_display_list(&trailing).is_err());

        // Unknown opcode
        let mut bad_op = valid.clone();
        bad_op[HEADER_LEN] = 0xFE;
        assert!(decode_display_list(&bad_op).is_err());

        // Non-finite float in header
        let mut bad_nan = valid.clone();
        bad_nan[8..12].copy_from_slice(&f32::NAN.to_le_bytes());
        assert!(decode_display_list(&bad_nan).is_err());

        // Unbalanced clip stack
        let mut unclosed = DisplayListEncoder::new(400.0, 600.0, 0);
        unclosed.push_clip_rect(0.0, 0.0, 100.0, 100.0);
        assert!(unclosed.clone().try_finish().is_err());
        assert!(decode_display_list(&unclosed.finish()).is_err());

        // Clip underflow
        let mut underflow = DisplayListEncoder::new(400.0, 600.0, 0);
        underflow.pop_clip();
        assert!(underflow.clone().try_finish().is_err());
        assert!(decode_display_list(&underflow.finish()).is_err());

        // Invalid UTF-8 in text
        let mut bad_utf8_enc = DisplayListEncoder::new(400.0, 600.0, 0);
        bad_utf8_enc.draw_text_run(0.0, 10.0, 12.0, 10.0, 0, 0, "", "hi");
        let mut bad_utf8 = bad_utf8_enc.finish();
        let last = bad_utf8.len() - 1;
        bad_utf8[last] = 0xFF;
        assert!(decode_display_list(&bad_utf8).is_err());
    }

    #[test]
    fn roundtrip_rich_media_and_ruby_commands() {
        let mut enc = DisplayListEncoder::new(800.0, 1200.0, 0xFFFF_FFFF);
        enc.draw_ruby(
            40.0,
            100.0,
            24.0,
            48.0,
            0xFF11_1111,
            text_style_flags::BOLD,
            12.0,
            "serif",
            "漢字",
            "かんじ",
        );
        enc.draw_inline_bitmap(40.0, 140.0, 120.0, 40.0, 2, 2, &[255u8; 16]);
        enc.draw_media_card(
            40.0,
            200.0,
            720.0,
            64.0,
            0,
            "OEBPS/audio/clip.mp3",
            "Pronunciation",
        );
        let bytes = enc.try_finish().expect("valid rich commands");
        let decoded = decode_display_list(&bytes).expect("decode rich commands");
        assert_eq!(decoded.commands.len(), 3);
        assert!(matches!(
            &decoded.commands[0],
            DisplayCommand::DrawRuby { base_text, annotation, .. }
                if base_text == "漢字" && annotation == "かんじ"
        ));
        assert!(matches!(
            &decoded.commands[1],
            DisplayCommand::DrawInlineBitmap { pixel_w: 2, pixel_h: 2, rgba, .. }
                if rgba.len() == 16
        ));
        assert!(matches!(
            &decoded.commands[2],
            DisplayCommand::DrawMediaCard { media_kind: 0, resource_path, label, .. }
                if resource_path == "OEBPS/audio/clip.mp3" && label == "Pronunciation"
        ));
    }
}
