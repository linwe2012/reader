package com.linleon.reader.model

import java.io.File
import java.security.MessageDigest

/** Reason why two or more books were grouped as duplicates. */
enum class DuplicateMatchReason {
    IDENTICAL_CONTENT,
    MATCHING_TITLE_AND_FORMAT,
}

/** A single candidate inside a duplicate cluster. */
data class DuplicateBookCandidate(
    val book: Book,
    val contentSha256: String?,
    val fileSizeBytes: Long,
    val readingProgression: Double,
)

/** A group of two or more books that appear to be duplicates. */
data class DuplicateBookGroup(
    val groupKey: String,
    val label: String,
    val reason: DuplicateMatchReason,
    val candidates: List<DuplicateBookCandidate>,
)

/** Pure duplicate detector grouping books by exact SHA-256 hash or normalized metadata. */
object DuplicateBookFinder {
    private const val HASH_BUFFER_BYTES = 32 * 1024

    /** Computes a lowercase hex SHA-256 digest of [file]. */
    fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(HASH_BUFFER_BYTES)
        file.inputStream().use { inp ->
            while (true) {
                val read = inp.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /** Clusters [candidates] into duplicate groups of size >= 2, prioritizing exact hash matches. */
    fun findDuplicates(candidates: List<DuplicateBookCandidate>): List<DuplicateBookGroup> {
        val groups = mutableListOf<DuplicateBookGroup>()
        val claimedIds = mutableSetOf<BookId>()

        // Pass 1: exact SHA-256 matches
        candidates
            .filter { !it.contentSha256.isNullOrBlank() }
            .groupBy { it.contentSha256.orEmpty() }
            .filterValues { it.size >= 2 }
            .forEach { (hash, members) ->
                val sorted = sortPreferredFirst(members)
                claimedIds.addAll(sorted.map { it.book.id })
                groups.add(
                    DuplicateBookGroup(
                        groupKey = "sha256:$hash",
                        label = sorted.first().book.effectiveTitle,
                        reason = DuplicateMatchReason.IDENTICAL_CONTENT,
                        candidates = sorted,
                    ),
                )
            }

        // Pass 2: normalized (title + format) matches among remaining books
        candidates
            .filter { it.book.id !in claimedIds }
            .groupBy { candidate ->
                val titleKey = normalizeTitle(candidate.book.effectiveTitle)
                if (titleKey.isEmpty()) "" else "$titleKey|${candidate.book.format.name}"
            }.filterKeys { it.isNotEmpty() }
            .filterValues { it.size >= 2 }
            .forEach { (metaKey, members) ->
                val sorted = sortPreferredFirst(members)
                groups.add(
                    DuplicateBookGroup(
                        groupKey = "meta:$metaKey",
                        label = sorted.first().book.effectiveTitle,
                        reason = DuplicateMatchReason.MATCHING_TITLE_AND_FORMAT,
                        candidates = sorted,
                    ),
                )
            }

        return groups.sortedBy { it.label.lowercase() }
    }

    private fun sortPreferredFirst(members: List<DuplicateBookCandidate>): List<DuplicateBookCandidate> =
        members.sortedWith(
            compareByDescending<DuplicateBookCandidate> { it.readingProgression }
                .thenByDescending { it.book.downloadState == DownloadState.LOCAL }
                .thenByDescending { it.fileSizeBytes },
        )

    private fun normalizeTitle(raw: String): String =
        raw
            .trim()
            .lowercase()
            .replace(Regex("[\\s\\p{P}“”‘’「」『』【】（）()]+"), "")
}
