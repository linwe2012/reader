package com.linleon.reader.feature.reader.text

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.linleon.reader.model.BookFormat
import com.linleon.reader.model.IrInlineStyle
import com.linleon.reader.model.IrTextSpan
import com.linleon.reader.model.TextBlock
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w640dp-h900dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ListContinuationRenderTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun numberedItemContinuesAcrossPages() {
        val text = (1..8).joinToString("\n") { "Line $it" }
        val boldStart = text.indexOf("Line 4")
        val item =
            TextBlock.ListItem(
                7,
                0,
                0.0,
                "12.",
                text,
                listOf(IrTextSpan(boldStart, boldStart + 6, IrInlineStyle(flags = IrInlineStyle.FLAG_BOLD))),
            )
        val after = TextBlock.Paragraph(8, 1, 0.5, "After")
        val metrics = PageMetrics(9.0, 72f, 24f, 0f, 1f, 0f, 0f, 16f, 144f, 1f)
        lateinit var pages: List<RenderedPage>
        compose.setContent {
            val textMeasurer = rememberTextMeasurer()
            val measurer =
                remember(textMeasurer) {
                    ParagraphTextMeasurer(
                        textMeasurer = textMeasurer,
                        bodyStyle = TextStyle(fontSize = 16.sp, lineHeight = 24.sp),
                        baseFontSizeSp = 16f,
                        contentWidthPx = 144,
                        respectPublisherStyles = true,
                        headingBold = true,
                        headingSizeScale = 1f,
                        chapterTitleTopMarginLines = 0f,
                        chapterTitleBottomMarginLines = 0f,
                    )
                }
            val measuredPages =
                remember(measurer) {
                    val layout = checkNotNull(measurer.measureListItem(item, item.text, item.spans, true, metrics))
                    assertEquals(8, layout.lineCount)
                    val wrapped = item.copy(text = "A long numbered list item ".repeat(10), spans = emptyList())
                    assertTrue(checkNotNull(measurer.measureListItem(wrapped, wrapped.text, wrapped.spans, true, metrics)).lineCount > 1)
                    runBlocking { paginateBlocksForViewport(listOf(item, after), metrics, paragraphMeasurer = measurer) }
                }
            pages = measuredPages
            Column(Modifier.testTag("pages")) {
                for (dark in listOf(false, true)) {
                    val ink = if (dark) Color.White else Color.Black
                    val background = if (dark) Color.Black else Color.White
                    Row {
                        for (page in pages) {
                            Column(Modifier.width(144.dp).height(72.dp).background(background)) {
                                for (block in page.blocks) {
                                    ListContinuationBlockView(
                                        block = block,
                                        format = BookFormat.EPUB,
                                        bodyStyle = TextStyle(color = ink, fontSize = 16.sp, lineHeight = 24.sp),
                                        textColor = ink,
                                        accentColor = ink,
                                        codeBg = Color.Transparent,
                                        baseFontSizeSp = 16f,
                                        headingBold = true,
                                        headingSizeScale = 1f,
                                        isUsingNativeIrEngine = true,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
        val slices = pages.flatMap { it.blocks }.filterIsInstance<TextBlock.ListItem>()
        assertEquals(3, pages.size)
        assertTrue(slices.size > 1)
        assertEquals(text.filterNot(Char::isWhitespace), slices.joinToString("") { it.text }.filterNot(Char::isWhitespace))
        assertEquals("12.", slices.first().marker)
        assertTrue(!slices.first().isContinuation)
        assertTrue(slices.drop(1).all { it.isContinuation && it.marker == "12." })
        val boldText =
            slices.joinToString("") { slice ->
                slice.spans.filter { it.style.isBold }.joinToString("") { slice.text.substring(it.start, it.end) }
            }
        assertEquals("Line 4", boldText)
        assertEquals(after, pages.last().blocks.last())

        val output = File("build/list-continuation/numbered.png")
        requireNotNull(output.parentFile).mkdirs()
        output.outputStream().use {
            compose
                .onNodeWithTag("pages")
                .captureToImage()
                .asAndroidBitmap()
                .compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }
}
