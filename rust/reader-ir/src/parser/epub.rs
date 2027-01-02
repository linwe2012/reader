use std::collections::{HashMap, HashSet};
use std::fs::File;
use std::io::Read;
use std::path::Path;

use flate2::read::ZlibDecoder;
use quick_xml::events::Event;
use quick_xml::Reader as XmlReader;
use crate::{
    BookFormatKind, BookManifest, ChapterIr, ChapterLayoutExt, ChapterRef, EmbeddedFontFace,
    FallbackReason, RendererCapabilities, SmilSyncPoint, TocNode, WritingDirection,
};
use zip::ZipArchive;

use super::css::{
    is_remote_href, normalize_archive_css_path, parse_stylesheet, CssStyleRule, ParsedStylesheet,
    MAX_IMPORT_DEPTH, MAX_RULES_PER_CHAPTER, MAX_STYLESHEET_BYTES, MAX_TOTAL_CSS_BYTES_PER_BOOK,
};
use super::html::{
    extract_stylesheet_links, is_safe_archive_entry_path, parse_html_to_chapter_with_caps,
    parse_html_to_chapter_with_layout, resolve_safe_archive_path, HtmlLayoutContext,
    HtmlLinkContext,
};
use super::smil::{
    parse_smil, MAX_SMIL_FILES_PER_BOOK, MAX_SMIL_FILE_BYTES, MAX_SMIL_SYNC_POINTS,
};
pub use super::build_semantic_outline_from_chapters;
use super::{
    html_has_heading_tag, should_replace_toc_with_semantic, toc_needs_semantic_scan,
    MAX_OUTLINE_SCAN_BYTES, MAX_OUTLINE_SCAN_CHAPTERS,
};

/// Maximum number of ZIP directory entries accepted from a single EPUB archive.
pub const MAX_ZIP_ENTRIES: usize = 20_000;
/// Maximum byte size read from a single EPUB metadata XML entry (container/encryption/OPF/nav/NCX).
pub const MAX_METADATA_XML_BYTES: usize = 16 * 1024 * 1024;
/// Maximum byte size read from a single EPUB chapter XHTML entry.
pub const MAX_CHAPTER_BYTES: usize = 32 * 1024 * 1024;
/// Maximum byte size read from a single EPUB binary resource (image/font/media).
pub const MAX_RESOURCE_BYTES: usize = 64 * 1024 * 1024;

#[derive(Debug, Clone)]
enum FontObfuscation {
    Idpf([u8; 20]),
    Adobe([u8; 16]),
}

pub struct EpubBook {
    archive: ZipArchive<File>,
    pub manifest: BookManifest,
    spine_hrefs: Vec<String>,
    href_to_chapter_idx: HashMap<String, i32>,
    css_manifest_hrefs: Vec<String>,
    smil_manifest_hrefs: Vec<String>,
    caps: RendererCapabilities,
    /// Bounded per-book cache of parsed local CSS stylesheets keyed by normalized archive path.
    css_cache: HashMap<String, ParsedStylesheet>,
    css_cached_bytes: usize,
    /// Font obfuscation algorithms keyed by normalized archive path (IDPF / Adobe).
    font_obfuscation: HashMap<String, FontObfuscation>,
}

#[derive(Debug, Clone)]
struct ManifestItem {
    href: String,
    media_type: String,
    properties: String,
    media_overlay: String,
}

impl EpubBook {
    pub fn open(path: &Path) -> Result<Self, String> {
        Self::open_with_caps(path, RendererCapabilities::default())
    }

    pub fn open_with_caps(path: &Path, caps: RendererCapabilities) -> Result<Self, String> {
        let file = File::open(path).map_err(|e| format!("Failed to open EPUB file: {e}"))?;
        let mut archive =
            ZipArchive::new(file).map_err(|e| format!("Invalid EPUB ZIP archive: {e}"))?;
        if archive.len() > MAX_ZIP_ENTRIES {
            return Err(format!(
                "EPUB archive has too many entries ({} > {MAX_ZIP_ENTRIES})",
                archive.len()
            ));
        }

        let mut fallback_reason = FallbackReason::None;
        let mut fallback_detail = String::new();

        // Check for DRM in META-INF/encryption.xml (keeping font obfuscation entries to unwrap lazily)
        let enc_xml_opt = read_zip_string_strict(
            &mut archive,
            "META-INF/encryption.xml",
            MAX_METADATA_XML_BYTES,
        )
        .ok()
        .flatten();
        if let Some(ref enc_xml) = enc_xml_opt {
            let lower = enc_xml.to_ascii_lowercase();
            let has_encrypted_data = lower.contains("encrypteddata");
            let only_font_obfuscation = lower.contains("ns/epub/encryption")
                || lower.contains("idpf.org/2008/embedding")
                || (lower.contains("adobe.com/adept") && !lower.contains("xhtml"));
            if has_encrypted_data && !only_font_obfuscation {
                fallback_reason = FallbackReason::DrmEncrypted;
                fallback_detail = "EPUB contains encrypted resources".to_string();
            }
        }

        // Locate OPF via META-INF/container.xml
        let opf_path = read_zip_string_strict(
            &mut archive,
            "META-INF/container.xml",
            MAX_METADATA_XML_BYTES,
        )
        .ok()
        .flatten()
        .and_then(|xml| parse_container_opf_path(&xml))
        .filter(|p| is_safe_archive_entry_path(p))
        .or_else(|| find_first_opf(&mut archive))
        .ok_or_else(|| "EPUB is missing OPF package document".to_string())?;

        let opf_xml = read_zip_string_strict(&mut archive, &opf_path, MAX_METADATA_XML_BYTES)?
            .ok_or_else(|| format!("Cannot read OPF at {opf_path}"))?;

        let parsed_opf = parse_opf(&opf_xml, &opf_path)?;
        if parsed_opf.is_fixed_layout && fallback_reason == FallbackReason::None {
            fallback_reason = FallbackReason::FixedLayout;
            fallback_detail = "EPUB declares rendition:layout pre-paginated (fixed layout)".to_string();
        }

        let mut spine_hrefs = Vec::with_capacity(parsed_opf.spine_ids.len());
        let mut chapters = Vec::with_capacity(parsed_opf.spine_ids.len());
        let mut href_to_chapter_idx: HashMap<String, i32> = HashMap::new();

        for idref in &parsed_opf.spine_ids {
            if let Some(item) = parsed_opf.items.get(idref) {
                let Some(resolved) = resolve_safe_archive_path(&opf_path, &item.href) else {
                    if fallback_reason == FallbackReason::None {
                        fallback_reason = FallbackReason::ParseError;
                        fallback_detail = format!("Unsafe EPUB spine resource path: {}", item.href);
                    }
                    continue;
                };
                let idx = spine_hrefs.len() as u32;
                let decoded_resolved = percent_decode(&resolved);
                let first_size = archive.by_name(&resolved).ok().map(|entry| entry.size());
                let entry_size = if first_size.is_some() {
                    first_size
                } else if decoded_resolved != resolved {
                    archive.by_name(&decoded_resolved).ok().map(|entry| entry.size())
                } else {
                    None
                };
                if entry_size.is_none() && fallback_reason == FallbackReason::None {
                    fallback_reason = FallbackReason::ParseError;
                    fallback_detail = format!("Missing EPUB spine resource: {resolved}");
                }
                let est_chars = entry_size
                    .map(|sz| (sz / 2).min(u32::MAX as u64) as u32)
                    .unwrap_or(0);
                href_to_chapter_idx.insert(resolved.clone(), idx as i32);
                if decoded_resolved != resolved {
                    href_to_chapter_idx.insert(decoded_resolved, idx as i32);
                }
                spine_hrefs.push(resolved.clone());
                chapters.push(ChapterRef {
                    index: idx,
                    href: resolved,
                    title: String::new(),
                    estimated_chars: est_chars,
                });
            } else if fallback_reason == FallbackReason::None {
                fallback_reason = FallbackReason::ParseError;
                fallback_detail = format!("EPUB spine references unknown manifest item: {idref}");
            }
        }

        // Parse TOC from EPUB3 nav first, else EPUB2 NCX
        let mut toc: Vec<TocNode> = Vec::new();
        if let Some(nav_href) = parsed_opf.nav_href.as_deref() {
            if let Some(nav_path) = resolve_safe_archive_path(&opf_path, nav_href) {
                if let Ok(Some(nav_html)) =
                    read_zip_string_strict(&mut archive, &nav_path, MAX_METADATA_XML_BYTES)
                {
                    toc = parse_epub3_nav_toc(&nav_html, &nav_path, &href_to_chapter_idx);
                }
            }
        }
        if toc.is_empty() {
            if let Some(ncx_href) = parsed_opf.ncx_href.as_deref() {
                if let Some(ncx_path) = resolve_safe_archive_path(&opf_path, ncx_href) {
                    if let Ok(Some(ncx_xml)) =
                        read_zip_string_strict(&mut archive, &ncx_path, MAX_METADATA_XML_BYTES)
                    {
                        toc = parse_ncx_toc(&ncx_xml, &ncx_path, &href_to_chapter_idx);
                    }
                }
            }
        }

        // Populate chapter titles from TOC
        for node in &toc {
            if node.chapter_index >= 0 {
                if let Some(ch) = chapters.get_mut(node.chapter_index as usize) {
                    if ch.title.is_empty() {
                        ch.title = node.title.clone();
                    }
                }
            }
        }
        // Carry forward the preceding TOC chapter title onto untitled spine splits
        // (common in Calibre-converted EPUBs where subsection splits share the book's <head><title>).
        let mut last_toc_title = String::new();
        for ch in &mut chapters {
            if !ch.title.is_empty() {
                last_toc_title = ch.title.clone();
            } else if !last_toc_title.is_empty() {
                ch.title = last_toc_title.clone();
            }
        }

        // Semantic outline fallback when publisher TOC is missing, single-entry, or flat
        // despite explicit h1–h3 heading hierarchy inside the chapters.
        if toc_needs_semantic_scan(&toc, chapters.len()) {
            let mut outline_chapters: Vec<ChapterIr> = Vec::with_capacity(chapters.len());
            let mut scanned_bytes = 0usize;
            for ch_ref in chapters.iter().take(MAX_OUTLINE_SCAN_CHAPTERS) {
                if scanned_bytes >= MAX_OUTLINE_SCAN_BYTES {
                    break;
                }
                let remaining = MAX_OUTLINE_SCAN_BYTES - scanned_bytes;
                let html_opt = read_zip_string_bounded(&mut archive, &ch_ref.href, remaining);
                let Some(html) = html_opt else {
                    outline_chapters.push(ChapterIr {
                        chapter_index: ch_ref.index,
                        href: ch_ref.href.clone(),
                        title: ch_ref.title.clone(),
                        fallback_reason: FallbackReason::None,
                        fallback_detail: String::new(),
                        blocks: Vec::new(),
                    });
                    continue;
                };
                scanned_bytes = scanned_bytes.saturating_add(html.len());
                if html_has_heading_tag(&html) || ch_ref.title.is_empty() {
                    outline_chapters.push(parse_html_to_chapter_with_caps(
                        &html,
                        ch_ref.index,
                        &ch_ref.href,
                        &ch_ref.title,
                        caps,
                    ));
                } else {
                    outline_chapters.push(ChapterIr {
                        chapter_index: ch_ref.index,
                        href: ch_ref.href.clone(),
                        title: ch_ref.title.clone(),
                        fallback_reason: FallbackReason::None,
                        fallback_detail: String::new(),
                        blocks: Vec::new(),
                    });
                }
            }
            let semantic = build_semantic_outline_from_chapters(&outline_chapters);
            if should_replace_toc_with_semantic(&toc, chapters.len(), &semantic) {
                toc = semantic;
                for node in &toc {
                    if node.chapter_index >= 0 {
                        if let Some(ch) = chapters.get_mut(node.chapter_index as usize) {
                            if ch.title.is_empty() {
                                ch.title = node.title.clone();
                            }
                        }
                    }
                }
            }
        }

        // Resolve cover resource path
        let cover_resource = parsed_opf
            .cover_href
            .as_deref()
            .and_then(|h| resolve_safe_archive_path(&opf_path, h))
            .unwrap_or_default();

        let fallback_title = path
            .file_stem()
            .and_then(|s| s.to_str())
            .unwrap_or("Untitled")
            .to_string();

        let manifest = BookManifest {
            format: BookFormatKind::Epub,
            title: if parsed_opf.title.is_empty() {
                fallback_title
            } else {
                parsed_opf.title
            },
            author: parsed_opf.author,
            language: parsed_opf.language,
            cover_resource,
            fallback_reason,
            fallback_detail,
            chapters,
            toc,
            writing_direction: parsed_opf.writing_direction,
        };

        let mut css_manifest_hrefs: Vec<String> = parsed_opf
            .items
            .values()
            .filter(|it| {
                it.media_type.eq_ignore_ascii_case("text/css")
                    || it.href.to_ascii_lowercase().ends_with(".css")
            })
            .filter_map(|it| resolve_safe_archive_path(&opf_path, &it.href))
            .collect();
        css_manifest_hrefs.sort();
        css_manifest_hrefs.dedup();

        // Collect SMIL Media Overlay documents in spine order first, then any remaining
        // manifest items declared as `application/smil+xml` (or ending in `.smil`).
        let mut smil_seen: HashSet<String> = HashSet::new();
        let mut smil_manifest_hrefs: Vec<String> = Vec::new();
        for idref in &parsed_opf.spine_ids {
            if smil_manifest_hrefs.len() >= MAX_SMIL_FILES_PER_BOOK {
                break;
            }
            if let Some(item) = parsed_opf.items.get(idref) {
                let overlay_id = item.media_overlay.trim();
                if !overlay_id.is_empty() {
                    if let Some(overlay_item) = parsed_opf.items.get(overlay_id) {
                        if let Some(resolved) =
                            resolve_safe_archive_path(&opf_path, &overlay_item.href)
                        {
                            if smil_seen.insert(resolved.clone()) {
                                smil_manifest_hrefs.push(resolved);
                            }
                        }
                    }
                }
            }
        }
        let mut extra_smil: Vec<String> = parsed_opf
            .items
            .values()
            .filter(|it| {
                it.media_type.eq_ignore_ascii_case("application/smil+xml")
                    || it.href.to_ascii_lowercase().ends_with(".smil")
            })
            .filter_map(|it| resolve_safe_archive_path(&opf_path, &it.href))
            .collect();
        extra_smil.sort();
        for p in extra_smil {
            if smil_manifest_hrefs.len() >= MAX_SMIL_FILES_PER_BOOK {
                break;
            }
            if smil_seen.insert(p.clone()) {
                smil_manifest_hrefs.push(p);
            }
        }

        let font_obfuscation = enc_xml_opt
            .as_deref()
            .map(|xml| parse_font_obfuscation_map(xml, &parsed_opf.unique_identifier))
            .unwrap_or_default();

        Ok(Self {
            archive,
            manifest,
            spine_hrefs,
            href_to_chapter_idx,
            css_manifest_hrefs,
            smil_manifest_hrefs,
            caps,
            css_cache: HashMap::new(),
            css_cached_bytes: 0,
            font_obfuscation,
        })
    }

