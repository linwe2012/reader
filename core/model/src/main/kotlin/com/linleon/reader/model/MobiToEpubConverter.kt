package com.linleon.reader.model

import java.io.File
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Extracted metadata returned by [MobiToEpubConverter]. */
data class MobiMetadata(
    val title: String,
    val author: String?,
    val language: String,
    val encoding: String,
    val isKf8: Boolean,
    val coverBytes: ByteArray?,
    val coverMimeType: String?,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is MobiMetadata) return false
        return title == other.title &&
            author == other.author &&
            language == other.language &&
            encoding == other.encoding &&
            isKf8 == other.isKf8 &&
            coverBytes.contentEquals(other.coverBytes) &&
            coverMimeType == other.coverMimeType
    }

    override fun hashCode(): Int {
        var result = title.hashCode()
        result = 31 * result + (author?.hashCode() ?: 0)
        result = 31 * result + language.hashCode()
        result = 31 * result + encoding.hashCode()
        result = 31 * result + isKf8.hashCode()
        result = 31 * result + (coverBytes?.contentHashCode() ?: 0)
        result = 31 * result + (coverMimeType?.hashCode() ?: 0)
        return result
    }
}

/**
 * Pure-Kotlin, zero-dependency converter that parses DRM-free MOBI and AZW3/KF8 (PalmDB/PalmDOC)
 * files and packages them into valid UTF-8 EPUB 3 archives for Readium playback.
 */
object MobiToEpubConverter {
    private const val PALMDB_HEADER_SIZE = 78
    private const val PALMDB_NAME_LENGTH = 32
    private const val PALMDB_RECORD_COUNT_OFFSET = 76
    private const val PALMDB_RECORD_ENTRY_SIZE = 8

    private const val PALMDOC_HEADER_SIZE = 16
    private const val PALMDOC_TEXT_LENGTH_OFFSET = 4
    private const val PALMDOC_TEXT_RECORD_COUNT_OFFSET = 8
    private const val PALMDOC_ENCRYPTION_OFFSET = 12

    private const val COMPRESSION_NONE = 1
    private const val COMPRESSION_PALMDOC = 2
    private const val COMPRESSION_HUFF_CDIC = 17_480

    private const val MOBI_MAGIC_OFFSET = 16
    private const val MOBI_HEADER_LENGTH_OFFSET = 20
    private const val MOBI_ENCODING_OFFSET = 28
    private const val MOBI_FILE_VERSION_OFFSET = 36
    private const val MOBI_FULL_NAME_OFFSET_POS = 84
    private const val MOBI_FULL_NAME_LENGTH_POS = 88
    private const val MOBI_LOCALE_OFFSET = 92
    private const val MOBI_FIRST_IMAGE_INDEX_OFFSET = 108
    private const val MOBI_EXTH_FLAGS_OFFSET = 128
    private const val MOBI_EXTRA_DATA_FLAGS_OFFSET = 242
    private const val MIN_HEADER_LEN_FOR_EXTRA_FLAGS = 228

    private const val MOBI_MIN_ENCODING_END = 32
    private const val MOBI_MIN_VERSION_END = 40
    private const val MOBI_MIN_FULL_NAME_END = 92
    private const val MOBI_MIN_LOCALE_END = 96
    private const val MOBI_MIN_FIRST_IMAGE_END = 112
    private const val MOBI_MIN_EXTH_FLAGS_END = 132

    private const val EXTH_PRESENT_FLAG = 0x40
    private const val EXTH_HEADER_MIN_SIZE = 12
    private const val EXTH_RECORD_HEADER_SIZE = 8
    private const val EXTH_TYPE_AUTHOR = 100
    private const val EXTH_TYPE_KF8_BOUNDARY = 121
    private const val EXTH_TYPE_COVER_OFFSET = 201
    private const val EXTH_TYPE_UPDATED_TITLE = 503
    private const val EXTH_TYPE_LANGUAGE = 524

    private const val ENCODING_UTF8 = 65_001
    private const val ENCODING_CP1252 = 1_252
    private const val ENCODING_GBK = 936
    private const val KF8_MIN_FILE_VERSION = 8
    private const val NO_INDEX = 0xFFFFFFFFL

    private const val BYTE_MASK = 0xFF
    private const val HIGH_BYTE_MASK = 0xFFFF
    private const val SHIFT_8 = 8
    private const val SHIFT_16 = 16
    private const val SHIFT_24 = 24
    private const val LANG_ID_MASK = 0xFFL

    private const val LZ_LITERAL_MAX = 0x7F
    private const val LZ_LITERAL_RUN_MIN = 0x01
    private const val LZ_LITERAL_RUN_MAX = 0x08
    private const val LZ_BACKREF_MIN = 0x80
    private const val LZ_BACKREF_MAX = 0xBF
    private const val LZ_SPACE_BYTE = 0x20
    private const val LZ_SPACE_XOR = 0x80
    private const val LZ_DIST_SHIFT = 3
    private const val LZ_DIST_MASK = 0x07FF
    private const val LZ_LEN_MASK = 0x07
    private const val LZ_LEN_BASE = 3
    private const val LZ_INITIAL_CAPACITY = 4_096
    private const val LZ_MAX_INITIAL_CAPACITY = 1_048_576

    private const val VLI_DATA_MASK = 0x7F
    private const val VLI_STOP_BIT = 0x80
    private const val VLI_SHIFT_STEP = 7
    private const val VLI_MAX_SHIFT = 28
    private const val MULTIBYTE_OVERLAP_MASK = 0x03
    private const val EXTRA_DATA_MAX_BIT = 15

    private const val MAX_CHUNK_CHARS = 80_000
    private const val MAX_CHAPTER_TITLE_CHARS = 80
    private const val CJK_THRESHOLD_CODE = 0x4E00
    private const val BASE_32_RADIX = 32
    private const val MIN_COVER_HEADER_BYTES = 12
    private const val BYTE_HEADER_PNG_LEN = 8
    private const val BYTE_HEADER_JPEG_LEN = 3
    private const val BYTE_HEADER_GIF_LEN = 4
    private const val MIN_UINT32_BYTES = 4
    private const val MIN_PARAGRAPH_SPLIT_RATIO = 2
    private const val XML_TAB = 0x09
    private const val XML_LF = 0x0A
    private const val XML_CR = 0x0D
    private const val XML_SPACE = 0x20
    private const val XML_BMP_MAX = 0xD7FF
    private const val XML_PRIVATE_MIN = 0xE000
    private const val XML_BMP_END = 0xFFFD
    private const val XML_SUPPLEMENTARY_MIN = 0x10000
    private const val XML_MAX_CODEPOINT = 0x10FFFF
    private const val HEX_RADIX = 16
    private const val DECIMAL_RADIX = 10
    private const val CHAPTER_PAD_WIDTH = 4
    private const val SVG_TITLE_MAX = 32
    private const val SVG_AUTHOR_MAX = 24
    private const val ESCAPE_EXTRA_CAPACITY = 16
    private const val MAX_ENTITY_SCAN = 12
    private const val MIN_BUFFER_GROWTH = 2

    private const val JPEG_B0 = 0xFF
    private const val JPEG_B1 = 0xD8
    private const val JPEG_B2 = 0xFF
    private const val PNG_B0 = 0x89
    private const val PNG_B1 = 0x50
    private const val PNG_B2 = 0x4E
    private const val PNG_B3 = 0x47
    private const val PNG_B4 = 0x0D
    private const val PNG_B5 = 0x0A
    private const val PNG_B6 = 0x1A
    private const val PNG_B7 = 0x0A
    private const val GIF_B0 = 0x47
    private const val GIF_B1 = 0x49
    private const val GIF_B2 = 0x46
    private const val GIF_B3 = 0x38
    private const val WEBP_RIFF_START = 0
    private const val WEBP_TAG_START = 8

    private const val LANG_ZH = 0x04
    private const val LANG_DE = 0x07
    private const val LANG_EN = 0x09
    private const val LANG_ES = 0x0A
    private const val LANG_FR = 0x0C
    private const val LANG_IT = 0x10
    private const val LANG_JA = 0x11
    private const val LANG_KO = 0x12
    private const val LANG_PT = 0x16
    private const val LANG_RU = 0x19

