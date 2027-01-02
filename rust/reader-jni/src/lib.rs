use std::collections::HashMap;
use std::path::PathBuf;
use std::sync::atomic::{AtomicI64, Ordering};
use std::sync::{Arc, Mutex, OnceLock};

use jni::objects::{JByteArray, JClass, JIntArray, JString};
use jni::sys::{jboolean, jfloat, jint, jlong, JNI_TRUE};
use jni::JNIEnv;
use reader_ir_core::codec::{encode_chapter_with_layout, encode_manifest};
use reader_ir_core::render::page_engine::{
    layout_chapter, ChapterPageLayout, PageOverlaySpan, PageViewportConfig,
};
use reader_ir_core::render::{render_math_to_rgba_blob, render_svg_to_rgba_blob};
use reader_ir_core::search::{
    search_fields, BookSearchIndex, SearchCursor, SearchHit, SearchMode, SearchQuery,
};
use reader_ir_core::{BookFormatKind, MathFormat, OpenedBook, RendererCapabilities};

struct BookEntry {
    book: OpenedBook,
    search_index: BookSearchIndex,
    active_search: Option<(i64, SearchCursor)>,
}

static NEXT_HANDLE: AtomicI64 = AtomicI64::new(1);
static NEXT_SEARCH_ID: AtomicI64 = AtomicI64::new(1);
static BOOKS: OnceLock<Mutex<HashMap<i64, Arc<Mutex<BookEntry>>>>> = OnceLock::new();
static LAST_ERROR: OnceLock<Mutex<String>> = OnceLock::new();

fn books_map() -> &'static Mutex<HashMap<i64, Arc<Mutex<BookEntry>>>> {
    BOOKS.get_or_init(|| Mutex::new(HashMap::new()))
}

fn get_book(handle: i64) -> Result<Arc<Mutex<BookEntry>>, String> {
    let map = books_map()
        .lock()
        .map_err(|_| "Book handle registry lock poisoned".to_string())?;
    map.get(&handle)
        .cloned()
        .ok_or_else(|| format!("Unknown book handle {handle}"))
}

fn set_last_error(msg: impl Into<String>) {
    let lock = LAST_ERROR.get_or_init(|| Mutex::new(String::new()));
    if let Ok(mut guard) = lock.lock() {
        *guard = msg.into();
    }
}

fn get_last_error() -> String {
    let lock = LAST_ERROR.get_or_init(|| Mutex::new(String::new()));
    lock.lock().map(|g| g.clone()).unwrap_or_default()
}

fn open_book_internal(
    mut env: JNIEnv,
    path: JString,
    format_hint: JString,
    caps: RendererCapabilities,
) -> jlong {
    let path_str: String = match env.get_string(&path) {
        Ok(s) => s.into(),
        Err(e) => {
            set_last_error(format!("Invalid path string: {e}"));
            return 0;
        }
    };
    let hint_str: String = match env.get_string(&format_hint) {
        Ok(s) => s.into(),
        Err(_) => String::new(),
    };
    let hint = BookFormatKind::from_hint(&hint_str);
    match OpenedBook::open_with_caps(&PathBuf::from(&path_str), hint, caps) {
        Ok(book) => {
            let handle = NEXT_HANDLE.fetch_add(1, Ordering::Relaxed);
            if let Ok(mut map) = books_map().lock() {
                map.insert(
                    handle,
                    Arc::new(Mutex::new(BookEntry {
                        book,
                        search_index: BookSearchIndex::new(),
                        active_search: None,
                    })),
                );
                handle
            } else {
                set_last_error("Book handle registry lock poisoned");
                0
            }
        }
        Err(e) => {
            set_last_error(e);
            0
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_com_linleon_reader_feature_reader_ir_NativeBookIrBridge_nativeOpenBook(
    env: JNIEnv,
    _class: JClass,
    path: JString,
    format_hint: JString,
) -> jlong {
    open_book_internal(env, path, format_hint, RendererCapabilities::default())
}

#[no_mangle]
pub extern "system" fn Java_com_linleon_reader_feature_reader_ir_NativeBookIrBridge_nativeOpenBookWithCaps(
    env: JNIEnv,
    _class: JClass,
    path: JString,
    format_hint: JString,
    supports_svg: jboolean,
    supports_math: jboolean,
    max_table_columns: jint,
) -> jlong {
    let caps = RendererCapabilities {
        supports_svg: supports_svg == JNI_TRUE,
        supports_math: supports_math == JNI_TRUE,
        max_table_columns: max_table_columns.clamp(0, u16::MAX as i32) as u16,
    };
    open_book_internal(env, path, format_hint, caps)
}

#[no_mangle]
pub extern "system" fn Java_com_linleon_reader_feature_reader_ir_NativeBookIrBridge_nativeGetManifest<
    'local,
>(
    env: JNIEnv<'local>,
    _class: JClass<'local>,
    handle: jlong,
) -> JByteArray<'local> {
    let book_arc = match get_book(handle) {
        Ok(b) => b,
        Err(e) => {
            set_last_error(e);
            return JByteArray::default();
        }
    };
    let bytes = match book_arc.lock() {
        Ok(entry) => encode_manifest(entry.book.manifest()),
        Err(_) => {
            set_last_error("Book lock poisoned");
            return JByteArray::default();
        }
    };
    env.byte_array_from_slice(&bytes).unwrap_or_default()
}

#[no_mangle]
pub extern "system" fn Java_com_linleon_reader_feature_reader_ir_NativeBookIrBridge_nativeLoadChapter<
    'local,
>(
    env: JNIEnv<'local>,
    _class: JClass<'local>,
    handle: jlong,
    chapter_index: jint,
    feature_mask: jint,
) -> JByteArray<'local> {
    if chapter_index < 0 {
        set_last_error("Negative chapter index");
        return JByteArray::default();
    }
    let book_arc = match get_book(handle) {
        Ok(b) => b,
        Err(e) => {
            set_last_error(e);
            return JByteArray::default();
        }
    };
    let mask = feature_mask.max(0) as u32;
    let bytes = match book_arc.lock() {
        Ok(mut entry) => match entry.book.load_chapter_with_layout(chapter_index as u32, mask) {
            Ok((chapter, layout)) => encode_chapter_with_layout(&chapter, layout.as_ref()),
            Err(e) => {
                set_last_error(e);
                return JByteArray::default();
            }
        },
        Err(_) => {
            set_last_error("Book lock poisoned");
            return JByteArray::default();
        }
    };
    env.byte_array_from_slice(&bytes).unwrap_or_default()
}

#[no_mangle]
pub extern "system" fn Java_com_linleon_reader_feature_reader_ir_NativeBookIrBridge_nativeLoadResource<
    'local,
>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    handle: jlong,
    resource_path: JString<'local>,
) -> JByteArray<'local> {
    let res_str: String = match env.get_string(&resource_path) {
        Ok(s) => s.into(),
        Err(e) => {
            set_last_error(format!("Invalid resource path: {e}"));
            return JByteArray::default();
        }
    };
    let book_arc = match get_book(handle) {
        Ok(b) => b,
        Err(e) => {
            set_last_error(e);
            return JByteArray::default();
        }
    };
    let result = match book_arc.lock() {
        Ok(mut entry) => entry
            .book
            .load_resource_with(&res_str, |data| env.byte_array_from_slice(data)),
        Err(_) => {
            set_last_error("Book lock poisoned");
            return JByteArray::default();
        }
    };
    match result {
        Ok(Ok(arr)) => arr,
        Ok(Err(_)) => JByteArray::default(),
        Err(e) => {
            set_last_error(e);
            JByteArray::default()
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_com_linleon_reader_feature_reader_ir_NativeBookIrBridge_nativeRenderSvg<
    'local,
>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    svg_xml: JString<'local>,
    max_width_px: jint,
    ink_color_argb: jint,
) -> JByteArray<'local> {
    let svg_str: String = match env.get_string(&svg_xml) {
        Ok(s) => s.into(),
        Err(e) => {
            set_last_error(format!("Invalid SVG string: {e}"));
            return JByteArray::default();
        }
    };
    match render_svg_to_rgba_blob(&svg_str, max_width_px.max(32) as u32, ink_color_argb as u32) {
        Ok(rgba) => env.byte_array_from_slice(&rgba).unwrap_or_default(),
        Err(e) => {
            set_last_error(e);
            JByteArray::default()
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_com_linleon_reader_feature_reader_ir_NativeBookIrBridge_nativeRenderMath<
    'local,
>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    source: JString<'local>,
    format_code: jint,
    display: jboolean,
    font_size_px: jfloat,
    max_width_px: jint,
    ink_color_argb: jint,
) -> JByteArray<'local> {
    let src_str: String = match env.get_string(&source) {
        Ok(s) => s.into(),
        Err(e) => {
            set_last_error(format!("Invalid math source string: {e}"));
            return JByteArray::default();
        }
    };
    let format = MathFormat::from_u8(format_code as u8);
    match render_math_to_rgba_blob(
        &src_str,
        format,
        display == JNI_TRUE,
        font_size_px,
        max_width_px.max(32) as u32,
        ink_color_argb as u32,
    ) {
        Ok(rgba) => env.byte_array_from_slice(&rgba).unwrap_or_default(),
        Err(e) => {
            set_last_error(e);
            JByteArray::default()
        }
    }
}

const RBFN_MAGIC: &[u8; 4] = b"RBFN";
const RBFN_VERSION: u16 = 1;
const RBSM_MAGIC: &[u8; 4] = b"RBSM";
const RBSM_VERSION: u16 = 1;

/// Returns embedded `@font-face` entries encoded in compact little-endian `RBFN` binary format.
#[no_mangle]
pub extern "system" fn Java_com_linleon_reader_feature_reader_ir_NativeBookIrBridge_nativeListFontFacesBinary<
    'local,
>(
    env: JNIEnv<'local>,
    _class: JClass<'local>,
    handle: jlong,
) -> JByteArray<'local> {
    let book_arc = match get_book(handle) {
        Ok(b) => b,
        Err(e) => {
            set_last_error(e);
            return JByteArray::default();
        }
    };
    let faces = match book_arc.lock() {
        Ok(mut entry) => entry.book.list_font_faces(),
        Err(_) => {
            set_last_error("Book lock poisoned");
            return JByteArray::default();
        }
    };
    let mut out = Vec::with_capacity(12 + faces.len() * 64);
    out.extend_from_slice(RBFN_MAGIC);
    out.extend_from_slice(&RBFN_VERSION.to_le_bytes());
    out.extend_from_slice(&0u16.to_le_bytes());
    out.extend_from_slice(&(faces.len().min(u32::MAX as usize) as u32).to_le_bytes());
    for face in &faces {
        write_rbsr_str(&mut out, &face.family);
        write_rbsr_str(&mut out, &face.resource_path);
        out.extend_from_slice(&face.weight.to_le_bytes());
        out.push(if face.italic { 1 } else { 0 });
    }
    env.byte_array_from_slice(&out).unwrap_or_default()
}

