package com.linleon.reader.feature.reader.style

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.util.Base64
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import com.linleon.reader.model.BackgroundTexture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.util.LinkedHashMap
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.random.Random

/** Cached procedural paper and fabric textures shared by native text pages and EPUB CSS. */
fun Modifier.readerBackgroundTexture(
    baseColor: Color,
    texture: BackgroundTexture,
    intensity: Float,
    isDark: Boolean,
): Modifier =
    composed {
        val clampedIntensity = intensity.coerceIn(0.1f, 1.0f)
        val tileBrush = rememberTextureBrush(texture, clampedIntensity, isDark)
        drawBehind {
            drawRect(color = baseColor)
            if (tileBrush != null) drawRect(brush = tileBrush, alpha = clampedIntensity.pow(TEXTURE_ALPHA_CURVE))
            if (texture == BackgroundTexture.PARCHMENT_VIGNETTE) {
                val edgeColor =
                    if (isDark) {
                        Color(0xFF130E09).copy(alpha = 0.20f * clampedIntensity)
                    } else {
                        Color(0xFF7B4B24).copy(alpha = 0.12f * clampedIntensity)
                    }
                drawRect(
                    brush =
                        Brush.radialGradient(
                            colors = listOf(Color.Transparent, edgeColor),
                            center = Offset(size.width / 2f, size.height / 2f),
                            radius = maxOf(size.width, size.height) * 0.8f,
                        ),
                )
            }
        }
    }

@Suppress("UNUSED_PARAMETER")
@Composable
fun rememberTextureBrush(
    texture: BackgroundTexture,
    intensity: Float,
    isDark: Boolean,
): ShaderBrush? {
    val state =
        produceState<ShaderBrush?>(null, texture, isDark) {
            value =
                if (texture == BackgroundTexture.NONE) {
                    null
                } else {
                    withContext(Dispatchers.Default) { cachedTextureBrush(texture, isDark) }
                }
        }
    return state.value
}

private val nativeTextureBrushes = ConcurrentHashMap<String, ShaderBrush>()

private fun cachedTextureBrush(
    texture: BackgroundTexture,
    isDark: Boolean,
): ShaderBrush =
    nativeTextureBrushes.computeIfAbsent("${texture.name}:$isDark") {
        ShaderBrush(BitmapShader(createTextureTile(texture, 1f, isDark), Shader.TileMode.REPEAT, Shader.TileMode.REPEAT))
    }

/** PNG data URI for Readium's WebView pages; bounded cache avoids re-encoding on navigation. */
internal fun textureDataUri(
    texture: BackgroundTexture,
    intensity: Float,
    isDark: Boolean,
): String {
    // EPUB slider changes arrive continuously; ten texture-strength steps avoid encoding a new
    // 512px tile for every pointer event while keeping its visual response perceptible.
    val bucket = (intensity.coerceIn(0.1f, 1f) * TEXTURE_STRENGTH_STEPS).roundToInt()
    val key = "${texture.name}:$bucket:$isDark"
    synchronized(textureUriCache) {
        textureUriCache[key]?.let { return it }
        val output = ByteArrayOutputStream()
        createTextureTile(texture, bucket / TEXTURE_STRENGTH_STEPS, isDark).compress(Bitmap.CompressFormat.PNG, 100, output)
        val dataUri = "data:image/png;base64," + Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP)
        textureUriCache[key] = dataUri
        if (textureUriCache.size > TEXTURE_URI_CACHE_SIZE) {
            textureUriCache.remove(textureUriCache.keys.first())
        }
        return dataUri
    }
}

private val textureUriCache = LinkedHashMap<String, String>(TEXTURE_URI_CACHE_SIZE, .75f, true)

