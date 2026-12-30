package com.linleon.reader.model

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

/** Rendering engine mode for reflowable e-books (EPUB, AZW3, MOBI). */
enum class BookRenderEngineMode {
    /** Uses the fast Rust IR + native Compose/Canvas engine, auto-falling back to WebView if complex. */
    AUTO,

    /** Forces the fast Rust IR + native Compose/Canvas engine. */
    FAST_IR,

    /** Forces the Readium WebView compatibility engine. */
    COMPATIBILITY_WEBVIEW,
}

/** Codec for persisting per-book render engine overrides in DataStore and JSON backups. */
object BookRenderEngineModeCodec {
    private const val RECORD_SEP = "\n"
    private const val FIELD_SEP = "\t"

    fun encodeMap(map: Map<String, BookRenderEngineMode>): String =
        map.entries
            .filter { (k, _) -> k.isNotBlank() }
            .joinToString(RECORD_SEP) { (bookId, mode) ->
                "${bookId.replace(FIELD_SEP, "").replace(RECORD_SEP, "")}$FIELD_SEP${mode.name}"
            }

    fun decodeMap(raw: String?): Map<String, BookRenderEngineMode> {
        if (raw.isNullOrBlank()) return emptyMap()
        val out = LinkedHashMap<String, BookRenderEngineMode>()
        for (line in raw.split(RECORD_SEP)) {
            val parts = line.split(FIELD_SEP)
            if (parts.size < 2) continue
            val bookId = parts[0].trim()
            if (bookId.isEmpty()) continue
            val mode = runCatching { BookRenderEngineMode.valueOf(parts[1].trim()) }.getOrNull() ?: continue
            out[bookId] = mode
        }
        return out
    }
}

/** Format tag decoded from the Rust RBIR header. */
enum class IrBookFormatKind(
    val code: Int,
) {
    UNKNOWN(0),
    EPUB(1),
    AZW3(2),
    MOBI(3),
    MARKDOWN(4),
    TXT(5),
    ;

    companion object {
        fun fromCode(code: Int): IrBookFormatKind = entries.firstOrNull { it.code == code } ?: UNKNOWN
    }
}

/** Reason why a book or chapter should automatically fall back to Compatibility (WebView) mode. */
enum class IrFallbackReason(
    val code: Int,
) {
    NONE(0),
    FIXED_LAYOUT(1),
    MATH_ML(2),
    COMPLEX_SVG(3),
    COMPLEX_TABLE(4),
    SCRIPT_REQUIRED(5),
    DRM_ENCRYPTED(6),
    UNSUPPORTED_LAYOUT(7),
    PARSE_ERROR(8),
    ;

    val requiresFallback: Boolean
        get() = this != NONE

    companion object {
        fun fromCode(code: Int): IrFallbackReason = entries.firstOrNull { it.code == code } ?: NONE
    }
}

enum class IrTextAlign(
    val code: Int,
) {
    INHERIT(0),
    START(1),
    CENTER(2),
    END(3),
    JUSTIFY(4),
    ;

    companion object {
        fun fromCode(code: Int): IrTextAlign = entries.firstOrNull { it.code == code } ?: INHERIT
    }
}

/** Writing direction / text progression mode (RBIR v3+). */
enum class IrWritingDirection(
    val code: Int,
) {
    INHERIT(0),
    LTR(1),
    RTL(2),
    VERTICAL_RL(3),
    VERTICAL_LR(4),
    ;

    companion object {
        fun fromCode(code: Int): IrWritingDirection = entries.firstOrNull { it.code == code } ?: INHERIT
    }
}

