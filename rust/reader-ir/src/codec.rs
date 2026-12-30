use crate::{
    Block, BlockStyle, BookFormatKind, BookManifest, ChapterIr, ChapterRef, FallbackReason,
    Inline, InlineStyle, MathFormat, TableCell, TableRow, TextAlign, TocNode, WritingDirection,
};

pub const MAGIC: &[u8; 4] = b"RBIR";
pub const FORMAT_VERSION: u16 = 3;

const KIND_MANIFEST: u8 = 1;
const KIND_CHAPTER: u8 = 2;

struct Writer {
    buf: Vec<u8>,
}

impl Writer {
    fn new(cap: usize) -> Self {
        Self {
            buf: Vec::with_capacity(cap),
        }
    }

    fn write_u8(&mut self, v: u8) {
        self.buf.push(v);
    }

    fn write_u16(&mut self, v: u16) {
        self.buf.extend_from_slice(&v.to_le_bytes());
    }

    fn write_i16(&mut self, v: i16) {
        self.buf.extend_from_slice(&v.to_le_bytes());
    }

    fn write_u32(&mut self, v: u32) {
        self.buf.extend_from_slice(&v.to_le_bytes());
    }

    fn write_i32(&mut self, v: i32) {
        self.buf.extend_from_slice(&v.to_le_bytes());
    }

    fn write_str(&mut self, s: &str) {
        let bytes = s.as_bytes();
        self.write_u32(bytes.len() as u32);
        self.buf.extend_from_slice(bytes);
    }

    fn write_inline_style(&mut self, style: InlineStyle) {
        self.write_u16(style.flags);
        self.write_u32(style.color_argb);
        self.write_u16(style.scale_x100);
    }

    fn write_block_style(&mut self, style: BlockStyle) {
        self.write_u8(style.align as u8);
        self.write_i16(style.indent_em_x100);
        self.write_u16(style.margin_top_em_x100);
        self.write_u16(style.margin_bottom_em_x100);
        self.write_u8(style.direction as u8);
    }

    fn write_inlines(&mut self, inlines: &[Inline]) {
        self.write_u32(inlines.len() as u32);
        for inline in inlines {
            match inline {
                Inline::Text { text, style } => {
                    self.write_u8(0);
                    self.write_str(text);
                    self.write_inline_style(*style);
                }
                Inline::Link { text, href, style } => {
                    self.write_u8(1);
                    self.write_str(text);
                    self.write_str(href);
                    self.write_inline_style(*style);
                }
                Inline::Ruby { base, annotation } => {
                    self.write_u8(2);
                    self.write_str(base);
                    self.write_str(annotation);
                }
                Inline::InlineImage { resource_path, alt } => {
                    self.write_u8(3);
                    self.write_str(resource_path);
                    self.write_str(alt);
                }
                Inline::LineBreak => {
                    self.write_u8(4);
                }
                Inline::Math { source, format } => {
                    self.write_u8(5);
                    self.write_u8(*format as u8);
                    self.write_str(source);
                }
                Inline::InternalLink {
                    text,
                    chapter_index,
                    anchor_id,
                    is_footnote,
                    style,
                } => {
                    self.write_u8(6);
                    self.write_str(text);
                    self.write_i32(*chapter_index);
                    self.write_str(anchor_id);
                    self.write_u8(u8::from(*is_footnote));
                    self.write_inline_style(*style);
                }
            }
        }
    }