private fun createTextureTile(
    texture: BackgroundTexture,
    intensity: Float,
    isDark: Boolean,
): Bitmap {
    val bitmap = Bitmap.createBitmap(TILE_SIZE, TILE_SIZE, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    val random = Random(0x51A7 + texture.ordinal * 997 + (intensity * 100).roundToInt() * 31 + if (isDark) 1 else 0)
    val shadow = if (isDark) 0x000000 else 0x60472F
    val highlight = if (isDark) 0xD8BE93 else 0xFFF5DC
    when (texture) {
        BackgroundTexture.NONE -> Unit
        BackgroundTexture.PAPER_GRAIN -> {
            // Quiet, irregular pulp clouds keep the field from looking digitally uniform.
            repeat(45) {
                val x = random.nextFloat() * TILE_SIZE
                val y = random.nextFloat() * TILE_SIZE
                val radius = 1.5f + random.nextFloat() * 5f
                paint.color = tone(random, shadow, highlight, (2 + intensity * 6).roundToInt())
                canvas.drawOval(x - radius * 1.5f, y - radius * .55f, x + radius * 1.5f, y + radius * .55f, paint)
            }
            drawFibers(canvas, paint, random, intensity, shadow, highlight, 270, 3f..19f, 0.45f)
            repeat(350) {
                val x = random.nextFloat() * TILE_SIZE
                val y = random.nextFloat() * TILE_SIZE
                paint.color = tone(random, shadow, highlight, (7 + intensity * 16).roundToInt())
                val radius = if (random.nextFloat() < .12f) 1.2f else .48f
                canvas.drawCircle(x, y, radius, paint)
            }
        }
        BackgroundTexture.LINEN -> {
            // Softly varying yarns: aligned enough to read as cloth, uneven enough to avoid a grid.
            var y = -5f
            while (y < TILE_SIZE + 5) {
                val spacing = 5.4f + random.nextFloat() * 2.8f
                val alpha = (8 + intensity * 19).roundToInt()
                paint.strokeWidth = 0.55f + random.nextFloat() * 0.75f
                paint.color = tone(random, shadow, highlight, alpha)
                val path =
                    Path().apply {
                        moveTo(0f, y + random.nextFloat() * 2f)
                        var x = 0f
                        while (x < TILE_SIZE) {
                            x += 30f + random.nextFloat() * 24f
                            quadTo(x - 12f, y + random.nextFloat() * 1.8f, x, y + random.nextFloat() * 2f)
                        }
                    }
                canvas.drawPath(path, paint)
                y += spacing
            }
            var x = -5f
            while (x < TILE_SIZE + 5) {
                val spacing = 5.6f + random.nextFloat() * 2.9f
                paint.strokeWidth = 0.5f + random.nextFloat() * 0.65f
                paint.color = tone(random, shadow, highlight, (7 + intensity * 17).roundToInt())
                val path =
                    Path().apply {
                        moveTo(x + random.nextFloat() * 2f, 0f)
                        var y = 0f
                        while (y < TILE_SIZE) {
                            y += 28f + random.nextFloat() * 23f
                            quadTo(x + random.nextFloat() * 1.8f, y - 10f, x + random.nextFloat() * 2f, y)
                        }
                    }
                canvas.drawPath(path, paint)
                x += spacing
            }
            drawFibers(canvas, paint, random, intensity * .7f, shadow, highlight, 65, 4f..13f, 0.3f)
        }
        BackgroundTexture.NEWSPRINT -> {
            drawFibers(canvas, paint, random, intensity, shadow, highlight, 130, 3f..13f, 0.22f)
            repeat(700) {
                val x = random.nextFloat() * TILE_SIZE
                val y = random.nextFloat() * TILE_SIZE
                paint.color = tone(random, shadow, highlight, (4 + intensity * 12).roundToInt())
                canvas.drawCircle(x, y, if (random.nextFloat() < .1f) .9f else .42f, paint)
            }
            // Broken, low contrast press marks (never continuous rules).
            repeat(30) {
                val y = random.nextFloat() * TILE_SIZE
                val x = random.nextFloat() * TILE_SIZE
                paint.strokeWidth = .45f
                paint.color = tone(random, shadow, highlight, (3 + intensity * 8).roundToInt())
                canvas.drawLine(
                    x,
                    y,
                    (x + 12f + random.nextFloat() * 38f).coerceAtMost(TILE_SIZE.toFloat()),
                    y + random.nextFloat() * 1.2f,
                    paint,
                )
            }
        }
        BackgroundTexture.RULED -> {
            paint.strokeWidth = .7f
            var y = 28f
            while (y < TILE_SIZE) {
                paint.color = tone(random, shadow, highlight, (7 + intensity * 13).roundToInt())
                canvas.drawLine(0f, y, TILE_SIZE.toFloat(), y + random.nextFloat() * .6f, paint)
                y += 58f
            }
        }
        BackgroundTexture.DOT_GRID -> {
            paint.color = tone(random, shadow, highlight, (8 + intensity * 12).roundToInt())
            var y = 24f
            while (y < TILE_SIZE) {
                var x = 24f
                while (x < TILE_SIZE) {
                    canvas.drawCircle(x + random.nextFloat(), y + random.nextFloat(), .75f, paint)
                    x += 32f
                }
                y += 32f
            }
        }
        BackgroundTexture.PARCHMENT_VIGNETTE -> {
            // Larger warm mineral blooms and scattered ragged flecks give parchment its own character.
            repeat(165) {
                val x = random.nextFloat() * TILE_SIZE
                val y = random.nextFloat() * TILE_SIZE
                val radius = 4f + random.nextFloat() * 17f
                paint.color = tone(random, 0x70451F, 0xE9C98D, (5 + intensity * 15).roundToInt())
                canvas.drawOval(x - radius * (0.7f + random.nextFloat()), y - radius * .45f, x + radius * 1.3f, y + radius * .55f, paint)
            }
            drawFibers(canvas, paint, random, intensity, 0x76502C, 0xE8D0A1, 110, 5f..21f, .35f)
            repeat(420) {
                val x = random.nextFloat() * TILE_SIZE
                val y = random.nextFloat() * TILE_SIZE
                paint.color = tone(random, 0x76502C, 0xE8D0A1, (7 + intensity * 19).roundToInt())
                val radius = .45f + random.nextFloat() * if (random.nextFloat() < .12f) 1.4f else .55f
                canvas.drawOval(x - radius, y - radius * .55f, x + radius * 1.4f, y + radius * .7f, paint)
            }
        }
    }
    return bitmap
}

private fun drawFibers(
    canvas: Canvas,
    paint: Paint,
    random: Random,
    intensity: Float,
    shadow: Int,
    highlight: Int,
    count: Int,
    length: ClosedFloatingPointRange<Float>,
    diagonalBias: Float,
) {
    repeat(count) {
        val x = random.nextFloat() * TILE_SIZE
        val y = random.nextFloat() * TILE_SIZE
        val angle = (random.nextFloat() - .5f) * diagonalBias + if (random.nextBoolean()) .12f else 1.45f
        val fiberLength = length.start + random.nextFloat() * (length.endInclusive - length.start)
        val dx = (kotlin.math.cos(angle.toDouble()) * fiberLength).toFloat()
        val dy = (kotlin.math.sin(angle.toDouble()) * fiberLength).toFloat()
        val alpha = (9 + intensity * 28).roundToInt()
        paint.color = tone(random, shadow, highlight, alpha)
        paint.strokeWidth = .45f + random.nextFloat() * .65f
        val bend = (random.nextFloat() - .5f) * 2.5f
        val path =
            Path().apply {
                moveTo(x, y)
                quadTo(x + dx * .52f + bend, y + dy * .52f - bend, x + dx, y + dy)
            }
        canvas.drawPath(path, paint)
    }
}

private fun tone(
    random: Random,
    shadow: Int,
    highlight: Int,
    alpha: Int,
): Int {
    val channel = if (random.nextFloat() < .58f) shadow else highlight
    return (alpha.coerceIn(1, 70) shl 24) or channel
}

private const val TILE_SIZE = 512
private const val TEXTURE_URI_CACHE_SIZE = 16
private const val TEXTURE_STRENGTH_STEPS = 10f
private const val TEXTURE_ALPHA_CURVE = 0.7f
