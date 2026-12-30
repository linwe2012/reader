package com.linleon.reader.feature.library.importer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.linleon.reader.model.BookFormat
import com.linleon.reader.model.BookId
import com.linleon.reader.model.ComicArchiveExtractor
import com.linleon.reader.model.MobiToEpubConverter
import com.linleon.reader.model.TextBookAnalyzer
import com.linleon.reader.model.TextEncodingDetector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.readium.adapter.pdfium.document.PdfiumDocumentFactory
import org.readium.r2.shared.publication.services.cover
import org.readium.r2.shared.util.Try
import org.readium.r2.shared.util.asset.AssetRetriever
import org.readium.r2.shared.util.http.DefaultHttpClient
import org.readium.r2.shared.util.toUrl
import org.readium.r2.streamer.PublicationOpener
import org.readium.r2.streamer.parser.DefaultPublicationParser
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

/** Extracted metadata and cached cover path for an imported publication. */
data class ExtractedBookMetadata(
    val title: String,
    val author: String,
    val coverPath: String?,
)

/** Extracts EPUB/PDF/CBZ/Kindle metadata and caches downsampled JPEG cover bitmaps off the main thread. */
class ReadiumMetadataExtractor(
    private val context: Context,
) {
    private val httpClient by lazy { DefaultHttpClient() }
    private val assetRetriever by lazy { AssetRetriever(context.contentResolver, httpClient) }
    private val publicationOpener by lazy {
        PublicationOpener(
            publicationParser =
                DefaultPublicationParser(
                    context = context,
                    httpClient = httpClient,
                    assetRetriever = assetRetriever,
                    pdfFactory = PdfiumDocumentFactory(context),
                ),
        )
    }

    suspend fun extract(
        bookId: BookId,
        uri: Uri,
        fallbackTitle: String,
        format: BookFormat,
        localFilePath: String? = null,
    ): ExtractedBookMetadata =
        withContext(Dispatchers.IO) {
            if (format.isPlainOrMarkdown) {
                return@withContext extractPlainOrMarkdown(uri, fallbackTitle, format, localFilePath)
            }
            if (format.isKindleFormat) {
                return@withContext extractKindleMetadata(bookId, uri, fallbackTitle, localFilePath)
            }
            if (format.isComic) {
                return@withContext extractCbzMetadata(bookId, uri, fallbackTitle, localFilePath)
            }
            if (format == BookFormat.EPUB) {
                val fastEpub = tryFastEpubExtraction(bookId, uri, fallbackTitle, localFilePath)
                if (fastEpub != null) return@withContext fastEpub
            }
            if (format == BookFormat.PDF) {
                return@withContext extractFastPdfMetadata(bookId, uri, fallbackTitle, localFilePath)
            }
            extractViaReadium(bookId, uri, fallbackTitle)
        }

    private fun extractPlainOrMarkdown(
        uri: Uri,
        fallbackTitle: String,
        format: BookFormat,
        localFilePath: String?,
    ): ExtractedBookMetadata {
        if (format == BookFormat.TXT) {
            // Always use the clean Unicode filename for TXT books so body encoding quirks
            // never corrupt the library title. Users can opt in to title suggestion inside the reader.
            return ExtractedBookMetadata(title = fallbackTitle, author = "", coverPath = null)
        }
        // Let the importer distinguish an unreadable document from a readable
        // one without a heading. Only the latter should publish a fallback title.
        val directFile = resolveReadableFile(uri, localFilePath)
        val stream =
            directFile?.inputStream() ?: context.contentResolver.openInputStream(uri)
                ?: throw java.io.IOException("Unable to open document")
        val decoded =
            stream.use { inp ->
                val buf = ByteArray(TEXT_SAMPLE_BYTES)
                val read = inp.read(buf)
                if (read > 0) TextEncodingDetector.decode(buf.copyOf(read)) else null
            }
        if (decoded == null || decoded.isBinary) {
            return ExtractedBookMetadata(title = fallbackTitle, author = "", coverPath = null)
        }
        val suggested =
            TextBookAnalyzer.suggestTitle(
                rawText = decoded.text,
                format = format,
                fallbackFileName = fallbackTitle,
                suggestTitleEnabled = true,
            )
        val safeTitle = if (TextEncodingDetector.looksGarbled(suggested)) fallbackTitle else suggested
        return ExtractedBookMetadata(title = safeTitle, author = "", coverPath = null)
    }

    private fun tryFastEpubExtraction(
        bookId: BookId,
        uri: Uri,
        fallbackTitle: String,
        localFilePath: String?,
    ): ExtractedBookMetadata? {
        val directFile = resolveReadableFile(uri, localFilePath) ?: return null
        val parsed = FastEpubMetadataParser.parse(directFile) ?: return null
        val safeTitle =
            parsed.title
                ?.takeIf { it.isNotBlank() && !TextEncodingDetector.looksGarbled(it) }
                ?: fallbackTitle
        val coverPath =
            parsed.coverBytes?.let { bytes ->
                saveDecodedOrRawCover(bookId, bytes, parsed.coverMimeType)
            }
        return ExtractedBookMetadata(
            title = safeTitle,
            author = parsed.author,
            coverPath = coverPath,
        )
    }

    private suspend fun extractViaReadium(
        bookId: BookId,
        uri: Uri,
        fallbackTitle: String,
    ): ExtractedBookMetadata {
        val absoluteUrl =
            uri.toUrl() as? org.readium.r2.shared.util.AbsoluteUrl
                ?: return ExtractedBookMetadata(fallbackTitle, "", null)

        val asset =
            when (val result = assetRetriever.retrieve(absoluteUrl)) {
                is Try.Success -> result.value
                is Try.Failure -> return ExtractedBookMetadata(fallbackTitle, "", null)
            }

        val publication =
            try {
                when (val openResult = publicationOpener.open(asset, allowUserInteraction = false)) {
                    is Try.Success -> openResult.value
                    is Try.Failure -> {
                        asset.close()
                        return ExtractedBookMetadata(fallbackTitle, "", null)
                    }
                }
            } catch (_: Exception) {
                asset.close()
                return ExtractedBookMetadata(fallbackTitle, "", null)
            }

        return try {
            val title = publication.metadata.title?.takeIf { it.isNotBlank() } ?: fallbackTitle
            val author =
                publication.metadata.authors
                    .mapNotNull { it.name.takeIf(String::isNotBlank) }
                    .joinToString(", ")
            val coverPath =
                runCatching {
                    val bitmap = publication.cover() ?: return@runCatching null
                    saveCoverBitmap(bookId, bitmap)
                }.getOrNull()
            ExtractedBookMetadata(
                title = title,
                author = author,
                coverPath = coverPath,
            )
        } finally {
            publication.close()
            asset.close()
        }
    }

    private fun extractKindleMetadata(
        bookId: BookId,
        uri: Uri,
        fallbackTitle: String,
        localFilePath: String?,
    ): ExtractedBookMetadata {
        val directFile = resolveReadableFile(uri, localFilePath)
        val tempFile =
            if (directFile != null) {
                null
            } else {
                copyUriToTempFile(uri) ?: return ExtractedBookMetadata(fallbackTitle, "", null)
            }
        return try {
            val source = directFile ?: tempFile ?: return ExtractedBookMetadata(fallbackTitle, "", null)
            val metadata =
                MobiToEpubConverter.extractMetadata(source).getOrNull()
                    ?: return ExtractedBookMetadata(fallbackTitle, "", null)
            val safeTitle =
                metadata.title
                    .takeIf { it.isNotBlank() && !TextEncodingDetector.looksGarbled(it) }
                    ?: fallbackTitle
            val coverPath =
                metadata.coverBytes?.let { bytes ->
                    saveDecodedOrRawCover(bookId, bytes, metadata.coverMimeType)
                }
            ExtractedBookMetadata(
                title = safeTitle,
                author = metadata.author.orEmpty(),
                coverPath = coverPath,
            )
        } finally {
            tempFile?.delete()
        }
    }

    private fun extractCbzMetadata(
        bookId: BookId,
        uri: Uri,
        fallbackTitle: String,
        localFilePath: String?,
    ): ExtractedBookMetadata {
        val localFile = resolveReadableFile(uri, localFilePath)
        var tempFile: File? = null
        val archiveFile =
            localFile ?: run {
                val created =
                    runCatching {
                        val file = File.createTempFile(CBZ_TEMP_PREFIX, CBZ_TEMP_SUFFIX, context.cacheDir)
                        val input = context.contentResolver.openInputStream(uri)
                        if (input == null) {
                            file.delete()
                            null
                        } else {
                            input.use { inp ->
                                FileOutputStream(file).use { out -> inp.copyTo(out) }
                            }
                            file
                        }
                    }.getOrNull()
                tempFile = created
                created
            }
        if (archiveFile == null) {
            return ExtractedBookMetadata(title = fallbackTitle, author = "", coverPath = null)
        }
        return try {
            val firstPage = ComicArchiveExtractor.listPages(archiveFile).getOrNull()?.firstOrNull()
            val coverPath =
                firstPage?.let { entryName ->
                    val bytes = ComicArchiveExtractor.readPageBytes(archiveFile, entryName).getOrNull()
                    val bitmap = bytes?.let(::decodeSampledCover)
                    if (bitmap != null) {
                        try {
                            saveCoverBitmap(bookId, bitmap)
                        } finally {
                            bitmap.recycle()
                        }
                    } else {
                        null
                    }
                }
            ExtractedBookMetadata(title = fallbackTitle, author = "", coverPath = coverPath)
        } finally {
            tempFile?.delete()
        }
    }

    private fun extractFastPdfMetadata(
        bookId: BookId,
        uri: Uri,
        fallbackTitle: String,
        localFilePath: String?,
    ): ExtractedBookMetadata {
        val coverPath =
            runCatching {
                val directFile = resolveReadableFile(uri, localFilePath)
                val pfd =
                    if (directFile != null) {
                        ParcelFileDescriptor.open(directFile, ParcelFileDescriptor.MODE_READ_ONLY)
                    } else {
                        context.contentResolver.openFileDescriptor(uri, "r")
                    } ?: return@runCatching null
                pfd.use { descriptor ->
                    PdfRenderer(descriptor).use { renderer ->
                        if (renderer.pageCount <= 0) return@use null
                        renderer.openPage(0).use { page ->
                            val pageW = page.width.coerceAtLeast(1)
                            val pageH = page.height.coerceAtLeast(1)
                            val scale = PDF_THUMB_MAX_DIM_PX.toFloat() / maxOf(pageW, pageH).toFloat()
                            val targetW = (pageW * scale).toInt().coerceAtLeast(1)
                            val targetH = (pageH * scale).toInt().coerceAtLeast(1)
                            val bitmap = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                            try {
                                Canvas(bitmap).drawColor(Color.WHITE)
                                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                saveCoverBitmap(bookId, bitmap, maxDimPx = PDF_THUMB_MAX_DIM_PX, lossless = true)
                            } finally {
                                bitmap.recycle()
                            }
                        }
                    }
                }
            }.getOrNull()
        return ExtractedBookMetadata(title = fallbackTitle, author = "", coverPath = coverPath)
    }

    private fun resolveReadableFile(
        uri: Uri,
        localFilePath: String?,
    ): File? {
        if (!localFilePath.isNullOrBlank()) {
            val candidate = File(localFilePath)
            if (candidate.isFile && candidate.canRead()) return candidate
        }
        if (uri.scheme == "file" && !uri.path.isNullOrBlank()) {
            val candidate = File(requireNotNull(uri.path))
            if (candidate.isFile && candidate.canRead()) return candidate
        }
        return null
    }

    private fun copyUriToTempFile(uri: Uri): File? =
        runCatching {
            val tempDir = File(context.cacheDir, MOBI_TEMP_DIR_NAME).apply { mkdirs() }
            val tempFile = File.createTempFile("mobi_meta_", ".tmp", tempDir)
            val input = context.contentResolver.openInputStream(uri)
            if (input == null) {
                tempFile.delete()
                return@runCatching null
            }
            input.use { stream ->
                tempFile.outputStream().use { out -> stream.copyTo(out) }
            }
            tempFile
        }.getOrNull()

    private fun saveDecodedOrRawCover(
        bookId: BookId,
        bytes: ByteArray,
        mimeType: String?,
    ): String {
        val bitmap = decodeSampledCover(bytes)
        if (bitmap != null) {
            return try {
                saveCoverBitmap(bookId, bitmap)
            } finally {
                bitmap.recycle()
            }
        }
        return saveCoverBytes(bookId, bytes, mimeType)
    }

    private fun saveCoverBytes(
        bookId: BookId,
        bytes: ByteArray,
        mimeType: String?,
    ): String {
        val extension =
            when (mimeType) {
                "image/png" -> "png"
                "image/gif" -> "gif"
                "image/webp" -> "webp"
                else -> "jpg"
            }
        val coversDir = File(context.filesDir, COVERS_DIR_NAME).apply { mkdirs() }
        return publishCoverBytes(coversDir, bookId, bytes, extension)
    }

    private fun decodeSampledCover(bytes: ByteArray): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sampleSize = 1
        while (bounds.outWidth / sampleSize > COVER_MAX_DIM_PX || bounds.outHeight / sampleSize > COVER_MAX_DIM_PX) {
            sampleSize *= 2
        }
        val options = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    }

    private fun saveCoverBitmap(
        bookId: BookId,
        bitmap: Bitmap,
        maxDimPx: Int = COVER_MAX_DIM_PX,
        lossless: Boolean = false,
    ): String {
        val scaled = scaleBitmapIfNeeded(bitmap, maxDimPx)
        val coversDir = File(context.filesDir, COVERS_DIR_NAME).apply { mkdirs() }
        val encoded = ByteArrayOutputStream()
        val format = if (lossless) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
        val quality = if (lossless) 100 else COVER_JPEG_QUALITY
        val extension = if (lossless) "png" else "jpg"
        val edgeAnalysis =
            try {
                check(scaled.compress(format, quality, encoded))
                com.linleon.reader.core.ui.components
                    .analyzeAndroidBitmapEdges(scaled)
            } finally {
                if (scaled !== bitmap) {
                    scaled.recycle()
                }
            }
        val savedPath = publishCoverBytes(coversDir, bookId, encoded.toByteArray(), extension)
        com.linleon.reader.core.ui.components.ImageEdgeAnalysisCache
            .put(savedPath, edgeAnalysis)
        return savedPath
    }

    /** Publishes immutable, content-addressed covers so stale refreshes cannot mutate a live path. */
    private fun publishCoverBytes(
        coversDir: File,
        bookId: BookId,
        bytes: ByteArray,
        extension: String,
    ): String {
        val digest =
            MessageDigest
                .getInstance("SHA-256")
                .digest(bytes)
                .joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
        val file = File(coversDir, "${bookId.value}-$digest.$extension")
        if (!file.isFile) {
            val temporary = File.createTempFile("cover_", ".tmp", coversDir)
            try {
                FileOutputStream(temporary).use { out ->
                    out.write(bytes)
                    out.fd.sync()
                }
                // A concurrent writer of the same digest has identical bytes. Rename keeps
                // readers from observing a partially written cache entry.
                if (!file.exists() && !temporary.renameTo(file) && !file.isFile) {
                    error("Unable to publish cover cache entry")
                }
            } finally {
                temporary.delete()
            }
        }
        return file.absolutePath
    }

    private fun scaleBitmapIfNeeded(
        bitmap: Bitmap,
        maxDimPx: Int = COVER_MAX_DIM_PX,
    ): Bitmap {
        val maxDim = maxOf(bitmap.width, bitmap.height)
        if (maxDim <= maxDimPx || maxDim <= 0) return bitmap
        val ratio = maxDimPx.toFloat() / maxDim.toFloat()
        val targetW = (bitmap.width * ratio).toInt().coerceAtLeast(1)
        val targetH = (bitmap.height * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
    }

    companion object {
        private const val COVERS_DIR_NAME = "covers"
        private const val MOBI_TEMP_DIR_NAME = "mobi_meta"
        private const val COVER_JPEG_QUALITY = 90
        private const val COVER_MAX_DIM_PX = 1080
        private const val PDF_THUMB_MAX_DIM_PX = 1280
        private const val CBZ_TEMP_PREFIX = "cbz_cover_"
        private const val CBZ_TEMP_SUFFIX = ".cbz"
        private const val TEXT_SAMPLE_BYTES = 8 * 1024
    }
}