    fn write_block(&mut self, block: &Block) {
        match block {
            Block::Heading {
                level,
                id,
                style,
                inlines,
            } => {
                self.write_u8(0);
                self.write_u8(*level);
                self.write_str(id);
                self.write_block_style(*style);
                self.write_inlines(inlines);
            }
            Block::Paragraph { id, style, inlines } => {
                self.write_u8(1);
                self.write_str(id);
                self.write_block_style(*style);
                self.write_inlines(inlines);
            }
            Block::BlockQuote { id, style, inlines } => {
                self.write_u8(2);
                self.write_str(id);
                self.write_block_style(*style);
                self.write_inlines(inlines);
            }
            Block::ListItem {
                id,
                marker,
                depth,
                style,
                inlines,
            } => {
                self.write_u8(3);
                self.write_str(id);
                self.write_str(marker);
                self.write_u8(*depth);
                self.write_block_style(*style);
                self.write_inlines(inlines);
            }
            Block::CodeBlock { id, language, code } => {
                self.write_u8(4);
                self.write_str(id);
                self.write_str(language);
                self.write_str(code);
            }
            Block::Image {
                id,
                resource_path,
                alt,
                caption,
                width_px,
                height_px,
            } => {
                self.write_u8(5);
                self.write_str(id);
                self.write_str(resource_path);
                self.write_str(alt);
                self.write_str(caption);
                self.write_u32(*width_px);
                self.write_u32(*height_px);
            }
            Block::Table { id, rows } => {
                self.write_u8(6);
                self.write_str(id);
                self.write_u32(rows.len() as u32);
                for row in rows {
                    self.write_u8(u8::from(row.is_header));
                    self.write_u32(row.cells.len() as u32);
                    for cell in &row.cells {
                        self.write_u16(cell.col_span.max(1));
                        self.write_u16(cell.row_span.max(1));
                        self.write_u8(cell.align as u8);
                        self.write_inlines(&cell.inlines);
                    }
                }
            }
            Block::ThematicBreak => {
                self.write_u8(7);
            }
            Block::PageBreak => {
                self.write_u8(8);
            }
            Block::Svg {
                id,
                svg_xml,
                width_px,
                height_px,
                alt,
            } => {
                self.write_u8(9);
                self.write_str(id);
                self.write_str(svg_xml);
                self.write_u32(*width_px);
                self.write_u32(*height_px);
                self.write_str(alt);
            }
            Block::Math {
                id,
                source,
                format,
                display,
            } => {
                self.write_u8(10);
                self.write_str(id);
                self.write_u8(*format as u8);
                self.write_u8(u8::from(*display));
                self.write_str(source);
            }
            Block::Footnote { id, label, inlines } => {
                self.write_u8(11);
                self.write_str(id);
                self.write_str(label);
                self.write_inlines(inlines);
            }
        }
    }
}

struct Reader<'a> {
    bytes: &'a [u8],
    pos: usize,
    version: u16,
}

impl<'a> Reader<'a> {
    fn new(bytes: &'a [u8]) -> Self {
        Self {
            bytes,
            pos: 0,
            version: FORMAT_VERSION,
        }
    }