    pub fn load_chapter(&mut self, chapter_index: u32) -> Result<ChapterIr, String> {
        let (chapter, _) = self.load_chapter_with_layout(chapter_index, 0)?;
        Ok(chapter)
    }

    /// Reads only the raw XHTML string and manifest fallback title for `chapter_index`,
    /// skipping CSS stylesheet loading and full IR construction.
    pub fn read_chapter_html(&mut self, chapter_index: u32) -> Result<(String, String), String> {
        let idx = chapter_index as usize;
        let href = self
            .spine_hrefs
            .get(idx)
            .ok_or_else(|| format!("Chapter index {chapter_index} out of bounds"))?
            .clone();
        let fallback_title = self
            .manifest
            .chapters
            .get(idx)
            .map(|c| c.title.clone())
            .unwrap_or_default();
        let html = read_zip_string_strict(&mut self.archive, &href, MAX_CHAPTER_BYTES)?
            .ok_or_else(|| format!("EPUB chapter not found in archive: {href}"))?;
        Ok((html, fallback_title))
    }

    pub fn load_chapter_with_layout(
        &mut self,
        chapter_index: u32,
        feature_mask: u32,
    ) -> Result<(ChapterIr, Option<ChapterLayoutExt>), String> {
        let idx = chapter_index as usize;
        let href = self
            .spine_hrefs
            .get(idx)
            .ok_or_else(|| format!("Chapter index {chapter_index} out of bounds"))?
            .clone();
        let fallback_title = self
            .manifest
            .chapters
            .get(idx)
            .map(|c| c.title.clone())
            .unwrap_or_default();
        let html = read_zip_string_strict(&mut self.archive, &href, MAX_CHAPTER_BYTES)?
            .ok_or_else(|| format!("EPUB chapter not found in archive: {href}"))?;

        let (linked_rules, saw_remote_css) = self.load_linked_css_for_chapter(&href, &html);

        let layout_ctx = HtmlLayoutContext {
            link_ctx: HtmlLinkContext {
                href_to_chapter: Some(&self.href_to_chapter_idx),
                filepos_chapters: None,
            },
            linked_stylesheets: &linked_rules,
            saw_remote_stylesheet: saw_remote_css,
            feature_mask,
        };
        Ok(parse_html_to_chapter_with_layout(
            &html,
            chapter_index,
            &href,
            &fallback_title,
            self.caps,
            &layout_ctx,
        ))
    }

    fn load_linked_css_for_chapter(
        &mut self,
        chapter_href: &str,
        html: &str,
    ) -> (Vec<CssStyleRule>, bool) {
        let links = extract_stylesheet_links(html);
        if links.is_empty() {
            return (Vec::new(), false);
        }
        let mut combined: Vec<CssStyleRule> = Vec::new();
        let mut saw_remote = false;
        let mut visited: HashSet<String> = HashSet::new();
        let mut order_offset: u32 = 0;

        for raw_href in links {
            if is_remote_href(&raw_href) {
                saw_remote = true;
                continue;
            }
            let Some(norm_path) = normalize_archive_css_path(chapter_href, &raw_href) else {
                continue;
            };
            self.collect_css_rules_recursive(
                &norm_path,
                0,
                &mut visited,
                &mut combined,
                &mut saw_remote,
                &mut order_offset,
            );
            if combined.len() >= MAX_RULES_PER_CHAPTER {
                break;
            }
        }
        (combined, saw_remote)
    }

    fn collect_css_rules_recursive(
        &mut self,
        norm_path: &str,
        depth: usize,
        visited: &mut HashSet<String>,
        out_rules: &mut Vec<CssStyleRule>,
        saw_remote: &mut bool,
        order_offset: &mut u32,
    ) {
        if depth > MAX_IMPORT_DEPTH || out_rules.len() >= MAX_RULES_PER_CHAPTER {
            return;
        }
        if !visited.insert(norm_path.to_string()) {
            // Cycle detected — reject safely.
            return;
        }
        let sheet = if let Some(cached) = self.css_cache.get(norm_path) {
            cached.clone()
        } else {
            let Some(raw_css) = read_zip_string_bounded(
                &mut self.archive,
                norm_path,
                MAX_STYLESHEET_BYTES,
            ) else {
                return;
            };
            let mut local_order = 0u32;
            let parsed = parse_stylesheet(&raw_css, &mut local_order);
            if self.css_cached_bytes.saturating_add(raw_css.len()) <= MAX_TOTAL_CSS_BYTES_PER_BOOK {
                self.css_cached_bytes += raw_css.len();
                self.css_cache.insert(norm_path.to_string(), parsed.clone());
            }
            parsed
        };

        if sheet.saw_remote_import {
            *saw_remote = true;
        }

        // @import rules apply before rules in the importing sheet (CSS spec order).
        for import_href in &sheet.imports {
            if is_remote_href(import_href) {
                *saw_remote = true;
                continue;
            }
            if let Some(child_path) = normalize_archive_css_path(norm_path, import_href) {
                self.collect_css_rules_recursive(
                    &child_path,
                    depth + 1,
                    visited,
                    out_rules,
                    saw_remote,
                    order_offset,
                );
            }
        }

        for mut rule in sheet.rules {
            if out_rules.len() >= MAX_RULES_PER_CHAPTER {
                break;
            }
            rule.order = *order_offset;
            *order_offset = order_offset.saturating_add(1);
            out_rules.push(rule);
        }
    }