/// Returns EPUB 3 SMIL Media Overlay sync points in compact little-endian `RBSM` binary format.
#[no_mangle]
pub extern "system" fn Java_com_linleon_reader_feature_reader_ir_NativeBookIrBridge_nativeLoadMediaOverlaysBinary<
    'local,
>(
    env: JNIEnv<'local>,
    _class: JClass<'local>,
    handle: jlong,
) -> JByteArray<'local> {
    let book_arc = match get_book(handle) {
        Ok(b) => b,
        Err(e) => {
            set_last_error(e);
            return JByteArray::default();
        }
    };
    let points = match book_arc.lock() {
        Ok(mut entry) => entry.book.load_media_overlays(),
        Err(_) => {
            set_last_error("Book lock poisoned");
            return JByteArray::default();
        }
    };
    let mut out = Vec::with_capacity(12 + points.len() * 80);
    out.extend_from_slice(RBSM_MAGIC);
    out.extend_from_slice(&RBSM_VERSION.to_le_bytes());
    out.extend_from_slice(&0u16.to_le_bytes());
    out.extend_from_slice(&(points.len().min(u32::MAX as usize) as u32).to_le_bytes());
    for pt in &points {
        write_rbsr_str(&mut out, &pt.text_href);
        write_rbsr_str(&mut out, &pt.anchor_id);
        write_rbsr_str(&mut out, &pt.audio_href);
        out.extend_from_slice(&pt.clip_begin_ms.to_le_bytes());
        out.extend_from_slice(&pt.clip_end_ms.to_le_bytes());
    }
    env.byte_array_from_slice(&out).unwrap_or_default()
}

fn push_json_escaped(out: &mut String, s: &str) {
    let bytes = s.as_bytes();
    let mut start = 0usize;
    for (i, &b) in bytes.iter().enumerate() {
        let escaped = match b {
            b'"' => Some("\\\""),
            b'\\' => Some("\\\\"),
            b'\n' => Some("\\n"),
            b'\r' => Some("\\r"),
            b'\t' => Some("\\t"),
            0x00..=0x1F => {
                if start < i {
                    out.push_str(&s[start..i]);
                }
                use std::fmt::Write;
                let _ = write!(out, "\\u{:04x}", b as u32);
                start = i + 1;
                None
            }
            _ => None,
        };
        if let Some(esc) = escaped {
            if start < i {
                out.push_str(&s[start..i]);
            }
            out.push_str(esc);
            start = i + 1;
        }
    }
    if start < bytes.len() {
        out.push_str(&s[start..]);
    }
}

#[allow(clippy::too_many_arguments)]
fn build_search_query(
    query_str: String,
    mode: jint,
    case_sensitive: jboolean,
    whole_word: jboolean,
    scope_mask: jint,
    include_fields: jint,
    chapter_start: jint,
    chapter_end: jint,
    max_results: jint,
    snippet_radius: jint,
    chars_per_page: jint,
) -> SearchQuery {
    SearchQuery {
        query: query_str,
        mode: SearchMode::from_u8(mode.clamp(0, 255) as u8),
        case_sensitive: case_sensitive == JNI_TRUE,
        whole_word: whole_word == JNI_TRUE,
        scope_mask: scope_mask.max(0) as u32,
        include_fields: include_fields.max(0) as u32,
        chapter_start: if chapter_start >= 0 {
            Some(chapter_start as u32)
        } else {
            None
        },
        chapter_end: if chapter_end >= 0 {
            Some(chapter_end as u32)
        } else {
            None
        },
        max_results: max_results.max(0) as usize,
        snippet_radius: snippet_radius.max(0) as usize,
        chars_per_page: if chars_per_page > 0 {
            chars_per_page as u32
        } else {
            SearchQuery::DEFAULT_CHARS_PER_PAGE
        },
    }
}

fn serialize_search_hits_json(out: &mut String, hits: &[SearchHit], fields: u32) {
    use std::fmt::Write;
    let want_ch = (fields & search_fields::CHAPTER_TITLE) != 0;
    let want_sec = (fields & search_fields::SECTION_HEADING) != 0;
    let want_snip = (fields & search_fields::SNIPPET) != 0;
    let want_kind = (fields & search_fields::BLOCK_KIND) != 0;
    let want_page = (fields & search_fields::PAGE_ESTIMATE) != 0;

    for (idx, hit) in hits.iter().enumerate() {
        if idx > 0 {
            out.push(',');
        }
        let _ = write!(
            out,
            "{{\"ch\":{},\"slot\":{},\"slots\":{},\"off\":{},\"len\":{}",
            hit.chapter_index,
            hit.slot_index,
            hit.slot_count,
            hit.char_offset_utf16,
            hit.match_len_utf16
        );
        if want_ch {
            out.push_str(",\"chTitle\":\"");
            push_json_escaped(out, &hit.chapter_title);
            out.push('"');
        }
        if want_sec {
            out.push_str(",\"sec\":\"");
            push_json_escaped(out, &hit.section_heading);
            out.push('"');
        }
        if want_snip {
            out.push_str(",\"snip\":\"");
            push_json_escaped(out, &hit.snippet);
            let _ = write!(
                out,
                "\",\"mStart\":{},\"mEnd\":{}",
                hit.match_start_utf16, hit.match_end_utf16
            );
        }
        if want_kind {
            let _ = write!(out, ",\"kind\":\"{}\"", hit.block_kind.as_str());
        }
        if want_page {
            let _ = write!(
                out,
                ",\"page\":{},\"prog\":{:.6}",
                hit.virtual_page, hit.progression
            );
        }
        out.push('}');
    }
}

fn error_json(err: &str) -> String {
    let mut json = String::with_capacity(err.len() + 16);
    json.push_str("{\"error\":\"");
    push_json_escaped(&mut json, err);
    json.push_str("\"}");
    json
}

#[no_mangle]
pub extern "system" fn Java_com_linleon_reader_feature_reader_ir_NativeBookIrBridge_nativeSearchBook<
    'local,
