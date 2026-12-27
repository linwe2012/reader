//! `reader-ir` is a progressive, capability-negotiated e-book Intermediate Representation (IR),
//! binary codec (`RBIR`), and multi-format parser framework.
//!
//! # Cargo Features
//! - `default` (`["parser"]`): Enables all format parsers (`epub`, `mobi`, `markdown`, `txt`).
//! - `default-features = false`: Zero-dependency core IR types and binary `RBIR` codec only.
//! - `epub`, `mobi`, `markdown`, `txt`: Enable individual format frontends.
//! - `render`: Enables optional `resvg`-based SVG and V1 MathML/LaTeX → PNG rasterization.

pub mod codec;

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
            max_table_columns: 5,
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
#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
pub struct InlineStyle {
    pub flags: u16,
    /// Optional ARGB color override (0 = inherit body text color).
    pub color_argb: u32,
    /// Optional font scale * 100 (0 or 100 = inherit 1.0x).
    pub scale_x100: u16,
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

    pub fn is_plain(&self) -> bool {
        self.flags == 0 && self.color_argb == 0 && (self.scale_x100 == 0 || self.scale_x100 == 100)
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
            Self::Text { text, .. } => out.push_str(text),
            Self::Link { text, .. } => out.push_str(text),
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
        rows: Vec<Vec<String>>,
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
