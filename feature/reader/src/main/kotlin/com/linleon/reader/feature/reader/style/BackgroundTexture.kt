package com.linleon.reader.feature.reader.style

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.util.Base64
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.linleon.reader.feature.reader.ColdLaunchPerf
import com.linleon.reader.model.BackgroundTexture
import com.linleon.reader.model.CustomBackgroundTexture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.LinkedHashMap
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** Paper albedo tile and Sobel tangent-space normal map shared by procedural page-turn renderers. */
data class PaperMaterialMaps(
    val textureBitmap: Bitmap?,
    val normalBitmap: Bitmap?,
    val tileRepeat: Boolean,
    val textureAlpha: Float,
    val normalStrength: Float,
)

/** Draws the active reader paper background (solid base + procedural/custom texture + vignette) onto [canvas]. */
fun drawReaderPaperBackground(
    canvas: Canvas,
    width: Float,
    height: Float,
    baseColorArgb: Int,
    texture: BackgroundTexture,
    intensity: Float,
    isDark: Boolean,
    customTexturePath: String? = null,
    customTextureTileRepeat: Boolean = true,
) {
    canvas.drawColor(baseColorArgb)
    if (texture == BackgroundTexture.NONE || width <= 0f || height <= 0f) return

    val clampedIntensity = intensity.coerceIn(0.1f, 1.0f)
    val alpha = clampedIntensity.pow(TEXTURE_ALPHA_CURVE)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    paint.alpha = (alpha * 255f).roundToInt().coerceIn(0, 255)

    if (texture == BackgroundTexture.CUSTOM) {
        val customBmp = customTexturePath?.let(::loadCachedCustomBitmap) ?: return
        if (customTextureTileRepeat) {
            paint.shader = BitmapShader(customBmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
            canvas.drawRect(0f, 0f, width, height, paint)
        } else {
            val scale = max(width / customBmp.width.toFloat(), height / customBmp.height.toFloat())
            val dstW = customBmp.width * scale
            val dstH = customBmp.height * scale
            val left = (width - dstW) * 0.5f
            val top = (height - dstH) * 0.5f
            val src = Rect(0, 0, customBmp.width, customBmp.height)
            val dst = RectF(left, top, left + dstW, top + dstH)
            canvas.drawBitmap(customBmp, src, dst, paint)
        }
        return
    }

    val tile = cachedTextureTile(texture, isDark)
    paint.shader = BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
    canvas.drawRect(0f, 0f, width, height, paint)

    if (texture == BackgroundTexture.PARCHMENT_VIGNETTE) {
        val edgeAlpha = ((if (isDark) 0.22f else 0.14f) * clampedIntensity * 255f).roundToInt().coerceIn(0, 255)
        val edgeRgb = if (isDark) 0x130E09 else 0x7B4B24
        val edgeColor = (edgeAlpha shl 24) or edgeRgb
        val vignettePaint =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader =
                    RadialGradient(
                        width * 0.5f,
                        height * 0.5f,
                        max(width, height) * 0.8f,
                        0x00000000,
                        edgeColor,
                        Shader.TileMode.CLAMP,
                    )
            }
        canvas.drawRect(0f, 0f, width, height, vignettePaint)
    }
}

/** Resolves and caches the paper texture tile and derived tangent-space normal map for page-turn shading. */
fun resolvePaperMaterialMaps(
    texture: BackgroundTexture,
    intensity: Float,
    isDark: Boolean,
    customTexturePath: String? = null,
    customTextureTileRepeat: Boolean = true,
): PaperMaterialMaps {
    if (texture == BackgroundTexture.NONE) {
        return PaperMaterialMaps(
            textureBitmap = null,
            normalBitmap = null,
            tileRepeat = true,
            textureAlpha = 0f,
            normalStrength = 0f,
        )
    }
    val clampedIntensity = intensity.coerceIn(0.1f, 1.0f)
    val textureAlpha = clampedIntensity.pow(TEXTURE_ALPHA_CURVE)
    val normalStrength = baseNormalStrengthFor(texture) * clampedIntensity

    if (texture == BackgroundTexture.CUSTOM) {
        val path = customTexturePath
        val customBmp = path?.let(::loadCachedCustomBitmap)
        val normalBmp =
            if (customBmp != null) {
                cachedNormalMap(
                    key = "custom:$path",
                    source = customBmp,
                    isProceduralTile = false,
                    sobelScale = CUSTOM_SOBEL_STRENGTH,
                )
            } else {
                null
            }
        return PaperMaterialMaps(
            textureBitmap = customBmp,
            normalBitmap = normalBmp,
            tileRepeat = customTextureTileRepeat,
            textureAlpha = textureAlpha,
            normalStrength = normalStrength,
        )
    }

    val tile = cachedTextureTile(texture, isDark)
    val normalBmp =
        cachedNormalMap(
            key = "${texture.name}:$isDark",
            source = tile,
            isProceduralTile = true,
            sobelScale = PROCEDURAL_SOBEL_STRENGTH,
        )
    return PaperMaterialMaps(
        textureBitmap = tile,
        normalBitmap = normalBmp,
        tileRepeat = true,
        textureAlpha = textureAlpha,
        normalStrength = normalStrength,
    )
}

