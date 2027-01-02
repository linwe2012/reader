package com.linleon.reader.feature.reader.style

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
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
import com.linleon.reader.model.ReaderSettings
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
import kotlin.math.PI
import kotlin.math.abs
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

/** Perceptually smooth alpha curve so low strength values remain whisper-subtle. */
internal fun effectiveTextureAlpha(intensity: Float): Float =
    intensity
        .coerceIn(ReaderSettings.MIN_TEXTURE_INTENSITY, ReaderSettings.MAX_TEXTURE_INTENSITY)
        .pow(TEXTURE_ALPHA_CURVE)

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
    textureScale: Float = ReaderSettings.DEFAULT_TEXTURE_SCALE,
) {
    canvas.drawColor(baseColorArgb)
    if (texture == BackgroundTexture.NONE || width <= 0f || height <= 0f) return

    val clampedIntensity =
        intensity.coerceIn(ReaderSettings.MIN_TEXTURE_INTENSITY, ReaderSettings.MAX_TEXTURE_INTENSITY)
    val clampedScale =
        textureScale
            .takeIf { it.isFinite() }
            ?.coerceIn(ReaderSettings.MIN_TEXTURE_SCALE, ReaderSettings.MAX_TEXTURE_SCALE)
            ?: ReaderSettings.DEFAULT_TEXTURE_SCALE
    val alpha = effectiveTextureAlpha(clampedIntensity)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    paint.alpha = (alpha * 255f).roundToInt().coerceIn(0, 255)

    if (texture == BackgroundTexture.CUSTOM) {
        val customBmp = customTexturePath?.let(::loadCachedCustomBitmap) ?: return
        if (customTextureTileRepeat) {
            paint.shader = BitmapShader(customBmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
            canvas.drawRect(0f, 0f, width, height, paint)
        } else {
            val coverScale = max(width / customBmp.width.toFloat(), height / customBmp.height.toFloat())
            val dstW = customBmp.width * coverScale
            val dstH = customBmp.height * coverScale
            val left = (width - dstW) * 0.5f
            val top = (height - dstH) * 0.5f
            val src = Rect(0, 0, customBmp.width, customBmp.height)
            val dst = RectF(left, top, left + dstW, top + dstH)
            canvas.drawBitmap(customBmp, src, dst, paint)
        }
        return
    }

    val tile = cachedTextureTile(texture, isDark)
    val tileShader = BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
    if (abs(clampedScale - 1f) > 0.005f) {
        tileShader.setLocalMatrix(Matrix().apply { setScale(clampedScale, clampedScale) })
    }
    paint.shader = tileShader
    canvas.drawRect(0f, 0f, width, height, paint)

    if (texture == BackgroundTexture.PARCHMENT_VIGNETTE) {
        val edgeAlpha = ((if (isDark) 0.20f else 0.12f) * alpha * 255f).roundToInt().coerceIn(0, 255)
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
    val clampedIntensity =
        intensity.coerceIn(ReaderSettings.MIN_TEXTURE_INTENSITY, ReaderSettings.MAX_TEXTURE_INTENSITY)
    val textureAlpha = effectiveTextureAlpha(clampedIntensity)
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
        BackgroundTexture.PAPER_GRAIN -> 0.85f
        BackgroundTexture.WASHI -> 0.95f
        BackgroundTexture.COTTON -> 1.40f
        BackgroundTexture.LAID -> 1.25f
        BackgroundTexture.NEWSPRINT -> 1.35f
        BackgroundTexture.KRAFT -> 1.45f
        BackgroundTexture.LINEN -> 1.55f
        BackgroundTexture.PARCHMENT_VIGNETTE -> 1.05f
        BackgroundTexture.RULED -> 0.35f
        BackgroundTexture.DOT_GRID -> 0.35f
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
    textureScale: Float = ReaderSettings.DEFAULT_TEXTURE_SCALE,
): Modifier =
    composed {
        val clampedIntensity =
            intensity.coerceIn(ReaderSettings.MIN_TEXTURE_INTENSITY, ReaderSettings.MAX_TEXTURE_INTENSITY)
        val clampedScale =
            textureScale
                .takeIf { it.isFinite() }
                ?.coerceIn(ReaderSettings.MIN_TEXTURE_SCALE, ReaderSettings.MAX_TEXTURE_SCALE)
                ?: ReaderSettings.DEFAULT_TEXTURE_SCALE
        val alpha = effectiveTextureAlpha(clampedIntensity)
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
                    drawTiledBrush(customBrush.brush, alpha, scrollY, customBrush.tileHeightPx.toFloat(), 1f)
                } else if (customBitmap != null) {
                    drawCoverBitmap(customBitmap, alpha, scrollY)
                }
            }
        } else {
            val brush = rememberTextureBrush(texture, clampedIntensity, isDark)
            drawBehind {
                drawRect(color = baseColor)
                val scrollY = scrollOffsetProvider?.invoke()
                if (brush != null) {
                    drawTiledBrush(brush, alpha, scrollY, TILE_SIZE.toFloat(), clampedScale)
                }
                if (texture == BackgroundTexture.PARCHMENT_VIGNETTE) {
                    val edgeAlpha = (if (isDark) 0.20f else 0.12f) * alpha
                    drawRect(
                        brush =
                            Brush.radialGradient(
                                colors =
                                    listOf(
                                        Color.Transparent,
                                        (if (isDark) Color(0xFF130E09) else Color(0xFF7B4B24)).copy(alpha = edgeAlpha),
                                    ),
                                center = Offset(size.width * .5f, size.height * .5f),
                                radius = max(size.width, size.height) * .8f,
                            ),
                    )
                }
            }
        }
    }

