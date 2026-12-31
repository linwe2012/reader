package com.linleon.reader.feature.library

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.linleon.reader.model.BookCoverStyle
import com.linleon.reader.model.BookCoverStyleCodec
import com.linleon.reader.model.CoverLightConfig
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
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
    val lightConfig: CoverLightConfig = CoverLightConfig.DEFAULT,
)

/** Immutable cached PBR texture bundle held in RAM for real-time AGSL shading and fallback display. */
internal class CachedPbrBundle(
    val albedo: Bitmap,
    val normal: Bitmap,
    val orm: Bitmap,
    val preview: Bitmap,
) {
    val previewImage: ImageBitmap = preview.asImageBitmap()
}

/**
 * Two-tier cache for rendered customizable book covers:
 * - Tier 1: bounded in-memory [LruCache] (16 MB) for O(1) Compose draw hits.
 * - Tier 2: bounded atomic PNG disk cache in `cacheDir/generated_covers/` (64 files, LRU eviction).
 *
 * Keys hash all metadata, colors, encoded [BookCoverStyle] fields, quantized dimensions, and
 * [RENDER_VERSION], so any edit automatically invalidates without manual purging.
 */
internal object GeneratedCoverCache {
    private const val RENDER_VERSION = 8
    private const val DISK_DIR_NAME = "generated_covers"
    private const val PBR_DISK_DIR_NAME = "generated_covers/pbr"
    private const val RECENT_KEYS_FILE = "recent_keys.txt"
    private const val MAX_RECENT_KEYS = 24
    private const val MAX_MEMORY_BYTES = 48 * 1024 * 1024
    private const val MAX_PBR_MEMORY_BYTES = 64 * 1024 * 1024
    internal const val MAX_DISK_FILES = 256
    internal const val MAX_PBR_DISK_SETS = 64
    private const val COMPACT_WIDTH_PX = 200
    private const val COMPACT_MIN_HEIGHT_PX = 220
    private const val COMPACT_MAX_HEIGHT_PX = 340
    private const val STANDARD_WIDTH_PX = 480
    private const val STANDARD_MIN_HEIGHT_PX = 520
    private const val STANDARD_MAX_HEIGHT_PX = 800
    private const val HIGH_RES_WIDTH_PX = 720
    private const val HIGH_RES_MIN_HEIGHT_PX = 780
    private const val HIGH_RES_MAX_HEIGHT_PX = 1200
    private const val MIN_TARGET_WIDTH_PX = 64
    private const val MIN_TARGET_HEIGHT_PX = 96
    private const val DEFAULT_ASPECT = 0.68f
    private const val PNG_QUALITY = 100
    private const val WEBP_QUALITY = 94
    private const val BYTES_PER_ARGB_PIXEL = 4
    private const val HASH_HEX_PREFIX_LEN = 32
    private const val LRU_TOUCH_INTERVAL_MS = 3_600_000L

    private val memoryCache =
        object : LruCache<String, ImageBitmap>(MAX_MEMORY_BYTES) {
            override fun sizeOf(
                key: String,
                value: ImageBitmap,
            ): Int = value.width * value.height * BYTES_PER_ARGB_PIXEL
        }

    private val pbrMemoryCache =
        object : LruCache<String, CachedPbrBundle>(MAX_PBR_MEMORY_BYTES) {
            override fun sizeOf(
                key: String,
                value: CachedPbrBundle,
            ): Int = value.albedo.width * value.albedo.height * BYTES_PER_ARGB_PIXEL * 4
        }

    private val diskLock = Any()
    private val recentKeys = ConcurrentHashMap.newKeySet<String>()
    private val recentKeysOrder = ArrayDeque<String>()
    private val recentWritesSinceFlush = AtomicInteger(0)

