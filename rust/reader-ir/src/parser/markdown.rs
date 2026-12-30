use std::collections::HashSet;
use std::path::{Path, PathBuf};

use pulldown_cmark::{Alignment, CodeBlockKind, Event, HeadingLevel, Options, Parser, Tag, TagEnd};

use crate::{
    Block, BlockStyle, BookFormatKind, BookManifest, ChapterIr, ChapterRef, FallbackReason,
    Inline, InlineStyle, MathFormat, RendererCapabilities, TableCell, TableRow, TextAlign,
    TocNode, WritingDirection,
};

use super::txt::{decode_bytes_to_utf8, estimate_chapter_chars, ParsedTextBook};

pub fn parse_markdown(path: &Path) -> Result<ParsedTextBook, String> {
    parse_markdown_with_caps(path, RendererCapabilities::default())
}

pub fn parse_markdown_with_caps(
    path: &Path,
    caps: RendererCapabilities,
) -> Result<ParsedTextBook, String> {
    let bytes = std::fs::read(path).map_err(|e| format!("Failed to read Markdown: {e}"))?;
    let fallback_title = path
        .file_stem()
        .and_then(|s| s.to_str())
        .unwrap_or("Untitled")
        .to_string();
    let mut book = parse_markdown_str_with_caps(
        &decode_bytes_to_utf8(&bytes),
        &fallback_title,
        caps,
    );
    book.base_dir = path.parent().map(PathBuf::from);
    Ok(book)
}

pub fn parse_markdown_str(raw: &str, fallback_title: &str) -> ParsedTextBook {
    parse_markdown_str_with_caps(raw, fallback_title, RendererCapabilities::default())
}

pub fn parse_markdown_str_with_caps(
    raw: &str,
    fallback_title: &str,
    caps: RendererCapabilities,
) -> ParsedTextBook {
    let mut options = Options::ENABLE_TABLES
        | Options::ENABLE_FOOTNOTES
        | Options::ENABLE_STRIKETHROUGH
        | Options::ENABLE_TASKLISTS;
    if caps.supports_math {
        options |= Options::ENABLE_MATH;
    }

    let parser = Parser::new_ext(raw, options);
    let mut builder = MdBuilder::new(fallback_title);
    for event in parser {
        builder.handle_event(event);
    }
    builder.finish()
}

struct ListState {
    next_index: Option<u64>,
}

struct PendingListItem {
    marker: String,
    depth: u8,
    inlines: Vec<Inline>,
    emitted: bool,
}

struct TableState {
    alignments: Vec<TextAlign>,
    rows: Vec<TableRow>,
    in_head: bool,
    current_cells: Vec<TableCell>,
    current_cell_inlines: Option<Vec<Inline>>,
}

struct MdBuilder {
    blocks: Vec<Block>,
    toc: Vec<TocNode>,
    used_anchors: HashSet<String>,
    title: String,
    found_h1: bool,
    style_stack: Vec<InlineStyle>,
    blockquote_depth: usize,
    heading: Option<(u8, Vec<Inline>, String)>,
    code_block: Option<(String, String)>,
    footnote_def: Option<(String, Vec<Inline>)>,
    list_stack: Vec<ListState>,
    list_items: Vec<PendingListItem>,
    table: Option<TableState>,
    para_inlines: Option<Vec<Inline>>,
    active_link: Option<(String, String)>,
    active_image: Option<(String, String)>,
}

impl MdBuilder {
    fn new(fallback_title: &str) -> Self {
        Self {
            blocks: Vec::new(),
            toc: Vec::new(),
            used_anchors: HashSet::new(),
            title: fallback_title.to_string(),
            found_h1: false,
            style_stack: vec![InlineStyle::default()],
            blockquote_depth: 0,
            heading: None,
            code_block: None,
            footnote_def: None,
            list_stack: Vec::new(),
            list_items: Vec::new(),
            table: None,
            para_inlines: None,
            active_link: None,
            active_image: None,
        }
    }

    fn cur_style(&self) -> InlineStyle {
        *self.style_stack.last().unwrap_or(&InlineStyle::default())
    }