private fun DrawScope.drawTiledBrush(
    brush: ShaderBrush,
    alpha: Float,
    scrollY: Float?,
    tileHeightPx: Float,
    tileScale: Float,
) {
    val s = tileScale.coerceIn(ReaderSettings.MIN_TEXTURE_SCALE, ReaderSettings.MAX_TEXTURE_SCALE)
    val scaledPeriod = (tileHeightPx * s).coerceAtLeast(1f)
    if (scrollY == null) {
        if (abs(s - 1f) <= 0.005f) {
            drawRect(brush = brush, alpha = alpha)
        } else {
            clipRect {
                scale(scaleX = s, scaleY = s, pivot = Offset.Zero) {
                    drawRect(
                        brush = brush,
                        topLeft = Offset.Zero,
                        size = Size(size.width / s, size.height / s),
                        alpha = alpha,
                    )
                }
            }
        }
        return
    }
    val offsetY = -(((scrollY % scaledPeriod) + scaledPeriod) % scaledPeriod)
    clipRect {
        scale(scaleX = s, scaleY = s, pivot = Offset.Zero) {
            translate(top = offsetY / s) {
                drawRect(
                    brush = brush,
                    topLeft = Offset.Zero,
                    size = Size(size.width / s, size.height / s + tileHeightPx),
                    alpha = alpha,
                )
            }
        }
    }
}

