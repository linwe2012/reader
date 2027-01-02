package com.linleon.reader.model

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.channels.FileChannel
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest

/** Random-access byte source for streaming and seeking plain-text books without loading them whole. */
interface SeekableTextSource : Closeable {
    val length: Long
    val lastModifiedEpochMs: Long

    /**
     * Reads up to [length] bytes starting at [offset] into [buffer] at index 0.
     * Returns the number of bytes read, or -1 at EOF.
     */
    fun readAt(
        offset: Long,
        buffer: ByteArray,
        length: Int = buffer.size,
    ): Int
}

/** Local [File]-backed [SeekableTextSource] using [RandomAccessFile]. */
class FileSeekableTextSource(
    private val file: File,
) : SeekableTextSource {
    private val raf = RandomAccessFile(file, "r")
    override val length: Long = file.length()
    override val lastModifiedEpochMs: Long = file.lastModified()

    @Synchronized
    override fun readAt(
        offset: Long,
        buffer: ByteArray,
        length: Int,
    ): Int {
        if (offset >= this.length || length <= 0) return -1
        raf.seek(offset)
        val toRead = minOf(length.toLong(), this.length - offset).toInt()
        return raf.read(buffer, 0, toRead)
    }

    @Synchronized
    override fun close() {
        raf.close()
    }
}

/** [FileChannel]-backed [SeekableTextSource] (works directly on Android ParcelFileDescriptor streams). */
class FileChannelSeekableTextSource(
    private val channel: FileChannel,
    override val length: Long,
    override val lastModifiedEpochMs: Long,
    private val closer: Closeable? = null,
) : SeekableTextSource {
    @Synchronized
    override fun readAt(
        offset: Long,
        buffer: ByteArray,
        length: Int,
    ): Int {
        if (offset >= this.length || length <= 0) return -1
        val toRead = minOf(length.toLong(), this.length - offset).toInt()
        val byteBuffer = ByteBuffer.wrap(buffer, 0, toRead)
        var total = 0
        var pos = offset
        while (total < toRead) {
            val read = channel.read(byteBuffer, pos)
            if (read <= 0) break
            total += read
            pos += read
        }
        return if (total == 0) -1 else total
    }

    @Synchronized
    override fun close() {
        runCatching { channel.close() }
        runCatching { closer?.close() }
    }
}

/** Detected heading stored with exact byte offset for O(1) TOC seeking. */
data class TextHeadingEntry(
    val lineIndex: Int,
    val byteOffset: Long,
    val level: Int,
    val text: String,
    val source: HeadingSource = HeadingSource.PATTERN,
)

fun textLineForProgression(
    progression: Double,
    totalLines: Int,
): Int {
    val line = progression.coerceIn(0.0, 1.0) * (totalLines - 1).coerceAtLeast(0)
    // A saved line fraction can multiply back to one floating-point step below its integer.
    return Math.nextUp(line).toInt()
}

/**
 * Compact persistent byte-offset index for a TXT book.
 * Chunk boundaries are guaranteed to sit strictly after a line terminator so UTF-8, GB18030,
 * GBK, Big5, Shift_JIS, EUC-KR, UTF-16, and UTF-32 characters are never split across chunks.
 */
