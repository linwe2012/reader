//! `reader-ir` is a progressive, capability-negotiated e-book Intermediate Representation (IR),
//! binary codec (`RBIR`), and multi-format parser framework.
//!
//! # Cargo Features
//! - `default` (`["parser"]`): Enables all format parsers (`epub`, `mobi`, `markdown`, `txt`).
//! - `default-features = false`: Zero-dependency core IR types and binary `RBIR` codec only.
//! - `epub`, `mobi`, `markdown`, `txt`: Enable individual format frontends.
//! - `render`: Enables optional `resvg`-based SVG and V1 MathML/LaTeX → PNG rasterization.

pub mod codec;
pub mod layout_codec;

#[cfg(any(
    feature = "epub",
    feature = "mobi",
    feature = "markdown",
    feature = "txt"
))]
pub mod parser;

#[cfg(any(
    feature = "epub",
    feature = "mobi",
    feature = "markdown",
    feature = "txt"
))]
pub use parser::OpenedBook;

#[cfg(feature = "render")]
pub mod render;

#[cfg(feature = "search")]
pub mod search;

/// Read-only view over a local file's contents.
///
/// When the `mmap` feature is enabled (default), non-empty regular files are mapped
/// directly via `memmap2::Mmap` to avoid full-file heap copies (e.g. 100+ MB AZW3 books
/// or large `RBSX`/`RBPC` sidecars). Empty files or failed mappings fall back seamlessly
/// to `std::io::Read`.
#[cfg(any(feature = "mobi", feature = "search", feature = "render"))]
pub(crate) enum FileBytes {
    #[cfg(feature = "mmap")]
    Mapped(memmap2::Mmap),
    Owned(Vec<u8>),
}

#[cfg(any(feature = "mobi", feature = "search", feature = "render"))]
impl std::ops::Deref for FileBytes {
    type Target = [u8];

    fn deref(&self) -> &[u8] {
        match self {
            #[cfg(feature = "mmap")]
            Self::Mapped(m) => m.as_ref(),
            Self::Owned(v) => v.as_slice(),
        }
    }
}

#[cfg(any(feature = "mobi", feature = "search", feature = "render"))]
impl FileBytes {
    pub(crate) fn open_with_cap(
        path: &std::path::Path,
        max_bytes: Option<u64>,
    ) -> Result<Self, std::io::Error> {
        use std::io::Read;

        let file = std::fs::File::open(path)?;
        let meta = file.metadata()?;
        if let Some(cap) = max_bytes {
            if meta.len() > cap {
                return Err(std::io::Error::new(
                    std::io::ErrorKind::InvalidData,
                    format!(
                        "file size {} exceeds maximum allowed {} bytes",
                        meta.len(),
                        cap
                    ),
                ));
            }
        }
        #[cfg(feature = "mmap")]
        if meta.is_file() && meta.len() > 0 {
            // SAFETY: Caller only reads an immutable slice during synchronous parsing/decoding.
            // On any failure (empty file, unsupported FS, permission error), fall back to reading.
            if let Ok(mmap) = unsafe { memmap2::MmapOptions::new().map(&file) } {
                return Ok(Self::Mapped(mmap));
            }
        }
        let mut buf = Vec::with_capacity(meta.len().min(1024 * 1024) as usize);
        if let Some(cap) = max_bytes {
            file.take(cap.saturating_add(1)).read_to_end(&mut buf)?;
            if buf.len() as u64 > cap {
                return Err(std::io::Error::new(
                    std::io::ErrorKind::InvalidData,
                    format!(
                        "file grew beyond maximum allowed {} bytes while reading",
                        cap
                    ),
                ));
            }
        } else {
            std::io::BufReader::new(file).read_to_end(&mut buf)?;
        }
        Ok(Self::Owned(buf))
    }

    #[cfg(test)]
    pub(crate) fn is_mapped(&self) -> bool {
        match self {
            #[cfg(feature = "mmap")]
            Self::Mapped(_) => true,
            Self::Owned(_) => false,
        }
    }
}

