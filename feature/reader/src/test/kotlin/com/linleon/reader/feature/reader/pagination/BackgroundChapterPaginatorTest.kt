package com.linleon.reader.feature.reader.pagination

import com.linleon.reader.model.BookPageIndexState
import com.linleon.reader.model.ChapterPageSummary
import com.linleon.reader.model.PageStartAnchor
import com.linleon.reader.model.PaginationLayoutKey
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicBoolean

class BackgroundChapterPaginatorTest {
    private val sampleKey =
        PaginationLayoutKey(
            bookRevision = "rev-1",
            widthPx = 1080,
            heightPx = 1920,
            fontFamily = "Serif",
            fontSizeScaleX100 = 100,
            fontWeight = 400,
            lineHeightX100 = 150,
            paragraphSpacingX100 = 60,
            letterSpacingX100 = 0,
            headingSizeScaleX100 = 120,
            headingBold = true,
            publisherStyles = true,
            densityX100 = 300,
            fontScaleX100 = 100,
            localeTag = "en",
            chineseScriptMode = "ORIGINAL",
            textAlignment = "JUSTIFIED",
            hyphenation = true,
            wrapCodeBlocks = false,
        ).toCanonicalKey()

    @Test
    fun pageIndexPriorityOrderAndExactCountsNeverExtrapolate() {
        var state = BookPageIndexState.empty(sampleKey, totalChapters = 5)
        assertEquals(2, state.nextChapterToIndex(currentChapter = 2))
        assertNull(state.globalPageOf(2, 0))
        assertNull(state.totalPagesIfComplete())

        state = state.withChapter(ChapterPageSummary(2, pageCount = 4))
        assertEquals(3, state.nextChapterToIndex(2))
        assertEquals(4, state.chapterPageCount(2))
        assertNull(state.globalPageOf(2, 0))

        state = state.withChapter(ChapterPageSummary(3, pageCount = 3))
        assertEquals(1, state.nextChapterToIndex(2))

        state = state.withChapter(ChapterPageSummary(1, pageCount = 2))
        assertEquals(0, state.nextChapterToIndex(2))
        assertNull(state.globalPageOf(2, 1))

        state = state.withChapter(ChapterPageSummary(0, pageCount = 5))
        // Prefix 0..1 is complete (5 + 2 = 7), so chapter 2 local page 1 is exact global page 9.
        assertEquals(9, state.globalPageOf(2, 1))
        assertNull(state.totalPagesIfComplete())
        assertEquals(4, state.nextChapterToIndex(2))

        state = state.withChapter(ChapterPageSummary(4, pageCount = 6))
        assertTrue(state.isComplete)
        assertEquals(20, state.totalPagesIfComplete())
        assertEquals(2 to 1, state.resolveGlobalPage(9))
        assertNull(state.nextChapterToIndex(2))
    }