data class TextBookIndex(
    val version: Int,
    val fileSizeBytes: Long,
    val lastModifiedEpochMs: Long,
    val charsetName: String,
    val bomOffset: Int,
    val headingRuleSignature: String,
    val totalLines: Int,
    val chunkStartBytes: LongArray,
    val chunkStartLines: IntArray,
    val headings: List<TextHeadingEntry>,
    val suggestedTitle: String,
) {
    val chunkCount: Int get() = chunkStartBytes.size

    fun matches(
        fileSizeBytes: Long,
        lastModifiedEpochMs: Long,
        headingRuleSignature: String,
    ): Boolean {
        if (version != FORMAT_VERSION) return false
        if (this.fileSizeBytes != fileSizeBytes) return false
        if (this.headingRuleSignature != headingRuleSignature) return false
        if (this.lastModifiedEpochMs != lastModifiedEpochMs) return false
        return chunkStartBytes.isNotEmpty()
    }

    fun chunkRange(chunkIndex: Int): LongRange {
        val safeIdx = chunkIndex.coerceIn(0, (chunkCount - 1).coerceAtLeast(0))
        val start = chunkStartBytes[safeIdx]
        val endExclusive = if (safeIdx + 1 < chunkCount) chunkStartBytes[safeIdx + 1] else fileSizeBytes
        return start until endExclusive
    }

    fun chunkEndByte(chunkIndex: Int): Long {
        val safeIdx = chunkIndex.coerceIn(0, (chunkCount - 1).coerceAtLeast(0))
        return if (safeIdx + 1 < chunkCount) chunkStartBytes[safeIdx + 1] else fileSizeBytes
    }

    fun findChunkForByteOffset(byteOffset: Long): Int {
        if (chunkCount <= 1) return 0
        val target = byteOffset.coerceIn(chunkStartBytes.first(), fileSizeBytes)
        val idx = chunkStartBytes.binarySearch(target)
        return if (idx >= 0) idx else (-idx - 2).coerceIn(0, chunkCount - 1)
    }

    fun findChunkForLine(lineIndex: Int): Int {
        if (chunkCount <= 1) return 0
        val target = lineIndex.coerceAtLeast(0)
        val idx = chunkStartLines.binarySearch(target)
        return if (idx >= 0) idx else (-idx - 2).coerceIn(0, chunkCount - 1)
    }

    fun findChunkForProgression(progression: Double): Int {
        if (chunkCount <= 1) return 0
        val clamped = progression.coerceIn(0.0, 1.0)
        // Continuous TXT seeks by line. Only single-line documents use byte fractions.
        if (totalLines > 1) return findChunkForLine(textLineForProgression(clamped, totalLines))
        val targetByte = (bomOffset + clamped * (fileSizeBytes - bomOffset).coerceAtLeast(0L)).toLong()
        return findChunkForByteOffset(targetByte)
    }

    fun lineToProgression(lineIndex: Int): Double {
        if (totalLines <= 1) return 0.0
        return (lineIndex.toDouble() / (totalLines - 1)).coerceIn(0.0, 1.0)
    }

    fun toDetectedHeadings(): List<DetectedHeading> =
        headings.map { entry ->
            DetectedHeading(
                lineIndex = entry.lineIndex,
                text = entry.text,
                level = entry.level,
                source = entry.source,
            )
        }

    fun toTocItems(overrides: TxtTocOverrides = TxtTocOverrides()): List<TocItem> {
        val raw =
            headings.map { entry ->
                TextHeading(
                    lineIndex = entry.lineIndex,
                    title = entry.text,
                    level = entry.level,
                    progression = lineToProgression(entry.lineIndex),
                )
            }
        val effective = if (overrides.isEmpty) raw else applyTxtTocOverrides(raw, overrides, totalLines)
        return effective.map { heading ->
            TocItem(
                href = "line:${heading.lineIndex}",
                title = heading.title,
                level = (heading.level - 1).coerceAtLeast(0),
            )
        }
    }

    fun effectiveHeadings(overrides: TxtTocOverrides = TxtTocOverrides()): List<TextHeading> {
        val raw =
            headings.map { entry ->
                TextHeading(
                    lineIndex = entry.lineIndex,
                    title = entry.text,
                    level = entry.level,
                    progression = lineToProgression(entry.lineIndex),
                )
            }
        return if (overrides.isEmpty) raw else applyTxtTocOverrides(raw, overrides, totalLines)
    }

    fun writeTo(targetFile: File) {
        targetFile.parentFile?.mkdirs()
        val tempFile = File(targetFile.parentFile, "${targetFile.name}.tmp")
        DataOutputStream(BufferedOutputStream(FileOutputStream(tempFile))).use { out ->
            out.writeInt(MAGIC)
            out.writeInt(FORMAT_VERSION)
            out.writeLong(fileSizeBytes)
            out.writeLong(lastModifiedEpochMs)
            out.writeUTF(charsetName)
            out.writeInt(bomOffset)
            out.writeUTF(headingRuleSignature)
            out.writeInt(totalLines)
            out.writeUTF(suggestedTitle)
            out.writeInt(chunkStartBytes.size)
            for (i in chunkStartBytes.indices) {
                out.writeLong(chunkStartBytes[i])
                out.writeInt(chunkStartLines[i])
            }
            out.writeInt(headings.size)
            for (h in headings) {
                out.writeInt(h.lineIndex)
                out.writeLong(h.byteOffset)
                out.writeInt(h.level)
                out.writeUTF(h.text)
                out.writeByte(h.source.ordinal)
            }
        }
        if (!tempFile.renameTo(targetFile)) {
            targetFile.delete()
            tempFile.renameTo(targetFile)
        }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is TextBookIndex) return false
        return version == other.version &&
            fileSizeBytes == other.fileSizeBytes &&
            lastModifiedEpochMs == other.lastModifiedEpochMs &&
            charsetName == other.charsetName &&
            bomOffset == other.bomOffset &&
            headingRuleSignature == other.headingRuleSignature &&
            totalLines == other.totalLines &&
            chunkStartBytes.contentEquals(other.chunkStartBytes) &&
            chunkStartLines.contentEquals(other.chunkStartLines) &&
            headings == other.headings &&
            suggestedTitle == other.suggestedTitle
    }

    override fun hashCode(): Int {
        var result = version
        result = 31 * result + fileSizeBytes.hashCode()
        result = 31 * result + lastModifiedEpochMs.hashCode()
        result = 31 * result + charsetName.hashCode()
        result = 31 * result + bomOffset
        result = 31 * result + headingRuleSignature.hashCode()
        result = 31 * result + totalLines
        result = 31 * result + chunkStartBytes.contentHashCode()
        result = 31 * result + chunkStartLines.contentHashCode()
        result = 31 * result + headings.hashCode()
        result = 31 * result + suggestedTitle.hashCode()
        return result
    }

    companion object {
        internal const val MAGIC = 0x52445249 // "RDRI"
        const val FORMAT_VERSION = 3

        fun readFrom(file: File): TextBookIndex? {
            if (!file.exists() || file.length() < 32L) return null
            return runCatching {
                DataInputStream(BufferedInputStream(FileInputStream(file))).use { inp ->
                    if (inp.readInt() != MAGIC) return null
                    val version = inp.readInt()
                    if (version != FORMAT_VERSION) return null
                    val fileSize = inp.readLong()
                    val lastModified = inp.readLong()
                    val charsetName = inp.readUTF()
                    val bomOffset = inp.readInt()
                    val signature = inp.readUTF()
                    val totalLines = inp.readInt()
                    val suggestedTitle = inp.readUTF()
                    val chunkCount = inp.readInt()
                    if (chunkCount <= 0 || chunkCount > MAX_SANE_CHUNKS) return null
                    val chunkBytes = LongArray(chunkCount)
                    val chunkLines = IntArray(chunkCount)
                    for (i in 0 until chunkCount) {
                        chunkBytes[i] = inp.readLong()
                        chunkLines[i] = inp.readInt()
                    }
                    val headingCount = inp.readInt()
                    if (headingCount < 0 || headingCount > MAX_SANE_HEADINGS) return null
                    val sources = HeadingSource.entries
                    val headings = ArrayList<TextHeadingEntry>(headingCount)
                    for (i in 0 until headingCount) {
                        val lineIdx = inp.readInt()
                        val byteOffset = inp.readLong()
                        val level = inp.readInt()
                        val text = inp.readUTF()
                        val srcOrd = inp.readByte().toInt().coerceIn(0, sources.lastIndex)
                        headings += TextHeadingEntry(lineIdx, byteOffset, level, text, sources[srcOrd])
                    }
                    TextBookIndex(
                        version = version,
                        fileSizeBytes = fileSize,
                        lastModifiedEpochMs = lastModified,
                        charsetName = charsetName,
                        bomOffset = bomOffset,
                        headingRuleSignature = signature,
                        totalLines = totalLines,
                        chunkStartBytes = chunkBytes,
                        chunkStartLines = chunkLines,
                        headings = headings,
                        suggestedTitle = suggestedTitle,
                    )
                }
            }.getOrNull()
        }

        private const val MAX_SANE_CHUNKS = 2_000_000
        private const val MAX_SANE_HEADINGS = 500_000
    }
}

/** Single whole-book text search hit returned by [TextBookIndexer.searchAll]. */
data class TextBookSearchHit(
    val lineIndex: Int,
    val snippet: String,
    val chapterTitle: String,
    val progression: Double,
    val matchStartInSnippet: Int,
    val matchEndInSnippet: Int,
    val charOffsetInLine: Int = 0,
)

/** A decoded contiguous slice of chunks ready for fast viewport pagination. */
data class TextBookWindow(
    val startChunk: Int,
    val endChunkInclusive: Int,
    val totalChunks: Int,
    val startByteOffset: Long,
    val endByteOffset: Long,
    val fileSizeBytes: Long,
    val startLineIndex: Int,
    val endLineIndexExclusive: Int,
    val totalLines: Int,
    val analyzedBook: AnalyzedTextBook,
    // A percentage seek across blank chunks may resolve outside this window.
    val resolvedForLine: Int? = null,
    private val progressionEndExclusive: Int = endLineIndexExclusive,
) {
    fun coversProgressionTarget(line: Int): Boolean = line == resolvedForLine || line in startLineIndex until progressionEndExclusive

    val hasMoreBefore: Boolean get() = startChunk > 0
    val hasMoreAfter: Boolean get() = endChunkInclusive < totalChunks - 1
}

