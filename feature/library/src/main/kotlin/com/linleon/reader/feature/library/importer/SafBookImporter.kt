package com.linleon.reader.feature.library.importer

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.BitmapFactory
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
    val modifiedAtEpochMs: Long,
    val localFilePath: String?,
    val modifiedInWholeSeconds: Boolean = false,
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
    private class ScanIndex(
        val byId: Map<BookId, ScanLookupBook>,
        val byKey: Map<String, ScanLookupBook>,
    ) {
        val hasMediaPaths = byKey.values.any { it.sourceUri.startsWith("content://media/") }
    }

    // Only the sequential sources of one delta scan may share a snapshot.
    private class ScanSession {
        var index: ScanIndex? = null
    }

    private var session: ScanSession? = null

    internal fun forDeltaScan() = SafBookImporter(context, bookRepository, metadataExtractor).also { it.session = ScanSession() }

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
            val (sizeBytes, modified) = resolveFileStats(uri)
            // TXT metadata uses only the filename. Verify the selected grant before saving it.
            if (format == BookFormat.TXT) {
                context.contentResolver.openInputStream(uri)?.use { it.read() }
                    ?: throw java.io.IOException("Unable to open document")
            }
            importSingleUriFull(uri, displayName, format, sizeBytes, modified)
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
            val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val candidates = mutableListOf<ScanCandidate>()
            walkTreeFast(
                treeUri = treeUri,
                parentDocId = rootDocId,
                relativePrefix = "",
                config = config,
                out = candidates,
                onDiscovered = {},
                onError = { throw java.io.IOException(it) },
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
                        primaryVolumeOnly = true,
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
                            modifiedAtEpochMs = candidate.modifiedAtEpochMs,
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
        primaryVolumeOnly: Boolean = false,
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
            // Limit discovery to the selected volume but keep the same book URIs as device scans.
            val queryCollection =
                if (primaryVolumeOnly && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                } else {
                    collection
                }
            val projection =
                arrayOf(
                    MediaStore.Files.FileColumns._ID,
                    MediaStore.Files.FileColumns.DISPLAY_NAME,
                    MediaStore.Files.FileColumns.MIME_TYPE,
                    MediaStore.Files.FileColumns.SIZE,
                    MediaStore.Files.FileColumns.DATE_MODIFIED,
                    MediaStore.Files.FileColumns.DATA,
                    MediaStore.Files.FileColumns.RELATIVE_PATH,
                )

            val discovered = mutableListOf<DiscoveredBookFile>()
            var preSkipped = 0
            val errors = mutableListOf<String>()

            runCatching {
                context.contentResolver
                    .query(queryCollection, projection, querySpec.selection, querySpec.selectionArgs, null)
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
                        val idIdx = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
                        val nameIdx = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DISPLAY_NAME)
                        val mimeIdx = cursor.getColumnIndex(MediaStore.Files.FileColumns.MIME_TYPE)
                        val sizeIdx = cursor.getColumnIndex(MediaStore.Files.FileColumns.SIZE)
                        val modifiedIdx = cursor.getColumnIndex(MediaStore.Files.FileColumns.DATE_MODIFIED)
                        val dataIdx = cursor.getColumnIndex(MediaStore.Files.FileColumns.DATA)
                        val relIdx = cursor.getColumnIndex(MediaStore.Files.FileColumns.RELATIVE_PATH)

                        var incomplete = false
                        while (cursor.moveToNext()) {
                            currentCoroutineContext().ensureActive()
                            val name = cursor.getString(nameIdx).orEmpty()
                            if (cursor.isNull(idIdx) || name.isBlank()) {
                                incomplete = true
                                continue
                            }
                            val id = cursor.getLong(idIdx)
                            val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx) else null
                            val size = if (sizeIdx >= 0) cursor.getLong(sizeIdx) else 0L
                            val dataPath = if (dataIdx >= 0) cursor.getString(dataIdx) else null
                            val relDir = if (relIdx >= 0) cursor.getString(relIdx).orEmpty().trim('/') else ""
                            if (!relativePathPrefix.isNullOrBlank() && relDir.isBlank()) {
                                incomplete = true
                                continue
                            }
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
                                    modifiedAtEpochMs = if (modifiedIdx >= 0) cursor.getLong(modifiedIdx) * 1000L else 0L,
                                    localFilePath = usableLocalPath,
                                    modifiedInWholeSeconds = true,
                                )
                        }
                        if (incomplete) throw java.io.IOException("Incomplete MediaStore listing")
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
                                    modifiedAtEpochMs = file.lastModified(),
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
        // Write hints once per scan, including pending retries on cancellation.
        val stamps = scanStamps
        val changes = stamps.edit()
        return try {
            indexFiles(files, sourceName, initialSkipped, onProgress, stamps, changes)
        } finally {
            changes.apply()
        }
    }

    private suspend fun loadScanIndex(primaryRoot: String): ScanIndex {
        // A failed database read must not be interpreted as an empty library.
        val existingBooks = bookRepository.getScanLookupBooks()
        val existingById = existingBooks.associateBy { it.id }
        // Match exact paths or provider-scoped document IDs across tree grants.
        // Ignore ambiguous keys rather than choosing between existing records.
        val existingByScanKey =
            ScanFileIdentity.uniquePaths(
                existingBooks
                    .filter { it.sourceType == BookSourceType.LOCAL_SAF }
                    .flatMap { book ->
                        listOfNotNull(
                            ScanFileIdentity.absolutePath(book.localFilePath),
                            storedScanKey(book, primaryRoot),
                            // Restoring access can change the source URI while retaining the original book ID.
                            book.sourceUri.takeIf { it.startsWith("content://media/") },
                        ).distinct().map { it to book }
                    },
            )
        return ScanIndex(existingById, existingByScanKey)
    }

    private suspend fun queryMediaPaths(
        collection: Uri,
        column: String,
        values: Collection<String>,
        onRow: (String, String) -> Unit,
    ) {
        val projection = arrayOf(MediaStore.Files.FileColumns._ID, MediaStore.Files.FileColumns.DATA)
        for (batch in values.chunked(INDEX_BATCH_SIZE)) {
            currentCoroutineContext().ensureActive()
            val selection = "$column IN (${batch.joinToString { "?" }})"
            try {
                context.contentResolver.query(collection, projection, selection, batch.toTypedArray(), null)?.use { cursor ->
                    val data = cursor.getColumnIndex(MediaStore.Files.FileColumns.DATA)
                    val id = cursor.getColumnIndex(MediaStore.Files.FileColumns._ID)
                    if (data < 0 || id < 0) return
                    while (cursor.moveToNext()) {
                        val actual = ScanFileIdentity.absolutePath(cursor.getString(data)) ?: continue
                        onRow(cursor.getString(id) ?: continue, actual)
                    }
                }
            } catch (error: RuntimeException) {
                if (error is CancellationException) throw error
                // Losing MediaStore access does not invalidate a SAF grant or prove a move.
                return
            }
        }
    }

    // A cached path may have been reused before the next device scan. Check only
    // overlapping MediaStore rows, in batches, without opening any book content.
    private suspend fun movedMediaBooks(
        matches: Sequence<Pair<String, ScanLookupBook?>>,
        listing: List<DiscoveredBookFile> = emptyList(),
        byKey: Map<String, ScanLookupBook> = emptyMap(),
    ): Map<BookId, String> {
        val collection = MediaStore.Files.getContentUri("external")
        val prefix = "$collection/"
        val candidates = mutableMapOf<String, Pair<String, ScanLookupBook>>()
        val unmatched = mutableSetOf<String>()
        for ((path, book) in matches) {
            if (book == null) {
                unmatched += path
                continue
            }
            if (!book.sourceUri.startsWith(prefix)) continue
            val row = book.sourceUri.removePrefix(prefix)
            if (row.toLongOrNull() != null) candidates[row] = path to book
        }
        if (candidates.isEmpty() && unmatched.isEmpty()) return emptyMap()
        val moved = mutableMapOf<BookId, String>()
        val stalePaths = mutableMapOf<String, ScanLookupBook>()
        val hints = scanStamps.edit()

        fun recordMove(
            book: ScanLookupBook,
            actual: String,
        ) {
            moved[book.id] = actual
            hints.putString("mediaPath:${book.sourceUri}", actual)
            if (book.localFilePath != null) stalePaths[book.sourceUri] = book
            session?.index = null
        }

        queryMediaPaths(collection, "_id", candidates.keys) { row, actual ->
            val (expected, book) = candidates[row] ?: return@queryMediaPaths
            if (actual != expected) recordMove(book, actual)
        }
        // A selected tree may contain only the destination of a move.
        // Require both an exact path and a unique, already indexed media URI.
        if (unmatched.isNotEmpty()) unmatched.removeAll(moved.values.toSet())
        queryMediaPaths(collection, "_data", unmatched) { row, actual ->
            if (actual in unmatched) {
                val uri = "$prefix$row"
                byKey[uri]?.takeIf { it.sourceUri == uri }?.let { recordMove(it, actual) }
            }
        }
        if (moved.isNotEmpty()) hints.apply()
        if (stalePaths.isNotEmpty()) {
            // Rows in this listing get their new path and metadata together in stage 1.
            for (file in listing) stalePaths.remove(file.uri.toString())
            for (batch in stalePaths.values.chunked(INDEX_BATCH_SIZE)) {
                currentCoroutineContext().ensureActive()
                bookRepository.upsertScannedBooks(
                    batch.map { book -> ScanBookChange(book.toBook().copy(localFilePath = null), book) },
                )
            }
        }
        return moved
    }

    private suspend fun indexFiles(
        files: List<DiscoveredBookFile>,
        sourceName: String,
        initialSkipped: Int,
        onProgress: (ScanProgress) -> Unit,
        stamps: SharedPreferences,
        changes: SharedPreferences.Editor,
    ): ImportResult {
        val revisions = mutableMapOf<BookId, Long>()
        val primaryRoot = Environment.getExternalStorageDirectory().absolutePath
        val lookup = session?.index ?: loadScanIndex(primaryRoot).also { session?.index = it }
        val destinations =
            if (lookup.hasMediaPaths) {
                val scanContext = currentCoroutineContext()
                movedMediaBooks(
                    files.asSequence().mapNotNull { item ->
                        scanContext.ensureActive()
                        val path = ScanFileIdentity.absolutePath(item.localFilePath) ?: scanKey(item.uri, primaryRoot)
                        if (path == null) return@mapNotNull null
                        val book = lookup.byKey[path]
                        if (book == null && (item.uri.authority == MediaStore.AUTHORITY || !path.startsWith("$primaryRoot/"))) {
                            return@mapNotNull null
                        }
                        if (book?.sourceUri == item.uri.toString()) return@mapNotNull null
                        path to book
                    },
                    listing = files,
                    byKey = lookup.byKey,
                )
            } else {
                emptyMap()
            }
        val moved = destinations.keys
        // A tree can list both ends of a move before the next device scan.
        // Its stale direct paths were cleared above, after the snapshot was taken.
        val movedByPath =
            ScanFileIdentity.uniquePaths(
                destinations.map { (id, path) -> path to lookup.byId.getValue(id).copy(localFilePath = null) },
            )
        val seenUris = mutableSetOf<String>()
        val seenPaths = mutableSetOf<String>()

        var imported = 0
        var updated = 0
        var accessFailures = 0
        var skipped = initialSkipped
        val stage1Batch = ArrayList<ScanBookChange>(INDEX_BATCH_SIZE)
        val pendingHydration = mutableListOf<PendingHydration>()
        val total = files.size
        val nowMs = System.currentTimeMillis()

        suspend fun flushStage1Batch() {
            if (stage1Batch.isEmpty()) return
            session?.index = null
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
                ScanFileIdentity.absolutePath(item.localFilePath) ?: scanKey(item.uri, primaryRoot)
            if (!seenUris.add(canonicalUri) || (filePath != null && !seenPaths.add(filePath))) {
                skipped += 1
                continue
            }
            val availableId = availableDocumentId(canonicalBookId, canonicalUri, filePath, lookup.byId, moved, primaryRoot)
            val matchedExisting =
                lookup.byKey[canonicalUri]?.takeIf { it.sourceUri == canonicalUri }
                    ?: ScanFileIdentity
                        .find(availableId, filePath, lookup.byId, lookup.byKey)
                        ?.takeUnless { it.sourceUri != canonicalUri && it.id in moved }
                    ?: movedByPath[filePath]?.takeUnless { item.uri.authority == MediaStore.AUTHORITY }
            val id = matchedExisting?.id ?: availableId
            val previous = stamps.getLong(id.value, 0L)
            val modified = item.modifiedAtEpochMs
            // For pre-cache rows, avoid re-reading an entire existing library on upgrade.
            val changed =
                when {
                    previous == PENDING_REFRESH -> true
                    modified <= 0 -> false
                    // MediaStore truncates DATE_MODIFIED. Keep the precise SAF stamp on a match.
                    previous > 0 && item.modifiedInWholeSeconds -> modified / 1000L != previous / 1000L
                    previous > 0 -> modified != previous
                    else -> modified > (matchedExisting?.addedAtEpochMs ?: 0L)
                }
            val unchanged = !changed && matchedExisting?.format == item.format && isUnchangedExistingBook(matchedExisting, item.sizeBytes)
            if (unchanged && previous == 0L && modified > 0) changes.putLong(id.value, modified)
            val oldPath = matchedExisting?.localFilePath
            val movedDirectFile =
                oldPath != null && filePath != null && item.uri.authority == MediaStore.AUTHORITY &&
                    matchedExisting.sourceUri == canonicalUri && ScanFileIdentity.absolutePath(oldPath) != filePath
            val readableLocalPath =
                if (oldPath != null && unchanged && !movedDirectFile) {
                    null
                } else {
                    item.localFilePath?.takeIf { File(it).canRead() }
                }

            val resolvedPath = if (movedDirectFile) readableLocalPath else readableLocalPath ?: oldPath

            // Scoped storage may expose DATA for identity without granting raw file access.
            // Keep it out of the reader's localFilePath and replace it even on a rename-only scan.
            if (item.uri.authority == MediaStore.AUTHORITY &&
                (matchedExisting == null || matchedExisting.sourceUri == canonicalUri) &&
                (oldPath == null || movedDirectFile)
            ) {
                val hintKey = "mediaPath:$canonicalUri"
                val hint = filePath.takeIf { readableLocalPath == null }
                if (stamps.getString(hintKey, null) != hint) {
                    changes.putString(hintKey, hint)
                    session?.index = null
                }
            }

            if (unchanged) {
                if (resolvedPath != oldPath) {
                    stage1Batch += ScanBookChange(matchedExisting.toBook().copy(localFilePath = resolvedPath), matchedExisting)
                } else {
                    skipped += 1
                }
            } else {
                // A successful directory listing does not prove the document can be opened.
                val targetSourceUri =
                    if (matchedExisting?.accessRevoked == true) {
                        if (!canOpenDocument(item.uri)) {
                            accessFailures++
                            skipped++
                            continue
                        }
                        if (item.uri.authority == MediaStore.AUTHORITY && resolvedPath == null) {
                            changes.putString("mediaPath:$canonicalUri", filePath)
                        }
                        canonicalUri
                    } else {
                        matchedExisting?.sourceUri ?: canonicalUri
                    }
                val fallbackTitle =
                    item.displayName
                        .substringBeforeLast('.')
                        .takeIf { it.isNotBlank() }
                        ?: "Untitled Book"
                val book =
                    Book(
                        id = id,
                        sourceType = BookSourceType.LOCAL_SAF,
                        sourceUri = targetSourceUri,
                        localFilePath = resolvedPath,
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
                if (item.format == BookFormat.TXT) {
                    if (modified > 0) changes.putLong(id.value, modified)
                } else {
                    revisions[id] = modified
                    changes.putLong(id.value, PENDING_REFRESH)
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
                    onSaved = { id -> changes.putLong(id.value, revisions.getValue(id)) },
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
                buildList {
                    if (accessFailures > 0) add("Access could not be restored for $accessFailures books")
                    if (hydrationFailures > 0) add("Metadata could not be read for $hydrationFailures books")
                },
        )
    }

    private fun canOpenDocument(uri: Uri): Boolean =
        try {
            context.contentResolver.openInputStream(uri)?.use { it.read() } != null
        } catch (_: SecurityException) {
            false
        } catch (_: java.io.IOException) {
            false
        }

    private fun storedScanKey(
        book: ScanLookupBook,
        primaryRoot: String,
    ): String? {
        val uri = book.sourceUri.toUri()
        return if (uri.authority == MediaStore.AUTHORITY && book.localFilePath == null) {
            scanStamps.getString("mediaPath:${book.sourceUri}", null)
        } else {
            scanKey(uri, primaryRoot)
        }
    }

    private fun scanKey(
        uri: Uri,
        primaryRoot: String,
    ): String? {
        return when {
            uri.scheme == "file" -> ScanFileIdentity.absolutePath(uri.path)
            uri.scheme == "content" -> {
                if (!DocumentsContract.isTreeUri(uri) && uri.pathSegments.firstOrNull() != "document") return null
                val authority = uri.authority ?: return null
                val documentId = runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull() ?: return null
                val path =
                    if (authority == "com.android.externalstorage.documents") {
                        ScanFileIdentity.externalDocumentPath(documentId, primaryRoot)
                    } else {
                        null
                    }
                path ?: DocumentsContract.buildDocumentUri(authority, documentId).toString()
            }
            else -> null
        }
    }

    private suspend fun hydratePendingBooks(
        pending: List<PendingHydration>,
        onSaved: (BookId) -> Unit,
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

        suspend fun saveBatch(batch: List<ScanBookChange>) {
            val (inserted, updated) = bookRepository.upsertScannedBooks(batch)
            // A concurrent edit can reject a snapshot. Retry conservatively in that case.
            if (inserted + updated == batch.size) batch.forEach { onSaved(it.book.id) }
        }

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
                        saveBatch(batchToFlush)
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
            saveBatch(remaining)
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
            !TextEncodingDetector.looksGarbled(existing.title) &&
            !isPdfCoverStale(existing)

    private fun isPdfCoverStale(existing: ScanLookupBook): Boolean {
        if (existing.format != BookFormat.PDF) return false
        val path = existing.coverPath?.takeIf { it.isNotBlank() } ?: return false
        if (!path.endsWith(".png", ignoreCase = true)) return true
        val file = File(path)
        if (!file.isFile) {
            return path.contains("${File.separator}covers${File.separator}")
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
        return maxDim in 1 until MIN_PDF_COVER_DIM_PX
    }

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

    // A moved book can retain its original SAF ID even after the picker replaces its MediaStore grant.
    // Allocate a distinct, repeatable ID when that path is reused by another document.
    private fun availableDocumentId(
        directId: BookId,
        uri: String,
        path: String?,
        byId: Map<BookId, ScanLookupBook>,
        moved: Set<BookId>,
        primaryRoot: String,
    ): BookId {
        var id = directId
        while (true) {
            val owner = byId[id] ?: return id
            if (owner.sourceUri == uri) return id
            val knownPath =
                ScanFileIdentity.absolutePath(owner.localFilePath)
                    ?: storedScanKey(owner, primaryRoot)
            if (id !in moved && (knownPath == null || knownPath == path)) return id
            id = BookIdentity.generateId(BookSourceType.LOCAL_SAF, uri, sourceProfileId = id.value)
        }
    }

    private suspend fun resolveDocument(uri: Uri): Pair<BookId, ScanLookupBook?> {
        val canonicalUri = uri.toString()
        val directId = BookIdentity.generateId(BookSourceType.LOCAL_SAF, canonicalUri)
        val direct = bookRepository.getBook(directId)?.let(ScanLookupBook::fromBook)
        if (direct?.sourceUri == canonicalUri) {
            return directId to direct
        }
        val primaryRoot = Environment.getExternalStorageDirectory().absolutePath
        val key = scanKey(uri, primaryRoot) ?: return directId to direct
        val rows = bookRepository.getScanLookupBooks()
        val match =
            rows.singleOrNull { row ->
                row.sourceType == BookSourceType.LOCAL_SAF &&
                    (ScanFileIdentity.absolutePath(row.localFilePath) == key || storedScanKey(row, primaryRoot) == key)
            }
        if (match == null && key.startsWith("$primaryRoot/") && rows.any { it.sourceUri.startsWith("content://media/") }) {
            // The picker can reach a moved book before either scanner has seen its new path.
            val collection = MediaStore.Files.getContentUri("external")
            val destinations = mutableSetOf<String>()
            queryMediaPaths(collection, "_data", listOf(key)) { row, actual ->
                if (actual == key) destinations += "$collection/$row"
            }
            destinations.singleOrNull()?.let { destination ->
                rows.singleOrNull { it.sourceType == BookSourceType.LOCAL_SAF && it.sourceUri == destination }?.let { existing ->
                    return existing.id to existing.copy(localFilePath = null)
                }
            }
        }
        val moved = if (match == null) emptySet() else movedMediaBooks(sequenceOf(key to match)).keys
        if (direct == null) {
            val existing = match?.takeUnless { it.id in moved }
            return (existing?.id ?: directId) to existing
        }
        val byId = rows.associateBy { it.id }
        val id = availableDocumentId(directId, canonicalUri, key, byId, moved, primaryRoot)
        val existing = (byId[id] ?: match)?.takeUnless { it.id in moved }
        return (existing?.id ?: id) to existing
    }

    private suspend fun importSingleUriFull(
        uri: Uri,
        displayName: String,
        format: BookFormat,
        sizeBytes: Long,
        modified: Long,
    ): ImportResult {
        val canonicalUri = uri.toString()
        val (bookId, existing) = resolveDocument(uri)
        // Keep a readable media row across subsequent renames. A denied row
        // must yield to the document grant that the user just selected.
        val mediaUri = existing?.sourceUri?.takeIf { it.startsWith("content://media/") && it != canonicalUri }
        val mediaPath =
            mediaUri?.let {
                val root = Environment.getExternalStorageDirectory().absolutePath
                scanKey(uri, root)?.takeIf { path -> path.startsWith("$root/") && canOpenDocument(it.toUri()) }
            }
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
                localFilePath = null,
            )
        val book =
            Book(
                id = bookId,
                sourceType = BookSourceType.LOCAL_SAF,
                sourceUri = if (mediaPath != null) mediaUri else canonicalUri,
                localFilePath = existing?.localFilePath,
                format = format,
                title = extracted.title,
                author = extracted.author,
                coverPath = extracted.coverPath,
                downloadState = DownloadState.LOCAL,
                downloadProgress = 1f,
                fileSizeBytes = sizeBytes,
                addedAtEpochMs = existing?.addedAtEpochMs ?: System.currentTimeMillis(),
                accessRevoked = false,
            )
        val isNew = bookRepository.upsertBookPreservingOverrides(book)
        // A picker refresh supersedes any timestamp recorded under the original tree grant.
        val stamp = modified.takeIf { it > 0 } ?: if (format == BookFormat.TXT) 0L else PENDING_REFRESH
        val changes = scanStamps.edit().putLong(bookId.value, stamp)
        if (mediaPath != null) changes.putString("mediaPath:$mediaUri", mediaPath)
        changes.apply()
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
        onError: (String) -> Unit,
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
            queryWithOptionalTimestamp(childrenUri, projection)?.use { cursor ->
                val idIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                val modifiedIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)

                var incomplete = false
                while (cursor.moveToNext()) {
                    currentCoroutineContext().ensureActive()
                    val docId = cursor.getString(idIdx).orEmpty()
                    val name = cursor.getString(nameIdx).orEmpty()
                    if (docId.isEmpty() || name.isEmpty()) {
                        incomplete = true
                        continue
                    }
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
                        val modified = if (modifiedIdx >= 0) cursor.getLong(modifiedIdx) else 0L
                        out += evaluated.copy(uriString = docUri.toString(), modifiedAtEpochMs = modified)
                        onDiscovered(out.size)
                    }
                }
                if (incomplete) throw java.io.IOException("Incomplete folder listing")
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

    private val scanStamps: SharedPreferences by lazy {
        context.getSharedPreferences("scan_modification_times", Context.MODE_PRIVATE)
    }

    private fun queryWithOptionalTimestamp(
        uri: Uri,
        columns: Array<String>,
    ) = try {
        context.contentResolver.query(uri, columns + DocumentsContract.Document.COLUMN_LAST_MODIFIED, null, null, null)
    } catch (_: IllegalArgumentException) {
        context.contentResolver.query(uri, columns, null, null, null)
    }

    private fun resolveFileStats(uri: Uri): Pair<Long, Long> {
        val modified = DocumentsContract.Document.COLUMN_LAST_MODIFIED
        queryWithOptionalTimestamp(uri, arrayOf(OpenableColumns.SIZE))?.use { cursor ->
            if (cursor.moveToFirst()) {
                fun value(column: String) = cursor.getColumnIndex(column).takeIf { it >= 0 }?.let(cursor::getLong) ?: 0L
                return value(OpenableColumns.SIZE) to value(modified)
            }
        }
        return 0L to 0L
    }

    companion object {
        private const val PENDING_REFRESH = -1L
        private const val MIN_PDF_COVER_DIM_PX = 1000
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
