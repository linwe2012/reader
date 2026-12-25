package com.linleon.reader.core.database.dao

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.linleon.reader.core.database.entity.BookCollectionCrossRef
import com.linleon.reader.core.database.entity.BookEntity
import com.linleon.reader.core.database.entity.BookHeadingConfigEntity
import com.linleon.reader.core.database.entity.BookmarkEntity
import com.linleon.reader.core.database.entity.CollectionEntity
import com.linleon.reader.core.database.entity.FolderScanConfigEntity
import com.linleon.reader.core.database.entity.ReadingProgressEntity
import com.linleon.reader.core.database.entity.SourceProfileEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface BookDao {
    @Query("SELECT * FROM books")
    fun observeAllBooks(): Flow<List<BookEntity>>

    @Query("SELECT * FROM books")
    suspend fun getAllBooks(): List<BookEntity>

    @Query("SELECT * FROM books WHERE id = :bookId LIMIT 1")
    fun observeBook(bookId: String): Flow<BookEntity?>

    @Query("SELECT * FROM books WHERE id = :bookId LIMIT 1")
    suspend fun getBookById(bookId: String): BookEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBook(book: BookEntity)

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

    @Insert(onConflict = OnConflictStrategy.REPLACE)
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
