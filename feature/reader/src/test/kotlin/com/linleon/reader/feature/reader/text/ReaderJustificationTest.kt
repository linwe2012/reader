package com.linleon.reader.feature.reader.text

import android.graphics.Bitmap
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.sp
import com.linleon.reader.model.TextBlock
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w640dp-h900dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReaderJustificationTest {
    @get:Rule
    val compose = createComposeRule()

    private fun renderLayoutToBitmap(
        layout: TextLayoutResult,
        widthPx: Int,
    ): Bitmap {
        val height = (layout.size.height + 16).coerceAtLeast(32)
        val bmp = Bitmap.createBitmap(widthPx + 16, height, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(android.graphics.Color.WHITE)
        val canvas = Canvas(bmp.asImageBitmap())
        layout.multiParagraph.paint(canvas = canvas, color = Color.Black)
        return bmp
    }

    private fun findWordInkRunsOnLine(
        bmp: Bitmap,
        topY: Int,
        bottomY: Int,
        minGapPx: Int = 3,
    ): List<IntRange> {
        val y0 = topY.coerceIn(0, bmp.height - 1)
        val y1 = bottomY.coerceIn(y0, bmp.height - 1)
        val hasInk = BooleanArray(bmp.width)
        for (x in 0 until bmp.width) {
            var dark = false
            for (y in y0..y1) {
                val pixel = bmp.getPixel(x, y)
                val r = android.graphics.Color.red(pixel)
                val g = android.graphics.Color.green(pixel)
                val b = android.graphics.Color.blue(pixel)
                if (r < 200 || g < 200 || b < 200) {
                    dark = true
                    break
                }
            }
            hasInk[x] = dark
        }
        val runs = ArrayList<IntRange>()
        var x = 0
        while (x < hasInk.size) {
            if (!hasInk[x]) {
                x++
                continue
            }
            val start = x
            var end = x
            var gap = 0
            x++
            while (x < hasInk.size) {
                if (hasInk[x]) {
                    end = x
                    gap = 0
                } else {
                    gap++
                    if (gap >= minGapPx) break
                }
                x++
            }
            runs.add(start..end)
        }
        return runs
    }

    private fun extractWordAt(
        text: String,
        offset: Int,
    ): String {
        if (text.isEmpty()) return ""
        val idx = offset.coerceIn(0, text.length - 1)
        if (!text[idx].isLetterOrDigit()) return text[idx].toString()
        var s = idx
        while (s > 0 && text[s - 1].isLetterOrDigit()) s--
        var e = idx + 1
        while (e < text.length && text[e].isLetterOrDigit()) e++
        return text.substring(s, e)
    }

    @Test
    fun scaleXJustificationEliminatesSelectionDriftOnPopulationExample() {
        val line0 = "crease in food supply, the population"
        val sampleText = "$line0 exponentially expanded across the fertile river valley and surrounding settlements."
        val baseStyle =
            TextStyle(
                color = Color.Black,
                fontSize = 16.sp,
                lineHeight = 24.sp,
                hyphens = Hyphens.Auto,
                lineBreak = LineBreak.Paragraph,
                textAlign = TextAlign.Justify,
            )

        lateinit var naturalLayout: TextLayoutResult
        lateinit var justified: ReaderJustificationResult
        var widthPx = 0

        compose.setContent {
            val tm = rememberTextMeasurer()
            remember(tm) {
                val line0Width =
                    tm
                        .measure(
                            text = AnnotatedString(line0),
                            style = baseStyle.copy(textAlign = TextAlign.Start),
                            softWrap = false,
                        ).size.width
                widthPx = line0Width + 32
                val annotated = AnnotatedString(sampleText)
                naturalLayout =
                    tm.measure(
                        text = annotated,
                        style = baseStyle.copy(textAlign = TextAlign.Start),
                        constraints = Constraints(maxWidth = widthPx),
                        softWrap = true,
                        overflow = TextOverflow.Clip,
                    )
                justified =
                    measureReaderJustifiedLayout(
                        textMeasurer = tm,
                        text = annotated,
                        style = baseStyle,
                        maxWidthPx = widthPx,
                        density = 1f,
                        spacingMode = JustificationSpacingMode.SCALE_X,
                    )!!
            }
        }
        compose.waitForIdle()

        assertTrue("Line breaks must match natural layout", justified.lineBreaksPreserved)
        assertEquals(TextAlign.Start, justified.style.textAlign)
        assertEquals(sampleText, justified.annotated.text)
        assertEquals(naturalLayout.lineCount, justified.layout.lineCount)
        for (i in 0 until naturalLayout.lineCount) {
            assertEquals(naturalLayout.getLineStart(i), justified.layout.getLineStart(i))
        }

        val targetWord = "population"
        val wordStart = sampleText.indexOf(targetWord)
        val wordEnd = wordStart + targetWord.length
        val lineIdx = justified.layout.getLineForOffset(wordStart)
        val bmp = renderLayoutToBitmap(justified.layout, widthPx)
        val runs =
            findWordInkRunsOnLine(
                bmp = bmp,
                topY = floor(justified.layout.getLineTop(lineIdx)).toInt(),
                bottomY = ceil(justified.layout.getLineBottom(lineIdx)).toInt(),
            )
        val wordRun = runs.last()
        val startBox = justified.layout.getBoundingBox(wordStart)
        val endBox = justified.layout.getBoundingBox(wordEnd - 1)
        val handleStart = justified.layout.getHorizontalPosition(wordStart, usePrimaryDirection = true)
        val handleEnd = justified.layout.getHorizontalPosition(wordEnd, usePrimaryDirection = true)

        assertTrue(
            "Left highlight drift must be <= 3.5px, was ${startBox.left - wordRun.first}",
            abs(startBox.left - wordRun.first) <= 3.5f,
        )
        assertTrue("Right highlight drift must be <= 3.5px, was ${endBox.right - wordRun.last}", abs(endBox.right - wordRun.last) <= 3.5f)
        assertTrue("Start handle must align with word start", abs(handleStart - wordRun.first) <= 3.5f)
        assertTrue("End handle must align with word end", abs(handleEnd - wordRun.last) <= 3.5f)

        val inkCenterX = (wordRun.first + wordRun.last) / 2f
        val lineCenterY = (justified.layout.getLineTop(lineIdx) + justified.layout.getLineBottom(lineIdx)) / 2f
        val hitOffset = justified.layout.getOffsetForPosition(Offset(inkCenterX, lineCenterY))
        assertEquals(targetWord, extractWordAt(sampleText, hitOffset))
    }

    @Test
    fun handlesIndentUnderlineCjkAndRtlSafely() {
        val sampleText =
            "crease in food supply, the population exponentially expanded across the fertile river valley and surrounding settlements."
        val baseStyle =
            TextStyle(
                color = Color.Black,
                fontSize = 16.sp,
                lineHeight = 24.sp,
                hyphens = Hyphens.Auto,
                lineBreak = LineBreak.Paragraph,
                textAlign = TextAlign.Justify,
            )

        lateinit var indentResult: ReaderJustificationResult
        lateinit var underlineResult: ReaderJustificationResult
        lateinit var cjkResult: ReaderJustificationResult
        lateinit var rtlResult: ReaderJustificationResult

        compose.setContent {
            val tm = rememberTextMeasurer()
            remember(tm) {
                indentResult =
                    measureReaderJustifiedLayout(
                        textMeasurer = tm,
                        text = AnnotatedString(sampleText),
                        style = baseStyle.copy(textIndent = TextIndent(firstLine = 28.sp)),
                        maxWidthPx = 292,
                        density = 1f,
                    )!!
                val underlined =
                    buildAnnotatedString {
                        append(sampleText)
                        val start = sampleText.indexOf("food supply, the population")
                        addStyle(
                            SpanStyle(textDecoration = TextDecoration.Underline),
                            start,
                            start + "food supply, the population".length,
                        )
                    }
                underlineResult =
                    measureReaderJustifiedLayout(
                        textMeasurer = tm,
                        text = underlined,
                        style = baseStyle,
                        maxWidthPx = 292,
                        density = 1f,
                    )!!
                cjkResult =
                    measureReaderJustifiedLayout(
                        textMeasurer = tm,
                        text = AnnotatedString("这是一段没有英文空格的中文排版测试段落用于验证中文段落不会被错误拉伸并且保持自然换行与精准选区。"),
                        style = baseStyle,
                        maxWidthPx = 240,
                        density = 1f,
                    )!!
                rtlResult =
                    measureReaderJustifiedLayout(
                        textMeasurer = tm,
                        text =
                            AnnotatedString(
                                "هذا نص عربي طويل نسبياً لاختبار المحاذاة في الفقرات ثنائية الاتجاه مع English words inside.",
                            ),
                        style = baseStyle,
                        maxWidthPx = 240,
                        density = 1f,
                    )!!
            }
        }
        compose.waitForIdle()

        assertTrue(indentResult.lineBreaksPreserved)
        assertTrue(indentResult.justifiedLineCount >= 1)
        assertTrue(underlineResult.lineBreaksPreserved)
        assertTrue(underlineResult.justifiedLineCount >= 1)
        assertEquals(0, cjkResult.justifiedLineCount)
        assertEquals(0, rtlResult.justifiedLineCount)
    }

    @Test
    fun splitJustifiedParagraphPreservesUnifiedLayoutAcrossPages() {
        val longText =
            "With a steady increase in food supply, the population grew rapidly across the fertile river valley. " +
                "Trade routes connected distant towns, workshops expanded, and scholars recorded harvests across every season."
        val block = TextBlock.Paragraph(index = 1, lineIndex = 0, progression = 0.0, text = longText)
        val metrics = PageMetrics(18.0, 72f, 24f, 0f, 1f, 0f, 0f, 16f, 260f, 1f)
        lateinit var pages: List<RenderedPage>

        compose.setContent {
            val tm = rememberTextMeasurer()
            val measurer =
                remember(tm) {
                    ParagraphTextMeasurer(
                        textMeasurer = tm,
                        bodyStyle =
                            TextStyle(
                                color = Color.Black,
                                fontSize = 16.sp,
                                lineHeight = 24.sp,
                                lineBreak = LineBreak.Paragraph,
                                textAlign = TextAlign.Justify,
                            ),
                        baseFontSizeSp = 16f,
                        contentWidthPx = 260,
                        respectPublisherStyles = true,
                        headingBold = true,
                        headingSizeScale = 1f,
                        chapterTitleTopMarginLines = 0f,
                        chapterTitleBottomMarginLines = 0f,
                        textColor = Color.Black,
                        accentColor = Color.DarkGray,
                        codeBg = Color.LightGray,
                    )
                }
            pages =
                remember(measurer) {
                    runBlocking {
                        paginateBlocksForViewport(listOf(block), metrics, paragraphMeasurer = measurer)
                    }
                }
        }
        compose.waitForIdle()

        val slices =
            pages.flatMap { page ->
                page.blocks.filterIsInstance<TextBlock.Paragraph>().mapNotNull { page.blockSlices[it.index] }
            }
        assertTrue("Paragraph should split across at least 2 pages", slices.size >= 2)
        assertSame("Split slices must share the exact same justified TextLayoutResult", slices[0].layout, slices[1].layout)
        assertEquals(
            TextAlign.Start,
            slices[0]
                .layout.layoutInput.style.textAlign,
        )
        assertEquals(
            longText,
            slices[0]
                .layout.layoutInput.text.text,
        )
    }
}
