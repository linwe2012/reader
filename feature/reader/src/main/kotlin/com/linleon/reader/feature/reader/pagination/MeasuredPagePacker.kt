package com.linleon.reader.feature.reader.pagination

import com.linleon.reader.model.PageStartAnchor

/** Kind of measured block supplied to [MeasuredPagePacker]. */
enum class MeasuredBlockKind {
    PROSE,
    HEADING,
    FIGURE,
    TABLE,
    CODE,
    HARD_BREAK,
}

/** Diagnostic reason why a packed page ended before consuming more input. */
enum class PageBreakReason {
    NEXT_LINE_TOO_TALL,
    EXPLICIT_BREAK,
    CHAPTER_END,
    HEADING_KEEP_WITH_NEXT,
    INDIVISIBLE_FIGURE,
    OVERSIZED_ITEM,
}

/** Measured line box relative to the top of its owning block (in pixels). */
data class MeasuredLineBox(
    val startChar: Int,
    val endChar: Int,
    val topPx: Float,
    val baselinePx: Float,
    val bottomPx: Float,
)

/**
 * Immutable measured block input consumed by [MeasuredPagePacker].
 * Produced once by the platform text/image measurer (Android `TextMeasurer` or fake test fixtures).
 */
data class MeasuredBlockInput(
    val chapterIndex: Int,
    val blockIndex: Int,
    val kind: MeasuredBlockKind,
    val lines: List<MeasuredLineBox> = emptyList(),
    val fixedHeightPx: Float = 0f,
    val captionLines: List<MeasuredLineBox> = emptyList(),
    val captionGapPx: Float = 0f,
    val spacingBeforePx: Float = 0f,
    val spacingAfterPx: Float = 0f,
    val keepWithNext: Boolean = (kind == MeasuredBlockKind.HEADING),
    val orphanLines: Int = DEFAULT_ORPHAN_WIDOW_LINES,
    val widowLines: Int = DEFAULT_ORPHAN_WIDOW_LINES,
    val allowSplit: Boolean = (kind == MeasuredBlockKind.PROSE || kind == MeasuredBlockKind.TABLE || kind == MeasuredBlockKind.CODE),
    val tailExtraPx: Float = 0f,
) {
    /** Total intrinsic height of an indivisible block (figure + caption + gap). */
    val totalIndivisibleHeightPx: Float
        get() {
            val mediaH = fixedHeightPx.coerceAtLeast(0f)
            val captionH = captionLines.lastOrNull()?.bottomPx?.coerceAtLeast(0f) ?: 0f
            return if (captionH > 0f) mediaH + captionGapPx.coerceAtLeast(0f) + captionH else mediaH
        }

    companion object {
        const val DEFAULT_ORPHAN_WIDOW_LINES = 2
    }
}

/** Slice of a measured block placed onto a single page. */
data class PackedPageFragment(
    val chapterIndex: Int,
    val blockIndex: Int,
    val kind: MeasuredBlockKind,
    val firstLineIndex: Int,
    val lastLineIndexExclusive: Int,
    val startCharOffset: Int,
    val endCharOffsetExclusive: Int,
    val topYPx: Float,
    val heightPx: Float,
) {
    val lineCount: Int
        get() = (lastLineIndexExclusive - firstLineIndex).coerceAtLeast(0)
}

/** A single deterministically packed page with exact anchors and break reason. */
data class PackedPage(
    val pageIndex: Int,
    val startAnchor: PageStartAnchor,
    val endAnchorExclusive: PageStartAnchor,
    val fragments: List<PackedPageFragment>,
    val usedHeightPx: Float,
    val breakReason: PageBreakReason,
)

/**
 * Pure, deterministic page packer implementing Phase 3 of `plans/ir-pagination.md`.
 *
 * Guarantees:
 * - Every source range is emitted exactly once in reading order (no lost or repeated lines).
 * - Consecutive [MeasuredBlockKind.HARD_BREAK] markers collapse cleanly without blank pages.
 * - Paragraphs split at the longest legal measured line prefix respecting orphan/widow limits,
 *   relaxing soft rules whenever they would prevent forward progress.
 * - Headings with `keepWithNext` stay with the following block's first line when feasible.
 * - Figures keep with captions when feasible and emit an `OVERSIZED_ITEM` fallback on empty pages.
 */
