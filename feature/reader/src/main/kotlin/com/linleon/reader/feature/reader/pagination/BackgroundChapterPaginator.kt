package com.linleon.reader.feature.reader.pagination

import com.linleon.reader.model.BookPageIndexState
import com.linleon.reader.model.ChapterPageSummary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.Closeable
import java.util.concurrent.atomic.AtomicInteger

/** Public immutable snapshot of viewport/text geometry forwarded from the reader to [BackgroundChapterPaginator]. */
data class PaginationGeometry(
    val widthPx: Int,
    val heightPx: Int,
    val widthUnitsPerLine: Double,
    val usableHeightPx: Float,
    val lineHeightPx: Float,
    val paragraphGapPx: Float,
    val headingSizeScale: Float,
    val chapterTitleTopMarginLines: Float,
    val chapterTitleBottomMarginLines: Float,
    val baseFontSizeSp: Float,
    val density: Float,
    val fontScale: Float,
    val respectPublisherStyles: Boolean,
    val localeTag: String,
)

/**
 * Single-worker cancellable background scheduler that paginates chapters in priority order
 * (current -> adjacent -> earlier missing -> remaining), publishes immutable [BookPageIndexState]
 * updates after each chapter completes, and persists completed checkpoints atomically.
 *
 * Yielding during active gestures or page-turn animations prevents speculative indexing from
 * competing with foreground frame times.
 */
class BackgroundChapterPaginator(
    private val cache: ChapterPageIndexCache?,
    private val paginateChapter: suspend (chapterIndex: Int) -> ChapterPageSummary?,
    dispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val isYieldRequested: () -> Boolean = { false },
    private val persistEveryNChapters: Int = DEFAULT_PERSIST_BATCH_SIZE,
    private val yieldPollMs: Long = DEFAULT_YIELD_POLL_MS,
) : Closeable {
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val generation = AtomicInteger(0)

    @Volatile
    private var currentChapter: Int = 0

    @Volatile
    private var activeJob: Job? = null

    private val _state = MutableStateFlow(BookPageIndexState.empty("", 0))
    val state: StateFlow<BookPageIndexState> = _state.asStateFlow()

    /**
     * Starts or switches indexing to [layoutKey] across [totalChapters], immediately restoring
     * any valid cached chapter summaries from disk before scheduling missing chapters.
     */
    fun configure(
        layoutKey: String,
        totalChapters: Int,
        priorityChapter: Int,
    ) {
        currentChapter = priorityChapter.coerceIn(0, (totalChapters - 1).coerceAtLeast(0))
        val cur = _state.value
        if (cur.layoutKey == layoutKey && cur.totalChapters == totalChapters) {
            if (!cur.isComplete && activeJob?.isActive != true) {
                launchWorker(generation.get())
            }
            return
        }

        val nextGen = generation.incrementAndGet()
        activeJob?.cancel()
        val restored =
            if (layoutKey.isNotBlank() && totalChapters > 0) {
                cache?.load(layoutKey, totalChapters) ?: BookPageIndexState.empty(layoutKey, totalChapters)
            } else {
                BookPageIndexState.empty(layoutKey, totalChapters)
            }
        _state.value = restored
        if (!restored.isComplete && restored.totalChapters > 0 && restored.layoutKey.isNotBlank()) {
            launchWorker(nextGen)
        }
    }

    /** Updates the priority chapter when the user jumps or turns into a new chapter. */
    fun setPriorityChapter(chapterIndex: Int) {
        val total = _state.value.totalChapters
        if (total <= 0) return
        currentChapter = chapterIndex.coerceIn(0, total - 1)
    }

    /** Records an already-computed foreground chapter summary directly into the index & cache. */
    fun recordChapterResult(
        layoutKey: String,
        summary: ChapterPageSummary,
    ) {
        val cur = _state.value
        if (cur.layoutKey != layoutKey) return
        val updated = cur.withChapter(summary)
        if (updated !== cur) {
            _state.value = updated
            cache?.save(updated)
        }
    }

    /** Cancels in-flight work while keeping already-completed chapter checkpoints persisted. */
    fun stopWork() {
        generation.incrementAndGet()
        activeJob?.cancel()
        activeJob = null
        val cur = _state.value
        if (cur.completedChapters > 0 && cur.layoutKey.isNotBlank()) {
            cache?.save(cur)
        }
    }

    private fun launchWorker(expectedGen: Int) {
        activeJob =
            scope.launch {
                var dirtyCount = 0
                try {
                    while (currentCoroutineContext().isActive && generation.get() == expectedGen) {
                        while (isYieldRequested()) {
                            currentCoroutineContext().ensureActive()
                            delay(yieldPollMs)
                        }
                        val snapshot = _state.value
                        if (snapshot.isComplete || generation.get() != expectedGen) break
                        val nextChapter = snapshot.nextChapterToIndex(currentChapter) ?: break
                        val summary =
                            try {
                                paginateChapter(nextChapter)
                            } catch (ce: CancellationException) {
                                throw ce
                            } catch (_: Throwable) {
                                null
                            }
                        if (generation.get() != expectedGen) break
                        if (summary == null || !summary.isValid(snapshot.totalChapters)) {
                            // Avoid busy-looping if a chapter temporarily cannot be decoded.
                            break
                        }
                        val updated = _state.value.withChapter(summary)
                        if (updated !== _state.value) {
                            _state.value = updated
                            dirtyCount += 1
                            if (dirtyCount >= persistEveryNChapters || updated.isComplete) {
                                cache?.save(updated)
                                dirtyCount = 0
                            }
                        }
                    }
                } finally {
                    if (dirtyCount > 0 && generation.get() == expectedGen) {
                        val cur = _state.value
                        if (cur.completedChapters > 0 && cur.layoutKey.isNotBlank()) {
                            cache?.save(cur)
                        }
                    }
                }
            }
    }

    override fun close() {
        stopWork()
        scope.cancel()
    }

    companion object {
        private const val DEFAULT_PERSIST_BATCH_SIZE = 4
        private const val DEFAULT_YIELD_POLL_MS = 120L
    }
}