    fn push_inline(&mut self, inline: Inline) {
        let target: &mut Vec<Inline> = if let Some(table) = self.table.as_mut() {
            if let Some(cell) = table.current_cell_inlines.as_mut() {
                cell
            } else {
                return;
            }
        } else if let Some((_, ref mut inlines, _)) = self.heading {
            inlines
        } else if let Some((_, ref mut inlines)) = self.footnote_def {
            inlines
        } else if let Some(ref mut inlines) = self.para_inlines {
            inlines
        } else if let Some(item) = self.list_items.last_mut() {
            &mut item.inlines
        } else {
            self.para_inlines = Some(Vec::new());
            self.para_inlines.as_mut().unwrap()
        };

        append_inline(target, inline);
    }

    fn push_text(&mut self, text: &str, style: InlineStyle) {
        if text.is_empty() {
            return;
        }
        if let Some((_, ref mut alt)) = self.active_image {
            alt.push_str(text);
            return;
        }
        if let Some((_, ref mut label)) = self.active_link {
            label.push_str(text);
            return;
        }
        if let Some((_, _, ref mut plain)) = self.heading {
            plain.push_str(text);
        }
        self.push_inline(Inline::Text {
            text: text.to_string(),
            style,
        });
    }

    fn flush_active_list_item(&mut self) {
        if let Some(item) = self.list_items.last_mut() {
            if !item.emitted && !item.inlines.is_empty() {
                let inlines = std::mem::take(&mut item.inlines);
                let marker = item.marker.clone();
                let depth = item.depth;
                item.emitted = true;
                self.blocks.push(Block::ListItem {
                    id: String::new(),
                    marker,
                    depth,
                    style: BlockStyle::default(),
                    inlines,
                });
            }
        }
    }

    fn flush_para(&mut self, keep_open: bool) {
        let taken = if keep_open {
            self.para_inlines.as_mut().map(std::mem::take)
        } else {
            self.para_inlines.take()
        };
        if let Some(inlines) = taken {
            if inlines.is_empty() {
                return;
            }
            if self.blockquote_depth > 0 {
                self.blocks.push(Block::BlockQuote {
                    id: String::new(),
                    style: BlockStyle::default(),
                    inlines,
                });
            } else if inlines.len() == 1 {
                if let Inline::InlineImage { resource_path, alt } = &inlines[0] {
                    self.blocks.push(Block::Image {
                        id: String::new(),
                        resource_path: resource_path.clone(),
                        alt: alt.clone(),
                        caption: String::new(),
                        width_px: 0,
                        height_px: 0,
                    });
                    return;
                }
                self.blocks.push(Block::Paragraph {
                    id: String::new(),
                    style: BlockStyle::default(),
                    inlines,
                });
            } else {
                self.blocks.push(Block::Paragraph {
                    id: String::new(),
                    style: BlockStyle::default(),
                    inlines,
                });
            }
        }
    }

    fn handle_event(&mut self, event: Event<'_>) {
        match event {
            Event::Start(tag) => self.handle_start(tag),
            Event::End(tag_end) => self.handle_end(tag_end),
            Event::Text(text) => {
                if let Some((_, ref mut code)) = self.code_block {
                    code.push_str(&text);
                } else {
                    let style = self.cur_style();
                    self.push_text(&text, style);
                }
            }
            Event::Code(code) => {
                let style = self.cur_style().with_flag(InlineStyle::CODE);
                self.push_text(&code, style);
            }
            Event::InlineMath(math) => {
                if let Some((_, ref mut alt)) = self.active_image {
                    alt.push_str(&math);
                } else if let Some((_, ref mut label)) = self.active_link {
                    label.push_str(&math);
                } else {
                    if let Some((_, _, ref mut plain)) = self.heading {
                        plain.push_str(&math);
                    }
                    self.push_inline(Inline::Math {
                        format: MathFormat::Latex,
                        source: math.to_string(),
                    });
                }
            }
            Event::DisplayMath(math) => {
                self.flush_active_list_item();
                let was_open = self.para_inlines.is_some();
                self.flush_para(was_open);
                let expr = math.trim();
                if !expr.is_empty() {
                    self.blocks.push(Block::Math {
                        id: String::new(),
                        format: MathFormat::Latex,
                        display: true,
                        source: expr.to_string(),
                    });
                }
            }
            Event::FootnoteReference(label) => {
                let style = self.cur_style().with_flag(InlineStyle::SUP);
                self.push_inline(Inline::InternalLink {
                    text: format!("[{label}]"),
                    chapter_index: 0,
                    anchor_id: format!("fn-{label}"),
                    is_footnote: true,
                    style,
                });
            }
            Event::TaskListMarker(checked) => {
                if let Some(item) = self.list_items.last_mut() {
                    item.marker = if checked { "☑" } else { "☐" }.to_string();
                }
            }
            Event::SoftBreak => {
                if let Some((_, ref mut code)) = self.code_block {
                    code.push('\n');
                } else {
                    let style = self.cur_style();
                    self.push_text(" ", style);
                }
            }
            Event::HardBreak => {
                if let Some((_, ref mut code)) = self.code_block {
                    code.push('\n');
                } else {
                    let style = self.cur_style();
                    self.push_text("\n", style);
                }
            }
            Event::Rule => {
                self.flush_active_list_item();
                self.flush_para(false);
                self.blocks.push(Block::ThematicBreak);
            }
            Event::Html(_) | Event::InlineHtml(_) => {}
        }
    }