/// Format recognized by the Rust parser engine.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
#[repr(u8)]
pub enum BookFormatKind {
    Unknown = 0,
    Epub = 1,
    Azw3 = 2,
    Mobi = 3,
    Markdown = 4,
    Txt = 5,
}

impl BookFormatKind {
    pub fn from_u8(v: u8) -> Self {
        match v {
            1 => Self::Epub,
            2 => Self::Azw3,
            3 => Self::Mobi,
            4 => Self::Markdown,
            5 => Self::Txt,
            _ => Self::Unknown,
        }
    }

    pub fn from_hint(hint: &str) -> Option<Self> {
        match hint.trim().to_ascii_lowercase().as_str() {
            "epub" | "application/epub+zip" => Some(Self::Epub),
            "azw3" | "kf8" | "application/vnd.amazon.ebook" => Some(Self::Azw3),
            "mobi" | "prc" | "application/x-mobipocket-ebook" => Some(Self::Mobi),
            "md" | "markdown" | "text/markdown" => Some(Self::Markdown),
            "txt" | "text" | "text/plain" => Some(Self::Txt),
            _ => None,
        }
    }
}

/// Capabilities declared by the host renderer (Android Compose, desktop GPUI, etc.)
/// so parsers know which IR blocks to emit vs. when to flag a fallback.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct RendererCapabilities {
    pub supports_svg: bool,
    pub supports_math: bool,
    pub max_table_columns: u16,
}

impl Default for RendererCapabilities {
    fn default() -> Self {
        Self {
            supports_svg: true,
            supports_math: false,
            max_table_columns: 0,
        }
    }
}

/// Source format of a semantic Math node in the IR.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
#[repr(u8)]
pub enum MathFormat {
    MathMl = 0,
    Latex = 1,
}

impl MathFormat {
    pub fn from_u8(v: u8) -> Self {
        match v {
            1 => Self::Latex,
            _ => Self::MathMl,
        }
    }
}

/// Writing direction / page progression for a book or block.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
#[repr(u8)]
pub enum WritingDirection {
    #[default]
    Inherit = 0,
    Ltr = 1,
    Rtl = 2,
    VerticalRl = 3,
    VerticalLr = 4,
}

impl WritingDirection {
    pub fn from_u8(v: u8) -> Self {
        match v {
            1 => Self::Ltr,
            2 => Self::Rtl,
            3 => Self::VerticalRl,
            4 => Self::VerticalLr,
            _ => Self::Inherit,
        }
    }

    pub fn is_rtl(self) -> bool {
        matches!(self, Self::Rtl | Self::VerticalRl)
    }

    pub fn is_vertical(self) -> bool {
        matches!(self, Self::VerticalRl | Self::VerticalLr)
    }
}

/// Signal emitted when a book or chapter is too complex for the fast native IR renderer
/// and should automatically fall back to Compatibility (WebView) mode in Auto mode.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
#[repr(u8)]
pub enum FallbackReason {
    None = 0,
    FixedLayout = 1,
    MathMl = 2,
    ComplexSvg = 3,
    ComplexTable = 4,
    ScriptRequired = 5,
    DrmEncrypted = 6,
    UnsupportedLayout = 7,
    ParseError = 8,
}

impl FallbackReason {
    pub fn from_u8(v: u8) -> Self {
        match v {
            1 => Self::FixedLayout,
            2 => Self::MathMl,
            3 => Self::ComplexSvg,
            4 => Self::ComplexTable,
            5 => Self::ScriptRequired,
            6 => Self::DrmEncrypted,
            7 => Self::UnsupportedLayout,
            8 => Self::ParseError,
            _ => Self::None,
        }
    }