private fun baseNormalStrengthFor(texture: BackgroundTexture): Float =
    when (texture) {
        BackgroundTexture.NONE -> 0f
        BackgroundTexture.PAPER_GRAIN -> 1.35f
        BackgroundTexture.LINEN -> 1.65f
        BackgroundTexture.NEWSPRINT -> 1.45f
        BackgroundTexture.PARCHMENT_VIGNETTE -> 1.20f
        BackgroundTexture.RULED -> 0.40f
        BackgroundTexture.DOT_GRID -> 0.40f
        BackgroundTexture.CUSTOM -> 1.15f
    }

/**
 * Pure periodic 3x3 Sobel normal-map encoder over a normalized heightfield [heights].
 * Encodes tangent-space unit normal `(nx, ny, nz)` into `ARGB_8888` `(R, G, B)` in `[0, 255]`.
 */
internal fun computeSobelNormalPixels(
    heights: FloatArray,
    width: Int,
    height: Int,
    strength: Float,
): IntArray {
    val out = IntArray(width * height)
    if (width <= 0 || height <= 0) return out
    for (y in 0 until height) {
        val ym = (y - 1 + height) % height
        val yp = (y + 1) % height
        val rowM = ym * width
        val row0 = y * width
        val rowP = yp * width
        for (x in 0 until width) {
            val xm = (x - 1 + width) % width
            val xp = (x + 1) % width
            val tl = heights[rowM + xm]
            val t = heights[rowM + x]
            val tr = heights[rowM + xp]
            val l = heights[row0 + xm]
            val r = heights[row0 + xp]
            val bl = heights[rowP + xm]
            val b = heights[rowP + x]
            val br = heights[rowP + xp]

            val gx = (-tl + tr - 2f * l + 2f * r - bl + br)
            val gy = (-tl - 2f * t - tr + bl + 2f * b + br)
            val nx = -gx * strength
            val ny = -gy * strength
            val nz = 1f
            val invLen = 1f / sqrt(nx * nx + ny * ny + nz * nz)
            val rByte = ((nx * invLen * 0.5f + 0.5f) * 255f).roundToInt().coerceIn(0, 255)
            val gByte = ((ny * invLen * 0.5f + 0.5f) * 255f).roundToInt().coerceIn(0, 255)
            val bByte = ((nz * invLen * 0.5f + 0.5f) * 255f).roundToInt().coerceIn(0, 255)
            out[row0 + x] = (0xFF shl 24) or (rByte shl 16) or (gByte shl 8) or bByte
        }
    }
    return out
}