    fn handle_start(&mut self, tag: Tag<'_>) {
        match tag {
            Tag::Paragraph => {
                if let Some((_, ref mut inlines)) = self.footnote_def {
                    if !inlines.is_empty() {
                        append_inline(
                            inlines,
                            Inline::Text {
                                text: " ".to_string(),
                                style: InlineStyle::default(),
                            },
                        );
                    }
                } else if !self.list_items.is_empty() && self.blockquote_depth == 0 {
                    if let Some(item) = self.list_items.last_mut() {
                        if !item.inlines.is_empty() {
                            append_inline(
                                &mut item.inlines,
                                Inline::Text {
                                    text: " ".to_string(),
                                    style: InlineStyle::default(),
                                },
                            );
                        }
                    }
                } else {
                    self.para_inlines = Some(Vec::new());
                }
            }
            Tag::Heading { level, .. } => {
                self.flush_active_list_item();
                self.flush_para(false);
                self.heading = Some((heading_level_u8(level), Vec::new(), String::new()));
            }
            Tag::BlockQuote(_) => {
                self.flush_active_list_item();
                self.flush_para(false);
                self.blockquote_depth += 1;
            }
            Tag::CodeBlock(kind) => {
                self.flush_active_list_item();
                self.flush_para(false);
                let language = match kind {
                    CodeBlockKind::Fenced(lang) => {
                        lang.split_whitespace().next().unwrap_or("").to_string()
                    }
                    CodeBlockKind::Indented => String::new(),
                };
                self.code_block = Some((language, String::new()));
            }
            Tag::List(start) => {
                self.flush_active_list_item();
                self.flush_para(false);
                self.list_stack.push(ListState { next_index: start });
            }
            Tag::Item => {
                let marker = if let Some(list) = self.list_stack.last_mut() {
                    if let Some(ref mut n) = list.next_index {
                        let m = format!("{n}.");
                        *n += 1;
                        m
                    } else {
                        "•".to_string()
                    }
                } else {
                    "•".to_string()
                };
                let depth = self.list_stack.len().saturating_sub(1).min(6) as u8;
                self.list_items.push(PendingListItem {
                    marker,
                    depth,
                    inlines: Vec::new(),
                    emitted: false,
                });
            }
            Tag::FootnoteDefinition(label) => {
                self.flush_active_list_item();
                self.flush_para(false);
                self.footnote_def = Some((label.to_string(), Vec::new()));
            }
            Tag::Table(alignments) => {
                self.flush_active_list_item();
                self.flush_para(false);
                let mapped = alignments
                    .into_iter()
                    .map(|a| match a {
                        Alignment::Left => TextAlign::Start,
                        Alignment::Center => TextAlign::Center,
                        Alignment::Right => TextAlign::End,
                        Alignment::None => TextAlign::Inherit,
                    })
                    .collect();
                self.table = Some(TableState {
                    alignments: mapped,
                    rows: Vec::new(),
                    in_head: false,
                    current_cells: Vec::new(),
                    current_cell_inlines: None,
                });
            }
            Tag::TableHead => {
                if let Some(table) = self.table.as_mut() {
                    table.in_head = true;
                    table.current_cells.clear();
                }
                let bold = self.cur_style().with_flag(InlineStyle::BOLD);
                self.style_stack.push(bold);
            }
            Tag::TableRow => {
                if let Some(table) = self.table.as_mut() {
                    table.current_cells.clear();
                }
            }
            Tag::TableCell => {
                if let Some(table) = self.table.as_mut() {
                    table.current_cell_inlines = Some(Vec::new());
                }
            }
            Tag::Strong => {
                let next = self.cur_style().with_flag(InlineStyle::BOLD);
                self.style_stack.push(next);
            }
            Tag::Emphasis => {
                let next = self.cur_style().with_flag(InlineStyle::ITALIC);
                self.style_stack.push(next);
            }
            Tag::Strikethrough => {
                let next = self.cur_style().with_flag(InlineStyle::STRIKE);
                self.style_stack.push(next);
            }
            Tag::Link { dest_url, .. } => {
                self.active_link = Some((dest_url.to_string(), String::new()));
            }
            Tag::Image { dest_url, .. } => {
                self.active_image = Some((dest_url.to_string(), String::new()));
            }
            _ => {}
        }
    }