    fn take(&mut self, len: usize) -> Result<&'a [u8], String> {
        if self.pos + len > self.bytes.len() {
            return Err("Unexpected EOF decoding RBIR payload".to_string());
        }
        let slice = &self.bytes[self.pos..self.pos + len];
        self.pos += len;
        Ok(slice)
    }

    fn read_u8(&mut self) -> Result<u8, String> {
        Ok(self.take(1)?[0])
    }

    fn read_u16(&mut self) -> Result<u16, String> {
        let s = self.take(2)?;
        Ok(u16::from_le_bytes([s[0], s[1]]))
    }

    fn read_i16(&mut self) -> Result<i16, String> {
        let s = self.take(2)?;
        Ok(i16::from_le_bytes([s[0], s[1]]))
    }

    fn read_u32(&mut self) -> Result<u32, String> {
        let s = self.take(4)?;
        Ok(u32::from_le_bytes([s[0], s[1], s[2], s[3]]))
    }

    fn read_i32(&mut self) -> Result<i32, String> {
        let s = self.take(4)?;
        Ok(i32::from_le_bytes([s[0], s[1], s[2], s[3]]))
    }

    fn read_str(&mut self) -> Result<String, String> {
        let len = self.read_u32()? as usize;
        let bytes = self.take(len)?;
        std::str::from_utf8(bytes)
            .map(|s| s.to_string())
            .map_err(|e| format!("Invalid UTF-8 in RBIR string: {e}"))
    }

    fn read_inline_style(&mut self) -> Result<InlineStyle, String> {
        Ok(InlineStyle {
            flags: self.read_u16()?,
            color_argb: self.read_u32()?,
            scale_x100: self.read_u16()?,
        })
    }

    fn read_block_style(&mut self) -> Result<BlockStyle, String> {
        let align = TextAlign::from_u8(self.read_u8()?);
        let indent_em_x100 = self.read_i16()?;
        let margin_top_em_x100 = self.read_u16()?;
        let margin_bottom_em_x100 = self.read_u16()?;
        let direction = if self.version >= 3 {
            WritingDirection::from_u8(self.read_u8()?)
        } else {
            WritingDirection::Inherit
        };
        Ok(BlockStyle {
            align,
            indent_em_x100,
            margin_top_em_x100,
            margin_bottom_em_x100,
            direction,
        })
    }

    fn read_inlines(&mut self) -> Result<Vec<Inline>, String> {
        let count = self.read_u32()? as usize;
        let mut out = Vec::with_capacity(count.min(4096));
        for _ in 0..count {
            let tag = self.read_u8()?;
            let item = match tag {
                0 => Inline::Text {
                    text: self.read_str()?,
                    style: self.read_inline_style()?,
                },
                1 => Inline::Link {
                    text: self.read_str()?,
                    href: self.read_str()?,
                    style: self.read_inline_style()?,
                },
                2 => Inline::Ruby {
                    base: self.read_str()?,
                    annotation: self.read_str()?,
                },
                3 => Inline::InlineImage {
                    resource_path: self.read_str()?,
                    alt: self.read_str()?,
                },
                4 => Inline::LineBreak,
                5 => Inline::Math {
                    format: MathFormat::from_u8(self.read_u8()?),
                    source: self.read_str()?,
                },
                6 => Inline::InternalLink {
                    text: self.read_str()?,
                    chapter_index: self.read_i32()?,
                    anchor_id: self.read_str()?,
                    is_footnote: self.read_u8()? != 0,
                    style: self.read_inline_style()?,
                },
                other => return Err(format!("Unknown RBIR inline tag: {other}")),
            };
            out.push(item);
        }
        Ok(out)
    }

    fn read_block(&mut self) -> Result<Block, String> {
        let tag = self.read_u8()?;
        match tag {
            0 => Ok(Block::Heading {
                level: self.read_u8()?,
                id: self.read_str()?,
                style: self.read_block_style()?,
                inlines: self.read_inlines()?,
            }),
            1 => Ok(Block::Paragraph {
                id: self.read_str()?,
                style: self.read_block_style()?,
                inlines: self.read_inlines()?,
            }),
            2 => Ok(Block::BlockQuote {
                id: self.read_str()?,
                style: self.read_block_style()?,
                inlines: self.read_inlines()?,
            }),
            3 => Ok(Block::ListItem {
                id: self.read_str()?,
                marker: self.read_str()?,
                depth: self.read_u8()?,
                style: self.read_block_style()?,
                inlines: self.read_inlines()?,
            }),
            4 => Ok(Block::CodeBlock {
                id: self.read_str()?,
                language: self.read_str()?,
                code: self.read_str()?,
            }),
            5 => Ok(Block::Image {
                id: self.read_str()?,
                resource_path: self.read_str()?,
                alt: self.read_str()?,
                caption: self.read_str()?,
                width_px: self.read_u32()?,
                height_px: self.read_u32()?,
            }),
            6 => {
                let id = self.read_str()?;
                let row_count = self.read_u32()? as usize;
                let mut rows = Vec::with_capacity(row_count.min(1024));
                if self.version >= 3 {
                    for _ in 0..row_count {
                        let is_header = self.read_u8()? != 0;
                        let cell_count = self.read_u32()? as usize;
                        let mut cells = Vec::with_capacity(cell_count.min(64));
                        for _ in 0..cell_count {
                            let col_span = self.read_u16()?.max(1);
                            let row_span = self.read_u16()?.max(1);
                            let align = TextAlign::from_u8(self.read_u8()?);
                            let inlines = self.read_inlines()?;
                            cells.push(TableCell {
                                inlines,
                                col_span,
                                row_span,
                                align,
                            });
                        }
                        rows.push(TableRow { is_header, cells });
                    }
                } else {
                    for _ in 0..row_count {
                        let cell_count = self.read_u32()? as usize;
                        let mut cells = Vec::with_capacity(cell_count.min(64));
                        for _ in 0..cell_count {
                            cells.push(TableCell::plain(self.read_str()?));
                        }
                        rows.push(TableRow {
                            is_header: false,
                            cells,
                        });
                    }
                }
                Ok(Block::Table { id, rows })
            }
            7 => Ok(Block::ThematicBreak),
            8 => Ok(Block::PageBreak),
            9 => Ok(Block::Svg {
                id: self.read_str()?,
                svg_xml: self.read_str()?,
                width_px: self.read_u32()?,
                height_px: self.read_u32()?,
                alt: self.read_str()?,
            }),
            10 => Ok(Block::Math {
                id: self.read_str()?,
                format: MathFormat::from_u8(self.read_u8()?),
                display: self.read_u8()? != 0,
                source: self.read_str()?,
            }),
            11 => Ok(Block::Footnote {
                id: self.read_str()?,
                label: self.read_str()?,
                inlines: self.read_inlines()?,
            }),
            other => Err(format!("Unknown RBIR block tag: {other}")),
        }
    }
}