    private val PAGEBREAK_REGEX =
        Regex("<(?:mbp:)?pagebreak\\b[^>]*>", RegexOption.IGNORE_CASE)
    private val BODY_SECTION_REGEX =
        Regex("<body\\b[^>]*>(.*?)</body>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val SCRIPT_STYLE_HEAD_REGEX =
        Regex(
            "<(script|style|head)\\b[^>]*>.*?</\\1\\s*>",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        )
    private val COMMENT_REGEX = Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL)
    private val PROLOG_REGEX = Regex("<!DOCTYPE[^>]*>|<\\?xml[^?]*\\?>", RegexOption.IGNORE_CASE)
    private val HEADING_REGEX =
        Regex("<(h[1-3])\\b[^>]*>(.*?)</\\1\\s*>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val TAG_STRIP_REGEX = Regex("<[^>]+>")
    private val WHITESPACE_RUN_REGEX = Regex("\\s+")
    private val PARAGRAPH_BREAK_REGEX =
        Regex("</(?:p|div|h[1-6]|li|blockquote)\\s*>|<br\\s*/?>|\\r?\\n\\s*\\r?\\n", RegexOption.IGNORE_CASE)
    private val VOID_TAGS =
        setOf(
            "area",
            "base",
            "br",
            "col",
            "embed",
            "hr",
            "img",
            "input",
            "link",
            "meta",
            "param",
            "source",
            "track",
            "wbr",
        )
    private val AUTO_CLOSE_SAME_TAGS = setOf("p", "li", "dt", "dd")
    private val ALLOWED_ATTRS =
        setOf(
            "id",
            "class",
            "src",
            "alt",
            "href",
            "title",
            "colspan",
            "rowspan",
            "width",
            "height",
            "align",
            "lang",
            "xml:lang",
        )
    private val HTML_ENTITIES =
        mapOf(
            "amp" to "&",
            "lt" to "<",
            "gt" to ">",
            "quot" to "\"",
            "apos" to "'",
            "nbsp" to "\u00A0",
            "copy" to "\u00A9",
            "reg" to "\u00AE",
            "trade" to "\u2122",
            "mdash" to "\u2014",
            "ndash" to "\u2013",
            "hellip" to "\u2026",
            "ldquo" to "\u201C",
            "rdquo" to "\u201D",
            "lsquo" to "\u2018",
            "rsquo" to "\u2019",
            "times" to "\u00D7",
            "divide" to "\u00F7",
            "middot" to "\u00B7",
            "deg" to "\u00B0",
            "bull" to "\u2022",
            "laquo" to "\u00AB",
            "raquo" to "\u00BB",
            "iexcl" to "\u00A1",
            "iquest" to "\u00BF",
            "euro" to "\u20AC",
            "pound" to "\u00A3",
            "yen" to "\u00A5",
            "cent" to "\u00A2",
            "sect" to "\u00A7",
            "para" to "\u00B6",
            "plusmn" to "\u00B1",
            "frac12" to "\u00BD",
            "frac14" to "\u00BC",
            "frac34" to "\u00BE",
            "shy" to "\u00AD",
            "ensp" to "\u2002",
            "emsp" to "\u2003",
            "thinsp" to "\u2009",
            "zwnj" to "\u200C",
            "zwj" to "\u200D",
            "lrm" to "\u200E",
            "rlm" to "\u200F",
        )

    /** Extracts metadata and cover image bytes from [sourceFile] without decompressing body text. */
    fun extractMetadata(sourceFile: File): Result<MobiMetadata> =
        runCatching {
            val bytes = readValidatedBytes(sourceFile)
            val parsed = parseBook(bytes, sourceFile.nameWithoutExtension)
            val cover = resolveCoverImage(parsed)
            buildMetadata(parsed, cover, decodedTextSample = null)
        }

    /** Converts DRM-free MOBI/AZW3 [sourceFile] into a valid EPUB 3 archive at [outputFile]. */
    fun convertToEpub(
        sourceFile: File,
        outputFile: File,
        fallbackTitle: String = sourceFile.nameWithoutExtension,
    ): Result<MobiMetadata> =
        runCatching {
            val bytes = readValidatedBytes(sourceFile)
            val parsed = parseBook(bytes, fallbackTitle)
            val rawHtml = stripXmlControlChars(decompressText(parsed))
            val images = extractImages(parsed)
            val coverImage = parsed.coverOffset?.let { offset -> images[offset + 1] }
            val coverPair = coverImage?.let { it.bytes to it.mimeType }
            val metadata = buildMetadata(parsed, coverPair, decodedTextSample = rawHtml)
            val chapters = buildChapters(rawHtml, metadata.title, images)

            writeEpubAtomically(
                outputFile = outputFile,
                metadata = metadata,
                images = images,
                coverImage = coverImage,
                chapters = chapters,
            )
            metadata
        }

    private fun readValidatedBytes(sourceFile: File): ByteArray {
        require(sourceFile.exists() && sourceFile.isFile) {
            "MOBI/AZW3 file does not exist: ${sourceFile.path}"
        }
        val bytes = sourceFile.readBytes()
        require(bytes.size >= PALMDB_HEADER_SIZE) {
            "File is truncated or not a valid PalmDB MOBI/AZW3 file"
        }
        return bytes
    }

    private fun parseBook(
        bytes: ByteArray,
        fallbackTitle: String,
    ): ParsedMobiBook {
        val dbName = readDatabaseName(bytes)
        val records = parsePalmDbRecords(bytes)
        val primary = parseMobiHeader(records, headerIndex = 0)
        val active = resolveKf8Header(records, primary) ?: primary
        val title =
            active.updatedTitle
                ?: active.fullName
                ?: primary.updatedTitle
                ?: primary.fullName
                ?: dbName
                ?: fallbackTitle.trim().ifBlank { "Untitled" }
        val author = active.author ?: primary.author
        val language = active.language ?: primary.language ?: langIdToCode(active.locale ?: primary.locale)
        val coverOffset = active.coverOffset ?: primary.coverOffset
        val firstImageIndex =
            active.firstImageIndex?.takeIf { it in 0 until records.size }
                ?: primary.firstImageIndex?.takeIf { it in 0 until records.size }
        return ParsedMobiBook(
            records = records,
            active = active,
            title = title,
            author = author,
            languageHint = language,
            coverOffset = coverOffset,
            firstImageIndex = firstImageIndex,
        )
    }

    private fun readDatabaseName(bytes: ByteArray): String? {
        var end = 0
        while (end < PALMDB_NAME_LENGTH && end < bytes.size && bytes[end] != 0.toByte()) {
            end += 1
        }
        if (end == 0) return null
        return String(bytes, 0, end, StandardCharsets.ISO_8859_1)
            .replace('_', ' ')
            .trim()
            .takeIf { it.isNotEmpty() }
    }

    private fun parsePalmDbRecords(bytes: ByteArray): List<ByteArray> {
        val recordCount = readUInt16BE(bytes, PALMDB_RECORD_COUNT_OFFSET)
        require(recordCount >= 1) { "PalmDB contains no records" }
        val tableEnd = PALMDB_HEADER_SIZE.toLong() + recordCount.toLong() * PALMDB_RECORD_ENTRY_SIZE
        require(tableEnd <= bytes.size.toLong()) { "PalmDB record table is truncated" }

        val offsets = LongArray(recordCount)
        for (i in 0 until recordCount) {
            val entryOffset = PALMDB_HEADER_SIZE + i * PALMDB_RECORD_ENTRY_SIZE
            offsets[i] = readUInt32BE(bytes, entryOffset)
        }

        val fileLen = bytes.size.toLong()
        return List(recordCount) { i ->
            val start = offsets[i]
            val end = if (i + 1 < recordCount) offsets[i + 1] else fileLen
            require(start in 0L..fileLen && end in start..fileLen) {
                "PalmDB record $i has invalid byte bounds ($start..$end, file size $fileLen)"
            }
            bytes.copyOfRange(start.toInt(), end.toInt())
        }
    }

    private fun resolveKf8Header(
        records: List<ByteArray>,
        primary: MobiHeader,
    ): MobiHeader? {
        val boundary = primary.kf8Boundary ?: return null
        if (boundary <= 0 || boundary >= records.size) return null
        val isBoundaryMarker = readAscii(records[boundary], 0, records[boundary].size).trim() == "BOUNDARY"
        val candidateIndex = if (isBoundaryMarker) boundary + 1 else boundary
        if (candidateIndex >= records.size) return null
        val candidateRecord = records[candidateIndex]
        val hasMobiMagic =
            candidateRecord.size >= MOBI_HEADER_LENGTH_OFFSET &&
                readAscii(candidateRecord, MOBI_MAGIC_OFFSET, 4) == "MOBI"
        if (!hasMobiMagic) return null
        val kf8 = parseMobiHeader(records, candidateIndex)
        return kf8.takeIf { it.fileVersion >= KF8_MIN_FILE_VERSION }
    }

    private fun parseMobiHeader(
        records: List<ByteArray>,
        headerIndex: Int,
    ): MobiHeader {
        val rec = records[headerIndex]
        require(rec.size >= PALMDOC_HEADER_SIZE) { "PalmDOC header record $headerIndex is truncated" }

        val compression = readUInt16BE(rec, 0)
        validateCompression(compression)

        val encryptionType = readUInt16BE(rec, PALMDOC_ENCRYPTION_OFFSET)
        require(encryptionType == 0) {
            "DRM-protected MOBI/AZW3 books are not supported (encryption type $encryptionType)"
        }

        val textLength = readUInt32BE(rec, PALMDOC_TEXT_LENGTH_OFFSET)
        val textRecordCount = readUInt16BE(rec, PALMDOC_TEXT_RECORD_COUNT_OFFSET)
        require(headerIndex + 1 + textRecordCount <= records.size) {
            "MOBI text record range exceeds PalmDB record count"
        }

        val hasMobi =
            rec.size >= MOBI_HEADER_LENGTH_OFFSET &&
                readAscii(rec, MOBI_MAGIC_OFFSET, 4) == "MOBI"
        if (!hasMobi) {
            return MobiHeader(
                headerIndex = headerIndex,
                compression = compression,
                textLength = textLength,
                textRecordCount = textRecordCount,
                charset = StandardCharsets.UTF_8,
                encodingName = "UTF-8",
                fileVersion = 0,
                fullName = null,
                locale = null,
                firstImageIndex = null,
                extraDataFlags = 0,
                exth = ExthFields.EMPTY,
            )
        }

        val mobiHeaderLength = readUInt32BE(rec, MOBI_HEADER_LENGTH_OFFSET)
        val headerEnd = (MOBI_MAGIC_OFFSET.toLong() + mobiHeaderLength).coerceAtMost(rec.size.toLong()).toInt()
        return parseMobiHeaderFields(
            rec = rec,
            headerIndex = headerIndex,
            compression = compression,
            textLength = textLength,
            textRecordCount = textRecordCount,
            mobiHeaderLength = mobiHeaderLength,
            headerEnd = headerEnd,
        )
    }

    private fun parseMobiHeaderFields(
        rec: ByteArray,
        headerIndex: Int,
        compression: Int,
        textLength: Long,
        textRecordCount: Int,
        mobiHeaderLength: Long,
        headerEnd: Int,
    ): MobiHeader {
        val encodingCode =
            if (headerEnd >= MOBI_MIN_ENCODING_END) {
                readUInt32BE(rec, MOBI_ENCODING_OFFSET)
            } else {
                ENCODING_CP1252.toLong()
            }
        val (charset, encodingName) = resolveCharset(encodingCode)
        val fileVersion =
            if (headerEnd >= MOBI_MIN_VERSION_END) {
                readUInt32BE(rec, MOBI_FILE_VERSION_OFFSET).toInt()
            } else {
                0
            }
        val fullName = readFullName(rec, headerEnd, charset)
        val locale = if (headerEnd >= MOBI_MIN_LOCALE_END) readUInt32BE(rec, MOBI_LOCALE_OFFSET) else null
        val firstImageIndex = readOptionalIndex(rec, headerEnd, MOBI_MIN_FIRST_IMAGE_END, MOBI_FIRST_IMAGE_INDEX_OFFSET)
        val exthFlags =
            if (headerEnd >= MOBI_MIN_EXTH_FLAGS_END) {
                readUInt32BE(rec, MOBI_EXTH_FLAGS_OFFSET).toInt()
            } else {
                0
            }
        val extraDataFlags =
            if (mobiHeaderLength >= MIN_HEADER_LEN_FOR_EXTRA_FLAGS &&
                headerEnd >= MOBI_EXTRA_DATA_FLAGS_OFFSET + 2
            ) {
                readUInt16BE(rec, MOBI_EXTRA_DATA_FLAGS_OFFSET)
            } else {
                0
            }
        val exth =
            if ((exthFlags and EXTH_PRESENT_FLAG) != 0) {
                parseExthHeader(rec, headerEnd, charset)
            } else {
                ExthFields.EMPTY
            }

        return MobiHeader(
            headerIndex = headerIndex,
            compression = compression,
            textLength = textLength,
            textRecordCount = textRecordCount,
            charset = charset,
            encodingName = encodingName,
            fileVersion = fileVersion,
            fullName = fullName,
            locale = locale,
            firstImageIndex = firstImageIndex,
            extraDataFlags = extraDataFlags,
            exth = exth,
        )
    }

    private fun validateCompression(compression: Int) {
        when (compression) {
            COMPRESSION_NONE, COMPRESSION_PALMDOC -> Unit
            COMPRESSION_HUFF_CDIC ->
                throw IllegalArgumentException("HUFF/CDIC compression is not supported")
            else ->
                throw IllegalArgumentException("Unsupported PalmDOC compression type: $compression")
        }
    }

    private fun readFullName(
        rec: ByteArray,
        headerEnd: Int,
        charset: Charset,
    ): String? {
        if (headerEnd < MOBI_MIN_FULL_NAME_END) return null
        val offset = readUInt32BE(rec, MOBI_FULL_NAME_OFFSET_POS)
        val length = readUInt32BE(rec, MOBI_FULL_NAME_LENGTH_POS)
        if (length <= 0L || offset < 0L || offset + length > rec.size.toLong()) return null
        return decodeCleanString(rec, offset.toInt(), (offset + length).toInt(), charset)
    }

    private fun readOptionalIndex(
        rec: ByteArray,
        headerEnd: Int,
        minEnd: Int,
        offset: Int,
    ): Int? {
        if (headerEnd < minEnd) return null
        val raw = readUInt32BE(rec, offset)
        return if (raw == NO_INDEX || raw > Int.MAX_VALUE.toLong()) null else raw.toInt()
    }

    private fun parseExthHeader(
        rec: ByteArray,
        exthOffset: Int,
        charset: Charset,
    ): ExthFields {
        if (exthOffset + EXTH_HEADER_MIN_SIZE > rec.size) return ExthFields.EMPTY
        if (readAscii(rec, exthOffset, 4) != "EXTH") return ExthFields.EMPTY
        val headerLength = readUInt32BE(rec, exthOffset + 4)
        val recordCount = readUInt32BE(rec, exthOffset + 8)
        val exthEnd = (exthOffset.toLong() + headerLength).coerceAtMost(rec.size.toLong()).toInt()
        var cursor = exthOffset + EXTH_HEADER_MIN_SIZE

        val authors = mutableListOf<String>()
        var updatedTitle: String? = null
        var language: String? = null
        var coverOffset: Int? = null
        var kf8Boundary: Int? = null

        var i = 0L
        while (i < recordCount && cursor + EXTH_RECORD_HEADER_SIZE <= exthEnd) {
            val type = readUInt32BE(rec, cursor).toInt()
            val length = readUInt32BE(rec, cursor + 4)
            if (length < EXTH_RECORD_HEADER_SIZE.toLong() || cursor + length > rec.size.toLong()) break
            val dataStart = cursor + EXTH_RECORD_HEADER_SIZE
            val dataEnd = (cursor + length).toInt()
            when (type) {
                EXTH_TYPE_AUTHOR ->
                    decodeCleanString(rec, dataStart, dataEnd, charset)?.let(authors::add)
                EXTH_TYPE_UPDATED_TITLE ->
                    updatedTitle = decodeCleanString(rec, dataStart, dataEnd, charset) ?: updatedTitle
                EXTH_TYPE_LANGUAGE ->
                    language = decodeCleanString(rec, dataStart, dataEnd, StandardCharsets.UTF_8) ?: language
                EXTH_TYPE_COVER_OFFSET ->
                    coverOffset = readUInt32Optional(rec, dataStart, dataEnd) ?: coverOffset
                EXTH_TYPE_KF8_BOUNDARY ->
                    kf8Boundary = readUInt32Optional(rec, dataStart, dataEnd) ?: kf8Boundary
            }
            cursor = dataEnd
            i += 1L
        }

        return ExthFields(
            author = authors.takeIf { it.isNotEmpty() }?.joinToString(", "),
            updatedTitle = updatedTitle,
            language = language,
            coverOffset = coverOffset,
            kf8Boundary = kf8Boundary,
        )
    }

    private fun readUInt32Optional(
        rec: ByteArray,
        start: Int,
        end: Int,
    ): Int? {
        if (end - start < MIN_UINT32_BYTES) return null
        val raw = readUInt32BE(rec, start)
        return if (raw == NO_INDEX || raw > Int.MAX_VALUE.toLong()) null else raw.toInt()
    }

    private fun decompressText(parsed: ParsedMobiBook): String {
        val header = parsed.active
        val initialCap =
            header.textLength
                .coerceIn(LZ_INITIAL_CAPACITY.toLong(), LZ_MAX_INITIAL_CAPACITY.toLong())
                .toInt()
        val output = ByteBufferOut(initialCap)
        val firstRecord = header.headerIndex + 1
        val lastRecord = header.headerIndex + header.textRecordCount
        for (idx in firstRecord..lastRecord) {
            val trimmed = stripExtraData(parsed.records[idx], header.extraDataFlags)
            if (header.compression == COMPRESSION_NONE) {
                output.writeBytes(trimmed)
            } else {
                decompressPalmDoc(trimmed, output)
            }
        }
        return String(output.toByteArray(), header.charset)
    }

    private fun stripExtraData(
        record: ByteArray,
        extraDataFlags: Int,
    ): ByteArray {
        if (extraDataFlags == 0 || record.isEmpty()) return record
        var end = record.size
        for (bit in EXTRA_DATA_MAX_BIT downTo 1) {
            if ((extraDataFlags and (1 shl bit)) != 0) {
                val size = readTrailingEntrySize(record, end)
                if (size !in 0..end) break
                end -= size
            }
        }
        if ((extraDataFlags and 1) != 0 && end > 0) {
            val overlap = (record[end - 1].toInt() and MULTIBYTE_OVERLAP_MASK) + 1
            if (overlap in 1..end) {
                end -= overlap
            }
        }
        return if (end == record.size) record else record.copyOfRange(0, end)
    }

    private fun readTrailingEntrySize(
        record: ByteArray,
        end: Int,
    ): Int {
        var result = 0
        var shift = 0
        var pos = end
        while (pos > 0 && shift < VLI_MAX_SHIFT) {
            pos -= 1
            val value = record[pos].toInt() and BYTE_MASK
            result = result or ((value and VLI_DATA_MASK) shl shift)
            shift += VLI_SHIFT_STEP
            if ((value and VLI_STOP_BIT) != 0) break
        }
        return result
    }

    private fun decompressPalmDoc(
        data: ByteArray,
        output: ByteBufferOut,
    ) {
        var i = 0
        while (i < data.size) {
            val b = data[i].toInt() and BYTE_MASK
            when {
                b == 0 || b in (LZ_LITERAL_RUN_MAX + 1)..LZ_LITERAL_MAX -> output.writeByte(b)
                b in LZ_LITERAL_RUN_MIN..LZ_LITERAL_RUN_MAX -> {
                    val runEnd = (i + b).coerceAtMost(data.size - 1)
                    while (i < runEnd) {
                        i += 1
                        output.writeByte(data[i].toInt() and BYTE_MASK)
                    }
                }
                b in LZ_BACKREF_MIN..LZ_BACKREF_MAX -> {
                    if (i + 1 >= data.size) break
                    i += 1
                    val next = data[i].toInt() and BYTE_MASK
                    val pair = (b shl SHIFT_8) or next
                    val distance = (pair shr LZ_DIST_SHIFT) and LZ_DIST_MASK
                    val length = (pair and LZ_LEN_MASK) + LZ_LEN_BASE
                    if (distance in 1..output.size) {
                        output.copyFromEnd(distance, length)
                    }
                }
                else -> {
                    output.writeByte(LZ_SPACE_BYTE)
                    output.writeByte(b xor LZ_SPACE_XOR)
                }
            }
            i += 1
        }
    }

    private fun resolveCoverImage(parsed: ParsedMobiBook): Pair<ByteArray, String>? {
        val firstImage = parsed.firstImageIndex ?: return null
        val offset = parsed.coverOffset ?: return null
        val targetIndex = firstImage.toLong() + offset.toLong()
        if (targetIndex !in 0L until parsed.records.size.toLong()) return null
        val record = parsed.records[targetIndex.toInt()]
        val format = sniffImageFormat(record) ?: return null
        return record to format.mimeType
    }

    private fun extractImages(parsed: ParsedMobiBook): Map<Int, ExtractedImage> {
        val firstImage = parsed.firstImageIndex ?: return emptyMap()
        val images = linkedMapOf<Int, ExtractedImage>()
        for (idx in firstImage until parsed.records.size) {
            val record = parsed.records[idx]
            val format = sniffImageFormat(record) ?: continue
            val oneBasedIndex = (idx - firstImage) + 1
            images[oneBasedIndex] =
                ExtractedImage(
                    fileName = "img_$oneBasedIndex.${format.extension}",
                    mimeType = format.mimeType,
                    bytes = record,
                )
        }
        return images
    }

    private fun sniffImageFormat(bytes: ByteArray): ImageFormat? {
        if (bytes.size >= BYTE_HEADER_JPEG_LEN &&
            (bytes[0].toInt() and BYTE_MASK) == JPEG_B0 &&
            (bytes[1].toInt() and BYTE_MASK) == JPEG_B1 &&
            (bytes[2].toInt() and BYTE_MASK) == JPEG_B2
        ) {
            return ImageFormat("jpg", "image/jpeg")
        }
        if (bytes.size >= BYTE_HEADER_PNG_LEN &&
            (bytes[0].toInt() and BYTE_MASK) == PNG_B0 &&
            (bytes[1].toInt() and BYTE_MASK) == PNG_B1 &&
            (bytes[2].toInt() and BYTE_MASK) == PNG_B2 &&
            (bytes[3].toInt() and BYTE_MASK) == PNG_B3 &&
            (bytes[4].toInt() and BYTE_MASK) == PNG_B4 &&
            (bytes[5].toInt() and BYTE_MASK) == PNG_B5 &&
            (bytes[6].toInt() and BYTE_MASK) == PNG_B6 &&
            (bytes[7].toInt() and BYTE_MASK) == PNG_B7
        ) {
            return ImageFormat("png", "image/png")
        }
        if (bytes.size >= BYTE_HEADER_GIF_LEN &&
            (bytes[0].toInt() and BYTE_MASK) == GIF_B0 &&
            (bytes[1].toInt() and BYTE_MASK) == GIF_B1 &&
            (bytes[2].toInt() and BYTE_MASK) == GIF_B2 &&
            (bytes[3].toInt() and BYTE_MASK) == GIF_B3
        ) {
            return ImageFormat("gif", "image/gif")
        }
        if (bytes.size >= MIN_COVER_HEADER_BYTES &&
            readAscii(bytes, WEBP_RIFF_START, 4) == "RIFF" &&
            readAscii(bytes, WEBP_TAG_START, 4) == "WEBP"
        ) {
            return ImageFormat("webp", "image/webp")
        }
        return null
    }

    private fun buildMetadata(
        parsed: ParsedMobiBook,
        cover: Pair<ByteArray, String>?,
        decodedTextSample: String?,
    ): MobiMetadata {
        val sample = decodedTextSample ?: parsed.title
        val language =
            parsed.languageHint?.takeIf { it.isNotBlank() }
                ?: if (sample.any { it.code > CJK_THRESHOLD_CODE }) "zh" else "en"
        return MobiMetadata(
            title = stripXmlControlChars(parsed.title).ifBlank { "Untitled" },
            author = parsed.author?.let(::stripXmlControlChars)?.takeIf { it.isNotBlank() },
            language = stripXmlControlChars(language).ifBlank { "en" },
            encoding = parsed.active.encodingName,
            isKf8 = parsed.active.fileVersion >= KF8_MIN_FILE_VERSION,
            coverBytes = cover?.first,
            coverMimeType = cover?.second,
        )
    }

    private fun buildChapters(
        rawHtml: String,
        bookTitle: String,
        images: Map<Int, ExtractedImage>,
    ): List<EpubChapter> {
        val cleanedSource =
            PROLOG_REGEX.replace(
                SCRIPT_STYLE_HEAD_REGEX.replace(COMMENT_REGEX.replace(rawHtml, ""), ""),
                "",
            )
        val bodies = BODY_SECTION_REGEX.findAll(cleanedSource).map { it.groupValues[1] }.toList()
        val combinedBody =
            if (bodies.isNotEmpty()) {
                bodies.joinToString("<mbp:pagebreak/>")
            } else {
                cleanedSource
            }
        val rawChunks =
            PAGEBREAK_REGEX
                .split(combinedBody)
                .flatMap { splitOversizedChunk(it) }

        val chapters = mutableListOf<EpubChapter>()
        for (chunk in rawChunks) {
            val sanitized = sanitizeHtmlFragment(chunk, images)
            if (hasVisibleContent(sanitized)) {
                val heading = extractChapterTitle(chunk)
                chapters += EpubChapter(title = heading, xhtmlBody = sanitized)
            }
        }
        if (chapters.isEmpty()) {
            return listOf(EpubChapter(title = bookTitle, xhtmlBody = "<p></p>"))
        }
        return chapters.mapIndexed { idx, chapter ->
            val fallback = if (chapters.size == 1) bookTitle else "Chapter ${idx + 1}"
            chapter.copy(title = chapter.title.ifBlank { fallback })
        }
    }

    private fun splitOversizedChunk(chunk: String): List<String> {
        if (chunk.length <= MAX_CHUNK_CHARS) return listOf(chunk)
        val result = mutableListOf<String>()
        var start = 0
        val minSplit = MAX_CHUNK_CHARS / MIN_PARAGRAPH_SPLIT_RATIO
        while (start < chunk.length) {
            val targetEnd = (start + MAX_CHUNK_CHARS).coerceAtMost(chunk.length)
            if (targetEnd >= chunk.length) {
                result += chunk.substring(start)
                break
            }
            val window = chunk.substring(start, targetEnd)
            val breakMatch =
                PARAGRAPH_BREAK_REGEX
                    .findAll(window)
                    .lastOrNull { it.range.last + 1 >= minSplit }
            val splitAt =
                if (breakMatch != null) {
                    start + breakMatch.range.last + 1
                } else {
                    findSafeTagSplit(chunk, start + minSplit, targetEnd)
                }
            result += chunk.substring(start, splitAt)
            start = splitAt
        }
        return result
    }

    private fun findSafeTagSplit(
        text: String,
        minPos: Int,
        maxPos: Int,
    ): Int {
        val lastGt = text.lastIndexOf('>', maxPos - 1)
        if (lastGt >= minPos) return lastGt + 1
        val lastLt = text.lastIndexOf('<', maxPos - 1)
        if (lastLt >= minPos) return lastLt
        val lastSpace = text.lastIndexOf(' ', maxPos - 1)
        return if (lastSpace >= minPos) lastSpace + 1 else maxPos
    }

    private fun hasVisibleContent(xhtmlBody: String): Boolean {
        if (xhtmlBody.contains("<img ")) return true
        val plain = decodeEntities(TAG_STRIP_REGEX.replace(xhtmlBody, ""))
        return plain.any { !it.isWhitespace() && it != '\u00A0' }
    }

    private fun extractChapterTitle(htmlChunk: String): String {
        val match = HEADING_REGEX.find(htmlChunk) ?: return ""
        val stripped = TAG_STRIP_REGEX.replace(match.groupValues[2], "")
        return WHITESPACE_RUN_REGEX
            .replace(decodeEntities(stripped), " ")
            .trim()
            .take(MAX_CHAPTER_TITLE_CHARS)
    }

    private fun sanitizeHtmlFragment(
        fragment: String,
        images: Map<Int, ExtractedImage>,
    ): String {
        val out = StringBuilder(fragment.length + ESCAPE_EXTRA_CAPACITY)
        val openStack = ArrayDeque<String>()
        var i = 0
        while (i < fragment.length) {
            val ch = fragment[i]
            when (ch) {
                '<' -> {
                    val tagEnd = findTagEnd(fragment, i + 1)
                    if (tagEnd == -1 || !looksLikeTagStart(fragment, i + 1)) {
                        out.append("&lt;")
                        i += 1
                    } else {
                        val consumed = processTag(fragment.substring(i + 1, tagEnd), images, openStack, out)
                        if (consumed) {
                            i = tagEnd + 1
                        } else {
                            out.append("&lt;")
                            i += 1
                        }
                    }
                }
                '>' -> {
                    out.append("&gt;")
                    i += 1
                }
                '&' -> i = appendNormalizedEntity(fragment, i, out, escapeQuotes = false)
                else -> {
                    out.append(ch)
                    i += 1
                }
            }
        }
        while (openStack.isNotEmpty()) {
            out.append("</").append(openStack.removeLast()).append('>')
        }
        return out.toString()
    }

    private fun looksLikeTagStart(
        text: String,
        pos: Int,
    ): Boolean {
        if (pos >= text.length) return false
        val first = text[pos]
        if (first == '/') {
            return pos + 1 < text.length && text[pos + 1].isAsciiLetter()
        }
        return first.isAsciiLetter()
    }

    private fun findTagEnd(
        text: String,
        start: Int,
    ): Int {
        var i = start
        var quote: Char? = null
        while (i < text.length) {
            val ch = text[i]
            if (quote != null) {
                if (ch == quote) quote = null
            } else {
                when (ch) {
                    '"', '\'' -> quote = ch
                    '>' -> return i
                }
            }
            i += 1
        }
        return -1
    }

    private fun processTag(
        rawInside: String,
        images: Map<Int, ExtractedImage>,
        openStack: ArrayDeque<String>,
        out: StringBuilder,
    ): Boolean {
        val trimmed = rawInside.trim()
        if (trimmed.isEmpty()) return false
        val isClosing = trimmed.startsWith('/')
        val body = if (isClosing) trimmed.substring(1).trim() else trimmed
        val nameEnd = body.indexOfFirst { it.isWhitespace() || it == '/' }.let { if (it == -1) body.length else it }
        val tagName = body.substring(0, nameEnd).lowercase()
        if (!isValidTagName(tagName)) return false
        if (tagName.contains(':') || tagName == "html" || tagName == "body") return true

        if (isClosing) {
            closeTag(tagName, openStack, out)
            return true
        }

        val selfClosing = isSelfClosingTag(body, nameEnd)
        val attrEnd = if (selfClosing) (body.length - 1).coerceAtLeast(nameEnd) else body.length
        val attrs = parseAttributes(body.substring(nameEnd, attrEnd), tagName, images)
        if (tagName == "img" && "src" !in attrs) return true

        if (tagName in AUTO_CLOSE_SAME_TAGS && openStack.lastOrNull() == tagName) {
            out.append("</").append(openStack.removeLast()).append('>')
        }

        out.append('<').append(tagName)
        for ((key, value) in attrs) {
            out.append(' ').append(key).append("=\"")
            appendEscapedAttrValue(value, out)
            out.append('"')
        }
        if (tagName in VOID_TAGS || selfClosing) {
            out.append("/>")
        } else {
            out.append('>')
            openStack.addLast(tagName)
        }
        return true
    }

    private fun isValidTagName(tagName: String): Boolean {
        if (tagName.isEmpty() || !tagName[0].isAsciiLetter()) return false
        return tagName.all { it.isAsciiLetter() || it.isDigit() || it == '-' || it == ':' }
    }

    private fun isSelfClosingTag(
        body: String,
        nameEnd: Int,
    ): Boolean {
        if (!body.endsWith('/') || body.length <= nameEnd) return false
        if (body.length == nameEnd + 1) return true
        val prev = body[body.length - 2]
        return prev.isWhitespace() || prev == '"' || prev == '\''
    }

    private fun closeTag(
        tagName: String,
        openStack: ArrayDeque<String>,
        out: StringBuilder,
    ) {
        val stackIdx = openStack.indexOfLast { it == tagName }
        if (stackIdx == -1) return
        while (openStack.size > stackIdx) {
            out.append("</").append(openStack.removeLast()).append('>')
        }
    }

    private fun parseAttributes(
        rawAttrs: String,
        tagName: String,
        images: Map<Int, ExtractedImage>,
    ): Map<String, String> {
        val attrs = linkedMapOf<String, String>()
        var recIndex: String? = null
        var i = 0
        while (i < rawAttrs.length) {
            while (i < rawAttrs.length && rawAttrs[i].isWhitespace()) i += 1
            if (i >= rawAttrs.length) break
            val nameStart = i
            while (i < rawAttrs.length && !rawAttrs[i].isWhitespace() && rawAttrs[i] != '=') i += 1
            val name = rawAttrs.substring(nameStart, i).lowercase()
            while (i < rawAttrs.length && rawAttrs[i].isWhitespace()) i += 1

            var value = name
            if (i < rawAttrs.length && rawAttrs[i] == '=') {
                i += 1
                while (i < rawAttrs.length && rawAttrs[i].isWhitespace()) i += 1
                val parsed = readAttrValue(rawAttrs, i)
                value = parsed.first
                i = parsed.second
            }

            if (name == "recindex" && tagName == "img") {
                recIndex = value
            } else if (name in ALLOWED_ATTRS && name !in attrs) {
                attrs[name] = value
            }
        }
        rewriteImageAttrs(tagName, attrs, recIndex, images)
        return attrs
    }

    private fun readAttrValue(
        rawAttrs: String,
        start: Int,
    ): Pair<String, Int> {
        if (start >= rawAttrs.length) return "" to start
        val first = rawAttrs[start]
        if (first == '"' || first == '\'') {
            val endQuote = rawAttrs.indexOf(first, start + 1)
            return if (endQuote == -1) {
                rawAttrs.substring(start + 1) to rawAttrs.length
            } else {
                rawAttrs.substring(start + 1, endQuote) to (endQuote + 1)
            }
        }
        var i = start
        while (i < rawAttrs.length && !rawAttrs[i].isWhitespace()) i += 1
        return rawAttrs.substring(start, i) to i
    }

    private fun rewriteImageAttrs(
        tagName: String,
        attrs: MutableMap<String, String>,
        recIndex: String?,
        images: Map<Int, ExtractedImage>,
    ) {
        val currentSrc = attrs["src"]
        if (currentSrc != null && currentSrc.startsWith("kindle:embed:", ignoreCase = true)) {
            val token =
                currentSrc
                    .substringAfter(':')
                    .substringAfter(':')
                    .substringBefore('?')
                    .substringBefore('#')
                    .trim()
            val index = token.toIntOrNull(BASE_32_RADIX)
            val resolved = index?.let(images::get)
            if (resolved != null) {
                attrs["src"] = "images/${resolved.fileName}"
            } else {
                attrs.remove("src")
            }
        } else if (tagName == "img" && currentSrc == null && recIndex != null) {
            val index = recIndex.trim().toIntOrNull(DECIMAL_RADIX)
            val resolved = index?.let(images::get)
            if (resolved != null) {
                attrs["src"] = "images/${resolved.fileName}"
            }
        }
    }

    private fun appendEscapedAttrValue(
        value: String,
        out: StringBuilder,
    ) {
        var i = 0
        while (i < value.length) {
            when (val ch = value[i]) {
                '<' -> {
                    out.append("&lt;")
                    i += 1
                }
                '>' -> {
                    out.append("&gt;")
                    i += 1
                }
                '"' -> {
                    out.append("&quot;")
                    i += 1
                }
                '&' -> i = appendNormalizedEntity(value, i, out, escapeQuotes = true)
                else -> {
                    out.append(ch)
                    i += 1
                }
            }
        }
    }

    private fun appendNormalizedEntity(
        text: String,
        ampIndex: Int,
        out: StringBuilder,
        escapeQuotes: Boolean,
    ): Int {
        val semi = text.indexOf(';', ampIndex + 1)
        if (semi != -1 && semi - ampIndex <= MAX_ENTITY_SCAN) {
            val raw = text.substring(ampIndex + 1, semi)
            val normalized = normalizeEntity(raw, escapeQuotes)
            if (normalized != null) {
                out.append(normalized)
                return semi + 1
            }
        }
        out.append("&amp;")
        return ampIndex + 1
    }

    private fun normalizeEntity(
        raw: String,
        escapeQuotes: Boolean,
    ): String? {
        if (raw.isEmpty()) return null
        if (raw.startsWith('#')) {
            val code =
                if (raw.length > 2 && (raw[1] == 'x' || raw[1] == 'X')) {
                    raw.substring(2).toIntOrNull(HEX_RADIX)
                } else {
                    raw.substring(1).toIntOrNull(DECIMAL_RADIX)
                }
            return if (code != null && isValidXmlCodePoint(code)) "&#$code;" else null
        }
        val lower = raw.lowercase()
        val mapped = HTML_ENTITIES[lower] ?: return null
        return when (lower) {
            "amp", "lt", "gt", "quot", "apos" -> "&$lower;"
            else -> if (escapeQuotes && mapped == "\"") "&quot;" else mapped
        }
    }

    private fun decodeEntities(text: String): String {
        val out = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            if (text[i] == '&') {
                val semi = text.indexOf(';', i + 1)
                if (semi != -1 && semi - i <= MAX_ENTITY_SCAN) {
                    val raw = text.substring(i + 1, semi)
                    val decoded = decodeSingleEntity(raw)
                    if (decoded != null) {
                        out.append(decoded)
                        i = semi + 1
                        continue
                    }
                }
            }
            out.append(text[i])
            i += 1
        }
        return out.toString()
    }