    /// Collects all embedded `@font-face` declarations from the EPUB's CSS stylesheets
    /// (and their `@import` chains), resolved to verified archive resource paths.
    pub fn list_font_faces(&mut self) -> Vec<EmbeddedFontFace> {
        let mut seen_queued: HashSet<&str> = self
            .css_manifest_hrefs
            .iter()
            .map(String::as_str)
            .collect();
        let mut queue: Vec<(String, usize)> = self
            .css_manifest_hrefs
            .iter()
            .map(|p| (p.clone(), 0))
            .collect();
        for cached_path in self.css_cache.keys() {
            if seen_queued.insert(cached_path.as_str()) {
                queue.push((cached_path.clone(), 0));
            }
        }
        let mut visited: HashSet<String> = HashSet::new();
        let mut seen_keys: HashSet<(String, u16, bool, String)> = HashSet::new();
        let mut out: Vec<EmbeddedFontFace> = Vec::new();
        let mut idx = 0;
        while idx < queue.len() && out.len() < 64 {
            let (sheet_path, depth) = queue[idx].clone();
            idx += 1;
            if depth > MAX_IMPORT_DEPTH || !visited.insert(sheet_path.clone()) {
                continue;
            }
            let sheet = if let Some(cached) = self.css_cache.get(&sheet_path) {
                cached.clone()
            } else {
                let Some(raw_css) = read_zip_string_bounded(
                    &mut self.archive,
                    &sheet_path,
                    MAX_STYLESHEET_BYTES,
                ) else {
                    continue;
                };
                let mut local_order = 0u32;
                let parsed = parse_stylesheet(&raw_css, &mut local_order);
                if self.css_cached_bytes.saturating_add(raw_css.len()) <= MAX_TOTAL_CSS_BYTES_PER_BOOK {
                    self.css_cached_bytes += raw_css.len();
                    self.css_cache.insert(sheet_path.clone(), parsed.clone());
                }
                parsed
            };
            for import_href in &sheet.imports {
                if !is_remote_href(import_href) {
                    if let Some(child_path) = normalize_archive_css_path(&sheet_path, import_href) {
                        queue.push((child_path, depth + 1));
                    }
                }
            }
            for ff in &sheet.font_faces {
                if out.len() >= 64 {
                    break;
                }
                let Some(resolved) = normalize_archive_css_path(&sheet_path, &ff.src_href) else {
                    continue;
                };
                let decoded = percent_decode(&resolved);
                let archive_path = if self.archive.index_for_name(&resolved).is_some() {
                    resolved
                } else if decoded != resolved && self.archive.index_for_name(&decoded).is_some() {
                    decoded
                } else {
                    continue;
                };
                let key = (
                    ff.family.to_ascii_lowercase(),
                    ff.weight,
                    ff.italic,
                    archive_path.clone(),
                );
                if seen_keys.insert(key) {
                    out.push(EmbeddedFontFace {
                        family: ff.family.clone(),
                        resource_path: archive_path,
                        weight: ff.weight,
                        italic: ff.italic,
                    });
                }
            }
        }
        out
    }

    /// Loads all EPUB 3 Media Overlay (`.smil`) sync points referenced by the manifest,
    /// in spine order followed by any remaining `application/smil+xml` manifest items.
    pub fn load_media_overlays(&mut self) -> Vec<SmilSyncPoint> {
        if self.smil_manifest_hrefs.is_empty() {
            return Vec::new();
        }
        let paths = self.smil_manifest_hrefs.clone();
        let mut out = Vec::new();
        for smil_path in paths {
            let remaining = MAX_SMIL_SYNC_POINTS.saturating_sub(out.len());
            if remaining == 0 {
                break;
            }
            let Some(xml) =
                read_zip_string_bounded(&mut self.archive, &smil_path, MAX_SMIL_FILE_BYTES)
            else {
                continue;
            };
            out.extend(parse_smil(&xml, &smil_path, remaining));
        }
        out
    }

    pub fn load_resource(&mut self, resource_path: &str) -> Result<Vec<u8>, String> {
        if !is_safe_archive_entry_path(resource_path) {
            return Err(format!("Unsafe EPUB resource path: {resource_path}"));
        }
        let clean = resource_path.trim_start_matches('/');
        let mut raw = read_zip_bytes_strict(&mut self.archive, clean, MAX_RESOURCE_BYTES)?
            .ok_or_else(|| format!("EPUB resource not found: {resource_path}"))?;
        // Transparently de-obfuscate IDPF/Adobe embedded fonts if listed in META-INF/encryption.xml.
        let decoded_key = percent_decode(clean);
        if let Some(obf) = self
            .font_obfuscation
            .get(clean)
            .or_else(|| self.font_obfuscation.get(&decoded_key))
        {
            deobfuscate_font_in_place(&mut raw, obf);
        }
        // Transparently unwrap WOFF 1.0 (`wOFF`) and WOFF 2.0 (`wOF2`) containers to raw SFNT (TTF/OTF).
        if raw.len() >= 44 && &raw[0..4] == b"wOFF" {
            if let Some(sfnt) = unwrap_woff1_to_sfnt(&raw) {
                return Ok(sfnt);
            }
        } else if raw.len() >= 48 && &raw[0..4] == b"wOF2" {
            if let Ok(sfnt) = wuff::decompress_woff2(&raw) {
                return Ok(sfnt);
            }
        }
        Ok(raw)
    }
}

/// Unwraps a WOFF 1.0 font container (`wOFF`) into a standard SFNT (`.ttf` / `.otf`) byte stream.
fn unwrap_woff1_to_sfnt(woff: &[u8]) -> Option<Vec<u8>> {
    if woff.len() < 44 || &woff[0..4] != b"wOFF" {
        return None;
    }
    let flavor = u32::from_be_bytes([woff[4], woff[5], woff[6], woff[7]]);
    let num_tables = u16::from_be_bytes([woff[12], woff[13]]) as usize;
    let total_sfnt_size = u32::from_be_bytes([woff[16], woff[17], woff[18], woff[19]]) as usize;
    if num_tables == 0 || num_tables > 512 || total_sfnt_size > 32 * 1024 * 1024 {
        return None;
    }
    let dir_end = 44usize.checked_add(num_tables.checked_mul(20)?)?;
    if dir_end > woff.len() {
        return None;
    }

    // Compute SFNT searchRange, entrySelector, rangeShift
    let mut max_pow2 = 1u16;
    let mut entry_selector = 0u16;
    while (max_pow2 as usize) * 2 <= num_tables {
        max_pow2 *= 2;
        entry_selector += 1;
    }
    let search_range = max_pow2 * 16;
    let range_shift = (num_tables as u16) * 16 - search_range;

    let header_len = 12 + num_tables * 16;
    let mut out = Vec::with_capacity(total_sfnt_size.max(header_len));
    out.extend_from_slice(&flavor.to_be_bytes());
    out.extend_from_slice(&(num_tables as u16).to_be_bytes());
    out.extend_from_slice(&search_range.to_be_bytes());
    out.extend_from_slice(&entry_selector.to_be_bytes());
    out.extend_from_slice(&range_shift.to_be_bytes());
    // Reserve space for SFNT table directory
    out.resize(header_len, 0);

    for i in 0..num_tables {
        let rec = 44 + i * 20;
        let tag = &woff[rec..rec + 4];
        let offset = u32::from_be_bytes([woff[rec + 4], woff[rec + 5], woff[rec + 6], woff[rec + 7]]) as usize;
        let comp_len = u32::from_be_bytes([woff[rec + 8], woff[rec + 9], woff[rec + 10], woff[rec + 11]]) as usize;
        let orig_len = u32::from_be_bytes([woff[rec + 12], woff[rec + 13], woff[rec + 14], woff[rec + 15]]) as usize;
        let orig_checksum = &woff[rec + 16..rec + 20];
        let end = offset.checked_add(comp_len)?;
        if end > woff.len() || orig_len > 32 * 1024 * 1024 {
            return None;
        }
        let table_offset = out.len() as u32;
        if comp_len < orig_len {
            let decoder = ZlibDecoder::new(&woff[offset..end]);
            let mut decompressed = Vec::with_capacity(orig_len.min(1024 * 1024));
            decoder
                .take((orig_len as u64).saturating_add(1))
                .read_to_end(&mut decompressed)
                .ok()?;
            if decompressed.len() != orig_len {
                return None;
            }
            out.extend_from_slice(&decompressed);
        } else if comp_len == orig_len {
            out.extend_from_slice(&woff[offset..end]);
        } else {
            return None;
        }
        // Pad table to 4-byte boundary
        while out.len() % 4 != 0 {
            out.push(0);
        }
        let sfnt_rec = 12 + i * 16;
        out[sfnt_rec..sfnt_rec + 4].copy_from_slice(tag);
        out[sfnt_rec + 4..sfnt_rec + 8].copy_from_slice(orig_checksum);
        out[sfnt_rec + 8..sfnt_rec + 12].copy_from_slice(&table_offset.to_be_bytes());
        out[sfnt_rec + 12..sfnt_rec + 16].copy_from_slice(&(orig_len as u32).to_be_bytes());
    }

    Some(out)
}

