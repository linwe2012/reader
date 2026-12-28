use std::collections::HashMap;
use std::fs::File;
use std::io::Read;
use std::path::Path;

use quick_xml::events::Event;
use quick_xml::Reader as XmlReader;
use crate::{
    BookFormatKind, BookManifest, ChapterIr, ChapterRef, FallbackReason, RendererCapabilities,
    TocNode,
};
use zip::ZipArchive;

use super::html::{parse_html_to_chapter_with_caps, resolve_relative_path};

pub struct EpubBook {
    archive: ZipArchive<File>,
    pub manifest: BookManifest,
    spine_hrefs: Vec<String>,
    caps: RendererCapabilities,
}

#[derive(Debug, Clone)]
struct ManifestItem {
    href: String,
    media_type: String,
    properties: String,
}

impl EpubBook {
    pub fn open(path: &Path) -> Result<Self, String> {
        Self::open_with_caps(path, RendererCapabilities::default())
    }

    pub fn open_with_caps(path: &Path, caps: RendererCapabilities) -> Result<Self, String> {
        let file = File::open(path).map_err(|e| format!("Failed to open EPUB file: {e}"))?;
        let mut archive =
            ZipArchive::new(file).map_err(|e| format!("Invalid EPUB ZIP archive: {e}"))?;

        let mut fallback_reason = FallbackReason::None;
        let mut fallback_detail = String::new();

        // Check for DRM in META-INF/encryption.xml (ignoring font obfuscation)
        if let Some(enc_xml) = read_zip_string(&mut archive, "META-INF/encryption.xml") {
            let lower = enc_xml.to_ascii_lowercase();
            let has_encrypted_data = lower.contains("encrypteddata");
            let only_font_obfuscation = lower.contains("ns/epub/encryption")
                || lower.contains("adobe.com/adept") && !lower.contains("xhtml");
            if has_encrypted_data && !only_font_obfuscation && !lower.contains("idpf.org/2008/embedding") {
                fallback_reason = FallbackReason::DrmEncrypted;
                fallback_detail = "EPUB contains encrypted resources".to_string();
            }
        }

        // Locate OPF via META-INF/container.xml
        let opf_path = read_zip_string(&mut archive, "META-INF/container.xml")
            .and_then(|xml| parse_container_opf_path(&xml))
            .or_else(|| find_first_opf(&mut archive))
            .ok_or_else(|| "EPUB is missing OPF package document".to_string())?;

        let opf_xml = read_zip_string(&mut archive, &opf_path)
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
                let resolved = resolve_relative_path(&opf_path, &item.href);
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
            let nav_path = resolve_relative_path(&opf_path, nav_href);
            if let Some(nav_html) = read_zip_string(&mut archive, &nav_path) {
                toc = parse_epub3_nav_toc(&nav_html, &nav_path, &href_to_chapter_idx);
            }
        }
        if toc.is_empty() {
            if let Some(ncx_href) = parsed_opf.ncx_href.as_deref() {
                let ncx_path = resolve_relative_path(&opf_path, ncx_href);
                if let Some(ncx_xml) = read_zip_string(&mut archive, &ncx_path) {
                    toc = parse_ncx_toc(&ncx_xml, &ncx_path, &href_to_chapter_idx);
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

        // Resolve cover resource path
        let cover_resource = parsed_opf
            .cover_href
            .as_deref()
            .map(|h| resolve_relative_path(&opf_path, h))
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
        };

        Ok(Self {
            archive,
            manifest,
            spine_hrefs,
            caps,
        })
    }

    pub fn load_chapter(&mut self, chapter_index: u32) -> Result<ChapterIr, String> {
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
            .map(|c| c.title.as_str())
            .unwrap_or("");
        let html = read_zip_string(&mut self.archive, &href)
            .ok_or_else(|| format!("EPUB chapter not found in archive: {href}"))?;
        Ok(parse_html_to_chapter_with_caps(
            &html,
            chapter_index,
            &href,
            fallback_title,
            self.caps,
        ))
    }

    pub fn load_resource(&mut self, resource_path: &str) -> Result<Vec<u8>, String> {
        let clean = resource_path.trim_start_matches('/');
        if let Ok(mut entry) = self.archive.by_name(clean) {
            let mut buf = Vec::with_capacity(entry.size().min(16 * 1024 * 1024) as usize);
            entry
                .read_to_end(&mut buf)
                .map_err(|e| format!("Failed reading EPUB resource {clean}: {e}"))?;
            return Ok(buf);
        }
        // Case-insensitive / URL-decoded fallback
        let decoded = percent_decode(clean);
        if let Ok(mut entry) = self.archive.by_name(&decoded) {
            let mut buf = Vec::with_capacity(entry.size().min(16 * 1024 * 1024) as usize);
            entry
                .read_to_end(&mut buf)
                .map_err(|e| format!("Failed reading EPUB resource {decoded}: {e}"))?;
            return Ok(buf);
        }
        Err(format!("EPUB resource not found: {resource_path}"))
    }
}

fn decode_xml_bytes(buf: &[u8]) -> String {
    if let Some((enc, bom_len)) = encoding_rs::Encoding::for_bom(buf) {
        let (decoded, _, _) = enc.decode(&buf[bom_len..]);
        return decoded.into_owned();
    }
    String::from_utf8_lossy(buf).into_owned()
}

fn read_zip_string(archive: &mut ZipArchive<File>, name: &str) -> Option<String> {
    let clean = name.trim_start_matches('/');
    let mut buf = Vec::new();
    if let Ok(mut entry) = archive.by_name(clean) {
        if entry.read_to_end(&mut buf).is_ok() {
            return Some(decode_xml_bytes(&buf));
        }
    }
    let decoded = percent_decode(clean);
    if decoded != clean {
        if let Ok(mut entry) = archive.by_name(&decoded) {
            buf.clear();
            if entry.read_to_end(&mut buf).is_ok() {
                return Some(decode_xml_bytes(&buf));
            }
        }
    }
    None
}

fn find_first_opf(archive: &mut ZipArchive<File>) -> Option<String> {
    for i in 0..archive.len() {
        if let Ok(entry) = archive.by_index(i) {
            if entry.name().to_ascii_lowercase().ends_with(".opf") {
                return Some(entry.name().to_string());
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
    is_fixed_layout: bool,
    cover_href: Option<String>,
    nav_href: Option<String>,
    ncx_href: Option<String>,
    items: HashMap<String, ManifestItem>,
    spine_ids: Vec<String>,
}

fn parse_opf(xml: &str, _opf_path: &str) -> Result<ParsedOpf, String> {
    let mut reader = XmlReader::from_str(xml);
    let mut buf = Vec::new();

    let mut title = String::new();
    let mut author = String::new();
    let mut language = String::new();
    let mut is_fixed_layout = false;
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
                        if !prop.is_empty() {
                            cur_meta_property = Some(prop);
                        }
                    }
                    "spine" => {
                        for attr in e.attributes().flatten() {
                            if local_name(attr.key.as_ref()).eq_ignore_ascii_case("toc") {
                                if let Ok(v) = attr.unescape_value() {
                                    ncx_id = Some(v.into_owned());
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

    Ok(ParsedOpf {
        title,
        author,
        language,
        is_fixed_layout,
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
    for attr in e.attributes().flatten() {
        let k = local_name(attr.key.as_ref()).to_ascii_lowercase();
        let v = attr.unescape_value().map(|c| c.into_owned()).unwrap_or_default();
        match k.as_str() {
            "id" => id = v,
            "href" => href = v,
            "media-type" => media_type = v,
            "properties" => properties = v,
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
    let resolved = resolve_relative_path(base_path, file_part);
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
