package com.linleon.reader.model

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

/** Feature bitmask constants for negotiated RBEX v1 chapter layout extensions. */
object IrLayoutFeatures {
    const val NONE: Int = 0
    const val TYPOGRAPHY: Int = 1 shl 0
    const val GROUPS: Int = 1 shl 1
    const val IMAGE_SIZE: Int = 1 shl 2
    const val TABLE_HEADERS: Int = 1 shl 3
    const val ALL: Int = TYPOGRAPHY or GROUPS or IMAGE_SIZE or TABLE_HEADERS
}

/** Bitmask flags indicating material unsupported layout features encountered on rendered elements. */
object IrUnsupportedLayoutFlags {
    const val NONE: Int = 0
    const val POSITION_ABSOLUTE_OR_FIXED: Int = 1 shl 0
    const val COMPLEX_FLOAT: Int = 1 shl 1
    const val GRID_OR_FLEX: Int = 1 shl 2
    const val MULTI_COLUMN: Int = 1 shl 3
    const val TRANSFORM: Int = 1 shl 4
    const val REMOTE_STYLESHEET: Int = 1 shl 5
    const val MATERIAL_FALLBACK_MASK: Int =
        POSITION_ABSOLUTE_OR_FIXED or GRID_OR_FLEX or MULTI_COLUMN or TRANSFORM
}

enum class IrCssLengthUnit(
    val code: Int,
) {
    ABSENT(0),
    AUTO(1),
    ZERO(2),
    PX(3),
    EM(4),
    REM(5),
    PERCENT(6),
    UNITLESS(7),
    NORMAL(8),
    ;

    companion object {
        fun fromCode(code: Int): IrCssLengthUnit? = entries.firstOrNull { it.code == code }
    }
}

data class IrCssLength(
    val unit: IrCssLengthUnit = IrCssLengthUnit.ABSENT,
    val valueX100: Int = 0,
) {
    val isPresent: Boolean get() = unit != IrCssLengthUnit.ABSENT
    val isAuto: Boolean get() = unit == IrCssLengthUnit.AUTO
    val isZero: Boolean get() = unit == IrCssLengthUnit.ZERO
    val isNormal: Boolean get() = unit == IrCssLengthUnit.NORMAL
    val floatValue: Float get() = valueX100 / 100f

    companion object {
        val ABSENT = IrCssLength(IrCssLengthUnit.ABSENT, 0)
        val AUTO = IrCssLength(IrCssLengthUnit.AUTO, 0)
        val ZERO = IrCssLength(IrCssLengthUnit.ZERO, 0)
        val NORMAL = IrCssLength(IrCssLengthUnit.NORMAL, 0)
    }
}

/** Generic CSS font-family fallback category (RBIR v4+). */
enum class IrFontFamilyKind(
    val code: Int,
) {
    INHERIT(0),
    SERIF(1),
    SANS_SERIF(2),
    MONOSPACE(3),
    CURSIVE(4),
    FANTASY(5),
    ;

    companion object {
        fun fromCode(code: Int): IrFontFamilyKind = entries.firstOrNull { it.code == code } ?: INHERIT
    }
}

object IrTypographyFlags {
    const val FONT_WEIGHT: Int = 1 shl 0
    const val FONT_STYLE: Int = 1 shl 1
    const val FONT_SIZE: Int = 1 shl 2
    const val LINE_HEIGHT: Int = 1 shl 3
    const val TEXT_ALIGN: Int = 1 shl 4
    const val DIRECTION: Int = 1 shl 5
    const val TEXT_INDENT: Int = 1 shl 6
    const val MARGIN_TOP: Int = 1 shl 7
    const val MARGIN_BOTTOM: Int = 1 shl 8
    const val MARGIN_START: Int = 1 shl 9
    const val MARGIN_END: Int = 1 shl 10
    const val TEXT_DECORATION: Int = 1 shl 11
    const val FONT_FAMILY: Int = 1 shl 12
}

data class IrTypographyRecord(
    val blockIndex: Int,
    val presentFlags: Int = 0,
    val fontWeight: Int = 400,
    val fontStyle: Int = 0,
    val fontSizeX100: Int = 100,
    val lineHeight: IrCssLength = IrCssLength.ABSENT,
    val textAlign: IrTextAlign = IrTextAlign.INHERIT,
    val direction: IrWritingDirection = IrWritingDirection.INHERIT,
    val textIndent: IrCssLength = IrCssLength.ABSENT,
    val marginTop: IrCssLength = IrCssLength.ABSENT,
    val marginBottom: IrCssLength = IrCssLength.ABSENT,
    val marginStart: IrCssLength = IrCssLength.ABSENT,
    val marginEnd: IrCssLength = IrCssLength.ABSENT,
    val textDecoration: Int = 0,
    val fontFamilyKind: IrFontFamilyKind = IrFontFamilyKind.INHERIT,
    val fontFamilyName: String = "",
) {
    fun hasFlag(flag: Int): Boolean = (presentFlags and flag) != 0
}