/**
 * Pure-Kotlin streaming indexer and random-access window reader for TXT books.
 * Handles files of any size (from 1 KB to 200+ MB) with bounded O(window) memory,
 * strict multibyte-safe line boundaries, and automatic cache validation.
 */
object TextBookIndexer {
    const val DEFAULT_CHUNK_TARGET_BYTES = 64 * 1024
    private const val SAMPLE_BYTES = 64 * 1024
    private const val MAX_SINGLE_BLOCK_CHARS = 1_200
    private const val MAX_SUGGESTED_TITLE_LENGTH = 80
    private const val MAX_TITLE_SCAN_LINES = 20

    fun headingRuleSignature(config: HeadingRuleConfig): String {
        val raw =
            buildString {
                append(config.detectChaptersEnabled).append('|')
                append(config.detectionMode.name).append('|')
                append(config.suggestTitleEnabled).append('|')
                append(config.preset.name).append('|')
                append(config.customRegex).append('|')
                append(config.acceptedLlmHeadingLines.sorted().joinToString(",")).append('|')
                append(config.rejectedLlmHeadingLines.sorted().joinToString(","))
            }
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return digest.take(8).joinToString("") { "%02x".format(it) }
    }

    // Sample the start, middle and end for missing timestamps and second-resolution provider times.
    // An edit entirely between samples can still go undetected.
    private fun cacheSignature(
        source: SeekableTextSource,
        config: HeadingRuleConfig,
        forcedCharsetName: String? = null,
    ): String {
        val rules =
            buildString {
                append(headingRuleSignature(config))
                if (!forcedCharsetName.isNullOrBlank()) {
                    append("|cs=").append(forcedCharsetName.trim())
                }
            }
        val coarseTime = source is FileChannelSeekableTextSource && source.lastModifiedEpochMs % 1000L == 0L
        if ((source.lastModifiedEpochMs > 0L && !coarseTime) || source.length <= 0L) return rules
        val digest = MessageDigest.getInstance("SHA-256")
        val sampleSize = if (source.length <= 12 * 1024) source.length.toInt() else 4096
        val buffer = ByteArray(sampleSize)
        val last = source.length - buffer.size
        val offsets = if (last == 0L) longArrayOf(0L) else longArrayOf(0L, last / 2, last)
        for (offset in offsets) {
            source.readRange(offset, buffer, sampleSize)
            digest.update(buffer)
        }
        return rules + ":" + digest.digest().take(8).joinToString("") { "%02x".format(it) }
    }

    fun readCachedIndexIfValid(
        source: SeekableTextSource,
        cacheFile: File?,
        config: HeadingRuleConfig,
        forcedCharsetName: String? = null,
    ): TextBookIndex? {
        if (cacheFile == null || source.length <= 0L) return null
        val cached = TextBookIndex.readFrom(cacheFile) ?: return null
        val sig = cacheSignature(source, config, forcedCharsetName)
        return cached.takeIf { it.matches(source.length, source.lastModifiedEpochMs, sig) }
    }

    fun loadOrBuildIndex(
        source: SeekableTextSource,
        cacheFile: File?,
        fallbackFileName: String,
        config: HeadingRuleConfig,
        targetChunkBytes: Int = DEFAULT_CHUNK_TARGET_BYTES,
        forcedCharsetName: String? = null,
        onProgress: ((Float) -> Unit)? = null,
    ): TextBookIndex {
        val sig = cacheSignature(source, config, forcedCharsetName)
        if (cacheFile != null && source.length > 0L) {
            val cached = TextBookIndex.readFrom(cacheFile)
            if (cached != null && cached.matches(source.length, source.lastModifiedEpochMs, sig)) {
                return cached
            }
        }
        val built =
            buildIndex(
                source = source,
                fallbackFileName = fallbackFileName,
                config = config,
                targetChunkBytes = targetChunkBytes,
                forcedCharsetName = forcedCharsetName,
                onProgress = onProgress,
            )
        if (cacheFile != null && source.length > 0L) {
            runCatching { built.writeTo(cacheFile) }
        }
        return built
    }

    fun buildIndex(
        source: SeekableTextSource,
        fallbackFileName: String,
        config: HeadingRuleConfig,
        targetChunkBytes: Int = DEFAULT_CHUNK_TARGET_BYTES,
        forcedCharsetName: String? = null,
        onProgress: ((Float) -> Unit)? = null,
    ): TextBookIndex {
        val sig = cacheSignature(source, config, forcedCharsetName)
        val fileLen = source.length
        val cleanFallback =
            fallbackFileName
                .substringBeforeLast('.')
                .trim()
                .ifBlank { "Untitled Book" }

        if (fileLen <= 0L) {
            return TextBookIndex(
                version = TextBookIndex.FORMAT_VERSION,
                fileSizeBytes = 0L,
                lastModifiedEpochMs = source.lastModifiedEpochMs,
                charsetName = Charsets.UTF_8.name(),
                bomOffset = 0,
                headingRuleSignature = sig,
                totalLines = 0,
                chunkStartBytes = longArrayOf(0L),
                chunkStartLines = intArrayOf(0),
                headings = emptyList(),
                suggestedTitle = cleanFallback,
            )
        }

        val probeSize = minOf(fileLen, SAMPLE_BYTES.toLong()).toInt()
        val probe = ByteArray(probeSize)
        source.readRange(0L, probe, probeSize)
        val detected = TextEncodingDetector.detectCharset(probe, hasMoreBytes = fileLen > probeSize)
        if (detected.isBinary) {
            error("This file appears to be binary rather than plain text.")
        }

        val resolvedForcedCharset =
            forcedCharsetName
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?.let { name -> runCatching { Charset.forName(name) }.getOrNull() }
        var activeCharset = resolvedForcedCharset ?: detected.charset
        val bomOffset =
            if (resolvedForcedCharset != null && resolvedForcedCharset != detected.charset) {
                0
            } else {
                detected.bomOffset
            }

        // Single-pass index build; restarts at most once if an ASCII-only head hid a legacy encoding.
        var retriedEncoding = false
        while (true) {
            val sampleText =
                decodeLenientBytes(
                    probe,
                    (probeSize - bomOffset).coerceAtLeast(0),
                    activeCharset,
                    bomOffset,
                )
            val headingMatcher =
                TextBookAnalyzer
                    .resolveMatcher(
                        sampleLines = normalizeWindowLines(sampleText),
                        format = BookFormat.TXT,
                        config = config,
                    ).getOrNull()
            val result =
                scanFileForIndex(
                    source = source,
                    bomOffset = bomOffset,
                    charset = activeCharset,
                    allowEncodingRetry =
                        resolvedForcedCharset == null &&
                            !retriedEncoding &&
                            detected.bomOffset == 0 &&
                            activeCharset == Charsets.UTF_8,
                    targetChunkBytes = targetChunkBytes.coerceAtLeast(256),
                    headingMatcher = headingMatcher,
                    cleanFallback = cleanFallback,
                    suggestTitleEnabled = config.suggestTitleEnabled,
                    onProgress = onProgress,
                )
            if (result.retryCharset != null) {
                activeCharset = result.retryCharset
                retriedEncoding = true
                continue
            }
            return TextBookIndex(
                version = TextBookIndex.FORMAT_VERSION,
                fileSizeBytes = fileLen,
                lastModifiedEpochMs = source.lastModifiedEpochMs,
                charsetName = activeCharset.name(),
                bomOffset = bomOffset,
                headingRuleSignature = sig,
                totalLines = result.totalLines,
                chunkStartBytes = result.chunkStartBytes,
                chunkStartLines = result.chunkStartLines,
                headings = result.headings,
                suggestedTitle = result.suggestedTitle,
            )
        }
    }

