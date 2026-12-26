package com.linleon.reader.feature.reader

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.linleon.reader.core.ui.components.QuietGlassSurface
import com.linleon.reader.core.ui.theme.QuietChromeTokens
import com.linleon.reader.model.ReaderSettings
import kotlin.math.abs

/** Layout slider metrics that support Drag-to-Ghost live preview on the reading canvas. */
enum class LayoutDragMetric {
    LINE_HEIGHT,
    PARAGRAPH_SPACING,
    LETTER_SPACING,
    HORIZONTAL_MARGIN,
    VERTICAL_MARGIN,
}

/** Live state emitted while the user drags a layout slider in [LayoutTabContent]. */
data class ActiveLayoutDrag(
    val metric: LayoutDragMetric,
    val label: String,
    val valueText: String,
    val fraction: Float,
    val defaultFraction: Float,
    val bipolarOriginFraction: Float? = null,
)

/**
 * Distinct 16dp geometric micro-icons for the 5 reader layout controls:
 * - [LayoutDragMetric.LINE_HEIGHT]: vertical double-arrow + 3 uniform lines
 * - [LayoutDragMetric.PARAGRAPH_SPACING]: vertical gap arrow + 2 tight 2-line blocks
 * - [LayoutDragMetric.LETTER_SPACING]: two glyphs with a horizontal double-arrow below
 * - [LayoutDragMetric.HORIZONTAL_MARGIN]: page frame with inner vertical margin guides
 * - [LayoutDragMetric.VERTICAL_MARGIN]: page frame with inner horizontal margin guides
 */
