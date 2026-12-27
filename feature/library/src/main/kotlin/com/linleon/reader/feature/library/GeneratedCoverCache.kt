package com.linleon.reader.feature.library

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.linleon.reader.model.BookCoverStyle
import com.linleon.reader.model.BookCoverStyleCodec
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.Locale
import kotlin.math.roundToInt

/** Immutable parameters uniquely defining a rendered generated cover bitmap. */
internal data class CoverRenderRequest(
    val bookId: String,
    val title: String,
    val author: String,
    val formatLabel: String,
    val bgColorArgb: Int,
    val fgColorArgb: Int,
    val style: BookCoverStyle,
    val compact: Boolean,
    val widthPx: Int,
    val heightPx: Int,
    val densityBucket: Float,
)

/**
 * Two-tier cache for rendered customizable book covers:
 * - Tier 1: bounded in-memory [LruCache] (16 MB) for O(1) Compose draw hits.
 * - Tier 2: bounded atomic PNG disk cache in `cacheDir/generated_covers/` (64 files, LRU eviction).
 *
 * Keys hash all metadata, colors, encoded [BookCoverStyle] fields, quantized dimensions, and
 * [RENDER_VERSION], so any edit automatically invalidates without manual purging.
 */
internal object GeneratedCoverCache {
    private const val RENDER_VERSION = 1
    private const val DISK_DIR_NAME = "generated_covers"
    private const val MAX_MEMORY_BYTES = 16 * 1024 * 1024
    internal const val MAX_DISK_FILES = 64
    private const val COMPACT_WIDTH_PX = 200
    private const val COMPACT_MIN_HEIGHT_PX = 220
    private const val COMPACT_MAX_HEIGHT_PX = 340
    private const val STANDARD_WIDTH_PX = 480
    private const val STANDARD_MIN_HEIGHT_PX = 520
    private const val STANDARD_MAX_HEIGHT_PX = 800
    private const val DEFAULT_ASPECT = 0.68f
    private const val PNG_QUALITY = 100
    private const val BYTES_PER_ARGB_PIXEL = 4
    private const val HASH_HEX_PREFIX_LEN = 32

    private val memoryCache =
        object : LruCache<String, ImageBitmap>(MAX_MEMORY_BYTES) {
            override fun sizeOf(
                key: String,
                value: ImageBitmap,
            ): Int = value.width * value.height * BYTES_PER_ARGB_PIXEL
        }

    private val diskLock = Any()

    fun bucketSize(
        compact: Boolean,
        aspectRatio: Float = DEFAULT_ASPECT,
    ): Pair<Int, Int> {
        val safeAspect = aspectRatio.coerceIn(0.45f, 1.15f)
        return if (compact) {
            val h = (COMPACT_WIDTH_PX / safeAspect).roundToInt().coerceIn(COMPACT_MIN_HEIGHT_PX, COMPACT_MAX_HEIGHT_PX)
            COMPACT_WIDTH_PX to h
        } else {
            val h =
                (STANDARD_WIDTH_PX / safeAspect)
                    .roundToInt()
                    .coerceIn(STANDARD_MIN_HEIGHT_PX, STANDARD_MAX_HEIGHT_PX)
            STANDARD_WIDTH_PX to h
        }
    }

    fun densityBucket(density: Float): Float =
        when {
            density >= 2.5f -> 3f
            density >= 1.5f -> 2f
            else -> 1f
        }

    fun computeKey(request: CoverRenderRequest): String {
        val payload =
            buildString {
                append("v").append(RENDER_VERSION)
                append('|').append(request.bookId)
                append('|').append(request.title)
                append('|').append(request.author)
                append('|').append(request.formatLabel)
                append('|').append(String.format(Locale.US, "%08X", request.bgColorArgb))
                append('|').append(String.format(Locale.US, "%08X", request.fgColorArgb))
                append('|').append(BookCoverStyleCodec.encodeStyle(request.style))
                append('|').append(if (request.compact) '1' else '0')
                append('|').append("${request.widthPx}x${request.heightPx}")
                append('|').append(request.densityBucket)
            }
        val digest = MessageDigest.getInstance("SHA-256").digest(payload.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { b -> String.format(Locale.US, "%02x", b) }.take(HASH_HEX_PREFIX_LEN)
    }

    fun getMemory(key: String): ImageBitmap? = memoryCache.get(key)

    fun getDisk(
        context: Context,
        key: String,
    ): ImageBitmap? {
        val file = cacheFile(context, key)
        if (!file.exists()) return null
        val decoded =
            synchronized(diskLock) {
                if (!file.exists()) return null
                runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()?.also {
                    file.setLastModified(System.currentTimeMillis())
                }
            } ?: return null
        val image = decoded.asImageBitmap()
        memoryCache.put(key, image)
        return image
    }

    fun put(
        context: Context,
        key: String,
        bitmap: Bitmap,
        persistToDisk: Boolean = true,
    ): ImageBitmap {
        val image = bitmap.asImageBitmap()
        memoryCache.put(key, image)
        if (persistToDisk) {
            writeDisk(context, key, bitmap)
        }
        return image
    }

    fun putImage(
        context: Context,
        key: String,
        image: ImageBitmap,
        persistToDisk: Boolean = true,
    ) {
        memoryCache.put(key, image)
        if (persistToDisk) {
            runCatching { image.asAndroidBitmap() }.getOrNull()?.let { bmp ->
                writeDisk(context, key, bmp)
            }
        }
    }

    fun clearMemory() {
        memoryCache.evictAll()
    }

    fun clearAll(context: Context) {
        memoryCache.evictAll()
        synchronized(diskLock) {
            cacheDir(context).listFiles()?.forEach { it.delete() }
        }
    }

    fun diskFileCount(context: Context): Int =
        synchronized(diskLock) {
            cacheDir(context).listFiles { file -> file.isFile && file.name.endsWith(".png") }?.size ?: 0
        }

    private fun writeDisk(
        context: Context,
        key: String,
        bitmap: Bitmap,
    ) {
        synchronized(diskLock) {
            val dir = cacheDir(context)
            if (!dir.exists()) dir.mkdirs()
            val target = File(dir, "$key.png")
            val tmp = File(dir, ".$key.tmp")
            val wrote =
                runCatching {
                    FileOutputStream(tmp).use { out ->
                        bitmap.compress(Bitmap.CompressFormat.PNG, PNG_QUALITY, out)
                    }
                    if (tmp.renameTo(target)) {
                        target.setLastModified(System.currentTimeMillis())
                        true
                    } else {
                        tmp.delete()
                        false
                    }
                }.getOrDefault(false)
            if (!wrote) {
                tmp.delete()
                return
            }
            trimDiskLocked(dir)
        }
    }

    private fun trimDiskLocked(dir: File) {
        val files = dir.listFiles { file -> file.isFile && file.name.endsWith(".png") } ?: return
        if (files.size <= MAX_DISK_FILES) return
        val toRemove = files.size - MAX_DISK_FILES
        files
            .sortedBy { it.lastModified() }
            .take(toRemove)
            .forEach { it.delete() }
    }

    private fun cacheDir(context: Context): File = File(context.applicationContext.cacheDir, DISK_DIR_NAME)

    private fun cacheFile(
        context: Context,
        key: String,
    ): File = File(cacheDir(context), "$key.png")
}