    private data class ScanResult(
        val totalLines: Int,
        val chunkStartBytes: LongArray,
        val chunkStartLines: IntArray,
        val headings: List<TextHeadingEntry>,
        val suggestedTitle: String,
        val retryCharset: Charset? = null,
    )

    private fun scanFileForIndex(
        source: SeekableTextSource,
        bomOffset: Int,
        charset: Charset,
        allowEncodingRetry: Boolean,
        targetChunkBytes: Int,
        headingMatcher: CompiledHeadingMatcher?,
        cleanFallback: String,
        suggestTitleEnabled: Boolean,
        onProgress: ((Float) -> Unit)?,
    ): ScanResult {
        val fileLen = source.length
        val unitSize = lineSeparatorUnitSize(charset)
        val valueOffset = if (unitSize > 1 && isUtfBe(charset)) unitSize - 1 else 0
        val chunkBytes = mutableListOf<Long>()
        val chunkLines = mutableListOf<Int>()
        val headings = mutableListOf<TextHeadingEntry>()
        val openingLines = mutableListOf<String>()

        chunkBytes += bomOffset.toLong()
        chunkLines += 0

        val readBuf = ByteArray(maxOf(targetChunkBytes, SAMPLE_BYTES))
        var offset = bomOffset.toLong()
        var currentLine = 0
        var lastChunkByte = offset
        var prevLineBlank = true
        val leftover = java.io.ByteArrayOutputStream()

        while (offset < fileLen) {
            val read = minOf(fileLen - offset, readBuf.size.toLong()).toInt()
            source.readRange(offset, readBuf, read)

            val isEof = (offset + read) >= fileLen
            val chunkData: ByteArray
            val dataBaseOffset: Long
            if (leftover.size() == 0) {
                chunkData = readBuf
                dataBaseOffset = offset
            } else {
                leftover.write(readBuf, 0, read)
                chunkData = leftover.toByteArray()
                dataBaseOffset = offset - (chunkData.size - read)
                leftover.reset()
            }
            val dataLen = if (chunkData === readBuf) read else chunkData.size

            var forcedBreak = false
            val processEnd =
                if (isEof) {
                    dataLen
                } else {
                    val lastLfEnd = findLastNewlineEnd(chunkData, dataLen, unitSize, valueOffset)
                    if (lastLfEnd > 0) {
                        leftover.write(chunkData, lastLfEnd, dataLen - lastLfEnd)
                        lastLfEnd
                    } else {
                        // Very long single line without newline — keep accumulating until a newline or EOF,
                        // unless it exceeds a safe cap (4 MB), in which case flush to bound RAM.
                        if (dataLen < MAX_UNBROKEN_LINE_BYTES) {
                            leftover.write(chunkData, 0, dataLen)
                            offset += read
                            continue
                        }
                        forcedBreak = true
                        val cut = completeCharacterEnd(chunkData, dataLen, charset)
                        leftover.write(chunkData, cut, dataLen - cut)
                        cut
                    }
                }

            val slice =
                if (processEnd == chunkData.size) {
                    chunkData
                } else {
                    chunkData.copyOf(processEnd)
                }

            if (allowEncodingRetry && !TextEncodingDetector.isPureAscii(slice)) {
                val redetect = TextEncodingDetector.detectCharset(slice, hasMoreBytes = !isEof)
                if (redetect.charset != charset && !redetect.isBinary) {
                    return ScanResult(0, LongArray(0), IntArray(0), emptyList(), cleanFallback, retryCharset = redetect.charset)
                }
            }

            // Record a new chunk start before scanning this aligned slice if we passed target size.
            if (dataBaseOffset - lastChunkByte >= targetChunkBytes && dataBaseOffset > chunkBytes.last()) {
                chunkBytes += dataBaseOffset
                chunkLines += currentLine
                lastChunkByte = dataBaseOffset
            }

            val decoded = normalizeLineEndings(decodeLenientBytes(slice, processEnd, charset))
            var lineStartInDecoded = 0
            var byteCursor = dataBaseOffset
            var scanPos = 0
            val len = decoded.length

            while (scanPos <= len) {
                val isLineEnd = scanPos == len || decoded[scanPos] == '\n'
                if (isLineEnd) {
                    val isTrailingEmptyAtSliceEnd = scanPos == len && decoded.endsWith('\n')
                    if (!isTrailingEmptyAtSliceEnd) {
                        val lineText = decoded.substring(lineStartInDecoded, scanPos)
                        if (openingLines.size < MAX_TITLE_SCAN_LINES) {
                            openingLines += lineText
                        }
                        if (headingMatcher != null) {
                            val trimmed = lineText.trim()
                            if (trimmed.isNotEmpty() &&
                                headingMatcher.matchesLine(
                                    line = lineText,
                                    prevBlank = prevLineBlank,
                                    nextBlank = true,
                                    isMarkdown = false,
                                )
                            ) {
                                headings +=
                                    TextHeadingEntry(
                                        lineIndex = currentLine,
                                        byteOffset = byteCursor,
                                        level = 2,
                                        text = trimmed,
                                        source = HeadingSource.PATTERN,
                                    )
                            }
                        }
                        prevLineBlank = lineText.isBlank()
                        if (scanPos < len) {
                            val nextByte = advancePastNewlineByte(chunkData, byteCursor - dataBaseOffset, processEnd, unitSize, valueOffset)
                            if (nextByte > 0) {
                                val absNext = dataBaseOffset + nextByte
                                if (byteCursor - lastChunkByte >= targetChunkBytes && absNext < fileLen) {
                                    chunkBytes += absNext
                                    chunkLines += currentLine + 1
                                    lastChunkByte = absNext
                                }
                                byteCursor = absNext
                            }
                        }
                        currentLine += 1
                    }
                    lineStartInDecoded = scanPos + 1
                }
                scanPos += 1
            }

            if (forcedBreak) {
                lastChunkByte = dataBaseOffset + processEnd
                chunkBytes += lastChunkByte
                chunkLines += currentLine
            }
            offset += read
            if (onProgress != null && fileLen > 0L) {
                onProgress((offset.toFloat() / fileLen).coerceIn(0f, 1f))
            }
        }

        // Flush any leftover bytes at EOF.
        if (leftover.size() > 0) {
            val tail = leftover.toByteArray()
            val decoded = decodeLenientBytes(tail, tail.size, charset)
            if (decoded.isNotEmpty()) {
                if (openingLines.size < MAX_TITLE_SCAN_LINES) {
                    openingLines += decoded.trimEnd('\r', '\n')
                }
                currentLine += 1
            }
        }

        val title =
            if (suggestTitleEnabled) {
                suggestTitleFromLines(openingLines, cleanFallback)
            } else {
                cleanFallback
            }

        return ScanResult(
            totalLines = currentLine.coerceAtLeast(1),
            chunkStartBytes = chunkBytes.toLongArray(),
            chunkStartLines = chunkLines.toIntArray(),
            headings = headings,
            suggestedTitle = title,
        )
    }

