package com.linleon.reader.feature.reader.text

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextGeometricTransform
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import java.text.Bidi

internal enum class JustificationSpacingMode {
    SCALE_X,
    LETTER_SPACING,
}

internal data class ReaderJustificationResult(
    val layout: TextLayoutResult,
    val annotated: AnnotatedString,
    val style: TextStyle,
    val justifiedLineCount: Int,
    val lineBreaksPreserved: Boolean,
    val fellBackToNatural: Boolean,
)

private const val MAX_SPACE_SCALE_X = 2.8f
private const val MIN_FILL_RATIO_FOR_JUSTIFY = 0.62f
private const val LINE_SAFETY_MARGIN_PX = 1.5f
private const val MIN_REMAINING_SPACE_PX = 1.5f

/**
 * Measures a paragraph with [TextAlign.Start] and, when [style].textAlign is [TextAlign.Justify],
 * distributes remaining line width across eligible ASCII space characters on non-final lines via
 * per-space [SpanStyle] overrides so Android's [TextLayoutResult] keeps exact glyph, selection,
 * handle, highlight, and hit-test geometry in sync with rendered output.
 */
internal fun measureReaderJustifiedLayout(
    textMeasurer: TextMeasurer,
    text: AnnotatedString,
    style: TextStyle,
    maxWidthPx: Int,
    density: Float,
    fontScale: Float = 1f,
    spacingMode: JustificationSpacingMode = JustificationSpacingMode.SCALE_X,
    useSimpleLineBreakOnPass2: Boolean = false,
): ReaderJustificationResult? {
    if (text.isEmpty() || maxWidthPx <= 0) return null
    val constraints = Constraints(maxWidth = maxWidthPx)
    if (style.textAlign != TextAlign.Justify) {
        val layout =
            runCatching {
                textMeasurer.measure(
                    text = text,
                    style = style,
                    constraints = constraints,
                    softWrap = true,
                    overflow = TextOverflow.Clip,
                )
            }.getOrNull() ?: return null
        return ReaderJustificationResult(
            layout = layout,
            annotated = text,
            style = style,
            justifiedLineCount = 0,
            lineBreaksPreserved = true,
            fellBackToNatural = false,
        )
    }

    val naturalStyle = style.copy(textAlign = TextAlign.Start)
    val naturalLayout =
        runCatching {
            textMeasurer.measure(
                text = text,
                style = naturalStyle,
                constraints = constraints,
                softWrap = true,
                overflow = TextOverflow.Clip,
            )
        }.getOrNull() ?: return null

    // Single-line paragraphs or BiDi/RTL paragraphs stay on the natural fast path.
    if (naturalLayout.lineCount <= 1 || hasRtlOrMixedBidi(text.text)) {
        return ReaderJustificationResult(
            layout = naturalLayout,
            annotated = text,
            style = naturalStyle,
            justifiedLineCount = 0,
            lineBreaksPreserved = true,
            fellBackToNatural = false,
        )
    }

    val pxPerSp = (density * fontScale).coerceAtLeast(0.5f)
    val baseFontSizePx = if (style.fontSize.isSp) style.fontSize.value * pxPerSp else 16f * pxPerSp
    val pass2Style =
        if (useSimpleLineBreakOnPass2) {
            naturalStyle.copy(lineBreak = LineBreak.Simple)
        } else {
            naturalStyle
        }

    val excludedLines = HashSet<Int>()
    var safetyMarginPx = LINE_SAFETY_MARGIN_PX
    repeat(2) { attempt ->
        val justifiedSpans =
            computeJustifiedSpaceSpans(
                layout = naturalLayout,
                text = text,
                maxWidthPx = maxWidthPx,
                density = density,
                fontScale = fontScale,
                baseFontSizePx = baseFontSizePx,
                spacingMode = spacingMode,
                safetyMarginPx = safetyMarginPx,
                excludedLines = excludedLines,
            )
        if (justifiedSpans.isEmpty()) {
            return ReaderJustificationResult(
                layout = naturalLayout,
                annotated = text,
                style = naturalStyle,
                justifiedLineCount = 0,
                lineBreaksPreserved = true,
                fellBackToNatural = false,
            )
        }

        val justifiedAnnotated =
            buildAnnotatedString {
                append(text)
                for (span in justifiedSpans) {
                    addStyle(span.item, span.start, span.end)
                }
            }
        val justifiedLayout =
            runCatching {
                textMeasurer.measure(
                    text = justifiedAnnotated,
                    style = pass2Style,
                    constraints = constraints,
                    softWrap = true,
                    overflow = TextOverflow.Clip,
                )
            }.getOrNull()

        if (justifiedLayout != null && lineStartsMatch(naturalLayout, justifiedLayout)) {
            return ReaderJustificationResult(
                layout = justifiedLayout,
                annotated = justifiedAnnotated,
                style = pass2Style,
                justifiedLineCount = countJustifiedLines(naturalLayout, justifiedSpans),
                lineBreaksPreserved = true,
                fellBackToNatural = false,
            )
        }

        if (attempt == 0 && justifiedLayout != null) {
            // Identify the first line whose break shifted and exclude it, plus widen safety margin slightly.
            val firstMismatchLine = findFirstMismatchedLine(naturalLayout, justifiedLayout)
            if (firstMismatchLine >= 0) {
                excludedLines.add(firstMismatchLine)
                if (firstMismatchLine > 0) excludedLines.add(firstMismatchLine - 1)
            }
            safetyMarginPx = LINE_SAFETY_MARGIN_PX + 2.5f
        }
    }

    // Safe fallback: preserve exact line breaks and geometry without risking drift.
    return ReaderJustificationResult(
        layout = naturalLayout,
        annotated = text,
        style = naturalStyle,
        justifiedLineCount = 0,
        lineBreaksPreserved = false,
        fellBackToNatural = true,
    )
}