enum class IrLayoutGroupKind(
    val code: Int,
) {
    BOX(1),
    FIGURE(2),
    LIST_GROUP(3),
    CALLOUT(4),
    ;

    companion object {
        fun fromCode(code: Int): IrLayoutGroupKind? = entries.firstOrNull { it.code == code }
    }
}

enum class IrBorderStyleKind(
    val code: Int,
) {
    NONE(0),
    SOLID(1),
    DASHED(2),
    DOTTED(3),
    ;

    companion object {
        fun fromCode(code: Int): IrBorderStyleKind? = entries.firstOrNull { it.code == code }
    }
}

data class IrGroupRecord(
    val groupId: Int,
    val parentGroupId: Int = 0,
    val kind: IrLayoutGroupKind = IrLayoutGroupKind.BOX,
    val startBlock: Int,
    val endBlockExclusive: Int,
    val captionBlockIndex: Int = -1,
    val align: IrTextAlign = IrTextAlign.INHERIT,
    val width: IrCssLength = IrCssLength.ABSENT,
    val maxWidth: IrCssLength = IrCssLength.ABSENT,
    val paddingTop: IrCssLength = IrCssLength.ABSENT,
    val paddingBottom: IrCssLength = IrCssLength.ABSENT,
    val paddingStart: IrCssLength = IrCssLength.ABSENT,
    val paddingEnd: IrCssLength = IrCssLength.ABSENT,
    val marginTop: IrCssLength = IrCssLength.ABSENT,
    val marginBottom: IrCssLength = IrCssLength.ABSENT,
    val borderWidthPxX100: Int = 0,
    val borderStyle: IrBorderStyleKind = IrBorderStyleKind.NONE,
    val borderColorArgb: Int = 0,
    val backgroundColorArgb: Int = 0,
)

enum class IrImageAspectPolicy(
    val code: Int,
) {
    INTRINSIC(0),
    PRESERVE_WIDTH(1),
    PRESERVE_HEIGHT(2),
    CONTAIN(3),
    ;

    companion object {
        fun fromCode(code: Int): IrImageAspectPolicy? = entries.firstOrNull { it.code == code }
    }
}

data class IrImageSizeRecord(
    val blockIndex: Int,
    val containingGroupId: Int = 0,
    val width: IrCssLength = IrCssLength.ABSENT,
    val maxWidth: IrCssLength = IrCssLength.ABSENT,
    val height: IrCssLength = IrCssLength.ABSENT,
    val maxHeight: IrCssLength = IrCssLength.ABSENT,
    val aspectPolicy: IrImageAspectPolicy = IrImageAspectPolicy.INTRINSIC,
    val hasReducibleContentWidth: Boolean = false,
    val reducibleContentWidth: IrCssLength = IrCssLength.ABSENT,
)

enum class IrTableHeaderScope(
    val code: Int,
) {
    NONE(0),
    COL(1),
    ROW(2),
    COL_GROUP(3),
    ROW_GROUP(4),
    ;

    companion object {
        fun fromCode(code: Int): IrTableHeaderScope? = entries.firstOrNull { it.code == code }
    }
}

data class IrTableCellHeaderMeta(
    val rowIndex: Int,
    val colIndex: Int,
    val isHeader: Boolean,
    val scope: IrTableHeaderScope = IrTableHeaderScope.NONE,
)

data class IrTableHeaderRecord(
    val blockIndex: Int,
    val hasAnyHeader: Boolean,
    val cells: List<IrTableCellHeaderMeta> = emptyList(),
)

data class IrChapterLayoutExt(
    val chapterIndex: Int,
    val blockCount: Int,
    val baselineFingerprint: Long,
    val emittedFeatures: Int,
    val unsupportedLayoutFlags: Int,
    val typography: List<IrTypographyRecord> = emptyList(),
    val groups: List<IrGroupRecord> = emptyList(),
    val imageSizes: List<IrImageSizeRecord> = emptyList(),
    val tableHeaders: List<IrTableHeaderRecord> = emptyList(),
)