private fun DrawScope.drawCoverBitmap(
    bitmap: ImageBitmap,
    alpha: Float,
    scrollY: Float?,
) {
    val bmpW = bitmap.width.toFloat().coerceAtLeast(1f)
    val bmpH = bitmap.height.toFloat().coerceAtLeast(1f)
    val coverScale = max(size.width / bmpW, size.height / bmpH)
    val dstW = (bmpW * coverScale).roundToInt().coerceAtLeast(1)
    val dstH = (bmpH * coverScale).roundToInt().coerceAtLeast(1)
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
            "${CACHE_VERSION}_normal_${key.replace(Regex("[^A-Za-z0-9_-]"), "_")}.png"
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
            val s = MAX_NORMAL_MAP_SIZE.toFloat() / maxDim.toFloat()
            val w = (source.width * s).roundToInt().coerceAtLeast(1)
            val h = (source.height * s).roundToInt().coerceAtLeast(1)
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
        val diskName = "${CACHE_VERSION}_tile_${texture.name}_$isDark.png"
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
    val clamped = intensity.coerceIn(ReaderSettings.MIN_TEXTURE_INTENSITY, ReaderSettings.MAX_TEXTURE_INTENSITY)
    val bucket = (clamped * TEXTURE_STRENGTH_STEPS).roundToInt().coerceAtLeast(1)
    val key = "${CACHE_VERSION}:${texture.name}:$bucket:$isDark"
    synchronized(textureUriCache) {
        textureUriCache[key]?.let { return it }
        val output = ByteArrayOutputStream()
        createTextureTile(texture, bucket / TEXTURE_STRENGTH_STEPS, isDark)
            .compress(Bitmap.CompressFormat.PNG, 100, output)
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

internal data class TextureTone(
    val shadow: Int,
    val highlight: Int,
    val shadowBias: Float,
)

internal fun toneFor(
    texture: BackgroundTexture,
    isDark: Boolean,
): TextureTone =
    when (texture) {
        BackgroundTexture.NEWSPRINT ->
            TextureTone(
                shadow = if (isDark) 0x080A0C else 0x3A3F45,
                highlight = if (isDark) 0xBCC4CC else 0xECEEEB,
                shadowBias = if (isDark) 0.34f else 0.72f,
            )
        BackgroundTexture.WASHI ->
            TextureTone(
                shadow = if (isDark) 0x120F0B else 0x87745C,
                highlight = if (isDark) 0xF0E6D0 else 0xFFFFFA,
                shadowBias = if (isDark) 0.24f else 0.45f,
            )
        BackgroundTexture.COTTON ->
            TextureTone(
                shadow = if (isDark) 0x0D0B09 else 0x6D5D4B,
                highlight = if (isDark) 0xEBE1D1 else 0xFFFDFA,
                shadowBias = if (isDark) 0.28f else 0.54f,
            )
        BackgroundTexture.KRAFT ->
            TextureTone(
                shadow = if (isDark) 0x140C05 else 0x5A381B,
                highlight = if (isDark) 0xD2A675 else 0xF4DEC0,
                shadowBias = if (isDark) 0.36f else 0.68f,
            )
        BackgroundTexture.PARCHMENT_VIGNETTE ->
            TextureTone(
                shadow = if (isDark) 0x120C06 else 0x704B27,
                highlight = if (isDark) 0xE8D1A8 else 0xFFF7E4,
                shadowBias = if (isDark) 0.30f else 0.60f,
            )
        else ->
            TextureTone(
                shadow = if (isDark) 0x0B0907 else 0x5E4E3E,
                highlight = if (isDark) 0xE2D4BC else 0xFFFBF3,
                shadowBias = if (isDark) 0.28f else 0.58f,
            )
    }

/**
 * Pure-Kotlin pixel synthesis for the base tooth/relief field of a procedural paper tile.
 * Exposed as `internal` so JVM unit tests can verify distinctness across paper types.
 */
internal fun synthesizeBaseFieldPixels(
    texture: BackgroundTexture,
    scale: Float,
    isDark: Boolean,
    size: Int = TILE_SIZE,
): IntArray {
    val palette = toneFor(texture, isDark)
    val random = Random(0x51A7 + texture.ordinal * 997 + if (isDark) 1 else 0)
    val pixels = IntArray(size * size)
    when (texture) {
        BackgroundTexture.PAPER_GRAIN ->
            fillFineBookPaper(pixels, size, random, scale, palette, isDark)
        BackgroundTexture.WASHI ->
            fillWashiPulp(pixels, size, random, scale, palette, isDark)
        BackgroundTexture.COTTON ->
            fillCottonColdPress(pixels, size, random, scale, palette, isDark)
        BackgroundTexture.LAID ->
            fillLaidPaper(pixels, size, random, scale, palette, isDark)
        BackgroundTexture.NEWSPRINT ->
            fillNewsprintField(pixels, size, random, scale, palette, isDark)
        BackgroundTexture.KRAFT ->
            fillKraftField(pixels, size, random, scale, palette, isDark)
        BackgroundTexture.LINEN ->
            fillLinenWeaveField(pixels, size, random, scale, palette, isDark)
        BackgroundTexture.PARCHMENT_VIGNETTE ->
            fillParchmentField(pixels, size, random, scale, palette, isDark)
        BackgroundTexture.RULED, BackgroundTexture.DOT_GRID ->
            fillSubtleNotebookTooth(pixels, size, random, scale, palette, isDark)
        BackgroundTexture.NONE, BackgroundTexture.CUSTOM -> Unit
    }
    return pixels
}

private fun createTextureTile(
    texture: BackgroundTexture,
    intensity: Float,
    isDark: Boolean,
): Bitmap {
    val t0 = ColdLaunchPerf.nowMs()
    val bitmap = Bitmap.createBitmap(TILE_SIZE, TILE_SIZE, Bitmap.Config.ARGB_8888)
    val scale = effectiveTextureAlpha(intensity)
    val palette = toneFor(texture, isDark)
    val pixels = synthesizeBaseFieldPixels(texture, scale, isDark, TILE_SIZE)
    bitmap.setPixels(pixels, 0, TILE_SIZE, 0, 0, TILE_SIZE, TILE_SIZE)

    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    val random = Random(0x9E37 + texture.ordinal * 1301 + if (isDark) 17 else 0)
    when (texture) {
        BackgroundTexture.PAPER_GRAIN -> drawFineBookFibers(canvas, paint, random, scale, palette)
        BackgroundTexture.WASHI -> drawWashiSilkFibers(canvas, paint, random, scale, palette, isDark)
        BackgroundTexture.COTTON -> Unit // Pure cellular cold-press relief, no stray fibers
        BackgroundTexture.LAID -> drawLaidChainWatermark(canvas, paint, scale, palette, isDark)
        BackgroundTexture.NEWSPRINT -> drawNewsprintShives(canvas, paint, random, scale, palette, isDark)
        BackgroundTexture.KRAFT -> drawKraftFibersAndFlecks(canvas, paint, random, scale, palette, isDark)
        BackgroundTexture.LINEN -> drawLinenSlubs(canvas, paint, random, scale, palette)
        BackgroundTexture.PARCHMENT_VIGNETTE -> drawParchmentFoxing(canvas, paint, random, scale, palette)
        BackgroundTexture.RULED -> drawRuled(canvas, paint, scale, palette)
        BackgroundTexture.DOT_GRID -> drawDotGrid(canvas, paint, scale, palette)
        BackgroundTexture.NONE, BackgroundTexture.CUSTOM -> Unit
    }
    ColdLaunchPerf.mark(
        "texture_tile_gen",
        "ms=${ColdLaunchPerf.nowMs() - t0} texture=${texture.name} dark=$isDark thread=${Thread.currentThread().name}",
    )
    return bitmap
}

/** Fine uncoated book paper: ultra-tight high-frequency micro-tooth without coarse blotches. */
private fun fillFineBookPaper(
    pixels: IntArray,
    size: Int,
    random: Random,
    scale: Float,
    palette: TextureTone,
    isDark: Boolean,
) {
    val mid = FloatArray(FINE_MID_GRID * FINE_MID_GRID) { random.nextFloat() * 2f - 1f }
    val tight = FloatArray(FINE_TIGHT_GRID * FINE_TIGHT_GRID) { random.nextFloat() * 2f - 1f }
    val highlightMax = (if (isDark) 26f else 22f) * scale
    val shadowMax = (if (isDark) 30f else 20f) * scale
    val invSize = 1f / size
    for (y in 0 until size) {
        val row = y * size
        val ny = y * invSize
        for (x in 0 until size) {
            val nx = x * invSize
            val m = samplePeriodic(mid, FINE_MID_GRID, nx, ny)
            val t = samplePeriodic(tight, FINE_TIGHT_GRID, nx, ny)
            val micro = (random.nextFloat() + random.nextFloat()) - 1f // triangular zero-mean fine grain
            val h = m * 0.22f + t * 0.36f + micro * 0.42f
            pixels[row + x] = packTonePixel(h, palette, highlightMax, shadowMax, MAX_FINE_GRAIN_ALPHA)
        }
    }
}

/** Translucent handmade rice/washi paper: airy soft pulp clouds with minimal background noise. */
private fun fillWashiPulp(
    pixels: IntArray,
    size: Int,
    random: Random,
    scale: Float,
    palette: TextureTone,
    isDark: Boolean,
) {
    val cloud = FloatArray(12 * 12) { random.nextFloat() * 2f - 1f }
    val wisp = FloatArray(48 * 48) { random.nextFloat() * 2f - 1f }
    val highlightMax = (if (isDark) 34f else 32f) * scale
    val shadowMax = (if (isDark) 24f else 18f) * scale
    val invSize = 1f / size
    for (y in 0 until size) {
        val row = y * size
        val ny = y * invSize
        for (x in 0 until size) {
            val nx = x * invSize
            val c = samplePeriodic(cloud, 12, nx, ny)
            val w = samplePeriodic(wisp, 48, nx, ny)
            val micro = (random.nextFloat() - 0.5f) * 0.45f
            val h = c * 0.56f + w * 0.32f + micro * 0.12f
            pixels[row + x] = packTonePixel(h, palette, highlightMax, shadowMax, MAX_GRAIN_ALPHA)
        }
    }
}

/** Cold-press cotton rag / watercolor paper: soft pillowy dimpled relief with directional raking light. */
private fun fillCottonColdPress(
    pixels: IntArray,
    size: Int,
    random: Random,
    scale: Float,
    palette: TextureTone,
    isDark: Boolean,
) {
    val pebble = FloatArray(64 * 64) { random.nextFloat() * 2f - 1f }
    val microPebble = FloatArray(128 * 128) { random.nextFloat() * 2f - 1f }
    val highlightMax = (if (isDark) 38f else 34f) * scale
    val shadowMax = (if (isDark) 42f else 30f) * scale
    val invSize = 1f / size
    val d = 1.5f * invSize
    for (y in 0 until size) {
        val row = y * size
        val ny = y * invSize
        for (x in 0 until size) {
            val nx = x * invSize
            val h0 =
                samplePeriodic(pebble, 64, nx, ny) * 0.65f +
                    samplePeriodic(microPebble, 128, nx, ny) * 0.35f
            val hDiag =
                samplePeriodic(pebble, 64, (nx + d) % 1f, (ny + d) % 1f) * 0.65f +
                    samplePeriodic(microPebble, 128, (nx + d) % 1f, (ny + d) % 1f) * 0.35f
            // Directional slope emboss creates tactile dimpled cotton pockets
            val emboss = (h0 - hDiag) * 2.1f + h0 * 0.45f
            val fine = (random.nextFloat() - 0.5f) * 0.18f
            pixels[row + x] = packTonePixel(emboss + fine, palette, highlightMax, shadowMax, MAX_GRAIN_ALPHA)
        }
    }
}

/** Classic laid stationery paper: fine horizontal wire ribs over gentle matte paper tooth. */
private fun fillLaidPaper(
    pixels: IntArray,
    size: Int,
    random: Random,
    scale: Float,
    palette: TextureTone,
    isDark: Boolean,
) {
    val mid = FloatArray(64 * 64) { random.nextFloat() * 2f - 1f }
    val ribJitter = FloatArray(size) { (random.nextFloat() - 0.5f) * 0.14f }
    val highlightMax = (if (isDark) 34f else 30f) * scale
    val shadowMax = (if (isDark) 36f else 28f) * scale
    val invSize = 1f / size
    val ribFreq = (2.0 * PI * 128.0).toFloat() // 128 ribs per 512px = crisp 4px wire spacing
    for (y in 0 until size) {
        val row = y * size
        val ny = y * invSize
        val baseRib = sin(ny * ribFreq) * 0.68f + ribJitter[y]
        for (x in 0 until size) {
            val nx = x * invSize
            val tooth = samplePeriodic(mid, 64, nx, ny) * 0.24f
            val micro = (random.nextFloat() - 0.5f) * 0.18f
            val h = baseRib + tooth + micro
            pixels[row + x] = packTonePixel(h, palette, highlightMax, shadowMax, MAX_GRAIN_ALPHA)
        }
    }
}

/** Mechanical-pulp newsprint: cool slate tone, anisotropic web-press streaks, and gritty stipple. */
private fun fillNewsprintField(
    pixels: IntArray,
    size: Int,
    random: Random,
    scale: Float,
    palette: TextureTone,
    isDark: Boolean,
) {
    // Anisotropic grids: stretched along X to simulate high-speed web-press paper grain
    val streakX = 24
    val streakY = 128
    val streaks = FloatArray(streakX * streakY) { random.nextFloat() * 2f - 1f }
    val blotch = FloatArray(32 * 32) { random.nextFloat() * 2f - 1f }
    val coarse = FloatArray(COARSE_FINE_GRID * COARSE_FINE_GRID) { random.nextFloat() * 2f - 1f }
    val highlightMax = (if (isDark) 36f else 30f) * scale
    val shadowMax = (if (isDark) 48f else 38f) * scale
    val invSize = 1f / size
    for (y in 0 until size) {
        val row = y * size
        val ny = y * invSize
        val coarseRow = (y shr 1) * COARSE_FINE_GRID
        for (x in 0 until size) {
            val nx = x * invSize
            val s = samplePeriodicRect(streaks, streakX, streakY, nx, ny)
            val b = samplePeriodic(blotch, 32, nx, ny)
            val grit = coarse[coarseRow + (x shr 1)] * 0.55f + (random.nextFloat() * 2f - 1f) * 0.45f
            val h = s * 0.36f + b * 0.20f + grit * 0.44f
            pixels[row + x] = packTonePixel(h, palette, highlightMax, shadowMax, MAX_GRAIN_ALPHA)
        }
    }
}

/** Unbleached kraft paper: earthy directional brushed fibers and organic mottled pulp. */
private fun fillKraftField(
    pixels: IntArray,
    size: Int,
    random: Random,
    scale: Float,
    palette: TextureTone,
    isDark: Boolean,
) {
    // Strong horizontal directional grain (low X frequency, high Y frequency)
    val streakX = 16
    val streakY = 192
    val streaks = FloatArray(streakX * streakY) { random.nextFloat() * 2f - 1f }
    val cloud = FloatArray(20 * 20) { random.nextFloat() * 2f - 1f }
    val highlightMax = (if (isDark) 38f else 32f) * scale
    val shadowMax = (if (isDark) 46f else 36f) * scale
    val invSize = 1f / size
    for (y in 0 until size) {
        val row = y * size
        val ny = y * invSize
        for (x in 0 until size) {
            val nx = x * invSize
            val s = samplePeriodicRect(streaks, streakX, streakY, nx, ny)
            val c = samplePeriodic(cloud, 20, nx, ny)
            val fine = (random.nextFloat() * 2f - 1f) * 0.24f
            val h = s * 0.48f + c * 0.34f + fine * 0.18f
            pixels[row + x] = packTonePixel(h, palette, highlightMax, shadowMax, MAX_GRAIN_ALPHA)
        }
    }
}

/** Woven linen bookcloth: tight 4px interlaced over-under warp and weft threads. */
private fun fillLinenWeaveField(
    pixels: IntArray,
    size: Int,
    random: Random,
    scale: Float,
    palette: TextureTone,
    isDark: Boolean,
) {
    val slubX = FloatArray(size) { 0.85f + random.nextFloat() * 0.30f }
    val slubY = FloatArray(size) { 0.85f + random.nextFloat() * 0.30f }
    val highlightMax = (if (isDark) 34f else 28f) * scale
    val shadowMax = (if (isDark) 38f else 30f) * scale
    val threadPeriod = 4f
    val twoPiOverPeriod = (2.0 * PI / threadPeriod).toFloat()
    for (y in 0 until size) {
        val row = y * size
        val weftPhase = sin(y * twoPiOverPeriod)
        val weftCell = (y / 4) and 1
        val sy = slubY[y]
        for (x in 0 until size) {
            val warpPhase = sin(x * twoPiOverPeriod)
            val warpCell = (x / 4) and 1
            // Over-under interlacing: alternate which thread sits on top per 4x4 cell
            val overWarp = (warpCell xor weftCell) == 0
            val threadHeight =
                if (overWarp) {
                    warpPhase * 0.62f * slubX[x] + weftPhase * 0.26f * sy
                } else {
                    weftPhase * 0.62f * sy + warpPhase * 0.26f * slubX[x]
                }
            val micro = (random.nextFloat() - 0.5f) * 0.16f
            pixels[row + x] = packTonePixel(threadHeight + micro, palette, highlightMax, shadowMax, MAX_GRAIN_ALPHA)
        }
    }
}

/** Antique parchment / vellum: soft tea-wash clouds over delicate vellum tooth. */
private fun fillParchmentField(
    pixels: IntArray,
    size: Int,
    random: Random,
    scale: Float,
    palette: TextureTone,
    isDark: Boolean,
) {
    val wash = FloatArray(10 * 10) { random.nextFloat() * 2f - 1f }
    val mottle = FloatArray(32 * 32) { random.nextFloat() * 2f - 1f }
    val tooth = FloatArray(96 * 96) { random.nextFloat() * 2f - 1f }
    val highlightMax = (if (isDark) 36f else 32f) * scale
    val shadowMax = (if (isDark) 42f else 30f) * scale
    val invSize = 1f / size
    for (y in 0 until size) {
        val row = y * size
        val ny = y * invSize
        for (x in 0 until size) {
            val nx = x * invSize
            val w = samplePeriodic(wash, 10, nx, ny)
            val m = samplePeriodic(mottle, 32, nx, ny)
            val t = samplePeriodic(tooth, 96, nx, ny)
            val h = w * 0.48f + m * 0.30f + t * 0.22f
            pixels[row + x] = packTonePixel(h, palette, highlightMax, shadowMax, MAX_GRAIN_ALPHA)
        }
    }
}

/** Whisper-subtle tooth base under ruled and dot-grid notebook sheets. */
private fun fillSubtleNotebookTooth(
    pixels: IntArray,
    size: Int,
    random: Random,
    scale: Float,
    palette: TextureTone,
    isDark: Boolean,
) {
    val tight = FloatArray(128 * 128) { random.nextFloat() * 2f - 1f }
    val highlightMax = (if (isDark) 14f else 12f) * scale
    val shadowMax = (if (isDark) 16f else 12f) * scale
    val invSize = 1f / size
    for (y in 0 until size) {
        val row = y * size
        val ny = y * invSize
        for (x in 0 until size) {
            val nx = x * invSize
            val t = samplePeriodic(tight, 128, nx, ny)
            val micro = (random.nextFloat() - 0.5f) * 0.5f
            pixels[row + x] = packTonePixel(t * 0.55f + micro * 0.45f, palette, highlightMax, shadowMax, 40)
        }
    }
}

private fun packTonePixel(
    height: Float,
    palette: TextureTone,
    highlightMax: Float,
    shadowMax: Float,
    maxAlpha: Int,
): Int {
    val clamped = height.coerceIn(-1f, 1f)
    return if (clamped >= 0f) {
        val a = (clamped * highlightMax).roundToInt().coerceIn(0, maxAlpha)
        (a shl 24) or palette.highlight
    } else {
        val a = (-clamped * shadowMax).roundToInt().coerceIn(0, maxAlpha)
        (a shl 24) or palette.shadow
    }
}

/** Sparse, ultra-short translucent cellulose wisps for fine book paper. */
private fun drawFineBookFibers(
    canvas: Canvas,
    paint: Paint,
    random: Random,
    scale: Float,
    palette: TextureTone,
) {
    paint.style = Paint.Style.STROKE
    repeat(110) {
        val x = random.nextFloat() * TILE_SIZE
        val y = random.nextFloat() * TILE_SIZE
        val angle = random.nextFloat() * (2f * PI.toFloat())
        val len = 3.5f + random.nextFloat() * 6.5f
        val dx = (cos(angle.toDouble()) * len).toFloat()
        val dy = (sin(angle.toDouble()) * len).toFloat()
        val alpha = (6 + scale * 11).roundToInt()
        paint.color = tone(random, palette, alpha)
        paint.strokeWidth = 0.45f + random.nextFloat() * 0.35f
        drawWrappedCurve(canvas, paint, x, y, x + dx * 0.5f, y + dy * 0.5f, x + dx, y + dy)
    }
}

/** Long, graceful, curved mulberry/kozo silk fibers that define handmade rice paper (washi). */
private fun drawWashiSilkFibers(
    canvas: Canvas,
    paint: Paint,
    random: Random,
    scale: Float,
    palette: TextureTone,
    isDark: Boolean,
) {
    paint.style = Paint.Style.STROKE
    // Sweeping long translucent silk strands
    repeat(46) {
        val x = random.nextFloat() * TILE_SIZE
        val y = random.nextFloat() * TILE_SIZE
        val angle = random.nextFloat() * (2f * PI.toFloat())
        val len = 34f + random.nextFloat() * 68f
        val dx = (cos(angle.toDouble()) * len).toFloat()
        val dy = (sin(angle.toDouble()) * len).toFloat()
        val perpX = -dy * (random.nextFloat() - 0.5f) * 0.55f
        val perpY = dx * (random.nextFloat() - 0.5f) * 0.55f
        val isBrightSilk = random.nextFloat() < (if (isDark) 0.72f else 0.58f)
        val alpha = (14 + scale * 28).roundToInt().coerceIn(1, MAX_MARK_ALPHA)
        paint.color = (alpha shl 24) or if (isBrightSilk) palette.highlight else palette.shadow
        paint.strokeWidth = 0.7f + random.nextFloat() * 1.15f
        drawWrappedCurve(
            canvas,
            paint,
            x,
            y,
            x + dx * 0.5f + perpX,
            y + dy * 0.5f + perpY,
            x + dx,
            y + dy,
        )
    }
    // Shorter delicate secondary fibers
    repeat(65) {
        val x = random.nextFloat() * TILE_SIZE
        val y = random.nextFloat() * TILE_SIZE
        val angle = random.nextFloat() * (2f * PI.toFloat())
        val len = 12f + random.nextFloat() * 22f
        val dx = (cos(angle.toDouble()) * len).toFloat()
        val dy = (sin(angle.toDouble()) * len).toFloat()
        val alpha = (9 + scale * 16).roundToInt().coerceIn(1, MAX_MARK_ALPHA)
        paint.color = tone(random, palette, alpha)
        paint.strokeWidth = 0.5f + random.nextFloat() * 0.5f
        drawWrappedCurve(canvas, paint, x, y, x + dx * 0.5f + 2f, y + dy * 0.5f - 2f, x + dx, y + dy)
    }
}

/** Vertical chain-line watermarks spaced every 64px across laid paper ribs. */
private fun drawLaidChainWatermark(
    canvas: Canvas,
    paint: Paint,
    scale: Float,
    palette: TextureTone,
    isDark: Boolean,
) {
    paint.style = Paint.Style.STROKE
    val chainSpacing = 64
    var x = 32f
    while (x < TILE_SIZE) {
        paint.strokeWidth = 1.1f
        val hiAlpha = ((if (isDark) 20f else 24f) * scale).roundToInt().coerceIn(1, MAX_MARK_ALPHA)
        paint.color = (hiAlpha shl 24) or palette.highlight
        canvas.drawLine(x, 0f, x, TILE_SIZE.toFloat(), paint)

        paint.strokeWidth = 0.8f
        val shAlpha = ((if (isDark) 18f else 15f) * scale).roundToInt().coerceIn(1, MAX_MARK_ALPHA)
        paint.color = (shAlpha shl 24) or palette.shadow
        canvas.drawLine(x + 1.2f, 0f, x + 1.2f, TILE_SIZE.toFloat(), paint)
        x += chainSpacing
    }
}

/** Recycled mechanical wood-pulp shives, bark flecks, and ink-mist stipple for newsprint. */
private fun drawNewsprintShives(
    canvas: Canvas,
    paint: Paint,
    random: Random,
    scale: Float,
    palette: TextureTone,
    isDark: Boolean,
) {
    // Elongated dark wood-pulp shives aligned mostly with the web-press grain
    paint.style = Paint.Style.STROKE
    repeat(160) {
        val x = random.nextFloat() * TILE_SIZE
        val y = random.nextFloat() * TILE_SIZE
        val angle = (random.nextFloat() - 0.5f) * 0.45f
        val len = 2.5f + random.nextFloat() * 7.5f
        val dx = (cos(angle.toDouble()) * len).toFloat()
        val dy = (sin(angle.toDouble()) * len).toFloat()
        val alpha = ((if (isDark) 16f else 22f) + scale * 28f).roundToInt().coerceIn(1, MAX_MARK_ALPHA)
        paint.color = (alpha shl 24) or if (isDark) palette.highlight else palette.shadow
        paint.strokeWidth = 0.65f + random.nextFloat() * 0.65f
        drawWrappedCurve(canvas, paint, x, y, x + dx * 0.5f, y + dy * 0.5f, x + dx, y + dy)
    }
    // Scattered mechanical-pulp dark flecks & micro halftone ink dust
    paint.style = Paint.Style.FILL
    repeat(420) {
        val x = random.nextFloat() * TILE_SIZE
        val y = random.nextFloat() * TILE_SIZE
        val alpha = (10 + scale * 26).roundToInt().coerceIn(1, MAX_MARK_ALPHA)
        paint.color = tone(random, palette, alpha)
        val radius = if (it % 7 == 0) 0.95f + random.nextFloat() * 0.55f else 0.45f + random.nextFloat() * 0.4f
        canvas.drawCircle(x, y, radius, paint)
    }
}

/** Directional unbleached kraft streaks and dark organic lignin flecks. */
private fun drawKraftFibersAndFlecks(
    canvas: Canvas,
    paint: Paint,
    random: Random,
    scale: Float,
    palette: TextureTone,
    isDark: Boolean,
) {
    paint.style = Paint.Style.STROKE
    repeat(210) {
        val x = random.nextFloat() * TILE_SIZE
        val y = random.nextFloat() * TILE_SIZE
        val angle = (random.nextFloat() - 0.5f) * 0.28f
        val len = 8f + random.nextFloat() * 24f
        val dx = (cos(angle.toDouble()) * len).toFloat()
        val dy = (sin(angle.toDouble()) * len).toFloat()
        val alpha = (10 + scale * 24).roundToInt().coerceIn(1, MAX_MARK_ALPHA)
        paint.color = tone(random, palette, alpha)
        paint.strokeWidth = 0.6f + random.nextFloat() * 0.9f
        drawWrappedCurve(canvas, paint, x, y, x + dx * 0.5f, y + dy * 0.5f, x + dx, y + dy)
    }
    // Organic bark/lignin flecks
    paint.style = Paint.Style.FILL
    repeat(180) {
        val x = random.nextFloat() * TILE_SIZE
        val y = random.nextFloat() * TILE_SIZE
        val alpha = ((if (isDark) 18f else 22f) + scale * 24f).roundToInt().coerceIn(1, MAX_MARK_ALPHA)
        paint.color = (alpha shl 24) or if (isDark) palette.highlight else palette.shadow
        canvas.drawCircle(x, y, 0.55f + random.nextFloat() * 0.75f, paint)
    }
}

/** Subtle linen thread highlights along warp and weft. */
private fun drawLinenSlubs(
    canvas: Canvas,
    paint: Paint,
    random: Random,
    scale: Float,
    palette: TextureTone,
) {
    paint.style = Paint.Style.STROKE
    repeat(90) {
        val horizontal = random.nextBoolean()
        val x = random.nextFloat() * TILE_SIZE
        val y = random.nextFloat() * TILE_SIZE
        val len = 10f + random.nextFloat() * 22f
        val alpha = (8 + scale * 16).roundToInt().coerceIn(1, MAX_MARK_ALPHA)
        paint.color = tone(random, palette, alpha)
        paint.strokeWidth = 0.75f
        if (horizontal) {
            drawWrappedCurve(canvas, paint, x, y, x + len * 0.5f, y, x + len, y)
        } else {
            drawWrappedCurve(canvas, paint, x, y, x, y + len * 0.5f, x, y + len)
        }
    }
}

/** Soft antique foxing specks and delicate vellum wisps for parchment. */
private fun drawParchmentFoxing(
    canvas: Canvas,
    paint: Paint,
    random: Random,
    scale: Float,
    palette: TextureTone,
) {
    paint.style = Paint.Style.FILL
    repeat(85) {
        val x = random.nextFloat() * TILE_SIZE
        val y = random.nextFloat() * TILE_SIZE
        val alpha = (6 + scale * 16).roundToInt().coerceIn(1, MAX_MARK_ALPHA)
        paint.color = (alpha shl 24) or palette.shadow
        canvas.drawCircle(x, y, 0.7f + random.nextFloat() * 1.4f, paint)
    }
}

private fun drawRuled(
    canvas: Canvas,
    paint: Paint,
    scale: Float,
    palette: TextureTone,
) {
    paint.style = Paint.Style.STROKE
    paint.strokeWidth = 1.1f
    val alpha = (18 + scale * 38).roundToInt().coerceIn(1, MAX_MARK_ALPHA)
    paint.color = (alpha shl 24) or palette.shadow
    var y = 40f
    while (y < TILE_SIZE) {
        canvas.drawLine(0f, y, TILE_SIZE.toFloat(), y, paint)
        y += 40f
    }
}

private fun drawDotGrid(
    canvas: Canvas,
    paint: Paint,
    scale: Float,
    palette: TextureTone,
) {
    paint.style = Paint.Style.FILL
    val alpha = (20 + scale * 44).roundToInt().coerceIn(1, MAX_MARK_ALPHA)
    paint.color = (alpha shl 24) or palette.shadow
    var y = 18f
    while (y < TILE_SIZE) {
        var x = 18f
        while (x < TILE_SIZE) {
            canvas.drawCircle(x, y, 1.45f, paint)
            x += 36f
        }
        y += 36f
    }
}

/** Draws a quadratic curve wrapped across periodic tile boundaries so seams never appear. */
private fun drawWrappedCurve(
    canvas: Canvas,
    paint: Paint,
    x0: Float,
    y0: Float,
    cx: Float,
    cy: Float,
    x1: Float,
    y1: Float,
) {
    val tile = TILE_SIZE.toFloat()
    val minX = minOf(x0, cx, x1)
    val maxX = maxOf(x0, cx, x1)
    val minY = minOf(y0, cy, y1)
    val maxY = maxOf(y0, cy, y1)
    val dxRange =
        when {
            minX < 0f -> intArrayOf(0, 1)
            maxX > tile -> intArrayOf(0, -1)
            else -> intArrayOf(0)
        }
    val dyRange =
        when {
            minY < 0f -> intArrayOf(0, 1)
            maxY > tile -> intArrayOf(0, -1)
            else -> intArrayOf(0)
        }
    val path = Path()
    for (ox in dxRange) {
        val sx = ox * tile
        for (oy in dyRange) {
            val sy = oy * tile
            path.reset()
            path.moveTo(x0 + sx, y0 + sy)
            path.quadTo(cx + sx, cy + sy, x1 + sx, y1 + sy)
            canvas.drawPath(path, paint)
        }
    }
}

/** Periodic bilinear value noise over a square `[size x size]` lattice; wraps seamlessly at tile edges. */
private fun samplePeriodic(
    grid: FloatArray,
    size: Int,
    nx: Float,
    ny: Float,
): Float = samplePeriodicRect(grid, size, size, nx, ny)

/** Periodic bilinear value noise over a rectangular `[width x height]` lattice for anisotropic grain. */
private fun samplePeriodicRect(
    grid: FloatArray,
    width: Int,
    height: Int,
    nx: Float,
    ny: Float,
): Float {
    val fx = nx * width
    val fy = ny * height
    val x0 = fx.toInt().coerceIn(0, width - 1)
    val y0 = fy.toInt().coerceIn(0, height - 1)
    val x1 = (x0 + 1) % width
    val y1 = (y0 + 1) % height
    val tx = fx - x0
    val ty = fy - y0
    val sx = tx * tx * (3f - 2f * tx)
    val sy = ty * ty * (3f - 2f * ty)
    val row0 = y0 * width
    val row1 = y1 * width
    val top = grid[row0 + x0] + (grid[row0 + x1] - grid[row0 + x0]) * sx
    val bottom = grid[row1 + x0] + (grid[row1 + x1] - grid[row1 + x0]) * sx
    return top + (bottom - top) * sy
}

private fun tone(
    random: Random,
    palette: TextureTone,
    alpha: Int,
): Int {
    val channel = if (random.nextFloat() < palette.shadowBias) palette.shadow else palette.highlight
    return (alpha.coerceIn(1, MAX_MARK_ALPHA) shl 24) or channel
}

private const val CACHE_VERSION = "v2"
private const val TILE_SIZE = 512
private const val FINE_MID_GRID = 96
private const val FINE_TIGHT_GRID = 256
private const val COARSE_FINE_GRID = 256
private const val MAX_FINE_GRAIN_ALPHA = 54
private const val MAX_GRAIN_ALPHA = 76
private const val MAX_MARK_ALPHA = 72
private const val TEXTURE_URI_CACHE_SIZE = 16
private const val NORMAL_MAP_CACHE_SIZE = 16
private const val MAX_NORMAL_MAP_SIZE = 512
private const val PROCEDURAL_SOBEL_STRENGTH = 2.0f
private const val CUSTOM_SOBEL_STRENGTH = 1.6f
private const val TEXTURE_STRENGTH_STEPS = 10f
private const val TEXTURE_ALPHA_CURVE = 1.35f
