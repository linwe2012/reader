package com.linleon.reader.model

import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

/** Pure-Kotlin reader for CBZ comic archives with zip-slip and zip-bomb safeguards. */
object ComicArchiveExtractor {
    const val DEFAULT_MAX_PAGE_BYTES: Int = 48 * 1024 * 1024

    private const val READ_BUFFER_BYTES: Int = 8 * 1024
    private const val DEFAULT_INITIAL_BUFFER_BYTES: Int = 64 * 1024
    private const val MACOSX_DIR: String = "__MACOSX"

    private val imageExtensions: Set<String> =
        setOf("jpg", "jpeg", "png", "webp", "gif", "bmp")

    /** Comparator implementing natural numeric order per path segment (e.g. "page2.jpg" < "page10.jpg"). */
    val NATURAL_PATH_COMPARATOR: Comparator<String> =
        Comparator { left, right -> compareNaturalPaths(left, right) }

    /** Lists valid image entries in natural numeric order, skipping metadata and unsafe paths. */
    fun listPages(file: File): Result<List<String>> =
        runCatching {
            require(file.isFile && file.canRead()) { "Comic archive is not readable: ${file.name}" }
            ZipFile(file).use { zip ->
                val pages = mutableListOf<String>()
                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    if (entry.isDirectory) continue
                    val name = entry.name
                    if (isImagePageEntry(name)) {
                        pages += name
                    }
                }
                pages.sortWith(NATURAL_PATH_COMPARATOR)
                pages
            }
        }

    /** Reads raw bytes for [entryName], enforcing [maxBytes] during streaming decompression. */
    fun readPageBytes(
        file: File,
        entryName: String,
        maxBytes: Int = DEFAULT_MAX_PAGE_BYTES,
    ): Result<ByteArray> =
        runCatching {
            require(maxBytes > 0) { "maxBytes must be positive" }
            require(isSafeEntryName(entryName)) { "Unsafe zip entry name: $entryName" }
            require(file.isFile && file.canRead()) { "Comic archive is not readable: ${file.name}" }
            ZipFile(file).use { zip ->
                val entry: ZipEntry = zip.getEntry(entryName) ?: error("Entry not found: $entryName")
                require(!entry.isDirectory) { "Entry is a directory: $entryName" }
                val declaredSize = entry.size
                if (declaredSize > maxBytes.toLong()) {
                    error("Comic page exceeds maximum allowed size ($maxBytes bytes): $entryName")
                }
                zip.getInputStream(entry).use { input ->
                    val initialCapacity =
                        if (declaredSize in 1L..maxBytes.toLong()) {
                            declaredSize.toInt()
                        } else {
                            DEFAULT_INITIAL_BUFFER_BYTES.coerceAtMost(maxBytes)
                        }
                    val out = ByteArrayOutputStream(initialCapacity)
                    val buffer = ByteArray(READ_BUFFER_BYTES)
                    var total = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > maxBytes.toLong()) {
                            error("Comic page exceeds maximum allowed size ($maxBytes bytes): $entryName")
                        }
                        out.write(buffer, 0, read)
                    }
                    out.toByteArray()
                }
            }
        }

    /** Returns true if [entryName] is a relative, non-directory, traversal-free zip path. */
    fun isSafeEntryName(entryName: String): Boolean {
        if (entryName.isBlank()) return false
        if (entryName.startsWith('/') || entryName.endsWith('/')) return false
        if (entryName.contains('\\') || entryName.contains('\u0000')) return false
        return entryName.split('/').none { it.isEmpty() || it == ".." }
    }

    /** Returns true if [entryName] is a safe, non-hidden image page outside `__MACOSX/`. */
    fun isImagePageEntry(entryName: String): Boolean {
        if (!isSafeEntryName(entryName)) return false
        val segments = entryName.split('/')
        if (segments.any { it.equals(MACOSX_DIR, ignoreCase = true) || it.startsWith('.') }) {
            return false
        }
        val extension =
            segments
                .last()
                .substringAfterLast('.', missingDelimiterValue = "")
                .lowercase(Locale.ROOT)
        return extension in imageExtensions
    }

    private fun compareNaturalPaths(
        left: String,
        right: String,
    ): Int {
        val leftParts = left.split('/')
        val rightParts = right.split('/')
        val sharedCount = minOf(leftParts.size, rightParts.size)
        for (index in 0 until sharedCount) {
            val diff = compareNaturalIgnoreCase(leftParts[index], rightParts[index])
            if (diff != 0) return diff
        }
        val sizeDiff = leftParts.size.compareTo(rightParts.size)
        if (sizeDiff != 0) return sizeDiff
        return left.compareTo(right)
    }

    private fun compareNaturalIgnoreCase(
        left: String,
        right: String,
    ): Int {
        var i = 0
        var j = 0
        while (i < left.length && j < right.length) {
            val leftChar = left[i]
            val rightChar = right[j]
            if (leftChar.isAsciiDigit() && rightChar.isAsciiDigit()) {
                val leftEnd = scanDigitsEnd(left, i)
                val rightEnd = scanDigitsEnd(right, j)
                val numericDiff = compareDigitRuns(left, i, leftEnd, right, j, rightEnd)
                if (numericDiff != 0) return numericDiff
                i = leftEnd
                j = rightEnd
            } else {
                val charDiff = leftChar.lowercaseChar().compareTo(rightChar.lowercaseChar())
                if (charDiff != 0) return charDiff
                i += 1
                j += 1
            }
        }
        return left.length.compareTo(right.length)
    }

    private fun compareDigitRuns(
        left: String,
        leftStart: Int,
        leftEnd: Int,
        right: String,
        rightStart: Int,
        rightEnd: Int,
    ): Int {
        var leftNonZero = leftStart
        while (leftNonZero < leftEnd && left[leftNonZero] == '0') leftNonZero += 1
        var rightNonZero = rightStart
        while (rightNonZero < rightEnd && right[rightNonZero] == '0') rightNonZero += 1

        val leftSigLen = leftEnd - leftNonZero
        val rightSigLen = rightEnd - rightNonZero
        val sigLenDiff = leftSigLen.compareTo(rightSigLen)
        if (sigLenDiff != 0) return sigLenDiff

        for (offset in 0 until leftSigLen) {
            val digitDiff = left[leftNonZero + offset].compareTo(right[rightNonZero + offset])
            if (digitDiff != 0) return digitDiff
        }

        // Tie-break equal numeric values by raw length (e.g. "1" < "01") for strict total ordering.
        return (leftEnd - leftStart).compareTo(rightEnd - rightStart)
    }

    private fun scanDigitsEnd(
        value: String,
        start: Int,
    ): Int {
        var index = start
        while (index < value.length && value[index].isAsciiDigit()) {
            index += 1
        }
        return index
    }

    private fun Char.isAsciiDigit(): Boolean = this in '0'..'9'
}
