package com.linleon.reader.model

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

/** Outcome of converting a text payload or file to UTF-8. */
data class Utf8ConversionResult(
    val sourceCharsetName: String,
    val bytesWritten: Long,
    val replacementCount: Int,
    val wasAlreadyUtf8: Boolean,
)

/** Scan summary for a single plain-text or Markdown book in the Toolbox. */
data class BookEncodingInfo(
    val book: Book,
    val detectedCharsetName: String,
    val isUtf8: Boolean,
    val isBinary: Boolean = false,
    val fileSizeBytes: Long = 0L,
)

/**
 * Streaming, zero-dependency converter for normalizing legacy TXT/Markdown encodings
 * (GB18030, GBK, Big5, Shift_JIS, EUC-KR, windows-1252, UTF-16, etc.) to clean UTF-8 without BOM.
 */
object TextEncodingConverter {
    private const val SAMPLE_BYTES = 64 * 1024
    private const val STREAM_BUFFER_BYTES = 32 * 1024
    private const val REPLACEMENT_CHAR = '\uFFFD'

    /** Returns true if [charsetName] represents UTF-8 or pure ASCII (subset of UTF-8). */
    fun isUtf8Charset(charsetName: String): Boolean {
        val norm = charsetName.trim().uppercase()
        return norm == "UTF-8" || norm == "UTF8" || norm == "US-ASCII" || norm == "ASCII"
    }

    /** Detects the encoding from a leading stream sample without loading the whole file. */
    fun detectFromStream(
        input: InputStream,
        hasKnownMoreBytes: Boolean = false,
    ): DetectedCharset {
        val buffer = ByteArray(SAMPLE_BYTES)
        var filled = 0
        while (filled < buffer.size) {
            val read = input.read(buffer, filled, buffer.size - filled)
            if (read < 0) break
            filled += read
        }
        val sample = if (filled == buffer.size) buffer else buffer.copyOf(filled)
        val hasMore = hasKnownMoreBytes || filled == buffer.size
        return TextEncodingDetector.detectCharset(sample, hasMoreBytes = hasMore)
    }

    /** Converts raw [bytes] to UTF-8 bytes without BOM. Throws on binary inputs. */
    fun convertBytesToUtf8(
        bytes: ByteArray,
        sourceCharset: Charset? = null,
    ): Pair<ByteArray, Utf8ConversionResult> {
        val detected =
            if (sourceCharset != null) {
                DetectedCharset(charset = sourceCharset, bomOffset = 0)
            } else {
                TextEncodingDetector.detectCharset(bytes, hasMoreBytes = false)
            }
        require(!detected.isBinary) { "File appears to be binary rather than plain text." }
        if (detected.bomOffset == 0 && isUtf8Charset(detected.charset.name())) {
            return bytes to
                Utf8ConversionResult(
                    sourceCharsetName = detected.charset.name(),
                    bytesWritten = bytes.size.toLong(),
                    replacementCount = 0,
                    wasAlreadyUtf8 = true,
                )
        }
        val decoder =
            detected.charset
                .newDecoder()
                .onMalformedInput(CodingErrorAction.REPLACE)
                .onUnmappableCharacter(CodingErrorAction.REPLACE)
        val decoded =
            decoder
                .decode(ByteBuffer.wrap(bytes, detected.bomOffset, bytes.size - detected.bomOffset))
                .toString()
        val replacements = decoded.count { it == REPLACEMENT_CHAR }
        val utf8Bytes = decoded.toByteArray(StandardCharsets.UTF_8)
        return utf8Bytes to
            Utf8ConversionResult(
                sourceCharsetName = detected.charset.name(),
                bytesWritten = utf8Bytes.size.toLong(),
                replacementCount = replacements,
                wasAlreadyUtf8 = false,
            )
    }