    @Test
    fun cacheRoundTripsValidChaptersAndDropsCorruptLines() {
        val dir = Files.createTempDirectory("page-idx-test").toFile()
        try {
            val cache = ChapterPageIndexCache(dir, maxCachedFiles = 2)
            val state =
                BookPageIndexState
                    .empty(sampleKey, totalChapters = 3)
                    .withChapter(
                        ChapterPageSummary(
                            chapterIndex = 0,
                            pageCount = 2,
                            pageStarts = listOf(PageStartAnchor(0, 0, 0), PageStartAnchor(0, 3, 12)),
                        ),
                    ).withChapter(
                        ChapterPageSummary(
                            chapterIndex = 2,
                            pageCount = 1,
                            pageStarts = listOf(PageStartAnchor(2, 0, 0)),
                        ),
                    )
            cache.save(state)

            val loaded = cache.load(sampleKey, totalChapters = 3)
            assertEquals(2, loaded.completedChapters)
            assertEquals(2, loaded.chapterPageCount(0))
            assertEquals(1, loaded.chapterPageCount(2))
            assertFalse(loaded.isComplete)

            // Corrupt a single line directly and verify surviving chapters load cleanly.
            val file = dir.listFiles()!!.single { it.extension == "pidx" }
            file.appendText("1\tCORRUPT\n")
            val loadedAfterCorruption = cache.load(sampleKey, totalChapters = 3)
            assertEquals(2, loadedAfterCorruption.completedChapters)
            assertNull(loadedAfterCorruption.chapterPageCount(1))
        } finally {
            dir.deleteRecursively()
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun backgroundPaginatorIndexesInPriorityOrderAndPersists() =
        runTest {
            val dir = Files.createTempDirectory("page-idx-sched").toFile()
            try {
                val cache = ChapterPageIndexCache(dir)
                val order = mutableListOf<Int>()
                val yieldFlag = AtomicBoolean(false)
                val dispatcher = StandardTestDispatcher(testScheduler)
                val paginator =
                    BackgroundChapterPaginator(
                        cache = cache,
                        paginateChapter = { ch ->
                            order += ch
                            ChapterPageSummary(ch, pageCount = ch + 1)
                        },
                        dispatcher = dispatcher,
                        isYieldRequested = { yieldFlag.get() },
                    )
                paginator.configure(sampleKey, totalChapters = 4, priorityChapter = 2)
                advanceUntilIdle()

                assertEquals(listOf(2, 3, 1, 0), order)
                assertTrue(paginator.state.value.isComplete)
                assertEquals(10, paginator.state.value.totalPagesIfComplete())

                val reloaded = cache.load(sampleKey, totalChapters = 4)
                assertTrue(reloaded.isComplete)
                paginator.close()
            } finally {
                dir.deleteRecursively()
            }
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun skippedChapterDoesNotStallRemainingChapters() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val paginator =
                BackgroundChapterPaginator(
                    cache = null,
                    paginateChapter = { ch ->
                        if (ch == 1) null else ChapterPageSummary(ch, pageCount = 2)
                    },
                    dispatcher = dispatcher,
                )
            paginator.configure(sampleKey, totalChapters = 3, priorityChapter = 0)
            advanceUntilIdle()

            assertEquals(2, paginator.state.value.completedChapters)
            assertFalse(paginator.isRunning.value)
            assertFalse(paginator.state.value.isComplete)
            assertEquals(2, paginator.state.value.chapterPageCount(0))
            assertEquals(2, paginator.state.value.chapterPageCount(2))
            paginator.close()
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun recordChapterResultSkipsBackgroundWorkAndInvokesOnIdleOrComplete() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val backgroundComputed = mutableListOf<Int>()
            var idleCallbacks = 0
            val paginator =
                BackgroundChapterPaginator(
                    cache = null,
                    paginateChapter = { ch ->
                        backgroundComputed += ch
                        ChapterPageSummary(ch, pageCount = 3)
                    },
                    dispatcher = dispatcher,
                    onIdleOrComplete = { idleCallbacks += 1 },
                )
            paginator.configure(sampleKey, totalChapters = 3, priorityChapter = 1)
            // Foreground finishes chapter 1 before the background worker runs.
            paginator.recordChapterResult(sampleKey, ChapterPageSummary(chapterIndex = 1, pageCount = 5))
            advanceUntilIdle()

            assertFalse(1 in backgroundComputed)
            assertEquals(5, paginator.state.value.chapterPageCount(1))
            assertEquals(3, paginator.state.value.chapterPageCount(0))
            assertEquals(3, paginator.state.value.chapterPageCount(2))
            assertTrue(paginator.state.value.isComplete)
            assertTrue(idleCallbacks >= 1)
            paginator.close()
        }

    @Test
    fun extractForegroundChapterSummariesOnlyIncludesFullyContainedChapters() {
        val starts = intArrayOf(0, 100, 220, 350)
        val pageStarts =
            listOf(
                50 to 0,   // partial chapter 0 (window starts at 40)
                100 to 0,  // chapter 1 page 1
                145 to 12, // chapter 1 page 2
                220 to 0,  // chapter 2 page 1
                260 to 0,  // chapter 2 page 2
                310 to 4,  // chapter 2 page 3
                350 to 0,  // partial chapter 3 (window ends at 380, totalLines = 500)
            )
        val summaries =
            extractForegroundChapterSummaries(
                windowStartLine = 40,
                windowEndLineExclusive = 380,
                pageStarts = pageStarts,
                totalChapters = 4,
                totalLines = 500,
                chapterStartLine = { starts[it] },
            )
        assertEquals(listOf(1, 2), summaries.map { it.chapterIndex })
        assertEquals(2, summaries[0].pageCount)
        assertEquals(3, summaries[1].pageCount)
        assertTrue(summaries.all { it.isValid(4) })
    }
}
