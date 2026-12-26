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

    override suspend fun upsertBookPreservingOverrides(book: Book): Boolean {
        val existing = bookDao.getBookById(book.id.value)
        val merged =
            if (existing != null) {
                book.toEntity().copy(
                    titleOverride = existing.titleOverride ?: book.titleOverride,
                    authorOverride = existing.authorOverride ?: book.authorOverride,
                    coverOverridePath = existing.coverOverridePath ?: book.coverOverridePath,
                    addedAtEpochMs = existing.addedAtEpochMs,
                    lastOpenedAtEpochMs = existing.lastOpenedAtEpochMs ?: book.lastOpenedAtEpochMs,
                    totalReadingTimeSeconds = maxOf(existing.totalReadingTimeSeconds, book.totalReadingTimeSeconds),
                    localFilePath = book.localFilePath ?: existing.localFilePath,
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
        bookDao.upsertBook(merged)
        if (book.collectionIds.isNotEmpty() && existing == null) {
            collectionDao.replaceCollectionsForBook(book.id.value, book.collectionIds)
        }
        return existing == null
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
