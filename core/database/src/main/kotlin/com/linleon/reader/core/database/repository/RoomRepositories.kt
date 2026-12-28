package com.linleon.reader.core.database.repository

import com.linleon.reader.core.database.dao.BookDao
import com.linleon.reader.core.database.dao.BookmarkDao
import com.linleon.reader.core.database.dao.CollectionDao
import com.linleon.reader.core.database.dao.ReadingProgressDao
import com.linleon.reader.core.database.dao.ReadingStatsDao
import com.linleon.reader.core.database.entity.BookCollectionCrossRef
import com.linleon.reader.core.database.entity.BookEntity
import com.linleon.reader.core.database.entity.BookmarkEntity
import com.linleon.reader.core.database.entity.CollectionEntity
import com.linleon.reader.core.database.entity.ReadingProgressEntity
import com.linleon.reader.core.database.entity.ReadingStatsDailyEntity
import com.linleon.reader.model.Book
import com.linleon.reader.model.BookCollection
import com.linleon.reader.model.BookFormat
import com.linleon.reader.model.BookId
import com.linleon.reader.model.BookMetadataOverride
import com.linleon.reader.model.BookRepository
import com.linleon.reader.model.BookSourceType
import com.linleon.reader.model.Bookmark
import com.linleon.reader.model.BookmarkRepository
import com.linleon.reader.model.CollectionRepository
import com.linleon.reader.model.DownloadState
import com.linleon.reader.model.LibraryQuery
import com.linleon.reader.model.LibrarySortOrder
import com.linleon.reader.model.ReadingProgress
import com.linleon.reader.model.ReadingProgressRepository
import com.linleon.reader.model.ReadingStatsDaily
import com.linleon.reader.model.ReadingStatsRepository
import com.linleon.reader.model.ReadingTimeOfDay
import com.linleon.reader.model.ScanBookChange
import com.linleon.reader.model.ScanLookupBook
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import java.util.UUID

