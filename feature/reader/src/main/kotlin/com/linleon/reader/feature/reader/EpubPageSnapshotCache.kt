package com.linleon.reader.feature.reader

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.os.Build
import android.util.LruCache
import android.view.View
import com.linleon.reader.model.LocatorData
import com.linleon.reader.model.ReaderSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Visual & position fingerprint used to verify whether a cached last-page snapshot
 * still matches the current reader theme, typography, orientation, and reading position.
 */
data class PageSnapshotSignature(
    val themeKey: String,
    val fontSizeBucket: Int,
    val fontFamily: String,
    val customFontId: String,
    val readingMode: String,
    val isLandscape: Boolean,
    val isDark: Boolean,
    val locatorHref: String,
    val locatorProgressionMilli: Int,
) {
    /**
     * Checks visual compatibility and position compatibility.
     * When [other] has an empty [locatorHref] (e.g., frame 0 before Room finishes loading progress),
     * visual + orientation compatibility alone is sufficient so the snapshot can render immediately.
     */
    fun matches(other: PageSnapshotSignature): Boolean {
        if (themeKey != other.themeKey) return false
        if (fontSizeBucket != other.fontSizeBucket) return false
        if (fontFamily != other.fontFamily) return false
        if (customFontId != other.customFontId) return false
        if (readingMode != other.readingMode) return false
        if (isLandscape != other.isLandscape) return false
        if (isDark != other.isDark) return false
        if (other.locatorHref.isEmpty() || locatorHref.isEmpty()) return true
        if (locatorHref != other.locatorHref) return false
        return abs(locatorProgressionMilli - other.locatorProgressionMilli) <= PROGRESSION_TOLERANCE_MILLI
    }

    fun encode(): String =
        buildString {
            append("themeKey=").append(themeKey).append('\n')
            append("fontSizeBucket=").append(fontSizeBucket).append('\n')
            append("fontFamily=").append(fontFamily.replace('\n', ' ')).append('\n')
            append("customFontId=").append(customFontId.replace('\n', ' ')).append('\n')
            append("readingMode=").append(readingMode).append('\n')
            append("isLandscape=").append(isLandscape).append('\n')
            append("isDark=").append(isDark).append('\n')
            append("locatorHref=").append(locatorHref.replace('\n', ' ')).append('\n')
            append("locatorProgressionMilli=").append(locatorProgressionMilli).append('\n')
        }

    companion object {
        private const val PROGRESSION_TOLERANCE_MILLI = 20

        fun from(
            settings: ReaderSettings,
            isDark: Boolean,
            isLandscape: Boolean,
            locator: LocatorData?,
        ): PageSnapshotSignature {
            val themeKey =
                listOf(
                    settings.themePreset.name,
                    settings.oledPureBlack.toString(),
                    settings.customBackgroundHex,
                    settings.customTextHex,
                    settings.lightBackgroundHex.orEmpty(),
                    settings.darkBackgroundHex.orEmpty(),
                    settings.backgroundTexture.name,
                    settings.activeCustomTextureId.orEmpty(),
                ).joinToString("|")
            val href = locator?.href?.substringBefore('#').orEmpty()
            val prog = ((locator?.progression ?: locator?.totalProgression ?: 0.0) * 1000.0).roundToInt()
            return PageSnapshotSignature(
                themeKey = themeKey,
                fontSizeBucket = (settings.sanitizedFontSizeScale * 100f).roundToInt(),
                fontFamily = settings.fontFamily,
                customFontId = settings.customFontId.orEmpty(),
                readingMode = settings.readingMode.name,
                isLandscape = isLandscape,
                isDark = isDark,
                locatorHref = href,
                locatorProgressionMilli = prog,
            )
        }

        fun decode(raw: String): PageSnapshotSignature? {
            val map = mutableMapOf<String, String>()
            raw.lineSequence().forEach { line ->
                val idx = line.indexOf('=')
                if (idx > 0) {
                    map[line.substring(0, idx)] = line.substring(idx + 1)
                }
            }
            val themeKey = map["themeKey"] ?: return null
            val fontSizeBucket = map["fontSizeBucket"]?.toIntOrNull() ?: return null
            val fontFamily = map["fontFamily"] ?: return null
            val customFontId = map["customFontId"].orEmpty()
            val readingMode = map["readingMode"] ?: return null
            val isLandscape = map["isLandscape"]?.toBooleanStrictOrNull() ?: return null
            val isDark = map["isDark"]?.toBooleanStrictOrNull() ?: return null
            val locatorHref = map["locatorHref"].orEmpty()
            val locatorProgressionMilli = map["locatorProgressionMilli"]?.toIntOrNull() ?: 0
            return PageSnapshotSignature(
                themeKey = themeKey,
                fontSizeBucket = fontSizeBucket,
                fontFamily = fontFamily,
                customFontId = customFontId,
                readingMode = readingMode,
                isLandscape = isLandscape,
                isDark = isDark,
                locatorHref = locatorHref,
                locatorProgressionMilli = locatorProgressionMilli,
            )
        }
    }
}