    pub fn requires_fallback(self) -> bool {
        self != Self::None
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
#[repr(u8)]
pub enum TextAlign {
    #[default]
    Inherit = 0,
    Start = 1,
    Center = 2,
    End = 3,
    Justify = 4,
}

impl TextAlign {
    pub fn from_u8(v: u8) -> Self {
        match v {
            1 => Self::Start,
            2 => Self::Center,
            3 => Self::End,
            4 => Self::Justify,
            _ => Self::Inherit,
        }
    }
}

/// Bitflag inline style attributes shared across all renderers (Compose, GPUI, etc.).
#[derive(Debug, Clone, PartialEq, Eq, Default)]
pub struct InlineStyle {
    pub flags: u16,
    /// Optional ARGB color override (0 = inherit body text color).
    pub color_argb: u32,
    /// Optional font scale * 100 (0 or 100 = inherit 1.0x).
    pub scale_x100: u16,
    /// Optional generic CSS font-family classification for inline runs (e.g. `<span>`).
    pub font_family_kind: FontFamilyKind,
    /// Optional primary named CSS font family (e.g. `"DK Eyewitness Travelfont"`), empty if none.
    pub font_family_name: String,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
#[repr(u8)]
pub enum TextTransform {
    #[default]
    None = 0,
    Uppercase = 1,
    Lowercase = 2,
    Capitalize = 3,
}

impl TextTransform {
    pub fn from_u8(v: u8) -> Self {
        match v {
            1 => Self::Uppercase,
            2 => Self::Lowercase,
            3 => Self::Capitalize,
            _ => Self::None,
        }
    }
}

impl InlineStyle {
    pub const BOLD: u16 = 1 << 0;
    pub const ITALIC: u16 = 1 << 1;
    pub const UNDERLINE: u16 = 1 << 2;
    pub const STRIKE: u16 = 1 << 3;
    pub const CODE: u16 = 1 << 4;
    pub const SUP: u16 = 1 << 5;
    pub const SUB: u16 = 1 << 6;
    pub const SMALL_CAPS: u16 = 1 << 7;
    pub const TEXT_TRANSFORM_UPPERCASE: u16 = 1 << 8;
    pub const TEXT_TRANSFORM_LOWERCASE: u16 = 1 << 9;
    pub const TEXT_TRANSFORM_CAPITALIZE: u16 = 1 << 10;
    pub const TEXT_TRANSFORM_MASK: u16 =
        Self::TEXT_TRANSFORM_UPPERCASE | Self::TEXT_TRANSFORM_LOWERCASE | Self::TEXT_TRANSFORM_CAPITALIZE;

    pub fn set_text_transform(&mut self, transform: TextTransform) {
        self.flags &= !Self::TEXT_TRANSFORM_MASK;
        match transform {
            TextTransform::None => {}
            TextTransform::Uppercase => self.flags |= Self::TEXT_TRANSFORM_UPPERCASE,
            TextTransform::Lowercase => self.flags |= Self::TEXT_TRANSFORM_LOWERCASE,
            TextTransform::Capitalize => self.flags |= Self::TEXT_TRANSFORM_CAPITALIZE,
        }
    }

    pub fn text_transform(&self) -> TextTransform {
        if (self.flags & Self::TEXT_TRANSFORM_UPPERCASE) != 0 {
            TextTransform::Uppercase
        } else if (self.flags & Self::TEXT_TRANSFORM_LOWERCASE) != 0 {
            TextTransform::Lowercase
        } else if (self.flags & Self::TEXT_TRANSFORM_CAPITALIZE) != 0 {
            TextTransform::Capitalize
        } else {
            TextTransform::None
        }
    }

    pub fn is_plain(&self) -> bool {
        self.flags == 0
            && self.color_argb == 0
            && (self.scale_x100 == 0 || self.scale_x100 == 100)
            && self.font_family_kind == FontFamilyKind::Inherit
            && self.font_family_name.is_empty()
    }

    pub fn with_flag(mut self, flag: u16) -> Self {
        self.flags |= flag;
        self
    }

    pub fn has_flag(&self, flag: u16) -> bool {
        (self.flags & flag) != 0
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
pub struct BlockStyle {
    pub align: TextAlign,
    /// Text indent in em * 100 (can be negative for hanging indents).
    pub indent_em_x100: i16,
    /// Top margin in em * 100.
    pub margin_top_em_x100: u16,
    /// Bottom margin in em * 100.
    pub margin_bottom_em_x100: u16,
    /// Explicit writing direction override for this block (`Inherit` uses manifest direction).
    pub direction: WritingDirection,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum Inline {
    Text {
        text: String,
        style: InlineStyle,
    },
    Link {
        text: String,
        href: String,
        style: InlineStyle,
    },
    Ruby {
        base: String,
        annotation: String,
    },
    InlineImage {
        resource_path: String,
        alt: String,
    },
    LineBreak,
    Math {
        source: String,
        format: MathFormat,
    },
    /// Resolved internal book link (cross-chapter jump, same-chapter anchor, or footnote ref).
    InternalLink {
        text: String,
        chapter_index: i32,
        anchor_id: String,
        is_footnote: bool,
        style: InlineStyle,
    },
}

impl Inline {
    pub fn plain(text: impl Into<String>) -> Self {
        Self::Text {
            text: text.into(),
            style: InlineStyle::default(),
        }
    }

    pub fn plain_text_into(&self, out: &mut String) {
        match self {
            Self::Text { text, .. }
            | Self::Link { text, .. }
            | Self::InternalLink { text, .. } => out.push_str(text),
            Self::Ruby { base, .. } => out.push_str(base),
            Self::InlineImage { alt, .. } => {
                if !alt.is_empty() {
                    out.push_str(alt);
                }
            }
            Self::LineBreak => out.push('\n'),
            Self::Math { source, .. } => out.push_str(source),
        }
    }
}

/// A structured table cell supporting rich inline content, spans, and alignment.
#[derive(Debug, Clone, PartialEq, Eq, Default)]
pub struct TableCell {
    pub inlines: Vec<Inline>,
    pub col_span: u16,
    pub row_span: u16,
    pub align: TextAlign,
}

impl TableCell {
    pub fn plain(text: impl Into<String>) -> Self {
        let s = text.into();
        let inlines = if s.is_empty() {
            Vec::new()
        } else {
            vec![Inline::plain(s)]
        };
        Self {
            inlines,
            col_span: 1,
            row_span: 1,
            align: TextAlign::Inherit,
        }
    }

    pub fn plain_text(&self) -> String {
        let mut out = String::new();
        for inl in &self.inlines {
            inl.plain_text_into(&mut out);
        }
        out
    }
}

/// A structured table row with header flag and rich cells.
#[derive(Debug, Clone, PartialEq, Eq, Default)]
pub struct TableRow {
    pub is_header: bool,
    pub cells: Vec<TableCell>,
}

impl TableRow {
    pub fn plain(cells: Vec<String>, is_header: bool) -> Self {
        Self {
            is_header,
            cells: cells.into_iter().map(TableCell::plain).collect(),
        }
    }

    pub fn plain_cells(&self) -> Vec<String> {
        self.cells.iter().map(TableCell::plain_text).collect()
    }
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum Block {
    Heading {
        level: u8,
        id: String,
        style: BlockStyle,
        inlines: Vec<Inline>,
    },
    Paragraph {
        id: String,
        style: BlockStyle,
        inlines: Vec<Inline>,
    },
    BlockQuote {
        id: String,
        style: BlockStyle,
        inlines: Vec<Inline>,
    },
    ListItem {
        id: String,
        marker: String,
        depth: u8,
        style: BlockStyle,
        inlines: Vec<Inline>,
    },
    CodeBlock {
        id: String,
        language: String,
        code: String,
    },
    Image {
        id: String,
        resource_path: String,
        alt: String,
        caption: String,
        width_px: u32,
        height_px: u32,
    },
    Table {
        id: String,
        rows: Vec<TableRow>,
    },
    ThematicBreak,
    PageBreak,
    Svg {
        id: String,
        svg_xml: String,
        width_px: u32,
        height_px: u32,
        alt: String,
    },
    Math {
        id: String,
        source: String,
        format: MathFormat,
        display: bool,
    },
    /// Footnote / endnote definition (from Markdown `[^id]: ...` or EPUB `<aside epub:type="footnote">`).
    Footnote {
        id: String,
        label: String,
        inlines: Vec<Inline>,
    },
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct ChapterRef {
    pub index: u32,
    pub href: String,
    pub title: String,
    pub estimated_chars: u32,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct TocNode {
    pub title: String,
    pub href: String,
    pub chapter_index: i32,
    pub anchor_id: String,
    pub level: u8,
}

/// An embedded `@font-face` declaration resolved to an archive resource path.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct EmbeddedFontFace {
    pub family: String,
    pub resource_path: String,
    pub weight: u16,
    pub italic: bool,
}

/// A synchronized text-to-audio timing entry parsed from an EPUB 3 Media Overlay (`.smil`).
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct SmilSyncPoint {
    pub text_href: String,
    pub anchor_id: String,
    pub audio_href: String,
    pub clip_begin_ms: u64,
    pub clip_end_ms: u64,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct BookManifest {
    pub format: BookFormatKind,
    pub title: String,
    pub author: String,
    pub language: String,
    pub cover_resource: String,
    pub fallback_reason: FallbackReason,
    pub fallback_detail: String,
    pub chapters: Vec<ChapterRef>,
    pub toc: Vec<TocNode>,
    pub writing_direction: WritingDirection,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct ChapterIr {
    pub chapter_index: u32,
    pub href: String,
    pub title: String,
    pub fallback_reason: FallbackReason,
    pub fallback_detail: String,
    pub blocks: Vec<Block>,
}

// ============================================================================
// Progressive Layout Extension (RBEX v1) — Separately Framed, Opt-In
// ============================================================================

/// Feature bitmask constants for negotiated chapter layout extensions.
pub mod layout_features {
    pub const NONE: u32 = 0;
    pub const TYPOGRAPHY: u32 = 1 << 0;
    pub const GROUPS: u32 = 1 << 1;
    pub const IMAGE_SIZE: u32 = 1 << 2;
    pub const TABLE_HEADERS: u32 = 1 << 3;
    pub const ALL: u32 = TYPOGRAPHY | GROUPS | IMAGE_SIZE | TABLE_HEADERS;
}

/// Bitmask flags indicating material unsupported layout features encountered on rendered elements.
pub mod unsupported_layout_flags {
    pub const NONE: u32 = 0;
    pub const POSITION_ABSOLUTE_OR_FIXED: u32 = 1 << 0;
    pub const COMPLEX_FLOAT: u32 = 1 << 1;
    pub const GRID_OR_FLEX: u32 = 1 << 2;
    pub const MULTI_COLUMN: u32 = 1 << 3;
    pub const TRANSFORM: u32 = 1 << 4;
    pub const REMOTE_STYLESHEET: u32 = 1 << 5;
}

/// Typed CSS length unit distinguishing absent, auto, explicit zero, normal, and scaled values.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
#[repr(u8)]
pub enum CssLengthUnit {
    #[default]
    Absent = 0,
    Auto = 1,
    Zero = 2,
    Px = 3,
    Em = 4,
    Rem = 5,
    Percent = 6,
    Unitless = 7,
    Normal = 8,
}

impl CssLengthUnit {
    pub fn from_u8(v: u8) -> Option<Self> {
        match v {
            0 => Some(Self::Absent),
            1 => Some(Self::Auto),
            2 => Some(Self::Zero),
            3 => Some(Self::Px),
            4 => Some(Self::Em),
            5 => Some(Self::Rem),
            6 => Some(Self::Percent),
            7 => Some(Self::Unitless),
            8 => Some(Self::Normal),
            _ => None,
        }
    }
}

/// Bounded typed CSS length stored as fixed-point `value_x100`.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
pub struct CssLength {
    pub unit: CssLengthUnit,
    /// Fixed-point value * 100 (e.g. `1.2em` -> `120`, `50%` -> `5000`, `12px` -> `1200`).
    pub value_x100: i32,
}

impl CssLength {
    pub const MAX_ABS_X100: i32 = 100_000;

    pub const fn absent() -> Self {
        Self {
            unit: CssLengthUnit::Absent,
            value_x100: 0,
        }
    }

    pub const fn auto() -> Self {
        Self {
            unit: CssLengthUnit::Auto,
            value_x100: 0,
        }
    }

    pub const fn zero() -> Self {
        Self {
            unit: CssLengthUnit::Zero,
            value_x100: 0,
        }
    }

    pub const fn normal() -> Self {
        Self {
            unit: CssLengthUnit::Normal,
            value_x100: 0,
        }
    }

    pub fn new(unit: CssLengthUnit, value_x100: i32) -> Self {
        match unit {
            CssLengthUnit::Absent
            | CssLengthUnit::Auto
            | CssLengthUnit::Zero
            | CssLengthUnit::Normal => Self {
                unit,
                value_x100: 0,
            },
            _ => Self {
                unit,
                value_x100: value_x100.clamp(-Self::MAX_ABS_X100, Self::MAX_ABS_X100),
            },
        }
    }

    pub fn is_present(self) -> bool {
        self.unit != CssLengthUnit::Absent
    }
}

/// Generic CSS font family classification for publisher typography.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
#[repr(u8)]
pub enum FontFamilyKind {
    #[default]
    Inherit = 0,
    Serif = 1,
    SansSerif = 2,
    Monospace = 3,
    Cursive = 4,
    Fantasy = 5,
}

impl FontFamilyKind {
    pub fn from_u8(v: u8) -> Self {
        match v {
            1 => Self::Serif,
            2 => Self::SansSerif,
            3 => Self::Monospace,
            4 => Self::Cursive,
            5 => Self::Fantasy,
            _ => Self::Inherit,
        }
    }
}

/// Presence bitmask for `TypographyRecord`.
pub mod typography_flags {
    pub const FONT_WEIGHT: u16 = 1 << 0;
    pub const FONT_STYLE: u16 = 1 << 1;
    pub const FONT_SIZE: u16 = 1 << 2;
    pub const LINE_HEIGHT: u16 = 1 << 3;
    pub const TEXT_ALIGN: u16 = 1 << 4;
    pub const DIRECTION: u16 = 1 << 5;
    pub const TEXT_INDENT: u16 = 1 << 6;
    pub const MARGIN_TOP: u16 = 1 << 7;
    pub const MARGIN_BOTTOM: u16 = 1 << 8;
    pub const MARGIN_START: u16 = 1 << 9;
    pub const MARGIN_END: u16 = 1 << 10;
    pub const TEXT_DECORATION: u16 = 1 << 11;
    pub const FONT_FAMILY: u16 = 1 << 12;
}

/// Per-block typography hint bound to a canonical baseline block index.
#[derive(Debug, Clone, PartialEq, Eq, Default)]
pub struct TypographyRecord {
    pub block_index: u32,
    pub present_flags: u16,
    /// CSS font weight (100..=900; 400 = normal, 700 = bold).
    pub font_weight: u16,
    /// 0 = normal, 1 = italic.
    pub font_style: u8,
    /// Resolved font size relative to root body font size * 100 (e.g. 120 = 1.2em).
    pub font_size_x100: u16,
    pub line_height: CssLength,
    pub text_align: TextAlign,
    pub direction: WritingDirection,
    pub text_indent: CssLength,
    pub margin_top: CssLength,
    pub margin_bottom: CssLength,
    pub margin_start: CssLength,
    pub margin_end: CssLength,
    /// Bit 0 = underline, bit 1 = line-through, 0 = none.
    pub text_decoration: u8,
    /// Resolved generic CSS font-family classification.
    pub font_family_kind: FontFamilyKind,
    /// Primary named CSS font family (e.g. "Georgia", "Helvetica Neue"), empty if generic only.
    pub font_family_name: String,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
#[repr(u8)]
pub enum LayoutGroupKind {
    #[default]
    Box = 1,
    Figure = 2,
    ListGroup = 3,
    Callout = 4,
}

impl LayoutGroupKind {
    pub fn from_u8(v: u8) -> Option<Self> {
        match v {
            1 => Some(Self::Box),
            2 => Some(Self::Figure),
            3 => Some(Self::ListGroup),
            4 => Some(Self::Callout),
            _ => None,
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
#[repr(u8)]
pub enum BorderStyleKind {
    #[default]
    None = 0,
    Solid = 1,
    Dashed = 2,
    Dotted = 3,
}

impl BorderStyleKind {
    pub fn from_u8(v: u8) -> Option<Self> {
        match v {
            0 => Some(Self::None),
            1 => Some(Self::Solid),
            2 => Some(Self::Dashed),
            3 => Some(Self::Dotted),
            _ => None,
        }
    }
}

/// Structural container/figure/box group covering a half-open range `[start_block, end_block_exclusive)`.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
pub struct GroupRecord {
    pub group_id: u32,
    /// 0 for top-level group, else enclosing parent `group_id`.
    pub parent_group_id: u32,
    pub kind: LayoutGroupKind,
    pub start_block: u32,
    pub end_block_exclusive: u32,
    /// Optional caption block index inside `[start_block, end_block_exclusive)`, or `-1`.
    pub caption_block_index: i32,
    pub align: TextAlign,
    pub width: CssLength,
    pub max_width: CssLength,
    pub padding_top: CssLength,
    pub padding_bottom: CssLength,
    pub padding_start: CssLength,
    pub padding_end: CssLength,
    pub margin_top: CssLength,
    pub margin_bottom: CssLength,
    /// Border width in CSS px * 100 (0 = none).
    pub border_width_px_x100: u16,
    pub border_style: BorderStyleKind,
    pub border_color_argb: u32,
    pub background_color_argb: u32,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
#[repr(u8)]
pub enum ImageAspectPolicy {
    #[default]
    Intrinsic = 0,
    PreserveWidth = 1,
    PreserveHeight = 2,
    Contain = 3,
}

impl ImageAspectPolicy {
    pub fn from_u8(v: u8) -> Option<Self> {
        match v {
            0 => Some(Self::Intrinsic),
            1 => Some(Self::PreserveWidth),
            2 => Some(Self::PreserveHeight),
            3 => Some(Self::Contain),
            _ => None,
        }
    }
}

/// Sizing hint for an image block, with optional containing-group reference and
/// provably reducible content-relative width constraint.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
pub struct ImageSizeRecord {
    pub block_index: u32,
    /// 0 if not inside a group, else `GroupRecord::group_id`.
    pub containing_group_id: u32,
    pub width: CssLength,
    pub max_width: CssLength,
    pub height: CssLength,
    pub max_height: CssLength,
    pub aspect_policy: ImageAspectPolicy,
    /// True only when Rust proved the containing wrapper chain reduces cleanly
    /// to `reducible_content_width` without padding, mixed units, or unknown containing blocks.
    pub has_reducible_content_width: bool,
    pub reducible_content_width: CssLength,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
#[repr(u8)]
pub enum TableHeaderScope {
    #[default]
    None = 0,
    Col = 1,
    Row = 2,
    ColGroup = 3,
    RowGroup = 4,
}

impl TableHeaderScope {
    pub fn from_u8(v: u8) -> Option<Self> {
        match v {
            0 => Some(Self::None),
            1 => Some(Self::Col),
            2 => Some(Self::Row),
            3 => Some(Self::ColGroup),
            4 => Some(Self::RowGroup),
            _ => None,
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
pub struct TableCellHeaderMeta {
    pub row_index: u16,
    pub col_index: u16,
    pub is_header: bool,
    pub scope: TableHeaderScope,
}

/// Per-table header metadata distinguishing explicit `<th>` cells from body cells.
#[derive(Debug, Clone, PartialEq, Eq, Default)]
pub struct TableHeaderRecord {
    pub block_index: u32,
    pub has_any_header: bool,
    pub cells: Vec<TableCellHeaderMeta>,
}

/// Separately framed optional layout extension for a single chapter.
#[derive(Debug, Clone, PartialEq, Eq, Default)]
pub struct ChapterLayoutExt {
    pub chapter_index: u32,
    pub block_count: u32,
    pub baseline_fingerprint: u64,
    pub emitted_features: u32,
    pub unsupported_layout_flags: u32,
    pub typography: Vec<TypographyRecord>,
    pub groups: Vec<GroupRecord>,
    pub image_sizes: Vec<ImageSizeRecord>,
    pub table_headers: Vec<TableHeaderRecord>,
}

impl ChapterLayoutExt {
    pub fn is_empty(&self) -> bool {
        self.typography.is_empty()
            && self.groups.is_empty()
            && self.image_sizes.is_empty()
            && self.table_headers.is_empty()
            && self.unsupported_layout_flags == 0
    }
}

/// Compute a deterministic 64-bit FNV-1a fingerprint over a canonical `ChapterIr` block sequence
/// so layout extension payloads can never be applied to a mismatched baseline chapter.
pub fn compute_chapter_baseline_fingerprint(chapter: &ChapterIr) -> u64 {
    const FNV_OFFSET: u64 = 0xcbf29ce484222325;
    const FNV_PRIME: u64 = 0x100000001b3;

    #[inline]
    fn mix_bytes(mut h: u64, bytes: &[u8]) -> u64 {
        for &b in bytes {
            h ^= b as u64;
            h = h.wrapping_mul(FNV_PRIME);
        }
        h
    }

    #[inline]
    fn mix_u32(h: u64, v: u32) -> u64 {
        mix_bytes(h, &v.to_le_bytes())
    }

    let mut h = FNV_OFFSET;
    h = mix_u32(h, chapter.chapter_index);
    h = mix_u32(h, chapter.blocks.len() as u32);
    for block in &chapter.blocks {
        match block {
            Block::Heading {
                level, id, inlines, ..
            } => {
                h = mix_bytes(h, &[1, *level]);
                h = mix_bytes(h, id.as_bytes());
                h = mix_u32(h, inlines.len() as u32);
            }
            Block::Paragraph { id, inlines, .. } => {
                h = mix_bytes(h, &[2]);
                h = mix_bytes(h, id.as_bytes());
                h = mix_u32(h, inlines.len() as u32);
            }
            Block::BlockQuote { id, inlines, .. } => {
                h = mix_bytes(h, &[3]);
                h = mix_bytes(h, id.as_bytes());
                h = mix_u32(h, inlines.len() as u32);
            }
            Block::ListItem {
                id, depth, inlines, ..
            } => {
                h = mix_bytes(h, &[4, *depth]);
                h = mix_bytes(h, id.as_bytes());
                h = mix_u32(h, inlines.len() as u32);
            }
            Block::CodeBlock { id, code, .. } => {
                h = mix_bytes(h, &[5]);
                h = mix_bytes(h, id.as_bytes());
                h = mix_u32(h, code.len() as u32);
            }
            Block::Image {
                id, resource_path, ..
            } => {
                h = mix_bytes(h, &[6]);
                h = mix_bytes(h, id.as_bytes());
                h = mix_bytes(h, resource_path.as_bytes());
            }
            Block::Table { id, rows } => {
                h = mix_bytes(h, &[7]);
                h = mix_bytes(h, id.as_bytes());
                h = mix_u32(h, rows.len() as u32);
                for r in rows {
                    h = mix_u32(h, r.cells.len() as u32);
                }
            }
            Block::ThematicBreak => {
                h = mix_bytes(h, &[8]);
            }
            Block::PageBreak => {
                h = mix_bytes(h, &[9]);
            }
            Block::Svg { id, svg_xml, .. } => {
                h = mix_bytes(h, &[10]);
                h = mix_bytes(h, id.as_bytes());
                h = mix_u32(h, svg_xml.len() as u32);
            }
            Block::Math { id, source, .. } => {
                h = mix_bytes(h, &[11]);
                h = mix_bytes(h, id.as_bytes());
                h = mix_u32(h, source.len() as u32);
            }
            Block::Footnote { id, inlines, .. } => {
                h = mix_bytes(h, &[12]);
                h = mix_bytes(h, id.as_bytes());
                h = mix_u32(h, inlines.len() as u32);
            }
        }
    }
    h
}