pub fn encode_manifest(manifest: &BookManifest) -> Vec<u8> {
    let mut w = Writer::new(512);
    w.buf.extend_from_slice(MAGIC);
    w.write_u16(FORMAT_VERSION);
    w.write_u8(KIND_MANIFEST);
    w.write_u8(manifest.format as u8);
    w.write_str(&manifest.title);
    w.write_str(&manifest.author);
    w.write_str(&manifest.language);
    w.write_str(&manifest.cover_resource);
    w.write_u8(manifest.fallback_reason as u8);
    w.write_str(&manifest.fallback_detail);
    w.write_u32(manifest.chapters.len() as u32);
    for ch in &manifest.chapters {
        w.write_u32(ch.index);
        w.write_str(&ch.href);
        w.write_str(&ch.title);
        w.write_u32(ch.estimated_chars);
    }
    w.write_u32(manifest.toc.len() as u32);
    for node in &manifest.toc {
        w.write_str(&node.title);
        w.write_str(&node.href);
        w.write_i32(node.chapter_index);
        w.write_str(&node.anchor_id);
        w.write_u8(node.level);
    }
    w.write_u8(manifest.writing_direction as u8);
    w.buf
}

pub fn decode_manifest(bytes: &[u8]) -> Result<BookManifest, String> {
    let mut r = Reader::new(bytes);
    if r.take(4)? != MAGIC {
        return Err("Invalid RBIR magic header".to_string());
    }
    let version = r.read_u16()?;
    if !(1..=FORMAT_VERSION).contains(&version) {
        return Err(format!("Unsupported RBIR version: {version}"));
    }
    r.version = version;
    let kind = r.read_u8()?;
    if kind != KIND_MANIFEST {
        return Err(format!("Expected manifest payload, got kind {kind}"));
    }
    let format = BookFormatKind::from_u8(r.read_u8()?);
    let title = r.read_str()?;
    let author = r.read_str()?;
    let language = r.read_str()?;
    let cover_resource = r.read_str()?;
    let fallback_reason = FallbackReason::from_u8(r.read_u8()?);
    let fallback_detail = r.read_str()?;
    let ch_count = r.read_u32()? as usize;
    let mut chapters = Vec::with_capacity(ch_count.min(4096));
    for _ in 0..ch_count {
        chapters.push(ChapterRef {
            index: r.read_u32()?,
            href: r.read_str()?,
            title: r.read_str()?,
            estimated_chars: r.read_u32()?,
        });
    }
    let toc_count = r.read_u32()? as usize;
    let mut toc = Vec::with_capacity(toc_count.min(8192));
    for _ in 0..toc_count {
        toc.push(TocNode {
            title: r.read_str()?,
            href: r.read_str()?,
            chapter_index: r.read_i32()?,
            anchor_id: r.read_str()?,
            level: r.read_u8()?,
        });
    }
    let writing_direction = if version >= 3 {
        WritingDirection::from_u8(r.read_u8()?)
    } else {
        WritingDirection::Inherit
    };
    Ok(BookManifest {
        format,
        title,
        author,
        language,
        cover_resource,
        fallback_reason,
        fallback_detail,
        chapters,
        toc,
        writing_direction,
    })
}

pub fn encode_chapter(chapter: &ChapterIr) -> Vec<u8> {
    let mut w = Writer::new(2048);
    w.buf.extend_from_slice(MAGIC);
    w.write_u16(FORMAT_VERSION);
    w.write_u8(KIND_CHAPTER);
    w.write_u32(chapter.chapter_index);
    w.write_str(&chapter.href);
    w.write_str(&chapter.title);
    w.write_u8(chapter.fallback_reason as u8);
    w.write_str(&chapter.fallback_detail);
    w.write_u32(chapter.blocks.len() as u32);
    for block in &chapter.blocks {
        w.write_block(block);
    }
    w.buf
}

