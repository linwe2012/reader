use std::collections::HashMap;
use std::path::PathBuf;
use std::sync::atomic::{AtomicI64, Ordering};
use std::sync::{Mutex, OnceLock};

use jni::objects::{JByteArray, JClass, JString};
use jni::sys::{jboolean, jfloat, jint, jlong, JNI_TRUE};
use jni::JNIEnv;
use reader_ir::codec::{encode_chapter, encode_manifest};
use reader_ir::render::{render_math_to_png, render_svg_to_png};
use reader_ir::{BookFormatKind, MathFormat, OpenedBook, RendererCapabilities};

static NEXT_HANDLE: AtomicI64 = AtomicI64::new(1);
static BOOKS: OnceLock<Mutex<HashMap<i64, OpenedBook>>> = OnceLock::new();
static LAST_ERROR: OnceLock<Mutex<String>> = OnceLock::new();

fn books_map() -> &'static Mutex<HashMap<i64, OpenedBook>> {
    BOOKS.get_or_init(|| Mutex::new(HashMap::new()))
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
                map.insert(handle, book);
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
    let bytes = match books_map().lock() {
        Ok(map) => match map.get(&handle) {
            Some(book) => encode_manifest(book.manifest()),
            None => {
                set_last_error(format!("Unknown book handle {handle}"));
                return JByteArray::default();
            }
        },
        Err(_) => {
            set_last_error("Book handle registry lock poisoned");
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
) -> JByteArray<'local> {
    if chapter_index < 0 {
        set_last_error("Negative chapter index");
        return JByteArray::default();
    }
    let bytes = match books_map().lock() {
        Ok(mut map) => match map.get_mut(&handle) {
            Some(book) => match book.load_chapter(chapter_index as u32) {
                Ok(chapter) => encode_chapter(&chapter),
                Err(e) => {
                    set_last_error(e);
                    return JByteArray::default();
                }
            },
            None => {
                set_last_error(format!("Unknown book handle {handle}"));
                return JByteArray::default();
            }
        },
        Err(_) => {
            set_last_error("Book handle registry lock poisoned");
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
    let bytes = match books_map().lock() {
        Ok(mut map) => match map.get_mut(&handle) {
            Some(book) => match book.load_resource(&res_str) {
                Ok(data) => data,
                Err(e) => {
                    set_last_error(e);
                    return JByteArray::default();
                }
            },
            None => {
                set_last_error(format!("Unknown book handle {handle}"));
                return JByteArray::default();
            }
        },
        Err(_) => {
            set_last_error("Book handle registry lock poisoned");
            return JByteArray::default();
        }
    };
    env.byte_array_from_slice(&bytes).unwrap_or_default()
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
    match render_svg_to_png(&svg_str, max_width_px.max(32) as u32, ink_color_argb as u32) {
        Ok(png) => env.byte_array_from_slice(&png).unwrap_or_default(),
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
    match render_math_to_png(
        &src_str,
        format,
        display == JNI_TRUE,
        font_size_px,
        max_width_px.max(32) as u32,
        ink_color_argb as u32,
    ) {
        Ok(png) => env.byte_array_from_slice(&png).unwrap_or_default(),
        Err(e) => {
            set_last_error(e);
            JByteArray::default()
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