    private fun decodeSingleEntity(raw: String): String? {
        if (raw.startsWith('#')) {
            val code =
                if (raw.length > 2 && (raw[1] == 'x' || raw[1] == 'X')) {
                    raw.substring(2).toIntOrNull(HEX_RADIX)
                } else {
                    raw.substring(1).toIntOrNull(DECIMAL_RADIX)
                }
            return code?.takeIf(::isValidXmlCodePoint)?.let { String(Character.toChars(it)) }
        }
        return HTML_ENTITIES[raw.lowercase()]
    }

    private fun stripXmlControlChars(text: String): String =
        buildString(text.length) {
            var i = 0
            while (i < text.length) {
                val code = text.codePointAt(i)
                if (isValidXmlCodePoint(code)) {
                    appendCodePoint(code)
                }
                i += Character.charCount(code)
            }
        }

    private fun isValidXmlCodePoint(code: Int): Boolean =
        code == XML_TAB ||
            code == XML_LF ||
            code == XML_CR ||
            code in XML_SPACE..XML_BMP_MAX ||
            code in XML_PRIVATE_MIN..XML_BMP_END ||
            code in XML_SUPPLEMENTARY_MIN..XML_MAX_CODEPOINT

    private fun writeEpubAtomically(
        outputFile: File,
        metadata: MobiMetadata,
        images: Map<Int, ExtractedImage>,
        coverImage: ExtractedImage?,
        chapters: List<EpubChapter>,
    ) {
        val parent = outputFile.parentFile ?: outputFile.absoluteFile.parentFile
        if (parent != null && !parent.exists()) {
            parent.mkdirs()
        }
        val tempFile = File(parent, ".${outputFile.name}.tmp")
        val result =
            runCatching {
                tempFile.outputStream().use { out ->
                    ZipOutputStream(out, StandardCharsets.UTF_8).use { zip ->
                        writeEpubEntries(zip, metadata, images, coverImage, chapters)
                    }
                }
                if (outputFile.exists() && !outputFile.delete()) {
                    tempFile.copyTo(outputFile, overwrite = true)
                    tempFile.delete()
                } else if (!tempFile.renameTo(outputFile)) {
                    tempFile.copyTo(outputFile, overwrite = true)
                    tempFile.delete()
                }
            }
        result.onFailure {
            tempFile.delete()
        }
        result.getOrThrow()
    }

