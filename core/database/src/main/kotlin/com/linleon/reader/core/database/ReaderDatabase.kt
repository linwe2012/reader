package com.linleon.reader.core.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.linleon.reader.core.database.dao.BookDao
import com.linleon.reader.core.database.dao.BookHeadingConfigDao
import com.linleon.reader.core.database.dao.BookmarkDao
import com.linleon.reader.core.database.dao.CollectionDao
import com.linleon.reader.core.database.dao.FolderScanConfigDao
import com.linleon.reader.core.database.dao.ReadingProgressDao
import com.linleon.reader.core.database.dao.ReadingStatsDao
import com.linleon.reader.core.database.dao.SourceProfileDao
import com.linleon.reader.core.database.entity.BookCollectionCrossRef
import com.linleon.reader.core.database.entity.BookEntity
import com.linleon.reader.core.database.entity.BookHeadingConfigEntity
import com.linleon.reader.core.database.entity.BookmarkEntity
import com.linleon.reader.core.database.entity.CollectionEntity
import com.linleon.reader.core.database.entity.FolderScanConfigEntity
import com.linleon.reader.core.database.entity.ReadingProgressEntity
import com.linleon.reader.core.database.entity.ReadingStatsDailyEntity
import com.linleon.reader.core.database.entity.SourceProfileEntity

@Database(
    entities = [
        BookEntity::class,
        CollectionEntity::class,
        BookCollectionCrossRef::class,
        BookmarkEntity::class,
        ReadingProgressEntity::class,
        SourceProfileEntity::class,
        FolderScanConfigEntity::class,
        BookHeadingConfigEntity::class,
        ReadingStatsDailyEntity::class,
    ],
    version = 6,
    exportSchema = true,
)
abstract class ReaderDatabase : RoomDatabase() {
    abstract fun bookDao(): BookDao

    abstract fun collectionDao(): CollectionDao

    abstract fun bookmarkDao(): BookmarkDao

    abstract fun readingProgressDao(): ReadingProgressDao

    abstract fun sourceProfileDao(): SourceProfileDao

    abstract fun folderScanConfigDao(): FolderScanConfigDao

    abstract fun bookHeadingConfigDao(): BookHeadingConfigDao

    abstract fun readingStatsDao(): ReadingStatsDao

    companion object {
        const val DATABASE_NAME = "reader.db"

        /** Opens the library using only supported migrations. Unknown versions must fail closed. */
        fun open(
            context: Context,
            name: String = DATABASE_NAME,
        ): ReaderDatabase =
            Room
                .databaseBuilder(context, ReaderDatabase::class.java, name)
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)
                .build()

        val MIGRATION_1_2 =
            object : Migration(1, 2) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        """
                        CREATE TABLE IF NOT EXISTS `folder_scan_configs` (
                            `tree_uri` TEXT NOT NULL,
                            `display_name` TEXT NOT NULL,
                            `include_subfolders` INTEGER NOT NULL,
                            `enabled_formats` TEXT NOT NULL,
                            `discover_txt` INTEGER NOT NULL,
                            `min_txt_size_bytes` INTEGER NOT NULL,
                            `include_hidden_files` INTEGER NOT NULL,
                            `include_hidden_folders` INTEGER NOT NULL,
                            `excluded_paths` TEXT NOT NULL,
                            `excluded_patterns` TEXT NOT NULL,
                            `last_scanned_at` INTEGER,
                            PRIMARY KEY(`tree_uri`)
                        )
                        """.trimIndent(),
                    )
                    db.execSQL(
                        """
                        CREATE TABLE IF NOT EXISTS `book_heading_configs` (
                            `book_id` TEXT NOT NULL,
                            `detect_chapters_enabled` INTEGER NOT NULL,
                            `suggest_title_enabled` INTEGER NOT NULL,
                            `preset` TEXT NOT NULL,
                            `custom_regex` TEXT NOT NULL,
                            `enable_local_llm` INTEGER NOT NULL,
                            `accepted_llm_lines` TEXT NOT NULL,
                            `rejected_llm_lines` TEXT NOT NULL,
                            `previous_config_json` TEXT,
                            `updated_at` INTEGER NOT NULL,
                            PRIMARY KEY(`book_id`),
                            FOREIGN KEY(`book_id`) REFERENCES `books`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                        )
                        """.trimIndent(),
                    )
                }
            }

        val MIGRATION_2_3 =
            object : Migration(2, 3) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        "ALTER TABLE `book_heading_configs` ADD COLUMN `detection_mode` TEXT NOT NULL DEFAULT 'HEURISTICS'",
                    )
                    db.execSQL(
                        "ALTER TABLE `book_heading_configs` ADD COLUMN `ai_sample_chars` INTEGER NOT NULL DEFAULT 16000",
                    )
                }
            }

        val MIGRATION_3_4 =
            object : Migration(3, 4) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        "ALTER TABLE `books` ADD COLUMN `total_reading_time_seconds` INTEGER NOT NULL DEFAULT 0",
                    )
                }
            }

        val MIGRATION_4_5 =
            object : Migration(4, 5) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        """
                        CREATE TABLE IF NOT EXISTS `reading_stats_daily` (
                            `date_epoch_day` INTEGER NOT NULL,
                            `book_id` TEXT NOT NULL,
                            `reading_seconds` INTEGER NOT NULL DEFAULT 0,
                            `characters_read` INTEGER NOT NULL DEFAULT 0,
                            `lines_read` INTEGER NOT NULL DEFAULT 0,
                            `chapters_read` INTEGER NOT NULL DEFAULT 0,
                            `pages_turned` INTEGER NOT NULL DEFAULT 0,
                            `morning_seconds` INTEGER NOT NULL DEFAULT 0,
                            `afternoon_seconds` INTEGER NOT NULL DEFAULT 0,
                            `evening_seconds` INTEGER NOT NULL DEFAULT 0,
                            `night_seconds` INTEGER NOT NULL DEFAULT 0,
                            `updated_at` INTEGER NOT NULL DEFAULT 0,
                            PRIMARY KEY(`date_epoch_day`, `book_id`)
                        )
                        """.trimIndent(),
                    )
                    db.execSQL(
                        "CREATE INDEX IF NOT EXISTS `index_reading_stats_daily_date_epoch_day` ON `reading_stats_daily` (`date_epoch_day`)",
                    )
                    db.execSQL(
                        "CREATE INDEX IF NOT EXISTS `index_reading_stats_daily_book_id` ON `reading_stats_daily` (`book_id`)",
                    )
                }
            }

        val MIGRATION_5_6 =
            object : Migration(5, 6) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        "ALTER TABLE `folder_scan_configs` ADD COLUMN `is_enabled` INTEGER NOT NULL DEFAULT 1",
                    )
                }
            }
    }
}
