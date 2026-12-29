package com.linleon.reader.feature.reader.pageturn

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SandGardenRendererTest {
    private val width = 360
    private val height = 560
    private val samples = listOf(0f, 0.20f, 0.40f, 0.55f, 0.72f, 0.88f, 1f)

    private fun page(
        dark: Boolean,
        second: Boolean,
    ): Bitmap {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(if (dark) Color.rgb(29, 36, 40) else Color.rgb(244, 233, 210))
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = if (dark) Color.rgb(46, 54, 56) else Color.rgb(232, 218, 193)
        for (i in 0 until 1800) {
            val x = ((i * 71 + 19) % width).toFloat()
            val y = ((i * 137 + i * i * 3) % height).toFloat()
            canvas.drawCircle(x, y, 0.65f, paint)
        }
        paint.color = if (dark) Color.rgb(226, 216, 193) else Color.rgb(46, 47, 40)
        paint.typeface = Typeface.create("serif", Typeface.NORMAL)
        paint.textSize = 21f
        canvas.drawText(if (second) "II. The quiet shore" else "I. A garden of tides", 24f, 48f, paint)
        paint.textSize = 13f
        val lines =
            if (second) {
                listOf("Beyond the dunes, the water", "caught the evening light.", "Small waves traced the shore.")
            } else {
                listOf("The ink drifted through sand,", "where the silver fish turned", "under the quiet surface.")
            }
        for (row in 0 until 26) {
            val line = lines[row % lines.size]
            canvas.drawText(line, 24f + if (row % 7 == 0) 8f else 0f, 79f + row * 17f, paint)
        }
        return bitmap
    }

    private fun params(
        progress: Float,
        dark: Boolean,
        direction: PageTurnDirection,
    ) = TurnRenderParams(
        progress = progress,
        isDragging = true,
        animMode = PageTurnAnimMode.IDLE,
        direction = direction,
        curlAnchorYNorm = 0.55f,
        pointerPx = Offset(240f, 235f),
        releaseStartPx = Offset.Zero,
        releaseT = 0f,
        ridgePushYNorm = 0.55f,
        originNorm = Offset(0.72f, 0.42f),
        deltaSec = 1f / 60f,
        paperBackColor = if (dark) Color.rgb(29, 36, 40) else Color.rgb(244, 233, 210),
        isDark = dark,
    )

    private fun render(
        renderer: SandGardenRenderer,
        from: Bitmap,
        to: Bitmap,
        progress: Float,
        dark: Boolean,
        direction: PageTurnDirection,
    ): Bitmap {
        val frame = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        renderer.draw(Canvas(frame), width.toFloat(), height.toFloat(), from, to, params(progress, dark, direction))
        return frame
    }

    private fun pixels(bitmap: Bitmap): IntArray =
        IntArray(bitmap.width * bitmap.height).also {
            bitmap.getPixels(it, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        }

    @Test
    fun framesHaveExactEndpointsAndAreDeterministicWhenReversed() {
        for (dark in listOf(false, true)) {
            val from = page(dark, false)
            val to = page(dark, true)
            val forward = render(SandGardenRenderer(), from, to, 0.40f, dark, PageTurnDirection.NEXT)
            val backward = render(SandGardenRenderer(), from, to, 0.40f, dark, PageTurnDirection.PREVIOUS)
            assertFalse("Direction must change the advancing front", pixels(forward).contentEquals(pixels(backward)))
            for (direction in PageTurnDirection.entries) {
                val renderer = SandGardenRenderer()
                val frames = samples.map { render(renderer, from, to, it, dark, direction) }
                assertArrayEquals(pixels(from), pixels(frames.first()))
                assertArrayEquals(pixels(to), pixels(frames.last()))
                for (index in samples.indices.reversed()) {
                    val repeated = render(renderer, from, to, samples[index], dark, direction)
                    assertArrayEquals("Progress ${samples[index]} must be independent of history", pixels(frames[index]), pixels(repeated))
                }
                assertFalse(pixels(frames[2]).contentEquals(pixels(frames[3])))
                assertFalse(pixels(frames[3]).contentEquals(pixels(from)))
                assertFalse(pixels(frames[3]).contentEquals(pixels(to)))
                if (direction == PageTurnDirection.NEXT) {
                    exportSheet(frames, if (dark) "dark" else "light")
                    if (!dark) exportAnimation(renderer, from, to)
                }
            }
        }
    }

    @Test
    @Config(sdk = [28])
    fun olderAndroidCanvasFallbackRendersAndPreservesEndpoints() {
        for (dark in listOf(false, true)) {
            val from = page(dark, false)
            val to = page(dark, true)
            val renderer = SandGardenRenderer()
            val start = render(renderer, from, to, 0f, dark, PageTurnDirection.NEXT)
            val middle = render(renderer, from, to, 0.55f, dark, PageTurnDirection.NEXT)
            val end = render(renderer, from, to, 1f, dark, PageTurnDirection.NEXT)
            assertArrayEquals(pixels(from), pixels(start))
            assertArrayEquals(pixels(to), pixels(end))
            assertFalse(pixels(middle).contentEquals(pixels(from)))
            assertFalse(pixels(middle).contentEquals(pixels(to)))
        }
    }

    private fun exportAnimation(
        renderer: SandGardenRenderer,
        from: Bitmap,
        to: Bitmap,
    ) {
        val directory = File("build/sand-garden-preview")
        if (!directory.isDirectory) return
        val frames = File(directory, "frames").also { it.mkdirs() }
        for (index in 0 until 52) {
            val frame = render(renderer, from, to, index / 51f, false, PageTurnDirection.NEXT)
            val name = "frame-%03d.png".format(java.util.Locale.US, index)
            File(frames, name).outputStream().use {
                check(frame.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
            frame.recycle()
        }
    }

    private fun exportSheet(
        frames: List<Bitmap>,
        theme: String,
    ) {
        val directory = File("build/sand-garden-preview")
        if (!directory.isDirectory) return
        val cellW = 180
        val cellH = 280
        val sheet = Bitmap.createBitmap(cellW * 4, (cellH + 24) * 2, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(sheet)
        canvas.drawColor(Color.rgb(55, 55, 55))
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        for ((index, frame) in frames.withIndex()) {
            val x = (index % 4) * cellW
            val y = (index / 4) * (cellH + 24)
            canvas.drawBitmap(frame, null, android.graphics.Rect(x, y + 24, x + cellW, y + 24 + cellH), paint)
            paint.color = Color.WHITE
            paint.textSize = 14f
            canvas.drawText("${samples[index]}", x + 8f, y + 17f, paint)
        }
        File(directory, "sand-garden-$theme.png").outputStream().use {
            check(sheet.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
    }
}
