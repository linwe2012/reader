package com.linleon.reader.feature.library

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import com.linleon.reader.core.ui.components.ImageEdgeAnalysis
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

/**
 * Persistent lock-free-read disk cache for exact-pixel Library cover thumbnails and their
 * precomputed [ImageEdgeAnalysis] colors.
 *
 * - Reads are completely lock-free (writes use `.tmp` -> atomic `renameTo`), so all visible
 *   thumbnails decode in parallel on cold start without contending on a global mutex.
 * - Keys include source file length, last-modified timestamp, and snapped target dimensions,
 *   so any cover replacement or grid-size change invalidates automatically.
 */
internal object CoverThumbnailDiskCache {
    private const val DISK_DIR_NAME = "cover_thumbnails_v1"
    private const val KEY_VERSION = "v1"
    private const val HASH_HEX_PREFIX_LEN = 32
    private const val WEBP_QUALITY = 94
    internal const val MAX_DISK_FILES = 320
    private const val TRIM_INTERVAL_WRITES = 16
    private const val LRU_TOUCH_INTERVAL_MS = 3_600_000L
    private const val EDGE_MAGIC_BYTE: Byte = 0x45
    private const val EDGE_BYTES_LEN = 17
    private const val FLAG_UNIFORM_ALL = 1
    private const val FLAG_UNIFORM_VERTICAL = 2
    private const val FLAG_UNIFORM_HORIZONTAL = 4
    private const val FLAG_HAS_FILL = 8
    private const val FLAG_HAS_TOP = 16
    private const val FLAG_HAS_BOTTOM = 32
    private const val FLAG_HAS_LEFT = 64
    private const val FLAG_HAS_RIGHT = 128

    @Volatile
    private var initializedDir: File? = null
    private val writeLock = Any()
    private val writesSinceTrim = AtomicInteger(0)

    fun init(cacheDir: File) {
        initializedDir = cacheDir
    }

