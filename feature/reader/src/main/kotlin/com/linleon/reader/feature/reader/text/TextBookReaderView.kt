package com.linleon.reader.feature.reader.text

import android.graphics.Bitmap
import android.media.MediaPlayer
import android.provider.Settings
import android.widget.VideoView
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.zIndex
import com.composables.icons.lucide.CircleAlert
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Pause
import com.composables.icons.lucide.Play
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.Volume2
import com.composables.icons.lucide.X
import com.linleon.reader.core.ui.components.LocalQuietGlassEnabled
import com.linleon.reader.core.ui.components.LocalQuietGlassLiquid
import com.linleon.reader.core.ui.components.LocalQuietGlassRuntimePolicy
import com.linleon.reader.core.ui.components.QuietGlassLensBackdropState
import com.linleon.reader.core.ui.components.QuietMaterialRole
import com.linleon.reader.core.ui.components.QuietSurface
import com.linleon.reader.core.ui.components.QuietThinSlider
import com.linleon.reader.core.ui.components.captureQuietGlassLensBackdrop
import com.linleon.reader.core.ui.components.quietGlassBackground
import com.linleon.reader.core.ui.components.quietLiquidGlassLensBackdropPanel
import com.linleon.reader.core.ui.components.rememberQuietGlassLensBackdrop
import com.linleon.reader.core.ui.theme.LocalReaderIsDark
import com.linleon.reader.core.ui.theme.QuietChromeTokens
import com.linleon.reader.core.ui.theme.ReaderThemeResolver
import com.linleon.reader.feature.reader.AnnotationKind
import com.linleon.reader.feature.reader.BatteryLevelIcon
import com.linleon.reader.feature.reader.ColdLaunchPerf
import com.linleon.reader.feature.reader.LiveGuideBand
import com.linleon.reader.feature.reader.ReaderLiveGuideGeometry
import com.linleon.reader.feature.reader.TextInlineAnnotation
import com.linleon.reader.feature.reader.computeEdgeDragDelta
import com.linleon.reader.feature.reader.ir.IrFootnotePreview
import com.linleon.reader.feature.reader.ir.clampUtf16Offset
import com.linleon.reader.feature.reader.ir.isAnchorSnippetCompatible
import com.linleon.reader.feature.reader.ir.scoreQuoteContextMatch
import com.linleon.reader.feature.reader.pageturn.LocalOnPageMediaLoaded
import com.linleon.reader.feature.reader.pageturn.PagePaperStyleConfig
import com.linleon.reader.feature.reader.pageturn.PageTurnController
import com.linleon.reader.feature.reader.pageturn.PageTurnDirection
import com.linleon.reader.feature.reader.pageturn.PageTurnStage
import com.linleon.reader.feature.reader.pagination.MeasuredLineBox
import com.linleon.reader.feature.reader.pagination.MeasuredPagePacker
import com.linleon.reader.feature.reader.rememberBatteryPercent
import com.linleon.reader.feature.reader.rememberFormattedClock
import com.linleon.reader.feature.reader.style.PublisherColorMapper
import com.linleon.reader.feature.reader.style.SystemFontCatalog
import com.linleon.reader.feature.reader.style.readerBackgroundTexture
import com.linleon.reader.model.AnalyzedTextBook
import com.linleon.reader.model.BookFormat
import com.linleon.reader.model.ChineseScriptMode
import com.linleon.reader.model.DetectedHeading
import com.linleon.reader.model.EdgeDragAction
import com.linleon.reader.model.GestureResolver
import com.linleon.reader.model.ImageOpenGesture
import com.linleon.reader.model.IrBorderStyleKind
import com.linleon.reader.model.IrCssLength
import com.linleon.reader.model.IrCssLengthUnit
import com.linleon.reader.model.IrFontFamilyKind
import com.linleon.reader.model.IrImageSizeRecord
import com.linleon.reader.model.IrLayoutGroupKind
import com.linleon.reader.model.IrMathFormat
import com.linleon.reader.model.IrTextAlign
import com.linleon.reader.model.IrTextSpan
import com.linleon.reader.model.IrTypographyFlags
import com.linleon.reader.model.IrTypographyRecord
import com.linleon.reader.model.IrWritingDirection
import com.linleon.reader.model.LocatorData
import com.linleon.reader.model.PageTurnStyle
import com.linleon.reader.model.PublisherColorMode
import com.linleon.reader.model.ReaderAction
import com.linleon.reader.model.ReaderGestureConfig
import com.linleon.reader.model.ReaderSettings
import com.linleon.reader.model.ReadingMode
import com.linleon.reader.model.TapGridCell
import com.linleon.reader.model.TextAlignment
import com.linleon.reader.model.TextBlock
import com.linleon.reader.model.TextBlockGroupInfo
import com.linleon.reader.model.TextBookAnalyzer.isSpeechBoundary
import com.linleon.reader.model.TextBookWindow
import com.linleon.reader.model.TextReplacementRule
import com.linleon.reader.model.TextTableCell
import com.linleon.reader.model.TocItem
import com.linleon.reader.model.TtsSentence
import com.linleon.reader.model.textLineForProgression
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/** Controller allowing parent TOC, bookmarks, scrubber, and volume keys to navigate TXT/Markdown books. */
class TextReaderNavigatorController {
    internal var jumpToLine: ((Int, Int, Boolean) -> Unit)? = null
    internal var jumpToProgression: ((Double) -> Unit)? = null
    internal var stepPage: ((Int) -> Unit)? = null
    internal var captureSnapshot: (() -> Unit)? = null
    internal var scrollByPx: ((Float) -> Float)? = null
    internal var canScrollForward: (() -> Boolean)? = null

    fun capturePageSnapshot() {
        captureSnapshot?.invoke()
    }

    fun scrollVerticalByPx(deltaPx: Float): Float = scrollByPx?.invoke(deltaPx) ?: 0f

    fun canScrollVerticalForward(): Boolean = canScrollForward?.invoke() ?: false

    fun goToLine(
        lineIndex: Int,
        onlyIfOffscreen: Boolean = false,
    ) {
        jumpToLine?.invoke(lineIndex, 0, onlyIfOffscreen)
    }

    fun goToAnchor(
        lineIndex: Int,
        charOffsetInLine: Int,
        onlyIfOffscreen: Boolean = false,
    ) {
        jumpToLine?.invoke(lineIndex, charOffsetInLine.coerceAtLeast(0), onlyIfOffscreen)
    }

    fun goToProgression(progression: Double) {
        jumpToProgression?.invoke(progression.coerceIn(0.0, 1.0))
    }

    fun goForward() {
        stepPage?.invoke(1)
    }

    fun goBackward() {
        stepPage?.invoke(-1)
    }
}

internal data class PageMetrics(
    val widthUnitsPerLine: Double,
    val usableHeightPx: Float,
    val lineHeightPx: Float,
    val paragraphGapPx: Float,
    val headingSizeScale: Float,
    val chapterTitleTopMarginLines: Float,
    val chapterTitleBottomMarginLines: Float,
    val baseFontSizeSp: Float = BASE_FONT_SIZE_SP,
    val contentWidthPx: Float = 0f,
    val density: Float = 1f,
    val respectPublisherStyles: Boolean = true,
)

internal fun textPageContentHeightPx(
    contentHeightPx: Float,
    lineHeightPx: Float,
    footerVisible: Boolean,
): Float {
    val lineTolerancePx = if (footerVisible) lineHeightPx.coerceAtLeast(16f) else 0f
    return (contentHeightPx - lineTolerancePx).coerceAtLeast(120f)
}

/**
 * Exact vertical text budget matching the foreground paged sheet (`contentHeightPx - 6.dp`),
 * reconstructed identically in background pagination from [usableHeightPx].
 */
internal fun exactTextPageMaxHeightPx(
    usableHeightPx: Float,
    lineHeightPx: Float,
    density: Float,
    footerVisible: Boolean,
): Float {
    val lineTolerancePx = if (footerVisible) lineHeightPx.coerceAtLeast(16f) else 0f
    val contentHeightPx = usableHeightPx + lineTolerancePx
    return (contentHeightPx - 6f * density).coerceAtLeast(120f)
}

/** Pre-measured Compose layout slice for a single rendered block fragment on a paged sheet. */
internal data class BlockLineSlice(
    val layout: TextLayoutResult,
    val startLine: Int,
    val endLineExclusive: Int,
    val displayText: String,
    val sliceHeightPx: Float,
    val topOffsetPx: Float,
    val tailExtraPx: Float,
    val hasMoreLines: Boolean,
    val sourceStartChar: Int = 0,
    val sourceEndChar: Int = 0,
    val measuredWidthPx: Int = 0,
    val isCodeLayout: Boolean = false,
)

/** Full-block Compose measurement paired with source<->display offset mapping. */
internal data class MeasuredBlockLayout(
    val layout: TextLayoutResult,
    val displayText: String,
    val sourceText: String,
    val sourceToDisplay: IntArray,
    val displayToSource: IntArray,
    val tailExtraPx: Float,
    val measuredWidthPx: Int,
    val verticalPadPx: Float = 0f,
    val isCodeLayout: Boolean = false,
) {
    fun displayToSourceOffset(displayOffset: Int): Int {
        if (displayToSource.isEmpty()) return displayOffset.coerceIn(0, sourceText.length)
        val clamped = displayOffset.coerceIn(0, displayToSource.lastIndex)
        return displayToSource[clamped].coerceIn(0, sourceText.length)
    }

    fun sourceToDisplayOffset(sourceOffset: Int): Int {
        if (sourceToDisplay.isEmpty()) return sourceOffset.coerceIn(0, displayText.length)
        val clamped = sourceOffset.coerceIn(0, sourceToDisplay.lastIndex)
        return sourceToDisplay[clamped].coerceIn(0, displayText.length)
    }
}

/** Offset-tracked display text transformation (text replacement rules + Chinese script conversion). */
internal data class DisplayTextMapping(
    val displayText: String,
    val sourceToDisplay: IntArray,
    val displayToSource: IntArray,
    val remappedSpans: List<IrTextSpan>,
)

internal fun layoutTailExtraPx(layout: TextLayoutResult): Float =
    if (layout.lineCount <= 0) {
        0f
    } else {
        (layout.size.height.toFloat() - layout.getLineBottom(layout.lineCount - 1)).coerceAtLeast(0f)
    }

internal fun computeLineRangeHeightPx(
    layout: TextLayoutResult,
    startLine: Int,
    endLineExclusive: Int,
    tailExtraPx: Float,
): Float {
    if (layout.lineCount <= 0 || endLineExclusive <= startLine) return 0f
    val s = startLine.coerceIn(0, layout.lineCount - 1)
    val e = (endLineExclusive - 1).coerceIn(s, layout.lineCount - 1)
    val top = if (s == 0) 0f else layout.getLineTop(s)
    val bottom = layout.getLineBottom(e)
    return (bottom - top).coerceAtLeast(0f) + tailExtraPx.coerceAtLeast(0f)
}

internal fun fittingLineCountFrom(
    layout: TextLayoutResult,
    startLine: Int,
    availHeightPx: Float,
    tailExtraPx: Float,
): Int {
    if (availHeightPx <= 0f || layout.lineCount <= 0 || startLine >= layout.lineCount) return 0
    val lineBoxes =
        List(layout.lineCount) { idx ->
            MeasuredLineBox(
                startChar = layout.getLineStart(idx),
                endChar = layout.getLineEnd(idx, visibleEnd = false),
                topPx = layout.getLineTop(idx),
                baselinePx = layout.getLineBaseline(idx),
                bottomPx = layout.getLineBottom(idx),
            )
        }
    return MeasuredPagePacker.fittingLineCount(
        lines = lineBoxes,
        startLine = startLine,
        availableHeightPx = availHeightPx,
        tailExtraPx = tailExtraPx,
    )
}

/** Spans assigned to a table cell (`1x1` default when source model omits span metadata). */
internal data class TableCellSpan(
    val colSpan: Int = 1,
    val rowSpan: Int = 1,
)

/** A cell placed into the resolved 2D HTML/CSS table grid. */
internal data class TablePlacedCell(
    val sourceRow: Int,
    val sourceCol: Int,
    val gridRow: Int,
    val gridCol: Int,
    val colSpan: Int,
    val rowSpan: Int,
    val cell: TextTableCell,
    val isHeader: Boolean,
)

/** Resolved 2D table grid supporting `colspan` and `rowspan` placement without overlapping cells. */
internal data class TableGridLayout(
    val rowCount: Int,
    val columnCount: Int,
    val cells: List<TablePlacedCell>,
) {
    val hasSpans: Boolean = cells.any { it.colSpan > 1 || it.rowSpan > 1 }
}

internal fun buildTableGridLayout(
    rows: List<List<TextTableCell>>,
    isHeaderAt: (sourceRow: Int, cell: TextTableCell) -> Boolean,
    spanOf: (sourceRow: Int, sourceCol: Int, cell: TextTableCell) -> TableCellSpan = { _, _, _ -> TableCellSpan() },
): TableGridLayout {
    if (rows.isEmpty()) return TableGridLayout(0, 0, emptyList())
    val occupied = mutableListOf<MutableSet<Int>>()
    val placed = ArrayList<TablePlacedCell>()
    var maxCol = 0
    var maxRow = rows.size

    fun ensureRow(rowIdx: Int): MutableSet<Int> {
        while (occupied.size <= rowIdx) {
            occupied.add(mutableSetOf())
        }
        return occupied[rowIdx]
    }

    for (sourceRow in rows.indices) {
        val row = rows[sourceRow]
        var gridCol = 0
        for (sourceCol in row.indices) {
            val cell = row[sourceCol]
            while (gridCol in ensureRow(sourceRow)) {
                gridCol += 1
            }
            val rawSpan = spanOf(sourceRow, sourceCol, cell)
            val colSpan = rawSpan.colSpan.coerceAtLeast(1)
            val rowSpan = rawSpan.rowSpan.coerceAtLeast(1)
            for (r in sourceRow until sourceRow + rowSpan) {
                val occ = ensureRow(r)
                for (c in gridCol until gridCol + colSpan) {
                    occ += c
                }
            }
            placed +=
                TablePlacedCell(
                    sourceRow = sourceRow,
                    sourceCol = sourceCol,
                    gridRow = sourceRow,
                    gridCol = gridCol,
                    colSpan = colSpan,
                    rowSpan = rowSpan,
                    cell = cell,
                    isHeader = isHeaderAt(sourceRow, cell),
                )
            gridCol += colSpan
            if (gridCol > maxCol) maxCol = gridCol
            if (sourceRow + rowSpan > maxRow) maxRow = sourceRow + rowSpan
        }
    }
    return TableGridLayout(
        rowCount = maxRow,
        columnCount = maxCol,
        cells = placed,
    )
}

/** Distributes natural widths for single-column cells first, then any deficit of `colspan > 1` cells. */
internal fun resolveTableColumnWidthsFromNatural(
    grid: TableGridLayout,
    naturalCellWidthPx: (TablePlacedCell) -> Int,
    density: Float,
    minColDp: Float = 56f,
    maxColDp: Float = 220f,
    cellPadHorizontalDp: Float = 24f,
): List<Float> {
    if (grid.columnCount <= 0) return emptyList()
    val safeDensity = density.coerceAtLeast(1f)
    val widthsDp = FloatArray(grid.columnCount) { minColDp }
    // Pass 1: single-column cells set column widths directly.
    for (placed in grid.cells) {
        if (placed.colSpan != 1) continue
        val naturalDp = (naturalCellWidthPx(placed) / safeDensity + cellPadHorizontalDp).coerceIn(minColDp, maxColDp)
        if (naturalDp > widthsDp[placed.gridCol]) {
            widthsDp[placed.gridCol] = naturalDp
        }
    }
    // Pass 2: multi-column cells distribute any deficit evenly across spanned columns.
    for (placed in grid.cells) {
        if (placed.colSpan <= 1) continue
        val endCol = (placed.gridCol + placed.colSpan).coerceAtMost(grid.columnCount)
        val spanCount = (endCol - placed.gridCol).coerceAtLeast(1)
        val naturalDp = (naturalCellWidthPx(placed) / safeDensity + cellPadHorizontalDp).coerceAtLeast(minColDp)
        var currentSum = 0f
        for (c in placed.gridCol until endCol) {
            currentSum += widthsDp[c]
        }
        val deficit = naturalDp - currentSum
        if (deficit > 0f) {
            val extra = deficit / spanCount
            for (c in placed.gridCol until endCol) {
                widthsDp[c] = (widthsDp[c] + extra).coerceAtMost(maxColDp)
            }
        }
    }
    return widthsDp.toList()
}

/** Extracts leading contiguous header rows suitable for repeating on continuation pages of a split table. */
internal fun extractLeadingHeaderRows(block: TextBlock.Table): List<List<TextTableCell>> {
    if (block.rows.size <= 1) return emptyList()
    val rich =
        if (block.richRows.size == block.rows.size) {
            block.richRows
        } else {
            block.rows.map { row -> row.map { TextTableCell(text = it) } }
        }
    val maxHeaderRows = minOf(3, rich.size - 1)
    var count = 0
    while (count < maxHeaderRows) {
        val row = rich[count]
        if (row.isEmpty()) break
        val allHeader = row.all { isTableCellHeader(block, count, rich.size, it) }
        if (!allHeader) break
        count += 1
    }
    return if (count > 0) {
        rich.subList(0, count).map { row -> row.map { it.copy(isHeader = true) } }
    } else {
        emptyList()
    }
}

private fun applySingleReplacementRuleTracked(
    text: String,
    rule: TextReplacementRule,
): Triple<String, IntArray, IntArray> {
    val srcLen = text.length
    val matches: List<IntRange> =
        if (rule.isRegex) {
            val options = if (rule.ignoreCase) setOf(RegexOption.IGNORE_CASE) else emptySet()
            val regex = runCatching { Regex(rule.pattern, options) }.getOrNull() ?: return Triple(text, IntArray(0), IntArray(0))
            regex.findAll(text).map { it.range }.toList()
        } else {
            val out = ArrayList<IntRange>()
            var from = 0
            while (from <= srcLen - rule.pattern.length) {
                val found = text.indexOf(rule.pattern, startIndex = from, ignoreCase = rule.ignoreCase)
                if (found < 0) break
                val end = found + rule.pattern.length - 1
                out += found..end
                from = found + rule.pattern.length.coerceAtLeast(1)
            }
            out
        }
    if (matches.isEmpty()) return Triple(text, IntArray(0), IntArray(0))
    val sb = StringBuilder(srcLen)
    val srcToDst = IntArray(srcLen + 1)
    val dstToSrcList = ArrayList<Int>(srcLen + 1)
    var cursor = 0
    val compiledRegex =
        if (rule.isRegex) {
            val options = if (rule.ignoreCase) setOf(RegexOption.IGNORE_CASE) else emptySet()
            runCatching { Regex(rule.pattern, options) }.getOrNull()
        } else {
            null
        }
    for (range in matches) {
        val mStart = range.first.coerceIn(cursor, srcLen)
        val mEndExcl = (range.last + 1).coerceIn(mStart, srcLen)
        // Copy unchanged gap.
        for (i in cursor until mStart) {
            srcToDst[i] = sb.length
            dstToSrcList += i
            sb.append(text[i])
        }
        val matched = text.substring(mStart, mEndExcl)
        val replaced =
            if (compiledRegex != null) {
                runCatching { compiledRegex.replace(matched, rule.replacement) }
                    .getOrElse {
                        runCatching {
                            compiledRegex.replace(matched, Regex.escapeReplacement(rule.replacement))
                        }.getOrDefault(matched)
                    }
            } else {
                rule.replacement
            }
        val dstStart = sb.length
        val origSpan = (mEndExcl - mStart).coerceAtLeast(1)
        val repLen = replaced.length
        for (i in mStart until mEndExcl) {
            val rel = i - mStart
            srcToDst[i] = dstStart + ((rel.toLong() * repLen) / origSpan).toInt()
        }
        for (j in 0 until repLen) {
            dstToSrcList += mStart + ((j.toLong() * origSpan) / repLen.coerceAtLeast(1)).toInt()
        }
        sb.append(replaced)
        cursor = mEndExcl
    }
    for (i in cursor until srcLen) {
        srcToDst[i] = sb.length
        dstToSrcList += i
        sb.append(text[i])
    }
    srcToDst[srcLen] = sb.length
    dstToSrcList += srcLen
    return Triple(sb.toString(), srcToDst, dstToSrcList.toIntArray())
}

internal fun buildDisplayTextMapping(
    sourceText: String,
    spans: List<IrTextSpan>,
    textReplacementRules: List<TextReplacementRule>,
    chineseScriptMode: ChineseScriptMode,
): DisplayTextMapping {
    if (sourceText.isEmpty() || (textReplacementRules.isEmpty() && chineseScriptMode == ChineseScriptMode.ORIGINAL)) {
        return DisplayTextMapping(
            displayText = sourceText,
            sourceToDisplay = IntArray(0),
            displayToSource = IntArray(0),
            remappedSpans = spans,
        )
    }
    var current = sourceText
    var s2d = IntArray(0)
    var d2s = IntArray(0)

    fun composeMaps(
        stepS2D: IntArray,
        stepD2S: IntArray,
    ) {
        if (stepS2D.isEmpty() || stepD2S.isEmpty()) return
        if (s2d.isEmpty()) {
            s2d = stepS2D
            d2s = stepD2S
        } else {
            val nextS2D = IntArray(s2d.size) { i -> stepS2D[s2d[i].coerceIn(0, stepS2D.lastIndex)] }
            val nextD2S = IntArray(stepD2S.size) { j -> d2s[stepD2S[j].coerceIn(0, d2s.lastIndex)] }
            s2d = nextS2D
            d2s = nextD2S
        }
    }

    for (rule in textReplacementRules) {
        if (!rule.enabled || rule.pattern.isEmpty() || current.isEmpty()) continue
        val (next, stepS2D, stepD2S) = applySingleReplacementRuleTracked(current, rule)
        if (stepS2D.isNotEmpty()) {
            composeMaps(stepS2D, stepD2S)
        }
        current = next
    }
    if (chineseScriptMode != ChineseScriptMode.ORIGINAL && current.isNotEmpty()) {
        val converted = ChineseScriptConverter.convert(current, chineseScriptMode)
        if (converted.length != current.length) {
            val oldLen = current.length
            val newLen = converted.length
            val stepS2D =
                IntArray(oldLen + 1) { i ->
                    if (i == oldLen) newLen else ((i.toLong() * newLen) / oldLen.coerceAtLeast(1)).toInt()
                }
            val stepD2S =
                IntArray(newLen + 1) { j ->
                    if (j == newLen) oldLen else ((j.toLong() * oldLen) / newLen.coerceAtLeast(1)).toInt()
                }
            composeMaps(stepS2D, stepD2S)
        }
        current = converted
    }
    val remappedSpans =
        if (spans.isEmpty() || s2d.isEmpty()) {
            spans
        } else {
            val maxSrc = s2d.lastIndex
            spans.mapNotNull { span ->
                val ns = s2d[span.start.coerceIn(0, maxSrc)].coerceIn(0, current.length)
                val ne = s2d[span.end.coerceIn(0, maxSrc)].coerceIn(ns, current.length)
                if (ne > ns) span.copy(start = ns, end = ne) else null
            }
        }
    return DisplayTextMapping(
        displayText = current,
        sourceToDisplay = s2d,
        displayToSource = d2s,
        remappedSpans = remappedSpans,
    )
}

/** Inclusive start and exclusive end of the text shown on one paginated page. */
data class TextPageRange(
    val startLine: Int,
    val startOffset: Int,
    val endLine: Int,
    val endOffset: Int,
) {
    fun contains(
        line: Int,
        offset: Int,
    ): Boolean =
        (line > startLine || (line == startLine && offset >= startOffset)) &&
            (line < endLine || (line == endLine && offset < endOffset))
}

internal data class RenderedPage(
    val blocks: List<TextBlock>,
    val firstLineIndex: Int,
    val charOffsetInLine: Int,
    val progression: Double,
    val blockSlices: Map<Int, BlockLineSlice> = emptyMap(),
    val repeatedTableHeaders: Map<Int, List<List<TextTableCell>>> = emptyMap(),
    val firstBlockUtf16Offset: Int = 0,
)

private data class ContinuousListSnapshot(
    val firstVisibleItemIndex: Int,
    val lastVisibleItemIndex: Int,
    val firstVisibleItemScrollOffset: Int,
    val firstVisibleItemSize: Int,
    val canScrollForward: Boolean,
    val canScrollBackward: Boolean,
    val isScrollInProgress: Boolean,
)

internal fun progressionPageIndex(
    progression: Double,
    pageCount: Int,
): Int {
    val lastPage = (pageCount - 1).coerceAtLeast(0)
    return (progression.coerceIn(0.0, 1.0) * lastPage).toInt().coerceIn(0, lastPage)
}

internal fun continuousBlockKey(
    lineIndex: Int,
    characterOffset: Int,
): Long = (lineIndex.toLong() shl 32) or characterOffset.toLong()

internal fun textBlockCharacterOffsets(blocks: List<TextBlock>): IntArray {
    val offsets = IntArray(blocks.size)
    for (index in 1 until blocks.size) {
        if (blocks[index].lineIndex == blocks[index - 1].lineIndex) {
            offsets[index] = offsets[index - 1] + extractExcerptFull(blocks[index - 1]).length.coerceAtLeast(1)
        }
    }
    return offsets
}

/**
 * Decides whether a sliding window should shift forward (`+1`), backward (`-1`), or stay put (`0`).
 * Scales the prefetch margin down on short windows so forward and backward zones never overlap
 * (which previously caused backward page turns on short-chapter windows to shift forward).
 */
internal fun resolveWindowShiftDirection(
    currentIndex: Int,
    itemCount: Int,
    prefetchMargin: Int,
    hasMoreBefore: Boolean,
    hasMoreAfter: Boolean,
): Int {
    if (itemCount <= 0) return 0
    if (itemCount == 1) {
        return when {
            hasMoreAfter -> 1
            hasMoreBefore -> -1
            else -> 0
        }
    }
    val effectiveMargin = minOf(prefetchMargin, ((itemCount - 1) / 3).coerceAtLeast(1))
    val nearEnd = currentIndex >= itemCount - effectiveMargin
    val nearStart = currentIndex < effectiveMargin
    return when {
        nearEnd && !nearStart && hasMoreAfter -> 1
        nearStart && !nearEnd && hasMoreBefore -> -1
        nearEnd && hasMoreAfter -> 1
        nearStart && hasMoreBefore -> -1
        else -> 0
    }
}

internal fun resolveTextBlockIndexForAnchor(
    blocks: List<TextBlock>,
    lineIndex: Int,
    charOffsetInLine: Int,
    characterOffsets: IntArray,
): Int {
    if (blocks.isEmpty()) return 0

    var low = 0
    var high = blocks.size
    while (low < high) {
        val middle = (low + high) ushr 1
        if (blocks[middle].lineIndex < lineIndex) {
            low = middle + 1
        } else {
            high = middle
        }
    }
    if (low == blocks.size || blocks[low].lineIndex != lineIndex) return low.coerceAtMost(blocks.lastIndex)

    val firstForLine = low
    high = blocks.size
    while (low < high) {
        val middle = (low + high) ushr 1
        if (blocks[middle].lineIndex <= lineIndex) {
            low = middle + 1
        } else {
            high = middle
        }
    }
    val endForLine = low
    low = firstForLine
    high = endForLine
    val targetOffset = charOffsetInLine.coerceAtLeast(0)
    while (low < high) {
        val middle = (low + high) ushr 1
        if (characterOffsets[middle] <= targetOffset) {
            low = middle + 1
        } else {
            high = middle
        }
    }
    return (low - 1).coerceAtLeast(firstForLine)
}

internal fun continuousProgressionBlockIndex(
    progression: Double,
    blocks: List<TextBlock>,
    totalLines: Int,
    characterOffsets: IntArray,
): Int {
    if (blocks.isEmpty()) return 0
    if (totalLines <= 1) return progressionPageIndex(progression, blocks.size)

    val targetLine = textLineForProgression(progression, totalLines)
    return resolveTextBlockIndexForAnchor(blocks, targetLine, 0, characterOffsets)
}

internal fun continuousListLocalProgression(
    firstVisibleItemIndex: Int,
    firstVisibleItemScrollOffset: Int,
    firstVisibleItemSize: Int,
    itemCount: Int,
): Double {
    if (itemCount <= 0) return 0.0
    val withinItem =
        if (firstVisibleItemSize > 0) {
            firstVisibleItemScrollOffset.coerceAtLeast(0).toDouble() / firstVisibleItemSize
        } else {
            0.0
        }
    return ((firstVisibleItemIndex.coerceAtLeast(0) + withinItem) / itemCount).coerceIn(0.0, 1.0)
}

internal fun continuousScrollReachedDocumentEnd(
    textWindow: TextBookWindow?,
    canScrollForward: Boolean,
    canScrollBackward: Boolean,
): Boolean {
    if (canScrollForward || textWindow?.hasMoreAfter == true) return false
    return canScrollBackward || textWindow?.hasMoreBefore == true
}

internal fun shouldRestoreContinuousDocumentEnd(
    totalProgression: Double?,
    textWindow: TextBookWindow?,
): Boolean = totalProgression != null && totalProgression >= 1.0 && textWindow?.hasMoreAfter != true

internal fun continuousWindowLocalProgression(
    progression: Double,
    textWindow: TextBookWindow,
): Double? {
    val clamped = progression.coerceIn(0.0, 1.0)
    if (clamped >= 1.0 && !textWindow.hasMoreAfter) return 1.0
    val fileSize = textWindow.fileSizeBytes.coerceAtLeast(1L).toDouble()
    val targetByte = clamped * fileSize
    val startByte = textWindow.startByteOffset.toDouble()
    val endByte = textWindow.endByteOffset.toDouble()
    if (targetByte < startByte || targetByte >= endByte) return null
    return ((targetByte - startByte) / (endByte - startByte).coerceAtLeast(1.0)).coerceIn(0.0, 1.0)
}

internal fun continuousWindowProgression(
    localProgression: Double,
    textWindow: TextBookWindow?,
    reachedDocumentEnd: Boolean,
): Double {
    if (reachedDocumentEnd) return 1.0
    val clampedLocal = localProgression.coerceIn(0.0, 1.0)
    if (textWindow == null || textWindow.totalLines > 1) return clampedLocal
    val fileSize = textWindow.fileSizeBytes.coerceAtLeast(1L).toDouble()
    val startProgression = textWindow.startByteOffset.toDouble() / fileSize
    val windowProgression =
        (textWindow.endByteOffset - textWindow.startByteOffset).coerceAtLeast(0L).toDouble() / fileSize
    return (startProgression + clampedLocal * windowProgression).coerceIn(0.0, 1.0)
}

private suspend fun LazyListState.scrollToDocumentEnd(lastItemIndex: Int) {
    if (lastItemIndex < 0) return
    scrollToItem(lastItemIndex)
    val lastItem = layoutInfo.visibleItemsInfo.firstOrNull { it.index == lastItemIndex } ?: return
    val viewportSize = layoutInfo.viewportEndOffset - layoutInfo.viewportStartOffset
    val bottomScrollOffset = (lastItem.size - viewportSize).coerceAtLeast(0)
    if (bottomScrollOffset > 0) scrollToItem(lastItemIndex, bottomScrollOffset)
}

internal enum class PageIndexIndicator {
    NONE,
    CIRCULAR_PROGRESS,
}

internal data class FooterPageLabelState(
    val label: String,
    val indicator: PageIndexIndicator = PageIndexIndicator.NONE,
    val indexProgress: Float = 0f,
)

/**
 * Resolves the trustworthy footer page label and compact determinate circular progress ring from a
 * [com.linleon.reader.model.BookPageIndexState] without ever extrapolating missing chapter counts.
 */
internal fun resolvePagedFooterPageState(
    pageIndex: Int,
    pageCount: Int,
    textWindow: TextBookWindow?,
    pageIndexState: com.linleon.reader.model.BookPageIndexState?,
    currentChapterIndex: Int,
    chapterLocalPageIndex: Int,
    isIndexingRunning: Boolean = true,
    currentChapterPageCount: Int = 0,
    preferChapterPageNumber: Boolean = false,
): FooterPageLabelState {
    val safeLocal = chapterLocalPageIndex.coerceAtLeast(0)
    if (preferChapterPageNumber) {
        val chapterTotal =
            pageIndexState?.chapterPageCount(currentChapterIndex)
                ?: currentChapterPageCount.takeIf { it > 0 }
                ?: pageCount.coerceAtLeast(1)
        return FooterPageLabelState(
            label = "${(safeLocal + 1).coerceAtMost(chapterTotal)} / $chapterTotal",
            indicator = PageIndexIndicator.NONE,
            indexProgress = 1f,
        )
    }
    if (pageIndexState == null || pageIndexState.totalChapters <= 0) {
        return FooterPageLabelState(
            label = pagedTextPageLabel(pageIndex, pageCount, textWindow),
            indicator = PageIndexIndicator.NONE,
            indexProgress = 1f,
        )
    }
    val showRing = !pageIndexState.isComplete && isIndexingRunning
    val indicator = if (showRing) PageIndexIndicator.CIRCULAR_PROGRESS else PageIndexIndicator.NONE
    if (pageIndexState.isComplete) {
        val global = pageIndexState.globalPageOf(currentChapterIndex, safeLocal)
        val total = pageIndexState.totalPagesIfComplete()
        if (global != null && total != null) {
            return FooterPageLabelState(
                label = "$global / $total",
                indicator = PageIndexIndicator.NONE,
                indexProgress = 1f,
            )
        }
    }
    // Always display `current / total` while whole-book indexing is still running so the footer
    // never drops the denominator to a bare single page number.
    val effectiveChapterTotal =
        pageIndexState.chapterPageCount(currentChapterIndex)
            ?: currentChapterPageCount.takeIf { it > 0 }
    if (effectiveChapterTotal != null) {
        return FooterPageLabelState(
            label = "${(safeLocal + 1).coerceAtMost(effectiveChapterTotal)} / $effectiveChapterTotal",
            indicator = indicator,
            indexProgress = pageIndexState.progressFraction,
        )
    }
    val globalIfPrefixComplete = pageIndexState.globalPageOf(currentChapterIndex, safeLocal)
    return FooterPageLabelState(
        label = "${globalIfPrefixComplete ?: (safeLocal + 1)}",
        indicator = indicator,
        indexProgress = pageIndexState.progressFraction,
    )
}

internal fun pagedTextPageLabel(
    pageIndex: Int,
    pageCount: Int,
    textWindow: TextBookWindow?,
): String {
    val safePageCount = pageCount.coerceAtLeast(1)
    val safePageIndex = pageIndex.coerceIn(0, safePageCount - 1)
    if (textWindow == null ||
        (textWindow.startChunk == 0 && textWindow.endChunkInclusive >= textWindow.totalChunks - 1)
    ) {
        return "${safePageIndex + 1} / $safePageCount"
    }

    val windowBytes = (textWindow.endByteOffset - textWindow.startByteOffset).coerceAtLeast(1L)
    val bytesBeforeWindow = textWindow.startByteOffset.coerceAtLeast(0L)
    val estimatedPagesBeforeWindow = (bytesBeforeWindow.toDouble() / windowBytes * safePageCount).toLong()
    val estimatedTotalPages =
        (textWindow.fileSizeBytes.coerceAtLeast(1L).toDouble() / windowBytes * safePageCount)
            .toLong()
            .coerceAtLeast(1L)
    val pagesBeforeWindow = estimatedPagesBeforeWindow.coerceAtMost(estimatedTotalPages)
    val pageWithinWindow = (safePageIndex + 1L).coerceAtMost(estimatedTotalPages - pagesBeforeWindow)
    val estimatedCurrentPage = (pagesBeforeWindow + pageWithinWindow).coerceAtLeast(1L)
    return "$estimatedCurrentPage / ~$estimatedTotalPages"
}

/** Filters initial and programmatic repagination settlements out of saved reading anchors. */
internal class PageAnchorUpdateGate(
    initialSettledPage: Int,
    private val preserveInitialPage: Boolean,
) {
    private var lastSettledPage = initialSettledPage
    private var initialEmission = true
    private var pendingReflowPage: Int? = null
    private var preserveReflowAnchor = true

    fun expectReflowTarget(
        page: Int,
        preserveAnchor: Boolean,
    ) {
        pendingReflowPage = page
        preserveReflowAnchor = preserveAnchor
    }

    fun clearExpectedReflowTarget() {
        pendingReflowPage = null
    }

    fun shouldUpdateAnchor(settledPage: Int): Boolean {
        if (initialEmission) {
            initialEmission = false
            lastSettledPage = settledPage
            return !preserveInitialPage
        }

        val reflowPage = pendingReflowPage
        if (reflowPage != null) {
            lastSettledPage = settledPage
            if (settledPage == reflowPage) {
                pendingReflowPage = null
                return !preserveReflowAnchor
            }
            return false
        }

        if (settledPage == lastSettledPage) return false
        lastSettledPage = settledPage
        return true
    }
}

internal data class PageTurnLayerTransform(
    val translationXFraction: Float,
    val rotationYDegrees: Float,
    val alpha: Float,
)

internal fun pageTurnLayerTransform(
    pageOffset: Float,
    use3dFlip: Boolean,
): PageTurnLayerTransform {
    if (!use3dFlip) {
        return PageTurnLayerTransform(
            translationXFraction = 0f,
            rotationYDegrees = 0f,
            alpha = 1f,
        )
    }
    if (kotlin.math.abs(pageOffset) >= 1f) {
        return PageTurnLayerTransform(
            translationXFraction = 0f,
            rotationYDegrees = 0f,
            alpha = 0f,
        )
    }
    return PageTurnLayerTransform(
        translationXFraction = pageOffset,
        rotationYDegrees = if (pageOffset > 0f) -180f * pageOffset else 0f,
        alpha = 1f,
    )
}

/** Inputs corresponding to the current pages, including the asynchronous initial pagination. */
private class PaginationInput(
    var blocks: List<TextBlock>,
    var metrics: PageMetrics,
    var paragraphMeasurer: ParagraphTextMeasurer? = null,
    var maxHeightPx: Float = 0f,
)

/**
 * Fast, responsive TXT and Markdown reader:
 * - True viewport-height pagination (measures real glyph widths & line heights).
 * - Supports bounded sliding-window streaming ([textWindow]) for instant opening & page turns on huge TXT files.
 * - Non-blocking Initial-pass tap detection (instant first-tap overlay & edge page turns).
 * - Smooth 120 FPS finger-tracking HorizontalPager without competing scroll/selection subtrees.
 * - Guaranteed high-contrast surface/text palette matching system theme when following system.
 */
internal val LocalCachedIrImageProvider = compositionLocalOf<((String) -> Bitmap?)?> { null }
private val LocalCachedIrSvgProvider = compositionLocalOf<((String, Int, Int) -> Bitmap?)?> { null }
private val LocalCachedIrMathProvider =
    compositionLocalOf<((String, IrMathFormat, Boolean, Float, Int, Int) -> Bitmap?)?> { null }

internal data class ReaderPublisherColorConfig(
    val mode: PublisherColorMode = PublisherColorMode.ADAPT_TO_THEME,
    val backgroundColor: Color = Color.White,
    val defaultTextColor: Color = Color.Black,
    val isDarkTheme: Boolean = false,
)

private val LocalReaderPublisherColorConfig =
    compositionLocalOf { ReaderPublisherColorConfig() }
private val LocalTxtFootnotePeekEnabled = compositionLocalOf { false }
private val LocalIrMediaExtractor = compositionLocalOf<(suspend (String) -> File?)?> { null }
private val LocalReaderToolbarChrome = compositionLocalOf<QuietChromeTokens?> { null }

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TextBookReaderView(
    analyzedBook: AnalyzedTextBook,
    format: BookFormat,
    settings: ReaderSettings,
    initialLocator: LocatorData?,
    controller: TextReaderNavigatorController,
    onLocatorChanged: (LocatorData) -> Unit,
    onToggleOverlay: () -> Unit,
    onBrightnessDelta: (Float) -> Unit,
    onSelectionLookup: (String) -> Unit,
    modifier: Modifier = Modifier,
    textWindow: TextBookWindow? = null,
    onRequestWindowForLine: ((Int) -> Unit)? = null,
    onRequestWindowForProgression: ((Double) -> Unit)? = null,
    onRequestWindowShift: ((direction: Int, anchorLine: Int) -> Unit)? = null,
    focusModeEnabled: Boolean = false,
    onExitFocusMode: () -> Unit = {},
    bookmarkRibbonActive: Boolean = false,
    annotations: List<TextInlineAnnotation> = emptyList(),
    dismissSelection: Boolean = false,
    onVisibleLineRangeChanged: ((Int, Int) -> Unit)? = null,
    onVisibleTextPageRangeChanged: ((TextPageRange?) -> Unit)? = null,
    onForegroundPagesReady: ((Int, Int, List<Pair<Int, Int>>) -> Unit)? = null,
    onAddAnnotation: ((AnnotationKind, Int, String) -> Unit)? = null,
    onOpenNoteForSelection: ((Int, String) -> Unit)? = null,
    onReplacePhraseForSelection: ((String) -> Unit)? = null,
    onMarkAsChapterForSelection: ((Int, String) -> Unit)? = null,
    onReaderAction: ((ReaderAction) -> Unit)? = null,
    onEdgeDragDelta: ((EdgeDragAction, Float) -> Unit)? = null,
    isTtsPlayerActive: Boolean = false,
    activeTtsSentence: TtsSentence? = null,
    activeTtsWordStart: Int? = null,
    activeTtsWordEnd: Int? = null,
    onTtsTapSentence: ((lineIndex: Int, sentenceText: String) -> Unit)? = null,
    ttsDoubleTapToJump: Boolean = true,
    ttsFontScaleMultiplier: Float = 1f,
    onTtsPinchFontScale: ((Float) -> Unit)? = null,
    onUserScrollDuringTts: (() -> Unit)? = null,
    textReplacementRules: List<com.linleon.reader.model.TextReplacementRule> = emptyList(),
    onUserInteraction: (() -> Unit)? = null,
    isStageSettled: Boolean = true,
    isLayoutDragging: Boolean = false,
    isUsingNativeIrEngine: Boolean = false,
    irEmbeddedFonts: Map<String, FontFamily> = emptyMap(),
    irCachedImageProvider: ((String) -> Bitmap?)? = null,
    irCachedSvgProvider: ((String, Int, Int) -> Bitmap?)? = null,
    irCachedMathProvider: ((String, IrMathFormat, Boolean, Float, Int, Int) -> Bitmap?)? = null,
    irImageLoader: (suspend (String) -> Bitmap?)? = null,
    irOriginalImageLoader: (suspend (String) -> Bitmap?)? = null,
    irSvgRenderer: (suspend (String, Int, Int) -> Bitmap?)? = null,
    irMathRenderer: (suspend (String, IrMathFormat, Boolean, Float, Int, Int) -> Bitmap?)? = null,
    irMediaExtractor: (suspend (String) -> File?)? = null,
    onResolveInternalLink: (suspend (Int, String) -> Int?)? = null,
    onResolveFootnotePreview: (suspend (Int, String) -> IrFootnotePreview?)? = null,
    onBeforeInternalJump: (() -> Unit)? = null,
    onLiveGuideGeometryChanged: ((ReaderLiveGuideGeometry) -> Unit)? = null,
    onFirstVisualPaint: (() -> Unit)? = null,
    onPageTurnActiveChanged: ((Boolean) -> Unit)? = null,
    pageIndexState: com.linleon.reader.model.BookPageIndexState? = null,
    isBackgroundPaginationRunning: Boolean = false,
    paginationLiveProgress: com.linleon.reader.model.PaginationLiveProgress =
        com.linleon.reader.model
            .PaginationLiveProgress(),
    currentChapterIndex: Int = 0,
    chapterLocalPageIndex: Int = 0,
    currentChapterStartLine: Int = -1,
    onBackgroundPaginationGeometryChanged: ((com.linleon.reader.feature.reader.pagination.PaginationGeometry) -> Unit)? = null,
) {
    var showPaginationStatusDialog by remember { mutableStateOf(false) }
    val stageHasSettled = remember { booleanArrayOf(isStageSettled) }
    SideEffect {
        if (isStageSettled) stageHasSettled[0] = true
    }
    val adjacentPagesEnabled = isStageSettled || stageHasSettled[0]
    val latestOnFirstVisualPaint by rememberUpdatedState(onFirstVisualPaint)
    var firstVisualPaintNotified by remember(controller) { mutableStateOf(false) }
    val context = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(context, settings.chineseScriptMode) {
        if (settings.chineseScriptMode != com.linleon.reader.model.ChineseScriptMode.ORIGINAL) {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                ChineseScriptConverter.ensureInitialized(context)
            }
        }
    }
    val isSystemDark = com.linleon.reader.core.ui.theme.LocalReaderIsDark.current
    val palette =
        remember(settings, isSystemDark) {
            ReaderThemeResolver.resolve(settings, systemIsDark = isSystemDark)
        }
    val selectedCustomFont = remember(settings) { settings.customFonts.firstOrNull { it.id == settings.customFontId } }
    val fontFamily =
        remember(settings.fontFamily, selectedCustomFont) {
            SystemFontCatalog.resolveComposeFontFamily(settings.fontFamily, selectedCustomFont)
        }
    val baseFontSizeSp = BASE_FONT_SIZE_SP * settings.sanitizedFontSizeScale * ttsFontScaleMultiplier
    val lineHeightSp = baseFontSizeSp * settings.sanitizedLineHeight
    val baseWeight = FontWeight(settings.sanitizedFontWeight.coerceIn(100, 900))
    val bodyStyle =
        remember(
            palette.textColor,
            fontFamily,
            baseFontSizeSp,
            baseWeight,
            lineHeightSp,
            settings.sanitizedLetterSpacingEm,
            settings.textAlignment,
            settings.hyphenation,
        ) {
            TextStyle(
                color = palette.textColor,
                fontFamily = fontFamily,
                fontSize = baseFontSizeSp.sp,
                fontWeight = baseWeight,
                lineHeight = lineHeightSp.sp,
                letterSpacing = settings.sanitizedLetterSpacingEm.em,
                hyphens = if (settings.hyphenation) Hyphens.Auto else Hyphens.None,
                textDirection = TextDirection.Content,
                lineBreak = LineBreak.Paragraph,
                textAlign =
                    when (settings.textAlignment) {
                        TextAlignment.START -> TextAlign.Start
                        TextAlignment.JUSTIFIED -> TextAlign.Justify
                        TextAlignment.CENTER -> TextAlign.Center
                        TextAlignment.END -> TextAlign.End
                    },
            )
        }
    val paragraphGapDp = (settings.sanitizedParagraphSpacingEm * 12f).coerceIn(2f, 24f)
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val viewConfig = LocalViewConfiguration.current
    val uriHandler = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    val latestUriHandler by rememberUpdatedState(uriHandler)
    val latestOnResolveInternalLink by rememberUpdatedState(onResolveInternalLink)
    val latestOnResolveFootnotePreview by rememberUpdatedState(onResolveFootnotePreview)
    val latestOnBeforeInternalJump by rememberUpdatedState(onBeforeInternalJump)
    var activeFootnotePreview by remember { mutableStateOf<ActiveFootnotePreview?>(null) }
    val latestHasActiveFootnotePreview by rememberUpdatedState(activeFootnotePreview != null)
    var activeZoomedImage by remember { mutableStateOf<ActiveZoomedImage?>(null) }
    val latestHasActiveZoomedImage by rememberUpdatedState(activeZoomedImage != null)
    val inlinePinchController = remember { InlineImagePinchController() }
    val latestHasActiveInlinePinch by rememberUpdatedState(inlinePinchController.session != null)
    var readerRootSize by remember { mutableStateOf(IntSize.Zero) }
    val latestAnalyzedBook by rememberUpdatedState(analyzedBook)
    val latestOnToggleOverlay by rememberUpdatedState(onToggleOverlay)
    val latestOnBrightnessDelta by rememberUpdatedState(onBrightnessDelta)
    val latestController by rememberUpdatedState(controller)
    val latestFocusMode by rememberUpdatedState(focusModeEnabled)
    val latestOnExitFocusMode by rememberUpdatedState(onExitFocusMode)
    val latestGestureConfig by rememberUpdatedState(settings.effectiveGestureConfig(settings.readingMode))
    val latestSettings by rememberUpdatedState(settings)
    val latestIsLayoutDragging by rememberUpdatedState(isLayoutDragging)
    val latestDensity by rememberUpdatedState(density)
    val latestRibbonActive by rememberUpdatedState(bookmarkRibbonActive)
    val latestOnReaderAction by rememberUpdatedState(onReaderAction)
    val latestOnVisibleRange by rememberUpdatedState(onVisibleLineRangeChanged)
    val latestOnTextPageRange by rememberUpdatedState(onVisibleTextPageRangeChanged)
    val latestOnForegroundPagesReady by rememberUpdatedState(onForegroundPagesReady)
    LaunchedEffect(settings.readingMode) {
        if (settings.readingMode != ReadingMode.PAGINATED_HORIZONTAL) latestOnTextPageRange?.invoke(null)
    }
    val latestAnnotations by rememberUpdatedState(annotations)
    val latestOnAddAnnotation by rememberUpdatedState(onAddAnnotation)
    val latestOnOpenNote by rememberUpdatedState(onOpenNoteForSelection)
    val latestOnReplacePhrase by rememberUpdatedState(onReplacePhraseForSelection)
    val latestOnMarkAsChapter by rememberUpdatedState(onMarkAsChapterForSelection)
    val latestOnSelectionLookup by rememberUpdatedState(onSelectionLookup)
    val effectiveBlocks =
        remember(
            analyzedBook.blocks,
            format,
            settings.txtAutoReflowHardWraps,
            settings.txtFirstLineIndentCjk,
            settings.txtFullWidthPunctuation,
            settings.txtSmartQuotes,
            settings.txtCjkLatinSpacing,
            settings.txtChapterPageBreak,
        ) {
            if (format != BookFormat.TXT) {
                analyzedBook.blocks
            } else {
                transformTxtBlocks(
                    blocks = analyzedBook.blocks,
                    options =
                        com.linleon.reader.model.TxtTypographyOptions(
                            autoReflowHardWraps = settings.txtAutoReflowHardWraps,
                            firstLineIndentCjk = settings.txtFirstLineIndentCjk,
                            fullWidthPunctuation = settings.txtFullWidthPunctuation,
                            smartQuotes = settings.txtSmartQuotes,
                            cjkLatinSpacing = settings.txtCjkLatinSpacing,
                        ),
                    chapterPageBreak = settings.txtChapterPageBreak,
                )
            }
        }
    val latestEffectiveBlocks by rememberUpdatedState(effectiveBlocks)
    var isSelectionToolbarVisible by remember { mutableStateOf(false) }
    var lastTapOriginNorm by remember { mutableStateOf(Offset(0.78f, 0.52f)) }
    val scrollTextureWithText =
        settings.readingMode == ReadingMode.CONTINUOUS_VERTICAL && settings.scrollBackgroundTextureWithText
    val latestScrollTextureWithText by rememberUpdatedState(scrollTextureWithText)
    val verticalTextureScrollPx = remember { mutableFloatStateOf(0f) }
    val latestIsTtsPlayerActive by rememberUpdatedState(isTtsPlayerActive)
    val latestOnTtsTapSentence by rememberUpdatedState(onTtsTapSentence)
    val latestTtsDoubleTapToJump by rememberUpdatedState(ttsDoubleTapToJump)
    val latestOnTtsPinchFontScale by rememberUpdatedState(onTtsPinchFontScale)
    val latestOnUserScrollDuringTts by rememberUpdatedState(onUserScrollDuringTts)
    val latestOnUserInteraction by rememberUpdatedState(onUserInteraction)
    val textureScrollConnection =
        remember {
            object : NestedScrollConnection {
                override fun onPostScroll(
                    consumed: Offset,
                    available: Offset,
                    source: NestedScrollSource,
                ): Offset {
                    if (latestScrollTextureWithText && consumed.y != 0f) {
                        verticalTextureScrollPx.floatValue -= consumed.y
                    }
                    if (
                        source == NestedScrollSource.UserInput &&
                        (kotlin.math.abs(consumed.y) > 2f || kotlin.math.abs(consumed.x) > 2f)
                    ) {
                        latestOnUserInteraction?.invoke()
                        if (latestIsTtsPlayerActive) {
                            latestOnUserScrollDuringTts?.invoke()
                        }
                    }
                    return Offset.Zero
                }
            }
        }
    val annotationsByLine = remember(annotations) { annotations.groupBy { it.lineIndex } }
    val highlightBgColor =
        remember(palette.isDark) {
            if (palette.isDark) Color(0x4AD6A84A) else Color(0x55F2C94C)
        }
    val toolbarChrome =
        remember(palette, settings.accentColorHex) {
            com.linleon.reader.core.ui.theme.QuietReaderPalettes.deriveChrome(
                bgHex = palette.backgroundHex,
                inkHex = palette.textHex,
                accentHex = settings.accentColorHex,
            )
        }
    val latestOnEdgeDragDelta by rememberUpdatedState(onEdgeDragDelta)
    val ttsHighlightBgColor =
        remember(toolbarChrome.accent, palette.isDark) {
            toolbarChrome.accent.copy(alpha = if (palette.isDark) 0.34f else 0.24f)
        }
    var readerRootOrigin by remember { mutableStateOf(Offset.Zero) }
    var readerWindowOrigin by remember { mutableStateOf(Offset.Zero) }
    val blockHitTargets = remember { mutableMapOf<String, BlockTextHitTarget>() }
    val linkHitTargets = remember { mutableMapOf<String, BlockTextHitTarget>() }
    val imageHitTargets = remember { mutableMapOf<String, ImageBlockHitTarget>() }
    val latestOnLiveGuideGeometryChanged by rememberUpdatedState(onLiveGuideGeometryChanged)
    val trackBlockTargets = isTtsPlayerActive || isLayoutDragging
    var layoutGeometryVersion by remember { mutableIntStateOf(0) }
    LaunchedEffect(trackBlockTargets) {
        if (!trackBlockTargets) {
            blockHitTargets.clear()
        }
    }
    LaunchedEffect(
        isLayoutDragging,
        layoutGeometryVersion,
        readerRootOrigin,
        baseFontSizeSp,
        settings.sanitizedLineHeight,
        settings.sanitizedParagraphSpacingEm,
    ) {
        if (!isLayoutDragging) {
            latestOnLiveGuideGeometryChanged?.invoke(ReaderLiveGuideGeometry())
            return@LaunchedEffect
        }
        val sortedTargets = blockHitTargets.values.sortedBy { it.originInRoot.y }
        val fallbackFontSizePx = with(density) { baseFontSizeSp.sp.toPx() }
        val lineGaps = mutableListOf<LiveGuideBand>()
        for (target in sortedTargets) {
            val layout = target.layoutResult
            if (layout.lineCount < 2) continue
            val relX = target.originInRoot.x - readerRootOrigin.x
            val relY = target.originInRoot.y - readerRootOrigin.y
            val rightX = relX + layout.size.width
            if (rightX <= relX) continue
            val blockFontSizeUnit = layout.layoutInput.style.fontSize
            val fontSizePx =
                if (blockFontSizeUnit.isSp) {
                    with(density) { blockFontSizeUnit.toPx() }
                } else {
                    fallbackFontSizePx
                }
            for (i in 0 until layout.lineCount - 1) {
                val glyphBottom =
                    (layout.getLineBaseline(i) + fontSizePx * 0.18f).coerceAtMost(layout.getLineBottom(i))
                val glyphTopNext =
                    (layout.getLineBaseline(i + 1) - fontSizePx * 0.85f).coerceAtLeast(layout.getLineTop(i + 1))
                val topY = relY + minOf(glyphBottom, glyphTopNext)
                val bottomY = relY + maxOf(glyphBottom, glyphTopNext)
                lineGaps += LiveGuideBand(topY = topY, bottomY = bottomY, leftX = relX, rightX = rightX)
            }
        }
        val paragraphGaps = mutableListOf<LiveGuideBand>()
        for (i in 0 until sortedTargets.size - 1) {
            val a = sortedTargets[i]
            val b = sortedTargets[i + 1]
            val aRelX = a.originInRoot.x - readerRootOrigin.x
            val aRelY = a.originInRoot.y - readerRootOrigin.y
            val bRelX = b.originInRoot.x - readerRootOrigin.x
            val bRelY = b.originInRoot.y - readerRootOrigin.y
            val aBottom = aRelY + a.layoutResult.size.height
            val bTop = bRelY
            if (bTop - aBottom >= 1f) {
                val leftX = minOf(aRelX, bRelX)
                val rightX = maxOf(aRelX + a.layoutResult.size.width, bRelX + b.layoutResult.size.width)
                if (rightX > leftX) {
                    paragraphGaps += LiveGuideBand(topY = aBottom, bottomY = bTop, leftX = leftX, rightX = rightX)
                }
            }
        }
        latestOnLiveGuideGeometryChanged?.invoke(
            ReaderLiveGuideGeometry(
                lineGaps = lineGaps,
                paragraphGaps = paragraphGaps,
            ),
        )
    }

    val hideStatusBar = settings.hideReaderStatusBar || focusModeEnabled
    val hideNavBar = settings.hideReaderNavigationBar || focusModeEnabled
    val topInsets =
        if (hideStatusBar) {
            // Keep the paper full-bleed, but keep text outside physical cutouts.
            WindowInsets.displayCutout
        } else {
            WindowInsets.statusBarsIgnoringVisibility.union(WindowInsets.displayCutout)
        }
    val readerInsets =
        if (hideNavBar) {
            topInsets
        } else {
            topInsets.union(WindowInsets.navigationBarsIgnoringVisibility)
        }

    val publisherColorConfig =
        remember(settings.publisherColorMode, palette.backgroundColor, palette.textColor, palette.isDark) {
            ReaderPublisherColorConfig(
                mode = settings.publisherColorMode,
                backgroundColor = palette.backgroundColor,
                defaultTextColor = palette.textColor,
                isDarkTheme = palette.isDark,
            )
        }

    CompositionLocalProvider(
        LocalContentColor provides palette.textColor,
        LocalCachedIrImageProvider provides irCachedImageProvider,
        LocalCachedIrSvgProvider provides irCachedSvgProvider,
        LocalCachedIrMathProvider provides irCachedMathProvider,
        LocalReaderPublisherColorConfig provides publisherColorConfig,
        LocalTxtFootnotePeekEnabled provides (format == BookFormat.TXT && settings.txtFootnotePeekEnabled),
        LocalIrMediaExtractor provides irMediaExtractor,
        LocalReaderToolbarChrome provides toolbarChrome,
    ) {
        Box(
            modifier =
                modifier
                    .fillMaxSize()
                    .onGloballyPositioned { coords ->
                        readerRootOrigin = coords.positionInRoot()
                        readerWindowOrigin = coords.localToWindow(Offset.Zero)
                        readerRootSize = coords.size
                    }.readerBackgroundTexture(
                        baseColor = palette.backgroundColor,
                        texture = settings.backgroundTexture,
                        intensity = settings.sanitizedTextureIntensity,
                        isDark = palette.isDark,
                        customTexture = settings.activeCustomTexture,
                        scrollOffsetProvider =
                            if (scrollTextureWithText) {
                                { verticalTextureScrollPx.floatValue }
                            } else {
                                null
                            },
                        textureScale = settings.sanitizedTextureScale,
                    )
                    // Non-blocking Initial-pass tap detector:
                    // - Normal mode: single tap fires immediately (no competing drag consumption).
                    // - Focus mode: single center tap is ignored; two-finger double-tap exits Focus mode.
                    .pointerInput(viewConfig.touchSlop) {
                        var lastTwoFingerTapMs = 0L
                        var lastCenterTapMs = 0L
                        var pendingCenterJob: Job? = null
                        var lastSentenceTapMs = 0L
                        var lastSentenceTapLine = -1
                        var pendingSentenceTapJob: Job? = null
                        var lastImageTapMs = 0L
                        var lastImageTapPath = ""
                        var pendingImageTapJob: Job? = null
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                            if (
                                isSelectionToolbarVisible ||
                                latestHasActiveFootnotePreview ||
                                latestHasActiveZoomedImage ||
                                latestHasActiveInlinePinch
                            ) {
                                return@awaitEachGesture
                            }
                            val topGuardPx = with(latestDensity) { latestGestureConfig.topEdgeGuardDp.dp.toPx() }
                            if (topGuardPx > 0f && down.position.y < topGuardPx) {
                                return@awaitEachGesture
                            }
                            if (latestRibbonActive) {
                                val ribbonHitStart = size.width - with(latestDensity) { BOOKMARK_RIBBON_HIT_START_FROM_END_DP.dp.toPx() }
                                val ribbonHitEnd = size.width - with(latestDensity) { BOOKMARK_RIBBON_HIT_END_FROM_END_DP.dp.toPx() }
                                val ribbonHitH = with(latestDensity) { BOOKMARK_RIBBON_HIT_H_DP.dp.toPx() }
                                if (down.position.x in ribbonHitStart..ribbonHitEnd && down.position.y <= topGuardPx + ribbonHitH) {
                                    return@awaitEachGesture
                                }
                            }
                            val downTime = System.currentTimeMillis()
                            val maxTapSlop = viewConfig.touchSlop * 2f
                            var maxDrag = 0f
                            var maxPointers = 1
                            var releasedAtX = down.position.x
                            var releasedAtY = down.position.y
                            var prevPinchDist = -1f
                            var didPinch = false
                            while (true) {
                                val event = awaitPointerEvent(pass = PointerEventPass.Initial)
                                val changes = event.changes
                                var pressedCount = 0
                                var p0 = Offset.Zero
                                var p1 = Offset.Zero
                                var downChangePos: Offset? = null
                                for (i in changes.indices) {
                                    val c = changes[i]
                                    if (c.pressed) {
                                        if (pressedCount == 0) {
                                            p0 = c.position
                                        } else if (pressedCount == 1) {
                                            p1 = c.position
                                        }
                                        pressedCount++
                                    }
                                    if (c.id == down.id) {
                                        downChangePos = c.position
                                    }
                                }
                                if (pressedCount > maxPointers) maxPointers = pressedCount
                                if (latestIsTtsPlayerActive && pressedCount == 2 && !latestHasActiveInlinePinch) {
                                    val curDist = kotlin.math.hypot(p1.x - p0.x, p1.y - p0.y)
                                    if (prevPinchDist > 0f && curDist > 0f) {
                                        val factor = curDist / prevPinchDist
                                        if (kotlin.math.abs(factor - 1f) > 0.008f) {
                                            didPinch = true
                                            latestOnTtsPinchFontScale?.invoke(factor)
                                            prevPinchDist = curDist
                                        }
                                    } else if (curDist > 0f) {
                                        prevPinchDist = curDist
                                    }
                                } else if (pressedCount < 2) {
                                    prevPinchDist = -1f
                                }
                                if (downChangePos != null && maxDrag < maxTapSlop) {
                                    val dx = downChangePos.x - down.position.x
                                    val dy = downChangePos.y - down.position.y
                                    val dist = kotlin.math.hypot(dx, dy)
                                    if (dist > maxDrag) maxDrag = dist
                                    releasedAtX = downChangePos.x
                                    releasedAtY = downChangePos.y
                                }
                                if (pressedCount == 0) {
                                    if (didPinch || latestHasActiveInlinePinch) break
                                    val now = System.currentTimeMillis()
                                    val elapsed = now - downTime
                                    val cfg = latestGestureConfig
                                    val dispatch: (ReaderAction) -> Unit = { resolved ->
                                        val handler = latestOnReaderAction
                                        if (handler != null) {
                                            handler(resolved)
                                        } else {
                                            when (resolved) {
                                                ReaderAction.PREVIOUS_PAGE -> latestController.goBackward()
                                                ReaderAction.NEXT_PAGE -> latestController.goForward()
                                                ReaderAction.TOGGLE_MENU -> latestOnToggleOverlay()
                                                ReaderAction.TOGGLE_FOCUS_MODE -> latestOnExitFocusMode()
                                                else -> Unit
                                            }
                                        }
                                    }
                                    if (
                                        maxPointers >= 2 &&
                                        maxDrag < viewConfig.touchSlop * 2f &&
                                        elapsed < MAX_TAP_DURATION_MS
                                    ) {
                                        if (now - lastTwoFingerTapMs < TWO_FINGER_DOUBLE_TAP_MS) {
                                            lastTwoFingerTapMs = 0L
                                            if (latestFocusMode) {
                                                latestOnExitFocusMode()
                                            } else {
                                                dispatch(cfg.twoFingerDoubleTap)
                                            }
                                        } else {
                                            lastTwoFingerTapMs = now
                                            if (!latestFocusMode && cfg.twoFingerTap != ReaderAction.NONE) {
                                                dispatch(cfg.twoFingerTap)
                                            }
                                        }
                                    } else if (
                                        !latestFocusMode &&
                                        maxPointers == 1 &&
                                        maxDrag < viewConfig.touchSlop &&
                                        elapsed < MAX_TAP_DURATION_MS
                                    ) {
                                        val runNormalTap: () -> Unit = {
                                            val normalizedX = (releasedAtX / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                                            val normalizedY = (releasedAtY / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                                            lastTapOriginNorm = Offset(normalizedX, normalizedY)
                                            val cell = GestureResolver.resolveCell(normalizedX, normalizedY, cfg)
                                            val action = cfg.tapGrid[cell] ?: ReaderAction.NONE
                                            if (
                                                cell == TapGridCell.MIDDLE_CENTER &&
                                                cfg.doubleTapCenter != ReaderAction.NONE
                                            ) {
                                                if (now - lastCenterTapMs < TWO_FINGER_DOUBLE_TAP_MS) {
                                                    pendingCenterJob?.cancel()
                                                    pendingCenterJob = null
                                                    lastCenterTapMs = 0L
                                                    dispatch(cfg.doubleTapCenter)
                                                } else {
                                                    lastCenterTapMs = now
                                                    pendingCenterJob?.cancel()
                                                    pendingCenterJob =
                                                        scope.launch {
                                                            delay(TWO_FINGER_DOUBLE_TAP_MS)
                                                            lastCenterTapMs = 0L
                                                            dispatch(action)
                                                        }
                                                }
                                            } else {
                                                dispatch(action)
                                            }
                                        }
                                        val tappedLinkHit =
                                            hitTestLinkAtRootPoint(
                                                rootPoint = readerRootOrigin + Offset(releasedAtX, releasedAtY),
                                                targets = linkHitTargets.values,
                                            )
                                        if (tappedLinkHit != null) {
                                            val tappedLink = tappedLinkHit.annotation
                                            if (tappedLink.startsWith(TXT_INLINE_FOOTNOTE_PREFIX)) {
                                                val preview =
                                                    resolveTxtFootnotePreview(
                                                        annotation = tappedLink,
                                                        blocks = latestEffectiveBlocks,
                                                    )
                                                if (preview != null) {
                                                    activeFootnotePreview =
                                                        ActiveFootnotePreview(
                                                            preview = preview,
                                                            anchorRectInRoot = tappedLinkHit.anchorRectInRoot,
                                                        )
                                                }
                                            } else if (tappedLink.startsWith(FOOTNOTE_LINK_PREFIX)) {
                                                val payload = tappedLink.removePrefix(FOOTNOTE_LINK_PREFIX)
                                                val colonIdx = payload.indexOf(':')
                                                val chIdx =
                                                    if (colonIdx >= 0) payload.substring(0, colonIdx).toIntOrNull() ?: 0 else 0
                                                val anchorId =
                                                    if (colonIdx >= 0) payload.substring(colonIdx + 1) else payload
                                                scope.launch {
                                                    val preview = latestOnResolveFootnotePreview?.invoke(chIdx, anchorId)
                                                    if (preview != null) {
                                                        activeFootnotePreview =
                                                            ActiveFootnotePreview(
                                                                preview = preview,
                                                                anchorRectInRoot = tappedLinkHit.anchorRectInRoot,
                                                            )
                                                    } else {
                                                        val resolvedLine = latestOnResolveInternalLink?.invoke(chIdx, anchorId)
                                                        if (resolvedLine != null) {
                                                            latestOnBeforeInternalJump?.invoke()
                                                            latestController.goToLine(resolvedLine)
                                                        }
                                                    }
                                                }
                                            } else if (tappedLink.startsWith(INTERNAL_LINK_PREFIX)) {
                                                val payload = tappedLink.removePrefix(INTERNAL_LINK_PREFIX)
                                                val colonIdx = payload.indexOf(':')
                                                val chIdx =
                                                    if (colonIdx >= 0) payload.substring(0, colonIdx).toIntOrNull() ?: 0 else 0
                                                val anchorId =
                                                    if (colonIdx >= 0) payload.substring(colonIdx + 1) else payload
                                                scope.launch {
                                                    val resolvedLine =
                                                        latestOnResolveInternalLink?.invoke(chIdx, anchorId)
                                                            ?: anchorId.takeIf { it.isNotBlank() }?.let { anchor ->
                                                                val slug = slugifyAnchor(anchor)
                                                                latestAnalyzedBook.headings
                                                                    .firstOrNull { slugifyAnchor(it.text) == slug }
                                                                    ?.lineIndex
                                                            }
                                                    if (resolvedLine != null) {
                                                        latestOnBeforeInternalJump?.invoke()
                                                        latestController.goToLine(resolvedLine)
                                                    }
                                                }
                                            } else if (tappedLink.startsWith(EXTERNAL_LINK_PREFIX)) {
                                                val href = tappedLink.removePrefix(EXTERNAL_LINK_PREFIX)
                                                if (isEmbeddedMediaHref(href)) {
                                                    // Handled inline by EmbeddedMediaCard; ignore synthetic media: URIs.
                                                } else if (href.isNotBlank()) {
                                                    runCatching { latestUriHandler.openUri(href) }
                                                }
                                            }
                                            break
                                        }
                                        val tappedImageHit =
                                            hitTestImageAtRootPoint(
                                                rootPoint = readerRootOrigin + Offset(releasedAtX, releasedAtY),
                                                targets = imageHitTargets.values,
                                            )
                                        if (tappedImageHit != null) {
                                            val openMethods = cfg.imageOpenGestures
                                            if (ImageOpenGesture.SINGLE_TAP in openMethods) {
                                                pendingImageTapJob?.cancel()
                                                pendingImageTapJob = null
                                                pendingCenterJob?.cancel()
                                                pendingCenterJob = null
                                                lastImageTapMs = 0L
                                                lastImageTapPath = ""
                                                activeZoomedImage = tappedImageHit.toActiveZoomedImage()
                                                break
                                            }
                                            if (ImageOpenGesture.DOUBLE_TAP in openMethods) {
                                                if (now - lastImageTapMs < SENTENCE_DOUBLE_TAP_MS &&
                                                    lastImageTapPath == tappedImageHit.resourcePath
                                                ) {
                                                    pendingImageTapJob?.cancel()
                                                    pendingImageTapJob = null
                                                    pendingCenterJob?.cancel()
                                                    pendingCenterJob = null
                                                    lastImageTapMs = 0L
                                                    lastImageTapPath = ""
                                                    activeZoomedImage = tappedImageHit.toActiveZoomedImage()
                                                } else {
                                                    lastImageTapMs = now
                                                    lastImageTapPath = tappedImageHit.resourcePath
                                                    pendingImageTapJob?.cancel()
                                                    pendingImageTapJob =
                                                        scope.launch {
                                                            delay(SENTENCE_DOUBLE_TAP_MS)
                                                            lastImageTapMs = 0L
                                                            lastImageTapPath = ""
                                                            runNormalTap()
                                                        }
                                                }
                                                break
                                            }
                                        } else if (pendingImageTapJob != null) {
                                            pendingImageTapJob?.cancel()
                                            pendingImageTapJob = null
                                            lastImageTapMs = 0L
                                            lastImageTapPath = ""
                                        }
                                        if (latestIsTtsPlayerActive) {
                                            val hit =
                                                hitTestSentenceAtRootPoint(
                                                    rootPoint = readerRootOrigin + Offset(releasedAtX, releasedAtY),
                                                    targets = blockHitTargets.values,
                                                )
                                            if (hit != null) {
                                                if (latestTtsDoubleTapToJump) {
                                                    if (now - lastSentenceTapMs < SENTENCE_DOUBLE_TAP_MS &&
                                                        lastSentenceTapLine == hit.first
                                                    ) {
                                                        pendingSentenceTapJob?.cancel()
                                                        pendingSentenceTapJob = null
                                                        pendingCenterJob?.cancel()
                                                        pendingCenterJob = null
                                                        lastSentenceTapMs = 0L
                                                        lastSentenceTapLine = -1
                                                        latestOnTtsTapSentence?.invoke(hit.first, hit.second)
                                                    } else {
                                                        lastSentenceTapMs = now
                                                        lastSentenceTapLine = hit.first
                                                        pendingSentenceTapJob?.cancel()
                                                        pendingSentenceTapJob =
                                                            scope.launch {
                                                                delay(SENTENCE_DOUBLE_TAP_MS)
                                                                lastSentenceTapMs = 0L
                                                                lastSentenceTapLine = -1
                                                                runNormalTap()
                                                            }
                                                    }
                                                } else {
                                                    latestOnTtsTapSentence?.invoke(hit.first, hit.second)
                                                }
                                                break
                                            } else {
                                                pendingSentenceTapJob?.cancel()
                                                pendingSentenceTapJob = null
                                                lastSentenceTapMs = 0L
                                                lastSentenceTapLine = -1
                                            }
                                        }
                                        runNormalTap()
                                    }
                                    break
                                }
                            }
                        }
                    },
        ) {
            if (settings.readingMode == ReadingMode.PAGINATED_HORIZONTAL) {
                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val horizontalPadPx = with(density) { settings.sanitizedHorizontalMarginDp.dp.toPx() }
                    val verticalPadPx = with(density) { settings.sanitizedVerticalMarginDp.dp.toPx() }
                    val footerReserveDp =
                        when {
                            isTtsPlayerActive -> MINI_PLAYER_RESERVE_HEIGHT_DP
                            settings.showFooterProgressBar || settings.showFooterChapterProgressBar ->
                                FOOTER_WITH_BAR_HEIGHT_DP
                            else -> FOOTER_HEIGHT_DP
                        }
                    val footerReservePx =
                        if ((settings.showFooterBar || isTtsPlayerActive) && !focusModeEnabled) {
                            with(density) { footerReserveDp.dp.toPx() }
                        } else {
                            0f
                        }
                    val gapPx = with(density) { paragraphGapDp.dp.toPx() }
                    val safeWidthPx =
                        readerInsets.getLeft(density, LayoutDirection.Ltr) + readerInsets.getRight(density, LayoutDirection.Ltr)
                    val safeHeightPx = readerInsets.getTop(density) + readerInsets.getBottom(density)
                    val contentWidthPx = (constraints.maxWidth - safeWidthPx - horizontalPadPx * 2f).coerceAtLeast(120f)
                    val contentHeightPx = (constraints.maxHeight - safeHeightPx - verticalPadPx * 2f - footerReservePx).coerceAtLeast(120f)
                    val measuredLineHeightPx = with(density) { lineHeightSp.sp.toPx() }.coerceAtLeast(16f)
                    val pageContentHeightPx =
                        textPageContentHeightPx(
                            contentHeightPx = contentHeightPx,
                            lineHeightPx = measuredLineHeightPx,
                            footerVisible = settings.showFooterBar && !focusModeEnabled && !isTtsPlayerActive,
                        )

                    val metrics =
                        remember(
                            contentWidthPx,
                            pageContentHeightPx,
                            measuredLineHeightPx,
                            baseFontSizeSp,
                            lineHeightSp,
                            gapPx,
                            fontFamily,
                            density.density,
                            settings.sanitizedLetterSpacingEm,
                            settings.sanitizedHeadingSizeScale,
                            settings.sanitizedChapterTitleTopMarginLines,
                            settings.sanitizedChapterTitleBottomMarginLines,
                            settings.publisherStyles,
                            irEmbeddedFonts,
                        ) {
                            val cjkWidth =
                                textMeasurer
                                    .measure(
                                        text = "国",
                                        style = bodyStyle,
                                    ).size.width
                                    .toFloat()
                                    .coerceAtLeast(baseFontSizeSp)
                            val cjkCharsPerLine = (contentWidthPx / cjkWidth).toDouble().coerceAtLeast(8.0)
                            PageMetrics(
                                widthUnitsPerLine = cjkCharsPerLine,
                                usableHeightPx = pageContentHeightPx,
                                lineHeightPx = measuredLineHeightPx,
                                paragraphGapPx = gapPx,
                                headingSizeScale = settings.sanitizedHeadingSizeScale,
                                chapterTitleTopMarginLines = settings.sanitizedChapterTitleTopMarginLines,
                                chapterTitleBottomMarginLines = settings.sanitizedChapterTitleBottomMarginLines,
                                baseFontSizeSp = baseFontSizeSp,
                                contentWidthPx = contentWidthPx,
                                density = density.density,
                                respectPublisherStyles = settings.publisherStyles,
                            )
                        }

                    val latestOnBgPaginationGeometry by rememberUpdatedState(onBackgroundPaginationGeometryChanged)
                    val activeLocaleTag =
                        androidx.compose.ui.platform.LocalConfiguration.current.locales
                            .let { locales -> if (locales.isEmpty) "" else locales[0].toLanguageTag() }
                    LaunchedEffect(
                        metrics,
                        contentWidthPx,
                        pageContentHeightPx,
                        density.fontScale,
                        activeLocaleTag,
                    ) {
                        val cb = latestOnBgPaginationGeometry ?: return@LaunchedEffect
                        if (contentWidthPx >= 120f && pageContentHeightPx >= 120f) {
                            cb(
                                com.linleon.reader.feature.reader.pagination.PaginationGeometry(
                                    widthPx = contentWidthPx.toInt(),
                                    heightPx = pageContentHeightPx.toInt(),
                                    widthUnitsPerLine = metrics.widthUnitsPerLine,
                                    usableHeightPx = metrics.usableHeightPx,
                                    lineHeightPx = metrics.lineHeightPx,
                                    paragraphGapPx = metrics.paragraphGapPx,
                                    headingSizeScale = metrics.headingSizeScale,
                                    chapterTitleTopMarginLines = metrics.chapterTitleTopMarginLines,
                                    chapterTitleBottomMarginLines = metrics.chapterTitleBottomMarginLines,
                                    baseFontSizeSp = metrics.baseFontSizeSp,
                                    density = metrics.density,
                                    fontScale = density.fontScale,
                                    respectPublisherStyles = metrics.respectPublisherStyles,
                                    localeTag = activeLocaleTag,
                                ),
                            )
                        }
                    }

                    var anchorLine by rememberSaveable(initialLocator?.href) {
                        mutableIntStateOf(
                            initialLocator
                                ?.href
                                ?.takeIf { it.startsWith("line:") }
                                ?.removePrefix("line:")
                                ?.toIntOrNull()
                                ?: textWindow?.startLineIndex
                                ?: 0,
                        )
                    }
                    var anchorCharOffset by rememberSaveable(initialLocator?.href, initialLocator?.position) {
                        mutableIntStateOf(initialLocator?.position ?: 0)
                    }
                    var pendingJumpLine by remember { mutableStateOf<Int?>(null) }
                    var pendingJumpCharOffset by remember { mutableIntStateOf(0) }
                    var pendingJumpProgression by remember { mutableStateOf<Double?>(null) }

                    var pages by remember { mutableStateOf(emptyList<RenderedPage>()) }
                    var pageLayoutReady by remember { mutableStateOf(false) }
                    var explicitInitialJump by remember { mutableStateOf(false) }
                    val paginationInput = remember { PaginationInput(effectiveBlocks, metrics) }
                    val pagerState =
                        rememberPagerState(
                            initialPage = 0,
                            pageCount = { pages.size.coerceAtLeast(1) },
                        )
                    val anchorUpdateGate =
                        remember(pagerState, pageLayoutReady, explicitInitialJump) {
                            PageAnchorUpdateGate(
                                initialSettledPage = pagerState.settledPage,
                                preserveInitialPage = initialLocator != null && !explicitInitialJump,
                            )
                        }

                    var proceduralController by remember { mutableStateOf<PageTurnController?>(null) }

                    val bgFontFamilyResolver = LocalFontFamilyResolver.current
                    val bgLayoutDirection = LocalLayoutDirection.current
                    val fgAccentColor = remember(palette.textColor) { palette.textColor.copy(alpha = 0.72f) }
                    val fgCodeBg = remember(palette.textColor) { palette.textColor.copy(alpha = 0.08f) }
                    val paragraphMeasurer =
                        remember(
                            bgFontFamilyResolver,
                            density,
                            bgLayoutDirection,
                            bodyStyle,
                            baseFontSizeSp,
                            contentWidthPx.toInt(),
                            settings.publisherStyles,
                            settings.headingBold,
                            settings.sanitizedHeadingSizeScale,
                            settings.sanitizedChapterTitleTopMarginLines,
                            settings.sanitizedChapterTitleBottomMarginLines,
                            irEmbeddedFonts,
                            settings.chineseScriptMode,
                            textReplacementRules,
                            palette.textColor,
                            fgAccentColor,
                            fgCodeBg,
                            publisherColorConfig,
                            settings.wrapCodeBlocks,
                        ) {
                            ParagraphTextMeasurer(
                                textMeasurer =
                                    TextMeasurer(
                                        defaultFontFamilyResolver = bgFontFamilyResolver,
                                        defaultDensity = density,
                                        defaultLayoutDirection = bgLayoutDirection,
                                        cacheSize = 32,
                                    ),
                                bodyStyle = bodyStyle,
                                baseFontSizeSp = baseFontSizeSp,
                                contentWidthPx = contentWidthPx.toInt().coerceAtLeast(1),
                                respectPublisherStyles = settings.publisherStyles,
                                headingBold = settings.headingBold,
                                headingSizeScale = settings.sanitizedHeadingSizeScale,
                                chapterTitleTopMarginLines = settings.sanitizedChapterTitleTopMarginLines,
                                chapterTitleBottomMarginLines = settings.sanitizedChapterTitleBottomMarginLines,
                                embeddedFonts = irEmbeddedFonts,
                                chineseScriptMode = settings.chineseScriptMode,
                                textReplacementRules = textReplacementRules,
                                textColor = palette.textColor,
                                accentColor = fgAccentColor,
                                codeBg = fgCodeBg,
                                densityFactor = density.density,
                                fontScale = density.fontScale,
                                publisherColorConfig = publisherColorConfig,
                                wrapCodeBlocks = settings.wrapCodeBlocks,
                            )
                        }

                    val exactMaxHeightPx =
                        exactTextPageMaxHeightPx(
                            usableHeightPx = pageContentHeightPx,
                            lineHeightPx = measuredLineHeightPx,
                            density = density.density,
                            footerVisible = settings.showFooterBar && !focusModeEnabled && !isTtsPlayerActive,
                        )

                    LaunchedEffect(effectiveBlocks, metrics, paragraphMeasurer, exactMaxHeightPx) {
                        val wasInitialLayout = !pageLayoutReady
                        val pageBeforeRepaginate = pagerState.currentPage
                        val repaginated =
                            if (pages.isNotEmpty() &&
                                paginationInput.blocks === effectiveBlocks &&
                                paginationInput.metrics == metrics &&
                                paginationInput.paragraphMeasurer === paragraphMeasurer &&
                                paginationInput.maxHeightPx == exactMaxHeightPx
                            ) {
                                pages
                            } else {
                                withContext(Dispatchers.Default) {
                                    val t0 = ColdLaunchPerf.nowMs()
                                    val res =
                                        paginateBlocksForViewport(
                                            blocks = effectiveBlocks,
                                            metrics = metrics,
                                            paragraphMeasurer = paragraphMeasurer,
                                            maxHeightPx = exactMaxHeightPx,
                                        )
                                    ColdLaunchPerf.mark(
                                        "paginate_done",
                                        "ms=${ColdLaunchPerf.nowMs() - t0} blocks=${effectiveBlocks.size} pages=${res.size}",
                                    )
                                    res
                                }
                            }
                        val requestedProgression = pendingJumpProgression
                        val requestedLine =
                            pendingJumpLine
                                ?: if (
                                    requestedProgression != null &&
                                    textWindow != null &&
                                    textWindow.totalLines > 1
                                ) {
                                    (requestedProgression * (textWindow.totalLines - 1).coerceAtLeast(1)).toInt()
                                } else {
                                    null
                                }
                        if (requestedLine != null &&
                            textWindow != null &&
                            requestedLine !in textWindow.startLineIndex until textWindow.endLineIndexExclusive
                        ) {
                            if (requestedProgression != null) {
                                onRequestWindowForProgression?.invoke(requestedProgression)
                            } else {
                                onRequestWindowForLine?.invoke(requestedLine)
                            }
                            return@LaunchedEffect
                        }
                        val turnedDuringRepaginate =
                            !wasInitialLayout &&
                                requestedLine == null &&
                                requestedProgression == null &&
                                pagerState.currentPage != pageBeforeRepaginate
                        val liveTurnedPage =
                            if (turnedDuringRepaginate) pages.getOrNull(pagerState.currentPage) else null
                        if (liveTurnedPage != null) {
                            anchorLine = liveTurnedPage.firstLineIndex
                            anchorCharOffset = liveTurnedPage.charOffsetInLine
                        }
                        val targetLine = requestedLine ?: anchorLine
                        val targetChar = if (pendingJumpLine != null) pendingJumpCharOffset else anchorCharOffset
                        val targetPage =
                            when {
                                requestedLine != null -> resolvePageForAnchor(repaginated, targetLine, targetChar)
                                requestedProgression != null ->
                                    progressionPageIndex(requestedProgression, repaginated.size)
                                wasInitialLayout -> resolvePageForLocator(repaginated, initialLocator)
                                else -> resolvePageForAnchor(repaginated, targetLine, targetChar)
                            }.coerceIn(0, (repaginated.size - 1).coerceAtLeast(0))
                        val isExplicitJump = pendingJumpLine != null || pendingJumpProgression != null
                        val shouldScroll = pagerState.currentPage != targetPage
                        if (pagerState.settledPage != targetPage) {
                            anchorUpdateGate.expectReflowTarget(targetPage, preserveAnchor = !isExplicitJump && !turnedDuringRepaginate)
                        } else {
                            anchorUpdateGate.clearExpectedReflowTarget()
                        }
                        pages = repaginated
                        paginationInput.blocks = effectiveBlocks
                        paginationInput.metrics = metrics
                        paginationInput.paragraphMeasurer = paragraphMeasurer
                        paginationInput.maxHeightPx = exactMaxHeightPx
                        val currentWindow = textWindow
                        if (currentWindow != null && repaginated.isNotEmpty()) {
                            latestOnForegroundPagesReady?.invoke(
                                currentWindow.startLineIndex,
                                currentWindow.endLineIndexExclusive,
                                repaginated.map { it.firstLineIndex to it.charOffsetInLine },
                            )
                        }
                        if (isExplicitJump) {
                            val targetPageData = repaginated[targetPage]
                            anchorLine = if (requestedProgression != null) targetPageData.firstLineIndex else targetLine
                            anchorCharOffset = if (pendingJumpLine != null) targetChar else targetPageData.charOffsetInLine
                            pendingJumpLine = null
                            pendingJumpCharOffset = 0
                            pendingJumpProgression = null
                        }
                        proceduralController?.syncExternalState(targetPage, repaginated.size, forceRebase = true)
                        if (shouldScroll) {
                            pagerState.scrollToPage(targetPage)
                        }
                        val queuedLine = pendingJumpLine
                        val queuedProgression = pendingJumpProgression
                        if (queuedLine != null || queuedProgression != null) {
                            val queuedCharOffset = if (queuedLine != null) pendingJumpCharOffset else 0
                            val queuedTextLine =
                                queuedLine
                                    ?: if (
                                        queuedProgression != null &&
                                        textWindow != null &&
                                        textWindow.totalLines > 1
                                    ) {
                                        (queuedProgression * (textWindow.totalLines - 1).coerceAtLeast(1)).toInt()
                                    } else {
                                        null
                                    }
                            if (queuedTextLine != null &&
                                textWindow != null &&
                                queuedTextLine !in textWindow.startLineIndex until textWindow.endLineIndexExclusive
                            ) {
                                if (queuedProgression != null) {
                                    onRequestWindowForProgression?.invoke(queuedProgression)
                                } else {
                                    onRequestWindowForLine?.invoke(queuedTextLine)
                                }
                                return@LaunchedEffect
                            }
                            val queuedTargetPage =
                                when {
                                    queuedTextLine != null -> resolvePageForAnchor(repaginated, queuedTextLine, queuedCharOffset)
                                    queuedProgression != null ->
                                        progressionPageIndex(queuedProgression, repaginated.size)
                                    else -> pagerState.currentPage
                                }.coerceIn(0, (repaginated.size - 1).coerceAtLeast(0))
                            if (pagerState.settledPage != queuedTargetPage) {
                                anchorUpdateGate.expectReflowTarget(queuedTargetPage, preserveAnchor = false)
                            }
                            if (pagerState.currentPage != queuedTargetPage) {
                                pagerState.scrollToPage(queuedTargetPage)
                            }
                            val queuedPage = repaginated[queuedTargetPage]
                            anchorLine = queuedTextLine ?: queuedPage.firstLineIndex
                            anchorCharOffset = if (queuedLine != null) queuedCharOffset else queuedPage.charOffsetInLine
                            pendingJumpLine = null
                            pendingJumpCharOffset = 0
                            pendingJumpProgression = null
                        }
                        pageLayoutReady = true
                    }

                    LaunchedEffect(pageLayoutReady, pages.isNotEmpty()) {
                        if (pageLayoutReady && pages.isNotEmpty() && !firstVisualPaintNotified) {
                            withFrameNanos {}
                            firstVisualPaintNotified = true
                            ColdLaunchPerf.mark("text_first_visual_paint", "mode=paginated pages=${pages.size}")
                            latestOnFirstVisualPaint?.invoke()
                        }
                    }

                    LaunchedEffect(controller, pages, textWindow, pageLayoutReady) {
                        controller.jumpToLine = { line, charOffset, onlyIfOffscreen ->
                            if (!pageLayoutReady) {
                                pendingJumpLine = line
                                pendingJumpCharOffset = charOffset
                                pendingJumpProgression = null
                                explicitInitialJump = true
                                anchorLine = line
                                anchorCharOffset = charOffset
                            } else if (textWindow != null && line !in textWindow.startLineIndex until textWindow.endLineIndexExclusive) {
                                pendingJumpLine = line
                                pendingJumpCharOffset = charOffset
                                anchorLine = line
                                anchorCharOffset = charOffset
                                onRequestWindowForLine?.invoke(line)
                            } else {
                                val target = resolvePageForAnchor(pages, line, charOffset).coerceIn(0, (pages.size - 1).coerceAtLeast(0))
                                anchorLine = line
                                anchorCharOffset = charOffset
                                if (!onlyIfOffscreen || target != pagerState.currentPage) {
                                    scope.launch { pagerState.scrollToPage(target) }
                                }
                            }
                        }
                        controller.jumpToProgression = { prog ->
                            val clamped = prog.coerceIn(0.0, 1.0)
                            if (!pageLayoutReady) {
                                pendingJumpProgression = clamped
                                pendingJumpLine = null
                                explicitInitialJump = true
                                if (textWindow != null && textWindow.totalLines > 1) {
                                    anchorLine = (clamped * (textWindow.totalLines - 1).coerceAtLeast(1)).toInt()
                                    anchorCharOffset = 0
                                }
                            } else if (textWindow != null && textWindow.totalLines > 1) {
                                val targetLine = (clamped * (textWindow.totalLines - 1).coerceAtLeast(1)).toInt()
                                if (targetLine !in textWindow.startLineIndex until textWindow.endLineIndexExclusive) {
                                    pendingJumpLine = targetLine
                                    anchorLine = targetLine
                                    anchorCharOffset = 0
                                    onRequestWindowForProgression?.invoke(clamped)
                                } else {
                                    val target =
                                        resolvePageForAnchor(pages, targetLine, 0)
                                            .coerceIn(0, (pages.size - 1).coerceAtLeast(0))
                                    scope.launch { pagerState.scrollToPage(target) }
                                }
                            } else {
                                val target = progressionPageIndex(clamped, pages.size)
                                scope.launch { pagerState.scrollToPage(target) }
                            }
                        }
                        controller.stepPage = { delta ->
                            val currentSettings = latestSettings
                            val currentWindow = textWindow
                            val atForwardBoundary =
                                delta > 0 && pagerState.currentPage >= (pages.size - 1).coerceAtLeast(0)
                            val atBackwardBoundary = delta < 0 && pagerState.currentPage <= 0
                            if (atForwardBoundary && currentWindow?.hasMoreAfter == true) {
                                onRequestWindowShift?.invoke(1, pages.lastOrNull()?.firstLineIndex ?: anchorLine)
                            } else if (atBackwardBoundary && currentWindow?.hasMoreBefore == true) {
                                onRequestWindowShift?.invoke(-1, pages.firstOrNull()?.firstLineIndex ?: anchorLine)
                            } else {
                                val target = (pagerState.currentPage + delta).coerceIn(0, (pages.size - 1).coerceAtLeast(0))
                                val reduceMotion =
                                    runCatching {
                                        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
                                    }.getOrDefault(1f) == 0f
                                val style =
                                    if (!currentSettings.animatePageTurns || reduceMotion || latestIsLayoutDragging) {
                                        PageTurnStyle.NONE
                                    } else {
                                        currentSettings.pageTurnStyle
                                    }
                                if (style.isProcedural) {
                                    val pc = proceduralController
                                    if (pc != null) {
                                        val dir = if (delta >= 0) PageTurnDirection.NEXT else PageTurnDirection.PREVIOUS
                                        pc.startProgrammaticTurn(dir, originNorm = lastTapOriginNorm)
                                    } else {
                                        scope.launch { pagerState.scrollToPage(target) }
                                    }
                                } else {
                                    scope.launch {
                                        when (style) {
                                            PageTurnStyle.SLIDE -> pagerState.animateScrollToPage(target)
                                            PageTurnStyle.NONE -> pagerState.scrollToPage(target)
                                            PageTurnStyle.PHYSICAL_CURL,
                                            PageTurnStyle.RIDGE_PUSH,
                                            PageTurnStyle.PALM_PUSH,
                                            PageTurnStyle.BURN_THROUGH,
                                            PageTurnStyle.FLUID_INK_WASH,
                                            PageTurnStyle.SAND_GARDEN,
                                            PageTurnStyle.TEAR_STRIP,
                                            -> pagerState.scrollToPage(target)
                                        }
                                    }
                                }
                            }
                        }
                        controller.scrollByPx = null
                        controller.canScrollForward = null
                    }

                    LaunchedEffect(pagerState, pages, textWindow, pageLayoutReady) {
                        if (!pageLayoutReady) return@LaunchedEffect
                        snapshotFlow { pagerState.settledPage }
                            .distinctUntilChanged()
                            .collect { pageIdx ->
                                val page = pages.getOrNull(pageIdx) ?: return@collect
                                val nextPage = pages.getOrNull(pageIdx + 1)
                                val pageEnd =
                                    if (nextPage != null) {
                                        nextPage.firstLineIndex to nextPage.charOffsetInLine
                                    } else {
                                        val lastLine = page.blocks.lastOrNull()?.lineIndex ?: page.firstLineIndex
                                        val lastLineLength =
                                            page.blocks
                                                .asSequence()
                                                .filter { it.lineIndex == lastLine }
                                                .sumOf { extractExcerptFull(it).length }
                                        val initialOffset = if (lastLine == page.firstLineIndex) page.charOffsetInLine else 0
                                        lastLine to (initialOffset + lastLineLength)
                                    }
                                latestOnTextPageRange?.invoke(
                                    TextPageRange(page.firstLineIndex, page.charOffsetInLine, pageEnd.first, pageEnd.second),
                                )
                                if (!anchorUpdateGate.shouldUpdateAnchor(pageIdx)) return@collect
                                anchorLine = page.firstLineIndex
                                anchorCharOffset = page.charOffsetInLine
                                val totalProg =
                                    if (textWindow != null && textWindow.totalLines > 1) {
                                        (page.firstLineIndex.toDouble() / (textWindow.totalLines - 1)).coerceIn(0.0, 1.0)
                                    } else if (pages.size <= 1) {
                                        0.0
                                    } else {
                                        pageIdx.toDouble() / (pages.size - 1)
                                    }
                                val headingTitle =
                                    analyzedBook.headings
                                        .lastOrNull { it.lineIndex <= page.firstLineIndex }
                                        ?.text
                                val firstBlock = page.blocks.firstOrNull()
                                val endLine =
                                    if (pageIdx + 1 < pages.size) {
                                        (pages[pageIdx + 1].firstLineIndex - 1).coerceAtLeast(page.firstLineIndex)
                                    } else {
                                        page.blocks.lastOrNull()?.lineIndex ?: page.firstLineIndex
                                    }
                                latestOnVisibleRange?.invoke(page.firstLineIndex, endLine)
                                onLocatorChanged(
                                    buildLocatorForBlock(
                                        href = "line:${page.firstLineIndex}",
                                        mimeType = format.mimeType,
                                        title = headingTitle,
                                        progression = page.progression,
                                        totalProgression = totalProg,
                                        position = page.charOffsetInLine,
                                        firstBlock = firstBlock,
                                        localUtf16Offset = page.firstBlockUtf16Offset,
                                        contextBlocks = effectiveBlocks,
                                    ),
                                )
                                // Prefetch/slide chunk window smoothly when nearing either edge.
                                if (textWindow != null) {
                                    val shiftDir =
                                        resolveWindowShiftDirection(
                                            currentIndex = pageIdx,
                                            itemCount = pages.size,
                                            prefetchMargin = WINDOW_PREFETCH_PAGES,
                                            hasMoreBefore = textWindow.hasMoreBefore,
                                            hasMoreAfter = textWindow.hasMoreAfter,
                                        )
                                    if (shiftDir != 0) {
                                        onRequestWindowShift?.invoke(shiftDir, page.firstLineIndex)
                                    }
                                }
                            }
                    }

                    val haptic = LocalHapticFeedback.current
                    LaunchedEffect(pagerState, pageLayoutReady) {
                        if (!pageLayoutReady) return@LaunchedEffect
                        var lastHapticPage = pagerState.settledPage
                        snapshotFlow { pagerState.settledPage }
                            .distinctUntilChanged()
                            .collect { settled ->
                                if (settled != lastHapticPage) {
                                    lastHapticPage = settled
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                            }
                    }
                    // Prefetch block and inline embedded images on current and adjacent pages
                    // so page turns and first-frame renders draw them synchronously without fallback text flashes.
                    LaunchedEffect(pagerState.currentPage, pages, pageLayoutReady, irImageLoader, irCachedImageProvider) {
                        val loader = irImageLoader ?: return@LaunchedEffect
                        if (!pageLayoutReady || pages.isEmpty()) return@LaunchedEffect
                        prefetchPageImages(
                            pages,
                            pagerState.currentPage,
                            isCached = { irCachedImageProvider?.invoke(it) != null },
                            loader = { loader(it) },
                        )
                    }
                    // Prefetch inline SVG blocks on current and adjacent pages so page turns draw them synchronously.
                    LaunchedEffect(
                        pagerState.currentPage,
                        pages,
                        pageLayoutReady,
                        irSvgRenderer,
                        irCachedSvgProvider,
                        palette.textColor,
                    ) {
                        val renderer = irSvgRenderer ?: return@LaunchedEffect
                        if (!pageLayoutReady || pages.isEmpty()) return@LaunchedEffect
                        val textArgb = palette.textColor.toArgb()
                        val center = pagerState.currentPage
                        val pageGroups = listOf(listOf(center), listOf(center + 1, center - 1), listOf(center + 2, center - 2))
                        for (group in pageGroups) {
                            val requests =
                                group
                                    .flatMap { idx ->
                                        pages.getOrNull(idx)?.let { collectPageSvgRequests(it.blocks, textArgb) }.orEmpty()
                                    }.filter { req ->
                                        irCachedSvgProvider?.invoke(req.svgXml, req.maxWidthPx, req.inkColorArgb) == null
                                    }
                            if (requests.isEmpty()) continue
                            coroutineScope {
                                for (req in requests) {
                                    launch { renderer(req.svgXml, req.maxWidthPx, req.inkColorArgb) }
                                }
                            }
                        }
                    }
                    // Prefetch block and inline math bitmaps on current and adjacent pages
                    // so page turns draw rasterized equations synchronously without raw LaTeX flashes.
                    LaunchedEffect(
                        pagerState.currentPage,
                        pages,
                        pageLayoutReady,
                        irMathRenderer,
                        irCachedMathProvider,
                        palette.textColor,
                        baseFontSizeSp,
                        settings.sanitizedHeadingSizeScale,
                        density,
                    ) {
                        val renderer = irMathRenderer ?: return@LaunchedEffect
                        if (!pageLayoutReady || pages.isEmpty()) return@LaunchedEffect
                        val textArgb = palette.textColor.toArgb()
                        val accentArgb = palette.textColor.copy(alpha = 0.72f).toArgb()
                        val spToPx: (Float) -> Float = { spValue -> with(density) { spValue.sp.toPx() } }
                        val center = pagerState.currentPage
                        val targets = listOf(center, center + 1, center - 1, center + 2)
                        for (idx in targets) {
                            val targetPage = pages.getOrNull(idx) ?: continue
                            val requests =
                                collectPageMathRequests(
                                    blocks = targetPage.blocks,
                                    baseFontSizeSp = baseFontSizeSp,
                                    headingSizeScale = settings.sanitizedHeadingSizeScale,
                                    textInkArgb = textArgb,
                                    accentInkArgb = accentArgb,
                                    spToPx = spToPx,
                                )
                            for (req in requests) {
                                if (irCachedMathProvider?.invoke(
                                        req.source,
                                        req.format,
                                        req.display,
                                        req.fontSizePx,
                                        req.maxWidthPx,
                                        req.inkColorArgb,
                                    ) == null
                                ) {
                                    renderer(
                                        req.source,
                                        req.format,
                                        req.display,
                                        req.fontSizePx,
                                        req.maxWidthPx,
                                        req.inkColorArgb,
                                    )
                                }
                            }
                        }
                    }
                    val reduceMotion =
                        remember(context) {
                            runCatching {
                                Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
                            }.getOrDefault(1f) == 0f
                        }
                    val useProceduralTurn =
                        settings.animatePageTurns &&
                            !reduceMotion &&
                            settings.pageTurnStyle.isProcedural &&
                            !isLayoutDragging
                    val use3dFlip = false
                    val pageBacksideColor =
                        remember(palette.isDark) {
                            if (palette.isDark) Color(0xFF171614) else Color(0xFFECE7DC)
                        }
                    val batteryPercent = rememberBatteryPercent(settings.showFooterBar && settings.showFooterBattery)
                    val clockLabel =
                        rememberFormattedClock(
                            if (settings.showFooterBar) {
                                settings.footerTimeFormat
                            } else {
                                com.linleon.reader.model.FooterTimeFormat.OFF
                            },
                        )
                    val accentColor = remember(palette.textColor) { palette.textColor.copy(alpha = 0.72f) }
                    val codeBg = remember(palette.textColor) { palette.textColor.copy(alpha = 0.08f) }

                    // Single-engine Compose page composable shared by Slide/None (HorizontalPager) and
                    // all procedural 2.5D page-turn styles (PageTurnStage) so typography, weights, spacing,
                    // annotations, IR embeds, and footer bar are 100% pixel-identical across styles.
                    val renderPagedTextPage: @Composable (pageIdx: Int, interactive: Boolean) -> Unit = { pageIdx, interactive ->
                        val page = pages.getOrNull(pageIdx)
                        if (page != null) {
                            val renderBlocks: @Composable () -> Unit = {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(paragraphGapDp.dp),
                                ) {
                                    val isInteractiveCurrentPage = interactive && pageIdx == pagerState.currentPage
                                    val isActivePage = isInteractiveCurrentPage && trackBlockTargets
                                    for (block in page.blocks) {
                                        SingleBlockView(
                                            block = block,
                                            format = format,
                                            bodyStyle = bodyStyle,
                                            textColor = palette.textColor,
                                            accentColor = accentColor,
                                            codeBg = codeBg,
                                            baseFontSizeSp = baseFontSizeSp,
                                            headingBold = settings.headingBold,
                                            wrapCodeBlocks = settings.wrapCodeBlocks,
                                            headingSizeScale = settings.sanitizedHeadingSizeScale,
                                            respectPublisherStyles = settings.publisherStyles,
                                            chapterTitleTopMarginLines = settings.sanitizedChapterTitleTopMarginLines,
                                            chapterTitleBottomMarginLines =
                                                settings.sanitizedChapterTitleBottomMarginLines,
                                            annotations = annotationsByLine[block.lineIndex].orEmpty(),
                                            highlightBgColor = highlightBgColor,
                                            chineseScriptMode = settings.chineseScriptMode,
                                            textReplacementRules = textReplacementRules,
                                            activeTtsSentence = activeTtsSentence,
                                            activeTtsWordStart = activeTtsWordStart,
                                            activeTtsWordEnd = activeTtsWordEnd,
                                            ttsHighlightBgColor = ttsHighlightBgColor,
                                            hitTargetKey = if (isActivePage) "p_${pageIdx}_${block.index}" else "",
                                            blockHitTargets = if (isActivePage) blockHitTargets else null,
                                            linkHitTargetKey = if (isInteractiveCurrentPage) "p_${pageIdx}_${block.index}" else "",
                                            linkHitTargets = if (isInteractiveCurrentPage) linkHitTargets else null,
                                            imageHitTargetKey = if (isInteractiveCurrentPage) "p_${pageIdx}_${block.index}" else "",
                                            imageHitTargets = if (isInteractiveCurrentPage) imageHitTargets else null,
                                            imageOpenGestures = settings.effectiveGestureConfig(settings.readingMode).imageOpenGestures,
                                            onLayoutMeasured =
                                                if (isActivePage && isLayoutDragging) {
                                                    ({ layoutGeometryVersion++ })
                                                } else {
                                                    null
                                                },
                                            isUsingNativeIrEngine = isUsingNativeIrEngine,
                                            irEmbeddedFonts = irEmbeddedFonts,
                                            irImageLoader = irImageLoader,
                                            irSvgRenderer = irSvgRenderer,
                                            irMathRenderer = irMathRenderer,
                                            onRequestImageZoom = { activeZoomedImage = it },
                                            inlinePinchController = inlinePinchController,
                                            pagedMediaHeightPx = pageContentHeightPx,
                                            maxImageHeightDp =
                                                maxPageImageHeightDp(
                                                    usableHeightPx = pageContentHeightPx,
                                                    density = density.density,
                                                ).dp,
                                            blockSlice = page.blockSlices[block.index],
                                            repeatedTableHeaderRows = page.repeatedTableHeaders[block.index].orEmpty(),
                                        )
                                    }
                                }
                            }
                            Box(
                                modifier =
                                    Modifier
                                        .fillMaxSize()
                                        .readerBackgroundTexture(
                                            baseColor = palette.backgroundColor,
                                            texture = settings.backgroundTexture,
                                            intensity = settings.sanitizedTextureIntensity,
                                            isDark = palette.isDark,
                                            customTexture = settings.activeCustomTexture,
                                            textureScale = settings.sanitizedTextureScale,
                                        ),
                            ) {
                                Column(
                                    modifier =
                                        Modifier
                                            .fillMaxSize()
                                            .windowInsetsPadding(readerInsets)
                                            .padding(
                                                start = settings.sanitizedHorizontalMarginDp.dp,
                                                end = settings.sanitizedHorizontalMarginDp.dp,
                                                top = settings.sanitizedVerticalMarginDp.dp,
                                                bottom =
                                                    settings.sanitizedVerticalMarginDp.dp +
                                                        if (settings.showFooterBar && !focusModeEnabled && !isTtsPlayerActive) {
                                                            footerReserveDp.dp
                                                        } else {
                                                            0.dp
                                                        },
                                            ).clipToBounds(),
                                ) {
                                    if (interactive) {
                                        ReaderSelectionHost(
                                            surfaceColor = toolbarChrome.surface,
                                            inkColor = toolbarChrome.ink,
                                            borderColor = toolbarChrome.border,
                                            accentColor = toolbarChrome.accent,
                                            enabled = !focusModeEnabled,
                                            dismissSelection = dismissSelection,
                                            pinnedExternalAppIds = settings.pinnedExternalDictionaryAppIds,
                                            externalAppsConfigured = settings.externalDictionaryAppsConfigured,
                                            externalAppPlacements = settings.externalDictionaryAppPlacements,
                                            isSelectionHighlighted = { selected ->
                                                val line = resolveLineForSelection(selected, page.blocks)
                                                hasMatchingAnnotation(selected, line, latestAnnotations) {
                                                    it == AnnotationKind.HIGHLIGHT || it == AnnotationKind.HIGHLIGHT_UNDERLINE
                                                }
                                            },
                                            isSelectionUnderlined = { selected ->
                                                val line = resolveLineForSelection(selected, page.blocks)
                                                hasMatchingAnnotation(selected, line, latestAnnotations) {
                                                    it == AnnotationKind.UNDERLINE || it == AnnotationKind.HIGHLIGHT_UNDERLINE
                                                }
                                            },
                                            onToolbarVisibleChanged = { visible -> isSelectionToolbarVisible = visible },
                                            onDefine = { selected -> latestOnSelectionLookup(selected) },
                                            onHighlight = { selected ->
                                                val line = resolveLineForSelection(selected, page.blocks)
                                                latestOnAddAnnotation?.invoke(AnnotationKind.HIGHLIGHT, line, selected)
                                            },
                                            onUnderline = { selected ->
                                                val line = resolveLineForSelection(selected, page.blocks)
                                                latestOnAddAnnotation?.invoke(AnnotationKind.UNDERLINE, line, selected)
                                            },
                                            onNote = { selected ->
                                                val line = resolveLineForSelection(selected, page.blocks)
                                                latestOnOpenNote?.invoke(line, selected)
                                            },
                                            onReplacePhrase = latestOnReplacePhrase,
                                            onMarkAsChapter =
                                                latestOnMarkAsChapter?.let { cb ->
                                                    { selected ->
                                                        val line = resolveLineForSelection(selected, page.blocks)
                                                        cb(line, selected)
                                                    }
                                                },
                                        ) {
                                            renderBlocks()
                                        }
                                    } else {
                                        renderBlocks()
                                    }
                                }
                            }
                        }
                    }

                    if (useProceduralTurn && pageLayoutReady && pages.isNotEmpty()) {
                        val paperStyle =
                            remember(palette, settings) {
                                PagePaperStyleConfig(
                                    backgroundArgb = palette.backgroundColor.toArgb(),
                                    backgroundTexture = settings.backgroundTexture,
                                    textureIntensity = settings.sanitizedTextureIntensity,
                                    isDark = palette.isDark,
                                    customTexturePath =
                                        settings.activeCustomTexture?.let { custom ->
                                            if (palette.isDark) custom.darkFilePath else custom.lightFilePath
                                        },
                                    customTextureTileRepeat = settings.activeCustomTexture?.tileRepeat ?: true,
                                )
                            }
                        val captureSignature =
                            remember(
                                palette,
                                settings,
                                selectedCustomFont,
                                irEmbeddedFonts,
                                baseFontSizeSp,
                                focusModeEnabled,
                                isTtsPlayerActive,
                                activeTtsSentence,
                                annotations,
                                textWindow,
                            ) {
                                listOf(
                                    palette,
                                    settings,
                                    selectedCustomFont,
                                    irEmbeddedFonts,
                                    baseFontSizeSp,
                                    focusModeEnabled,
                                    isTtsPlayerActive,
                                    activeTtsSentence,
                                    annotations,
                                    textWindow,
                                )
                            }
                        val latestPages by rememberUpdatedState(pages)
                        val stagePages = pages
                        PageTurnStage(
                            pageCount = pages.size,
                            pagesIdentity = pages,
                            currentPage = pagerState.currentPage,
                            style = settings.pageTurnStyle,
                            speedMultiplier = settings.sanitizedPageTurnSpeedMultiplier,
                            soundEnabled = settings.pageTurnSoundEnabled,
                            soundVolume = settings.sanitizedPageTurnSoundVolume,
                            showBackFaceText = settings.pageTurnBackFaceTextEnabled,
                            paperStyle = paperStyle,
                            captureSignature = captureSignature,
                            pageContent = renderPagedTextPage,
                            onPageCommitted = { committed ->
                                if (latestPages !== stagePages) return@PageTurnStage
                                if (committed != pagerState.currentPage) {
                                    latestOnUserInteraction?.invoke()
                                    if (latestIsTtsPlayerActive) {
                                        latestOnUserScrollDuringTts?.invoke()
                                    }
                                }
                                scope.launch { pagerState.scrollToPage(committed) }
                            },
                            controllerRef = { proceduralController = it },
                            lightConfig = settings.coverLightConfig,
                            onPageTurnActiveChanged = onPageTurnActiveChanged,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        val latestOnTurnActive by rememberUpdatedState(onPageTurnActiveChanged)
                        LaunchedEffect(pagerState.isScrollInProgress) {
                            latestOnTurnActive?.invoke(pagerState.isScrollInProgress)
                        }
                        DisposableEffect(Unit) {
                            onDispose { latestOnTurnActive?.invoke(false) }
                        }
                        HorizontalPager(
                            state = pagerState,
                            beyondViewportPageCount = if (adjacentPagesEnabled) 1 else 0,
                            modifier =
                                Modifier
                                    .fillMaxSize()
                                    .nestedScroll(textureScrollConnection)
                                    .readerBackgroundTexture(
                                        baseColor = palette.backgroundColor,
                                        texture = settings.backgroundTexture,
                                        intensity = settings.sanitizedTextureIntensity,
                                        isDark = palette.isDark,
                                        customTexture = settings.activeCustomTexture,
                                        textureScale = settings.sanitizedTextureScale,
                                    ),
                        ) { pageIdx ->
                            if (!pageLayoutReady) return@HorizontalPager
                            if (pages.getOrNull(pageIdx) == null) return@HorizontalPager
                            val offsetProvider: () -> Float = {
                                if (use3dFlip) {
                                    (pagerState.currentPage - pageIdx) + pagerState.currentPageOffsetFraction
                                } else {
                                    0f
                                }
                            }
                            // Keep the actively turning leaf on top across the entire 0° <-> -180° arc (no mid-flip pop).
                            val isTurningFront by remember(use3dFlip, pageIdx) {
                                derivedStateOf {
                                    use3dFlip && offsetProvider() > 0f
                                }
                            }
                            Box(
                                modifier =
                                    Modifier
                                        .fillMaxSize()
                                        .zIndex(if (isTurningFront) 1f else 0f)
                                        .then(
                                            if (pageIdx == pagerState.currentPage) {
                                                Modifier
                                            } else {
                                                Modifier.clearAndSetSemantics {}
                                            },
                                        ).graphicsLayer {
                                            if (use3dFlip) {
                                                val pageOffset = offsetProvider()
                                                clip = false
                                                cameraDistance = PAGE_TURN_CAMERA_DISTANCE_MULT * density.density
                                                transformOrigin = TransformOrigin(0f, 0.5f)
                                                val turn = pageTurnLayerTransform(pageOffset, use3dFlip = true)
                                                translationX = size.width * turn.translationXFraction
                                                rotationY = turn.rotationYDegrees
                                                alpha = turn.alpha
                                            }
                                        },
                            ) {
                                renderPagedTextPage(pageIdx, true)
                                // Trailing edge shadow on front face as it lifts forward (transparent 60% -> 0.22 at 100%).
                                if (use3dFlip) {
                                    Box(
                                        modifier =
                                            Modifier
                                                .fillMaxSize()
                                                .graphicsLayer {
                                                    val off = offsetProvider()
                                                    alpha = if (off in 0f..0.5f) (off * 2f).coerceIn(0f, 1f) else 0f
                                                }.background(
                                                    Brush.horizontalGradient(
                                                        0.60f to Color.Transparent,
                                                        1.00f to Color.Black.copy(alpha = 0.22f),
                                                    ),
                                                ),
                                    )
                                    // Counter-mirrored backface toggled via alpha inside graphicsLayer (0 recompositions).
                                    Box(
                                        modifier =
                                            Modifier
                                                .fillMaxSize()
                                                .graphicsLayer {
                                                    val off = offsetProvider()
                                                    scaleX = -1f
                                                    alpha = if (off > 0.5f && off <= 1f) 1f else 0f
                                                }.background(pageBacksideColor),
                                    ) {
                                        Box(
                                            modifier =
                                                Modifier
                                                    .align(Alignment.CenterEnd)
                                                    .fillMaxHeight()
                                                    .width(26.dp)
                                                    .background(
                                                        Brush.horizontalGradient(
                                                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.22f)),
                                                        ),
                                                    ),
                                        )
                                    }
                                }
                                // Leading gutter shadow on incoming page (0.20 at 0% -> transparent at 35%).
                                if (use3dFlip) {
                                    Box(
                                        modifier =
                                            Modifier
                                                .fillMaxSize()
                                                .graphicsLayer {
                                                    val off = offsetProvider()
                                                    alpha =
                                                        if (off < 0f && off >= -1f) {
                                                            (1f - (1f + off) * 1.45f).coerceIn(0f, 1f)
                                                        } else {
                                                            0f
                                                        }
                                                }.background(
                                                    Brush.horizontalGradient(
                                                        0.00f to Color.Black.copy(alpha = 0.20f),
                                                        0.35f to Color.Transparent,
                                                    ),
                                                ),
                                    )
                                }
                            }
                        }
                    }

                    // Keep the reading HUD footer pinned outside page-turn animations (matching EPUB/PDF
                    // and continuous scroll) so it never curls, slides, or doubles up during midway flips.
                    if (pageLayoutReady && pages.isNotEmpty() && settings.showFooterBar && !focusModeEnabled && !isTtsPlayerActive) {
                        val activePageIdx = pagerState.currentPage.coerceIn(0, pages.lastIndex)
                        val activePage = pages[activePageIdx]
                        val tocLineEntries =
                            remember(analyzedBook.tocItems) {
                                parseTocLineEntries(analyzedBook.tocItems)
                            }
                        val chapterTitle =
                            remember(activePage.firstLineIndex, tocLineEntries, analyzedBook.headings) {
                                resolveFooterChapterTitle(activePage.firstLineIndex, tocLineEntries, analyzedBook.headings)
                            }
                        val pageProgression =
                            if (textWindow != null && textWindow.totalLines > 1) {
                                (activePage.firstLineIndex.toDouble() / (textWindow.totalLines - 1)).coerceIn(0.0, 1.0)
                            } else if (pages.size <= 1) {
                                0.0
                            } else {
                                activePageIdx.toDouble() / (pages.size - 1)
                            }
                        val chapterProgression =
                            remember(
                                activePageIdx,
                                activePage.firstLineIndex,
                                pages,
                                tocLineEntries,
                                analyzedBook.headings,
                                textWindow,
                                pageProgression,
                            ) {
                                val lastPage = pages.lastOrNull()
                                val lastKnownLine =
                                    lastPage?.blocks?.lastOrNull()?.lineIndex
                                        ?: lastPage?.firstLineIndex
                                        ?: 0
                                resolvePagedChapterProgression(
                                    activePageIdx = activePageIdx,
                                    activeLineIndex = activePage.firstLineIndex,
                                    pages = pages,
                                    tocLineEntries = tocLineEntries,
                                    headings = analyzedBook.headings,
                                    totalLines = textWindow?.totalLines ?: (lastKnownLine + 1),
                                    isWindowed = textWindow != null,
                                    fallbackProgression = pageProgression,
                                )
                            }
                        val showAnyProgress =
                            settings.showFooterProgress || settings.showFooterChapterProgress
                        val metricProgression =
                            if (settings.showFooterChapterProgress) chapterProgression else pageProgression
                        val showAnyBar =
                            settings.showFooterProgressBar || settings.showFooterChapterProgressBar
                        val barProgression =
                            if (settings.showFooterChapterProgressBar) chapterProgression else pageProgression
                        val computedLocalPageIdx =
                            if (currentChapterStartLine >= 0) {
                                var count = 0
                                for (pIdx in 0 until activePageIdx) {
                                    if (pages[pIdx].firstLineIndex >= currentChapterStartLine) {
                                        count += 1
                                    }
                                }
                                count
                            } else {
                                chapterLocalPageIndex
                            }
                        val computedChapterPageCount =
                            if (currentChapterStartLine >= 0) {
                                val nextChapterStart =
                                    tocLineEntries.firstOrNull { it.first > currentChapterStartLine }?.first
                                        ?: analyzedBook.headings.firstOrNull { it.lineIndex > currentChapterStartLine }?.lineIndex
                                var count = 0
                                for (pIdx in pages.indices) {
                                    val line = pages[pIdx].firstLineIndex
                                    if (line >= currentChapterStartLine && (nextChapterStart == null || line < nextChapterStart)) {
                                        count += 1
                                    }
                                }
                                count.coerceAtLeast(computedLocalPageIdx + 1)
                            } else {
                                pages.size
                            }
                        val showAnyPageNumber =
                            settings.showFooterPageNumber || settings.showFooterChapterPageNumber
                        val footerPageState =
                            resolvePagedFooterPageState(
                                pageIndex = activePageIdx,
                                pageCount = pages.size,
                                textWindow = textWindow,
                                pageIndexState = pageIndexState,
                                currentChapterIndex = currentChapterIndex,
                                chapterLocalPageIndex = computedLocalPageIdx,
                                isIndexingRunning = isBackgroundPaginationRunning,
                                currentChapterPageCount = computedChapterPageCount,
                                preferChapterPageNumber = settings.showFooterChapterPageNumber,
                            )
                        val footerRight =
                            buildFooterMetricText(
                                showProgress = showAnyProgress,
                                showPageNumber = showAnyPageNumber,
                                progression = metricProgression,
                                pageOrLineLabel = footerPageState.label,
                                clockLabel = clockLabel,
                            )
                        ReaderFooterBar(
                            chapterTitle = if (settings.showFooterChapter) chapterTitle else "",
                            rightLabel = footerRight,
                            batteryPercent = batteryPercent,
                            textColor = palette.textColor,
                            showProgressBar = showAnyBar,
                            showSeparator = settings.showFooterSeparator,
                            progression = barProgression,
                            pageIndexIndicator =
                                if (showAnyPageNumber) {
                                    footerPageState.indicator
                                } else {
                                    PageIndexIndicator.NONE
                                },
                            pageIndexProgress = footerPageState.indexProgress,
                            onPageIndexClick = { showPaginationStatusDialog = true },
                            modifier =
                                Modifier
                                    .align(Alignment.BottomCenter)
                                    .windowInsetsPadding(readerInsets)
                                    .padding(
                                        start = settings.sanitizedHorizontalMarginDp.dp,
                                        end = settings.sanitizedHorizontalMarginDp.dp,
                                        bottom = settings.sanitizedVerticalMarginDp.dp,
                                    ),
                        )
                    }
                }
            } else {
                val blocks = effectiveBlocks
                val blockCharacterOffsets = remember(blocks) { textBlockCharacterOffsets(blocks) }
                val initialIndex =
                    remember(blocks, initialLocator?.href, initialLocator?.position, initialLocator?.totalProgression) {
                        resolveInitialBlockIndex(blocks, initialLocator, blockCharacterOffsets)
                    }
                val minRowPx =
                    with(density) {
                        (baseFontSizeSp * 0.5f)
                            .sp
                            .toPx()
                            .toInt()
                            .coerceAtLeast(1)
                    }
                val start = rememberContinuousStart(controller, blocks, textWindow, minRowPx)
                val listState =
                    if (textWindow == null) {
                        rememberLazyListState(initialFirstVisibleItemIndex = initialIndex)
                    } else {
                        // A saved virtual index belongs to the old window origin only.
                        remember(controller) { LazyListState(start + initialIndex) }
                    }
                val continuousTocLineEntries =
                    remember(analyzedBook.tocItems) {
                        parseTocLineEntries(analyzedBook.tocItems)
                    }
                val startBoundary = remember(listState, start, minRowPx) { ContinuousStartBoundary(listState, start, minRowPx) }
                val locatorGate = remember(listState) { ContinuousLocatorGate() }
                val initialAnchorLine = blocks.getOrNull(initialIndex)?.lineIndex ?: textWindow?.startLineIndex ?: 0
                val initialAnchorCharOffset = blockCharacterOffsets.getOrElse(initialIndex) { 0 }
                val scrollAnchor =
                    remember {
                        ScrollAnchorRef(line = initialAnchorLine, charOffset = initialAnchorCharOffset)
                    }
                val footerState =
                    remember {
                        ContinuousFooterState(initialAnchorLine = initialAnchorLine)
                    }
                var pendingScrollLine by remember { mutableStateOf<Int?>(null) }
                var pendingScrollCharOffset by remember { mutableIntStateOf(0) }
                var pendingScrollProgression by remember { mutableStateOf<Double?>(null) }
                val restoreAtDocumentEnd =
                    remember {
                        shouldRestoreContinuousDocumentEnd(initialLocator?.totalProgression, textWindow)
                    }
                val accentColor = remember(palette.textColor) { palette.textColor.copy(alpha = 0.72f) }
                val codeBg = remember(palette.textColor) { palette.textColor.copy(alpha = 0.08f) }

                LaunchedEffect(listState, restoreAtDocumentEnd) {
                    if (restoreAtDocumentEnd) listState.scrollToDocumentEnd(start + blocks.lastIndex)
                }

                LaunchedEffect(blocks.isNotEmpty()) {
                    if (blocks.isNotEmpty() && !firstVisualPaintNotified) {
                        withFrameNanos {}
                        firstVisualPaintNotified = true
                        ColdLaunchPerf.mark("text_first_visual_paint", "mode=continuous blocks=${blocks.size}")
                        latestOnFirstVisualPaint?.invoke()
                    }
                }

                // Keep exact reading position when sliding chunk windows or jumping to distant lines.
                // Intentionally excludes scrollAnchor so user scrolling never cancels
                // this effect or triggers mid-fling scrollToItem snap-backs.
                LaunchedEffect(
                    blocks,
                    textWindow,
                    pendingScrollLine,
                    pendingScrollCharOffset,
                    pendingScrollProgression,
                ) {
                    val requestedProgression = pendingScrollProgression
                    if (requestedProgression != null && textWindow != null) {
                        val targetIdx =
                            if (textWindow.totalLines <= 1) {
                                val localProgression = continuousWindowLocalProgression(requestedProgression, textWindow)
                                if (localProgression == null) {
                                    onRequestWindowForProgression?.invoke(requestedProgression)
                                    return@LaunchedEffect
                                }
                                progressionPageIndex(localProgression, blocks.size)
                            } else {
                                val targetLine = textLineForProgression(requestedProgression, textWindow.totalLines)
                                if (!textWindow.coversProgressionTarget(targetLine)) {
                                    onRequestWindowForProgression?.invoke(requestedProgression)
                                    return@LaunchedEffect
                                }
                                scrollAnchor.charOffset = 0
                                continuousProgressionBlockIndex(
                                    requestedProgression,
                                    blocks,
                                    textWindow.totalLines,
                                    blockCharacterOffsets,
                                )
                            }
                        val targetBlock = blocks.getOrNull(targetIdx)
                        scrollAnchor.line = targetBlock?.lineIndex ?: scrollAnchor.line
                        if (textWindow.totalLines <= 1) {
                            scrollAnchor.charOffset = blockCharacterOffsets.getOrElse(targetIdx) { 0 }
                        }
                        if (requestedProgression >= 1.0 && !textWindow.hasMoreAfter) {
                            listState.scrollToDocumentEnd(start + blocks.lastIndex)
                        } else {
                            listState.scrollToItem(start + targetIdx)
                        }
                        pendingScrollProgression = null
                        pendingScrollLine = null
                        pendingScrollCharOffset = 0
                        return@LaunchedEffect
                    }
                    val targetLine = pendingScrollLine ?: scrollAnchor.line
                    if (pendingScrollLine != null && textWindow != null &&
                        !textWindow.coversProgressionTarget(targetLine)
                    ) {
                        return@LaunchedEffect
                    }
                    val targetCharOffset =
                        if (pendingScrollLine != null) pendingScrollCharOffset else scrollAnchor.charOffset
                    val targetIdx =
                        resolveTextBlockIndexForAnchor(blocks, targetLine, targetCharOffset, blockCharacterOffsets)
                    if (pendingScrollLine != null) {
                        scrollAnchor.line = targetLine
                        scrollAnchor.charOffset = targetCharOffset
                        pendingScrollLine = null
                        pendingScrollCharOffset = 0
                        listState.scrollToItem(start + targetIdx)
                    } else if (
                        textWindow != null &&
                        !listState.isScrollInProgress &&
                        kotlin.math.abs(listState.firstVisibleItemIndex - start - targetIdx) > 1
                    ) {
                        listState.scrollToItem(start + targetIdx)
                    }
                }

                LaunchedEffect(controller, blocks, textWindow) {
                    controller.jumpToLine = { line, charOffset, onlyIfOffscreen ->
                        pendingScrollProgression = null
                        if (textWindow != null && !textWindow.coversProgressionTarget(line)) {
                            pendingScrollLine = line
                            pendingScrollCharOffset = charOffset
                            scrollAnchor.line = line
                            scrollAnchor.charOffset = charOffset
                            onRequestWindowForLine?.invoke(line)
                        } else {
                            pendingScrollLine = null
                            pendingScrollCharOffset = 0
                            val targetIdx =
                                resolveTextBlockIndexForAnchor(blocks, line, charOffset, blockCharacterOffsets)
                            val alreadyVisible =
                                onlyIfOffscreen &&
                                    listState.layoutInfo.visibleItemsInfo.any { it.index == start + targetIdx }
                            if (!alreadyVisible) {
                                scrollAnchor.line = line
                                scrollAnchor.charOffset = charOffset
                                scope.launch { listState.scrollToItem(start + targetIdx) }
                            }
                        }
                    }
                    controller.jumpToProgression = { prog ->
                        val clamped = prog.coerceIn(0.0, 1.0)
                        if (textWindow != null) {
                            pendingScrollLine = null
                            pendingScrollCharOffset = 0
                            pendingScrollProgression = clamped
                        } else {
                            pendingScrollLine = null
                            pendingScrollCharOffset = 0
                            pendingScrollProgression = null
                            val targetIdx =
                                continuousProgressionBlockIndex(clamped, blocks, 1, blockCharacterOffsets)
                            val targetBlock = blocks.getOrNull(targetIdx)
                            scrollAnchor.line = targetBlock?.lineIndex ?: scrollAnchor.line
                            scrollAnchor.charOffset = blockCharacterOffsets.getOrElse(targetIdx) { 0 }
                            scope.launch {
                                if (clamped >= 1.0) {
                                    listState.scrollToDocumentEnd(start + blocks.lastIndex)
                                } else {
                                    listState.scrollToItem(start + targetIdx)
                                }
                            }
                        }
                    }
                    controller.stepPage = { delta ->
                        val target =
                            (listState.firstVisibleItemIndex + delta * 6).coerceIn(
                                start,
                                start + blocks.lastIndex.coerceAtLeast(0),
                            )
                        scope.launch {
                            if (settings.animatePageTurns) {
                                listState.animateScrollToItem(target)
                            } else {
                                listState.scrollToItem(target)
                            }
                        }
                    }
                    controller.scrollByPx = { deltaPx -> listState.dispatchRawDelta(deltaPx) }
                    controller.canScrollForward = { listState.canScrollForward || textWindow?.hasMoreAfter == true }
                }

                LaunchedEffect(listState, blocks, textWindow) {
                    var lastEmittedDocEnd = false
                    var lastProgPermille = -1
                    snapshotFlow {
                        // A short final window may be bottom-aligned with a reserved
                        // row above it. Only real rows belong in navigation and progress.
                        val first = listState.firstVisibleItemIndex.coerceAtLeast(start)
                        val scrolling = listState.isScrollInProgress
                        val rawOffset = if (first == listState.firstVisibleItemIndex) listState.firstVisibleItemScrollOffset else 0
                        val visibleItems = if (scrolling) null else listState.layoutInfo.visibleItemsInfo
                        val itemSize = visibleItems?.firstOrNull { it.index == first }?.size ?: 0
                        val lastIdx = (visibleItems?.lastOrNull()?.index ?: first) - start
                        ContinuousListSnapshot(
                            firstVisibleItemIndex = first - start,
                            lastVisibleItemIndex = lastIdx,
                            firstVisibleItemScrollOffset = if (scrolling) 0 else rawOffset,
                            firstVisibleItemSize = itemSize,
                            canScrollForward = listState.canScrollForward,
                            canScrollBackward = first > start || rawOffset > 0,
                            isScrollInProgress = scrolling,
                        )
                    }.distinctUntilChanged()
                        .collect { snapshot ->
                            val idx = snapshot.firstVisibleItemIndex
                            val block = blocks.getOrNull(idx) ?: return@collect
                            scrollAnchor.line = block.lineIndex
                            scrollAnchor.charOffset = blockCharacterOffsets.getOrElse(idx) { 0 }
                            if (textWindow != null) {
                                val shiftDir =
                                    resolveWindowShiftDirection(
                                        currentIndex = idx,
                                        itemCount = blocks.size,
                                        prefetchMargin = WINDOW_PREFETCH_BLOCKS,
                                        hasMoreBefore = textWindow.hasMoreBefore,
                                        hasMoreAfter = textWindow.hasMoreAfter,
                                    )
                                if (shiftDir != 0) {
                                    onRequestWindowShift?.invoke(shiftDir, block.lineIndex)
                                }
                            }
                            val reachedDocumentEnd =
                                continuousScrollReachedDocumentEnd(
                                    textWindow,
                                    snapshot.canScrollForward,
                                    snapshot.canScrollBackward,
                                )
                            val nowMs = android.os.SystemClock.uptimeMillis()
                            if (!locatorGate.shouldEmit(nowMs, snapshot.isScrollInProgress, reachedDocumentEnd)) return@collect
                            val localProg =
                                if (textWindow != null && textWindow.totalLines > 1) {
                                    (block.lineIndex.toDouble() / (textWindow.totalLines - 1)).coerceIn(0.0, 1.0)
                                } else {
                                    continuousListLocalProgression(
                                        idx,
                                        snapshot.firstVisibleItemScrollOffset,
                                        snapshot.firstVisibleItemSize,
                                        blocks.size,
                                    )
                                }
                            val totalProg = continuousWindowProgression(localProg, textWindow, reachedDocumentEnd)
                            val headingTitle =
                                resolveFooterChapterTitle(
                                    lineIndex = block.lineIndex,
                                    tocLineEntries = continuousTocLineEntries,
                                    headings = analyzedBook.headings,
                                )
                            if (footerState.chapter != headingTitle) {
                                footerState.chapter = headingTitle
                            }
                            val chapterProg =
                                resolveLineChapterProgression(
                                    lineIndex = block.lineIndex,
                                    tocLineEntries = continuousTocLineEntries,
                                    headings = analyzedBook.headings,
                                    totalLines = textWindow?.totalLines ?: ((blocks.lastOrNull()?.lineIndex ?: 0) + 1),
                                    reachedDocumentEnd = reachedDocumentEnd,
                                    fallbackProgression = totalProg,
                                )
                            val progPermille = (totalProg * 1000.0).toInt()
                            if (!snapshot.isScrollInProgress || progPermille != lastProgPermille ||
                                reachedDocumentEnd != lastEmittedDocEnd
                            ) {
                                lastProgPermille = progPermille
                                footerState.progression = totalProg
                                footerState.chapterProgression = chapterProg
                                footerState.anchorLine = block.lineIndex
                            }
                            lastEmittedDocEnd = reachedDocumentEnd
                            // Defer ViewModel state mutations until scroll settles (or document end)
                            // so ReaderScreen / TextBookReaderView never recompose mid-fling.
                            if (!snapshot.isScrollInProgress || reachedDocumentEnd) {
                                val endBlock = blocks.getOrNull(snapshot.lastVisibleItemIndex) ?: block
                                latestOnVisibleRange?.invoke(block.lineIndex, endBlock.lineIndex)
                                onLocatorChanged(
                                    buildLocatorForBlock(
                                        href = "line:${block.lineIndex}",
                                        mimeType = format.mimeType,
                                        title = headingTitle.ifBlank { null },
                                        progression = block.progression,
                                        totalProgression = totalProg,
                                        position = blockCharacterOffsets.getOrElse(idx) { 0 }.takeIf { it > 0 },
                                        firstBlock = block,
                                        localUtf16Offset = (block as? TextBlock.Paragraph)?.lineOffset ?: 0,
                                        contextBlocks = blocks,
                                    ),
                                )
                            }
                        }
                }

                Column(
                    modifier = Modifier.fillMaxSize(),
                ) {
                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        ReaderSelectionHost(
                            surfaceColor = toolbarChrome.surface,
                            inkColor = toolbarChrome.ink,
                            borderColor = toolbarChrome.border,
                            accentColor = toolbarChrome.accent,
                            enabled = !focusModeEnabled,
                            dismissSelection = dismissSelection,
                            pinnedExternalAppIds = settings.pinnedExternalDictionaryAppIds,
                            externalAppsConfigured = settings.externalDictionaryAppsConfigured,
                            externalAppPlacements = settings.externalDictionaryAppPlacements,
                            isSelectionHighlighted = { selected ->
                                val visibleBlocks =
                                    listState.layoutInfo.visibleItemsInfo.mapNotNull { info -> blocks.getOrNull(info.index - start) }
                                val line = resolveLineForSelection(selected, visibleBlocks.ifEmpty { blocks })
                                hasMatchingAnnotation(selected, line, latestAnnotations) {
                                    it == AnnotationKind.HIGHLIGHT || it == AnnotationKind.HIGHLIGHT_UNDERLINE
                                }
                            },
                            isSelectionUnderlined = { selected ->
                                val visibleBlocks =
                                    listState.layoutInfo.visibleItemsInfo.mapNotNull { info -> blocks.getOrNull(info.index - start) }
                                val line = resolveLineForSelection(selected, visibleBlocks.ifEmpty { blocks })
                                hasMatchingAnnotation(selected, line, latestAnnotations) {
                                    it == AnnotationKind.UNDERLINE || it == AnnotationKind.HIGHLIGHT_UNDERLINE
                                }
                            },
                            onToolbarVisibleChanged = { visible -> isSelectionToolbarVisible = visible },
                            onDefine = { selected -> latestOnSelectionLookup(selected) },
                            onHighlight = { selected ->
                                val visibleBlocks =
                                    listState.layoutInfo.visibleItemsInfo.mapNotNull { info -> blocks.getOrNull(info.index - start) }
                                val line = resolveLineForSelection(selected, visibleBlocks.ifEmpty { blocks })
                                latestOnAddAnnotation?.invoke(AnnotationKind.HIGHLIGHT, line, selected)
                            },
                            onUnderline = { selected ->
                                val visibleBlocks =
                                    listState.layoutInfo.visibleItemsInfo.mapNotNull { info -> blocks.getOrNull(info.index - start) }
                                val line = resolveLineForSelection(selected, visibleBlocks.ifEmpty { blocks })
                                latestOnAddAnnotation?.invoke(AnnotationKind.UNDERLINE, line, selected)
                            },
                            onNote = { selected ->
                                val visibleBlocks =
                                    listState.layoutInfo.visibleItemsInfo.mapNotNull { info -> blocks.getOrNull(info.index - start) }
                                val line = resolveLineForSelection(selected, visibleBlocks.ifEmpty { blocks })
                                latestOnOpenNote?.invoke(line, selected)
                            },
                            onReplacePhrase = latestOnReplacePhrase,
                            onMarkAsChapter =
                                latestOnMarkAsChapter?.let { cb ->
                                    { selected ->
                                        val visibleBlocks =
                                            listState.layoutInfo.visibleItemsInfo.mapNotNull { info ->
                                                blocks.getOrNull(info.index - start)
                                            }
                                        val line = resolveLineForSelection(selected, visibleBlocks.ifEmpty { blocks })
                                        cb(line, selected)
                                    }
                                },
                        ) {
                            val insetPadding = readerInsets.asPaddingValues()
                            val layoutDirection = LocalLayoutDirection.current
                            LazyColumn(
                                state = listState,
                                modifier =
                                    Modifier
                                        .fillMaxSize()
                                        .nestedScroll(textureScrollConnection)
                                        .nestedScroll(startBoundary)
                                        .loadedTextSemantics(listState, start, blocks, blockCharacterOffsets, startBoundary, scope),
                                contentPadding =
                                    PaddingValues(
                                        start =
                                            settings.sanitizedHorizontalMarginDp.dp + insetPadding.calculateStartPadding(layoutDirection),
                                        end = settings.sanitizedHorizontalMarginDp.dp + insetPadding.calculateEndPadding(layoutDirection),
                                        top = settings.sanitizedVerticalMarginDp.dp + insetPadding.calculateTopPadding(),
                                        bottom =
                                            settings.sanitizedVerticalMarginDp.dp +
                                                insetPadding.calculateBottomPadding() +
                                                if (isTtsPlayerActive && !focusModeEnabled) MINI_PLAYER_RESERVE_HEIGHT_DP.dp else 0.dp,
                                    ),
                                verticalArrangement = Arrangement.spacedBy(paragraphGapDp.dp),
                            ) {
                                reserveContinuousPrefix(start)
                                itemsIndexed(
                                    blocks,
                                    key = { index, block ->
                                        if (textWindow ==
                                            null
                                        ) {
                                            block.index
                                        } else {
                                            continuousBlockKey(block.lineIndex, blockCharacterOffsets[index])
                                        }
                                    },
                                    contentType = { _, block -> block::class },
                                ) { index, block ->
                                    SingleBlockView(
                                        block = block,
                                        format = format,
                                        bodyStyle = bodyStyle,
                                        textColor = palette.textColor,
                                        accentColor = accentColor,
                                        codeBg = codeBg,
                                        baseFontSizeSp = baseFontSizeSp,
                                        headingBold = settings.headingBold,
                                        wrapCodeBlocks = settings.wrapCodeBlocks,
                                        headingSizeScale = settings.sanitizedHeadingSizeScale,
                                        respectPublisherStyles = settings.publisherStyles,
                                        chapterTitleTopMarginLines = settings.sanitizedChapterTitleTopMarginLines,
                                        chapterTitleBottomMarginLines = settings.sanitizedChapterTitleBottomMarginLines,
                                        annotations = annotationsByLine[block.lineIndex].orEmpty(),
                                        highlightBgColor = highlightBgColor,
                                        chineseScriptMode = settings.chineseScriptMode,
                                        textReplacementRules = textReplacementRules,
                                        activeTtsSentence = activeTtsSentence,
                                        activeTtsWordStart = activeTtsWordStart,
                                        activeTtsWordEnd = activeTtsWordEnd,
                                        ttsHighlightBgColor = ttsHighlightBgColor,
                                        measurementKey = start + index,
                                        hitTargetKey = if (trackBlockTargets) "v_${start + index}" else "",
                                        blockHitTargets = if (trackBlockTargets) blockHitTargets else null,
                                        linkHitTargetKey = "v_${start + index}",
                                        linkHitTargets = linkHitTargets,
                                        imageHitTargetKey = "v_${start + index}",
                                        imageHitTargets = imageHitTargets,
                                        imageOpenGestures = settings.effectiveGestureConfig(settings.readingMode).imageOpenGestures,
                                        onLayoutMeasured = if (isLayoutDragging) ({ layoutGeometryVersion++ }) else null,
                                        isUsingNativeIrEngine = isUsingNativeIrEngine,
                                        irEmbeddedFonts = irEmbeddedFonts,
                                        irImageLoader = irImageLoader,
                                        irSvgRenderer = irSvgRenderer,
                                        irMathRenderer = irMathRenderer,
                                        onRequestImageZoom = { activeZoomedImage = it },
                                        inlinePinchController = inlinePinchController,
                                    )
                                }
                            }
                        }
                    }
                    if (settings.showFooterBar && !focusModeEnabled && !isTtsPlayerActive) {
                        ContinuousReaderFooter(
                            footerState = footerState,
                            settings = settings,
                            textWindow = textWindow,
                            blockCount = blocks.size,
                            textColor = palette.textColor,
                            modifier =
                                Modifier.padding(
                                    horizontal = settings.sanitizedHorizontalMarginDp.dp,
                                    vertical = 6.dp,
                                ),
                        )
                    }
                }
            }

            val activeGesture = settings.effectiveGestureConfig(settings.readingMode)
            val stripWidthDp = activeGesture.edgeStripWidthDp.dp
            val topGuardDp = activeGesture.topEdgeGuardDp.dp
            val leftAction = activeGesture.leftEdgeDrag
            if (leftAction != EdgeDragAction.NONE) {
                Box(
                    modifier =
                        Modifier
                            .align(Alignment.CenterStart)
                            .padding(top = topGuardDp)
                            .width(stripWidthDp)
                            .fillMaxHeight()
                            .pointerInput(leftAction) {
                                detectVerticalDragGestures { _, dragAmount ->
                                    val delta = computeEdgeDragDelta(dragAmount, size.height)
                                    val edgeHandler = latestOnEdgeDragDelta
                                    if (edgeHandler != null) {
                                        edgeHandler(leftAction, delta)
                                    } else if (leftAction == EdgeDragAction.BRIGHTNESS) {
                                        latestOnBrightnessDelta(delta)
                                    }
                                }
                            },
                )
            }
            val rightAction = activeGesture.rightEdgeDrag
            if (rightAction != EdgeDragAction.NONE) {
                Box(
                    modifier =
                        Modifier
                            .align(Alignment.CenterEnd)
                            .padding(top = topGuardDp)
                            .width(stripWidthDp)
                            .fillMaxHeight()
                            .pointerInput(rightAction) {
                                detectVerticalDragGestures { _, dragAmount ->
                                    val delta = computeEdgeDragDelta(dragAmount, size.height)
                                    val edgeHandler = latestOnEdgeDragDelta
                                    if (edgeHandler != null) {
                                        edgeHandler(rightAction, delta)
                                    } else if (rightAction == EdgeDragAction.BRIGHTNESS) {
                                        latestOnBrightnessDelta(delta)
                                    }
                                }
                            },
                )
            }
        }
        if (showPaginationStatusDialog) {
            val activeTitle =
                if (paginationLiveProgress.activeChapterIndex >= 0) {
                    analyzedBook.tocItems
                        .getOrNull(paginationLiveProgress.activeChapterIndex)
                        ?.title
                        .orEmpty()
                } else {
                    ""
                }
            com.linleon.reader.feature.reader.pagination.PaginationStatusDialog(
                progress = paginationLiveProgress,
                activeChapterTitle = activeTitle,
                onDismiss = { showPaginationStatusDialog = false },
            )
        }
        activeFootnotePreview?.let { active ->
            val localLeft = active.anchorRectInRoot.left - readerRootOrigin.x
            val localTop = active.anchorRectInRoot.top - readerRootOrigin.y
            val padPx = with(density) { 2.dp.toPx() }
            Box(
                modifier =
                    Modifier
                        .offset {
                            IntOffset(
                                x = (localLeft - padPx).roundToInt(),
                                y = (localTop - padPx * 0.5f).roundToInt(),
                            )
                        }.size(
                            width = with(density) { (active.anchorRectInRoot.width + padPx * 2f).coerceAtLeast(8f).toDp() },
                            height = with(density) { (active.anchorRectInRoot.height + padPx).coerceAtLeast(8f).toDp() },
                        ).background(
                            color = toolbarChrome.accent.copy(alpha = if (palette.isDark) 0.34f else 0.24f),
                            shape = RoundedCornerShape(4.dp),
                        ),
            )
            val anchorRectInWindow =
                active.anchorRectInRoot.translate(readerWindowOrigin - readerRootOrigin)
            FootnotePreviewPopup(
                preview = active.preview,
                anchorRectInWindow = anchorRectInWindow,
                format = format,
                bodyStyle = bodyStyle,
                textColor = palette.textColor,
                accentColor = palette.textColor.copy(alpha = 0.72f),
                codeBg = palette.textColor.copy(alpha = 0.08f),
                chromeSurface = toolbarChrome.surface,
                chromeBorder = toolbarChrome.border,
                chromeAccent = toolbarChrome.accent,
                baseFontSizeSp = baseFontSizeSp,
                headingBold = settings.headingBold,
                wrapCodeBlocks = settings.wrapCodeBlocks,
                headingSizeScale = settings.sanitizedHeadingSizeScale,
                respectPublisherStyles = settings.publisherStyles,
                chineseScriptMode = settings.chineseScriptMode,
                textReplacementRules = textReplacementRules,
                isUsingNativeIrEngine = isUsingNativeIrEngine,
                irEmbeddedFonts = irEmbeddedFonts,
                irImageLoader = irImageLoader,
                irSvgRenderer = irSvgRenderer,
                irMathRenderer = irMathRenderer,
                onDismiss = { activeFootnotePreview = null },
                onGoTo = {
                    val targetLine = active.preview.targetLineIndex
                    activeFootnotePreview = null
                    latestOnBeforeInternalJump?.invoke()
                    controller.goToLine(targetLine)
                },
            )
        }
        inlinePinchController.session?.let { pinchSession ->
            InlinePinchOverlay(
                session = pinchSession,
                readerRootOrigin = readerRootOrigin,
                readerRootSize = readerRootSize,
                controller = inlinePinchController,
                onExpandToViewer = { zoomed -> activeZoomedImage = zoomed },
            )
        }
        activeZoomedImage?.let { zoomed ->
            IrImageZoomDialog(
                active = zoomed,
                irOriginalImageLoader = irOriginalImageLoader,
                onFirstFrameRendered = { inlinePinchController.clearAll() },
                onDismiss = {
                    inlinePinchController.clearAll()
                    activeZoomedImage = null
                },
            )
        }
    }
}

private data class ActiveFootnotePreview(
    val preview: IrFootnotePreview,
    val anchorRectInRoot: Rect,
)

private data class ActiveZoomedImage(
    val resourcePath: String,
    val caption: String,
    val previewBitmap: Bitmap?,
)

private const val INLINE_PINCH_EXPAND_MIN_SCALE = 1.12f
private const val INLINE_PINCH_SHRINK_CANCEL_DELTA = -0.008f
private const val IMAGE_VIEWER_DISMISS_MIN_SCALE = 0.90f
private const val IMAGE_VIEWER_DISMISS_ZOOM_DELTA = -0.015f
private const val IMAGE_VIEWER_DISMISS_VELOCITY_PX_PER_SEC = 900f

internal data class InlinePinchTargetTransform(
    val scale: Float,
    val offset: Offset,
)

internal fun shouldExpandInlinePinch(
    scale: Float,
    lastPinchDelta: Float,
): Boolean {
    if (scale < INLINE_PINCH_EXPAND_MIN_SCALE) return false
    if (lastPinchDelta < INLINE_PINCH_SHRINK_CANCEL_DELTA) return false
    return true
}

internal fun shouldDismissImageViewer(
    scale: Float,
    lastZoomDelta: Float,
    verticalDragPx: Float,
    verticalVelocityPxPerSec: Float,
    dismissDistancePx: Float,
): Boolean {
    if (scale < IMAGE_VIEWER_DISMISS_MIN_SCALE) return true
    if (scale <= 1.02f && lastZoomDelta < IMAGE_VIEWER_DISMISS_ZOOM_DELTA) return true
    if (scale <= 1.02f && dismissDistancePx > 0f) {
        val absDrag = abs(verticalDragPx)
        val absVel = abs(verticalVelocityPxPerSec)
        if (absDrag >= dismissDistancePx) return true
        if (absDrag >= dismissDistancePx * 0.35f && absVel >= IMAGE_VIEWER_DISMISS_VELOCITY_PX_PER_SEC) return true
    }
    return false
}

internal fun inlinePinchTargetTransform(
    sourceRectInContainer: Rect,
    containerSize: IntSize,
    bitmapWidth: Int,
    bitmapHeight: Int,
): InlinePinchTargetTransform {
    if (
        sourceRectInContainer.width <= 0f ||
        sourceRectInContainer.height <= 0f ||
        containerSize.width <= 0 ||
        containerSize.height <= 0
    ) {
        return InlinePinchTargetTransform(scale = 1f, offset = Offset.Zero)
    }
    val targetScale =
        if (bitmapWidth > 0 && bitmapHeight > 0) {
            val inlineFit =
                minOf(
                    sourceRectInContainer.width / bitmapWidth.toFloat(),
                    sourceRectInContainer.height / bitmapHeight.toFloat(),
                )
            val fullFit =
                minOf(
                    containerSize.width.toFloat() / bitmapWidth.toFloat(),
                    containerSize.height.toFloat() / bitmapHeight.toFloat(),
                )
            if (inlineFit > 0f) (fullFit / inlineFit).coerceAtLeast(1f) else 1f
        } else {
            minOf(
                containerSize.width.toFloat() / sourceRectInContainer.width,
                containerSize.height.toFloat() / sourceRectInContainer.height,
            ).coerceAtLeast(1f)
        }
    val targetOffset =
        Offset(
            x = containerSize.width * 0.5f - sourceRectInContainer.center.x,
            y = containerSize.height * 0.5f - sourceRectInContainer.center.y,
        )
    return InlinePinchTargetTransform(scale = targetScale, offset = targetOffset)
}

private enum class InlinePinchSettleMode {
    NONE,
    EXPAND_TO_VIEWER,
    RETURN_TO_INLINE,
}

private data class InlinePinchSession(
    val key: String,
    val resourcePath: String,
    val caption: String,
    val previewBitmap: Bitmap,
    val sourceBoundsInRoot: Rect,
    val scale: Float = 1f,
    val offset: Offset = Offset.Zero,
    val lastPinchDelta: Float = 0f,
    val settleMode: InlinePinchSettleMode = InlinePinchSettleMode.NONE,
)

@Stable
private class InlineImagePinchController {
    var session by mutableStateOf<InlinePinchSession?>(null)
        private set

    fun isHidden(key: String): Boolean = session?.key == key

    fun start(
        key: String,
        resourcePath: String,
        caption: String,
        previewBitmap: Bitmap,
        boundsInRoot: Rect,
        initialScale: Float,
        initialOffset: Offset,
        initialDelta: Float,
    ) {
        session =
            InlinePinchSession(
                key = key,
                resourcePath = resourcePath,
                caption = caption,
                previewBitmap = previewBitmap,
                sourceBoundsInRoot = boundsInRoot,
                scale = initialScale.coerceIn(0.85f, 4.5f),
                offset = initialOffset,
                lastPinchDelta = initialDelta,
                settleMode = InlinePinchSettleMode.NONE,
            )
    }

    fun update(
        key: String,
        zoomChange: Float,
        panChange: Offset,
    ) {
        val current = session ?: return
        if (current.key != key || current.settleMode != InlinePinchSettleMode.NONE) return
        val nextScale =
            if (zoomChange.isFinite() && zoomChange > 0f) {
                (current.scale * zoomChange).coerceIn(0.85f, 4.5f)
            } else {
                current.scale
            }
        val delta = if (zoomChange.isFinite() && zoomChange > 0f) zoomChange - 1f else 0f
        val nextDelta =
            if (abs(delta) > 0.003f) {
                current.lastPinchDelta * 0.5f + delta * 0.5f
            } else {
                current.lastPinchDelta
            }
        session =
            current.copy(
                scale = nextScale,
                offset = current.offset + panChange,
                lastPinchDelta = nextDelta,
            )
    }

    fun finish(key: String) {
        val current = session ?: return
        if (current.key != key || current.settleMode != InlinePinchSettleMode.NONE) return
        val mode =
            if (shouldExpandInlinePinch(current.scale, current.lastPinchDelta)) {
                InlinePinchSettleMode.EXPAND_TO_VIEWER
            } else {
                InlinePinchSettleMode.RETURN_TO_INLINE
            }
        session = current.copy(settleMode = mode)
    }

    fun cancel(key: String) {
        val current = session ?: return
        if (current.key != key || current.settleMode != InlinePinchSettleMode.NONE) return
        session = current.copy(settleMode = InlinePinchSettleMode.RETURN_TO_INLINE)
    }

    fun clear(key: String) {
        if (session?.key == key) {
            session = null
        }
    }

    fun clearAll() {
        session = null
    }
}

@Composable
private fun InlinePinchOverlay(
    session: InlinePinchSession,
    readerRootOrigin: Offset,
    readerRootSize: IntSize,
    controller: InlineImagePinchController,
    onExpandToViewer: (ActiveZoomedImage) -> Unit,
) {
    val density = LocalDensity.current
    val localRect = session.sourceBoundsInRoot.translate(-readerRootOrigin)
    val liveScrimAlpha = ((session.scale - 1f) / 1.15f).coerceIn(0f, 0.94f)
    val animScale = remember(session.key) { Animatable(session.scale) }
    val animOffsetX = remember(session.key) { Animatable(session.offset.x) }
    val animOffsetY = remember(session.key) { Animatable(session.offset.y) }
    val animScrimAlpha = remember(session.key) { Animatable(liveScrimAlpha) }
    var isAnimatingSettle by remember(session.key) { mutableStateOf(false) }
    val latestOnExpandToViewer by rememberUpdatedState(onExpandToViewer)

    LaunchedEffect(session.key, session.settleMode) {
        if (session.settleMode == InlinePinchSettleMode.NONE) {
            isAnimatingSettle = false
            return@LaunchedEffect
        }
        animScale.snapTo(session.scale)
        animOffsetX.snapTo(session.offset.x)
        animOffsetY.snapTo(session.offset.y)
        animScrimAlpha.snapTo(liveScrimAlpha)
        isAnimatingSettle = true
        when (session.settleMode) {
            InlinePinchSettleMode.EXPAND_TO_VIEWER -> {
                val target =
                    inlinePinchTargetTransform(
                        sourceRectInContainer = localRect,
                        containerSize = readerRootSize,
                        bitmapWidth = session.previewBitmap.width,
                        bitmapHeight = session.previewBitmap.height,
                    )
                val animSpec = tween<Float>(durationMillis = 210, easing = FastOutSlowInEasing)
                coroutineScope {
                    launch { animScale.animateTo(target.scale, animSpec) }
                    launch { animOffsetX.animateTo(target.offset.x, animSpec) }
                    launch { animOffsetY.animateTo(target.offset.y, animSpec) }
                    launch { animScrimAlpha.animateTo(0.94f, animSpec) }
                }
                latestOnExpandToViewer(
                    ActiveZoomedImage(
                        resourcePath = session.resourcePath,
                        caption = session.caption,
                        previewBitmap = session.previewBitmap,
                    ),
                )
            }
            InlinePinchSettleMode.RETURN_TO_INLINE -> {
                val springSpec =
                    spring<Float>(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMediumLow,
                    )
                coroutineScope {
                    launch { animScale.animateTo(1f, springSpec) }
                    launch { animOffsetX.animateTo(0f, springSpec) }
                    launch { animOffsetY.animateTo(0f, springSpec) }
                    launch { animScrimAlpha.animateTo(0f, springSpec) }
                }
                controller.clear(session.key)
            }
            InlinePinchSettleMode.NONE -> Unit
        }
    }

    val displayScale = if (isAnimatingSettle) animScale.value else session.scale
    val displayOffsetX = if (isAnimatingSettle) animOffsetX.value else session.offset.x
    val displayOffsetY = if (isAnimatingSettle) animOffsetY.value else session.offset.y
    val displayScrimAlpha = if (isAnimatingSettle) animScrimAlpha.value else liveScrimAlpha
    val widthDp = with(density) { localRect.width.toDp() }
    val heightDp = with(density) { localRect.height.toDp() }

    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .zIndex(20f)
                .background(Color.Black.copy(alpha = displayScrimAlpha)),
    ) {
        Image(
            bitmap = session.previewBitmap.asImageBitmap(),
            contentDescription = session.caption.ifBlank { null },
            contentScale = ContentScale.Fit,
            modifier =
                Modifier
                    .offset {
                        IntOffset(
                            x = localRect.left.roundToInt(),
                            y = localRect.top.roundToInt(),
                        )
                    }.size(width = widthDp, height = heightDp)
                    .graphicsLayer(
                        scaleX = displayScale,
                        scaleY = displayScale,
                        translationX = displayOffsetX,
                        translationY = displayOffsetY,
                    ),
        )
    }
}

@Composable
internal fun ImageViewerCloseButton(
    onDismiss: () -> Unit,
    useLiquidGlass: Boolean,
    lensBackdrop: QuietGlassLensBackdropState,
    modifier: Modifier = Modifier,
) {
    val contentDesc = stringResource(com.linleon.reader.core.ui.R.string.reader_close_zoom_cd)
    val glassPolicy = LocalQuietGlassRuntimePolicy.current
    val useGlassBackdrop = useLiquidGlass && (glassPolicy?.allowLiveRefraction != false)
    Box(
        modifier =
            modifier
                .zIndex(2f)
                .size(48.dp)
                .clip(CircleShape)
                .clickable(onClick = onDismiss),
        contentAlignment = Alignment.Center,
    ) {
        if (useGlassBackdrop) {
            Box(
                modifier =
                    Modifier
                        .size(44.dp)
                        .quietLiquidGlassLensBackdropPanel(
                            backdrop = lensBackdrop,
                            shape = CircleShape,
                            surfaceColor = Color(0xFF1C1C1E),
                            isDark = true,
                            shadowRadius = 10.dp,
                        ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Lucide.X,
                    contentDescription = contentDesc,
                    tint = Color.White,
                    modifier = Modifier.size(20.dp),
                )
            }
        } else {
            Box(
                modifier =
                    Modifier
                        .size(44.dp)
                        .shadow(
                            elevation = 8.dp,
                            shape = CircleShape,
                            ambientColor = Color.Black,
                            spotColor = Color.Black,
                        ).clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.56f))
                        .border(BorderStroke(1.dp, Color.White.copy(alpha = 0.24f)), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Lucide.X,
                    contentDescription = contentDesc,
                    tint = Color.White,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun IrImageZoomDialog(
    active: ActiveZoomedImage,
    irOriginalImageLoader: (suspend (String) -> Bitmap?)?,
    onDismiss: () -> Unit,
    onFirstFrameRendered: (() -> Unit)? = null,
) {
    var fullResBitmap by remember(active.resourcePath) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(active.resourcePath, irOriginalImageLoader) {
        fullResBitmap = irOriginalImageLoader?.invoke(active.resourcePath)
    }
    val displayBitmap = fullResBitmap ?: active.previewBitmap
    val scale = remember(active.resourcePath) { Animatable(1f) }
    val offsetX = remember(active.resourcePath) { Animatable(0f) }
    val offsetY = remember(active.resourcePath) { Animatable(0f) }
    var isDismissing by remember(active.resourcePath) { mutableStateOf(false) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    val scope = rememberCoroutineScope()
    val latestOnDismiss by rememberUpdatedState(onDismiss)
    val latestOnFirstFrameRendered by rememberUpdatedState(onFirstFrameRendered)
    val useLiquidGlass = LocalQuietGlassLiquid.current
    val lensBackdrop = rememberQuietGlassLensBackdrop()

    val dismissDistancePx = (containerSize.height * 0.16f).coerceIn(140f, 320f)
    val zoomScrimFactor = ((scale.value - 0.55f) / 0.45f).coerceIn(0f, 1f)
    val dragScrimFactor =
        if (scale.value <= 1.02f) {
            1f - (abs(offsetY.value) / (dismissDistancePx * 2.2f)).coerceIn(0f, 1f) * 0.85f
        } else {
            1f
        }
    val dragScaleFactor =
        if (scale.value <= 1.02f && containerSize.height > 0) {
            (1f - abs(offsetY.value) / (containerSize.height * 2.6f)).coerceIn(0.80f, 1f)
        } else {
            1f
        }
    val effectiveScale = if (scale.value <= 1.02f) scale.value * dragScaleFactor else scale.value
    val scrimAlpha = (0.94f * minOf(zoomScrimFactor, dragScrimFactor)).coerceIn(0f, 0.94f)
    val chromeAlpha = ((scrimAlpha / 0.94f - 0.3f) / 0.7f).coerceIn(0f, 1f)

    // material-schema-ignore: fullscreen-lightbox
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        val dialogWindow = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect {
            dialogWindow?.setWindowAnimations(0)
            dialogWindow?.setDimAmount(0f)
        }
        LaunchedEffect(active.resourcePath, containerSize) {
            if (containerSize.width > 0 && containerSize.height > 0) {
                withFrameNanos {}
                withFrameNanos {}
                latestOnFirstFrameRendered?.invoke()
            }
        }
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .captureQuietGlassLensBackdrop(lensBackdrop, enabled = useLiquidGlass)
                        .background(Color.Black.copy(alpha = scrimAlpha))
                        .onSizeChanged { containerSize = it }
                        .pointerInput(active.resourcePath) {
                            detectTapGestures(
                                onDoubleTap = {
                                    if (isDismissing) return@detectTapGestures
                                    val animSpec = tween<Float>(durationMillis = 200, easing = FastOutSlowInEasing)
                                    if (scale.value > 1.05f) {
                                        scope.launch {
                                            coroutineScope {
                                                launch { scale.animateTo(1f, animSpec) }
                                                launch { offsetX.animateTo(0f, animSpec) }
                                                launch { offsetY.animateTo(0f, animSpec) }
                                            }
                                        }
                                    } else {
                                        scope.launch {
                                            scale.animateTo(2.5f, animSpec)
                                        }
                                    }
                                },
                            )
                        }.pointerInput(active.resourcePath) {
                            awaitEachGesture {
                                if (isDismissing) {
                                    awaitFirstDown(requireUnconsumed = false)
                                    return@awaitEachGesture
                                }
                                val down = awaitFirstDown(requireUnconsumed = false)
                                scope.launch {
                                    scale.stop()
                                    offsetX.stop()
                                    offsetY.stop()
                                }
                                val touchSlop = viewConfiguration.touchSlop
                                val velocityTracker = VelocityTracker()
                                var lastZoomDelta = 0f
                                var totalDx = 0f
                                var totalDy = 0f
                                var isVerticalDismissDrag = false
                                var didTransform = false
                                var wasMultiTouch = false
                                velocityTracker.addPosition(down.uptimeMillis, down.position)

                                while (true) {
                                    val event = awaitPointerEvent()
                                    val pressed = event.changes.filter { it.pressed }
                                    if (pressed.isEmpty()) break
                                    if (pressed.size >= 2) {
                                        wasMultiTouch = true
                                        isVerticalDismissDrag = false
                                        val zoomChange = event.calculateZoom()
                                        val panChange = event.calculatePan()
                                        if (zoomChange.isFinite() && zoomChange > 0f) {
                                            val delta = zoomChange - 1f
                                            if (abs(delta) > 0.003f) {
                                                lastZoomDelta = lastZoomDelta * 0.5f + delta * 0.5f
                                            }
                                            val nextScale = (scale.value * zoomChange).coerceIn(0.55f, 6f)
                                            didTransform = true
                                            val nextX: Float
                                            val nextY: Float
                                            if (nextScale <= 1.01f) {
                                                nextX = 0f
                                                nextY = 0f
                                            } else {
                                                val maxX = (containerSize.width * (nextScale - 1f)) * 0.5f
                                                val maxY = (containerSize.height * (nextScale - 1f)) * 0.5f
                                                nextX = (offsetX.value + panChange.x).coerceIn(-maxX, maxX)
                                                nextY = (offsetY.value + panChange.y).coerceIn(-maxY, maxY)
                                            }
                                            scope.launch {
                                                scale.snapTo(nextScale)
                                                offsetX.snapTo(nextX)
                                                offsetY.snapTo(nextY)
                                            }
                                        }
                                        event.changes.forEach { it.consume() }
                                    } else if (!wasMultiTouch) {
                                        val change = pressed.first()
                                        val delta = change.position - change.previousPosition
                                        if (scale.value > 1.02f) {
                                            if (delta != Offset.Zero) {
                                                didTransform = true
                                                val maxX = (containerSize.width * (scale.value - 1f)) * 0.5f
                                                val maxY = (containerSize.height * (scale.value - 1f)) * 0.5f
                                                val nextX = (offsetX.value + delta.x).coerceIn(-maxX, maxX)
                                                val nextY = (offsetY.value + delta.y).coerceIn(-maxY, maxY)
                                                scope.launch {
                                                    offsetX.snapTo(nextX)
                                                    offsetY.snapTo(nextY)
                                                }
                                                change.consume()
                                            }
                                        } else {
                                            totalDx += delta.x
                                            totalDy += delta.y
                                            if (
                                                !isVerticalDismissDrag &&
                                                abs(totalDy) > touchSlop &&
                                                abs(totalDy) >= abs(totalDx) * 0.8f
                                            ) {
                                                isVerticalDismissDrag = true
                                                didTransform = true
                                            }
                                            if (isVerticalDismissDrag) {
                                                velocityTracker.addPosition(change.uptimeMillis, change.position)
                                                val nextX = offsetX.value + delta.x * 0.25f
                                                val nextY = offsetY.value + delta.y
                                                scope.launch {
                                                    offsetX.snapTo(nextX)
                                                    offsetY.snapTo(nextY)
                                                }
                                                change.consume()
                                            }
                                        }
                                    } else {
                                        event.changes.forEach { it.consume() }
                                    }
                                }

                                if (didTransform && !isDismissing) {
                                    val velocityY =
                                        if (isVerticalDismissDrag) {
                                            velocityTracker.calculateVelocity().y
                                        } else {
                                            0f
                                        }
                                    val currentDismissDistancePx =
                                        (containerSize.height * 0.16f).coerceIn(140f, 320f)
                                    val shouldClose =
                                        shouldDismissImageViewer(
                                            scale = scale.value,
                                            lastZoomDelta = lastZoomDelta,
                                            verticalDragPx = if (isVerticalDismissDrag) offsetY.value else 0f,
                                            verticalVelocityPxPerSec = velocityY,
                                            dismissDistancePx = currentDismissDistancePx,
                                        )
                                    if (shouldClose) {
                                        isDismissing = true
                                        val exitSpec = tween<Float>(durationMillis = 150, easing = FastOutSlowInEasing)
                                        val dragDirection = if (offsetY.value < 0f) -1f else 1f
                                        val targetExitY =
                                            if (isVerticalDismissDrag) {
                                                dragDirection * (containerSize.height.coerceAtLeast(600) * 0.45f)
                                            } else {
                                                offsetY.value
                                            }
                                        scope.launch {
                                            coroutineScope {
                                                if (isVerticalDismissDrag) {
                                                    launch { offsetY.animateTo(targetExitY, exitSpec) }
                                                } else {
                                                    launch { scale.animateTo(0.55f, exitSpec) }
                                                }
                                            }
                                            latestOnDismiss()
                                        }
                                    } else if (scale.value < 1f || isVerticalDismissDrag) {
                                        val springSpec =
                                            spring<Float>(
                                                dampingRatio = Spring.DampingRatioNoBouncy,
                                                stiffness = Spring.StiffnessMedium,
                                            )
                                        scope.launch {
                                            coroutineScope {
                                                launch { scale.animateTo(1f, springSpec) }
                                                launch { offsetX.animateTo(0f, springSpec) }
                                                launch { offsetY.animateTo(0f, springSpec) }
                                            }
                                        }
                                    }
                                }
                            }
                        },
                contentAlignment = Alignment.Center,
            ) {
                if (displayBitmap != null) {
                    Image(
                        bitmap = displayBitmap.asImageBitmap(),
                        contentDescription =
                            active.caption.ifBlank {
                                stringResource(com.linleon.reader.core.ui.R.string.reader_zoomed_image_cd)
                            },
                        contentScale = ContentScale.Fit,
                        modifier =
                            Modifier
                                .fillMaxSize()
                                .graphicsLayer(
                                    scaleX = effectiveScale,
                                    scaleY = effectiveScale,
                                    translationX = offsetX.value,
                                    translationY = offsetY.value,
                                ),
                    )
                }
            }
            ImageViewerCloseButton(
                onDismiss = onDismiss,
                useLiquidGlass = useLiquidGlass,
                lensBackdrop = lensBackdrop,
                modifier =
                    Modifier
                        .align(Alignment.TopEnd)
                        .windowInsetsPadding(WindowInsets.statusBarsIgnoringVisibility.union(WindowInsets.displayCutout))
                        .padding(12.dp)
                        .graphicsLayer { alpha = chromeAlpha },
            )
            if (active.caption.isNotBlank() && scale.value <= 1.05f && chromeAlpha > 0.02f) {
                Text(
                    text = active.caption,
                    color = Color.White.copy(alpha = 0.88f * chromeAlpha),
                    style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.Center,
                    modifier =
                        Modifier
                            .align(Alignment.BottomCenter)
                            .windowInsetsPadding(WindowInsets.navigationBars)
                            .padding(horizontal = 24.dp, vertical = 16.dp),
                )
            }
        }
    }
}

private class FootnotePopupPositionProvider(
    private val anchorRectInWindow: Rect,
    private val gapPx: Float,
    private val topMarginPx: Float,
    private val sideMarginPx: Float,
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val centerX = (anchorRectInWindow.left + anchorRectInWindow.right) / 2f
        val maxX = (windowSize.width - popupContentSize.width - sideMarginPx).coerceAtLeast(sideMarginPx)
        val x = (centerX - popupContentSize.width / 2f).coerceIn(sideMarginPx, maxX).roundToInt()
        val aboveY = anchorRectInWindow.top - popupContentSize.height - gapPx
        val y =
            if (aboveY >= topMarginPx) {
                aboveY
            } else {
                val belowY = anchorRectInWindow.bottom + gapPx
                val maxY = (windowSize.height - popupContentSize.height - sideMarginPx).coerceAtLeast(topMarginPx)
                belowY.coerceIn(topMarginPx, maxY)
            }.roundToInt()
        return IntOffset(x, y)
    }
}

@Composable
private fun FootnotePreviewPopup(
    preview: IrFootnotePreview,
    anchorRectInWindow: Rect,
    format: BookFormat,
    bodyStyle: TextStyle,
    textColor: Color,
    accentColor: Color,
    codeBg: Color,
    chromeSurface: Color,
    chromeBorder: Color,
    chromeAccent: Color,
    baseFontSizeSp: Float,
    headingBold: Boolean,
    wrapCodeBlocks: Boolean = false,
    headingSizeScale: Float,
    respectPublisherStyles: Boolean = true,
    chineseScriptMode: com.linleon.reader.model.ChineseScriptMode,
    textReplacementRules: List<com.linleon.reader.model.TextReplacementRule> = emptyList(),
    isUsingNativeIrEngine: Boolean,
    irEmbeddedFonts: Map<String, FontFamily> = emptyMap(),
    irImageLoader: (suspend (String) -> Bitmap?)?,
    irSvgRenderer: (suspend (String, Int, Int) -> Bitmap?)?,
    irMathRenderer: (suspend (String, IrMathFormat, Boolean, Float, Int, Int) -> Bitmap?)?,
    onDismiss: () -> Unit,
    onGoTo: () -> Unit,
) {
    val density = LocalDensity.current
    val glassEnabled = LocalQuietGlassEnabled.current
    val isDark = LocalReaderIsDark.current
    val positionProvider =
        remember(anchorRectInWindow, density) {
            FootnotePopupPositionProvider(
                anchorRectInWindow = anchorRectInWindow,
                gapPx = with(density) { 10.dp.toPx() },
                topMarginPx = with(density) { 24.dp.toPx() },
                sideMarginPx = with(density) { 12.dp.toPx() },
            )
        }
    Popup(
        popupPositionProvider = positionProvider,
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true),
    ) {
        Box(
            modifier =
                Modifier
                    .widthIn(min = 180.dp, max = 320.dp)
                    .quietGlassBackground(
                        color = chromeSurface,
                        isDark = isDark,
                        shape = RoundedCornerShape(14.dp),
                        enabled = glassEnabled,
                        border = BorderStroke(1.dp, chromeBorder),
                        shadowElevation = 10.dp,
                    ),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp)
                            .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val previewFontSizeSp = (baseFontSizeSp * 0.90f).coerceAtLeast(13f)
                    val previewStyle =
                        bodyStyle.copy(
                            color = textColor,
                            fontSize = previewFontSizeSp.sp,
                            lineHeight = (previewFontSizeSp * 1.42f).sp,
                            textAlign = TextAlign.Start,
                        )
                    preview.blocks.forEach { block ->
                        SingleBlockView(
                            block = block,
                            format = format,
                            bodyStyle = previewStyle,
                            textColor = textColor,
                            accentColor = accentColor,
                            codeBg = codeBg,
                            baseFontSizeSp = previewFontSizeSp,
                            headingBold = headingBold,
                            wrapCodeBlocks = wrapCodeBlocks,
                            headingSizeScale = headingSizeScale,
                            respectPublisherStyles = respectPublisherStyles,
                            chineseScriptMode = chineseScriptMode,
                            textReplacementRules = textReplacementRules,
                            isUsingNativeIrEngine = isUsingNativeIrEngine,
                            irEmbeddedFonts = irEmbeddedFonts,
                            irImageLoader = irImageLoader,
                            irSvgRenderer = irSvgRenderer,
                            irMathRenderer = irMathRenderer,
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text =
                            androidx.compose.ui.res
                                .stringResource(com.linleon.reader.core.ui.R.string.reader_footnote_go_to),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                        color = chromeAccent,
                        modifier =
                            Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .clickable(onClick = onGoTo)
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }
        }
    }
}

private class ScrollAnchorRef(
    var line: Int,
    var charOffset: Int,
)

@Stable
private class ContinuousFooterState(
    initialChapter: String = "",
    initialProgression: Double = 0.0,
    initialChapterProgression: Double = initialProgression,
    initialAnchorLine: Int = 0,
) {
    var chapter by mutableStateOf(initialChapter)
    var progression by mutableDoubleStateOf(initialProgression)
    var chapterProgression by mutableDoubleStateOf(initialChapterProgression)
    var anchorLine by mutableIntStateOf(initialAnchorLine)
}

@Composable
private fun ContinuousReaderFooter(
    footerState: ContinuousFooterState,
    settings: ReaderSettings,
    textWindow: TextBookWindow?,
    blockCount: Int,
    textColor: Color,
    modifier: Modifier = Modifier,
) {
    val batteryPercent = rememberBatteryPercent(settings.showFooterBattery)
    val clockLabel = rememberFormattedClock(settings.footerTimeFormat)
    val currentProg = footerState.progression
    val scrollPageLabel =
        if (textWindow != null) {
            val estTotalPages =
                if (textWindow.totalLines <= 1) {
                    val windowBytes =
                        (textWindow.endByteOffset - textWindow.startByteOffset).coerceAtLeast(1L)
                    ceil(textWindow.fileSizeBytes.toDouble() / windowBytes * blockCount)
                        .toInt()
                        .coerceAtLeast(1)
                } else {
                    (textWindow.totalLines / 28).coerceAtLeast(1)
                }
            val estCurrentPage =
                ((currentProg * estTotalPages).toInt() + 1).coerceIn(1, estTotalPages)
            "$estCurrentPage / $estTotalPages"
        } else {
            "L${footerState.anchorLine + 1}"
        }
    val chapterProg = footerState.chapterProgression
    val showAnyProgress = settings.showFooterProgress || settings.showFooterChapterProgress
    val metricProg = if (settings.showFooterChapterProgress) chapterProg else currentProg
    val showAnyBar = settings.showFooterProgressBar || settings.showFooterChapterProgressBar
    val barProg = if (settings.showFooterChapterProgressBar) chapterProg else currentProg
    val rightLabel =
        buildFooterMetricText(
            showProgress = showAnyProgress,
            showPageNumber = settings.showFooterPageNumber,
            progression = metricProg,
            pageOrLineLabel = scrollPageLabel,
            clockLabel = clockLabel,
        )
    ReaderFooterBar(
        chapterTitle = if (settings.showFooterChapter) footerState.chapter else "",
        rightLabel = rightLabel,
        batteryPercent = batteryPercent,
        textColor = textColor,
        showProgressBar = showAnyBar,
        showSeparator = settings.showFooterSeparator,
        progression = barProg,
        modifier = modifier,
    )
}

@Composable
private fun ReaderFooterBar(
    chapterTitle: String,
    rightLabel: String,
    batteryPercent: Int?,
    textColor: Color,
    showProgressBar: Boolean,
    showSeparator: Boolean,
    progression: Double,
    modifier: Modifier = Modifier,
    pageIndexIndicator: PageIndexIndicator = PageIndexIndicator.NONE,
    pageIndexProgress: Float = 0f,
    onPageIndexClick: (() -> Unit)? = null,
) {
    if (chapterTitle.isBlank() && rightLabel.isBlank() && batteryPercent == null && !showProgressBar && !showSeparator) {
        return
    }
    val subtleColor = remember(textColor) { textColor.copy(alpha = 0.55f) }
    val trackColor = remember(textColor) { textColor.copy(alpha = 0.14f) }
    val fillColor = remember(textColor) { textColor.copy(alpha = 0.45f) }
    val separatorColor = remember(textColor) { textColor.copy(alpha = 0.16f) }
    Column(
        modifier = modifier.fillMaxWidth().padding(top = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (showSeparator) {
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(0.75.dp)
                        .background(separatorColor),
            )
        }
        if (showProgressBar) {
            val fraction = progression.toFloat().coerceIn(0f, 1f)
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .background(trackColor, RoundedCornerShape(999.dp)),
            ) {
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth(fraction.coerceAtLeast(0.005f))
                            .background(fillColor, RoundedCornerShape(999.dp))
                            .padding(vertical = 1.dp),
                )
            }
        }
        if (chapterTitle.isNotBlank() || rightLabel.isNotBlank() || batteryPercent != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = chapterTitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = subtleColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (rightLabel.isNotBlank() || batteryPercent != null || pageIndexIndicator != PageIndexIndicator.NONE) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        if (pageIndexIndicator == PageIndexIndicator.CIRCULAR_PROGRESS) {
                            Box(
                                modifier =
                                    Modifier
                                        .clip(CircleShape)
                                        .then(
                                            if (onPageIndexClick != null) {
                                                Modifier.clickable(onClick = onPageIndexClick)
                                            } else {
                                                Modifier
                                            },
                                        ).padding(horizontal = 4.dp, vertical = 2.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                CircularProgressIndicator(
                                    progress = { pageIndexProgress.coerceIn(0.05f, 1f) },
                                    modifier = Modifier.size(12.dp),
                                    strokeWidth = 1.6.dp,
                                    color = fillColor,
                                    trackColor = trackColor,
                                )
                            }
                        }
                        if (batteryPercent != null) {
                            BatteryLevelIcon(percent = batteryPercent, tint = subtleColor)
                        }
                        if (rightLabel.isNotBlank()) {
                            Text(
                                text = rightLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = subtleColor,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun buildFooterMetricText(
    showProgress: Boolean,
    showPageNumber: Boolean,
    progression: Double,
    pageOrLineLabel: String,
    clockLabel: String = "",
): String =
    buildList {
        if (showPageNumber && pageOrLineLabel.isNotBlank()) {
            add(pageOrLineLabel)
        }
        if (showProgress) {
            add("%.1f%%".format((progression * 100.0).coerceIn(0.0, 100.0)))
        }
        if (clockLabel.isNotBlank()) {
            add(clockLabel)
        }
    }.joinToString(" · ")

@Composable
internal fun ListContinuationBlockView(
    block: TextBlock,
    format: BookFormat,
    bodyStyle: TextStyle,
    textColor: Color,
    accentColor: Color,
    codeBg: Color,
    baseFontSizeSp: Float,
    headingBold: Boolean,
    headingSizeScale: Float,
    isUsingNativeIrEngine: Boolean,
    pagedMediaHeightPx: Float? = null,
    blockSlice: BlockLineSlice? = null,
    repeatedTableHeaderRows: List<List<TextTableCell>> = emptyList(),
) {
    SingleBlockView(
        block = block,
        format = format,
        bodyStyle = bodyStyle,
        textColor = textColor,
        accentColor = accentColor,
        codeBg = codeBg,
        baseFontSizeSp = baseFontSizeSp,
        headingBold = headingBold,
        headingSizeScale = headingSizeScale,
        isUsingNativeIrEngine = isUsingNativeIrEngine,
        pagedMediaHeightPx = pagedMediaHeightPx,
        blockSlice = blockSlice,
        repeatedTableHeaderRows = repeatedTableHeaderRows,
    )
}

@Composable
private fun SingleBlockView(
    block: TextBlock,
    format: BookFormat,
    bodyStyle: TextStyle,
    textColor: Color,
    accentColor: Color,
    codeBg: Color,
    baseFontSizeSp: Float,
    headingBold: Boolean,
    wrapCodeBlocks: Boolean = false,
    headingSizeScale: Float,
    respectPublisherStyles: Boolean = true,
    chapterTitleTopMarginLines: Float = ReaderSettings.DEFAULT_CHAPTER_TITLE_TOP_MARGIN_LINES,
    chapterTitleBottomMarginLines: Float = ReaderSettings.DEFAULT_CHAPTER_TITLE_BOTTOM_MARGIN_LINES,
    annotations: List<TextInlineAnnotation> = emptyList(),
    highlightBgColor: Color = Color(0x55F2C94C),
    chineseScriptMode: com.linleon.reader.model.ChineseScriptMode = com.linleon.reader.model.ChineseScriptMode.ORIGINAL,
    textReplacementRules: List<com.linleon.reader.model.TextReplacementRule> = emptyList(),
    activeTtsSentence: TtsSentence? = null,
    activeTtsWordStart: Int? = null,
    activeTtsWordEnd: Int? = null,
    ttsHighlightBgColor: Color = Color(0x443B6EA5),
    hitTargetKey: String = "",
    blockHitTargets: MutableMap<String, BlockTextHitTarget>? = null,
    linkHitTargetKey: String = "",
    linkHitTargets: MutableMap<String, BlockTextHitTarget>? = null,
    imageHitTargetKey: String = "",
    imageHitTargets: MutableMap<String, ImageBlockHitTarget>? = null,
    imageOpenGestures: Set<ImageOpenGesture> = ReaderGestureConfig.DEFAULT_IMAGE_OPEN_GESTURES,
    onLayoutMeasured: (() -> Unit)? = null,
    measurementKey: Int = block.index,
    isUsingNativeIrEngine: Boolean = false,
    irEmbeddedFonts: Map<String, FontFamily> = emptyMap(),
    irImageLoader: (suspend (String) -> Bitmap?)? = null,
    irSvgRenderer: (suspend (String, Int, Int) -> Bitmap?)? = null,
    irMathRenderer: (suspend (String, IrMathFormat, Boolean, Float, Int, Int) -> Bitmap?)? = null,
    onRequestImageZoom: ((ActiveZoomedImage) -> Unit)? = null,
    inlinePinchController: InlineImagePinchController? = null,
    maxImageHeightDp: Dp = MAX_IMAGE_HEIGHT_DP.dp,
    pagedMediaHeightPx: Float? = null,
    blockSlice: BlockLineSlice? = null,
    repeatedTableHeaderRows: List<List<TextTableCell>> = emptyList(),
    tableCellSpans: Map<Pair<Int, Int>, TableCellSpan> = emptyMap(),
) {
    val trackHitTarget = hitTargetKey.isNotEmpty() && blockHitTargets != null
    val hasLinks =
        block.blockSpans().any { !it.linkHref.isNullOrBlank() || (it.internalChapterIndex ?: -1) >= 0 } ||
            (format == BookFormat.MARKDOWN && !isUsingNativeIrEngine)
    val trackLinkTarget = linkHitTargetKey.isNotEmpty() && linkHitTargets != null && hasLinks
    val trackAnyTarget = trackHitTarget || trackLinkTarget
    if (
        blockSlice == null &&
        block is TextBlock.Paragraph &&
        block.typography == null &&
        block.layoutGroup == null &&
        !trackAnyTarget &&
        annotations.isEmpty() &&
        activeTtsSentence == null &&
        chineseScriptMode == com.linleon.reader.model.ChineseScriptMode.ORIGINAL &&
        textReplacementRules.isEmpty() &&
        block.spans.isEmpty() &&
        (format != BookFormat.MARKDOWN || isUsingNativeIrEngine)
    ) {
        val style =
            if (!respectPublisherStyles) {
                bodyStyle
            } else {
                when (block.align) {
                    IrTextAlign.INHERIT -> bodyStyle
                    IrTextAlign.JUSTIFY -> bodyStyle.copy(textAlign = TextAlign.Justify)
                    IrTextAlign.CENTER -> bodyStyle.copy(textAlign = TextAlign.Center)
                    IrTextAlign.END -> bodyStyle.copy(textAlign = TextAlign.End)
                    IrTextAlign.START -> bodyStyle.copy(textAlign = TextAlign.Start)
                }
            }
        Text(
            text = block.text,
            style = style,
            modifier = Modifier.fillMaxWidth(),
        )
        return
    }
    var highlightLayout by remember(measurementKey) { mutableStateOf<TextLayoutResult?>(null) }
    val measurementRef = remember(measurementKey) { BlockMeasurementRef() }
    val latestOnLayoutMeasured by rememberUpdatedState(onLayoutMeasured)
    if (trackHitTarget) {
        DisposableEffect(hitTargetKey, blockHitTargets) {
            val layout = measurementRef.layout
            if (layout != null) {
                blockHitTargets[hitTargetKey] =
                    BlockTextHitTarget(
                        lineIndex = block.lineIndex,
                        text = measurementRef.plainText,
                        originInRoot = measurementRef.origin,
                        layoutResult = layout,
                        annotated = measurementRef.annotated,
                        lineRange = measurementRef.lineRange,
                    )
                latestOnLayoutMeasured?.invoke()
            }
            onDispose {
                if (blockHitTargets.remove(hitTargetKey) != null) {
                    latestOnLayoutMeasured?.invoke()
                }
            }
        }
    }
    if (trackLinkTarget) {
        DisposableEffect(linkHitTargetKey, linkHitTargets) {
            val layout = measurementRef.layout
            if (layout != null) {
                linkHitTargets[linkHitTargetKey] =
                    BlockTextHitTarget(
                        lineIndex = block.lineIndex,
                        text = measurementRef.plainText,
                        originInRoot = measurementRef.origin,
                        layoutResult = layout,
                        annotated = measurementRef.annotated,
                        lineRange = measurementRef.lineRange,
                    )
            }
            onDispose {
                linkHitTargets.remove(linkHitTargetKey)
            }
        }
    }

    fun updateHitTarget(
        plainText: String,
        layout: TextLayoutResult? = measurementRef.layout,
        origin: Offset = measurementRef.origin,
        annotated: AnnotatedString? = measurementRef.annotated,
        lineRange: IntRange? = null,
    ) {
        measurementRef.plainText = plainText
        if (layout != null) measurementRef.layout = layout
        measurementRef.origin = origin
        if (annotated != null) measurementRef.annotated = annotated
        measurementRef.lineRange = lineRange
        val resolvedLayout = layout ?: measurementRef.layout
        if (resolvedLayout != null) {
            val target =
                BlockTextHitTarget(
                    lineIndex = block.lineIndex,
                    text = plainText,
                    originInRoot = origin,
                    layoutResult = resolvedLayout,
                    annotated = measurementRef.annotated,
                    lineRange = lineRange,
                )
            if (trackHitTarget) {
                blockHitTargets[hitTargetKey] = target
                latestOnLayoutMeasured?.invoke()
            }
            if (trackLinkTarget) {
                linkHitTargets[linkHitTargetKey] = target
            }
        }
    }
    LayoutGroupContainer(
        group = block.layoutGroupOrNull(),
        accentColor = accentColor,
        baseFontSizeSp = baseFontSizeSp,
        isDark = LocalReaderIsDark.current,
        respectPublisherStyles = respectPublisherStyles,
    ) {
        when (block) {
            is TextBlock.Heading -> {
                val scale = headingScaleForLevel(block.level, headingSizeScale)
                val bodyLineHeightDp =
                    with(LocalDensity.current) {
                        val lh = bodyStyle.lineHeight
                        if (lh.isSp) lh.toDp() else (baseFontSizeSp * 1.5f).sp.toDp()
                    }
                val baseHeadingStyle =
                    bodyStyle.copy(
                        color = textColor,
                        fontSize = (baseFontSizeSp * scale).sp,
                        fontWeight = if (headingBold) FontWeight.Bold else bodyStyle.fontWeight,
                        lineHeight = (baseFontSizeSp * scale * 1.28f).sp,
                    )
                val resolvedHeadingStyle =
                    applyTypographyToTextStyle(
                        baseHeadingStyle,
                        block.typography,
                        baseFontSizeSp,
                        respectPublisherStyles,
                        irEmbeddedFonts,
                    )
                RichInlineText(
                    text = block.text,
                    spans = block.spans,
                    style = resolvedHeadingStyle,
                    textColor = textColor,
                    accentColor = accentColor,
                    codeBg = codeBg,
                    baseFontSizeSp =
                        if (resolvedHeadingStyle.fontSize.isSp) {
                            resolvedHeadingStyle.fontSize.value
                        } else {
                            baseFontSizeSp * scale
                        },
                    allowMarkdownFallback = false,
                    chineseScriptMode = chineseScriptMode,
                    textReplacementRules = textReplacementRules,
                    lineIndex = block.lineIndex,
                    annotations = annotations,
                    highlightBgColor = highlightBgColor,
                    activeTtsSentence = activeTtsSentence,
                    activeTtsWordStart = activeTtsWordStart,
                    activeTtsWordEnd = activeTtsWordEnd,
                    ttsHighlightBgColor = ttsHighlightBgColor,
                    irMathRenderer = irMathRenderer,
                    irImageLoader = irImageLoader,
                    respectPublisherStyles = respectPublisherStyles,
                    irEmbeddedFonts = irEmbeddedFonts,
                    trackHitTarget = trackAnyTarget,
                    onHitTargetUpdate = { plain, layout, origin, annotated ->
                        updateHitTarget(
                            plain,
                            layout = layout,
                            origin = origin ?: measurementRef.origin,
                            annotated = annotated,
                        )
                    },
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(
                                top = bodyLineHeightDp * chapterTitleTopMarginLines,
                                bottom = bodyLineHeightDp * chapterTitleBottomMarginLines,
                            ).then(typographyMarginModifier(block.typography, baseFontSizeSp, respectPublisherStyles)),
                )
            }
            is TextBlock.Paragraph -> {
                if (
                    annotations.isEmpty() &&
                    activeTtsSentence == null &&
                    isStandaloneCodeParagraph(block)
                ) {
                    val codeText = block.text.trim('\n', '\r')
                    CodeBlockSurface(
                        code = codeText,
                        codeBg = codeBg,
                        textColor = textColor,
                        bodyStyle = bodyStyle,
                        baseFontSizeSp = baseFontSizeSp,
                        wrapCodeBlocks = wrapCodeBlocks,
                        blockSlice = blockSlice?.takeIf { it.isCodeLayout },
                        modifier =
                            Modifier.fillMaxWidth().then(
                                typographyMarginModifier(block.typography, baseFontSizeSp, respectPublisherStyles),
                            ),
                    )
                    return@LayoutGroupContainer
                }
                val paragraphAlign =
                    if (!respectPublisherStyles) {
                        bodyStyle.textAlign
                    } else {
                        when (block.align) {
                            IrTextAlign.CENTER -> TextAlign.Center
                            IrTextAlign.END -> TextAlign.End
                            IrTextAlign.START -> TextAlign.Start
                            IrTextAlign.JUSTIFY -> TextAlign.Justify
                            IrTextAlign.INHERIT -> bodyStyle.textAlign
                        }
                    }
                val isCaption = block.layoutGroup?.isCaption == true
                val captionAwareBase =
                    if (isCaption) {
                        bodyStyle.copy(
                            color = accentColor,
                            fontSize = (baseFontSizeSp * 0.85f).sp,
                            lineHeight = (baseFontSizeSp * 0.85f * 1.38f).sp,
                            textAlign = if (block.align == IrTextAlign.INHERIT) TextAlign.Center else paragraphAlign,
                        )
                    } else {
                        bodyStyle.copy(color = textColor, textAlign = paragraphAlign)
                    }
                val resolvedStyle =
                    applyTypographyToTextStyle(
                        captionAwareBase,
                        block.typography,
                        baseFontSizeSp,
                        respectPublisherStyles,
                        irEmbeddedFonts,
                    )
                val effectiveTextColor = if (isCaption) accentColor else textColor
                val hasUnderlineAnnotation =
                    annotations.any { it.kind == AnnotationKind.UNDERLINE || it.kind == AnnotationKind.HIGHLIGHT_UNDERLINE }
                val canUseParagraphSlice =
                    blockSlice != null &&
                        !blockSlice.isCodeLayout &&
                        !hasUnderlineAnnotation &&
                        !(format == BookFormat.MARKDOWN && !isUsingNativeIrEngine) &&
                        !hasInlineMediaSpans(block.spans, irMathRenderer, irImageLoader)
                if (canUseParagraphSlice && blockSlice != null) {
                    SlicedTextLayoutView(
                        slice = blockSlice,
                        textColor = effectiveTextColor,
                        lineIndex = block.lineIndex,
                        annotations = annotations,
                        highlightBgColor = highlightBgColor,
                        activeTtsSentence = activeTtsSentence,
                        activeTtsWordStart = activeTtsWordStart,
                        activeTtsWordEnd = activeTtsWordEnd,
                        ttsHighlightBgColor = ttsHighlightBgColor,
                        trackHitTarget = trackAnyTarget,
                        onHitTargetUpdate = { plain, layout, origin, annotated, lineRange ->
                            updateHitTarget(
                                plain,
                                layout = layout,
                                origin = origin ?: measurementRef.origin,
                                annotated = annotated,
                                lineRange = lineRange,
                            )
                        },
                        modifier =
                            Modifier.fillMaxWidth().then(
                                typographyMarginModifier(block.typography, baseFontSizeSp, respectPublisherStyles),
                            ),
                    )
                } else {
                    RichInlineText(
                        text = block.text,
                        spans = block.spans,
                        style = resolvedStyle,
                        textColor = effectiveTextColor,
                        accentColor = accentColor,
                        codeBg = codeBg,
                        baseFontSizeSp = if (resolvedStyle.fontSize.isSp) resolvedStyle.fontSize.value else baseFontSizeSp,
                        allowMarkdownFallback = format == BookFormat.MARKDOWN && !isUsingNativeIrEngine,
                        chineseScriptMode = chineseScriptMode,
                        textReplacementRules = textReplacementRules,
                        lineIndex = block.lineIndex,
                        annotations = annotations,
                        highlightBgColor = highlightBgColor,
                        activeTtsSentence = activeTtsSentence,
                        activeTtsWordStart = activeTtsWordStart,
                        activeTtsWordEnd = activeTtsWordEnd,
                        ttsHighlightBgColor = ttsHighlightBgColor,
                        irMathRenderer = irMathRenderer,
                        irImageLoader = irImageLoader,
                        respectPublisherStyles = respectPublisherStyles,
                        irEmbeddedFonts = irEmbeddedFonts,
                        continuesOnNextPage = block.continuesOnNextPage,
                        continuationPreview = block.continuationPreview,
                        maxDisplayLines = block.maxDisplayLines,
                        trackHitTarget = trackAnyTarget,
                        onHitTargetUpdate = { plain, layout, origin, annotated ->
                            updateHitTarget(
                                plain,
                                layout = layout,
                                origin = origin ?: measurementRef.origin,
                                annotated = annotated,
                            )
                        },
                        modifier =
                            Modifier.fillMaxWidth().then(
                                typographyMarginModifier(block.typography, baseFontSizeSp, respectPublisherStyles),
                            ),
                    )
                }
            }
            is TextBlock.ListItem -> {
                val resolvedListStyle =
                    applyTypographyToTextStyle(
                        bodyStyle.copy(color = textColor),
                        block.typography,
                        baseFontSizeSp,
                        respectPublisherStyles,
                        irEmbeddedFonts,
                    )
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(start = 10.dp)
                            .then(typographyMarginModifier(block.typography, baseFontSizeSp, respectPublisherStyles)),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = block.marker,
                        color = if (block.isContinuation) Color.Transparent else textColor,
                        style = resolvedListStyle,
                        modifier = if (block.isContinuation) Modifier.clearAndSetSemantics {} else Modifier,
                    )
                    val hasUnderlineAnnotation =
                        annotations.any { it.kind == AnnotationKind.UNDERLINE || it.kind == AnnotationKind.HIGHLIGHT_UNDERLINE }
                    val canUseListSlice =
                        blockSlice != null &&
                            !blockSlice.isCodeLayout &&
                            !hasUnderlineAnnotation &&
                            isUsingNativeIrEngine &&
                            !hasInlineMediaSpans(block.spans, irMathRenderer, irImageLoader)
                    if (canUseListSlice && blockSlice != null) {
                        SlicedTextLayoutView(
                            slice = blockSlice,
                            textColor = textColor,
                            lineIndex = block.lineIndex,
                            annotations = annotations,
                            highlightBgColor = highlightBgColor,
                            activeTtsSentence = activeTtsSentence,
                            activeTtsWordStart = activeTtsWordStart,
                            activeTtsWordEnd = activeTtsWordEnd,
                            ttsHighlightBgColor = ttsHighlightBgColor,
                            trackHitTarget = trackAnyTarget,
                            onHitTargetUpdate = { plain, layout, origin, annotated, lineRange ->
                                updateHitTarget(
                                    plain,
                                    layout = layout,
                                    origin = origin ?: measurementRef.origin,
                                    annotated = annotated,
                                    lineRange = lineRange,
                                )
                            },
                            modifier = Modifier.weight(1f),
                        )
                    } else {
                        RichInlineText(
                            text = block.text,
                            spans = block.spans,
                            style = resolvedListStyle,
                            textColor = textColor,
                            accentColor = accentColor,
                            codeBg = codeBg,
                            baseFontSizeSp = if (resolvedListStyle.fontSize.isSp) resolvedListStyle.fontSize.value else baseFontSizeSp,
                            allowMarkdownFallback = !isUsingNativeIrEngine,
                            chineseScriptMode = chineseScriptMode,
                            textReplacementRules = textReplacementRules,
                            lineIndex = block.lineIndex,
                            annotations = annotations,
                            highlightBgColor = highlightBgColor,
                            activeTtsSentence = activeTtsSentence,
                            ttsHighlightBgColor = ttsHighlightBgColor,
                            irMathRenderer = irMathRenderer,
                            irImageLoader = irImageLoader,
                            respectPublisherStyles = respectPublisherStyles,
                            irEmbeddedFonts = irEmbeddedFonts,
                            continuesOnNextPage = block.continuesOnNextPage,
                            continuationPreview = block.continuationPreview,
                            maxDisplayLines = block.maxDisplayLines,
                            trackHitTarget = trackAnyTarget,
                            onHitTargetUpdate = { plain, layout, origin, annotated ->
                                updateHitTarget(
                                    plain,
                                    layout = layout,
                                    origin = origin ?: measurementRef.origin,
                                    annotated = annotated,
                                )
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
            is TextBlock.CodeBlock -> {
                CodeBlockSurface(
                    code = block.code,
                    codeBg = codeBg,
                    textColor = textColor,
                    bodyStyle = bodyStyle,
                    baseFontSizeSp = baseFontSizeSp,
                    wrapCodeBlocks = wrapCodeBlocks,
                    blockSlice = blockSlice?.takeIf { it.isCodeLayout },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            is TextBlock.BlockQuote -> {
                val resolvedQuoteStyle =
                    applyTypographyToTextStyle(
                        bodyStyle.copy(fontStyle = FontStyle.Italic, color = accentColor),
                        block.typography,
                        baseFontSizeSp,
                        respectPublisherStyles,
                        irEmbeddedFonts,
                    )
                RichInlineText(
                    text = block.text,
                    spans = block.spans,
                    style = resolvedQuoteStyle,
                    textColor = accentColor,
                    accentColor = accentColor,
                    codeBg = codeBg,
                    baseFontSizeSp = if (resolvedQuoteStyle.fontSize.isSp) resolvedQuoteStyle.fontSize.value else baseFontSizeSp,
                    allowMarkdownFallback = format == BookFormat.MARKDOWN && !isUsingNativeIrEngine,
                    chineseScriptMode = chineseScriptMode,
                    textReplacementRules = textReplacementRules,
                    lineIndex = block.lineIndex,
                    annotations = annotations,
                    highlightBgColor = highlightBgColor,
                    activeTtsSentence = activeTtsSentence,
                    activeTtsWordStart = activeTtsWordStart,
                    activeTtsWordEnd = activeTtsWordEnd,
                    ttsHighlightBgColor = ttsHighlightBgColor,
                    irMathRenderer = irMathRenderer,
                    irImageLoader = irImageLoader,
                    respectPublisherStyles = respectPublisherStyles,
                    irEmbeddedFonts = irEmbeddedFonts,
                    trackHitTarget = trackAnyTarget,
                    onHitTargetUpdate = { plain, layout, origin, annotated ->
                        updateHitTarget(
                            plain,
                            layout = layout,
                            origin = origin ?: measurementRef.origin,
                            annotated = annotated,
                        )
                    },
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(start = 14.dp)
                            .then(typographyMarginModifier(block.typography, baseFontSizeSp, respectPublisherStyles)),
                )
            }
            is TextBlock.ThematicBreak -> {
                HorizontalDivider(
                    color = accentColor.copy(alpha = 0.35f),
                    modifier = Modifier.padding(vertical = 6.dp),
                )
            }
            is TextBlock.PageBreak -> {
                Spacer(modifier = Modifier.height(16.dp))
            }
            is TextBlock.Image -> {
                val cachedImageProvider = LocalCachedIrImageProvider.current
                val onPageMediaLoaded = LocalOnPageMediaLoaded.current
                var bitmap by remember(block.resourcePath, cachedImageProvider) {
                    mutableStateOf(cachedImageProvider?.invoke(block.resourcePath))
                }
                LaunchedEffect(block.resourcePath, irImageLoader, cachedImageProvider) {
                    val current = bitmap ?: cachedImageProvider?.invoke(block.resourcePath)
                    if (current != null) {
                        bitmap = current
                        // A previous page capture may still contain the placeholder.
                        onPageMediaLoaded?.invoke()
                        return@LaunchedEffect
                    }
                    val loaded = irImageLoader?.invoke(block.resourcePath)
                    if (loaded != null) {
                        bitmap = loaded
                        onPageMediaLoaded?.invoke()
                    }
                }
                val latestBitmap by rememberUpdatedState(bitmap)
                val latestOnRequestImageZoom by rememberUpdatedState(onRequestImageZoom)
                val latestImageOpenGestures by rememberUpdatedState(imageOpenGestures)
                val latestInlinePinchController by rememberUpdatedState(inlinePinchController)
                val haptic = LocalHapticFeedback.current
                val trackImageHitTarget = imageHitTargetKey.isNotEmpty() && imageHitTargets != null
                val pinchKey = imageHitTargetKey.ifEmpty { "${block.index}:${block.resourcePath}" }
                var imageBoundsInRoot by remember(pinchKey) { mutableStateOf<Rect?>(null) }
                val latestImageBoundsInRoot by rememberUpdatedState(imageBoundsInRoot)
                DisposableEffect(imageHitTargetKey, imageHitTargets, pinchKey, inlinePinchController) {
                    onDispose {
                        if (imageHitTargetKey.isNotEmpty()) {
                            imageHitTargets?.remove(imageHitTargetKey)
                        }
                        inlinePinchController?.cancel(pinchKey)
                    }
                }
                val enablePointerImageOpen =
                    onRequestImageZoom != null &&
                        (ImageOpenGesture.LONG_PRESS in imageOpenGestures || ImageOpenGesture.PINCH_ZOOM in imageOpenGestures)
                val imageGestureModifier =
                    if (enablePointerImageOpen) {
                        Modifier.pointerInput(block.resourcePath, pinchKey) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                val openMethods = latestImageOpenGestures
                                val allowLongPress = ImageOpenGesture.LONG_PRESS in openMethods
                                val allowPinchZoom = ImageOpenGesture.PINCH_ZOOM in openMethods
                                var cumulativeZoom = 1f
                                var cumulativePan = Offset.Zero
                                var triggered = false
                                var pinchActive = false
                                var longPressEligible = allowLongPress
                                val longPressTimeoutMs = viewConfiguration.longPressTimeoutMillis
                                val touchSlop = viewConfiguration.touchSlop
                                val downTimeMs = System.currentTimeMillis()
                                try {
                                    while (true) {
                                        val event =
                                            if (longPressEligible && !triggered) {
                                                val remainingMs =
                                                    (longPressTimeoutMs - (System.currentTimeMillis() - downTimeMs))
                                                        .coerceAtLeast(1L)
                                                withTimeoutOrNull(remainingMs) { awaitPointerEvent() }
                                            } else {
                                                awaitPointerEvent()
                                            }
                                        if (event == null) {
                                            if (!triggered && longPressEligible) {
                                                triggered = true
                                                longPressEligible = false
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                latestOnRequestImageZoom?.invoke(
                                                    ActiveZoomedImage(
                                                        resourcePath = block.resourcePath,
                                                        caption = block.caption.ifBlank { block.alt },
                                                        previewBitmap = latestBitmap,
                                                    ),
                                                )
                                            }
                                            continue
                                        }
                                        val pressedCount = event.changes.count { it.pressed }
                                        if (pressedCount == 0) {
                                            if (pinchActive) {
                                                pinchActive = false
                                                latestInlinePinchController?.finish(pinchKey)
                                            }
                                            break
                                        }
                                        if (pressedCount >= 2) {
                                            longPressEligible = false
                                            if (allowPinchZoom) {
                                                val zoomChange = event.calculateZoom()
                                                val panChange = event.calculatePan()
                                                event.changes.forEach { it.consume() }
                                                if (pinchActive) {
                                                    latestInlinePinchController?.update(
                                                        key = pinchKey,
                                                        zoomChange = zoomChange,
                                                        panChange = panChange,
                                                    )
                                                } else {
                                                    if (zoomChange > 0f && zoomChange.isFinite()) {
                                                        cumulativeZoom *= zoomChange
                                                    }
                                                    cumulativePan += panChange
                                                    val pinchMoved = abs(cumulativeZoom - 1f) > 0.03f
                                                    if (!triggered && pinchMoved) {
                                                        val bmp = latestBitmap
                                                        val bounds = latestImageBoundsInRoot
                                                        val pinchController = latestInlinePinchController
                                                        if (
                                                            bmp != null &&
                                                            bounds != null &&
                                                            bounds.width > 0f &&
                                                            bounds.height > 0f &&
                                                            pinchController != null
                                                        ) {
                                                            triggered = true
                                                            pinchActive = true
                                                            pinchController.start(
                                                                key = pinchKey,
                                                                resourcePath = block.resourcePath,
                                                                caption = block.caption.ifBlank { block.alt },
                                                                previewBitmap = bmp,
                                                                boundsInRoot = bounds,
                                                                initialScale = cumulativeZoom,
                                                                initialOffset = cumulativePan,
                                                                initialDelta = cumulativeZoom - 1f,
                                                            )
                                                        } else if (cumulativeZoom >= 1.10f) {
                                                            triggered = true
                                                            latestOnRequestImageZoom?.invoke(
                                                                ActiveZoomedImage(
                                                                    resourcePath = block.resourcePath,
                                                                    caption = block.caption.ifBlank { block.alt },
                                                                    previewBitmap = latestBitmap,
                                                                ),
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        } else if (pinchActive) {
                                            pinchActive = false
                                            latestInlinePinchController?.finish(pinchKey)
                                            event.changes.forEach { it.consume() }
                                        } else if (triggered) {
                                            event.changes.forEach { it.consume() }
                                        } else if (longPressEligible) {
                                            val change = event.changes.firstOrNull { it.id == down.id }
                                            if (change == null || !change.pressed || change.isConsumed) {
                                                longPressEligible = false
                                            } else if ((change.position - down.position).getDistance() > touchSlop) {
                                                longPressEligible = false
                                            }
                                        }
                                    }
                                } finally {
                                    if (pinchActive) {
                                        latestInlinePinchController?.finish(pinchKey)
                                    }
                                }
                            }
                        }
                    } else {
                        Modifier
                    }
                BoxWithConstraints(modifier = Modifier.fillMaxWidth().then(imageGestureModifier)) {
                    val availableWidthDp = maxWidth
                    val density = LocalDensity.current
                    val captionMeasurer = rememberTextMeasurer()
                    val captionStyle =
                        bodyStyle.copy(
                            fontSize = (baseFontSizeSp * 0.82f).sp,
                            color = accentColor,
                            textAlign = TextAlign.Center,
                        )
                    val pagedSize =
                        if (pagedMediaHeightPx != null) {
                            val captionHeight =
                                remember(captionMeasurer, block.visibleCaption, captionStyle, maxWidth) {
                                    measurePagedImageCaptionHeightPx(
                                        block.visibleCaption,
                                        captionMeasurer,
                                        captionStyle,
                                        with(density) { maxWidth.roundToPx() },
                                    )
                                }
                            resolvePagedMediaSizeDp(
                                block.widthPx,
                                block.heightPx,
                                block.sizeHint,
                                block.layoutGroup != null,
                                maxWidth,
                                baseFontSizeSp,
                                (
                                    pagedMediaHeightPx -
                                        if (respectPublisherStyles) {
                                            val (top, bottom) = publisherGroupVerticalInsetsDp(block.layoutGroup, baseFontSizeSp)
                                            (top + bottom) * density.density
                                        } else {
                                            0f
                                        }
                                ) / density.density,
                                captionHeight / density.density,
                            )
                        } else {
                            null
                        }
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        val bmp = bitmap
                        if (bmp != null) {
                            val effectiveMaxHeightDp = maxImageHeightDp.value.coerceIn(120f, MAX_IMAGE_HEIGHT_DP)
                            val targetSize =
                                resolveImageTargetSizeDp(
                                    sizeHint = block.sizeHint,
                                    hasActiveGroup = block.layoutGroup != null,
                                    intrinsicWidthPx = if (block.widthPx > 0) block.widthPx else bmp.width,
                                    intrinsicHeightPx = if (block.heightPx > 0) block.heightPx else bmp.height,
                                    availableWidthDp = availableWidthDp,
                                    baseFontSizeSp = baseFontSizeSp,
                                    maxHeightDp = effectiveMaxHeightDp,
                                )
                            val fallbackMaxHeightDp = minOf(DEFAULT_UNCONSTRAINED_IMAGE_MAX_HEIGHT_DP, effectiveMaxHeightDp).dp
                            val imgModifier =
                                when {
                                    pagedSize != null -> Modifier.width(pagedSize.widthDp).height(pagedSize.heightDp)
                                    targetSize.widthDp != null && targetSize.heightDp != null ->
                                        Modifier.width(targetSize.widthDp).height(targetSize.heightDp)
                                    targetSize.widthDp != null ->
                                        Modifier.width(targetSize.widthDp).heightIn(max = effectiveMaxHeightDp.dp)
                                    targetSize.heightDp != null ->
                                        Modifier.fillMaxWidth().height(targetSize.heightDp)
                                    else ->
                                        Modifier.fillMaxWidth().heightIn(max = fallbackMaxHeightDp)
                                }
                            val isHiddenForInlinePinch = inlinePinchController?.isHidden(pinchKey) == true
                            val boundsTrackModifier =
                                Modifier.onGloballyPositioned { coords ->
                                    val origin = coords.positionInRoot()
                                    val sz = coords.size
                                    if (sz.width > 0 && sz.height > 0) {
                                        val rect =
                                            Rect(
                                                left = origin.x,
                                                top = origin.y,
                                                right = origin.x + sz.width,
                                                bottom = origin.y + sz.height,
                                            )
                                        imageBoundsInRoot = rect
                                        if (trackImageHitTarget) {
                                            imageHitTargets[imageHitTargetKey] =
                                                ImageBlockHitTarget(
                                                    resourcePath = block.resourcePath,
                                                    caption = block.caption.ifBlank { block.alt },
                                                    previewBitmap = latestBitmap,
                                                    boundsInRoot = rect,
                                                )
                                        }
                                    }
                                }
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = block.alt.ifBlank { block.caption },
                                contentScale = ContentScale.Fit,
                                modifier =
                                    imgModifier
                                        .then(boundsTrackModifier)
                                        .graphicsLayer { alpha = if (isHiddenForInlinePinch) 0f else 1f },
                            )
                        } else if (pagedSize != null) {
                            Spacer(Modifier.width(pagedSize.widthDp).height(pagedSize.heightDp))
                        } else if (block.alt.isNotBlank()) {
                            Text(
                                text = "[${block.alt}]",
                                color = accentColor,
                                style = bodyStyle.copy(fontSize = (baseFontSizeSp * 0.85f).sp, color = accentColor),
                            )
                        }
                        if (block.visibleCaption.isNotBlank()) {
                            Text(
                                text = block.visibleCaption,
                                color = accentColor,
                                style =
                                    bodyStyle.copy(
                                        fontSize = (baseFontSizeSp * 0.82f).sp,
                                        color = accentColor,
                                        textAlign = TextAlign.Center,
                                    ),
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                    }
                }
            }
            is TextBlock.Table -> {
                val bodyRichRows =
                    remember(block.rows, block.richRows) {
                        if (block.richRows.isNotEmpty()) {
                            block.richRows
                        } else {
                            block.rows.map { row -> row.map { cell -> TextTableCell(text = cell) } }
                        }
                    }
                val repeatedCount = repeatedTableHeaderRows.size
                val richRows =
                    remember(repeatedTableHeaderRows, bodyRichRows) {
                        if (repeatedTableHeaderRows.isEmpty()) bodyRichRows else repeatedTableHeaderRows + bodyRichRows
                    }
                val grid =
                    remember(richRows, block.hasExplicitHeader, repeatedCount, tableCellSpans) {
                        buildTableGridLayout(
                            rows = richRows,
                            isHeaderAt = { sourceRow, cell ->
                                if (sourceRow < repeatedCount) {
                                    true
                                } else {
                                    isTableCellHeader(block, sourceRow - repeatedCount, bodyRichRows.size, cell)
                                }
                            },
                            spanOf = { sourceRow, sourceCol, cell ->
                                val key =
                                    if (sourceRow < repeatedCount) {
                                        (-1 - sourceRow) to sourceCol
                                    } else {
                                        (sourceRow - repeatedCount) to sourceCol
                                    }
                                tableCellSpans[key] ?: TableCellSpan(cell.colSpan, cell.rowSpan)
                            },
                        )
                    }
                val columnCount = grid.columnCount
                if (columnCount > 0) {
                    val scrollState = rememberScrollState()
                    val textMeasurer = rememberTextMeasurer()
                    val density = LocalDensity.current
                    val cellFontSizeSp = baseFontSizeSp * 0.88f
                    val cellStyle =
                        remember(bodyStyle, textColor, cellFontSizeSp) {
                            bodyStyle.copy(
                                color = textColor,
                                fontSize = cellFontSizeSp.sp,
                                lineHeight = (cellFontSizeSp * 1.38f).sp,
                                textAlign = TextAlign.Start,
                            )
                        }
                    val headerStyle =
                        remember(cellStyle) {
                            cellStyle.copy(fontWeight = FontWeight.SemiBold)
                        }
                    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                        val availableWidthDp = maxWidth
                        val (colWidthsDp, totalTableWidthDp) =
                            remember(
                                grid,
                                cellStyle,
                                headerStyle,
                                availableWidthDp,
                                chineseScriptMode,
                                textReplacementRules,
                                density,
                            ) {
                                val measured =
                                    resolveTableColumnWidthsFromNatural(
                                        grid = grid,
                                        naturalCellWidthPx = { placed ->
                                            val replaced =
                                                com.linleon.reader.model.TextReplacementEngine.apply(
                                                    placed.cell.text,
                                                    textReplacementRules,
                                                )
                                            val converted = ChineseScriptConverter.convert(replaced, chineseScriptMode)
                                            if (converted.isEmpty()) {
                                                0
                                            } else {
                                                textMeasurer
                                                    .measure(
                                                        text = converted,
                                                        style = if (placed.isHeader) headerStyle else cellStyle,
                                                        maxLines = 1,
                                                        softWrap = false,
                                                    ).size.width
                                            }
                                        },
                                        density = density.density,
                                        minColDp = 56f,
                                        maxColDp = 220f,
                                        cellPadHorizontalDp = 24f,
                                    ).map { it.dp }
                                val naturalTotalValue = measured.sumOf { it.value.toDouble() }.toFloat()
                                val availValue = availableWidthDp.value
                                if (naturalTotalValue > 0f && naturalTotalValue < availValue) {
                                    val scale = availValue / naturalTotalValue
                                    val scaled = measured.map { (it.value * scale).dp }
                                    scaled to availableWidthDp
                                } else {
                                    measured to naturalTotalValue.dp
                                }
                            }
                        val tableShape = RoundedCornerShape(6.dp)
                        val dividerColor = accentColor.copy(alpha = 0.18f)
                        Column(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .clip(tableShape)
                                    .border(1.dp, accentColor.copy(alpha = 0.25f), tableShape)
                                    .horizontalScroll(scrollState),
                        ) {
                            if (grid.hasSpans) {
                                val colWidthsPx =
                                    remember(colWidthsDp, density) {
                                        colWidthsDp.map { with(density) { it.toPx() }.roundToInt().coerceAtLeast(1) }
                                    }
                                val rowHeightsPx =
                                    remember(
                                        grid,
                                        colWidthsPx,
                                        cellStyle,
                                        headerStyle,
                                        chineseScriptMode,
                                        textReplacementRules,
                                        density,
                                    ) {
                                        val padH = with(density) { 20.dp.toPx() }
                                        val padV = with(density) { 14.dp.toPx() }
                                        val hPx = FloatArray(grid.rowCount) { padV }
                                        // Pass 1: single-row cells determine baseline row heights.
                                        for (placed in grid.cells) {
                                            val clampedRowSpan =
                                                placed.rowSpan.coerceAtMost(
                                                    (grid.rowCount - placed.gridRow).coerceAtLeast(1),
                                                )
                                            if (clampedRowSpan != 1) continue
                                            val endCol = (placed.gridCol + placed.colSpan).coerceAtMost(colWidthsPx.size)
                                            val spanW = (placed.gridCol until endCol).sumOf { colWidthsPx[it] }
                                            val innerW = (spanW - padH).roundToInt().coerceAtLeast(1)
                                            val replaced =
                                                com.linleon.reader.model.TextReplacementEngine.apply(
                                                    placed.cell.text,
                                                    textReplacementRules,
                                                )
                                            val converted = ChineseScriptConverter.convert(replaced, chineseScriptMode)
                                            val cellAlign =
                                                when (placed.cell.align) {
                                                    IrTextAlign.CENTER -> TextAlign.Center
                                                    IrTextAlign.END -> TextAlign.End
                                                    else -> TextAlign.Start
                                                }
                                            val style = (if (placed.isHeader) headerStyle else cellStyle).copy(textAlign = cellAlign)
                                            val textH =
                                                textMeasurer
                                                    .measure(
                                                        text = converted,
                                                        style = style,
                                                        constraints = Constraints(maxWidth = innerW),
                                                        softWrap = true,
                                                    ).size.height
                                                    .toFloat()
                                            val totalCellH = textH + padV
                                            if (totalCellH > hPx[placed.gridRow]) {
                                                hPx[placed.gridRow] = totalCellH
                                            }
                                        }
                                        // Pass 2: multi-row cells distribute height deficit evenly across spanned rows.
                                        for (placed in grid.cells) {
                                            val clampedRowSpan =
                                                placed.rowSpan.coerceAtMost(
                                                    (grid.rowCount - placed.gridRow).coerceAtLeast(1),
                                                )
                                            if (clampedRowSpan <= 1) continue
                                            val endCol = (placed.gridCol + placed.colSpan).coerceAtMost(colWidthsPx.size)
                                            val spanW = (placed.gridCol until endCol).sumOf { colWidthsPx[it] }
                                            val innerW = (spanW - padH).roundToInt().coerceAtLeast(1)
                                            val replaced =
                                                com.linleon.reader.model.TextReplacementEngine.apply(
                                                    placed.cell.text,
                                                    textReplacementRules,
                                                )
                                            val converted = ChineseScriptConverter.convert(replaced, chineseScriptMode)
                                            val cellAlign =
                                                when (placed.cell.align) {
                                                    IrTextAlign.CENTER -> TextAlign.Center
                                                    IrTextAlign.END -> TextAlign.End
                                                    else -> TextAlign.Start
                                                }
                                            val style = (if (placed.isHeader) headerStyle else cellStyle).copy(textAlign = cellAlign)
                                            val textH =
                                                textMeasurer
                                                    .measure(
                                                        text = converted,
                                                        style = style,
                                                        constraints = Constraints(maxWidth = innerW),
                                                        softWrap = true,
                                                    ).size.height
                                                    .toFloat()
                                            val totalCellH = textH + padV
                                            var currentSum = 0f
                                            for (r in placed.gridRow until placed.gridRow + clampedRowSpan) {
                                                currentSum += hPx[r]
                                            }
                                            val deficit = totalCellH - currentSum
                                            if (deficit > 0f) {
                                                val extra = deficit / clampedRowSpan
                                                for (r in placed.gridRow until placed.gridRow + clampedRowSpan) {
                                                    hPx[r] += extra
                                                }
                                            }
                                        }
                                        hPx.map { ceil(it).toInt().coerceAtLeast(1) }
                                    }
                                val colOffsetsPx =
                                    remember(colWidthsPx) {
                                        colWidthsPx.runningFold(0) { acc, w -> acc + w }
                                    }
                                val rowOffsetsPx =
                                    remember(rowHeightsPx) {
                                        rowHeightsPx.runningFold(0) { acc, h -> acc + h }
                                    }
                                Layout(
                                    modifier = Modifier.width(totalTableWidthDp),
                                    content = {
                                        for (placed in grid.cells) {
                                            val cell = placed.cell
                                            val cellAlign =
                                                when (cell.align) {
                                                    IrTextAlign.CENTER -> TextAlign.Center
                                                    IrTextAlign.END -> TextAlign.End
                                                    IrTextAlign.START, IrTextAlign.JUSTIFY, IrTextAlign.INHERIT -> TextAlign.Start
                                                }
                                            val resolvedCellStyle =
                                                (if (placed.isHeader) headerStyle else cellStyle).copy(textAlign = cellAlign)
                                            val cellHasLinks =
                                                cell.spans.any {
                                                    !it.linkHref.isNullOrBlank() || (it.internalChapterIndex ?: -1) >= 0
                                                }
                                            val cellLinkKey =
                                                if (trackLinkTarget && cellHasLinks) {
                                                    "${linkHitTargetKey}_r${placed.sourceRow}_c${placed.sourceCol}"
                                                } else {
                                                    ""
                                                }
                                            val cellMeasRef = remember(cellLinkKey) { BlockMeasurementRef() }
                                            if (cellLinkKey.isNotEmpty() && linkHitTargets != null) {
                                                DisposableEffect(cellLinkKey) {
                                                    onDispose { linkHitTargets.remove(cellLinkKey) }
                                                }
                                            }
                                            val clampedRowSpan =
                                                placed.rowSpan.coerceAtMost(
                                                    (grid.rowCount - placed.gridRow).coerceAtLeast(1),
                                                )
                                            val showBottomBorder = placed.gridRow + clampedRowSpan < grid.rowCount
                                            val showEndBorder = placed.gridCol + placed.colSpan < grid.columnCount
                                            Box(
                                                modifier =
                                                    Modifier
                                                        .then(if (placed.isHeader) Modifier.background(codeBg) else Modifier)
                                                        .drawBehind {
                                                            val stroke = 1.dp.toPx()
                                                            if (showBottomBorder) {
                                                                drawLine(
                                                                    color = dividerColor,
                                                                    start = Offset(0f, size.height - stroke / 2f),
                                                                    end = Offset(size.width, size.height - stroke / 2f),
                                                                    strokeWidth = stroke,
                                                                )
                                                            }
                                                            if (showEndBorder) {
                                                                drawLine(
                                                                    color = dividerColor,
                                                                    start = Offset(size.width - stroke / 2f, 0f),
                                                                    end = Offset(size.width - stroke / 2f, size.height),
                                                                    strokeWidth = stroke,
                                                                )
                                                            }
                                                        }.padding(horizontal = 10.dp, vertical = 7.dp),
                                            ) {
                                                RichInlineText(
                                                    text = cell.text,
                                                    spans = cell.spans,
                                                    style = resolvedCellStyle,
                                                    textColor = textColor,
                                                    accentColor = accentColor,
                                                    codeBg = codeBg,
                                                    baseFontSizeSp = cellFontSizeSp,
                                                    allowMarkdownFallback = format == BookFormat.MARKDOWN && !isUsingNativeIrEngine,
                                                    chineseScriptMode = chineseScriptMode,
                                                    textReplacementRules = textReplacementRules,
                                                    lineIndex = block.lineIndex,
                                                    annotations = emptyList(),
                                                    highlightBgColor = highlightBgColor,
                                                    activeTtsSentence = null,
                                                    ttsHighlightBgColor = ttsHighlightBgColor,
                                                    irMathRenderer = irMathRenderer,
                                                    irImageLoader = irImageLoader,
                                                    respectPublisherStyles = respectPublisherStyles,
                                                    irEmbeddedFonts = irEmbeddedFonts,
                                                    trackHitTarget = cellLinkKey.isNotEmpty() && linkHitTargets != null,
                                                    onHitTargetUpdate =
                                                        if (cellLinkKey.isNotEmpty() && linkHitTargets != null) {
                                                            { plain, layout, origin, annotated ->
                                                                cellMeasRef.plainText = plain
                                                                cellMeasRef.annotated = annotated
                                                                if (layout != null) cellMeasRef.layout = layout
                                                                if (origin != null) cellMeasRef.origin = origin
                                                                val resolvedLayout = cellMeasRef.layout
                                                                if (resolvedLayout != null) {
                                                                    linkHitTargets[cellLinkKey] =
                                                                        BlockTextHitTarget(
                                                                            lineIndex = block.lineIndex,
                                                                            text = plain,
                                                                            originInRoot = cellMeasRef.origin,
                                                                            layoutResult = resolvedLayout,
                                                                            annotated = annotated,
                                                                        )
                                                                }
                                                            }
                                                        } else {
                                                            null
                                                        },
                                                    modifier = Modifier.fillMaxWidth(),
                                                )
                                            }
                                        }
                                    },
                                ) { measurables, _ ->
                                    val placeables =
                                        measurables.mapIndexed { idx, measurable ->
                                            val placed = grid.cells[idx]
                                            val endCol = (placed.gridCol + placed.colSpan).coerceAtMost(colWidthsPx.size)
                                            val endRow = (placed.gridRow + placed.rowSpan).coerceAtMost(rowHeightsPx.size)
                                            val w = (colOffsetsPx[endCol] - colOffsetsPx[placed.gridCol]).coerceAtLeast(1)
                                            val h = (rowOffsetsPx[endRow] - rowOffsetsPx[placed.gridRow]).coerceAtLeast(1)
                                            measurable.measure(Constraints.fixed(w, h))
                                        }
                                    val totalW = colOffsetsPx.lastOrNull()?.coerceAtLeast(1) ?: 1
                                    val totalH = rowOffsetsPx.lastOrNull()?.coerceAtLeast(1) ?: 1
                                    layout(totalW, totalH) {
                                        placeables.forEachIndexed { idx, placeable ->
                                            val placed = grid.cells[idx]
                                            placeable.placeRelative(
                                                x = colOffsetsPx[placed.gridCol],
                                                y = rowOffsetsPx[placed.gridRow],
                                            )
                                        }
                                    }
                                }
                            } else {
                                Column(modifier = Modifier.width(totalTableWidthDp)) {
                                    richRows.forEachIndexed { rowIdx, row ->
                                        val isRepeatedHeader = rowIdx < repeatedCount
                                        val rowAllHeaders =
                                            isRepeatedHeader ||
                                                (
                                                    row.isNotEmpty() &&
                                                        row.all { isTableCellHeader(block, rowIdx - repeatedCount, bodyRichRows.size, it) }
                                                )
                                        Row(
                                            modifier =
                                                Modifier
                                                    .fillMaxWidth()
                                                    .then(if (rowAllHeaders) Modifier.background(codeBg) else Modifier),
                                            verticalAlignment = Alignment.Top,
                                        ) {
                                            for (colIdx in 0 until columnCount) {
                                                val cell = row.getOrNull(colIdx) ?: TextTableCell("")
                                                val cellIsHeader =
                                                    isRepeatedHeader ||
                                                        isTableCellHeader(block, rowIdx - repeatedCount, bodyRichRows.size, cell)
                                                val cellAlign =
                                                    when (cell.align) {
                                                        IrTextAlign.CENTER -> TextAlign.Center
                                                        IrTextAlign.END -> TextAlign.End
                                                        IrTextAlign.START, IrTextAlign.JUSTIFY, IrTextAlign.INHERIT -> TextAlign.Start
                                                    }
                                                val resolvedCellStyle =
                                                    (if (cellIsHeader) headerStyle else cellStyle).copy(textAlign = cellAlign)
                                                val cellHasLinks =
                                                    cell.spans.any {
                                                        !it.linkHref.isNullOrBlank() || (it.internalChapterIndex ?: -1) >= 0
                                                    }
                                                val cellLinkKey =
                                                    if (trackLinkTarget && cellHasLinks) {
                                                        "${linkHitTargetKey}_r${rowIdx}_c$colIdx"
                                                    } else {
                                                        ""
                                                    }
                                                val cellMeasRef = remember(cellLinkKey) { BlockMeasurementRef() }
                                                if (cellLinkKey.isNotEmpty() && linkHitTargets != null) {
                                                    DisposableEffect(cellLinkKey) {
                                                        onDispose { linkHitTargets.remove(cellLinkKey) }
                                                    }
                                                }
                                                Box(
                                                    modifier =
                                                        Modifier
                                                            .width(colWidthsDp[colIdx])
                                                            .then(
                                                                if (cellIsHeader &&
                                                                    !rowAllHeaders
                                                                ) {
                                                                    Modifier.background(codeBg)
                                                                } else {
                                                                    Modifier
                                                                },
                                                            ).padding(horizontal = 10.dp, vertical = 7.dp),
                                                ) {
                                                    RichInlineText(
                                                        text = cell.text,
                                                        spans = cell.spans,
                                                        style = resolvedCellStyle,
                                                        textColor = textColor,
                                                        accentColor = accentColor,
                                                        codeBg = codeBg,
                                                        baseFontSizeSp = cellFontSizeSp,
                                                        allowMarkdownFallback = format == BookFormat.MARKDOWN && !isUsingNativeIrEngine,
                                                        chineseScriptMode = chineseScriptMode,
                                                        textReplacementRules = textReplacementRules,
                                                        lineIndex = block.lineIndex,
                                                        annotations = emptyList(),
                                                        highlightBgColor = highlightBgColor,
                                                        activeTtsSentence = null,
                                                        ttsHighlightBgColor = ttsHighlightBgColor,
                                                        irMathRenderer = irMathRenderer,
                                                        irImageLoader = irImageLoader,
                                                        respectPublisherStyles = respectPublisherStyles,
                                                        irEmbeddedFonts = irEmbeddedFonts,
                                                        trackHitTarget = cellLinkKey.isNotEmpty() && linkHitTargets != null,
                                                        onHitTargetUpdate =
                                                            if (cellLinkKey.isNotEmpty() && linkHitTargets != null) {
                                                                { plain, layout, origin, annotated ->
                                                                    cellMeasRef.plainText = plain
                                                                    cellMeasRef.annotated = annotated
                                                                    if (layout != null) cellMeasRef.layout = layout
                                                                    if (origin != null) cellMeasRef.origin = origin
                                                                    val resolvedLayout = cellMeasRef.layout
                                                                    if (resolvedLayout != null) {
                                                                        linkHitTargets[cellLinkKey] =
                                                                            BlockTextHitTarget(
                                                                                lineIndex = block.lineIndex,
                                                                                text = plain,
                                                                                originInRoot = cellMeasRef.origin,
                                                                                layoutResult = resolvedLayout,
                                                                                annotated = annotated,
                                                                            )
                                                                    }
                                                                }
                                                            } else {
                                                                null
                                                            },
                                                        modifier = Modifier.fillMaxWidth(),
                                                    )
                                                }
                                            }
                                        }
                                        if (rowIdx < richRows.lastIndex) {
                                            HorizontalDivider(
                                                modifier = Modifier.fillMaxWidth(),
                                                color = dividerColor,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            is TextBlock.Svg -> {
                val inkArgb = textColor.toArgb()
                val maxW = if (block.widthPx > 0) block.widthPx.coerceIn(120, 1400) else 1080
                val cachedSvgProvider = LocalCachedIrSvgProvider.current
                val onPageMediaLoaded = LocalOnPageMediaLoaded.current
                var bitmap by remember(block.svgXml, maxW, inkArgb, cachedSvgProvider) {
                    mutableStateOf(cachedSvgProvider?.invoke(block.svgXml, maxW, inkArgb))
                }
                LaunchedEffect(block.svgXml, maxW, inkArgb, irSvgRenderer, cachedSvgProvider) {
                    val current = bitmap ?: cachedSvgProvider?.invoke(block.svgXml, maxW, inkArgb)
                    if (current != null) {
                        bitmap = current
                        return@LaunchedEffect
                    }
                    val loaded = irSvgRenderer?.invoke(block.svgXml, maxW, inkArgb)
                    if (loaded != null) {
                        bitmap = loaded
                        onPageMediaLoaded?.invoke()
                    }
                }
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val density = LocalDensity.current
                    val pagedSize =
                        if (pagedMediaHeightPx != null) {
                            val dimensions = remember(block.svgXml, block.widthPx, block.heightPx) { svgMediaDimensions(block) }
                            resolvePagedMediaSizeDp(
                                dimensions.first,
                                dimensions.second,
                                null,
                                false,
                                maxWidth,
                                baseFontSizeSp,
                                pagedMediaHeightPx / density.density,
                                0f,
                            )
                        } else {
                            null
                        }
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        val bmp = bitmap
                        if (bmp != null) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = block.alt.ifBlank { "Vector illustration" },
                                contentScale = ContentScale.Fit,
                                modifier =
                                    if (pagedSize != null) {
                                        Modifier.width(pagedSize.widthDp).height(pagedSize.heightDp)
                                    } else {
                                        Modifier.fillMaxWidth().heightIn(max = 420.dp)
                                    },
                            )
                        } else if (pagedSize != null) {
                            Spacer(Modifier.width(pagedSize.widthDp).height(pagedSize.heightDp))
                        } else if (block.alt.isNotBlank()) {
                            Text(
                                text = "[${block.alt}]",
                                color = accentColor,
                                style = bodyStyle.copy(fontSize = (baseFontSizeSp * 0.85f).sp, color = accentColor),
                            )
                        }
                    }
                }
            }
            is TextBlock.Math -> {
                val inkArgb = textColor.toArgb()
                val density = LocalDensity.current
                val fontSizePx = with(density) { (baseFontSizeSp * if (block.display) 1.12f else 1.0f).sp.toPx() }
                val clipboard = LocalClipboardManager.current
                val cachedMathProvider = LocalCachedIrMathProvider.current
                val onPageMediaLoaded = LocalOnPageMediaLoaded.current
                var bitmap by remember(block.source, block.format, block.display, inkArgb, fontSizePx, cachedMathProvider) {
                    mutableStateOf(
                        cachedMathProvider?.invoke(
                            block.source,
                            block.format,
                            block.display,
                            fontSizePx,
                            MATH_BLOCK_MAX_WIDTH_PX,
                            inkArgb,
                        ),
                    )
                }
                LaunchedEffect(block.source, block.format, block.display, inkArgb, fontSizePx, irMathRenderer, cachedMathProvider) {
                    val current =
                        bitmap
                            ?: cachedMathProvider?.invoke(
                                block.source,
                                block.format,
                                block.display,
                                fontSizePx,
                                MATH_BLOCK_MAX_WIDTH_PX,
                                inkArgb,
                            )
                    if (current != null) {
                        bitmap = current
                        return@LaunchedEffect
                    }
                    val loaded =
                        irMathRenderer?.invoke(
                            block.source,
                            block.format,
                            block.display,
                            fontSizePx,
                            MATH_BLOCK_MAX_WIDTH_PX,
                            inkArgb,
                        )
                    if (loaded != null) {
                        bitmap = loaded
                        onPageMediaLoaded?.invoke()
                    }
                }
                val scrollState = rememberScrollState()
                @OptIn(ExperimentalFoundationApi::class)
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = if (block.display) 8.dp else 2.dp)
                            .horizontalScroll(scrollState)
                            .combinedClickable(
                                onClick = {},
                                onLongClick = {
                                    clipboard.setText(AnnotatedString(block.source))
                                },
                            ),
                    contentAlignment = if (block.display) Alignment.Center else Alignment.CenterStart,
                ) {
                    val bmp = bitmap
                    if (bmp != null) {
                        val wDp = with(density) { bmp.width.toDp() }
                        val hDp = with(density) { bmp.height.toDp() }
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = block.source,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.width(wDp).height(hDp),
                        )
                    } else {
                        Text(
                            text = block.source,
                            color = textColor,
                            style =
                                bodyStyle.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = (baseFontSizeSp * 0.86f).sp,
                                    color = textColor,
                                ),
                            modifier =
                                Modifier
                                    .background(codeBg, RoundedCornerShape(6.dp))
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                    }
                }
            }
        }
    }
}

internal suspend fun prefetchPageImages(
    pages: List<RenderedPage>,
    center: Int,
    isCached: (String) -> Boolean,
    loader: suspend (String) -> Unit,
) {
    if (center !in pages.indices) return
    val seen = mutableSetOf<String>()

    fun paths(page: Int) = pages.getOrNull(page)?.let { collectPageImagePaths(it.blocks) }.orEmpty()

    suspend fun warm(batch: List<String>) {
        val missing = batch.filter { seen.add(it) && !isCached(it) }
        if (missing.isEmpty()) return
        coroutineScope {
            for (path in missing) launch { loader(path) }
        }
    }

    // Warm visible page media first on jumps, then immediate neighbors (+/-1), then lookahead (+/-2)
    // in parallel so consecutive page turns hit the 64-128 MiB LRU synchronously.
    warm(paths(center).take(4))
    val next = paths(center + 1).take(4)
    val prev = paths(center - 1).take(4)
    warm(next + prev)
    val nextTwo = paths(center + 2).take(2)
    val prevTwo = paths(center - 2).take(2)
    warm(nextTwo + prevTwo)
}

internal fun collectPageImagePaths(blocks: List<TextBlock>): List<String> {
    val paths = LinkedHashSet<String>()

    fun addSpans(spans: List<IrTextSpan>) {
        for (span in spans) {
            val path = span.inlineImagePath
            if (!path.isNullOrBlank()) {
                paths.add(path)
            }
        }
    }

    for (blk in blocks) {
        when (blk) {
            is TextBlock.Image -> if (blk.resourcePath.isNotBlank()) paths.add(blk.resourcePath)
            is TextBlock.Heading -> addSpans(blk.spans)
            is TextBlock.Paragraph -> addSpans(blk.spans)
            is TextBlock.ListItem -> addSpans(blk.spans)
            is TextBlock.BlockQuote -> addSpans(blk.spans)
            is TextBlock.Table ->
                for (row in blk.richRows) {
                    for (cell in row) {
                        addSpans(cell.spans)
                    }
                }
            else -> Unit
        }
    }
    return paths.toList()
}

internal data class PageSvgPrefetchRequest(
    val svgXml: String,
    val maxWidthPx: Int,
    val inkColorArgb: Int,
)

internal fun collectPageSvgRequests(
    blocks: List<TextBlock>,
    textInkArgb: Int,
): List<PageSvgPrefetchRequest> {
    val requests = LinkedHashSet<PageSvgPrefetchRequest>()
    for (blk in blocks) {
        if (blk is TextBlock.Svg && blk.svgXml.isNotBlank()) {
            val maxW = if (blk.widthPx > 0) blk.widthPx.coerceIn(120, 1400) else 1080
            requests.add(PageSvgPrefetchRequest(svgXml = blk.svgXml, maxWidthPx = maxW, inkColorArgb = textInkArgb))
        }
    }
    return requests.toList()
}

private const val MATH_BLOCK_MAX_WIDTH_PX = 1400
private const val MATH_INLINE_MAX_WIDTH_PX = 1200

internal data class PageMathPrefetchRequest(
    val source: String,
    val format: IrMathFormat,
    val display: Boolean,
    val fontSizePx: Float,
    val maxWidthPx: Int,
    val inkColorArgb: Int,
)

internal fun collectPageMathRequests(
    blocks: List<TextBlock>,
    baseFontSizeSp: Float,
    headingSizeScale: Float,
    textInkArgb: Int,
    accentInkArgb: Int,
    spToPx: (Float) -> Float,
): List<PageMathPrefetchRequest> {
    val requests = LinkedHashSet<PageMathPrefetchRequest>()

    fun addInlineSpans(
        spans: List<IrTextSpan>,
        blockFontSizeSp: Float,
        inkArgb: Int,
    ) {
        val inlineFontSizePx = spToPx(blockFontSizeSp * 1.05f)
        for (span in spans) {
            val src = span.mathSource
            val fmt = span.mathFormat
            if (!src.isNullOrBlank() && fmt != null) {
                requests.add(
                    PageMathPrefetchRequest(
                        source = src,
                        format = fmt,
                        display = false,
                        fontSizePx = inlineFontSizePx,
                        maxWidthPx = MATH_INLINE_MAX_WIDTH_PX,
                        inkColorArgb = inkArgb,
                    ),
                )
            }
        }
    }

    for (blk in blocks) {
        when (blk) {
            is TextBlock.Math -> {
                if (blk.source.isNotBlank()) {
                    val blockFontSizePx = spToPx(baseFontSizeSp * if (blk.display) 1.12f else 1.0f)
                    requests.add(
                        PageMathPrefetchRequest(
                            source = blk.source,
                            format = blk.format,
                            display = blk.display,
                            fontSizePx = blockFontSizePx,
                            maxWidthPx = MATH_BLOCK_MAX_WIDTH_PX,
                            inkColorArgb = textInkArgb,
                        ),
                    )
                }
            }
            is TextBlock.Heading -> {
                val scale = headingScaleForLevel(blk.level, headingSizeScale)
                addInlineSpans(blk.spans, baseFontSizeSp * scale, textInkArgb)
            }
            is TextBlock.Paragraph -> {
                val isCaption = blk.layoutGroup?.isCaption == true
                val fontSizeSp = if (isCaption) baseFontSizeSp * 0.85f else baseFontSizeSp
                val inkArgb = if (isCaption) accentInkArgb else textInkArgb
                addInlineSpans(blk.spans, fontSizeSp, inkArgb)
            }
            is TextBlock.ListItem -> addInlineSpans(blk.spans, baseFontSizeSp, textInkArgb)
            is TextBlock.BlockQuote -> addInlineSpans(blk.spans, baseFontSizeSp, accentInkArgb)
            is TextBlock.Table -> {
                val cellFontSizeSp = baseFontSizeSp * 0.88f
                for (row in blk.richRows) {
                    for (cell in row) {
                        addInlineSpans(cell.spans, cellFontSizeSp, textInkArgb)
                    }
                }
            }
            else -> Unit
        }
    }
    return requests.toList()
}

private data class InlineMathRenderResult(
    val annotated: AnnotatedString,
    val inlineContent: Map<String, InlineTextContent>,
)

@Composable
private fun rememberInlineMathRender(
    text: String,
    spans: List<IrTextSpan>,
    baseAnnotated: AnnotatedString,
    baseFontSizeSp: Float,
    baseTextStyle: TextStyle,
    textColor: Color,
    accentColor: Color,
    codeBg: Color,
    irMathRenderer: (suspend (String, IrMathFormat, Boolean, Float, Int, Int) -> Bitmap?)?,
    irImageLoader: (suspend (String) -> Bitmap?)? = null,
    respectPublisherStyles: Boolean = true,
    irEmbeddedFonts: Map<String, FontFamily> = emptyMap(),
    blockFontSizeSp: Float = 0f,
    blockIsBold: Boolean = false,
): InlineMathRenderResult {
    val inlineSpans =
        remember(spans, irMathRenderer, irImageLoader) {
            spans
                .filter {
                    (!it.mathSource.isNullOrBlank() && it.mathFormat != null && irMathRenderer != null) ||
                        (!it.inlineImagePath.isNullOrBlank() && irImageLoader != null) ||
                        !it.rubyAnnotation.isNullOrBlank()
                }.sortedBy { it.start }
        }
    if (inlineSpans.isEmpty()) {
        return InlineMathRenderResult(baseAnnotated, emptyMap())
    }
    val hasRubySpans = remember(inlineSpans) { inlineSpans.any { !it.rubyAnnotation.isNullOrBlank() } }
    val mediaInlineSpans =
        remember(inlineSpans) {
            inlineSpans.filter { it.rubyAnnotation.isNullOrBlank() }
        }
    val inkArgb = textColor.toArgb()
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val inlineFontSizePx = with(density) { (baseFontSizeSp * 1.05f).sp.toPx() }
    val cachedImageProvider = LocalCachedIrImageProvider.current
    val cachedMathProvider = LocalCachedIrMathProvider.current
    val onPageMediaLoaded = LocalOnPageMediaLoaded.current
    var bitmaps by remember(inlineSpans, inkArgb, inlineFontSizePx, cachedImageProvider, cachedMathProvider) {
        val initial = HashMap<Int, Bitmap>(mediaInlineSpans.size)
        for ((idx, span) in inlineSpans.withIndex()) {
            if (!span.rubyAnnotation.isNullOrBlank()) continue
            val imgPath = span.inlineImagePath
            val cached =
                when {
                    !imgPath.isNullOrBlank() -> cachedImageProvider?.invoke(imgPath)
                    !span.mathSource.isNullOrBlank() && span.mathFormat != null ->
                        cachedMathProvider?.invoke(
                            span.mathSource!!,
                            span.mathFormat!!,
                            false,
                            inlineFontSizePx,
                            MATH_INLINE_MAX_WIDTH_PX,
                            inkArgb,
                        )
                    else -> null
                }
            if (cached != null) {
                initial[idx] = cached
            }
        }
        mutableStateOf<Map<Int, Bitmap>>(initial)
    }
    LaunchedEffect(
        inlineSpans,
        mediaInlineSpans.size,
        inkArgb,
        inlineFontSizePx,
        irMathRenderer,
        irImageLoader,
        cachedImageProvider,
        cachedMathProvider,
    ) {
        if (mediaInlineSpans.isEmpty()) return@LaunchedEffect
        if (bitmaps.size == mediaInlineSpans.size) {
            if (bitmaps.isNotEmpty()) onPageMediaLoaded?.invoke()
            return@LaunchedEffect
        }
        val loaded = HashMap<Int, Bitmap>(bitmaps)
        var newlyLoaded = false
        for ((idx, span) in inlineSpans.withIndex()) {
            if (!span.rubyAnnotation.isNullOrBlank()) continue
            if (loaded.containsKey(idx)) continue
            val imgPath = span.inlineImagePath
            val cached =
                when {
                    !imgPath.isNullOrBlank() -> cachedImageProvider?.invoke(imgPath)
                    !span.mathSource.isNullOrBlank() && span.mathFormat != null ->
                        cachedMathProvider?.invoke(
                            span.mathSource!!,
                            span.mathFormat!!,
                            false,
                            inlineFontSizePx,
                            MATH_INLINE_MAX_WIDTH_PX,
                            inkArgb,
                        )
                    else -> null
                }
            val bmp =
                cached ?: when {
                    !imgPath.isNullOrBlank() && irImageLoader != null -> irImageLoader(imgPath)
                    !span.mathSource.isNullOrBlank() && span.mathFormat != null && irMathRenderer != null ->
                        irMathRenderer(
                            span.mathSource!!,
                            span.mathFormat!!,
                            false,
                            inlineFontSizePx,
                            MATH_INLINE_MAX_WIDTH_PX,
                            inkArgb,
                        )
                    else -> null
                }
            if (bmp != null) {
                loaded[idx] = bmp
                newlyLoaded = true
            }
        }
        if (newlyLoaded) {
            bitmaps = loaded
            onPageMediaLoaded?.invoke()
        }
    }
    if (!hasRubySpans && bitmaps.isEmpty()) {
        return InlineMathRenderResult(baseAnnotated, emptyMap())
    }
    val publisherColorConfig = LocalReaderPublisherColorConfig.current
    return remember(
        text,
        spans,
        inlineSpans,
        bitmaps,
        baseFontSizeSp,
        baseTextStyle,
        textColor,
        accentColor,
        codeBg,
        density,
        textMeasurer,
        respectPublisherStyles,
        irEmbeddedFonts,
        publisherColorConfig,
        blockFontSizeSp,
        blockIsBold,
    ) {
        val inlineMap = HashMap<String, InlineTextContent>(bitmaps.size + if (hasRubySpans) inlineSpans.size else 0)
        val nonInlineSpans =
            spans.filter {
                it.mathSource.isNullOrBlank() &&
                    it.inlineImagePath.isNullOrBlank() &&
                    it.rubyAnnotation.isNullOrBlank()
            }
        val len = text.length
        val annotated =
            buildAnnotatedString {
                var cursor = 0

                fun appendPlainRange(
                    segStart: Int,
                    segEnd: Int,
                ) {
                    if (segStart >= segEnd) return
                    val outStart = length
                    append(text.substring(segStart, segEnd))
                    for (span in nonInlineSpans) {
                        val s0 = maxOf(span.start, segStart)
                        val s1 = minOf(span.end, segEnd)
                        if (s0 >= s1) continue
                        val spanOutStart = outStart + (s0 - segStart)
                        val spanOutEnd = outStart + (s1 - segStart)
                        addStyle(
                            irSpanToStyle(
                                span,
                                accentColor,
                                codeBg,
                                respectPublisherStyles,
                                irEmbeddedFonts,
                                publisherColorConfig,
                                blockFontSizeSp,
                                blockIsBold,
                            ),
                            start = spanOutStart,
                            end = spanOutEnd,
                        )
                        addLinkAnnotationIfPresent(span, spanOutStart, spanOutEnd)
                    }
                }
                for ((idx, mSpan) in inlineSpans.withIndex()) {
                    val mStart = mSpan.start.coerceIn(cursor, len)
                    val mEnd = mSpan.end.coerceIn(mStart, len)
                    if (mStart >= mEnd) continue
                    val rubyAnn = mSpan.rubyAnnotation?.takeIf { it.isNotBlank() }
                    if (rubyAnn != null) {
                        appendPlainRange(cursor, mStart)
                        val baseText = text.substring(mStart, mEnd)
                        val id = "ruby_$idx"
                        val effectiveBaseFontSizeSp = if (blockFontSizeSp > 0f) blockFontSizeSp else baseFontSizeSp
                        val rubyFontSizeSp = (effectiveBaseFontSizeSp * RUBY_FONT_SCALE).coerceIn(7.5f, 16f)
                        val overlappingNonInline =
                            nonInlineSpans.filter { it.start < mEnd && it.end > mStart }
                        val firstLinkSpan =
                            overlappingNonInline.firstOrNull {
                                it.linkHref != null || (it.internalChapterIndex ?: -1) >= 0
                            }
                        var mergedStyle =
                            SpanStyle(
                                fontSize = effectiveBaseFontSizeSp.sp,
                                fontWeight = if (blockIsBold) FontWeight.Bold else null,
                                color = textColor,
                            )
                        for (ov in overlappingNonInline) {
                            mergedStyle =
                                mergedStyle.merge(
                                    irSpanToStyle(
                                        ov,
                                        accentColor,
                                        codeBg,
                                        respectPublisherStyles,
                                        irEmbeddedFonts,
                                        publisherColorConfig,
                                        effectiveBaseFontSizeSp,
                                        blockIsBold,
                                    ),
                                )
                        }
                        val resolvedBaseColor =
                            if (mergedStyle.color != Color.Unspecified) mergedStyle.color else textColor
                        val resolvedBaseStyle =
                            baseTextStyle.merge(mergedStyle).copy(
                                fontSize = effectiveBaseFontSizeSp.sp,
                                lineHeight = (effectiveBaseFontSizeSp * 1.18f).sp,
                                color = resolvedBaseColor,
                            )
                        val resolvedAnnColor =
                            when {
                                firstLinkSpan != null -> accentColor
                                mergedStyle.color != Color.Unspecified -> mergedStyle.color.copy(alpha = 0.85f)
                                else -> textColor.copy(alpha = 0.82f)
                            }
                        val resolvedAnnStyle =
                            baseTextStyle.copy(
                                fontSize = rubyFontSizeSp.sp,
                                fontWeight = FontWeight.Normal,
                                fontStyle = FontStyle.Normal,
                                textDecoration = TextDecoration.None,
                                lineHeight = (rubyFontSizeSp * 1.08f).sp,
                                color = resolvedAnnColor,
                                background = Color.Unspecified,
                            )
                        val baseMeasure =
                            runCatching {
                                textMeasurer.measure(
                                    AnnotatedString(baseText),
                                    style = resolvedBaseStyle,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }.getOrNull()
                        val annMeasure =
                            runCatching {
                                textMeasurer.measure(
                                    AnnotatedString(rubyAnn),
                                    style = resolvedAnnStyle,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }.getOrNull()
                        val gapPx = with(density) { (effectiveBaseFontSizeSp * 0.04f).sp.toPx() }.coerceAtLeast(0f)
                        val sidePadPx = with(density) { 1.dp.toPx() }
                        val measuredW =
                            maxOf(baseMeasure?.size?.width ?: 0, annMeasure?.size?.width ?: 0).toFloat() + sidePadPx * 2f
                        val fallbackW =
                            with(density) { (maxOf(baseText.length, rubyAnn.length) * effectiveBaseFontSizeSp).sp.toPx() }
                        val finalWSp =
                            with(density) { (if (measuredW > sidePadPx * 2f) measuredW else fallbackW).toSp().value }
                                .coerceAtLeast(effectiveBaseFontSizeSp * 0.5f)
                        val baseHPx = (baseMeasure?.size?.height ?: 0).toFloat()
                        val annHPx = (annMeasure?.size?.height ?: 0).toFloat()
                        val finalHSp =
                            with(density) { (baseHPx + annHPx + gapPx).toSp().value }
                                .coerceAtLeast(effectiveBaseFontSizeSp * 1.72f)
                        val inlineOutStart = length
                        appendInlineContent(id, baseText)
                        val inlineOutEnd = length
                        if (firstLinkSpan != null) {
                            addLinkAnnotationIfPresent(firstLinkSpan, inlineOutStart, inlineOutEnd)
                        }
                        inlineMap[id] =
                            InlineTextContent(
                                placeholder =
                                    Placeholder(
                                        width = finalWSp.sp,
                                        height = finalHSp.sp,
                                        placeholderVerticalAlign = PlaceholderVerticalAlign.TextBottom,
                                    ),
                            ) {
                                Layout(
                                    content = {
                                        Text(
                                            text = rubyAnn,
                                            color = resolvedAnnColor,
                                            style = resolvedAnnStyle,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Visible,
                                        )
                                        Text(
                                            text = baseText,
                                            color = resolvedBaseColor,
                                            style = resolvedBaseStyle,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Visible,
                                        )
                                    },
                                    modifier = Modifier.fillMaxSize(),
                                ) { measurables, constraints ->
                                    val unconstrained = Constraints()
                                    val annPlaceable = measurables[0].measure(unconstrained)
                                    val basePlaceable = measurables[1].measure(unconstrained)
                                    val w = constraints.maxWidth.coerceAtLeast(maxOf(annPlaceable.width, basePlaceable.width))
                                    val h = constraints.maxHeight
                                    val baseY = (h - basePlaceable.height).coerceAtLeast(0)
                                    val annY = (baseY - annPlaceable.height - gapPx.roundToInt()).coerceAtLeast(0)
                                    layout(w, h) {
                                        annPlaceable.placeRelative(
                                            x = ((w - annPlaceable.width) / 2).coerceAtLeast(0),
                                            y = annY,
                                        )
                                        basePlaceable.placeRelative(
                                            x = ((w - basePlaceable.width) / 2).coerceAtLeast(0),
                                            y = baseY,
                                        )
                                    }
                                }
                            }
                        cursor = mEnd
                        continue
                    }
                    val bmp = bitmaps[idx] ?: continue
                    appendPlainRange(cursor, mStart)
                    val id = "ic_$idx"
                    appendInlineContent(id, text.substring(mStart, mEnd))
                    val isImg = !mSpan.inlineImagePath.isNullOrBlank()
                    val (finalWSp, finalHSp) =
                        if (isImg) {
                            val targetHSp = (baseFontSizeSp * 1.75f).coerceIn(baseFontSizeSp * 1.0f, baseFontSizeSp * 2.4f)
                            val aspect = if (bmp.height > 0) bmp.width.toFloat() / bmp.height.toFloat() else 1f
                            val targetWSp = (targetHSp * aspect).coerceIn(baseFontSizeSp * 0.6f, baseFontSizeSp * 4.5f)
                            targetWSp to targetHSp
                        } else {
                            // Math bitmaps are rasterized 1:1 at physical pixels matching inlineFontSizePx.
                            val rawWSp = with(density) { bmp.width.toSp().value }
                            val rawHSp = with(density) { bmp.height.toSp().value }
                            val maxHSp = baseFontSizeSp * 3.2f
                            val hScale = if (rawHSp > maxHSp && rawHSp > 0f) maxHSp / rawHSp else 1f
                            val h = (rawHSp * hScale).coerceAtLeast(baseFontSizeSp * 0.8f)
                            val w = (rawWSp * hScale).coerceAtLeast(baseFontSizeSp * 0.4f)
                            w to h
                        }
                    inlineMap[id] =
                        InlineTextContent(
                            placeholder =
                                Placeholder(
                                    width = finalWSp.sp,
                                    height = finalHSp.sp,
                                    placeholderVerticalAlign = PlaceholderVerticalAlign.TextCenter,
                                ),
                        ) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = if (isImg) mSpan.inlineImageAlt else mSpan.mathSource,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    cursor = mEnd
                }
                appendPlainRange(cursor, len)
            }
        InlineMathRenderResult(annotated, inlineMap)
    }
}

internal fun irSpanToStyle(
    span: IrTextSpan,
    accentColor: Color,
    codeBg: Color,
    respectPublisherStyles: Boolean = true,
    irEmbeddedFonts: Map<String, FontFamily> = emptyMap(),
    publisherColorConfig: ReaderPublisherColorConfig = ReaderPublisherColorConfig(),
    blockFontSizeSp: Float = 0f,
    blockIsBold: Boolean = false,
): SpanStyle {
    val s = span.style
    val isLink = span.linkHref != null || (span.internalChapterIndex ?: -1) >= 0
    val decoration =
        when {
            (s.isUnderline || isLink) && s.isStrike ->
                TextDecoration.combine(listOf(TextDecoration.Underline, TextDecoration.LineThrough))
            s.isUnderline || isLink -> TextDecoration.Underline
            s.isStrike -> TextDecoration.LineThrough
            else -> null
        }
    val effectiveColorMode =
        if (respectPublisherStyles) publisherColorConfig.mode else PublisherColorMode.OFF
    val spanScale =
        if (!s.isSup && !s.isSub && s.scaleX100 in 50..250 && s.scaleX100 != 100) {
            s.scaleX100 / 100f
        } else {
            1f
        }
    val effectiveFontSizeSp = if (blockFontSizeSp > 0f) blockFontSizeSp * spanScale else 0f
    val effectiveIsBold = blockIsBold || s.isBold
    val isLargeText = effectiveFontSizeSp >= 24f || (effectiveIsBold && effectiveFontSizeSp >= 18.67f)
    val mappedSpanColor =
        if (s.colorArgb != 0 && effectiveColorMode != PublisherColorMode.OFF) {
            PublisherColorMapper.mapTextColor(
                rawArgb = s.colorArgb,
                mode = effectiveColorMode,
                backgroundColor = publisherColorConfig.backgroundColor,
                defaultTextColor = publisherColorConfig.defaultTextColor,
                isDarkTheme = publisherColorConfig.isDarkTheme,
                isLargeText = isLargeText,
            )
        } else {
            Color.Unspecified
        }
    val color =
        when {
            mappedSpanColor != Color.Unspecified -> mappedSpanColor
            isLink -> accentColor
            else -> Color.Unspecified
        }
    val baseline =
        when {
            s.isSup -> BaselineShift.Superscript
            s.isSub -> BaselineShift.Subscript
            else -> null
        }
    val fontSize =
        when {
            s.isSup || s.isSub -> 0.72.em
            s.scaleX100 in 50..250 && s.scaleX100 != 100 -> (s.scaleX100 / 100f).em
            else -> TextUnit.Unspecified
        }
    val inlineFontFamily =
        when {
            respectPublisherStyles &&
                (s.fontFamilyKind != IrFontFamilyKind.INHERIT || s.fontFamilyName.isNotBlank()) ->
                resolvePublisherFontFamily(s.fontFamilyKind, s.fontFamilyName, irEmbeddedFonts)
            s.isCode -> FontFamily.Monospace
            else -> null
        }
    return SpanStyle(
        fontWeight = if (s.isBold) FontWeight.Bold else null,
        fontStyle = if (s.isItalic) FontStyle.Italic else null,
        textDecoration = decoration,
        fontFamily = inlineFontFamily,
        fontFeatureSettings = if (respectPublisherStyles && s.isSmallCaps) "smcp" else null,
        background = if (s.isCode) codeBg else Color.Unspecified,
        color = color,
        baselineShift = baseline,
        fontSize = fontSize,
    )
}

private fun applyTextTransformPreservingLength(
    source: String,
    spans: List<IrTextSpan>,
    respectPublisherStyles: Boolean,
): String {
    if (!respectPublisherStyles || spans.isEmpty() || source.isEmpty()) return source
    val hasTransform = spans.any { it.style.isUppercase || it.style.isLowercase || it.style.isCapitalize }
    if (!hasTransform) return source
    val chars = source.toCharArray()
    val len = chars.size
    for (span in spans) {
        val s = span.style
        if (!s.isUppercase && !s.isLowercase && !s.isCapitalize) continue
        val start = span.start.coerceIn(0, len)
        val end = span.end.coerceIn(start, len)
        for (i in start until end) {
            val ch = chars[i]
            chars[i] =
                when {
                    s.isUppercase -> ch.uppercaseChar()
                    s.isLowercase -> ch.lowercaseChar()
                    s.isCapitalize -> {
                        val prevIsBoundary = i == 0 || !chars[i - 1].isLetterOrDigit()
                        if (prevIsBoundary) ch.titlecaseChar() else ch
                    }
                    else -> ch
                }
        }
    }
    return String(chars)
}

private fun applyIrSpans(
    text: String,
    spans: List<IrTextSpan>,
    accentColor: Color,
    codeBg: Color,
    respectPublisherStyles: Boolean = true,
    irEmbeddedFonts: Map<String, FontFamily> = emptyMap(),
    publisherColorConfig: ReaderPublisherColorConfig = ReaderPublisherColorConfig(),
    blockFontSizeSp: Float = 0f,
    blockIsBold: Boolean = false,
): AnnotatedString =
    buildAnnotatedString {
        append(applyTextTransformPreservingLength(text, spans, respectPublisherStyles))
        val len = text.length
        for (span in spans) {
            val start = span.start.coerceIn(0, len)
            val end = span.end.coerceIn(start, len)
            if (start >= end) continue
            addStyle(
                irSpanToStyle(
                    span,
                    accentColor,
                    codeBg,
                    respectPublisherStyles,
                    irEmbeddedFonts,
                    publisherColorConfig,
                    blockFontSizeSp,
                    blockIsBold,
                ),
                start = start,
                end = end,
            )
            addLinkAnnotationIfPresent(span, start, end)
        }
    }

private fun resolveLineForSelection(
    selectedText: String,
    candidates: List<TextBlock>,
): Int {
    val needle = selectedText.trim()
    if (needle.isNotEmpty()) {
        candidates.firstOrNull { extractExcerptFull(it).contains(needle) }?.let { return it.lineIndex }
        val firstLine =
            needle
                .lineSequence()
                .firstOrNull()
                ?.trim()
                .orEmpty()
        if (firstLine.isNotEmpty()) {
            candidates.firstOrNull { extractExcerptFull(it).contains(firstLine) }?.let { return it.lineIndex }
        }
    }
    return candidates.firstOrNull()?.lineIndex ?: 0
}

private fun hasMatchingAnnotation(
    selectedText: String,
    lineIndex: Int,
    annotations: List<TextInlineAnnotation>,
    predicate: (AnnotationKind) -> Boolean,
): Boolean {
    val needle = selectedText.trim()
    if (needle.isEmpty()) return false
    return annotations.any { ann ->
        if (!predicate(ann.kind)) return@any false
        if (kotlin.math.abs(ann.lineIndex - lineIndex) > 2) return@any false
        val annText = ann.text.trim()
        annText.isNotEmpty() && (annText == needle || annText.contains(needle) || needle.contains(annText))
    }
}

@Composable
private fun CodeBlockSurface(
    code: String,
    codeBg: Color,
    textColor: Color,
    bodyStyle: TextStyle,
    baseFontSizeSp: Float,
    wrapCodeBlocks: Boolean,
    modifier: Modifier = Modifier,
    blockSlice: BlockLineSlice? = null,
) {
    Surface(
        color = codeBg,
        shape = RoundedCornerShape(6.dp),
        modifier = modifier,
    ) {
        val textModifier =
            if (wrapCodeBlocks) {
                Modifier.fillMaxWidth().padding(10.dp)
            } else {
                Modifier.horizontalScroll(rememberScrollState()).padding(10.dp)
            }
        if (blockSlice != null && blockSlice.isCodeLayout) {
            SlicedTextLayoutView(
                slice = blockSlice,
                textColor = textColor,
                lineIndex = 0,
                annotations = emptyList(),
                highlightBgColor = Color.Transparent,
                activeTtsSentence = null,
                ttsHighlightBgColor = Color.Transparent,
                trackHitTarget = false,
                onHitTargetUpdate = null,
                modifier = textModifier,
            )
        } else {
            Text(
                text = code,
                color = textColor,
                softWrap = wrapCodeBlocks,
                style =
                    bodyStyle.copy(
                        color = textColor,
                        fontFamily = FontFamily.Monospace,
                        fontSize = (baseFontSizeSp * 0.86f).sp,
                        textAlign = TextAlign.Start,
                    ),
                modifier = textModifier,
            )
        }
    }
}

private fun isStandaloneCodeParagraph(block: TextBlock.Paragraph): Boolean {
    if (!block.text.contains('\n') || block.spans.isEmpty()) return false
    val len = block.text.length
    val codeRanges =
        block.spans
            .asSequence()
            .filter { it.style.isCode && it.end > it.start }
            .map { it.start.coerceIn(0, len) to it.end.coerceIn(0, len) }
            .filter { (s, e) -> e > s }
            .sortedBy { it.first }
            .toList()
    if (codeRanges.isEmpty()) return false
    var hasNonWhitespace = false
    var rIdx = 0
    for (i in 0 until len) {
        if (block.text[i].isWhitespace()) continue
        hasNonWhitespace = true
        while (rIdx < codeRanges.size && codeRanges[rIdx].second <= i) {
            rIdx++
        }
        if (rIdx >= codeRanges.size || codeRanges[rIdx].first > i) {
            return false
        }
    }
    return hasNonWhitespace
}

private val BARE_CHAPTER_NUMBER_REGEX = Regex("^\\d+[.:]?$")

internal fun parseTocLineEntries(tocItems: List<TocItem>): List<Pair<Int, String>> =
    tocItems
        .mapNotNull { item ->
            if (!item.href.startsWith("line:")) return@mapNotNull null
            val line = item.href.removePrefix("line:").toIntOrNull() ?: return@mapNotNull null
            val title = item.title.trim()
            if (title.isEmpty()) null else line to title
        }.sortedBy { it.first }

internal fun resolveFooterChapterTitle(
    lineIndex: Int,
    tocLineEntries: List<Pair<Int, String>>,
    headings: List<DetectedHeading>,
): String {
    val tocTitle = tocLineEntries.lastOrNull { (line, _) -> line <= lineIndex }?.second
    if (!tocTitle.isNullOrBlank()) return tocTitle

    val headingIdx = headings.indexOfLast { it.lineIndex <= lineIndex }
    if (headingIdx < 0) return ""
    val current = headings[headingIdx]
    val text = current.text.trim()
    if (BARE_CHAPTER_NUMBER_REGEX.matches(text) && headingIdx + 1 < headings.size) {
        val next = headings[headingIdx + 1]
        if (next.lineIndex - current.lineIndex <= 2 && next.text.isNotBlank()) {
            return "$text: ${next.text.trim()}"
        }
    }
    return text
}

internal fun resolveLineChapterProgression(
    lineIndex: Int,
    tocLineEntries: List<Pair<Int, String>>,
    headings: List<DetectedHeading>,
    totalLines: Int,
    reachedDocumentEnd: Boolean = false,
    fallbackProgression: Double = 0.0,
): Double {
    val starts =
        if (tocLineEntries.isNotEmpty()) {
            tocLineEntries.map { it.first }.distinct().sorted()
        } else {
            headings.map { it.lineIndex }.distinct().sorted()
        }
    if (starts.isEmpty()) return fallbackProgression.coerceIn(0.0, 1.0)
    val idx = starts.indexOfLast { it <= lineIndex }
    val chapterStart = if (idx < 0) 0 else starts[idx]
    val chapterEnd =
        if (idx < 0) {
            (starts.first() - 1).coerceAtLeast(0)
        } else if (idx + 1 < starts.size) {
            (starts[idx + 1] - 1).coerceAtLeast(chapterStart)
        } else {
            (totalLines - 1).coerceAtLeast(chapterStart)
        }
    if (reachedDocumentEnd && idx == starts.lastIndex) return 1.0
    val span = chapterEnd - chapterStart
    if (span <= 0) return 1.0
    return ((lineIndex - chapterStart).toDouble() / span.toDouble()).coerceIn(0.0, 1.0)
}

internal fun resolvePagedChapterProgression(
    activePageIdx: Int,
    activeLineIndex: Int,
    pages: List<RenderedPage>,
    tocLineEntries: List<Pair<Int, String>>,
    headings: List<DetectedHeading>,
    totalLines: Int,
    isWindowed: Boolean,
    fallbackProgression: Double,
): Double {
    if (isWindowed || pages.isEmpty()) {
        return resolveLineChapterProgression(
            lineIndex = activeLineIndex,
            tocLineEntries = tocLineEntries,
            headings = headings,
            totalLines = totalLines,
            reachedDocumentEnd = pages.isNotEmpty() && activePageIdx >= pages.lastIndex && !isWindowed,
            fallbackProgression = fallbackProgression,
        )
    }
    val starts =
        if (tocLineEntries.isNotEmpty()) {
            tocLineEntries.map { it.first }.distinct().sorted()
        } else {
            headings.map { it.lineIndex }.distinct().sorted()
        }
    if (starts.isEmpty()) return fallbackProgression.coerceIn(0.0, 1.0)
    val idx = starts.indexOfLast { it <= activeLineIndex }
    val chapterStart = if (idx < 0) 0 else starts[idx]
    val nextChapterStart =
        if (idx < 0) {
            starts.first()
        } else if (idx + 1 < starts.size) {
            starts[idx + 1]
        } else {
            null
        }
    val firstChapterPage =
        if (chapterStart == 0) {
            0
        } else {
            pages.indexOfLast { it.firstLineIndex <= chapterStart }.coerceAtLeast(0)
        }
    val lastChapterPage =
        if (nextChapterStart != null) {
            pages.indexOfLast { it.firstLineIndex < nextChapterStart }.coerceAtLeast(firstChapterPage)
        } else {
            pages.lastIndex
        }
    val pageSpan = lastChapterPage - firstChapterPage
    if (pageSpan <= 0) return 1.0
    return ((activePageIdx - firstChapterPage).toDouble() / pageSpan.toDouble()).coerceIn(0.0, 1.0)
}

private fun extractExcerptFull(block: TextBlock): String =
    when (block) {
        is TextBlock.Heading -> block.text
        is TextBlock.Paragraph -> block.text
        is TextBlock.ListItem -> block.text
        is TextBlock.BlockQuote -> block.text
        is TextBlock.CodeBlock -> block.code
        is TextBlock.ThematicBreak, is TextBlock.PageBreak -> ""
        is TextBlock.Image -> block.visibleCaption.ifBlank { block.alt }
        is TextBlock.Table -> block.rows.joinToString("\n") { it.joinToString(" | ") }
        is TextBlock.Svg -> block.alt
        is TextBlock.Math -> block.source
    }

private fun applyInlineAnnotations(
    source: AnnotatedString,
    annotations: List<TextInlineAnnotation>,
): AnnotatedString {
    if (annotations.isEmpty()) return source
    val raw = source.text
    return buildAnnotatedString {
        append(source)
        for (ann in annotations) {
            if (ann.kind != AnnotationKind.UNDERLINE &&
                ann.kind != AnnotationKind.HIGHLIGHT_UNDERLINE &&
                ann.kind != AnnotationKind.NOTE
            ) {
                continue
            }
            val snippet = ann.text.trim()
            if (snippet.isEmpty()) continue
            var from = 0
            while (true) {
                val start = raw.indexOf(snippet, startIndex = from, ignoreCase = false)
                if (start < 0) break
                val end = (start + snippet.length).coerceAtMost(raw.length)
                addStyle(
                    SpanStyle(textDecoration = TextDecoration.Underline),
                    start,
                    end,
                )
                from = end
            }
        }
    }
}

/**
 * Viewport-aware paginator: packs blocks line-by-line to fill ~93% of the actual screen height
 * and splits paragraphs at exact line boundaries so there are no giant blank bottom gaps.
 * Tracks `charOffsetInLine` on every page so font changes and chunk window shifts preserve exact position.
 *
 * Paginates a single chapter's blocks independently into a durable [com.linleon.reader.model.ChapterPageSummary].
 */
internal suspend fun paginateChapterForIndex(
    chapterIndex: Int,
    blocks: List<TextBlock>,
    metrics: PageMetrics,
    onProgress: ((blocksDone: Int, blocksTotal: Int, pagesSoFar: Int) -> Unit)? = null,
    paragraphMeasurer: ParagraphTextMeasurer? = null,
    maxHeightPx: Float = metrics.usableHeightPx,
): com.linleon.reader.model.ChapterPageSummary {
    val pages =
        paginateBlocksForViewport(
            blocks = blocks,
            metrics = metrics,
            onProgress = onProgress,
            paragraphMeasurer = paragraphMeasurer,
            maxHeightPx = maxHeightPx,
        )
    var prevLineIdx = 0
    var prevCharOffset = 0
    val starts =
        pages.map { page ->
            // Use the durable source line index instead of `block.index`, because split paragraph
            // and table slices rewrite `block.index` to `block.index * 100 + subIdx` which would
            // otherwise jump backwards on the next block and fail ChapterPageSummary.isValid().
            val lineIdx = page.firstLineIndex.coerceAtLeast(prevLineIdx)
            val rawCharOffset = page.charOffsetInLine.coerceAtLeast(0)
            val charOffset =
                if (lineIdx == prevLineIdx) {
                    rawCharOffset.coerceAtLeast(prevCharOffset)
                } else {
                    rawCharOffset
                }
            prevLineIdx = lineIdx
            prevCharOffset = charOffset
            com.linleon.reader.model.PageStartAnchor(
                chapterIndex = chapterIndex,
                blockIndex = lineIdx,
                charOffset = charOffset,
            )
        }
    return com.linleon.reader.model.ChapterPageSummary(
        chapterIndex = chapterIndex,
        pageCount = pages.size.coerceAtLeast(1),
        pageStarts = starts,
    )
}

/**
 * Dedicated, single-threaded Compose [TextMeasurer] wrapper matching `SingleBlockView`'s exact
 * typography, spans, indents, width constraints, and line-breaking behavior so pagination never
 * overflows the viewport and never wastes multiple blank lines above the footer.
 */
internal class TableMeasureCache {
    val naturalWidths = mutableMapOf<Pair<TextTableCell, Boolean>, Int>()
    val heights = mutableMapOf<Triple<TextTableCell, Boolean, Int>, Float>()
}

internal class ParagraphTextMeasurer(
    private val textMeasurer: TextMeasurer,
    private val bodyStyle: TextStyle,
    private val baseFontSizeSp: Float,
    private val contentWidthPx: Int,
    private val respectPublisherStyles: Boolean,
    private val headingBold: Boolean,
    private val headingSizeScale: Float,
    private val chapterTitleTopMarginLines: Float,
    private val chapterTitleBottomMarginLines: Float,
    private val embeddedFonts: Map<String, FontFamily> = emptyMap(),
    private val chineseScriptMode: ChineseScriptMode = ChineseScriptMode.ORIGINAL,
    private val textReplacementRules: List<TextReplacementRule> = emptyList(),
    private val textColor: Color = Color.Unspecified,
    private val accentColor: Color = Color.Unspecified,
    private val codeBg: Color = Color.Unspecified,
    private val densityFactor: Float = 1f,
    private val fontScale: Float = 1f,
    private val publisherColorConfig: ReaderPublisherColorConfig = ReaderPublisherColorConfig(),
    private val wrapCodeBlocks: Boolean = false,
) {
    private fun resolvedBlockFontSizeSp(style: TextStyle): Float = if (style.fontSize.isSp) style.fontSize.value else baseFontSizeSp

    private fun resolvedBlockIsBold(style: TextStyle): Boolean =
        (style.fontWeight?.weight ?: FontWeight.Normal.weight) >= FontWeight.Bold.weight

    private fun resolveParagraphStyle(
        block: TextBlock.Paragraph,
        isFirstSlice: Boolean,
    ): TextStyle {
        val effectiveTypo = if (isFirstSlice) block.typography else withoutFirstLineIndent(block)
        val paragraphAlign =
            if (!respectPublisherStyles) {
                bodyStyle.textAlign
            } else {
                when (block.align) {
                    IrTextAlign.CENTER -> TextAlign.Center
                    IrTextAlign.END -> TextAlign.End
                    IrTextAlign.START -> TextAlign.Start
                    IrTextAlign.JUSTIFY -> TextAlign.Justify
                    IrTextAlign.INHERIT -> bodyStyle.textAlign
                }
            }
        val isCaption = block.layoutGroup?.isCaption == true
        val captionAwareBase =
            if (isCaption) {
                bodyStyle.copy(
                    color = accentColor,
                    fontSize = (baseFontSizeSp * 0.85f).sp,
                    lineHeight = (baseFontSizeSp * 0.85f * 1.38f).sp,
                    textAlign = if (block.align == IrTextAlign.INHERIT) TextAlign.Center else paragraphAlign,
                )
            } else {
                bodyStyle.copy(color = textColor, textAlign = paragraphAlign)
            }
        return applyTypographyToTextStyle(
            captionAwareBase,
            effectiveTypo,
            baseFontSizeSp,
            respectPublisherStyles,
            embeddedFonts,
        )
    }

    private fun buildStyledAnnotated(
        displayText: String,
        spans: List<IrTextSpan>,
        resolvedStyle: TextStyle,
    ): AnnotatedString =
        if (spans.isNotEmpty()) {
            applyIrSpans(
                text = displayText,
                spans = spans,
                accentColor = accentColor,
                codeBg = codeBg,
                respectPublisherStyles = respectPublisherStyles,
                irEmbeddedFonts = embeddedFonts,
                publisherColorConfig = publisherColorConfig,
                blockFontSizeSp = resolvedBlockFontSizeSp(resolvedStyle),
                blockIsBold = resolvedBlockIsBold(resolvedStyle),
            )
        } else {
            AnnotatedString(displayText)
        }

    /** Measures a full paragraph ONCE for unified line-range pagination and rendering. */
    fun measureParagraphLayout(block: TextBlock.Paragraph): MeasuredBlockLayout? {
        if (block.text.isEmpty() || contentWidthPx <= 0) return null
        if (isStandaloneCodeParagraph(block)) {
            val codeText = block.text.trim('\n', '\r')
            val leadingTrim = block.text.indexOfFirst { it != '\n' && it != '\r' }.coerceAtLeast(0)
            val s2d =
                if (leadingTrim == 0 && codeText.length == block.text.length) {
                    IntArray(0)
                } else {
                    IntArray(block.text.length + 1) { (it - leadingTrim).coerceIn(0, codeText.length) }
                }
            val d2s =
                if (s2d.isEmpty()) {
                    IntArray(0)
                } else {
                    IntArray(codeText.length + 1) { (it + leadingTrim).coerceIn(0, block.text.length) }
                }
            return measureCodeTextLayout(
                code = codeText,
                layoutGroup = block.layoutGroup,
                density = densityFactor,
                sourceText = block.text,
                sourceToDisplay = s2d,
                displayToSource = d2s,
            )
        }
        val mapping = buildDisplayTextMapping(block.text, block.spans, textReplacementRules, chineseScriptMode)
        if (mapping.displayText.isEmpty()) return null
        val resolvedStyle =
            resolveParagraphStyle(block, isFirstSlice = true).let { base ->
                effectiveLineHeightWithRuby(base, mapping.remappedSpans, resolvedBlockFontSizeSp(base))
            }
        val widthPx = resolveBlockWidthPx(block.layoutGroup).coerceAtLeast(1)
        val annotated = buildStyledAnnotated(mapping.displayText, mapping.remappedSpans, resolvedStyle)
        val layout =
            measureReaderJustifiedLayout(
                textMeasurer = textMeasurer,
                text = annotated,
                style = resolvedStyle,
                maxWidthPx = widthPx,
                density = densityFactor,
                fontScale = fontScale,
            )?.layout ?: return null
        return MeasuredBlockLayout(
            layout = layout,
            displayText = mapping.displayText,
            sourceText = block.text,
            sourceToDisplay = mapping.sourceToDisplay,
            displayToSource = mapping.displayToSource,
            tailExtraPx = layoutTailExtraPx(layout),
            measuredWidthPx = widthPx,
        )
    }

    /** Measures a full list item ONCE (matching marker width subtraction in `SingleBlockView`). */
    fun measureListItemLayout(
        block: TextBlock.ListItem,
        metrics: PageMetrics,
    ): MeasuredBlockLayout? {
        if (block.text.isEmpty() || contentWidthPx <= 0) return null
        val mapping = buildDisplayTextMapping(block.text, block.spans, textReplacementRules, chineseScriptMode)
        if (mapping.displayText.isEmpty()) return null
        val style =
            applyTypographyToTextStyle(
                bodyStyle.copy(color = textColor),
                block.typography,
                baseFontSizeSp,
                respectPublisherStyles,
                embeddedFonts,
            ).let { base ->
                effectiveLineHeightWithRuby(base, mapping.remappedSpans, resolvedBlockFontSizeSp(base))
            }
        val markerWidth =
            runCatching {
                textMeasurer.measure(text = AnnotatedString(block.marker), style = style, softWrap = false).size.width
            }.getOrNull() ?: return null
        // Matches SingleBlockView Row padding(start = 10.dp) + spacedBy(8.dp) + marker width.
        val widthReductionPx = markerWidth + (18f * metrics.density).roundToInt()
        val widthPx = (resolveBlockWidthPx(block.layoutGroup) - widthReductionPx).coerceAtLeast(1)
        val annotated = buildStyledAnnotated(mapping.displayText, mapping.remappedSpans, style)
        val layout =
            measureReaderJustifiedLayout(
                textMeasurer = textMeasurer,
                text = annotated,
                style = style,
                maxWidthPx = widthPx,
                density = densityFactor,
                fontScale = fontScale,
            )?.layout ?: return null
        return MeasuredBlockLayout(
            layout = layout,
            displayText = mapping.displayText,
            sourceText = block.text,
            sourceToDisplay = mapping.sourceToDisplay,
            displayToSource = mapping.displayToSource,
            tailExtraPx = layoutTailExtraPx(layout),
            measuredWidthPx = widthPx,
        )
    }

    /** Measures a full code block ONCE with exact monospace style, wrapping, and `10.dp` vertical padding. */
    fun measureCodeBlockLayout(
        block: TextBlock.CodeBlock,
        metrics: PageMetrics,
    ): MeasuredBlockLayout? =
        measureCodeTextLayout(
            code = block.code,
            layoutGroup = block.layoutGroup,
            density = metrics.density,
            sourceText = block.code,
        )

    private fun measureCodeTextLayout(
        code: String,
        layoutGroup: TextBlockGroupInfo?,
        density: Float,
        sourceText: String,
        sourceToDisplay: IntArray = IntArray(0),
        displayToSource: IntArray = IntArray(0),
    ): MeasuredBlockLayout? {
        if (code.isEmpty() || contentWidthPx <= 0) return null
        val safeDensity = density.coerceAtLeast(1f)
        val verticalPadPx = 20f * safeDensity
        val innerWidthPx = (resolveBlockWidthPx(layoutGroup) - (20f * safeDensity).roundToInt()).coerceAtLeast(1)
        val codeStyle =
            bodyStyle.copy(
                color = textColor,
                fontFamily = FontFamily.Monospace,
                fontSize = (baseFontSizeSp * 0.86f).sp,
                textAlign = TextAlign.Start,
            )
        val constraints =
            if (wrapCodeBlocks) {
                Constraints(maxWidth = innerWidthPx)
            } else {
                Constraints()
            }
        val layout =
            runCatching {
                textMeasurer.measure(
                    text = AnnotatedString(code),
                    style = codeStyle,
                    constraints = constraints,
                    softWrap = wrapCodeBlocks,
                    overflow = TextOverflow.Clip,
                )
            }.getOrNull() ?: return null
        return MeasuredBlockLayout(
            layout = layout,
            displayText = code,
            sourceText = sourceText,
            sourceToDisplay = sourceToDisplay,
            displayToSource = displayToSource,
            tailExtraPx = layoutTailExtraPx(layout),
            measuredWidthPx = innerWidthPx,
            verticalPadPx = verticalPadPx,
            isCodeLayout = true,
        )
    }

    /** Measures [block]'s [text] slice using the exact same style and width as `SingleBlockView`. */
    fun measureParagraph(
        block: TextBlock.Paragraph,
        text: String,
        spans: List<IrTextSpan>,
        isFirstSlice: Boolean,
        continuationPreview: String = "",
        maxLines: Int = Int.MAX_VALUE,
        widthReductionPx: Int = 0,
    ): TextLayoutResult? {
        if (text.isEmpty() || contentWidthPx <= 0) return null
        val mapping = buildDisplayTextMapping(text, spans, textReplacementRules, chineseScriptMode)
        if (mapping.displayText.isEmpty()) return null
        val resolvedStyle = resolveParagraphStyle(block, isFirstSlice)
        val widthPx = (resolveBlockWidthPx(block.layoutGroup) - widthReductionPx).coerceAtLeast(1)
        val baseAnnotated = buildStyledAnnotated(mapping.displayText, mapping.remappedSpans, resolvedStyle)
        val annotated =
            if (continuationPreview.isNotEmpty() && maxLines in 1 until Int.MAX_VALUE) {
                val displayContinuation =
                    buildDisplayTextMapping(continuationPreview, emptyList(), textReplacementRules, chineseScriptMode).displayText
                appendTransparentContinuation(baseAnnotated, displayContinuation)
            } else {
                baseAnnotated
            }
        return runCatching {
            textMeasurer.measure(
                text = annotated,
                style = resolvedStyle,
                constraints = Constraints(maxWidth = widthPx),
                softWrap = true,
                maxLines = maxLines,
                overflow = TextOverflow.Clip,
            )
        }.getOrNull()
    }

    fun measureListItem(
        block: TextBlock.ListItem,
        text: String,
        spans: List<IrTextSpan>,
        isFirstSlice: Boolean,
        metrics: PageMetrics,
        continuationPreview: String = "",
        maxLines: Int = Int.MAX_VALUE,
    ): TextLayoutResult? {
        val style =
            applyTypographyToTextStyle(
                bodyStyle.copy(color = textColor),
                block.typography,
                baseFontSizeSp,
                respectPublisherStyles,
                embeddedFonts,
            ).let { base ->
                effectiveLineHeightWithRuby(base, spans, resolvedBlockFontSizeSp(base))
            }
        val markerWidth =
            runCatching {
                textMeasurer.measure(text = AnnotatedString(block.marker), style = style, softWrap = false).size.width
            }.getOrNull() ?: return null
        val paragraph =
            TextBlock.Paragraph(
                block.index,
                block.lineIndex,
                block.progression,
                text,
                spans,
                typography = block.typography,
                layoutGroup = block.layoutGroup,
            )
        return measureParagraph(
            paragraph,
            text,
            spans,
            isFirstSlice,
            continuationPreview,
            maxLines,
            markerWidth + (18f * metrics.density).roundToInt(),
        )
    }

    /** Measure the same column widths and wrapped cell text used by the table renderer. */
    fun measureTableHeight(
        block: TextBlock.Table,
        start: Int,
        end: Int,
        metrics: PageMetrics,
        cache: TableMeasureCache,
        repeatedHeaderRows: List<List<TextTableCell>> = emptyList(),
        tableCellSpans: Map<Pair<Int, Int>, TableCellSpan> = emptyMap(),
    ): Float? {
        if (contentWidthPx <= 0) return null
        val rows = block.rows.subList(start, end)
        val bodyRich =
            if (block.richRows.size == block.rows.size) {
                block.richRows.subList(start, end)
            } else {
                rows.map { row -> row.map { TextTableCell(text = it) } }
            }
        val repeatedCount = repeatedHeaderRows.size
        val rich = if (repeatedHeaderRows.isEmpty()) bodyRich else repeatedHeaderRows + bodyRich
        val grid =
            buildTableGridLayout(
                rows = rich,
                isHeaderAt = { sourceRow, cell ->
                    if (sourceRow < repeatedCount) {
                        true
                    } else {
                        isTableCellHeader(block, start + (sourceRow - repeatedCount), block.rows.size, cell)
                    }
                },
                spanOf = { sourceRow, sourceCol, cell ->
                    val key =
                        if (sourceRow < repeatedCount) {
                            (-1 - sourceRow) to sourceCol
                        } else {
                            (start + (sourceRow - repeatedCount)) to sourceCol
                        }
                    tableCellSpans[key] ?: TableCellSpan(cell.colSpan, cell.rowSpan)
                },
            )
        if (grid.columnCount == 0 || grid.rowCount == 0) return 0f
        val density = metrics.density.coerceAtLeast(1f)
        val font = baseFontSizeSp * 0.88f
        val base = bodyStyle.copy(color = textColor, fontSize = font.sp, lineHeight = (font * 1.38f).sp, textAlign = TextAlign.Start)
        val header = base.copy(fontWeight = FontWeight.SemiBold)
        return runCatching {
            val widthsDp =
                resolveTableColumnWidthsFromNatural(
                    grid = grid,
                    naturalCellWidthPx = { placed ->
                        val display =
                            buildDisplayTextMapping(placed.cell.text, emptyList(), textReplacementRules, chineseScriptMode).displayText
                        if (display.isEmpty()) {
                            0
                        } else {
                            val style = if (placed.isHeader) header else base
                            cache.naturalWidths.getOrPut(placed.cell to placed.isHeader) {
                                textMeasurer.measure(display, style = style, maxLines = 1, softWrap = false).size.width
                            }
                        }
                    },
                    density = density,
                    minColDp = 56f,
                    maxColDp = 220f,
                    cellPadHorizontalDp = 24f,
                )
            val tableWidthPx =
                resolvePublisherGroupContentWidthPx(
                    block.layoutGroup,
                    contentWidthPx,
                    densityFactor,
                    baseFontSizeSp,
                    respectPublisherStyles,
                )
            val scale = (tableWidthPx / density / widthsDp.sum().coerceAtLeast(1f)).coerceAtLeast(1f)
            val colWidthsPx = widthsDp.map { (it * scale * density).roundToInt().coerceAtLeast(1) }
            val padH = (20f * density).roundToInt()
            val padV = 14f * density
            val rowHeights = FloatArray(grid.rowCount) { padV }

            fun measurePlacedCellHeight(placed: TablePlacedCell): Float {
                val endCol = (placed.gridCol + placed.colSpan).coerceAtMost(colWidthsPx.size)
                val spanWidthPx = (placed.gridCol until endCol).sumOf { colWidthsPx[it] }
                val innerW = (spanWidthPx - padH).coerceAtLeast(1)
                val align =
                    when (placed.cell.align) {
                        IrTextAlign.CENTER -> TextAlign.Center
                        IrTextAlign.END -> TextAlign.End
                        else -> TextAlign.Start
                    }
                val style = (if (placed.isHeader) header else base).copy(textAlign = align)
                val mapping = buildDisplayTextMapping(placed.cell.text, placed.cell.spans, textReplacementRules, chineseScriptMode)
                val annotated = buildStyledAnnotated(mapping.displayText, mapping.remappedSpans, style)
                return cache.heights.getOrPut(Triple(placed.cell, placed.isHeader, innerW)) {
                    textMeasurer
                        .measure(
                            annotated,
                            style = style,
                            constraints = Constraints(maxWidth = innerW),
                            softWrap = true,
                        ).size.height
                        .toFloat()
                }
            }
            for (placed in grid.cells) {
                val clampedRowSpan = placed.rowSpan.coerceAtMost((grid.rowCount - placed.gridRow).coerceAtLeast(1))
                if (clampedRowSpan != 1) continue
                val totalH = measurePlacedCellHeight(placed) + padV
                if (totalH > rowHeights[placed.gridRow]) rowHeights[placed.gridRow] = totalH
            }
            for (placed in grid.cells) {
                val clampedRowSpan = placed.rowSpan.coerceAtMost((grid.rowCount - placed.gridRow).coerceAtLeast(1))
                if (clampedRowSpan <= 1) continue
                val totalH = measurePlacedCellHeight(placed) + padV
                var currentSum = 0f
                for (r in placed.gridRow until placed.gridRow + clampedRowSpan) {
                    currentSum += rowHeights[r]
                }
                val deficit = totalH - currentSum
                if (deficit > 0f) {
                    val extra = deficit / clampedRowSpan
                    for (r in placed.gridRow until placed.gridRow + clampedRowSpan) {
                        rowHeights[r] += extra
                    }
                }
            }
            rowHeights.sum() + 2f * density
        }.getOrNull()
    }

    /** Measures height in pixels for non-paragraph text blocks (`Heading`, `ListItem`, `BlockQuote`, `CodeBlock`). */
    fun measureOtherTextBlockHeightPx(
        block: TextBlock,
        metrics: PageMetrics,
    ): Float? {
        if (contentWidthPx <= 0) return null
        return when (block) {
            is TextBlock.Heading -> {
                val mapping = buildDisplayTextMapping(block.text, block.spans, textReplacementRules, chineseScriptMode)
                val scale = headingScaleForLevel(block.level, headingSizeScale)
                val baseHeadingStyle =
                    bodyStyle.copy(
                        color = textColor,
                        fontSize = (baseFontSizeSp * scale).sp,
                        fontWeight = if (headingBold) FontWeight.Bold else bodyStyle.fontWeight,
                        lineHeight = (baseFontSizeSp * scale * 1.28f).sp,
                    )
                val style =
                    applyTypographyToTextStyle(
                        baseHeadingStyle,
                        block.typography,
                        baseFontSizeSp,
                        respectPublisherStyles,
                        embeddedFonts,
                    ).let { base ->
                        effectiveLineHeightWithRuby(base, mapping.remappedSpans, resolvedBlockFontSizeSp(base))
                    }
                val widthPx = resolveBlockWidthPx(block.layoutGroup)
                val annotated = buildStyledAnnotated(mapping.displayText, mapping.remappedSpans, style)
                val measured =
                    runCatching {
                        textMeasurer.measure(
                            text = annotated,
                            style = style,
                            constraints = Constraints(maxWidth = widthPx),
                            softWrap = true,
                        )
                    }.getOrNull() ?: return null
                val textH = measuredLayoutHeightPx(measured)
                val extraVertical = extraBlockVerticalPaddingPx(block.typography, block.layoutGroupOrNull(), metrics)
                textH + extraVertical + metrics.lineHeightPx * (chapterTitleTopMarginLines + chapterTitleBottomMarginLines)
            }
            is TextBlock.ListItem -> {
                val mapping = buildDisplayTextMapping(block.text, block.spans, textReplacementRules, chineseScriptMode)
                val style =
                    applyTypographyToTextStyle(
                        bodyStyle.copy(color = textColor),
                        block.typography,
                        baseFontSizeSp,
                        respectPublisherStyles,
                        embeddedFonts,
                    )
                val innerW = (resolveBlockWidthPx(block.layoutGroup) - (24f * metrics.density).toInt()).coerceAtLeast(1)
                val annotated = buildStyledAnnotated(mapping.displayText, mapping.remappedSpans, style)
                val measured =
                    runCatching {
                        textMeasurer.measure(
                            text = annotated,
                            style = style,
                            constraints = Constraints(maxWidth = innerW),
                            softWrap = true,
                        )
                    }.getOrNull() ?: return null
                val textH = measuredLayoutHeightPx(measured)
                textH + extraBlockVerticalPaddingPx(block.typography, block.layoutGroupOrNull(), metrics)
            }
            is TextBlock.BlockQuote -> {
                val mapping = buildDisplayTextMapping(block.text, block.spans, textReplacementRules, chineseScriptMode)
                val style =
                    applyTypographyToTextStyle(
                        bodyStyle.copy(fontStyle = FontStyle.Italic, color = accentColor),
                        block.typography,
                        baseFontSizeSp,
                        respectPublisherStyles,
                        embeddedFonts,
                    ).let { base ->
                        effectiveLineHeightWithRuby(base, mapping.remappedSpans, resolvedBlockFontSizeSp(base))
                    }
                val innerW = (resolveBlockWidthPx(block.layoutGroup) - (18f * metrics.density).toInt()).coerceAtLeast(1)
                val annotated = buildStyledAnnotated(mapping.displayText, mapping.remappedSpans, style)
                val measured =
                    runCatching {
                        textMeasurer.measure(
                            text = annotated,
                            style = style,
                            constraints = Constraints(maxWidth = innerW),
                            softWrap = true,
                        )
                    }.getOrNull() ?: return null
                val textH = measuredLayoutHeightPx(measured)
                val mediaH = estimateEmbeddedMediaHeightPx(block.spans, metrics.density)
                textH + mediaH + extraBlockVerticalPaddingPx(block.typography, block.layoutGroupOrNull(), metrics)
            }
            is TextBlock.CodeBlock -> {
                val measured = measureCodeBlockLayout(block, metrics) ?: return null
                measuredLayoutHeightPx(measured.layout) +
                    measured.verticalPadPx +
                    extraBlockVerticalPaddingPx(null, block.layoutGroup, metrics)
            }
            else -> null
        }
    }

    fun firstCaptionLineEnd(block: TextBlock.Image): Int =
        textMeasurer
            .measure(
                block.caption,
                style = bodyStyle.copy(fontSize = (baseFontSizeSp * 0.82f).sp, color = accentColor, textAlign = TextAlign.Center),
                constraints =
                    Constraints(
                        maxWidth =
                            resolvePublisherGroupContentWidthPx(
                                block.layoutGroup,
                                contentWidthPx,
                                densityFactor,
                                baseFontSizeSp,
                                respectPublisherStyles,
                            ),
                    ),
            ).getLineEnd(0, visibleEnd = false)

    fun measureImageCaptionHeightPx(block: TextBlock.Image): Float =
        measurePagedImageCaptionHeightPx(
            block.visibleCaption,
            textMeasurer,
            bodyStyle.copy(fontSize = (baseFontSizeSp * 0.82f).sp, color = accentColor, textAlign = TextAlign.Center),
            resolvePublisherGroupContentWidthPx(
                block.layoutGroup,
                contentWidthPx,
                densityFactor,
                baseFontSizeSp,
                respectPublisherStyles,
            ),
        )

    private fun resolveBlockWidthPx(group: TextBlockGroupInfo?): Int {
        if (!respectPublisherStyles || group == null) return contentWidthPx
        val pct =
            when {
                group.width.unit == IrCssLengthUnit.PERCENT && group.width.floatValue in 20f..100f ->
                    group.width.floatValue / 100f
                group.maxWidth.unit == IrCssLengthUnit.PERCENT && group.maxWidth.floatValue in 20f..100f ->
                    group.maxWidth.floatValue / 100f
                else -> 1f
            }
        val hasExplicitBorder = group.borderWidthPxX100 > 0 && group.borderStyle != IrBorderStyleKind.NONE
        val hasExplicitBg = group.backgroundColorArgb != 0
        val isCallout = group.kind == IrLayoutGroupKind.CALLOUT
        val defaultHPad = if (isCallout || hasExplicitBorder || hasExplicitBg) 10f else 0f
        val pStart = resolveCssLengthToDp(group.paddingStart, baseFontSizeSp, maxDp = 48f)?.value ?: defaultHPad
        val pEnd = resolveCssLengthToDp(group.paddingEnd, baseFontSizeSp, maxDp = 48f)?.value ?: defaultHPad
        val padPx = if (contentWidthPx > 0) (pStart + pEnd) * densityFactor else 0f
        return ((contentWidthPx * pct) - padPx).toInt().coerceAtLeast(1)
    }
}

private fun measuredLayoutHeightPx(layout: TextLayoutResult): Float =
    if (layout.lineCount <= 0) {
        0f
    } else {
        maxOf(layout.size.height.toFloat(), layout.getLineBottom(layout.lineCount - 1))
    }

private fun fittingLineCount(
    layout: TextLayoutResult,
    availHeightPx: Float,
): Int {
    if (availHeightPx <= 0f || layout.lineCount <= 0) return 0
    val tailExtra = (layout.size.height.toFloat() - layout.getLineBottom(layout.lineCount - 1)).coerceAtLeast(0f)
    var count = 0
    while (count < layout.lineCount) {
        if (layout.getLineBottom(count) + tailExtra <= availHeightPx) {
            count += 1
        } else {
            break
        }
    }
    return count
}

internal suspend fun paginateBlocksForViewport(
    blocks: List<TextBlock>,
    metrics: PageMetrics,
    onProgress: ((blocksDone: Int, blocksTotal: Int, pagesSoFar: Int) -> Unit)? = null,
    paragraphMeasurer: ParagraphTextMeasurer? = null,
    maxHeightPx: Float = metrics.usableHeightPx,
): List<RenderedPage> {
    if (blocks.isEmpty()) return listOf(RenderedPage(emptyList(), 0, 0, 0.0))
    val pages = mutableListOf<RenderedPage>()
    val current = mutableListOf<TextBlock>()
    val currentBlockSlices = mutableMapOf<Int, BlockLineSlice>()
    val currentRepeatedTableHeaders = mutableMapOf<Int, List<List<TextTableCell>>>()
    var currentStartCharOffset = 0
    var currentStartBlockOffset = 0
    var usedHeight = 0f
    val maxHeight = maxHeightPx
    var offsetLineIndex: Int? = null
    var nextCharOffsetForLine = 0
    val coroutineContext = currentCoroutineContext()

    fun flushPage() {
        if (current.isNotEmpty()) {
            val first = current.first()
            pages +=
                RenderedPage(
                    blocks = current.toList(),
                    firstLineIndex = first.lineIndex,
                    charOffsetInLine = currentStartCharOffset,
                    progression = first.progression,
                    blockSlices = if (currentBlockSlices.isEmpty()) emptyMap() else currentBlockSlices.toMap(),
                    repeatedTableHeaders =
                        if (currentRepeatedTableHeaders.isEmpty()) emptyMap() else currentRepeatedTableHeaders.toMap(),
                    firstBlockUtf16Offset = currentStartBlockOffset,
                )
            current.clear()
            currentBlockSlices.clear()
            currentRepeatedTableHeaders.clear()
            currentStartCharOffset = 0
            currentStartBlockOffset = 0
            usedHeight = 0f
        }
    }

    val blockIterator = blocks.iterator()
    val totalBlocks = blocks.size
    var processedBlocks = 0
    var pendingCaption: TextBlock.Paragraph? = null
    while (pendingCaption != null || blockIterator.hasNext()) {
        coroutineContext.ensureActive()
        val source = pendingCaption ?: blockIterator.next()
        if (pendingCaption == null) {
            processedBlocks += 1
            if (onProgress != null && (processedBlocks == 1 || processedBlocks % 16 == 0 || processedBlocks == totalBlocks)) {
                onProgress(processedBlocks, totalBlocks, pages.size + if (current.isNotEmpty()) 1 else 0)
            }
        }
        pendingCaption = null
        // Keep the first line with the figure and feed the rest through normal paragraph
        // pagination on the same source line. Zoom still receives the complete caption.
        val block =
            if (source is TextBlock.Image && source.captionRange == null && source.caption.isNotBlank() &&
                captionCrowdsFigure(source, metrics, maxHeight, paragraphMeasurer)
            ) {
                val end =
                    paragraphMeasurer?.firstCaptionLineEnd(source)
                        ?: safeUtf16Cut(source.caption, takePrefixForLines(source.caption, 1, metrics.widthUnitsPerLine))
                if (end in 1 until source.caption.length) {
                    pendingCaption =
                        TextBlock.Paragraph(
                            source.index,
                            source.lineIndex,
                            source.progression,
                            source.caption.substring(end),
                        )
                    source.copy(captionRange = 0 until end)
                } else {
                    source
                }
            } else {
                source
            }
        if (block is TextBlock.PageBreak) {
            flushPage()
            continue
        }
        if (offsetLineIndex != block.lineIndex) {
            offsetLineIndex = block.lineIndex
            nextCharOffsetForLine = 0
        }
        val blockCharOffset = nextCharOffsetForLine
        val gap = if (current.isEmpty()) 0f else metrics.paragraphGapPx
        if (block is TextBlock.Paragraph) {
            val effectiveLineHeightPx = effectiveParagraphLineHeightPx(block, metrics)
            val effectiveWidthUnits = effectiveParagraphWidthUnits(block, metrics)
            val (topExtraPx, bottomExtraPx) = splitExtraVerticalPaddingPx(block.typography, block.layoutGroupOrNull(), metrics)
            val paragraphIndentUnits = firstLineIndentUnits(block, metrics)
            val blockGroup = block.layoutGroup
            val hasEmbeddedMedia = block.spans.any { isEmbeddedMediaHref(it.linkHref) }
            if (hasEmbeddedMedia) {
                val mediaHeightPx = estimateEmbeddedMediaHeightPx(block.spans, metrics.density)
                val nonMediaChars =
                    (
                        block.text.length -
                            block.spans
                                .filter { isEmbeddedMediaHref(it.linkHref) }
                                .sumOf { (it.end - it.start).coerceAtLeast(0) }
                    ).coerceAtLeast(0)
                val textLines =
                    if (nonMediaChars > 0) {
                        estimateWrappedLines(
                            block.text.take(nonMediaChars.coerceIn(0, block.text.length)),
                            effectiveWidthUnits,
                            paragraphIndentUnits,
                        )
                    } else {
                        0
                    }
                val blockHeightPx = topExtraPx + textLines * effectiveLineHeightPx + mediaHeightPx + bottomExtraPx
                if (current.isNotEmpty() && usedHeight + gap + blockHeightPx > maxHeight) {
                    flushPage()
                }
                if (current.isEmpty()) {
                    currentStartCharOffset = blockCharOffset
                    currentStartBlockOffset = block.lineOffset ?: 0
                }
                val gapHere = if (current.isEmpty()) 0f else metrics.paragraphGapPx
                usedHeight += gapHere + blockHeightPx
                current += block
            } else {
                val fullMeasured = paragraphMeasurer?.measureParagraphLayout(block)
                if (fullMeasured != null && fullMeasured.layout.lineCount > 0) {
                    val layout = fullMeasured.layout
                    val totalLines = layout.lineCount
                    val tailExtra = fullMeasured.tailExtraPx
                    val verticalPad = fullMeasured.verticalPadPx
                    var startLine = 0
                    var subIdx = 0
                    while (startLine < totalLines) {
                        coroutineContext.ensureActive()
                        val isFirstSlice = startLine == 0
                        val topExtraHere = if (isFirstSlice) topExtraPx else 0f
                        val gapHere = if (current.isEmpty()) 0f else metrics.paragraphGapPx
                        val availHeight = maxHeight - usedHeight - gapHere - topExtraHere - verticalPad
                        val fitLines = fittingLineCountFrom(layout, startLine, availHeight, tailExtra)
                        if (fitLines <= 0) {
                            if (current.isNotEmpty()) {
                                flushPage()
                                continue
                            }
                        }
                        var takeLines = fitLines.coerceAtLeast(1).coerceAtMost(totalLines - startLine)
                        var endLineExclusive = startLine + takeLines
                        var isLastSlice = endLineExclusive >= totalLines
                        var bottomExtraHere = if (isLastSlice) bottomExtraPx else 0f
                        var sliceHeight = computeLineRangeHeightPx(layout, startLine, endLineExclusive, tailExtra)
                        if (!isLastSlice && sliceHeight + bottomExtraHere > availHeight && current.isEmpty() && takeLines > 1) {
                            takeLines -= 1
                            endLineExclusive = startLine + takeLines
                            isLastSlice = endLineExclusive >= totalLines
                            bottomExtraHere = if (isLastSlice) bottomExtraPx else 0f
                            sliceHeight = computeLineRangeHeightPx(layout, startLine, endLineExclusive, tailExtra)
                        } else if (isLastSlice && sliceHeight + bottomExtraHere > availHeight) {
                            if (current.isNotEmpty()) {
                                flushPage()
                                continue
                            } else if (takeLines > 1) {
                                takeLines -= 1
                                endLineExclusive = startLine + takeLines
                                isLastSlice = false
                                bottomExtraHere = 0f
                                sliceHeight = computeLineRangeHeightPx(layout, startLine, endLineExclusive, tailExtra)
                            }
                        }
                        val displayStart = layout.getLineStart(startLine)
                        val displayEnd = layout.getLineEnd(endLineExclusive - 1, visibleEnd = false)
                        val srcStart = safeUtf16Cut(block.text, fullMeasured.displayToSourceOffset(displayStart))
                        val srcEnd =
                            safeUtf16Cut(block.text, fullMeasured.displayToSourceOffset(displayEnd))
                                .coerceIn(srcStart, block.text.length)
                        val piece =
                            if (isFirstSlice && isLastSlice) {
                                block
                            } else {
                                block.copy(
                                    index = block.index * 100 + subIdx,
                                    text = block.text.substring(srcStart, srcEnd),
                                    spans = rebaseIrSpans(block.spans, srcStart, srcEnd),
                                    typography = sliceParagraphTypography(block, isFirstSlice = isFirstSlice, isLastSlice = isLastSlice),
                                    layoutGroup =
                                        blockGroup?.copy(
                                            isFirstInGroup = blockGroup.isFirstInGroup && isFirstSlice,
                                            isLastInGroup = blockGroup.isLastInGroup && isLastSlice,
                                        ),
                                    continuesOnNextPage = !isLastSlice,
                                    continuationPreview = "",
                                    maxDisplayLines = Int.MAX_VALUE,
                                )
                            }
                        if (current.isEmpty()) {
                            currentStartCharOffset = blockCharOffset + srcStart
                            currentStartBlockOffset = (block.lineOffset ?: 0) + srcStart
                        }
                        val topOffsetPx = if (startLine == 0) 0f else layout.getLineTop(startLine)
                        currentBlockSlices[piece.index] =
                            BlockLineSlice(
                                layout = layout,
                                startLine = startLine,
                                endLineExclusive = endLineExclusive,
                                displayText = fullMeasured.displayText,
                                sliceHeightPx = sliceHeight,
                                topOffsetPx = topOffsetPx,
                                tailExtraPx = tailExtra,
                                hasMoreLines = !isLastSlice,
                                sourceStartChar = srcStart,
                                sourceEndChar = srcEnd,
                                measuredWidthPx = fullMeasured.measuredWidthPx,
                                isCodeLayout = fullMeasured.isCodeLayout,
                            )
                        usedHeight += gapHere + topExtraHere + verticalPad + sliceHeight + bottomExtraHere
                        current += piece
                        startLine = endLineExclusive
                        subIdx += 1
                        if (!isLastSlice) {
                            flushPage()
                        }
                    }
                } else {
                    var remaining = block.text
                    var consumedChars = 0
                    var subIdx = 0
                    while (remaining.isNotEmpty()) {
                        val isFirstSlice = subIdx == 0
                        val topExtraHere = if (isFirstSlice) topExtraPx else 0f
                        val indentHere = if (isFirstSlice) paragraphIndentUnits else 0.0
                        val gapHere = if (current.isEmpty()) 0f else metrics.paragraphGapPx
                        val availHeight = maxHeight - usedHeight - gapHere - topExtraHere
                        val sliceSpans =
                            if (isFirstSlice && remaining.length == block.text.length) {
                                block.spans
                            } else {
                                rebaseIrSpans(block.spans, consumedChars, consumedChars + remaining.length)
                            }
                        val maxLinesHere = floor((availHeight / effectiveLineHeightPx).toDouble()).toInt()
                        val totalNeededLines = estimateWrappedLines(remaining, effectiveWidthUnits, indentHere)
                        val totalHeightPx = totalNeededLines * effectiveLineHeightPx
                        val fitsWholeSlice =
                            totalNeededLines <= maxLinesHere && (totalHeightPx + bottomExtraPx <= availHeight)
                        val minSplitLines = 2

                        if (fitsWholeSlice) {
                            val piece =
                                if (isFirstSlice) {
                                    block
                                } else {
                                    block.copy(
                                        index = block.index * 100 + subIdx,
                                        text = remaining,
                                        spans = sliceSpans,
                                        typography = sliceParagraphTypography(block, isFirstSlice = false, isLastSlice = true),
                                        layoutGroup = blockGroup?.copy(isFirstInGroup = false),
                                    )
                                }
                            if (current.isEmpty()) {
                                currentStartCharOffset = blockCharOffset + consumedChars
                                currentStartBlockOffset = (block.lineOffset ?: 0) + consumedChars
                            }
                            usedHeight += gapHere + topExtraHere + totalHeightPx + bottomExtraPx
                            current += piece
                            remaining = ""
                        } else if (maxLinesHere >= minSplitLines) {
                            val rawCut = takePrefixForLines(remaining, maxLinesHere, effectiveWidthUnits, indentHere)
                            val cut =
                                when {
                                    rawCut > 0 -> rawCut
                                    current.isNotEmpty() -> 0
                                    else -> remaining.length
                                }
                            if (cut == 0) {
                                flushPage()
                                continue
                            }
                            val head = remaining.substring(0, cut).trimEnd()
                            val tail = remaining.substring(cut).trimStart()
                            val isLastSlice = tail.isEmpty()
                            val continuationPreview =
                                if (!isLastSlice) {
                                    buildParagraphContinuationPreview(remaining, head, tail)
                                } else {
                                    ""
                                }
                            if (head.isNotEmpty()) {
                                if (current.isEmpty()) {
                                    currentStartCharOffset = blockCharOffset + consumedChars
                                    currentStartBlockOffset = (block.lineOffset ?: 0) + consumedChars
                                }
                                current +=
                                    block.copy(
                                        index = block.index * 100 + subIdx,
                                        text = head,
                                        spans = rebaseIrSpans(block.spans, consumedChars, consumedChars + head.length),
                                        typography =
                                            sliceParagraphTypography(
                                                block,
                                                isFirstSlice = isFirstSlice,
                                                isLastSlice = isLastSlice,
                                            ),
                                        layoutGroup =
                                            blockGroup?.copy(
                                                isFirstInGroup = blockGroup.isFirstInGroup && isFirstSlice,
                                                isLastInGroup = blockGroup.isLastInGroup && isLastSlice,
                                            ),
                                        continuesOnNextPage = !isLastSlice,
                                        continuationPreview = continuationPreview,
                                    )
                            }
                            flushPage()
                            consumedChars += remaining.length - tail.length
                            remaining = tail
                            subIdx += 1
                        } else {
                            flushPage()
                            val fullAvailHeight = (maxHeight - topExtraHere).coerceAtLeast(effectiveLineHeightPx)
                            val fullPageLines = floor((fullAvailHeight / effectiveLineHeightPx).toDouble()).toInt().coerceAtLeast(1)
                            if (totalNeededLines <= fullPageLines && (totalHeightPx + bottomExtraPx <= fullAvailHeight)) {
                                currentStartCharOffset = blockCharOffset + consumedChars
                                currentStartBlockOffset = (block.lineOffset ?: 0) + consumedChars
                                current +=
                                    block.copy(
                                        index = block.index * 100 + subIdx,
                                        text = remaining,
                                        spans = sliceSpans,
                                        typography = sliceParagraphTypography(block, isFirstSlice = isFirstSlice, isLastSlice = true),
                                        layoutGroup = blockGroup?.copy(isFirstInGroup = blockGroup.isFirstInGroup && isFirstSlice),
                                    )
                                usedHeight = topExtraHere + totalHeightPx + bottomExtraPx
                                remaining = ""
                            } else {
                                val cut = takePrefixForLines(remaining, fullPageLines, effectiveWidthUnits, indentHere).coerceAtLeast(1)
                                val head = remaining.substring(0, cut).trimEnd()
                                val tail = remaining.substring(cut).trimStart()
                                val isLastSlice = tail.isEmpty()
                                val continuationPreview =
                                    if (!isLastSlice) {
                                        buildParagraphContinuationPreview(remaining, head, tail)
                                    } else {
                                        ""
                                    }
                                if (head.isNotEmpty()) {
                                    currentStartCharOffset = blockCharOffset + consumedChars
                                    currentStartBlockOffset = (block.lineOffset ?: 0) + consumedChars
                                    current +=
                                        block.copy(
                                            index = block.index * 100 + subIdx,
                                            text = head,
                                            spans = rebaseIrSpans(block.spans, consumedChars, consumedChars + head.length),
                                            typography =
                                                sliceParagraphTypography(
                                                    block,
                                                    isFirstSlice = isFirstSlice,
                                                    isLastSlice = isLastSlice,
                                                ),
                                            layoutGroup =
                                                blockGroup?.copy(
                                                    isFirstInGroup = blockGroup.isFirstInGroup && isFirstSlice,
                                                    isLastInGroup = blockGroup.isLastInGroup && isLastSlice,
                                                ),
                                            continuesOnNextPage = !isLastSlice,
                                            continuationPreview = continuationPreview,
                                        )
                                }
                                flushPage()
                                consumedChars += remaining.length - tail.length
                                remaining = tail
                                subIdx += 1
                            }
                        }
                    }
                }
            }
        } else if (block is TextBlock.ListItem && block.text.isNotEmpty()) {
            val paragraph =
                TextBlock.Paragraph(
                    block.index,
                    block.lineIndex,
                    block.progression,
                    block.text,
                    block.spans,
                    typography = block.typography,
                    layoutGroup = block.layoutGroup,
                )
            val lineHeight = effectiveParagraphLineHeightPx(paragraph, metrics)
            val (topExtra, bottomExtra) = splitExtraVerticalPaddingPx(block.typography, block.layoutGroup, metrics)
            val fullListMeasured = paragraphMeasurer?.measureListItemLayout(block, metrics)
            if (fullListMeasured != null && fullListMeasured.layout.lineCount > 0) {
                val layout = fullListMeasured.layout
                val totalLines = layout.lineCount
                val tailExtra = fullListMeasured.tailExtraPx
                var startLine = 0
                var fragment = 0
                while (startLine < totalLines) {
                    coroutineContext.ensureActive()
                    val first = startLine == 0
                    val top = if (first) topExtra else 0f
                    val gapHere = if (current.isEmpty()) 0f else metrics.paragraphGapPx
                    val available = maxHeight - usedHeight - gapHere - top
                    val fitLines = fittingLineCountFrom(layout, startLine, available, tailExtra)
                    if (fitLines <= 0 && current.isNotEmpty()) {
                        flushPage()
                        continue
                    }
                    var takeLines = fitLines.coerceAtLeast(1).coerceAtMost(totalLines - startLine)
                    var endLineExclusive = startLine + takeLines
                    var last = endLineExclusive >= totalLines
                    var bottomHere = if (last) bottomExtra else 0f
                    var pieceHeight = computeLineRangeHeightPx(layout, startLine, endLineExclusive, tailExtra)
                    if (last && pieceHeight + bottomHere > available) {
                        if (current.isNotEmpty()) {
                            flushPage()
                            continue
                        } else if (takeLines > 1) {
                            takeLines -= 1
                            endLineExclusive = startLine + takeLines
                            last = false
                            bottomHere = 0f
                            pieceHeight = computeLineRangeHeightPx(layout, startLine, endLineExclusive, tailExtra)
                        }
                    }
                    val displayStart = layout.getLineStart(startLine)
                    val displayEnd = layout.getLineEnd(endLineExclusive - 1, visibleEnd = false)
                    val srcStart = safeUtf16Cut(block.text, fullListMeasured.displayToSourceOffset(displayStart))
                    val srcEnd =
                        safeUtf16Cut(block.text, fullListMeasured.displayToSourceOffset(displayEnd))
                            .coerceIn(srcStart, block.text.length)
                    val piece =
                        if (first && last) {
                            block
                        } else {
                            block.copy(
                                index = block.index * 100 + fragment,
                                text = block.text.substring(srcStart, srcEnd),
                                spans = rebaseIrSpans(block.spans, srcStart, srcEnd),
                                typography = sliceParagraphTypography(paragraph, first, last),
                                layoutGroup =
                                    block.layoutGroup?.let {
                                        it.copy(isFirstInGroup = it.isFirstInGroup && first, isLastInGroup = it.isLastInGroup && last)
                                    },
                                isContinuation = block.isContinuation || !first,
                                continuesOnNextPage = !last,
                                continuationPreview = "",
                                maxDisplayLines = Int.MAX_VALUE,
                            )
                        }
                    if (current.isEmpty()) {
                        currentStartCharOffset = blockCharOffset + srcStart
                        currentStartBlockOffset = srcStart
                    }
                    val topOffsetPx = if (startLine == 0) 0f else layout.getLineTop(startLine)
                    currentBlockSlices[piece.index] =
                        BlockLineSlice(
                            layout = layout,
                            startLine = startLine,
                            endLineExclusive = endLineExclusive,
                            displayText = fullListMeasured.displayText,
                            sliceHeightPx = pieceHeight,
                            topOffsetPx = topOffsetPx,
                            tailExtraPx = tailExtra,
                            hasMoreLines = !last,
                            sourceStartChar = srcStart,
                            sourceEndChar = srcEnd,
                            measuredWidthPx = fullListMeasured.measuredWidthPx,
                        )
                    usedHeight += gapHere + top + pieceHeight + bottomHere
                    current += piece
                    startLine = endLineExclusive
                    fragment += 1
                    if (!last) {
                        flushPage()
                    }
                }
            } else {
                val width = (effectiveParagraphWidthUnits(paragraph, metrics) - 2.0 - block.marker.length * 0.5).coerceAtLeast(4.0)
                var start = 0
                var fragment = 0
                while (start < block.text.length) {
                    coroutineContext.ensureActive()
                    val first = fragment == 0
                    val top = if (first) topExtra else 0f
                    val gapHere = if (current.isEmpty()) 0f else metrics.paragraphGapPx
                    val available = maxHeight - usedHeight - gapHere - top
                    val lines = floor((available / lineHeight).toDouble()).toInt()
                    val initialWindow = (width * lines.coerceAtLeast(1) * 8).toInt().coerceAtLeast(256)
                    var windowEnd =
                        safeUtf16Cut(block.text, (start.toLong() + initialWindow).coerceAtMost(block.text.length.toLong()).toInt())
                    var remaining = block.text.substring(start, windowEnd)
                    var spans = rebaseIrSpans(block.spans, start, windowEnd)
                    var measured = paragraphMeasurer?.measureListItem(block, remaining, spans, first, metrics)
                    var needed = measured?.lineCount ?: estimateWrappedLines(remaining, width)
                    var height = measured?.let(::measuredLayoutHeightPx) ?: needed * lineHeight
                    while (windowEnd < block.text.length && height + bottomExtra <= available) {
                        coroutineContext.ensureActive()
                        val size = (windowEnd - start).toLong()
                        windowEnd = safeUtf16Cut(block.text, (start + size * 2).coerceAtMost(block.text.length.toLong()).toInt())
                        remaining = block.text.substring(start, windowEnd)
                        spans = rebaseIrSpans(block.spans, start, windowEnd)
                        measured = paragraphMeasurer?.measureListItem(block, remaining, spans, first, metrics)
                        needed = measured?.lineCount ?: estimateWrappedLines(remaining, width)
                        height = measured?.let(::measuredLayoutHeightPx) ?: needed * lineHeight
                    }
                    val fitting = measured?.let { fittingLineCount(it, available) } ?: lines
                    if ((fitting < 1 || (needed <= fitting && height + bottomExtra > available)) && current.isNotEmpty()) {
                        flushPage()
                        continue
                    }
                    val whole = windowEnd == block.text.length && needed <= fitting.coerceAtLeast(1) && height + bottomExtra <= available
                    val takeLines = fitting.coerceAtLeast(1).coerceAtMost(needed)
                    val proposedCut =
                        if (whole) {
                            remaining.length
                        } else {
                            measured?.getLineEnd(takeLines - 1, visibleEnd = false)?.coerceIn(1, remaining.length)
                                ?: takePrefixForLines(remaining, takeLines, width).coerceAtLeast(1)
                        }
                    val rawCut = safeUtf16Cut(remaining, proposedCut)
                    var headEnd = rawCut
                    if (!whole) {
                        if (headEnd > 0 && remaining[headEnd - 1] == '\n') headEnd--
                        while (headEnd > 0 && (remaining[headEnd - 1] == ' ' || remaining[headEnd - 1] == '\t')) headEnd--
                    }
                    val head = remaining.substring(0, headEnd)
                    var next = rawCut
                    while (next < remaining.length && (remaining[next] == ' ' || remaining[next] == '\t')) next++
                    val nextStart = start + next
                    val last = nextStart == block.text.length
                    val tail =
                        block.text.substring(
                            nextStart,
                            (nextStart.toLong() + CONTINUATION_PREVIEW_MAX_CHARS).coerceAtMost(block.text.length.toLong()).toInt(),
                        )
                    var preview =
                        if (last || (rawCut > 0 && remaining[rawCut - 1] == '\n')) {
                            ""
                        } else {
                            buildParagraphContinuationPreview(remaining, head, tail)
                        }
                    if (measured != null && preview.isNotEmpty()) {
                        val headLayout =
                            paragraphMeasurer?.measureListItem(
                                block,
                                head,
                                rebaseIrSpans(block.spans, start, start + head.length),
                                first,
                                metrics,
                                preview,
                                takeLines,
                            )
                        if (headLayout == null || headLayout.getLineEnd(headLayout.lineCount - 1, visibleEnd = false) < head.length) {
                            preview = ""
                        }
                    }
                    val piece =
                        if (first && last) {
                            block
                        } else {
                            block.copy(
                                index = block.index * 100 + fragment,
                                text = head,
                                spans = rebaseIrSpans(block.spans, start, start + head.length),
                                typography = sliceParagraphTypography(paragraph, first, last),
                                layoutGroup =
                                    block.layoutGroup?.let {
                                        it.copy(isFirstInGroup = it.isFirstInGroup && first, isLastInGroup = it.isLastInGroup && last)
                                    },
                                isContinuation = block.isContinuation || !first,
                                continuesOnNextPage = !last,
                                continuationPreview = preview,
                                maxDisplayLines = if (preview.isNotEmpty() && measured != null) takeLines else Int.MAX_VALUE,
                            )
                        }
                    if (current.isEmpty()) {
                        currentStartCharOffset = blockCharOffset + start
                        currentStartBlockOffset = start
                    }
                    val pieceHeight =
                        if (last) {
                            height
                        } else if (measured != null) {
                            measured.getLineBottom(takeLines - 1) + layoutTailExtraPx(measured)
                        } else {
                            takeLines * lineHeight
                        }
                    usedHeight += gapHere + top + pieceHeight + if (last) bottomExtra else 0f
                    current += piece
                    if (last) break
                    flushPage()
                    start = nextStart
                    fragment++
                }
            }
        } else if (block is TextBlock.Table && block.rows.isNotEmpty()) {
            val density = metrics.density.coerceAtLeast(1f)
            val stickyHeaderRichRows = extractLeadingHeaderRows(block)

            fun estimatedRowHeight(row: List<String>): Float {
                val width = (metrics.widthUnitsPerLine / row.size.coerceAtLeast(1) - 1.0).coerceAtLeast(4.0)
                val lines = row.maxOfOrNull { estimateWrappedLines(it, width) } ?: 1
                return lines * metrics.lineHeightPx * 0.88f + 14f * density
            }
            var rowCursor = 0
            var sourceOffset = 0
            var subIdx = 0
            val stickyHeaderEstHeight =
                if (stickyHeaderRichRows.isEmpty()) {
                    0f
                } else {
                    paragraphMeasurer?.measureTableHeight(block, 0, stickyHeaderRichRows.size, metrics, TableMeasureCache())
                        ?: (
                            2f * density +
                                stickyHeaderRichRows.sumOf { row -> estimatedRowHeight(row.map { it.text }).toDouble() }.toFloat()
                        )
                }
            val allowStickyHeader = stickyHeaderRichRows.isNotEmpty() && stickyHeaderEstHeight < maxHeight * 0.5f
            while (rowCursor < block.rows.size) {
                coroutineContext.ensureActive()
                val gapHere = if (current.isEmpty()) 0f else metrics.paragraphGapPx
                val available = maxHeight - usedHeight - gapHere
                val cache = TableMeasureCache()
                val repeatHeaderHere =
                    if (rowCursor > 0 && allowStickyHeader) stickyHeaderRichRows else emptyList()

                fun candidateHeight(
                    end: Int,
                    headerRows: List<List<TextTableCell>>,
                ): Float {
                    val rowsHeight =
                        paragraphMeasurer?.measureTableHeight(
                            block = block,
                            start = rowCursor,
                            end = end,
                            metrics = metrics,
                            cache = cache,
                            repeatedHeaderRows = headerRows,
                        ) ?: (
                            2f * density +
                                headerRows.sumOf { row -> estimatedRowHeight(row.map { it.text }).toDouble() }.toFloat() +
                                (rowCursor until end).sumOf { estimatedRowHeight(block.rows[it]).toDouble() }.toFloat()
                        )
                    return rowsHeight + extraBlockVerticalPaddingPx(null, block.layoutGroup, metrics)
                }
                var activeHeaderRows = repeatHeaderHere
                var end = rowCursor
                var height = 2f * density
                // Every row has at least its vertical padding. Check candidate chunks in a binary
                // search, keeping the largest verified fit even if column widths change on slicing.
                var low = rowCursor + 1
                var high = minOf(block.rows.size, rowCursor + (available / (14f * density)).toInt().coerceAtLeast(1))
                while (low <= high) {
                    val middle = low + (high - low) / 2
                    val candidate = candidateHeight(middle, activeHeaderRows)
                    if (candidate <= available) {
                        end = middle
                        height = candidate
                        low = middle + 1
                    } else {
                        high = middle - 1
                    }
                }
                if (end == rowCursor && activeHeaderRows.isNotEmpty()) {
                    // If the repeated header prevents even 1 body row from fitting on this continuation
                    // page, fall back cleanly to the body row alone rather than overflowing.
                    val bodyOnlyHeight = candidateHeight(rowCursor + 1, emptyList())
                    if (bodyOnlyHeight <= available) {
                        activeHeaderRows = emptyList()
                        end = rowCursor + 1
                        height = bodyOnlyHeight
                    }
                }
                if (end == rowCursor && current.isNotEmpty()) {
                    flushPage()
                    continue
                }
                if (end == rowCursor) {
                    // An individual row can exceed the viewport. Keep it intact and make progress.
                    end++
                    val withHeader = if (activeHeaderRows.isNotEmpty()) candidateHeight(end, activeHeaderRows) else Float.POSITIVE_INFINITY
                    if (activeHeaderRows.isNotEmpty() && withHeader > available) {
                        activeHeaderRows = emptyList()
                    }
                    height = candidateHeight(end, activeHeaderRows)
                }
                val chunkRows = block.rows.subList(rowCursor, end)
                val piece =
                    if (rowCursor == 0 && end == block.rows.size) {
                        block
                    } else {
                        sliceTableRows(block, rowCursor, end, subIdx)
                    }
                if (activeHeaderRows.isNotEmpty()) {
                    currentRepeatedTableHeaders[piece.index] = activeHeaderRows
                }
                if (current.isEmpty()) {
                    currentStartCharOffset = blockCharOffset + sourceOffset
                    currentStartBlockOffset = sourceOffset
                }
                usedHeight += gapHere + height
                current += piece
                sourceOffset += chunkRows.sumOf { row -> row.sumOf { it.length } }
                rowCursor = end
                subIdx++
                if (rowCursor < block.rows.size) flushPage()
            }
        } else if (block is TextBlock.CodeBlock && block.code.isNotEmpty()) {
            val fullCodeMeasured = paragraphMeasurer?.measureCodeBlockLayout(block, metrics)
            if (fullCodeMeasured != null && fullCodeMeasured.layout.lineCount > 0) {
                val layout = fullCodeMeasured.layout
                val totalLines = layout.lineCount
                val tailExtra = fullCodeMeasured.tailExtraPx
                val codeOverhead = fullCodeMeasured.verticalPadPx
                val extraVertical = extraBlockVerticalPaddingPx(null, block.layoutGroup, metrics)
                var startLine = 0
                var subIdx = 0
                while (startLine < totalLines) {
                    coroutineContext.ensureActive()
                    val gapHere = if (current.isEmpty()) 0f else metrics.paragraphGapPx
                    val availHeight = maxHeight - usedHeight - gapHere - codeOverhead - extraVertical
                    val fitLines = fittingLineCountFrom(layout, startLine, availHeight, tailExtra)
                    if (fitLines <= 0 && current.isNotEmpty()) {
                        flushPage()
                        continue
                    }
                    val takeLines = fitLines.coerceAtLeast(1).coerceAtMost(totalLines - startLine)
                    val endLineExclusive = startLine + takeLines
                    val isFirstSlice = startLine == 0
                    val isLastSlice = endLineExclusive >= totalLines
                    val srcStart = safeUtf16Cut(block.code, layout.getLineStart(startLine))
                    val srcEnd =
                        safeUtf16Cut(block.code, layout.getLineEnd(endLineExclusive - 1, visibleEnd = false))
                            .coerceIn(srcStart, block.code.length)
                    val chunkCode = block.code.substring(srcStart, srcEnd)
                    val piece =
                        if (isFirstSlice && isLastSlice) {
                            block
                        } else {
                            block.copy(index = block.index * 100 + subIdx, code = chunkCode)
                        }
                    val sliceHeight = computeLineRangeHeightPx(layout, startLine, endLineExclusive, tailExtra)
                    if (current.isEmpty()) {
                        currentStartCharOffset = blockCharOffset + srcStart
                        currentStartBlockOffset = srcStart
                    }
                    val topOffsetPx = if (startLine == 0) 0f else layout.getLineTop(startLine)
                    currentBlockSlices[piece.index] =
                        BlockLineSlice(
                            layout = layout,
                            startLine = startLine,
                            endLineExclusive = endLineExclusive,
                            displayText = fullCodeMeasured.displayText,
                            sliceHeightPx = sliceHeight,
                            topOffsetPx = topOffsetPx,
                            tailExtraPx = tailExtra,
                            hasMoreLines = !isLastSlice,
                            sourceStartChar = srcStart,
                            sourceEndChar = srcEnd,
                            measuredWidthPx = fullCodeMeasured.measuredWidthPx,
                            isCodeLayout = true,
                        )
                    usedHeight += gapHere + codeOverhead + sliceHeight + extraVertical
                    current += piece
                    startLine = endLineExclusive
                    subIdx += 1
                    if (!isLastSlice) {
                        flushPage()
                    }
                }
            } else if (block.code.contains('\n')) {
                val codeLines = block.code.split('\n')
                val codeLineHeight = (metrics.lineHeightPx * 0.9f).coerceAtLeast(14f)
                val codeOverhead = 20f * metrics.density.coerceAtLeast(1f)
                var lineCursor = 0
                var sourceOffset = 0
                var subIdx = 0
                while (lineCursor < codeLines.size) {
                    val availHeight = maxHeight - usedHeight - (if (current.isEmpty()) 0f else metrics.paragraphGapPx)
                    val maxCodeLinesHere = floor(((availHeight - codeOverhead) / codeLineHeight).toDouble()).toInt()
                    if (maxCodeLinesHere < 1 && current.isNotEmpty()) {
                        flushPage()
                        continue
                    }
                    val takeLines = maxCodeLinesHere.coerceAtLeast(1).coerceAtMost(codeLines.size - lineCursor)
                    val chunkCode = codeLines.subList(lineCursor, lineCursor + takeLines).joinToString("\n")
                    val piece =
                        if (lineCursor == 0 && takeLines == codeLines.size) {
                            block
                        } else {
                            block.copy(index = block.index * 100 + subIdx, code = chunkCode)
                        }
                    if (current.isEmpty()) {
                        currentStartCharOffset = blockCharOffset + sourceOffset
                        currentStartBlockOffset = sourceOffset
                    }
                    sourceOffset += chunkCode.length + if (lineCursor + takeLines < codeLines.size) 1 else 0
                    usedHeight += (if (current.isEmpty()) 0f else metrics.paragraphGapPx) + takeLines * codeLineHeight + codeOverhead
                    current += piece
                    lineCursor += takeLines
                    subIdx += 1
                    if (lineCursor < codeLines.size) {
                        flushPage()
                    }
                }
            } else {
                val blockHeight =
                    paragraphMeasurer?.measureOtherTextBlockHeightPx(block, metrics)
                        ?: estimateOtherBlockHeight(block, metrics)
                if (current.isNotEmpty() && usedHeight + gap + blockHeight > maxHeight) {
                    flushPage()
                }
                if (current.isEmpty()) {
                    currentStartCharOffset = blockCharOffset
                    currentStartBlockOffset = 0
                }
                usedHeight += (if (current.isEmpty()) 0f else metrics.paragraphGapPx) + blockHeight
                current += block
            }
        } else {
            val blockHeight =
                if (block is TextBlock.Image) {
                    estimateImageBlockHeightPx(block, metrics, paragraphMeasurer?.measureImageCaptionHeightPx(block))
                } else {
                    paragraphMeasurer?.measureOtherTextBlockHeightPx(block, metrics)
                        ?: estimateOtherBlockHeight(block, metrics)
                }
            if (current.isNotEmpty() && usedHeight + gap + blockHeight > maxHeight) {
                flushPage()
            }
            if (current.isEmpty()) {
                currentStartCharOffset = blockCharOffset
                currentStartBlockOffset = 0
            }
            usedHeight += (if (current.isEmpty()) 0f else metrics.paragraphGapPx) + blockHeight
            current += block
        }
        nextCharOffsetForLine +=
            when (block) {
                is TextBlock.Heading -> block.text.length
                is TextBlock.Paragraph -> block.text.length
                is TextBlock.ListItem -> block.text.length
                is TextBlock.BlockQuote -> block.text.length
                is TextBlock.CodeBlock -> block.code.length
                is TextBlock.ThematicBreak, is TextBlock.PageBreak -> 0
                is TextBlock.Image -> block.visibleCaption.length
                is TextBlock.Table -> block.rows.sumOf { r -> r.sumOf { it.length } }
                is TextBlock.Svg -> block.alt.length
                is TextBlock.Math -> block.source.length
            }
    }
    flushPage()
    return pages.ifEmpty { listOf(RenderedPage(emptyList(), 0, 0, 0.0)) }
}

private fun rebaseIrSpans(
    spans: List<IrTextSpan>,
    sliceStart: Int,
    sliceEnd: Int,
): List<IrTextSpan> {
    if (spans.isEmpty() || sliceEnd <= sliceStart) return emptyList()
    val out = ArrayList<IrTextSpan>(spans.size)
    for (span in spans) {
        val clippedStart = maxOf(span.start, sliceStart)
        val clippedEnd = minOf(span.end, sliceEnd)
        if (clippedEnd > clippedStart) {
            out +=
                span.copy(
                    start = clippedStart - sliceStart,
                    end = clippedEnd - sliceStart,
                )
        }
    }
    return out
}

private fun withoutFirstLineIndent(block: TextBlock.Paragraph): IrTypographyRecord? =
    sliceParagraphTypography(block, isFirstSlice = false, isLastSlice = true)

private fun sliceParagraphTypography(
    block: TextBlock.Paragraph,
    isFirstSlice: Boolean,
    isLastSlice: Boolean,
): IrTypographyRecord? {
    val typo = block.typography ?: return null
    if (isFirstSlice && isLastSlice) return typo
    var flags = typo.presentFlags
    var indent = typo.textIndent
    var marginTop = typo.marginTop
    var marginBottom = typo.marginBottom
    if (!isFirstSlice) {
        flags = flags or IrTypographyFlags.TEXT_INDENT
        indent = com.linleon.reader.model.IrCssLength.ZERO
        flags = flags and IrTypographyFlags.MARGIN_TOP.inv()
        marginTop = com.linleon.reader.model.IrCssLength.ZERO
    }
    if (!isLastSlice) {
        flags = flags and IrTypographyFlags.MARGIN_BOTTOM.inv()
        marginBottom = com.linleon.reader.model.IrCssLength.ZERO
    }
    return typo.copy(
        presentFlags = flags,
        textIndent = indent,
        marginTop = marginTop,
        marginBottom = marginBottom,
    )
}

/** Keep a surrogate pair on the same page even when the fallback wraps an unbroken token. */
private fun safeUtf16Cut(
    text: String,
    proposed: Int,
): Int {
    if (proposed <= 0 || proposed >= text.length) return proposed
    if (!text[proposed - 1].isHighSurrogate() || !text[proposed].isLowSurrogate()) return proposed
    return if (proposed > 1) proposed - 1 else proposed + 1
}

private fun visualCharWidth(ch: Char): Double =
    when {
        ch.code in 0x2E80..0x9FFF || ch.code in 0xFF00..0xFFEF || ch.code in 0x3000..0x303F -> 1.0
        ch == ' ' || ch == '\t' -> 0.30
        ch in "ilftjrI.,;:'!|()`" -> 0.29
        ch in "mwMW@%" -> 0.80
        ch in 'A'..'Z' -> 0.65
        ch.code in 0x21..0x7E -> 0.50
        else -> 0.82
    }

private fun isCjkBreakableChar(ch: Char): Boolean {
    val code = ch.code
    return code in 0x2E80..0x9FFF ||
        code in 0xAC00..0xD7AF ||
        code in 0xF900..0xFAFF ||
        code in 0xFF00..0xFFEF ||
        code in 0x3000..0x30FF
}

internal fun estimateWrappedLines(
    text: String,
    widthUnitsPerLine: Double,
    firstLineIndentUnits: Double = 0.0,
): Int {
    if (text.isEmpty()) return 1
    var lines = 1
    var col = firstLineIndentUnits.coerceIn(0.0, widthUnitsPerLine * 0.5)
    var idx = 0
    while (idx < text.length) {
        val ch = text[idx]
        if (ch == '\n') {
            lines += 1
            col = 0.0
            idx += 1
        } else if (ch == ' ' || ch == '\t') {
            val w = visualCharWidth(ch)
            if (col > 0.0) {
                if (col + w > widthUnitsPerLine) {
                    lines += 1
                    col = 0.0
                } else {
                    col += w
                }
            }
            idx += 1
        } else if (isCjkBreakableChar(ch)) {
            val w = visualCharWidth(ch)
            if (col > 0.0 && col + w > widthUnitsPerLine) {
                lines += 1
                col = w
            } else {
                col += w
            }
            idx += 1
        } else {
            var tokenEnd = idx
            var tokenWidth = 0.0
            while (tokenEnd < text.length) {
                val tc = text[tokenEnd]
                if (tc == '\n' || tc == ' ' || tc == '\t' || isCjkBreakableChar(tc)) break
                tokenWidth += visualCharWidth(tc)
                tokenEnd += 1
                if ((tc == '-' || tc == '\u2014' || tc == '/') && tokenEnd > idx + 1) break
            }
            if (col + tokenWidth <= widthUnitsPerLine) {
                col += tokenWidth
            } else if (tokenWidth <= widthUnitsPerLine) {
                lines += 1
                col = tokenWidth
            } else {
                if (col > 0.0) {
                    lines += 1
                    col = 0.0
                }
                var cIdx = idx
                while (cIdx < tokenEnd) {
                    val w = visualCharWidth(text[cIdx])
                    if (col > 0.0 && col + w > widthUnitsPerLine) {
                        lines += 1
                        col = w
                    } else {
                        col += w
                    }
                    cIdx += 1
                }
            }
            idx = tokenEnd
        }
    }
    return lines
}

internal fun takePrefixForLines(
    text: String,
    maxLines: Int,
    widthUnitsPerLine: Double,
    firstLineIndentUnits: Double = 0.0,
): Int {
    if (text.isEmpty() || maxLines <= 0) return 0
    var lines = 1
    var col = firstLineIndentUnits.coerceIn(0.0, widthUnitsPerLine * 0.5)
    var idx = 0
    while (idx < text.length) {
        val ch = text[idx]
        if (ch == '\n') {
            if (lines >= maxLines) return idx + 1
            lines += 1
            col = 0.0
            idx += 1
        } else if (ch == ' ' || ch == '\t') {
            val w = visualCharWidth(ch)
            if (col > 0.0) {
                if (col + w > widthUnitsPerLine) {
                    if (lines >= maxLines) return idx + 1
                    lines += 1
                    col = 0.0
                } else {
                    col += w
                }
            }
            idx += 1
        } else if (isCjkBreakableChar(ch)) {
            val w = visualCharWidth(ch)
            if (col > 0.0 && col + w > widthUnitsPerLine) {
                if (lines >= maxLines) return idx
                lines += 1
                col = w
            } else {
                col += w
            }
            idx += 1
        } else {
            var tokenEnd = idx
            var tokenWidth = 0.0
            while (tokenEnd < text.length) {
                val tc = text[tokenEnd]
                if (tc == '\n' || tc == ' ' || tc == '\t' || isCjkBreakableChar(tc)) break
                tokenWidth += visualCharWidth(tc)
                tokenEnd += 1
                if ((tc == '-' || tc == '\u2014' || tc == '/') && tokenEnd > idx + 1) break
            }
            if (col + tokenWidth <= widthUnitsPerLine) {
                col += tokenWidth
            } else if (tokenWidth <= widthUnitsPerLine) {
                if (lines >= maxLines) return idx
                lines += 1
                col = tokenWidth
            } else {
                if (col > 0.0) {
                    if (lines >= maxLines) return idx
                    lines += 1
                    col = 0.0
                }
                var cIdx = idx
                while (cIdx < tokenEnd) {
                    val w = visualCharWidth(text[cIdx])
                    if (col > 0.0 && col + w > widthUnitsPerLine) {
                        if (lines >= maxLines) return cIdx
                        lines += 1
                        col = w
                    } else {
                        col += w
                    }
                    cIdx += 1
                }
            }
            idx = tokenEnd
        }
    }
    return text.length
}

private fun headingScaleForLevel(
    level: Int,
    baseScale: Float,
): Float =
    when (level) {
        1 -> (baseScale * 1.13f).coerceAtLeast(1.0f)
        2 -> baseScale
        3 -> (baseScale * 0.90f).coerceAtLeast(1.0f)
        else -> (baseScale * 0.83f).coerceAtLeast(1.0f)
    }

private fun estimateOtherBlockHeight(
    block: TextBlock,
    metrics: PageMetrics,
): Float {
    val extraVertical = extraBlockVerticalPaddingPx(block.typographyOrNull(), block.layoutGroupOrNull(), metrics)
    val baseHeight =
        when (block) {
            is TextBlock.Heading -> {
                val scale = headingScaleForLevel(block.level, metrics.headingSizeScale)
                val lines = estimateWrappedLines(block.text, (metrics.widthUnitsPerLine / scale).coerceAtLeast(4.0))
                lines * metrics.lineHeightPx * scale +
                    metrics.lineHeightPx * (metrics.chapterTitleTopMarginLines + metrics.chapterTitleBottomMarginLines)
            }
            is TextBlock.ListItem ->
                estimateWrappedLines(block.text, (metrics.widthUnitsPerLine - 2.0).coerceAtLeast(6.0)) *
                    metrics.lineHeightPx
            is TextBlock.BlockQuote ->
                estimateWrappedLines(block.text, (metrics.widthUnitsPerLine - 1.5).coerceAtLeast(6.0)) *
                    metrics.lineHeightPx
            is TextBlock.CodeBlock ->
                ceil((block.code.count { it == '\n' } + 1).toDouble()).toFloat() * metrics.lineHeightPx * 0.9f +
                    20f * metrics.density.coerceAtLeast(1f)
            is TextBlock.ThematicBreak -> metrics.lineHeightPx * 0.8f
            is TextBlock.PageBreak -> 0f
            is TextBlock.Paragraph ->
                estimateWrappedLines(block.text, effectiveParagraphWidthUnits(block, metrics)) *
                    effectiveParagraphLineHeightPx(block, metrics)
            is TextBlock.Image -> estimateImageBlockHeightPx(block, metrics)
            is TextBlock.Table -> block.rows.size * metrics.lineHeightPx * 1.4f + 24f * metrics.density.coerceAtLeast(1f)
            is TextBlock.Svg -> estimateSvgBlockHeightPx(block, metrics)
            is TextBlock.Math -> if (block.display) metrics.lineHeightPx * 2.6f else metrics.lineHeightPx * 1.4f
        }
    return baseHeight + extraVertical
}

private data class ParsedInlineText(
    val annotated: AnnotatedString,
    val links: List<String>,
)

private fun parseInlineMarkdown(
    raw: String,
    linkColor: Color,
): ParsedInlineText {
    val links = mutableListOf<String>()
    val tokenRegex = Regex("""(\*\*([^*]+)\*\*|\*([^*]+)\*|_([^_]+)_|`([^`]+)`|\[([^\]]+)]\(([^)]+)\))""")
    val annotated =
        buildAnnotatedString {
            var cursor = 0
            for (match in tokenRegex.findAll(raw)) {
                if (match.range.first > cursor) {
                    append(raw.substring(cursor, match.range.first))
                }
                val start = length
                when {
                    match.groupValues[2].isNotEmpty() -> {
                        append(match.groupValues[2])
                        addStyle(SpanStyle(fontWeight = FontWeight.Bold), start, length)
                    }
                    match.groupValues[3].isNotEmpty() -> {
                        append(match.groupValues[3])
                        addStyle(SpanStyle(fontStyle = FontStyle.Italic), start, length)
                    }
                    match.groupValues[4].isNotEmpty() -> {
                        append(match.groupValues[4])
                        addStyle(SpanStyle(fontStyle = FontStyle.Italic), start, length)
                    }
                    match.groupValues[5].isNotEmpty() -> {
                        append(match.groupValues[5])
                        addStyle(SpanStyle(fontFamily = FontFamily.Monospace), start, length)
                    }
                    match.groupValues[6].isNotEmpty() -> {
                        val url = match.groupValues[7]
                        links += url
                        append(match.groupValues[6])
                        addStyle(
                            SpanStyle(
                                color = linkColor,
                                textDecoration = TextDecoration.Underline,
                            ),
                            start,
                            length,
                        )
                        val annotation =
                            if (url.startsWith("#")) {
                                "${INTERNAL_LINK_PREFIX}0:${url.removePrefix("#")}"
                            } else {
                                "$EXTERNAL_LINK_PREFIX$url"
                            }
                        addStringAnnotation(
                            tag = LINK_ANNOTATION_TAG,
                            annotation = annotation,
                            start = start,
                            end = length,
                        )
                    }
                }
                cursor = match.range.last + 1
            }
            if (cursor < raw.length) {
                append(raw.substring(cursor))
            }
        }
    return ParsedInlineText(annotated, links)
}

internal fun groupHeadingWithFollowingBlock(blocks: List<TextBlock>): List<List<TextBlock>> {
    val groups = mutableListOf<List<TextBlock>>()
    var i = 0
    while (i < blocks.size) {
        val current = blocks[i]
        val next = blocks.getOrNull(i + 1)
        if (current is TextBlock.Heading && next != null && next !is TextBlock.Heading) {
            groups += listOf(current, next)
            i += 2
        } else {
            groups += listOf(current)
            i += 1
        }
    }
    return groups
}

internal fun resolvePageForAnchor(
    pages: List<RenderedPage>,
    lineIndex: Int,
    charOffsetInLine: Int,
): Int {
    if (pages.isEmpty()) return 0
    var best = 0
    for (i in pages.indices) {
        val p = pages[i]
        if (p.firstLineIndex < lineIndex || (p.firstLineIndex == lineIndex && p.charOffsetInLine <= charOffsetInLine)) {
            best = i
        } else {
            break
        }
    }
    return best
}

internal fun resolvePageForLocator(
    pages: List<RenderedPage>,
    locator: LocatorData?,
): Int {
    if (pages.isEmpty() || locator == null) return 0
    resolveDurablePageForLocator(pages, locator)?.let { return it }
    if (locator.href.startsWith("line:")) {
        val line = locator.href.removePrefix("line:").toIntOrNull()
        if (line != null) return resolvePageForAnchor(pages, line, locator.position ?: 0)
    }
    val prog = locator.totalProgression ?: locator.progression ?: 0.0
    return (prog * (pages.size - 1)).toInt().coerceIn(0, pages.lastIndex)
}

internal fun resolveInitialBlockIndex(
    blocks: List<TextBlock>,
    locator: LocatorData?,
    characterOffsets: IntArray = textBlockCharacterOffsets(blocks),
): Int {
    if (blocks.isEmpty() || locator == null) return 0
    resolveDurableBlockIndexForLocator(blocks, locator)?.let { return it }
    if (locator.href.startsWith("line:")) {
        val line = locator.href.removePrefix("line:").toIntOrNull()
        if (line != null) {
            return resolveTextBlockIndexForAnchor(blocks, line, locator.position ?: 0, characterOffsets)
        }
    }
    val prog = locator.totalProgression ?: locator.progression ?: 0.0
    return progressionPageIndex(prog, blocks.size)
}

private const val ANCHOR_CONTEXT_LEN = 32

internal fun buildLocatorForBlock(
    href: String,
    mimeType: String,
    title: String?,
    progression: Double,
    totalProgression: Double,
    position: Int?,
    firstBlock: TextBlock?,
    localUtf16Offset: Int,
    contextBlocks: List<TextBlock> = emptyList(),
): LocatorData {
    val snippet = firstBlock?.let(::extractExcerpt)?.takeIf { it.isNotEmpty() }
    val (textBefore, textAfter) =
        if (firstBlock != null) {
            extractAnchorContext(contextBlocks, firstBlock, localUtf16Offset, snippet)
        } else {
            null to null
        }
    val irBlock =
        if (firstBlock != null &&
            firstBlock.sourceChapterIndex >= 0 &&
            (firstBlock.sourceBlockId.isNotBlank() || firstBlock.sourceBlockIndex >= 0)
        ) {
            firstBlock
        } else {
            null
        }
    val clampedOffset =
        if (irBlock != null) {
            val fullText =
                resolveOriginalBlockText(contextBlocks, irBlock)
                    ?: extractExcerptFull(irBlock)
            clampUtf16Offset(fullText, localUtf16Offset)
        } else {
            null
        }
    return LocatorData(
        href = href,
        type = mimeType,
        title = title,
        progression = progression,
        totalProgression = totalProgression,
        position = position,
        highlightText = snippet,
        textBefore = textBefore,
        textAfter = textAfter,
        chapterIndex = irBlock?.sourceChapterIndex,
        blockId = irBlock?.sourceBlockId?.takeIf { it.isNotBlank() },
        blockIndex = irBlock?.sourceBlockIndex?.takeIf { it >= 0 },
        utf16Offset = clampedOffset,
        anchorVersion = if (irBlock != null) LocatorData.CURRENT_ANCHOR_VERSION else null,
    )
}

private fun resolveOriginalBlockText(
    contextBlocks: List<TextBlock>,
    target: TextBlock,
): String? {
    if (contextBlocks.isEmpty()) return null
    if (target.sourceChapterIndex >= 0 && (target.sourceBlockId.isNotBlank() || target.sourceBlockIndex >= 0)) {
        val matching =
            contextBlocks.filter { b ->
                b.sourceChapterIndex == target.sourceChapterIndex &&
                    (
                        (target.sourceBlockId.isNotBlank() && b.sourceBlockId == target.sourceBlockId) ||
                            (target.sourceBlockIndex >= 0 && b.sourceBlockIndex == target.sourceBlockIndex)
                    )
            }
        if (matching.size == 1) return extractExcerptFull(matching[0])
        if (matching.size > 1) return matching.joinToString("") { extractExcerptFull(it) }
    }
    val exact = contextBlocks.firstOrNull { it.index == target.index }
    return exact?.let(::extractExcerptFull)
}

private fun extractAnchorContext(
    contextBlocks: List<TextBlock>,
    firstBlock: TextBlock,
    localUtf16Offset: Int,
    highlight: String?,
): Pair<String?, String?> {
    val blockText = extractExcerptFull(firstBlock)
    val fullSource = resolveOriginalBlockText(contextBlocks, firstBlock) ?: blockText
    val safeOffset = clampUtf16Offset(fullSource, localUtf16Offset)
    val before =
        if (safeOffset > 0 && fullSource.isNotEmpty()) {
            val start = clampUtf16Offset(fullSource, (safeOffset - ANCHOR_CONTEXT_LEN).coerceAtLeast(0))
            fullSource.substring(start, safeOffset).takeIf { it.isNotBlank() }
        } else {
            val prevIdx =
                contextBlocks
                    .indexOfFirst { it.index == firstBlock.index }
                    .let { if (it >= 0) it else contextBlocks.indexOfFirst { b -> b.lineIndex == firstBlock.lineIndex } }
            contextBlocks
                .getOrNull(prevIdx - 1)
                ?.let(::extractExcerptFull)
                ?.takeIf { it.isNotBlank() }
                ?.let { prevText ->
                    val start = clampUtf16Offset(prevText, (prevText.length - ANCHOR_CONTEXT_LEN).coerceAtLeast(0))
                    prevText.substring(start)
                }
        }
    val highlightLen = highlight?.length ?: 0
    val afterStart = clampUtf16Offset(fullSource, (safeOffset + highlightLen).coerceAtMost(fullSource.length))
    val after =
        if (afterStart < fullSource.length) {
            val end = clampUtf16Offset(fullSource, (afterStart + ANCHOR_CONTEXT_LEN).coerceAtMost(fullSource.length))
            fullSource.substring(afterStart, end).takeIf { it.isNotBlank() }
        } else {
            val curIdx =
                contextBlocks
                    .indexOfLast { it.index == firstBlock.index }
                    .let { if (it >= 0) it else contextBlocks.indexOfLast { b -> b.lineIndex == firstBlock.lineIndex } }
            contextBlocks
                .getOrNull(curIdx + 1)
                ?.let(::extractExcerptFull)
                ?.takeIf { it.isNotBlank() }
                ?.let { nextText ->
                    val end = clampUtf16Offset(nextText, minOf(nextText.length, ANCHOR_CONTEXT_LEN))
                    nextText.substring(0, end)
                }
        }
    return before to after
}

private data class PageFragmentRef(
    val pageIndex: Int,
    val block: TextBlock,
    val startOffset: Int,
    val endOffset: Int,
)

private data class SourceBlockKey(
    val chapterIndex: Int,
    val blockIndex: Int,
    val blockId: String,
)

private fun resolveDurablePageForLocator(
    pages: List<RenderedPage>,
    locator: LocatorData,
): Int? {
    val targetChapter = locator.chapterIndex?.takeIf { it >= 0 }
    val targetBlockId = locator.blockId?.takeIf { it.isNotBlank() }
    val targetBlockIndex = locator.blockIndex?.takeIf { it >= 0 }
    val targetOffset = (locator.utf16Offset ?: locator.position ?: 0).coerceAtLeast(0)

    // Collect source-block fragment ranges across all pages so sliced paragraphs resolve accurately.
    val fragmentsByKey = LinkedHashMap<SourceBlockKey, MutableList<PageFragmentRef>>()
    val runningEndByKey = HashMap<SourceBlockKey, Int>()
    for (pageIdx in pages.indices) {
        val page = pages[pageIdx]
        for (block in page.blocks) {
            if (block.sourceChapterIndex < 0 && block.sourceBlockIndex < 0 && block.sourceBlockId.isBlank()) continue
            val key = SourceBlockKey(block.sourceChapterIndex, block.sourceBlockIndex, block.sourceBlockId)
            val slice = page.blockSlices[block.index]
            val baseLineOffset = (block as? TextBlock.Paragraph)?.lineOffset ?: 0
            val fragText = extractExcerptFull(block)
            val prevEnd = runningEndByKey[key] ?: 0
            val startOff =
                when {
                    slice != null -> baseLineOffset + slice.sourceStartChar
                    baseLineOffset > prevEnd -> baseLineOffset
                    else -> prevEnd
                }
            val endOff =
                if (slice != null) {
                    maxOf(startOff, baseLineOffset + slice.sourceEndChar)
                } else {
                    startOff + fragText.length
                }
            fragmentsByKey.getOrPut(key) { mutableListOf() } += PageFragmentRef(pageIdx, block, startOff, endOff)
            runningEndByKey[key] = maxOf(prevEnd, endOff)
        }
    }

    fun pickPageForFragments(fragments: List<PageFragmentRef>): Int? {
        if (fragments.isEmpty()) return null
        val combinedText = fragments.joinToString("") { extractExcerptFull(it.block) }
        if (!isAnchorSnippetCompatible(combinedText, targetOffset, locator.highlightText)) return null
        val containing =
            fragments.firstOrNull { ref ->
                targetOffset >= ref.startOffset && targetOffset < ref.endOffset
            }
        if (containing != null) return containing.pageIndex
        var best = fragments.first()
        for (ref in fragments) {
            if (ref.startOffset <= targetOffset) {
                best = ref
            } else {
                break
            }
        }
        return best.pageIndex
    }

    // Priority 1: chapterIndex + blockId + utf16Offset (with snippet similarity verification).
    if (targetChapter != null && targetBlockId != null) {
        val matching =
            fragmentsByKey.entries
                .filter { (k, _) -> k.chapterIndex == targetChapter && k.blockId == targetBlockId }
                .flatMap { it.value }
        pickPageForFragments(matching)?.let { return it }
    }

    // Priority 2: chapterIndex + blockIndex + utf16Offset (with snippet similarity verification).
    if (targetChapter != null && targetBlockIndex != null) {
        val matching =
            fragmentsByKey.entries
                .filter { (k, _) -> k.chapterIndex == targetChapter && k.blockIndex == targetBlockIndex }
                .flatMap { it.value }
        pickPageForFragments(matching)?.let { return it }
    }

    // Priority 3: quote-context fallback inside the same chapter (handles parser renumbering).
    if (!locator.highlightText.isNullOrBlank()) {
        val hasChapterScoped =
            targetChapter != null &&
                pages.any { p -> p.blocks.any { it.sourceChapterIndex == targetChapter } }
        var bestPage: Int? = null
        var bestScore = 0
        val targetProg = locator.totalProgression ?: locator.progression
        for (pageIdx in pages.indices) {
            val page = pages[pageIdx]
            for (block in page.blocks) {
                if (hasChapterScoped && block.sourceChapterIndex != targetChapter) continue
                val text = extractExcerptFull(block)
                if (text.isEmpty()) continue
                val scored =
                    scoreQuoteContextMatch(
                        blockText = text,
                        highlightText = locator.highlightText,
                        textBefore = locator.textBefore,
                        textAfter = locator.textAfter,
                    ) ?: continue
                val score = scored.first
                val better =
                    score > bestScore ||
                        (
                            score == bestScore &&
                                bestPage != null &&
                                targetProg != null &&
                                kotlin.math.abs(page.progression - targetProg) <
                                kotlin.math.abs(pages[bestPage].progression - targetProg)
                        )
                if (better) {
                    bestScore = score
                    bestPage = pageIdx
                }
            }
        }
        if (bestPage != null && bestScore >= 50) return bestPage
    }

    return null
}

private fun resolveDurableBlockIndexForLocator(
    blocks: List<TextBlock>,
    locator: LocatorData,
): Int? {
    val targetChapter = locator.chapterIndex?.takeIf { it >= 0 }
    val targetBlockId = locator.blockId?.takeIf { it.isNotBlank() }
    val targetBlockIndex = locator.blockIndex?.takeIf { it >= 0 }
    val targetOffset = (locator.utf16Offset ?: locator.position ?: 0).coerceAtLeast(0)

    fun pickBlock(indices: List<Int>): Int? {
        if (indices.isEmpty()) return null
        val combinedText = indices.joinToString("") { extractExcerptFull(blocks[it]) }
        if (!isAnchorSnippetCompatible(combinedText, targetOffset, locator.highlightText)) return null
        if (indices.size == 1) return indices[0]
        var cursor = 0
        for (idx in indices) {
            val block = blocks[idx]
            val base = (block as? TextBlock.Paragraph)?.lineOffset ?: cursor
            val len = extractExcerptFull(block).length
            if (targetOffset >= base && targetOffset < base + len) return idx
            cursor = maxOf(cursor, base + len)
        }
        return indices.lastOrNull { idx ->
            ((blocks[idx] as? TextBlock.Paragraph)?.lineOffset ?: 0) <= targetOffset
        } ?: indices.first()
    }

    // Priority 1: chapterIndex + blockId + utf16Offset (with snippet similarity verification).
    if (targetChapter != null && targetBlockId != null) {
        val matching =
            blocks.indices.filter { i ->
                blocks[i].sourceChapterIndex == targetChapter && blocks[i].sourceBlockId == targetBlockId
            }
        pickBlock(matching)?.let { return it }
    }

    // Priority 2: chapterIndex + blockIndex + utf16Offset (with snippet similarity verification).
    if (targetChapter != null && targetBlockIndex != null) {
        val matching =
            blocks.indices.filter { i ->
                blocks[i].sourceChapterIndex == targetChapter && blocks[i].sourceBlockIndex == targetBlockIndex
            }
        pickBlock(matching)?.let { return it }
    }

    // Priority 3: quote-context fallback inside the same chapter.
    if (!locator.highlightText.isNullOrBlank()) {
        val hasChapterScoped =
            targetChapter != null && blocks.any { it.sourceChapterIndex == targetChapter }
        var bestIdx: Int? = null
        var bestScore = 0
        val targetProg = locator.totalProgression ?: locator.progression
        for (i in blocks.indices) {
            val block = blocks[i]
            if (hasChapterScoped && block.sourceChapterIndex != targetChapter) continue
            val text = extractExcerptFull(block)
            if (text.isEmpty()) continue
            val scored =
                scoreQuoteContextMatch(
                    blockText = text,
                    highlightText = locator.highlightText,
                    textBefore = locator.textBefore,
                    textAfter = locator.textAfter,
                ) ?: continue
            val score = scored.first
            val better =
                score > bestScore ||
                    (
                        score == bestScore &&
                            bestIdx != null &&
                            targetProg != null &&
                            kotlin.math.abs(block.progression - targetProg) <
                            kotlin.math.abs(blocks[bestIdx].progression - targetProg)
                    )
            if (better) {
                bestScore = score
                bestIdx = i
            }
        }
        if (bestIdx != null && bestScore >= 50) return bestIdx
    }

    return null
}

private fun extractExcerpt(block: TextBlock): String =
    when (block) {
        is TextBlock.Heading -> block.text
        is TextBlock.Paragraph -> block.text
        is TextBlock.ListItem -> block.text
        is TextBlock.BlockQuote -> block.text
        is TextBlock.CodeBlock -> block.code
        is TextBlock.ThematicBreak, is TextBlock.PageBreak -> ""
        is TextBlock.Image -> block.visibleCaption.ifBlank { block.alt }
        is TextBlock.Table ->
            block.rows
                .firstOrNull()
                ?.joinToString(" | ")
                .orEmpty()
        is TextBlock.Svg -> block.alt
        is TextBlock.Math -> block.source
    }.take(MAX_EXCERPT_LEN)

private const val LINK_ANNOTATION_TAG = "reader_link"
private const val FOOTNOTE_LINK_PREFIX = "footnote:"
private const val TXT_INLINE_FOOTNOTE_PREFIX = "txtnote:"
private val TXT_INLINE_NOTE_REGEX = Regex("""[（\[【]注[：:]([^）\]】]{1,400})[）\]】]""")
private val TXT_NUMBERED_NOTE_REGEX = Regex("""\[(\d{1,3})]|【(\d{1,3})】|([①②③④⑤⑥⑦⑧⑨⑩⑪⑫⑬⑭⑮⑯⑰⑱⑲⑳])""")

private fun transformTxtBlocks(
    blocks: List<TextBlock>,
    options: com.linleon.reader.model.TxtTypographyOptions,
    chapterPageBreak: Boolean,
): List<TextBlock> {
    if (blocks.isEmpty()) return blocks
    val isMostlyCjk =
        if (options.firstLineIndentCjk) {
            val sample =
                blocks
                    .asSequence()
                    .filterIsInstance<TextBlock.Paragraph>()
                    .take(12)
                    .joinToString("\n") { it.text }
                    .take(500)
            com.linleon.reader.model.TxtTypographyTransformer
                .looksLikeCjkText(sample)
        } else {
            false
        }
    val output = ArrayList<TextBlock>(blocks.size + 16)
    var nextIndex = 0
    for (block in blocks) {
        if (chapterPageBreak && block is TextBlock.Heading && output.isNotEmpty()) {
            output +=
                TextBlock.PageBreak(
                    index = nextIndex++,
                    lineIndex = block.lineIndex,
                    progression = block.progression,
                )
        }
        when (block) {
            is TextBlock.Paragraph -> {
                val transformed =
                    com.linleon.reader.model.TxtTypographyTransformer.transformLine(
                        text = block.text,
                        options = options.copy(firstLineIndentCjk = options.firstLineIndentCjk && isMostlyCjk),
                    )
                val prev = output.lastOrNull()
                if (
                    options.autoReflowHardWraps &&
                    prev is TextBlock.Paragraph &&
                    prev.lineIndex + 1 == block.lineIndex &&
                    shouldMergeHardWrappedParagraphs(prev.text, transformed)
                ) {
                    val merged =
                        if (prev.text.isNotEmpty() &&
                            transformed.isNotEmpty() &&
                            prev.text.last().code < 128 &&
                            transformed.first().code < 128 &&
                            !prev.text.last().isWhitespace() &&
                            !transformed.first().isWhitespace()
                        ) {
                            "${prev.text} $transformed"
                        } else {
                            prev.text + transformed
                        }
                    output[output.lastIndex] = prev.copy(text = merged)
                } else {
                    output += block.copy(index = nextIndex++, text = transformed)
                }
            }
            is TextBlock.Heading -> output += block.copy(index = nextIndex++)
            is TextBlock.PageBreak -> output += block.copy(index = nextIndex++)
            else -> output += block
        }
    }
    return output
}

private fun shouldMergeHardWrappedParagraphs(
    prev: String,
    next: String,
): Boolean {
    val p = prev.trimEnd()
    val n = next.trimStart()
    if (p.length < 40 || n.isEmpty()) return false
    if (next.startsWith("\u3000") || next.startsWith("  ")) return false
    if (n.first() in charArrayOf('“', '"', '「', '『')) return false
    val last = p.last()
    return last !in charArrayOf('。', '！', '？', '…', '.', '!', '?', '”', '」', '』', '"', ':', '：')
}

private fun applyTxtInlineFootnotes(
    annotated: AnnotatedString,
    accentColor: Color,
    lineIndex: Int,
): AnnotatedString {
    val text = annotated.text
    if (text.isEmpty()) return annotated
    val inlineMatches = TXT_INLINE_NOTE_REGEX.findAll(text).toList()
    val numMatches = TXT_NUMBERED_NOTE_REGEX.findAll(text).toList()
    if (inlineMatches.isEmpty() && numMatches.isEmpty()) return annotated
    return buildAnnotatedString {
        append(annotated)
        for (m in inlineMatches) {
            val noteBody = m.groupValues[1].trim()
            if (noteBody.isEmpty()) continue
            addStyle(
                SpanStyle(
                    color = accentColor,
                    textDecoration = TextDecoration.Underline,
                ),
                m.range.first,
                m.range.last + 1,
            )
            addStringAnnotation(
                tag = LINK_ANNOTATION_TAG,
                annotation = "${TXT_INLINE_FOOTNOTE_PREFIX}inline:$lineIndex:$noteBody",
                start = m.range.first,
                end = m.range.last + 1,
            )
        }
        for (m in numMatches) {
            val marker = m.value
            val normalizedNum =
                m.groupValues[1].ifEmpty { m.groupValues[2].ifEmpty { m.groupValues[3] } }
            addStyle(
                SpanStyle(
                    color = accentColor,
                    fontWeight = FontWeight.Medium,
                    textDecoration = TextDecoration.Underline,
                ),
                m.range.first,
                m.range.last + 1,
            )
            addStringAnnotation(
                tag = LINK_ANNOTATION_TAG,
                annotation = "${TXT_INLINE_FOOTNOTE_PREFIX}num:$lineIndex:$normalizedNum:$marker",
                start = m.range.first,
                end = m.range.last + 1,
            )
        }
    }
}

private fun resolveTxtFootnotePreview(
    annotation: String,
    blocks: List<TextBlock>,
): IrFootnotePreview? {
    val body = annotation.removePrefix(TXT_INLINE_FOOTNOTE_PREFIX)
    return when {
        body.startsWith("inline:") -> {
            val rest = body.removePrefix("inline:")
            val colon = rest.indexOf(':')
            if (colon < 0) return null
            val lineIdx = rest.substring(0, colon).toIntOrNull() ?: 0
            val noteText = rest.substring(colon + 1).trim()
            if (noteText.isEmpty()) return null
            IrFootnotePreview(
                label = "注",
                blocks =
                    listOf(
                        TextBlock.Paragraph(
                            index = 0,
                            lineIndex = lineIdx,
                            progression = 0.0,
                            text = noteText,
                        ),
                    ),
                targetLineIndex = lineIdx,
            )
        }
        body.startsWith("num:") -> {
            val parts = body.removePrefix("num:").split(':', limit = 3)
            if (parts.size < 3) return null
            val originLine = parts[0].toIntOrNull() ?: 0
            val normalized = parts[1]
            val marker = parts[2]
            val prefixes =
                listOf(
                    marker,
                    "[$normalized]",
                    "【$normalized】",
                    "注[$normalized]",
                    "注【$normalized】",
                    "注$normalized",
                )
            val match =
                blocks
                    .asSequence()
                    .filterIsInstance<TextBlock.Paragraph>()
                    .firstOrNull { para ->
                        if (para.lineIndex == originLine) return@firstOrNull false
                        val t = para.text.trimStart()
                        prefixes.any { t.startsWith(it) }
                    } ?: return null
            IrFootnotePreview(
                label = marker,
                blocks =
                    listOf(
                        TextBlock.Paragraph(
                            index = 0,
                            lineIndex = match.lineIndex,
                            progression = match.progression,
                            text = match.text,
                        ),
                    ),
                targetLineIndex = match.lineIndex,
            )
        }
        else -> null
    }
}

private const val INTERNAL_LINK_PREFIX = "internal:"
private const val EXTERNAL_LINK_PREFIX = "external:"

private fun TextBlock.blockSpans(): List<IrTextSpan> =
    when (this) {
        is TextBlock.Heading -> spans
        is TextBlock.Paragraph -> spans
        is TextBlock.ListItem -> spans
        is TextBlock.BlockQuote -> spans
        is TextBlock.Table -> richRows.flatMap { row -> row.flatMap { it.spans } }
        else -> emptyList()
    }

private const val CONTINUATION_PREVIEW_MAX_CHARS = 120

/**
 * Extracts a short leading slice of [tail] preserving the exact whitespace separator between
 * [head] and [tail] in [remaining]. Appending this transparently with `maxLines` clipped to the
 * page's line count keeps `LineBreak.Paragraph` breaks identical to the full paragraph and lets
 * `TextAlign.Justify` justify the final line of a split paragraph flush to the right margin.
 */
internal fun buildParagraphContinuationPreview(
    remaining: String,
    head: String,
    tail: String,
): String {
    if (tail.isEmpty()) return ""
    val sep = if (remaining.length > head.length && remaining[head.length].isWhitespace()) " " else ""
    val snippet = tail.take(CONTINUATION_PREVIEW_MAX_CHARS).replace('\n', ' ').replace('\r', ' ')
    return if (snippet.isEmpty()) "" else sep + snippet
}

internal fun resolveSplitParagraphOverflow(useContinuation: Boolean): TextOverflow =
    if (useContinuation) TextOverflow.Visible else TextOverflow.Clip

internal fun appendTransparentContinuation(
    base: AnnotatedString,
    continuation: String,
): AnnotatedString {
    if (continuation.isEmpty()) return base
    return buildAnnotatedString {
        append(base)
        pushStyle(SpanStyle(color = Color.Transparent))
        append(continuation)
        pop()
    }
}

private fun hasInlineMediaSpans(
    spans: List<IrTextSpan>,
    irMathRenderer: Any?,
    irImageLoader: Any?,
): Boolean =
    spans.any {
        (!it.mathSource.isNullOrBlank() && it.mathFormat != null && irMathRenderer != null) ||
            (!it.inlineImagePath.isNullOrBlank() && irImageLoader != null) ||
            !it.rubyAnnotation.isNullOrBlank() ||
            isEmbeddedMediaHref(it.linkHref)
    }

/**
 * Renders an exact line range `[slice.startLine, slice.endLineExclusive)` from a pre-measured,
 * shared [TextLayoutResult] without re-measuring text. Preserves `LineBreak.Paragraph`,
 * `Hyphens`, and `TextAlign.Justify` identically to the full paragraph, keeps descenders
 * unclipped, and strictly prevents lines outside the slice from bleeding through.
 */
@Composable
private fun SlicedTextLayoutView(
    slice: BlockLineSlice,
    textColor: Color,
    lineIndex: Int,
    annotations: List<TextInlineAnnotation>,
    highlightBgColor: Color,
    activeTtsSentence: TtsSentence?,
    ttsHighlightBgColor: Color,
    activeTtsWordStart: Int? = null,
    activeTtsWordEnd: Int? = null,
    trackHitTarget: Boolean,
    onHitTargetUpdate: (
        (plainText: String, layout: TextLayoutResult?, origin: Offset?, annotated: AnnotatedString, lineRange: IntRange) -> Unit
    )?,
    modifier: Modifier = Modifier,
) {
    val layout = slice.layout
    val lineRange =
        remember(slice.startLine, slice.endLineExclusive) {
            slice.startLine until slice.endLineExclusive
        }
    val topY = slice.topOffsetPx
    val lastLineIdx = (slice.endLineExclusive - 1).coerceIn(0, (layout.lineCount - 1).coerceAtLeast(0))
    val lineBottomY = if (layout.lineCount > 0) layout.getLineBottom(lastLineIdx) else 0f
    val clipBottomY =
        if (slice.endLineExclusive < layout.lineCount) {
            val nextLineTop = layout.getLineTop(slice.endLineExclusive)
            val safeGap = (nextLineTop - lineBottomY).coerceAtLeast(0f)
            lineBottomY + minOf(slice.tailExtraPx, safeGap)
        } else {
            maxOf(lineBottomY, layout.size.height.toFloat())
        }
    val visibleHeightPx = (clipBottomY - topY).coerceAtLeast(0f)
    val visibleCharStart =
        remember(layout, slice.startLine) {
            if (layout.lineCount > 0) layout.getLineStart(slice.startLine.coerceIn(0, layout.lineCount - 1)) else 0
        }
    val visibleCharEndExclusive =
        remember(layout, slice.endLineExclusive) {
            if (layout.lineCount > 0) {
                layout.getLineEnd((slice.endLineExclusive - 1).coerceIn(0, layout.lineCount - 1), visibleEnd = false)
            } else {
                0
            }
        }
    val ttsRange =
        remember(slice.displayText, lineIndex, activeTtsSentence) {
            findTtsHighlightRange(slice.displayText, lineIndex, activeTtsSentence)
        }
    val ttsWordRange =
        remember(ttsRange, activeTtsWordStart, activeTtsWordEnd) {
            if (ttsRange != null && activeTtsWordStart != null && activeTtsWordEnd != null && activeTtsWordEnd > activeTtsWordStart) {
                val absStart = (ttsRange.first + activeTtsWordStart).coerceIn(ttsRange.first, ttsRange.last)
                val absEnd = (ttsRange.first + activeTtsWordEnd - 1).coerceIn(absStart, ttsRange.last)
                absStart..absEnd
            } else {
                null
            }
        }
    val highlightSpans =
        remember(
            slice.displayText,
            annotations,
            highlightBgColor,
            ttsRange,
            ttsWordRange,
            ttsHighlightBgColor,
            visibleCharStart,
            visibleCharEndExclusive,
        ) {
            if (visibleCharEndExclusive <= visibleCharStart) {
                emptyList()
            } else {
                buildBlockHighlightSpans(
                    slice.displayText,
                    annotations,
                    highlightBgColor,
                    ttsRange,
                    ttsHighlightBgColor,
                    ttsWordRange,
                ).mapNotNull { span ->
                    val s = maxOf(span.range.first, visibleCharStart)
                    val e = minOf(span.range.last, visibleCharEndExclusive - 1)
                    if (e >= s) span.copy(range = s..e) else null
                }
            }
        }
    val annotated = layout.layoutInput.text
    val resolvedDrawColor =
        if (layout.layoutInput.style.color == Color.Unspecified) textColor else Color.Unspecified
    if (trackHitTarget && onHitTargetUpdate != null) {
        LaunchedEffect(slice, onHitTargetUpdate) {
            onHitTargetUpdate(slice.displayText, layout, null, annotated, lineRange)
        }
    }
    Layout(
        content = {},
        modifier =
            modifier
                .drawBehind {
                    val clipBottom = minOf(visibleHeightPx, size.height).coerceAtLeast(0f)
                    clipRect(left = 0f, top = 0f, right = size.width, bottom = clipBottom) {
                        translate(left = 0f, top = -topY) {
                            if (highlightSpans.isNotEmpty()) {
                                val padH = 5.dp.toPx()
                                val padV = 1.5.dp.toPx()
                                val cornerRadiusPx = 7.dp.toPx()
                                val edgeSnapPx = 2.5.dp.toPx()
                                val verticalJoinPx = 4.dp.toPx()
                                for (span in highlightSpans) {
                                    val boxes =
                                        extractHighlightLineBoxes(
                                            layout = layout,
                                            range = span.range,
                                            padH = padH,
                                            maxWidth = size.width,
                                        )
                                    if (boxes.isEmpty()) continue
                                    val path =
                                        buildRoundedHighlightPath(
                                            rawBoxes = boxes,
                                            cornerRadiusPx = cornerRadiusPx,
                                            padV = padV,
                                            minTop = topY,
                                            edgeSnapTolerancePx = edgeSnapPx,
                                            verticalJoinTolerancePx = verticalJoinPx,
                                        )
                                    drawPath(path = path, color = span.color)
                                }
                            }
                            drawText(
                                textLayoutResult = layout,
                                color = resolvedDrawColor,
                            )
                        }
                    }
                }.then(
                    if (trackHitTarget && onHitTargetUpdate != null) {
                        Modifier.onGloballyPositioned { coords ->
                            onHitTargetUpdate(
                                slice.displayText,
                                layout,
                                coords.positionInRoot() - Offset(0f, topY),
                                annotated,
                                lineRange,
                            )
                        }
                    } else {
                        Modifier
                    },
                ),
    ) { _, constraints ->
        val w =
            if (constraints.hasBoundedWidth) {
                constraints.maxWidth
            } else {
                layout.size.width.coerceIn(constraints.minWidth, constraints.maxWidth)
            }
        val h = ceil(visibleHeightPx).toInt().coerceIn(constraints.minHeight, constraints.maxHeight)
        layout(w, h) {}
    }
}

@Composable
private fun RichInlineText(
    text: String,
    spans: List<IrTextSpan>,
    style: TextStyle,
    textColor: Color,
    accentColor: Color,
    codeBg: Color,
    baseFontSizeSp: Float,
    allowMarkdownFallback: Boolean,
    chineseScriptMode: com.linleon.reader.model.ChineseScriptMode,
    textReplacementRules: List<com.linleon.reader.model.TextReplacementRule> = emptyList(),
    lineIndex: Int,
    annotations: List<TextInlineAnnotation>,
    highlightBgColor: Color,
    activeTtsSentence: TtsSentence?,
    ttsHighlightBgColor: Color,
    activeTtsWordStart: Int? = null,
    activeTtsWordEnd: Int? = null,
    irMathRenderer: (suspend (String, IrMathFormat, Boolean, Float, Int, Int) -> Bitmap?)?,
    irImageLoader: (suspend (String) -> Bitmap?)? = null,
    respectPublisherStyles: Boolean = true,
    irEmbeddedFonts: Map<String, FontFamily> = emptyMap(),
    continuesOnNextPage: Boolean = false,
    continuationPreview: String = "",
    maxDisplayLines: Int = Int.MAX_VALUE,
    trackHitTarget: Boolean,
    onHitTargetUpdate: ((plainText: String, layout: TextLayoutResult?, origin: Offset?, annotated: AnnotatedString) -> Unit)?,
    modifier: Modifier = Modifier,
    allowEmbeddedMediaCards: Boolean = true,
) {
    val mediaSegments =
        remember(text, spans, allowEmbeddedMediaCards) {
            if (allowEmbeddedMediaCards && spans.any { isEmbeddedMediaHref(it.linkHref) }) {
                splitTextBlockByEmbeddedMedia(text, spans)
            } else {
                null
            }
        }
    if (mediaSegments != null) {
        Column(
            modifier = modifier,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (segment in mediaSegments) {
                when (segment) {
                    is TextOrMediaSegment.Text -> {
                        if (segment.text.isNotBlank()) {
                            RichInlineText(
                                text = segment.text,
                                spans = segment.spans,
                                style = style,
                                textColor = textColor,
                                accentColor = accentColor,
                                codeBg = codeBg,
                                baseFontSizeSp = baseFontSizeSp,
                                allowMarkdownFallback = allowMarkdownFallback,
                                chineseScriptMode = chineseScriptMode,
                                textReplacementRules = textReplacementRules,
                                lineIndex = lineIndex,
                                annotations = annotations,
                                highlightBgColor = highlightBgColor,
                                activeTtsSentence = activeTtsSentence,
                                ttsHighlightBgColor = ttsHighlightBgColor,
                                activeTtsWordStart = activeTtsWordStart,
                                activeTtsWordEnd = activeTtsWordEnd,
                                irMathRenderer = irMathRenderer,
                                irImageLoader = irImageLoader,
                                respectPublisherStyles = respectPublisherStyles,
                                irEmbeddedFonts = irEmbeddedFonts,
                                trackHitTarget = false,
                                onHitTargetUpdate = null,
                                modifier = Modifier.fillMaxWidth(),
                                allowEmbeddedMediaCards = false,
                            )
                        }
                    }
                    is TextOrMediaSegment.Media -> {
                        EmbeddedMediaCard(
                            media = segment.media,
                            textColor = textColor,
                            accentColor = accentColor,
                            codeBg = codeBg,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
        return
    }
    val displayText =
        remember(text, chineseScriptMode, textReplacementRules) {
            val replaced =
                com.linleon.reader.model.TextReplacementEngine
                    .apply(text, textReplacementRules)
            ChineseScriptConverter.convert(replaced, chineseScriptMode)
        }
    val publisherColorConfig = LocalReaderPublisherColorConfig.current
    val txtFootnotePeekEnabled = LocalTxtFootnotePeekEnabled.current
    val blockFontSizeSp = if (style.fontSize.isSp) style.fontSize.value else baseFontSizeSp
    val blockIsBold = (style.fontWeight?.weight ?: FontWeight.Normal.weight) >= FontWeight.Bold.weight
    val effectiveStyle =
        remember(style, spans, blockFontSizeSp) {
            effectiveLineHeightWithRuby(style, spans, blockFontSizeSp)
        }
    val baseAnnotated =
        remember(
            displayText,
            spans,
            allowMarkdownFallback,
            accentColor,
            codeBg,
            respectPublisherStyles,
            irEmbeddedFonts,
            publisherColorConfig,
            blockFontSizeSp,
            blockIsBold,
            txtFootnotePeekEnabled,
            lineIndex,
        ) {
            val rawAnnotated =
                when {
                    spans.isNotEmpty() ->
                        applyIrSpans(
                            displayText,
                            spans,
                            accentColor,
                            codeBg,
                            respectPublisherStyles,
                            irEmbeddedFonts,
                            publisherColorConfig,
                            blockFontSizeSp,
                            blockIsBold,
                        )
                    allowMarkdownFallback -> parseInlineMarkdown(displayText, accentColor).annotated
                    else -> AnnotatedString(displayText)
                }
            if (txtFootnotePeekEnabled && spans.isEmpty()) {
                applyTxtInlineFootnotes(rawAnnotated, accentColor, lineIndex)
            } else {
                rawAnnotated
            }
        }
    val decorated =
        remember(baseAnnotated, annotations, accentColor) {
            applyInlineAnnotations(baseAnnotated, annotations)
        }
    val inlineMath =
        rememberInlineMathRender(
            text = displayText,
            spans = spans,
            baseAnnotated = decorated,
            baseFontSizeSp = baseFontSizeSp,
            baseTextStyle = effectiveStyle,
            textColor = textColor,
            accentColor = accentColor,
            codeBg = codeBg,
            irMathRenderer = irMathRenderer,
            irImageLoader = irImageLoader,
            respectPublisherStyles = respectPublisherStyles,
            irEmbeddedFonts = irEmbeddedFonts,
            blockFontSizeSp = blockFontSizeSp,
            blockIsBold = blockIsBold,
        )
    val ttsRange =
        remember(decorated.text, lineIndex, activeTtsSentence) {
            findTtsHighlightRange(decorated.text, lineIndex, activeTtsSentence)
        }
    val ttsWordRange =
        remember(ttsRange, activeTtsWordStart, activeTtsWordEnd) {
            if (ttsRange != null && activeTtsWordStart != null && activeTtsWordEnd != null && activeTtsWordEnd > activeTtsWordStart) {
                val absStart = (ttsRange.first + activeTtsWordStart).coerceIn(ttsRange.first, ttsRange.last)
                val absEnd = (ttsRange.first + activeTtsWordEnd - 1).coerceIn(absStart, ttsRange.last)
                absStart..absEnd
            } else {
                null
            }
        }
    val highlightSpans =
        remember(decorated.text, annotations, highlightBgColor, ttsRange, ttsWordRange, ttsHighlightBgColor) {
            buildBlockHighlightSpans(decorated.text, annotations, highlightBgColor, ttsRange, ttsHighlightBgColor, ttsWordRange)
        }
    var highlightLayout by remember(displayText, annotations, activeTtsSentence) {
        mutableStateOf<TextLayoutResult?>(null)
    }
    val useContinuation =
        continuesOnNextPage &&
            continuationPreview.isNotEmpty() &&
            maxDisplayLines in 1 until Int.MAX_VALUE &&
            textReplacementRules.isEmpty() &&
            inlineMath.inlineContent.isEmpty()
    val renderedAnnotated =
        remember(inlineMath.annotated, useContinuation, continuationPreview, chineseScriptMode) {
            if (!useContinuation) {
                inlineMath.annotated
            } else {
                val displayContinuation =
                    if (chineseScriptMode != com.linleon.reader.model.ChineseScriptMode.ORIGINAL) {
                        ChineseScriptConverter.convert(continuationPreview, chineseScriptMode)
                    } else {
                        continuationPreview
                    }
                appendTransparentContinuation(inlineMath.annotated, displayContinuation)
            }
        }
    val effectiveMaxLines = if (useContinuation) maxDisplayLines else Int.MAX_VALUE
    val needsReaderJustification =
        effectiveStyle.textAlign == TextAlign.Justify && inlineMath.inlineContent.isEmpty()
    var inlineMeasuredWidthPx by remember { mutableIntStateOf(0) }
    val inlineDensity = LocalDensity.current
    val inlineTextMeasurer = rememberTextMeasurer(cacheSize = 8)
    val justifiedInline =
        remember(renderedAnnotated, effectiveStyle, inlineMeasuredWidthPx, inlineDensity, needsReaderJustification) {
            if (needsReaderJustification && inlineMeasuredWidthPx > 0) {
                measureReaderJustifiedLayout(
                    textMeasurer = inlineTextMeasurer,
                    text = renderedAnnotated,
                    style = effectiveStyle,
                    maxWidthPx = inlineMeasuredWidthPx,
                    density = inlineDensity.density,
                    fontScale = inlineDensity.fontScale,
                )
            } else {
                null
            }
        }
    val finalText = justifiedInline?.annotated ?: renderedAnnotated
    val finalStyle = justifiedInline?.style ?: effectiveStyle
    Text(
        text = finalText,
        inlineContent = inlineMath.inlineContent,
        color = textColor,
        style = finalStyle,
        maxLines = effectiveMaxLines,
        // Split paragraphs append transparent continuation text so Reader/Android justifies the bottom line.
        // Using TextOverflow.Visible prevents Compose from clipping last-line descenders (g, y, p, q)
        // at layout.size.height when hasVisualOverflow is true, while maxLines still caps rendered lines.
        overflow = resolveSplitParagraphOverflow(useContinuation),
        onTextLayout = { layout ->
            if (highlightSpans.isNotEmpty()) highlightLayout = layout
            onHitTargetUpdate?.invoke(decorated.text, layout, null, inlineMath.annotated)
        },
        modifier =
            modifier
                .then(
                    if (needsReaderJustification) {
                        Modifier.onSizeChanged { size ->
                            if (size.width > 0 && size.width != inlineMeasuredWidthPx) {
                                inlineMeasuredWidthPx = size.width
                            }
                        }
                    } else {
                        Modifier
                    },
                ).drawRoundedHighlights(highlightLayout, highlightSpans)
                .then(
                    if (trackHitTarget && onHitTargetUpdate != null) {
                        Modifier.onGloballyPositioned { coords ->
                            onHitTargetUpdate(decorated.text, null, coords.positionInRoot(), inlineMath.annotated)
                        }
                    } else {
                        Modifier
                    },
                ),
    )
}

private fun AnnotatedString.Builder.addLinkAnnotationIfPresent(
    span: IrTextSpan,
    start: Int,
    end: Int,
) {
    val chIdx = span.internalChapterIndex ?: -1
    val annotation =
        when {
            chIdx >= 0 && span.isFootnote -> "$FOOTNOTE_LINK_PREFIX$chIdx:${span.internalAnchorId.orEmpty()}"
            chIdx >= 0 -> "$INTERNAL_LINK_PREFIX$chIdx:${span.internalAnchorId.orEmpty()}"
            !span.linkHref.isNullOrBlank() -> "$EXTERNAL_LINK_PREFIX${span.linkHref}"
            else -> return
        }
    addStringAnnotation(
        tag = LINK_ANNOTATION_TAG,
        annotation = annotation,
        start = start,
        end = end,
    )
}

private fun slugifyAnchor(raw: String): String =
    raw
        .trim()
        .lowercase()
        .replace(Regex("[^a-z0-9\\u4e00-\\u9fff\\s-]"), "")
        .replace(Regex("\\s+"), "-")
        .trim('-')

private data class LinkHitResult(
    val annotation: String,
    val anchorRectInRoot: Rect,
)

private data class ImageBlockHitTarget(
    val resourcePath: String,
    val caption: String,
    val previewBitmap: Bitmap?,
    val boundsInRoot: Rect,
) {
    fun toActiveZoomedImage(): ActiveZoomedImage =
        ActiveZoomedImage(
            resourcePath = resourcePath,
            caption = caption,
            previewBitmap = previewBitmap,
        )
}

private fun hitTestImageAtRootPoint(
    rootPoint: Offset,
    targets: Collection<ImageBlockHitTarget>,
): ImageBlockHitTarget? = targets.firstOrNull { it.boundsInRoot.contains(rootPoint) }

private fun hitTestLinkAtRootPoint(
    rootPoint: Offset,
    targets: Collection<BlockTextHitTarget>,
): LinkHitResult? {
    for (target in targets) {
        val annotated = target.annotated ?: continue
        if (annotated.isEmpty()) continue
        val localX = rootPoint.x - target.originInRoot.x
        val localY = rootPoint.y - target.originInRoot.y
        val layout = target.layoutResult
        if (localX < 0f || localY < 0f || localX > layout.size.width || localY > layout.size.height) {
            continue
        }
        val lineCount = layout.lineCount
        if (lineCount <= 0) continue
        var hitLine = -1
        for (i in 0 until lineCount) {
            val top = layout.getLineTop(i)
            val bottom = layout.getLineBottom(i)
            if (localY in top..bottom) {
                val left = layout.getLineLeft(i)
                val right = layout.getLineRight(i)
                if (localX in left..right) {
                    hitLine = i
                }
                break
            }
        }
        if (hitLine < 0) continue
        if (target.lineRange != null && hitLine !in target.lineRange) continue
        val charOffset =
            layout
                .getOffsetForPosition(Offset(localX, localY))
                .coerceIn(0, (annotated.length - 1).coerceAtLeast(0))
        val endOffset = (charOffset + 1).coerceAtMost(annotated.length)
        val range =
            annotated
                .getStringAnnotations(tag = LINK_ANNOTATION_TAG, start = charOffset, end = endOffset)
                .firstOrNull()
        if (range != null && range.item.isNotBlank()) {
            val startIdx = range.start.coerceIn(0, (annotated.length - 1).coerceAtLeast(0))
            val lastIdx = (range.end - 1).coerceIn(startIdx, (annotated.length - 1).coerceAtLeast(0))
            var minL = Float.POSITIVE_INFINITY
            var minT = Float.POSITIVE_INFINITY
            var maxR = Float.NEGATIVE_INFINITY
            var maxB = Float.NEGATIVE_INFINITY
            for (i in startIdx..lastIdx) {
                val box = layout.getBoundingBox(i)
                if (box.left < minL) minL = box.left
                if (box.top < minT) minT = box.top
                if (box.right > maxR) maxR = box.right
                if (box.bottom > maxB) maxB = box.bottom
            }
            val localRect =
                if (minL.isFinite() && maxR > minL && maxB > minT) {
                    Rect(minL, minT, maxR, maxB)
                } else {
                    Rect(localX - 8f, localY - 8f, localX + 8f, localY + 8f)
                }
            return LinkHitResult(
                annotation = range.item,
                anchorRectInRoot = localRect.translate(target.originInRoot),
            )
        }
    }
    return null
}

private class BlockMeasurementRef {
    var layout: TextLayoutResult? = null
    var origin: Offset = Offset.Zero
    var plainText: String = ""
    var annotated: AnnotatedString? = null
    var lineRange: IntRange? = null
}

private data class BlockTextHitTarget(
    val lineIndex: Int,
    val text: String,
    val originInRoot: Offset,
    val layoutResult: TextLayoutResult,
    val annotated: AnnotatedString? = null,
    val lineRange: IntRange? = null,
)

private fun findTtsHighlightRange(
    fullText: String,
    lineIndex: Int,
    activeSentence: TtsSentence?,
): IntRange? {
    if (activeSentence == null) return null
    val href = activeSentence.locator.href
    val sentenceLine =
        if (href.startsWith("line:")) {
            href.removePrefix("line:").toIntOrNull()
        } else {
            null
        }
    if (sentenceLine != null && sentenceLine != lineIndex) return null
    val needle = activeSentence.text.trim()
    if (needle.isEmpty()) return null
    var startIdx = fullText.indexOf(needle, ignoreCase = true)
    var matchLen = needle.length
    if (startIdx < 0 && needle.length > 16) {
        val prefix = needle.take(24)
        startIdx = fullText.indexOf(prefix, ignoreCase = true)
        if (startIdx >= 0) {
            matchLen = minOf(needle.length, fullText.length - startIdx)
        }
    }
    if (startIdx < 0) return null
    val endIdx = (startIdx + matchLen - 1).coerceAtMost(fullText.lastIndex)
    return if (endIdx >= startIdx) startIdx..endIdx else null
}

private data class BlockHighlightSpan(
    val range: IntRange,
    val color: Color,
)

private fun buildBlockHighlightSpans(
    rawText: String,
    annotations: List<TextInlineAnnotation>,
    highlightBgColor: Color,
    ttsRange: IntRange?,
    ttsHighlightBgColor: Color,
    ttsWordRange: IntRange? = null,
): List<BlockHighlightSpan> {
    if (annotations.isEmpty() && ttsRange == null) return emptyList()
    val noteBgColor = highlightBgColor.copy(alpha = 0.55f)
    val highlightRanges = mutableListOf<IntRange>()
    val noteRanges = mutableListOf<IntRange>()
    for (ann in annotations) {
        val target =
            when (ann.kind) {
                AnnotationKind.HIGHLIGHT, AnnotationKind.HIGHLIGHT_UNDERLINE -> highlightRanges
                AnnotationKind.NOTE -> noteRanges
                AnnotationKind.UNDERLINE, AnnotationKind.BOOKMARK -> null
            } ?: continue
        val snippet = ann.text.trim()
        if (snippet.isEmpty()) continue
        var from = 0
        while (true) {
            val start = rawText.indexOf(snippet, startIndex = from, ignoreCase = false)
            if (start < 0) break
            val endInclusive = (start + snippet.length - 1).coerceAtMost(rawText.lastIndex)
            if (endInclusive >= start) {
                target += start..endInclusive
            }
            from = endInclusive + 1
        }
    }
    val spans = ArrayList<BlockHighlightSpan>(highlightRanges.size + noteRanges.size + 1)
    for (merged in mergeOverlappingRanges(noteRanges)) {
        spans += BlockHighlightSpan(range = merged, color = noteBgColor)
    }
    for (merged in mergeOverlappingRanges(highlightRanges)) {
        spans += BlockHighlightSpan(range = merged, color = highlightBgColor)
    }
    if (ttsRange != null && !ttsRange.isEmpty()) {
        spans += BlockHighlightSpan(range = ttsRange, color = ttsHighlightBgColor)
        if (ttsWordRange != null && !ttsWordRange.isEmpty()) {
            val wordAlpha = (ttsHighlightBgColor.alpha * 2.1f).coerceIn(0.32f, 0.72f)
            spans += BlockHighlightSpan(range = ttsWordRange, color = ttsHighlightBgColor.copy(alpha = wordAlpha))
        }
    }
    return spans
}

private fun Modifier.drawRoundedHighlights(
    layout: TextLayoutResult?,
    highlights: List<BlockHighlightSpan>,
): Modifier =
    if (layout == null || highlights.isEmpty()) {
        this
    } else {
        drawBehind {
            val padH = 5.dp.toPx()
            val padV = 1.5.dp.toPx()
            val cornerRadiusPx = 7.dp.toPx()
            val edgeSnapPx = 2.5.dp.toPx()
            val verticalJoinPx = 4.dp.toPx()
            for (span in highlights) {
                val boxes =
                    extractHighlightLineBoxes(
                        layout = layout,
                        range = span.range,
                        padH = padH,
                        maxWidth = size.width,
                    )
                if (boxes.isEmpty()) continue
                val path =
                    buildRoundedHighlightPath(
                        rawBoxes = boxes,
                        cornerRadiusPx = cornerRadiusPx,
                        padV = padV,
                        minTop = 0f,
                        edgeSnapTolerancePx = edgeSnapPx,
                        verticalJoinTolerancePx = verticalJoinPx,
                    )
                drawPath(path = path, color = span.color)
            }
        }
    }

private fun hitTestSentenceAtRootPoint(
    rootPoint: Offset,
    targets: Collection<BlockTextHitTarget>,
): Pair<Int, String>? {
    for (target in targets) {
        val localX = rootPoint.x - target.originInRoot.x
        val localY = rootPoint.y - target.originInRoot.y
        val layout = target.layoutResult
        if (localX < 0f || localY < 0f || localX > layout.size.width || localY > layout.size.height) {
            continue
        }
        val lineCount = layout.lineCount
        if (lineCount <= 0) continue
        var hitLine = -1
        for (i in 0 until lineCount) {
            val top = layout.getLineTop(i)
            val bottom = layout.getLineBottom(i)
            if (localY in top..bottom) {
                val left = layout.getLineLeft(i)
                val right = layout.getLineRight(i)
                if (localX in left..right) {
                    hitLine = i
                }
                break
            }
        }
        if (hitLine < 0) continue
        if (target.lineRange != null && hitLine !in target.lineRange) continue
        val charOffset =
            layout
                .getOffsetForPosition(Offset(localX, localY))
                .coerceIn(0, (target.text.length - 1).coerceAtLeast(0))
        val sentence = extractSentenceAtOffset(target.text, charOffset)
        if (sentence.isNotBlank()) {
            return target.lineIndex to sentence
        }
    }
    return null
}

internal fun extractSentenceAtOffset(
    text: String,
    offset: Int,
): String {
    if (text.isBlank()) return ""
    val clamped = offset.coerceIn(0, text.lastIndex)

    fun isBoundary(index: Int) = text.isSpeechBoundary(index) || text[index] in "；;\n"

    var start = clamped
    while (start > 0 && !isBoundary(start - 1)) {
        start--
    }
    var end = clamped
    while (end < text.length && !isBoundary(end)) {
        end++
    }
    if (end < text.length) {
        end++
    }
    return text.substring(start, end).trim()
}

/** Preserve the source table's header classification across page boundaries. */
internal fun sliceTableRows(
    block: TextBlock.Table,
    start: Int,
    end: Int,
    fragment: Int,
): TextBlock.Table {
    val rows = block.rows.subList(start, end)
    if (block.hasExplicitHeader != null) {
        val rich = if (block.richRows.size == block.rows.size) block.richRows.subList(start, end) else emptyList()
        return block.copy(index = block.index * 100 + fragment, rows = rows, richRows = rich)
    }
    val rich =
        rows.mapIndexed { offset, row ->
            val cells =
                if (block.richRows.size == block.rows.size) {
                    block.richRows[start + offset]
                } else {
                    row.map { TextTableCell(text = it) }
                }
            cells.map { cell ->
                cell.copy(isHeader = isTableCellHeader(block, start + offset, block.rows.size, cell))
            }
        }
    return block.copy(index = block.index * 100 + fragment, rows = rows, richRows = rich, hasExplicitHeader = true)
}

internal fun isTableCellHeader(
    block: TextBlock.Table,
    rowIdx: Int,
    rowCount: Int,
    cell: TextTableCell,
): Boolean = if (block.hasExplicitHeader != null) cell.isHeader else (rowIdx == 0 && rowCount > 1)

private fun TextBlock.layoutGroupOrNull(): TextBlockGroupInfo? =
    when (this) {
        is TextBlock.Heading -> layoutGroup
        is TextBlock.Paragraph -> layoutGroup
        is TextBlock.ListItem -> layoutGroup
        is TextBlock.BlockQuote -> layoutGroup
        is TextBlock.CodeBlock -> layoutGroup
        is TextBlock.Image -> layoutGroup
        is TextBlock.Table -> layoutGroup
        else -> null
    }

private fun TextBlock.typographyOrNull(): IrTypographyRecord? =
    when (this) {
        is TextBlock.Heading -> typography
        is TextBlock.Paragraph -> typography
        is TextBlock.ListItem -> typography
        is TextBlock.BlockQuote -> typography
        else -> null
    }

private fun resolvePublisherGroupBoxWidthDp(
    group: TextBlockGroupInfo,
    availableWidth: Dp,
    baseFontSizeSp: Float,
): Dp? {
    val width = resolveCssLengthToDp(group.width, baseFontSizeSp, availableWidth, availableWidth.value)
    val maxWidth = resolveCssLengthToDp(group.maxWidth, baseFontSizeSp, availableWidth, availableWidth.value)
    val resolved =
        when {
            width != null && maxWidth != null -> minOf(width, maxWidth)
            else -> width ?: maxWidth
        }
    return resolved?.coerceIn(minOf(48.dp, availableWidth), availableWidth)
}

private fun resolvePublisherGroupContentWidthPx(
    group: TextBlockGroupInfo?,
    availableWidthPx: Int,
    density: Float,
    baseFontSizeSp: Float,
    respectPublisherStyles: Boolean,
): Int {
    if (group == null || !respectPublisherStyles || availableWidthPx <= 0) return availableWidthPx.coerceAtLeast(1)
    val safeDensity = density.coerceAtLeast(0.1f)
    val availableDp = (availableWidthPx / safeDensity).dp
    val widthPx = ((resolvePublisherGroupBoxWidthDp(group, availableDp, baseFontSizeSp) ?: availableDp).value * safeDensity).roundToInt()
    val defaultPad =
        if (group.kind == IrLayoutGroupKind.CALLOUT ||
            (group.borderWidthPxX100 > 0 && group.borderStyle != IrBorderStyleKind.NONE) ||
            group.backgroundColorArgb != 0
        ) {
            10f
        } else {
            0f
        }
    val start = resolveCssLengthToDp(group.paddingStart, baseFontSizeSp, maxDp = 48f)?.value ?: defaultPad
    val end = resolveCssLengthToDp(group.paddingEnd, baseFontSizeSp, maxDp = 48f)?.value ?: defaultPad
    return (widthPx - (start * safeDensity).roundToInt() - (end * safeDensity).roundToInt()).coerceAtLeast(1)
}

private fun publisherGroupVerticalInsetsDp(
    group: TextBlockGroupInfo?,
    baseFontSizeSp: Float,
): Pair<Float, Float> {
    if (group == null) return 0f to 0f
    val hasBorder = group.borderWidthPxX100 > 0 && group.borderStyle != IrBorderStyleKind.NONE
    val defaultPad = if (group.kind == IrLayoutGroupKind.CALLOUT || hasBorder || group.backgroundColorArgb != 0) 6f else 0f

    fun length(
        value: IrCssLength,
        fallback: Float,
    ) = resolveCssLengthToDp(value, baseFontSizeSp, maxDp = 48f)?.value ?: fallback
    val top = if (group.isFirstInGroup) length(group.marginTop, 0f) + length(group.paddingTop, defaultPad) else 0f
    val bottom = if (group.isLastInGroup) length(group.marginBottom, 0f) + length(group.paddingBottom, defaultPad) else 0f
    return top to bottom
}

internal fun resolveCssLengthToDp(
    length: IrCssLength,
    baseFontSizeSp: Float,
    containerWidthDp: Dp? = null,
    maxDp: Float = 96f,
): Dp? {
    if (!length.isPresent || length.isAuto || length.isNormal) return null
    val raw =
        when (length.unit) {
            IrCssLengthUnit.ZERO -> 0f
            IrCssLengthUnit.PX -> length.floatValue
            IrCssLengthUnit.EM, IrCssLengthUnit.REM -> length.floatValue * baseFontSizeSp
            IrCssLengthUnit.PERCENT -> containerWidthDp?.value?.times(length.floatValue / 100f) ?: return null
            IrCssLengthUnit.UNITLESS -> length.floatValue * baseFontSizeSp
            IrCssLengthUnit.ABSENT, IrCssLengthUnit.AUTO, IrCssLengthUnit.NORMAL -> return null
        }
    return raw.coerceIn(0f, maxDp).dp
}

internal fun resolveCssLengthToSp(
    length: IrCssLength,
    baseFontSizeSp: Float,
    maxSp: Float = 72f,
): TextUnit? {
    if (!length.isPresent || length.isAuto || length.isNormal) return null
    val raw =
        when (length.unit) {
            IrCssLengthUnit.ZERO -> 0f
            IrCssLengthUnit.PX -> length.floatValue
            IrCssLengthUnit.EM, IrCssLengthUnit.REM, IrCssLengthUnit.UNITLESS -> length.floatValue * baseFontSizeSp
            IrCssLengthUnit.PERCENT -> (length.floatValue / 100f) * baseFontSizeSp
            IrCssLengthUnit.ABSENT, IrCssLengthUnit.AUTO, IrCssLengthUnit.NORMAL -> return null
        }
    return raw.coerceIn(0f, maxSp).sp
}

internal fun resolvePublisherFontFamily(
    kind: IrFontFamilyKind,
    familyName: String,
    embeddedFonts: Map<String, FontFamily> = emptyMap(),
): FontFamily? {
    val trimmed = familyName.trim()
    if (trimmed.isNotEmpty()) {
        embeddedFonts[trimmed.lowercase()]?.let { return it }
        val resolvedAndroid =
            runCatching {
                val tf = android.graphics.Typeface.create(trimmed, android.graphics.Typeface.NORMAL)
                if (tf != null && tf != android.graphics.Typeface.DEFAULT) FontFamily(tf) else null
            }.getOrNull()
        if (resolvedAndroid != null) return resolvedAndroid
    }
    return when (kind) {
        IrFontFamilyKind.SERIF -> FontFamily.Serif
        IrFontFamilyKind.SANS_SERIF -> FontFamily.SansSerif
        IrFontFamilyKind.MONOSPACE -> FontFamily.Monospace
        IrFontFamilyKind.CURSIVE -> FontFamily.Cursive
        IrFontFamilyKind.FANTASY -> FontFamily.Serif
        IrFontFamilyKind.INHERIT -> null
    }
}

internal fun applyTypographyToTextStyle(
    base: TextStyle,
    typography: IrTypographyRecord?,
    baseFontSizeSp: Float,
    respectPublisherStyles: Boolean = true,
    embeddedFonts: Map<String, FontFamily> = emptyMap(),
): TextStyle {
    if (typography == null || typography.presentFlags == 0) return base
    var effectiveFontSizeSp = if (base.fontSize.isSp) base.fontSize.value else baseFontSizeSp
    var fontSize = base.fontSize
    // Publisher font-size acts as a relative multiplier on the user's chosen scale (baseFontSizeSp).
    if (respectPublisherStyles && typography.hasFlag(IrTypographyFlags.FONT_SIZE) && typography.fontSizeX100 > 0) {
        val scale = (typography.fontSizeX100 / 100f).coerceIn(0.65f, 2.4f)
        effectiveFontSizeSp = baseFontSizeSp * scale
        fontSize = effectiveFontSizeSp.sp
    }
    val fontFamily =
        if (respectPublisherStyles && typography.hasFlag(IrTypographyFlags.FONT_FAMILY)) {
            resolvePublisherFontFamily(typography.fontFamilyKind, typography.fontFamilyName, embeddedFonts) ?: base.fontFamily
        } else {
            base.fontFamily
        }
    var lineHeight = base.lineHeight
    if (respectPublisherStyles && typography.hasFlag(IrTypographyFlags.LINE_HEIGHT)) {
        val lh = typography.lineHeight
        lineHeight =
            when (lh.unit) {
                IrCssLengthUnit.UNITLESS, IrCssLengthUnit.EM, IrCssLengthUnit.REM ->
                    (effectiveFontSizeSp * lh.floatValue.coerceIn(1.05f, 2.6f)).sp
                IrCssLengthUnit.PERCENT ->
                    (effectiveFontSizeSp * (lh.floatValue / 100f).coerceIn(1.05f, 2.6f)).sp
                IrCssLengthUnit.PX ->
                    lh.floatValue.coerceIn(effectiveFontSizeSp * 1.05f, effectiveFontSizeSp * 2.6f).sp
                IrCssLengthUnit.NORMAL -> (effectiveFontSizeSp * 1.45f).sp
                else -> lineHeight
            }
    } else if (respectPublisherStyles && typography.hasFlag(IrTypographyFlags.FONT_SIZE)) {
        val baseRatio =
            if (base.lineHeight.isSp && base.fontSize.isSp && base.fontSize.value > 0f) {
                (base.lineHeight.value / base.fontSize.value).coerceIn(1.15f, 2.2f)
            } else {
                1.45f
            }
        lineHeight = (effectiveFontSizeSp * baseRatio).sp
    }
    val fontWeight =
        if (respectPublisherStyles && typography.hasFlag(IrTypographyFlags.FONT_WEIGHT) && typography.fontWeight > 0) {
            FontWeight(typography.fontWeight.coerceIn(100, 900))
        } else {
            base.fontWeight
        }
    val fontStyle =
        if (typography.hasFlag(IrTypographyFlags.FONT_STYLE)) {
            when (typography.fontStyle) {
                1, 2 -> FontStyle.Italic
                else -> FontStyle.Normal
            }
        } else {
            base.fontStyle
        }
    val textAlign =
        if (respectPublisherStyles && typography.hasFlag(IrTypographyFlags.TEXT_ALIGN)) {
            when (typography.textAlign) {
                IrTextAlign.START -> TextAlign.Start
                IrTextAlign.CENTER -> TextAlign.Center
                IrTextAlign.END -> TextAlign.End
                IrTextAlign.JUSTIFY -> TextAlign.Justify
                IrTextAlign.INHERIT -> base.textAlign
            }
        } else {
            base.textAlign
        }
    val textDirection =
        if (typography.hasFlag(IrTypographyFlags.DIRECTION)) {
            when (typography.direction) {
                IrWritingDirection.RTL -> TextDirection.Rtl
                IrWritingDirection.LTR -> TextDirection.Ltr
                else -> base.textDirection
            }
        } else {
            base.textDirection
        }
    val textDecoration =
        if (typography.hasFlag(IrTypographyFlags.TEXT_DECORATION)) {
            when (typography.textDecoration) {
                1 -> TextDecoration.Underline
                2 -> TextDecoration.LineThrough
                3 -> TextDecoration.combine(listOf(TextDecoration.Underline, TextDecoration.LineThrough))
                else -> TextDecoration.None
            }
        } else {
            base.textDecoration
        }
    val textIndent =
        if (respectPublisherStyles && typography.hasFlag(IrTypographyFlags.TEXT_INDENT)) {
            if (typography.textIndent.isZero) {
                TextIndent.None
            } else {
                val indentSp = resolveCssLengthToSp(typography.textIndent, effectiveFontSizeSp, maxSp = 64f)
                if (indentSp != null) TextIndent(firstLine = indentSp) else base.textIndent
            }
        } else {
            base.textIndent
        }
    return base.copy(
        fontFamily = fontFamily,
        fontSize = fontSize,
        lineHeight = lineHeight,
        fontWeight = fontWeight,
        fontStyle = fontStyle,
        textAlign = textAlign,
        textDirection = textDirection,
        textDecoration = textDecoration,
        textIndent = textIndent,
    )
}

private fun typographyMarginModifier(
    typography: IrTypographyRecord?,
    baseFontSizeSp: Float,
    respectPublisherStyles: Boolean = true,
): Modifier {
    if (typography == null || !respectPublisherStyles) return Modifier
    val top =
        if (typography.hasFlag(IrTypographyFlags.MARGIN_TOP)) {
            resolveCssLengthToDp(typography.marginTop, baseFontSizeSp, maxDp = 64f) ?: 0.dp
        } else {
            0.dp
        }
    val bottom =
        if (typography.hasFlag(IrTypographyFlags.MARGIN_BOTTOM)) {
            resolveCssLengthToDp(typography.marginBottom, baseFontSizeSp, maxDp = 64f) ?: 0.dp
        } else {
            0.dp
        }
    val start =
        if (typography.hasFlag(IrTypographyFlags.MARGIN_START)) {
            resolveCssLengthToDp(typography.marginStart, baseFontSizeSp, maxDp = 64f) ?: 0.dp
        } else {
            0.dp
        }
    val end =
        if (typography.hasFlag(IrTypographyFlags.MARGIN_END)) {
            resolveCssLengthToDp(typography.marginEnd, baseFontSizeSp, maxDp = 64f) ?: 0.dp
        } else {
            0.dp
        }
    return if (top > 0.dp || bottom > 0.dp || start > 0.dp || end > 0.dp) {
        Modifier.padding(start = start, top = top, end = end, bottom = bottom)
    } else {
        Modifier
    }
}

@Composable
private fun LayoutGroupContainer(
    group: TextBlockGroupInfo?,
    accentColor: Color,
    baseFontSizeSp: Float,
    isDark: Boolean,
    respectPublisherStyles: Boolean = true,
    content: @Composable () -> Unit,
) {
    if (group == null || !respectPublisherStyles) {
        content()
        return
    }
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val availDp = maxWidth
        val boxWidthDp = resolvePublisherGroupBoxWidthDp(group, availDp, baseFontSizeSp)
        val boxAlignment =
            when (group.align) {
                IrTextAlign.CENTER -> Alignment.Center
                IrTextAlign.END -> Alignment.CenterEnd
                else -> Alignment.CenterStart
            }
        val mTop = if (group.isFirstInGroup) resolveCssLengthToDp(group.marginTop, baseFontSizeSp, maxDp = 48f) ?: 0.dp else 0.dp
        val mBottom = if (group.isLastInGroup) resolveCssLengthToDp(group.marginBottom, baseFontSizeSp, maxDp = 48f) ?: 0.dp else 0.dp
        val hasExplicitBorder = group.borderWidthPxX100 > 0 && group.borderStyle != IrBorderStyleKind.NONE
        val hasExplicitBg = group.backgroundColorArgb != 0
        val isCallout = group.kind == IrLayoutGroupKind.CALLOUT
        val defaultHPad = if (isCallout || hasExplicitBorder || hasExplicitBg) 10.dp else 0.dp
        val defaultVPad = if (isCallout || hasExplicitBorder || hasExplicitBg) 6.dp else 0.dp
        val pTop =
            if (group.isFirstInGroup) {
                resolveCssLengthToDp(group.paddingTop, baseFontSizeSp, maxDp = 48f) ?: defaultVPad
            } else {
                0.dp
            }
        val pBottom =
            if (group.isLastInGroup) {
                resolveCssLengthToDp(group.paddingBottom, baseFontSizeSp, maxDp = 48f) ?: defaultVPad
            } else {
                0.dp
            }
        val pStart = resolveCssLengthToDp(group.paddingStart, baseFontSizeSp, maxDp = 48f) ?: defaultHPad
        val pEnd = resolveCssLengthToDp(group.paddingEnd, baseFontSizeSp, maxDp = 48f) ?: defaultHPad
        val shape =
            RoundedCornerShape(
                topStart = if (group.isFirstInGroup) 6.dp else 0.dp,
                topEnd = if (group.isFirstInGroup) 6.dp else 0.dp,
                bottomStart = if (group.isLastInGroup) 6.dp else 0.dp,
                bottomEnd = if (group.isLastInGroup) 6.dp else 0.dp,
            )
        val publisherColorConfig = LocalReaderPublisherColorConfig.current
        val effectiveColorMode =
            if (respectPublisherStyles) publisherColorConfig.mode else PublisherColorMode.OFF
        val bgModifier =
            when {
                hasExplicitBg && effectiveColorMode != PublisherColorMode.OFF -> {
                    val mapped =
                        PublisherColorMapper.mapContainerColor(
                            rawArgb = group.backgroundColorArgb,
                            mode = effectiveColorMode,
                            pageBackground = publisherColorConfig.backgroundColor,
                            isDarkTheme = isDark,
                            isBorder = false,
                        )
                    if (mapped == Color.Unspecified) {
                        Modifier
                    } else if (effectiveColorMode == PublisherColorMode.ORIGINAL) {
                        Modifier.background(mapped, shape)
                    } else {
                        val clampedAlpha = mapped.alpha.coerceAtMost(if (isDark) 0.28f else 0.22f)
                        Modifier.background(mapped.copy(alpha = clampedAlpha), shape)
                    }
                }
                isCallout && !hasExplicitBorder ->
                    Modifier.background(accentColor.copy(alpha = 0.08f), shape)
                else -> Modifier
            }
        val borderModifier =
            when {
                hasExplicitBorder -> {
                    val widthDp = (group.borderWidthPxX100 / 100f).coerceIn(0.5f, 4f).dp
                    val mappedBorder =
                        if (group.borderColorArgb != 0 && effectiveColorMode != PublisherColorMode.OFF) {
                            PublisherColorMapper.mapContainerColor(
                                rawArgb = group.borderColorArgb,
                                mode = effectiveColorMode,
                                pageBackground = publisherColorConfig.backgroundColor,
                                isDarkTheme = isDark,
                                isBorder = true,
                            )
                        } else {
                            Color.Unspecified
                        }
                    val color =
                        when {
                            mappedBorder == Color.Unspecified -> accentColor.copy(alpha = 0.28f)
                            effectiveColorMode == PublisherColorMode.ORIGINAL -> mappedBorder
                            else -> mappedBorder.copy(alpha = 0.55f)
                        }
                    Modifier.border(widthDp, color, shape)
                }
                isCallout && !hasExplicitBg ->
                    Modifier.border(1.dp, accentColor.copy(alpha = 0.22f), shape)
                else -> Modifier
            }
        Box(
            modifier = Modifier.fillMaxWidth().padding(top = mTop, bottom = mBottom),
            contentAlignment = boxAlignment,
        ) {
            Box(
                modifier =
                    (if (boxWidthDp != null) Modifier.width(boxWidthDp) else Modifier.fillMaxWidth())
                        .then(bgModifier)
                        .then(borderModifier)
                        .padding(start = pStart, top = pTop, end = pEnd, bottom = pBottom),
            ) {
                content()
            }
        }
    }
}

internal data class ResolvedImageSizeDp(
    val widthDp: Dp?,
    val heightDp: Dp?,
)

internal fun maxPageImageHeightDp(
    usableHeightPx: Float,
    density: Float,
): Float {
    val safeDensity = density.coerceAtLeast(1f)
    val pageBudgetDp = (usableHeightPx / safeDensity) - 24f
    return minOf(MAX_IMAGE_HEIGHT_DP, pageBudgetDp).coerceAtLeast(120f)
}

internal fun resolveImageTargetSizeDp(
    sizeHint: IrImageSizeRecord?,
    hasActiveGroup: Boolean,
    intrinsicWidthPx: Int,
    intrinsicHeightPx: Int,
    availableWidthDp: Dp,
    baseFontSizeSp: Float,
    maxHeightDp: Float = MAX_IMAGE_HEIGHT_DP,
): ResolvedImageSizeDp {
    val clampedMaxHeightDp = maxHeightDp.coerceIn(120f, MAX_IMAGE_HEIGHT_DP)
    if (sizeHint == null) return ResolvedImageSizeDp(null, null)
    val allowPercentReference: Dp? =
        if (hasActiveGroup || sizeHint.containingGroupId == 0) {
            availableWidthDp
        } else if (sizeHint.hasReducibleContentWidth) {
            resolveCssLengthToDp(
                sizeHint.reducibleContentWidth,
                baseFontSizeSp,
                containerWidthDp = availableWidthDp,
                maxDp = availableWidthDp.value,
            )
        } else {
            null
        }
    val wDp =
        resolveCssLengthToDp(sizeHint.width, baseFontSizeSp, containerWidthDp = allowPercentReference, maxDp = availableWidthDp.value)
    val maxWDp =
        resolveCssLengthToDp(sizeHint.maxWidth, baseFontSizeSp, containerWidthDp = allowPercentReference, maxDp = availableWidthDp.value)
    val hDp =
        resolveCssLengthToDp(sizeHint.height, baseFontSizeSp, containerWidthDp = null, maxDp = clampedMaxHeightDp)
    val maxHDp =
        resolveCssLengthToDp(sizeHint.maxHeight, baseFontSizeSp, containerWidthDp = null, maxDp = clampedMaxHeightDp)

    var targetW = wDp
    if (maxWDp != null) {
        targetW = if (targetW != null) minOf(targetW, maxWDp) else minOf(availableWidthDp, maxWDp)
    }
    var targetH = hDp
    if (maxHDp != null) {
        targetH = if (targetH != null) minOf(targetH, maxHDp) else maxHDp
    }
    if (targetW == null && targetH == null) return ResolvedImageSizeDp(null, null)

    val aspect = if (intrinsicWidthPx > 0 && intrinsicHeightPx > 0) intrinsicHeightPx.toFloat() / intrinsicWidthPx.toFloat() else null
    if (aspect != null && aspect > 0f) {
        if (targetW != null && targetH == null) {
            targetH = (targetW.value * aspect).coerceIn(24f, clampedMaxHeightDp).dp
        } else if (targetH != null && targetW == null) {
            targetW = (targetH.value / aspect).coerceIn(24f, availableWidthDp.value).dp
        }
    }
    return ResolvedImageSizeDp(
        widthDp = targetW?.coerceIn(24.dp, availableWidthDp),
        heightDp = targetH?.coerceIn(24.dp, clampedMaxHeightDp.dp),
    )
}

private fun effectiveParagraphLineHeightPx(
    block: TextBlock.Paragraph,
    metrics: PageMetrics,
): Float {
    if (!metrics.respectPublisherStyles) return metrics.lineHeightPx
    val typo = block.typography ?: return metrics.lineHeightPx
    val fontScale =
        if (typo.hasFlag(IrTypographyFlags.FONT_SIZE) && typo.fontSizeX100 > 0) {
            (typo.fontSizeX100 / 100f).coerceIn(0.65f, 2.4f)
        } else {
            1f
        }
    if (typo.hasFlag(IrTypographyFlags.LINE_HEIGHT)) {
        val lh = typo.lineHeight
        val mult =
            when (lh.unit) {
                IrCssLengthUnit.UNITLESS, IrCssLengthUnit.EM, IrCssLengthUnit.REM -> lh.floatValue.coerceIn(1.05f, 2.6f)
                IrCssLengthUnit.PERCENT -> (lh.floatValue / 100f).coerceIn(1.05f, 2.6f)
                IrCssLengthUnit.PX -> (lh.floatValue / (metrics.baseFontSizeSp * fontScale).coerceAtLeast(8f)).coerceIn(1.05f, 2.6f)
                else -> 1.45f
            }
        return (metrics.baseFontSizeSp * fontScale * mult * metrics.density).coerceAtLeast(16f)
    }
    return (metrics.lineHeightPx * fontScale).coerceAtLeast(16f)
}

private fun effectiveParagraphWidthUnits(
    block: TextBlock.Paragraph,
    metrics: PageMetrics,
): Double {
    if (!metrics.respectPublisherStyles) return metrics.widthUnitsPerLine
    val typo = block.typography
    val fontScale =
        if (typo != null && typo.hasFlag(IrTypographyFlags.FONT_SIZE) && typo.fontSizeX100 > 0) {
            (typo.fontSizeX100 / 100f).coerceIn(0.65f, 2.4f)
        } else {
            1f
        }
    var widthFraction = 1.0
    val group = block.layoutGroup
    if (group != null && group.width.unit == IrCssLengthUnit.PERCENT && group.width.floatValue in 20f..100f) {
        widthFraction = (group.width.floatValue / 100.0).coerceIn(0.25, 1.0)
    } else if (group != null && group.maxWidth.unit == IrCssLengthUnit.PERCENT && group.maxWidth.floatValue in 20f..100f) {
        widthFraction = (group.maxWidth.floatValue / 100.0).coerceIn(0.25, 1.0)
    }
    return ((metrics.widthUnitsPerLine * widthFraction) / fontScale).coerceAtLeast(4.0)
}

private fun splitExtraVerticalPaddingPx(
    typography: IrTypographyRecord?,
    group: TextBlockGroupInfo?,
    metrics: PageMetrics,
): Pair<Float, Float> {
    if (!metrics.respectPublisherStyles) return 0f to 0f
    var topDp = 0f
    var bottomDp = 0f
    if (typography != null) {
        if (typography.hasFlag(IrTypographyFlags.MARGIN_TOP)) {
            topDp += resolveCssLengthToDp(typography.marginTop, metrics.baseFontSizeSp, maxDp = 64f)?.value ?: 0f
        }
        if (typography.hasFlag(IrTypographyFlags.MARGIN_BOTTOM)) {
            bottomDp += resolveCssLengthToDp(typography.marginBottom, metrics.baseFontSizeSp, maxDp = 64f)?.value ?: 0f
        }
    }
    if (group != null) {
        val (groupTop, groupBottom) = publisherGroupVerticalInsetsDp(group, metrics.baseFontSizeSp)
        topDp += groupTop
        bottomDp += groupBottom
    }
    return (topDp * metrics.density) to (bottomDp * metrics.density)
}

private fun extraBlockVerticalPaddingPx(
    typography: IrTypographyRecord?,
    group: TextBlockGroupInfo?,
    metrics: PageMetrics,
): Float {
    val (topPx, bottomPx) = splitExtraVerticalPaddingPx(typography, group, metrics)
    return topPx + bottomPx
}

private fun firstLineIndentUnits(
    block: TextBlock.Paragraph,
    metrics: PageMetrics,
): Double {
    if (!metrics.respectPublisherStyles) return 0.0
    val typo = block.typography ?: return 0.0
    if (!typo.hasFlag(IrTypographyFlags.TEXT_INDENT) || typo.textIndent.isZero) return 0.0
    val indentSp = resolveCssLengthToSp(typo.textIndent, metrics.baseFontSizeSp) ?: return 0.0
    if (indentSp.value <= 0f || metrics.baseFontSizeSp <= 0f) return 0.0
    return (indentSp.value / metrics.baseFontSizeSp).toDouble().coerceIn(0.0, metrics.widthUnitsPerLine * 0.4)
}

internal data class PagedMediaSizeDp(
    val widthDp: Dp,
    val heightDp: Dp,
)

/** Resolve one stable box from publisher dimensions and the page budget, before bitmap decoding. */
internal fun resolvePagedMediaSizeDp(
    intrinsicWidthPx: Int,
    intrinsicHeightPx: Int,
    sizeHint: IrImageSizeRecord?,
    hasActiveGroup: Boolean,
    availableWidthDp: Dp,
    baseFontSizeSp: Float,
    pageHeightDp: Float,
    captionHeightDp: Float,
): PagedMediaSizeDp {
    val width = availableWidthDp.value.coerceAtLeast(1f)
    val captionGap = if (captionHeightDp > 0f) 4f else 0f
    val budget = (pageHeightDp - 12f - captionGap - captionHeightDp).coerceAtLeast(1f)
    val maxHeight = minOf(MAX_IMAGE_HEIGHT_DP, budget)
    val resolved =
        resolveImageTargetSizeDp(
            sizeHint,
            hasActiveGroup,
            intrinsicWidthPx,
            intrinsicHeightPx,
            width.dp,
            baseFontSizeSp,
            maxHeight.coerceAtLeast(120f),
        )
    val targetWidth = resolved.widthDp?.value ?: width
    val aspect =
        if (intrinsicWidthPx > 0 && intrinsicHeightPx > 0) {
            intrinsicHeightPx.toFloat() / intrinsicWidthPx
        } else {
            null
        }
    val targetHeight =
        resolved.heightDp?.value
            ?: aspect?.let { targetWidth * it }
            ?: minOf(DEFAULT_UNCONSTRAINED_IMAGE_MAX_HEIGHT_DP, maxHeight)
    val height = targetHeight.coerceIn(1f, maxHeight.coerceAtLeast(1f))
    val fittedWidth =
        if (aspect != null && resolved.heightDp == null && targetHeight > height) height / aspect else targetWidth
    return PagedMediaSizeDp(fittedWidth.coerceIn(1f, width).dp, height.dp)
}

/** Reuse the native image probe's SVG root parsing for viewBox-only illustrations. */
private fun svgMediaDimensions(block: TextBlock.Svg): Pair<Int, Int> {
    if (block.widthPx > 0 && block.heightPx > 0) return block.widthPx to block.heightPx
    return com.linleon.reader.feature.reader.ir.NativeBookIrSession.parseSvgDimensions(
        block.svgXml.take(2048).toByteArray(Charsets.UTF_8),
    ) ?: (block.widthPx to block.heightPx)
}

internal fun measurePagedImageCaptionHeightPx(
    caption: String,
    measurer: TextMeasurer,
    style: TextStyle,
    widthPx: Int,
): Float {
    if (caption.isBlank() || widthPx <= 0) return 0f
    return measurer
        .measure(caption, style = style, constraints = Constraints(maxWidth = widthPx))
        .size.height
        .toFloat()
}

private fun pagedMediaWidthDp(metrics: PageMetrics): Dp =
    (if (metrics.contentWidthPx > 0f) metrics.contentWidthPx / metrics.density.coerceAtLeast(1f) else 320f).dp

private fun captionCrowdsFigure(
    image: TextBlock.Image,
    metrics: PageMetrics,
    heightPx: Float,
    measurer: ParagraphTextMeasurer?,
): Boolean {
    val captionHeight =
        measurer?.measureImageCaptionHeightPx(image)
            ?: (estimateWrappedLines(image.caption, metrics.widthUnitsPerLine) * metrics.lineHeightPx)
    // Leave room for the figure itself in addition to vertical padding and the caption gap.
    val minimumFigureHeight = minOf(heightPx / 3f, 120f * metrics.density)
    return captionHeight + 16f * metrics.density + minimumFigureHeight > heightPx
}

private val TextBlock.Image.visibleCaption: String
    get() = captionRange?.let { caption.substring(it) } ?: caption

internal fun estimateImageBlockHeightPx(
    block: TextBlock.Image,
    metrics: PageMetrics,
    measuredCaptionHeightPx: Float? = null,
): Float {
    val density = metrics.density.coerceAtLeast(1f)
    val captionHeight =
        if (block.visibleCaption.isBlank()) {
            0f
        } else {
            measuredCaptionHeightPx ?: (estimateWrappedLines(block.visibleCaption, metrics.widthUnitsPerLine) * metrics.lineHeightPx)
        }
    val group = block.layoutGroup.takeIf { metrics.respectPublisherStyles }
    val groupHeight = extraBlockVerticalPaddingPx(null, group, metrics)
    val widthPx =
        resolvePublisherGroupContentWidthPx(
            group,
            (pagedMediaWidthDp(metrics).value * density).roundToInt(),
            density,
            metrics.baseFontSizeSp,
            metrics.respectPublisherStyles,
        )
    val size =
        resolvePagedMediaSizeDp(
            block.widthPx,
            block.heightPx,
            block.sizeHint,
            group != null,
            (widthPx / density).dp,
            metrics.baseFontSizeSp,
            (metrics.usableHeightPx - groupHeight) / density,
            captionHeight / density,
        )
    return groupHeight + size.heightDp.value * density + 12f * density + captionHeight + if (captionHeight > 0f) 4f * density else 0f
}

internal fun estimateSvgBlockHeightPx(
    block: TextBlock.Svg,
    metrics: PageMetrics,
): Float {
    val density = metrics.density.coerceAtLeast(1f)
    val (width, height) = svgMediaDimensions(block)
    val size =
        resolvePagedMediaSizeDp(
            width,
            height,
            null,
            false,
            pagedMediaWidthDp(metrics),
            metrics.baseFontSizeSp,
            metrics.usableHeightPx / density,
            0f,
        )
    return (size.heightDp.value + 12f) * density
}

private const val MAX_IMAGE_HEIGHT_DP = 520f
private const val DEFAULT_UNCONSTRAINED_IMAGE_MAX_HEIGHT_DP = 420f
internal const val BASE_FONT_SIZE_SP = 15.5f
private const val FOOTER_HEIGHT_DP = 28f
private const val FOOTER_WITH_BAR_HEIGHT_DP = 36f
private const val MINI_PLAYER_RESERVE_HEIGHT_DP = 64f
private const val MAX_EXCERPT_LEN = 80
private const val MAX_TAP_DURATION_MS = 350L
private const val TWO_FINGER_DOUBLE_TAP_MS = 550L
private const val SENTENCE_DOUBLE_TAP_MS = 320L
private const val BOOKMARK_RIBBON_HIT_START_FROM_END_DP = 80f
private const val BOOKMARK_RIBBON_HIT_END_FROM_END_DP = 24f
private const val BOOKMARK_RIBBON_HIT_H_DP = 56f
private const val WINDOW_PREFETCH_PAGES = 12
private const val WINDOW_PREFETCH_BLOCKS = 40
private const val PAGE_TURN_CAMERA_DISTANCE_MULT = 18f
private val PageTurn3dForwardEasing = CubicBezierEasing(0.32f, 0.10f, 0.25f, 1.0f)
private val PageTurn3dBackwardEasing = CubicBezierEasing(0.25f, 0.80f, 0.25f, 1.0f)

private const val RUBY_LINE_HEIGHT_MULTIPLIER = 1.95f
private const val RUBY_FONT_SCALE = 0.50f
private const val MEDIA_AUDIO_PREFIX = "media:audio:"
private const val MEDIA_VIDEO_PREFIX = "media:video:"
private const val EMBEDDED_AUDIO_CARD_HEIGHT_DP = 76f
private const val EMBEDDED_VIDEO_CARD_HEIGHT_DP = 244f
private const val EMBEDDED_MEDIA_POSTER_HEIGHT_DP = 176f
private const val EMBEDDED_MEDIA_PLAYER_HEIGHT_DP = 192f

private enum class EmbeddedMediaKind {
    AUDIO,
    VIDEO,
}

private data class EmbeddedMediaRef(
    val kind: EmbeddedMediaKind,
    val rawHref: String,
    val resourcePath: String,
    val displayTitle: String,
)

private sealed interface TextOrMediaSegment {
    data class Text(
        val text: String,
        val spans: List<IrTextSpan>,
    ) : TextOrMediaSegment

    data class Media(
        val media: EmbeddedMediaRef,
    ) : TextOrMediaSegment
}

private fun isEmbeddedMediaHref(href: String?): Boolean {
    val raw = href?.trim().orEmpty()
    return raw.startsWith(MEDIA_AUDIO_PREFIX, ignoreCase = true) ||
        raw.startsWith(MEDIA_VIDEO_PREFIX, ignoreCase = true)
}

private fun parseEmbeddedMediaLink(
    href: String?,
    labelText: String = "",
): EmbeddedMediaRef? {
    val raw = href?.trim().orEmpty()
    val (kind, path) =
        when {
            raw.startsWith(MEDIA_AUDIO_PREFIX, ignoreCase = true) ->
                EmbeddedMediaKind.AUDIO to raw.substring(MEDIA_AUDIO_PREFIX.length).trim()
            raw.startsWith(MEDIA_VIDEO_PREFIX, ignoreCase = true) ->
                EmbeddedMediaKind.VIDEO to raw.substring(MEDIA_VIDEO_PREFIX.length).trim()
            else -> return null
        }
    if (path.isEmpty()) return null
    val fallbackName =
        path
            .substringBefore('#')
            .substringBefore('?')
            .substringAfterLast('/')
            .ifBlank { path }
    val cleanedLabel =
        labelText
            .trim()
            .removePrefix("[")
            .removeSuffix("]")
            .replace(Regex("^(?i)(audio|video)\\s*:\\s*"), "")
            .trim()
    return EmbeddedMediaRef(
        kind = kind,
        rawHref = raw,
        resourcePath = path,
        displayTitle = cleanedLabel.ifBlank { fallbackName },
    )
}

private fun splitTextBlockByEmbeddedMedia(
    text: String,
    spans: List<IrTextSpan>,
): List<TextOrMediaSegment>? {
    val mediaSpans =
        spans
            .filter { isEmbeddedMediaHref(it.linkHref) }
            .sortedBy { it.start }
    if (mediaSpans.isEmpty()) return null
    val len = text.length
    val segments = mutableListOf<TextOrMediaSegment>()
    var cursor = 0
    for (span in mediaSpans) {
        val mStart = span.start.coerceIn(cursor, len)
        val mEnd = span.end.coerceIn(mStart, len)
        val labelText = if (mEnd > mStart) text.substring(mStart, mEnd) else ""
        val mediaRef = parseEmbeddedMediaLink(span.linkHref, labelText) ?: continue
        if (mStart > cursor) {
            val segText = text.substring(cursor, mStart)
            if (segText.isNotBlank()) {
                val rebased = rebaseIrSpans(spans.filter { !isEmbeddedMediaHref(it.linkHref) }, cursor, mStart)
                segments += TextOrMediaSegment.Text(segText, rebased)
            }
        }
        segments += TextOrMediaSegment.Media(mediaRef)
        cursor = mEnd
    }
    if (cursor < len) {
        val tail = text.substring(cursor, len)
        if (tail.isNotBlank()) {
            val rebased = rebaseIrSpans(spans.filter { !isEmbeddedMediaHref(it.linkHref) }, cursor, len)
            segments += TextOrMediaSegment.Text(tail, rebased)
        }
    }
    return segments.ifEmpty { null }
}

private fun estimateEmbeddedMediaHeightPx(
    spans: List<IrTextSpan>,
    density: Float,
): Float {
    var totalDp = 0f
    for (span in spans) {
        val ref = parseEmbeddedMediaLink(span.linkHref) ?: continue
        totalDp +=
            when (ref.kind) {
                EmbeddedMediaKind.AUDIO -> EMBEDDED_AUDIO_CARD_HEIGHT_DP
                EmbeddedMediaKind.VIDEO -> EMBEDDED_VIDEO_CARD_HEIGHT_DP
            }
        totalDp += 8f
    }
    return totalDp * density.coerceAtLeast(1f)
}

private fun effectiveLineHeightWithRuby(
    baseStyle: TextStyle,
    spans: List<IrTextSpan>,
    blockFontSizeSp: Float,
): TextStyle {
    if (spans.none { !it.rubyAnnotation.isNullOrBlank() }) return baseStyle
    val effectiveBaseSp = if (blockFontSizeSp > 0f) blockFontSizeSp else BASE_FONT_SIZE_SP
    val minLineHeightSp = effectiveBaseSp * RUBY_LINE_HEIGHT_MULTIPLIER
    val currentLineHeightSp =
        when {
            baseStyle.lineHeight.isSp -> baseStyle.lineHeight.value
            baseStyle.lineHeight.isEm -> effectiveBaseSp * baseStyle.lineHeight.value
            else -> effectiveBaseSp * 1.5f
        }
    return if (currentLineHeightSp < minLineHeightSp) {
        baseStyle.copy(lineHeight = minLineHeightSp.sp)
    } else {
        baseStyle
    }
}

private fun formatMediaDurationMs(ms: Int): String {
    val totalSec = (ms.coerceAtLeast(0)) / 1000
    val minutes = totalSec / 60
    val seconds = totalSec % 60
    return String.format(java.util.Locale.ROOT, "%d:%02d", minutes, seconds)
}

private class AudioPlayerHolder {
    var player: MediaPlayer? = null
}

private class VideoViewHolder {
    var view: VideoView? = null
}

@Composable
private fun EmbeddedMediaCard(
    media: EmbeddedMediaRef,
    textColor: Color,
    accentColor: Color,
    codeBg: Color,
    modifier: Modifier = Modifier,
) {
    val isDark = LocalReaderIsDark.current
    val chrome =
        LocalReaderToolbarChrome.current
            ?: remember(textColor, accentColor, codeBg, isDark) {
                val baseSurface = if (codeBg != Color.Unspecified) codeBg else textColor.copy(alpha = 0.06f)
                QuietChromeTokens(
                    bg = baseSurface,
                    surface = baseSurface,
                    card = baseSurface,
                    groupBg = baseSurface,
                    ink = textColor,
                    inkMuted = textColor.copy(alpha = 0.66f),
                    accent = accentColor,
                    accentSoft = accentColor.copy(alpha = if (isDark) 0.24f else 0.14f),
                    border = textColor.copy(alpha = 0.16f),
                    borderSubtle = textColor.copy(alpha = 0.10f),
                    isDark = isDark,
                )
            }
    when (media.kind) {
        EmbeddedMediaKind.AUDIO -> InlineAudioPlayerCard(media = media, chrome = chrome, modifier = modifier)
        EmbeddedMediaKind.VIDEO -> InlineVideoPlayerCard(media = media, chrome = chrome, modifier = modifier)
    }
}

@Composable
private fun InlineAudioPlayerCard(
    media: EmbeddedMediaRef,
    chrome: QuietChromeTokens,
    modifier: Modifier = Modifier,
) {
    val extractor = LocalIrMediaExtractor.current
    val scope = rememberCoroutineScope()
    val holder = remember(media.rawHref) { AudioPlayerHolder() }
    var isExtracting by remember(media.rawHref) { mutableStateOf(false) }
    var isPrepared by remember(media.rawHref) { mutableStateOf(false) }
    var isPlaying by remember(media.rawHref) { mutableStateOf(false) }
    var isUnavailable by remember(media.rawHref) { mutableStateOf(false) }
    var hasError by remember(media.rawHref) { mutableStateOf(false) }
    var positionMs by remember(media.rawHref) { mutableIntStateOf(0) }
    var durationMs by remember(media.rawHref) { mutableIntStateOf(0) }
    var isScrubbing by remember(media.rawHref) { mutableStateOf(false) }
    var scrubFraction by remember(media.rawHref) { mutableFloatStateOf(0f) }

    fun releasePlayer() {
        val current = holder.player ?: return
        holder.player = null
        runCatching {
            if (current.isPlaying) {
                current.stop()
            }
        }
        runCatching { current.reset() }
        runCatching { current.release() }
        isPrepared = false
        isPlaying = false
    }

    DisposableEffect(media.rawHref) {
        onDispose {
            releasePlayer()
        }
    }

    LaunchedEffect(isPlaying, isPrepared, isScrubbing, holder) {
        while (isPlaying && isPrepared) {
            val mp = holder.player ?: break
            if (!isScrubbing) {
                val pos = runCatching { mp.currentPosition }.getOrDefault(positionMs)
                positionMs = pos.coerceIn(0, durationMs.coerceAtLeast(pos))
            }
            delay(250L)
        }
    }

    fun startFromFile(file: File) {
        releasePlayer()
        hasError = false
        isUnavailable = false
        val player = MediaPlayer()
        holder.player = player
        runCatching {
            player.setDataSource(file.absolutePath)
            player.setOnPreparedListener { mp ->
                if (holder.player !== mp) return@setOnPreparedListener
                durationMs = runCatching { mp.duration }.getOrDefault(0).coerceAtLeast(0)
                positionMs = 0
                isPrepared = true
                runCatching { mp.start() }
                    .onSuccess { isPlaying = true }
                    .onFailure {
                        hasError = true
                        isPlaying = false
                    }
            }
            player.setOnCompletionListener { mp ->
                if (holder.player !== mp) return@setOnCompletionListener
                isPlaying = false
                positionMs = 0
                runCatching { mp.seekTo(0) }
            }
            player.setOnErrorListener { mp, _, _ ->
                if (holder.player === mp) {
                    isPlaying = false
                    isPrepared = false
                    hasError = true
                }
                true
            }
            player.prepareAsync()
        }.onFailure {
            releasePlayer()
            hasError = true
        }
    }

    fun onTogglePlayback() {
        if (isExtracting) return
        val existing = holder.player
        if (existing != null && isPrepared) {
            if (isPlaying) {
                runCatching { existing.pause() }
                isPlaying = false
            } else {
                runCatching { existing.start() }
                    .onSuccess { isPlaying = true }
                    .onFailure {
                        hasError = true
                        isPlaying = false
                    }
            }
            return
        }
        val activeExtractor = extractor
        if (activeExtractor == null) {
            isUnavailable = true
            hasError = false
            return
        }
        isExtracting = true
        hasError = false
        isUnavailable = false
        scope.launch {
            val extracted = runCatching { activeExtractor(media.rawHref) }.getOrNull()
            isExtracting = false
            if (extracted == null || !extracted.isFile) {
                isUnavailable = true
                return@launch
            }
            startFromFile(extracted)
        }
    }

    val displayedFraction =
        when {
            isScrubbing -> scrubFraction.coerceIn(0f, 1f)
            durationMs > 0 -> (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
            else -> 0f
        }
    val playCd = stringResource(com.linleon.reader.core.ui.R.string.reader_media_play_cd)
    val pauseCd = stringResource(com.linleon.reader.core.ui.R.string.reader_media_pause_cd)
    val retryCd = stringResource(com.linleon.reader.core.ui.R.string.reader_media_retry_cd)
    val audioLabel = stringResource(com.linleon.reader.core.ui.R.string.reader_media_audio_label)
    val loadingText = stringResource(com.linleon.reader.core.ui.R.string.reader_media_loading)
    val unavailableText = stringResource(com.linleon.reader.core.ui.R.string.reader_media_unavailable)
    val errorText = stringResource(com.linleon.reader.core.ui.R.string.reader_media_error)

    QuietSurface(
        role = QuietMaterialRole.CARD_CONTENT,
        chrome = chrome,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, chrome.border),
        modifier = modifier,
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            IconButton(
                onClick = ::onTogglePlayback,
                modifier =
                    Modifier
                        .size(48.dp)
                        .background(chrome.accentSoft, CircleShape),
            ) {
                when {
                    isExtracting ->
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = chrome.accent,
                        )
                    isPlaying ->
                        Icon(
                            imageVector = Lucide.Pause,
                            contentDescription = pauseCd,
                            tint = chrome.accent,
                            modifier = Modifier.size(20.dp),
                        )
                    hasError || isUnavailable ->
                        Icon(
                            imageVector = Lucide.RefreshCw,
                            contentDescription = retryCd,
                            tint = chrome.accent,
                            modifier = Modifier.size(20.dp),
                        )
                    else ->
                        Icon(
                            imageVector = Lucide.Play,
                            contentDescription = playCd,
                            tint = chrome.accent,
                            modifier = Modifier.size(20.dp),
                        )
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = if (hasError || isUnavailable) Lucide.CircleAlert else Lucide.Volume2,
                        contentDescription = audioLabel,
                        tint = if (hasError || isUnavailable) chrome.accent else chrome.inkMuted,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = media.displayTitle,
                        color = chrome.ink,
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text =
                            when {
                                isExtracting -> loadingText
                                isUnavailable -> unavailableText
                                hasError -> errorText
                                isPrepared && durationMs > 0 ->
                                    "${formatMediaDurationMs(positionMs)} / ${formatMediaDurationMs(durationMs)}"
                                else -> audioLabel
                            },
                        color = chrome.inkMuted,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (isPrepared && durationMs > 0) {
                    QuietThinSlider(
                        value = displayedFraction,
                        onValueChange = { frac ->
                            isScrubbing = true
                            scrubFraction = frac.coerceIn(0f, 1f)
                            positionMs = (durationMs * scrubFraction).roundToInt()
                        },
                        onValueChangeFinished = {
                            val target = (durationMs * scrubFraction).roundToInt().coerceIn(0, durationMs)
                            positionMs = target
                            runCatching { holder.player?.seekTo(target) }
                            isScrubbing = false
                        },
                        chrome = chrome,
                        height = 24.dp,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    Box(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(vertical = 9.dp)
                                .height(3.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(chrome.borderSubtle),
                    )
                }
            }
        }
    }
}

@Composable
private fun InlineVideoPlayerCard(
    media: EmbeddedMediaRef,
    chrome: QuietChromeTokens,
    modifier: Modifier = Modifier,
) {
    val extractor = LocalIrMediaExtractor.current
    val scope = rememberCoroutineScope()
    val holder = remember(media.rawHref) { VideoViewHolder() }
    var extractedFile by remember(media.rawHref) { mutableStateOf<File?>(null) }
    var isExtracting by remember(media.rawHref) { mutableStateOf(false) }
    var isPrepared by remember(media.rawHref) { mutableStateOf(false) }
    var isPlaying by remember(media.rawHref) { mutableStateOf(false) }
    var isUnavailable by remember(media.rawHref) { mutableStateOf(false) }
    var hasError by remember(media.rawHref) { mutableStateOf(false) }
    var positionMs by remember(media.rawHref) { mutableIntStateOf(0) }
    var durationMs by remember(media.rawHref) { mutableIntStateOf(0) }
    var isScrubbing by remember(media.rawHref) { mutableStateOf(false) }
    var scrubFraction by remember(media.rawHref) { mutableFloatStateOf(0f) }

    DisposableEffect(media.rawHref) {
        onDispose {
            runCatching { holder.view?.stopPlayback() }
            holder.view = null
        }
    }

    LaunchedEffect(isPlaying, isPrepared, isScrubbing, holder) {
        while (isPlaying && isPrepared) {
            val vv = holder.view ?: break
            if (!isScrubbing) {
                val pos = runCatching { vv.currentPosition }.getOrDefault(positionMs)
                positionMs = pos.coerceIn(0, durationMs.coerceAtLeast(pos))
            }
            delay(250L)
        }
    }

    fun requestExtractAndPlay() {
        if (isExtracting) return
        val activeFile = extractedFile
        if (activeFile != null && activeFile.isFile) {
            val vv = holder.view
            if (vv != null && isPrepared) {
                if (isPlaying) {
                    runCatching { vv.pause() }
                    isPlaying = false
                } else {
                    runCatching { vv.start() }
                    isPlaying = true
                }
            }
            return
        }
        val activeExtractor = extractor
        if (activeExtractor == null) {
            isUnavailable = true
            hasError = false
            return
        }
        isExtracting = true
        hasError = false
        isUnavailable = false
        scope.launch {
            val file = runCatching { activeExtractor(media.rawHref) }.getOrNull()
            isExtracting = false
            if (file == null || !file.isFile) {
                isUnavailable = true
                return@launch
            }
            extractedFile = file
        }
    }

    val displayedFraction =
        when {
            isScrubbing -> scrubFraction.coerceIn(0f, 1f)
            durationMs > 0 -> (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
            else -> 0f
        }
    val playCd = stringResource(com.linleon.reader.core.ui.R.string.reader_media_play_cd)
    val pauseCd = stringResource(com.linleon.reader.core.ui.R.string.reader_media_pause_cd)
    val retryCd = stringResource(com.linleon.reader.core.ui.R.string.reader_media_retry_cd)
    val videoLabel = stringResource(com.linleon.reader.core.ui.R.string.reader_media_video_label)
    val loadingText = stringResource(com.linleon.reader.core.ui.R.string.reader_media_loading)
    val unavailableText = stringResource(com.linleon.reader.core.ui.R.string.reader_media_unavailable)
    val errorText = stringResource(com.linleon.reader.core.ui.R.string.reader_media_error)

    QuietSurface(
        role = QuietMaterialRole.CARD_CONTENT,
        chrome = chrome,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, chrome.border),
        modifier = modifier,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            val activeFile = extractedFile
            if (activeFile != null && !hasError) {
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .height(EMBEDDED_MEDIA_PLAYER_HEIGHT_DP.dp)
                            .clipToBounds()
                            .background(chrome.bg),
                    contentAlignment = Alignment.Center,
                ) {
                    AndroidView(
                        factory = { ctx ->
                            VideoView(ctx).also { vv ->
                                holder.view = vv
                                vv.setOnPreparedListener { mp ->
                                    durationMs = runCatching { mp.duration }.getOrDefault(0).coerceAtLeast(0)
                                    positionMs = 0
                                    isPrepared = true
                                    hasError = false
                                    runCatching { vv.start() }
                                    isPlaying = true
                                }
                                vv.setOnCompletionListener {
                                    isPlaying = false
                                    positionMs = 0
                                    runCatching { vv.seekTo(0) }
                                }
                                vv.setOnErrorListener { _, _, _ ->
                                    isPlaying = false
                                    isPrepared = false
                                    hasError = true
                                    true
                                }
                                vv.setVideoPath(activeFile.absolutePath)
                            }
                        },
                        update = { vv ->
                            if (holder.view !== vv) {
                                holder.view = vv
                            }
                        },
                        onRelease = { vv ->
                            runCatching { vv.stopPlayback() }
                            if (holder.view === vv) {
                                holder.view = null
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            } else {
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .height(EMBEDDED_MEDIA_POSTER_HEIGHT_DP.dp)
                            .background(chrome.ink.copy(alpha = if (chrome.isDark) 0.14f else 0.08f))
                            .clickable(onClick = ::requestExtractAndPlay),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier =
                            Modifier
                                .size(56.dp)
                                .background(chrome.surface.copy(alpha = 0.92f), CircleShape)
                                .border(1.dp, chrome.border, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        when {
                            isExtracting ->
                                CircularProgressIndicator(
                                    modifier = Modifier.size(22.dp),
                                    strokeWidth = 2.dp,
                                    color = chrome.accent,
                                )
                            hasError || isUnavailable ->
                                Icon(
                                    imageVector = Lucide.RefreshCw,
                                    contentDescription = retryCd,
                                    tint = chrome.accent,
                                    modifier = Modifier.size(22.dp),
                                )
                            else ->
                                Icon(
                                    imageVector = Lucide.Play,
                                    contentDescription = playCd,
                                    tint = chrome.accent,
                                    modifier = Modifier.size(24.dp),
                                )
                        }
                    }
                    Text(
                        text =
                            when {
                                isExtracting -> loadingText
                                isUnavailable -> unavailableText
                                hasError -> errorText
                                else -> videoLabel
                            },
                        color = chrome.inkMuted,
                        style = MaterialTheme.typography.labelSmall,
                        modifier =
                            Modifier
                                .align(Alignment.BottomEnd)
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                    )
                }
            }
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                IconButton(
                    onClick = ::requestExtractAndPlay,
                    modifier = Modifier.size(48.dp),
                ) {
                    when {
                        isExtracting ->
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = chrome.accent,
                            )
                        isPlaying ->
                            Icon(
                                imageVector = Lucide.Pause,
                                contentDescription = pauseCd,
                                tint = chrome.accent,
                                modifier = Modifier.size(18.dp),
                            )
                        hasError || isUnavailable ->
                            Icon(
                                imageVector = Lucide.RefreshCw,
                                contentDescription = retryCd,
                                tint = chrome.accent,
                                modifier = Modifier.size(18.dp),
                            )
                        else ->
                            Icon(
                                imageVector = Lucide.Play,
                                contentDescription = playCd,
                                tint = chrome.accent,
                                modifier = Modifier.size(18.dp),
                            )
                    }
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = media.displayTitle,
                            color = chrome.ink,
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (isPrepared && durationMs > 0) {
                            Text(
                                text = "${formatMediaDurationMs(positionMs)} / ${formatMediaDurationMs(durationMs)}",
                                color = chrome.inkMuted,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                            )
                        }
                    }
                    if (isPrepared && durationMs > 0) {
                        QuietThinSlider(
                            value = displayedFraction,
                            onValueChange = { frac ->
                                isScrubbing = true
                                scrubFraction = frac.coerceIn(0f, 1f)
                                positionMs = (durationMs * scrubFraction).roundToInt()
                            },
                            onValueChangeFinished = {
                                val target = (durationMs * scrubFraction).roundToInt().coerceIn(0, durationMs)
                                positionMs = target
                                runCatching { holder.view?.seekTo(target) }
                                isScrubbing = false
                            },
                            chrome = chrome,
                            height = 24.dp,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
}