class RoomBookRepository(
    private val bookDao: BookDao,
    private val collectionDao: CollectionDao,
) : BookRepository {
    override fun observeBooks(query: LibraryQuery): Flow<List<Book>> =
        combine(
            bookDao.observeAllBooks(),
            collectionDao.observeAllCrossRefs(),
        ) { entities, crossRefs ->
            val collectionsByBook =
                crossRefs.groupBy(
                    keySelector = { it.bookId },
                    valueTransform = { it.collectionId },
                )
            entities
                .map { entity ->
                    entity.toDomain(collectionsByBook[entity.id]?.toSet().orEmpty())
                }.filter { book -> matchesQuery(book, query) }
                .sortedWith(comparatorFor(query.sortOrder))
        }

    override fun observeBook(bookId: BookId): Flow<Book?> =
        combine(
            bookDao.observeBook(bookId.value),
            collectionDao.observeAllCrossRefs(),
        ) { entity, crossRefs ->
            entity?.toDomain(
                crossRefs
                    .asSequence()
                    .filter { it.bookId == bookId.value }
                    .map { it.collectionId }
                    .toSet(),
            )
        }

    override suspend fun getBook(bookId: BookId): Book? {
        val entity = bookDao.getBookById(bookId.value) ?: return null
        val collectionIds = collectionDao.getCollectionIdsForBook(bookId.value).toSet()
        return entity.toDomain(collectionIds)
    }

    override suspend fun getLastOpenedLocalBook(): Book? {
        val entity = bookDao.getLastOpenedLocalBook() ?: return null
        val collectionIds = collectionDao.getCollectionIdsForBook(entity.id).toSet()
        return entity.toDomain(collectionIds)
    }

    override suspend fun getScanLookupBooks(): List<ScanLookupBook> =
        bookDao.getScanLookupBooks().map { row ->
            ScanLookupBook(
                id = BookId(row.id),
                sourceType = BookSourceType.valueOf(row.sourceType),
                sourceUri = row.sourceUri,
                localFilePath = row.localFilePath,
                format = BookFormat.valueOf(row.format),
                title = row.title,
                author = row.author,
                coverPath = row.coverPath,
                fileSizeBytes = row.fileSizeBytes,
                addedAtEpochMs = row.addedAtEpochMs,
                accessRevoked = row.accessRevoked,
            )
        }

    override suspend fun upsertBookPreservingOverrides(book: Book): Boolean = upsertBooksPreservingOverrides(listOf(book)).first == 1

    override suspend fun upsertBooksPreservingOverrides(books: List<Book>): Pair<Int, Int> {
        if (books.isEmpty()) return 0 to 0
        val uniqueBooks = books.associateBy { it.id.value }.values
        // Read and merge within the same transaction as the write. A scan may
        // overlap an edit, a bookmark, or a reading-time update.
        return bookDao.inBookTransaction {
            val existingById = HashMap<String, BookEntity>(uniqueBooks.size)
            for (ids in uniqueBooks.map { it.id.value }.chunked(BOOK_ID_QUERY_CHUNK)) {
                bookDao.getBooksByIds(ids).associateByTo(existingById) { it.id }
            }
            var imported = 0
            var updated = 0
            val mergedEntities = ArrayList<BookEntity>(uniqueBooks.size)
            val newWithCollections = mutableListOf<Book>()
            for (book in uniqueBooks) {
                val existing = existingById[book.id.value]
                if (existing == null) {
                    imported += 1
                    if (book.collectionIds.isNotEmpty()) {
                        newWithCollections += book
                    }
                } else {
                    updated += 1
                }
                mergedEntities += mergeBookEntity(existing, book)
            }
            bookDao.upsertBooks(mergedEntities)
            for (book in newWithCollections) {
                collectionDao.replaceCollectionsForBook(book.id.value, book.collectionIds)
            }
            imported to updated
        }
    }

    override suspend fun upsertScannedBooks(changes: List<ScanBookChange>): Pair<Int, Int> {
        if (changes.isEmpty()) return 0 to 0
        val unique = changes.associateBy { it.book.id }.values
        return bookDao.inBookTransaction {
            val existingById = HashMap<String, BookEntity>(unique.size)
            for (ids in unique.map { it.book.id.value }.chunked(BOOK_ID_QUERY_CHUNK)) {
                bookDao.getBooksByIds(ids).associateByTo(existingById) { it.id }
            }
            var imported = 0
            var updated = 0
            val writes = ArrayList<BookEntity>(unique.size)
            for ((book, expected) in unique) {
                val existing = existingById[book.id.value]
                // A removed row must stay removed. A concurrent import or a
                // changed file/metadata snapshot must not be overwritten.
                if (existing?.toScanLookupBook() != expected) continue
                if (existing == null) {
                    writes += book.toEntity()
                    imported++
                } else {
                    // Only scan-owned fields change. Keep the current user
                    // overrides, source metadata, timestamps and download state.
                    writes +=
                        existing.copy(
                            sourceUri = if (existing.accessRevoked && !book.accessRevoked) book.sourceUri else existing.sourceUri,
                            // The guarded snapshot allows a scan to clear a moved file’s obsolete path.
                            localFilePath = book.localFilePath,
                            format = book.format.name,
                            title = book.title,
                            author = book.author,
                            coverPath = book.coverPath ?: existing.coverPath,
                            fileSizeBytes = book.fileSizeBytes.takeIf { it > 0 } ?: existing.fileSizeBytes,
                            accessRevoked = book.accessRevoked,
                        )
                    updated++
                }
            }
            if (writes.isNotEmpty()) bookDao.upsertBooks(writes)
            imported to updated
        }
    }

    private fun mergeBookEntity(
        existing: BookEntity?,
        book: Book,
    ): BookEntity =
        if (existing != null) {
            book.toEntity().copy(
                // User overrides are changed through updateMetadataOverride.
                // In particular, a cleared override must not be restored by an
                // older scan snapshot.
                titleOverride = existing.titleOverride,
                authorOverride = existing.authorOverride,
                coverOverridePath = existing.coverOverridePath,
                coverPath = book.coverPath ?: existing.coverPath,
                addedAtEpochMs = existing.addedAtEpochMs,
                lastOpenedAtEpochMs = laterTimestamp(existing.lastOpenedAtEpochMs, book.lastOpenedAtEpochMs),
                totalReadingTimeSeconds = maxOf(existing.totalReadingTimeSeconds, book.totalReadingTimeSeconds),
                // A picker refresh can follow a moved media row even when its URI is unchanged.
                // The old path may already belong to another book.
                localFilePath =
                    if (book.sourceType == BookSourceType.LOCAL_SAF && existing.sourceUri.startsWith("content://media/")) {
                        book.localFilePath
                    } else {
                        book.localFilePath ?: existing.localFilePath
                    },
                checksumSha256 = book.checksumSha256 ?: existing.checksumSha256,
                fileSizeBytes = book.fileSizeBytes.takeIf { it > 0 } ?: existing.fileSizeBytes,
                downloadProgress =
                    if (existing.downloadState == DownloadState.LOCAL.name) {
                        existing.downloadProgress
                    } else {
                        book.downloadProgress
                    },
                downloadState =
                    if (existing.downloadState == DownloadState.LOCAL.name) {
                        existing.downloadState
                    } else {
                        book.downloadState.name
                    },
            )
        } else {
            book.toEntity()
        }

    private fun laterTimestamp(
        first: Long?,
        second: Long?,
    ): Long? =
        when {
            first == null -> second
            second == null -> first
            else -> maxOf(first, second)
        }

    private companion object {
        // Leave room below the 999 bind-parameter limit on older SQLite builds.
        const val BOOK_ID_QUERY_CHUNK = 900
    }

    override suspend fun updateMetadataOverride(
        bookId: BookId,
        override: BookMetadataOverride,
    ) {
        bookDao.updateMetadataOverride(
            bookId = bookId.value,
            titleOverride = override.title?.trim()?.takeIf { it.isNotEmpty() },
            authorOverride = override.author?.trim()?.takeIf { it.isNotEmpty() },
            coverOverridePath = override.coverPath?.trim()?.takeIf { it.isNotEmpty() },
        )
    }

    override suspend fun markOpened(
        bookId: BookId,
        openedAtEpochMs: Long,
    ) {
        bookDao.markOpened(bookId.value, openedAtEpochMs)
    }

    override suspend fun addReadingTime(
        bookId: BookId,
        deltaSeconds: Long,
    ) {
        if (deltaSeconds > 0L) {
            bookDao.addReadingTime(bookId.value, deltaSeconds)
        }
    }

    override suspend fun updateDownloadState(
        bookId: BookId,
        state: DownloadState,
        progress: Float,
        localFilePath: String?,
        fileSizeBytes: Long?,
        checksumSha256: String?,
    ) {
        bookDao.updateDownloadState(
            bookId = bookId.value,
            state = state.name,
            progress = progress.coerceIn(0f, 1f),
            localFilePath = localFilePath,
            fileSizeBytes = fileSizeBytes,
            checksumSha256 = checksumSha256,
        )
    }

    override suspend fun markAccessRevoked(
        bookId: BookId,
        revoked: Boolean,
    ) {
        bookDao.markAccessRevoked(bookId.value, revoked)
    }

    override suspend fun removeFromLibrary(bookId: BookId) {
        bookDao.deleteBookById(bookId.value)
    }

    private fun matchesQuery(
        book: Book,
        query: LibraryQuery,
    ): Boolean {
        if (query.localOnly && book.downloadState != DownloadState.LOCAL) {
            return false
        }
        if (query.selectedCollectionId != null && query.selectedCollectionId !in book.collectionIds) {
            return false
        }
        val needle = query.searchText.trim()
        if (needle.isEmpty()) return true
        return book.effectiveTitle.contains(needle, ignoreCase = true) ||
            book.effectiveAuthor.contains(needle, ignoreCase = true)
    }

    private fun comparatorFor(sortOrder: LibrarySortOrder): Comparator<Book> =
        when (sortOrder) {
            LibrarySortOrder.LAST_OPENED ->
                compareByDescending<Book> { it.lastOpenedAtEpochMs ?: Long.MIN_VALUE }
                    .thenByDescending { it.addedAtEpochMs }
                    .thenBy { it.effectiveTitle.lowercase() }
            LibrarySortOrder.TITLE_ASC ->
                compareBy<Book> { it.effectiveTitle.lowercase() }
                    .thenBy { it.effectiveAuthor.lowercase() }
            LibrarySortOrder.AUTHOR_ASC ->
                compareBy<Book> { it.effectiveAuthor.lowercase() }
                    .thenBy { it.effectiveTitle.lowercase() }
            LibrarySortOrder.RECENTLY_ADDED ->
                compareByDescending<Book> { it.addedAtEpochMs }
                    .thenBy { it.effectiveTitle.lowercase() }
        }
}