/**
 * Two-tier (in-memory LRU + disk WebP LRU) cache of the last rendered EPUB page per book.
 * Allows opening any recently read EPUB to show its real last page on frame 0 while
 * WebView finishes laying out underneath.
 */
class EpubPageSnapshotCache(
    private val context: Context,
) {
    private data class CachedEntry(
        val bitmap: Bitmap,
        val signature: PageSnapshotSignature,
    )

    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val memoryCache = LruCache<String, CachedEntry>(MAX_MEMORY_ENTRIES)
    private val diskDir: File
        get() = File(context.cacheDir, SNAPSHOT_DIR_NAME)

    /** Fast synchronous lookup for frame-0 Compose rendering. */
    fun getInMemory(
        bookId: String,
        expected: PageSnapshotSignature,
    ): Bitmap? {
        val entry = memoryCache.get(bookId) ?: return null
        if (entry.bitmap.isRecycled) {
            memoryCache.remove(bookId)
            return null
        }
        return if (entry.signature.matches(expected)) entry.bitmap else null
    }

    /** Checks memory LRU first, then decodes the disk WebP snapshot if its signature matches. */
    suspend fun load(
        bookId: String,
        expected: PageSnapshotSignature,
    ): Bitmap? {
        getInMemory(bookId, expected)?.let { return it }
        return withContext(Dispatchers.IO) {
            val baseName = safeKey(bookId)
            val metaFile = File(diskDir, "$baseName.meta")
            val imageFile = File(diskDir, "$baseName.webp")
            if (!metaFile.isFile || !imageFile.isFile) return@withContext null
            val savedSig =
                runCatching { PageSnapshotSignature.decode(metaFile.readText()) }.getOrNull()
                    ?: return@withContext null
            if (!savedSig.matches(expected)) return@withContext null
            val bitmap =
                runCatching { BitmapFactory.decodeFile(imageFile.absolutePath) }.getOrNull()
                    ?: return@withContext null
            val now = System.currentTimeMillis()
            runCatching { imageFile.setLastModified(now) }
            runCatching { metaFile.setLastModified(now) }
            memoryCache.put(bookId, CachedEntry(bitmap = bitmap, signature = savedSig))
            bitmap
        }
    }

    /** Captures a software bitmap of [view] on the main thread and persists it asynchronously. */
    fun captureAndSave(
        bookId: String,
        view: View,
        signature: PageSnapshotSignature,
    ) {
        val width = view.width
        val height = view.height
        if (width <= 0 || height <= 0) return
        val bitmap =
            runCatching {
                val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(bmp)
                view.draw(canvas)
                bmp
            }.getOrNull() ?: return
        saveAsync(bookId = bookId, bitmap = bitmap, signature = signature)
    }

    /** Stores [bitmap] in memory LRU immediately and writes lossy WebP + metadata on IO. */
    fun saveAsync(
        bookId: String,
        bitmap: Bitmap,
        signature: PageSnapshotSignature,
    ) {
        memoryCache.put(bookId, CachedEntry(bitmap = bitmap, signature = signature))
        ioScope.launch {
            runCatching {
                val dir = diskDir.apply { mkdirs() }
                val baseName = safeKey(bookId)
                val tmpImg = File(dir, ".$baseName.webp.tmp")
                val finalImg = File(dir, "$baseName.webp")
                val tmpMeta = File(dir, ".$baseName.meta.tmp")
                val finalMeta = File(dir, "$baseName.meta")

                val format =
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        Bitmap.CompressFormat.WEBP_LOSSY
                    } else {
                        @Suppress("DEPRECATION")
                        Bitmap.CompressFormat.WEBP
                    }
                FileOutputStream(tmpImg).use { out ->
                    bitmap.compress(format, WEBP_QUALITY, out)
                }
                tmpMeta.writeText(signature.encode())

                if (finalImg.exists()) finalImg.delete()
                if (!tmpImg.renameTo(finalImg)) {
                    tmpImg.copyTo(finalImg, overwrite = true)
                    tmpImg.delete()
                }
                if (finalMeta.exists()) finalMeta.delete()
                if (!tmpMeta.renameTo(finalMeta)) {
                    tmpMeta.copyTo(finalMeta, overwrite = true)
                    tmpMeta.delete()
                }
                enforceDiskLimit(dir)
            }
        }
    }

    /** Invalidates both memory and disk snapshots for [bookId]. */
    fun invalidate(bookId: String) {
        memoryCache.remove(bookId)
        ioScope.launch {
            runCatching {
                val baseName = safeKey(bookId)
                File(diskDir, "$baseName.webp").delete()
                File(diskDir, "$baseName.meta").delete()
            }
        }
    }

    /** Drops in-memory bitmaps on memory pressure while preserving disk snapshots. */
    fun trimMemory() {
        memoryCache.evictAll()
    }

    /** Returns total disk usage in bytes of all cached page snapshots. */
    fun diskUsageBytes(): Long {
        val dir = diskDir
        if (!dir.exists()) return 0L
        return dir.listFiles()?.filter(File::isFile)?.sumOf(File::length) ?: 0L
    }

    /** Clears all in-memory and disk page snapshots. */
    fun clearAll() {
        memoryCache.evictAll()
        val dir = diskDir
        if (dir.exists()) {
            dir.listFiles()?.forEach { runCatching { it.delete() } }
        }
    }

    private fun enforceDiskLimit(dir: File) {
        val files = dir.listFiles()?.filter(File::isFile).orEmpty()
        var totalBytes = files.sumOf(File::length)
        if (totalBytes <= MAX_DISK_BYTES) return
        val webps =
            files
                .filter { it.name.endsWith(".webp") }
                .sortedBy { it.lastModified() }
        for (webp in webps) {
            if (totalBytes <= TARGET_DISK_BYTES) break
            val meta = File(dir, webp.name.removeSuffix(".webp") + ".meta")
            totalBytes -= webp.length()
            runCatching { webp.delete() }
            if (meta.exists()) {
                totalBytes -= meta.length()
                runCatching { meta.delete() }
            }
        }
    }

    private fun safeKey(bookId: String): String =
        MessageDigest
            .getInstance("SHA-256")
            .digest(bookId.toByteArray(Charsets.UTF_8))
            .take(16)
            .joinToString("") { "%02x".format(it) }

    companion object {
        private const val SNAPSHOT_DIR_NAME = "page_snapshots"
        private const val MAX_MEMORY_ENTRIES = 4
        private const val WEBP_QUALITY = 82
        private const val MAX_DISK_BYTES = 25L * 1024L * 1024L
        private const val TARGET_DISK_BYTES = 20L * 1024L * 1024L
    }
}