data class IrInlineStyle(
    val flags: Int = 0,
    val colorArgb: Int = 0,
    val scaleX100: Int = 0,
) {
    val isBold: Boolean get() = (flags and FLAG_BOLD) != 0
    val isItalic: Boolean get() = (flags and FLAG_ITALIC) != 0
    val isUnderline: Boolean get() = (flags and FLAG_UNDERLINE) != 0
    val isStrike: Boolean get() = (flags and FLAG_STRIKE) != 0
    val isCode: Boolean get() = (flags and FLAG_CODE) != 0
    val isSup: Boolean get() = (flags and FLAG_SUP) != 0
    val isSub: Boolean get() = (flags and FLAG_SUB) != 0
    val isSmallCaps: Boolean get() = (flags and FLAG_SMALL_CAPS) != 0
    val isPlain: Boolean get() = flags == 0 && colorArgb == 0 && (scaleX100 == 0 || scaleX100 == 100)

    companion object {
        const val FLAG_BOLD = 1 shl 0
        const val FLAG_ITALIC = 1 shl 1
        const val FLAG_UNDERLINE = 1 shl 2
        const val FLAG_STRIKE = 1 shl 3
        const val FLAG_CODE = 1 shl 4
        const val FLAG_SUP = 1 shl 5
        const val FLAG_SUB = 1 shl 6
        const val FLAG_SMALL_CAPS = 1 shl 7
    }
}

data class IrBlockStyle(
    val align: IrTextAlign = IrTextAlign.INHERIT,
    val indentEmX100: Int = 0,
    val marginTopEmX100: Int = 0,
    val marginBottomEmX100: Int = 0,
    val direction: IrWritingDirection = IrWritingDirection.INHERIT,
)

/** Flattened inline span range on a TextBlock's plain text string. */
data class IrTextSpan(
    val start: Int,
    val end: Int,
    val style: IrInlineStyle,
    val linkHref: String? = null,
    val internalChapterIndex: Int? = null,
    val internalAnchorId: String? = null,
    val isFootnote: Boolean = false,
    val mathSource: String? = null,
    val mathFormat: IrMathFormat? = null,
)

enum class IrMathFormat(
    val code: Int,
) {
    MATH_ML(0),
    LATEX(1),
    ;

    companion object {
        fun fromCode(code: Int): IrMathFormat = entries.firstOrNull { it.code == code } ?: MATH_ML
    }
}

data class IrTableCell(
    val inlines: List<IrInline>,
    val colSpan: Int = 1,
    val rowSpan: Int = 1,
    val align: IrTextAlign = IrTextAlign.INHERIT,
) {
    val plainText: String
        get() = flattenIrInlines(inlines).first

    companion object {
        fun plain(
            text: String,
            align: IrTextAlign = IrTextAlign.INHERIT,
        ): IrTableCell =
            IrTableCell(
                inlines = if (text.isEmpty()) emptyList() else listOf(IrInline.Text(text, IrInlineStyle())),
                align = align,
            )
    }
}

data class IrTableRow(
    val isHeader: Boolean = false,
    val cells: List<IrTableCell>,
)

sealed interface IrInline {
    data class Text(
        val text: String,
        val style: IrInlineStyle,
    ) : IrInline

    data class Link(
        val text: String,
        val href: String,
        val style: IrInlineStyle,
    ) : IrInline

    data class Ruby(
        val base: String,
        val annotation: String,
    ) : IrInline

    data class InlineImage(
        val resourcePath: String,
        val alt: String,
    ) : IrInline

    data object LineBreak : IrInline

    data class Math(
        val format: IrMathFormat,
        val source: String,
    ) : IrInline

    data class InternalLink(
        val text: String,
        val chapterIndex: Int,
        val anchorId: String,
        val isFootnote: Boolean,
        val style: IrInlineStyle,
    ) : IrInline
}

sealed interface IrBlock {
    data class Heading(
        val level: Int,
        val id: String,
        val style: IrBlockStyle,
        val inlines: List<IrInline>,
    ) : IrBlock

    data class Paragraph(
        val id: String,
        val style: IrBlockStyle,
        val inlines: List<IrInline>,
    ) : IrBlock

    data class BlockQuote(
        val id: String,
        val style: IrBlockStyle,
        val inlines: List<IrInline>,
    ) : IrBlock

    data class ListItem(
        val id: String,
        val marker: String,
        val depth: Int,
        val style: IrBlockStyle,
        val inlines: List<IrInline>,
    ) : IrBlock

    data class CodeBlock(
        val id: String,
        val language: String,
        val code: String,
    ) : IrBlock

    data class Image(
        val id: String,
        val resourcePath: String,
        val alt: String,
        val caption: String,
        val widthPx: Int,
        val heightPx: Int,
    ) : IrBlock

