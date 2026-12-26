package com.linleon.reader.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "books",
    indices = [
        Index(value = ["source_uri", "remote_path", "source_profile_id"], unique = false),
        Index(value = ["last_opened_at"]),
    ],
)
data class BookEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "source_type")
    val sourceType: String,
    @ColumnInfo(name = "source_uri")
    val sourceUri: String,
    @ColumnInfo(name = "remote_path")
    val remotePath: String?,
    @ColumnInfo(name = "source_profile_id")
    val sourceProfileId: String?,
    @ColumnInfo(name = "local_file_path")
    val localFilePath: String?,
    @ColumnInfo(name = "format")
    val format: String,
    @ColumnInfo(name = "title")
    val title: String,
    @ColumnInfo(name = "author")
    val author: String,
    @ColumnInfo(name = "cover_path")
    val coverPath: String?,
    @ColumnInfo(name = "title_override")
    val titleOverride: String?,
    @ColumnInfo(name = "author_override")
    val authorOverride: String?,
    @ColumnInfo(name = "cover_override_path")
    val coverOverridePath: String?,
    @ColumnInfo(name = "download_state")
    val downloadState: String,
    @ColumnInfo(name = "download_progress")
    val downloadProgress: Float,
    @ColumnInfo(name = "file_size_bytes")
    val fileSizeBytes: Long,
    @ColumnInfo(name = "checksum_sha256")
    val checksumSha256: String?,
    @ColumnInfo(name = "added_at")
    val addedAtEpochMs: Long,
    @ColumnInfo(name = "last_opened_at")
    val lastOpenedAtEpochMs: Long?,
    @ColumnInfo(name = "total_reading_time_seconds", defaultValue = "0")
    val totalReadingTimeSeconds: Long = 0L,
    @ColumnInfo(name = "access_revoked")
    val accessRevoked: Boolean,
)

@Entity(
    tableName = "collections",
    indices = [Index(value = ["name"], unique = true)],
)
data class CollectionEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "name")
    val name: String,
    @ColumnInfo(name = "created_at")
    val createdAtEpochMs: Long,
)