fn decode_xml_bytes(buf: &[u8]) -> String {
    if let Some((enc, bom_len)) = encoding_rs::Encoding::for_bom(buf) {
        let (decoded, _, _) = enc.decode(&buf[bom_len..]);
        return decoded.into_owned();
    }
    String::from_utf8_lossy(buf).into_owned()
}

/// Reads a ZIP entry strictly bounded by `max_bytes` using `Read::take(max_bytes + 1)`
/// so deceptive ZIP headers declaring tiny uncompressed sizes cannot trigger OOM.
fn read_zip_bytes_strict(
    archive: &mut ZipArchive<File>,
    name: &str,
    max_bytes: usize,
) -> Result<Option<Vec<u8>>, String> {
    if !is_safe_archive_entry_path(name) {
        return Err(format!("Unsafe EPUB archive path: {name}"));
    }
    let clean = name.trim_start_matches('/');
    let limit = (max_bytes as u64).saturating_add(1);
    let read_entry = |entry: zip::read::ZipFile<'_, File>, label: &str| -> Result<Vec<u8>, String> {
        let mut buf = Vec::with_capacity(entry.size().min(max_bytes as u64).min(1024 * 1024) as usize);
        entry
            .take(limit)
            .read_to_end(&mut buf)
            .map_err(|e| format!("Failed reading EPUB entry {label}: {e}"))?;
        if buf.len() > max_bytes {
            return Err(format!(
                "EPUB entry {label} exceeds maximum allowed size ({max_bytes} bytes)"
            ));
        }
        Ok(buf)
    };

    if let Ok(entry) = archive.by_name(clean) {
        return read_entry(entry, clean).map(Some);
    }
    let decoded = percent_decode(clean);
    if decoded != clean && is_safe_archive_entry_path(&decoded) {
        if let Ok(entry) = archive.by_name(&decoded) {
            return read_entry(entry, &decoded).map(Some);
        }
    }
    Ok(None)
}

fn read_zip_string_strict(
    archive: &mut ZipArchive<File>,
    name: &str,
    max_bytes: usize,
) -> Result<Option<String>, String> {
    read_zip_bytes_strict(archive, name, max_bytes)
        .map(|opt| opt.map(|buf| decode_xml_bytes(&buf)))
}

fn read_zip_string_bounded(
    archive: &mut ZipArchive<File>,
    name: &str,
    max_bytes: usize,
) -> Option<String> {
    if !is_safe_archive_entry_path(name) {
        return None;
    }
    let clean = name.trim_start_matches('/');
    let mut buf = Vec::new();
    if let Ok(entry) = archive.by_name(clean) {
        if entry.take(max_bytes as u64).read_to_end(&mut buf).is_ok() {
            return Some(decode_xml_bytes(&buf));
        }
    }
    let decoded = percent_decode(clean);
    if decoded != clean && is_safe_archive_entry_path(&decoded) {
        if let Ok(entry) = archive.by_name(&decoded) {
            buf.clear();
            if entry.take(max_bytes as u64).read_to_end(&mut buf).is_ok() {
                return Some(decode_xml_bytes(&buf));
            }
        }
    }
    None
}

fn find_first_opf(archive: &mut ZipArchive<File>) -> Option<String> {
    for i in 0..archive.len() {
        if let Some(name) = archive.name_for_index(i) {
            if name.to_ascii_lowercase().ends_with(".opf") && is_safe_archive_entry_path(name) {
                return Some(name.to_string());
            }
        }
    }
    None
}

fn parse_container_opf_path(xml: &str) -> Option<String> {
    let mut reader = XmlReader::from_str(xml);
    let mut buf = Vec::new();
    loop {
        match reader.read_event_into(&mut buf) {
            Ok(Event::Start(ref e)) | Ok(Event::Empty(ref e)) => {
                if local_name(e.name().as_ref()).eq_ignore_ascii_case("rootfile") {
                    for attr in e.attributes().flatten() {
                        if local_name(attr.key.as_ref()).eq_ignore_ascii_case("full-path") {
                            if let Ok(val) = attr.unescape_value() {
                                return Some(val.into_owned());
                            }
                        }
                    }
                }
            }
            Ok(Event::Eof) | Err(_) => break,
            _ => {}
        }
        buf.clear();
    }
    None
}

struct ParsedOpf {
    title: String,
    author: String,
    language: String,
    unique_identifier: String,
    is_fixed_layout: bool,
    writing_direction: WritingDirection,
    cover_href: Option<String>,
    nav_href: Option<String>,
    ncx_href: Option<String>,
    items: HashMap<String, ManifestItem>,
    spine_ids: Vec<String>,
}

fn parse_writing_mode_str(val: &str) -> Option<WritingDirection> {
    match val.trim().to_ascii_lowercase().as_str() {
        "horizontal-rl" | "rtl" => Some(WritingDirection::Rtl),
        "horizontal-lr" | "ltr" => Some(WritingDirection::Ltr),
        "vertical-rl" => Some(WritingDirection::VerticalRl),
        "vertical-lr" => Some(WritingDirection::VerticalLr),
        _ => None,
    }
}

fn is_rtl_language(lang: &str) -> bool {
    let primary = lang
        .trim()
        .split(['-', '_'])
        .next()
        .unwrap_or("")
        .to_ascii_lowercase();
    matches!(primary.as_str(), "ar" | "he" | "iw" | "fa" | "ur" | "ps" | "yi")
}

fn is_cjk_language(lang: &str) -> bool {
    let primary = lang
        .trim()
        .split(['-', '_'])
        .next()
        .unwrap_or("")
        .to_ascii_lowercase();
    matches!(primary.as_str(), "ja" | "zh" | "ko")
}

