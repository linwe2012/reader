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
        featureMask: Int,
    ): ByteArray?

    @JvmStatic
    external fun nativeLoadResource(
        handle: Long,
        resourcePath: String,
    ): ByteArray?

    @JvmStatic
    external fun nativeListFontFaces(handle: Long): String?

    @JvmStatic
    external fun nativeListFontFacesBinary(handle: Long): ByteArray?

    @JvmStatic
    external fun nativeLoadMediaOverlaysBinary(handle: Long): ByteArray?

    @JvmStatic
    external fun nativeSearchBook(
        handle: Long,
        query: String,
        mode: Int,
        caseSensitive: Boolean,
        wholeWord: Boolean,
        scopeMask: Int,
        includeFields: Int,
        chapterStart: Int,
        chapterEnd: Int,
        maxResults: Int,
        snippetRadius: Int,
        charsPerPage: Int,
    ): String?

    @JvmStatic
    external fun nativeStartSearch(
        handle: Long,
        query: String,
        mode: Int,
        caseSensitive: Boolean,
        wholeWord: Boolean,
        scopeMask: Int,
        includeFields: Int,
        chapterStart: Int,
        chapterEnd: Int,
        batchSize: Int,
        snippetRadius: Int,
        charsPerPage: Int,
    ): String?

    @JvmStatic
    external fun nativeFetchNextSearchBatch(
        handle: Long,
        searchId: Long,
        batchSize: Int,
    ): String?

    @JvmStatic
    external fun nativeStartSearchBinary(
        handle: Long,
        query: String,
        mode: Int,
        caseSensitive: Boolean,
        wholeWord: Boolean,
        scopeMask: Int,
        includeFields: Int,
        chapterStart: Int,
        chapterEnd: Int,
        batchSize: Int,
        snippetRadius: Int,
        charsPerPage: Int,
    ): ByteArray?

    @JvmStatic
    external fun nativeFetchNextSearchBatchBinary(
        handle: Long,
        searchId: Long,
        batchSize: Int,
    ): ByteArray?

    @JvmStatic
    external fun nativeCountSearchMatches(
        handle: Long,
        query: String,
        mode: Int,
        caseSensitive: Boolean,
        wholeWord: Boolean,
        scopeMask: Int,
        chapterStart: Int,
        chapterEnd: Int,
    ): Int

    @JvmStatic
    external fun nativeClearSearch(handle: Long)

    @JvmStatic
    external fun nativeLoadSearchIndex(
        handle: Long,
        path: String,
    ): Boolean

    @JvmStatic
    external fun nativeSaveSearchIndex(
        handle: Long,
        path: String,
    ): Boolean

    @JvmStatic
    external fun nativeIndexSearchChapter(
        handle: Long,
        chapterIndex: Int,
    ): Boolean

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
