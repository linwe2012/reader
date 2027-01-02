package com.linleon.reader.feature.reader.text

import androidx.compose.runtime.remember
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.sp
import com.linleon.reader.model.IrCssLength
import com.linleon.reader.model.IrCssLengthUnit
import com.linleon.reader.model.IrLayoutGroupKind
import com.linleon.reader.model.TextBlock
import com.linleon.reader.model.TextBlockGroupInfo
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w640dp-h900dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FigurePublisherGroupTest {
    @get:Rule val compose = createComposeRule()

    private fun px(value: Int) = IrCssLength(IrCssLengthUnit.PX, value * 100)

    @Test
    fun figureGroupMarginsAndPaddingLeaveFollowingTextOnNextPage() {
        val group =
            TextBlockGroupInfo(
                groupId = 1,
                kind = IrLayoutGroupKind.FIGURE,
                isFirstInGroup = true,
                isLastInGroup = true,
                marginTop = px(20),
                marginBottom = px(20),
                paddingTop = px(10),
                paddingBottom = px(10),
            )
        val image = TextBlock.Image(1, 1, 0.0, "figure", widthPx = 320, heightPx = 40, layoutGroup = group)
        val after = TextBlock.Paragraph(2, 2, 0.1, "Following text")
        val metrics = PageMetrics(20.0, 125f, 20f, 0f, 1f, 0f, 0f, 16f, 320f, 1f)
        val pages = runBlocking { paginateBlocksForViewport(listOf(image, after), metrics) }
        assertEquals(112f, estimateImageBlockHeightPx(image, metrics), 0.01f)
        // Pagination may assign a fragment index when moving a paragraph to a fresh page.
        assertEquals(2, pages.size)
        assertEquals(listOf(image), pages.first().blocks)
        assertEquals(group, (pages.first().blocks.single() as TextBlock.Image).layoutGroup)
        val following = pages.last().blocks.single() as TextBlock.Paragraph
        assertEquals(after, following.copy(index = after.index))
        assertEquals(listOf(1, 2), pages.map { it.firstLineIndex })
        assertEquals(listOf(0, 0), pages.map { it.charOffsetInLine })
    }

    @Test
    fun captionMeasuresAtPublisherGroupInnerWidth() {
        val group =
            TextBlockGroupInfo(
                groupId = 2,
                kind = IrLayoutGroupKind.FIGURE,
                isFirstInGroup = true,
                isLastInGroup = true,
                width = px(120),
                paddingStart = px(12),
                paddingEnd = px(12),
            )
        val image =
            TextBlock.Image(
                1,
                1,
                0.0,
                "figure",
                caption = "A long caption with many words that must wrap inside the narrow figure.",
                layoutGroup = group,
            )
        var actualEnd = -1
        var expectedEnd = -2
        compose.setContent {
            val measurer = rememberTextMeasurer()
            remember(measurer) {
                val style = TextStyle(fontSize = 16.sp, lineHeight = 20.sp)
                val paragraphs =
                    ParagraphTextMeasurer(
                        textMeasurer = measurer,
                        bodyStyle = style,
                        baseFontSizeSp = 16f,
                        contentWidthPx = 320,
                        respectPublisherStyles = true,
                        headingBold = true,
                        headingSizeScale = 1f,
                        chapterTitleTopMarginLines = 0f,
                        chapterTitleBottomMarginLines = 0f,
                    )
                actualEnd = paragraphs.firstCaptionLineEnd(image)
                expectedEnd =
                    measurer
                        .measure(
                            image.caption,
                            style = style.copy(fontSize = (16f * 0.82f).sp, textAlign = TextAlign.Center),
                            constraints = Constraints(maxWidth = 96),
                        ).getLineEnd(0, visibleEnd = false)
            }
        }
        compose.waitForIdle()
        assertEquals(expectedEnd, actualEnd)
    }
}