fn parse_opf(xml: &str, _opf_path: &str) -> Result<ParsedOpf, String> {
    let mut reader = XmlReader::from_str(xml);
    let mut buf = Vec::new();

    let mut title = String::new();
    let mut author = String::new();
    let mut language = String::new();
    let mut package_lang = String::new();
    let mut unique_id_attr: Option<String> = None;
    let mut unique_identifier = String::new();
    let mut first_identifier = String::new();
    let mut cur_identifier_matches_uid = false;
    let mut is_fixed_layout = false;
    let mut writing_direction = WritingDirection::Inherit;
    let mut spine_rtl = false;
    let mut cover_id: Option<String> = None;
    let mut cover_href: Option<String> = None;
    let mut nav_href: Option<String> = None;
    let mut ncx_id: Option<String> = None;
    let mut items: HashMap<String, ManifestItem> = HashMap::new();
    let mut spine_ids: Vec<String> = Vec::new();

    let mut cur_meta_tag: Option<String> = None;
    let mut cur_meta_property: Option<String> = None;

    loop {
        match reader.read_event_into(&mut buf) {
            Ok(Event::Start(ref e)) => {
                let tag = local_name(e.name().as_ref()).to_ascii_lowercase();
                match tag.as_str() {
                    "package" => {
                        for attr in e.attributes().flatten() {
                            let k = local_name(attr.key.as_ref()).to_ascii_lowercase();
                            if k == "unique-identifier" {
                                if let Ok(v) = attr.unescape_value() {
                                    let trimmed = v.trim();
                                    if !trimmed.is_empty() {
                                        unique_id_attr = Some(trimmed.to_string());
                                    }
                                }
                            } else if k == "lang" && package_lang.is_empty() {
                                if let Ok(v) = attr.unescape_value() {
                                    let trimmed = v.trim();
                                    if !trimmed.is_empty() {
                                        package_lang = trimmed.to_string();
                                    }
                                }
                            }
                        }
                    }
                    "identifier" => {
                        cur_meta_tag = Some(tag);
                        cur_identifier_matches_uid = false;
                        if let Some(ref uid_ref) = unique_id_attr {
                            for attr in e.attributes().flatten() {
                                let k = local_name(attr.key.as_ref()).to_ascii_lowercase();
                                if k == "id" {
                                    if let Ok(v) = attr.unescape_value() {
                                        if v.trim() == uid_ref.as_str() {
                                            cur_identifier_matches_uid = true;
                                        }
                                    }
                                }
                            }
                        }
                    }
                    "title" | "creator" | "language" => {
                        cur_meta_tag = Some(tag);
                    }
                    "meta" => {
                        let mut prop = String::new();
                        let mut name = String::new();
                        let mut content = String::new();
                        for attr in e.attributes().flatten() {
                            let k = local_name(attr.key.as_ref()).to_ascii_lowercase();
                            let v = attr.unescape_value().map(|c| c.into_owned()).unwrap_or_default();
                            match k.as_str() {
                                "property" => prop = v,
                                "name" => name = v,
                                "content" => content = v,
                                _ => {}
                            }
                        }
                        if name.eq_ignore_ascii_case("cover") && !content.is_empty() {
                            cover_id = Some(content.clone());
                        }
                        if name.eq_ignore_ascii_case("fixed-layout") && content.eq_ignore_ascii_case("true") {
                            is_fixed_layout = true;
                        }
                        if name.eq_ignore_ascii_case("primary-writing-mode") {
                            if let Some(dir) = parse_writing_mode_str(&content) {
                                writing_direction = dir;
                            }
                        }
                        if !prop.is_empty() {
                            cur_meta_property = Some(prop);
                        }
                    }
                    "spine" => {
                        for attr in e.attributes().flatten() {
                            let k = local_name(attr.key.as_ref()).to_ascii_lowercase();
                            if let Ok(v) = attr.unescape_value() {
                                if k == "toc" {
                                    ncx_id = Some(v.into_owned());
                                } else if k == "page-progression-direction" {
                                    if v.eq_ignore_ascii_case("rtl") {
                                        spine_rtl = true;
                                    } else if v.eq_ignore_ascii_case("ltr")
                                        && writing_direction == WritingDirection::Inherit
                                    {
                                        writing_direction = WritingDirection::Ltr;
                                    }
                                }
                            }
                        }
                    }
                    "item" => {
                        if let Some((id, item)) = read_manifest_item(e) {
                            if item.properties.split_whitespace().any(|p| p == "nav") {
                                nav_href = Some(item.href.clone());
                            }
                            if item.properties.split_whitespace().any(|p| p == "cover-image") {
                                cover_href = Some(item.href.clone());
                            }
                            items.insert(id, item);
                        }
                    }
                    "itemref" => {
                        if let Some(idref) = read_itemref_id(e) {
                            spine_ids.push(idref);
                        }
                    }
                    _ => {}
                }
            }
            Ok(Event::Empty(ref e)) => {
                let tag = local_name(e.name().as_ref()).to_ascii_lowercase();
                match tag.as_str() {
                    "meta" => {
                        let mut name = String::new();
                        let mut content = String::new();
                        for attr in e.attributes().flatten() {
                            let k = local_name(attr.key.as_ref()).to_ascii_lowercase();
                            let v = attr.unescape_value().map(|c| c.into_owned()).unwrap_or_default();
                            match k.as_str() {
                                "name" => name = v,
                                "content" => content = v,
                                _ => {}
                            }
                        }
                        if name.eq_ignore_ascii_case("cover") && !content.is_empty() {
                            cover_id = Some(content);
                        } else if name.eq_ignore_ascii_case("fixed-layout") && content.eq_ignore_ascii_case("true") {
                            is_fixed_layout = true;
                        } else if name.eq_ignore_ascii_case("primary-writing-mode") {
                            if let Some(dir) = parse_writing_mode_str(&content) {
                                writing_direction = dir;
                            }
                        }
                    }
                    "item" => {
                        if let Some((id, item)) = read_manifest_item(e) {
                            if item.properties.split_whitespace().any(|p| p == "nav") {
                                nav_href = Some(item.href.clone());
                            }
                            if item.properties.split_whitespace().any(|p| p == "cover-image") {
                                cover_href = Some(item.href.clone());
                            }
                            items.insert(id, item);
                        }
                    }
                    "itemref" => {
                        if let Some(idref) = read_itemref_id(e) {
                            spine_ids.push(idref);
                        }
                    }
                    _ => {}
                }
            }
            Ok(Event::Text(e)) => {
                let text = e.unescape().map(|c| c.into_owned()).unwrap_or_default();
                let trimmed = text.trim();
                if trimmed.is_empty() {
                    continue;
                }
                if let Some(ref tag) = cur_meta_tag {
                    match tag.as_str() {
                        "title" if title.is_empty() => title = trimmed.to_string(),
                        "creator" if author.is_empty() => author = trimmed.to_string(),
                        "language" if language.is_empty() => language = trimmed.to_string(),
                        "identifier" => {
                            if first_identifier.is_empty() {
                                first_identifier = trimmed.to_string();
                            }
                            if cur_identifier_matches_uid && unique_identifier.is_empty() {
                                unique_identifier = trimmed.to_string();
                            }
                        }
                        _ => {}
                    }
                }
                if let Some(ref prop) = cur_meta_property {
                    if prop.eq_ignore_ascii_case("rendition:layout")
                        && trimmed.eq_ignore_ascii_case("pre-paginated")
                    {
                        is_fixed_layout = true;
                    }
                }
            }
            Ok(Event::End(_)) => {
                cur_meta_tag = None;
                cur_meta_property = None;
            }
            Ok(Event::Eof) => break,
            Err(_) => break,
            _ => {}
        }
        buf.clear();
    }

    if language.is_empty() && !package_lang.is_empty() {
        language = package_lang;
    }

    if writing_direction == WritingDirection::Inherit {
        if is_rtl_language(&language) {
            writing_direction = WritingDirection::Rtl;
        } else if spine_rtl {
            writing_direction = if is_cjk_language(&language) {
                WritingDirection::VerticalRl
            } else {
                WritingDirection::Rtl
            };
        }
    }

    if cover_href.is_none() {
        if let Some(cid) = cover_id {
            if let Some(item) = items.get(&cid) {
                cover_href = Some(item.href.clone());
            }
        }
    }

    let ncx_href = ncx_id
        .and_then(|id| items.get(&id).map(|it| it.href.clone()))
        .or_else(|| {
            items
                .values()
                .find(|it| it.media_type.eq_ignore_ascii_case("application/x-dtbncx+xml"))
                .map(|it| it.href.clone())
        });

    if unique_identifier.is_empty() {
        unique_identifier = first_identifier;
    }

    Ok(ParsedOpf {
        title,
        author,
        language,
        unique_identifier,
        is_fixed_layout,
        writing_direction,
        cover_href,
        nav_href,
        ncx_href,
        items,
        spine_ids,
    })
}

fn read_manifest_item(e: &quick_xml::events::BytesStart<'_>) -> Option<(String, ManifestItem)> {
    let mut id = String::new();
    let mut href = String::new();
    let mut media_type = String::new();
    let mut properties = String::new();
    let mut media_overlay = String::new();
    for attr in e.attributes().flatten() {
        let k = local_name(attr.key.as_ref()).to_ascii_lowercase();
        let v = attr.unescape_value().map(|c| c.into_owned()).unwrap_or_default();
        match k.as_str() {
            "id" => id = v,
            "href" => href = v,
            "media-type" => media_type = v,
            "properties" => properties = v,
            "media-overlay" => media_overlay = v,
            _ => {}
        }
    }
    if id.is_empty() || href.is_empty() {
        return None;
    }
    Some((
        id,
        ManifestItem {
            href,
            media_type,
            properties,
            media_overlay,
        },
    ))
}

fn read_itemref_id(e: &quick_xml::events::BytesStart<'_>) -> Option<String> {
    let mut idref = String::new();
    let mut linear = true;
    for attr in e.attributes().flatten() {
        let k = local_name(attr.key.as_ref()).to_ascii_lowercase();
        let v = attr.unescape_value().map(|c| c.into_owned()).unwrap_or_default();
        match k.as_str() {
            "idref" => idref = v,
            "linear" if v.eq_ignore_ascii_case("no") => linear = false,
            _ => {}
        }
    }
    if idref.is_empty() || !linear {
        None
    } else {
        Some(idref)
    }
}

fn parse_ncx_toc(
    xml: &str,
    ncx_path: &str,
    href_to_chapter: &HashMap<String, i32>,
) -> Vec<TocNode> {
    let mut reader = XmlReader::from_str(xml);
    let mut buf = Vec::new();
    let mut out = Vec::new();
    let mut depth: i32 = -1;
    let mut in_text = false;
    let mut pending_label = String::new();

    loop {
        match reader.read_event_into(&mut buf) {
            Ok(Event::Start(ref e)) => {
                let tag = local_name(e.name().as_ref()).to_ascii_lowercase();
                match tag.as_str() {
                    "navpoint" => {
                        depth += 1;
                        pending_label.clear();
                    }
                    "text" => in_text = true,
                    "content" => {
                        if let Some(src) = find_attr(e, "src") {
                            push_toc_node(
                                &mut out,
                                &pending_label,
                                &src,
                                ncx_path,
                                depth.max(0) as u8,
                                href_to_chapter,
                            );
                        }
                    }
                    _ => {}
                }
            }
            Ok(Event::Empty(ref e)) => {
                let tag = local_name(e.name().as_ref()).to_ascii_lowercase();
                if tag == "content" {
                    if let Some(src) = find_attr(e, "src") {
                        push_toc_node(
                            &mut out,
                            &pending_label,
                            &src,
                            ncx_path,
                            depth.max(0) as u8,
                            href_to_chapter,
                        );
                    }
                }
            }
            Ok(Event::Text(e)) => {
                if in_text {
                    if let Ok(t) = e.unescape() {
                        pending_label.push_str(t.trim());
                    }
                }
            }
            Ok(Event::End(ref e)) => {
                let tag = local_name(e.name().as_ref()).to_ascii_lowercase();
                if tag == "text" {
                    in_text = false;
                } else if tag == "navpoint" {
                    depth = (depth - 1).max(-1);
                }
            }
            Ok(Event::Eof) | Err(_) => break,
            _ => {}
        }
        buf.clear();
    }
    out
}

fn parse_epub3_nav_toc(
    html: &str,
    nav_path: &str,
    href_to_chapter: &HashMap<String, i32>,
) -> Vec<TocNode> {
    let mut reader = XmlReader::from_str(html);
    let mut buf = Vec::new();
    let mut explicit_toc: Vec<TocNode> = Vec::new();
    let mut fallback_nav: Vec<TocNode> = Vec::new();
    let mut nav_mode: u8 = 0; // 0 = outside, 1 = explicit toc, 2 = untyped fallback
    let mut ol_depth: u8 = 0;
    let mut cur_href: Option<String> = None;
    let mut cur_label = String::new();

    loop {
        match reader.read_event_into(&mut buf) {
            Ok(Event::Start(ref e)) => {
                let tag = local_name(e.name().as_ref()).to_ascii_lowercase();
                match tag.as_str() {
                    "nav" => {
                        let epub_type = find_attr(e, "type").unwrap_or_default().to_ascii_lowercase();
                        let role = find_attr(e, "role").unwrap_or_default().to_ascii_lowercase();
                        let is_explicit_toc = epub_type.split_whitespace().any(|t| t == "toc")
                            || role.split_whitespace().any(|r| r == "doc-toc");
                        if is_explicit_toc {
                            nav_mode = 1;
                            ol_depth = 0;
                        } else if epub_type.is_empty() && fallback_nav.is_empty() {
                            nav_mode = 2;
                            ol_depth = 0;
                        } else {
                            nav_mode = 0;
                        }
                    }
                    "ol" if nav_mode != 0 => {
                        ol_depth = ol_depth.saturating_add(1);
                    }
                    "a" if nav_mode != 0 => {
                        cur_href = find_attr(e, "href");
                        cur_label.clear();
                    }
                    _ => {}
                }
            }
            Ok(Event::Text(e)) => {
                if nav_mode != 0 && cur_href.is_some() {
                    if let Ok(t) = e.unescape() {
                        cur_label.push_str(&t);
                    }
                }
            }
            Ok(Event::End(ref e)) => {
                let tag = local_name(e.name().as_ref()).to_ascii_lowercase();
                match tag.as_str() {
                    "nav" if nav_mode != 0 => {
                        let finished_explicit = nav_mode == 1 && !explicit_toc.is_empty();
                        nav_mode = 0;
                        ol_depth = 0;
                        cur_href = None;
                        cur_label.clear();
                        if finished_explicit {
                            break;
                        }
                    }
                    "ol" if nav_mode != 0 => {
                        ol_depth = ol_depth.saturating_sub(1);
                    }
                    "a" if nav_mode != 0 => {
                        if let Some(href) = cur_href.take() {
                            let target = if nav_mode == 1 {
                                &mut explicit_toc
                            } else {
                                &mut fallback_nav
                            };
                            push_toc_node(
                                target,
                                cur_label.trim(),
                                &href,
                                nav_path,
                                ol_depth.saturating_sub(1),
                                href_to_chapter,
                            );
                        }
                        cur_label.clear();
                    }
                    _ => {}
                }
            }
            Ok(Event::Eof) | Err(_) => break,
            _ => {}
        }
        buf.clear();
    }
    if !explicit_toc.is_empty() {
        explicit_toc
    } else {
        fallback_nav
    }
}