    private fun writeEpubEntries(
        zip: ZipOutputStream,
        metadata: MobiMetadata,
        images: Map<Int, ExtractedImage>,
        coverImage: ExtractedImage?,
        chapters: List<EpubChapter>,
    ) {
        val uuidBytes = "${metadata.title}:${metadata.author}".toByteArray(StandardCharsets.UTF_8)
        val uuid = "urn:uuid:${UUID.nameUUIDFromBytes(uuidBytes)}"
        writeStoredEntry(zip, "mimetype", "application/epub+zip".toByteArray(StandardCharsets.US_ASCII))
        writeUtf8Entry(zip, "META-INF/container.xml", containerXml())
        writeUtf8Entry(zip, "OEBPS/style.css", baseCss())

        val coverHref =
            if (coverImage != null) {
                "images/${coverImage.fileName}"
            } else {
                writeUtf8Entry(zip, "OEBPS/cover.svg", buildCoverSvg(metadata.title, metadata.author))
                "cover.svg"
            }
        writeUtf8Entry(zip, "OEBPS/cover.xhtml", coverXhtml(metadata.title, coverHref))

        for (image in images.values) {
            writeBytesEntry(zip, "OEBPS/images/${image.fileName}", image.bytes)
        }
        chapters.forEachIndexed { idx, chapter ->
            writeUtf8Entry(
                zip,
                "OEBPS/${chapterFileName(idx)}",
                chapterXhtml(chapter.title, chapter.xhtmlBody, metadata.language),
            )
        }
        writeUtf8Entry(zip, "OEBPS/nav.xhtml", navXhtml(metadata.title, chapters, metadata.language))
        writeUtf8Entry(zip, "OEBPS/toc.ncx", tocNcx(uuid, metadata.title, chapters))
        writeUtf8Entry(
            zip,
            "OEBPS/content.opf",
            contentOpf(uuid, metadata, images, coverImage, chapters),
        )
    }