    fun recordRecentKey(
        context: Context,
        key: String,
    ) {
        if (key.isBlank()) return
        val shouldFlush =
            synchronized(recentKeysOrder) {
                recentKeysOrder.remove(key)
                recentKeysOrder.addFirst(key)
                while (recentKeysOrder.size > MAX_RECENT_KEYS) {
                    val dropped = recentKeysOrder.removeLast()
                    recentKeys.remove(dropped)
                }
                recentKeys.add(key) || recentWritesSinceFlush.incrementAndGet() >= 8
            }
        if (shouldFlush) {
            recentWritesSinceFlush.set(0)
            val snapshot = synchronized(recentKeysOrder) { recentKeysOrder.toList() }
            runCatching {
                val dir = cacheDir(context)
                if (!dir.exists()) dir.mkdirs()
                val target = File(dir, RECENT_KEYS_FILE)
                val tmp = File(dir, ".$RECENT_KEYS_FILE.tmp")
                tmp.writeText(snapshot.joinToString("\n"))
                if (!tmp.renameTo(target)) tmp.delete()
            }
        }
    }

    /** Loads recently displayed custom cover previews from disk into RAM during cold start. */
    fun prewarmRecent(
        context: Context,
        maxCount: Int = 16,
    ): Int {
        val file = File(cacheDir(context), RECENT_KEYS_FILE)
        if (!file.isFile) return 0
        val keys =
            runCatching { file.readLines() }
                .getOrDefault(emptyList())
                .asSequence()
                .map(String::trim)
                .filter(String::isNotEmpty)
                .distinct()
                .take(maxCount)
                .toList()
        if (keys.isEmpty()) return 0
        var warmed = 0
        for (key in keys) {
            if (getMemory(key) != null) {
                warmed++
                continue
            }
            if (getPbrPreviewDisk(context, key) != null || getDisk(context, key) != null) {
                warmed++
            }
        }
        return warmed
    }

    fun bucketSize(
        compact: Boolean,
        aspectRatio: Float = DEFAULT_ASPECT,
        highRes: Boolean = false,
    ): Pair<Int, Int> {
        val safeAspect = aspectRatio.coerceIn(0.45f, 1.15f)
        return when {
            highRes -> {
                val h =
                    (HIGH_RES_WIDTH_PX / safeAspect)
                        .roundToInt()
                        .coerceIn(HIGH_RES_MIN_HEIGHT_PX, HIGH_RES_MAX_HEIGHT_PX)
                HIGH_RES_WIDTH_PX to h
            }
            compact -> {
                val h = (COMPACT_WIDTH_PX / safeAspect).roundToInt().coerceIn(COMPACT_MIN_HEIGHT_PX, COMPACT_MAX_HEIGHT_PX)
                COMPACT_WIDTH_PX to h
            }
            else -> {
                val h =
                    (STANDARD_WIDTH_PX / safeAspect)
                        .roundToInt()
                        .coerceIn(STANDARD_MIN_HEIGHT_PX, STANDARD_MAX_HEIGHT_PX)
                STANDARD_WIDTH_PX to h
            }
        }
    }

    /** Returns pixel-matched dimensions clamped to renderer limits without upscaling past [maxDimPx]. */
    fun sizeForTarget(
        targetWidthPx: Int,
        targetHeightPx: Int,
        maxDimPx: Int = HIGH_RES_MAX_HEIGHT_PX,
    ): Pair<Int, Int> {
        val safeW = targetWidthPx.coerceAtLeast(1)
        val safeH = targetHeightPx.coerceAtLeast(1)
        val scale = (maxDimPx.toFloat() / maxOf(safeW, safeH).toFloat()).coerceAtMost(1f)
        val w = (safeW * scale).roundToInt().coerceIn(MIN_TARGET_WIDTH_PX, maxDimPx)
        val h = (safeH * scale).roundToInt().coerceIn(MIN_TARGET_HEIGHT_PX, maxDimPx)
        return w to h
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
                val lc = request.lightConfig.sanitized()
                append('|')
                    .append(
                        String.format(
                            Locale.US,
                            "%.2f,%.2f,%.2f,%.2f,%.2f",
                            lc.x,
                            lc.y,
                            lc.z,
                            lc.intensity,
                            lc.warmth,
                        ),
                    )
            }
        val digest = MessageDigest.getInstance("SHA-256").digest(payload.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { b -> String.format(Locale.US, "%02x", b) }.take(HASH_HEX_PREFIX_LEN)
    }