/** Cached procedural paper and fabric textures shared by native text pages and EPUB CSS. */
fun Modifier.readerBackgroundTexture(
    baseColor: Color,
    texture: BackgroundTexture,
    intensity: Float,
    isDark: Boolean,
    customTexture: CustomBackgroundTexture? = null,
    scrollOffsetProvider: (() -> Float)? = null,
): Modifier =
    composed {
        val clampedIntensity = intensity.coerceIn(0.1f, 1.0f)
        val alpha = clampedIntensity.pow(TEXTURE_ALPHA_CURVE)
        if (texture == BackgroundTexture.CUSTOM && customTexture != null) {
            val activePath = if (isDark) customTexture.darkFilePath else customTexture.lightFilePath
            val customBitmap =
                produceState<ImageBitmap?>(null, activePath) {
                    value = withContext(Dispatchers.IO) { loadCachedCustomImage(activePath) }
                }.value
            val customBrush =
                produceState<CachedCustomBrush?>(null, activePath, customTexture.tileRepeat) {
                    value =
                        if (customTexture.tileRepeat) {
                            withContext(Dispatchers.IO) { loadCachedCustomBrush(activePath) }
                        } else {
                            null
                        }
                }.value
            drawBehind {
                drawRect(color = baseColor)
                val scrollY = scrollOffsetProvider?.invoke()
                if (customTexture.tileRepeat && customBrush != null) {
                    drawRepeatingBrush(customBrush.brush, customBrush.tileHeightPx.toFloat(), scrollY, alpha)
                } else if (customBitmap != null) {
                    drawCustomCoverImage(customBitmap, scrollY, alpha)
                }
            }
        } else {
            val tileBrush = rememberTextureBrush(texture, clampedIntensity, isDark)
            drawBehind {
                drawRect(color = baseColor)
                if (tileBrush != null) {
                    drawRepeatingBrush(tileBrush, TILE_SIZE.toFloat(), scrollOffsetProvider?.invoke(), alpha)
                }
                if (texture == BackgroundTexture.PARCHMENT_VIGNETTE) {
                    val edgeColor =
                        if (isDark) {
                            Color(0xFF130E09).copy(alpha = 0.22f * clampedIntensity)
                        } else {
                            Color(0xFF7B4B24).copy(alpha = 0.14f * clampedIntensity)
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
    }

private fun DrawScope.drawRepeatingBrush(
    brush: ShaderBrush,
    tileHeightPx: Float,
    scrollY: Float?,
    alpha: Float,
) {
    if (scrollY == null) {
        drawRect(brush = brush, alpha = alpha)
        return
    }
    val period = tileHeightPx.coerceAtLeast(1f)
    val shiftY = -(((scrollY % period) + period) % period)
    clipRect {
        translate(top = shiftY) {
            drawRect(
                brush = brush,
                size = Size(size.width, size.height - shiftY),
                alpha = alpha,
            )
        }
    }
}

private fun DrawScope.drawCustomCoverImage(
    bitmap: ImageBitmap,
    scrollY: Float?,
    alpha: Float,
) {
    val srcW = bitmap.width.toFloat()
    val srcH = bitmap.height.toFloat()
    val scaleFactor = maxOf(size.width / srcW, size.height / srcH)
    val dstW = (srcW * scaleFactor).roundToInt()
    val dstH = (srcH * scaleFactor).roundToInt()
    val dstX = ((size.width - dstW) / 2f).roundToInt()
    if (scrollY == null) {
        val dstY = ((size.height - dstH) / 2f).roundToInt()
        drawImage(image = bitmap, dstOffset = IntOffset(dstX, dstY), dstSize = IntSize(dstW, dstH), alpha = alpha)
        return
    }
    val period = dstH.toFloat().coerceAtLeast(1f)
    var tileOffsetY = -(((scrollY % period) + period) % period)
    var tileIndex = floor(scrollY / period).toLong()
    clipRect {
        while (tileOffsetY < size.height) {
            val drawY = tileOffsetY.roundToInt()
            if (tileIndex % 2L == 0L) {
                drawImage(image = bitmap, dstOffset = IntOffset(dstX, drawY), dstSize = IntSize(dstW, dstH), alpha = alpha)
            } else {
                scale(scaleX = 1f, scaleY = -1f, pivot = Offset(size.width / 2f, tileOffsetY + period / 2f)) {
                    drawImage(image = bitmap, dstOffset = IntOffset(dstX, drawY), dstSize = IntSize(dstW, dstH), alpha = alpha)
                }
            }
            tileOffsetY += period
            tileIndex++
        }
    }
}

private data class CachedCustomBrush(
    val brush: ShaderBrush,
    val tileHeightPx: Int,
)

private val customImageCache = LinkedHashMap<String, ImageBitmap>(8, 0.75f, true)
private val customBitmapCache = LinkedHashMap<String, Bitmap>(8, 0.75f, true)
private val customBrushCache = LinkedHashMap<String, CachedCustomBrush>(8, 0.75f, true)
private val normalMapCache = LinkedHashMap<String, Bitmap>(16, 0.75f, true)

private fun loadCachedCustomBitmap(path: String): Bitmap? {
    synchronized(customBitmapCache) {
        customBitmapCache[path]?.let { return it }
    }
    val file = File(path)
    if (!file.exists()) return null
    val bmp = runCatching { BitmapFactory.decodeFile(path) }.getOrNull() ?: return null
    synchronized(customBitmapCache) {
        customBitmapCache[path] = bmp
        if (customBitmapCache.size > 6) {
            customBitmapCache.remove(customBitmapCache.keys.first())
        }
    }
    return bmp
}

private fun loadCachedCustomImage(path: String): ImageBitmap? {
    synchronized(customImageCache) {
        customImageCache[path]?.let { return it }
    }
    val bmp = loadCachedCustomBitmap(path)?.asImageBitmap() ?: return null
    synchronized(customImageCache) {
        customImageCache[path] = bmp
        if (customImageCache.size > 6) {
            customImageCache.remove(customImageCache.keys.first())
        }
    }
    return bmp
}

private fun cachedNormalMap(
    key: String,
    source: Bitmap,
    isProceduralTile: Boolean,
    sobelScale: Float,
): Bitmap {
    synchronized(normalMapCache) {
        normalMapCache[key]?.let { return it }
    }
    val diskName =
        if (isProceduralTile) {
            "normal_${key.replace(Regex("[^A-Za-z0-9_-]"), "_")}.png"
        } else {
            null
        }
    val fromDisk =
        diskName?.let { name ->
            val t0 = ColdLaunchPerf.nowMs()
            loadDiskCachedTextureBitmap(name)?.also {
                ColdLaunchPerf.mark("texture_normal_map_disk_hit", "ms=${ColdLaunchPerf.nowMs() - t0} key=$key")
            }
        }
    val generated =
        fromDisk ?: createNormalMapFromBitmap(source, isProceduralTile, sobelScale).also { bmp ->
            if (diskName != null) saveDiskCachedTextureBitmapAsync(diskName, bmp)
        }
    synchronized(normalMapCache) {
        normalMapCache[key] = generated
        if (normalMapCache.size > NORMAL_MAP_CACHE_SIZE) {
            normalMapCache.remove(normalMapCache.keys.first())
        }
    }
    return generated
}

private fun createNormalMapFromBitmap(
    source: Bitmap,
    isProceduralTile: Boolean,
    sobelScale: Float,
): Bitmap {
    val t0 = ColdLaunchPerf.nowMs()
    val maxDim = max(source.width, source.height)
    val sampled =
        if (maxDim > MAX_NORMAL_MAP_SIZE) {
            val scale = MAX_NORMAL_MAP_SIZE.toFloat() / maxDim.toFloat()
            val w = (source.width * scale).roundToInt().coerceAtLeast(1)
            val h = (source.height * scale).roundToInt().coerceAtLeast(1)
            Bitmap.createScaledBitmap(source, w, h, true)
        } else {
            source
        }
    val w = sampled.width
    val h = sampled.height
    val argb = IntArray(w * h)
    sampled.getPixels(argb, 0, w, 0, 0, w, h)
    if (sampled !== source) sampled.recycle()

    val heights = FloatArray(w * h)
    for (i in argb.indices) {
        val px = argb[i]
        val r = (px ushr 16) and 0xFF
        val g = (px ushr 8) and 0xFF
        val b = px and 0xFF
        val lum = (0.299f * r + 0.587f * g + 0.114f * b) / 255f
        heights[i] =
            if (isProceduralTile) {
                val a = ((px ushr 24) and 0xFF) / 255f
                (lum - 0.5f) * 2f * a
            } else {
                lum - 0.5f
            }
    }
    val normalPixels = computeSobelNormalPixels(heights, w, h, sobelScale)
    val result = Bitmap.createBitmap(normalPixels, w, h, Bitmap.Config.ARGB_8888)
    ColdLaunchPerf.mark(
        "texture_normal_map",
        "ms=${ColdLaunchPerf.nowMs() - t0} size=${w}x$h thread=${Thread.currentThread().name}",
    )
    return result
}

private fun loadCachedCustomBrush(path: String): CachedCustomBrush? {
    synchronized(customBrushCache) {
        customBrushCache[path]?.let { return it }
    }
    val file = File(path)
    if (!file.exists()) return null
    val bmp = runCatching { BitmapFactory.decodeFile(path) }.getOrNull() ?: return null
    val cached =
        CachedCustomBrush(
            brush = ShaderBrush(BitmapShader(bmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)),
            tileHeightPx = bmp.height,
        )
    synchronized(customBrushCache) {
        customBrushCache[path] = cached
        if (customBrushCache.size > 6) {
            customBrushCache.remove(customBrushCache.keys.first())
        }
    }
    return cached
}

/** JPEG data URI for Readium's WebView pages for user-imported background textures. */
internal fun customTextureDataUri(
    texture: CustomBackgroundTexture,
    isDark: Boolean,
): String? {
    val path = if (isDark) texture.darkFilePath else texture.lightFilePath
    val file = File(path)
    if (!file.exists()) return null
    val key = "custom:$path:${file.lastModified()}"
    synchronized(textureUriCache) {
        textureUriCache[key]?.let { return it }
        val bytes = runCatching { file.readBytes() }.getOrNull() ?: return null
        val dataUri = "data:image/jpeg;base64," + Base64.encodeToString(bytes, Base64.NO_WRAP)
        textureUriCache[key] = dataUri
        if (textureUriCache.size > TEXTURE_URI_CACHE_SIZE) {
            textureUriCache.remove(textureUriCache.keys.first())
        }
        return dataUri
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
                if (texture == BackgroundTexture.NONE || texture == BackgroundTexture.CUSTOM) {
                    null
                } else {
                    withContext(Dispatchers.Default) { cachedTextureBrush(texture, isDark) }
                }
        }
    return state.value
}

private val nativeTextureTiles = ConcurrentHashMap<String, Bitmap>()
private val nativeTextureBrushes = ConcurrentHashMap<String, ShaderBrush>()
private val textureDiskScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

@Volatile
private var textureDiskCacheDir: File? = null

/** Configures disk cache directory for procedural paper textures and derived normal maps. */
fun initTextureDiskCache(cacheDir: File) {
    textureDiskCacheDir = cacheDir
}

private fun loadDiskCachedTextureBitmap(fileName: String): Bitmap? {
    val dir = textureDiskCacheDir ?: return null
    val file = File(dir, fileName)
    if (!file.exists()) return null
    return runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
}

private fun saveDiskCachedTextureBitmapAsync(
    fileName: String,
    bitmap: Bitmap,
) {
    val dir = textureDiskCacheDir ?: return
    textureDiskScope.launch {
        runCatching {
            if (!dir.exists()) dir.mkdirs()
            val tmp = File(dir, "$fileName.tmp")
            val dst = File(dir, fileName)
            FileOutputStream(tmp).use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            if (!tmp.renameTo(dst)) {
                tmp.delete()
            }
        }
    }
}

private fun cachedTextureTile(
    texture: BackgroundTexture,
    isDark: Boolean,
): Bitmap =
    nativeTextureTiles.computeIfAbsent("${texture.name}:$isDark") {
        val diskName = "tile_${texture.name}_$isDark.png"
        val t0 = ColdLaunchPerf.nowMs()
        val fromDisk = loadDiskCachedTextureBitmap(diskName)
        if (fromDisk != null) {
            ColdLaunchPerf.mark(
                "texture_tile_disk_hit",
                "ms=${ColdLaunchPerf.nowMs() - t0} texture=${texture.name} dark=$isDark",
            )
            fromDisk
        } else {
            createTextureTile(texture, 1f, isDark).also { bmp ->
                saveDiskCachedTextureBitmapAsync(diskName, bmp)
            }
        }
    }

private fun cachedTextureBrush(
    texture: BackgroundTexture,
    isDark: Boolean,
): ShaderBrush =
    nativeTextureBrushes.computeIfAbsent("${texture.name}:$isDark") {
        ShaderBrush(BitmapShader(cachedTextureTile(texture, isDark), Shader.TileMode.REPEAT, Shader.TileMode.REPEAT))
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

/** Clears all in-memory procedural and custom background texture caches. */
fun clearTextureCaches() {
    synchronized(textureUriCache) { textureUriCache.clear() }
    synchronized(customImageCache) { customImageCache.clear() }
    synchronized(customBitmapCache) { customBitmapCache.clear() }
    synchronized(customBrushCache) { customBrushCache.clear() }
    synchronized(normalMapCache) { normalMapCache.clear() }
    nativeTextureTiles.clear()
    nativeTextureBrushes.clear()
}

private data class TextureTone(
    val shadow: Int,
    val highlight: Int,
    val shadowBias: Float,
)

private fun createTextureTile(
    texture: BackgroundTexture,
    intensity: Float,
    isDark: Boolean,
): Bitmap {
    val t0 = ColdLaunchPerf.nowMs()
    val bitmap = Bitmap.createBitmap(TILE_SIZE, TILE_SIZE, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    val scale = intensity.coerceIn(0.1f, 1f).pow(TEXTURE_ALPHA_CURVE)
    val random = Random(0x51A7 + texture.ordinal * 997 + (intensity * 100).roundToInt() * 31 + if (isDark) 1 else 0)
    val palette =
        TextureTone(
            shadow = if (isDark) 0x090704 else 0x5A432B,
            highlight = if (isDark) 0xE6D2AE else 0xFFF8EA,
            shadowBias = if (isDark) 0.32f else 0.58f,
        )
    when (texture) {
        BackgroundTexture.NONE, BackgroundTexture.CUSTOM -> Unit
        BackgroundTexture.PAPER_GRAIN -> drawPaperGrain(bitmap, canvas, paint, random, scale, palette, isDark)
        BackgroundTexture.LINEN -> drawLinen(canvas, paint, random, scale, palette)
        BackgroundTexture.NEWSPRINT -> drawNewsprint(bitmap, canvas, paint, random, scale, palette, isDark)
        BackgroundTexture.RULED -> drawRuled(canvas, paint, random, scale, palette)
        BackgroundTexture.DOT_GRID -> drawDotGrid(canvas, paint, random, scale, palette)
        BackgroundTexture.PARCHMENT_VIGNETTE -> drawParchment(bitmap, canvas, paint, random, scale, isDark)
    }
    ColdLaunchPerf.mark(
        "texture_tile",
        "ms=${ColdLaunchPerf.nowMs() - t0} texture=${texture.name} dark=$isDark thread=${Thread.currentThread().name}",
    )
    return bitmap
}

private fun drawPaperGrain(
    bitmap: Bitmap,
    canvas: Canvas,
    paint: Paint,
    random: Random,
    scale: Float,
    palette: TextureTone,
    isDark: Boolean,
) {
    fillPaperTooth(
        bitmap = bitmap,
        random = random,
        scale = scale,
        palette = palette,
        isDark = isDark,
        grainStrength = 1.0f,
        coarse = false,
    )
    drawFibers(
        canvas = canvas,
        paint = paint,
        random = random,
        scale = scale,
        palette = palette,
        count = 320,
        length = 5f..22f,
        diagonalBias = 0.55f,
    )
    paint.style = Paint.Style.FILL
    repeat(420) {
        val x = random.nextFloat() * TILE_SIZE
        val y = random.nextFloat() * TILE_SIZE
        paint.color = tone(random, palette, (14 + scale * 38).roundToInt())
        val radius = if (random.nextFloat() < .15f) 1.35f else .65f
        canvas.drawCircle(x, y, radius, paint)
    }
}

private fun drawLinen(
    canvas: Canvas,
    paint: Paint,
    random: Random,
    scale: Float,
    palette: TextureTone,
) {
    paint.style = Paint.Style.STROKE
    var y = -5f
    while (y < TILE_SIZE + 5) {
        val spacing = 5.4f + random.nextFloat() * 2.8f
        paint.strokeWidth = 0.7f + random.nextFloat() * 0.75f
        paint.color = tone(random, palette, (10 + scale * 26).roundToInt())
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
        paint.strokeWidth = 0.65f + random.nextFloat() * 0.65f
        paint.color = tone(random, palette, (9 + scale * 23).roundToInt())
        val path =
            Path().apply {
                moveTo(x + random.nextFloat() * 2f, 0f)
                var cy = 0f
                while (cy < TILE_SIZE) {
                    cy += 28f + random.nextFloat() * 23f
                    quadTo(x + random.nextFloat() * 1.8f, cy - 10f, x + random.nextFloat() * 2f, cy)
                }
            }
        canvas.drawPath(path, paint)
        x += spacing
    }
    drawFibers(canvas, paint, random, scale * .75f, palette, 70, 4f..14f, 0.3f)
}

private fun drawNewsprint(
    bitmap: Bitmap,
    canvas: Canvas,
    paint: Paint,
    random: Random,
    scale: Float,
    palette: TextureTone,
    isDark: Boolean,
) {
    fillPaperTooth(
        bitmap = bitmap,
        random = random,
        scale = scale,
        palette = palette,
        isDark = isDark,
        grainStrength = 1.15f,
        coarse = true,
    )
    drawFibers(canvas, paint, random, scale, palette, 180, 3f..14f, 0.25f)
    paint.style = Paint.Style.FILL
    repeat(750) {
        val x = random.nextFloat() * TILE_SIZE
        val y = random.nextFloat() * TILE_SIZE
        paint.color = tone(random, palette, (12 + scale * 32).roundToInt())
        canvas.drawCircle(x, y, if (random.nextFloat() < .14f) 1.15f else .55f, paint)
    }
    paint.style = Paint.Style.STROKE
    repeat(36) {
        val y = random.nextFloat() * TILE_SIZE
        val x = random.nextFloat() * TILE_SIZE
        paint.strokeWidth = .65f
        paint.color = tone(random, palette, (8 + scale * 18).roundToInt())
        canvas.drawLine(
            x,
            y,
            (x + 12f + random.nextFloat() * 38f).coerceAtMost(TILE_SIZE.toFloat()),
            y + random.nextFloat() * 1.2f,
            paint,
        )
    }
}

private fun drawRuled(
    canvas: Canvas,
    paint: Paint,
    random: Random,
    scale: Float,
    palette: TextureTone,
) {
    paint.style = Paint.Style.STROKE
    paint.strokeWidth = .9f
    var y = 28f
    while (y < TILE_SIZE) {
        paint.color = tone(random, palette, (12 + scale * 22).roundToInt())
        canvas.drawLine(0f, y, TILE_SIZE.toFloat(), y + random.nextFloat() * .6f, paint)
        y += 58f
    }
}

private fun drawDotGrid(
    canvas: Canvas,
    paint: Paint,
    random: Random,
    scale: Float,
    palette: TextureTone,
) {
    paint.style = Paint.Style.FILL
    paint.color = tone(random, palette, (14 + scale * 24).roundToInt())
    var y = 24f
    while (y < TILE_SIZE) {
        var x = 24f
        while (x < TILE_SIZE) {
            canvas.drawCircle(x + random.nextFloat(), y + random.nextFloat(), .95f, paint)
            x += 32f
        }
        y += 32f
    }
}

private fun drawParchment(
    bitmap: Bitmap,
    canvas: Canvas,
    paint: Paint,
    random: Random,
    scale: Float,
    isDark: Boolean,
) {
    val parchmentTone =
        TextureTone(
            shadow = if (isDark) 0x0B0805 else 0x70451F,
            highlight = 0xE9C98D,
            shadowBias = if (isDark) 0.35f else 0.55f,
        )
    fillPaperTooth(
        bitmap = bitmap,
        random = random,
        scale = scale,
        palette = parchmentTone,
        isDark = isDark,
        grainStrength = 0.85f,
        coarse = false,
    )
    paint.style = Paint.Style.FILL
    repeat(165) {
        val x = random.nextFloat() * TILE_SIZE
        val y = random.nextFloat() * TILE_SIZE
        val radius = 4f + random.nextFloat() * 17f
        paint.color = tone(random, parchmentTone, (6 + scale * 18).roundToInt())
        canvas.drawOval(x - radius * (0.7f + random.nextFloat()), y - radius * .45f, x + radius * 1.3f, y + radius * .55f, paint)
    }
    drawFibers(canvas, paint, random, scale, parchmentTone, 140, 5f..21f, .35f)
    paint.style = Paint.Style.FILL
    repeat(420) {
        val x = random.nextFloat() * TILE_SIZE
        val y = random.nextFloat() * TILE_SIZE
        paint.color = tone(random, parchmentTone, (12 + scale * 28).roundToInt())
        val radius = .55f + random.nextFloat() * if (random.nextFloat() < .12f) 1.4f else .6f
        canvas.drawOval(x - radius, y - radius * .55f, x + radius * 1.4f, y + radius * .7f, paint)
    }
}

/**
 * Generates a seamless periodic paper-tooth field combining low-frequency pulp clouds,
 * medium felt texture, and fine pixel grain.
 */
private fun fillPaperTooth(
    bitmap: Bitmap,
    random: Random,
    scale: Float,
    palette: TextureTone,
    isDark: Boolean,
    grainStrength: Float,
    coarse: Boolean,
) {
    val cloudGrid = FloatArray(CLOUD_GRID * CLOUD_GRID) { random.nextFloat() * 2f - 1f }
    val midGrid = FloatArray(MID_GRID * MID_GRID) { random.nextFloat() * 2f - 1f }
    val fineGrid =
        if (coarse) {
            FloatArray(COARSE_FINE_GRID * COARSE_FINE_GRID) { random.nextFloat() * 2f - 1f }
        } else {
            null
        }
    val pixels = IntArray(TILE_SIZE * TILE_SIZE)
    val highlightMax = (if (isDark) 52f else 42f) * grainStrength * scale
    val shadowMax = (if (isDark) 62f else 38f) * grainStrength * scale

    for (y in 0 until TILE_SIZE) {
        val cy = y * CLOUD_GRID / TILE_SIZE.toFloat()
        val my = y * MID_GRID / TILE_SIZE.toFloat()
        val fy = (y shr 1) * COARSE_FINE_GRID
        val rowOffset = y * TILE_SIZE
        for (x in 0 until TILE_SIZE) {
            val cloud = samplePeriodic(cloudGrid, CLOUD_GRID, x * CLOUD_GRID / TILE_SIZE.toFloat(), cy)
            val mid = samplePeriodic(midGrid, MID_GRID, x * MID_GRID / TILE_SIZE.toFloat(), my)
            val fine =
                if (fineGrid != null) {
                    fineGrid[fy + (x shr 1)] * 0.65f + (random.nextFloat() * 2f - 1f) * 0.35f
                } else {
                    random.nextFloat() * 2f - 1f
                }
            val value = (cloud * 0.34f + mid * 0.30f + fine * 0.36f).coerceIn(-1f, 1f)
            pixels[rowOffset + x] =
                if (value >= 0f) {
                    val alpha = (value * highlightMax).roundToInt().coerceIn(0, MAX_GRAIN_ALPHA)
                    (alpha shl 24) or palette.highlight
                } else {
                    val alpha = (-value * shadowMax).roundToInt().coerceIn(0, MAX_GRAIN_ALPHA)
                    (alpha shl 24) or palette.shadow
                }
        }
    }
    bitmap.setPixels(pixels, 0, TILE_SIZE, 0, 0, TILE_SIZE, TILE_SIZE)
}

private fun samplePeriodic(
    grid: FloatArray,
    size: Int,
    gx: Float,
    gy: Float,
): Float {
    val x0 = gx.toInt()
    val y0 = gy.toInt()
    val x1 = (x0 + 1) % size
    val y1 = (y0 + 1) % size
    val fx = gx - x0
    val fy = gy - y0
    val sx = fx * fx * (3f - 2f * fx)
    val sy = fy * fy * (3f - 2f * fy)
    val row0 = y0 * size
    val row1 = y1 * size
    val top = grid[row0 + x0] + (grid[row0 + x1] - grid[row0 + x0]) * sx
    val bottom = grid[row1 + x0] + (grid[row1 + x1] - grid[row1 + x0]) * sx
    return top + (bottom - top) * sy
}

private fun drawFibers(
    canvas: Canvas,
    paint: Paint,
    random: Random,
    scale: Float,
    palette: TextureTone,
    count: Int,
    length: ClosedFloatingPointRange<Float>,
    diagonalBias: Float,
) {
    paint.style = Paint.Style.STROKE
    repeat(count) {
        val x = random.nextFloat() * TILE_SIZE
        val y = random.nextFloat() * TILE_SIZE
        val angle = (random.nextFloat() - .5f) * diagonalBias + if (random.nextBoolean()) .12f else 1.45f
        val fiberLength = length.start + random.nextFloat() * (length.endInclusive - length.start)
        val dx = (cos(angle.toDouble()) * fiberLength).toFloat()
        val dy = (sin(angle.toDouble()) * fiberLength).toFloat()
        val alpha = (14 + scale * 34).roundToInt()
        paint.color = tone(random, palette, alpha)
        paint.strokeWidth = .55f + random.nextFloat() * .75f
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
    palette: TextureTone,
    alpha: Int,
): Int {
    val channel = if (random.nextFloat() < palette.shadowBias) palette.shadow else palette.highlight
    return (alpha.coerceIn(1, MAX_MARK_ALPHA) shl 24) or channel
}

private const val TILE_SIZE = 512
private const val CLOUD_GRID = 16
private const val MID_GRID = 64
private const val COARSE_FINE_GRID = 256
private const val MAX_GRAIN_ALPHA = 96
private const val MAX_MARK_ALPHA = 84
private const val TEXTURE_URI_CACHE_SIZE = 16
private const val NORMAL_MAP_CACHE_SIZE = 16
private const val MAX_NORMAL_MAP_SIZE = 512
private const val PROCEDURAL_SOBEL_STRENGTH = 2.4f
private const val CUSTOM_SOBEL_STRENGTH = 1.6f
private const val TEXTURE_STRENGTH_STEPS = 10f
private const val TEXTURE_ALPHA_CURVE = 0.7f
