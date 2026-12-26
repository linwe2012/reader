package com.linleon.reader.feature.reader.text

import com.linleon.reader.model.AnalyzedTextBook
import com.linleon.reader.model.TextBookWindow
import org.junit.Assert.assertEquals
import org.junit.Test

class TextPagedFooterLabelTest {
    @Test
    fun fullBookUsesExactRenderedPageCountEvenWhenAllPagesShareOneLine() {
        val window = textWindow(startChunk = 0, endChunk = 0, totalChunks = 1)

        assertEquals("3 / 3", pagedTextPageLabel(pageIndex = 2, pageCount = 3, textWindow = window))
    }

    @Test
    fun partialWindowAdvancesByLocalPageIndexAndMarksCountApproximate() {
        val window = textWindow(startChunk = 2, endChunk = 4, totalChunks = 8, startByte = 2_000, endByte = 5_000)

        assertEquals("21 / ~100", pagedTextPageLabel(pageIndex = 0, pageCount = 30, textWindow = window))
        assertEquals("22 / ~100", pagedTextPageLabel(pageIndex = 1, pageCount = 30, textWindow = window))
    }

    @Test
    fun partialWindowPageEstimateDoesNotOverflowForLargeFiles() {
        val window =
            textWindow(
                startChunk = 1,
                endChunk = 1,
                totalChunks = 3,
                startByte = Long.MAX_VALUE - 1,
                endByte = Long.MAX_VALUE,
                fileSizeBytes = Long.MAX_VALUE,
            )

        assertEquals("9223372036854775807 / ~9223372036854775807", pagedTextPageLabel(0, 1, window))
    }

    private fun textWindow(
        startChunk: Int,
        endChunk: Int,
        totalChunks: Int,
        startByte: Long = 0,
        endByte: Long = 1_000,
        fileSizeBytes: Long = 10_000,
    ): TextBookWindow =
        TextBookWindow(
            startChunk = startChunk,
            endChunkInclusive = endChunk,
            totalChunks = totalChunks,
            startByteOffset = startByte,
            endByteOffset = endByte,
            fileSizeBytes = fileSizeBytes,
            startLineIndex = 0,
            endLineIndexExclusive = 1,
            totalLines = 1,
            analyzedBook = AnalyzedTextBook(emptyList(), emptyList(), emptyList(), null),
        )
}
