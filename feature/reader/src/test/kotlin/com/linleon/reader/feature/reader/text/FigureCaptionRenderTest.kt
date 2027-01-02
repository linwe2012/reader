package com.linleon.reader.feature.reader.text

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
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
import com.linleon.reader.model.TextBlock
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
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
class FigureCaptionRenderTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun delayedImageKeepsCaptionPosition() {
        val caption = (1..18).joinToString(" ") { "Item$it" }
        val image = TextBlock.Image(1, 1, 0.0, "fig", caption = caption, widthPx = 80, heightPx = 160)
        val bitmap = Bitmap.createBitmap(80, 160, Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.BLUE) }
        val metrics = PageMetrics(12.0, 144f, 20f, 0f, 1f, 0f, 0f, 16f, 160f, 1f)
        lateinit var pages: List<RenderedPage>
        compose.setContent {
            val measurer = rememberTextMeasurer()
            val style = TextStyle(color = Color.Black, fontSize = 16.sp, lineHeight = 20.sp)
            pages =
                remember(measurer) {
                    val paragraphs =
                        ParagraphTextMeasurer(
                            textMeasurer = measurer,
                            bodyStyle = style,
                            baseFontSizeSp = 16f,
                            contentWidthPx = 160,
                            respectPublisherStyles = true,
                            headingBold = true,
                            headingSizeScale = 1f,
                            chapterTitleTopMarginLines = 0f,
                            chapterTitleBottomMarginLines = 0f,
                        )
                    runBlocking { paginateBlocksForViewport(listOf(image), metrics, paragraphMeasurer = paragraphs) }
                }
            Column(Modifier.testTag("pages")) {
                for (loaded in listOf(false, true)) {
                    CompositionLocalProvider(LocalCachedIrImageProvider provides { if (loaded) bitmap else null }) {
                        Row {
                            for (page in pages) {
                                Column(Modifier.width(160.dp).height(144.dp).background(Color.White)) {
                                    for (block in page.blocks) {
                                        ListContinuationBlockView(
                                            block,
                                            BookFormat.EPUB,
                                            style,
                                            Color.Black,
                                            Color.Black,
                                            Color.Transparent,
                                            16f,
                                            true,
                                            1f,
                                            true,
                                            pagedMediaHeightPx = 144f,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
        assertTrue("page count = ${pages.size}", pages.size in 2..4)
        val shot =
            compose
                .onNodeWithTag("pages")
                .captureToImage()
                .asAndroidBitmap()
                .copy(Bitmap.Config.ARGB_8888, false)
        val output = File("build/figure-caption/pages.png")
        requireNotNull(output.parentFile).mkdirs()
        output.outputStream().use { shot.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertEquals(android.graphics.Color.WHITE, shot.getPixel(80, 50))
        assertEquals(android.graphics.Color.BLUE, shot.getPixel(80, 194))
        for (y in 120 until 144) {
            for (x in 0 until shot.width) assertEquals(shot.getPixel(x, y), shot.getPixel(x, y + 144))
        }
    }
}
