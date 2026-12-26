package com.linleon.reader.feature.library.importer

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import com.linleon.reader.model.BookFormat
import com.linleon.reader.model.BookId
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
import java.io.File
import java.io.FileOutputStream

/** Extracted metadata and cached cover path for an imported publication. */
data class ExtractedBookMetadata(
    val title: String,
    val author: String,
    val coverPath: String?,
)

/** Extracts EPUB/PDF metadata and caches cover bitmaps off the main thread via Readium. */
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
    ): ExtractedBookMetadata =
        withContext(Dispatchers.IO) {
            if (format.isPlainOrMarkdown) {
                if (format == BookFormat.TXT) {
                    // Always use the clean Unicode filename for TXT books so body encoding quirks
                    // never corrupt the library title. Users can opt in to title suggestion inside the reader.
                    return@withContext ExtractedBookMetadata(title = fallbackTitle, author = "", coverPath = null)
                }
                val decoded =
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.use { stream ->
                            val buf = ByteArray(TEXT_SAMPLE_BYTES)
                            val read = stream.read(buf)
                            if (read > 0) {
                                TextEncodingDetector.decode(buf.copyOf(read))
                            } else {
                                null
                            }
                        }
                    }.getOrNull()
                if (decoded == null || decoded.isBinary) {
                    return@withContext ExtractedBookMetadata(title = fallbackTitle, author = "", coverPath = null)
                }
                val suggested =
                    TextBookAnalyzer.suggestTitle(
                        rawText = decoded.text,
                        format = format,
                        fallbackFileName = fallbackTitle,
                        suggestTitleEnabled = true,
                    )
                val safeTitle =
                    if (TextEncodingDetector.looksGarbled(suggested)) fallbackTitle else suggested
                return@withContext ExtractedBookMetadata(title = safeTitle, author = "", coverPath = null)
            }
            if (format.isKindleFormat) {
                return@withContext extractKindleMetadata(bookId, uri, fallbackTitle)
            }
            val absoluteUrl =
                uri.toUrl() as? org.readium.r2.shared.util.AbsoluteUrl
                    ?: return@withContext ExtractedBookMetadata(fallbackTitle, "", null)

            val asset =
                when (val result = assetRetriever.retrieve(absoluteUrl)) {
                    is Try.Success -> result.value
                    is Try.Failure -> return@withContext ExtractedBookMetadata(fallbackTitle, "", null)
                }

            val publication =
                try {
                    when (val openResult = publicationOpener.open(asset, allowUserInteraction = false)) {
                        is Try.Success -> openResult.value
                        is Try.Failure -> {
                            asset.close()
                            return@withContext ExtractedBookMetadata(fallbackTitle, "", null)
                        }
                    }
                } catch (_: Exception) {
                    asset.close()
                    return@withContext ExtractedBookMetadata(fallbackTitle, "", null)
                }

            try {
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
    ): ExtractedBookMetadata {
        val directFile = uri.takeIf { it.scheme == "file" }?.path?.let(::File)?.takeIf(File::isFile)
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
                    saveCoverBytes(bookId, bytes, metadata.coverMimeType)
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
        val file = File(coversDir, "${bookId.value}.$extension")
        file.writeBytes(bytes)
        return file.absolutePath
    }

    private fun saveCoverBitmap(
        bookId: BookId,
        bitmap: Bitmap,
    ): String {
        val coversDir = File(context.filesDir, COVERS_DIR_NAME).apply { mkdirs() }
        val file = File(coversDir, "${bookId.value}.png")
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, COVER_QUALITY, out)
        }
        return file.absolutePath
    }

    companion object {
        private const val COVERS_DIR_NAME = "covers"
        private const val MOBI_TEMP_DIR_NAME = "mobi_meta"
        private const val COVER_QUALITY = 90
        private const val TEXT_SAMPLE_BYTES = 8 * 1024
    }
}
