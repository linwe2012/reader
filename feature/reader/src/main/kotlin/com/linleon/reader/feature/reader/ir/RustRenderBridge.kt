package com.linleon.reader.feature.reader.ir

import org.json.JSONObject

/**
 * Decoded hit-test result returned by [RustRenderBridge.hitTest].
 */
data class RustHitTestResult(
    val found: Boolean = false,
    val blockIndex: Int = -1,
    val charOffset: Int = -1,
    val text: String = "",
    val linkHref: String = "",
    val isFootnote: Boolean = false,
    val rectLeft: Float = 0f,
    val rectTop: Float = 0f,
    val rectRight: Float = 0f,
    val rectBottom: Float = 0f,
) {
    val isInteractive: Boolean
        get() = found && (linkHref.isNotEmpty() || isFootnote)

    companion object {
        val EMPTY = RustHitTestResult()
    }
}

/**
 * Screen-space selection rect in page-local pixel coordinates.
 */
data class RustSelectionRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
)

/**
 * Decoded drag-selection result returned by [RustRenderBridge.selectRange].
 */
data class RustSelectionResult(
    val text: String = "",
    val rects: List<RustSelectionRect> = emptyList(),
    val startBlock: Int = -1,
    val startChar: Int = -1,
    val endBlock: Int = -1,
    val endChar: Int = -1,
) {
    val isEmpty: Boolean
        get() = text.isBlank() || rects.isEmpty()

    companion object {
        val EMPTY = RustSelectionResult()
    }
}

/**
 * Thin JNI bridge to the Rust `reader_ir` native page layout & RGBA8888 renderer.
 */
object RustRenderBridge {
    private val libraryLoaded: Boolean =
        runCatching {
            System.loadLibrary("reader_ir")
            true
        }.getOrDefault(false)

    val isAvailable: Boolean =
        libraryLoaded &&
            runCatching {
                nativeIsAvailable()
            }.getOrDefault(false)

    @JvmStatic
    external fun nativeIsAvailable(): Boolean

    @JvmStatic
    external fun nativeLayoutChapter(
        bookHandle: Long,
        chapterIndex: Int,
        widthPx: Int,
        heightPx: Int,
        padLeftPx: Float,
        padTopPx: Float,
        padRightPx: Float,
        padBottomPx: Float,
        fontSizePx: Float,
        lineHeightMult: Float,
        paragraphGapPx: Float,
        headingScale: Float,
        bgArgb: Int,
        inkArgb: Int,
        accentArgb: Int,
        firstLineIndentCjk: Boolean,
        chapterPageBreak: Boolean,
        isDark: Boolean,
    ): Long

    @JvmStatic
    external fun nativeGetPageCount(layoutHandle: Long): Int

    @JvmStatic
    external fun nativeRenderPageRgba(
        layoutHandle: Long,
        pageIndex: Int,
        overlayBlockIndices: IntArray?,
        overlayStartChars: IntArray?,
        overlayEndChars: IntArray?,
        overlayColors: IntArray?,
        overlayKinds: ByteArray?,
    ): ByteArray?

    @JvmStatic
    external fun nativeHitTest(
        layoutHandle: Long,
        pageIndex: Int,
        x: Float,
        y: Float,
    ): String

    @JvmStatic
    external fun nativeSelectRange(
        layoutHandle: Long,
        pageIndex: Int,
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
    ): String

    @JvmStatic
    external fun nativeDisposeLayout(layoutHandle: Long)

    @JvmStatic
    external fun nativeCountBookPages(
        bookHandle: Long,
        widthPx: Int,
        heightPx: Int,
        padLeftPx: Float,
        padTopPx: Float,
        padRightPx: Float,
        padBottomPx: Float,
        fontSizePx: Float,
        lineHeightMult: Float,
        paragraphGapPx: Float,
        headingScale: Float,
        firstLineIndentCjk: Boolean,
        chapterPageBreak: Boolean,
    ): IntArray?

    fun layoutChapter(
        bookHandle: Long,
        chapterIndex: Int,
        widthPx: Int,
        heightPx: Int,
        padLeftPx: Float,
        padTopPx: Float,
        padRightPx: Float,
        padBottomPx: Float,
        fontSizePx: Float,
        lineHeightMult: Float,
        paragraphGapPx: Float,
        headingScale: Float,
        bgArgb: Int,
        inkArgb: Int,
        accentArgb: Int,
        firstLineIndentCjk: Boolean,
        chapterPageBreak: Boolean,
        isDark: Boolean,
    ): Long {
        if (!isAvailable || bookHandle <= 0L || chapterIndex < 0 || widthPx <= 0 || heightPx <= 0) {
            return 0L
        }
        return runCatching {
            nativeLayoutChapter(
                bookHandle = bookHandle,
                chapterIndex = chapterIndex,
                widthPx = widthPx,
                heightPx = heightPx,
                padLeftPx = padLeftPx,
                padTopPx = padTopPx,
                padRightPx = padRightPx,
                padBottomPx = padBottomPx,
                fontSizePx = fontSizePx,
                lineHeightMult = lineHeightMult,
                paragraphGapPx = paragraphGapPx,
                headingScale = headingScale,
                bgArgb = bgArgb,
                inkArgb = inkArgb,
                accentArgb = accentArgb,
                firstLineIndentCjk = firstLineIndentCjk,
                chapterPageBreak = chapterPageBreak,
                isDark = isDark,
            )
        }.getOrDefault(0L)
    }

    fun getPageCount(layoutHandle: Long): Int {
        if (!isAvailable || layoutHandle <= 0L) return 0
        return runCatching {
            nativeGetPageCount(layoutHandle).coerceAtLeast(0)
        }.getOrDefault(0)
    }