    private fun writeStoredEntry(
        zip: ZipOutputStream,
        name: String,
        bytes: ByteArray,
    ) {
        val crc = CRC32().apply { update(bytes) }
        val entry =
            ZipEntry(name).apply {
                method = ZipEntry.STORED
                size = bytes.size.toLong()
                compressedSize = bytes.size.toLong()
                this.crc = crc.value
            }
        zip.putNextEntry(entry)
        zip.write(bytes)
        zip.closeEntry()
    }

    private fun writeUtf8Entry(
        zip: ZipOutputStream,
        name: String,
        content: String,
    ) {
        writeBytesEntry(zip, name, content.toByteArray(StandardCharsets.UTF_8))
    }

    private fun writeBytesEntry(
        zip: ZipOutputStream,
        name: String,
        bytes: ByteArray,
    ) {
        zip.putNextEntry(ZipEntry(name))
        zip.write(bytes)
        zip.closeEntry()
    }

    private fun chapterFileName(index: Int): String {
        val number = (index + 1).toString().padStart(CHAPTER_PAD_WIDTH, '0')
        return "chapter_$number.xhtml"
    }

    private fun xmlEscape(raw: String): String =
        buildString(raw.length + ESCAPE_EXTRA_CAPACITY) {
            for (ch in raw) {
                when (ch) {
                    '&' -> append("&amp;")
                    '<' -> append("&lt;")
                    '>' -> append("&gt;")
                    '"' -> append("&quot;")
                    '\'' -> append("&#39;")
                    else -> append(ch)
                }
            }
        }