pub fn decode_chapter(bytes: &[u8]) -> Result<ChapterIr, String> {
    let mut r = Reader::new(bytes);
    if r.take(4)? != MAGIC {
        return Err("Invalid RBIR magic header".to_string());
    }
    let version = r.read_u16()?;
    if !(1..=FORMAT_VERSION).contains(&version) {
        return Err(format!("Unsupported RBIR version: {version}"));
    }
    r.version = version;
    let kind = r.read_u8()?;
    if kind != KIND_CHAPTER {
        return Err(format!("Expected chapter payload, got kind {kind}"));
    }
    let chapter_index = r.read_u32()?;
    let href = r.read_str()?;
    let title = r.read_str()?;
    let fallback_reason = FallbackReason::from_u8(r.read_u8()?);
    let fallback_detail = r.read_str()?;
    let block_count = r.read_u32()? as usize;
    let mut blocks = Vec::with_capacity(block_count.min(16384));
    for _ in 0..block_count {
        blocks.push(r.read_block()?);
    }
    Ok(ChapterIr {
        chapter_index,
        href,
        title,
        fallback_reason,
        fallback_detail,
        blocks,
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn manifest_round_trip() {
        let manifest = BookManifest {
            format: BookFormatKind::Epub,
            title: "Three Body".to_string(),
            author: "Liu Cixin".to_string(),
            language: "zh-CN".to_string(),
            cover_resource: "images/cover.jpg".to_string(),
            fallback_reason: FallbackReason::None,
            fallback_detail: String::new(),
            chapters: vec![ChapterRef {
                index: 0,
                href: "text/ch01.xhtml".to_string(),
                title: "Chapter 1".to_string(),
                estimated_chars: 12000,
            }],
            toc: vec![TocNode {
                title: "Chapter 1".to_string(),
                href: "text/ch01.xhtml".to_string(),
                chapter_index: 0,
                anchor_id: "c1".to_string(),
                level: 0,
            }],
            writing_direction: WritingDirection::VerticalRl,
        };
        let encoded = encode_manifest(&manifest);
        let decoded = decode_manifest(&encoded).expect("decode manifest");
        assert_eq!(manifest, decoded);
    }

    #[test]
    fn chapter_round_trip() {
        let chapter = ChapterIr {
            chapter_index: 2,
            href: "text/ch03.xhtml".to_string(),
            title: "Chapter 3".to_string(),
            fallback_reason: FallbackReason::None,
            fallback_detail: String::new(),
            blocks: vec![
                Block::Heading {
                    level: 1,
                    id: "h1".to_string(),
                    style: BlockStyle {
                        align: TextAlign::Center,
                        direction: WritingDirection::Rtl,
                        ..Default::default()
                    },
                    inlines: vec![Inline::Text {
                        text: "Title".to_string(),
                        style: InlineStyle::default().with_flag(InlineStyle::BOLD),
                    }],
                },
                Block::Paragraph {
                    id: String::new(),
                    style: BlockStyle::default(),
                    inlines: vec![
                        Inline::plain("Hello "),
                        Inline::Link {
                            text: "world".to_string(),
                            href: "https://example.com".to_string(),
                            style: InlineStyle::default().with_flag(InlineStyle::ITALIC),
                        },
                        Inline::InternalLink {
                            text: "[1]".to_string(),
                            chapter_index: 2,
                            anchor_id: "fn1".to_string(),
                            is_footnote: true,
                            style: InlineStyle::default().with_flag(InlineStyle::SUP),
                        },
                        Inline::Ruby {
                            base: "漢".to_string(),
                            annotation: "かん".to_string(),
                        },
                        Inline::Math {
                            source: "x^2".to_string(),
                            format: MathFormat::Latex,
                        },
                    ],
                },
                Block::Image {
                    id: "img1".to_string(),
                    resource_path: "images/fig1.png".to_string(),
                    alt: "Diagram".to_string(),
                    caption: "Figure 1".to_string(),
                    width_px: 800,
                    height_px: 600,
                },
                Block::Table {
                    id: "tbl1".to_string(),
                    rows: vec![
                        TableRow {
                            is_header: true,
                            cells: vec![
                                TableCell {
                                    inlines: vec![Inline::Text {
                                        text: "A".to_string(),
                                        style: InlineStyle::default().with_flag(InlineStyle::BOLD),
                                    }],
                                    col_span: 2,
                                    row_span: 1,
                                    align: TextAlign::Center,
                                },
                                TableCell::plain("B"),
                            ],
                        },
                        TableRow::plain(vec!["1".to_string(), "2".to_string()], false),
                    ],
                },
                Block::Footnote {
                    id: "fn1".to_string(),
                    label: "1".to_string(),
                    inlines: vec![Inline::plain("Footnote body.")],
                },
                Block::Svg {
                    id: "svg1".to_string(),
                    svg_xml: "<svg viewBox=\"0 0 10 10\"><circle cx=\"5\" cy=\"5\" r=\"4\"/></svg>".to_string(),
                    width_px: 100,
                    height_px: 100,
                    alt: "Circle".to_string(),
                },
                Block::Math {
                    id: "m1".to_string(),
                    source: "<math><mfrac><mi>a</mi><mi>b</mi></mfrac></math>".to_string(),
                    format: MathFormat::MathMl,
                    display: true,
                },
                Block::ThematicBreak,
            ],
        };
        let encoded = encode_chapter(&chapter);
        let decoded = decode_chapter(&encoded).expect("decode chapter");
        assert_eq!(chapter, decoded);
    }
}
