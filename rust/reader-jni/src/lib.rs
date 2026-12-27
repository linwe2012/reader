use std::collections::HashMap;
use std::path::PathBuf;
use std::sync::atomic::{AtomicI64, Ordering};
use std::sync::{Mutex, OnceLock};

use jni::objects::{JByteArray, JClass, JString};
use jni::sys::{jint, jlong};
use jni::JNIEnv;
use reader_ir::codec::{encode_chapter, encode_manifest};
use reader_ir::BookFormatKind;
use reader_parser::OpenedBook;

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

#[no_mangle]
pub extern "system" fn Java_com_linleon_reader_feature_reader_ir_NativeBookIrBridge_nativeOpenBook(
    mut env: JNIEnv,
    _class: JClass,
    path: JString,
    format_hint: JString,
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
    match OpenedBook::open(&PathBuf::from(&path_str), hint) {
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
