package com.linleon.reader.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class DuplicateBookFinderTest {
    private fun book(
        id: String,
        title: String,
        format: BookFormat = BookFormat.EPUB,
        size: Long = 1000L,
    ): Book =
        Book(
            id = BookId(id),
            sourceType = BookSourceType.LOCAL_DOWNLOADED,
            sourceUri = "file:///$id",
            format = format,
            title = title,
            author = "Author",
            downloadState = DownloadState.LOCAL,
            fileSizeBytes = size,
            addedAtEpochMs = 0L,
        )

    @Test
    fun groupsBySha256FirstThenNormalizedTitleAndFormat() {
        val candidates =
            listOf(
                DuplicateBookCandidate(
                    book = book("1", "Book A"),
                    contentSha256 = "abc",
                    fileSizeBytes = 100,
                    readingProgression = 0.2,
                ),
                DuplicateBookCandidate(
                    book = book("2", "Book A copy"),
                    contentSha256 = "abc",
                    fileSizeBytes = 100,
                    readingProgression = 0.7,
                ),
                DuplicateBookCandidate(
                    book = book("3", "围棋：我和AI五五开", BookFormat.TXT),
                    contentSha256 = null,
                    fileSizeBytes = 300,
                    readingProgression = 0.5,
                ),
                DuplicateBookCandidate(
                    book = book("4", "围棋: 我和AI五五开", BookFormat.TXT),
                    contentSha256 = null,
                    fileSizeBytes = 300,
                    readingProgression = 0.1,
                ),
                DuplicateBookCandidate(
                    book = book("5", "围棋：我和AI五五开", BookFormat.EPUB),
                    contentSha256 = null,
                    fileSizeBytes = 400,
                    readingProgression = 0.0,
                ),
            )

        val groups = DuplicateBookFinder.findDuplicates(candidates)
        assertEquals(2, groups.size)

        val hashGroup = groups.first { it.reason == DuplicateMatchReason.IDENTICAL_CONTENT }
        assertEquals(listOf("2", "1"), hashGroup.candidates.map { it.book.id.value })

        val metaGroup = groups.first { it.reason == DuplicateMatchReason.MATCHING_TITLE_AND_FORMAT }
        assertEquals(listOf("3", "4"), metaGroup.candidates.map { it.book.id.value })
    }

    @Test
    fun computesStableSha256Digest() {
        val tmp: File = Files.createTempFile("dup-sha", ".txt").toFile()
        try {
            tmp.writeText("reader-duplicate-check")
            val h1 = DuplicateBookFinder.sha256(tmp)
            val h2 = DuplicateBookFinder.sha256(tmp)
            assertEquals(h1, h2)
            assertTrue(h1.length == 64)
        } finally {
            tmp.delete()
        }
    }
}