    /**
     * Reads and parses only chunks from `startChunk` through `endChunkInclusive` using an O(1) seek on [source].
     * Line indices and progression values match the global full-file index.
     */
    fun readWindow(
        source: SeekableTextSource,
        index: TextBookIndex,
        startChunk: Int,
        endChunkInclusive: Int,
        format: BookFormat = BookFormat.TXT,
    ): TextBookWindow {
        val safeStart = startChunk.coerceIn(0, (index.chunkCount - 1).coerceAtLeast(0))
        val safeEnd = endChunkInclusive.coerceIn(safeStart, (index.chunkCount - 1).coerceAtLeast(0))
        val startByte = index.chunkStartBytes[safeStart]
        val endByte = index.chunkEndByte(safeEnd)
        val byteLen = (endByte - startByte).coerceAtLeast(0L).toInt()
        val buf = ByteArray(byteLen)
        source.readRange(startByte, buf, byteLen)
        val charset = runCatching { Charset.forName(index.charsetName) }.getOrDefault(Charsets.UTF_8)
        // A capped unbroken line creates a logical line break without a newline byte.
        // Preserve the same chunk boundaries used by indexing and whole-book search.
        val lines =
            if (safeStart == safeEnd || byteLen < MAX_UNBROKEN_LINE_BYTES) {
                normalizeWindowLines(decodeLenientBytes(buf, byteLen, charset))
            } else {
                (safeStart..safeEnd).flatMap { chunk ->
                    val start = index.chunkStartBytes[chunk]
                    val length = (index.chunkEndByte(chunk) - start).toInt()
                    normalizeWindowLines(decodeLenientBytes(buf, length, charset, (start - startByte).toInt()))
                }
            }
        val baseLine = index.chunkStartLines[safeStart]
        val headingByLine =
            index.headings
                .asSequence()
                .filter { it.lineIndex in baseLine until (baseLine + lines.size) }
                .associateBy { it.lineIndex }

        val totalLines = maxOf(index.totalLines, baseLine + lines.size, 1)
        val blocks = ArrayList<TextBlock>(lines.size)
        var blockIdx = 0
        for (i in lines.indices) {
            val line = lines[i]
            val globalLine = baseLine + i
            val progression = globalLine.toDouble() / totalLines
            val heading = headingByLine[globalLine]
            if (heading != null) {
                blocks +=
                    TextBlock.Heading(
                        index = blockIdx++,
                        lineIndex = globalLine,
                        progression = progression,
                        level = heading.level,
                        text = heading.text,
                        source = heading.source,
                    )
                continue
            }
            if (line.isBlank()) continue
            val trimmed = line.trimEnd()
            var offset = 0
            for (piece in splitOversizedParagraph(trimmed, MAX_SINGLE_BLOCK_CHARS)) {
                blocks +=
                    TextBlock.Paragraph(
                        index = blockIdx++,
                        lineIndex = globalLine,
                        progression = progression,
                        text = piece,
                        lineOffset = offset,
                    )
                offset += piece.length
            }
        }

        val analyzed =
            AnalyzedTextBook(
                blocks = blocks,
                tocItems = index.toTocItems(),
                headings = index.toDetectedHeadings(),
                suggestedTitle = index.suggestedTitle,
            )

        return TextBookWindow(
            startChunk = safeStart,
            endChunkInclusive = safeEnd,
            totalChunks = index.chunkCount,
            startByteOffset = startByte,
            endByteOffset = endByte,
            fileSizeBytes = index.fileSizeBytes,
            startLineIndex = baseLine,
            endLineIndexExclusive = baseLine + lines.size,
            totalLines = totalLines,
            analyzedBook = analyzed,
            // A blank tail may lead to the next passage in a later chunk.
            progressionEndExclusive =
                if (safeEnd < index.chunkCount - 1) {
                    blocks.lastOrNull()?.lineIndex?.plus(1) ?: baseLine
                } else {
                    baseLine + lines.size
                },
        )
    }