    fun computeKey(
        path: String,
        fileLength: Long,
        lastModifiedMs: Long,
        targetWidthPx: Int,
        targetHeightPx: Int,
    ): String {
        val payload = "$KEY_VERSION|$path|$fileLength|$lastModifiedMs|${targetWidthPx}x$targetHeightPx"
        val digest = MessageDigest.getInstance("SHA-256").digest(payload.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { b -> String.format(Locale.US, "%02x", b) }.take(HASH_HEX_PREFIX_LEN)
    }

    fun encodeEdgeAnalysis(analysis: ImageEdgeAnalysis): ByteArray {
        var flags = 0
        if (analysis.uniformAllEdges) flags = flags or FLAG_UNIFORM_ALL
        if (analysis.uniformVerticalEdges) flags = flags or FLAG_UNIFORM_VERTICAL
        if (analysis.uniformHorizontalEdges) flags = flags or FLAG_UNIFORM_HORIZONTAL
        if (analysis.fillColor != null) flags = flags or FLAG_HAS_FILL
        if (analysis.topColor != null) flags = flags or FLAG_HAS_TOP
        if (analysis.bottomColor != null) flags = flags or FLAG_HAS_BOTTOM
        if (analysis.leftColor != null) flags = flags or FLAG_HAS_LEFT
        if (analysis.rightColor != null) flags = flags or FLAG_HAS_RIGHT

        val out = ByteArray(EDGE_BYTES_LEN)
        out[0] = EDGE_MAGIC_BYTE
        out[1] = flags.toByte()
        writeRgb(out, 2, analysis.fillColor)
        writeRgb(out, 5, analysis.topColor)
        writeRgb(out, 8, analysis.bottomColor)
        writeRgb(out, 11, analysis.leftColor)
        writeRgb(out, 14, analysis.rightColor)
        return out
    }

    fun decodeEdgeAnalysis(bytes: ByteArray): ImageEdgeAnalysis? {
        if (bytes.size != EDGE_BYTES_LEN || bytes[0] != EDGE_MAGIC_BYTE) return null
        val flags = bytes[1].toInt() and 0xFF
        return ImageEdgeAnalysis(
            fillColor = if (flags and FLAG_HAS_FILL != 0) readRgb(bytes, 2) else null,
            topColor = if (flags and FLAG_HAS_TOP != 0) readRgb(bytes, 5) else null,
            bottomColor = if (flags and FLAG_HAS_BOTTOM != 0) readRgb(bytes, 8) else null,
            leftColor = if (flags and FLAG_HAS_LEFT != 0) readRgb(bytes, 11) else null,
            rightColor = if (flags and FLAG_HAS_RIGHT != 0) readRgb(bytes, 14) else null,
            uniformAllEdges = flags and FLAG_UNIFORM_ALL != 0,
            uniformVerticalEdges = flags and FLAG_UNIFORM_VERTICAL != 0,
            uniformHorizontalEdges = flags and FLAG_UNIFORM_HORIZONTAL != 0,
        )
    }

    fun read(
        path: String,
        targetWidthPx: Int,
        targetHeightPx: Int,
    ): Pair<ImageBitmap, ImageEdgeAnalysis?>? {
        val dir = initializedDir ?: return null
        val src = File(path)
        if (!src.isFile) return null
        val key = computeKey(path, src.length(), src.lastModified(), targetWidthPx, targetHeightPx)
        val imgFile = File(dir, "$key.webp")
        if (!imgFile.isFile) return null
        val decoded =
            runCatching {
                val opts =
                    BitmapFactory.Options().apply {
                        inPreferredConfig = Bitmap.Config.ARGB_8888
                    }
                BitmapFactory.decodeFile(imgFile.absolutePath, opts)
            }.getOrNull() ?: return null
        decoded.setHasMipMap(false)
        val now = System.currentTimeMillis()
        if (now - imgFile.lastModified() > LRU_TOUCH_INTERVAL_MS) {
            runCatching { imgFile.setLastModified(now) }
        }
        val edgeFile = File(dir, "$key.edge")
        val edge =
            if (edgeFile.isFile) {
                runCatching { decodeEdgeAnalysis(edgeFile.readBytes()) }.getOrNull()
            } else {
                null
            }
        return decoded.asImageBitmap() to edge
    }

    fun write(
        path: String,
        targetWidthPx: Int,
        targetHeightPx: Int,
        image: ImageBitmap,
        edge: ImageEdgeAnalysis,
    ) {
        val dir = initializedDir ?: return
        val src = File(path)
        if (!src.isFile) return
        val androidBitmap = runCatching { image.asAndroidBitmap() }.getOrNull() ?: return
        if (androidBitmap.isRecycled) return
        val key = computeKey(path, src.length(), src.lastModified(), targetWidthPx, targetHeightPx)
        val format =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Bitmap.CompressFormat.WEBP_LOSSY
            } else {
                @Suppress("DEPRECATION")
                Bitmap.CompressFormat.WEBP
            }
        val shouldTrim = writesSinceTrim.incrementAndGet() >= TRIM_INTERVAL_WRITES
        if (shouldTrim) writesSinceTrim.set(0)
        runCatching {
            if (!dir.exists()) dir.mkdirs()
            val imgTarget = File(dir, "$key.webp")
            val imgTmp = File(dir, ".$key.webp.tmp")
            val wroteImg =
                try {
                    FileOutputStream(imgTmp).use { out ->
                        androidBitmap.compress(format, WEBP_QUALITY, out)
                    }
                    imgTmp.renameTo(imgTarget)
                } finally {
                    if (imgTmp.exists()) imgTmp.delete()
                }
            if (!wroteImg) return@runCatching
            val edgeTarget = File(dir, "$key.edge")
            val edgeTmp = File(dir, ".$key.edge.tmp")
            try {
                FileOutputStream(edgeTmp).use { out ->
                    out.write(encodeEdgeAnalysis(edge))
                }
                edgeTmp.renameTo(edgeTarget)
            } finally {
                if (edgeTmp.exists()) edgeTmp.delete()
            }
            if (shouldTrim) {
                synchronized(writeLock) {
                    trimLocked(dir)
                }
            }
        }
    }

    fun clear(context: Context) {
        val dir = initializedDir ?: File(context.applicationContext.cacheDir, DISK_DIR_NAME)
        synchronized(writeLock) {
            dir.listFiles()?.forEach { it.delete() }
        }
    }

    private fun trimLocked(dir: File) {
        val images = dir.listFiles { file -> file.isFile && file.name.endsWith(".webp") } ?: return
        if (images.size <= MAX_DISK_FILES) return
        val victims = images.sortedBy { it.lastModified() }.take(images.size - MAX_DISK_FILES)
        victims.forEach { file ->
            val key = file.name.removeSuffix(".webp")
            file.delete()
            File(dir, "$key.edge").delete()
        }
    }

    private fun writeRgb(
        out: ByteArray,
        offset: Int,
        color: Color?,
    ) {
        if (color == null) return
        val argb = color.toArgb()
        out[offset] = ((argb shr 16) and 0xFF).toByte()
        out[offset + 1] = ((argb shr 8) and 0xFF).toByte()
        out[offset + 2] = (argb and 0xFF).toByte()
    }

    private fun readRgb(
        bytes: ByteArray,
        offset: Int,
    ): Color =
        Color(
            red = bytes[offset].toInt() and 0xFF,
            green = bytes[offset + 1].toInt() and 0xFF,
            blue = bytes[offset + 2].toInt() and 0xFF,
        )
}