@Composable
internal fun LayoutMetricIcon(
    metric: LayoutDragMetric,
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.size(16.dp)) {
        val w = size.width
        val h = size.height
        val stroke = 1.35.dp.toPx()
        val thinStroke = 1.15.dp.toPx()

        when (metric) {
            LayoutDragMetric.LINE_HEIGHT -> {
                // Vertical double-arrow on left
                val ax = w * 0.22f
                val topY = h * 0.16f
                val botY = h * 0.84f
                val head = w * 0.12f
                drawLine(tint, Offset(ax, topY), Offset(ax, botY), strokeWidth = thinStroke, cap = StrokeCap.Round)
                drawLine(tint, Offset(ax - head, topY + head), Offset(ax, topY), strokeWidth = thinStroke, cap = StrokeCap.Round)
                drawLine(tint, Offset(ax + head, topY + head), Offset(ax, topY), strokeWidth = thinStroke, cap = StrokeCap.Round)
                drawLine(tint, Offset(ax - head, botY - head), Offset(ax, botY), strokeWidth = thinStroke, cap = StrokeCap.Round)
                drawLine(tint, Offset(ax + head, botY - head), Offset(ax, botY), strokeWidth = thinStroke, cap = StrokeCap.Round)
                // 3 uniform horizontal text lines on right
                val lx = w * 0.46f
                val rx = w * 0.92f
                drawLine(tint, Offset(lx, h * 0.22f), Offset(rx, h * 0.22f), strokeWidth = stroke, cap = StrokeCap.Round)
                drawLine(tint, Offset(lx, h * 0.50f), Offset(rx, h * 0.50f), strokeWidth = stroke, cap = StrokeCap.Round)
                drawLine(tint, Offset(lx, h * 0.78f), Offset(rx, h * 0.78f), strokeWidth = stroke, cap = StrokeCap.Round)
            }

            LayoutDragMetric.PARAGRAPH_SPACING -> {
                // Two tight 2-line blocks on right separated by a clear paragraph gap
                val lx = w * 0.44f
                val rx = w * 0.92f
                val rxShort = w * 0.78f
                drawLine(tint, Offset(lx, h * 0.16f), Offset(rx, h * 0.16f), strokeWidth = stroke, cap = StrokeCap.Round)
                drawLine(tint, Offset(lx, h * 0.30f), Offset(rxShort, h * 0.30f), strokeWidth = stroke, cap = StrokeCap.Round)
                drawLine(tint, Offset(lx, h * 0.70f), Offset(rx, h * 0.70f), strokeWidth = stroke, cap = StrokeCap.Round)
                drawLine(tint, Offset(lx, h * 0.84f), Offset(rxShort, h * 0.84f), strokeWidth = stroke, cap = StrokeCap.Round)
                // Vertical gap double-arrow on left centered in the paragraph gap
                val ax = w * 0.21f
                val topY = h * 0.30f
                val botY = h * 0.70f
                val head = w * 0.11f
                drawLine(tint, Offset(ax, topY), Offset(ax, botY), strokeWidth = thinStroke, cap = StrokeCap.Round)
                drawLine(tint, Offset(ax - head, topY + head), Offset(ax, topY), strokeWidth = thinStroke, cap = StrokeCap.Round)
                drawLine(tint, Offset(ax + head, topY + head), Offset(ax, topY), strokeWidth = thinStroke, cap = StrokeCap.Round)
                drawLine(tint, Offset(ax - head, botY - head), Offset(ax, botY), strokeWidth = thinStroke, cap = StrokeCap.Round)
                drawLine(tint, Offset(ax + head, botY - head), Offset(ax, botY), strokeWidth = thinStroke, cap = StrokeCap.Round)
            }

            LayoutDragMetric.LETTER_SPACING -> {
                // Two geometric 'A' glyphs at top
                val topY = h * 0.14f
                val baseY = h * 0.54f
                val midY = h * 0.41f
                // Left 'A'
                drawLine(tint, Offset(w * 0.24f, topY), Offset(w * 0.12f, baseY), strokeWidth = stroke, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.24f, topY), Offset(w * 0.36f, baseY), strokeWidth = stroke, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.17f, midY), Offset(w * 0.31f, midY), strokeWidth = thinStroke, cap = StrokeCap.Round)
                // Right 'A'
                drawLine(tint, Offset(w * 0.76f, topY), Offset(w * 0.64f, baseY), strokeWidth = stroke, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.76f, topY), Offset(w * 0.88f, baseY), strokeWidth = stroke, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.69f, midY), Offset(w * 0.83f, midY), strokeWidth = thinStroke, cap = StrokeCap.Round)
                // Horizontal double-arrow below
                val ay = h * 0.80f
                val lx = w * 0.14f
                val rx = w * 0.86f
                val head = h * 0.11f
                drawLine(tint, Offset(lx, ay), Offset(rx, ay), strokeWidth = thinStroke, cap = StrokeCap.Round)
                drawLine(tint, Offset(lx + head, ay - head), Offset(lx, ay), strokeWidth = thinStroke, cap = StrokeCap.Round)
                drawLine(tint, Offset(lx + head, ay + head), Offset(lx, ay), strokeWidth = thinStroke, cap = StrokeCap.Round)
                drawLine(tint, Offset(rx - head, ay - head), Offset(rx, ay), strokeWidth = thinStroke, cap = StrokeCap.Round)
                drawLine(tint, Offset(rx - head, ay + head), Offset(rx, ay), strokeWidth = thinStroke, cap = StrokeCap.Round)
            }

            LayoutDragMetric.HORIZONTAL_MARGIN -> {
                // Miniature page frame
                val pad = 1.dp.toPx()
                val corner = CornerRadius(2.5.dp.toPx(), 2.5.dp.toPx())
                drawRoundRect(
                    color = tint.copy(alpha = 0.55f),
                    topLeft = Offset(pad, pad),
                    size = Size(w - pad * 2, h - pad * 2),
                    cornerRadius = corner,
                    style = Stroke(width = thinStroke),
                )
                // Inner vertical margin guide lines
                val leftGuide = w * 0.32f
                val rightGuide = w * 0.68f
                drawLine(
                    tint,
                    Offset(leftGuide, pad + 1.5.dp.toPx()),
                    Offset(leftGuide, h - pad - 1.5.dp.toPx()),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    tint,
                    Offset(rightGuide, pad + 1.5.dp.toPx()),
                    Offset(rightGuide, h - pad - 1.5.dp.toPx()),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round,
                )
                // Subtle center horizontal indicator
                drawLine(
                    tint.copy(alpha = 0.7f),
                    Offset(w * 0.43f, h * 0.5f),
                    Offset(w * 0.57f, h * 0.5f),
                    strokeWidth = thinStroke,
                    cap = StrokeCap.Round,
                )
            }

            LayoutDragMetric.VERTICAL_MARGIN -> {
                // Miniature page frame
                val pad = 1.dp.toPx()
                val corner = CornerRadius(2.5.dp.toPx(), 2.5.dp.toPx())
                drawRoundRect(
                    color = tint.copy(alpha = 0.55f),
                    topLeft = Offset(pad, pad),
                    size = Size(w - pad * 2, h - pad * 2),
                    cornerRadius = corner,
                    style = Stroke(width = thinStroke),
                )
                // Inner horizontal margin guide lines
                val topGuide = h * 0.32f
                val botGuide = h * 0.68f
                drawLine(
                    tint,
                    Offset(pad + 1.5.dp.toPx(), topGuide),
                    Offset(w - pad - 1.5.dp.toPx(), topGuide),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    tint,
                    Offset(pad + 1.5.dp.toPx(), botGuide),
                    Offset(w - pad - 1.5.dp.toPx(), botGuide),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round,
                )
                // Subtle center vertical indicator
                drawLine(
                    tint.copy(alpha = 0.7f),
                    Offset(w * 0.5f, h * 0.43f),
                    Offset(w * 0.5f, h * 0.57f),
                    strokeWidth = thinStroke,
                    cap = StrokeCap.Round,
                )
            }
        }
    }
}