private fun BookEntity.toScanLookupBook(): ScanLookupBook =
    ScanLookupBook(
        id = BookId(id),
        sourceType = BookSourceType.valueOf(sourceType),
        sourceUri = sourceUri,
        localFilePath = localFilePath,
        format = BookFormat.valueOf(format),
        title = title,
        author = author,
        coverPath = coverPath,
        fileSizeBytes = fileSizeBytes,
        addedAtEpochMs = addedAtEpochMs,
        accessRevoked = accessRevoked,
    )

class RoomCollectionRepository(
    private val collectionDao: CollectionDao,
) : CollectionRepository {
    override fun observeCollections(): Flow<List<BookCollection>> =
        combine(
            collectionDao.observeAllCollections(),
            collectionDao.observeAllCrossRefs(),
        ) { collections, crossRefs ->
            val counts = crossRefs.groupingBy { it.collectionId }.eachCount()
            collections.map { entity ->
                BookCollection(
                    id = entity.id,
                    name = entity.name,
                    createdAtEpochMs = entity.createdAtEpochMs,
                    bookCount = counts[entity.id] ?: 0,
                )
            }
        }

    override suspend fun createCollection(name: String): BookCollection {
        val trimmed = name.trim()
        require(trimmed.isNotEmpty()) { "Collection name must not be blank" }
        val entity =
            CollectionEntity(
                id = UUID.randomUUID().toString(),
                name = trimmed,
                createdAtEpochMs = System.currentTimeMillis(),
            )
        collectionDao.upsertCollection(entity)
        return BookCollection(
            id = entity.id,
            name = entity.name,
            createdAtEpochMs = entity.createdAtEpochMs,
            bookCount = 0,
        )
    }

    override suspend fun renameCollection(
        collectionId: String,
        newName: String,
    ) {
        val trimmed = newName.trim()
        require(trimmed.isNotEmpty()) { "Collection name must not be blank" }
        collectionDao.renameCollection(collectionId, trimmed)
    }

    override suspend fun deleteCollection(collectionId: String) {
        collectionDao.deleteCollection(collectionId)
    }

    override suspend fun setBookCollections(
        bookId: BookId,
        collectionIds: Set<String>,
    ) {
        collectionDao.replaceCollectionsForBook(bookId.value, collectionIds)
    }

    override suspend fun toggleBookInCollection(
        bookId: BookId,
        collectionId: String,
    ) {
        val current = collectionDao.getCollectionIdsForBook(bookId.value).toSet()
        if (collectionId in current) {
            collectionDao.deleteCrossRef(bookId.value, collectionId)
        } else {
            collectionDao.insertCrossRef(BookCollectionCrossRef(bookId.value, collectionId))
        }
    }
}