    data class Table(
        val id: String,
        val rows: List<IrTableRow>,
    ) : IrBlock {
        val plainRows: List<List<String>>
            get() = rows.map { row -> row.cells.map { it.plainText } }
    }

    data object ThematicBreak : IrBlock

    data object PageBreak : IrBlock

    data class Svg(
        val id: String,
        val svgXml: String,
        val widthPx: Int,
        val heightPx: Int,
        val alt: String,
    ) : IrBlock

    data class Math(
        val id: String,
        val format: IrMathFormat,
        val display: Boolean,
        val source: String,
    ) : IrBlock

    data class Footnote(
        val id: String,
        val label: String,
        val inlines: List<IrInline>,
    ) : IrBlock
}

data class IrChapterRef(
    val index: Int,
    val href: String,
    val title: String,
    val estimatedChars: Int,
)

data class IrTocNode(
    val title: String,
    val href: String,
    val chapterIndex: Int,
    val anchorId: String,
    val level: Int,
)

data class BookIrManifest(
    val format: IrBookFormatKind,
    val title: String,
    val author: String,
    val language: String,
    val coverResource: String,
    val fallbackReason: IrFallbackReason,
    val fallbackDetail: String,
    val chapters: List<IrChapterRef>,
    val toc: List<IrTocNode>,
    val writingDirection: IrWritingDirection = IrWritingDirection.INHERIT,
)

data class BookIrChapter(
    val chapterIndex: Int,
    val href: String,
    val title: String,
    val fallbackReason: IrFallbackReason,
    val fallbackDetail: String,
    val blocks: List<IrBlock>,
)

/** Little-endian binary decoder matching Rust `reader-ir/src/codec.rs` 1-to-1 (RBIR v1..=v3). */
object BookIrBinaryCodec {
    private val MAGIC = byteArrayOf('R'.code.toByte(), 'B'.code.toByte(), 'I'.code.toByte(), 'R'.code.toByte())
    private const val MIN_VERSION = 1
    private const val MAX_VERSION = 3
    private const val KIND_MANIFEST = 1
    private const val KIND_CHAPTER = 2

    fun decodeManifest(bytes: ByteArray): Result<BookIrManifest> =
        runCatching {
            val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val version = verifyHeader(buf, KIND_MANIFEST)
            val format = IrBookFormatKind.fromCode(buf.get().toInt() and 0xFF)
            val title = readString(buf)
            val author = readString(buf)
            val language = readString(buf)
            val coverResource = readString(buf)
            val fallbackReason = IrFallbackReason.fromCode(buf.get().toInt() and 0xFF)
            val fallbackDetail = readString(buf)
            val chapterCount = buf.int.coerceAtLeast(0)
            val chapters =
                List(chapterCount) {
                    IrChapterRef(
                        index = buf.int,
                        href = readString(buf),
                        title = readString(buf),
                        estimatedChars = buf.int,
                    )
                }
            val tocCount = buf.int.coerceAtLeast(0)
            val toc =
                List(tocCount) {
                    IrTocNode(
                        title = readString(buf),
                        href = readString(buf),
                        chapterIndex = buf.int,
                        anchorId = readString(buf),
                        level = buf.get().toInt() and 0xFF,
                    )
                }
            val writingDirection =
                if (version >= 3 && buf.hasRemaining()) {
                    IrWritingDirection.fromCode(buf.get().toInt() and 0xFF)
                } else {
                    IrWritingDirection.INHERIT
                }
            BookIrManifest(
                format = format,
                title = title,
                author = author,
                language = language,
                coverResource = coverResource,
                fallbackReason = fallbackReason,
                fallbackDetail = fallbackDetail,
                chapters = chapters,
                toc = toc,
                writingDirection = writingDirection,
            )
        }

    fun decodeChapter(bytes: ByteArray): Result<BookIrChapter> =
        runCatching {
            val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val version = verifyHeader(buf, KIND_CHAPTER)
            val chapterIndex = buf.int
            val href = readString(buf)
            val title = readString(buf)
            val fallbackReason = IrFallbackReason.fromCode(buf.get().toInt() and 0xFF)
            val fallbackDetail = readString(buf)
            val blockCount = buf.int.coerceAtLeast(0)
            val blocks = List(blockCount) { readBlock(buf, version) }
            BookIrChapter(
                chapterIndex = chapterIndex,
                href = href,
                title = title,
                fallbackReason = fallbackReason,
                fallbackDetail = fallbackDetail,
                blocks = blocks,
            )
        }

