package com.linleon.reader.feature.reader.style

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import com.linleon.reader.model.BackgroundTexture
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * Renders a GPU-cached repeating procedural background texture over [baseColor].
 * Generates a compact 160x160 tile once per (texture, intensity, isDark) tuple so page turns
 * and vertical scrolling stay completely stutter-free with zero bundled image assets.
 */
fun Modifier.readerBackgroundTexture(
    baseColor: Color,
    texture: BackgroundTexture,
    intensity: Float,
    isDark: Boolean,
): Modifier =
    composed {
        val clampedIntensity = intensity.coerceIn(0.1f, 1.0f)
        val tileBrush =
            remember(texture, (clampedIntensity * 20f).roundToInt(), isDark) {
                if (texture == BackgroundTexture.NONE) {
                    null
                } else {
                    val bitmap = generateTextureTile(texture, clampedIntensity, isDark)
                    ShaderBrush(BitmapShader(bitmap, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT))
                }
            }
        drawBehind {
            drawRect(color = baseColor)
            if (tileBrush != null) {
                drawRect(brush = tileBrush)
            }
            if (texture == BackgroundTexture.PARCHMENT_VIGNETTE) {
                val edgeColor =
                    if (isDark) {
                        Color.Black.copy(alpha = (0.38f * clampedIntensity).coerceIn(0.08f, 0.45f))
                    } else {
                        Color(0xFF6B5335).copy(alpha = (0.22f * clampedIntensity).coerceIn(0.05f, 0.28f))
                    }
                val radius = maxOf(size.width, size.height) * 0.78f
                drawRect(
                    brush =
                        Brush.radialGradient(
                            colors = listOf(Color.Transparent, edgeColor),
                            center = Offset(size.width / 2f, size.height / 2f),
                            radius = radius,
                        ),
                )
            }
        }
    }

@Composable
fun rememberTextureBrush(
    texture: BackgroundTexture,
    intensity: Float,
    isDark: Boolean,
): ShaderBrush? {
    val clamped = intensity.coerceIn(0.1f, 1.0f)
    return remember(texture, (clamped * 20f).roundToInt(), isDark) {
        if (texture == BackgroundTexture.NONE) {
            null
        } else {
            val bitmap = generateTextureTile(texture, clamped, isDark)
            ShaderBrush(BitmapShader(bitmap, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT))
        }
    }
}

private fun generateTextureTile(
    texture: BackgroundTexture,
    intensity: Float,
    isDark: Boolean,
): Bitmap {
    val size = TILE_SIZE_PX
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val rng = Random(SEED_VALUE)

    // Choose complementary translucent grain tones for both light and dark surfaces.
    val darkRgb = if (isDark) 0x000000 else 0x5C4B36
    val lightRgb = if (isDark) 0xF5EFE6 else 0xFFFFFF

    when (texture) {
        BackgroundTexture.NONE -> Unit
        BackgroundTexture.PAPER_GRAIN,
        BackgroundTexture.PARCHMENT_VIGNETTE,
        -> {
            val speckCount = 2_400
            val maxAlpha = (30f * intensity).roundToInt().coerceIn(3, 42)
            for (i in 0 until speckCount) {
                val x = rng.nextFloat() * size
                val y = rng.nextFloat() * size
                val alpha = rng.nextInt(1, maxAlpha + 1)
                val rgb = if (rng.nextBoolean()) darkRgb else lightRgb
                paint.color = (alpha shl 24) or rgb
                val r = if (rng.nextInt(10) == 0) 1.3f else 0.7f
                canvas.drawCircle(x, y, r, paint)
            }
            // Delicate organic paper fibers
            paint.strokeWidth = 0.8f
            val fiberAlpha = (18f * intensity).roundToInt().coerceIn(2, 26)
            for (i in 0 until 90) {
                val x = rng.nextFloat() * size
                val y = rng.nextFloat() * size
                val dx = (rng.nextFloat() - 0.5f) * 8f
                val dy = (rng.nextFloat() - 0.5f) * 3f
                paint.color = (fiberAlpha shl 24) or darkRgb
                canvas.drawLine(x, y, x + dx, y + dy, paint)
            }
        }
        BackgroundTexture.LINEN -> {
            val step = 6
            val hAlpha = (24f * intensity).roundToInt().coerceIn(3, 36)
            val vAlpha = (18f * intensity).roundToInt().coerceIn(2, 28)
            paint.strokeWidth = 1.2f
            for (y in 0 until size step step) {
                val useLight = ((y / step) % 2 == 0)
                paint.color = (hAlpha shl 24) or (if (useLight) lightRgb else darkRgb)
                canvas.drawLine(0f, y.toFloat(), size.toFloat(), y.toFloat(), paint)
            }
            for (x in 0 until size step step) {
                val useLight = ((x / step) % 2 == 1)
                paint.color = (vAlpha shl 24) or (if (useLight) lightRgb else darkRgb)
                canvas.drawLine(x.toFloat(), 0f, x.toFloat(), size.toFloat(), paint)
            }
        }
        BackgroundTexture.NEWSPRINT -> {
            // Subtle horizontal press banding + fine ink flecks
            paint.strokeWidth = 1f
            val lineAlpha = (14f * intensity).roundToInt().coerceIn(2, 22)
            for (y in 0 until size step 4) {
                if (rng.nextInt(3) == 0) {
                    paint.color = (lineAlpha shl 24) or darkRgb
                    canvas.drawLine(0f, y.toFloat(), size.toFloat(), y.toFloat(), paint)
                }
            }
            val fleckAlpha = (38f * intensity).roundToInt().coerceIn(4, 52)
            for (i in 0 until 1_400) {
                val x = rng.nextFloat() * size
                val y = rng.nextFloat() * size
                val a = rng.nextInt(2, fleckAlpha + 1)
                paint.color = (a shl 24) or darkRgb
                val r = if (rng.nextInt(14) == 0) 1.5f else 0.75f
                canvas.drawCircle(x, y, r, paint)
            }
        }
        BackgroundTexture.RULED -> {
            val lineAlpha = (42f * intensity).roundToInt().coerceIn(6, 70)
            paint.strokeWidth = 1.1f
            paint.color = (lineAlpha shl 24) or (if (isDark) 0xA0A8B8 else 0x4A607A)
            val spacing = 54
            for (y in spacing / 2 until size step spacing) {
                canvas.drawLine(0f, y.toFloat(), size.toFloat(), y.toFloat(), paint)
            }
        }
        BackgroundTexture.DOT_GRID -> {
            val dotAlpha = (54f * intensity).roundToInt().coerceIn(8, 88)
            paint.color = (dotAlpha shl 24) or (if (isDark) 0xC0C6D4 else 0x5A6472)
            val spacing = 32
            for (y in spacing / 2 until size step spacing) {
                for (x in spacing / 2 until size step spacing) {
                    canvas.drawCircle(x.toFloat(), y.toFloat(), 1.6f, paint)
                }
            }
        }
    }
    return bitmap
}

private const val TILE_SIZE_PX = 160
private const val SEED_VALUE = 20261223