@Entity(
    tableName = "book_collection_cross_ref",
    primaryKeys = ["book_id", "collection_id"],
    foreignKeys = [
        ForeignKey(
            entity = BookEntity::class,
            parentColumns = ["id"],
            childColumns = ["book_id"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = CollectionEntity::class,
            parentColumns = ["id"],
            childColumns = ["collection_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["book_id"]),
        Index(value = ["collection_id"]),
    ],
)
data class BookCollectionCrossRef(
    @ColumnInfo(name = "book_id")
    val bookId: String,
    @ColumnInfo(name = "collection_id")
    val collectionId: String,
)

@Entity(
    tableName = "bookmarks",
    foreignKeys = [
        ForeignKey(
            entity = BookEntity::class,
            parentColumns = ["id"],
            childColumns = ["book_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["book_id"])],
)
data class BookmarkEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "book_id")
    val bookId: String,
    @ColumnInfo(name = "locator_json")
    val locatorJson: String,
    @ColumnInfo(name = "chapter_title")
    val chapterTitle: String,
    @ColumnInfo(name = "excerpt")
    val excerpt: String,
    @ColumnInfo(name = "progression")
    val progression: Double,
    @ColumnInfo(name = "created_at")
    val createdAtEpochMs: Long,
)

@Entity(
    tableName = "reading_progress",
    foreignKeys = [
        ForeignKey(
            entity = BookEntity::class,
            parentColumns = ["id"],
            childColumns = ["book_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class ReadingProgressEntity(
    @PrimaryKey
    @ColumnInfo(name = "book_id")
    val bookId: String,
    @ColumnInfo(name = "locator_json")
    val locatorJson: String,
    @ColumnInfo(name = "progression")
    val progression: Double,
    @ColumnInfo(name = "updated_at")
    val updatedAtEpochMs: Long,
)

@Entity(
    tableName = "source_profiles",
    indices = [Index(value = ["name"], unique = false)],
)
data class SourceProfileEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "name")
    val name: String,
    @ColumnInfo(name = "type")
    val type: String,
    @ColumnInfo(name = "host_or_url")
    val hostOrUrl: String,
    @ColumnInfo(name = "share_name")
    val shareName: String?,
    @ColumnInfo(name = "base_path")
    val basePath: String,
    @ColumnInfo(name = "username")
    val username: String,
    @ColumnInfo(name = "domain")
    val domain: String,
    @ColumnInfo(name = "has_stored_password")
    val hasStoredPassword: Boolean,
    @ColumnInfo(name = "created_at")
    val createdAtEpochMs: Long,
)

@Entity(tableName = "folder_scan_configs")
data class FolderScanConfigEntity(
    @PrimaryKey
    @ColumnInfo(name = "tree_uri")
    val treeUri: String,
    @ColumnInfo(name = "display_name")
    val displayName: String,
    @ColumnInfo(name = "include_subfolders")
    val includeSubfolders: Boolean,
    @ColumnInfo(name = "enabled_formats")
    val enabledFormatsCsv: String,
    @ColumnInfo(name = "discover_txt")
    val discoverTxt: Boolean,
    @ColumnInfo(name = "min_txt_size_bytes")
    val minTxtSizeBytes: Long,
    @ColumnInfo(name = "include_hidden_files")
    val includeHiddenFiles: Boolean,
    @ColumnInfo(name = "include_hidden_folders")
    val includeHiddenFolders: Boolean,
    @ColumnInfo(name = "excluded_paths")
    val excludedPathsEncoded: String,
    @ColumnInfo(name = "excluded_patterns")
    val excludedPatternsEncoded: String,
    @ColumnInfo(name = "last_scanned_at")
    val lastScannedAtEpochMs: Long?,
    @ColumnInfo(name = "is_enabled", defaultValue = "1")
    val isEnabled: Boolean = true,
)

@Entity(
    tableName = "book_heading_configs",
    foreignKeys = [
        ForeignKey(
            entity = BookEntity::class,
            parentColumns = ["id"],
            childColumns = ["book_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class BookHeadingConfigEntity(
    @PrimaryKey
    @ColumnInfo(name = "book_id")
    val bookId: String,
    @ColumnInfo(name = "detect_chapters_enabled")
    val detectChaptersEnabled: Boolean,
    @ColumnInfo(name = "suggest_title_enabled")
    val suggestTitleEnabled: Boolean,
    @ColumnInfo(name = "preset")
    val preset: String,
    @ColumnInfo(name = "custom_regex")
    val customRegex: String,
    @ColumnInfo(name = "enable_local_llm")
    val enableLocalLlmSuggestions: Boolean,
    @ColumnInfo(name = "accepted_llm_lines")
    val acceptedLlmLinesCsv: String,
    @ColumnInfo(name = "rejected_llm_lines")
    val rejectedLlmLinesCsv: String,
    @ColumnInfo(name = "previous_config_json")
    val previousConfigJson: String?,
    @ColumnInfo(name = "updated_at")
    val updatedAtEpochMs: Long,
    @ColumnInfo(name = "detection_mode", defaultValue = "HEURISTICS")
    val detectionMode: String = "HEURISTICS",
    @ColumnInfo(name = "ai_sample_chars", defaultValue = "16000")
    val aiSampleChars: Int = 16_000,
)

@Entity(
    tableName = "reading_stats_daily",
    primaryKeys = ["date_epoch_day", "book_id"],
    indices = [
        Index(value = ["date_epoch_day"]),
        Index(value = ["book_id"]),
    ],
)
data class ReadingStatsDailyEntity(
    @ColumnInfo(name = "date_epoch_day")
    val dateEpochDay: Long,
    @ColumnInfo(name = "book_id")
    val bookId: String,
    @ColumnInfo(name = "reading_seconds", defaultValue = "0")
    val readingSeconds: Long = 0L,
    @ColumnInfo(name = "characters_read", defaultValue = "0")
    val charactersRead: Long = 0L,
    @ColumnInfo(name = "lines_read", defaultValue = "0")
    val linesRead: Long = 0L,
    @ColumnInfo(name = "chapters_read", defaultValue = "0")
    val chaptersRead: Int = 0,
    @ColumnInfo(name = "pages_turned", defaultValue = "0")
    val pagesTurned: Int = 0,
    @ColumnInfo(name = "morning_seconds", defaultValue = "0")
    val morningSeconds: Long = 0L,
    @ColumnInfo(name = "afternoon_seconds", defaultValue = "0")
    val afternoonSeconds: Long = 0L,
    @ColumnInfo(name = "evening_seconds", defaultValue = "0")
    val eveningSeconds: Long = 0L,
    @ColumnInfo(name = "night_seconds", defaultValue = "0")
    val nightSeconds: Long = 0L,
    @ColumnInfo(name = "updated_at", defaultValue = "0")
    val updatedAtEpochMs: Long = 0L,
)