    fn handle_end(&mut self, tag_end: TagEnd) {
        match tag_end {
            TagEnd::Paragraph => {
                self.flush_para(false);
            }
            TagEnd::Heading(_) => {
                if let Some((level, inlines, plain)) = self.heading.take() {
                    let plain_trimmed = plain.trim();
                    if level == 1 && !self.found_h1 && !plain_trimmed.is_empty() {
                        self.title = plain_trimmed.to_string();
                        self.found_h1 = true;
                    }
                    let base_slug = slugify_heading(plain_trimmed);
                    let anchor_id = if base_slug.is_empty() {
                        format!("h-{}", self.blocks.len())
                    } else if self.used_anchors.insert(base_slug.clone()) {
                        base_slug
                    } else {
                        let mut n = 2usize;
                        loop {
                            let candidate = format!("{base_slug}-{n}");
                            if self.used_anchors.insert(candidate.clone()) {
                                break candidate;
                            }
                            n += 1;
                        }
                    };
                    self.toc.push(TocNode {
                        title: plain_trimmed.to_string(),
                        href: format!("md:ch0#{anchor_id}"),
                        chapter_index: 0,
                        anchor_id: anchor_id.clone(),
                        level: level.saturating_sub(1),
                    });
                    self.blocks.push(Block::Heading {
                        level,
                        id: anchor_id,
                        style: BlockStyle::default(),
                        inlines,
                    });
                }
            }
            TagEnd::BlockQuote(_) => {
                self.flush_para(false);
                self.blockquote_depth = self.blockquote_depth.saturating_sub(1);
            }
            TagEnd::CodeBlock => {
                if let Some((language, code)) = self.code_block.take() {
                    let trimmed_code = code.strip_suffix('\n').unwrap_or(&code).to_string();
                    self.blocks.push(Block::CodeBlock {
                        id: String::new(),
                        language,
                        code: trimmed_code,
                    });
                }
            }
            TagEnd::List(_) => {
                self.list_stack.pop();
            }
            TagEnd::Item => {
                if let Some(item) = self.list_items.pop() {
                    if !item.emitted && !item.inlines.is_empty() {
                        self.blocks.push(Block::ListItem {
                            id: String::new(),
                            marker: item.marker,
                            depth: item.depth,
                            style: BlockStyle::default(),
                            inlines: item.inlines,
                        });
                    }
                }
            }
            TagEnd::FootnoteDefinition => {
                if let Some((label, inlines)) = self.footnote_def.take() {
                    self.blocks.push(Block::Footnote {
                        id: format!("fn-{label}"),
                        label,
                        inlines,
                    });
                }
            }
            TagEnd::TableCell => {
                if let Some(table) = self.table.as_mut() {
                    if let Some(inlines) = table.current_cell_inlines.take() {
                        let col_idx = table.current_cells.len();
                        let align = table
                            .alignments
                            .get(col_idx)
                            .copied()
                            .unwrap_or(TextAlign::Inherit);
                        table.current_cells.push(TableCell {
                            inlines,
                            col_span: 1,
                            row_span: 1,
                            align,
                        });
                    }
                }
            }
            TagEnd::TableHead => {
                if self.style_stack.len() > 1 {
                    self.style_stack.pop();
                }
                if let Some(table) = self.table.as_mut() {
                    if !table.current_cells.is_empty() {
                        let cells = std::mem::take(&mut table.current_cells);
                        table.rows.push(TableRow {
                            is_header: true,
                            cells,
                        });
                    }
                    table.in_head = false;
                }
            }
            TagEnd::TableRow => {
                if let Some(table) = self.table.as_mut() {
                    if !table.current_cells.is_empty() {
                        let cells = std::mem::take(&mut table.current_cells);
                        table.rows.push(TableRow {
                            is_header: false,
                            cells,
                        });
                    }
                }
            }
            TagEnd::Table => {
                if let Some(table) = self.table.take() {
                    if !table.rows.is_empty() {
                        self.blocks.push(Block::Table {
                            id: String::new(),
                            rows: table.rows,
                        });
                    }
                }
            }
            TagEnd::Strong | TagEnd::Emphasis | TagEnd::Strikethrough => {
                if self.style_stack.len() > 1 {
                    self.style_stack.pop();
                }
            }
            TagEnd::Link => {
                if let Some((dest_url, label)) = self.active_link.take() {
                    let display = if label.is_empty() {
                        dest_url.clone()
                    } else {
                        label
                    };
                    if let Some((_, _, ref mut plain)) = self.heading {
                        plain.push_str(&display);
                    }
                    let style = self.cur_style().with_flag(InlineStyle::UNDERLINE);
                    if let Some(anchor) = dest_url.strip_prefix('#') {
                        self.push_inline(Inline::InternalLink {
                            text: display,
                            chapter_index: 0,
                            anchor_id: anchor.to_string(),
                            is_footnote: false,
                            style,
                        });
                    } else {
                        self.push_inline(Inline::Link {
                            text: display,
                            href: dest_url,
                            style,
                        });
                    }
                }
            }
            TagEnd::Image => {
                if let Some((dest_url, alt)) = self.active_image.take() {
                    if let Some((_, ref mut link_label)) = self.active_link {
                        link_label.push_str(&alt);
                    } else if !dest_url.is_empty() {
                        self.push_inline(Inline::InlineImage {
                            resource_path: dest_url,
                            alt,
                        });
                    }
                }
            }
            _ => {}
        }
    }