class RoomBookmarkRepository(
    private val bookmarkDao: BookmarkDao,
) : BookmarkRepository {
    override fun observeBookmarks(bookId: BookId): Flow<List<Bookmark>> =
        bookmarkDao.observeBookmarksForBook(bookId.value).map { list ->
            list.map { it.toDomain() }
        }

    override fun observeAllBookmarks(): Flow<List<Bookmark>> =
        bookmarkDao.observeAllBookmarks().map { list ->
            list.map { it.toDomain() }
        }

    override fun observeBookmarkCounts(): Flow<Map<BookId, Int>> =
        bookmarkDao.observeBookmarkCounts().map { rows ->
            rows.associate { BookId(it.bookId) to it.count }
        }

    override suspend fun addBookmark(bookmark: Bookmark) {
        bookmarkDao.upsertBookmark(bookmark.toEntity())
    }

    override suspend fun deleteBookmark(bookmarkId: String) {
        bookmarkDao.deleteBookmark(bookmarkId)
    }
}

class RoomReadingProgressRepository(
    private val readingProgressDao: ReadingProgressDao,
) : ReadingProgressRepository {
    override fun observeProgress(bookId: BookId): Flow<ReadingProgress?> =
        readingProgressDao.observeProgress(bookId.value).map { it?.toDomain() }

    override fun observeAllProgress(): Flow<List<ReadingProgress>> =
        readingProgressDao.observeAllProgress().map { list -> list.map { it.toDomain() } }

    override suspend fun getProgress(bookId: BookId): ReadingProgress? = readingProgressDao.getProgress(bookId.value)?.toDomain()

    override suspend fun saveProgress(progress: ReadingProgress) {
        readingProgressDao.upsertProgress(progress.toEntity())
    }
}

private fun BookEntity.toDomain(collectionIds: Set<String>): Book =
    Book(
        id = BookId(id),
        sourceType = BookSourceType.valueOf(sourceType),
        sourceUri = sourceUri,
        remotePath = remotePath,
        sourceProfileId = sourceProfileId,
        localFilePath = localFilePath,
        format = BookFormat.valueOf(format),
        title = title,
        author = author,
        coverPath = coverPath,
        titleOverride = titleOverride,
        authorOverride = authorOverride,
        coverOverridePath = coverOverridePath,
        downloadState = DownloadState.valueOf(downloadState),
        downloadProgress = downloadProgress,
        fileSizeBytes = fileSizeBytes,
        checksumSha256 = checksumSha256,
        addedAtEpochMs = addedAtEpochMs,
        lastOpenedAtEpochMs = lastOpenedAtEpochMs,
        totalReadingTimeSeconds = totalReadingTimeSeconds,
        accessRevoked = accessRevoked,
        collectionIds = collectionIds,
    )