    private fun containerXml(): String =
        """
        <?xml version="1.0" encoding="UTF-8"?>
        <container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
          <rootfiles>
            <rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/>
          </rootfiles>
        </container>
        """.trimIndent()

    private fun baseCss(): String =
        """
        body { line-height: 1.65; margin: 1em; }
        h1, h2, h3 { line-height: 1.3; margin-bottom: 0.7em; }
        p { margin: 0.45em 0; }
        img { max-width: 100%; height: auto; }
        """.trimIndent()

    private fun buildCoverSvg(
        title: String,
        author: String?,
    ): String {
        val safeTitle = xmlEscape(title.take(SVG_TITLE_MAX))
        val safeAuthor = author?.let { xmlEscape(it.take(SVG_AUTHOR_MAX)) }.orEmpty()
        return """
            <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 600 880" width="600" height="880">
              <rect width="600" height="880" fill="#EFEAE0"/>
              <rect x="28" y="28" width="544" height="824" rx="18" fill="none" stroke="#8C98A0" stroke-width="3"/>
              <text x="300" y="390" text-anchor="middle" font-size="38" fill="#2E2A26">$safeTitle</text>
              <text x="300" y="465" text-anchor="middle" font-size="22" fill="#6E665E">$safeAuthor</text>
            </svg>
            """.trimIndent()
    }