/**
 * Computes the exact 64-bit FNV-1a baseline fingerprint matching Rust
 * `reader_ir::compute_chapter_baseline_fingerprint`.
 */
fun computeChapterBaselineFingerprint(chapter: BookIrChapter): Long {
    val fnvPrime = 0x100000001b3L
    var h = -3750763034362895579L // 0xcbf29ce484222325uL

    fun mixByte(b: Int) {
        h = (h xor (b.toLong() and 0xFFL)) * fnvPrime
    }

    fun mixBytes(bytes: ByteArray) {
        for (b in bytes) {
            h = (h xor (b.toLong() and 0xFFL)) * fnvPrime
        }
    }

    fun mixU32(v: Int) {
        mixByte(v and 0xFF)
        mixByte((v ushr 8) and 0xFF)
        mixByte((v ushr 16) and 0xFF)
        mixByte((v ushr 24) and 0xFF)
    }

    mixU32(chapter.chapterIndex)
    mixU32(chapter.blocks.size)
    for (block in chapter.blocks) {
        when (block) {
            is IrBlock.Heading -> {
                mixByte(1)
                mixByte(block.level)
                mixBytes(block.id.toByteArray(StandardCharsets.UTF_8))
                mixU32(block.inlines.size)
            }
            is IrBlock.Paragraph -> {
                mixByte(2)
                mixBytes(block.id.toByteArray(StandardCharsets.UTF_8))
                mixU32(block.inlines.size)
            }
            is IrBlock.BlockQuote -> {
                mixByte(3)
                mixBytes(block.id.toByteArray(StandardCharsets.UTF_8))
                mixU32(block.inlines.size)
            }
            is IrBlock.ListItem -> {
                mixByte(4)
                mixByte(block.depth)
                mixBytes(block.id.toByteArray(StandardCharsets.UTF_8))
                mixU32(block.inlines.size)
            }
            is IrBlock.CodeBlock -> {
                mixByte(5)
                mixBytes(block.id.toByteArray(StandardCharsets.UTF_8))
                mixU32(block.code.toByteArray(StandardCharsets.UTF_8).size)
            }
            is IrBlock.Image -> {
                mixByte(6)
                mixBytes(block.id.toByteArray(StandardCharsets.UTF_8))
                mixBytes(block.resourcePath.toByteArray(StandardCharsets.UTF_8))
            }
            is IrBlock.Table -> {
                mixByte(7)
                mixBytes(block.id.toByteArray(StandardCharsets.UTF_8))
                mixU32(block.rows.size)
                for (r in block.rows) {
                    mixU32(r.cells.size)
                }
            }
            IrBlock.ThematicBreak -> mixByte(8)
            IrBlock.PageBreak -> mixByte(9)
            is IrBlock.Svg -> {
                mixByte(10)
                mixBytes(block.id.toByteArray(StandardCharsets.UTF_8))
                mixU32(block.svgXml.toByteArray(StandardCharsets.UTF_8).size)
            }
            is IrBlock.Math -> {
                mixByte(11)
                mixBytes(block.id.toByteArray(StandardCharsets.UTF_8))
                mixU32(block.source.toByteArray(StandardCharsets.UTF_8).size)
            }
            is IrBlock.Footnote -> {
                mixByte(12)
                mixBytes(block.id.toByteArray(StandardCharsets.UTF_8))
                mixU32(block.inlines.size)
            }
        }
    }
    return h
}

/**
 * Bounded little-endian decoder for separately framed `RBEX` v1 chapter layout extensions
 * matching Rust `reader-ir/src/layout_codec.rs`.
 */
object BookIrLayoutCodec {
    private val MAGIC = byteArrayOf('R'.code.toByte(), 'B'.code.toByte(), 'E'.code.toByte(), 'X'.code.toByte())
    private const val SUPPORTED_MAJOR_VERSION = 1
    private const val RECORD_TYPOGRAPHY = 1
    private const val RECORD_GROUP = 2
    private const val RECORD_IMAGE_SIZE = 3
    private const val RECORD_TABLE_HEADERS = 4
    private const val MAX_RECORDS = 65_536
    private const val MAX_RECORD_PAYLOAD_BYTES = 256 * 1024
    private const val MAX_TABLE_HEADER_CELLS = 4_096
    private const val HEADER_BYTES = 36