/**
 * Translucent, non-interactive visual guides overlaid directly on the live reading page
 * while the user drags margin or spacing sliders.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ReaderLayoutLiveGuides(
    activeDrag: ActiveLayoutDrag,
    settings: ReaderSettings,
    chrome: QuietChromeTokens,
    modifier: Modifier = Modifier,
) {
    val guideFill = chrome.accent.copy(alpha = if (chrome.isDark) 0.16f else 0.13f)
    val guideFillSoft = chrome.accent.copy(alpha = if (chrome.isDark) 0.10f else 0.08f)
    val guideStroke = chrome.accent.copy(alpha = 0.72f)
    val guideStrokeSoft = chrome.accent.copy(alpha = 0.46f)
    val dashEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f), 0f)
    val topSafeModifier =
        if (settings.fullScreenMode) {
            Modifier
        } else {
            Modifier.windowInsetsPadding(WindowInsets.statusBarsIgnoringVisibility)
        }
    val bottomSafeModifier =
        if (settings.fullScreenMode) {
            Modifier
        } else {
            Modifier.windowInsetsPadding(WindowInsets.navigationBarsIgnoringVisibility)
        }

    Box(modifier = modifier.fillMaxSize()) {
        when (activeDrag.metric) {
            LayoutDragMetric.HORIZONTAL_MARGIN -> {
                val marginDp = settings.sanitizedHorizontalMarginDp.dp
                // Left margin band
                Box(
                    modifier =
                        Modifier
                            .align(Alignment.CenterStart)
                            .fillMaxHeight()
                            .width(marginDp)
                            .background(guideFill),
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        drawLine(
                            color = guideStroke,
                            start = Offset(size.width, 0f),
                            end = Offset(size.width, size.height),
                            strokeWidth = 1.5.dp.toPx(),
                            pathEffect = dashEffect,
                        )
                    }
                }
                // Right margin band
                Box(
                    modifier =
                        Modifier
                            .align(Alignment.CenterEnd)
                            .fillMaxHeight()
                            .width(marginDp)
                            .background(guideFill),
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        drawLine(
                            color = guideStroke,
                            start = Offset(0f, 0f),
                            end = Offset(0f, size.height),
                            strokeWidth = 1.5.dp.toPx(),
                            pathEffect = dashEffect,
                        )
                    }
                }
            }

            LayoutDragMetric.VERTICAL_MARGIN -> {
                val marginDp = settings.sanitizedVerticalMarginDp.dp
                // Top margin band
                Box(
                    modifier =
                        Modifier
                            .align(Alignment.TopCenter)
                            .then(topSafeModifier)
                            .fillMaxWidth()
                            .height(marginDp)
                            .background(guideFill),
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        drawLine(
                            color = guideStroke,
                            start = Offset(0f, size.height),
                            end = Offset(size.width, size.height),
                            strokeWidth = 1.5.dp.toPx(),
                            pathEffect = dashEffect,
                        )
                    }
                }
                // Bottom margin band
                Box(
                    modifier =
                        Modifier
                            .align(Alignment.BottomCenter)
                            .then(bottomSafeModifier)
                            .fillMaxWidth()
                            .height(marginDp)
                            .background(guideFill),
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        drawLine(
                            color = guideStroke,
                            start = Offset(0f, 0f),
                            end = Offset(size.width, 0f),
                            strokeWidth = 1.5.dp.toPx(),
                            pathEffect = dashEffect,
                        )
                    }
                }
            }

            LayoutDragMetric.LINE_HEIGHT -> {
                // Sample the top 3 inter-line gaps inside the active reading area
                Canvas(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .then(topSafeModifier)
                            .padding(
                                horizontal = settings.sanitizedHorizontalMarginDp.dp,
                                vertical = settings.sanitizedVerticalMarginDp.dp,
                            ),
                ) {
                    val fontSizePx = (LIVE_GUIDE_BASE_FONT_SP * settings.sanitizedFontSizeScale).sp.toPx()
                    val lineHeightPx = fontSizePx * settings.sanitizedLineHeight
                    val glyphHeightPx = fontSizePx * 0.78f
                    val strokePx = 1.25.dp.toPx()
                    val caliperX = (size.width - 14.dp.toPx()).coerceAtLeast(size.width * 0.82f)

                    for (lineIdx in 0 until 3) {
                        val gapTop = lineIdx * lineHeightPx + (lineHeightPx + glyphHeightPx) / 2f
                        val gapBottom = (lineIdx + 1) * lineHeightPx + (lineHeightPx - glyphHeightPx) / 2f
                        if (gapBottom > size.height * 0.65f) break
                        val gapHeight = (gapBottom - gapTop).coerceAtLeast(1.5.dp.toPx())
                        val isPrimary = lineIdx == 0
                        val bandFill = if (isPrimary) guideFill else guideFillSoft
                        val bandStroke = if (isPrimary) guideStroke else guideStrokeSoft

                        drawRect(
                            color = bandFill,
                            topLeft = Offset(0f, gapTop),
                            size = Size(size.width, gapHeight),
                        )
                        drawLine(
                            color = bandStroke,
                            start = Offset(0f, gapTop),
                            end = Offset(size.width, gapTop),
                            strokeWidth = strokePx,
                            pathEffect = dashEffect,
                        )
                        drawLine(
                            color = bandStroke,
                            start = Offset(0f, gapTop + gapHeight),
                            end = Offset(size.width, gapTop + gapHeight),
                            strokeWidth = strokePx,
                            pathEffect = dashEffect,
                        )
                        if (isPrimary) {
                            drawVerticalCaliper(
                                x = caliperX,
                                topY = gapTop,
                                bottomY = gapTop + gapHeight,
                                color = guideStroke,
                            )
                        }
                    }
                }
            }

            LayoutDragMetric.PARAGRAPH_SPACING -> {
                // Highlight two sample paragraph-gap bands near the top of the reading area
                Canvas(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .then(topSafeModifier)
                            .padding(
                                horizontal = settings.sanitizedHorizontalMarginDp.dp,
                                vertical = settings.sanitizedVerticalMarginDp.dp,
                            ),
                ) {
                    val fontSizePx = (LIVE_GUIDE_BASE_FONT_SP * settings.sanitizedFontSizeScale).sp.toPx()
                    val lineHeightPx = fontSizePx * settings.sanitizedLineHeight
                    val paragraphGapPx = (settings.sanitizedParagraphSpacingEm * 12f).coerceIn(2f, 24f).dp.toPx()
                    val strokePx = 1.35.dp.toPx()
                    val caliperX = size.width * 0.5f

                    val sampleOffsets = listOf(lineHeightPx * 2f, lineHeightPx * 4f + paragraphGapPx)
                    sampleOffsets.forEachIndexed { idx, gapTop ->
                        if (gapTop + paragraphGapPx > size.height * 0.65f) return@forEachIndexed
                        val isPrimary = idx == 0
                        val bandFill = if (isPrimary) guideFill else guideFillSoft
                        val bandStroke = if (isPrimary) guideStroke else guideStrokeSoft

                        drawRect(
                            color = bandFill,
                            topLeft = Offset(0f, gapTop),
                            size = Size(size.width, paragraphGapPx),
                        )
                        drawLine(
                            color = bandStroke,
                            start = Offset(0f, gapTop),
                            end = Offset(size.width, gapTop),
                            strokeWidth = strokePx,
                            pathEffect = dashEffect,
                        )
                        drawLine(
                            color = bandStroke,
                            start = Offset(0f, gapTop + paragraphGapPx),
                            end = Offset(size.width, gapTop + paragraphGapPx),
                            strokeWidth = strokePx,
                            pathEffect = dashEffect,
                        )
                        if (isPrimary) {
                            drawVerticalCaliper(
                                x = caliperX,
                                topY = gapTop,
                                bottomY = gapTop + paragraphGapPx,
                                color = guideStroke,
                            )
                        }
                    }
                }
            }

            LayoutDragMetric.LETTER_SPACING -> {
                // Highlight 5 consecutive character-gap strips on the top sample line (plus soft echo on line 2)
                Canvas(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .then(topSafeModifier)
                            .padding(
                                horizontal = settings.sanitizedHorizontalMarginDp.dp,
                                vertical = settings.sanitizedVerticalMarginDp.dp,
                            ),
                ) {
                    val fontSizePx = (LIVE_GUIDE_BASE_FONT_SP * settings.sanitizedFontSizeScale).sp.toPx()
                    val lineHeightPx = fontSizePx * settings.sanitizedLineHeight
                    val glyphHeightPx = fontSizePx * 0.84f
                    val glyphWidthPx = fontSizePx * 0.88f
                    val letterGapPx = fontSizePx * settings.sanitizedLetterSpacingEm
                    val stridePx = (glyphWidthPx + letterGapPx).coerceAtLeast(fontSizePx * 0.45f)
                    val strokePx = 1.2.dp.toPx()
                    val sampleCount = 5
                    val startX = fontSizePx * 0.2f

                    for (lineIdx in 0 until 2) {
                        val topY = lineIdx * lineHeightPx + (lineHeightPx - glyphHeightPx) / 2f
                        val bottomY = topY + glyphHeightPx
                        if (bottomY > size.height * 0.55f) break
                        val isPrimary = lineIdx == 0
                        val stripFill = if (isPrimary) guideFill else guideFillSoft
                        val stripStroke = if (isPrimary) guideStroke else guideStrokeSoft

                        for (i in 0 until sampleCount) {
                            val glyphEndX = startX + i * stridePx + glyphWidthPx
                            val nextGlyphStartX = startX + (i + 1) * stridePx
                            if (maxOf(glyphEndX, nextGlyphStartX) > size.width) break

                            val stripLeft = minOf(glyphEndX, nextGlyphStartX)
                            val stripWidth = abs(nextGlyphStartX - glyphEndX).coerceAtLeast(1.5.dp.toPx())

                            drawRect(
                                color = stripFill,
                                topLeft = Offset(stripLeft, topY),
                                size = Size(stripWidth, glyphHeightPx),
                            )
                            drawLine(
                                color = stripStroke,
                                start = Offset(stripLeft, topY),
                                end = Offset(stripLeft, bottomY),
                                strokeWidth = strokePx,
                                pathEffect = dashEffect,
                            )
                            if (abs(nextGlyphStartX - glyphEndX) >= 2.dp.toPx()) {
                                drawLine(
                                    color = stripStroke,
                                    start = Offset(stripLeft + stripWidth, topY),
                                    end = Offset(stripLeft + stripWidth, bottomY),
                                    strokeWidth = strokePx,
                                    pathEffect = dashEffect,
                                )
                            }
                        }

                        if (isPrimary) {
                            val caliperY = bottomY + 5.dp.toPx()
                            val firstLeft = startX + glyphWidthPx
                            val firstRight = startX + stridePx
                            if (maxOf(firstLeft, firstRight) <= size.width) {
                                drawHorizontalCaliper(
                                    leftX = minOf(firstLeft, firstRight),
                                    rightX = maxOf(firstLeft, firstRight),
                                    y = caliperY,
                                    color = guideStroke,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private const val LIVE_GUIDE_BASE_FONT_SP = 15.5f

private fun DrawScope.drawVerticalCaliper(
    x: Float,
    topY: Float,
    bottomY: Float,
    color: Color,
) {
    val strokePx = 1.5.dp.toPx()
    val tickHalf = 4.dp.toPx()
    val arrow = 3.dp.toPx().coerceAtMost(((bottomY - topY) * 0.35f).coerceAtLeast(0f))
    drawLine(color, Offset(x - tickHalf, topY), Offset(x + tickHalf, topY), strokeWidth = strokePx, cap = StrokeCap.Round)
    drawLine(color, Offset(x - tickHalf, bottomY), Offset(x + tickHalf, bottomY), strokeWidth = strokePx, cap = StrokeCap.Round)
    if (bottomY - topY > 1.dp.toPx()) {
        drawLine(color, Offset(x, topY), Offset(x, bottomY), strokeWidth = strokePx, cap = StrokeCap.Round)
    }
    if (arrow >= 1.5.dp.toPx()) {
        drawLine(color, Offset(x - arrow, topY + arrow), Offset(x, topY), strokeWidth = strokePx, cap = StrokeCap.Round)
        drawLine(color, Offset(x + arrow, topY + arrow), Offset(x, topY), strokeWidth = strokePx, cap = StrokeCap.Round)
        drawLine(color, Offset(x - arrow, bottomY - arrow), Offset(x, bottomY), strokeWidth = strokePx, cap = StrokeCap.Round)
        drawLine(color, Offset(x + arrow, bottomY - arrow), Offset(x, bottomY), strokeWidth = strokePx, cap = StrokeCap.Round)
    }
}

private fun DrawScope.drawHorizontalCaliper(
    leftX: Float,
    rightX: Float,
    y: Float,
    color: Color,
) {
    val strokePx = 1.5.dp.toPx()
    val tickHalf = 3.5.dp.toPx()
    val span = (rightX - leftX).coerceAtLeast(0f)
    drawLine(color, Offset(leftX, y - tickHalf), Offset(leftX, y + tickHalf), strokeWidth = strokePx, cap = StrokeCap.Round)
    drawLine(color, Offset(rightX, y - tickHalf), Offset(rightX, y + tickHalf), strokeWidth = strokePx, cap = StrokeCap.Round)
    if (span > 1.dp.toPx()) {
        drawLine(color, Offset(leftX, y), Offset(rightX, y), strokeWidth = strokePx, cap = StrokeCap.Round)
    }
}

/**
 * Compact Quiet Reader floating pill shown near the bottom while the settings sheet is ghosted
 * during a layout slider drag. Displays only the active metric icon, label, live value, and
 * miniature progress bar (with default tick and bipolar origin support).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ReaderLayoutGhostBar(
    activeDrag: ActiveLayoutDrag,
    chrome: QuietChromeTokens,
    modifier: Modifier = Modifier,
) {
    QuietGlassSurface(
        chrome = chrome,
        modifier =
            modifier
                .windowInsetsPadding(WindowInsets.navigationBarsIgnoringVisibility)
                .padding(horizontal = 24.dp, vertical = 18.dp)
                .fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = chrome.surface.copy(alpha = 0.94f),
        contentColor = chrome.ink,
        border = BorderStroke(1.dp, chrome.border),
        tonalElevation = 0.dp,
        shadowElevation = 10.dp,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LayoutMetricIcon(
                    metric = activeDrag.metric,
                    tint = chrome.accent,
                )
                Text(
                    text = activeDrag.label,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = chrome.ink,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = activeDrag.valueText,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = chrome.accent,
                )
            }
            Canvas(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                        .clip(RoundedCornerShape(999.dp)),
            ) {
                val trackHeight = 3.5.dp.toPx()
                val centerY = size.height / 2f
                val corner = CornerRadius(trackHeight / 2f, trackHeight / 2f)
                val clampedFrac = activeDrag.fraction.coerceIn(0f, 1f)
                val thumbX = size.width * clampedFrac

                drawRoundRect(
                    color = chrome.inkMuted.copy(alpha = 0.22f),
                    topLeft = Offset(0f, centerY - trackHeight / 2f),
                    size = Size(size.width, trackHeight),
                    cornerRadius = corner,
                )

                val fillLeft: Float
                val fillWidth: Float
                val originFrac = activeDrag.bipolarOriginFraction
                if (originFrac != null) {
                    val originX = size.width * originFrac.coerceIn(0f, 1f)
                    fillLeft = minOf(originX, thumbX)
                    fillWidth = abs(thumbX - originX)
                } else {
                    fillLeft = 0f
                    fillWidth = thumbX
                }
                if (fillWidth > 0f) {
                    drawRoundRect(
                        color = chrome.accent,
                        topLeft = Offset(fillLeft, centerY - trackHeight / 2f),
                        size = Size(fillWidth, trackHeight),
                        cornerRadius = corner,
                    )
                }

                val defaultX = size.width * activeDrag.defaultFraction.coerceIn(0f, 1f)
                val tickW = 1.75.dp.toPx()
                val tickH = 8.dp.toPx()
                drawRoundRect(
                    color = chrome.inkMuted.copy(alpha = 0.65f),
                    topLeft = Offset(defaultX - tickW / 2f, centerY - tickH / 2f),
                    size = Size(tickW, tickH),
                    cornerRadius = CornerRadius(tickW / 2f, tickW / 2f),
                )
            }
        }
    }
}