private fun hasRtlOrMixedBidi(raw: String): Boolean {
    if (raw.isEmpty()) return false
    for (ch in raw) {
        val dir = Character.getDirectionality(ch)
        if (
            dir == Character.DIRECTIONALITY_RIGHT_TO_LEFT ||
            dir == Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC ||
            dir == Character.DIRECTIONALITY_RIGHT_TO_LEFT_EMBEDDING ||
            dir == Character.DIRECTIONALITY_RIGHT_TO_LEFT_OVERRIDE
        ) {
            return true
        }
    }
    return Bidi.requiresBidi(raw.toCharArray(), 0, raw.length)
}

private fun lineStartsMatch(
    natural: TextLayoutResult,
    justified: TextLayoutResult,
): Boolean {
    if (natural.lineCount != justified.lineCount) return false
    for (line in 0 until natural.lineCount) {
        if (natural.getLineStart(line) != justified.getLineStart(line)) return false
    }
    return true
}

private fun findFirstMismatchedLine(
    natural: TextLayoutResult,
    justified: TextLayoutResult,
): Int {
    val minLines = minOf(natural.lineCount, justified.lineCount)
    for (line in 1 until minLines) {
        if (natural.getLineStart(line) != justified.getLineStart(line)) {
            return line - 1
        }
    }
    return (minLines - 1).coerceAtLeast(0)
}

private fun countJustifiedLines(
    layout: TextLayoutResult,
    spans: List<AnnotatedString.Range<SpanStyle>>,
): Int {
    val lines = HashSet<Int>()
    for (span in spans) {
        lines.add(layout.getLineForOffset(span.start))
    }
    return lines.size
}