    private fun coverXhtml(
        title: String,
        coverHref: String,
    ): String =
        """
        <?xml version="1.0" encoding="UTF-8"?>
        <!DOCTYPE html>
        <html xmlns="http://www.w3.org/1999/xhtml">
        <head><meta charset="UTF-8"/><title>${xmlEscape(title)}</title></head>
        <body style="margin:0;padding:0;text-align:center;">
          <img src="$coverHref" alt="${xmlEscape(title)}" style="max-width:100%;height:auto;"/>
        </body>
        </html>
        """.trimIndent()

    private fun chapterXhtml(
        heading: String,
        bodyXhtml: String,
        language: String,
    ): String =
        buildString {
            appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
            appendLine("<!DOCTYPE html>")
            appendLine("""<html xmlns="http://www.w3.org/1999/xhtml" xml:lang="${xmlEscape(language)}">""")
            appendLine("<head>")
            appendLine("""  <meta charset="UTF-8"/>""")
            appendLine("  <title>${xmlEscape(heading)}</title>")
            appendLine("""  <link rel="stylesheet" type="text/css" href="style.css"/>""")
            appendLine("</head>")
            appendLine("<body>")
            appendLine(bodyXhtml)
            appendLine("</body>")
            appendLine("</html>")
        }

    private fun navXhtml(
        title: String,
        chapters: List<EpubChapter>,
        language: String,
    ): String =
        buildString {
            appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
            appendLine("<!DOCTYPE html>")
            appendLine(
                """<html xmlns="http://www.w3.org/1999/xhtml" """ +
                    """xmlns:epub="http://www.idpf.org/2007/ops" xml:lang="${xmlEscape(language)}">""",
            )
            appendLine("""<head><meta charset="UTF-8"/><title>${xmlEscape(title)}</title></head>""")
            appendLine("<body>")
            appendLine("""  <nav epub:type="toc" id="toc">""")
            appendLine("    <h1>${xmlEscape(title)}</h1>")
            appendLine("    <ol>")
            chapters.forEachIndexed { idx, ch ->
                appendLine("""      <li><a href="${chapterFileName(idx)}">${xmlEscape(ch.title)}</a></li>""")
            }
            appendLine("    </ol>")
            appendLine("  </nav>")
            appendLine("</body>")
            appendLine("</html>")
        }

    private fun tocNcx(
        uuid: String,
        title: String,
        chapters: List<EpubChapter>,
    ): String =
        buildString {
            appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
            appendLine("""<ncx xmlns="http://www.daisy.org/z3986/2005/ncx/" version="2005-1">""")
            appendLine("  <head>")
            appendLine("""    <meta name="dtb:uid" content="$uuid"/>""")
            appendLine("""    <meta name="dtb:depth" content="1"/>""")
            appendLine("  </head>")
            appendLine("  <docTitle><text>${xmlEscape(title)}</text></docTitle>")
            appendLine("  <navMap>")
            chapters.forEachIndexed { idx, ch ->
                val order = idx + 1
                appendLine("""    <navPoint id="ch$order" playOrder="$order">""")
                appendLine("      <navLabel><text>${xmlEscape(ch.title)}</text></navLabel>")
                appendLine("""      <content src="${chapterFileName(idx)}"/>""")
                appendLine("    </navPoint>")
            }
            appendLine("  </navMap>")
            appendLine("</ncx>")
        }