    fun decode(bytes: ByteArray): Result<IrChapterLayoutExt> =
        runCatching {
            require(bytes.size >= HEADER_BYTES) { "RBEX payload too short: ${bytes.size}" }
            val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            for (b in MAGIC) {
                require(buf.get() == b) { "Invalid RBEX magic" }
            }
            val major = buf.short.toInt() and 0xFFFF
            buf.short // minor version (forward-compatible)
            require(major == SUPPORTED_MAJOR_VERSION) { "Unsupported RBEX major version: $major" }
            val chapterIndex = buf.int
            val blockCount = buf.int
            require(blockCount >= 0) { "Negative RBEX blockCount" }
            val baselineFingerprint = buf.long
            val emittedFeatures = buf.int
            val unsupportedFlags = buf.int
            val recordCount = buf.int
            require(recordCount in 0..MAX_RECORDS) { "RBEX recordCount out of bounds: $recordCount" }

            val typography = mutableListOf<IrTypographyRecord>()
            val groups = mutableListOf<IrGroupRecord>()
            val imageSizes = mutableListOf<IrImageSizeRecord>()
            val tableHeaders = mutableListOf<IrTableHeaderRecord>()
            val groupRanges = HashMap<Int, Pair<Int, Int>>()

            repeat(recordCount) {
                require(buf.remaining() >= 6) { "Truncated RBEX record header" }
                val recType = buf.short.toInt() and 0xFFFF
                val payloadLen = buf.int
                require(payloadLen in 0..MAX_RECORD_PAYLOAD_BYTES && payloadLen <= buf.remaining()) {
                    "Invalid RBEX record payloadLen: $payloadLen"
                }
                val startPos = buf.position()
                val recBuf = buf.slice().order(ByteOrder.LITTLE_ENDIAN).apply { limit(payloadLen) }
                buf.position(startPos + payloadLen)

                when (recType) {
                    RECORD_TYPOGRAPHY -> typography += decodeTypography(recBuf, blockCount)
                    RECORD_GROUP -> {
                        val grp = decodeGroup(recBuf, blockCount, groupRanges)
                        groupRanges[grp.groupId] = grp.startBlock to grp.endBlockExclusive
                        groups += grp
                    }
                    RECORD_IMAGE_SIZE -> imageSizes += decodeImageSize(recBuf, blockCount)
                    RECORD_TABLE_HEADERS -> tableHeaders += decodeTableHeaders(recBuf, blockCount)
                    else -> {
                        // Unknown optional record: safely skipped via length prefix.
                    }
                }
            }

            IrChapterLayoutExt(
                chapterIndex = chapterIndex,
                blockCount = blockCount,
                baselineFingerprint = baselineFingerprint,
                emittedFeatures = emittedFeatures,
                unsupportedLayoutFlags = unsupportedFlags,
                typography = typography,
                groups = groups,
                imageSizes = imageSizes,
                tableHeaders = tableHeaders,
            )
        }

    private fun readCssLength(buf: ByteBuffer): IrCssLength {
        require(buf.remaining() >= 5) { "Truncated CssLength" }
        val unitCode = buf.get().toInt() and 0xFF
        val unit = IrCssLengthUnit.fromCode(unitCode) ?: error("Invalid CssLengthUnit: $unitCode")
        val valueX100 = buf.int.coerceIn(-100_000, 100_000)
        return IrCssLength(unit = unit, valueX100 = valueX100)
    }

    private fun decodeTypography(
        buf: ByteBuffer,
        blockCount: Int,
    ): IrTypographyRecord {
        val blockIndex = buf.int
        require(blockIndex in 0 until blockCount) { "Typography blockIndex out of bounds: $blockIndex" }
        val presentFlags = buf.short.toInt() and 0xFFFF
        val fontWeight = buf.short.toInt() and 0xFFFF
        val fontStyle = buf.get().toInt() and 0xFF
        val fontSizeX100 = buf.short.toInt() and 0xFFFF
        val lineHeight = readCssLength(buf)
        val textAlign = IrTextAlign.fromCode(buf.get().toInt() and 0xFF)
        val direction = IrWritingDirection.fromCode(buf.get().toInt() and 0xFF)
        val textIndent = readCssLength(buf)
        val marginTop = readCssLength(buf)
        val marginBottom = readCssLength(buf)
        val marginStart = readCssLength(buf)
        val marginEnd = readCssLength(buf)
        val textDecoration = buf.get().toInt() and 0xFF
        return IrTypographyRecord(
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
        )
    }