    private fun verifyHeader(
        buf: ByteBuffer,
        expectedKind: Int,
    ): Int {
        require(buf.remaining() >= 7) { "RBIR payload too short" }
        for (b in MAGIC) {
            require(buf.get() == b) { "Invalid RBIR magic bytes" }
        }
        val version = buf.short.toInt() and 0xFFFF
        require(version in MIN_VERSION..MAX_VERSION) { "Unsupported RBIR version: $version" }
        val kind = buf.get().toInt() and 0xFF
        require(kind == expectedKind) { "Unexpected RBIR kind: $kind (expected $expectedKind)" }
        return version
    }

    private fun readString(buf: ByteBuffer): String {
        val len = buf.int
        require(len >= 0 && len <= buf.remaining()) { "Invalid RBIR string length $len" }
        if (len == 0) return ""
        val bytes = ByteArray(len)
        buf.get(bytes)
        return String(bytes, StandardCharsets.UTF_8)
    }

    private fun readInlineStyle(buf: ByteBuffer): IrInlineStyle =
        IrInlineStyle(
            flags = buf.short.toInt() and 0xFFFF,
            colorArgb = buf.int,
            scaleX100 = buf.short.toInt() and 0xFFFF,
        )

    private fun readBlockStyle(
        buf: ByteBuffer,
        version: Int,
    ): IrBlockStyle =
        IrBlockStyle(
            align = IrTextAlign.fromCode(buf.get().toInt() and 0xFF),
            indentEmX100 = buf.short.toInt(),
            marginTopEmX100 = buf.short.toInt() and 0xFFFF,
            marginBottomEmX100 = buf.short.toInt() and 0xFFFF,
            direction =
                if (version >= 3) {
                    IrWritingDirection.fromCode(buf.get().toInt() and 0xFF)
                } else {
                    IrWritingDirection.INHERIT
                },
        )

    private fun readInlines(buf: ByteBuffer): List<IrInline> {
        val count = buf.int.coerceAtLeast(0)
        return List(count) {
            when (val tag = buf.get().toInt() and 0xFF) {
                0 ->
                    IrInline.Text(
                        text = readString(buf),
                        style = readInlineStyle(buf),
                    )
                1 ->
                    IrInline.Link(
                        text = readString(buf),
                        href = readString(buf),
                        style = readInlineStyle(buf),
                    )
                2 ->
                    IrInline.Ruby(
                        base = readString(buf),
                        annotation = readString(buf),
                    )
                3 ->
                    IrInline.InlineImage(
                        resourcePath = readString(buf),
                        alt = readString(buf),
                    )
                4 -> IrInline.LineBreak
                5 ->
                    IrInline.Math(
                        format = IrMathFormat.fromCode(buf.get().toInt() and 0xFF),
                        source = readString(buf),
                    )
                6 ->
                    IrInline.InternalLink(
                        text = readString(buf),
                        chapterIndex = buf.int,
                        anchorId = readString(buf),
                        isFootnote = (buf.get().toInt() and 0xFF) != 0,
                        style = readInlineStyle(buf),
                    )
                else -> error("Unknown RBIR inline tag: $tag")
            }
        }
    }