    private fun contentOpf(
        uuid: String,
        metadata: MobiMetadata,
        images: Map<Int, ExtractedImage>,
        coverImage: ExtractedImage?,
        chapters: List<EpubChapter>,
    ): String =
        buildString {
            appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
            appendLine("""<package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="uid">""")
            appendLine("""  <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">""")
            appendLine("""    <dc:identifier id="uid">$uuid</dc:identifier>""")
            appendLine("    <dc:title>${xmlEscape(metadata.title)}</dc:title>")
            appendLine("    <dc:language>${xmlEscape(metadata.language)}</dc:language>")
            if (!metadata.author.isNullOrBlank()) {
                appendLine("    <dc:creator>${xmlEscape(metadata.author)}</dc:creator>")
            }
            appendLine("  </metadata>")
            appendLine("  <manifest>")
            appendLine(
                """    <item id="nav" href="nav.xhtml" """ +
                    """media-type="application/xhtml+xml" properties="nav"/>""",
            )
            appendLine("""    <item id="ncx" href="toc.ncx" media-type="application/x-dtbncx+xml"/>""")
            appendLine("""    <item id="css" href="style.css" media-type="text/css"/>""")
            if (coverImage == null) {
                appendLine(
                    """    <item id="cover-img" href="cover.svg" """ +
                        """media-type="image/svg+xml" properties="cover-image"/>""",
                )
            }
            appendLine("""    <item id="cover" href="cover.xhtml" media-type="application/xhtml+xml"/>""")
            images.forEach { (key, image) ->
                val props = if (image === coverImage) """ properties="cover-image"""" else ""
                appendLine(
                    """    <item id="img$key" href="images/${image.fileName}" """ +
                        """media-type="${image.mimeType}"$props/>""",
                )
            }
            chapters.forEachIndexed { idx, _ ->
                appendLine(
                    """    <item id="ch${idx + 1}" href="${chapterFileName(idx)}" """ +
                        """media-type="application/xhtml+xml"/>""",
                )
            }
            appendLine("  </manifest>")
            appendLine("""  <spine toc="ncx">""")
            appendLine("""    <itemref idref="cover" linear="no"/>""")
            chapters.forEachIndexed { idx, _ ->
                appendLine("""    <itemref idref="ch${idx + 1}"/>""")
            }
            appendLine("  </spine>")
            appendLine("</package>")
        }

    private fun resolveCharset(encodingCode: Long): Pair<Charset, String> =
        when (encodingCode.toInt()) {
            ENCODING_UTF8 -> StandardCharsets.UTF_8 to "UTF-8"
            ENCODING_CP1252 -> charsetOrFallback("windows-1252", StandardCharsets.ISO_8859_1) to "windows-1252"
            ENCODING_GBK -> charsetOrFallback("GBK", charsetOrFallback("GB18030", StandardCharsets.UTF_8)) to "GBK"
            else -> charsetOrFallback("GBK", StandardCharsets.UTF_8) to "GBK"
        }

    private fun charsetOrFallback(
        name: String,
        fallback: Charset,
    ): Charset = runCatching { Charset.forName(name) }.getOrElse { fallback }

    private fun langIdToCode(locale: Long?): String? {
        if (locale == null) return null
        return when ((locale and LANG_ID_MASK).toInt()) {
            LANG_ZH -> "zh"
            LANG_EN -> "en"
            LANG_ES -> "es"
            LANG_FR -> "fr"
            LANG_DE -> "de"
            LANG_JA -> "ja"
            LANG_KO -> "ko"
            LANG_IT -> "it"
            LANG_PT -> "pt"
            LANG_RU -> "ru"
            else -> null
        }
    }

    private fun decodeCleanString(
        bytes: ByteArray,
        start: Int,
        end: Int,
        charset: Charset,
    ): String? {
        if (end <= start) return null
        return String(bytes, start, end - start, charset)
            .replace("\u0000", "")
            .trim()
            .takeIf { it.isNotEmpty() }
    }

    private fun readAscii(
        bytes: ByteArray,
        offset: Int,
        length: Int,
    ): String {
        if (offset < 0 || length < 0 || offset + length > bytes.size) return ""
        return String(bytes, offset, length, StandardCharsets.US_ASCII)
    }

    private fun readUInt16BE(
        bytes: ByteArray,
        offset: Int,
    ): Int =
        (((bytes[offset].toInt() and BYTE_MASK) shl SHIFT_8) or (bytes[offset + 1].toInt() and BYTE_MASK)) and
            HIGH_BYTE_MASK

    private fun readUInt32BE(
        bytes: ByteArray,
        offset: Int,
    ): Long =
        ((bytes[offset].toLong() and BYTE_MASK.toLong()) shl SHIFT_24) or
            ((bytes[offset + 1].toLong() and BYTE_MASK.toLong()) shl SHIFT_16) or
            ((bytes[offset + 2].toLong() and BYTE_MASK.toLong()) shl SHIFT_8) or
            (bytes[offset + 3].toLong() and BYTE_MASK.toLong())

    private fun Char.isAsciiLetter(): Boolean = this in 'a'..'z' || this in 'A'..'Z'

    private data class ImageFormat(
        val extension: String,
        val mimeType: String,
    )

    private data class ExtractedImage(
        val fileName: String,
        val mimeType: String,
        val bytes: ByteArray,
    )

    private data class EpubChapter(
        val title: String,
        val xhtmlBody: String,
    )

    private data class ExthFields(
        val author: String?,
        val updatedTitle: String?,
        val language: String?,
        val coverOffset: Int?,
        val kf8Boundary: Int?,
    ) {
        companion object {
            val EMPTY = ExthFields(null, null, null, null, null)
        }
    }

    private data class MobiHeader(
        val headerIndex: Int,
        val compression: Int,
        val textLength: Long,
        val textRecordCount: Int,
        val charset: Charset,
        val encodingName: String,
        val fileVersion: Int,
        val fullName: String?,
        val locale: Long?,
        val firstImageIndex: Int?,
        val extraDataFlags: Int,
        val exth: ExthFields,
    ) {
        val author: String? get() = exth.author
        val updatedTitle: String? get() = exth.updatedTitle
        val language: String? get() = exth.language
        val coverOffset: Int? get() = exth.coverOffset
        val kf8Boundary: Int? get() = exth.kf8Boundary
    }

    private data class ParsedMobiBook(
        val records: List<ByteArray>,
        val active: MobiHeader,
        val title: String,
        val author: String?,
        val languageHint: String?,
        val coverOffset: Int?,
        val firstImageIndex: Int?,
    )

    private class ByteBufferOut(
        initialCapacity: Int,
    ) {
        private var buffer = ByteArray(initialCapacity.coerceAtLeast(LZ_INITIAL_CAPACITY))
        var size: Int = 0
            private set

        fun writeByte(value: Int) {
            ensureCapacity(1)
            buffer[size] = value.toByte()
            size += 1
        }

        fun writeBytes(bytes: ByteArray) {
            if (bytes.isEmpty()) return
            ensureCapacity(bytes.size)
            bytes.copyInto(buffer, destinationOffset = size)
            size += bytes.size
        }

        fun copyFromEnd(
            distance: Int,
            length: Int,
        ) {
            ensureCapacity(length)
            repeat(length) {
                buffer[size] = buffer[size - distance]
                size += 1
            }
        }

        fun toByteArray(): ByteArray = buffer.copyOf(size)

        private fun ensureCapacity(additional: Int) {
            val required = size + additional
            if (required <= buffer.size) return
            val nextSize = maxOf(required, buffer.size * MIN_BUFFER_GROWTH)
            buffer = buffer.copyOf(nextSize)
        }
    }
}