    fn finish(mut self) -> ParsedTextBook {
        self.flush_para(false);
        while let Some(item) = self.list_items.pop() {
            if !item.emitted && !item.inlines.is_empty() {
                self.blocks.push(Block::ListItem {
                    id: String::new(),
                    marker: item.marker,
                    depth: item.depth,
                    style: BlockStyle::default(),
                    inlines: item.inlines,
                });
            }
        }

        let est_chars = estimate_chapter_chars(&self.blocks);
        let chapter = ChapterIr {
            chapter_index: 0,
            href: "md:ch0".to_string(),
            title: self.title.clone(),
            fallback_reason: FallbackReason::None,
            fallback_detail: String::new(),
            blocks: self.blocks,
        };

        let manifest = BookManifest {
            format: BookFormatKind::Markdown,
            title: self.title.clone(),
            author: String::new(),
            language: String::new(),
            cover_resource: String::new(),
            fallback_reason: FallbackReason::None,
            fallback_detail: String::new(),
            chapters: vec![ChapterRef {
                index: 0,
                href: "md:ch0".to_string(),
                title: self.title,
                estimated_chars: est_chars,
            }],
            toc: self.toc,
            writing_direction: WritingDirection::Inherit,
        };

        ParsedTextBook {
            manifest,
            chapters: vec![chapter],
            base_dir: None,
        }
    }
}

fn append_inline(target: &mut Vec<Inline>, inline: Inline) {
    if let Inline::Text { text, style } = inline {
        if let Some(Inline::Text {
            text: prev_text,
            style: prev_style,
        }) = target.last_mut()
        {
            if *prev_style == style {
                prev_text.push_str(&text);
                return;
            }
        }
        target.push(Inline::Text { text, style });
    } else {
        target.push(inline);
    }
}

fn heading_level_u8(level: HeadingLevel) -> u8 {
    match level {
        HeadingLevel::H1 => 1,
        HeadingLevel::H2 => 2,
        HeadingLevel::H3 => 3,
        HeadingLevel::H4 => 4,
        HeadingLevel::H5 => 5,
        HeadingLevel::H6 => 6,
    }
}

fn slugify_heading(text: &str) -> String {
    let mut out = String::with_capacity(text.len());
    let mut prev_dash = false;
    for ch in text.chars() {
        if ch.is_alphanumeric() {
            for lc in ch.to_lowercase() {
                out.push(lc);
            }
            prev_dash = false;
        } else if (ch.is_whitespace() || ch == '-' || ch == '_') && !out.is_empty() && !prev_dash {
            out.push('-');
            prev_dash = true;
        }
    }
    out.trim_end_matches('-').to_string()
}
