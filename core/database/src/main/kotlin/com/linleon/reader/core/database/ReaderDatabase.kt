package com.linleon.reader.core.database

import androidx.room.Database
import androidx.room.RoomDatabase
import com.linleon.reader.core.database.dao.BookDao
import com.linleon.reader.core.database.dao.BookmarkDao
import com.linleon.reader.core.database.dao.CollectionDao
import com.linleon.reader.core.database.dao.ReadingProgressDao
import com.linleon.reader.core.database.dao.SourceProfileDao
import com.linleon.reader.core.database.entity.BookCollectionCrossRef
import com.linleon.reader.core.database.entity.BookEntity
import com.linleon.reader.core.database.entity.BookmarkEntity
import com.linleon.reader.core.database.entity.CollectionEntity
import com.linleon.reader.core.database.entity.ReadingProgressEntity
import com.linleon.reader.core.database.entity.SourceProfileEntity

@Database(
    entities = [
        BookEntity::class,
        CollectionEntity::class,
        BookCollectionCrossRef::class,
        BookmarkEntity::class,
        ReadingProgressEntity::class,
        SourceProfileEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class ReaderDatabase : RoomDatabase() {
    abstract fun bookDao(): BookDao

    abstract fun collectionDao(): CollectionDao

    abstract fun bookmarkDao(): BookmarkDao

    abstract fun readingProgressDao(): ReadingProgressDao

    abstract fun sourceProfileDao(): SourceProfileDao

    companion object {
        const val DATABASE_NAME = "reader.db"
    }
}
