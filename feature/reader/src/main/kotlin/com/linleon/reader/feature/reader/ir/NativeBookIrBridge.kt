package com.linleon.reader.feature.reader.ir

/**
 * Thin JNI bridge to the Rust `reader_ir` native library (`libreader_ir.so`).
 * All parsing and SVG/Math vector rasterization (`resvg`) happens in Rust.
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
    external fun nativeOpenBookWithCaps(
        path: String,
        formatHint: String,
        supportsSvg: Boolean,
        supportsMath: Boolean,
        maxTableColumns: Int,
    ): Long

    @JvmStatic
    external fun nativeGetManifest(handle: Long): ByteArray?

    @JvmStatic
    external fun nativeLoadChapter(
        handle: Long,
        chapterIndex: Int,
    ): ByteArray?

    @JvmStatic
    external fun nativeLoadChapterLayout(
        handle: Long,
        chapterIndex: Int,
        featureMask: Int,
    ): ByteArray?

    @Volatile
    private var layoutSymbolMissing: Boolean = false

    /**
     * Safely probes and calls `nativeLoadChapterLayout`, gracefully returning null when running
     * against an older `libreader_ir.so` that does not yet export the optional RBEX symbol.
     */
    fun loadChapterLayoutSafely(
        handle: Long,
        chapterIndex: Int,
        featureMask: Int,
    ): ByteArray? {
        if (!isAvailable || handle == 0L || featureMask <= 0 || layoutSymbolMissing) return null
        return try {
            nativeLoadChapterLayout(handle, chapterIndex, featureMask)
        } catch (_: UnsatisfiedLinkError) {
            layoutSymbolMissing = true
            null
        }
    }

    @JvmStatic
    external fun nativeLoadResource(
        handle: Long,
        resourcePath: String,
    ): ByteArray?

    @JvmStatic
    external fun nativeRenderSvg(
        svgXml: String,
        maxWidthPx: Int,
        inkColorArgb: Int,
    ): ByteArray?

    @JvmStatic
    external fun nativeRenderMath(
        source: String,
        formatCode: Int,
        display: Boolean,
        fontSizePx: Float,
        maxWidthPx: Int,
        inkColorArgb: Int,
    ): ByteArray?

    @JvmStatic
    external fun nativeCloseBook(handle: Long)

    @JvmStatic
    external fun nativeLastError(): String
}