private fun Book.toEntity(): BookEntity =
    BookEntity(
        id = id.value,
        sourceType = sourceType.name,
        sourceUri = sourceUri,
        remotePath = remotePath,
        sourceProfileId = sourceProfileId,
        localFilePath = localFilePath,
        format = format.name,
        title = title,
        author = author,
        coverPath = coverPath,
        titleOverride = titleOverride,
        authorOverride = authorOverride,
        coverOverridePath = coverOverridePath,
        downloadState = downloadState.name,
        downloadProgress = downloadProgress,
        fileSizeBytes = fileSizeBytes,
        checksumSha256 = checksumSha256,
        addedAtEpochMs = addedAtEpochMs,
        lastOpenedAtEpochMs = lastOpenedAtEpochMs,
        totalReadingTimeSeconds = totalReadingTimeSeconds,
        accessRevoked = accessRevoked,
    )

private fun BookmarkEntity.toDomain(): Bookmark =
    Bookmark(
        id = id,
        bookId = BookId(bookId),
        locatorJson = locatorJson,
        chapterTitle = chapterTitle,
        excerpt = excerpt,
        progression = progression,
        createdAtEpochMs = createdAtEpochMs,
    )

private fun Bookmark.toEntity(): BookmarkEntity =
    BookmarkEntity(
        id = id,
        bookId = bookId.value,
        locatorJson = locatorJson,
        chapterTitle = chapterTitle,
        excerpt = excerpt,
        progression = progression,
        createdAtEpochMs = createdAtEpochMs,
    )

private fun ReadingProgressEntity.toDomain(): ReadingProgress =
    ReadingProgress(
        bookId = BookId(bookId),
        locatorJson = locatorJson,
        progression = progression,
        updatedAtEpochMs = updatedAtEpochMs,
    )

private fun ReadingProgress.toEntity(): ReadingProgressEntity =
    ReadingProgressEntity(
        bookId = bookId.value,
        locatorJson = locatorJson,
        progression = progression,
        updatedAtEpochMs = updatedAtEpochMs,
    )

class RoomReadingStatsRepository(
    private val readingStatsDao: ReadingStatsDao,
) : ReadingStatsRepository {
    override fun observeAllDailyStats(): Flow<List<ReadingStatsDaily>> =
        readingStatsDao.observeAllDailyStats().map { list -> list.map { it.toDomain() } }

    override suspend fun getAllDailyStats(): List<ReadingStatsDaily> = readingStatsDao.getAllDailyStats().map { it.toDomain() }

    override suspend fun recordDelta(
        dateEpochDay: Long,
        bookId: BookId,
        deltaSeconds: Long,
        deltaChars: Long,
        deltaLines: Long,
        deltaChapters: Int,
        deltaPages: Int,
        timeOfDay: ReadingTimeOfDay,
        updatedAtEpochMs: Long,
    ) {
        if (deltaSeconds <= 0L && deltaChars <= 0L && deltaLines <= 0L && deltaChapters <= 0 && deltaPages <= 0) return
        val safeSec = deltaSeconds.coerceAtLeast(0L)
        readingStatsDao.recordDelta(
            dateEpochDay = dateEpochDay,
            bookId = bookId.value,
            deltaSeconds = safeSec,
            deltaChars = deltaChars.coerceAtLeast(0L),
            deltaLines = deltaLines.coerceAtLeast(0L),
            deltaChapters = deltaChapters.coerceAtLeast(0),
            deltaPages = deltaPages.coerceAtLeast(0),
            morningDelta = if (timeOfDay == ReadingTimeOfDay.MORNING) safeSec else 0L,
            afternoonDelta = if (timeOfDay == ReadingTimeOfDay.AFTERNOON) safeSec else 0L,
            eveningDelta = if (timeOfDay == ReadingTimeOfDay.EVENING) safeSec else 0L,
            nightDelta = if (timeOfDay == ReadingTimeOfDay.NIGHT) safeSec else 0L,
            updatedAtEpochMs = updatedAtEpochMs,
        )
    }
}

private fun ReadingStatsDailyEntity.toDomain(): ReadingStatsDaily =
    ReadingStatsDaily(
        dateEpochDay = dateEpochDay,
        bookId = BookId(bookId),
        readingSeconds = readingSeconds,
        charactersRead = charactersRead,
        linesRead = linesRead,
        chaptersRead = chaptersRead,
        pagesTurned = pagesTurned,
        morningSeconds = morningSeconds,
        afternoonSeconds = afternoonSeconds,
        eveningSeconds = eveningSeconds,
        nightSeconds = nightSeconds,
        updatedAtEpochMs = updatedAtEpochMs,
    )
