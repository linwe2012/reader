package com.linleon.reader.core.database.dao

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import com.linleon.reader.core.database.entity.BookCollectionCrossRef
import com.linleon.reader.core.database.entity.BookEntity
import com.linleon.reader.core.database.entity.BookHeadingConfigEntity
import com.linleon.reader.core.database.entity.BookmarkEntity
import com.linleon.reader.core.database.entity.CollectionEntity
import com.linleon.reader.core.database.entity.FolderScanConfigEntity
import com.linleon.reader.core.database.entity.ReadingProgressEntity
import com.linleon.reader.core.database.entity.ReadingStatsDailyEntity
import com.linleon.reader.core.database.entity.SourceProfileEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface BookDao {
    @Query("SELECT * FROM books")
    fun observeAllBooks(): Flow<List<BookEntity>>

    @Query("SELECT * FROM books")
    suspend fun getAllBooks(): List<BookEntity>

    @Query(
        """
        SELECT id, source_type AS sourceType, source_uri AS sourceUri,
            local_file_path AS localFilePath, format, title, author, cover_path AS coverPath,
            file_size_bytes AS fileSizeBytes, added_at AS addedAtEpochMs, access_revoked AS accessRevoked
        FROM books
        """,
    )
    suspend fun getScanLookupBooks(): List<ScanLookupBookRow>

    @Query("SELECT * FROM books WHERE id = :bookId LIMIT 1")
    fun observeBook(bookId: String): Flow<BookEntity?>

    @Query("SELECT * FROM books WHERE id = :bookId LIMIT 1")
    suspend fun getBookById(bookId: String): BookEntity?

    @Query(
        """
        SELECT * FROM books
        WHERE download_state = 'LOCAL' AND last_opened_at IS NOT NULL
        ORDER BY last_opened_at DESC
        LIMIT 1
        """,
    )
    suspend fun getLastOpenedLocalBook(): BookEntity?

    @Query("SELECT * FROM books WHERE id IN (:bookIds)")
    suspend fun getBooksByIds(bookIds: List<String>): List<BookEntity>

    @Transaction
    suspend fun <T> inBookTransaction(action: suspend () -> T): T = action()

    @Upsert
    suspend fun upsertBook(book: BookEntity)

    @Upsert
    suspend fun upsertBooks(books: List<BookEntity>)

    @Query(
        """
        UPDATE books
        SET title_override = :titleOverride,
            author_override = :authorOverride,
            cover_override_path = :coverOverridePath
        WHERE id = :bookId
        """,
    )
    suspend fun updateMetadataOverride(
        bookId: String,
        titleOverride: String?,
        authorOverride: String?,
        coverOverridePath: String?,
    )

    @Query("UPDATE books SET last_opened_at = :openedAtEpochMs WHERE id = :bookId")
    suspend fun markOpened(
        bookId: String,
        openedAtEpochMs: Long,
    )

    @Query("UPDATE books SET total_reading_time_seconds = total_reading_time_seconds + :deltaSeconds WHERE id = :bookId")
    suspend fun addReadingTime(
        bookId: String,
        deltaSeconds: Long,
    )

    @Query(
        """
        UPDATE books
        SET download_state = :state,
            download_progress = :progress,
            local_file_path = COALESCE(:localFilePath, local_file_path),
            file_size_bytes = COALESCE(:fileSizeBytes, file_size_bytes),
            checksum_sha256 = COALESCE(:checksumSha256, checksum_sha256)
        WHERE id = :bookId
        """,
    )
    suspend fun updateDownloadState(
        bookId: String,
        state: String,
        progress: Float,
        localFilePath: String?,
        fileSizeBytes: Long?,
        checksumSha256: String?,
    )

    @Query("UPDATE books SET access_revoked = :revoked WHERE id = :bookId")
    suspend fun markAccessRevoked(
        bookId: String,
        revoked: Boolean,
    )

    @Query("DELETE FROM books WHERE id = :bookId")
    suspend fun deleteBookById(bookId: String)
}

/** Projection for scan matching. No collection joins or UI ordering are needed. */
data class ScanLookupBookRow(
    val id: String,
    val sourceType: String,
    val sourceUri: String,
    val localFilePath: String?,
    val format: String,
    val title: String,
    val author: String,
    val coverPath: String?,
    val fileSizeBytes: Long,
    val addedAtEpochMs: Long,
    val accessRevoked: Boolean,
)

@Dao
interface CollectionDao {
    @Query("SELECT * FROM collections ORDER BY name COLLATE NOCASE ASC")
    fun observeAllCollections(): Flow<List<CollectionEntity>>