private fun computeJustifiedSpaceSpans(
    layout: TextLayoutResult,
    text: AnnotatedString,
    maxWidthPx: Int,
    density: Float,
    fontScale: Float,
    baseFontSizePx: Float,
    spacingMode: JustificationSpacingMode,
    safetyMarginPx: Float,
    excludedLines: Set<Int>,
): List<AnnotatedString.Range<SpanStyle>> {
    val raw = text.text
    val result = ArrayList<AnnotatedString.Range<SpanStyle>>()
    val targetRightPx = maxWidthPx.toFloat() - safetyMarginPx
    val pxPerSp = (density * fontScale).coerceAtLeast(0.5f)
    val textIndent = layout.layoutInput.style.textIndent
    val firstLineIndentPx =
        if (textIndent != null && textIndent.firstLine.isSp) textIndent.firstLine.value * pxPerSp else 0f
    val restLineIndentPx =
        if (textIndent != null && textIndent.restLine.isSp) textIndent.restLine.value * pxPerSp else 0f

    // Never justify the final line of a paragraph.
    for (line in 0 until layout.lineCount - 1) {
        if (line in excludedLines) continue
        val lineStart = layout.getLineStart(line)
        val rawLineEnd = layout.getLineEnd(line, visibleEnd = false)
        // Never justify a line terminated by an explicit newline.
        if (rawLineEnd > lineStart && raw[rawLineEnd - 1] == '\n') continue

        val visibleEnd = layout.getLineEnd(line, visibleEnd = true)
        if (visibleEnd <= lineStart) continue

        var firstNonSpace = lineStart
        while (firstNonSpace < visibleEnd && raw[firstNonSpace] == ' ') {
            firstNonSpace++
        }
        var lastNonSpace = visibleEnd - 1
        while (lastNonSpace >= firstNonSpace && raw[lastNonSpace] == ' ') {
            lastNonSpace--
        }
        if (lastNonSpace <= firstNonSpace) continue

        // Skip lines that end with an automatic mid-word hyphen: expanding spaces on a
        // hyphenated line can shift Hyphens.Auto break points or overflow the synthetic '-' glyph.
        val isAutoHyphenatedLine =
            visibleEnd < raw.length &&
                raw[visibleEnd - 1].isLetter() &&
                raw[visibleEnd].isLetter()
        if (isAutoHyphenatedLine) continue

        val lineIndentPx = if (line == 0) firstLineIndentPx else restLineIndentPx
        val firstBoxLeft = layout.getBoundingBox(firstNonSpace).left
        val lastBoxRight = layout.getBoundingBox(lastNonSpace).right
        val lineLeft = maxOf(layout.getLineLeft(line), firstBoxLeft, lineIndentPx)
        val lineRight = maxOf(layout.getLineRight(line), lastBoxRight, lineLeft + (layout.getLineRight(line) - layout.getLineLeft(line)))
        val naturalWidth = (lineRight - lineLeft).coerceAtLeast(0f)
        val availableWidth = (targetRightPx - lineLeft).coerceAtLeast(0f)
        if (availableWidth <= 0f) continue
        if (naturalWidth / availableWidth < MIN_FILL_RATIO_FOR_JUSTIFY) continue

        val remainingPx = targetRightPx - lineRight
        if (remainingPx < MIN_REMAINING_SPACE_PX) continue

        val spaceIndices = ArrayList<Int>(12)
        for (i in firstNonSpace..lastNonSpace) {
            if (raw[i] == ' ') {
                spaceIndices.add(i)
            }
        }
        if (spaceIndices.isEmpty()) continue

        val extraPerSpacePx = remainingPx / spaceIndices.size
        when (spacingMode) {
            JustificationSpacingMode.SCALE_X -> {
                for (idx in spaceIndices) {
                    val box = layout.getBoundingBox(idx)
                    val spaceWidthPx = (box.right - box.left).coerceAtLeast(1f)
                    val scaleX = ((spaceWidthPx + extraPerSpacePx) / spaceWidthPx).coerceIn(1f, MAX_SPACE_SCALE_X)
                    if (scaleX > 1.01f) {
                        result.add(
                            AnnotatedString.Range(
                                item = SpanStyle(textGeometricTransform = TextGeometricTransform(scaleX = scaleX)),
                                start = idx,
                                end = idx + 1,
                            ),
                        )
                    }
                }
            }
            JustificationSpacingMode.LETTER_SPACING -> {
                val maxExtraPx = (baseFontSizePx * 0.28f * (MAX_SPACE_SCALE_X - 1f)).coerceAtLeast(extraPerSpacePx)
                val clampedExtraPx = extraPerSpacePx.coerceAtMost(maxExtraPx)
                val extraSp: TextUnit = (clampedExtraPx / pxPerSp).sp
                if (extraSp.value > 0.05f) {
                    val spanStyle = SpanStyle(letterSpacing = extraSp)
                    for (idx in spaceIndices) {
                        result.add(AnnotatedString.Range(item = spanStyle, start = idx, end = idx + 1))
                    }
                }
            }
        }
    }
    return result
}