object MeasuredPagePacker {
    /**
     * Returns the longest contiguous line prefix starting at [startLine] whose height plus
     * [tailExtraPx] (e.g. font descender/line-height tail below the last line bottom) fits within
     * [availableHeightPx].
     */
    fun fittingLineCount(
        lines: List<MeasuredLineBox>,
        startLine: Int,
        availableHeightPx: Float,
        tailExtraPx: Float = 0f,
    ): Int {
        if (availableHeightPx <= 0f || startLine >= lines.size) return 0
        val safeStart = startLine.coerceAtLeast(0)
        val safeTail = tailExtraPx.coerceAtLeast(0f)
        val sliceOriginTop = if (safeStart == 0) 0f else lines[safeStart].topPx
        var fitCount = 0
        while (safeStart + fitCount < lines.size) {
            val lineBottom = lines[safeStart + fitCount].bottomPx - sliceOriginTop
            if (lineBottom + safeTail <= availableHeightPx) {
                fitCount += 1
            } else {
                break
            }
        }
        return fitCount
    }

    fun pack(
        blocks: List<MeasuredBlockInput>,
        availableHeightPx: Float,
        blockGapPx: Float = 0f,
    ): List<PackedPage> {
        if (blocks.isEmpty()) return emptyList()
        val maxH = availableHeightPx.coerceAtLeast(1f)
        val gap = blockGapPx.coerceAtLeast(0f)

        val pages = mutableListOf<PackedPage>()
        val curFragments = mutableListOf<PackedPageFragment>()
        var usedH = 0f

        fun flush(reason: PageBreakReason) {
            if (curFragments.isEmpty()) return
            val first = curFragments.first()
            val last = curFragments.last()
            pages +=
                PackedPage(
                    pageIndex = pages.size,
                    startAnchor = PageStartAnchor(first.chapterIndex, first.blockIndex, first.startCharOffset),
                    endAnchorExclusive = PageStartAnchor(last.chapterIndex, last.blockIndex, last.endCharOffsetExclusive),
                    fragments = curFragments.toList(),
                    usedHeightPx = usedH,
                    breakReason = reason,
                )
            curFragments.clear()
            usedH = 0f
        }

        fun gapBeforeCurrent(): Float = if (curFragments.isEmpty()) 0f else gap

        var i = 0
        while (i < blocks.size) {
            val block = blocks[i]
            if (block.kind == MeasuredBlockKind.HARD_BREAK) {
                // Consume consecutive hard breaks once; never emit a blank page.
                while (i + 1 < blocks.size && blocks[i + 1].kind == MeasuredBlockKind.HARD_BREAK) {
                    i += 1
                }
                if (curFragments.isNotEmpty()) {
                    flush(PageBreakReason.EXPLICIT_BREAK)
                }
                i += 1
                continue
            }

            if (block.kind == MeasuredBlockKind.FIGURE) {
                val topSpace = gapBeforeCurrent() + if (curFragments.isEmpty()) 0f else block.spacingBeforePx.coerceAtLeast(0f)
                val figureH = block.totalIndivisibleHeightPx
                val remaining = maxH - usedH - topSpace
                if (figureH <= remaining || curFragments.isEmpty()) {
                    val reason = if (figureH > remaining) PageBreakReason.OVERSIZED_ITEM else null
                    val y = usedH + topSpace
                    curFragments +=
                        PackedPageFragment(
                            chapterIndex = block.chapterIndex,
                            blockIndex = block.blockIndex,
                            kind = block.kind,
                            firstLineIndex = 0,
                            lastLineIndexExclusive = block.captionLines.size,
                            startCharOffset = 0,
                            endCharOffsetExclusive = block.captionLines.lastOrNull()?.endChar ?: 0,
                            topYPx = y,
                            heightPx = figureH.coerceAtMost(maxH - y).coerceAtLeast(0f),
                        )
                    usedH = (y + figureH).coerceAtLeast(usedH)
                    if (reason != null) {
                        flush(reason)
                    } else if (i + 1 < blocks.size) {
                        usedH += block.spacingAfterPx.coerceAtLeast(0f)
                    }
                    i += 1
                } else {
                    flush(PageBreakReason.INDIVISIBLE_FIGURE)
                }
                continue
            }

            val lines = block.lines
            if (lines.isEmpty()) {
                i += 1
                continue
            }

            // Keep heading (or any keepWithNext block) with the first line of the next non-break block if feasible.
            if (block.keepWithNext && curFragments.isNotEmpty()) {
                val topSpace = gapBeforeCurrent() + block.spacingBeforePx.coerceAtLeast(0f)
                val headingH = lines.last().bottomPx.coerceAtLeast(0f)
                val nextMinH = findNextMinimumFollowHeight(blocks, i + 1, gap)
                val needed = topSpace + headingH + nextMinH
                if (needed > maxH - usedH && headingH + nextMinH <= maxH) {
                    flush(PageBreakReason.HEADING_KEEP_WITH_NEXT)
                    continue
                }
            }

            var lineIdx = 0
            while (lineIdx < lines.size) {
                val isFirstSlice = lineIdx == 0
                val topSpace =
                    if (curFragments.isEmpty()) {
                        0f
                    } else {
                        gap + if (isFirstSlice) block.spacingBeforePx.coerceAtLeast(0f) else 0f
                    }
                val remaining = maxH - usedH - topSpace
                val sliceOriginTop = if (lineIdx == 0) 0f else lines[lineIdx].topPx
                val tailExtra = block.tailExtraPx.coerceAtLeast(0f)

                // Find longest legal prefix of lines whose bottom + tailExtra fits within `remaining`.
                var fitCount = fittingLineCount(lines, lineIdx, remaining, tailExtra)

                if (fitCount == 0) {
                    if (curFragments.isNotEmpty()) {
                        flush(PageBreakReason.NEXT_LINE_TOO_TALL)
                        continue
                    } else {
                        // Oversized single line on an empty page: always consume at least 1 line to guarantee progress.
                        fitCount = 1
                    }
                }

                val remainingLinesAfterFullFit = lines.size - (lineIdx + fitCount)
                if (remainingLinesAfterFullFit > 0 && block.allowSplit) {
                    val orphan = block.orphanLines.coerceAtLeast(1)
                    val widow = block.widowLines.coerceAtLeast(1)
                    // Enforce orphan minimum when starting a block mid-page.
                    if (isFirstSlice && fitCount < orphan && curFragments.isNotEmpty()) {
                        flush(PageBreakReason.NEXT_LINE_TOO_TALL)
                        continue
                    }
                    // Enforce widow minimum when enough lines fit to pull back safely.
                    if (remainingLinesAfterFullFit < widow) {
                        val pullBack = widow - remainingLinesAfterFullFit
                        val adjusted = fitCount - pullBack
                        if (adjusted >= orphan && adjusted >= 1) {
                            fitCount = adjusted
                        }
                    }
                } else if (remainingLinesAfterFullFit > 0 && !block.allowSplit && curFragments.isNotEmpty()) {
                    // Non-splittable block that doesn't fit whole on a non-empty page moves cleanly to next page.
                    flush(PageBreakReason.NEXT_LINE_TOO_TALL)
                    continue
                }

                val endIdx = lineIdx + fitCount
                val lastLine = lines[endIdx - 1]
                val sliceH = (lastLine.bottomPx - sliceOriginTop).coerceAtLeast(0f) + tailExtra
                val y = usedH + topSpace
                curFragments +=
                    PackedPageFragment(
                        chapterIndex = block.chapterIndex,
                        blockIndex = block.blockIndex,
                        kind = block.kind,
                        firstLineIndex = lineIdx,
                        lastLineIndexExclusive = endIdx,
                        startCharOffset = lines[lineIdx].startChar,
                        endCharOffsetExclusive = lastLine.endChar,
                        topYPx = y,
                        heightPx = sliceH,
                    )
                usedH = y + sliceH
                lineIdx = endIdx

                if (lineIdx < lines.size) {
                    flush(PageBreakReason.NEXT_LINE_TOO_TALL)
                } else if (i + 1 < blocks.size) {
                    usedH += block.spacingAfterPx.coerceAtLeast(0f)
                }
            }
            i += 1
        }

        if (curFragments.isNotEmpty()) {
            flush(PageBreakReason.CHAPTER_END)
        }
        return pages
    }

    private fun findNextMinimumFollowHeight(
        blocks: List<MeasuredBlockInput>,
        startIdx: Int,
        gapPx: Float,
    ): Float {
        if (startIdx >= blocks.size) return 0f
        val next = blocks[startIdx]
        if (next.kind == MeasuredBlockKind.HARD_BREAK) return 0f
        val space = gapPx + next.spacingBeforePx.coerceAtLeast(0f)
        val firstLineH =
            when (next.kind) {
                MeasuredBlockKind.FIGURE -> next.totalIndivisibleHeightPx
                else ->
                    next.lines
                        .firstOrNull()
                        ?.let { it.bottomPx - it.topPx }
                        ?.coerceAtLeast(0f) ?: 0f
            }
        return if (firstLineH > 0f) space + firstLineH else 0f
    }
}
