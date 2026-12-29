package com.linleon.reader.core.ui.theme

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import com.linleon.reader.model.CustomBackgroundTexture
import com.linleon.reader.model.CustomTextureProcessor
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Imports user-selected background texture images into private app storage and
 * automatically synthesizes the paired light and dark variants.
 */
object CustomTextureStore {
    private const val TEXTURES_DIR_NAME = "custom_textures"
    private const val MAX_IMAGE_EDGE_PX = 1024
    private const val JPEG_QUALITY = 88
    private val thumbnailCache = ConcurrentHashMap<String, Bitmap>()

    /** Imports [uri], generating both light and dark JPEGs under private storage. */
    fun importFromUri(
        context: Context,
        uri: Uri,
        fallbackName: String = "Custom",
    ): Result<CustomBackgroundTexture> =
        runCatching {
            val decoded =
                decodeSampledBitmap(context, uri, MAX_IMAGE_EDGE_PX)
                    ?: error("Could not decode image")
            val scaled = scaleDownIfNeeded(decoded, MAX_IMAGE_EDGE_PX)
            if (scaled !== decoded) decoded.recycle()

            val width = scaled.width
            val height = scaled.height
            val pixels = IntArray(width * height)
            scaled.getPixels(pixels, 0, width, 0, 0, width, height)

            val sourceIsLight = CustomTextureProcessor.isLightImage(pixels)
            val counterpartPixels = CustomTextureProcessor.generateCounterpartVariant(pixels, sourceIsLight)
            val counterpartBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            counterpartBitmap.setPixels(counterpartPixels, 0, width, 0, 0, width, height)

            val lightBitmap = if (sourceIsLight) scaled else counterpartBitmap
            val darkBitmap = if (sourceIsLight) counterpartBitmap else scaled

            val id = "tex_${UUID.randomUUID().toString().replace("-", "").take(12)}"
            val dir = File(context.filesDir, TEXTURES_DIR_NAME).apply { mkdirs() }
            val lightFile = File(dir, "${id}_light.jpg")
            val darkFile = File(dir, "${id}_dark.jpg")
            try {
                writeJpeg(lightBitmap, lightFile)
                writeJpeg(darkBitmap, darkFile)
            } finally {
                scaled.recycle()
                counterpartBitmap.recycle()
            }

            val name = resolveDisplayName(context, uri, fallbackName)
            CustomBackgroundTexture(
                id = id,
                name = name,
                lightFilePath = lightFile.absolutePath,
                darkFilePath = darkFile.absolutePath,
                tileRepeat = true,
            )
        }

    /** Deletes both generated image files for [texture] if present. */
    fun deleteFiles(texture: CustomBackgroundTexture) {
        evictPath(texture.lightFilePath)
        evictPath(texture.darkFilePath)
        runCatching { File(texture.lightFilePath).delete() }
        runCatching { File(texture.darkFilePath).delete() }
    }

    /** Returns an already-decoded thumbnail from RAM, or `null` if not yet warmed. */
    fun cachedThumbnail(
        path: String,
        maxSizePx: Int = 128,
    ): Bitmap? = thumbnailCache["$path@$maxSizePx"]?.takeIf { !it.isRecycled }

    /** Decodes and caches a small thumbnail bitmap from [path] for preview swatches. */
    fun loadThumbnail(
        path: String,
        maxSizePx: Int = 128,
    ): Bitmap? {
        val key = "$path@$maxSizePx"
        thumbnailCache[key]?.takeIf { !it.isRecycled }?.let { return it }
        val file = File(path)
        if (!file.exists()) return null
        val decoded =
            runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(path, bounds)
                val sample = computeSampleSize(bounds.outWidth, bounds.outHeight, maxSizePx)
                val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                BitmapFactory.decodeFile(path, opts)
            }.getOrNull()
        if (decoded != null) {
            thumbnailCache[key] = decoded
        }
        return decoded
    }

    private fun evictPath(path: String) {
        val prefix = "$path@"
        thumbnailCache.keys.removeIf { it.startsWith(prefix) }
    }

    private fun decodeSampledBitmap(
        context: Context,
        uri: Uri,
        maxEdgePx: Int,
    ): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, bounds)
        } ?: return null
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val sample = computeSampleSize(bounds.outWidth, bounds.outHeight, maxEdgePx)
        val opts =
            BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
        return context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, opts)
        }
    }

    private fun scaleDownIfNeeded(
        bitmap: Bitmap,
        maxEdgePx: Int,
    ): Bitmap {
        val maxDim = max(bitmap.width, bitmap.height)
        if (maxDim <= maxEdgePx) return bitmap
        val ratio = maxEdgePx.toFloat() / maxDim.toFloat()
        val targetW = (bitmap.width * ratio).roundToInt().coerceAtLeast(1)
        val targetH = (bitmap.height * ratio).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
    }

    private fun computeSampleSize(
        width: Int,
        height: Int,
        maxEdgePx: Int,
    ): Int {
        var sample = 1
        while (width / sample > maxEdgePx * 2 || height / sample > maxEdgePx * 2) {
            sample *= 2
        }
        return sample
    }

    private fun writeJpeg(
        bitmap: Bitmap,
        target: File,
    ) {
        target.outputStream().use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
        }
    }

    private fun resolveDisplayName(
        context: Context,
        uri: Uri,
        fallbackName: String,
    ): String {
        val raw =
            runCatching {
                context.contentResolver
                    .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                    ?.use { c ->
                        if (c.moveToFirst()) c.getString(0) else null
                    }
            }.getOrNull()
        val cleaned =
            raw
                ?.substringBeforeLast('.')
                ?.replace('_', ' ')
                ?.trim()
                ?.take(18)
        return if (cleaned.isNullOrBlank()) fallbackName else cleaned
    }
}