>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    handle: jlong,
    query: JString<'local>,
    mode: jint,
    case_sensitive: jboolean,
    whole_word: jboolean,
    scope_mask: jint,
    include_fields: jint,
    chapter_start: jint,
    chapter_end: jint,
    max_results: jint,
    snippet_radius: jint,
    chars_per_page: jint,
) -> JString<'local> {
    let query_str: String = match env.get_string(&query) {
        Ok(s) => s.into(),
        Err(e) => {
            set_last_error(format!("Invalid search query string: {e}"));
            return env.new_string("").unwrap_or_default();
        }
    };
    let book_arc = match get_book(handle) {
        Ok(b) => b,
        Err(e) => {
            set_last_error(e);
            return env.new_string("").unwrap_or_default();
        }
    };
    let req = build_search_query(
        query_str,
        mode,
        case_sensitive,
        whole_word,
        scope_mask,
        include_fields,
        chapter_start,
        chapter_end,
        max_results,
        snippet_radius,
        chars_per_page,
    );
    let fields = req.include_fields;

    let result = match book_arc.lock() {
        Ok(mut entry) => {
            let BookEntry {
                book,
                search_index,
                ..
            } = &mut *entry;
            book.search_with_index(&req, search_index)
        }
        Err(_) => Err("Book lock poisoned".to_string()),
    };

    match result {
        Ok(res) => {
            use std::fmt::Write;
            let mut json = String::with_capacity(res.hits.len() * 160 + 96);
            let _ = write!(
                json,
                "{{\"hasMore\":{},\"totalVirtualPages\":{},\"chaptersSearched\":{},\"hits\":[",
                res.has_more, res.total_virtual_pages, res.chapters_searched
            );
            serialize_search_hits_json(&mut json, &res.hits, fields);
            json.push_str("]}");
            env.new_string(json).unwrap_or_default()
        }
        Err(err) => {
            set_last_error(&err);
            env.new_string(error_json(&err)).unwrap_or_default()
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_com_linleon_reader_feature_reader_ir_NativeBookIrBridge_nativeStartSearch<
    'local,
>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    handle: jlong,
    query: JString<'local>,
    mode: jint,
    case_sensitive: jboolean,
    whole_word: jboolean,
    scope_mask: jint,
    include_fields: jint,
    chapter_start: jint,
    chapter_end: jint,
    batch_size: jint,
    snippet_radius: jint,
    chars_per_page: jint,
) -> JString<'local> {
    let query_str: String = match env.get_string(&query) {
        Ok(s) => s.into(),
        Err(e) => {
            set_last_error(format!("Invalid search query string: {e}"));
            return env.new_string("").unwrap_or_default();
        }
    };
    let book_arc = match get_book(handle) {
        Ok(b) => b,
        Err(e) => {
            set_last_error(e);
            return env.new_string("").unwrap_or_default();
        }
    };
    let req = build_search_query(
        query_str,
        mode,
        case_sensitive,
        whole_word,
        scope_mask,
        include_fields,
        chapter_start,
        chapter_end,
        0,
        snippet_radius,
        chars_per_page,
    );
    let fields = req.include_fields;
    let batch_len = batch_size.max(1) as usize;

    let result = match book_arc.lock() {
        Ok(mut entry) => {
            entry.active_search = None;
            let BookEntry {
                book,
                search_index,
                active_search,
            } = &mut *entry;
            match book.start_search_cursor(&req) {
                Ok(Some(mut cursor)) => {
                    let batch = cursor.next_batch(book, search_index, batch_len);
                    let cached = search_index.cached_chapter_count();
                    let search_id = NEXT_SEARCH_ID.fetch_add(1, Ordering::Relaxed);
                    let returned_id = if batch.is_complete {
                        0
                    } else {
                        *active_search = Some((search_id, cursor));
                        search_id
                    };
                    Ok((returned_id, batch, cached))
                }
                Ok(None) => Ok((
                    0,
                    reader_ir_core::search::SearchBatchResult {
                        hits: Vec::new(),
                        total_found: 0,
                        is_complete: true,
                        has_more: false,
                        total_virtual_pages: 0,
                        chapters_searched: 0,
                        load_ms: 0,
                        scan_ms: 0,
                    },
                    search_index.cached_chapter_count(),
                )),
                Err(e) => Err(e),
            }
        }
        Err(_) => Err("Book lock poisoned".to_string()),
    };

    match result {
        Ok((search_id, batch, cached)) => {
            use std::fmt::Write;
            let mut json = String::with_capacity(batch.hits.len() * 160 + 160);
            let _ = write!(
                json,
                "{{\"searchId\":{},\"totalFound\":{},\"isComplete\":{},\"hasMore\":{},\"totalVirtualPages\":{},\"chaptersSearched\":{},\"loadMs\":{},\"scanMs\":{},\"cachedChapters\":{},\"hits\":[",
                search_id,
                batch.total_found,
                batch.is_complete,
                batch.has_more,
                batch.total_virtual_pages,
                batch.chapters_searched,
                batch.load_ms,
                batch.scan_ms,
                cached
            );
            serialize_search_hits_json(&mut json, &batch.hits, fields);
            json.push_str("]}");
            env.new_string(json).unwrap_or_default()
        }
        Err(err) => {
            set_last_error(&err);
            env.new_string(error_json(&err)).unwrap_or_default()
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_com_linleon_reader_feature_reader_ir_NativeBookIrBridge_nativeFetchNextSearchBatch<
    'local,
>(
    env: JNIEnv<'local>,
    _class: JClass<'local>,
    handle: jlong,
    search_id: jlong,
    batch_size: jint,
) -> JString<'local> {
    let book_arc = match get_book(handle) {
        Ok(b) => b,
        Err(e) => {
            set_last_error(e);
            return env.new_string("").unwrap_or_default();
        }
    };
    let batch_len = batch_size.max(1) as usize;
    let result = match book_arc.lock() {
        Ok(mut entry) => {
            let BookEntry {
                book,
                search_index,
                active_search,
            } = &mut *entry;
            let matches_id = active_search
                .as_ref()
                .map(|(id, _)| *id == search_id)
                .unwrap_or(false);
            if !matches_id {
                Ok((0u32, None, search_index.cached_chapter_count()))
            } else if let Some((_, mut cursor)) = active_search.take() {
                let fields = cursor.include_fields();
                let batch = cursor.next_batch(book, search_index, batch_len);
                let cached = search_index.cached_chapter_count();
                if !batch.is_complete {
                    *active_search = Some((search_id, cursor));
                }
                Ok((fields, Some(batch), cached))
            } else {
                Ok((0u32, None, search_index.cached_chapter_count()))
            }
        }
        Err(_) => Err("Book lock poisoned".to_string()),
    };

    match result {
        Ok((fields, Some(batch), cached)) => {
            use std::fmt::Write;
            let mut json = String::with_capacity(batch.hits.len() * 160 + 160);
            let returned_id = if batch.is_complete { 0 } else { search_id };
            let _ = write!(
                json,
                "{{\"searchId\":{},\"totalFound\":{},\"isComplete\":{},\"hasMore\":{},\"totalVirtualPages\":{},\"chaptersSearched\":{},\"loadMs\":{},\"scanMs\":{},\"cachedChapters\":{},\"hits\":[",
                returned_id,
                batch.total_found,
                batch.is_complete,
                batch.has_more,
                batch.total_virtual_pages,
                batch.chapters_searched,
                batch.load_ms,
                batch.scan_ms,
                cached
            );
            serialize_search_hits_json(&mut json, &batch.hits, fields);
            json.push_str("]}");
            env.new_string(json).unwrap_or_default()
        }
        Ok((_, None, _)) => env
            .new_string(
                "{\"searchId\":0,\"totalFound\":0,\"isComplete\":true,\"hasMore\":false,\"totalVirtualPages\":0,\"chaptersSearched\":0,\"loadMs\":0,\"scanMs\":0,\"cachedChapters\":0,\"hits\":[]}",
            )
            .unwrap_or_default(),
        Err(err) => {
            set_last_error(&err);
            env.new_string(error_json(&err)).unwrap_or_default()
        }
    }
}

const RBSR_MAGIC: &[u8; 4] = b"RBSR";
const RBSR_VERSION: u16 = 1;
const RBSR_FLAG_COMPLETE: u16 = 1 << 0;
const RBSR_FLAG_HAS_MORE: u16 = 1 << 1;

fn write_rbsr_str(out: &mut Vec<u8>, s: &str) {
    let bytes = s.as_bytes();
    let len = bytes.len().min(u32::MAX as usize);
    out.extend_from_slice(&(len as u32).to_le_bytes());
    out.extend_from_slice(&bytes[..len]);
}

fn encode_search_batch_rbsr(
    search_id: i64,
    batch: &reader_ir_core::search::SearchBatchResult,
    cached_chapters: usize,
    fields: u32,
) -> Vec<u8> {
    let want_ch = (fields & search_fields::CHAPTER_TITLE) != 0;
    let want_sec = (fields & search_fields::SECTION_HEADING) != 0;
    let want_snip = (fields & search_fields::SNIPPET) != 0;
    let want_kind = (fields & search_fields::BLOCK_KIND) != 0;
    let want_page = (fields & search_fields::PAGE_ESTIMATE) != 0;

    let mut flags = 0u16;
    if batch.is_complete {
        flags |= RBSR_FLAG_COMPLETE;
    }
    if batch.has_more {
        flags |= RBSR_FLAG_HAS_MORE;
    }

    let mut out = Vec::with_capacity(48 + batch.hits.len() * 128);
    out.extend_from_slice(RBSR_MAGIC);
    out.extend_from_slice(&RBSR_VERSION.to_le_bytes());
    out.extend_from_slice(&flags.to_le_bytes());
    out.extend_from_slice(&search_id.to_le_bytes());
    out.extend_from_slice(&(batch.total_found.min(u32::MAX as usize) as u32).to_le_bytes());
    out.extend_from_slice(&batch.total_virtual_pages.to_le_bytes());
    out.extend_from_slice(&batch.chapters_searched.to_le_bytes());
    out.extend_from_slice(&(batch.load_ms.min(u32::MAX as u64) as u32).to_le_bytes());
    out.extend_from_slice(&(batch.scan_ms.min(u32::MAX as u64) as u32).to_le_bytes());
    out.extend_from_slice(&(cached_chapters.min(u32::MAX as usize) as u32).to_le_bytes());
    out.extend_from_slice(&fields.to_le_bytes());
    out.extend_from_slice(&(batch.hits.len().min(u32::MAX as usize) as u32).to_le_bytes());

    for hit in &batch.hits {
        out.extend_from_slice(&hit.chapter_index.to_le_bytes());
        out.extend_from_slice(&hit.slot_index.to_le_bytes());
        out.extend_from_slice(&hit.slot_count.to_le_bytes());
        out.extend_from_slice(&hit.char_offset_utf16.to_le_bytes());
        out.extend_from_slice(&hit.match_len_utf16.to_le_bytes());
        if want_ch {
            write_rbsr_str(&mut out, &hit.chapter_title);
        }
        if want_sec {
            write_rbsr_str(&mut out, &hit.section_heading);
        }
        if want_snip {
            write_rbsr_str(&mut out, &hit.snippet);
            out.extend_from_slice(&hit.match_start_utf16.to_le_bytes());
            out.extend_from_slice(&hit.match_end_utf16.to_le_bytes());
        }
        if want_kind {
            write_rbsr_str(&mut out, hit.block_kind.as_str());
        }
        if want_page {
            out.extend_from_slice(&hit.virtual_page.to_le_bytes());
            out.extend_from_slice(&(hit.progression as f64).to_le_bytes());
        }
    }
    out
}

#[no_mangle]
pub extern "system" fn Java_com_linleon_reader_feature_reader_ir_NativeBookIrBridge_nativeStartSearchBinary<
    'local,
>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    handle: jlong,
    query: JString<'local>,
    mode: jint,
    case_sensitive: jboolean,
    whole_word: jboolean,
    scope_mask: jint,
    include_fields: jint,
    chapter_start: jint,
    chapter_end: jint,
    batch_size: jint,
    snippet_radius: jint,
    chars_per_page: jint,
) -> JByteArray<'local> {
    let query_str: String = match env.get_string(&query) {
        Ok(s) => s.into(),
        Err(e) => {
            set_last_error(format!("Invalid search query string: {e}"));
            return JByteArray::default();
        }
    };
    let book_arc = match get_book(handle) {
        Ok(b) => b,
        Err(e) => {
            set_last_error(e);
            return JByteArray::default();
        }
    };
    let req = build_search_query(
        query_str,
        mode,
        case_sensitive,
        whole_word,
        scope_mask,
        include_fields,
        chapter_start,
        chapter_end,
        0,
        snippet_radius,
        chars_per_page,
    );
    let fields = req.include_fields;
    let batch_len = batch_size.max(1) as usize;

    let result = match book_arc.lock() {
        Ok(mut entry) => {
            entry.active_search = None;
            let BookEntry {
                book,
                search_index,
                active_search,
            } = &mut *entry;
            match book.start_search_cursor(&req) {
                Ok(Some(mut cursor)) => {
                    let batch = cursor.next_batch(book, search_index, batch_len);
                    let cached = search_index.cached_chapter_count();
                    let search_id = NEXT_SEARCH_ID.fetch_add(1, Ordering::Relaxed);
                    let returned_id = if batch.is_complete {
                        0
                    } else {
                        *active_search = Some((search_id, cursor));
                        search_id
                    };
                    Ok(encode_search_batch_rbsr(returned_id, &batch, cached, fields))
                }
                Ok(None) => {
                    let empty = reader_ir_core::search::SearchBatchResult {
                        hits: Vec::new(),
                        total_found: 0,
                        is_complete: true,
                        has_more: false,
                        total_virtual_pages: 0,
                        chapters_searched: 0,
                        load_ms: 0,
                        scan_ms: 0,
                    };
                    Ok(encode_search_batch_rbsr(
                        0,
                        &empty,
                        search_index.cached_chapter_count(),
                        fields,
                    ))
                }
                Err(e) => Err(e),
            }
        }
        Err(_) => Err("Book lock poisoned".to_string()),
    };

    match result {
        Ok(bytes) => env.byte_array_from_slice(&bytes).unwrap_or_default(),
        Err(err) => {
            set_last_error(&err);
            JByteArray::default()
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_com_linleon_reader_feature_reader_ir_NativeBookIrBridge_nativeFetchNextSearchBatchBinary<
    'local,
>(
    env: JNIEnv<'local>,
    _class: JClass<'local>,
    handle: jlong,
    search_id: jlong,
    batch_size: jint,
) -> JByteArray<'local> {
    let book_arc = match get_book(handle) {
        Ok(b) => b,
        Err(e) => {
            set_last_error(e);
            return JByteArray::default();
        }
    };
    let batch_len = batch_size.max(1) as usize;
    let result = match book_arc.lock() {
        Ok(mut entry) => {
            let BookEntry {
                book,
                search_index,
                active_search,
            } = &mut *entry;
            let matches_id = active_search
                .as_ref()
                .map(|(id, _)| *id == search_id)
                .unwrap_or(false);
            if !matches_id {
                let empty = reader_ir_core::search::SearchBatchResult {
                    hits: Vec::new(),
                    total_found: 0,
                    is_complete: true,
                    has_more: false,
                    total_virtual_pages: 0,
                    chapters_searched: 0,
                    load_ms: 0,
                    scan_ms: 0,
                };
                Ok(encode_search_batch_rbsr(
                    0,
                    &empty,
                    search_index.cached_chapter_count(),
                    0,
                ))
            } else if let Some((_, mut cursor)) = active_search.take() {
                let fields = cursor.include_fields();
                let batch = cursor.next_batch(book, search_index, batch_len);
                let cached = search_index.cached_chapter_count();
                let returned_id = if batch.is_complete { 0 } else { search_id };
                if !batch.is_complete {
                    *active_search = Some((search_id, cursor));
                }
                Ok(encode_search_batch_rbsr(returned_id, &batch, cached, fields))
            } else {
                let empty = reader_ir_core::search::SearchBatchResult {
                    hits: Vec::new(),
                    total_found: 0,
                    is_complete: true,
                    has_more: false,
                    total_virtual_pages: 0,
                    chapters_searched: 0,
                    load_ms: 0,
                    scan_ms: 0,
                };
                Ok(encode_search_batch_rbsr(
                    0,
                    &empty,
                    search_index.cached_chapter_count(),
                    0,
                ))
            }
        }
        Err(_) => Err("Book lock poisoned".to_string()),
    };

    match result {
        Ok(bytes) => env.byte_array_from_slice(&bytes).unwrap_or_default(),
        Err(err) => {
            set_last_error(&err);
            JByteArray::default()
        }
    }
}

/// Counts exact matching occurrences across the book with zero snippet/JSON allocation.
#[no_mangle]
pub extern "system" fn Java_com_linleon_reader_feature_reader_ir_NativeBookIrBridge_nativeCountSearchMatches(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    query: JString,
    mode: jint,
    case_sensitive: jboolean,
    whole_word: jboolean,
    scope_mask: jint,
    chapter_start: jint,
    chapter_end: jint,
) -> jint {
    let query_str: String = match env.get_string(&query) {
        Ok(s) => s.into(),
        Err(_) => return -1,
    };
    let book_arc = match get_book(handle) {
        Ok(b) => b,
        Err(_) => return -1,
    };
    let req = build_search_query(
        query_str,
        mode,
        case_sensitive,
        whole_word,
        scope_mask,
        0, // location-only: zero snippet/title/heading allocation
        chapter_start,
        chapter_end,
        1_000_000,
        0,
        SearchQuery::DEFAULT_CHARS_PER_PAGE as jint,
    );
    let count = match book_arc.lock() {
        Ok(mut entry) => {
            let BookEntry {
                book, search_index, ..
            } = &mut *entry;
            match book.search_with_index(&req, search_index) {
                Ok(res) => res.hits.len().min(i32::MAX as usize) as jint,
                Err(_) => -1,
            }
        }
        Err(_) => -1,
    };
    count
}

#[no_mangle]
pub extern "system" fn Java_com_linleon_reader_feature_reader_ir_NativeBookIrBridge_nativeLoadSearchIndex(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    path: JString,
) -> jboolean {
    let path_str: String = match env.get_string(&path) {
        Ok(s) => s.into(),
        Err(e) => {
            set_last_error(format!("Invalid search index path: {e}"));
            return 0;
        }
    };
    let bytes = match std::fs::read(&path_str) {
        Ok(b) => b,
        Err(_) => return 0,
    };
    let decoded = match BookSearchIndex::decode_binary(&bytes) {
        Ok(idx) => idx,
        Err(e) => {
            set_last_error(e);
            return 0;
        }
    };
    let book_arc = match get_book(handle) {
        Ok(b) => b,
        Err(e) => {
            set_last_error(e);
            return 0;
        }
    };
    let res = match book_arc.lock() {
        Ok(mut entry) => {
            entry.search_index = decoded;
            JNI_TRUE
        }
        Err(_) => 0,
    };
    res
}

#[no_mangle]
pub extern "system" fn Java_com_linleon_reader_feature_reader_ir_NativeBookIrBridge_nativeSaveSearchIndex(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    path: JString,
) -> jboolean {
    let path_str: String = match env.get_string(&path) {
        Ok(s) => s.into(),
        Err(e) => {
            set_last_error(format!("Invalid search index path: {e}"));
            return 0;
        }
    };
    let book_arc = match get_book(handle) {
        Ok(b) => b,
        Err(e) => {
            set_last_error(e);
            return 0;
        }
    };
    let bytes = match book_arc.lock() {
        Ok(entry) => entry.search_index.encode_binary(),
        Err(_) => return 0,
    };
    let target = PathBuf::from(&path_str);
    if let Some(parent) = target.parent() {
        let _ = std::fs::create_dir_all(parent);
    }
    let tmp = target.with_extension("rbidx.tmp");
    if std::fs::write(&tmp, &bytes).is_err() {
        return 0;
    }
    if std::fs::rename(&tmp, &target).is_err() {
        let _ = std::fs::remove_file(&tmp);
        if std::fs::write(&target, &bytes).is_err() {
            return 0;
        }
    }
    JNI_TRUE
}

#[no_mangle]
pub extern "system" fn Java_com_linleon_reader_feature_reader_ir_NativeBookIrBridge_nativeIndexSearchChapter(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
    chapter_index: jint,
) -> jboolean {
    if chapter_index < 0 {
        return 0;
    }
    let book_arc = match get_book(handle) {
        Ok(b) => b,
        Err(_) => return 0,
    };
    let res = match book_arc.lock() {
        Ok(mut entry) => {
            let BookEntry {
                book,
                search_index,
                ..
            } = &mut *entry;
            match search_index.index_book_chapter(book, chapter_index as usize) {
                Ok(_) => JNI_TRUE,
                Err(_) => 0,
            }
        }
        Err(_) => 0,
    };
    res
}

#[no_mangle]
pub extern "system" fn Java_com_linleon_reader_feature_reader_ir_NativeBookIrBridge_nativeClearSearch(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
) {
    if let Ok(book_arc) = get_book(handle) {
        if let Ok(mut entry) = book_arc.lock() {
            entry.active_search = None;
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_com_linleon_reader_feature_reader_ir_NativeBookIrBridge_nativeCloseBook(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
) {
    if let Ok(mut map) = books_map().lock() {
        map.remove(&handle);
    }
}

#[no_mangle]
pub extern "system" fn Java_com_linleon_reader_feature_reader_ir_NativeBookIrBridge_nativeLastError<
    'local,
>(
    env: JNIEnv<'local>,
    _class: JClass<'local>,
) -> JString<'local> {
    let err = get_last_error();
    env.new_string(err).unwrap_or_default()
}

// ---------------------------------------------------------------------------
// Rust Native Page Engine Bridge (com.linleon.reader.feature.reader.ir.RustRenderBridge)
// ---------------------------------------------------------------------------

static NEXT_LAYOUT_HANDLE: AtomicI64 = AtomicI64::new(1);
static PAGE_LAYOUTS: OnceLock<Mutex<HashMap<i64, Arc<ChapterPageLayout>>>> = OnceLock::new();

fn layouts_map() -> &'static Mutex<HashMap<i64, Arc<ChapterPageLayout>>> {
    PAGE_LAYOUTS.get_or_init(|| Mutex::new(HashMap::new()))
}

fn get_layout(handle: i64) -> Result<Arc<ChapterPageLayout>, String> {
    let map = layouts_map()
        .lock()
        .map_err(|_| "Layout handle registry lock poisoned".to_string())?;
    map.get(&handle)
        .cloned()
        .ok_or_else(|| format!("Unknown layout handle {handle}"))
}

fn sanitize_f32(value: f32, min_value: f32, fallback: f32) -> f32 {
    if value.is_finite() {
        value.max(min_value)
    } else {
        fallback
    }
}

fn json_f32(value: f32) -> f32 {
    if value.is_finite() {
        value
    } else {
        0.0
    }
}

fn empty_hit_test_json() -> &'static str {
    concat!(
        "{\"found\":false,\"blockIndex\":-1,\"charOffset\":-1,",
        "\"text\":\"\",\"linkHref\":\"\",\"isFootnote\":false,",
        "\"rectLeft\":0,\"rectTop\":0,\"rectRight\":0,\"rectBottom\":0}"
    )
}

fn empty_selection_json() -> &'static str {
    "{\"text\":\"\",\"rects\":[],\"startBlock\":-1,\"startChar\":-1,\"endBlock\":-1,\"endChar\":-1}"
}

fn decode_overlay_spans(
    env: &JNIEnv,
    block_indices: &JIntArray,
    start_chars: &JIntArray,
    end_chars: &JIntArray,
    colors: &JIntArray,
    kinds: &JByteArray,
) -> Result<Vec<PageOverlaySpan>, String> {
    let null_flags = [
        block_indices.is_null(),
        start_chars.is_null(),
        end_chars.is_null(),
        colors.is_null(),
        kinds.is_null(),
    ];
    if null_flags.iter().all(|&is_null| is_null) {
        return Ok(Vec::new());
    }
    if null_flags.iter().any(|&is_null| is_null) {
        return Err("Overlay arrays must either all be null or all be non-null".to_string());
    }
    let len_blocks = env
        .get_array_length(block_indices)
        .map_err(|e| format!("Invalid overlay block indices array: {e}"))?;
    let len_starts = env
        .get_array_length(start_chars)
        .map_err(|e| format!("Invalid overlay start chars array: {e}"))?;
    let len_ends = env
        .get_array_length(end_chars)
        .map_err(|e| format!("Invalid overlay end chars array: {e}"))?;
    let len_colors = env
        .get_array_length(colors)
        .map_err(|e| format!("Invalid overlay colors array: {e}"))?;
    let len_kinds = env
        .get_array_length(kinds)
        .map_err(|e| format!("Invalid overlay kinds array: {e}"))?;

    if len_blocks != len_starts
        || len_blocks != len_ends
        || len_blocks != len_colors
        || len_blocks != len_kinds
    {
        return Err(format!(
            concat!(
                "Overlay array length mismatch: blocks={}, starts={}, ",
                "ends={}, colors={}, kinds={}"
            ),
            len_blocks, len_starts, len_ends, len_colors, len_kinds
        ));
    }
    if len_blocks <= 0 {
        return Ok(Vec::new());
    }

    let len = len_blocks as usize;
    let mut blocks_buf = vec![0i32; len];
    let mut starts_buf = vec![0i32; len];
    let mut ends_buf = vec![0i32; len];
    let mut colors_buf = vec![0i32; len];
    let mut kinds_buf = vec![0i8; len];

    env.get_int_array_region(block_indices, 0, &mut blocks_buf)
        .map_err(|e| format!("Failed reading overlay block indices: {e}"))?;
    env.get_int_array_region(start_chars, 0, &mut starts_buf)
        .map_err(|e| format!("Failed reading overlay start chars: {e}"))?;
    env.get_int_array_region(end_chars, 0, &mut ends_buf)
        .map_err(|e| format!("Failed reading overlay end chars: {e}"))?;
    env.get_int_array_region(colors, 0, &mut colors_buf)
        .map_err(|e| format!("Failed reading overlay colors: {e}"))?;
    env.get_byte_array_region(kinds, 0, &mut kinds_buf)
        .map_err(|e| format!("Failed reading overlay kinds: {e}"))?;

    let mut spans = Vec::with_capacity(len);
    for i in 0..len {
        let block_index = blocks_buf[i].max(0) as u32;
        let start_char = starts_buf[i].max(0) as u32;
        let end_char = ends_buf[i].max(0) as u32;
        if end_char <= start_char {
            continue;
        }
        spans.push(PageOverlaySpan {
            block_index,
            start_char,
            end_char,
            argb: colors_buf[i] as u32,
            kind: kinds_buf[i] as u8,
        });
    }
    Ok(spans)
}

#[no_mangle]
pub extern "system" fn Java_com_linleon_reader_feature_reader_ir_RustRenderBridge_nativeIsAvailable(
    _env: JNIEnv,
    _class: JClass,
) -> jboolean {
    JNI_TRUE
}

#[allow(clippy::too_many_arguments)]
#[no_mangle]
pub extern "system" fn Java_com_linleon_reader_feature_reader_ir_RustRenderBridge_nativeLayoutChapter(
    _env: JNIEnv,
    _class: JClass,
    book_handle: jlong,
    chapter_index: jint,
    width_px: jint,
    height_px: jint,
    pad_left_px: jfloat,
    pad_top_px: jfloat,
    pad_right_px: jfloat,
    pad_bottom_px: jfloat,
    font_size_px: jfloat,
    line_height_mult: jfloat,
    paragraph_gap_px: jfloat,
    heading_scale: jfloat,
    bg_argb: jint,
    ink_argb: jint,
    accent_argb: jint,
    first_line_indent_cjk: jboolean,
    chapter_page_break: jboolean,
    is_dark: jboolean,
) -> jlong {
    if chapter_index < 0 {
        set_last_error("Negative chapter index for Rust layout");
        return 0;
    }
    if width_px <= 0 || height_px <= 0 {
        set_last_error(format!(
            "Invalid viewport dimensions for Rust layout: {width_px}x{height_px}"
        ));
        return 0;
    }
    let book_arc = match get_book(book_handle) {
        Ok(b) => b,
        Err(e) => {
            set_last_error(e);
            return 0;
        }
    };
    let chapter = match book_arc.lock() {
        Ok(mut entry) => match entry.book.load_chapter(chapter_index as u32) {
            Ok(mut ch) => {
                for block in &mut ch.blocks {
                    if let reader_ir_core::Block::Image {
                        resource_path,
                        width_px,
                        height_px,
                        ..
                    } = block
                    {
                        if (*width_px == 0 || *height_px == 0) && !resource_path.is_empty() {
                            if let Ok(bytes) = entry.book.load_resource(resource_path) {
                                if let Some((w, h)) =
                                    reader_ir_core::render::media_embed::probe_image_dimensions(
                                        &bytes,
                                    )
                                {
                                    *width_px = w;
                                    *height_px = h;
                                }
                            }
                        }
                    }
                }
                ch
            }
            Err(e) => {
                set_last_error(e);
                return 0;
            }
        },
        Err(_) => {
            set_last_error("Book lock poisoned");
            return 0;
        }
    };

    let config = PageViewportConfig {
        width_px: width_px as u32,
        height_px: height_px as u32,
        pad_left_px: sanitize_f32(pad_left_px, 0.0, 0.0),
        pad_top_px: sanitize_f32(pad_top_px, 0.0, 0.0),
        pad_right_px: sanitize_f32(pad_right_px, 0.0, 0.0),
        pad_bottom_px: sanitize_f32(pad_bottom_px, 0.0, 0.0),
        font_size_px: sanitize_f32(font_size_px, 1.0, 32.0),
        line_height_mult: sanitize_f32(line_height_mult, 0.5, 1.5),
        paragraph_gap_px: sanitize_f32(paragraph_gap_px, 0.0, 12.0),
        heading_scale: sanitize_f32(heading_scale, 0.5, 1.25),
        bg_argb: bg_argb as u32,
        ink_argb: ink_argb as u32,
        accent_argb: accent_argb as u32,
        first_line_indent_cjk: first_line_indent_cjk == JNI_TRUE,
        chapter_page_break: chapter_page_break == JNI_TRUE,
        is_dark: is_dark == JNI_TRUE,
    };

    let layout = layout_chapter(&chapter, config);
    let handle = NEXT_LAYOUT_HANDLE.fetch_add(1, Ordering::Relaxed);
    match layouts_map().lock() {
        Ok(mut map) => {
            map.insert(handle, Arc::new(layout));
            handle
        }
        Err(_) => {
            set_last_error("Layout handle registry lock poisoned");
            0
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_com_linleon_reader_feature_reader_ir_RustRenderBridge_nativeGetPageCount(
    _env: JNIEnv,
    _class: JClass,
    layout_handle: jlong,
) -> jint {
    let layout = match get_layout(layout_handle) {
        Ok(l) => l,
        Err(e) => {
            set_last_error(e);
            return 0;
        }
    };
    layout.page_count().min(i32::MAX as usize) as jint
}

#[allow(clippy::too_many_arguments)]
#[no_mangle]
pub extern "system" fn Java_com_linleon_reader_feature_reader_ir_RustRenderBridge_nativeRenderPageRgba<
    'local,
>(
    env: JNIEnv<'local>,
    _class: JClass<'local>,
    layout_handle: jlong,
    page_index: jint,
    overlay_block_indices: JIntArray<'local>,
    overlay_start_chars: JIntArray<'local>,
    overlay_end_chars: JIntArray<'local>,
    overlay_colors: JIntArray<'local>,
    overlay_kinds: JByteArray<'local>,
) -> JByteArray<'local> {
    if page_index < 0 {
        set_last_error("Negative page index for Rust render");
        return JByteArray::default();
    }
    let layout = match get_layout(layout_handle) {
        Ok(l) => l,
        Err(e) => {
            set_last_error(e);
            return JByteArray::default();
        }
    };
    let overlays = match decode_overlay_spans(
        &env,
        &overlay_block_indices,
        &overlay_start_chars,
        &overlay_end_chars,
        &overlay_colors,
        &overlay_kinds,
    ) {
        Ok(list) => list,
        Err(e) => {
            set_last_error(e);
            return JByteArray::default();
        }
    };
    match layout.render_page_rgba(page_index as usize, &overlays) {
        Some(bytes) => env.byte_array_from_slice(&bytes).unwrap_or_default(),
        None => {
            set_last_error(format!("Page index {page_index} out of bounds"));
            JByteArray::default()
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_com_linleon_reader_feature_reader_ir_RustRenderBridge_nativeRenderPageDisplayList<
    'local,
>(
    env: JNIEnv<'local>,
    _class: JClass<'local>,
    layout_handle: jlong,
    page_index: jint,
    overlay_block_indices: JIntArray<'local>,
    overlay_start_chars: JIntArray<'local>,
    overlay_end_chars: JIntArray<'local>,
    overlay_colors: JIntArray<'local>,
    overlay_kinds: JByteArray<'local>,
) -> JByteArray<'local> {
    if page_index < 0 {
        set_last_error("Negative page index for Rust display list");
        return JByteArray::default();
    }
    let layout = match get_layout(layout_handle) {
        Ok(l) => l,
        Err(e) => {
            set_last_error(e);
            return JByteArray::default();
        }
    };
    let overlays = match decode_overlay_spans(
        &env,
        &overlay_block_indices,
        &overlay_start_chars,
        &overlay_end_chars,
        &overlay_colors,
        &overlay_kinds,
    ) {
        Ok(list) => list,
        Err(e) => {
            set_last_error(e);
            return JByteArray::default();
        }
    };
    match layout.render_page_display_list(page_index as usize, &overlays) {
        Some(bytes) => env.byte_array_from_slice(&bytes).unwrap_or_default(),
        None => JByteArray::default(),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_linleon_reader_feature_reader_ir_RustRenderBridge_nativeHitTest<
    'local,
>(
    env: JNIEnv<'local>,
    _class: JClass<'local>,
    layout_handle: jlong,
    page_index: jint,
    x: jfloat,
    y: jfloat,
) -> JString<'local> {
    if page_index < 0 {
        set_last_error("Negative page index for Rust hit test");
        return env.new_string(empty_hit_test_json()).unwrap_or_default();
    }
    let layout = match get_layout(layout_handle) {
        Ok(l) => l,
        Err(e) => {
            set_last_error(e);
            return env.new_string(empty_hit_test_json()).unwrap_or_default();
        }
    };
    let hit = layout.hit_test(page_index as usize, json_f32(x), json_f32(y));
    use std::fmt::Write;
    let mut json = String::with_capacity(hit.text.len() + hit.link_href.len() + 144);
    let _ = write!(
        json,
        "{{\"found\":{},\"blockIndex\":{},\"charOffset\":{},\"text\":\"",
        hit.found, hit.block_index, hit.char_offset
    );
    push_json_escaped(&mut json, &hit.text);
    json.push_str("\",\"linkHref\":\"");
    push_json_escaped(&mut json, &hit.link_href);
    let _ = write!(
        json,
        concat!(
            "\",\"isFootnote\":{},\"rectLeft\":{},\"rectTop\":{},",
            "\"rectRight\":{},\"rectBottom\":{}}}"
        ),
        hit.is_footnote,
        json_f32(hit.rect_left),
        json_f32(hit.rect_top),
        json_f32(hit.rect_right),
        json_f32(hit.rect_bottom)
    );
    env.new_string(json).unwrap_or_default()
}

#[no_mangle]
pub extern "system" fn Java_com_linleon_reader_feature_reader_ir_RustRenderBridge_nativeSelectRange<
    'local,
>(
    env: JNIEnv<'local>,
    _class: JClass<'local>,
    layout_handle: jlong,
    page_index: jint,
    x1: jfloat,
    y1: jfloat,
    x2: jfloat,
    y2: jfloat,
) -> JString<'local> {
    if page_index < 0 {
        set_last_error("Negative page index for Rust select range");
        return env.new_string(empty_selection_json()).unwrap_or_default();
    }
    let layout = match get_layout(layout_handle) {
        Ok(l) => l,
        Err(e) => {
            set_last_error(e);
            return env.new_string(empty_selection_json()).unwrap_or_default();
        }
    };
    let sel = layout.select_range(
        page_index as usize,
        json_f32(x1),
        json_f32(y1),
        json_f32(x2),
        json_f32(y2),
    );
    use std::fmt::Write;
    let mut json = String::with_capacity(sel.text.len() + sel.rects.len() * 32 + 96);
    json.push_str("{\"text\":\"");
    push_json_escaped(&mut json, &sel.text);
    json.push_str("\",\"rects\":[");
    for (idx, rect) in sel.rects.iter().enumerate() {
        if idx > 0 {
            json.push(',');
        }
        let _ = write!(
            json,
            "[{},{},{},{}]",
            json_f32(rect[0]),
            json_f32(rect[1]),
            json_f32(rect[2]),
            json_f32(rect[3])
        );
    }
    let _ = write!(
        json,
        "],\"startBlock\":{},\"startChar\":{},\"endBlock\":{},\"endChar\":{}}}",
        sel.start_block, sel.start_char, sel.end_block, sel.end_char
    );
    env.new_string(json).unwrap_or_default()
}

#[no_mangle]
pub extern "system" fn Java_com_linleon_reader_feature_reader_ir_RustRenderBridge_nativeDisposeLayout(
    _env: JNIEnv,
    _class: JClass,
    layout_handle: jlong,
) {
    if let Ok(mut map) = layouts_map().lock() {
        map.remove(&layout_handle);
    }
}

#[allow(clippy::too_many_arguments)]
#[no_mangle]
pub extern "system" fn Java_com_linleon_reader_feature_reader_ir_RustRenderBridge_nativeCountBookPages<
    'local,
>(
    env: JNIEnv<'local>,
    _class: JClass<'local>,
    book_handle: jlong,
    width_px: jint,
    height_px: jint,
    pad_left_px: jfloat,
    pad_top_px: jfloat,
    pad_right_px: jfloat,
    pad_bottom_px: jfloat,
    font_size_px: jfloat,
    line_height_mult: jfloat,
    paragraph_gap_px: jfloat,
    heading_scale: jfloat,
    first_line_indent_cjk: jboolean,
    chapter_page_break: jboolean,
) -> JIntArray<'local> {
    if width_px <= 0 || height_px <= 0 {
        set_last_error(format!(
            "Invalid viewport dimensions for Rust page count: {width_px}x{height_px}"
        ));
        return JIntArray::default();
    }
    let book_arc = match get_book(book_handle) {
        Ok(b) => b,
        Err(e) => {
            set_last_error(e);
            return JIntArray::default();
        }
    };
    let chapter_count = match book_arc.lock() {
        Ok(entry) => entry.book.manifest().chapters.len(),
        Err(_) => {
            set_last_error("Book lock poisoned");
            return JIntArray::default();
        }
    };
    if chapter_count == 0 {
        return env.new_int_array(0).unwrap_or_default();
    }

    let config = PageViewportConfig {
        width_px: width_px as u32,
        height_px: height_px as u32,
        pad_left_px: sanitize_f32(pad_left_px, 0.0, 0.0),
        pad_top_px: sanitize_f32(pad_top_px, 0.0, 0.0),
        pad_right_px: sanitize_f32(pad_right_px, 0.0, 0.0),
        pad_bottom_px: sanitize_f32(pad_bottom_px, 0.0, 0.0),
        font_size_px: sanitize_f32(font_size_px, 1.0, 32.0),
        line_height_mult: sanitize_f32(line_height_mult, 0.5, 1.5),
        paragraph_gap_px: sanitize_f32(paragraph_gap_px, 0.0, 12.0),
        heading_scale: sanitize_f32(heading_scale, 0.5, 1.25),
        bg_argb: 0xFFFFFFFF,
        ink_argb: 0xFF000000,
        accent_argb: 0xFF000000,
        first_line_indent_cjk: first_line_indent_cjk == JNI_TRUE,
        chapter_page_break: chapter_page_break == JNI_TRUE,
        is_dark: false,
    };

    let mut counts = Vec::with_capacity(chapter_count);
    for idx in 0..chapter_count {
        let chapter = match book_arc.lock() {
            Ok(mut entry) => entry.book.load_chapter(idx as u32),
            Err(_) => {
                set_last_error("Book lock poisoned");
                return JIntArray::default();
            }
        };
        let pages = match chapter {
            Ok(ch) => reader_ir_core::render::page_engine::count_chapter_pages(&ch, config)
                .min(i32::MAX as usize) as jint,
            Err(_) => 0,
        };
        counts.push(pages);
    }

    let arr = match env.new_int_array(counts.len() as jint) {
        Ok(a) => a,
        Err(e) => {
            set_last_error(format!("Failed allocating page counts array: {e}"));
            return JIntArray::default();
        }
    };
    if let Err(e) = env.set_int_array_region(&arr, 0, &counts) {
        set_last_error(format!("Failed writing page counts array: {e}"));
        return JIntArray::default();
    }
    arr
}

fn detect_image_mime_and_dims(href: &str, bytes: &[u8]) -> (String, u32, u32) {
    if bytes.len() >= 8 && &bytes[..8] == b"\x89PNG\r\n\x1a\n" {
        let (w, h) = if bytes.len() >= 24 && &bytes[12..16] == b"IHDR" {
            let w = u32::from_be_bytes([bytes[16], bytes[17], bytes[18], bytes[19]]);
            let h = u32::from_be_bytes([bytes[20], bytes[21], bytes[22], bytes[23]]);
            (w, h)
        } else {
            (0, 0)
        };
        return ("image/png".to_string(), w, h);
    }

    let path_no_frag = href
        .split('#')
        .next()
        .unwrap_or(href)
        .split('?')
        .next()
        .unwrap_or(href)
        .trim();
    if path_no_frag.to_ascii_lowercase().ends_with(".svg") {
        return ("image/svg+xml".to_string(), 0, 0);
    }

    let prefix_len = bytes.len().min(512);
    let head = match std::str::from_utf8(&bytes[..prefix_len]) {
        Ok(s) => s,
        Err(e) => std::str::from_utf8(&bytes[..e.valid_up_to()]).unwrap_or(""),
    };
    let trimmed = head.trim_start_matches('\u{feff}').trim_start();
    let lower = trimmed.to_ascii_lowercase();
    if lower.starts_with("<svg") || (lower.starts_with("<?xml") && lower.contains("<svg")) {
        return ("image/svg+xml".to_string(), 0, 0);
    }

    if bytes.len() >= 3 && bytes[..3] == [0xFF, 0xD8, 0xFF] {
        return ("image/jpeg".to_string(), 0, 0);
    }
    if bytes.len() >= 12 && &bytes[..4] == b"RIFF" && &bytes[8..12] == b"WEBP" {
        return ("image/webp".to_string(), 0, 0);
    }
    if bytes.len() >= 6 && (&bytes[..6] == b"GIF87a" || &bytes[..6] == b"GIF89a") {
        return ("image/gif".to_string(), 0, 0);
    }

    ("application/octet-stream".to_string(), 0, 0)
}

#[no_mangle]
pub extern "system" fn Java_com_linleon_reader_feature_reader_ir_RustRenderBridge_nativeGetPagePlainText<
    'local,
>(
    env: JNIEnv<'local>,
    _class: JClass<'local>,
    layout_handle: jlong,
    page_index: jint,
) -> JString<'local> {
    if page_index < 0 {
        set_last_error("Negative page index for Rust page plain text");
        return env.new_string("").unwrap_or_default();
    }
    let layout = match get_layout(layout_handle) {
        Ok(l) => l,
        Err(e) => {
            set_last_error(e);
            return env.new_string("").unwrap_or_default();
        }
    };
    let text = layout.page_plain_text(page_index as usize);
    env.new_string(text).unwrap_or_default()
}

#[no_mangle]
pub extern "system" fn Java_com_linleon_reader_feature_reader_ir_RustRenderBridge_nativeGetSelectionHandleRects<
    'local,
>(
    env: JNIEnv<'local>,
    _class: JClass<'local>,
    layout_handle: jlong,
    page_index: jint,
    start_block: jint,
    start_char: jint,
    end_block: jint,
    end_char: jint,
) -> jni::objects::JFloatArray<'local> {
    if page_index < 0 || start_block < 0 || start_char < 0 || end_block < 0 || end_char < 0 {
        return jni::objects::JFloatArray::default();
    }
    let layout = match get_layout(layout_handle) {
        Ok(l) => l,
        Err(e) => {
            set_last_error(e);
            return jni::objects::JFloatArray::default();
        }
    };
    let Some((start_rect, end_rect)) = layout.selection_handle_rects(
        page_index as usize,
        start_block,
        start_char,
        end_block,
        end_char,
    ) else {
        return jni::objects::JFloatArray::default();
    };
    let vals = [
        json_f32(start_rect[0]),
        json_f32(start_rect[1]),
        json_f32(start_rect[2]),
        json_f32(start_rect[3]),
        json_f32(end_rect[0]),
        json_f32(end_rect[1]),
        json_f32(end_rect[2]),
        json_f32(end_rect[3]),
    ];
    let arr = match env.new_float_array(8) {
        Ok(a) => a,
        Err(e) => {
            set_last_error(format!("Failed allocating selection handle array: {e}"));
            return jni::objects::JFloatArray::default();
        }
    };
    if let Err(e) = env.set_float_array_region(&arr, 0, &vals) {
        set_last_error(format!("Failed writing selection handle array: {e}"));
        return jni::objects::JFloatArray::default();
    }
    arr
}

#[allow(clippy::too_many_arguments)]
#[no_mangle]
pub extern "system" fn Java_com_linleon_reader_feature_reader_ir_RustRenderBridge_nativeRenderPageRgbaWithBookImages<
    'local,
>(
    env: JNIEnv<'local>,
    _class: JClass<'local>,
    book_handle: jlong,
    layout_handle: jlong,
    page_index: jint,
    overlay_block_indices: JIntArray<'local>,
    overlay_start_chars: JIntArray<'local>,
    overlay_end_chars: JIntArray<'local>,
    overlay_colors: JIntArray<'local>,
    overlay_kinds: JByteArray<'local>,
) -> JByteArray<'local> {
    if page_index < 0 {
        set_last_error("Negative page index for Rust render with images");
        return JByteArray::default();
    }
    let layout = match get_layout(layout_handle) {
        Ok(l) => l,
        Err(e) => {
            set_last_error(e);
            return JByteArray::default();
        }
    };
    let overlays = match decode_overlay_spans(
        &env,
        &overlay_block_indices,
        &overlay_start_chars,
        &overlay_end_chars,
        &overlay_colors,
        &overlay_kinds,
    ) {
        Ok(list) => list,
        Err(e) => {
            set_last_error(e);
            return JByteArray::default();
        }
    };

    let page_idx = page_index as usize;
    let hrefs = layout.page_image_hrefs(page_idx);
    let mut images: HashMap<String, reader_ir_core::render::page_engine::PageImageBlob> =
        HashMap::new();
    if !hrefs.is_empty() && book_handle > 0 {
        if let Ok(book_arc) = get_book(book_handle) {
            if let Ok(mut entry) = book_arc.lock() {
                for href in hrefs {
                    if href.is_empty() || images.contains_key(&href) {
                        continue;
                    }
                    if let Ok(bytes) = entry.book.load_resource(&href) {
                        if bytes.is_empty() {
                            continue;
                        }
                        let (mime, width_px, height_px) =
                            detect_image_mime_and_dims(&href, &bytes);
                        images.insert(
                            href,
                            reader_ir_core::render::page_engine::PageImageBlob {
                                width_px,
                                height_px,
                                png_or_jpeg_bytes: bytes,
                                mime,
                            },
                        );
                    }
                }
            }
        }
    }

    let rendered = if images.is_empty() {
        layout.render_page_rgba(page_idx, &overlays)
    } else {
        layout.render_page_rgba_with_images(page_idx, &overlays, &images)
    };
    match rendered {
        Some(bytes) => env.byte_array_from_slice(&bytes).unwrap_or_default(),
        None => {
            set_last_error(format!("Page index {page_index} out of bounds"));
            JByteArray::default()
        }
    }
}

// ---------------------------------------------------------------------------
// Vertical-RL Native Page Engine Bridge (com.linleon.reader.feature.reader.ir.RustRenderBridge)
// ---------------------------------------------------------------------------

static NEXT_VERTICAL_LAYOUT_HANDLE: AtomicI64 = AtomicI64::new(1);
static VERTICAL_LAYOUTS: OnceLock<
    Mutex<HashMap<i64, Arc<reader_ir_core::render::vertical_layout::VerticalChapterLayout>>>,
> = OnceLock::new();

fn vertical_layouts_map() -> &'static Mutex<
    HashMap<i64, Arc<reader_ir_core::render::vertical_layout::VerticalChapterLayout>>,
> {
    VERTICAL_LAYOUTS.get_or_init(|| Mutex::new(HashMap::new()))
}

fn get_vertical_layout(
    handle: i64,
) -> Result<Arc<reader_ir_core::render::vertical_layout::VerticalChapterLayout>, String> {
    let map = vertical_layouts_map()
        .lock()
        .map_err(|_| "Vertical layout handle registry lock poisoned".to_string())?;
    map.get(&handle)
        .cloned()
        .ok_or_else(|| format!("Unknown vertical layout handle {handle}"))
}

#[allow(clippy::too_many_arguments)]
#[no_mangle]
pub extern "system" fn Java_com_linleon_reader_feature_reader_ir_RustRenderBridge_nativeLayoutVerticalChapter(
    _env: JNIEnv,
    _class: JClass,
    book_handle: jlong,
    chapter_index: jint,
    width_px: jint,
    height_px: jint,
    pad_left_px: jfloat,
    pad_top_px: jfloat,
    pad_right_px: jfloat,
    pad_bottom_px: jfloat,
    font_size_px: jfloat,
    line_height_mult: jfloat,
    paragraph_gap_px: jfloat,
    heading_scale: jfloat,
    bg_argb: jint,
    ink_argb: jint,
    accent_argb: jint,
    first_line_indent_cjk: jboolean,
    chapter_page_break: jboolean,
    is_dark: jboolean,
) -> jlong {
    if chapter_index < 0 {
        set_last_error("Negative chapter index for Rust vertical layout");
        return 0;
    }
    if width_px <= 0 || height_px <= 0 {
        set_last_error(format!(
            "Invalid viewport dimensions for Rust vertical layout: {width_px}x{height_px}"
        ));
        return 0;
    }
    let book_arc = match get_book(book_handle) {
        Ok(b) => b,
        Err(e) => {
            set_last_error(e);
            return 0;
        }
    };
    let chapter = match book_arc.lock() {
        Ok(mut entry) => match entry.book.load_chapter(chapter_index as u32) {
            Ok(mut ch) => {
                for block in &mut ch.blocks {
                    if let reader_ir_core::Block::Image {
                        resource_path,
                        width_px,
                        height_px,
                        ..
                    } = block
                    {
                        if (*width_px == 0 || *height_px == 0) && !resource_path.is_empty() {
                            if let Ok(bytes) = entry.book.load_resource(resource_path) {
                                if let Some((w, h)) =
                                    reader_ir_core::render::media_embed::probe_image_dimensions(
                                        &bytes,
                                    )
                                {
                                    *width_px = w;
                                    *height_px = h;
                                }
                            }
                        }
                    }
                }
                ch
            }
            Err(e) => {
                set_last_error(e);
                return 0;
            }
        },
        Err(_) => {
            set_last_error("Book lock poisoned");
            return 0;
        }
    };

    let config = PageViewportConfig {
        width_px: width_px as u32,
        height_px: height_px as u32,
        pad_left_px: sanitize_f32(pad_left_px, 0.0, 0.0),
        pad_top_px: sanitize_f32(pad_top_px, 0.0, 0.0),
        pad_right_px: sanitize_f32(pad_right_px, 0.0, 0.0),
        pad_bottom_px: sanitize_f32(pad_bottom_px, 0.0, 0.0),
        font_size_px: sanitize_f32(font_size_px, 1.0, 32.0),
        line_height_mult: sanitize_f32(line_height_mult, 0.5, 1.5),
        paragraph_gap_px: sanitize_f32(paragraph_gap_px, 0.0, 12.0),
        heading_scale: sanitize_f32(heading_scale, 0.5, 1.25),
        bg_argb: bg_argb as u32,
        ink_argb: ink_argb as u32,
        accent_argb: accent_argb as u32,
        first_line_indent_cjk: first_line_indent_cjk == JNI_TRUE,
        chapter_page_break: chapter_page_break == JNI_TRUE,
        is_dark: is_dark == JNI_TRUE,
    };

    let layout = reader_ir_core::render::vertical_layout::layout_vertical_chapter(&chapter, config);
    let handle = NEXT_VERTICAL_LAYOUT_HANDLE.fetch_add(1, Ordering::Relaxed);
    match vertical_layouts_map().lock() {
        Ok(mut map) => {
            map.insert(handle, Arc::new(layout));
            handle
        }
        Err(_) => {
            set_last_error("Vertical layout handle registry lock poisoned");
            0
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_com_linleon_reader_feature_reader_ir_RustRenderBridge_nativeGetVerticalPageCount(
    _env: JNIEnv,
    _class: JClass,
    layout_handle: jlong,
) -> jint {
    let layout = match get_vertical_layout(layout_handle) {
        Ok(l) => l,
        Err(e) => {
            set_last_error(e);
            return 0;
        }
    };
    layout.page_count().min(i32::MAX as usize) as jint
}

#[allow(clippy::too_many_arguments)]
#[no_mangle]
pub extern "system" fn Java_com_linleon_reader_feature_reader_ir_RustRenderBridge_nativeRenderVerticalPageRgba<
    'local,
>(
    env: JNIEnv<'local>,
    _class: JClass<'local>,
    layout_handle: jlong,
    page_index: jint,
    overlay_block_indices: JIntArray<'local>,
    overlay_start_chars: JIntArray<'local>,
    overlay_end_chars: JIntArray<'local>,
    overlay_colors: JIntArray<'local>,
    overlay_kinds: JByteArray<'local>,
) -> JByteArray<'local> {
    if page_index < 0 {
        set_last_error("Negative page index for Rust vertical render");
        return JByteArray::default();
    }
    let layout = match get_vertical_layout(layout_handle) {
        Ok(l) => l,
        Err(e) => {
            set_last_error(e);
            return JByteArray::default();
        }
    };
    let overlays = match decode_overlay_spans(
        &env,
        &overlay_block_indices,
        &overlay_start_chars,
        &overlay_end_chars,
        &overlay_colors,
        &overlay_kinds,
    ) {
        Ok(list) => list,
        Err(e) => {
            set_last_error(e);
            return JByteArray::default();
        }
    };
    match layout.render_page_rgba(page_index as usize, &overlays) {
        Some(bytes) => env.byte_array_from_slice(&bytes).unwrap_or_default(),
        None => {
            set_last_error(format!("Vertical page index {page_index} out of bounds"));
            JByteArray::default()
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_com_linleon_reader_feature_reader_ir_RustRenderBridge_nativeVerticalHitTest<
    'local,
>(
    env: JNIEnv<'local>,
    _class: JClass<'local>,
    layout_handle: jlong,
    page_index: jint,
    x: jfloat,
    y: jfloat,
) -> JString<'local> {
    if page_index < 0 {
        set_last_error("Negative page index for Rust vertical hit test");
        return env.new_string(empty_hit_test_json()).unwrap_or_default();
    }
    let layout = match get_vertical_layout(layout_handle) {
        Ok(l) => l,
        Err(e) => {
            set_last_error(e);
            return env.new_string(empty_hit_test_json()).unwrap_or_default();
        }
    };
    let hit = layout.hit_test(page_index as usize, json_f32(x), json_f32(y));
    use std::fmt::Write;
    let mut json = String::with_capacity(hit.text.len() + hit.link_href.len() + 144);
    let _ = write!(
        json,
        "{{\"found\":{},\"blockIndex\":{},\"charOffset\":{},\"text\":\"",
        hit.found, hit.block_index, hit.char_offset
    );
    push_json_escaped(&mut json, &hit.text);
    json.push_str("\",\"linkHref\":\"");
    push_json_escaped(&mut json, &hit.link_href);
    let _ = write!(
        json,
        concat!(
            "\",\"isFootnote\":{},\"rectLeft\":{},\"rectTop\":{},",
            "\"rectRight\":{},\"rectBottom\":{}}}"
        ),
        hit.is_footnote,
        json_f32(hit.rect_left),
        json_f32(hit.rect_top),
        json_f32(hit.rect_right),
        json_f32(hit.rect_bottom)
    );
    env.new_string(json).unwrap_or_default()
}

#[no_mangle]
pub extern "system" fn Java_com_linleon_reader_feature_reader_ir_RustRenderBridge_nativeVerticalSelectRange<
    'local,
>(
    env: JNIEnv<'local>,
    _class: JClass<'local>,
    layout_handle: jlong,
    page_index: jint,
    x1: jfloat,
    y1: jfloat,
    x2: jfloat,
    y2: jfloat,
) -> JString<'local> {
    if page_index < 0 {
        set_last_error("Negative page index for Rust vertical select range");
        return env.new_string(empty_selection_json()).unwrap_or_default();
    }
    let layout = match get_vertical_layout(layout_handle) {
        Ok(l) => l,
        Err(e) => {
            set_last_error(e);
            return env.new_string(empty_selection_json()).unwrap_or_default();
        }
    };
    let sel = layout.select_range(
        page_index as usize,
        json_f32(x1),
        json_f32(y1),
        json_f32(x2),
        json_f32(y2),
    );
    use std::fmt::Write;
    let mut json = String::with_capacity(sel.text.len() + sel.rects.len() * 32 + 96);
    json.push_str("{\"text\":\"");
    push_json_escaped(&mut json, &sel.text);
    json.push_str("\",\"rects\":[");
    for (idx, rect) in sel.rects.iter().enumerate() {
        if idx > 0 {
            json.push(',');
        }
        let _ = write!(
            json,
            "[{},{},{},{}]",
            json_f32(rect[0]),
            json_f32(rect[1]),
            json_f32(rect[2]),
            json_f32(rect[3])
        );
    }
    let _ = write!(
        json,
        "],\"startBlock\":{},\"startChar\":{},\"endBlock\":{},\"endChar\":{}}}",
        sel.start_block, sel.start_char, sel.end_block, sel.end_char
    );
    env.new_string(json).unwrap_or_default()
}

#[no_mangle]
pub extern "system" fn Java_com_linleon_reader_feature_reader_ir_RustRenderBridge_nativeGetVerticalPagePlainText<
    'local,
>(
    env: JNIEnv<'local>,
    _class: JClass<'local>,
    layout_handle: jlong,
    page_index: jint,
) -> JString<'local> {
    if page_index < 0 {
        set_last_error("Negative page index for Rust vertical page plain text");
        return env.new_string("").unwrap_or_default();
    }
    let layout = match get_vertical_layout(layout_handle) {
        Ok(l) => l,
        Err(e) => {
            set_last_error(e);
            return env.new_string("").unwrap_or_default();
        }
    };
    let text = layout.page_plain_text(page_index as usize);
    env.new_string(text).unwrap_or_default()
}

#[no_mangle]
pub extern "system" fn Java_com_linleon_reader_feature_reader_ir_RustRenderBridge_nativeDisposeVerticalLayout(
    _env: JNIEnv,
    _class: JClass,
    layout_handle: jlong,
) {
    if let Ok(mut map) = vertical_layouts_map().lock() {
        map.remove(&layout_handle);
    }
}

#[allow(clippy::too_many_arguments)]
#[no_mangle]
pub extern "system" fn Java_com_linleon_reader_feature_reader_ir_RustRenderBridge_nativeCountVerticalBookPages<
    'local,
>(
    env: JNIEnv<'local>,
    _class: JClass<'local>,
    book_handle: jlong,
    width_px: jint,
    height_px: jint,
    pad_left_px: jfloat,
    pad_top_px: jfloat,
    pad_right_px: jfloat,
    pad_bottom_px: jfloat,
    font_size_px: jfloat,
    line_height_mult: jfloat,
    paragraph_gap_px: jfloat,
    heading_scale: jfloat,
    first_line_indent_cjk: jboolean,
    chapter_page_break: jboolean,
) -> JIntArray<'local> {
    if width_px <= 0 || height_px <= 0 {
        set_last_error(format!(
            "Invalid viewport dimensions for Rust vertical page count: {width_px}x{height_px}"
        ));
        return JIntArray::default();
    }
    let book_arc = match get_book(book_handle) {
        Ok(b) => b,
        Err(e) => {
            set_last_error(e);
            return JIntArray::default();
        }
    };
    let chapter_count = match book_arc.lock() {
        Ok(entry) => entry.book.manifest().chapters.len(),
        Err(_) => {
            set_last_error("Book lock poisoned");
            return JIntArray::default();
        }
    };
    if chapter_count == 0 {
        return env.new_int_array(0).unwrap_or_default();
    }

    let config = PageViewportConfig {
        width_px: width_px as u32,
        height_px: height_px as u32,
        pad_left_px: sanitize_f32(pad_left_px, 0.0, 0.0),
        pad_top_px: sanitize_f32(pad_top_px, 0.0, 0.0),
        pad_right_px: sanitize_f32(pad_right_px, 0.0, 0.0),
        pad_bottom_px: sanitize_f32(pad_bottom_px, 0.0, 0.0),
        font_size_px: sanitize_f32(font_size_px, 1.0, 32.0),
        line_height_mult: sanitize_f32(line_height_mult, 0.5, 1.5),
        paragraph_gap_px: sanitize_f32(paragraph_gap_px, 0.0, 12.0),
        heading_scale: sanitize_f32(heading_scale, 0.5, 1.25),
        bg_argb: 0xFFFFFFFF,
        ink_argb: 0xFF000000,
        accent_argb: 0xFF000000,
        first_line_indent_cjk: first_line_indent_cjk == JNI_TRUE,
        chapter_page_break: chapter_page_break == JNI_TRUE,
        is_dark: false,
    };

    let mut counts = Vec::with_capacity(chapter_count);
    for idx in 0..chapter_count {
        let chapter = match book_arc.lock() {
            Ok(mut entry) => entry.book.load_chapter(idx as u32),
            Err(_) => {
                set_last_error("Book lock poisoned");
                return JIntArray::default();
            }
        };
        let pages = match chapter {
            Ok(ch) => reader_ir_core::render::vertical_layout::count_vertical_chapter_pages(
                &ch, config,
            )
            .min(i32::MAX as usize) as jint,
            Err(_) => 0,
        };
        counts.push(pages);
    }

    let arr = match env.new_int_array(counts.len() as jint) {
        Ok(a) => a,
        Err(e) => {
            set_last_error(format!("Failed allocating vertical page counts array: {e}"));
            return JIntArray::default();
        }
    };
    if let Err(e) = env.set_int_array_region(&arr, 0, &counts) {
        set_last_error(format!("Failed writing vertical page counts array: {e}"));
        return JIntArray::default();
    }
    arr
}
