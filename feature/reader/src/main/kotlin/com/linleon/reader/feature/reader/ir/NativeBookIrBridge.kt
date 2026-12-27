package com.linleon.reader.feature.reader.ir

/**
 * Thin JNI bridge to the Rust `reader_ir` native library (`libreader_ir.so`).
 * All parsing happens in Rust and returns compact little-endian RBIR payloads.
 */
object NativeBookIrBridge {
    val isAvailable: Boolean =
        runCatching {
            System.loadLibrary("reader_ir")
            true
        }.getOrDefault(false)

    @JvmStatic
    external fun nativeOpenBook(
        path: String,
        formatHint: String,
    ): Long

    @JvmStatic
    external fun nativeGetManifest(handle: Long): ByteArray?

    @JvmStatic
    external fun nativeLoadChapter(
        handle: Long,
        chapterIndex: Int,
    ): ByteArray?

    @JvmStatic
    external fun nativeLoadResource(
        handle: Long,
        resourcePath: String,
    ): ByteArray?

    @JvmStatic
    external fun nativeCloseBook(handle: Long)

    @JvmStatic
    external fun nativeLastError(): String
}