    private fun readBlock(
        buf: ByteBuffer,
        version: Int,
    ): IrBlock =
        when (val tag = buf.get().toInt() and 0xFF) {
            0 ->
                IrBlock.Heading(
                    level = buf.get().toInt() and 0xFF,
                    id = readString(buf),
                    style = readBlockStyle(buf, version),
                    inlines = readInlines(buf),
                )
            1 ->
                IrBlock.Paragraph(
                    id = readString(buf),
                    style = readBlockStyle(buf, version),
                    inlines = readInlines(buf),
                )
            2 ->
                IrBlock.BlockQuote(
                    id = readString(buf),
                    style = readBlockStyle(buf, version),
                    inlines = readInlines(buf),
                )
            3 ->
                IrBlock.ListItem(
                    id = readString(buf),
                    marker = readString(buf),
                    depth = buf.get().toInt() and 0xFF,
                    style = readBlockStyle(buf, version),
                    inlines = readInlines(buf),
                )
            4 ->
                IrBlock.CodeBlock(
                    id = readString(buf),
                    language = readString(buf),
                    code = readString(buf),
                )
            5 ->
                IrBlock.Image(
                    id = readString(buf),
                    resourcePath = readString(buf),
                    alt = readString(buf),
                    caption = readString(buf),
                    widthPx = buf.int,
                    heightPx = buf.int,
                )
            6 -> {
                val id = readString(buf)
                val rowCount = buf.int.coerceAtLeast(0)
                val rows =
                    if (version >= 3) {
                        List(rowCount) {
                            val isHeader = (buf.get().toInt() and 0xFF) != 0
                            val cellCount = buf.int.coerceAtLeast(0)
                            val cells =
                                List(cellCount) {
                                    val colSpan = (buf.short.toInt() and 0xFFFF).coerceAtLeast(1)
                                    val rowSpan = (buf.short.toInt() and 0xFFFF).coerceAtLeast(1)
                                    val align = IrTextAlign.fromCode(buf.get().toInt() and 0xFF)
                                    val inlines = readInlines(buf)
                                    IrTableCell(
                                        inlines = inlines,
                                        colSpan = colSpan,
                                        rowSpan = rowSpan,
                                        align = align,
                                    )
                                }
                            IrTableRow(isHeader = isHeader, cells = cells)
                        }
                    } else {
                        List(rowCount) { rowIdx ->
                            val cellCount = buf.int.coerceAtLeast(0)
                            val cells = List(cellCount) { IrTableCell.plain(readString(buf)) }
                            IrTableRow(isHeader = rowIdx == 0, cells = cells)
                        }
                    }
                IrBlock.Table(id = id, rows = rows)
            }
            7 -> IrBlock.ThematicBreak
            8 -> IrBlock.PageBreak
            9 ->
                IrBlock.Svg(
                    id = readString(buf),
                    svgXml = readString(buf),
                    widthPx = buf.int,
                    heightPx = buf.int,
                    alt = readString(buf),
                )
            10 ->
                IrBlock.Math(
                    id = readString(buf),
                    format = IrMathFormat.fromCode(buf.get().toInt() and 0xFF),
                    display = (buf.get().toInt() and 0xFF) != 0,
                    source = readString(buf),
                )
            11 ->
                IrBlock.Footnote(
                    id = readString(buf),
                    label = readString(buf),
                    inlines = readInlines(buf),
                )
            else -> error("Unknown RBIR block tag: $tag")
        }
}

/** Converts a list of `IrInline` nodes into plain text + non-empty `IrTextSpan` ranges. */
fun flattenIrInlines(inlines: List<IrInline>): Pair<String, List<IrTextSpan>> {
    val sb = StringBuilder()
    val spans = mutableListOf<IrTextSpan>()
    for (inline in inlines) {
        when (inline) {
            is IrInline.Text -> {
                val start = sb.length
                sb.append(inline.text)
                if (!inline.style.isPlain && sb.length > start) {
                    spans += IrTextSpan(start = start, end = sb.length, style = inline.style)
                }
            }
            is IrInline.Link -> {
                val start = sb.length
                sb.append(inline.text)
                if (sb.length > start) {
                    spans +=
                        IrTextSpan(
                            start = start,
                            end = sb.length,
                            style = inline.style.copy(flags = inline.style.flags or IrInlineStyle.FLAG_UNDERLINE),
                            linkHref = inline.href,
                        )
                }
            }
            is IrInline.InternalLink -> {
                val start = sb.length
                sb.append(inline.text)
                if (sb.length > start) {
                    val effectiveFlags =
                        if (inline.isFootnote) {
                            inline.style.flags or IrInlineStyle.FLAG_SUP
                        } else {
                            inline.style.flags or IrInlineStyle.FLAG_UNDERLINE
                        }
                    spans +=
                        IrTextSpan(
                            start = start,
                            end = sb.length,
                            style = inline.style.copy(flags = effectiveFlags),
                            internalChapterIndex = inline.chapterIndex,
                            internalAnchorId = inline.anchorId.takeIf { it.isNotEmpty() },
                            isFootnote = inline.isFootnote,
                        )
                }
            }
            is IrInline.Ruby -> {
                val start = sb.length
                sb.append(inline.base)
                if (inline.annotation.isNotBlank()) {
                    val annStart = sb.length
                    sb.append("(").append(inline.annotation).append(")")
                    spans +=
                        IrTextSpan(
                            start = annStart,
                            end = sb.length,
                            style = IrInlineStyle(scaleX100 = 78),
                        )
                }
                if (sb.length == start) continue
            }
            is IrInline.InlineImage -> {
                if (inline.alt.isNotBlank()) {
                    sb.append(inline.alt)
                }
            }
            IrInline.LineBreak -> sb.append('\n')
            is IrInline.Math -> {
                val preview =
                    if (inline.format == IrMathFormat.MATH_ML) {
                        formatMathMlToReadableText(inline.source)
                    } else {
                        inline.source.trim()
                    }
                if (preview.isNotEmpty()) {
                    val start = sb.length
                    sb.append(preview)
                    spans +=
                        IrTextSpan(
                            start = start,
                            end = sb.length,
                            style = IrInlineStyle(flags = IrInlineStyle.FLAG_ITALIC),
                            mathSource = inline.source,
                            mathFormat = inline.format,
                        )
                }
            }
        }
    }
    return sb.toString() to spans
}