    /**
     * Streams [input] into [output] encoded as UTF-8 (no BOM), detecting source encoding from the
     * first 64 KB when [sourceCharset] is null. Safe for very large novels without high RAM usage.
     */
    fun convertStreamToUtf8(
        input: InputStream,
        output: OutputStream,
        sourceCharset: Charset? = null,
    ): Utf8ConversionResult {
        val bufferedIn = BufferedInputStream(input, STREAM_BUFFER_BYTES)
        bufferedIn.mark(SAMPLE_BYTES + 1)
        val probe = ByteArray(SAMPLE_BYTES)
        var probeFilled = 0
        while (probeFilled < probe.size) {
            val read = bufferedIn.read(probe, probeFilled, probe.size - probeFilled)
            if (read < 0) break
            probeFilled += read
        }
        val peek = bufferedIn.read()
        val hasMore = peek >= 0
        bufferedIn.reset()

        val sample = if (probeFilled == probe.size) probe else probe.copyOf(probeFilled)
        val detected =
            if (sourceCharset != null) {
                DetectedCharset(charset = sourceCharset, bomOffset = 0)
            } else {
                TextEncodingDetector.detectCharset(sample, hasMoreBytes = hasMore)
            }
        require(!detected.isBinary) { "File appears to be binary rather than plain text." }
        if (detected.bomOffset > 0) {
            skipFully(bufferedIn, detected.bomOffset.toLong())
        }

        val bufferedOut = BufferedOutputStream(output, STREAM_BUFFER_BYTES)
        if (isUtf8Charset(detected.charset.name()) && detected.bomOffset == 0) {
            val copied = bufferedIn.copyTo(bufferedOut, STREAM_BUFFER_BYTES)
            bufferedOut.flush()
            return Utf8ConversionResult(
                sourceCharsetName = detected.charset.name(),
                bytesWritten = copied,
                replacementCount = 0,
                wasAlreadyUtf8 = true,
            )
        }

        val decoder =
            detected.charset
                .newDecoder()
                .onMalformedInput(CodingErrorAction.REPLACE)
                .onUnmappableCharacter(CodingErrorAction.REPLACE)
        val inBuf = ByteArray(STREAM_BUFFER_BYTES)
        var carry = ByteArray(0)
        val charBuf = CharBuffer.allocate(STREAM_BUFFER_BYTES)
        var totalWritten = 0L
        var replacements = 0

        while (true) {
            val read = bufferedIn.read(inBuf)
            val isEof = read < 0
            val combined =
                if (isEof) {
                    carry
                } else {
                    ByteArray(carry.size + read).also { merged ->
                        System.arraycopy(carry, 0, merged, 0, carry.size)
                        System.arraycopy(inBuf, 0, merged, carry.size, read)
                    }
                }
            val byteBuf = ByteBuffer.wrap(combined)
            while (true) {
                charBuf.clear()
                val result = decoder.decode(byteBuf, charBuf, isEof)
                charBuf.flip()
                if (charBuf.hasRemaining()) {
                    val chunkStr = charBuf.toString()
                    for (ch in chunkStr) {
                        if (ch == REPLACEMENT_CHAR) replacements += 1
                    }
                    val outBytes = chunkStr.toByteArray(StandardCharsets.UTF_8)
                    bufferedOut.write(outBytes)
                    totalWritten += outBytes.size
                }
                if (!result.isOverflow) break
            }
            if (isEof) {
                charBuf.clear()
                decoder.flush(charBuf)
                charBuf.flip()
                if (charBuf.hasRemaining()) {
                    val tailStr = charBuf.toString()
                    for (ch in tailStr) {
                        if (ch == REPLACEMENT_CHAR) replacements += 1
                    }
                    val outBytes = tailStr.toByteArray(StandardCharsets.UTF_8)
                    bufferedOut.write(outBytes)
                    totalWritten += outBytes.size
                }
                break
            }
            carry = ByteArray(byteBuf.remaining())
            byteBuf.get(carry)
        }
        bufferedOut.flush()
        return Utf8ConversionResult(
            sourceCharsetName = detected.charset.name(),
            bytesWritten = totalWritten,
            replacementCount = replacements,
            wasAlreadyUtf8 = false,
        )
    }

    /**
     * Converts [sourceFile] to UTF-8 and writes to [targetFile] atomically via a temporary file.
     * Supports in-place replacement when `sourceFile == targetFile`.
     */
    fun convertFileToUtf8(
        sourceFile: File,
        targetFile: File,
        sourceCharset: Charset? = null,
    ): Utf8ConversionResult {
        val parent = targetFile.parentFile
        if (parent != null && !parent.exists()) {
            parent.mkdirs()
        }
        val tempFile = File(parent ?: targetFile.absoluteFile.parentFile, ".${targetFile.name}.utf8.tmp")
        try {
            val result =
                sourceFile.inputStream().use { inp ->
                    tempFile.outputStream().use { out ->
                        convertStreamToUtf8(inp, out, sourceCharset = sourceCharset)
                    }
                }
            if (targetFile.exists() && !targetFile.delete()) {
                // Fall back to direct overwrite if delete was blocked (e.g. odd FS permissions).
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            } else if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }
            return result
        } catch (err: Exception) {
            tempFile.delete()
            throw err
        }
    }

    private fun skipFully(
        input: InputStream,
        count: Long,
    ) {
        var remaining = count
        while (remaining > 0L) {
            val skipped = input.skip(remaining)
            if (skipped > 0L) {
                remaining -= skipped
            } else if (input.read() < 0) {
                break
            } else {
                remaining -= 1L
            }
        }
    }
}
