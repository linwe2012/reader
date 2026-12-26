package com.linleon.reader.feature.reader.lookup.mdict

import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.Charset
import java.util.zip.Adler32
import java.util.zip.DataFormatException
import java.util.zip.Inflater

/** Typed exception surfaced when an `.mdx` or `.mdd` file is unsupported, encrypted, or corrupted. */
class MdictFormatException(
    message: String,
    cause: Throwable? = null,
) : IOException(message, cause)

/** Parsed metadata from the `<Dictionary ... />` UTF-16LE XML header of an MDict file. */
data class MdictHeader(
    val engineVersion: Double,
    val encrypted: Int,
    val encodingName: String,
    val charset: Charset,
    val title: String,
    val description: String,
    val keyCaseSensitive: Boolean,
    val isMdd: Boolean,
)

/**
 * Clean-room pure-Kotlin random-access reader for MDict v2.0 `.mdx` (articles) and `.mdd` (resources).
 *
 * Uses only standard JVM/Android APIs (`RandomAccessFile`, `Inflater`, `Adler32`, `ByteBuffer`) with
 * zero third-party dependencies. Reads only header + block offset tables on open and inflates only
 * the single target record block on demand.
 */
class MdictReader private constructor(
    val file: File,
    private val raf: RandomAccessFile,
    val header: MdictHeader,
    val entryCount: Long,
    private val keyBlocks: List<KeyBlockMeta>,
    private val keyBlocksStartOffset: Long,
    private val recordBlocks: List<RecordBlockMeta>,
) : Closeable {
    private val ioLock = Any()
    private val blockCache =
        object : LinkedHashMap<Int, ByteArray>(BLOCK_CACHE_CAPACITY, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, ByteArray>?): Boolean = size > BLOCK_CACHE_CAPACITY
        }

    @Volatile
    private var closed = false

    /**
     * Streams every `(headword, recordOffset, recordEnd)` entry sequentially from the key blocks
     * without holding all keys in memory.
     */
    fun forEachEntry(onEntry: (key: String, recordOffset: Long, recordEnd: Long) -> Unit) {
        ensureOpen()
        val totalDecompressedRecordSize =
            recordBlocks.lastOrNull()?.let { it.decompressedStart + it.decompressedSize } ?: 0L
        val width = if (header.charset == Charsets.UTF_16LE) 2 else 1

        var prevKey: String? = null
        var prevOffset = 0L

        synchronized(ioLock) {
            var filePos = keyBlocksStartOffset
            for (block in keyBlocks) {
                val compressed = ByteArray(block.compressedSize.toInt())
                raf.seek(filePos)
                raf.readFully(compressed)
                filePos += block.compressedSize

                val decompressed = decompressBlock(compressed, block.decompressedSize.toInt())
                var pos = 0
                while (pos + 8 <= decompressed.size) {
                    val recOffset = readLongBE(decompressed, pos)
                    pos += 8
                    val textStart = pos
                    val textEnd = findNullTerminator(decompressed, textStart, width)
                    val keyText = String(decompressed, textStart, textEnd - textStart, header.charset)
                    pos = (textEnd + width).coerceAtMost(decompressed.size)

                    val previous = prevKey
                    if (previous != null) {
                        val endOffset = recOffset.coerceAtLeast(prevOffset)
                        onEntry(previous, prevOffset, endOffset)
                    }
                    prevKey = keyText
                    prevOffset = recOffset
                }
            }
        }
        val last = prevKey
        if (last != null) {
            onEntry(last, prevOffset, totalDecompressedRecordSize.coerceAtLeast(prevOffset))
        }
    }

    /**
     * Reads raw bytes for the slice `[recordOffset, recordEnd)` in the virtual decompressed record stream.
     * Inflates only the block(s) overlapping the slice and caches recently inflated blocks.
     */
    fun readRecordBytes(
        recordOffset: Long,
        recordEnd: Long,
    ): ByteArray {
        ensureOpen()
        if (recordOffset < 0 || recordEnd < recordOffset || recordBlocks.isEmpty()) {
            return ByteArray(0)
        }
        val length = (recordEnd - recordOffset).coerceAtMost(MAX_SINGLE_RECORD_BYTES)
        if (length <= 0L) return ByteArray(0)

        var blockIndex = findRecordBlockIndex(recordOffset)
        if (blockIndex < 0) return ByteArray(0)

        val out = ByteArrayOutputStream(length.toInt())
        var remaining = length
        var cursor = recordOffset

        synchronized(ioLock) {
            while (remaining > 0L && blockIndex < recordBlocks.size) {
                val meta = recordBlocks[blockIndex]
                val blockBytes = loadRecordBlockLocked(blockIndex, meta)
                val localStart = (cursor - meta.decompressedStart).toInt().coerceIn(0, blockBytes.size)
                val available = blockBytes.size - localStart
                if (available <= 0) break
                val take = minOf(remaining.toInt(), available)
                out.write(blockBytes, localStart, take)
                cursor += take
                remaining -= take
                blockIndex += 1
            }
        }
        return out.toByteArray()
    }

    /** Reads and decodes a text article for `[recordOffset, recordEnd)`, stripping trailing NULs. */
    fun readRecordText(
        recordOffset: Long,
        recordEnd: Long,
    ): String {
        val raw = readRecordBytes(recordOffset, recordEnd)
        if (raw.isEmpty()) return ""
        return String(raw, header.charset).trimEnd('\u0000')
    }

    /**
     * Direct binary-search lookup over key blocks for a single key (used for `.mdd` resource lookup
     * and standalone `.mdx` lookups without an external index).
     */
    fun lookupBytes(key: String): ByteArray? {
        ensureOpen()
        val matches = lookupAllOffsets(key)
        val first = matches.firstOrNull() ?: return null
        return readRecordBytes(first.first, first.second)
    }

    /** Direct lookup returning all matching text records for [key] (preserves duplicate headwords). */
    fun lookupAllTexts(key: String): List<String> {
        ensureOpen()
        return lookupAllOffsets(key).map { (start, end) -> readRecordText(start, end) }
    }

    /**
     * Looks up a binary resource in an `.mdd` archive, normalizing leading `\` / `/` path separators.
     */
    fun lookupMddResource(resourcePath: String): ByteArray? {
        ensureOpen()
        val cleaned = resourcePath.trim().removePrefix("file://").removePrefix("/")
        val withBackslash = "\\" + cleaned.replace('/', '\\').removePrefix("\\")
        lookupBytes(withBackslash)?.let { return it }
        val lower = withBackslash.lowercase()
        if (lower != withBackslash) {
            lookupBytes(lower)?.let { return it }
        }
        val withSlash = "/" + cleaned.replace('\\', '/').removePrefix("/")
        return lookupBytes(withSlash)
    }

    private fun lookupAllOffsets(targetKey: String): List<Pair<Long, Long>> {
        if (keyBlocks.isEmpty()) return emptyList()
        val normalizedTarget = normalizeForCompare(targetKey, header.keyCaseSensitive)
        val totalDecompressedRecordSize =
            recordBlocks.lastOrNull()?.let { it.decompressedStart + it.decompressedSize } ?: 0L
        val width = if (header.charset == Charsets.UTF_16LE) 2 else 1

        // Find candidate key blocks via binary search on block [firstKey, lastKey] bounds.
        var lo = 0
        var hi = keyBlocks.lastIndex
        var candidateBlock = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val meta = keyBlocks[mid]
            val firstCmp = normalizedTarget.compareTo(normalizeForCompare(meta.firstKey, header.keyCaseSensitive))
            val lastCmp = normalizedTarget.compareTo(normalizeForCompare(meta.lastKey, header.keyCaseSensitive))
            when {
                firstCmp < 0 -> hi = mid - 1
                lastCmp > 0 -> lo = mid + 1
                else -> {
                    candidateBlock = mid
                    break
                }
            }
        }
        if (candidateBlock < 0) return emptyList()

        // Duplicate headwords can span adjacent blocks; expand window around candidateBlock.
        var startBlock = candidateBlock
        while (startBlock > 0 &&
            normalizeForCompare(keyBlocks[startBlock - 1].lastKey, header.keyCaseSensitive) == normalizedTarget
        ) {
            startBlock -= 1
        }
        var endBlock = candidateBlock
        while (endBlock < keyBlocks.lastIndex &&
            normalizeForCompare(keyBlocks[endBlock + 1].firstKey, header.keyCaseSensitive) == normalizedTarget
        ) {
            endBlock += 1
        }

        val results = mutableListOf<Pair<Long, Long>>()
        synchronized(ioLock) {
            for (bIdx in startBlock..endBlock) {
                val block = keyBlocks[bIdx]
                val entries = readKeyBlockEntriesLocked(block, width)
                for (i in entries.indices) {
                    val (entryKey, startOff) = entries[i]
                    if (normalizeForCompare(entryKey, header.keyCaseSensitive) == normalizedTarget) {
                        val endOff =
                            when {
                                i + 1 < entries.size -> entries[i + 1].second
                                bIdx + 1 < keyBlocks.size -> readFirstOffsetOfBlockLocked(keyBlocks[bIdx + 1])
                                else -> totalDecompressedRecordSize
                            }
                        results.add(startOff to endOff.coerceAtLeast(startOff))
                    }
                }
            }
        }
        return results
    }

    private fun readKeyBlockEntriesLocked(
        block: KeyBlockMeta,
        width: Int,
    ): List<Pair<String, Long>> {
        val compressed = ByteArray(block.compressedSize.toInt())
        raf.seek(block.fileOffset)
        raf.readFully(compressed)
        val decompressed = decompressBlock(compressed, block.decompressedSize.toInt())
        val list = ArrayList<Pair<String, Long>>(block.entryCount.toInt().coerceAtLeast(1))
        var pos = 0
        while (pos + 8 <= decompressed.size) {
            val recOffset = readLongBE(decompressed, pos)
            pos += 8
            val textEnd = findNullTerminator(decompressed, pos, width)
            val keyText = String(decompressed, pos, textEnd - pos, header.charset)
            pos = (textEnd + width).coerceAtMost(decompressed.size)
            list.add(keyText to recOffset)
        }
        return list
    }

    private fun readFirstOffsetOfBlockLocked(block: KeyBlockMeta): Long {
        val compressed = ByteArray(block.compressedSize.toInt())
        raf.seek(block.fileOffset)
        raf.readFully(compressed)
        val decompressed = decompressBlock(compressed, block.decompressedSize.toInt())
        return if (decompressed.size >= 8) readLongBE(decompressed, 0) else 0L
    }

    private fun findRecordBlockIndex(recordOffset: Long): Int {
        var lo = 0
        var hi = recordBlocks.lastIndex
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val block = recordBlocks[mid]
            val blockEnd = block.decompressedStart + block.decompressedSize
            when {
                recordOffset < block.decompressedStart -> hi = mid - 1
                recordOffset >= blockEnd -> lo = mid + 1
                else -> return mid
            }
        }
        return -1
    }

    private fun loadRecordBlockLocked(
        index: Int,
        meta: RecordBlockMeta,
    ): ByteArray {
        blockCache[index]?.let { return it }
        if (meta.compressedSize > MAX_BLOCK_BYTES || meta.decompressedSize > MAX_BLOCK_BYTES) {
            throw MdictFormatException("MDict record block exceeds safety budget (${meta.decompressedSize} bytes)")
        }
        val compressed = ByteArray(meta.compressedSize.toInt())
        raf.seek(meta.fileOffset)
        raf.readFully(compressed)
        val decompressed = decompressBlock(compressed, meta.decompressedSize.toInt())
        blockCache[index] = decompressed
        return decompressed
    }

    private fun ensureOpen() {
        if (closed) throw IOException("MdictReader is closed: ${file.name}")
    }

    override fun close() {
        if (closed) return
        closed = true
        synchronized(ioLock) {
            blockCache.clear()
            runCatching { raf.close() }
        }
    }

    private data class KeyBlockMeta(
        val entryCount: Long,
        val firstKey: String,
        val lastKey: String,
        val compressedSize: Long,
        val decompressedSize: Long,
        val fileOffset: Long,
    )

    private data class RecordBlockMeta(
        val fileOffset: Long,
        val compressedSize: Long,
        val decompressedStart: Long,
        val decompressedSize: Long,
    )

    companion object {
        private const val BLOCK_CACHE_CAPACITY = 4
        private const val MAX_HEADER_BYTES = 2 * 1024 * 1024
        private const val MAX_BLOCK_BYTES = 32 * 1024 * 1024L
        private const val MAX_SINGLE_RECORD_BYTES = 4 * 1024 * 1024L
        private const val BLOCK_TYPE_NONE = 0
        private const val BLOCK_TYPE_LZO = 1
        private const val BLOCK_TYPE_ZLIB = 2
        private const val LINK_PREFIX = "@@@LINK="
        const val MAX_REDIRECT_HOPS = 8

        private val ATTR_REGEX = Regex("""(\w+)\s*=\s*"([^"]*)"""")

        /** Extracts the target headword if [articleText] is an `@@@LINK=target` redirect, else null. */
        fun extractRedirectTarget(articleText: String): String? {
            val trimmed = articleText.trim()
            return if (trimmed.startsWith(LINK_PREFIX, ignoreCase = true)) {
                trimmed.substring(LINK_PREFIX.length).trim().takeIf { it.isNotEmpty() }
            } else {
                null
            }
        }

        /** Opens and validates an MDict v2.0 `.mdx` or `.mdd` file for random-access reading. */
        fun open(file: File): MdictReader {
            if (!file.exists() || !file.isFile) {
                throw MdictFormatException("Dictionary file does not exist: ${file.name}")
            }
            val isMdd = file.name.endsWith(".mdd", ignoreCase = true)
            val raf = RandomAccessFile(file, "r")
            try {
                val fileLength = raf.length()
                if (fileLength < 12L) {
                    throw MdictFormatException("File is too small to be a valid MDict archive")
                }

                // 1. Header
                val headerSize = raf.readInt()
                if (headerSize <= 0 || headerSize > MAX_HEADER_BYTES || headerSize + 8L > fileLength) {
                    throw MdictFormatException("Invalid MDict header size: $headerSize")
                }
                val headerBytes = ByteArray(headerSize)
                raf.readFully(headerBytes)
                val expectedAdlerLE = readIntLE(raf)
                val actualAdler = adler32(headerBytes)
                if (actualAdler != expectedAdlerLE) {
                    throw MdictFormatException("MDict header checksum mismatch")
                }

                val headerXml = String(headerBytes, Charsets.UTF_16LE).trimEnd('\u0000')
                val header = parseHeader(headerXml, isMdd)
                if (header.engineVersion < 2.0) {
                    throw MdictFormatException(
                        "MDict v${header.engineVersion} is not supported; only MDict v2.0 files are supported",
                    )
                }
                if (header.encrypted and 0x01 != 0) {
                    throw MdictFormatException("Encrypted MDict record data (Encrypted=${header.encrypted}) is not supported")
                }

                // 2. Key section header (40 bytes + 4-byte BE Adler32)
                val keyHeaderBytes = ByteArray(40)
                raf.readFully(keyHeaderBytes)
                val keyHeaderAdlerBE = raf.readInt()
                if (adler32(keyHeaderBytes) != keyHeaderAdlerBE) {
                    throw MdictFormatException("MDict key header checksum mismatch")
                }

                val khBuf = ByteBuffer.wrap(keyHeaderBytes).order(ByteOrder.BIG_ENDIAN)
                val numKeyBlocks = khBuf.long
                val numEntries = khBuf.long
                val keyBlockInfoDecompSize = khBuf.long
                val keyBlockInfoSize = khBuf.long
                val keyBlockSize = khBuf.long

                if (numKeyBlocks < 0 || numEntries < 0 || keyBlockInfoSize < 8 || keyBlockInfoDecompSize < 0) {
                    throw MdictFormatException("Corrupted MDict key header counts")
                }
                if (keyBlockInfoSize > MAX_BLOCK_BYTES || keyBlockInfoDecompSize > MAX_BLOCK_BYTES) {
                    throw MdictFormatException("MDict key block info exceeds safety limit")
                }
                val keyBlockInfoBytes = ByteArray(keyBlockInfoSize.toInt())
                raf.readFully(keyBlockInfoBytes)

                val keyBlockInfoData =
                    decodeKeyBlockInfo(
                        raw = keyBlockInfoBytes,
                        expectedSize = keyBlockInfoDecompSize.toInt(),
                        encrypted = header.encrypted,
                    )
                val keyBlocksStartOffset = raf.filePointer
                if (keyBlocksStartOffset + keyBlockSize > fileLength) {
                    throw MdictFormatException("Truncated MDict key blocks section")
                }

                val keyBlocks =
                    parseKeyBlockInfo(
                        data = keyBlockInfoData,
                        numKeyBlocks = numKeyBlocks.toInt(),
                        charset = header.charset,
                        keyBlocksStartOffset = keyBlocksStartOffset,
                    )

                // 3. Record section header (32 bytes)
                val recordSectionStart = keyBlocksStartOffset + keyBlockSize
                if (recordSectionStart + 32L > fileLength) {
                    throw MdictFormatException("Truncated MDict record section header")
                }
                raf.seek(recordSectionStart)
                val numRecordBlocks = raf.readLong()
                val recNumEntries = raf.readLong()
                val recordBlockInfoSize = raf.readLong()
                val recordBlockSize = raf.readLong()

                if (numRecordBlocks < 0 || recNumEntries < 0 || recordBlockInfoSize != numRecordBlocks * 16L) {
                    throw MdictFormatException("Corrupted MDict record header")
                }
                val recordBlocksDataStart = raf.filePointer + recordBlockInfoSize
                if (recordBlocksDataStart + recordBlockSize > fileLength) {
                    throw MdictFormatException("Truncated MDict record blocks")
                }

                val recordInfoRaw = ByteArray(recordBlockInfoSize.toInt())
                raf.readFully(recordInfoRaw)
                val riBuf = ByteBuffer.wrap(recordInfoRaw).order(ByteOrder.BIG_ENDIAN)
                val recordBlocks = ArrayList<RecordBlockMeta>(numRecordBlocks.toInt())
                var recFileOff = recordBlocksDataStart
                var recDecompOff = 0L
                for (i in 0 until numRecordBlocks.toInt()) {
                    val compSize = riBuf.long
                    val decompSize = riBuf.long
                    if (compSize < 0 || decompSize < 0 || recFileOff + compSize > fileLength) {
                        throw MdictFormatException("Truncated MDict record block #$i")
                    }
                    recordBlocks.add(
                        RecordBlockMeta(
                            fileOffset = recFileOff,
                            compressedSize = compSize,
                            decompressedStart = recDecompOff,
                            decompressedSize = decompSize,
                        ),
                    )
                    recFileOff += compSize
                    recDecompOff += decompSize
                }

                return MdictReader(
                    file = file,
                    raf = raf,
                    header = header,
                    entryCount = numEntries,
                    keyBlocks = keyBlocks,
                    keyBlocksStartOffset = keyBlocksStartOffset,
                    recordBlocks = recordBlocks,
                )
            } catch (e: EOFException) {
                runCatching { raf.close() }
                throw MdictFormatException("Unexpected end of MDict file (truncated archive)", e)
            } catch (e: MdictFormatException) {
                runCatching { raf.close() }
                throw e
            } catch (e: Exception) {
                runCatching { raf.close() }
                throw MdictFormatException("Failed to open MDict file: ${e.message ?: e::class.simpleName}", e)
            }
        }

        private fun parseHeader(
            xml: String,
            isMdd: Boolean,
        ): MdictHeader {
            val attrs = mutableMapOf<String, String>()
            for (match in ATTR_REGEX.findAll(xml)) {
                attrs[match.groupValues[1]] = unescapeXml(match.groupValues[2])
            }
            val version =
                attrs["GeneratedByEngineVersion"]?.trim()?.toDoubleOrNull()
                    ?: attrs["RequiredEngineVersion"]?.trim()?.toDoubleOrNull()
                    ?: 2.0
            val encrypted =
                when (val raw = attrs["Encrypted"]?.trim().orEmpty()) {
                    "", "No", "no", "0" -> 0
                    "Yes", "yes", "1" -> 1
                    else -> raw.toIntOrNull() ?: 0
                }
            val encodingRaw =
                if (isMdd) {
                    "UTF-16LE"
                } else {
                    attrs["Encoding"]?.trim().orEmpty().ifBlank { "UTF-8" }
                }
            val charset = resolveCharset(encodingRaw)
            val title = attrs["Title"]?.trim().orEmpty()
            val description = attrs["Description"]?.trim().orEmpty()
            val keyCaseSensitive = attrs["KeyCaseSensitive"]?.equals("Yes", ignoreCase = true) == true
            return MdictHeader(
                engineVersion = version,
                encrypted = encrypted,
                encodingName = encodingRaw,
                charset = charset,
                title = title,
                description = description,
                keyCaseSensitive = keyCaseSensitive,
                isMdd = isMdd,
            )
        }

        private fun resolveCharset(name: String): Charset =
            when (name.uppercase()) {
                "UTF-8", "UTF8", "" -> Charsets.UTF_8
                "UTF-16", "UTF-16LE", "UTF16", "UTF16LE" -> Charsets.UTF_16LE
                "GBK", "GB2312", "GB18030" -> runCatching { Charset.forName("GB18030") }.getOrDefault(Charsets.UTF_8)
                "BIG5" -> runCatching { Charset.forName("Big5") }.getOrDefault(Charsets.UTF_8)
                else -> runCatching { Charset.forName(name) }.getOrDefault(Charsets.UTF_8)
            }

        private fun decodeKeyBlockInfo(
            raw: ByteArray,
            expectedSize: Int,
            encrypted: Int,
        ): ByteArray {
            val working = raw.copyOf()
            if (encrypted and 0x02 != 0 && working.size > 8) {
                val adlerBytes = working.copyOfRange(4, 8)
                val keyInput = ByteArray(8)
                System.arraycopy(adlerBytes, 0, keyInput, 0, 4)
                keyInput[4] = 0x95.toByte()
                keyInput[5] = 0x36.toByte()
                keyInput[6] = 0x00.toByte()
                keyInput[7] = 0x00.toByte()
                val key = Ripemd128.digest(keyInput)
                fastDecryptInPlace(working, 8, working.size - 8, key)
            }
            return decompressBlock(working, expectedSize)
        }

        private fun parseKeyBlockInfo(
            data: ByteArray,
            numKeyBlocks: Int,
            charset: Charset,
            keyBlocksStartOffset: Long,
        ): List<KeyBlockMeta> {
            val width = if (charset == Charsets.UTF_16LE) 2 else 1
            val list = ArrayList<KeyBlockMeta>(numKeyBlocks)
            var pos = 0
            var blockFileOffset = keyBlocksStartOffset
            for (i in 0 until numKeyBlocks) {
                if (pos + 8 > data.size) throw MdictFormatException("Truncated key block info at #$i")
                val entriesInBlock = readLongBE(data, pos)
                pos += 8

                val firstKeyUnits = readUShortBE(data, pos)
                pos += 2
                val firstKeyBytes = firstKeyUnits * width
                val firstKey = String(data, pos, firstKeyBytes, charset)
                pos += firstKeyBytes + width

                val lastKeyUnits = readUShortBE(data, pos)
                pos += 2
                val lastKeyBytes = lastKeyUnits * width
                val lastKey = String(data, pos, lastKeyBytes, charset)
                pos += lastKeyBytes + width

                if (pos + 16 > data.size) throw MdictFormatException("Truncated key block sizes at #$i")
                val compSize = readLongBE(data, pos)
                pos += 8
                val decompSize = readLongBE(data, pos)
                pos += 8

                list.add(
                    KeyBlockMeta(
                        entryCount = entriesInBlock,
                        firstKey = firstKey,
                        lastKey = lastKey,
                        compressedSize = compSize,
                        decompressedSize = decompSize,
                        fileOffset = blockFileOffset,
                    ),
                )
                blockFileOffset += compSize
            }
            return list
        }

        private fun decompressBlock(
            block: ByteArray,
            expectedDecompressedSize: Int,
        ): ByteArray {
            if (block.size < 8) {
                throw MdictFormatException("MDict block smaller than 8-byte header")
            }
            val type = block[0].toInt() and 0xFF
            val expectedAdler = readIntBE(block, 4)
            val result =
                when (type) {
                    BLOCK_TYPE_NONE -> block.copyOfRange(8, block.size)
                    BLOCK_TYPE_ZLIB -> inflateZlib(block, 8, block.size - 8, expectedDecompressedSize)
                    BLOCK_TYPE_LZO ->
                        throw MdictFormatException(
                            "LZO-compressed MDict blocks are not supported; please use a zlib/uncompressed MDict v2.0 file",
                        )
                    else -> throw MdictFormatException("Unknown MDict block compression type: $type")
                }
            if (adler32(result) != expectedAdler) {
                throw MdictFormatException("MDict block Adler-32 checksum mismatch")
            }
            return result
        }

        private fun inflateZlib(
            input: ByteArray,
            offset: Int,
            length: Int,
            expectedSize: Int,
        ): ByteArray {
            val inflater = Inflater()
            try {
                inflater.setInput(input, offset, length)
                val out = ByteArrayOutputStream(expectedSize.coerceAtLeast(256))
                val buffer = ByteArray(8192)
                while (!inflater.finished()) {
                    val count = inflater.inflate(buffer)
                    if (count > 0) {
                        out.write(buffer, 0, count)
                    } else if (inflater.needsInput() || inflater.needsDictionary()) {
                        break
                    }
                }
                return out.toByteArray()
            } catch (e: DataFormatException) {
                throw MdictFormatException("Corrupted zlib data in MDict block", e)
            } finally {
                inflater.end()
            }
        }

        private fun fastDecryptInPlace(
            data: ByteArray,
            offset: Int,
            length: Int,
            key: ByteArray,
        ) {
            var previous = 0x36
            for (i in 0 until length) {
                var t = (data[offset + i].toInt() and 0xFF)
                t = ((t shr 4) or (t shl 4)) and 0xFF
                t = t xor previous xor (i and 0xFF) xor (key[i % key.size].toInt() and 0xFF)
                previous = data[offset + i].toInt() and 0xFF
                data[offset + i] = t.toByte()
            }
        }

        private fun findNullTerminator(
            data: ByteArray,
            start: Int,
            width: Int,
        ): Int {
            var pos = start
            if (width == 2) {
                while (pos + 1 < data.size) {
                    if (data[pos].toInt() == 0 && data[pos + 1].toInt() == 0) return pos
                    pos += 2
                }
                return data.size
            }
            while (pos < data.size) {
                if (data[pos].toInt() == 0) return pos
                pos += 1
            }
            return data.size
        }

        private fun normalizeForCompare(
            key: String,
            caseSensitive: Boolean,
        ): String = if (caseSensitive) key else key.lowercase()

        private fun unescapeXml(raw: String): String =
            raw
                .replace("&quot;", "\"")
                .replace("&apos;", "'")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&amp;", "&")

        private fun adler32(bytes: ByteArray): Int {
            val a = Adler32()
            a.update(bytes)
            return a.value.toInt()
        }

        private fun readIntLE(raf: RandomAccessFile): Int {
            val b0 = raf.readUnsignedByte()
            val b1 = raf.readUnsignedByte()
            val b2 = raf.readUnsignedByte()
            val b3 = raf.readUnsignedByte()
            return b0 or (b1 shl 8) or (b2 shl 16) or (b3 shl 24)
        }

        private fun readIntBE(
            data: ByteArray,
            offset: Int,
        ): Int =
            ((data[offset].toInt() and 0xFF) shl 24) or
                ((data[offset + 1].toInt() and 0xFF) shl 16) or
                ((data[offset + 2].toInt() and 0xFF) shl 8) or
                (data[offset + 3].toInt() and 0xFF)

        private fun readUShortBE(
            data: ByteArray,
            offset: Int,
        ): Int = ((data[offset].toInt() and 0xFF) shl 8) or (data[offset + 1].toInt() and 0xFF)

        private fun readLongBE(
            data: ByteArray,
            offset: Int,
        ): Long =
            ((data[offset].toLong() and 0xFFL) shl 56) or
                ((data[offset + 1].toLong() and 0xFFL) shl 48) or
                ((data[offset + 2].toLong() and 0xFFL) shl 40) or
                ((data[offset + 3].toLong() and 0xFFL) shl 32) or
                ((data[offset + 4].toLong() and 0xFFL) shl 24) or
                ((data[offset + 5].toLong() and 0xFFL) shl 16) or
                ((data[offset + 6].toLong() and 0xFFL) shl 8) or
                (data[offset + 7].toLong() and 0xFFL)
    }
}

