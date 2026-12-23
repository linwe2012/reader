package com.linleon.reader.feature.library.importer

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.net.toUri
import androidx.documentfile.provider.DocumentFile
import com.linleon.reader.model.Book
import com.linleon.reader.model.BookFormat
import com.linleon.reader.model.BookId
import com.linleon.reader.model.BookIdentity
import com.linleon.reader.model.BookImporter
import com.linleon.reader.model.BookRepository
import com.linleon.reader.model.BookSourceType
import com.linleon.reader.model.DownloadState
import com.linleon.reader.model.FolderScanConfig
import com.linleon.reader.model.FolderScanEvaluator
import com.linleon.reader.model.FolderScanPreview
import com.linleon.reader.model.ImportResult
import com.linleon.reader.model.ScanCandidate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Storage Access Framework importer that preserves source files and user overrides. */
class SafBookImporter(
    private val context: Context,
    private val bookRepository: BookRepository,
    private val metadataExtractor: ReadiumMetadataExtractor = ReadiumMetadataExtractor(context),
) : BookImporter {
    override suspend fun importDocumentUri(uriString: String): ImportResult =
        withContext(Dispatchers.IO) {
            val uri = uriString.toUri()
            takePersistableReadPermission(uri)
            val displayName = resolveDisplayName(uri)
            val mimeType = context.contentResolver.getType(uri)
            val format =
                BookFormat.fromMimeOrName(mimeType, displayName)
                    ?: return@withContext ImportResult(
                        skippedCount = 1,
                        errors = listOf("Unsupported file format"),
                    )
            val sizeBytes = resolveFileSize(uri)
            importSingleUri(uri, displayName, format, sizeBytes)
        }

    override suspend fun importFolderUri(treeUriString: String): ImportResult =
        importFolderWithConfig(
            FolderScanConfig(
                treeUri = treeUriString,
                displayName = treeUriString.toUri().lastPathSegment ?: "Folder",
            ),
        )

    override suspend fun previewFolderScan(config: FolderScanConfig): FolderScanPreview =
        withContext(Dispatchers.IO) {
            val treeUri = config.treeUri.toUri()
            takePersistableReadPermission(treeUri)
            val root =
                DocumentFile.fromTreeUri(context, treeUri)
                    ?: return@withContext FolderScanPreview(
                        candidates = emptyList(),
                        providerMayHideDotEntries = true,
                    )

            val candidates = mutableListOf<ScanCandidate>()
            walkTree(
                directory = root,
                relativePrefix = "",
                config = config,
                out = candidates,
            )
            FolderScanPreview(
                candidates = candidates.sortedBy { it.relativePath.lowercase() },
                providerMayHideDotEntries = treeUri.authority?.contains("documents") != false,
            )
        }

    override suspend fun importFolderWithConfig(config: FolderScanConfig): ImportResult =
        withContext(Dispatchers.IO) {
            val treeUri = config.treeUri.toUri()
            takePersistableReadPermission(treeUri)
            val preview = previewFolderScan(config)

            var imported = 0
            var updated = 0
            var skipped = 0
            val errors = mutableListOf<String>()

            for (candidate in preview.candidates) {
                val format = candidate.format
                if (!candidate.included || format == null) {
                    skipped += 1
                    continue
                }
                val result =
                    importSingleUri(
                        uri = candidate.uriString.toUri(),
                        displayName = candidate.fileName,
                        format = format,
                        sizeBytes = candidate.sizeBytes,
                    )
                imported += result.importedCount
                updated += result.updatedCount
                skipped += result.skippedCount
                errors += result.errors
            }
            ImportResult(
                importedCount = imported,
                updatedCount = updated,
                skippedCount = skipped,
                errors = errors,
            )
        }

    override suspend fun refreshBookMetadata(bookId: BookId): Boolean =
        withContext(Dispatchers.IO) {
            val existing = bookRepository.getBook(bookId) ?: return@withContext false
            if (existing.sourceType != BookSourceType.LOCAL_SAF) return@withContext true

            val uri = existing.sourceUri.toUri()
            val canRead =
                runCatching {
                    context.contentResolver.openInputStream(uri)?.use { true } ?: false
                }.getOrDefault(false)

            if (!canRead) {
                bookRepository.markAccessRevoked(bookId, true)
                return@withContext false
            }

            val extracted =
                metadataExtractor.extract(
                    bookId = bookId,
                    uri = uri,
                    fallbackTitle = existing.title,
                    format = existing.format,
                )
            bookRepository.upsertBookPreservingOverrides(
                existing.copy(
                    title = extracted.title,
                    author = extracted.author,
                    coverPath = extracted.coverPath ?: existing.coverPath,
                    accessRevoked = false,
                ),
            )
            true
        }

    private suspend fun importSingleUri(
        uri: Uri,
        displayName: String,
        format: BookFormat,
        sizeBytes: Long,
    ): ImportResult {
        val canonicalUri = uri.toString()
        val bookId = BookIdentity.generateId(BookSourceType.LOCAL_SAF, canonicalUri)
        val fallbackTitle =
            displayName
                .substringBeforeLast('.')
                .takeIf { it.isNotBlank() }
                ?: "Untitled Book"

        val extracted =
            metadataExtractor.extract(
                bookId = bookId,
                uri = uri,
                fallbackTitle = fallbackTitle,
                format = format,
            )
        val book =
            Book(
                id = bookId,
                sourceType = BookSourceType.LOCAL_SAF,
                sourceUri = canonicalUri,
                format = format,
                title = extracted.title,
                author = extracted.author,
                coverPath = extracted.coverPath,
                downloadState = DownloadState.LOCAL,
                downloadProgress = 1f,
                fileSizeBytes = sizeBytes,
                addedAtEpochMs = System.currentTimeMillis(),
                accessRevoked = false,
            )
        val isNew = bookRepository.upsertBookPreservingOverrides(book)
        return if (isNew) {
            ImportResult(importedCount = 1)
        } else {
            ImportResult(updatedCount = 1)
        }
    }

    private fun walkTree(
        directory: DocumentFile,
        relativePrefix: String,
        config: FolderScanConfig,
        out: MutableList<ScanCandidate>,
    ) {
        val children = directory.listFiles()
        for (child in children) {
            val name = child.name.orEmpty()
            if (name.isEmpty()) continue
            val relPath = if (relativePrefix.isEmpty()) name else "$relativePrefix/$name"
            if (child.isDirectory) {
                val isHiddenDir = name.startsWith('.')
                val isExcludedDir =
                    relPath in config.excludedPaths || "$relPath/" in config.excludedPaths
                if (config.includeSubfolders && !isExcludedDir && (!isHiddenDir || config.includeHiddenFolders)) {
                    walkTree(child, relPath, config, out)
                }
            } else if (child.isFile) {
                val evaluated =
                    FolderScanEvaluator.evaluateFile(
                        config = config,
                        relativePath = relPath,
                        fileName = name,
                        mimeType = child.type,
                        sizeBytes = child.length(),
                    )
                out += evaluated.copy(uriString = child.uri.toString())
            }
        }
    }

    private fun takePersistableReadPermission(uri: Uri) {
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        }
    }

    private fun resolveDisplayName(uri: Uri): String {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) return cursor.getString(idx).orEmpty()
            }
        }
        return uri.lastPathSegment.orEmpty()
    }

    private fun resolveFileSize(uri: Uri): Long {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (idx >= 0) return cursor.getLong(idx)
            }
        }
        return 0L
    }
}