    /** Builds a tiny first-chunk bootstrap index for immediate non-blocking display while full indexing runs. */
    fun buildQuickBootstrapIndex(
        source: SeekableTextSource,
        fallbackFileName: String,
        config: HeadingRuleConfig,
        targetChunkBytes: Int = DEFAULT_CHUNK_TARGET_BYTES,
        forcedCharsetName: String? = null,
    ): TextBookIndex {
        val fileLen = source.length
        val cleanFallback =
            fallbackFileName
                .substringBeforeLast('.')
                .trim()
                .ifBlank { "Untitled Book" }
        val sig = cacheSignature(source, config, forcedCharsetName)
        if (fileLen <= 0L) {
            return TextBookIndex(
                version = TextBookIndex.FORMAT_VERSION,
                fileSizeBytes = 0L,
                lastModifiedEpochMs = source.lastModifiedEpochMs,
                charsetName = Charsets.UTF_8.name(),
                bomOffset = 0,
                headingRuleSignature = sig,
                totalLines = 0,
                chunkStartBytes = longArrayOf(0L),
                chunkStartLines = intArrayOf(0),
                headings = emptyList(),
                suggestedTitle = cleanFallback,
            )
        }
        val probeSize = minOf(fileLen, SAMPLE_BYTES.toLong()).toInt()
        val probe = ByteArray(probeSize)
        source.readRange(0L, probe, probeSize)
        val detected = TextEncodingDetector.detectCharset(probe, hasMoreBytes = fileLen > probeSize)
        if (detected.isBinary) {
            error("This file appears to be binary rather than plain text.")
        }
        val resolvedForced =
            forcedCharsetName
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?.let { name -> runCatching { Charset.forName(name) }.getOrNull() }
        val charset = resolvedForced ?: detected.charset
        val bomOffset =
            if (resolvedForced != null && resolvedForced != detected.charset) {
                0
            } else {
                detected.bomOffset
            }
        val chunkBytes = mutableListOf(bomOffset.toLong())
        val chunkLines = mutableListOf(0)
        val step = targetChunkBytes.coerceAtLeast(16 * 1024).toLong()
        var pos = bomOffset.toLong() + step
        var approxLine = 0
        val unitSize = lineSeparatorUnitSize(charset)
        val valueOffset = if (unitSize > 1 && isUtfBe(charset)) unitSize - 1 else 0
        // Count real lines in chunk 0 only, so bootstrap display shows accurate opening blocks.
        val firstChunkLen = minOf(fileLen - bomOffset.toLong(), step).toInt().coerceAtLeast(0)
        if (firstChunkLen > 0) {
            val firstBuf = ByteArray(firstChunkLen)
            source.readRange(bomOffset.toLong(), firstBuf, firstChunkLen)
            var idx = 0
            while (idx + unitSize <= firstChunkLen) {
                if (firstBuf[idx + valueOffset].toInt() == '\n'.code) approxLine++
                idx += unitSize
            }
            // Align chunk 0 end cleanly to a newline boundary when there is more file data.
            if (bomOffset.toLong() + firstChunkLen < fileLen) {
                var back = firstChunkLen - unitSize
                while (back >= 0) {
                    if (firstBuf[back + valueOffset].toInt() == '\n'.code) {
                        pos = bomOffset.toLong() + back + unitSize
                        break
                    }
                    back -= unitSize
                }
            }
        }
        if (pos < fileLen) {
            chunkBytes += pos
            chunkLines += approxLine.coerceAtLeast(1)
        }
        return TextBookIndex(
            version = TextBookIndex.FORMAT_VERSION,
            fileSizeBytes = fileLen,
            lastModifiedEpochMs = source.lastModifiedEpochMs,
            charsetName = charset.name(),
            bomOffset = bomOffset,
            headingRuleSignature = sig,
            totalLines = approxLine.coerceAtLeast(1),
            chunkStartBytes = chunkBytes.toLongArray(),
            chunkStartLines = chunkLines.toIntArray(),
            headings = emptyList(),
            suggestedTitle = cleanFallback,
        )
    }

    /** Reads raw leading bytes (un-decoded) so encoding ranking can compare all charsets. */
    fun readRawSample(
        source: SeekableTextSource,
        maxBytes: Int = SAMPLE_BYTES,
    ): ByteArray {
        val toRead = minOf(source.length, maxBytes.toLong()).toInt()
        if (toRead <= 0) return ByteArray(0)
        val buf = ByteArray(toRead)
        val ok = source.readRange(0L, buf, toRead)
        return if (ok) buf else ByteArray(0)
    }

    /** Reads a bounded range of 0-based lines for AI gap scanning without loading the whole file. */
    fun readLineRange(
        source: SeekableTextSource,
        index: TextBookIndex,
        startLine: Int,
        endLine: Int,
        maxChars: Int = 24_000,
    ): String {
        if (index.totalLines <= 0 || endLine < startLine) return ""
        val safeStart = startLine.coerceIn(0, index.totalLines - 1)
        val safeEnd = endLine.coerceIn(safeStart, index.totalLines - 1)
        val startChunk = index.findChunkForLine(safeStart)
        val endChunk = index.findChunkForLine(safeEnd)
        val charset = runCatching { Charset.forName(index.charsetName) }.getOrDefault(Charsets.UTF_8)
        val out = StringBuilder()
        for (chunkIdx in startChunk..endChunk) {
            if (out.length >= maxChars) break
            val byteStart = index.chunkStartBytes[chunkIdx]
            val byteEnd = index.chunkEndByte(chunkIdx)
            val byteLen = (byteEnd - byteStart).coerceAtLeast(0L).toInt()
            if (byteLen <= 0) continue
            val buf = ByteArray(byteLen)
            source.readRange(byteStart, buf, byteLen)
            val lines = normalizeWindowLines(decodeLenientBytes(buf, byteLen, charset))
            val baseLine = index.chunkStartLines[chunkIdx]
            for (i in lines.indices) {
                val globalLine = baseLine + i
                if (globalLine < safeStart) continue
                if (globalLine > safeEnd || out.length >= maxChars) break
                out
                    .append(globalLine)
                    .append(": ")
                    .append(lines[i])
                    .append('\n')
            }
        }
        return out.toString()
    }

    /** Reads a bounded leading sample for live previewing in the Heading Rules sheet. */
    fun readSampleText(
        source: SeekableTextSource,
        index: TextBookIndex,
        maxBytes: Int = 128 * 1024,
    ): String {
        val avail = (source.length - index.bomOffset).coerceAtLeast(0L)
        val toRead = minOf(avail, maxBytes.toLong()).toInt()
        if (toRead <= 0) return ""
        val buf = ByteArray(toRead)
        source.readRange(index.bomOffset.toLong(), buf, toRead)
        val charset = runCatching { Charset.forName(index.charsetName) }.getOrDefault(Charsets.UTF_8)
        return decodeLenientBytes(buf, toRead, charset)
    }

    /**
     * Streams across every chunk of [source] to search the entire TXT book with O(chunk) memory.
     * Supports 1-character queries for non-ASCII (e.g. CJK) and 2+ characters for pure ASCII.
     */
    fun searchAll(
        source: SeekableTextSource,
        index: TextBookIndex,
        query: String,
        maxResults: Int = DEFAULT_SEARCH_MAX_RESULTS,
        snippetRadius: Int = DEFAULT_SEARCH_SNIPPET_RADIUS,
        isCancelled: () -> Boolean = { false },
    ): List<TextBookSearchHit> {
        val needle = query.trim()
        if (needle.isEmpty() || maxResults <= 0) return emptyList()
        val hasNonAscii = needle.any { it.code > 0x7F }
        if (!hasNonAscii && needle.length < 2) return emptyList()

        val charset = runCatching { Charset.forName(index.charsetName) }.getOrDefault(Charsets.UTF_8)
        val hits = mutableListOf<TextBookSearchHit>()
        val headings = index.headings
        var buf = ByteArray(0)

        for (chunkIdx in 0 until index.chunkCount) {
            if (isCancelled() || hits.size >= maxResults) break
            val startByte = index.chunkStartBytes[chunkIdx]
            val endByte = index.chunkEndByte(chunkIdx)
            val byteLen = (endByte - startByte).coerceAtLeast(0L).toInt()
            if (byteLen <= 0) continue
            if (buf.size < byteLen) {
                buf = ByteArray(byteLen)
            }
            if (!source.readRange(startByte, buf, byteLen, isCancelled)) return hits
            if (isCancelled()) return hits
            val decoded = decodeLenientBytes(buf, byteLen, charset)
            val lines = normalizeWindowLines(decoded)
            val baseLine = index.chunkStartLines[chunkIdx]
            for (i in lines.indices) {
                if (hits.size >= maxResults) break
                val rawLine = lines[i]
                if (rawLine.isEmpty()) continue
                var searchFrom = 0
                while (hits.size < maxResults) {
                    if (isCancelled()) return hits
                    val idx = rawLine.indexOf(needle, startIndex = searchFrom, ignoreCase = true)
                    if (idx < 0) break
                    val globalLine = baseLine + i
                    var start = (idx - snippetRadius).coerceAtLeast(0)
                    var end = (idx + needle.length + snippetRadius).coerceAtMost(rawLine.length)
                    if (start > 0 && rawLine[start].isLowSurrogate()) start--
                    if (end < rawLine.length && rawLine[end].isLowSurrogate()) end++
                    val prefix = if (start > 0) "…" else ""
                    val suffix = if (end < rawLine.length) "…" else ""
                    val rawSlice = rawLine.substring(start, end).replace('\n', ' ')
                    val leadingTrim = rawSlice.indexOfFirst { !it.isWhitespace() }.coerceAtLeast(0)
                    val body = rawSlice.trim()
                    val snippet = prefix + body + suffix
                    val matchStart = (prefix.length + (idx - start) - leadingTrim).coerceIn(0, snippet.length)
                    val matchEnd = (matchStart + needle.length).coerceIn(matchStart, snippet.length)
                    val chapter = findHeadingTitleForLine(headings, globalLine)
                    val progression = index.lineToProgression(globalLine)
                    hits +=
                        TextBookSearchHit(
                            lineIndex = globalLine,
                            snippet = snippet,
                            chapterTitle = chapter,
                            progression = progression,
                            matchStartInSnippet = matchStart,
                            matchEndInSnippet = matchEnd,
                            charOffsetInLine = idx,
                        )
                    searchFrom = idx + needle.length.coerceAtLeast(1)
                }
            }
        }
        return hits
    }