    fun getMemory(key: String): ImageBitmap? = memoryCache.get(key)

    fun getDisk(
        context: Context,
        key: String,
    ): ImageBitmap? {
        val dir = cacheDir(context)
        val webpFile = File(dir, "$key.webp")
        val file = if (webpFile.exists()) webpFile else File(dir, "$key.png")
        if (!file.exists()) return null
        // Reads are lock-free because writes use atomic temp-file rename; this lets all
        // visible covers decode in parallel instead of serializing behind diskLock.
        val decoded = runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull() ?: return null
        val now = System.currentTimeMillis()
        if (now - file.lastModified() > LRU_TOUCH_INTERVAL_MS) {
            runCatching { file.setLastModified(now) }
        }
        val image = decoded.asImageBitmap()
        memoryCache.put(key, image)
        return image
    }

    /** Fast single-file read of a cached PBR bundle's WebP preview (or legacy PNG preview). */
    fun getPbrPreviewDisk(
        context: Context,
        key: String,
    ): ImageBitmap? {
        getMemory(key)?.let { return it }
        val dir = pbrCacheDir(context)
        val webpFile = File(dir, "${key}_preview.webp")
        val file = if (webpFile.exists()) webpFile else File(dir, "${key}_preview.png")
        if (!file.exists()) return null
        val decoded = runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull() ?: return null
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

    fun persistDisk(
        context: Context,
        key: String,
        bitmap: Bitmap,
    ) {
        writeDisk(context, key, bitmap)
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

    fun getPbrMemory(key: String): CachedPbrBundle? = pbrMemoryCache.get(key)

    fun getPbrDisk(
        context: Context,
        key: String,
    ): CachedPbrBundle? {
        val dir = pbrCacheDir(context)
        val aFile = File(dir, "${key}_albedo.png")
        val nFile = File(dir, "${key}_normal.png")
        val oFile = File(dir, "${key}_orm.png")
        val pWebp = File(dir, "${key}_preview.webp")
        val pFile = if (pWebp.exists()) pWebp else File(dir, "${key}_preview.png")
        if (listOf(aFile, nFile, oFile, pFile).any { !it.exists() }) return null
        val loaded =
            runCatching {
                val albedo = BitmapFactory.decodeFile(aFile.absolutePath) ?: return@runCatching null
                val rawOpts = BitmapFactory.Options().apply { inPremultiplied = false }
                val normal = BitmapFactory.decodeFile(nFile.absolutePath, rawOpts) ?: return@runCatching null
                val orm = BitmapFactory.decodeFile(oFile.absolutePath) ?: return@runCatching null
                val preview = BitmapFactory.decodeFile(pFile.absolutePath) ?: return@runCatching null
                val now = System.currentTimeMillis()
                if (now - aFile.lastModified() > LRU_TOUCH_INTERVAL_MS) {
                    runCatching {
                        aFile.setLastModified(now)
                        nFile.setLastModified(now)
                        oFile.setLastModified(now)
                        pFile.setLastModified(now)
                    }
                }
                CachedPbrBundle(albedo, normal, orm, preview)
            }.getOrNull() ?: return null
        pbrMemoryCache.put(key, loaded)
        memoryCache.put(key, loaded.previewImage)
        return loaded
    }

    fun putPbr(
        context: Context,
        key: String,
        bitmaps: PbrCoverBitmaps,
        persistToDisk: Boolean = true,
    ): CachedPbrBundle {
        val bundle = CachedPbrBundle(bitmaps.albedo, bitmaps.normal, bitmaps.orm, bitmaps.preview)
        pbrMemoryCache.put(key, bundle)
        memoryCache.put(key, bundle.previewImage)
        if (persistToDisk) {
            persistPbrDisk(context, key, bundle)
        }
        return bundle
    }

    fun persistPbrDisk(
        context: Context,
        key: String,
        bundle: CachedPbrBundle,
    ) {
        synchronized(diskLock) {
            val dir = pbrCacheDir(context)
            if (!dir.exists()) dir.mkdirs()
            writePngAtomic(File(dir, "${key}_albedo.png"), bundle.albedo)
            writePngAtomic(File(dir, "${key}_normal.png"), bundle.normal)
            writePngAtomic(File(dir, "${key}_orm.png"), bundle.orm)
            writeWebpAtomic(File(dir, "${key}_preview.webp"), bundle.preview)
            File(dir, "${key}_preview.png").delete()
            trimPbrDiskLocked(dir)
        }
    }

    fun clearMemory() {
        memoryCache.evictAll()
        pbrMemoryCache.evictAll()
    }

    fun clearAll(context: Context) {
        memoryCache.evictAll()
        pbrMemoryCache.evictAll()
        synchronized(recentKeysOrder) {
            recentKeysOrder.clear()
            recentKeys.clear()
        }
        synchronized(diskLock) {
            cacheDir(context).listFiles()?.forEach { it.delete() }
            pbrCacheDir(context).listFiles()?.forEach { it.delete() }
        }
    }

    fun pbrDiskSetCount(context: Context): Int =
        synchronized(diskLock) {
            pbrCacheDir(context).listFiles { file -> file.isFile && file.name.endsWith("_albedo.png") }?.size ?: 0
        }

    fun diskFileCount(context: Context): Int =
        synchronized(diskLock) {
            cacheDir(context)
                .listFiles { file ->
                    file.isFile && (file.name.endsWith(".webp") || file.name.endsWith(".png"))
                }?.size ?: 0
        }

    private fun webpFormat(): Bitmap.CompressFormat =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Bitmap.CompressFormat.WEBP_LOSSY
        } else {
            @Suppress("DEPRECATION")
            Bitmap.CompressFormat.WEBP
        }

    private fun writeWebpAtomic(
        target: File,
        bitmap: Bitmap,
    ): Boolean {
        val tmp = File(target.parentFile, ".${target.name}.tmp")
        val ok =
            runCatching {
                FileOutputStream(tmp).use { out ->
                    bitmap.compress(webpFormat(), WEBP_QUALITY, out)
                }
                if (tmp.renameTo(target)) {
                    target.setLastModified(System.currentTimeMillis())
                    true
                } else {
                    tmp.delete()
                    false
                }
            }.getOrDefault(false)
        if (!ok) tmp.delete()
        return ok
    }

    private fun writePngAtomic(
        target: File,
        bitmap: Bitmap,
    ): Boolean {
        val tmp = File(target.parentFile, ".${target.name}.tmp")
        val ok =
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
        if (!ok) tmp.delete()
        return ok
    }

    private fun trimPbrDiskLocked(dir: File) {
        val anchors = dir.listFiles { file -> file.isFile && file.name.endsWith("_albedo.png") } ?: return
        if (anchors.size <= MAX_PBR_DISK_SETS) return
        val victims = anchors.sortedBy { it.lastModified() }.take(anchors.size - MAX_PBR_DISK_SETS)
        victims.forEach { anchor ->
            val key = anchor.name.removeSuffix("_albedo.png")
            File(dir, "${key}_albedo.png").delete()
            File(dir, "${key}_normal.png").delete()
            File(dir, "${key}_orm.png").delete()
            File(dir, "${key}_coat.png").delete()
            File(dir, "${key}_preview.webp").delete()
            File(dir, "${key}_preview.png").delete()
        }
    }

    private fun pbrCacheDir(context: Context): File = File(context.applicationContext.cacheDir, PBR_DISK_DIR_NAME)

    private fun writeDisk(
        context: Context,
        key: String,
        bitmap: Bitmap,
    ) {
        synchronized(diskLock) {
            val dir = cacheDir(context)
            if (!dir.exists()) dir.mkdirs()
            val target = File(dir, "$key.webp")
            val wrote = writeWebpAtomic(target, bitmap)
            if (!wrote) return
            File(dir, "$key.png").delete()
            trimDiskLocked(dir)
        }
    }

    private fun trimDiskLocked(dir: File) {
        val files =
            dir.listFiles { file ->
                file.isFile && (file.name.endsWith(".webp") || file.name.endsWith(".png"))
            } ?: return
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
