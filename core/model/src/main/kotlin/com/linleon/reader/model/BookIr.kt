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

    /** Uses the experimental Rust layout and direct Canvas render engine. */
    RUST_RENDER,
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
    val fontFamilyKind: IrFontFamilyKind = IrFontFamilyKind.INHERIT,
    val fontFamilyName: String = "",
) {
    val isBold: Boolean get() = (flags and FLAG_BOLD) != 0
    val isItalic: Boolean get() = (flags and FLAG_ITALIC) != 0
    val isUnderline: Boolean get() = (flags and FLAG_UNDERLINE) != 0
    val isStrike: Boolean get() = (flags and FLAG_STRIKE) != 0
    val isCode: Boolean get() = (flags and FLAG_CODE) != 0
    val isSup: Boolean get() = (flags and FLAG_SUP) != 0
    val isSub: Boolean get() = (flags and FLAG_SUB) != 0
    val isSmallCaps: Boolean get() = (flags and FLAG_SMALL_CAPS) != 0
    val isUppercase: Boolean get() = (flags and FLAG_TEXT_TRANSFORM_UPPERCASE) != 0
    val isLowercase: Boolean get() = (flags and FLAG_TEXT_TRANSFORM_LOWERCASE) != 0
    val isCapitalize: Boolean get() = (flags and FLAG_TEXT_TRANSFORM_CAPITALIZE) != 0
    val isPlain: Boolean
        get() =
            flags == 0 &&
                colorArgb == 0 &&
                (scaleX100 == 0 || scaleX100 == 100) &&
                fontFamilyKind == IrFontFamilyKind.INHERIT &&
                fontFamilyName.isEmpty()

    companion object {
        const val FLAG_BOLD = 1 shl 0
        const val FLAG_ITALIC = 1 shl 1
        const val FLAG_UNDERLINE = 1 shl 2
        const val FLAG_STRIKE = 1 shl 3
        const val FLAG_CODE = 1 shl 4
        const val FLAG_SUP = 1 shl 5
        const val FLAG_SUB = 1 shl 6
        const val FLAG_SMALL_CAPS = 1 shl 7
        const val FLAG_TEXT_TRANSFORM_UPPERCASE = 1 shl 8
        const val FLAG_TEXT_TRANSFORM_LOWERCASE = 1 shl 9
        const val FLAG_TEXT_TRANSFORM_CAPITALIZE = 1 shl 10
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
    val inlineImagePath: String? = null,
    val inlineImageAlt: String? = null,
    val rubyAnnotation: String? = null,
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
    val layoutExt: IrChapterLayoutExt? = null,
)

/** Decoded RBIR v4 chapter payload together with diagnostic header flags and discarded section count. */
data class DecodedBookIrChapterV4(
    val chapter: BookIrChapter,
    val headerFlags: Int = 0,
    val discardedPresentationSections: Int = 0,
) {
    val hadOverflowOmission: Boolean
        get() = (headerFlags and BookIrBinaryCodec.HEADER_FLAG_OVERFLOW_OMISSION) != 0
}

/**
 * Bounded little-endian binary decoder matching Rust `reader-ir/src/codec.rs` 1-to-1 (RBIR v4).
 */
object BookIrBinaryCodec {
    private val MAGIC = byteArrayOf('R'.code.toByte(), 'B'.code.toByte(), 'I'.code.toByte(), 'R'.code.toByte())
    const val FORMAT_VERSION = 4
    private const val KIND_MANIFEST = 1
    private const val KIND_CHAPTER = 2

    const val HEADER_FLAG_OVERFLOW_OMISSION = 1 shl 0

    private const val SECTION_FLAG_REQUIRED = 1 shl 0
    private const val SECTION_FLAG_PRESENTATION = 1 shl 1
    private const val KNOWN_SECTION_FLAGS = SECTION_FLAG_REQUIRED or SECTION_FLAG_PRESENTATION

    private const val SECTION_MANIFEST_IDENTITY = 1
    private const val SECTION_STRING_POOL = 2
    private const val SECTION_MANIFEST_CHAPTERS = 3
    private const val SECTION_MANIFEST_TOC = 4

    private const val SECTION_CHAPTER_IDENTITY = 1
    private const val SECTION_CHAPTER_BLOCKS = 3
    private const val SECTION_CHAPTER_INLINES_AND_TABLES = 4
    private const val SECTION_STYLE_DICTIONARY = 5
    private const val SECTION_BLOCK_STYLES = 6
    private const val SECTION_GROUPS = 7
    private const val SECTION_IMAGE_SIZES = 8
    private const val SECTION_TABLE_HEADERS = 9

    private const val HEADER_SIZE = 16
    private const val DIRECTORY_ENTRY_SIZE = 16
    private const val MAX_CHAPTER_BYTES = 128 * 1024 * 1024
    private const val MAX_SECTIONS = 64
    private const val MAX_RECORDS_PER_SECTION = 1_000_000
    private const val MAX_GROUP_NESTING_DEPTH = 32
    private const val MAX_STRING_BYTES = 16 * 1024 * 1024
    private const val MAX_TABLE_HEADER_CELLS = 4_096
    private const val ABSENT_INDEX_UINT: Long = 0xFFFF_FFFFL

    private data class DirectoryEntry(
        val sectionType: Int,
        val sectionFlags: Int,
        val offset: Int,
        val length: Int,
        val recordCount: Int,
    )

    private data class StyleDictEntry(
        val presentFlags: Int,
        val fontWeight: Int,
        val fontStyle: Int,
        val fontSizeX100: Int,
        val lineHeight: IrCssLength,
        val textAlign: IrTextAlign,
        val direction: IrWritingDirection,
        val textIndent: IrCssLength,
        val marginTop: IrCssLength,
        val marginBottom: IrCssLength,
        val marginStart: IrCssLength,
        val marginEnd: IrCssLength,
        val textDecoration: Int,
        val fontFamilyKind: IrFontFamilyKind,
        val fontFamilyName: String,
    ) {
        fun toRecord(blockIndex: Int): IrTypographyRecord =
            IrTypographyRecord(
                blockIndex = blockIndex,
                presentFlags = presentFlags,
                fontWeight = fontWeight,
                fontStyle = fontStyle,
                fontSizeX100 = fontSizeX100,
                lineHeight = lineHeight,
                textAlign = textAlign,
                direction = direction,
                textIndent = textIndent,
                marginTop = marginTop,
                marginBottom = marginBottom,
                marginStart = marginStart,
                marginEnd = marginEnd,
                textDecoration = textDecoration,
                fontFamilyKind = fontFamilyKind,
                fontFamilyName = fontFamilyName,
            )
    }

    fun decodeManifest(bytes: ByteArray): Result<BookIrManifest> =
        runCatching {
            val (_, directory) = parseAndValidateDirectory(bytes, KIND_MANIFEST)
            for (entry in directory) {
                val isKnown =
                    entry.sectionType == SECTION_MANIFEST_IDENTITY ||
                        entry.sectionType == SECTION_STRING_POOL ||
                        entry.sectionType == SECTION_MANIFEST_CHAPTERS ||
                        entry.sectionType == SECTION_MANIFEST_TOC
                if (!isKnown && (entry.sectionFlags and SECTION_FLAG_REQUIRED) != 0) {
                    error("Unknown required RBIR v4 manifest section: ${entry.sectionType}")
                }
            }

            val poolEntry = findRequiredSection(directory, SECTION_STRING_POOL)
            val poolStart = poolEntry.offset
            val poolLen = poolEntry.length

            val idEntry = findRequiredSection(directory, SECTION_MANIFEST_IDENTITY)
            val idBuf = sectionBuffer(bytes, idEntry)
            val format = IrBookFormatKind.fromCode(idBuf.get().toInt() and 0xFF)
            val fallbackReason = IrFallbackReason.fromCode(idBuf.get().toInt() and 0xFF)
            val writingDirection = IrWritingDirection.fromCode(idBuf.get().toInt() and 0xFF)
            idBuf.get() // reserved
            val title = readPoolString(idBuf, bytes, poolStart, poolLen)
            val author = readPoolString(idBuf, bytes, poolStart, poolLen)
            val language = readPoolString(idBuf, bytes, poolStart, poolLen)
            val coverResource = readPoolString(idBuf, bytes, poolStart, poolLen)
            val fallbackDetail = readPoolString(idBuf, bytes, poolStart, poolLen)

            val chEntry = findRequiredSection(directory, SECTION_MANIFEST_CHAPTERS)
            val chBuf = sectionBuffer(bytes, chEntry)
            val chapters =
                List(chEntry.recordCount) {
                    IrChapterRef(
                        index = chBuf.int,
                        href = readPoolString(chBuf, bytes, poolStart, poolLen),
                        title = readPoolString(chBuf, bytes, poolStart, poolLen),
                        estimatedChars = chBuf.int,
                    )
                }

            val tocEntry = findRequiredSection(directory, SECTION_MANIFEST_TOC)
            val tocBuf = sectionBuffer(bytes, tocEntry)
            val toc =
                List(tocEntry.recordCount) {
                    val nodeTitle = readPoolString(tocBuf, bytes, poolStart, poolLen)
                    val nodeHref = readPoolString(tocBuf, bytes, poolStart, poolLen)
                    val chapterIndex = tocBuf.int
                    val anchorId = readPoolString(tocBuf, bytes, poolStart, poolLen)
                    val level = tocBuf.get().toInt() and 0xFF
                    require(tocBuf.remaining() >= 3) { "Truncated RBIR v4 TOC padding" }
                    tocBuf.position(tocBuf.position() + 3)
                    IrTocNode(
                        title = nodeTitle,
                        href = nodeHref,
                        chapterIndex = chapterIndex,
                        anchorId = anchorId,
                        level = level,
                    )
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

    fun decodeChapter(
        bytes: ByteArray,
        readFeatureMask: Int = IrLayoutFeatures.ALL,
    ): Result<BookIrChapter> = decodeChapterFull(bytes, readFeatureMask).map { it.chapter }

    fun decodeChapterFull(
        bytes: ByteArray,
        readFeatureMask: Int = IrLayoutFeatures.ALL,
    ): Result<DecodedBookIrChapterV4> =
        runCatching {
            val (headerFlags, directory) = parseAndValidateDirectory(bytes, KIND_CHAPTER)
            for (entry in directory) {
                val isKnown =
                    entry.sectionType in SECTION_CHAPTER_IDENTITY..SECTION_TABLE_HEADERS
                if (!isKnown && (entry.sectionFlags and SECTION_FLAG_REQUIRED) != 0) {
                    error("Unknown required RBIR v4 chapter section: ${entry.sectionType}")
                }
            }

            val poolEntry = findRequiredSection(directory, SECTION_STRING_POOL)
            val poolStart = poolEntry.offset
            val poolLen = poolEntry.length

            // Section 1: Chapter identity
            val idEntry = findRequiredSection(directory, SECTION_CHAPTER_IDENTITY)
            val idBuf = sectionBuffer(bytes, idEntry)
            val chapterIndex = idBuf.int
            val fallbackReason = IrFallbackReason.fromCode(idBuf.get().toInt() and 0xFF)
            require(idBuf.remaining() >= 3) { "Truncated RBIR v4 chapter identity pad" }
            idBuf.position(idBuf.position() + 3)
            val href = readPoolString(idBuf, bytes, poolStart, poolLen)
            val title = readPoolString(idBuf, bytes, poolStart, poolLen)
            val fallbackDetail = readPoolString(idBuf, bytes, poolStart, poolLen)
            val baselineFingerprint = idBuf.long
            val headerEmittedFeatures = idBuf.int
            val unsupportedLayoutFlags = idBuf.int

            // Section 4: Flat inlines, table cells, table rows
            val sec4Entry = findRequiredSection(directory, SECTION_CHAPTER_INLINES_AND_TABLES)
            val (flatInlines, flatRows) =
                decodeFlatInlinesAndTables(sectionBuffer(bytes, sec4Entry), bytes, poolStart, poolLen)

            // Section 3: Ordered blocks
            val blocksEntry = findRequiredSection(directory, SECTION_CHAPTER_BLOCKS)
            val blocks =
                decodeBlocks(
                    sectionBuffer(bytes, blocksEntry),
                    blocksEntry.recordCount,
                    bytes,
                    poolStart,
                    poolLen,
                    flatInlines,
                    flatRows,
                )

            // Selective presentation section decoding
            var effectiveEmitted = headerEmittedFeatures and readFeatureMask
            var discardedSections = 0
            var typography: List<IrTypographyRecord> = emptyList()
            var groups: List<IrGroupRecord> = emptyList()
            var imageSizes: List<IrImageSizeRecord> = emptyList()
            var tableHeaders: List<IrTableHeaderRecord> = emptyList()

            if ((readFeatureMask and IrLayoutFeatures.TYPOGRAPHY) != 0) {
                val dictEntry = findSection(directory, SECTION_STYLE_DICTIONARY)
                val blkStyleEntry = findSection(directory, SECTION_BLOCK_STYLES)
                when {
                    dictEntry != null && blkStyleEntry != null -> {
                        val isReq = ((dictEntry.sectionFlags or blkStyleEntry.sectionFlags) and SECTION_FLAG_REQUIRED) != 0
                        val res =
                            runCatching {
                                decodeTypographySections(
                                    sectionBuffer(bytes, dictEntry),
                                    dictEntry.recordCount,
                                    sectionBuffer(bytes, blkStyleEntry),
                                    blkStyleEntry.recordCount,
                                    blocks.size,
                                    bytes,
                                    poolStart,
                                    poolLen,
                                )
                            }
                        res.fold(
                            onSuccess = { typography = it },
                            onFailure = { e ->
                                if (isReq) throw e
                                discardedSections++
                                effectiveEmitted = effectiveEmitted and IrLayoutFeatures.TYPOGRAPHY.inv()
                            },
                        )
                    }
                    dictEntry != null || blkStyleEntry != null -> {
                        val present = dictEntry ?: blkStyleEntry!!
                        if ((present.sectionFlags and SECTION_FLAG_REQUIRED) != 0) {
                            error("Missing paired RBIR v4 typography section")
                        }
                        discardedSections++
                        effectiveEmitted = effectiveEmitted and IrLayoutFeatures.TYPOGRAPHY.inv()
                    }
                }
            }

            if ((readFeatureMask and IrLayoutFeatures.GROUPS) != 0) {
                val grpEntry = findSection(directory, SECTION_GROUPS)
                if (grpEntry != null) {
                    val isReq = (grpEntry.sectionFlags and SECTION_FLAG_REQUIRED) != 0
                    val res =
                        runCatching {
                            decodeGroupsSection(sectionBuffer(bytes, grpEntry), grpEntry.recordCount, blocks.size)
                        }
                    res.fold(
                        onSuccess = { groups = it },
                        onFailure = { e ->
                            if (isReq) throw e
                            discardedSections++
                            effectiveEmitted = effectiveEmitted and IrLayoutFeatures.GROUPS.inv()
                        },
                    )
                }
            }

            if ((readFeatureMask and IrLayoutFeatures.IMAGE_SIZE) != 0) {
                val imgEntry = findSection(directory, SECTION_IMAGE_SIZES)
                if (imgEntry != null) {
                    val isReq = (imgEntry.sectionFlags and SECTION_FLAG_REQUIRED) != 0
                    val res =
                        runCatching {
                            decodeImageSizesSection(sectionBuffer(bytes, imgEntry), imgEntry.recordCount, blocks.size)
                        }
                    res.fold(
                        onSuccess = { imageSizes = it },
                        onFailure = { e ->
                            if (isReq) throw e
                            discardedSections++
                            effectiveEmitted = effectiveEmitted and IrLayoutFeatures.IMAGE_SIZE.inv()
                        },
                    )
                }
            }

            if ((readFeatureMask and IrLayoutFeatures.TABLE_HEADERS) != 0) {
                val tblEntry = findSection(directory, SECTION_TABLE_HEADERS)
                if (tblEntry != null) {
                    val isReq = (tblEntry.sectionFlags and SECTION_FLAG_REQUIRED) != 0
                    val res =
                        runCatching {
                            decodeTableHeadersSection(sectionBuffer(bytes, tblEntry), tblEntry.recordCount, blocks.size)
                        }
                    res.fold(
                        onSuccess = { tableHeaders = it },
                        onFailure = { e ->
                            if (isReq) throw e
                            discardedSections++
                            effectiveEmitted = effectiveEmitted and IrLayoutFeatures.TABLE_HEADERS.inv()
                        },
                    )
                }
            }

            val hasLayout =
                effectiveEmitted != 0 ||
                    unsupportedLayoutFlags != 0 ||
                    typography.isNotEmpty() ||
                    groups.isNotEmpty() ||
                    imageSizes.isNotEmpty() ||
                    tableHeaders.isNotEmpty()

            val layoutExt =
                if (hasLayout) {
                    IrChapterLayoutExt(
                        chapterIndex = chapterIndex,
                        blockCount = blocks.size,
                        baselineFingerprint = baselineFingerprint,
                        emittedFeatures = effectiveEmitted,
                        unsupportedLayoutFlags = unsupportedLayoutFlags,
                        typography = typography,
                        groups = groups,
                        imageSizes = imageSizes,
                        tableHeaders = tableHeaders,
                    )
                } else {
                    null
                }

            DecodedBookIrChapterV4(
                chapter =
                    BookIrChapter(
                        chapterIndex = chapterIndex,
                        href = href,
                        title = title,
                        fallbackReason = fallbackReason,
                        fallbackDetail = fallbackDetail,
                        blocks = blocks,
                        layoutExt = layoutExt,
                    ),
                headerFlags = headerFlags,
                discardedPresentationSections = discardedSections,
            )
        }

    private fun parseAndValidateDirectory(
        bytes: ByteArray,
        expectedKind: Int,
    ): Pair<Int, List<DirectoryEntry>> {
        require(bytes.size >= HEADER_SIZE) { "RBIR payload too short: ${bytes.size}" }
        require(bytes.size <= MAX_CHAPTER_BYTES) { "RBIR payload exceeds MAX_CHAPTER_BYTES: ${bytes.size}" }
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        for (b in MAGIC) {
            require(buf.get() == b) { "Invalid RBIR magic bytes" }
        }
        val version = buf.short.toInt() and 0xFFFF
        require(version == FORMAT_VERSION) { "Unsupported RBIR version: $version (expected $FORMAT_VERSION)" }
        val kind = buf.get().toInt() and 0xFF
        require(kind == expectedKind) { "Unexpected RBIR kind: $kind (expected $expectedKind)" }
        val headerFlags = buf.get().toInt() and 0xFF
        val totalLength = buf.int.toLong() and 0xFFFF_FFFFL
        require(totalLength == bytes.size.toLong()) {
            "RBIR total_length mismatch: header=$totalLength, actual=${bytes.size}"
        }
        val directoryCount = buf.short.toInt() and 0xFFFF
        require(directoryCount <= MAX_SECTIONS) { "RBIR directory_count $directoryCount exceeds $MAX_SECTIONS" }
        val reserved = buf.short.toInt() and 0xFFFF
        require(reserved == 0) { "Non-zero RBIR v4 header reserved field: $reserved" }

        val dirEnd = HEADER_SIZE.toLong() + directoryCount.toLong() * DIRECTORY_ENTRY_SIZE.toLong()
        require(dirEnd <= totalLength) { "RBIR directory extends beyond total_length" }

        val seenTypes = HashSet<Int>(directoryCount)
        val entries = ArrayList<DirectoryEntry>(directoryCount)
        val intervals = ArrayList<Pair<Long, Long>>(directoryCount)

        repeat(directoryCount) {
            val sectionType = buf.short.toInt() and 0xFFFF
            val sectionFlags = buf.short.toInt() and 0xFFFF
            val offset = buf.int.toLong() and 0xFFFF_FFFFL
            val length = buf.int.toLong() and 0xFFFF_FFFFL
            val recordCount = buf.int.toLong() and 0xFFFF_FFFFL

            require(seenTypes.add(sectionType)) { "Duplicate RBIR v4 section_type: $sectionType" }
            if ((sectionFlags and SECTION_FLAG_REQUIRED) != 0) {
                require((sectionFlags and KNOWN_SECTION_FLAGS.inv()) == 0) {
                    "Unknown section flags on required section $sectionType"
                }
            }
            require(recordCount <= MAX_RECORDS_PER_SECTION.toLong()) {
                "RBIR section $sectionType record_count $recordCount exceeds limit"
            }
            require(offset % 4L == 0L) { "RBIR section $sectionType offset $offset is not 4-byte aligned" }
            require(offset >= dirEnd) { "RBIR section $sectionType offset $offset overlaps directory" }
            val end = offset + length
            require(end >= offset && end <= totalLength) {
                "RBIR section $sectionType [$offset..$end) exceeds total_length $totalLength"
            }
            if (length > 0L) {
                intervals += offset to end
            }
            entries +=
                DirectoryEntry(
                    sectionType = sectionType,
                    sectionFlags = sectionFlags,
                    offset = offset.toInt(),
                    length = length.toInt(),
                    recordCount = recordCount.toInt(),
                )
        }

        intervals.sortBy { it.first }
        for (i in 0 until intervals.size - 1) {
            require(intervals[i].second <= intervals[i + 1].first) {
                "Overlapping RBIR v4 sections: ${intervals[i]} and ${intervals[i + 1]}"
            }
        }

        return headerFlags to entries
    }

    private fun findSection(
        entries: List<DirectoryEntry>,
        sectionType: Int,
    ): DirectoryEntry? = entries.firstOrNull { it.sectionType == sectionType }

    private fun findRequiredSection(
        entries: List<DirectoryEntry>,
        sectionType: Int,
    ): DirectoryEntry = findSection(entries, sectionType) ?: error("Missing required RBIR v4 section $sectionType")

    private fun sectionBuffer(
        bytes: ByteArray,
        entry: DirectoryEntry,
    ): ByteBuffer = ByteBuffer.wrap(bytes, entry.offset, entry.length).order(ByteOrder.LITTLE_ENDIAN)

    private fun readPoolString(
        buf: ByteBuffer,
        bytes: ByteArray,
        poolStart: Int,
        poolLen: Int,
    ): String {
        require(buf.remaining() >= 8) { "Truncated RBIR v4 string reference" }
        val off = buf.int.toLong() and 0xFFFF_FFFFL
        val len = buf.int.toLong() and 0xFFFF_FFFFL
        if (len == 0L) return ""
        require(len <= MAX_STRING_BYTES.toLong()) { "RBIR v4 string length $len exceeds MAX_STRING_BYTES" }
        val end = off + len
        require(end >= off && end <= poolLen.toLong()) {
            "RBIR v4 string slice [$off..$end) exceeds string pool len $poolLen"
        }
        return String(bytes, poolStart + off.toInt(), len.toInt(), StandardCharsets.UTF_8)
    }

    private fun readInlineStyle(
        buf: ByteBuffer,
        bytes: ByteArray,
        poolStart: Int,
        poolLen: Int,
    ): IrInlineStyle =
        IrInlineStyle(
            flags = buf.short.toInt() and 0xFFFF,
            colorArgb = buf.int,
            scaleX100 = buf.short.toInt() and 0xFFFF,
            fontFamilyKind = IrFontFamilyKind.fromCode(buf.get().toInt() and 0xFF),
            fontFamilyName = readPoolString(buf, bytes, poolStart, poolLen),
        )

    private fun readBlockStyle(buf: ByteBuffer): IrBlockStyle =
        IrBlockStyle(
            align = IrTextAlign.fromCode(buf.get().toInt() and 0xFF),
            indentEmX100 = buf.short.toInt(),
            marginTopEmX100 = buf.short.toInt() and 0xFFFF,
            marginBottomEmX100 = buf.short.toInt() and 0xFFFF,
            direction = IrWritingDirection.fromCode(buf.get().toInt() and 0xFF),
        )

    private fun readCssLength(buf: ByteBuffer): IrCssLength {
        require(buf.remaining() >= 5) { "Truncated RBIR v4 CssLength" }
        val unitCode = buf.get().toInt() and 0xFF
        val unit = IrCssLengthUnit.fromCode(unitCode) ?: error("Invalid CssLengthUnit: $unitCode")
        val valueX100 = buf.int.coerceIn(-100_000, 100_000)
        return IrCssLength(unit = unit, valueX100 = valueX100)
    }

    private fun <T> sliceList(
        src: List<T>,
        start: Int,
        count: Int,
        label: String,
    ): List<T> {
        require(start >= 0 && count >= 0) { "Negative RBIR v4 $label slice" }
        val end = start.toLong() + count.toLong()
        require(end <= src.size.toLong()) {
            "RBIR v4 $label slice [$start..$end) out of bounds (size=${src.size})"
        }
        return if (count == 0) emptyList() else src.subList(start, end.toInt()).toList()
    }

    private fun decodeFlatInlinesAndTables(
        buf: ByteBuffer,
        bytes: ByteArray,
        poolStart: Int,
        poolLen: Int,
    ): Pair<List<IrInline>, List<IrTableRow>> {
        val inlineCount = buf.int
        require(inlineCount in 0..MAX_RECORDS_PER_SECTION) { "RBIR v4 inlineCount out of bounds: $inlineCount" }
        val inlines =
            List(inlineCount) {
                when (val tag = buf.get().toInt() and 0xFF) {
                    0 ->
                        IrInline.Text(
                            text = readPoolString(buf, bytes, poolStart, poolLen),
                            style = readInlineStyle(buf, bytes, poolStart, poolLen),
                        )
                    1 ->
                        IrInline.Link(
                            text = readPoolString(buf, bytes, poolStart, poolLen),
                            href = readPoolString(buf, bytes, poolStart, poolLen),
                            style = readInlineStyle(buf, bytes, poolStart, poolLen),
                        )
                    2 ->
                        IrInline.Ruby(
                            base = readPoolString(buf, bytes, poolStart, poolLen),
                            annotation = readPoolString(buf, bytes, poolStart, poolLen),
                        )
                    3 ->
                        IrInline.InlineImage(
                            resourcePath = readPoolString(buf, bytes, poolStart, poolLen),
                            alt = readPoolString(buf, bytes, poolStart, poolLen),
                        )
                    4 -> IrInline.LineBreak
                    5 ->
                        IrInline.Math(
                            format = IrMathFormat.fromCode(buf.get().toInt() and 0xFF),
                            source = readPoolString(buf, bytes, poolStart, poolLen),
                        )
                    6 ->
                        IrInline.InternalLink(
                            text = readPoolString(buf, bytes, poolStart, poolLen),
                            chapterIndex = buf.int,
                            anchorId = readPoolString(buf, bytes, poolStart, poolLen),
                            isFootnote = (buf.get().toInt() and 0xFF) != 0,
                            style = readInlineStyle(buf, bytes, poolStart, poolLen),
                        )
                    else -> error("Unknown RBIR v4 inline tag: $tag")
                }
            }

        val cellCount = buf.int
        require(cellCount in 0..MAX_RECORDS_PER_SECTION) { "RBIR v4 cellCount out of bounds: $cellCount" }
        val cells =
            List(cellCount) {
                val colSpan = (buf.short.toInt() and 0xFFFF).coerceAtLeast(1)
                val rowSpan = (buf.short.toInt() and 0xFFFF).coerceAtLeast(1)
                val align = IrTextAlign.fromCode(buf.get().toInt() and 0xFF)
                val inlStart = buf.int
                val inlCount = buf.int
                IrTableCell(
                    inlines = sliceList(inlines, inlStart, inlCount, "table cell inlines"),
                    colSpan = colSpan,
                    rowSpan = rowSpan,
                    align = align,
                )
            }

        val rowCount = buf.int
        require(rowCount in 0..MAX_RECORDS_PER_SECTION) { "RBIR v4 rowCount out of bounds: $rowCount" }
        val rows =
            List(rowCount) {
                val isHeader = (buf.get().toInt() and 0xFF) != 0
                val cellStart = buf.int
                val cellLen = buf.int
                IrTableRow(
                    isHeader = isHeader,
                    cells = sliceList(cells, cellStart, cellLen, "table row cells"),
                )
            }
        return inlines to rows
    }

    private fun decodeBlocks(
        buf: ByteBuffer,
        blockCount: Int,
        bytes: ByteArray,
        poolStart: Int,
        poolLen: Int,
        flatInlines: List<IrInline>,
        flatRows: List<IrTableRow>,
    ): List<IrBlock> =
        List(blockCount) {
            when (val tag = buf.get().toInt() and 0xFF) {
                0 -> {
                    val level = buf.get().toInt() and 0xFF
                    val id = readPoolString(buf, bytes, poolStart, poolLen)
                    val style = readBlockStyle(buf)
                    val start = buf.int
                    val count = buf.int
                    IrBlock.Heading(
                        level = level,
                        id = id,
                        style = style,
                        inlines = sliceList(flatInlines, start, count, "heading inlines"),
                    )
                }
                1 -> {
                    val id = readPoolString(buf, bytes, poolStart, poolLen)
                    val style = readBlockStyle(buf)
                    val start = buf.int
                    val count = buf.int
                    IrBlock.Paragraph(
                        id = id,
                        style = style,
                        inlines = sliceList(flatInlines, start, count, "paragraph inlines"),
                    )
                }
                2 -> {
                    val id = readPoolString(buf, bytes, poolStart, poolLen)
                    val style = readBlockStyle(buf)
                    val start = buf.int
                    val count = buf.int
                    IrBlock.BlockQuote(
                        id = id,
                        style = style,
                        inlines = sliceList(flatInlines, start, count, "blockquote inlines"),
                    )
                }
                3 -> {
                    val id = readPoolString(buf, bytes, poolStart, poolLen)
                    val marker = readPoolString(buf, bytes, poolStart, poolLen)
                    val depth = buf.get().toInt() and 0xFF
                    val style = readBlockStyle(buf)
                    val start = buf.int
                    val count = buf.int
                    IrBlock.ListItem(
                        id = id,
                        marker = marker,
                        depth = depth,
                        style = style,
                        inlines = sliceList(flatInlines, start, count, "list item inlines"),
                    )
                }
                4 ->
                    IrBlock.CodeBlock(
                        id = readPoolString(buf, bytes, poolStart, poolLen),
                        language = readPoolString(buf, bytes, poolStart, poolLen),
                        code = readPoolString(buf, bytes, poolStart, poolLen),
                    )
                5 ->
                    IrBlock.Image(
                        id = readPoolString(buf, bytes, poolStart, poolLen),
                        resourcePath = readPoolString(buf, bytes, poolStart, poolLen),
                        alt = readPoolString(buf, bytes, poolStart, poolLen),
                        caption = readPoolString(buf, bytes, poolStart, poolLen),
                        widthPx = buf.int,
                        heightPx = buf.int,
                    )
                6 -> {
                    val id = readPoolString(buf, bytes, poolStart, poolLen)
                    val rowStart = buf.int
                    val rowCount = buf.int
                    IrBlock.Table(
                        id = id,
                        rows = sliceList(flatRows, rowStart, rowCount, "table rows"),
                    )
                }
                7 -> IrBlock.ThematicBreak
                8 -> IrBlock.PageBreak
                9 ->
                    IrBlock.Svg(
                        id = readPoolString(buf, bytes, poolStart, poolLen),
                        svgXml = readPoolString(buf, bytes, poolStart, poolLen),
                        widthPx = buf.int,
                        heightPx = buf.int,
                        alt = readPoolString(buf, bytes, poolStart, poolLen),
                    )
                10 ->
                    IrBlock.Math(
                        id = readPoolString(buf, bytes, poolStart, poolLen),
                        format = IrMathFormat.fromCode(buf.get().toInt() and 0xFF),
                        display = (buf.get().toInt() and 0xFF) != 0,
                        source = readPoolString(buf, bytes, poolStart, poolLen),
                    )
                11 -> {
                    val id = readPoolString(buf, bytes, poolStart, poolLen)
                    val label = readPoolString(buf, bytes, poolStart, poolLen)
                    val start = buf.int
                    val count = buf.int
                    IrBlock.Footnote(
                        id = id,
                        label = label,
                        inlines = sliceList(flatInlines, start, count, "footnote inlines"),
                    )
                }
                else -> error("Unknown RBIR v4 block tag: $tag")
            }
        }

    private fun decodeTypographySections(
        dictBuf: ByteBuffer,
        dictCount: Int,
        blockStyleBuf: ByteBuffer,
        blockStyleCount: Int,
        blockCount: Int,
        bytes: ByteArray,
        poolStart: Int,
        poolLen: Int,
    ): List<IrTypographyRecord> {
        val dict =
            List(dictCount) {
                val presentFlags = dictBuf.short.toInt() and 0xFFFF
                val fontWeight = dictBuf.short.toInt() and 0xFFFF
                val fontStyle = dictBuf.get().toInt() and 0xFF
                val fontSizeX100 = dictBuf.short.toInt() and 0xFFFF
                val lineHeight = readCssLength(dictBuf)
                val textAlign = IrTextAlign.fromCode(dictBuf.get().toInt() and 0xFF)
                val direction = IrWritingDirection.fromCode(dictBuf.get().toInt() and 0xFF)
                val textIndent = readCssLength(dictBuf)
                val marginTop = readCssLength(dictBuf)
                val marginBottom = readCssLength(dictBuf)
                val marginStart = readCssLength(dictBuf)
                val marginEnd = readCssLength(dictBuf)
                val textDecoration = dictBuf.get().toInt() and 0xFF
                val fontFamilyKind = IrFontFamilyKind.fromCode(dictBuf.get().toInt() and 0xFF)
                val fontFamilyName = readPoolString(dictBuf, bytes, poolStart, poolLen)
                StyleDictEntry(
                    presentFlags = presentFlags,
                    fontWeight = fontWeight,
                    fontStyle = fontStyle,
                    fontSizeX100 = fontSizeX100,
                    lineHeight = lineHeight,
                    textAlign = textAlign,
                    direction = direction,
                    textIndent = textIndent,
                    marginTop = marginTop,
                    marginBottom = marginBottom,
                    marginStart = marginStart,
                    marginEnd = marginEnd,
                    textDecoration = textDecoration,
                    fontFamilyKind = fontFamilyKind,
                    fontFamilyName = fontFamilyName,
                )
            }

        return List(blockStyleCount) {
            val blockIndex = blockStyleBuf.int
            val styleIndex = blockStyleBuf.int
            require(blockIndex in 0 until blockCount) {
                "RBIR v4 typography blockIndex $blockIndex out of bounds for $blockCount"
            }
            require(styleIndex in dict.indices) {
                "RBIR v4 typography styleIndex $styleIndex out of bounds for dict size ${dict.size}"
            }
            dict[styleIndex].toRecord(blockIndex)
        }
    }

    private fun decodeGroupsSection(
        buf: ByteBuffer,
        count: Int,
        blockCount: Int,
    ): List<IrGroupRecord> {
        val out = ArrayList<IrGroupRecord>(count)
        // groupId -> Triple(startBlock, endBlockExclusive, depth)
        val groupMeta = HashMap<Int, Triple<Int, Int, Int>>(count)
        repeat(count) {
            val groupId = buf.int
            val parentGroupId = buf.int
            val kind = IrLayoutGroupKind.fromCode(buf.get().toInt() and 0xFF) ?: error("Invalid group kind")
            val align = IrTextAlign.fromCode(buf.get().toInt() and 0xFF)
            val borderStyle =
                IrBorderStyleKind.fromCode(buf.get().toInt() and 0xFF) ?: error("Invalid border style")
            buf.get() // pad
            val startBlock = buf.int
            val endBlockExclusive = buf.int
            val captionRaw = buf.int.toLong() and 0xFFFF_FFFFL

            require(groupId > 0 && !groupMeta.containsKey(groupId)) {
                "Invalid or duplicate RBIR v4 groupId: $groupId"
            }
            require(startBlock in 0 until endBlockExclusive && endBlockExclusive <= blockCount) {
                "Invalid RBIR v4 group range [$startBlock, $endBlockExclusive) for blockCount=$blockCount"
            }
            val captionBlockIndex =
                if (captionRaw == ABSENT_INDEX_UINT) {
                    -1
                } else {
                    val c = captionRaw.toInt()
                    require(c in startBlock until endBlockExclusive) {
                        "Invalid RBIR v4 captionBlockIndex $c outside [$startBlock, $endBlockExclusive)"
                    }
                    c
                }

            val depth =
                if (parentGroupId != 0) {
                    val parent = groupMeta[parentGroupId] ?: error("Unknown RBIR v4 parentGroupId: $parentGroupId")
                    require(startBlock >= parent.first && endBlockExclusive <= parent.second) {
                        "RBIR v4 group $groupId crosses parent $parentGroupId"
                    }
                    val nextDepth = parent.third + 1
                    require(nextDepth <= MAX_GROUP_NESTING_DEPTH) {
                        "RBIR v4 group nesting depth $nextDepth exceeds $MAX_GROUP_NESTING_DEPTH"
                    }
                    nextDepth
                } else {
                    for ((otherStart, otherEnd, _) in groupMeta.values) {
                        val overlaps = startBlock < otherEnd && otherStart < endBlockExclusive
                        val nested =
                            (startBlock >= otherStart && endBlockExclusive <= otherEnd) ||
                                (otherStart >= startBlock && otherEnd <= endBlockExclusive)
                        require(!overlaps || nested) { "RBIR v4 group $groupId crosses existing group" }
                    }
                    1
                }

            val width = readCssLength(buf)
            val maxWidth = readCssLength(buf)
            val paddingTop = readCssLength(buf)
            val paddingBottom = readCssLength(buf)
            val paddingStart = readCssLength(buf)
            val paddingEnd = readCssLength(buf)
            val marginTop = readCssLength(buf)
            val marginBottom = readCssLength(buf)
            val borderWidthPxX100 = buf.short.toInt() and 0xFFFF
            buf.short // pad
            val borderColorArgb = buf.int
            val backgroundColorArgb = buf.int

            groupMeta[groupId] = Triple(startBlock, endBlockExclusive, depth)
            out +=
                IrGroupRecord(
                    groupId = groupId,
                    parentGroupId = parentGroupId,
                    kind = kind,
                    startBlock = startBlock,
                    endBlockExclusive = endBlockExclusive,
                    captionBlockIndex = captionBlockIndex,
                    align = align,
                    width = width,
                    maxWidth = maxWidth,
                    paddingTop = paddingTop,
                    paddingBottom = paddingBottom,
                    paddingStart = paddingStart,
                    paddingEnd = paddingEnd,
                    marginTop = marginTop,
                    marginBottom = marginBottom,
                    borderWidthPxX100 = borderWidthPxX100,
                    borderStyle = borderStyle,
                    borderColorArgb = borderColorArgb,
                    backgroundColorArgb = backgroundColorArgb,
                )
        }
        return out
    }

    private fun decodeImageSizesSection(
        buf: ByteBuffer,
        count: Int,
        blockCount: Int,
    ): List<IrImageSizeRecord> =
        List(count) {
            val blockIndex = buf.int
            require(blockIndex in 0 until blockCount) { "RBIR v4 image blockIndex $blockIndex out of bounds" }
            val containingGroupId = buf.int
            val width = readCssLength(buf)
            val maxWidth = readCssLength(buf)
            val height = readCssLength(buf)
            val maxHeight = readCssLength(buf)
            val aspectPolicy =
                IrImageAspectPolicy.fromCode(buf.get().toInt() and 0xFF) ?: error("Invalid image aspectPolicy")
            val hasReducible = (buf.get().toInt() and 0xFF) != 0
            val reducibleWidth = readCssLength(buf)
            IrImageSizeRecord(
                blockIndex = blockIndex,
                containingGroupId = containingGroupId,
                width = width,
                maxWidth = maxWidth,
                height = height,
                maxHeight = maxHeight,
                aspectPolicy = aspectPolicy,
                hasReducibleContentWidth = hasReducible,
                reducibleContentWidth = reducibleWidth,
            )
        }

    private fun decodeTableHeadersSection(
        buf: ByteBuffer,
        count: Int,
        blockCount: Int,
    ): List<IrTableHeaderRecord> =
        List(count) {
            val blockIndex = buf.int
            require(blockIndex in 0 until blockCount) { "RBIR v4 table blockIndex $blockIndex out of bounds" }
            val hasAnyHeader = (buf.get().toInt() and 0xFF) != 0
            val cellCount = buf.int
            require(cellCount in 0..MAX_TABLE_HEADER_CELLS) {
                "RBIR v4 table header cellCount $cellCount exceeds limit"
            }
            val cells =
                List(cellCount) {
                    val rowIndex = buf.short.toInt() and 0xFFFF
                    val colIndex = buf.short.toInt() and 0xFFFF
                    val isHeader = (buf.get().toInt() and 0xFF) != 0
                    val scope =
                        IrTableHeaderScope.fromCode(buf.get().toInt() and 0xFF)
                            ?: error("Invalid table header scope")
                    IrTableCellHeaderMeta(
                        rowIndex = rowIndex,
                        colIndex = colIndex,
                        isHeader = isHeader,
                        scope = scope,
                    )
                }
            IrTableHeaderRecord(
                blockIndex = blockIndex,
                hasAnyHeader = hasAnyHeader,
                cells = cells,
            )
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
                if (sb.length > start && inline.annotation.isNotBlank()) {
                    spans +=
                        IrTextSpan(
                            start = start,
                            end = sb.length,
                            style = IrInlineStyle(),
                            rubyAnnotation = inline.annotation,
                        )
                } else if (sb.length == start && inline.annotation.isNotBlank()) {
                    // Fallback readability when base text is empty but annotation is present.
                    sb.append(inline.annotation)
                }
                if (sb.length == start) continue
            }
            is IrInline.InlineImage -> {
                val placeholder = inline.alt.ifBlank { "\uFFFC" }
                val start = sb.length
                sb.append(placeholder)
                if (inline.resourcePath.isNotBlank() && sb.length > start) {
                    spans +=
                        IrTextSpan(
                            start = start,
                            end = sb.length,
                            style = IrInlineStyle(),
                            inlineImagePath = inline.resourcePath,
                            inlineImageAlt = inline.alt.takeIf { it.isNotBlank() },
                        )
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