    fun renderPageRgba(
        layoutHandle: Long,
        pageIndex: Int,
        overlays: List<RustOverlaySpan> = emptyList(),
    ): ByteArray? {
        if (!isAvailable || layoutHandle <= 0L || pageIndex < 0) return null
        val count = overlays.size
        val blockIndices: IntArray?
        val startChars: IntArray?
        val endChars: IntArray?
        val colors: IntArray?
        val kinds: ByteArray?
        if (count == 0) {
            blockIndices = null
            startChars = null
            endChars = null
            colors = null
            kinds = null
        } else {
            blockIndices = IntArray(count)
            startChars = IntArray(count)
            endChars = IntArray(count)
            colors = IntArray(count)
            kinds = ByteArray(count)
            for (i in 0 until count) {
                val span = overlays[i]
                blockIndices[i] = span.blockIndex
                startChars[i] = span.startChar
                endChars[i] = span.endChar
                colors[i] = span.argb
                kinds[i] = span.kind
            }
        }
        return runCatching {
            nativeRenderPageRgba(
                layoutHandle = layoutHandle,
                pageIndex = pageIndex,
                overlayBlockIndices = blockIndices,
                overlayStartChars = startChars,
                overlayEndChars = endChars,
                overlayColors = colors,
                overlayKinds = kinds,
            )
        }.getOrNull()
    }

    fun hitTest(
        layoutHandle: Long,
        pageIndex: Int,
        x: Float,
        y: Float,
    ): RustHitTestResult {
        if (!isAvailable || layoutHandle <= 0L || pageIndex < 0) return RustHitTestResult.EMPTY
        val raw =
            runCatching {
                nativeHitTest(layoutHandle, pageIndex, x, y)
            }.getOrNull().orEmpty()
        if (raw.isEmpty()) return RustHitTestResult.EMPTY
        return runCatching {
            val json = JSONObject(raw)
            RustHitTestResult(
                found = json.optBoolean("found", false),
                blockIndex = json.optInt("blockIndex", -1),
                charOffset = json.optInt("charOffset", -1),
                text = json.optString("text", ""),
                linkHref = json.optString("linkHref", ""),
                isFootnote = json.optBoolean("isFootnote", false),
                rectLeft = json.optDouble("rectLeft", 0.0).toFloat(),
                rectTop = json.optDouble("rectTop", 0.0).toFloat(),
                rectRight = json.optDouble("rectRight", 0.0).toFloat(),
                rectBottom = json.optDouble("rectBottom", 0.0).toFloat(),
            )
        }.getOrDefault(RustHitTestResult.EMPTY)
    }

    fun selectRange(
        layoutHandle: Long,
        pageIndex: Int,
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
    ): RustSelectionResult {
        if (!isAvailable || layoutHandle <= 0L || pageIndex < 0) return RustSelectionResult.EMPTY
        val raw =
            runCatching {
                nativeSelectRange(layoutHandle, pageIndex, x1, y1, x2, y2)
            }.getOrNull().orEmpty()
        if (raw.isEmpty()) return RustSelectionResult.EMPTY
        return runCatching {
            val json = JSONObject(raw)
            val rectsJson = json.optJSONArray("rects")
            val rects =
                if (rectsJson != null && rectsJson.length() > 0) {
                    ArrayList<RustSelectionRect>(rectsJson.length()).apply {
                        for (i in 0 until rectsJson.length()) {
                            val item = rectsJson.optJSONArray(i) ?: continue
                            if (item.length() < 4) continue
                            add(
                                RustSelectionRect(
                                    left = item.optDouble(0, 0.0).toFloat(),
                                    top = item.optDouble(1, 0.0).toFloat(),
                                    right = item.optDouble(2, 0.0).toFloat(),
                                    bottom = item.optDouble(3, 0.0).toFloat(),
                                ),
                            )
                        }
                    }
                } else {
                    emptyList()
                }
            RustSelectionResult(
                text = json.optString("text", ""),
                rects = rects,
                startBlock = json.optInt("startBlock", -1),
                startChar = json.optInt("startChar", -1),
                endBlock = json.optInt("endBlock", -1),
                endChar = json.optInt("endChar", -1),
            )
        }.getOrDefault(RustSelectionResult.EMPTY)
    }

    fun disposeLayout(layoutHandle: Long) {
        if (!isAvailable || layoutHandle <= 0L) return
        runCatching {
            nativeDisposeLayout(layoutHandle)
        }
    }

    fun countBookPages(
        bookHandle: Long,
        widthPx: Int,
        heightPx: Int,
        padLeftPx: Float,
        padTopPx: Float,
        padRightPx: Float,
        padBottomPx: Float,
        fontSizePx: Float,
        lineHeightMult: Float,
        paragraphGapPx: Float,
        headingScale: Float,
        firstLineIndentCjk: Boolean,
        chapterPageBreak: Boolean,
    ): IntArray {
        if (!isAvailable || bookHandle <= 0L || widthPx <= 0 || heightPx <= 0) {
            return IntArray(0)
        }
        return runCatching {
            nativeCountBookPages(
                bookHandle = bookHandle,
                widthPx = widthPx,
                heightPx = heightPx,
                padLeftPx = padLeftPx,
                padTopPx = padTopPx,
                padRightPx = padRightPx,
                padBottomPx = padBottomPx,
                fontSizePx = fontSizePx,
                lineHeightMult = lineHeightMult,
                paragraphGapPx = paragraphGapPx,
                headingScale = headingScale,
                firstLineIndentCjk = firstLineIndentCjk,
                chapterPageBreak = chapterPageBreak,
            )
        }.getOrNull() ?: IntArray(0)
    }
}