    @Query("SELECT * FROM collections ORDER BY name COLLATE NOCASE ASC")
    suspend fun getAllCollections(): List<CollectionEntity>

    @Query("SELECT * FROM book_collection_cross_ref")
    fun observeAllCrossRefs(): Flow<List<BookCollectionCrossRef>>

    @Query("SELECT * FROM book_collection_cross_ref")
    suspend fun getAllCrossRefs(): List<BookCollectionCrossRef>

    @Query("SELECT collection_id FROM book_collection_cross_ref WHERE book_id = :bookId")
    suspend fun getCollectionIdsForBook(bookId: String): List<String>

    @Upsert
    suspend fun upsertCollection(collection: CollectionEntity)

    @Query("UPDATE collections SET name = :newName WHERE id = :collectionId")
    suspend fun renameCollection(
        collectionId: String,
        newName: String,
    )

    @Query("DELETE FROM collections WHERE id = :collectionId")
    suspend fun deleteCollection(collectionId: String)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertCrossRef(crossRef: BookCollectionCrossRef)

    @Query("DELETE FROM book_collection_cross_ref WHERE book_id = :bookId AND collection_id = :collectionId")
    suspend fun deleteCrossRef(
        bookId: String,
        collectionId: String,
    )

    @Query("DELETE FROM book_collection_cross_ref WHERE book_id = :bookId")
    suspend fun clearCollectionsForBook(bookId: String)

    @Transaction
    suspend fun replaceCollectionsForBook(
        bookId: String,
        collectionIds: Set<String>,
    ) {
        clearCollectionsForBook(bookId)
        for (collectionId in collectionIds) {
            insertCrossRef(BookCollectionCrossRef(bookId = bookId, collectionId = collectionId))
        }
    }
}

data class BookBookmarkCount(
    @ColumnInfo(name = "book_id")
    val bookId: String,
    val count: Int,
)

@Dao
interface BookmarkDao {
    @Query("SELECT * FROM bookmarks WHERE book_id = :bookId ORDER BY created_at DESC")
    fun observeBookmarksForBook(bookId: String): Flow<List<BookmarkEntity>>

    @Query("SELECT * FROM bookmarks ORDER BY created_at DESC")
    fun observeAllBookmarks(): Flow<List<BookmarkEntity>>

    @Query("SELECT book_id, COUNT(*) AS count FROM bookmarks GROUP BY book_id")
    fun observeBookmarkCounts(): Flow<List<BookBookmarkCount>>

    @Query("SELECT * FROM bookmarks ORDER BY created_at DESC")
    suspend fun getAllBookmarks(): List<BookmarkEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBookmark(bookmark: BookmarkEntity)

    @Query("DELETE FROM bookmarks WHERE id = :bookmarkId")
    suspend fun deleteBookmark(bookmarkId: String)
}

@Dao
interface ReadingProgressDao {
    @Query("SELECT * FROM reading_progress WHERE book_id = :bookId LIMIT 1")
    fun observeProgress(bookId: String): Flow<ReadingProgressEntity?>

    @Query("SELECT * FROM reading_progress")
    fun observeAllProgress(): Flow<List<ReadingProgressEntity>>

    @Query("SELECT * FROM reading_progress")
    suspend fun getAllProgress(): List<ReadingProgressEntity>

    @Query("SELECT * FROM reading_progress WHERE book_id = :bookId LIMIT 1")
    suspend fun getProgress(bookId: String): ReadingProgressEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProgress(progress: ReadingProgressEntity)
}

@Dao
interface SourceProfileDao {
    @Query("SELECT * FROM source_profiles ORDER BY name COLLATE NOCASE ASC")
    fun observeProfiles(): Flow<List<SourceProfileEntity>>

    @Query("SELECT * FROM source_profiles ORDER BY name COLLATE NOCASE ASC")
    suspend fun getAllProfiles(): List<SourceProfileEntity>

    @Query("SELECT * FROM source_profiles WHERE id = :profileId LIMIT 1")
    suspend fun getProfile(profileId: String): SourceProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProfile(profile: SourceProfileEntity)

    @Query("DELETE FROM source_profiles WHERE id = :profileId")
    suspend fun deleteProfile(profileId: String)
}

@Dao
interface FolderScanConfigDao {
    @Query("SELECT * FROM folder_scan_configs ORDER BY display_name COLLATE NOCASE ASC")
    fun observeConfigs(): Flow<List<FolderScanConfigEntity>>

    @Query("SELECT * FROM folder_scan_configs ORDER BY display_name COLLATE NOCASE ASC")
    suspend fun getAllConfigs(): List<FolderScanConfigEntity>