/**
 * Clean-room pure-Kotlin RIPEMD-128 implementation (used solely for MDict v2.0 `Encrypted="2"`
 * key-block-info index obfuscation).
 */
internal object Ripemd128 {
    private val RL =
        intArrayOf(
            0,
            1,
            2,
            3,
            4,
            5,
            6,
            7,
            8,
            9,
            10,
            11,
            12,
            13,
            14,
            15,
            7,
            4,
            13,
            1,
            10,
            6,
            15,
            3,
            12,
            0,
            9,
            5,
            2,
            14,
            11,
            8,
            3,
            10,
            14,
            4,
            9,
            15,
            8,
            1,
            2,
            7,
            0,
            6,
            13,
            11,
            5,
            12,
            1,
            9,
            11,
            10,
            0,
            8,
            12,
            4,
            13,
            3,
            7,
            15,
            14,
            5,
            6,
            2,
        )
    private val RR =
        intArrayOf(
            5,
            14,
            7,
            0,
            9,
            2,
            11,
            4,
            13,
            6,
            15,
            8,
            1,
            10,
            3,
            12,
            6,
            11,
            3,
            7,
            0,
            13,
            5,
            10,
            14,
            15,
            8,
            12,
            4,
            9,
            1,
            2,
            15,
            5,
            1,
            3,
            7,
            14,
            6,
            9,
            11,
            8,
            12,
            2,
            10,
            0,
            4,
            13,
            8,
            6,
            4,
            1,
            3,
            11,
            15,
            0,
            5,
            12,
            2,
            13,
            9,
            7,
            10,
            14,
        )
    private val SL =
        intArrayOf(
            11,
            14,
            15,
            12,
            5,
            8,
            7,
            9,
            11,
            13,
            14,
            15,
            6,
            7,
            9,
            8,
            7,
            6,
            8,
            13,
            11,
            9,
            7,
            15,
            7,
            12,
            15,
            9,
            11,
            7,
            13,
            12,
            11,
            13,
            6,
            7,
            14,
            9,
            13,
            15,
            14,
            8,
            13,
            6,
            5,
            12,
            7,
            5,
            11,
            12,
            14,
            15,
            14,
            15,
            9,
            8,
            9,
            14,
            5,
            6,
            8,
            6,
            5,
            12,
        )
    private val SR =
        intArrayOf(
            8,
            9,
            9,
            11,
            13,
            15,
            15,
            5,
            7,
            7,
            8,
            11,
            14,
            14,
            12,
            6,
            9,
            13,
            15,
            7,
            12,
            8,
            9,
            11,
            7,
            7,
            12,
            7,
            6,
            15,
            13,
            11,
            9,
            7,
            15,
            11,
            8,
            6,
            6,
            14,
            12,
            13,
            5,
            14,
            13,
            13,
            7,
            5,
            15,
            5,
            8,
            11,
            14,
            14,
            6,
            14,
            6,
            9,
            12,
            9,
            12,
            5,
            15,
            8,
        )

