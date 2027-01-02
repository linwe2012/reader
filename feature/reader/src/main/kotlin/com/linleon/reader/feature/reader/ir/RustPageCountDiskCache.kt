package com.linleon.reader.feature.reader.ir

import android.content.Context
import java.io.File
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.zip.CRC32

/**
 * Parameters uniquely identifying a persisted Rust book-wide page count vector.
 */
data class RustPageCountCacheKey(
    val bookId: String,
    val widthPx: Int,
    val heightPx: Int,
    val padLeftPx: Float,
    val padTopPx: Float,
    val padRightPx: Float,
    val padBottomPx: Float,
    val fontSizePx: Float,
    val lineHeightMult: Float,
    val paragraphGapPx: Float,
    val headingScale: Float,
    val firstLineIndentCjk: Boolean,
    val chapterPageBreak: Boolean,
    val verticalMode: Boolean,
) {
    fun sha256Bytes(): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        val canonical =
            buildString(192) {
                append(bookId)
                append('|')
                append(widthPx)
                append('x')
                append(heightPx)
                append('|')
                append(normalizedFloatBits(padLeftPx))
                append(',')
                append(normalizedFloatBits(padTopPx))
                append(',')
                append(normalizedFloatBits(padRightPx))
                append(',')
                append(normalizedFloatBits(padBottomPx))
                append('|')
                append(normalizedFloatBits(fontSizePx))
                append('|')
                append(normalizedFloatBits(lineHeightMult))
                append('|')
                append(normalizedFloatBits(paragraphGapPx))
                append('|')
                append(normalizedFloatBits(headingScale))
                append('|')
                append(if (firstLineIndentCjk) '1' else '0')
                append(if (chapterPageBreak) '1' else '0')
                append(if (verticalMode) '1' else '0')
            }
        return digest.digest(canonical.toByteArray(Charsets.UTF_8))
    }

    fun toHexFileKey(): String {
        val bytes = sha256Bytes()
        val hex = CharArray(bytes.size * 2)
        for (i in bytes.indices) {
            val v = bytes[i].toInt() and 0xFF
            hex[i * 2] = HEX_CHARS[v ushr 4]
            hex[i * 2 + 1] = HEX_CHARS[v and 0x0F]
        }
        return String(hex)
    }

    private companion object {
        val HEX_CHARS = "0123456789abcdef".toCharArray()

        fun normalizedFloatBits(value: Float): Int {
            if (!value.isFinite()) return 0
            val normalized = if (value == 0f) 0f else value
            return normalized.toRawBits()
        }
    }
}

/**
 * Compact binary disk cache storing exact per-chapter page counts for the Rust renderer.
 *
 * Binary layout (big-endian):
 * - `[0..4)`:   Magic ASCII `"RPC1"`
 * - `[4..8)`:   Format version (`Int`, currently `1`)
 * - `[8..12)`:  Chapter count (`Int`, `N`)
 * - `[12..16)`: Flags (`Int`, bit 0 = `verticalMode`)
 * - `[16..48)`: Key SHA-256 digest (`32` bytes)
 * - `[48..48+4N)`: Per-chapter page counts (`N` big-endian `Int`s)
 * - `[48+4N..56+4N)`: CRC32 checksum (`Long`) over bytes `[0..48+4N)`
 */
object RustPageCountDiskCache {
    private const val CACHE_DIR_NAME = "rust_page_counts"
    private const val MAGIC_RPC1 = 0x52504331 // "RPC1"
    private const val FORMAT_VERSION = 1
    private const val FLAG_VERTICAL_MODE = 1
    private const val KEY_HASH_BYTES = 32
    private const val HEADER_BYTES = 16 + KEY_HASH_BYTES
    private const val CHECKSUM_BYTES = 8
    private const val MAX_CHAPTER_COUNT = 200_000
    private const val MAX_CACHE_FILE_BYTES = HEADER_BYTES + MAX_CHAPTER_COUNT * 4 + CHECKSUM_BYTES

    fun read(
        context: Context,
        key: RustPageCountCacheKey,
    ): IntArray? {
        if (key.bookId.isBlank()) return null
        return runCatching {
            val expectedHash = key.sha256Bytes()
            val file = cacheFile(context, bytesToHex(expectedHash))
            if (!file.isFile) return@runCatching null
            val len = file.length()
            if (len < (HEADER_BYTES + 4 + CHECKSUM_BYTES).toLong() || len > MAX_CACHE_FILE_BYTES.toLong()) {
                return@runCatching null
            }
            val raw = file.readBytes()
            if (raw.size != len.toInt()) return@runCatching null
            decodeBinary(raw, expectedHash, key.verticalMode)
        }.getOrNull()
    }