    @Query("SELECT * FROM folder_scan_configs WHERE tree_uri = :treeUri LIMIT 1")
    suspend fun getConfig(treeUri: String): FolderScanConfigEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertConfig(config: FolderScanConfigEntity)

    @Query(
        """
        UPDATE folder_scan_configs SET last_scanned_at = :scannedAtEpochMs
        WHERE tree_uri = :treeUri AND is_enabled = 1
            AND (last_scanned_at IS NULL OR last_scanned_at < :scannedAtEpochMs)
        """,
    )
    suspend fun markScanned(
        treeUri: String,
        scannedAtEpochMs: Long,
    )

    @Query("UPDATE folder_scan_configs SET is_enabled = :enabled WHERE tree_uri = :treeUri")
    suspend fun setEnabled(
        treeUri: String,
        enabled: Boolean,
    )

    @Query("DELETE FROM folder_scan_configs WHERE tree_uri = :treeUri")
    suspend fun deleteConfig(treeUri: String)
}

@Dao
interface BookHeadingConfigDao {
    @Query("SELECT * FROM book_heading_configs WHERE book_id = :bookId LIMIT 1")
    fun observeConfig(bookId: String): Flow<BookHeadingConfigEntity?>

    @Query("SELECT * FROM book_heading_configs")
    suspend fun getAllConfigs(): List<BookHeadingConfigEntity>

    @Query("SELECT * FROM book_heading_configs WHERE book_id = :bookId LIMIT 1")
    suspend fun getConfig(bookId: String): BookHeadingConfigEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertConfig(config: BookHeadingConfigEntity)
}

@Dao
interface ReadingStatsDao {
    @Query("SELECT * FROM reading_stats_daily ORDER BY date_epoch_day DESC")
    fun observeAllDailyStats(): Flow<List<ReadingStatsDailyEntity>>

    @Query("SELECT * FROM reading_stats_daily ORDER BY date_epoch_day DESC")
    suspend fun getAllDailyStats(): List<ReadingStatsDailyEntity>

    @Query("SELECT * FROM reading_stats_daily WHERE date_epoch_day = :dateEpochDay AND book_id = :bookId LIMIT 1")
    suspend fun getEntry(
        dateEpochDay: Long,
        bookId: String,
    ): ReadingStatsDailyEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEntry(entry: ReadingStatsDailyEntity)

    @Transaction
    suspend fun recordDelta(
        dateEpochDay: Long,
        bookId: String,
        deltaSeconds: Long,
        deltaChars: Long,
        deltaLines: Long,
        deltaChapters: Int,
        deltaPages: Int,
        morningDelta: Long,
        afternoonDelta: Long,
        eveningDelta: Long,
        nightDelta: Long,
        updatedAtEpochMs: Long,
    ) {
        val existing = getEntry(dateEpochDay, bookId)
        val updated =
            if (existing == null) {
                ReadingStatsDailyEntity(
                    dateEpochDay = dateEpochDay,
                    bookId = bookId,
                    readingSeconds = deltaSeconds.coerceAtLeast(0L),
                    charactersRead = deltaChars.coerceAtLeast(0L),
                    linesRead = deltaLines.coerceAtLeast(0L),
                    chaptersRead = deltaChapters.coerceAtLeast(0),
                    pagesTurned = deltaPages.coerceAtLeast(0),
                    morningSeconds = morningDelta.coerceAtLeast(0L),
                    afternoonSeconds = afternoonDelta.coerceAtLeast(0L),
                    eveningSeconds = eveningDelta.coerceAtLeast(0L),
                    nightSeconds = nightDelta.coerceAtLeast(0L),
                    updatedAtEpochMs = updatedAtEpochMs,
                )
            } else {
                existing.copy(
                    readingSeconds = existing.readingSeconds + deltaSeconds.coerceAtLeast(0L),
                    charactersRead = existing.charactersRead + deltaChars.coerceAtLeast(0L),
                    linesRead = existing.linesRead + deltaLines.coerceAtLeast(0L),
                    chaptersRead = existing.chaptersRead + deltaChapters.coerceAtLeast(0),
                    pagesTurned = existing.pagesTurned + deltaPages.coerceAtLeast(0),
                    morningSeconds = existing.morningSeconds + morningDelta.coerceAtLeast(0L),
                    afternoonSeconds = existing.afternoonSeconds + afternoonDelta.coerceAtLeast(0L),
                    eveningSeconds = existing.eveningSeconds + eveningDelta.coerceAtLeast(0L),
                    nightSeconds = existing.nightSeconds + nightDelta.coerceAtLeast(0L),
                    updatedAtEpochMs = maxOf(existing.updatedAtEpochMs, updatedAtEpochMs),
                )
            }
        upsertEntry(updated)
    }
}
