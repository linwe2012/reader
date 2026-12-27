package com.linleon.reader.feature.library.importer

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.core.net.toUri
import com.linleon.reader.model.Book
import com.linleon.reader.model.BookFileDeleteResult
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
import com.linleon.reader.model.ScanBookChange
import com.linleon.reader.model.ScanCandidate
import com.linleon.reader.model.ScanLookupBook
import com.linleon.reader.model.ScanPhase
import com.linleon.reader.model.ScanProgress
import com.linleon.reader.model.TextEncodingDetector
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

private data class DiscoveredBookFile(
    val uri: Uri,
    val displayName: String,
    val format: BookFormat,
    val sizeBytes: Long,
    val localFilePath: String?,
)

private data class PendingHydration(
    val book: Book,
    val uri: Uri,
    val fallbackTitle: String,
)

/**
 * High-speed local book importer supporting:
 * 1. Format- & size-filtered SQLite MediaStore.Files queries (including primary-volume custom folders).
 * 2. Single-projection SAF directory traversal fallback for non-primary providers.
 * 3. Pre-loaded O(1) in-memory delta skipping against Room.
 * 4. Two-stage instant indexing followed by bounded parallel metadata/cover hydration.
 */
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
            importSingleUriFull(uri, displayName, format, sizeBytes, localFilePath = null)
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
            val rootDocId =
                runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull()
                    ?: return@withContext FolderScanPreview(
                        candidates = emptyList(),
                        providerMayHideDotEntries = true,
                    )

            val candidates = mutableListOf<ScanCandidate>()
            walkTreeFast(
                treeUri = treeUri,
                parentDocId = rootDocId,
                relativePrefix = "",
                config = config,
                out = candidates,
                onDiscovered = {},
            )
            FolderScanPreview(
                candidates = candidates.sortedBy { it.relativePath.lowercase() },
                providerMayHideDotEntries = treeUri.authority?.contains("documents") != false,
            )
        }

    override suspend fun importFolderWithConfig(config: FolderScanConfig): ImportResult = importFolderWithConfig(config) {}

    override suspend fun importFolderWithConfig(
        config: FolderScanConfig,
        onProgress: (ScanProgress) -> Unit,
    ): ImportResult =
        withContext(Dispatchers.IO) {
            val treeUri = config.treeUri.toUri()
            takePersistableReadPermission(treeUri)

            // Fast path: if All Files Access is granted and this folder is on primary external storage,
            // query MediaStore.Files with RELATIVE_PATH instead of recursive SAF IPC.
            val primaryRelPath =
                if (hasAllFilesAccess()) {
                    MediaStoreQueryBuilder.resolvePrimaryRelativePath(config.treeUri)
                } else {
                    null
                }
            if (primaryRelPath != null) {
                val fastRes =
                    scanMediaStore(
                        downloadsOnly = false,
                        config = config,
                        relativePathPrefix = primaryRelPath,
                        sourceName = config.displayName,
                        onProgress = onProgress,
                        requireCompleteQuery = true,
                    )
                if (fastRes.importedCount > 0 || fastRes.updatedCount > 0 || fastRes.skippedCount > 0) {
                    return@withContext fastRes
                }
            }

            onProgress(
                ScanProgress(
                    phase = ScanPhase.DISCOVERING,
                    sourceName = config.displayName,
                ),
            )
            val rootDocId =
                runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull()
                    ?: return@withContext ImportResult(errors = listOf("Unable to read the selected folder"))

            val candidates = mutableListOf<ScanCandidate>()
            val traversalErrors = mutableSetOf<String>()
            var lastReportedDiscovered = 0
            walkTreeFast(
                treeUri = treeUri,
                parentDocId = rootDocId,
                relativePrefix = "",
                config = config,
                out = candidates,
                onError = { traversalErrors += it },
                onDiscovered = { count ->
                    if (count - lastReportedDiscovered >= DISCOVERY_PROGRESS_STEP) {
                        lastReportedDiscovered = count
                        onProgress(
                            ScanProgress(
                                phase = ScanPhase.DISCOVERING,
                                sourceName = config.displayName,
                                discoveredCount = count,
                            ),
                        )
                    }
                },
            )
            currentCoroutineContext().ensureActive()

            val discovered = mutableListOf<DiscoveredBookFile>()
            var preSkipped = 0
            for (candidate in candidates) {
                val format = candidate.format
                if (!candidate.included || format == null) {
                    preSkipped += 1
                } else {
                    discovered +=
                        DiscoveredBookFile(
                            uri = candidate.uriString.toUri(),
                            displayName = candidate.fileName,
                            format = format,
                            sizeBytes = candidate.sizeBytes,
                            localFilePath = null,
                        )
                }
            }
            val result =
                processDiscoveredBatch(
                    files = discovered,
                    sourceName = config.displayName,
                    initialSkipped = preSkipped,
                    onProgress = onProgress,
                )
            result.copy(errors = (traversalErrors + result.errors).toList())
        }

    /**
     * Fast SQLite-backed MediaStore.Files query for device-wide, Downloads, or primary-folder discovery.
     * Pushes format, TXT size floor, relative path, and hidden/system exclusions directly into SQLite.
     */
    suspend fun scanMediaStore(
        downloadsOnly: Boolean,
        config: FolderScanConfig,
        relativePathPrefix: String? = if (downloadsOnly) "Download" else null,
        sourceName: String = if (downloadsOnly) "Downloads" else config.displayName,
        onProgress: (ScanProgress) -> Unit = {},
        requireCompleteQuery: Boolean = false,
    ): ImportResult =
        withContext(Dispatchers.IO) {
            onProgress(
                ScanProgress(
                    phase = ScanPhase.DISCOVERING,
                    sourceName = sourceName,
                ),
            )
            val querySpec =
                MediaStoreQueryBuilder.buildSelection(
                    config = config,
                    relativePathPrefix = relativePathPrefix,
                    nameColumn = MediaStore.Files.FileColumns.DISPLAY_NAME,
                    sizeColumn = MediaStore.Files.FileColumns.SIZE,
                    relativePathColumn = MediaStore.Files.FileColumns.RELATIVE_PATH,
                ) ?: return@withContext ImportResult()

            val collection =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL)
                } else {
                    MediaStore.Files.getContentUri("external")
                }
            val projection =
                arrayOf(
                    MediaStore.Files.FileColumns._ID,
                    MediaStore.Files.FileColumns.DISPLAY_NAME,
                    MediaStore.Files.FileColumns.MIME_TYPE,
                    MediaStore.Files.FileColumns.SIZE,
                    MediaStore.Files.FileColumns.DATA,
                    MediaStore.Files.FileColumns.RELATIVE_PATH,
                )

            val discovered = mutableListOf<DiscoveredBookFile>()
            var preSkipped = 0
            val errors = mutableListOf<String>()

            runCatching {
                context.contentResolver
                    .query(collection, projection, querySpec.selection, querySpec.selectionArgs, null)
                    ?.use { cursor ->
                        val totalRows = cursor.count
                        onProgress(
                            ScanProgress(
                                phase = ScanPhase.DISCOVERING,
                                sourceName = sourceName,
                                discoveredCount = totalRows,
                                totalCount = totalRows,
                            ),
                        )
                        val idIdx = cursor.getColumnIndex(MediaStore.Files.FileColumns._ID)
                        val nameIdx = cursor.getColumnIndex(MediaStore.Files.FileColumns.DISPLAY_NAME)
                        val mimeIdx = cursor.getColumnIndex(MediaStore.Files.FileColumns.MIME_TYPE)
                        val sizeIdx = cursor.getColumnIndex(MediaStore.Files.FileColumns.SIZE)
                        val dataIdx = cursor.getColumnIndex(MediaStore.Files.FileColumns.DATA)
                        val relIdx = cursor.getColumnIndex(MediaStore.Files.FileColumns.RELATIVE_PATH)

                        while (cursor.moveToNext()) {
                            currentCoroutineContext().ensureActive()
                            val id = if (idIdx >= 0) cursor.getLong(idIdx) else continue
                            val name = if (nameIdx >= 0) cursor.getString(nameIdx).orEmpty() else continue
                            if (name.isBlank()) continue
                            val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx) else null
                            val size = if (sizeIdx >= 0) cursor.getLong(sizeIdx) else 0L
                            val dataPath = if (dataIdx >= 0) cursor.getString(dataIdx) else null
                            val relDir = if (relIdx >= 0) cursor.getString(relIdx).orEmpty().trim('/') else ""
                            val relPath =
                                MediaStoreQueryBuilder.relativeBookPath(relDir, name, relativePathPrefix) ?: continue

                            val evaluated =
                                FolderScanEvaluator.evaluateFile(
                                    config = config,
                                    relativePath = relPath,
                                    fileName = name,
                                    mimeType = mime,
                                    sizeBytes = size,
                                )
                            val format = evaluated.format
                            if (!evaluated.included || format == null) {
                                preSkipped += 1
                                continue
                            }
                            val contentUri = ContentUris.withAppendedId(collection, id)
                            val usableLocalPath = dataPath?.takeIf { it.isNotBlank() }
                            discovered +=
                                DiscoveredBookFile(
                                    uri = contentUri,
                                    displayName = name,
                                    format = format,
                                    sizeBytes = size,
                                    localFilePath = usableLocalPath,
                                )
                        }
                    } ?: throw java.io.IOException("MediaStore returned no cursor")
            }.onFailure { err ->
                if (err is CancellationException) throw err
                errors += "MediaStore scan failed"
            }

            // The selected-folder caller can fall back to SAF without duplicating
            // writes if the provider failed after returning some rows.
            if (requireCompleteQuery && errors.isNotEmpty()) {
                return@withContext ImportResult(errors = errors)
            }

            // Fallback direct Downloads directory walk when MediaStore returned nothing and permission exists
            if (downloadsOnly && discovered.isEmpty() && hasAllFilesAccess()) {
                val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                if (downloadsDir.isDirectory && downloadsDir.canRead()) {
                    walkLocalDirectory(downloadsDir, "", config).forEach { file ->
                        currentCoroutineContext().ensureActive()
                        val relPath = file.relativeTo(downloadsDir).path.replace('\\', '/')
                        val evaluated = FolderScanEvaluator.evaluateFile(config, relPath, file.name, null, file.length())
                        val format = evaluated.format
                        if (evaluated.included && format != null) {
                            discovered +=
                                DiscoveredBookFile(
                                    uri = Uri.fromFile(file),
                                    displayName = file.name,
                                    format = format,
                                    sizeBytes = file.length(),
                                    localFilePath = file.absolutePath,
                                )
                        } else {
                            preSkipped += 1
                        }
                    }
                }
            }

            val batchResult =
                processDiscoveredBatch(
                    files = discovered,
                    sourceName = sourceName,
                    initialSkipped = preSkipped,
                    onProgress = onProgress,
                )
            batchResult.copy(errors = errors + batchResult.errors)
        }

    /**
     * Two-stage import pipeline:
     * Stage 1: O(1) delta skip against pre-loaded Room snapshot + batched lightweight book upsert.
     * Stage 2: Bounded parallel metadata & cover extraction with per-file timeout and batched Room writes.
     */
    private suspend fun processDiscoveredBatch(
        files: List<DiscoveredBookFile>,
        sourceName: String,
        initialSkipped: Int,
        onProgress: (ScanProgress) -> Unit,
    ): ImportResult {
        if (files.isEmpty()) {
            return ImportResult(skippedCount = initialSkipped)
        }
        // A failed database read must not be interpreted as an empty library.
        val existingBooks = bookRepository.getScanLookupBooks()
        val existingById = existingBooks.associateBy { it.id }
        val primaryRoot = Environment.getExternalStorageDirectory().absolutePath
        // Only exact physical paths may bridge different provider URIs. Ambiguous
        // paths are deliberately not matched to either existing record.
        val existingByLocalPath =
            ScanFileIdentity.uniquePaths(
                existingBooks
                    .filter { it.sourceType == BookSourceType.LOCAL_SAF }
                    .flatMap { book ->
                        listOfNotNull(
                            ScanFileIdentity.absolutePath(book.localFilePath),
                            physicalPath(book.sourceUri.toUri(), primaryRoot),
                        ).distinct().map { it to book }
                    },
            )
        val seenUris = mutableSetOf<String>()
        val seenPaths = mutableSetOf<String>()

        var imported = 0
        var updated = 0
        var skipped = initialSkipped
        val stage1Batch = ArrayList<ScanBookChange>(INDEX_BATCH_SIZE)
        val pendingHydration = mutableListOf<PendingHydration>()
        val total = files.size
        val nowMs = System.currentTimeMillis()

        suspend fun flushStage1Batch() {
            if (stage1Batch.isEmpty()) return
            val (batchImported, batchUpdated) = bookRepository.upsertScannedBooks(stage1Batch)
            imported += batchImported
            updated += batchUpdated
            skipped += stage1Batch.size - batchImported - batchUpdated
            stage1Batch.clear()
        }

        // Stage 1: Fast delta check + batched Room indexing
        for ((index, item) in files.withIndex()) {
            currentCoroutineContext().ensureActive()
            val canonicalUri = item.uri.toString()
            val canonicalBookId = BookIdentity.generateId(BookSourceType.LOCAL_SAF, canonicalUri)
            val filePath =
                ScanFileIdentity.absolutePath(item.localFilePath) ?: physicalPath(item.uri, primaryRoot)
            if (!seenUris.add(canonicalUri) || (filePath != null && !seenPaths.add(filePath))) {
                skipped += 1
                continue
            }
            val matchedExisting =
                ScanFileIdentity.find(canonicalBookId, filePath, existingById, existingByLocalPath)
            val readableLocalPath =
                if (matchedExisting?.localFilePath != null && isUnchangedExistingBook(matchedExisting, item.sizeBytes)) {
                    null
                } else {
                    item.localFilePath?.takeIf { File(it).canRead() }
                }

            if (isUnchangedExistingBook(matchedExisting, item.sizeBytes)) {
                // If an existing SAF-imported book now has a direct localFilePath, attach it without duplicating.
                if (matchedExisting != null && matchedExisting.localFilePath == null && readableLocalPath != null) {
                    stage1Batch += ScanBookChange(matchedExisting.toBook().copy(localFilePath = readableLocalPath), matchedExisting)
                } else {
                    skipped += 1
                }
            } else {
                val targetId = matchedExisting?.id ?: canonicalBookId
                val targetSourceUri = matchedExisting?.sourceUri ?: canonicalUri
                val fallbackTitle =
                    item.displayName
                        .substringBeforeLast('.')
                        .takeIf { it.isNotBlank() }
                        ?: "Untitled Book"
                val book =
                    Book(
                        id = targetId,
                        sourceType = BookSourceType.LOCAL_SAF,
                        sourceUri = targetSourceUri,
                        localFilePath = readableLocalPath ?: matchedExisting?.localFilePath,
                        format = item.format,
                        title = matchedExisting?.title?.takeIf { !TextEncodingDetector.looksGarbled(it) } ?: fallbackTitle,
                        author = matchedExisting?.author.orEmpty(),
                        coverPath = matchedExisting?.coverPath,
                        downloadState = DownloadState.LOCAL,
                        downloadProgress = 1f,
                        fileSizeBytes = item.sizeBytes,
                        addedAtEpochMs = matchedExisting?.addedAtEpochMs ?: nowMs,
                        accessRevoked = false,
                    )
                stage1Batch += ScanBookChange(book, matchedExisting)
                val needsHydration =
                    item.format != BookFormat.TXT &&
                        (
                            matchedExisting == null ||
                                matchedExisting.coverPath == null ||
                                matchedExisting.fileSizeBytes != item.sizeBytes ||
                                TextEncodingDetector.looksGarbled(matchedExisting.title)
                        )
                if (needsHydration) {
                    pendingHydration += PendingHydration(book = book, uri = item.uri, fallbackTitle = fallbackTitle)
                }
            }

            if (stage1Batch.size >= INDEX_BATCH_SIZE) {
                flushStage1Batch()
            }

            val processed = index + 1
            if (processed == total || processed % INDEX_PROGRESS_STEP == 0) {
                if (processed == total) flushStage1Batch()
                onProgress(
                    ScanProgress(
                        phase = ScanPhase.IMPORTING,
                        sourceName = sourceName,
                        discoveredCount = total,
                        processedCount = processed,
                        totalCount = total,
                        importedCount = imported,
                        updatedCount = updated,
                        skippedCount = skipped,
                        currentFileName = item.displayName,
                    ),
                )
            }
        }
        flushStage1Batch()

        // Stage 2: Bounded parallel metadata & cover hydration
        val hydrationFailures =
            if (pendingHydration.isNotEmpty()) {
                hydratePendingBooks(
                    pending = pendingHydration,
                    sourceName = sourceName,
                    importedCount = imported,
                    updatedCount = updated,
                    skippedCount = skipped,
                    onProgress = onProgress,
                )
            } else {
                0
            }

        return ImportResult(
            importedCount = imported,
            updatedCount = updated,
            skippedCount = skipped,
            errors =
                if (hydrationFailures > 0) {
                    listOf("Metadata could not be read for $hydrationFailures books")
                } else {
                    emptyList()
                },
        )
    }

    private fun physicalPath(
        uri: Uri,
        primaryRoot: String,
    ): String? =
        when {
            uri.scheme == "file" -> ScanFileIdentity.absolutePath(uri.path)
            uri.scheme == "content" && uri.authority == "com.android.externalstorage.documents" -> {
                val documentId = runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull()
                ScanFileIdentity.externalDocumentPath(documentId, primaryRoot)
            }
            else -> null
        }

    private suspend fun hydratePendingBooks(
        pending: List<PendingHydration>,
        sourceName: String,
        importedCount: Int,
        updatedCount: Int,
        skippedCount: Int,
        onProgress: (ScanProgress) -> Unit,
    ) = coroutineScope {
        val totalHydrate = pending.size
        val completed = AtomicInteger(0)
        val failures = AtomicInteger(0)
        val nextTask = AtomicInteger(0)
        val flushLock = Any()
        val pendingWrites = mutableListOf<ScanBookChange>()

        onProgress(
            ScanProgress(
                phase = ScanPhase.HYDRATING,
                sourceName = sourceName,
                discoveredCount = totalHydrate,
                processedCount = 0,
                totalCount = totalHydrate,
                importedCount = importedCount,
                updatedCount = updatedCount,
                skippedCount = skippedCount,
                currentFileName = pending.first().fallbackTitle,
            ),
        )

        List(minOf(HYDRATION_CONCURRENCY, pending.size)) {
            async(Dispatchers.IO) {
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val task = pending.getOrNull(nextTask.getAndIncrement()) ?: break
                    var hydratedBook: Book? = null
                    runCatching {
                        val extracted =
                            withTimeoutOrNull(HYDRATION_ITEM_TIMEOUT_MS) {
                                metadataExtractor.extract(
                                    bookId = task.book.id,
                                    uri = task.uri,
                                    fallbackTitle = task.fallbackTitle,
                                    format = task.book.format,
                                    localFilePath = task.book.localFilePath,
                                )
                            }
                        if (extracted != null) {
                            hydratedBook =
                                task.book.copy(
                                    title = extracted.title,
                                    author = extracted.author,
                                    coverPath = extracted.coverPath ?: task.book.coverPath,
                                )
                        } else {
                            failures.incrementAndGet()
                        }
                    }.onFailure { err ->
                        if (err is CancellationException) throw err
                        failures.incrementAndGet()
                    }
                    val batchToFlush: List<ScanBookChange>? =
                        hydratedBook?.let { updatedBook ->
                            synchronized(flushLock) {
                                pendingWrites += ScanBookChange(updatedBook, ScanLookupBook.fromBook(task.book))
                                if (pendingWrites.size >= HYDRATION_BATCH_SIZE) {
                                    pendingWrites.toList().also { pendingWrites.clear() }
                                } else {
                                    null
                                }
                            }
                        }
                    if (!batchToFlush.isNullOrEmpty()) {
                        bookRepository.upsertScannedBooks(batchToFlush)
                    }
                    val done = completed.incrementAndGet()
                    if (done == totalHydrate || done % HYDRATION_PROGRESS_STEP == 0) {
                        onProgress(
                            ScanProgress(
                                phase = ScanPhase.HYDRATING,
                                sourceName = sourceName,
                                discoveredCount = totalHydrate,
                                processedCount = done,
                                totalCount = totalHydrate,
                                importedCount = importedCount,
                                updatedCount = updatedCount,
                                skippedCount = skippedCount,
                                currentFileName = task.fallbackTitle,
                            ),
                        )
                    }
                }
            }
        }.awaitAll()

        val remaining = synchronized(flushLock) { pendingWrites.toList().also { pendingWrites.clear() } }
        if (remaining.isNotEmpty()) {
            bookRepository.upsertScannedBooks(remaining)
        }
        failures.get()
    }

    private fun isUnchangedExistingBook(
        existing: ScanLookupBook?,
        sizeBytes: Long,
    ): Boolean =
        existing != null &&
            !existing.accessRevoked &&
            existing.fileSizeBytes == sizeBytes &&
            !TextEncodingDetector.looksGarbled(existing.title)

    override suspend fun refreshBookMetadata(bookId: BookId): Boolean =
        withContext(Dispatchers.IO) {
            val existing = bookRepository.getBook(bookId) ?: return@withContext false
            if (existing.sourceType != BookSourceType.LOCAL_SAF) return@withContext true

            val uri = existing.sourceUri.toUri()
            val canRead =
                existing.localFilePath?.let { File(it).canRead() } == true ||
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.use { true } ?: false
                    }.getOrDefault(false)

            if (!canRead) {
                bookRepository.markAccessRevoked(bookId, true)
                return@withContext false
            }

            val fallbackTitle =
                resolveDisplayName(uri)
                    .substringBeforeLast('.')
                    .takeIf { it.isNotBlank() && !TextEncodingDetector.looksGarbled(it) }
                    ?: existing.title
            val extracted =
                metadataExtractor.extract(
                    bookId = bookId,
                    uri = uri,
                    fallbackTitle = fallbackTitle,
                    format = existing.format,
                    localFilePath = existing.localFilePath,
                )
            persistRefreshedBookMetadata(bookRepository, existing, extracted)
        }

    /** Persists extracted publisher metadata only while its source snapshot is still current. */
    internal suspend fun persistRefreshedBookMetadata(
        repository: BookRepository,
        expected: Book,
        extracted: ExtractedBookMetadata,
    ): Boolean {
        val refreshed =
            expected.copy(
                title = extracted.title,
                author = extracted.author,
                coverPath = extracted.coverPath ?: expected.coverPath,
                accessRevoked = false,
            )
        val (imported, updated) =
            repository.upsertScannedBooks(
                listOf(ScanBookChange(refreshed, ScanLookupBook.fromBook(expected))),
            )
        return imported + updated > 0
    }

    override suspend fun deleteBookFile(book: Book): BookFileDeleteResult =
        withContext(Dispatchers.IO) {
            val localPath = book.localFilePath?.takeIf { it.isNotBlank() }
            val (localAttempted, localDeleted, localFailed) = deleteLocalFile(localPath)

            val uri = book.sourceUri.takeIf { it.isNotBlank() }?.let { runCatching { it.toUri() }.getOrNull() }
            val (uriAttempted, uriDeleted, uriFailed) =
                if (uri != null) {
                    deleteSourceUri(uri = uri, localPath = localPath, alreadyDeleted = localDeleted)
                } else {
                    DeleteAttempt(attempted = false, deleted = false, failed = false)
                }

            val deleted = localDeleted || uriDeleted
            val failed = localFailed || uriFailed
            val attempted = localAttempted || uriAttempted
            val result =
                when {
                    deleted -> BookFileDeleteResult.DELETED
                    failed -> BookFileDeleteResult.FAILED
                    !attempted -> BookFileDeleteResult.NOT_FOUND
                    else -> BookFileDeleteResult.NOT_FOUND
                }
            if (result != BookFileDeleteResult.FAILED) {
                deleteInternalCoverFile(book.coverPath)
            }
            result
        }

    private fun deleteLocalFile(path: String?): DeleteAttempt {
        if (path == null) return DeleteAttempt(attempted = false, deleted = false, failed = false)
        val file = File(path)
        if (!file.exists()) return DeleteAttempt(attempted = false, deleted = false, failed = false)
        val ok = runCatching { file.delete() && !file.exists() }.getOrDefault(false)
        return DeleteAttempt(attempted = true, deleted = ok, failed = !ok)
    }

    private fun deleteSourceUri(
        uri: Uri,
        localPath: String?,
        alreadyDeleted: Boolean,
    ): DeleteAttempt =
        when (uri.scheme) {
            "file" -> deleteFileSchemeUri(uri, localPath)
            "content" -> deleteContentSchemeUri(uri, alreadyDeleted)
            else -> DeleteAttempt(attempted = false, deleted = false, failed = false)
        }

    private fun deleteFileSchemeUri(
        uri: Uri,
        localPath: String?,
    ): DeleteAttempt {
        val path = uri.path?.takeIf { it != localPath } ?: return DeleteAttempt(false, false, false)
        return deleteLocalFile(path)
    }

    private fun deleteContentSchemeUri(
        uri: Uri,
        alreadyDeleted: Boolean,
    ): DeleteAttempt {
        val isMediaStore = uri.authority == MediaStore.AUTHORITY
        if (alreadyDeleted) {
            if (isMediaStore) runCatching { context.contentResolver.delete(uri, null, null) }
            return DeleteAttempt(attempted = false, deleted = false, failed = false)
        }
        val isDoc = runCatching { DocumentsContract.isDocumentUri(context, uri) }.getOrDefault(false)
        if (isDoc) {
            val ok =
                runCatching {
                    DocumentsContract.deleteDocument(context.contentResolver, uri)
                }.getOrDefault(false)
            return DeleteAttempt(attempted = true, deleted = ok, failed = !ok)
        }
        if (isMediaStore) {
            val rows = runCatching { context.contentResolver.delete(uri, null, null) }.getOrDefault(-1)
            return when {
                rows > 0 -> DeleteAttempt(attempted = true, deleted = true, failed = false)
                rows < 0 -> DeleteAttempt(attempted = true, deleted = false, failed = true)
                else -> DeleteAttempt(attempted = true, deleted = false, failed = false)
            }
        }
        return DeleteAttempt(attempted = false, deleted = false, failed = false)
    }

    private data class DeleteAttempt(
        val attempted: Boolean,
        val deleted: Boolean,
        val failed: Boolean,
    )

    private fun deleteInternalCoverFile(coverPath: String?) {
        val path = coverPath?.takeIf { it.isNotBlank() } ?: return
        runCatching {
            val file = File(path).canonicalFile
            val filesRoot = context.filesDir.canonicalPath
            val cacheRoot = context.cacheDir.canonicalPath
            val inAppStorage =
                file.path.startsWith(filesRoot + File.separator) ||
                    file.path.startsWith(cacheRoot + File.separator)
            if (inAppStorage && file.exists()) {
                file.delete()
            }
        }
    }

    private suspend fun importSingleUriFull(
        uri: Uri,
        displayName: String,
        format: BookFormat,
        sizeBytes: Long,
        localFilePath: String?,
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
                localFilePath = localFilePath,
            )
        val book =
            Book(
                id = bookId,
                sourceType = BookSourceType.LOCAL_SAF,
                sourceUri = canonicalUri,
                localFilePath = localFilePath,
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

    /** Fast single-projection SAF directory traversal (avoids slow DocumentFile per-attribute IPC). */
    private suspend fun walkTreeFast(
        treeUri: Uri,
        parentDocId: String,
        relativePrefix: String,
        config: FolderScanConfig,
        out: MutableList<ScanCandidate>,
        onDiscovered: (Int) -> Unit,
        onError: (String) -> Unit = {},
    ) {
        currentCoroutineContext().ensureActive()
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val projection =
            arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE,
            )
        val childDirs = mutableListOf<Pair<String, String>>()
        runCatching {
            context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)

                while (cursor.moveToNext()) {
                    currentCoroutineContext().ensureActive()
                    val docId = if (idIdx >= 0) cursor.getString(idIdx).orEmpty() else continue
                    val name = if (nameIdx >= 0) cursor.getString(nameIdx).orEmpty() else continue
                    if (docId.isEmpty() || name.isEmpty()) continue
                    val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx) else null
                    val size = if (sizeIdx >= 0) cursor.getLong(sizeIdx) else 0L
                    val relPath = if (relativePrefix.isEmpty()) name else "$relativePrefix/$name"

                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                        val isHiddenDir = name.startsWith('.')
                        val isExcludedDir = relPath in config.excludedPaths || "$relPath/" in config.excludedPaths
                        if (config.includeSubfolders && !isExcludedDir && (!isHiddenDir || config.includeHiddenFolders)) {
                            childDirs += docId to relPath
                        }
                    } else {
                        val evaluated =
                            FolderScanEvaluator.evaluateFile(
                                config = config,
                                relativePath = relPath,
                                fileName = name,
                                mimeType = mime,
                                sizeBytes = size,
                            )
                        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                        out += evaluated.copy(uriString = docUri.toString())
                        onDiscovered(out.size)
                    }
                }
            } ?: throw java.io.IOException("Unable to read a folder")
        }.onFailure { err ->
            if (err is CancellationException) throw err
            onError("Unable to read a folder")
        }
        for ((childDocId, childRelPath) in childDirs) {
            walkTreeFast(treeUri, childDocId, childRelPath, config, out, onDiscovered, onError)
        }
    }

    private suspend fun walkLocalDirectory(
        dir: File,
        relativePrefix: String,
        config: FolderScanConfig,
    ): List<File> {
        val out = mutableListOf<File>()
        val children = dir.listFiles().orEmpty()
        for (child in children) {
            currentCoroutineContext().ensureActive()
            val relPath = if (relativePrefix.isEmpty()) child.name else "$relativePrefix/${child.name}"
            if (child.isDirectory) {
                val isHiddenDir = child.name.startsWith('.')
                val isExcludedDir = relPath in config.excludedPaths || "$relPath/" in config.excludedPaths
                if (config.includeSubfolders && !isExcludedDir && (!isHiddenDir || config.includeHiddenFolders)) {
                    out += walkLocalDirectory(child, relPath, config)
                }
            } else if (child.isFile) {
                out += child
            }
        }
        return out
    }

    fun resolveTreeDisplayName(treeUriString: String): String {
        val treeUri = treeUriString.toUri()
        val docId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull()
        if (docId != null) {
            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
            val queried =
                runCatching {
                    context.contentResolver
                        .query(docUri, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)
                        ?.use { cursor ->
                            if (cursor.moveToFirst()) {
                                val idx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                                if (idx >= 0) cursor.getString(idx)?.takeIf { it.isNotBlank() } else null
                            } else {
                                null
                            }
                        }
                }.getOrNull()
            if (!queried.isNullOrBlank()) return queried
        }
        return treeUriString
            .substringAfterLast("%3A")
            .substringAfterLast('/')
            .ifBlank { "Selected folder" }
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
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) return cursor.getString(idx).orEmpty()
                }
            }
        }
        return uri.lastPathSegment.orEmpty()
    }

    private fun resolveFileSize(uri: Uri): Long {
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (idx >= 0) return cursor.getLong(idx)
                }
            }
        }
        return 0L
    }

    companion object {
        private const val HYDRATION_CONCURRENCY = 4
        private const val HYDRATION_ITEM_TIMEOUT_MS = 3_000L
        private const val HYDRATION_BATCH_SIZE = 15
        private const val HYDRATION_PROGRESS_STEP = 10
        private const val INDEX_BATCH_SIZE = 80
        private const val DISCOVERY_PROGRESS_STEP = 15
        private const val INDEX_PROGRESS_STEP = 25

        fun hasAllFilesAccess(): Boolean =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Environment.isExternalStorageManager()
            } else {
                true
            }
    }
}
