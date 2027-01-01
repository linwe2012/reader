package com.linleon.reader.feature.reader.pagination

import com.linleon.reader.model.BookPageIndexState
import com.linleon.reader.model.ChapterPageSummary
import com.linleon.reader.model.PageStartAnchor
import com.linleon.reader.model.PaginationLiveProgress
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
import kotlinx.coroutines.flow.updateAndGet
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
    private val paginateChapter: suspend (
        chapterIndex: Int,
        onChapterProgress: (blocksDone: Int, blocksTotal: Int, pagesSoFar: Int) -> Unit,
    ) -> ChapterPageSummary?,
    dispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val isYieldRequested: () -> Boolean = { false },
    private val persistEveryNChapters: Int = DEFAULT_PERSIST_BATCH_SIZE,
    private val yieldPollMs: Long = DEFAULT_YIELD_POLL_MS,
    private val onLog: ((String) -> Unit)? = null,
    private val onIdleOrComplete: (() -> Unit)? = null,
) : Closeable {
    constructor(
        cache: ChapterPageIndexCache?,
        paginateChapter: suspend (chapterIndex: Int) -> ChapterPageSummary?,
        dispatcher: CoroutineDispatcher = Dispatchers.Default,
        isYieldRequested: () -> Boolean = { false },
        persistEveryNChapters: Int = DEFAULT_PERSIST_BATCH_SIZE,
        yieldPollMs: Long = DEFAULT_YIELD_POLL_MS,
        onLog: ((String) -> Unit)? = null,
        onIdleOrComplete: (() -> Unit)? = null,
    ) : this(
        cache = cache,
        paginateChapter = { ch, _ -> paginateChapter(ch) },
        dispatcher = dispatcher,
        isYieldRequested = isYieldRequested,
        persistEveryNChapters = persistEveryNChapters,
        yieldPollMs = yieldPollMs,
        onLog = onLog,
        onIdleOrComplete = onIdleOrComplete,
    )

    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val generation = AtomicInteger(0)

    @Volatile
    private var currentChapter: Int = 0

    @Volatile
    private var activeJob: Job? = null

    private val _state = MutableStateFlow(BookPageIndexState.empty("", 0))
    val state: StateFlow<BookPageIndexState> = _state.asStateFlow()

    private val _isRunning = MutableStateFlow(false)
    val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

    private val _liveProgress = MutableStateFlow(PaginationLiveProgress())
    val liveProgress: StateFlow<PaginationLiveProgress> = _liveProgress.asStateFlow()

    @Volatile
    private var cachedOnStartCount: Int = 0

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
        cachedOnStartCount = restored.completedChapters
        _liveProgress.value =
            PaginationLiveProgress(
                completedChapters = restored.completedChapters,
                totalChapters = restored.totalChapters,
                cachedChaptersOnStart = cachedOnStartCount,
                isRunning = !restored.isComplete && restored.totalChapters > 0 && restored.layoutKey.isNotBlank(),
                isComplete = restored.isComplete,
                indexedPagesTotal = restored.chapters.values.sumOf { it.pageCount },
            )
        onLog?.invoke(
            "configure chapters=$totalChapters cached=${restored.completedChapters}/$totalChapters priority=$currentChapter keyHash=${layoutKey.hashCode()}",
        )
        if (!restored.isComplete && restored.totalChapters > 0 && restored.layoutKey.isNotBlank()) {
            launchWorker(nextGen)
        } else {
            _isRunning.value = false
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
        if (layoutKey.isBlank()) return
        var merged = false
        val updated =
            _state.updateAndGet { cur ->
                if (cur.layoutKey != layoutKey ||
                    cur.chapters.containsKey(summary.chapterIndex) ||
                    !summary.isValid(cur.totalChapters)
                ) {
                    cur
                } else {
                    val next = cur.withChapter(summary)
                    if (next !== cur) {
                        merged = true
                    }
                    next
                }
            }
        if (!merged) return
        _liveProgress.value =
            _liveProgress.value.copy(
                completedChapters = updated.completedChapters,
                totalChapters = updated.totalChapters,
                isRunning = !updated.isComplete && _isRunning.value,
                isComplete = updated.isComplete,
                indexedPagesTotal = updated.chapters.values.sumOf { it.pageCount },
            )
        cache?.save(updated)
        if (updated.isComplete) {
            activeJob?.cancel()
            activeJob = null
            _isRunning.value = false
            onIdleOrComplete?.invoke()
        }
    }

    /** Cancels in-flight work while keeping already-completed chapter checkpoints persisted. */
    fun stopWork() {
        generation.incrementAndGet()
        activeJob?.cancel()
        activeJob = null
        _isRunning.value = false
        val cur = _state.value
        _liveProgress.value =
            _liveProgress.value.copy(
                activeChapterIndex = -1,
                completedChapters = cur.completedChapters,
                totalChapters = cur.totalChapters,
                isRunning = false,
                isYielded = false,
                isComplete = cur.isComplete,
                indexedPagesTotal = cur.chapters.values.sumOf { it.pageCount },
            )
        if (cur.completedChapters > 0 && cur.layoutKey.isNotBlank()) {
            cache?.save(cur)
        }
        onIdleOrComplete?.invoke()
    }

    private fun launchWorker(expectedGen: Int) {
        _isRunning.value = true
        activeJob =
            scope.launch {
                val skipped = HashSet<Int>()
                var dirtyCount = 0
                try {
                    while (currentCoroutineContext().isActive && generation.get() == expectedGen) {
                        while (isYieldRequested()) {
                            currentCoroutineContext().ensureActive()
                            if (!_liveProgress.value.isYielded) {
                                _liveProgress.value = _liveProgress.value.copy(isYielded = true, isRunning = true)
                            }
                            delay(yieldPollMs)
                        }
                        val snapshot = _state.value
                        if (snapshot.isComplete || generation.get() != expectedGen) break
                        val nextChapter = snapshot.nextChapterToIndex(currentChapter, skipped) ?: break
                        _liveProgress.value =
                            PaginationLiveProgress(
                                activeChapterIndex = nextChapter,
                                completedChapters = snapshot.completedChapters,
                                totalChapters = snapshot.totalChapters,
                                cachedChaptersOnStart = cachedOnStartCount,
                                skippedChapters = skipped.size,
                                activeChapterBlocksDone = 0,
                                activeChapterBlocksTotal = 0,
                                activeChapterPagesSoFar = 0,
                                isRunning = true,
                                isYielded = false,
                                isComplete = false,
                                indexedPagesTotal = snapshot.chapters.values.sumOf { it.pageCount },
                                lastChapterMs = _liveProgress.value.lastChapterMs,
                            )
                        val startMs = System.currentTimeMillis()
                        val summary =
                            try {
                                paginateChapter(nextChapter) { done, total, pagesSoFar ->
                                    if (generation.get() == expectedGen) {
                                        _liveProgress.value =
                                            _liveProgress.value.copy(
                                                activeChapterBlocksDone = done,
                                                activeChapterBlocksTotal = total,
                                                activeChapterPagesSoFar = pagesSoFar,
                                            )
                                    }
                                }
                            } catch (ce: CancellationException) {
                                throw ce
                            } catch (t: Throwable) {
                                onLog?.invoke("error ch=$nextChapter: ${t::class.simpleName}: ${t.message}")
                                null
                            }
                        val elapsedMs = System.currentTimeMillis() - startMs
                        if (generation.get() != expectedGen) break
                        if (summary == null || !summary.isValid(snapshot.totalChapters)) {
                            skipped += nextChapter
                            onLog?.invoke("skip ch=$nextChapter ms=$elapsedMs skipped=${skipped.size}")
                            _liveProgress.value =
                                _liveProgress.value.copy(
                                    skippedChapters = skipped.size,
                                    lastChapterMs = elapsedMs,
                                )
                            continue
                        }
                        var merged = false
                        val updated =
                            _state.updateAndGet { cur ->
                                if (cur.layoutKey != snapshot.layoutKey || cur.chapters.containsKey(summary.chapterIndex)) {
                                    cur
                                } else {
                                    val next = cur.withChapter(summary)
                                    if (next !== cur) merged = true
                                    next
                                }
                            }
                        if (merged) {
                            dirtyCount += 1
                            _liveProgress.value =
                                PaginationLiveProgress(
                                    activeChapterIndex = -1,
                                    completedChapters = updated.completedChapters,
                                    totalChapters = updated.totalChapters,
                                    cachedChaptersOnStart = cachedOnStartCount,
                                    skippedChapters = skipped.size,
                                    isRunning = !updated.isComplete,
                                    isYielded = false,
                                    isComplete = updated.isComplete,
                                    indexedPagesTotal = updated.chapters.values.sumOf { it.pageCount },
                                    lastChapterMs = elapsedMs,
                                )
                            onLog?.invoke(
                                "done ch=$nextChapter pages=${summary.pageCount} ms=$elapsedMs progress=${updated.completedChapters}/${updated.totalChapters}",
                            )
                            if (dirtyCount >= persistEveryNChapters || updated.isComplete) {
                                cache?.save(updated)
                                dirtyCount = 0
                            }
                        }
                    }
                    if (generation.get() == expectedGen) {
                        val done = _state.value
                        _liveProgress.value =
                            _liveProgress.value.copy(
                                activeChapterIndex = -1,
                                completedChapters = done.completedChapters,
                                totalChapters = done.totalChapters,
                                skippedChapters = skipped.size,
                                isRunning = false,
                                isYielded = false,
                                isComplete = done.isComplete,
                                indexedPagesTotal = done.chapters.values.sumOf { it.pageCount },
                            )
                        onLog?.invoke(
                            "finished completed=${done.completedChapters}/${done.totalChapters} skipped=${skipped.size} complete=${done.isComplete}",
                        )
                    }
                } finally {
                    if (generation.get() == expectedGen) {
                        _isRunning.value = false
                    }
                    if (dirtyCount > 0 && generation.get() == expectedGen) {
                        val cur = _state.value
                        if (cur.completedChapters > 0 && cur.layoutKey.isNotBlank()) {
                            cache?.save(cur)
                        }
                    }
                    if (generation.get() == expectedGen) {
                        onIdleOrComplete?.invoke()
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

/**
 * Extracts per-chapter [ChapterPageSummary] entries from a foreground window's paginated pages
 * for every chapter completely contained within `[windowStartLine, windowEndLineExclusive)`.
 */
internal fun extractForegroundChapterSummaries(
    windowStartLine: Int,
    windowEndLineExclusive: Int,
    pageStarts: List<Pair<Int, Int>>,
    totalChapters: Int,
    totalLines: Int,
    chapterStartLine: (Int) -> Int,
): List<ChapterPageSummary> {
    if (pageStarts.isEmpty() || totalChapters <= 0 || windowEndLineExclusive <= windowStartLine) {
        return emptyList()
    }
    val summaries = ArrayList<ChapterPageSummary>(3)
    for (ch in 0 until totalChapters) {
        val chStart = chapterStartLine(ch)
        val chEnd = if (ch + 1 < totalChapters) chapterStartLine(ch + 1) else totalLines
        if (chEnd <= chStart) continue
        if (chStart < windowStartLine || chEnd > windowEndLineExclusive) continue

        var prevLine = chStart
        var prevChar = 0
        val anchors = ArrayList<PageStartAnchor>()
        for ((rawLine, rawChar) in pageStarts) {
            if (rawLine < chStart || rawLine >= chEnd) continue
            val line = rawLine.coerceAtLeast(prevLine)
            val safeChar = rawChar.coerceAtLeast(0)
            val charOffset = if (line == prevLine) safeChar.coerceAtLeast(prevChar) else safeChar
            prevLine = line
            prevChar = charOffset
            anchors += PageStartAnchor(chapterIndex = ch, blockIndex = line, charOffset = charOffset)
        }
        if (anchors.isNotEmpty()) {
            val summary = ChapterPageSummary(chapterIndex = ch, pageCount = anchors.size, pageStarts = anchors)
            if (summary.isValid(totalChapters)) {
                summaries += summary
            }
        }
    }
    return summaries
}