    // A short read is legal. Only cancellation may leave a requested range incomplete.
    private fun SeekableTextSource.readRange(
        offset: Long,
        buffer: ByteArray,
        count: Int,
        isCancelled: () -> Boolean = { false },
    ): Boolean {
        var filled = 0
        var target = buffer
        while (filled < count) {
            if (isCancelled()) return false
            val read = readAt(offset + filled, target, minOf(target.size, count - filled))
            if (read <= 0) throw EOFException("Incomplete TXT range")
            if (filled > 0) target.copyInto(buffer, filled, 0, read)
            filled += read
            if (filled < count && target === buffer) target = ByteArray(minOf(count - filled, DEFAULT_BUFFER_SIZE))
        }
        return true
    }

    private fun findHeadingTitleForLine(
        headings: List<TextHeadingEntry>,
        lineIndex: Int,
    ): String {
        if (headings.isEmpty()) return ""
        var lo = 0
        var hi = headings.lastIndex
        var best = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (headings[mid].lineIndex <= lineIndex) {
                best = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        return if (best >= 0) headings[best].text else ""
    }

    private const val DEFAULT_SEARCH_MAX_RESULTS = 200
    private const val DEFAULT_SEARCH_SNIPPET_RADIUS = 36

    private fun lineSeparatorUnitSize(charset: Charset): Int =
        when (charset.name().uppercase()) {
            "UTF-16LE", "UTF-16BE", "UTF-16" -> 2
            "UTF-32LE", "UTF-32BE", "UTF-32" -> 4
            else -> 1
        }

    private fun isUtfBe(charset: Charset): Boolean = charset.name().uppercase().endsWith("BE")

    // A UTF-16/32 separator must have the control byte in the low-order position.
    private fun separatorAt(
        bytes: ByteArray,
        start: Int,
        unitSize: Int,
        valueOffset: Int,
    ): Byte {
        val value = bytes[start + valueOffset]
        if (value != LF_BYTE && value != CR_BYTE) return ZERO_BYTE
        for (offset in 0 until unitSize) {
            if (offset != valueOffset && bytes[start + offset] != ZERO_BYTE) return ZERO_BYTE
        }
        return value
    }

    private fun findLastNewlineEnd(
        bytes: ByteArray,
        length: Int,
        unitSize: Int,
        valueOffset: Int,
    ): Int {
        val alignedLen = (length / unitSize) * unitSize
        var i = alignedLen - unitSize
        while (i >= 0) {
            val separator = separatorAt(bytes, i, unitSize, valueOffset)
            // Keep a terminal CR until the next read can distinguish CR from CRLF.
            if (separator == LF_BYTE || (separator == CR_BYTE && i + unitSize < alignedLen)) return i + unitSize
            i -= unitSize
        }
        return -1
    }

    private fun advancePastNewlineByte(
        bytes: ByteArray,
        relStart: Long,
        end: Int,
        unitSize: Int,
        valueOffset: Int,
    ): Int {
        var i = relStart.toInt().coerceAtLeast(0)
        while (i + unitSize <= end) {
            val separator = separatorAt(bytes, i, unitSize, valueOffset)
            i += unitSize
            if (separator == LF_BYTE) return i
            if (separator == CR_BYTE) {
                val paired = i + unitSize <= end && separatorAt(bytes, i, unitSize, valueOffset) == LF_BYTE
                return if (paired) i + unitSize else i
            }
        }
        return -1
    }

    // With endOfInput=false the decoder leaves an incomplete trailing character unread.
    private fun completeCharacterEnd(
        bytes: ByteArray,
        length: Int,
        charset: Charset,
    ): Int {
        val input = ByteBuffer.wrap(bytes, 0, length)
        val output = CharBuffer.allocate(8192)
        val decoder =
            charset
                .newDecoder()
                .onMalformedInput(CodingErrorAction.REPLACE)
                .onUnmappableCharacter(CodingErrorAction.REPLACE)
        while (decoder.decode(input, output, false).isOverflow) output.clear()
        return input.position()
    }

    private fun decodeLenientBytes(
        bytes: ByteArray,
        length: Int,
        charset: Charset,
        offset: Int = 0,
    ): String =
        runCatching {
            val decoder =
                charset
                    .newDecoder()
                    .onMalformedInput(CodingErrorAction.REPLACE)
                    .onUnmappableCharacter(CodingErrorAction.REPLACE)
            decoder.decode(ByteBuffer.wrap(bytes, offset, length)).toString()
        }.getOrElse { String(bytes, offset, length, Charsets.UTF_8) }

    private fun normalizeLineEndings(raw: String): String = if ('\r' in raw) raw.replace("\r\n", "\n").replace('\r', '\n') else raw

    private fun normalizeWindowLines(raw: String): List<String> {
        val cleaned = normalizeLineEndings(raw.removePrefix("\uFEFF"))
        val withoutTrailingEmpty = if (cleaned.endsWith('\n')) cleaned.dropLast(1) else cleaned
        return if (cleaned.isEmpty()) emptyList() else withoutTrailingEmpty.split('\n')
    }

    private fun String.isDecimalPoint(index: Int): Boolean =
        this[index] == '.' && getOrNull(index - 1)?.isDigit() == true && getOrNull(index + 1)?.isDigit() == true

    internal fun splitOversizedParagraph(
        text: String,
        maxChars: Int,
    ): List<String> {
        if (text.length <= maxChars) return listOf(text)
        val chunks = mutableListOf<String>()
        var start = 0
        while (start < text.length) {
            val hardEnd = minOf(text.length, start + maxChars)
            if (hardEnd == text.length) {
                chunks += text.substring(start)
                break
            }
            var split = hardEnd
            for (i in hardEnd downTo maxOf(start + maxChars / 2, start + 1)) {
                val ch = text[i - 1]
                if (ch in "。！？.!?\n " && !text.isDecimalPoint(i - 1)) {
                    split = i
                    break
                }
            }
            // Without whitespace (e.g. Chinese prose), move a straddling number to the next block.
            if (split == hardEnd && (text[split].isDigit() || text.isDecimalPoint(split))) {
                var numberStart = split
                while (numberStart > start && (text[numberStart - 1].isDigit() || text.isDecimalPoint(numberStart - 1))) {
                    numberStart--
                }
                if (numberStart > start) split = numberStart
            }
            if (text[split - 1].isHighSurrogate() && text[split].isLowSurrogate()) split--
            chunks += text.substring(start, split)
            start = split
        }
        return chunks.filter { it.isNotEmpty() }
    }

    private fun suggestTitleFromLines(
        lines: List<String>,
        cleanFallback: String,
    ): String {
        val candidates = lines.map { it.trim() }.filter { it.isNotEmpty() }
        val firstLine = candidates.firstOrNull() ?: return cleanFallback
        if (TextEncodingDetector.looksGarbled(firstLine)) return cleanFallback
        val opening =
            candidates.firstOrNull { line ->
                line.length in 2..MAX_SUGGESTED_TITLE_LENGTH &&
                    !line.startsWith("#") &&
                    !TextEncodingDetector.looksGarbled(line) &&
                    line.count { it == '.' || it == '!' || it == '?' || it == '。' } < 2 &&
                    !(line.endsWith(".") && !line.startsWith("Chapter", ignoreCase = true))
            }
        return opening?.take(MAX_SUGGESTED_TITLE_LENGTH) ?: cleanFallback
    }

    private const val CR_BYTE: Byte = 0x0D
    private const val LF_BYTE: Byte = 0x0A
    private const val ZERO_BYTE: Byte = 0x00
    private const val MAX_UNBROKEN_LINE_BYTES = 4 * 1024 * 1024
}

/**
 * Stateful random-access session over an indexed TXT file with a bounded LRU chunk cache.
 * Keeps active window reads O(window) so both 2 MB and 200 MB books turn pages instantaneously.
 */
class IndexedTextBookSession(
    private val source: SeekableTextSource,
    val index: TextBookIndex,
    val format: BookFormat = BookFormat.TXT,
    private val windowRadiusChunks: Int = DEFAULT_WINDOW_RADIUS,
    private val maxWindowChunks: Int = DEFAULT_MAX_WINDOW_CHUNKS,
) : Closeable {
    private val sourceLock = Any()

    fun openWindowForChunk(centerChunk: Int): TextBookWindow {
        val start = (centerChunk - windowRadiusChunks).coerceAtLeast(0)
        val end = (centerChunk + windowRadiusChunks).coerceAtMost((index.chunkCount - 1).coerceAtLeast(0))
        return synchronized(sourceLock) {
            TextBookIndexer.readWindow(source, index, start, end, format)
        }
    }

    /** Loads a single chunk's [TextBlock] list safely for background whole-book pagination. */
    fun readSingleChunkBlocks(chunkIndex: Int): List<TextBlock>? {
        if (chunkIndex !in 0 until index.chunkCount) return null
        val window =
            synchronized(sourceLock) {
                TextBookIndexer.readWindow(source, index, chunkIndex, chunkIndex, format)
            }
        return window.analyzedBook.blocks
    }

    fun openWindowForLine(lineIndex: Int): TextBookWindow {
        val center = index.findChunkForLine(lineIndex)
        return openWindowForChunk(center)
    }

    fun openWindowForProgression(progression: Double): TextBookWindow {
        val center = index.findChunkForProgression(progression)
        return openWindowForChunk(center)
    }

    /** Slides or extends the window toward [direction] (`+1` forward, `-1` backward) while capping RAM. */
    fun shiftWindow(
        current: TextBookWindow,
        direction: Int,
        anchorLine: Int,
    ): TextBookWindow {
        val maxIdx = (index.chunkCount - 1).coerceAtLeast(0)
        val anchorChunk = index.findChunkForLine(anchorLine)
        return if (direction > 0) {
            val newEnd = (current.endChunkInclusive + 2).coerceAtMost(maxIdx)
            val newStart =
                maxOf(
                    current.startChunk,
                    (newEnd - maxWindowChunks + 1).coerceAtLeast(0),
                ).coerceAtMost(anchorChunk)
            synchronized(sourceLock) { TextBookIndexer.readWindow(source, index, newStart, newEnd, format) }
        } else {
            val newStart = (current.startChunk - 2).coerceAtLeast(0)
            val newEnd =
                minOf(
                    current.endChunkInclusive,
                    (newStart + maxWindowChunks - 1).coerceAtMost(maxIdx),
                ).coerceAtLeast(anchorChunk)
            synchronized(sourceLock) { TextBookIndexer.readWindow(source, index, newStart, newEnd, format) }
        }
    }

    fun readSampleText(maxBytes: Int = 128 * 1024): String = TextBookIndexer.readSampleText(source, index, maxBytes)

    fun readRawSample(maxBytes: Int = 64 * 1024): ByteArray =
        synchronized(sourceLock) {
            TextBookIndexer.readRawSample(source, maxBytes)
        }

    fun readLineRange(
        startLine: Int,
        endLine: Int,
        maxChars: Int = 24_000,
    ): String =
        synchronized(sourceLock) {
            TextBookIndexer.readLineRange(source, index, startLine, endLine, maxChars)
        }

    fun hasMoreBytesAfterSample(maxBytes: Int = 64 * 1024): Boolean = synchronized(sourceLock) { source.length > maxBytes.toLong() }

    fun searchAll(
        query: String,
        maxResults: Int = 200,
        isCancelled: () -> Boolean = { false },
    ): List<TextBookSearchHit> =
        TextBookIndexer.searchAll(
            source = source,
            index = index,
            query = query,
            maxResults = maxResults,
            isCancelled = isCancelled,
        )

    override fun close() {
        synchronized(sourceLock) { source.close() }
    }

    companion object {
        const val DEFAULT_WINDOW_RADIUS = 1 // 3 chunks = ~192 KB active window (~60-120 screens)
        const val DEFAULT_MAX_WINDOW_CHUNKS = 7 // <= ~448 KB in memory at any moment
    }
}