    fun digest(input: ByteArray): ByteArray {
        val bitLen = input.size.toLong() * 8L
        val padLen = ((56 - (input.size + 1) % 64) + 64) % 64
        val padded = ByteArray(input.size + 1 + padLen + 8)
        System.arraycopy(input, 0, padded, 0, input.size)
        padded[input.size] = 0x80.toByte()
        for (i in 0 until 8) {
            padded[padded.size - 8 + i] = ((bitLen ushr (i * 8)) and 0xFFL).toByte()
        }

        var h0 = 0x67452301
        var h1 = 0xEFCDAB89.toInt()
        var h2 = 0x98BADCFE.toInt()
        var h3 = 0x10325476

        val x = IntArray(16)
        var offset = 0
        while (offset < padded.size) {
            for (i in 0 until 16) {
                val base = offset + i * 4
                x[i] =
                    (padded[base].toInt() and 0xFF) or
                    ((padded[base + 1].toInt() and 0xFF) shl 8) or
                    ((padded[base + 2].toInt() and 0xFF) shl 16) or
                    ((padded[base + 3].toInt() and 0xFF) shl 24)
            }
            var al = h0
            var bl = h1
            var cl = h2
            var dl = h3
            var ar = h0
            var br = h1
            var cr = h2
            var dr = h3

            for (j in 0 until 64) {
                val fl =
                    when (j / 16) {
                        0 -> al + (bl xor cl xor dl) + x[RL[j]]
                        1 -> al + ((bl and cl) or (bl.inv() and dl)) + x[RL[j]] + 0x5A827999
                        2 -> al + ((bl or cl.inv()) xor dl) + x[RL[j]] + 0x6ED9EBA1
                        else -> al + ((bl and dl) or (cl and dl.inv())) + x[RL[j]] + 0x8F1BBCDC.toInt()
                    }
                val tl = Integer.rotateLeft(fl, SL[j])
                al = dl
                dl = cl
                cl = bl
                bl = tl

                val fr =
                    when (j / 16) {
                        0 -> ar + ((br and dr) or (cr and dr.inv())) + x[RR[j]] + 0x50A28BE6
                        1 -> ar + ((br or cr.inv()) xor dr) + x[RR[j]] + 0x5C4DD124
                        2 -> ar + ((br and cr) or (br.inv() and dr)) + x[RR[j]] + 0x6D703EF3
                        else -> ar + (br xor cr xor dr) + x[RR[j]]
                    }
                val tr = Integer.rotateLeft(fr, SR[j])
                ar = dr
                dr = cr
                cr = br
                br = tr
            }

            val t = h1 + cl + dr
            h1 = h2 + dl + ar
            h2 = h3 + al + br
            h3 = h0 + bl + cr
            h0 = t
            offset += 64
        }

        val out = ByteArray(16)
        writeIntLE(out, 0, h0)
        writeIntLE(out, 4, h1)
        writeIntLE(out, 8, h2)
        writeIntLE(out, 12, h3)
        return out
    }

    private fun writeIntLE(
        out: ByteArray,
        offset: Int,
        value: Int,
    ) {
        out[offset] = (value and 0xFF).toByte()
        out[offset + 1] = ((value ushr 8) and 0xFF).toByte()
        out[offset + 2] = ((value ushr 16) and 0xFF).toByte()
        out[offset + 3] = ((value ushr 24) and 0xFF).toByte()
    }
}
