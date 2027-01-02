package com.linleon.reader.feature.reader.text

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import com.linleon.reader.feature.reader.ir.SharedImageLoads
import com.linleon.reader.feature.reader.pageturn.ComposePageBitmapCache
import com.linleon.reader.feature.reader.pageturn.PageCaptureSlot
import com.linleon.reader.model.BookFormat
import com.linleon.reader.model.TextBlock
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w320dp-h640dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CachedPageImageTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun decodedPixelsAreReadyBeforeForwardAndReverseEntryAndAfterColdJump() =
        runBlocking {
            val pages =
                List(20) { index ->
                    RenderedPage(listOf(TextBlock.Image(index, index, 0.0, "image-$index.png")), index, 0, 0.0)
                }

            fun color(index: Int) = android.graphics.Color.rgb(index * 10, 60, 180)
            val resources =
                pages.indices.associate { index ->
                    val bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply { eraseColor(color(index)) }
                    val buffer = ByteArrayOutputStream()
                    check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, buffer))
                    "image-$index.png" to buffer.toByteArray()
                }
            val cache = LruCache<String, Bitmap>(6)
            SharedImageLoads<String, Bitmap>().use { loads ->
                suspend fun warm(index: Int) {
                    prefetchPageImages(pages, index, { cache.get(it) != null }) { path ->
                        loads.load(path) {
                            val bytes = resources.getValue(path)
                            BitmapFactory.decodeByteArray(bytes, 0, bytes.size).also { cache.put(path, it) }
                        }
                    }
                }

                fun firstPixel(index: Int) = cache.get("image-$index.png")?.getPixel(32, 32)
                assertEquals(null, firstPixel(0))
                warm(0)
                assertEquals(color(1), firstPixel(1))
                assertEquals(color(2), firstPixel(2))
                warm(1)
                assertEquals(color(0), firstPixel(0))
                assertEquals(null, firstPixel(16))
                warm(16)
                assertEquals(color(15), firstPixel(15))
                assertEquals(color(17), firstPixel(17))
                assertEquals(color(18), firstPixel(18))
            }
        }

    @Test
    fun warmImageReplacesPreviouslyCapturedPlaceholder() {
        val image = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.RED) }
        val old = Bitmap.createBitmap(144, 144, Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.BLUE) }
        val cache = ComposePageBitmapCache<Bitmap>()
        val generation = cache.configure(144, 144, "style", Any())
        cache.put(0, generation, old)
        compose.mainClock.autoAdvance = false
        lateinit var host: android.view.View
        compose.setContent {
            host = androidx.compose.ui.platform.LocalView.current
            Box(Modifier.size(144.dp)) {
                CompositionLocalProvider(LocalCachedIrImageProvider provides { path -> if (path == "figure.png") image else null }) {
                    PageCaptureSlot(
                        pageIndex = 0,
                        drawOnScreen = false,
                        viewportWidthPx = 144,
                        viewportHeightPx = 144,
                        captureGeneration = generation,
                        bitmapCache = cache,
                        onCaptured = {},
                        pageContent = { _, _ ->
                            ListContinuationBlockView(
                                block = TextBlock.Image(0, 0, 0.0, "figure.png", widthPx = 64, heightPx = 64),
                                format = BookFormat.EPUB,
                                bodyStyle = TextStyle(),
                                textColor = Color.Black,
                                accentColor = Color.Black,
                                codeBg = Color.Transparent,
                                baseFontSizeSp = 16f,
                                headingBold = true,
                                headingSizeScale = 1f,
                                isUsingNativeIrEngine = true,
                            )
                        },
                    )
                }
            }
        }
        repeat(5) {
            compose.mainClock.advanceTimeByFrame()
            compose.runOnIdle {
                host.draw(android.graphics.Canvas(Bitmap.createBitmap(host.width, host.height, Bitmap.Config.ARGB_8888)))
            }
        }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        compose.waitUntil(2500) {
            cache.getCached(0)?.takeIf { it !== old } != null
        }
        assertEquals(android.graphics.Color.RED, cache.getCached(0)!!.copy(Bitmap.Config.ARGB_8888, false).getPixel(72, 38))
    }
}
