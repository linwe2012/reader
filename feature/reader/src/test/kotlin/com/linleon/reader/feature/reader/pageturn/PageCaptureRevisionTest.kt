package com.linleon.reader.feature.reader.pageturn

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w320dp-h640dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PageCaptureRevisionTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun adjacentPageKeepsItsOnlyDrawWhenMediaArrivesBeforeTheNextFrame() {
        val cache = ComposePageBitmapCache<Bitmap>()
        val generation = cache.configure(96, 96, "style", Any())
        val placeholder = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
        cache.put(1, generation, placeholder)
        val figure =
            Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888).apply {
                eraseColor(android.graphics.Color.RED)
            }
        lateinit var host: View
        lateinit var ready: () -> Unit
        compose.mainClock.autoAdvance = false
        compose.setContent {
            host = LocalView.current
            PageCaptureSlot(1, false, 96, 96, generation, cache, {}) { _, _ ->
                ready = requireNotNull(LocalOnPageMediaLoaded.current)
                Image(figure.asImageBitmap(), null, Modifier.size(96.dp))
            }
        }
        compose.runOnIdle {
            ready()
            // Offscreen pages need not draw again after this display list is recorded.
            host.draw(Canvas(Bitmap.createBitmap(host.width, host.height, Bitmap.Config.ARGB_8888)))
        }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        val captured = requireNotNull(cache.getCached(1)).copy(Bitmap.Config.ARGB_8888, false)
        assertEquals(android.graphics.Color.RED, captured.getPixel(48, 48))
    }
}