fn push_toc_node(
    out: &mut Vec<TocNode>,
    title: &str,
    raw_src: &str,
    base_path: &str,
    level: u8,
    href_to_chapter: &HashMap<String, i32>,
) {
    let clean_title = title.trim();
    if clean_title.is_empty() || raw_src.trim().is_empty() {
        return;
    }
    let (file_part, anchor_id) = match raw_src.split_once('#') {
        Some((f, a)) => (f, a.to_string()),
        None => (raw_src, String::new()),
    };
    let Some(resolved) = resolve_safe_archive_path(base_path, file_part) else {
        return;
    };
    let chapter_index = href_to_chapter
        .get(&resolved)
        .copied()
        .or_else(|| href_to_chapter.get(&percent_decode(&resolved)).copied())
        .unwrap_or(-1);
    out.push(TocNode {
        title: clean_title.to_string(),
        href: resolved,
        chapter_index,
        anchor_id,
        level,
    });
}

fn find_attr(e: &quick_xml::events::BytesStart<'_>, target: &str) -> Option<String> {
    for attr in e.attributes().flatten() {
        if local_name(attr.key.as_ref()).eq_ignore_ascii_case(target) {
            if let Ok(v) = attr.unescape_value() {
                return Some(v.into_owned());
            }
        }
    }
    None
}

fn local_name(raw: &[u8]) -> &str {
    let s = std::str::from_utf8(raw).unwrap_or("");
    match s.rfind(':') {
        Some(idx) => &s[idx + 1..],
        None => s,
    }
}

fn percent_decode(input: &str) -> String {
    let mut out = Vec::with_capacity(input.len());
    let bytes = input.as_bytes();
    let mut i = 0;
    while i < bytes.len() {
        if bytes[i] == b'%' && i + 2 < bytes.len() {
            if let Ok(hex) = std::str::from_utf8(&bytes[i + 1..i + 3]) {
                if let Ok(val) = u8::from_str_radix(hex, 16) {
                    out.push(val);
                    i += 3;
                    continue;
                }
            }
        }
        out.push(bytes[i]);
        i += 1;
    }
    String::from_utf8_lossy(&out).into_owned()
}

/// Parses `META-INF/encryption.xml` for IDPF (`http://www.idpf.org/2008/embedding`) and
/// Adobe (`http://ns.adobe.com/pdf/encryption#RC`) font obfuscation entries.
fn parse_font_obfuscation_map(
    enc_xml: &str,
    unique_identifier: &str,
) -> HashMap<String, FontObfuscation> {
    let mut map = HashMap::new();
    let uid_idpf = {
        let stripped: String = unique_identifier
            .chars()
            .filter(|c| !matches!(c, ' ' | '\t' | '\r' | '\n'))
            .collect();
        if stripped.is_empty() {
            None
        } else {
            Some(sha1_digest(stripped.as_bytes()))
        }
    };
    let uid_adobe = parse_adobe_uuid_key(unique_identifier);

    let mut reader = XmlReader::from_str(enc_xml);
    let mut buf = Vec::new();
    let mut in_enc_data = false;
    let mut cur_alg = String::new();
    let mut cur_uri = String::new();

    loop {
        match reader.read_event_into(&mut buf) {
            Ok(Event::Start(ref e)) => {
                let tag = local_name(e.name().as_ref()).to_ascii_lowercase();
                match tag.as_str() {
                    "encrypteddata" => {
                        in_enc_data = true;
                        cur_alg.clear();
                        cur_uri.clear();
                    }
                    "encryptionmethod" if in_enc_data => {
                        for attr in e.attributes().flatten() {
                            if local_name(attr.key.as_ref()).eq_ignore_ascii_case("algorithm") {
                                if let Ok(v) = attr.unescape_value() {
                                    cur_alg = v.trim().to_ascii_lowercase();
                                }
                            }
                        }
                    }
                    "cipherreference" if in_enc_data => {
                        for attr in e.attributes().flatten() {
                            if local_name(attr.key.as_ref()).eq_ignore_ascii_case("uri") {
                                if let Ok(v) = attr.unescape_value() {
                                    cur_uri = v.trim().trim_start_matches('/').to_string();
                                }
                            }
                        }
                    }
                    _ => {}
                }
            }
            Ok(Event::Empty(ref e)) => {
                let tag = local_name(e.name().as_ref()).to_ascii_lowercase();
                match tag.as_str() {
                    "encryptionmethod" if in_enc_data => {
                        for attr in e.attributes().flatten() {
                            if local_name(attr.key.as_ref()).eq_ignore_ascii_case("algorithm") {
                                if let Ok(v) = attr.unescape_value() {
                                    cur_alg = v.trim().to_ascii_lowercase();
                                }
                            }
                        }
                    }
                    "cipherreference" if in_enc_data => {
                        for attr in e.attributes().flatten() {
                            if local_name(attr.key.as_ref()).eq_ignore_ascii_case("uri") {
                                if let Ok(v) = attr.unescape_value() {
                                    cur_uri = v.trim().trim_start_matches('/').to_string();
                                }
                            }
                        }
                    }
                    _ => {}
                }
            }
            Ok(Event::End(ref e)) => {
                if local_name(e.name().as_ref()).eq_ignore_ascii_case("encrypteddata") {
                    if !cur_uri.is_empty() {
                        let obf = if cur_alg == "http://www.idpf.org/2008/embedding" {
                            uid_idpf.map(FontObfuscation::Idpf)
                        } else if cur_alg == "http://ns.adobe.com/pdf/encryption#rc" {
                            uid_adobe.map(FontObfuscation::Adobe)
                        } else {
                            None
                        };
                        if let Some(o) = obf {
                            let decoded = percent_decode(&cur_uri);
                            map.insert(cur_uri.clone(), o.clone());
                            if decoded != cur_uri {
                                map.insert(decoded, o);
                            }
                        }
                    }
                    in_enc_data = false;
                }
            }
            Ok(Event::Eof) => break,
            Err(_) => break,
            _ => {}
        }
        buf.clear();
    }
    map
}

fn parse_adobe_uuid_key(identifier: &str) -> Option<[u8; 16]> {
    let hex: Vec<u8> = identifier
        .trim()
        .strip_prefix("urn:uuid:")
        .or_else(|| identifier.trim().strip_prefix("URN:UUID:"))
        .unwrap_or(identifier.trim())
        .bytes()
        .filter(|b| b.is_ascii_hexdigit())
        .collect();
    if hex.len() != 32 {
        return None;
    }
    let mut out = [0u8; 16];
    for i in 0..16 {
        let s = std::str::from_utf8(&hex[i * 2..i * 2 + 2]).ok()?;
        out[i] = u8::from_str_radix(s, 16).ok()?;
    }
    Some(out)
}

fn deobfuscate_font_in_place(bytes: &mut [u8], obf: &FontObfuscation) {
    match obf {
        FontObfuscation::Idpf(key) => {
            let prefix = bytes.len().min(1040);
            for (i, b) in bytes[..prefix].iter_mut().enumerate() {
                *b ^= key[i % 20];
            }
        }
        FontObfuscation::Adobe(key) => {
            let prefix = bytes.len().min(1024);
            for (i, b) in bytes[..prefix].iter_mut().enumerate() {
                *b ^= key[i % 16];
            }
        }
    }
}

