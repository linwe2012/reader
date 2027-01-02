package com.linleon.reader.feature.reader.text

import androidx.compose.runtime.remember
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import com.linleon.reader.model.IrCssLength
import com.linleon.reader.model.IrCssLengthUnit
import com.linleon.reader.model.IrLayoutGroupKind
import com.linleon.reader.model.TextBlock
import com.linleon.reader.model.TextBlockGroupInfo
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w640dp-h900dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TableWidthMeasurementTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun narrowGroupUsesItsOwnWidthForCellWrapping() {
        val metrics = PageMetrics(24.0, 400f, 24f, 0f, 1f, 0f, 0f, 16f, 600f, 1f)
        val table = TextBlock.Table(1, 0, 0.0, listOf(listOf("Long cell content ".repeat(12))))
        val group =
            TextBlockGroupInfo(
                groupId = 1,
                kind = IrLayoutGroupKind.BOX,
                isFirstInGroup = true,
                isLastInGroup = true,
                width = IrCssLength(IrCssLengthUnit.PERCENT, 4000),
            )
        var wideHeight = 0f
        var narrowHeight = 0f
        compose.setContent {
            val textMeasurer = rememberTextMeasurer()
            remember(textMeasurer) {
                val measurer =
                    ParagraphTextMeasurer(
                        textMeasurer = textMeasurer,
                        bodyStyle = TextStyle(fontSize = 16.sp, lineHeight = 24.sp),
                        baseFontSizeSp = 16f,
                        contentWidthPx = 600,
                        respectPublisherStyles = true,
                        headingBold = true,
                        headingSizeScale = 1f,
                        chapterTitleTopMarginLines = 0f,
                        chapterTitleBottomMarginLines = 0f,
                    )
                wideHeight = checkNotNull(measurer.measureTableHeight(table, 0, 1, metrics, TableMeasureCache()))
                narrowHeight =
                    checkNotNull(measurer.measureTableHeight(table.copy(layoutGroup = group), 0, 1, metrics, TableMeasureCache()))
            }
        }
        compose.waitForIdle()
        assertTrue(narrowHeight > wideHeight)
    }
}