    private fun decodeGroup(
        buf: ByteBuffer,
        blockCount: Int,
        groupRanges: Map<Int, Pair<Int, Int>>,
    ): IrGroupRecord {
        val groupId = buf.int
        val parentGroupId = buf.int
        val kindCode = buf.get().toInt() and 0xFF
        val kind = IrLayoutGroupKind.fromCode(kindCode) ?: error("Invalid group kind: $kindCode")
        val startBlock = buf.int
        val endBlockExclusive = buf.int
        val captionBlockIndex = buf.int
        require(groupId > 0 && !groupRanges.containsKey(groupId)) { "Invalid or duplicate groupId: $groupId" }
        require(startBlock in 0 until endBlockExclusive && endBlockExclusive <= blockCount) {
            "Invalid group range [$startBlock, $endBlockExclusive) for blockCount=$blockCount"
        }
        if (captionBlockIndex >= 0) {
            require(captionBlockIndex in startBlock until endBlockExclusive) {
                "Invalid captionBlockIndex $captionBlockIndex outside [$startBlock, $endBlockExclusive)"
            }
        }
        if (parentGroupId != 0) {
            val parentRange = groupRanges[parentGroupId] ?: error("Unknown parentGroupId: $parentGroupId")
            require(startBlock >= parentRange.first && endBlockExclusive <= parentRange.second) {
                "Group $groupId crosses parent $parentGroupId"
            }
        } else {
            for ((otherStart, otherEnd) in groupRanges.values) {
                val overlaps = startBlock < otherEnd && otherStart < endBlockExclusive
                val nested =
                    (startBlock >= otherStart && endBlockExclusive <= otherEnd) ||
                        (otherStart >= startBlock && otherEnd <= endBlockExclusive)
                require(!overlaps || nested) { "Group $groupId crosses existing group" }
            }
        }
        val align = IrTextAlign.fromCode(buf.get().toInt() and 0xFF)
        val width = readCssLength(buf)
        val maxWidth = readCssLength(buf)
        val paddingTop = readCssLength(buf)
        val paddingBottom = readCssLength(buf)
        val paddingStart = readCssLength(buf)
        val paddingEnd = readCssLength(buf)
        val marginTop = readCssLength(buf)
        val marginBottom = readCssLength(buf)
        val borderWidthPxX100 = buf.short.toInt() and 0xFFFF
        val borderStyleCode = buf.get().toInt() and 0xFF
        val borderStyle = IrBorderStyleKind.fromCode(borderStyleCode) ?: error("Invalid borderStyle: $borderStyleCode")
        val borderColorArgb = buf.int
        val backgroundColorArgb = buf.int
        return IrGroupRecord(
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

    private fun decodeImageSize(
        buf: ByteBuffer,
        blockCount: Int,
    ): IrImageSizeRecord {
        val blockIndex = buf.int
        require(blockIndex in 0 until blockCount) { "ImageSize blockIndex out of bounds: $blockIndex" }
        val containingGroupId = buf.int
        val width = readCssLength(buf)
        val maxWidth = readCssLength(buf)
        val height = readCssLength(buf)
        val maxHeight = readCssLength(buf)
        val aspectCode = buf.get().toInt() and 0xFF
        val aspectPolicy = IrImageAspectPolicy.fromCode(aspectCode) ?: error("Invalid aspectPolicy: $aspectCode")
        val hasReducible = (buf.get().toInt() and 0xFF) != 0
        val reducibleWidth = readCssLength(buf)
        return IrImageSizeRecord(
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

    private fun decodeTableHeaders(
        buf: ByteBuffer,
        blockCount: Int,
    ): IrTableHeaderRecord {
        val blockIndex = buf.int
        require(blockIndex in 0 until blockCount) { "TableHeader blockIndex out of bounds: $blockIndex" }
        val hasAnyHeader = (buf.get().toInt() and 0xFF) != 0
        val cellCount = buf.int
        require(cellCount in 0..MAX_TABLE_HEADER_CELLS) { "TableHeader cellCount out of bounds: $cellCount" }
        val cells =
            List(cellCount) {
                val rowIndex = buf.short.toInt() and 0xFFFF
                val colIndex = buf.short.toInt() and 0xFFFF
                val isHeader = (buf.get().toInt() and 0xFF) != 0
                val scopeCode = buf.get().toInt() and 0xFF
                val scope = IrTableHeaderScope.fromCode(scopeCode) ?: error("Invalid scope: $scopeCode")
                IrTableCellHeaderMeta(
                    rowIndex = rowIndex,
                    colIndex = colIndex,
                    isHeader = isHeader,
                    scope = scope,
                )
            }
        return IrTableHeaderRecord(
            blockIndex = blockIndex,
            hasAnyHeader = hasAnyHeader,
            cells = cells,
        )
    }
}