    fun write(
        context: Context,
        key: RustPageCountCacheKey,
        counts: IntArray,
    ): Boolean {
        if (key.bookId.isBlank() || counts.isEmpty() || counts.size > MAX_CHAPTER_COUNT) {
            return false
        }
        var hasPositivePage = false
        for (c in counts) {
            if (c < 0) return false
            if (c > 0) hasPositivePage = true
        }
        if (!hasPositivePage) return false

        return runCatching {
            val keyHash = key.sha256Bytes()
            val encoded = encodeBinary(counts, keyHash, key.verticalMode)
            val dir = File(context.cacheDir, CACHE_DIR_NAME)
            if (!dir.exists() && !dir.mkdirs()) {
                return@runCatching false
            }
            val hexKey = bytesToHex(keyHash)
            val target = File(dir, "$hexKey.bin")
            val tmp = File(dir, "$hexKey.bin.tmp")
            tmp.writeBytes(encoded)
            if (tmp.renameTo(target)) {
                true
            } else {
                if (target.exists()) target.delete()
                val moved = tmp.renameTo(target)
                if (!moved) {
                    target.writeBytes(encoded)
                    tmp.delete()
                }
                target.isFile
            }
        }.getOrDefault(false)
    }

    internal fun encodeBinary(
        counts: IntArray,
        keyHash: ByteArray,
        verticalMode: Boolean,
    ): ByteArray {
        require(keyHash.size == KEY_HASH_BYTES) { "Expected $KEY_HASH_BYTES-byte key hash" }
        val bodySize = HEADER_BYTES + counts.size * 4
        val buf = ByteBuffer.allocate(bodySize + CHECKSUM_BYTES)
        buf.putInt(MAGIC_RPC1)
        buf.putInt(FORMAT_VERSION)
        buf.putInt(counts.size)
        buf.putInt(if (verticalMode) FLAG_VERTICAL_MODE else 0)
        buf.put(keyHash)
        for (count in counts) {
            buf.putInt(count)
        }
        val crc = CRC32()
        crc.update(buf.array(), 0, bodySize)
        buf.putLong(crc.value)
        return buf.array()
    }

    internal fun decodeBinary(
        raw: ByteArray,
        expectedKeyHash: ByteArray,
        expectedVerticalMode: Boolean,
    ): IntArray? {
        if (expectedKeyHash.size != KEY_HASH_BYTES) return null
        if (raw.size < HEADER_BYTES + CHECKSUM_BYTES) return null
        val buf = ByteBuffer.wrap(raw)
        if (buf.int != MAGIC_RPC1) return null
        if (buf.int != FORMAT_VERSION) return null
        val count = buf.int
        if (count <= 0 || count > MAX_CHAPTER_COUNT) return null
        val expectedSize = HEADER_BYTES + count * 4 + CHECKSUM_BYTES
        if (raw.size != expectedSize) return null
        val flags = buf.int
        val verticalFlag = (flags and FLAG_VERTICAL_MODE) != 0
        if (verticalFlag != expectedVerticalMode) return null
        for (i in 0 until KEY_HASH_BYTES) {
            if (raw[16 + i] != expectedKeyHash[i]) return null
        }
        val bodySize = HEADER_BYTES + count * 4
        val storedChecksum = ByteBuffer.wrap(raw, bodySize, CHECKSUM_BYTES).long
        val crc = CRC32()
        crc.update(raw, 0, bodySize)
        if (crc.value != storedChecksum) return null

        buf.position(HEADER_BYTES)
        val counts = IntArray(count)
        var total = 0L
        for (i in 0 until count) {
            val value = buf.int
            if (value < 0) return null
            counts[i] = value
            total += value.toLong()
        }
        if (total <= 0L) return null
        return counts
    }

    private fun cacheFile(
        context: Context,
        hexKey: String,
    ): File = File(File(context.cacheDir, CACHE_DIR_NAME), "$hexKey.bin")

    private fun bytesToHex(bytes: ByteArray): String {
        val hexChars = "0123456789abcdef"
        val out = CharArray(bytes.size * 2)
        for (i in bytes.indices) {
            val v = bytes[i].toInt() and 0xFF
            out[i * 2] = hexChars[v ushr 4]
            out[i * 2 + 1] = hexChars[v and 0x0F]
        }
        return String(out)
    }
}