/// Minimal pure-Rust FIPS 180-4 SHA-1 used exclusively for IDPF EPUB font de-obfuscation.
fn sha1_digest(data: &[u8]) -> [u8; 20] {
    let mut h0: u32 = 0x6745_2301;
    let mut h1: u32 = 0xefcd_ab89;
    let mut h2: u32 = 0x98ba_dcfe;
    let mut h3: u32 = 0x1032_5476;
    let mut h4: u32 = 0xc3d2_e1f0;

    let bit_len = (data.len() as u64).wrapping_mul(8);
    let mut msg = Vec::with_capacity(data.len() + 72);
    msg.extend_from_slice(data);
    msg.push(0x80);
    while (msg.len() % 64) != 56 {
        msg.push(0);
    }
    msg.extend_from_slice(&bit_len.to_be_bytes());

    let mut w = [0u32; 80];
    for chunk in msg.chunks_exact(64) {
        for i in 0..16 {
            w[i] = u32::from_be_bytes([
                chunk[i * 4],
                chunk[i * 4 + 1],
                chunk[i * 4 + 2],
                chunk[i * 4 + 3],
            ]);
        }
        for i in 16..80 {
            w[i] = (w[i - 3] ^ w[i - 8] ^ w[i - 14] ^ w[i - 16]).rotate_left(1);
        }
        let (mut a, mut b, mut c, mut d, mut e) = (h0, h1, h2, h3, h4);
        for (i, &wi) in w.iter().enumerate() {
            let (f, k) = match i {
                0..=19 => ((b & c) | ((!b) & d), 0x5a82_7999u32),
                20..=39 => (b ^ c ^ d, 0x6ed9_eba1u32),
                40..=59 => ((b & c) | (b & d) | (c & d), 0x8f1b_bcdcu32),
                _ => (b ^ c ^ d, 0xca62_c1d6u32),
            };
            let temp = a
                .rotate_left(5)
                .wrapping_add(f)
                .wrapping_add(e)
                .wrapping_add(k)
                .wrapping_add(wi);
            e = d;
            d = c;
            c = b.rotate_left(30);
            b = a;
            a = temp;
        }
        h0 = h0.wrapping_add(a);
        h1 = h1.wrapping_add(b);
        h2 = h2.wrapping_add(c);
        h3 = h3.wrapping_add(d);
        h4 = h4.wrapping_add(e);
    }

    let mut out = [0u8; 20];
    out[0..4].copy_from_slice(&h0.to_be_bytes());
    out[4..8].copy_from_slice(&h1.to_be_bytes());
    out[8..12].copy_from_slice(&h2.to_be_bytes());
    out[12..16].copy_from_slice(&h3.to_be_bytes());
    out[16..20].copy_from_slice(&h4.to_be_bytes());
    out
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::Write;
    use zip::write::SimpleFileOptions;
    use zip::ZipWriter;

    fn hex_lower(bytes: &[u8]) -> String {
        bytes.iter().map(|b| format!("{b:02x}")).collect()
    }

    #[test]
    fn sha1_digest_matches_nist_vectors() {
        assert_eq!(
            hex_lower(&sha1_digest(b"abc")),
            "a9993e364706816aba3e25717850c26c9cd0d89d"
        );
        assert_eq!(
            hex_lower(&sha1_digest(b"")),
            "da39a3ee5e6b4b0d3255bfef95601890afd80709"
        );
        assert_eq!(
            hex_lower(&sha1_digest(
                b"abcdbcdecdefdefgefghfghighijhijkijkljklmklmnlmnomnopnopq"
            )),
            "84983e441c3bd26ebaae4aa1f95129e5e54670f1"
        );
    }

    #[test]
    fn idpf_and_adobe_font_deobfuscation_roundtrip_and_boundaries() {
        let original: Vec<u8> = (0..1200).map(|i| ((i * 37 + 13) & 0xFF) as u8).collect();

        // IDPF XORs exactly the first 1040 bytes with the 20-byte SHA-1 key.
        let idpf_key = sha1_digest(b"urn:uuid:00112233-4455-6677-8899-aabbccddeeff");
        let idpf_obf = FontObfuscation::Idpf(idpf_key);
        let mut idpf_buf = original.clone();
        deobfuscate_font_in_place(&mut idpf_buf, &idpf_obf);
        assert_ne!(&idpf_buf[..1040], &original[..1040]);
        assert_eq!(&idpf_buf[1040..], &original[1040..]);
        deobfuscate_font_in_place(&mut idpf_buf, &idpf_obf);
        assert_eq!(idpf_buf, original);

        // Adobe XORs exactly the first 1024 bytes with the 16-byte UUID key.
        let adobe_key =
            parse_adobe_uuid_key("urn:uuid:00112233-4455-6677-8899-aabbccddeeff").unwrap();
        assert_eq!(
            adobe_key,
            [
                0x00, 0x11, 0x22, 0x33, 0x44, 0x55, 0x66, 0x77, 0x88, 0x99, 0xaa, 0xbb, 0xcc, 0xdd,
                0xee, 0xff
            ]
        );
        let adobe_obf = FontObfuscation::Adobe(adobe_key);
        let mut adobe_buf = original.clone();
        deobfuscate_font_in_place(&mut adobe_buf, &adobe_obf);
        assert_ne!(&adobe_buf[..1024], &original[..1024]);
        assert_eq!(&adobe_buf[1024..], &original[1024..]);
        deobfuscate_font_in_place(&mut adobe_buf, &adobe_obf);
        assert_eq!(adobe_buf, original);
    }

    #[test]
    fn epub_load_resource_deobfuscates_idpf_and_adobe_fonts() {
        let uid = "urn:uuid:01234567-89ab-cdef-0123-456789abcdef";
        let idpf_key = sha1_digest(uid.as_bytes());
        let adobe_key = parse_adobe_uuid_key(uid).unwrap();

        let raw_font: Vec<u8> = (0..1100)
            .map(|i| match i {
                0 => 0x00,
                1 => 0x01,
                2 => 0x00,
                3 => 0x00,
                _ => ((i * 19 + 7) & 0xFF) as u8,
            })
            .collect();

        let mut idpf_font = raw_font.clone();
        deobfuscate_font_in_place(&mut idpf_font, &FontObfuscation::Idpf(idpf_key));
        let mut adobe_font = raw_font.clone();
        deobfuscate_font_in_place(&mut adobe_font, &FontObfuscation::Adobe(adobe_key));

        let container = r#"<?xml version="1.0"?>
<container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
  <rootfiles><rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/></rootfiles>
</container>"#;
        let opf = format!(
            r#"<?xml version="1.0"?>
<package version="3.0" unique-identifier="uid" xmlns="http://www.idpf.org/2007/opf">
  <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
    <dc:identifier id="uid">{uid}</dc:identifier>
    <dc:title>Obfuscated Font Test</dc:title>
  </metadata>
  <manifest>
    <item id="ch1" href="ch1.xhtml" media-type="application/xhtml+xml"/>
    <item id="f_idpf" href="fonts/idpf.ttf" media-type="font/ttf"/>
    <item id="f_adobe" href="fonts/adobe.ttf" media-type="font/ttf"/>
  </manifest>
  <spine><itemref idref="ch1"/></spine>
</package>"#
        );
        let encryption = r#"<?xml version="1.0"?>
<encryption xmlns="urn:oasis:names:tc:opendocument:xmlns:container" xmlns:enc="http://www.w3.org/2001/04/xmlenc#">
  <enc:EncryptedData>
    <enc:EncryptionMethod Algorithm="http://www.idpf.org/2008/embedding"/>
    <enc:CipherData><enc:CipherReference URI="OEBPS/fonts/idpf.ttf"/></enc:CipherData>
  </enc:EncryptedData>
  <enc:EncryptedData>
    <enc:EncryptionMethod Algorithm="http://ns.adobe.com/pdf/encryption#RC"/>
    <enc:CipherData><enc:CipherReference URI="OEBPS/fonts/adobe.ttf"/></enc:CipherData>
  </enc:EncryptedData>
</encryption>"#;

        let path = std::env::temp_dir().join(format!(
            "reader_ir_font_obf_{}_{}.epub",
            std::process::id(),
            std::time::SystemTime::now()
                .duration_since(std::time::UNIX_EPOCH)
                .unwrap()
                .as_nanos()
        ));
        {
            let file = File::create(&path).unwrap();
            let mut zip = ZipWriter::new(file);
            let opts = SimpleFileOptions::default();
            zip.start_file("META-INF/container.xml", opts).unwrap();
            zip.write_all(container.as_bytes()).unwrap();
            zip.start_file("META-INF/encryption.xml", opts).unwrap();
            zip.write_all(encryption.as_bytes()).unwrap();
            zip.start_file("OEBPS/content.opf", opts).unwrap();
            zip.write_all(opf.as_bytes()).unwrap();
            zip.start_file("OEBPS/ch1.xhtml", opts).unwrap();
            zip.write_all(b"<html><body><p>Hello font</p></body></html>")
                .unwrap();
            zip.start_file("OEBPS/fonts/idpf.ttf", opts).unwrap();
            zip.write_all(&idpf_font).unwrap();
            zip.start_file("OEBPS/fonts/adobe.ttf", opts).unwrap();
            zip.write_all(&adobe_font).unwrap();
            zip.finish().unwrap();
        }

        let mut book = EpubBook::open(&path).unwrap();
        let _ = std::fs::remove_file(&path);
        assert_eq!(book.manifest.fallback_reason, FallbackReason::None);
        assert_eq!(book.load_resource("OEBPS/fonts/idpf.ttf").unwrap(), raw_font);
        assert_eq!(book.load_resource("OEBPS/fonts/adobe.ttf").unwrap(), raw_font);
    }

    fn write_test_epub(tag: &str, files: &[(&str, &str)]) -> std::path::PathBuf {
        let path = std::env::temp_dir().join(format!(
            "reader_ir_{tag}_{}_{}.epub",
            std::process::id(),
            std::time::SystemTime::now()
                .duration_since(std::time::UNIX_EPOCH)
                .unwrap()
                .as_nanos()
        ));
        let file = File::create(&path).unwrap();
        let mut zip = ZipWriter::new(file);
        let opts = SimpleFileOptions::default();
        for (name, body) in files {
            zip.start_file(*name, opts).unwrap();
            zip.write_all(body.as_bytes()).unwrap();
        }
        zip.finish().unwrap();
        path
    }

    #[test]
    fn epub_loads_media_overlays_in_spine_order_without_duplicates() {
        let container = r#"<?xml version="1.0"?>
<container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
  <rootfiles><rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/></rootfiles>
</container>"#;
        let opf = r#"<?xml version="1.0"?>
<package version="3.0" xmlns="http://www.idpf.org/2007/opf">
  <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
    <dc:title>Media Overlay Book</dc:title>
  </metadata>
  <manifest>
    <item id="ch1" href="text/ch1.xhtml" media-type="application/xhtml+xml" media-overlay="mo1"/>
    <item id="ch2" href="text/ch2.xhtml" media-type="application/xhtml+xml" media-overlay="mo2"/>
    <item id="mo2" href="smil/ch2.smil" media-type="application/smil+xml"/>
    <item id="mo1" href="smil/ch1.smil" media-type="application/smil+xml"/>
    <item id="mo_extra" href="smil/appendix.smil" media-type="application/smil+xml"/>
  </manifest>
  <spine>
    <itemref idref="ch1"/>
    <itemref idref="ch2"/>
  </spine>
</package>"#;
        let smil1 = r#"<?xml version="1.0"?>
<smil xmlns="http://www.w3.org/ns/SMIL" version="3.0">
  <body>
    <seq id="s1">
      <par id="p1"><text src="../text/ch1.xhtml#p1"/><audio src="../audio/ch1.mp3" clipBegin="00:00:00.000" clipEnd="00:00:03.250"/></par>
      <par id="p2"><text src="../text/ch1.xhtml#p2"/><audio src="../audio/ch1.mp3" clipBegin="3.25s" clipEnd="7.5s"/></par>
    </seq>
  </body>
</smil>"#;
        let smil2 = r#"<?xml version="1.0"?>
<smil xmlns="http://www.w3.org/ns/SMIL" version="3.0">
  <body>
    <par id="p1"><text src="../text/ch2.xhtml#p1"/><audio src="../audio/ch2.mp3" clipBegin="01:02.50" clipEnd="npt=65000ms"/></par>
  </body>
</smil>"#;
        let smil_extra = r#"<?xml version="1.0"?>
<smil xmlns="http://www.w3.org/ns/SMIL" version="3.0">
  <body>
    <par id="p1"><text src="../text/ch2.xhtml#end"/><audio src="../audio/extra.mp3" clipBegin="0s" clipEnd="2s"/></par>
  </body>
</smil>"#;

        let path = write_test_epub(
            "smil",
            &[
                ("META-INF/container.xml", container),
                ("OEBPS/content.opf", opf),
                ("OEBPS/text/ch1.xhtml", "<html><body><p id='p1'>A</p><p id='p2'>B</p></body></html>"),
                ("OEBPS/text/ch2.xhtml", "<html><body><p id='p1'>C</p><p id='end'>D</p></body></html>"),
                ("OEBPS/smil/ch1.smil", smil1),
                ("OEBPS/smil/ch2.smil", smil2),
                ("OEBPS/smil/appendix.smil", smil_extra),
            ],
        );

        let mut book = EpubBook::open(&path).unwrap();
        let pts = book.load_media_overlays();
        assert_eq!(pts.len(), 4);
        assert_eq!(
            pts[0],
            SmilSyncPoint {
                text_href: "OEBPS/text/ch1.xhtml".to_string(),
                anchor_id: "p1".to_string(),
                audio_href: "OEBPS/audio/ch1.mp3".to_string(),
                clip_begin_ms: 0,
                clip_end_ms: 3_250,
            }
        );
        assert_eq!(pts[1].text_href, "OEBPS/text/ch1.xhtml");
        assert_eq!(pts[1].anchor_id, "p2");
        assert_eq!(pts[1].clip_begin_ms, 3_250);
        assert_eq!(pts[1].clip_end_ms, 7_500);
        assert_eq!(pts[2].text_href, "OEBPS/text/ch2.xhtml");
        assert_eq!(pts[2].clip_begin_ms, 62_500);
        assert_eq!(pts[2].clip_end_ms, 65_000);
        assert_eq!(pts[3].audio_href, "OEBPS/audio/extra.mp3");

        // OpenedBook forwards to EpubBook cleanly.
        let mut opened = crate::OpenedBook::open(&path, Some(BookFormatKind::Epub)).unwrap();
        assert_eq!(opened.load_media_overlays(), pts);
        let _ = std::fs::remove_file(&path);
    }

    #[test]
    fn semantic_outline_fallback_builds_hierarchy_and_preserves_rich_publisher_toc() {
        let container = r#"<?xml version="1.0"?>
<container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
  <rootfiles><rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/></rootfiles>
</container>"#;
        let ch1 = r#"<html><body><h1 id="p1">Part I</h1><h2 id="c1">Chapter 1</h2><h3 id="s1">Scene 1</h3><p>Text</p></body></html>"#;
        let ch2 = r#"<html><body><h2 id="c2">Chapter 2</h2><p>More</p></body></html>"#;

        // 1. Missing TOC -> hierarchical h1 -> h2 -> h3 outline across chapters.
        let opf_no_toc = r#"<?xml version="1.0"?>
<package version="3.0" xmlns="http://www.idpf.org/2007/opf">
  <metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:title>No TOC</dc:title></metadata>
  <manifest>
    <item id="ch1" href="ch1.xhtml" media-type="application/xhtml+xml"/>
    <item id="ch2" href="ch2.xhtml" media-type="application/xhtml+xml"/>
  </manifest>
  <spine><itemref idref="ch1"/><itemref idref="ch2"/></spine>
</package>"#;
        let path_no_toc = write_test_epub(
            "outline_empty",
            &[
                ("META-INF/container.xml", container),
                ("OEBPS/content.opf", opf_no_toc),
                ("OEBPS/ch1.xhtml", ch1),
                ("OEBPS/ch2.xhtml", ch2),
            ],
        );
        let book_no_toc = EpubBook::open(&path_no_toc).unwrap();
        let _ = std::fs::remove_file(&path_no_toc);
        let summary: Vec<(&str, i32, &str, u8)> = book_no_toc
            .manifest
            .toc
            .iter()
            .map(|n| (n.title.as_str(), n.chapter_index, n.anchor_id.as_str(), n.level))
            .collect();
        assert_eq!(
            summary,
            vec![
                ("Part I", 0, "p1", 0),
                ("Chapter 1", 0, "c1", 1),
                ("Scene 1", 0, "s1", 2),
                ("Chapter 2", 1, "c2", 1),
            ]
        );

        // 2. Flat publisher TOC in multi-section book with explicit headings -> upgraded.
        let opf_with_nav = r#"<?xml version="1.0"?>
<package version="3.0" xmlns="http://www.idpf.org/2007/opf">
  <metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:title>With Nav</dc:title></metadata>
  <manifest>
    <item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>
    <item id="ch1" href="ch1.xhtml" media-type="application/xhtml+xml"/>
    <item id="ch2" href="ch2.xhtml" media-type="application/xhtml+xml"/>
  </manifest>
  <spine><itemref idref="ch1"/><itemref idref="ch2"/></spine>
</package>"#;
        let flat_nav = r#"<html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops"><body>
  <nav epub:type="toc"><ol><li><a href="ch1.xhtml">Flat 1</a></li><li><a href="ch2.xhtml">Flat 2</a></li></ol></nav>
</body></html>"#;
        let path_flat = write_test_epub(
            "outline_flat",
            &[
                ("META-INF/container.xml", container),
                ("OEBPS/content.opf", opf_with_nav),
                ("OEBPS/nav.xhtml", flat_nav),
                ("OEBPS/ch1.xhtml", ch1),
                ("OEBPS/ch2.xhtml", ch2),
            ],
        );
        let book_flat = EpubBook::open(&path_flat).unwrap();
        let _ = std::fs::remove_file(&path_flat);
        assert_eq!(book_flat.manifest.toc.len(), 4);
        assert_eq!(book_flat.manifest.toc[0].title, "Part I");
        assert_eq!(book_flat.manifest.toc[2].level, 2);

        // 3. Rich hierarchical publisher TOC -> preserved untouched.
        let rich_nav = r#"<html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops"><body>
  <nav epub:type="toc"><ol>
    <li><a href="ch1.xhtml">Publisher Part</a><ol><li><a href="ch2.xhtml">Publisher Sub</a></li></ol></li>
  </ol></nav>
</body></html>"#;
        let path_rich = write_test_epub(
            "outline_rich",
            &[
                ("META-INF/container.xml", container),
                ("OEBPS/content.opf", opf_with_nav),
                ("OEBPS/nav.xhtml", rich_nav),
                ("OEBPS/ch1.xhtml", ch1),
                ("OEBPS/ch2.xhtml", ch2),
            ],
        );
        let book_rich = EpubBook::open(&path_rich).unwrap();
        let _ = std::fs::remove_file(&path_rich);
        let rich_summary: Vec<(&str, u8)> = book_rich
            .manifest
            .toc
            .iter()
            .map(|n| (n.title.as_str(), n.level))
            .collect();
        assert_eq!(
            rich_summary,
            vec![("Publisher Part", 0), ("Publisher Sub", 1)]
        );
    }

    #[test]
    fn build_semantic_outline_normalizes_skipped_heading_levels() {
        use crate::{Block, BlockStyle, Inline};
        let chapters = vec![ChapterIr {
            chapter_index: 0,
            href: "ch0.xhtml".to_string(),
            title: "Fallback".to_string(),
            fallback_reason: FallbackReason::None,
            fallback_detail: String::new(),
            blocks: vec![
                Block::Heading {
                    level: 2,
                    id: "a".to_string(),
                    style: BlockStyle::default(),
                    inlines: vec![Inline::plain("Alpha")],
                },
                Block::Heading {
                    level: 3,
                    id: "b".to_string(),
                    style: BlockStyle::default(),
                    inlines: vec![Inline::plain("Beta")],
                },
                Block::Heading {
                    level: 2,
                    id: "c".to_string(),
                    style: BlockStyle::default(),
                    inlines: vec![Inline::plain("Gamma")],
                },
            ],
        }];
        let outline = build_semantic_outline_from_chapters(&chapters);
        let levels: Vec<(&str, u8)> = outline
            .iter()
            .map(|n| (n.title.as_str(), n.level))
            .collect();
        assert_eq!(levels, vec![("Alpha", 0), ("Beta", 1), ("Gamma", 0)]);
    }
}