/** Formats basic MathML expressions into readable structured notation instead of flat tag-stripping. */
fun formatMathMlToReadableText(xml: String): String {
    val trimmed = xml.trim()
    if (trimmed.isEmpty()) return ""
    var s = trimmed
    val fracRe =
        Regex(
            "<(?:[a-zA-Z0-9_-]+:)?mfrac\\b[^>]*>\\s*(<[a-zA-Z0-9_:-]+\\b[^>]*>.*?</[a-zA-Z0-9_:-]+>)\\s*(<[a-zA-Z0-9_:-]+\\b[^>]*>.*?</[a-zA-Z0-9_:-]+>)\\s*</(?:[a-zA-Z0-9_-]+:)?mfrac>",
            RegexOption.DOT_MATCHES_ALL,
        )
    val supRe =
        Regex(
            "<(?:[a-zA-Z0-9_-]+:)?msup\\b[^>]*>\\s*(<[a-zA-Z0-9_:-]+\\b[^>]*>.*?</[a-zA-Z0-9_:-]+>)\\s*(<[a-zA-Z0-9_:-]+\\b[^>]*>.*?</[a-zA-Z0-9_:-]+>)\\s*</(?:[a-zA-Z0-9_-]+:)?msup>",
            RegexOption.DOT_MATCHES_ALL,
        )
    val subRe =
        Regex(
            "<(?:[a-zA-Z0-9_-]+:)?msub\\b[^>]*>\\s*(<[a-zA-Z0-9_:-]+\\b[^>]*>.*?</[a-zA-Z0-9_:-]+>)\\s*(<[a-zA-Z0-9_:-]+\\b[^>]*>.*?</[a-zA-Z0-9_:-]+>)\\s*</(?:[a-zA-Z0-9_-]+:)?msub>",
            RegexOption.DOT_MATCHES_ALL,
        )
    val sqrtRe = Regex("<(?:[a-zA-Z0-9_-]+:)?msqrt\\b[^>]*>(.*?)</(?:[a-zA-Z0-9_-]+:)?msqrt>", RegexOption.DOT_MATCHES_ALL)

    fun stripLeaf(fragment: String): String = fragment.replace(Regex("<[^>]+>"), " ").replace(Regex("\\s+"), " ").trim()
    repeat(4) {
        val before = s
        s = fracRe.replace(s) { m -> "(${stripLeaf(m.groupValues[1])})/(${stripLeaf(m.groupValues[2])})" }
        s = supRe.replace(s) { m -> "${stripLeaf(m.groupValues[1])}^(${stripLeaf(m.groupValues[2])})" }
        s = subRe.replace(s) { m -> "${stripLeaf(m.groupValues[1])}_(${stripLeaf(m.groupValues[2])})" }
        s = sqrtRe.replace(s) { m -> "√(${stripLeaf(m.groupValues[1])})" }
        if (s == before) return@repeat
    }
    return s
        .replace(Regex("<[^>]+>"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()
}
